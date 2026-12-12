package dev.kairo.api.extension;

/**
 * External platform or third-party SDK integration contract provided by extensions.
 */
public interface KairoIntegration {
    String integrationId();

    default boolean isSupported() {
        return true;
    }

    default void connect() {}

    default void disconnect() {}
}
