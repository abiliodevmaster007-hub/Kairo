package dev.kairo.extension.runtime;

import dev.kairo.api.extension.KairoService;
import dev.kairo.api.extension.ServiceRegistry;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe default implementation of {@link ServiceRegistry} with scoped unregistration support.
 */
public final class DefaultServiceRegistry implements ServiceRegistry {
    private final Map<String, KairoService> servicesById = new ConcurrentHashMap<>();
    private final Map<Class<?>, KairoService> servicesByType = new ConcurrentHashMap<>();

    @Override
    public <T extends KairoService> void register(String id, Class<T> serviceType, T instance) {
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("service id cannot be null or blank");
        }
        if (serviceType == null || instance == null) {
            throw new IllegalArgumentException("serviceType and instance cannot be null");
        }
        String key = id.trim();
        servicesById.put(key, instance);
        servicesByType.put(serviceType, instance);
        servicesByType.put(instance.getClass(), instance);
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> Optional<T> find(String id, Class<T> expectedType) {
        if (id == null || expectedType == null) {
            return Optional.empty();
        }
        KairoService service = servicesById.get(id.trim());
        if (service != null && expectedType.isInstance(service)) {
            return Optional.of((T) service);
        }
        return Optional.empty();
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T> Optional<T> find(Class<T> serviceType) {
        if (serviceType == null) {
            return Optional.empty();
        }
        KairoService direct = servicesByType.get(serviceType);
        if (direct != null && serviceType.isInstance(direct)) {
            return Optional.of((T) direct);
        }
        for (KairoService svc : servicesById.values()) {
            if (serviceType.isInstance(svc)) {
                return Optional.of((T) svc);
            }
        }
        return Optional.empty();
    }

    @Override
    public Map<String, KairoService> all() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(servicesById));
    }

    public boolean unregister(String id) {
        if (id == null) {
            return false;
        }
        KairoService removed = servicesById.remove(id.trim());
        if (removed == null) {
            return false;
        }
        servicesByType.entrySet().removeIf(entry -> entry.getValue() == removed);
        return true;
    }
}
