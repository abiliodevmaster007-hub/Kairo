package dev.kairo.api.extension;

/**
 * Public service contract registered by extensions into Kairo's ServiceRegistry.
 */
public interface KairoService {
    String serviceId();

    default void start() {}

    default void stop() {}
}
