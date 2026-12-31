package dev.kairo.platform.windows;

import dev.kairo.async.FileOfflineActionStore;
import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.extension.runtime.ExtensionManager;
import dev.kairo.renderer.windows.WindowsNativeEngine;
import dev.kairo.renderer.windows.WindowsRenderEngine;
import dev.kairo.renderer.windows.WindowsRenderer;
import dev.kairo.resources.OverlayResourceLoader;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.dev.KairoDevBridgeServer;
import dev.kairo.xml.XmlDirectoryWatcher;
import dev.kairo.xml.XmlHotReloader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Windows OS host adapter for Kairo applications:
 * - {@link Win32UiScheduler} for UI-thread dispatching
 * - {@link WindowsResourceLoader} + {@link OverlayResourceLoader} for asset & live hot-reload loading
 * - Clipboard, Window, and Persistent Offline Queue capabilities under %LOCALAPPDATA%
 */
public final class WindowsPlatformHost {
    public record HostConfig(
            String appId,
            String windowTitle,
            int widthDip,
            int heightDip,
            Path resourceDir,
            Path offlineDataDir,
            boolean headlessOffscreen,
            boolean createNativeWindow
    ) {
        public static HostConfig defaults(Path resourceDir) {
            return new HostConfig(
                    "kairo-app",
                    "Kairo Desktop",
                    1080,
                    720,
                    resourceDir,
                    null,
                    false,
                    false
            );
        }
    }

    public static final class WindowsClipboardCapability implements CapabilityRegistry.Capability {
        private final AtomicReference<String> inMemoryFallback = new AtomicReference<>("");

        @Override
        public String id() {
            return "clipboard";
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        public void copyText(String text) {
            String safe = text != null ? text : "";
            inMemoryFallback.set(safe);
            WindowsNativeEngine.setClipboardText(safe);
        }

        public String pasteText() {
            String nativeText = WindowsNativeEngine.getClipboardText();
            return nativeText != null ? nativeText : inMemoryFallback.get();
        }
    }

    public static final class WindowsAssetsCapability implements CapabilityRegistry.Capability {
        private final OverlayResourceLoader overlayLoader;
        private final ResourceManager resourceManager;

        public WindowsAssetsCapability(Path resourceDir) {
            this.overlayLoader = new OverlayResourceLoader(new WindowsResourceLoader(resourceDir));
            this.resourceManager = new ResourceManager(this.overlayLoader);
        }

        @Override
        public String id() {
            return "local-assets";
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        public OverlayResourceLoader overlayLoader() {
            return overlayLoader;
        }

        public ResourceManager resourceManager() {
            return resourceManager;
        }
    }

    public static final class WindowsWindowCapability implements CapabilityRegistry.Capability {
        private final WindowsRenderEngine engine;
        private volatile String title;
        private volatile boolean windowActive;

        public WindowsWindowCapability(WindowsRenderEngine engine, String initialTitle) {
            this.engine = engine;
            this.title = initialTitle != null ? initialTitle : "Kairo Desktop";
        }

        @Override
        public String id() {
            return "window";
        }

        @Override
        public boolean isAvailable() {
            return windowActive;
        }

        void markWindowActive(boolean active) {
            this.windowActive = active;
        }

        public void setTitle(String title) {
            this.title = title != null ? title : "";
            engine.setWindowTitle(this.title);
        }

        public String title() {
            return title;
        }

        public float dpiScale() {
            return engine.dpiScale();
        }

        public void close() {
            engine.closeWindow();
        }
    }

    public static final class MountedHost {
        private final WindowsRenderer renderer;
        private final KairoRuntime runtime;
        private final ResourceManager resourceManager;
        private final CapabilityRegistry capabilities;
        private final Win32UiScheduler scheduler;
        private final OverlayResourceLoader overlayLoader;
        private final ExtensionManager extensionManager;
        private final AutoCloseable extensionAttachment;
        private final XmlHotReloader hotReloader = new XmlHotReloader();
        private final AtomicReference<KairoRuntime.HotReloadOutcome> lastHotReloadOutcome = new AtomicReference<>();
        private XmlDirectoryWatcher watcher;

