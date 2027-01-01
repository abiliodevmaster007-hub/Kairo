package dev.kairo.api.extension;

/**
 * Granular permissions governing what extension domains can register or access.
 */
public enum ExtensionPermission {
    COMPONENTS,
    SERVICES,
    INTEGRATIONS,
    CAPABILITIES,
    RENDERER_DELEGATES,
    ALL
}
