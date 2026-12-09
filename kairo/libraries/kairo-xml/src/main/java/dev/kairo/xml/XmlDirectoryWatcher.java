package dev.kairo.xml;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileSystems;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardWatchEventKinds;
import java.nio.file.WatchEvent;
import java.nio.file.WatchKey;
import java.nio.file.WatchService;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Recursive NIO WatchService + polling scanner for hot-reloading Kairo XML and .kcss/.css files.
 * Handles creates, modifies, deletes, renames, directory recreations, and partial IDE atomic saves.
 */
public final class XmlDirectoryWatcher implements AutoCloseable {
    private static final int PARTIAL_WRITE_MAX_RETRIES = 4;
    private static final long PARTIAL_WRITE_STEP_MS = 15L;

    private final Path rootDir;
    private final XmlHotReloader reloader;
    private final long debounceMillis;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Map<WatchKey, Path> watchKeys = new HashMap<>();
    private final Map<String, Long> lastSeenModified = new LinkedHashMap<>();

    private WatchService watchService;
    private Thread watchThread;
    private volatile boolean needsTreeResync;

    public XmlDirectoryWatcher(Path rootDir, XmlHotReloader reloader) {
        this(rootDir, reloader, 60L);
    }

    public XmlDirectoryWatcher(Path rootDir, XmlHotReloader reloader, long debounceMillis) {
        this.rootDir = Objects.requireNonNull(rootDir, "rootDir cannot be null").toAbsolutePath().normalize();
        this.reloader = Objects.requireNonNull(reloader, "reloader cannot be null");
        this.debounceMillis = Math.max(0L, debounceMillis);
    }

    public Path rootDir() {
        return rootDir;
    }

    public XmlHotReloader reloader() {
        return reloader;
    }

    public boolean isRunning() {
        return running.get();
    }

    /**
     * Captures a deterministic snapshot of all currently readable tracked XML/KCSS/CSS files.
     */
    public synchronized Map<String, String> snapshotTrackedFiles() throws IOException {
        Map<String, String> snapshot = new LinkedHashMap<>();
        if (!Files.isDirectory(rootDir)) {
            return snapshot;
        }
        for (Path file : collectTrackedFiles()) {
            String rel = normalizeRelativePath(file);
            String text = readStableUtf8(file);
            if (text != null) {
                snapshot.put(rel, text);
            }
        }
        return snapshot;
    }

    /**
     * Scans all existing .xml/.kcss/.css files under rootDir and primes the reloader cache
     * so subsequent edits, deletes, and renames diff cleanly.
     */
    public synchronized int primeBaseline() throws IOException {
        if (!Files.isDirectory(rootDir)) {
            return 0;
        }
        List<Path> files = collectTrackedFiles();
        for (Path file : files) {
            String rel = normalizeRelativePath(file);
            long mtime = Files.getLastModifiedTime(file).toMillis();
            lastSeenModified.put(rel, mtime);
            String text = readStableUtf8(file);
            if (text != null && !reloader.isCached(rel, text)) {
                reloader.reloadResource(rel, text);
            }
        }
        return files.size();
    }

    /**
     * Performs a synchronous scan of rootDir and pushes modified/created/deleted XML/CSS files
     * to the reloader. Safe across root or subdirectory deletion and recreation.
     */
    public synchronized int scanOnce() throws IOException {
        if (!Files.isDirectory(rootDir)) {
            int deleted = clearAllTrackedAsDeleted();
            return deleted;
        }
        int changes = 0;
        Set<String> presentKeys = new LinkedHashSet<>();
        for (Path file : collectTrackedFiles()) {
            String rel = normalizeRelativePath(file);
            presentKeys.add(rel);
            long mtime = Files.getLastModifiedTime(file).toMillis();
            Long prev = lastSeenModified.get(rel);
            String text = readStableUtf8(file);
            if (text == null) {
                continue;
            }
            if (prev == null || prev.longValue() != mtime || !reloader.isCached(rel, text)) {
                lastSeenModified.put(rel, mtime);
                if (reloader.reloadResource(rel, text)) {
                    changes++;
                }
            }
        }

        List<String> vanished = new ArrayList<>();
        for (String tracked : lastSeenModified.keySet()) {
            if (!presentKeys.contains(tracked)) {
                vanished.add(tracked);
            }
        }
        for (String removed : vanished) {
            lastSeenModified.remove(removed);
            if (reloader.deleteResource(removed)) {
                changes++;
            }
        }
        return changes;
    }

