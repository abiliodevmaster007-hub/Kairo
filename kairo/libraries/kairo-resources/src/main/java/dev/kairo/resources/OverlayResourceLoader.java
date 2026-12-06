package dev.kairo.resources;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe mutable development resource overlay wrapping a read-only fallback loader
 * (such as Android APK AssetManager). Live host edits shadow fallback assets under both
 * canonical ("routes.xml") and "kairo/"-prefixed ("kairo/routes.xml") lookup keys.
 */
public final class OverlayResourceLoader implements ResourceManager.Loader {
    private static final String KAIRO_PREFIX = "kairo/";

    private final ResourceManager.Loader fallback;
    private final ConcurrentHashMap<String, ResourceManager.LocalResource> overrides = new ConcurrentHashMap<>();

    public OverlayResourceLoader(ResourceManager.Loader fallback) {
        this.fallback = fallback;
    }

    @Override
    public Optional<ResourceManager.LocalResource> load(String normalizedPath) {
        String safe = ResourcePathValidator.validateAndNormalize(normalizedPath);
        String canonical = canonicalKey(safe);
        ResourceManager.LocalResource over = overrides.get(canonical);
        if (over != null) {
            return Optional.of(safe.equals(over.path())
                    ? over
                    : new ResourceManager.LocalResource(safe, over.bytes(), over.mimeType()));
        }
        if (fallback != null) {
            return fallback.load(safe);
        }
        return Optional.empty();
    }

    public void putOverride(String path, byte[] bytes) {
        String canonical = canonicalKey(path);
        String mime = ResourcePathValidator.inferMimeType(canonical);
        overrides.put(canonical, new ResourceManager.LocalResource(canonical, bytes, mime));
    }

    public void putOverrideText(String path, String utf8Content) {
        byte[] bytes = utf8Content != null ? utf8Content.getBytes(StandardCharsets.UTF_8) : new byte[0];
        putOverride(path, bytes);
    }

    public boolean removeOverride(String path) {
        String canonical = canonicalKey(path);
        return overrides.remove(canonical) != null;
    }

    public synchronized void replaceAllTextOverrides(Map<String, String> textOverrides) {
        overrides.clear();
        if (textOverrides != null) {
            for (Map.Entry<String, String> entry : textOverrides.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    putOverrideText(entry.getKey(), entry.getValue());
                }
            }
        }
    }

    public void clearOverrides() {
        overrides.clear();
    }

    public boolean hasOverride(String path) {
        return overrides.containsKey(canonicalKey(path));
    }

    public Set<String> overrideKeys() {
        return Collections.unmodifiableSet(new LinkedHashSet<>(overrides.keySet()));
    }

    public static String canonicalKey(String rawPath) {
        String normalized = ResourcePathValidator.validateAndNormalize(rawPath);
        if (normalized.startsWith(KAIRO_PREFIX) && normalized.length() > KAIRO_PREFIX.length()) {
            return normalized.substring(KAIRO_PREFIX.length());
        }
        return normalized;
    }

    public Optional<ResourceManager.LocalResource> loadFromFallbackOnly(String rawPath) {
        if (fallback == null) {
            return Optional.empty();
        }
        return fallback.load(ResourcePathValidator.validateAndNormalize(rawPath));
    }

    public ResourceManager.Loader fallback() {
        return fallback;
    }
}
