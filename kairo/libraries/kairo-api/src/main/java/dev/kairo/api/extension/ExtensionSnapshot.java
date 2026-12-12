package dev.kairo.api.extension;

import java.util.Collections;
import java.util.List;

/**
 * Immutable runtime view of a managed extension's metadata, lifecycle state, and registered capabilities.
 */
public record ExtensionSnapshot(
        ExtensionMetadata metadata,
        ExtensionLifecycleState state,
        String sourceLocation,
        List<String> registeredComponents,
        List<String> registeredServices,
        List<String> registeredIntegrations,
        String lastError
) {
    public ExtensionSnapshot {
        registeredComponents = registeredComponents == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(registeredComponents);
        registeredServices = registeredServices == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(registeredServices);
        registeredIntegrations = registeredIntegrations == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(registeredIntegrations);
        lastError = lastError == null ? "" : lastError;
    }
}
