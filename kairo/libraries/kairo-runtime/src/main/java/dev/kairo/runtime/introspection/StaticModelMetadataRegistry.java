package dev.kairo.runtime.introspection;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reflection-free {@link ModelMetadataProvider} registry for ahead-of-time (AOT) targets
 * such as iOS (GraalVM Native Image via Gluon Substrate).
 *
 * <p>Allows generated or hand-registered {@link ModelMetadata} descriptors to be resolved
 * directly by class key with zero runtime reflection or dynamic proxy generation.</p>
 */
public final class StaticModelMetadataRegistry implements ModelMetadataProvider {
    private final Map<Class<?>, ModelMetadata> entries = new ConcurrentHashMap<>();

    public StaticModelMetadataRegistry() {}

    public StaticModelMetadataRegistry(Map<Class<?>, ModelMetadata> initialEntries) {
        if (initialEntries != null) {
            for (Map.Entry<Class<?>, ModelMetadata> entry : initialEntries.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    entries.put(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    public StaticModelMetadataRegistry register(Class<?> targetClass, ModelMetadata metadata) {
        Objects.requireNonNull(targetClass, "targetClass cannot be null");
        Objects.requireNonNull(metadata, "metadata cannot be null");
        entries.put(targetClass, metadata);
        return this;
    }

    public boolean contains(Class<?> targetClass) {
        return targetClass != null && entries.containsKey(targetClass);
    }

    public int size() {
        return entries.size();
    }

    public Map<Class<?>, ModelMetadata> snapshot() {
        return Collections.unmodifiableMap(new LinkedHashMap<>(entries));
    }

    @Override
    public Optional<ModelMetadata> resolve(Class<?> targetClass) {
        if (targetClass == null) {
            return Optional.empty();
        }
        return Optional.ofNullable(entries.get(targetClass));
    }

    /**
     * Installs this static registry as the global {@link UIModelIntrospector} provider.
     */
    public void installGlobally() {
        UIModelIntrospector.registerProvider(this);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final Map<Class<?>, ModelMetadata> map = new LinkedHashMap<>();

        public Builder register(Class<?> targetClass, ModelMetadata metadata) {
            Objects.requireNonNull(targetClass, "targetClass cannot be null");
            Objects.requireNonNull(metadata, "metadata cannot be null");
            map.put(targetClass, metadata);
            return this;
        }

        public StaticModelMetadataRegistry build() {
            return new StaticModelMetadataRegistry(map);
        }
    }
}
