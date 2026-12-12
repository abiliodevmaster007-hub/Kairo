package dev.kairo.extension.runtime;

import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Monitors an extensions directory for added, modified, or removed extension bundles
 * and performs deterministic hot-reloads through {@link ExtensionManager}.
 */
public final class ExtensionHotReloader implements AutoCloseable {
    public enum ChangeKind {
        LOADED,
        RELOADED,
        UNLOADED,
        ERROR
    }

    public record ReloadEvent(
            String extensionId,
            Path bundleDir,
            ChangeKind kind,
            String detail
    ) {}

    private final Path extensionsDir;
    private final ExtensionManager manager;
    private final Map<Path, String> bundleFingerprints = new LinkedHashMap<>();
    private final Map<Path, String> bundleToExtensionId = new LinkedHashMap<>();
    private final CopyOnWriteArrayList<Consumer<ReloadEvent>> listeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private Thread watchThread;

    public ExtensionHotReloader(Path extensionsDir, ExtensionManager manager) {
        this.extensionsDir = Objects.requireNonNull(extensionsDir, "extensionsDir cannot be null")
                .toAbsolutePath().normalize();
        this.manager = Objects.requireNonNull(manager, "manager cannot be null");
    }

    public void addListener(Consumer<ReloadEvent> listener) {
        if (listener != null) {
            listeners.add(listener);
        }
    }

    public synchronized void primeBaseline() {
        bundleFingerprints.clear();
        bundleToExtensionId.clear();
        if (!Files.isDirectory(extensionsDir)) {
            return;
        }
        Map<Path, String> current = scanFingerprints();
        for (Map.Entry<Path, String> entry : current.entrySet()) {
            bundleFingerprints.put(entry.getKey(), entry.getValue());
            String knownId = manager.findExtensionIdByBundleDir(entry.getKey());
            if (knownId != null) {
                bundleToExtensionId.put(entry.getKey(), knownId);
            }
        }
    }

    public synchronized List<ReloadEvent> pollNow() {
        List<ReloadEvent> events = new ArrayList<>();
        Map<Path, String> current = scanFingerprints();

        // 1. Detect deleted bundles
        List<Path> removedDirs = new ArrayList<>();
        for (Path knownDir : bundleFingerprints.keySet()) {
            if (!current.containsKey(knownDir)) {
                removedDirs.add(knownDir);
            }
        }
        for (Path removedDir : removedDirs) {
            bundleFingerprints.remove(removedDir);
            String extId = bundleToExtensionId.remove(removedDir);
            if (extId == null) {
                extId = manager.findExtensionIdByBundleDir(removedDir);
            }
            if (extId != null && manager.stateOf(extId) != null) {
                try {
                    manager.unload(extId);
                    ReloadEvent ev = new ReloadEvent(extId, removedDir, ChangeKind.UNLOADED, "Bundle removed");
                    events.add(ev);
                    emit(ev);
                } catch (RuntimeException ex) {
                    ReloadEvent ev = new ReloadEvent(extId, removedDir, ChangeKind.ERROR, ex.getMessage());
                    events.add(ev);
                    emit(ev);
                }
            }
        }

        // 2. Detect newly added or modified bundles
        for (Map.Entry<Path, String> entry : current.entrySet()) {
            Path dir = entry.getKey();
            String nextFingerprint = entry.getValue();
            String prevFingerprint = bundleFingerprints.get(dir);
            if (prevFingerprint == null) {
                bundleFingerprints.put(dir, nextFingerprint);
                try {
                    var snapshot = manager.loadAndActivate(dir);
                    bundleToExtensionId.put(dir, snapshot.metadata().id());
                    ReloadEvent ev = new ReloadEvent(
                            snapshot.metadata().id(), dir, ChangeKind.LOADED, "Extension loaded");
                    events.add(ev);
                    emit(ev);
                } catch (RuntimeException ex) {
                    ReloadEvent ev = new ReloadEvent(
                            dir.getFileName().toString(), dir, ChangeKind.ERROR, ex.getMessage());
                    events.add(ev);
                    emit(ev);
                }
            } else if (!prevFingerprint.equals(nextFingerprint)) {
                bundleFingerprints.put(dir, nextFingerprint);
                String extId = bundleToExtensionId.get(dir);
                if (extId == null) {
                    extId = manager.findExtensionIdByBundleDir(dir);
                }
                try {
                    if (extId != null && manager.stateOf(extId) != null) {
                        var snapshot = manager.reload(extId);
                        bundleToExtensionId.put(dir, snapshot.metadata().id());
                        ReloadEvent ev = new ReloadEvent(
                                snapshot.metadata().id(), dir, ChangeKind.RELOADED, "Extension reloaded");
                        events.add(ev);
                        emit(ev);
                    } else {
                        var snapshot = manager.loadAndActivate(dir);
                        bundleToExtensionId.put(dir, snapshot.metadata().id());
                        ReloadEvent ev = new ReloadEvent(
                                snapshot.metadata().id(), dir, ChangeKind.LOADED, "Extension loaded");
                        events.add(ev);
                        emit(ev);
                    }
                } catch (RuntimeException ex) {
                    ReloadEvent ev = new ReloadEvent(
                            extId != null ? extId : dir.getFileName().toString(), dir, ChangeKind.ERROR, ex.getMessage());
                    events.add(ev);
                    emit(ev);
                }
            }
        }
        return Collections.unmodifiableList(events);
    }

