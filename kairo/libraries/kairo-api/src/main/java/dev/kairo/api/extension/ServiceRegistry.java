package dev.kairo.api.extension;

import java.util.Map;
import java.util.Optional;

/**
 * Scoped service registry shared across active Kairo extensions and host applications.
 */
public interface ServiceRegistry {
    <T extends KairoService> void register(String id, Class<T> serviceType, T instance);

    default void register(KairoService instance) {
        if (instance == null) {
            throw new IllegalArgumentException("service instance cannot be null");
        }
        @SuppressWarnings("unchecked")
        Class<KairoService> type = (Class<KairoService>) instance.getClass();
        register(instance.serviceId(), type, instance);
    }

    <T> Optional<T> find(String id, Class<T> expectedType);

    <T> Optional<T> find(Class<T> serviceType);

    Map<String, KairoService> all();
}
