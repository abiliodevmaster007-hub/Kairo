package dev.kairo.api.extension;

import java.util.Map;
import java.util.Optional;

/**
 * Registry for external platform or third-party integrations contributed by Kairo extensions.
 */
public interface IntegrationRegistry {
    void register(KairoIntegration integration);

    Optional<KairoIntegration> find(String id);

    <T extends KairoIntegration> Optional<T> find(String id, Class<T> expectedType);

    Map<String, KairoIntegration> all();
}
