package dev.kairo.platform.android;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.util.Log;
import dev.kairo.async.FileOfflineActionStore;
import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.extension.runtime.ExtensionManager;
import dev.kairo.lifecycle.LifecycleScope;
import dev.kairo.navigation.NavigationController;
import dev.kairo.navigation.Router;
import dev.kairo.renderer.android.AndroidRenderer;
import dev.kairo.resources.OverlayResourceLoader;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.dev.DevBridgeProtocol;
import dev.kairo.runtime.dev.KairoDevBridgeClient;
import dev.kairo.runtime.dev.KairoDevBridgeSession;

import java.io.File;
import java.util.List;
import java.util.Objects;

/**
 * Isolates Android OS host services (main Looper scheduler, AssetManager + mutable dev overlay,
 * clipboard, back navigation, debug hot-reload bridge, lifecycle) behind neutral Kairo contracts.
 */
public final class AndroidPlatformHost {
    private static final String LOG_TAG = "KairoHotReload";

    public record DevBridgeConfig(boolean enabled, String host, int port, String sessionToken) {
        public boolean isActive() {
            return enabled
                    && port > 0
                    && port <= 65535
                    && isLoopbackHost(host)
                    && sessionToken != null
                    && !sessionToken.trim().isEmpty();
        }

        public static DevBridgeConfig disabled() {
            return new DevBridgeConfig(false, "127.0.0.1", 0, null);
        }

        public static DevBridgeConfig fromIntent(Intent intent) {
            if (intent == null) {
                return disabled();
            }
            boolean enabled = intent.getBooleanExtra(DevBridgeProtocol.INTENT_EXTRA_ENABLED, false);
            String host = intent.getStringExtra(DevBridgeProtocol.INTENT_EXTRA_HOST);
            if (host == null || host.trim().isEmpty()) {
                host = "127.0.0.1";
            }
            int port = intent.getIntExtra(DevBridgeProtocol.INTENT_EXTRA_PORT, DevBridgeProtocol.DEFAULT_PORT);
            String token = intent.getStringExtra(DevBridgeProtocol.INTENT_EXTRA_TOKEN);
            return new DevBridgeConfig(enabled, host.trim(), port, token);
        }

        private static boolean isLoopbackHost(String host) {
            return "127.0.0.1".equals(host) || "localhost".equals(host);
        }
    }

    public static final class AndroidClipboardCapability implements CapabilityRegistry.Capability {
        private final Context context;

        public AndroidClipboardCapability(Context context) {
            this.context = context;
        }

        @Override
        public String id() {
            return "clipboard";
        }

        @Override
        public boolean isAvailable() {
            return context.getSystemService(Context.CLIPBOARD_SERVICE) != null;
        }

