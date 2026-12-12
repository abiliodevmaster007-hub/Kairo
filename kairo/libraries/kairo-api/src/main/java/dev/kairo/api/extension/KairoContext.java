package dev.kairo.api.extension;

import dev.kairo.core.CapabilityRegistry;

/**
 * Scoped runtime context supplied to each extension during initialization.
 * All registrations performed through this context are tracked and automatically cleaned up on unload.
 */
public interface KairoContext {
    String kairoVersion();

    ExtensionMetadata extensionMetadata();

    ComponentRegistrar components();

    ServiceRegistry services();

    IntegrationRegistry integrations();

    CapabilityRegistry capabilities();

    void onShutdown(AutoCloseable cleanupHook);

    void logInfo(String message);

    void logWarn(String message);

    void logError(String message, Throwable error);
}