    public synchronized void start(long pollIntervalMillis) {
        if (!running.compareAndSet(false, true)) {
            return;
        }
        primeBaseline();
        long interval = Math.max(50L, pollIntervalMillis);
        watchThread = new Thread(() -> {
            while (running.get()) {
                try {
                    Thread.sleep(interval);
                    if (!running.get()) {
                        break;
                    }
                    pollNow();
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                } catch (RuntimeException ignored) {
                    // Keep watcher thread alive
                }
            }
        }, "kairo-extension-hot-reloader");
        watchThread.setDaemon(true);
        watchThread.start();
    }

    public synchronized void stop() {
        running.set(false);
        if (watchThread != null) {
            watchThread.interrupt();
            watchThread = null;
        }
    }

    @Override
    public void close() {
        stop();
    }

    private Map<Path, String> scanFingerprints() {
        Map<Path, String> result = new LinkedHashMap<>();
        if (!Files.isDirectory(extensionsDir)) {
            return result;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(extensionsDir)) {
            for (Path candidate : stream) {
                if (Files.isDirectory(candidate) && Files.isRegularFile(candidate.resolve("extension.json"))) {
                    Path norm = candidate.toAbsolutePath().normalize();
                    result.put(norm, computeBundleFingerprint(norm));
                }
            }
        } catch (IOException ignored) {
            return result;
        }
        return result;
    }

    private static String computeBundleFingerprint(Path bundleDir) {
        StringBuilder sb = new StringBuilder();
        appendFileStamp(sb, bundleDir.resolve("extension.json"));
        appendJarStamps(sb, bundleDir);
        Path libDir = bundleDir.resolve("lib");
        if (Files.isDirectory(libDir)) {
            appendJarStamps(sb, libDir);
        }
        return sb.toString();
    }

    private static void appendJarStamps(StringBuilder sb, Path dir) {
        List<Path> jars = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(dir)) {
            for (Path p : stream) {
                if (Files.isRegularFile(p)
                        && p.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".jar")) {
                    jars.add(p);
                }
            }
        } catch (IOException ignored) {
            return;
        }
        jars.sort((a, b) -> a.getFileName().toString().compareTo(b.getFileName().toString()));
        for (Path jar : jars) {
            appendFileStamp(sb, jar);
        }
    }

    private static void appendFileStamp(StringBuilder sb, Path file) {
        try {
            if (Files.isRegularFile(file)) {
                sb.append(file.getFileName())
                        .append(':')
                        .append(Files.getLastModifiedTime(file).toMillis())
                        .append(':')
                        .append(Files.size(file))
                        .append(';');
            }
        } catch (IOException ignored) {
            // Skip unreadable entry
        }
    }

    private void emit(ReloadEvent event) {
        for (Consumer<ReloadEvent> listener : listeners) {
            try {
                listener.accept(event);
            } catch (RuntimeException ignored) {
                // Keep watcher resilient
            }
        }
    }
}
