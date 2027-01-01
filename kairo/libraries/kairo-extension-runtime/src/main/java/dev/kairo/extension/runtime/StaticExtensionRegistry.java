package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ExtensionMetadata;
import dev.kairo.api.extension.KairoExtension;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

/**
 * Compile-time / AOT-safe extension registry for environments such as iOS (GraalVM Native Image)
 * where W^X security policies forbid dynamic JAR loading, custom {@link ClassLoader}s,
 * and runtime bytecode scanning.
 *
 * <p>Extensions registered here still pass through {@link ExtensionManager}'s full SemVer
 * compatibility check, topological dependency sorting, {@link ScopedKairoContext} isolation,
 * {@code CapabilityRegistry} ownership rules, and {@code ExtensionTrustPolicy} enforcement.</p>
 */
public final class StaticExtensionRegistry {
    public record StaticEntry(ExtensionMetadata metadata, Supplier<KairoExtension> factory) {
        public StaticEntry {
            Objects.requireNonNull(metadata, "metadata cannot be null");
            Objects.requireNonNull(factory, "factory cannot be null");
        }
    }

    private final Map<String, StaticEntry> entries = new LinkedHashMap<>();

    public synchronized StaticExtensionRegistry register(
            ExtensionMetadata metadata,
            Supplier<KairoExtension> factory) {
        Objects.requireNonNull(metadata, "metadata cannot be null");
        Objects.requireNonNull(factory, "factory cannot be null");
        entries.put(metadata.id(), new StaticEntry(metadata, factory));
        return this;
    }

    public synchronized List<StaticEntry> entries() {
        return Collections.unmodifiableList(new ArrayList<>(entries.values()));
    }

    public synchronized boolean contains(String extensionId) {
        return extensionId != null && entries.containsKey(extensionId);
    }

    public synchronized int size() {
        return entries.size();
    }

    public synchronized void clear() {
        entries.clear();
    }
}