    public synchronized void start() throws IOException {
        if (running.get() || !Files.isDirectory(rootDir)) {
            return;
        }
        this.watchService = FileSystems.getDefault().newWatchService();
        registerTree(rootDir);
        this.needsTreeResync = false;
        running.set(true);

        watchThread = new Thread(this::watchLoop, "kairo-xml-hot-reload");
        watchThread.setDaemon(true);
        watchThread.start();
    }

    public synchronized void stop() {
        running.set(false);
        if (watchService != null) {
            try {
                watchService.close();
            } catch (IOException ignored) {
                // Ignore close exceptions during shutdown
            }
            watchService = null;
        }
        watchKeys.clear();
        if (watchThread != null && Thread.currentThread() != watchThread) {
            watchThread.interrupt();
            try {
                watchThread.join(500L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            watchThread = null;
        }
    }

    @Override
    public void close() {
        stop();
    }

    private void watchLoop() {
        while (running.get() && watchService != null) {
            WatchKey key;
            try {
                key = watchService.poll(200L, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            } catch (RuntimeException closed) {
                break;
            }

            if (key == null) {
                handleIdleMaintenance();
                continue;
            }

            Path dir = watchKeys.get(key);
            if (dir == null) {
                key.reset();
                continue;
            }

            Set<Path> candidateFiles = new LinkedHashSet<>();
            Set<Path> deletedCandidates = new LinkedHashSet<>();
            boolean resyncNeeded = false;

            for (WatchEvent<?> event : key.pollEvents()) {
                WatchEvent.Kind<?> kind = event.kind();
                if (kind == StandardWatchEventKinds.OVERFLOW) {
                    resyncNeeded = true;
                    continue;
                }
                @SuppressWarnings("unchecked")
                Path name = ((WatchEvent<Path>) event).context();
                if (name == null) {
                    continue;
                }
                Path resolved = dir.resolve(name).toAbsolutePath().normalize();
                if (kind == StandardWatchEventKinds.ENTRY_CREATE && Files.isDirectory(resolved)) {
                    try {
                        registerTree(resolved);
                        resyncNeeded = true;
                    } catch (IOException ignored) {
                        resyncNeeded = true;
                    }
                    continue;
                }
                if (kind == StandardWatchEventKinds.ENTRY_DELETE) {
                    if (isTrackedFile(resolved)) {
                        deletedCandidates.add(resolved);
                    } else {
                        // A watched subdirectory may have been deleted or renamed away.
                        resyncNeeded = true;
                    }
                } else if (isTrackedFile(resolved)) {
                    candidateFiles.add(resolved);
                }
            }

            if (!key.reset()) {
                watchKeys.remove(key);
                resyncNeeded = true;
            }

            if (resyncNeeded) {
                needsTreeResync = true;
            }

            if (!candidateFiles.isEmpty() || !deletedCandidates.isEmpty()) {
                if (debounceMillis > 0L) {
                    try {
                        Thread.sleep(debounceMillis);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }

                // Process deletes first unless an atomic save recreated the file during debounce.
                for (Path deleted : deletedCandidates) {
                    if (Files.isRegularFile(deleted)) {
                        candidateFiles.add(deleted);
                    } else {
                        processDeletedFile(deleted);
                    }
                }
                for (Path changed : candidateFiles) {
                    processChangedFile(changed);
                }
            }

            if (needsTreeResync) {
                handleIdleMaintenance();
            }
        }
    }

    private synchronized void handleIdleMaintenance() {
        if (!running.get() || watchService == null) {
            return;
        }
        if (!Files.isDirectory(rootDir)) {
            watchKeys.clear();
            clearAllTrackedAsDeleted();
            needsTreeResync = true;
            return;
        }
        if (needsTreeResync || watchKeys.isEmpty()) {
            try {
                pruneDeadWatchKeys();
                registerTree(rootDir);
                scanOnce();
                needsTreeResync = false;
            } catch (IOException ignored) {
                needsTreeResync = true;
            }
        }
    }

    private void pruneDeadWatchKeys() {
        Iterator<Map.Entry<WatchKey, Path>> it = watchKeys.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<WatchKey, Path> entry = it.next();
            if (!entry.getKey().isValid() || !Files.isDirectory(entry.getValue())) {
                it.remove();
            }
        }
    }

    private synchronized int clearAllTrackedAsDeleted() {
        if (lastSeenModified.isEmpty()) {
            return 0;
        }
        int deleted = 0;
        List<String> keys = new ArrayList<>(lastSeenModified.keySet());
        lastSeenModified.clear();
        for (String rel : keys) {
            if (reloader.deleteResource(rel)) {
                deleted++;
            }
        }
        return deleted;
    }

    private synchronized void processDeletedFile(Path file) {
        if (file == null || Files.isRegularFile(file)) {
            return;
        }
        String rel = normalizeRelativePath(file);
        if (lastSeenModified.remove(rel) != null || reloader.lastValidDocument(rel) != null) {
            reloader.deleteResource(rel);
        }
    }

    private synchronized void processChangedFile(Path file) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            String text = readStableUtf8(file);
            if (text == null) {
                return;
            }
            String rel = normalizeRelativePath(file);
            long mtime = Files.getLastModifiedTime(file).toMillis();
            lastSeenModified.put(rel, mtime);
            reloader.reloadResource(rel, text);
        } catch (IOException ignored) {
            // Transient lock/save races will trigger again on next FS event or resync
        }
    }

    private void registerTree(Path start) throws IOException {
        if (watchService == null || !Files.isDirectory(start)) {
            return;
        }
        Files.walkFileTree(start, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                Path normalizedDir = dir.toAbsolutePath().normalize();
                String dirName = normalizedDir.getFileName() != null ? normalizedDir.getFileName().toString() : "";
                if ("build".equals(dirName) || ".git".equals(dirName) || ".gradle".equals(dirName)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                boolean alreadyWatched = false;
                for (Map.Entry<WatchKey, Path> entry : watchKeys.entrySet()) {
                    if (entry.getKey().isValid() && entry.getValue().equals(normalizedDir)) {
                        alreadyWatched = true;
                        break;
                    }
                }
                if (!alreadyWatched) {
                    WatchKey wk = normalizedDir.register(
                            watchService,
                            StandardWatchEventKinds.ENTRY_CREATE,
                            StandardWatchEventKinds.ENTRY_MODIFY,
                            StandardWatchEventKinds.ENTRY_DELETE
                    );
                    watchKeys.put(wk, normalizedDir);
                }
                return FileVisitResult.CONTINUE;
            }
        });
    }

