package dev.kairo.platform.ios;

import dev.kairo.api.extension.ExtensionTrustPolicy;
import dev.kairo.async.FileOfflineActionStore;
import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.extension.runtime.ExtensionManager;
import dev.kairo.extension.runtime.StaticExtensionRegistry;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.renderer.ios.IosNativeBridge;
import dev.kairo.renderer.ios.IosSkiaRenderer;
import dev.kairo.renderer.ios.MetalSkiaBackend;
import dev.kairo.resources.OverlayResourceLoader;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.introspection.StaticModelMetadataRegistry;
import dev.kairo.runtime.introspection.UIModelIntrospector;
import dev.kairo.state.ConcurrencyPolicy;
import dev.kairo.state.KairoRuntimeEnvironment;
import dev.kairo.state.ReactiveErrorHandler;
import dev.kairo.xml.XmlHotReloader;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;

/**
 * iOS 16+ ({@code iPhone} & {@code iPad}) host adapter integrating:
 * <ul>
 *   <li>Scene-isolated {@link KairoRuntimeEnvironment} (Phase A) for iPad multi-window safety</li>
 *   <li>Explicit {@code Origin.PLATFORM} capability ownership (Phase B)</li>
 *   <li>Reflection-free {@link StaticModelMetadataRegistry} (Phase C)</li>
 *   <li>Hardware-accelerated {@link MetalSkiaBackend} &amp; {@link IosSkiaRenderer} (Phase D)</li>
 *   <li>AOT-safe {@link StaticExtensionRegistry} activation (zero dynamic JAR loading)</li>
 *   <li>Debug-only {@link IosDevBridgeCapability} live XML/KCSS overlay reload</li>
 * </ul>
 */
public final class IosPlatformHost {
    public record SceneConfig(
            String sceneId,
            String appId,
            Path bundleResourceDir,
            Path appSupportDir,
            Object metalLayerHandle,
            IosTraits initialTraits,
            StaticExtensionRegistry staticExtensions,
            StaticModelMetadataRegistry metadataRegistry,
            ExtensionTrustPolicy extensionTrustPolicy,
            boolean debugBuild
    ) {
        public static SceneConfig defaults(String appId, Path bundleResourceDir) {
            return new SceneConfig(
                    "default-scene",
                    appId != null && !appId.trim().isEmpty() ? appId.trim() : "dev.kairo.ios",
                    bundleResourceDir,
                    null,
                    null,
                    IosTraits.defaultPhone(),
                    new StaticExtensionRegistry(),
                    null,
                    ExtensionTrustPolicy.STRICT,
                    false
            );
        }
    }

    public static final class IosClipboardCapability implements CapabilityRegistry.Capability {
        @Override public String id() { return "clipboard"; }
        @Override public boolean isAvailable() { return true; }
        public void copyText(String text) { IosNativeBridge.driver().setClipboardText(text != null ? text : ""); }
        public String pasteText() {
            String value = IosNativeBridge.driver().getClipboardText();
            return value != null ? value : "";
        }
    }

    public static final class IosHapticsCapability implements CapabilityRegistry.Capability {
        @Override public String id() { return "haptics"; }
        @Override public boolean isAvailable() { return IosNativeBridge.isNativeAccelerated(); }
        public void impact(String style) { IosNativeBridge.driver().triggerHaptic(style != null ? style : "medium"); }
        public void selection() { IosNativeBridge.driver().triggerHaptic("selection"); }
        public void notification(String type) { IosNativeBridge.driver().triggerHaptic(type != null ? type : "success"); }
    }

    public static final class IosShareCapability implements CapabilityRegistry.Capability {
        @Override public String id() { return "share"; }
        @Override public boolean isAvailable() { return true; }
        public void shareText(String text, String subject) {
            IosNativeBridge.driver().presentShareSheet(text != null ? text : "", subject != null ? subject : "");
        }
    }

    public static final class IosDeepLinkCapability implements CapabilityRegistry.Capability {
        private final AtomicReference<String> lastIncomingUrl = new AtomicReference<>("");

        @Override public String id() { return "deep-links"; }
        @Override public boolean isAvailable() { return true; }
        public void openUrl(String url) {
            if (url != null && !url.trim().isEmpty()) {
                IosNativeBridge.driver().openUrl(url.trim());
            }
        }
        public void recordIncomingUrl(String url) {
            lastIncomingUrl.set(url != null ? url.trim() : "");
        }
        public String lastIncomingUrl() {
            return lastIncomingUrl.get();
        }
    }

