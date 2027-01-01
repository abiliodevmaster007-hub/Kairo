package dev.kairo.runtime.introspection;

import java.util.Map;
import java.util.Optional;

/**
 * Pluggable provider contract for model metadata lookup, enabling runtime introspection
 * fallback (reflection) alongside compiled/AOT-generated metadata providers for iOS and constrained environments.
 */
public interface ModelMetadataProvider {

    /**
     * Attempts to resolve pre-compiled or cached {@link ModelMetadata} for the specified class.
     *
     * @param targetClass the model class being introspected
     * @return an {@link Optional} containing the metadata if available, or empty to delegate to reflection
     */
    Optional<ModelMetadata> resolve(Class<?> targetClass);

    /**
     * Default implementation that always delegates to reflection via {@link UIModelIntrospector#introspect(Object)}.
     */
    ModelMetadataProvider REFLECTION_FALLBACK = targetClass -> Optional.empty();
}
