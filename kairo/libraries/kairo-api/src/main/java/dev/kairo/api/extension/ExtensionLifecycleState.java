package dev.kairo.api.extension;

/**
 * Lifecycle states defined by Kairo's dynamic extension runtime.
 */
public enum ExtensionLifecycleState {
    DISCOVERED,
    VALIDATED,
    LOADED,
    INITIALIZED,
    ACTIVE,
    STOPPED,
    UNLOADED
}