    public static final class IosAssetsCapability implements CapabilityRegistry.Capability {
        private final OverlayResourceLoader overlayLoader;
        private final ResourceManager resourceManager;

        public IosAssetsCapability(Path bundleResourceDir) {
            this.overlayLoader = new OverlayResourceLoader(new IosResourceLoader(bundleResourceDir));
            this.resourceManager = new ResourceManager(this.overlayLoader);
        }

        @Override public String id() { return "local-assets"; }
        @Override public boolean isAvailable() { return true; }
        public OverlayResourceLoader overlayLoader() { return overlayLoader; }
        public ResourceManager resourceManager() { return resourceManager; }
    }

    public static final class IosTraitsCapability implements CapabilityRegistry.Capability {
        private final AtomicReference<IosTraits> current;

        public IosTraitsCapability(IosTraits initial) {
            this.current = new AtomicReference<>(initial != null ? initial : IosTraits.defaultPhone());
        }

        @Override public String id() { return "traits"; }
        @Override public boolean isAvailable() { return true; }
        public IosTraits current() { return current.get(); }
        void update(IosTraits next) {
            if (next != null) {
                current.set(next);
            }
        }
    }

    public static final class IosWindowCapability implements CapabilityRegistry.Capability {
        private final String sceneId;
        private final MetalSkiaBackend backend;
        private volatile boolean active = true;

        public IosWindowCapability(String sceneId, MetalSkiaBackend backend) {
            this.sceneId = sceneId;
            this.backend = backend;
        }

        @Override public String id() { return "window"; }
        @Override public boolean isAvailable() { return active; }
        public String sceneId() { return sceneId; }
        public float scaleFactor() { return backend.scaleFactor(); }
        void setActive(boolean active) { this.active = active; }
    }

    public static final class MountedScene {
        private final String sceneId;
        private final IosSkiaRenderer renderer;
        private final KairoRuntime runtime;
        private final KairoRuntimeEnvironment environment;
        private final ResourceManager resourceManager;
        private final CapabilityRegistry capabilities;
        private final IosMainScheduler scheduler;
        private final OverlayResourceLoader overlayLoader;
        private final ExtensionManager extensionManager;
        private final AutoCloseable extensionAttachment;
        private final IosTraitsCapability traitsCapability;
        private final IosWindowCapability windowCapability;
        private final IosDeepLinkCapability deepLinkCapability;
        private final IosDevBridgeCapability devBridgeCapability;
        private final XmlHotReloader hotReloader;
        private final AtomicReference<KairoRuntime.HotReloadOutcome> lastHotReloadOutcome = new AtomicReference<>();

        MountedScene(
                String sceneId,
                IosSkiaRenderer renderer,
                KairoRuntime runtime,
                KairoRuntimeEnvironment environment,
                ResourceManager resourceManager,
                CapabilityRegistry capabilities,
                IosMainScheduler scheduler,
                OverlayResourceLoader overlayLoader,
                ExtensionManager extensionManager,
                AutoCloseable extensionAttachment,
                IosTraitsCapability traitsCapability,
                IosWindowCapability windowCapability,
                IosDeepLinkCapability deepLinkCapability,
                IosDevBridgeCapability devBridgeCapability,
                XmlHotReloader hotReloader) {
            this.sceneId = sceneId;
            this.renderer = renderer;
            this.runtime = runtime;
            this.environment = environment;
            this.resourceManager = resourceManager;
            this.capabilities = capabilities;
            this.scheduler = scheduler;
            this.overlayLoader = overlayLoader;
            this.extensionManager = extensionManager;
            this.extensionAttachment = extensionAttachment;
            this.traitsCapability = traitsCapability;
            this.windowCapability = windowCapability;
            this.deepLinkCapability = deepLinkCapability;
            this.devBridgeCapability = devBridgeCapability;
            this.hotReloader = hotReloader != null ? hotReloader : new XmlHotReloader();
            this.runtime.attachHotReloader(this.hotReloader, scheduler);
            this.runtime.addHotReloadListener(outcome -> {
                lastHotReloadOutcome.set(outcome);
                if (outcome != null) {
                    renderer.flushFrame();
                }
            });
        }

