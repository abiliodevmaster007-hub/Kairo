package dev.kairo.platform.android;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import dev.kairo.async.FileOfflineActionStore;
import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.lifecycle.LifecycleScope;
import dev.kairo.navigation.NavigationController;
import dev.kairo.navigation.Router;
import dev.kairo.renderer.android.AndroidRenderer;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.KairoRuntime;

import java.io.File;

/**
 * Isolates Android OS host services (main Looper scheduler, AssetManager, clipboard,
 * back navigation, lifecycle bridge) behind neutral Kairo contracts.
 */
public final class AndroidPlatformHost {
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
        private final ResourceManager resourceManager;

        public AndroidAssetsCapability(Context context) {
            this.resourceManager = new ResourceManager(new AndroidResourceLoader(context.getAssets()));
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

        public void destroy() {
            runtime.destroy();
            renderer.destroy();
        }
    }

    public MountedHost bootstrap(Context context, ComponentRegistry registry) {
        AndroidMainScheduler.install();
        CapabilityRegistry capabilities = new CapabilityRegistry();
        capabilities.register(new AndroidClipboardCapability(context));
        AndroidAssetsCapability assetsCap = new AndroidAssetsCapability(context);
        capabilities.register(assetsCap);
        AndroidConnectivityCapability connectivityCap = new AndroidConnectivityCapability(context);
        capabilities.register(connectivityCap);

        AndroidRenderer renderer = new AndroidRenderer(context, assetsCap.resourceManager());
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setResourceManager(assetsCap.resourceManager());

        File filesDir = context != null ? context.getFilesDir() : null;
        if (filesDir != null) {
            File storeFile = new File(filesDir, "kairo-offline-queue.dat");
            OfflineSyncQueue persistentQueue = new OfflineSyncQueue(new FileOfflineActionStore(storeFile.toPath()));
            persistentQueue.setOnline(connectivityCap.isOnline());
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
}
