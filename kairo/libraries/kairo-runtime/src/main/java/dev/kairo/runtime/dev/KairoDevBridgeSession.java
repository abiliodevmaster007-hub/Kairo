package dev.kairo.runtime.dev;

import dev.kairo.core.Diagnostic;
import dev.kairo.core.SourceLocation;
import dev.kairo.lifecycle.Disposable;
import dev.kairo.resources.OverlayResourceLoader;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.state.UiScheduler;
import dev.kairo.xml.XmlHotReloader;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Coordinates mutable dev resource overrides, cache invalidation, UI-thread dispatch,
 * KairoRuntime hot reload, and live diagnostic surfacing for Android debug sessions.
 */
public final class KairoDevBridgeSession implements Disposable {
    public interface DiagnosticObserver {
        void onReloadApplied(String targetPath);

        void onReloadFailed(DevBridgeProtocol.ReloadResultMessage failure);
    }

    private final KairoRuntime runtime;
    private final OverlayResourceLoader overlayLoader;
    private final ResourceManager resourceManager;
    private final UiScheduler uiScheduler;
    private final XmlHotReloader hotReloader;
    private final CopyOnWriteArrayList<DiagnosticObserver> diagnosticObservers = new CopyOnWriteArrayList<>();
    private final Disposable outcomeSubscription;
    private final AtomicBoolean disposed = new AtomicBoolean(false);

    private volatile DevBridgeProtocol.ReloadResultMessage lastFailure;

    public KairoDevBridgeSession(
            KairoRuntime runtime,
            OverlayResourceLoader overlayLoader,
            ResourceManager resourceManager,
            UiScheduler uiScheduler) {
        this(runtime, overlayLoader, resourceManager, uiScheduler, new XmlHotReloader());
    }

    public KairoDevBridgeSession(
            KairoRuntime runtime,
            OverlayResourceLoader overlayLoader,
            ResourceManager resourceManager,
            UiScheduler uiScheduler,
            XmlHotReloader hotReloader) {
        this.runtime = Objects.requireNonNull(runtime, "runtime cannot be null");
        this.overlayLoader = Objects.requireNonNull(overlayLoader, "overlayLoader cannot be null");
        this.resourceManager = Objects.requireNonNull(resourceManager, "resourceManager cannot be null");
        this.uiScheduler = uiScheduler != null ? uiScheduler : UiScheduler.IMMEDIATE;
        this.hotReloader = Objects.requireNonNull(hotReloader, "hotReloader cannot be null");
        this.runtime.attachHotReloader(this.hotReloader, this.uiScheduler);
        this.outcomeSubscription = this.runtime.addHotReloadListener(this::handleOutcome);
    }

    public XmlHotReloader hotReloader() {
        return hotReloader;
    }

    public OverlayResourceLoader overlayLoader() {
        return overlayLoader;
    }

    public DevBridgeProtocol.ReloadResultMessage lastFailure() {
        return lastFailure;
    }

    public Disposable addDiagnosticObserver(DiagnosticObserver observer) {
        if (observer == null) {
            return () -> {};
        }
        diagnosticObservers.add(observer);
        return () -> diagnosticObservers.remove(observer);
    }

    public List<DevBridgeProtocol.ReloadResultMessage> applyBaseline(Map<String, String> rawFiles) {
        if (disposed.get() || runtime.state() == KairoRuntime.RuntimeState.DISPOSED) {
            return List.of();
        }
        Map<String, String> sanitized = sanitizeFileMap(rawFiles);
        List<DevBridgeProtocol.ReloadResultMessage> results = new ArrayList<>();
        runOnUiThreadSync(() -> {
            if (disposed.get() || runtime.state() == KairoRuntime.RuntimeState.DISPOSED) {
                return;
            }
            overlayLoader.replaceAllTextOverrides(sanitized);
            resourceManager.clearCache();

            // Apply stylesheets and routes before screens so screens mount/recompute with latest definitions.
            List<Map.Entry<String, String>> ordered = orderBaselineEntries(sanitized);
            for (Map.Entry<String, String> entry : ordered) {
                String key = entry.getKey();
                String content = entry.getValue();
                Optional<ResourceManager.LocalResource> fallback = overlayLoader.loadFromFallbackOnly(key);
                boolean differsFromFallback = !fallback.isPresent()
                        || !Objects.equals(fallback.get().asUtf8String(), content);
                if (differsFromFallback) {
                    DevBridgeProtocol.ReloadResultMessage res = applySingleChangedOnUiThread(key, content, false);
                    if (res != null) {
                        results.add(res);
                    }
                } else {
                    hotReloader.reloadResource(key, content);
                }
            }
        });
        return results;
    }

