package dev.kairo.platform.ios;

import dev.kairo.api.extension.ExtensionMetadata;
import dev.kairo.api.extension.ExtensionTrustPolicy;
import dev.kairo.api.extension.KairoContext;
import dev.kairo.api.extension.KairoExtension;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.extension.runtime.StaticExtensionRegistry;
import dev.kairo.runtime.introspection.ModelMetadata;
import dev.kairo.runtime.introspection.StaticModelMetadataRegistry;
import dev.kairo.runtime.introspection.UIModelIntrospector;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IosPlatformHostTest {

    private static final class SampleModel {}

    @Test
    void isolatesConcurrentIpadScenesAndEnforcesPlatformOwnership() {
        KairoIosApplication app = new KairoIosApplication();
        IosPlatformHost.MountedScene sceneA = app.launchScene(
                "ipad-window-a", "dev.kairo.test", null, null, IosTraits.defaultPad(), null, null, false
        );
        IosPlatformHost.MountedScene sceneB = app.launchScene(
                "ipad-window-b", "dev.kairo.test", null, null, IosTraits.defaultPhone(), null, null, true
        );

        try {
            assertThat(app.activeSceneCount()).isEqualTo(2);
            assertThat(sceneA.environment()).isNotSameAs(sceneB.environment());
            assertThat(sceneA.scheduler()).isNotSameAs(sceneB.scheduler());
            assertThat(sceneA.capabilities().originOf("clipboard")).contains(CapabilityRegistry.Origin.PLATFORM);
            assertThat(sceneA.capabilities().originOf("haptics")).contains(CapabilityRegistry.Origin.PLATFORM);
            assertThat(sceneA.devBridge().isAvailable()).isFalse();
            assertThat(sceneB.devBridge().isAvailable()).isTrue();

            CapabilityRegistry scopedExt = sceneA.capabilities().scoped("com.example.untrusted");
            assertThatThrownBy(() -> scopedExt.unregister("clipboard"))
                    .isInstanceOf(SecurityException.class);
        } finally {
            app.destroyAll();
        }
    }

    @Test
    void activatesStaticExtensionsAndAotModelMetadataWithoutReflection() {
        AtomicBoolean initialized = new AtomicBoolean(false);
        AtomicBoolean registered = new AtomicBoolean(false);

        StaticExtensionRegistry extReg = new StaticExtensionRegistry();
        extReg.register(
                new ExtensionMetadata(
                        "com.example.static",
                        "Static iOS Extension",
                        "1.0.0",
                        "*",
                        "com.example.StaticExt",
                        "AOT-linked extension",
                        "Kairo",
                        List.of(),
                        ExtensionMetadata.DiscoveryMode.HYBRID
                ),
                () -> new KairoExtension() {
                    @Override public void initialize(KairoContext context) { initialized.set(true); }
                    @Override public void register() { registered.set(true); }
                    @Override public void shutdown() {}
                }
        );

        ModelMetadata staticMeta = new ModelMetadata(SampleModel.class, Object.class, Map.of(), Map.of(), Map.of());
        StaticModelMetadataRegistry metaReg = StaticModelMetadataRegistry.builder()
                .register(SampleModel.class, staticMeta)
                .build();

        IosPlatformHost host = new IosPlatformHost();
        IosPlatformHost.MountedScene scene = host.bootstrapScene(
                new ComponentRegistry(),
                new IosPlatformHost.SceneConfig(
                        "aot-scene",
                        "dev.kairo.aot",
                        Path.of("."),
                        null,
                        null,
                        IosTraits.defaultPhone(),
                        extReg,
                        metaReg,
                        ExtensionTrustPolicy.STRICT,
                        false
                )
        );
        try {
            assertThat(initialized.get()).isTrue();
            assertThat(registered.get()).isTrue();
            assertThat(UIModelIntrospector.introspect(SampleModel.class)).isSameAs(staticMeta);
        } finally {
            scene.destroy();
            UIModelIntrospector.registerProvider(null);
        }
    }

    @Test
    void mapsIosTraitsToKcssTokens() {
        IosTraits traits = new IosTraits(393, 852, 3.0f, 59, 0, 34, 0, 300, true, true, true, 1.3, false);
        Map<String, String> tokens = traits.toThemeTokens();

        assertThat(tokens.get("platform.os")).isEqualTo("ios");
        assertThat(tokens.get("color.scheme")).isEqualTo("dark");
        assertThat(tokens.get("motion.scale")).isEqualTo("0");
        assertThat(tokens.get("safeArea.top")).isEqualTo("59px");
        assertThat(tokens.get("safeArea.bottom")).isEqualTo("34px");
        assertThat(tokens.get("keyboard.height")).isEqualTo("300px");
    }

    @Test
    void blocksDevBridgeConnectionInReleaseBuilds() {
        IosPlatformHost host = new IosPlatformHost();
        IosPlatformHost.MountedScene releaseScene = host.bootstrapScene(
                new ComponentRegistry(),
                IosPlatformHost.SceneConfig.defaults("dev.kairo.release", null)
        );
        try {
            assertThatThrownBy(() -> releaseScene.devBridge().connect("127.0.0.1", 4590, "token"))
                    .isInstanceOf(SecurityException.class);
        } finally {
            releaseScene.destroy();
        }
    }
}
