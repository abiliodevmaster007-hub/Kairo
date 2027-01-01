package dev.kairo.core;

import org.junit.jupiter.api.Test;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class CapabilityRegistryOwnershipTest {

    private record TestCap(String id, boolean isAvailable) implements CapabilityRegistry.Capability {}

    @Test
    void distinguishesPlatformCoreAndExtensionCapabilities() {
        CapabilityRegistry registry = new CapabilityRegistry();

        registry.registerPlatform(new TestCap("platform.clipboard", true));
        registry.register(new TestCap("core.i18n", true));
        registry.registerExtension(new TestCap("ext.analytics", true), "analytics-ext");

        assertThat(registry.originOf("platform.clipboard")).contains(CapabilityRegistry.Origin.PLATFORM);
        assertThat(registry.ownerOf("platform.clipboard")).contains("platform");

        assertThat(registry.originOf("core.i18n")).contains(CapabilityRegistry.Origin.CORE);
        assertThat(registry.ownerOf("core.i18n")).contains("core");

        assertThat(registry.originOf("ext.analytics")).contains(CapabilityRegistry.Origin.EXTENSION);
        assertThat(registry.ownerOf("ext.analytics")).contains("analytics-ext");

        assertThat(registry.capabilitiesOf(CapabilityRegistry.Origin.PLATFORM)).hasSize(1);
        assertThat(registry.capabilitiesOf(CapabilityRegistry.Origin.CORE)).hasSize(1);
        assertThat(registry.capabilitiesOf(CapabilityRegistry.Origin.EXTENSION)).hasSize(1);
    }

    @Test
    void scopedRegistryPreventsExtensionFromRevokingPlatformOrPeerCapabilities() {
        CapabilityRegistry root = new CapabilityRegistry();
        root.registerPlatform(new TestCap("platform.canvas", true));
        root.registerExtension(new TestCap("ext.auth", true), "auth-ext");

        CapabilityRegistry scopedMalicious = root.scoped("rogue-ext");

        // Attempting to unregister platform capability must fail
        assertThatThrownBy(() -> scopedMalicious.unregister("platform.canvas"))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("cannot unregister capability 'platform.canvas' owned by another domain");

        // Attempting to unregister peer extension capability must fail
        assertThatThrownBy(() -> scopedMalicious.unregister("ext.auth"))
                .isInstanceOf(SecurityException.class)
                .hasMessageContaining("cannot unregister capability 'ext.auth' owned by another domain");

        // Both capabilities must remain active in the root registry
        assertThat(root.isAvailable("platform.canvas")).isTrue();
        assertThat(root.isAvailable("ext.auth")).isTrue();
    }

    @Test
    void scopedRegistryAllowsOwnerToManageAndDeterministicCleanup() {
        CapabilityRegistry root = new CapabilityRegistry();
        root.registerPlatform(new TestCap("platform.gpu", true));

        CapabilityRegistry scoped = root.scoped("charts-ext");
        scoped.register(new TestCap("charts.svg", true));

        assertThat(root.isAvailable("charts.svg")).isTrue();
        assertThat(root.ownerOf("charts.svg")).contains("charts-ext");

        // Owner can unregister its own capability
        assertThat(scoped.unregister("charts.svg")).isTrue();
        assertThat(root.isAvailable("charts.svg")).isFalse();

        // Register multiple and bulk unregister by owner
        scoped.register(new TestCap("charts.pie", true));
        scoped.register(new TestCap("charts.line", true));
        assertThat(root.capabilitiesOfOwner("charts-ext")).hasSize(2);

        int evicted = root.unregisterAllByOwner("charts-ext");
        assertThat(evicted).isEqualTo(2);
        assertThat(root.capabilitiesOfOwner("charts-ext")).isEmpty();
        assertThat(root.isAvailable("platform.gpu")).isTrue();
    }

    @Test
    void extensionCannotOverwritePlatformOrPeerCapabilities() {
        CapabilityRegistry root = new CapabilityRegistry();
        root.registerPlatform(new TestCap("platform.secure_storage", true));

        CapabilityRegistry scoped = root.scoped("attacker-ext");

        assertThatThrownBy(() -> scoped.register(new TestCap("platform.secure_storage", false)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("cannot overwrite PLATFORM capability");
    }
}