    public DevBridgeProtocol.ReloadResultMessage applyResourceChanged(String rawPath, String content) {
        if (disposed.get() || runtime.state() == KairoRuntime.RuntimeState.DISPOSED) {
            return new DevBridgeProtocol.ReloadResultMessage(false, rawPath, "Dev bridge disposed", List.of());
        }
        final String canonical;
        try {
            canonical = OverlayResourceLoader.canonicalKey(rawPath);
        } catch (RuntimeException ex) {
            DevBridgeProtocol.ReloadResultMessage rejected = new DevBridgeProtocol.ReloadResultMessage(
                    false,
                    String.valueOf(rawPath),
                    ex.getMessage(),
                    List.of(new DevBridgeProtocol.DiagnosticEntry("RES_FORBIDDEN_PATH", "ERROR", String.valueOf(rawPath), 0, 0, ex.getMessage()))
            );
            notifyFailure(rejected);
            return rejected;
        }

        AtomicReference<DevBridgeProtocol.ReloadResultMessage> ref = new AtomicReference<>();
        runOnUiThreadSync(() -> {
            if (disposed.get() || runtime.state() == KairoRuntime.RuntimeState.DISPOSED) {
                ref.set(new DevBridgeProtocol.ReloadResultMessage(false, canonical, "Dev bridge disposed", List.of()));
                return;
            }
            ref.set(applySingleChangedOnUiThread(canonical, content != null ? content : "", true));
        });
        return ref.get();
    }

    public DevBridgeProtocol.ReloadResultMessage applyResourceDeleted(String rawPath) {
        if (disposed.get() || runtime.state() == KairoRuntime.RuntimeState.DISPOSED) {
            return new DevBridgeProtocol.ReloadResultMessage(false, rawPath, "Dev bridge disposed", List.of());
        }
        final String canonical;
        try {
            canonical = OverlayResourceLoader.canonicalKey(rawPath);
        } catch (RuntimeException ex) {
            return new DevBridgeProtocol.ReloadResultMessage(false, String.valueOf(rawPath), ex.getMessage(), List.of());
        }

        AtomicReference<DevBridgeProtocol.ReloadResultMessage> ref = new AtomicReference<>();
        runOnUiThreadSync(() -> {
            if (disposed.get() || runtime.state() == KairoRuntime.RuntimeState.DISPOSED) {
                ref.set(new DevBridgeProtocol.ReloadResultMessage(false, canonical, "Dev bridge disposed", List.of()));
                return;
            }
            overlayLoader.removeOverride(canonical);
            resourceManager.invalidateVariants(canonical);
            hotReloader.deleteResource(canonical);
            DevBridgeProtocol.ReloadResultMessage ok =
                    new DevBridgeProtocol.ReloadResultMessage(true, canonical, "", List.of());
            ref.set(ok);
        });
        return ref.get();
    }

    private DevBridgeProtocol.ReloadResultMessage applySingleChangedOnUiThread(
            String canonical,
            String content,
            boolean updateOverlayIfValid) {
        XmlHotReloader.ResourceKind kind = XmlHotReloader.classifyResource(canonical);
        if (kind == XmlHotReloader.ResourceKind.UNKNOWN) {
            if (updateOverlayIfValid) {
                overlayLoader.putOverrideText(canonical, content);
            }
            resourceManager.invalidateVariants(canonical);
            return new DevBridgeProtocol.ReloadResultMessage(true, canonical, "", List.of());
        }

        byte[] previousBytes = null;
        boolean hadPreviousOverride = false;
        if (updateOverlayIfValid) {
            Optional<ResourceManager.LocalResource> existing = resourceManager.resolve(canonical);
            hadPreviousOverride = overlayLoader.hasOverride(canonical);
            if (existing.isPresent()) {
                previousBytes = existing.get().copyBytes();
            }
            overlayLoader.putOverrideText(canonical, content);
            resourceManager.invalidateVariants(canonical);
        }

        AtomicReference<KairoRuntime.HotReloadOutcome> runtimeOutcome = new AtomicReference<>();
        Disposable capture = runtime.addHotReloadListener(runtimeOutcome::set);
        try {
            if (kind == XmlHotReloader.ResourceKind.XML) {
                var parsed = hotReloader.reload(canonical, content);
                if (parsed != null && parsed.diagnostics().hasErrors()) {
                    restoreOverrideIfRejected(canonical, hadPreviousOverride, previousBytes, updateOverlayIfValid);
                    DevBridgeProtocol.ReloadResultMessage failed = toFailureMessage(
                            canonical,
                            firstErrorMessage(parsed.diagnostics()),
                            parsed.diagnostics()
                    );
                    notifyFailure(failed);
                    return failed;
                }
            } else {
                hotReloader.reloadStylesheet(canonical, content);
            }
        } finally {
            capture.dispose();
        }

        KairoRuntime.HotReloadOutcome outcome = runtimeOutcome.get();
        if (outcome != null && !outcome.applied()) {
            restoreOverrideIfRejected(canonical, hadPreviousOverride, previousBytes, updateOverlayIfValid);
            DevBridgeProtocol.ReloadResultMessage failed = toFailureMessage(
                    outcome.targetPath(),
                    outcome.errorMessage(),
                    outcome.diagnostics()
            );
            notifyFailure(failed);
            return failed;
        }

        this.lastFailure = null;
        return new DevBridgeProtocol.ReloadResultMessage(true, canonical, "", List.of());
    }