        MountedHost(
                WindowsRenderer renderer,
                KairoRuntime runtime,
                ResourceManager resourceManager,
                CapabilityRegistry capabilities,
                Win32UiScheduler scheduler,
                OverlayResourceLoader overlayLoader,
                ExtensionManager extensionManager,
                AutoCloseable extensionAttachment) {
            this.renderer = renderer;
            this.runtime = runtime;
            this.resourceManager = resourceManager;
            this.capabilities = capabilities;
            this.scheduler = scheduler;
            this.overlayLoader = overlayLoader;
            this.extensionManager = extensionManager;
            this.extensionAttachment = extensionAttachment;
            this.runtime.attachHotReloader(hotReloader, scheduler);
            this.runtime.addHotReloadListener(outcome -> {
                lastHotReloadOutcome.set(outcome);
                if (outcome != null && renderer.renderEngine().nativeEngine().isActive()) {
                    renderer.flushFrame();
                }
            });
        }

        public WindowsRenderer renderer() {
            return renderer;
        }

        public KairoRuntime runtime() {
            return runtime;
        }

        public ResourceManager resourceManager() {
            return resourceManager;
        }

        public CapabilityRegistry capabilities() {
            return capabilities;
        }

        public Win32UiScheduler scheduler() {
            return scheduler;
        }

        public OverlayResourceLoader overlayLoader() {
            return overlayLoader;
        }

        public ExtensionManager extensionManager() {
            return extensionManager;
        }

        public XmlHotReloader hotReloader() {
            return hotReloader;
        }

        public KairoRuntime.HotReloadOutcome lastHotReloadOutcome() {
            return lastHotReloadOutcome.get();
        }

        public synchronized int enableLiveWatch(Path projectOrResDir) throws IOException {
            if (projectOrResDir == null) {
                return 0;
            }
            Path resolved = KairoDevBridgeServer.resolveWatchRoot(projectOrResDir);
            if (!Files.isDirectory(resolved)) {
                resolved = projectOrResDir.toAbsolutePath().normalize();
            }
            if (!Files.isDirectory(resolved)) {
                return 0;
            }
            if (watcher != null) {
                watcher.close();
            }
            watcher = new XmlDirectoryWatcher(resolved, hotReloader);
            int tracked = watcher.primeBaseline();
            watcher.start();
            return tracked;
        }

        public synchronized void disableLiveWatch() {
            if (watcher != null) {
                watcher.close();
                watcher = null;
            }
        }

        public void destroy() {
            disableLiveWatch();
            runtime.destroy();
            if (extensionAttachment != null) {
                try {
                    extensionAttachment.close();
                } catch (Exception ignored) {
                    // Best-effort extension listener cleanup during shutdown
                }
            }
            if (extensionManager != null) {
                try {
                    extensionManager.shutdownAll();
                } catch (RuntimeException ignored) {
                    // Best-effort extension teardown during shutdown
                }
            }
            renderer.destroy();
            scheduler.close();
        }
    }

    public static Path resolveAppDataDir(String appId) {
        String safeAppId = (appId == null || appId.trim().isEmpty())
                ? "kairo-app"
                : appId.trim().replaceAll("[^a-zA-Z0-9._-]", "-");
        String localAppData = System.getenv("LOCALAPPDATA");
        if (localAppData != null && !localAppData.trim().isEmpty()) {
            return java.nio.file.Paths.get(localAppData.trim()).resolve("Kairo").resolve(safeAppId);
        }
        String userHome = System.getProperty("user.home");
        if (userHome != null && !userHome.trim().isEmpty()) {
            return java.nio.file.Paths.get(userHome).resolve(".kairo").resolve(safeAppId);
        }
        return java.nio.file.Paths.get(System.getProperty("java.io.tmpdir", ".")).resolve("kairo").resolve(safeAppId);
    }