    private List<Path> collectTrackedFiles() throws IOException {
        List<Path> result = new ArrayList<>();
        Files.walkFileTree(rootDir, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) {
                String dirName = dir.getFileName() != null ? dir.getFileName().toString() : "";
                if ("build".equals(dirName) || ".git".equals(dirName) || ".gradle".equals(dirName)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                return FileVisitResult.CONTINUE;
            }

            @Override
            public FileVisitResult visitFile(Path file, BasicFileAttributes attrs) {
                if (isTrackedFile(file) && Files.isRegularFile(file)) {
                    result.add(file);
                }
                return FileVisitResult.CONTINUE;
            }
        });
        return result;
    }

    private String normalizeRelativePath(Path file) {
        String rel = rootDir.relativize(file.toAbsolutePath().normalize()).toString();
        return rel.replace('\\', '/');
    }

    private static boolean isTrackedFile(Path file) {
        if (file == null || file.getFileName() == null) {
            return false;
        }
        String name = file.getFileName().toString();
        if (name.startsWith(".") || name.endsWith("~") || name.endsWith(".tmp") || name.endsWith(".swp")) {
            return false;
        }
        return XmlHotReloader.classifyResource(name) != XmlHotReloader.ResourceKind.UNKNOWN;
    }

    /**
     * Reads UTF-8 contents while tolerating transient empty or in-flight writes from IDEs/editors.
     */
    private static String readStableUtf8(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        byte[] previous = readFileBytes(file);
        for (int attempt = 0; attempt < PARTIAL_WRITE_MAX_RETRIES; attempt++) {
            if (previous.length > 0 && attempt == 0) {
                // Quick stability check only if non-empty: verify no immediate concurrent truncation/append
                sleepQuietly(PARTIAL_WRITE_STEP_MS);
                if (!Files.isRegularFile(file)) {
                    return null;
                }
                byte[] check = readFileBytes(file);
                if (Arrays.equals(previous, check)) {
                    return new String(check, StandardCharsets.UTF_8);
                }
                previous = check;
                continue;
            }
            sleepQuietly(PARTIAL_WRITE_STEP_MS);
            if (!Files.isRegularFile(file)) {
                return null;
            }
            byte[] next = readFileBytes(file);
            if (next.length > 0 && Arrays.equals(previous, next)) {
                return new String(next, StandardCharsets.UTF_8);
            }
            previous = next;
        }
        if (previous.length == 0 || !Files.isRegularFile(file)) {
            return null;
        }
        return new String(previous, StandardCharsets.UTF_8);
    }

    private static byte[] readFileBytes(Path file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        try (InputStream in = Files.newInputStream(file)) {
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) {
                    out.write(buf, 0, n);
                }
            }
        }
        return out.toByteArray();
    }

    private static void sleepQuietly(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt();
        }
    }
}
