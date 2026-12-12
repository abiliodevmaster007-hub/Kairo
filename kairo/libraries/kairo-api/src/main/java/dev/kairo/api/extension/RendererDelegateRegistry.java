package dev.kairo.api.extension;

import java.util.Collections;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Thread-safe registry mapping custom component tags and backend names to optional {@link RendererDelegate} instances.
 */
public final class RendererDelegateRegistry {
    private final Map<String, Map<String, RendererDelegate>> delegatesByTag = new ConcurrentHashMap<>();

    public void register(String tag, String backendName, RendererDelegate delegate) {
        if (tag == null || tag.trim().isEmpty()) {
            throw new IllegalArgumentException("component tag cannot be null or blank");
        }
        if (delegate == null) {
            throw new IllegalArgumentException("delegate cannot be null");
        }
        String normalizedBackend = (backendName == null || backendName.trim().isEmpty())
                ? RendererDelegate.ALL_BACKENDS
                : backendName.trim();
        delegatesByTag
                .computeIfAbsent(tag.trim(), ignored -> new ConcurrentHashMap<>())
                .put(normalizedBackend, delegate);
    }

    public RendererDelegate find(String tag, String backendName) {
        if (tag == null) {
            return null;
        }
        Map<String, RendererDelegate> byBackend = delegatesByTag.get(tag);
        if (byBackend == null || byBackend.isEmpty()) {
            return null;
        }
        if (backendName != null && !backendName.trim().isEmpty()) {
            RendererDelegate exact = byBackend.get(backendName.trim());
            if (exact != null) {
                return exact;
            }
        }
        return byBackend.get(RendererDelegate.ALL_BACKENDS);
    }

    public void unregister(String tag, String backendName) {
        if (tag == null) {
            return;
        }
        Map<String, RendererDelegate> byBackend = delegatesByTag.get(tag);
        if (byBackend == null) {
            return;
        }
        if (backendName == null || backendName.trim().isEmpty()) {
            delegatesByTag.remove(tag);
            return;
        }
        byBackend.remove(backendName.trim());
        if (byBackend.isEmpty()) {
            delegatesByTag.remove(tag);
        }
    }

    public Map<String, RendererDelegate> delegatesForBackend(String backendName) {
        Map<String, RendererDelegate> result = new ConcurrentHashMap<>();
        for (Map.Entry<String, Map<String, RendererDelegate>> entry : delegatesByTag.entrySet()) {
            RendererDelegate delegate = find(entry.getKey(), backendName);
            if (delegate != null) {
                result.put(entry.getKey(), delegate);
            }
        }
        return Collections.unmodifiableMap(result);
    }
}