        public String sceneId() { return sceneId; }
        public IosSkiaRenderer renderer() { return renderer; }
        public MetalSkiaBackend backend() { return renderer.backend(); }
        public KairoRuntime runtime() { return runtime; }
        public KairoRuntimeEnvironment environment() { return environment; }
        public ResourceManager resourceManager() { return resourceManager; }
        public CapabilityRegistry capabilities() { return capabilities; }
        public IosMainScheduler scheduler() { return scheduler; }
        public OverlayResourceLoader overlayLoader() { return overlayLoader; }
        public ExtensionManager extensionManager() { return extensionManager; }
        public IosTraits traits() { return traitsCapability.current(); }
        public IosDeepLinkCapability deepLinks() { return deepLinkCapability; }
        public IosDevBridgeCapability devBridge() { return devBridgeCapability; }
        public KairoRuntime.HotReloadOutcome lastHotReloadOutcome() { return lastHotReloadOutcome.get(); }

        public void updateTraits(IosTraits nextTraits) {
            if (nextTraits == null) {
                return;
            }
            traitsCapability.update(nextTraits);
            int widthPx = Math.max(1, (int) Math.round(nextTraits.viewportWidthPt() * nextTraits.scaleFactor()));
            int heightPx = Math.max(1, (int) Math.round(nextTraits.viewportHeightPt() * nextTraits.scaleFactor()));
            renderer.backend().resizeSurface(widthPx, heightPx, nextTraits.scaleFactor());
            renderer.backend().setAccessibilityEnabled(nextTraits.voiceOverEnabled());
            runtime.updateViewport(LayoutConstraints.fixed(nextTraits.viewportWidthPt(), nextTraits.viewportHeightPt()));
            runtime.updateTheme(nextTraits.toThemeTokens());
            renderer.flushFrame();
        }

        public void updateKeyboardHeight(double keyboardHeightPt) {
            updateTraits(traitsCapability.current().withKeyboardHeight(keyboardHeightPt));
        }

        public void onEnterBackground() {
            windowCapability.setActive(false);
            renderer.backend().handleMemoryWarning();
        }

        public void onBecomeActive() {
            windowCapability.setActive(true);
            renderer.flushFrame();
        }

        public void onMemoryWarning() {
            renderer.backend().handleMemoryWarning();
        }

        public void onIncomingUrl(String url) {
            deepLinkCapability.recordIncomingUrl(url);
        }

        public void onDisplayLinkTick() {
            scheduler.drainPending();
            renderer.flushFrame();
        }

        public void destroy() {
            windowCapability.setActive(false);
            if (devBridgeCapability != null) {
                devBridgeCapability.close();
            }
            runtime.destroy();
            if (extensionAttachment != null) {
                try {
                    extensionAttachment.close();
                } catch (Exception ignored) {
                    // Best-effort cleanup
                }
            }
            if (extensionManager != null) {
                try {
                    extensionManager.shutdownAll();
                } catch (RuntimeException ignored) {
                    // Best-effort teardown
                }
            }
            renderer.destroy();
            scheduler.close();
        }
    }

    public static Path resolveAppSupportDir(String appId) {
        String safeAppId = (appId == null || appId.trim().isEmpty())
                ? "kairo-ios-app"
                : appId.trim().replaceAll("[^a-zA-Z0-9._-]", "-");
        String userHome = System.getProperty("user.home", ".");
        Path macOrIos = Paths.get(userHome, "Library", "Application Support", "Kairo", safeAppId);
        if (Files.exists(Paths.get(userHome, "Library"))) {
            return macOrIos;
        }
        return Paths.get(userHome, ".kairo", "ios", safeAppId);
    }

