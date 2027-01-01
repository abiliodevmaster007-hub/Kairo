package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ExtensionException;
import dev.kairo.api.extension.ExtensionMetadata;
import dev.kairo.api.extension.ExtensionPermission;
import dev.kairo.api.extension.ExtensionTrustPolicy;
import dev.kairo.api.extension.KairoExtension;
import dev.kairo.api.extension.RendererDelegateRegistry;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.CapabilityRegistry;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class ExtensionTrustAndCapabilityIsolationTest {

    private record SampleCap(String id, boolean isAvailable) implements CapabilityRegistry.Capability {}

    @Test
    void blocksUnauthorizedExtensionFromRegisteringCapabilitiesUnderRestrictedPolicy() {
        ComponentRegistry componentRegistry = new ComponentRegistry();
        CapabilityRegistry capabilityRegistry = new CapabilityRegistry();
        RendererDelegateRegistry delegateRegistry = new RendererDelegateRegistry();
        DefaultServiceRegistry serviceRegistry = new DefaultServiceRegistry();
        DefaultIntegrationRegistry integrationRegistry = new DefaultIntegrationRegistry();

        // Trust policy granting only COMPONENTS permission to "untrusted-ext"
        ExtensionTrustPolicy strictPolicy = (extensionId, permission) ->
                "untrusted-ext".equals(extensionId) && permission == ExtensionPermission.COMPONENTS;

        ExtensionMetadata meta = new ExtensionMetadata(
                "untrusted-ext", "Untrusted", "1.0.0", "1.0.0", "pkg.UntrustedEntry"
        );

        ScopedKairoContext context = new ScopedKairoContext(
                "1.0.0",
                meta,
                componentRegistry,
                delegateRegistry,
                serviceRegistry,
                integrationRegistry,
                capabilityRegistry,
                strictPolicy,
                null
        );

        // Attempting to access/register capabilities must be blocked by trust policy
        assertThatThrownBy(context::capabilities)
                .isInstanceOf(ExtensionException.class)
                .hasMessageContaining("Permission denied")
                .hasMessageContaining("CAPABILITIES");
    }

    @Test
    void allowsTrustedExtensionToRegisterCapabilitiesAndDeterministicallyCleansUpOnUnload() {
        ComponentRegistry componentRegistry = new ComponentRegistry();
        CapabilityRegistry capabilityRegistry = new CapabilityRegistry();
        RendererDelegateRegistry delegateRegistry = new RendererDelegateRegistry();
        DefaultServiceRegistry serviceRegistry = new DefaultServiceRegistry();
        DefaultIntegrationRegistry integrationRegistry = new DefaultIntegrationRegistry();

        capabilityRegistry.registerPlatform(new SampleCap("platform.core_audio", true));

        ExtensionMetadata meta = new ExtensionMetadata(
                "trusted-ext", "Trusted", "1.0.0", "1.0.0", "pkg.TrustedEntry"
        );

        ScopedKairoContext context = new ScopedKairoContext(
                "1.0.0",
                meta,
                componentRegistry,
                delegateRegistry,
                serviceRegistry,
                integrationRegistry,
                capabilityRegistry,
                ExtensionTrustPolicy.PERMISSIVE,
                null
        );

        context.capabilities().register(new SampleCap("ext.custom_filter", true));

        assertThat(capabilityRegistry.isAvailable("ext.custom_filter")).isTrue();
        assertThat(capabilityRegistry.ownerOf("ext.custom_filter")).contains("trusted-ext");
        assertThat(capabilityRegistry.originOf("ext.custom_filter")).contains(CapabilityRegistry.Origin.EXTENSION);

        // Attempting to unregister platform capability through scoped context fails
        assertThatThrownBy(() -> context.capabilities().unregister("platform.core_audio"))
                .isInstanceOf(SecurityException.class);

        // Deterministic cleanup on extension unload
        context.cleanupAll();

        assertThat(capabilityRegistry.isAvailable("ext.custom_filter")).isFalse();
        assertThat(capabilityRegistry.isAvailable("platform.core_audio")).isTrue();
    }
}
