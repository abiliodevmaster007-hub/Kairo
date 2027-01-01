package dev.kairo.platform.ios;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.form.FormController;
import dev.kairo.components.input.InputComponents;
import dev.kairo.components.list.KairoListDiff;
import dev.kairo.components.navigation.NavigationComponents;
import dev.kairo.extension.runtime.StaticExtensionRegistry;
import dev.kairo.navigation.Router;
import dev.kairo.runtime.introspection.StaticModelMetadataRegistry;

import java.nio.file.Path;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Zero-boilerplate entry point for Kairo iOS 16+ applications compiled via GraalVM Native Image
 * and Gluon Substrate. Manages one isolated {@link IosPlatformHost.MountedScene} per
 * {@code UIWindowScene} so iPad Split View and Stage Manager multi-window sessions never collide.
 */
public final class KairoIosApplication {
    private final IosPlatformHost host = new IosPlatformHost();
    private final Map<String, IosPlatformHost.MountedScene> scenes = new ConcurrentHashMap<>();

    public static ComponentRegistry createDefaultComponentRegistry() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        FormController.registerAll(registry);
        KairoListDiff.registerAll(registry);
        Router.registerAll(registry);
        NavigationComponents.registerAll(registry);
        return registry;
    }

    public IosPlatformHost.MountedScene launchScene(
            String sceneId,
            String appId,
            Path bundleResourceDir,
            Object metalLayerHandle,
            IosTraits initialTraits,
            StaticExtensionRegistry staticExtensions,
            StaticModelMetadataRegistry metadataRegistry,
            boolean debugBuild) {
        String resolvedSceneId = (sceneId == null || sceneId.trim().isEmpty()) ? "default-scene" : sceneId.trim();
        IosPlatformHost.SceneConfig config = new IosPlatformHost.SceneConfig(
                resolvedSceneId,
                appId,
                bundleResourceDir,
                null,
                metalLayerHandle,
                initialTraits != null ? initialTraits : IosTraits.defaultPhone(),
                staticExtensions != null ? staticExtensions : new StaticExtensionRegistry(),
                metadataRegistry,
                dev.kairo.api.extension.ExtensionTrustPolicy.STRICT,
                debugBuild
        );
        IosPlatformHost.MountedScene mounted = host.bootstrapScene(createDefaultComponentRegistry(), config);
        IosPlatformHost.MountedScene previous = scenes.put(resolvedSceneId, mounted);
        if (previous != null) {
            previous.destroy();
        }
        return mounted;
    }

    public IosPlatformHost.MountedScene scene(String sceneId) {
        return sceneId != null ? scenes.get(sceneId) : null;
    }

    public int activeSceneCount() {
        return scenes.size();
    }

    public void destroyScene(String sceneId) {
        if (sceneId == null) {
            return;
        }
        IosPlatformHost.MountedScene mounted = scenes.remove(sceneId);
        if (mounted != null) {
            mounted.destroy();
        }
    }

    public void destroyAll() {
        for (IosPlatformHost.MountedScene scene : scenes.values()) {
            scene.destroy();
        }
        scenes.clear();
    }
}