    public MountedHost bootstrap(ComponentRegistry registry, HostConfig config) {
        Objects.requireNonNull(registry, "registry cannot be null");
        HostConfig safeConfig = config != null ? config : HostConfig.defaults(null);

        Win32UiScheduler scheduler = Win32UiScheduler.install();
        CapabilityRegistry capabilities = new CapabilityRegistry();
        capabilities.register(new WindowsClipboardCapability());

        WindowsAssetsCapability assetsCap = new WindowsAssetsCapability(safeConfig.resourceDir());
        capabilities.register(assetsCap);

        WindowsRenderer renderer = new WindowsRenderer(assetsCap.resourceManager());
        WindowsRenderEngine renderEngine = renderer.renderEngine();
        WindowsWindowCapability windowCap = new WindowsWindowCapability(renderEngine, safeConfig.windowTitle());
        capabilities.register(windowCap);

        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setResourceManager(assetsCap.resourceManager());

        ExtensionManager extensionManager = new ExtensionManager(registry, capabilities);
        try {
            extensionManager.discoverClasspath();
            extensionManager.validateAll();
            extensionManager.loadAll();
            extensionManager.initializeAll();
            extensionManager.activateAll();
        } catch (RuntimeException ex) {
            System.err.println("[KairoWindows] Classpath extension activation skipped: " + ex.getMessage());
        }
        AutoCloseable extensionAttachment = extensionManager.attachRuntime(runtime);

        scheduler.bindCurrentThreadAsUiThread(renderEngine::postUiSignal);
        renderEngine.setHostCallbacks(new WindowsRenderEngine.WindowHostCallbacks() {
            @Override
            public void onResize(int widthDip, int heightDip, float dpiScale) {
                runtime.updateViewport(dev.kairo.layout.LayoutConstraints.fixed(widthDip, heightDip));
                runtime.updateTheme(buildDesktopTokens(dpiScale));
                renderer.flushFrame();
            }

            @Override
            public void onUiSignal() {
                scheduler.drainPending();
                renderer.flushFrame();
            }

            @Override
            public void onCloseRequested() {
                windowCap.markWindowActive(false);
            }
        });

        if (safeConfig.createNativeWindow() && WindowsNativeEngine.isNativeLibraryLoaded()) {
            boolean created = renderEngine.createWindow(
                    safeConfig.windowTitle(),
                    safeConfig.widthDip(),
                    safeConfig.heightDip(),
                    safeConfig.headlessOffscreen()
            );
            windowCap.markWindowActive(created);
        }

        Path dataDir = safeConfig.offlineDataDir() != null
                ? safeConfig.offlineDataDir()
                : resolveAppDataDir(safeConfig.appId());
        if (dataDir != null) {
            try {
                Files.createDirectories(dataDir);
                Path storePath = dataDir.resolve("kairo-offline-queue.dat");
                runtime.setOfflineSyncQueue(new OfflineSyncQueue(new FileOfflineActionStore(storePath)));
            } catch (IOException ignored) {
                // Keep default in-memory offline queue when filesystem path is read-only
            }
        }

        return new MountedHost(
                renderer,
                runtime,
                assetsCap.resourceManager(),
                capabilities,
                scheduler,
                assetsCap.overlayLoader(),
                extensionManager,
                extensionAttachment
        );
    }

    static java.util.Map<String, String> buildDesktopTokens(float dpiScale) {
        // Direct2D/DirectWrite and window viewport bounds already operate in DIPs (96 * dpiScale);
        // multiplying layout tokens by dpiScale double-scales spacing/paddings and overflows the viewport.
        float scale = 1.0f;
        java.util.Map<String, String> tokens = new java.util.LinkedHashMap<>();
        tokens.put("spacing.xxs", px(4, scale));
        tokens.put("spacing.xs", px(6, scale));
        tokens.put("spacing.sm", px(10, scale));
        tokens.put("spacing.md", px(14, scale));
        tokens.put("spacing.lg", px(20, scale));
        tokens.put("radius.xs", px(6, scale));
        tokens.put("radius.sm", px(10, scale));
        tokens.put("radius.md", px(14, scale));
        tokens.put("radius.lg", px(16, scale));
        tokens.put("border.thin", "1px");
        tokens.put("drawer.width", px(264, scale));
        tokens.put("fab.size", px(46, scale));
        tokens.put("fab.offsetBottom", px(72, scale));
        tokens.put("logo.size", px(28, scale));
        tokens.put("login.maxW", px(420, scale));
        tokens.put("login.topOffset", px(48, scale));
        tokens.put("avatar.sm", px(30, scale));
        tokens.put("avatar.md", px(38, scale));
        tokens.put("avatar.lg", px(48, scale));
        tokens.put("progress.height", px(5, scale));
        tokens.put("topbar.padV", px(10, scale));
        tokens.put("navbar.padV", px(8, scale));
        tokens.put("btn.padV", px(10, scale));
        tokens.put("btn.padH", px(14, scale));
        tokens.put("btn.smPadV", px(6, scale));
        tokens.put("btn.smPadH", px(10, scale));
        tokens.put("input.padV", px(10, scale));
        tokens.put("input.padH", px(12, scale));
        tokens.put("textarea.minH", px(76, scale));
        return tokens;
    }

    private static String px(int base, float scale) {
        return Math.round(base * scale) + "px";
    }
}
