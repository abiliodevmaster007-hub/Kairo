package dev.kairo.extension.runtime;

import dev.kairo.api.extension.IntegrationRegistry;
import dev.kairo.api.extension.KairoIntegration;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe default implementation of {@link IntegrationRegistry} with scoped unregistration support.
 */
public final class DefaultIntegrationRegistry implements IntegrationRegistry {
    private final Map<String, KairoIntegration> integrations = new ConcurrentHashMap<>();

    @Override
    public void register(KairoIntegration integration) {
        if (integration == null || integration.integrationId() == null || integration.integrationId().trim().isEmpty()) {
            throw new IllegalArgumentException("integration and integrationId cannot be null or blank");
        }
        integrations.put(integration.integrationId().trim(), integration);
    }

    @Override
    public Optional<KairoIntegration> find(String id) {
        if (id == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(integrations.get(id.trim()));
    }

    @Override
    @SuppressWarnings("unchecked")
    public <T extends KairoIntegration> Optional<T> find(String id, Class<T> expectedType) {
        if (id == null || expectedType == null) {
            return Optional.empty();
        }
        KairoIntegration found = integrations.get(id.trim());
        if (found != null && expectedType.isInstance(found)) {
            return Optional.of((T) found);
        }
        return Optional.empty();
    }

    @Override
    public Map<String, KairoIntegration> all() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(integrations));
    }

    public boolean unregister(String id) {
        return id != null && integrations.remove(id.trim()) != null;
    }
}
