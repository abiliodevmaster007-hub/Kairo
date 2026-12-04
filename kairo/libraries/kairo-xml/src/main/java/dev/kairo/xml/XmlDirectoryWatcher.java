package dev.kairo.xml;

import java.io.IOException;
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
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Recursive NIO WatchService + polling scanner for hot-reloading Kairo XML and .kcss/.css files.
 * Feeds detected changes cleanly into an {@link XmlHotReloader} instance.
 */
public final class XmlDirectoryWatcher implements AutoCloseable {
    private final Path rootDir;
    private final XmlHotReloader reloader;
    private final long debounceMillis;
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final Map<WatchKey, Path> watchKeys = new HashMap<>();
    private final Map<String, Long> lastSeenModified = new HashMap<>();

    private WatchService watchService;
    private Thread watchThread;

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
     * Scans all existing .xml/.kcss/.css files under rootDir without emitting reload events
     * if they match baseline, or priming the reloader cache so subsequent edits diff cleanly.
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
            String text = readUtf8Safe(file);
            if (text != null && !reloader.isCached(rel, text)) {
                reloader.reloadResource(rel, text);
            }
        }
        return files.size();
    }

    /**
     * Performs a synchronous scan of rootDir and pushes any modified XML/CSS files to the reloader.
     * Useful both in deterministic unit tests and as a fallback poller.
     */
    public synchronized int scanOnce() throws IOException {
        if (!Files.isDirectory(rootDir)) {
            return 0;
        }
        int updated = 0;
        for (Path file : collectTrackedFiles()) {
            String rel = normalizeRelativePath(file);
            long mtime = Files.getLastModifiedTime(file).toMillis();
            Long prev = lastSeenModified.get(rel);
            String text = readUtf8Safe(file);
            if (text == null) {
                continue;
            }
            if (prev == null || prev.longValue() != mtime || !reloader.isCached(rel, text)) {
                lastSeenModified.put(rel, mtime);
                if (reloader.reloadResource(rel, text)) {
                    updated++;
                }
            }
        }
        return updated;
    }

    public synchronized void start() throws IOException {
        if (running.get() || !Files.isDirectory(rootDir)) {
            return;
        }
        this.watchService = FileSystems.getDefault().newWatchService();
        registerTree(rootDir);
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
                key = watchService.poll(250L, TimeUnit.MILLISECONDS);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
                break;
            } catch (RuntimeException closed) {
                break;
            }
            if (key == null) {
                continue;
            }

            Path dir = watchKeys.get(key);
            if (dir == null) {
                key.reset();
                continue;
            }

            Set<Path> changedFiles = new LinkedHashSet<>();
            for (WatchEvent<?> event : key.pollEvents()) {
                WatchEvent.Kind<?> kind = event.kind();
                if (kind == StandardWatchEventKinds.OVERFLOW) {
                    continue;
                }
                @SuppressWarnings("unchecked")
                Path name = ((WatchEvent<Path>) event).context();
                if (name == null) {
                    continue;
                }
                Path resolved = dir.resolve(name).normalize();
                if (kind == StandardWatchEventKinds.ENTRY_CREATE && Files.isDirectory(resolved)) {
                    try {
                        registerTree(resolved);
                    } catch (IOException ignored) {
                        // Best effort subdirectory registration
                    }
                }
                if (isTrackedFile(resolved) && Files.isRegularFile(resolved)) {
                    changedFiles.add(resolved);
                }
            }

            if (!key.reset()) {
                watchKeys.remove(key);
            }

            if (!changedFiles.isEmpty()) {
                if (debounceMillis > 0L) {
                    try {
                        Thread.sleep(debounceMillis);
                    } catch (InterruptedException ignored) {
                        Thread.currentThread().interrupt();
                        break;
                    }
                }
                for (Path changed : changedFiles) {
                    processChangedFile(changed);
                }
            }
        }
    }

    private synchronized void processChangedFile(Path file) {
        if (!Files.isRegularFile(file)) {
            return;
        }
        try {
            String text = readUtf8WithRetry(file);
            if (text == null) {
                return;
            }
            String rel = normalizeRelativePath(file);
            long mtime = Files.getLastModifiedTime(file).toMillis();
            lastSeenModified.put(rel, mtime);
            reloader.reloadResource(rel, text);
        } catch (IOException ignored) {
            // Transient lock/save races will trigger again on next FS event
        }
    }

    private void registerTree(Path start) throws IOException {
        if (watchService == null || !Files.isDirectory(start)) {
            return;
        }
        Files.walkFileTree(start, new SimpleFileVisitor<>() {
            @Override
            public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes attrs) throws IOException {
                String dirName = dir.getFileName() != null ? dir.getFileName().toString() : "";
                if ("build".equals(dirName) || ".git".equals(dirName) || ".gradle".equals(dirName)) {
                    return FileVisitResult.SKIP_SUBTREE;
                }
                WatchKey wk = dir.register(
                        watchService,
                        StandardWatchEventKinds.ENTRY_CREATE,
                        StandardWatchEventKinds.ENTRY_MODIFY
                );
                watchKeys.put(wk, dir);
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

    private static String readUtf8WithRetry(Path file) throws IOException {
        byte[] bytes = Files.readAllBytes(file);
        if (bytes.length == 0) {
            try {
                Thread.sleep(20L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
            if (!Files.isRegularFile(file)) {
                return null;
            }
            bytes = Files.readAllBytes(file);
        }
        return new String(bytes, StandardCharsets.UTF_8);
    }

    private static String readUtf8Safe(Path file) throws IOException {
        if (!Files.isRegularFile(file)) {
            return null;
        }
        byte[] bytes = Files.readAllBytes(file);
        return new String(bytes, StandardCharsets.UTF_8);
    }
}