    public MountedScene bootstrapScene(ComponentRegistry registry, SceneConfig config) {
        Objects.requireNonNull(registry, "registry cannot be null");
        SceneConfig safeConfig = config != null ? config : SceneConfig.defaults("dev.kairo.ios", null);

        if (safeConfig.metadataRegistry() != null) {
            UIModelIntrospector.registerProvider(safeConfig.metadataRegistry());
        }

        IosMainScheduler scheduler = new IosMainScheduler();
        KairoRuntimeEnvironment environment = KairoRuntimeEnvironment.builder()
                .uiScheduler(scheduler)
                .concurrencyPolicy(ConcurrencyPolicy.DISPATCH_TO_UI)
                .errorHandler(ReactiveErrorHandler.PRINT_STDERR)
                .build();

        CapabilityRegistry capabilities = new CapabilityRegistry();
        IosAssetsCapability assetsCap = new IosAssetsCapability(safeConfig.bundleResourceDir());
        IosTraits initialTraits = safeConfig.initialTraits() != null ? safeConfig.initialTraits() : IosTraits.defaultPhone();
        IosTraitsCapability traitsCap = new IosTraitsCapability(initialTraits);
        IosDeepLinkCapability deepLinkCap = new IosDeepLinkCapability();

        IosSkiaRenderer renderer = new IosSkiaRenderer(assetsCap.resourceManager());
        MetalSkiaBackend backend = renderer.backend();
        int widthPx = Math.max(1, (int) Math.round(initialTraits.viewportWidthPt() * initialTraits.scaleFactor()));
        int heightPx = Math.max(1, (int) Math.round(initialTraits.viewportHeightPt() * initialTraits.scaleFactor()));
        backend.initializeSurface(safeConfig.metalLayerHandle(), widthPx, heightPx, initialTraits.scaleFactor());
        backend.setAccessibilityEnabled(initialTraits.voiceOverEnabled());

        IosWindowCapability windowCap = new IosWindowCapability(safeConfig.sceneId(), backend);

        // Register all OS capabilities under Origin.PLATFORM so extensions cannot overwrite them
        capabilities.registerPlatform(new IosClipboardCapability());
        capabilities.registerPlatform(new IosHapticsCapability());
        capabilities.registerPlatform(new IosShareCapability());
        capabilities.registerPlatform(deepLinkCap);
        capabilities.registerPlatform(assetsCap);
        capabilities.registerPlatform(traitsCap);
        capabilities.registerPlatform(windowCap);

        KairoRuntime runtime = new KairoRuntime(registry, renderer, environment);
        runtime.setResourceManager(assetsCap.resourceManager());
        runtime.updateViewport(LayoutConstraints.fixed(initialTraits.viewportWidthPt(), initialTraits.viewportHeightPt()));
        runtime.updateTheme(initialTraits.toThemeTokens());

        ExtensionTrustPolicy policy = safeConfig.extensionTrustPolicy() != null
                ? safeConfig.extensionTrustPolicy()
                : ExtensionTrustPolicy.STRICT;
        ExtensionManager extensionManager = new ExtensionManager(registry, capabilities, policy);
        if (safeConfig.staticExtensions() != null && safeConfig.staticExtensions().size() > 0) {
            extensionManager.discoverStatic(safeConfig.staticExtensions());
            extensionManager.validateAll();
            extensionManager.loadAll();
            extensionManager.initializeAll();
            extensionManager.activateAll();
        }
        AutoCloseable extensionAttachment = extensionManager.attachRuntime(runtime);

        Path dataDir = safeConfig.appSupportDir() != null
                ? safeConfig.appSupportDir()
                : resolveAppSupportDir(safeConfig.appId());
        if (dataDir != null) {
            try {
                Files.createDirectories(dataDir);
                Path storePath = dataDir.resolve("kairo-ios-offline-queue.dat");
                runtime.setOfflineSyncQueue(new OfflineSyncQueue(new FileOfflineActionStore(storePath)));
            } catch (IOException ignored) {
                // Keep in-memory offline queue when sandbox path is read-only
            }
        }

        XmlHotReloader hotReloader = new XmlHotReloader();
        IosDevBridgeCapability devBridgeCap = new IosDevBridgeCapability(
                safeConfig.debugBuild(),
                safeConfig.appId(),
                assetsCap.overlayLoader(),
                hotReloader,
                scheduler,
                runtime
        );
        if (safeConfig.debugBuild()) {
            capabilities.registerPlatform(devBridgeCap);
        }

        return new MountedScene(
                safeConfig.sceneId(),
                renderer,
                runtime,
                environment,
                assetsCap.resourceManager(),
                capabilities,
                scheduler,
                assetsCap.overlayLoader(),
                extensionManager,
                extensionAttachment,
                traitsCap,
                windowCap,
                deepLinkCap,
                devBridgeCap,
                hotReloader
        );
    }
}