        public void copyText(String label, String text) {
            ClipboardManager cm = (ClipboardManager) context.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText(label, text));
            }
        }
    }

    public static final class AndroidAssetsCapability implements CapabilityRegistry.Capability {
        private final OverlayResourceLoader overlayLoader;
        private final ResourceManager resourceManager;

        public AndroidAssetsCapability(Context context) {
            this.overlayLoader = new OverlayResourceLoader(new AndroidResourceLoader(context.getAssets()));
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

        public ResourceManager resourceManager() {
            return resourceManager;
        }

        public OverlayResourceLoader overlayLoader() {
            return overlayLoader;
        }
    }

    public static final class AndroidConnectivityCapability implements CapabilityRegistry.Capability {
        private final Context context;

        public AndroidConnectivityCapability(Context context) {
            this.context = context;
        }

        @Override
        public String id() {
            return "connectivity";
        }

        @Override
        public boolean isAvailable() {
            try {
                return context.getSystemService(Context.CONNECTIVITY_SERVICE) != null;
            } catch (RuntimeException ignored) {
                return false;
            }
        }

        public boolean isOnline() {
            try {
                ConnectivityManager cm = (ConnectivityManager) context.getSystemService(Context.CONNECTIVITY_SERVICE);
                if (cm == null) {
                    return true;
                }
                NetworkInfo info = cm.getActiveNetworkInfo();
                return info != null && info.isConnectedOrConnecting();
            } catch (SecurityException ignored) {
                // App manifest may omit ACCESS_NETWORK_STATE; default to optimistic online until explicit override.
                return true;
            } catch (RuntimeException ignored) {
                return true;
            }
        }
    }

    public static final class AndroidDevBridgeCapability implements CapabilityRegistry.Capability {
        private final Context context;
        private final AndroidMainScheduler mainScheduler;
        private final KairoRuntime runtime;
        private final OverlayResourceLoader overlayLoader;
        private final ResourceManager resourceManager;

        private KairoDevBridgeSession session;
        private KairoDevBridgeClient client;

        AndroidDevBridgeCapability(
                Context context,
                AndroidMainScheduler mainScheduler,
                KairoRuntime runtime,
                OverlayResourceLoader overlayLoader,
                ResourceManager resourceManager) {
            this.context = context;
            this.mainScheduler = mainScheduler;
            this.runtime = runtime;
            this.overlayLoader = overlayLoader;
            this.resourceManager = resourceManager;
        }

        @Override
        public String id() {
            return "android-dev-bridge";
        }

        @Override
        public boolean isAvailable() {
            return isDebugBuild(context);
        }

        public synchronized boolean attach(
                DevBridgeConfig config,
                KairoDevBridgeSession.DiagnosticObserver uiObserver) {
            if (!isDebugBuild(context) || config == null || !config.isActive()) {
                return false;
            }
            detach();

            this.session = new KairoDevBridgeSession(runtime, overlayLoader, resourceManager, mainScheduler);
            this.session.addDiagnosticObserver(new KairoDevBridgeSession.DiagnosticObserver() {
                @Override
                public void onReloadApplied(String targetPath) {
                    Log.i(LOG_TAG, "Hot reload applied: " + targetPath);
                    if (uiObserver != null) {
                        mainScheduler.execute(() -> uiObserver.onReloadApplied(targetPath));
                    }
                }

                @Override
                public void onReloadFailed(DevBridgeProtocol.ReloadResultMessage failure) {
                    logFailureToLogcat(failure);
                    if (uiObserver != null) {
                        mainScheduler.execute(() -> uiObserver.onReloadFailed(failure));
                    }
                }
            });

            String appId = context != null ? context.getPackageName() : "";
            this.client = new KairoDevBridgeClient(
                    config.host(),
                    config.port(),
                    config.sessionToken(),
                    appId,
                    this.session
            );
            this.client.setErrorLogger(msg -> Log.w(LOG_TAG, msg));
            this.client.start();
            Log.i(LOG_TAG, "Android hot-reload bridge connecting on " + config.host() + ":" + config.port());
            return true;
        }

        public synchronized KairoDevBridgeSession session() {
            return session;
        }

        public synchronized boolean isConnected() {
            return client != null && client.isConnected();
        }

        public synchronized void detach() {
            if (client != null) {
                client.close();
                client = null;
            }
            if (session != null) {
                session.dispose();
                session = null;
            }
        }
    }

    public static final class AndroidExtensionsCapability implements CapabilityRegistry.Capability {
        private final ExtensionManager extensionManager;
        private AutoCloseable runtimeAttachment;

        AndroidExtensionsCapability(ExtensionManager extensionManager) {
            this.extensionManager = extensionManager;
        }

        @Override
        public String id() {
            return "extensions";
        }

        @Override
        public boolean isAvailable() {
            return true;
        }

        public ExtensionManager manager() {
            return extensionManager;
        }

        synchronized void attach(KairoRuntime runtime) {
            detachRuntimeOnly();
            this.runtimeAttachment = extensionManager.attachRuntime(runtime);
        }

        private void detachRuntimeOnly() {
            if (runtimeAttachment != null) {
                try {
                    runtimeAttachment.close();
                } catch (Exception ignored) {
                    // Best-effort extension listener cleanup during shutdown
                }
                runtimeAttachment = null;
            }
        }

        synchronized void detach() {
            detachRuntimeOnly();
            try {
                extensionManager.shutdownAll();
            } catch (RuntimeException ignored) {
                // Best-effort extension teardown during shutdown
            }
        }
    }

    public record MountedHost(
            AndroidRenderer renderer,
            KairoRuntime runtime,
            ResourceManager resourceManager,
            CapabilityRegistry capabilities
    ) {
        public void setOnline(boolean online) {
            runtime.setOnline(online);
        }

        public boolean refreshConnectivity() {
            boolean online = capabilities.find("connectivity", AndroidConnectivityCapability.class)
                    .map(AndroidConnectivityCapability::isOnline)
                    .orElse(true);
            runtime.setOnline(online);
            return online;
        }

        public boolean attachDevBridge(
                Intent launchIntent,
                KairoDevBridgeSession.DiagnosticObserver diagnosticObserver) {
            return attachDevBridge(DevBridgeConfig.fromIntent(launchIntent), diagnosticObserver);
        }

        public boolean attachDevBridge(
                DevBridgeConfig config,
                KairoDevBridgeSession.DiagnosticObserver diagnosticObserver) {
            return capabilities.find("android-dev-bridge", AndroidDevBridgeCapability.class)
                    .map(cap -> cap.attach(config, diagnosticObserver))
                    .orElse(false);
        }

        public boolean isDevBridgeConnected() {
            return capabilities.find("android-dev-bridge", AndroidDevBridgeCapability.class)
                    .map(AndroidDevBridgeCapability::isConnected)
                    .orElse(false);
        }

        public void destroy() {
            capabilities.find("android-dev-bridge", AndroidDevBridgeCapability.class)
                    .ifPresent(AndroidDevBridgeCapability::detach);
            capabilities.find("extensions", AndroidExtensionsCapability.class)
                    .ifPresent(AndroidExtensionsCapability::detach);
            runtime.destroy();
            renderer.destroy();
        }
    }

    public static boolean isDebugBuild(Context context) {
        if (context == null) {
            return false;
        }
        ApplicationInfo info = context.getApplicationInfo();
        return info != null && (info.flags & ApplicationInfo.FLAG_DEBUGGABLE) != 0;
    }

    public MountedHost bootstrap(Context context, ComponentRegistry registry) {
        Objects.requireNonNull(context, "context cannot be null");
        AndroidMainScheduler mainScheduler = AndroidMainScheduler.install();
        CapabilityRegistry capabilities = new CapabilityRegistry();
        capabilities.register(new AndroidClipboardCapability(context));
        AndroidAssetsCapability assetsCap = new AndroidAssetsCapability(context);
        capabilities.register(assetsCap);
        AndroidConnectivityCapability connectivityCap = new AndroidConnectivityCapability(context);
        capabilities.register(connectivityCap);

        AndroidRenderer renderer = new AndroidRenderer(context, assetsCap.resourceManager());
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
            Log.w(LOG_TAG, "Classpath extension activation skipped: " + ex.getMessage());
        }
        AndroidExtensionsCapability extensionsCap = new AndroidExtensionsCapability(extensionManager);
        extensionsCap.attach(runtime);
        capabilities.register(extensionsCap);

        AndroidDevBridgeCapability devBridgeCap = new AndroidDevBridgeCapability(
                context,
                mainScheduler,
                runtime,
                assetsCap.overlayLoader(),
                assetsCap.resourceManager()
        );
        capabilities.register(devBridgeCap);

        File filesDir = context.getFilesDir();
        if (filesDir != null) {
            File storeFile = new File(filesDir, "kairo-offline-queue.dat");
            OfflineSyncQueue persistentQueue = new OfflineSyncQueue(new FileOfflineActionStore(storeFile.toPath()));
            if (!connectivityCap.isOnline()) {
                persistentQueue.setOnline(false);
            }
            runtime.setOfflineSyncQueue(persistentQueue);
        } else {
            runtime.setOnline(connectivityCap.isOnline());
        }
        return new MountedHost(renderer, runtime, assetsCap.resourceManager(), capabilities);
    }

    public boolean onSystemBackPressed(Router router) {
        return router != null && router.back();
    }

    public boolean onSystemBackPressed(NavigationController controller) {
        return controller != null && controller.back();
    }

    public void onHostUnmount(LifecycleScope scope) {
        if (scope != null) {
            scope.onUnmount();
        }
    }

    public void onHostDestroy(LifecycleScope scope) {
        if (scope != null) {
            scope.onDestroy();
        }
    }

    private static void logFailureToLogcat(DevBridgeProtocol.ReloadResultMessage failure) {
        if (failure == null) {
            return;
        }
        Log.e(LOG_TAG, "Hot reload rejected (" + failure.targetPath() + "): " + failure.errorMessage());
        List<DevBridgeProtocol.DiagnosticEntry> diags = failure.diagnostics();
        if (diags != null) {
            for (DevBridgeProtocol.DiagnosticEntry d : diags) {
                Log.e(LOG_TAG, "  [" + d.code() + "] " + d.fileName() + ":" + d.line() + ":" + d.column() + " - " + d.message());
            }
        }
    }
}