    private void restoreOverrideIfRejected(
            String canonical,
            boolean hadPreviousOverride,
            byte[] previousBytes,
            boolean manageOverlay) {
        if (!manageOverlay) {
            return;
        }
        if (hadPreviousOverride && previousBytes != null) {
            overlayLoader.putOverride(canonical, previousBytes);
        } else {
            overlayLoader.removeOverride(canonical);
        }
        resourceManager.invalidateVariants(canonical);
    }

    private void handleOutcome(KairoRuntime.HotReloadOutcome outcome) {
        if (outcome == null || disposed.get()) {
            return;
        }
        if (outcome.applied()) {
            lastFailure = null;
            for (DiagnosticObserver obs : diagnosticObservers) {
                obs.onReloadApplied(outcome.targetPath());
            }
        } else {
            DevBridgeProtocol.ReloadResultMessage failure = toFailureMessage(
                    outcome.targetPath(),
                    outcome.errorMessage(),
                    outcome.diagnostics()
            );
            notifyFailure(failure);
        }
    }

    private void notifyFailure(DevBridgeProtocol.ReloadResultMessage failure) {
        this.lastFailure = failure;
        for (DiagnosticObserver obs : diagnosticObservers) {
            obs.onReloadFailed(failure);
        }
    }

    private void runOnUiThreadSync(Runnable task) {
        if (uiScheduler.isUiThread()) {
            task.run();
            return;
        }
        CountDownLatch latch = new CountDownLatch(1);
        AtomicReference<Throwable> errorRef = new AtomicReference<>();
        uiScheduler.execute(() -> {
            try {
                task.run();
            } catch (Throwable ex) {
                errorRef.set(ex);
            } finally {
                latch.countDown();
            }
        });
        try {
            latch.await(10L, TimeUnit.SECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
        if (errorRef.get() instanceof RuntimeException re) {
            throw re;
        }
    }

    private static Map<String, String> sanitizeFileMap(Map<String, String> rawFiles) {
        Map<String, String> clean = new LinkedHashMap<>();
        if (rawFiles == null) {
            return clean;
        }
        for (Map.Entry<String, String> entry : rawFiles.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) {
                continue;
            }
            try {
                clean.put(OverlayResourceLoader.canonicalKey(entry.getKey()), entry.getValue());
            } catch (RuntimeException ignored) {
                // Skip invalid paths silently in baseline payload
            }
        }
        return clean;
    }

    private static List<Map.Entry<String, String>> orderBaselineEntries(Map<String, String> files) {
        List<Map.Entry<String, String>> styles = new ArrayList<>();
        List<Map.Entry<String, String>> routes = new ArrayList<>();
        List<Map.Entry<String, String>> xmls = new ArrayList<>();
        List<Map.Entry<String, String>> others = new ArrayList<>();
        for (Map.Entry<String, String> e : files.entrySet()) {
            String key = e.getKey();
            XmlHotReloader.ResourceKind kind = XmlHotReloader.classifyResource(key);
            if (kind == XmlHotReloader.ResourceKind.STYLESHEET) {
                styles.add(e);
            } else if ("routes.xml".equals(key)) {
                routes.add(e);
            } else if (kind == XmlHotReloader.ResourceKind.XML) {
                xmls.add(e);
            } else {
                others.add(e);
            }
        }
        List<Map.Entry<String, String>> ordered = new ArrayList<>(files.size());
        ordered.addAll(styles);
        ordered.addAll(routes);
        ordered.addAll(xmls);
        ordered.addAll(others);
        return ordered;
    }

    private static DevBridgeProtocol.ReloadResultMessage toFailureMessage(
            String targetPath,
            String errorMessage,
            Diagnostic.Bag diagnostics) {
        List<DevBridgeProtocol.DiagnosticEntry> list = new ArrayList<>();
        if (diagnostics != null) {
            for (Diagnostic d : diagnostics.all()) {
                SourceLocation loc = d.location();
                list.add(new DevBridgeProtocol.DiagnosticEntry(
                        d.code(),
                        d.severity().name(),
                        loc != null ? loc.file() : targetPath,
                        loc != null ? loc.line() : 0,
                        loc != null ? loc.column() : 0,
                        d.message()
                ));
            }
        }
        String effectiveMsg = (errorMessage != null && !errorMessage.trim().isEmpty())
                ? errorMessage
                : "Hot reload failed for " + targetPath;
        return new DevBridgeProtocol.ReloadResultMessage(false, targetPath, effectiveMsg, list);
    }

    private static String firstErrorMessage(Diagnostic.Bag diagnostics) {
        if (diagnostics == null) {
            return "Hot reload validation failed";
        }
        for (Diagnostic d : diagnostics.all()) {
            if (d.severity() == Diagnostic.Severity.ERROR) {
                return d.toString();
            }
        }
        return "Hot reload validation failed";
    }

    @Override
    public void dispose() {
        if (!disposed.compareAndSet(false, true)) {
            return;
        }
        outcomeSubscription.dispose();
        diagnosticObservers.clear();
        overlayLoader.clearOverrides();
        resourceManager.clearCache();
    }
}
