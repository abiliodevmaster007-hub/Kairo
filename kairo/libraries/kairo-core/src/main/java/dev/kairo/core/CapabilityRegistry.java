package dev.kairo.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Neutral platform capability registry with explicit multi-tier ownership tracking:
 * Platform Capabilities, Core Capabilities, and Extension Capabilities.
 *
 * <p>Enforces isolation guarantees so that untrusted extensions cannot unregister
 * or overwrite platform, core, or peer extension capabilities.</p>
 */
public class CapabilityRegistry {
    public interface Capability {
        String id();
        boolean isAvailable();
    }

    public enum Origin {
        PLATFORM,
        CORE,
        EXTENSION
    }

    public record Entry(Capability capability, Origin origin, String ownerId) {
        public Entry {
            Objects.requireNonNull(capability, "capability cannot be null");
            Objects.requireNonNull(origin, "origin cannot be null");
            ownerId = ownerId == null ? origin.name().toLowerCase() : ownerId.trim();
        }
    }

    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public void register(Capability capability) {
        register(capability, Origin.CORE, "core");
    }

    public void registerPlatform(Capability capability) {
        register(capability, Origin.PLATFORM, "platform");
    }

    public void registerExtension(Capability capability, String extensionId) {
        Objects.requireNonNull(extensionId, "extensionId cannot be null");
        register(capability, Origin.EXTENSION, extensionId);
    }

    public synchronized void register(Capability capability, Origin origin, String ownerId) {
        Objects.requireNonNull(capability, "capability cannot be null");
        Objects.requireNonNull(origin, "origin cannot be null");
        String id = capability.id();
        if (id == null || id.trim().isEmpty()) {
            throw new IllegalArgumentException("Capability ID cannot be null or blank");
        }
        Entry existing = entries.get(id);
        if (existing != null) {
            if (origin == Origin.EXTENSION && existing.origin() != Origin.EXTENSION) {
                throw new IllegalStateException(
                        "Extension '" + ownerId + "' cannot overwrite " + existing.origin() + " capability '" + id + "'"
                );
            }
            if (origin == Origin.EXTENSION && existing.origin() == Origin.EXTENSION
                    && !Objects.equals(existing.ownerId(), ownerId)) {
                throw new IllegalStateException(
                        "Extension '" + ownerId + "' cannot overwrite capability '" + id +
                                "' owned by extension '" + existing.ownerId() + "'"
                );
            }
        }
        entries.put(id, new Entry(capability, origin, ownerId));
    }

    @SuppressWarnings("unchecked")
    public <T extends Capability> Optional<T> find(String id, Class<T> type) {
        if (id == null || type == null) {
            return Optional.empty();
        }
        Entry entry = entries.get(id);
        if (entry != null && type.isInstance(entry.capability())) {
            return Optional.of((T) entry.capability());
        }
        return Optional.empty();
    }

    public boolean isAvailable(String id) {
        if (id == null) {
            return false;
        }
        Entry entry = entries.get(id);
        return entry != null && entry.capability().isAvailable();
    }

    public Optional<Origin> originOf(String id) {
        if (id == null) {
            return Optional.empty();
        }
        Entry entry = entries.get(id);
        return entry != null ? Optional.of(entry.origin()) : Optional.empty();
    }

    public Optional<String> ownerOf(String id) {
        if (id == null) {
            return Optional.empty();
        }
        Entry entry = entries.get(id);
        return entry != null ? Optional.of(entry.ownerId()) : Optional.empty();
    }

    public Map<String, Capability> all() {
        Map<String, Capability> result = new LinkedHashMap<>();
        for (Map.Entry<String, Entry> e : entries.entrySet()) {
            result.put(e.getKey(), e.getValue().capability());
        }
        return Collections.unmodifiableMap(result);
    }

    public Map<String, Capability> capabilitiesOf(Origin origin) {
        Objects.requireNonNull(origin, "origin cannot be null");
        Map<String, Capability> result = new LinkedHashMap<>();
        for (Map.Entry<String, Entry> e : entries.entrySet()) {
            if (e.getValue().origin() == origin) {
                result.put(e.getKey(), e.getValue().capability());
            }
        }
        return Collections.unmodifiableMap(result);
    }

    public Map<String, Capability> capabilitiesOfOwner(String ownerId) {
        Objects.requireNonNull(ownerId, "ownerId cannot be null");
        Map<String, Capability> result = new LinkedHashMap<>();
        for (Map.Entry<String, Entry> e : entries.entrySet()) {
            if (ownerId.equals(e.getValue().ownerId())) {
                result.put(e.getKey(), e.getValue().capability());
            }
        }
        return Collections.unmodifiableMap(result);
    }

    public synchronized boolean unregister(String id) {
        return id != null && entries.remove(id) != null;
    }

    public synchronized boolean unregisterIfOwned(String id, String expectedOwnerId) {
        if (id == null || expectedOwnerId == null) {
            return false;
        }
        Entry entry = entries.get(id);
        if (entry != null && expectedOwnerId.equals(entry.ownerId())) {
            entries.remove(id);
            return true;
        }
        return false;
    }

    public synchronized int unregisterAllByOwner(String ownerId) {
        if (ownerId == null) {
            return 0;
        }
        int removedCount = 0;
        for (Map.Entry<String, Entry> e : entries.entrySet()) {
            if (ownerId.equals(e.getValue().ownerId())) {
                if (entries.remove(e.getKey(), e.getValue())) {
                    removedCount++;
                }
            }
        }
        return removedCount;
    }

    public CapabilityRegistry scoped(String extensionId) {
        Objects.requireNonNull(extensionId, "extensionId cannot be null");
        return new ScopedCapabilityRegistry(this, extensionId.trim());
    }

    private static final class ScopedCapabilityRegistry extends CapabilityRegistry {
        private final CapabilityRegistry parent;
        private final String extensionId;

        ScopedCapabilityRegistry(CapabilityRegistry parent, String extensionId) {
            this.parent = parent;
            this.extensionId = extensionId;
        }

        @Override
        public void register(Capability capability) {
            parent.registerExtension(capability, extensionId);
        }

        @Override
        public void registerPlatform(Capability capability) {
            throw new SecurityException("Extension '" + extensionId + "' is not authorized to register Platform capabilities");
        }

        @Override
        public void registerExtension(Capability capability, String extId) {
            if (!this.extensionId.equals(extId)) {
                throw new SecurityException("Extension '" + extensionId + "' cannot register capabilities under ID '" + extId + "'");
            }
            parent.registerExtension(capability, extensionId);
        }

        @Override
        public synchronized void register(Capability capability, Origin origin, String ownerId) {
            if (origin != Origin.EXTENSION || !this.extensionId.equals(ownerId)) {
                throw new SecurityException("Extension '" + extensionId + "' can only register EXTENSION capabilities owned by itself");
            }
            parent.register(capability, origin, ownerId);
        }

        @Override
        public <T extends Capability> Optional<T> find(String id, Class<T> type) {
            return parent.find(id, type);
        }

        @Override
        public boolean isAvailable(String id) {
            return parent.isAvailable(id);
        }

        @Override
        public Optional<Origin> originOf(String id) {
            return parent.originOf(id);
        }

        @Override
        public Optional<String> ownerOf(String id) {
            return parent.ownerOf(id);
        }

        @Override
        public Map<String, Capability> all() {
            return parent.all();
        }

        @Override
        public Map<String, Capability> capabilitiesOf(Origin origin) {
            return parent.capabilitiesOf(origin);
        }

        @Override
        public Map<String, Capability> capabilitiesOfOwner(String ownerId) {
            return parent.capabilitiesOfOwner(ownerId);
        }

        @Override
        public synchronized boolean unregister(String id) {
            boolean removed = parent.unregisterIfOwned(id, extensionId);
            if (!removed && parent.find(id, Capability.class).isPresent()) {
                throw new SecurityException("Extension '" + extensionId + "' cannot unregister capability '" + id + "' owned by another domain");
            }
            return removed;
        }

        @Override
        public synchronized boolean unregisterIfOwned(String id, String expectedOwnerId) {
            if (!this.extensionId.equals(expectedOwnerId)) {
                return false;
            }
            return parent.unregisterIfOwned(id, extensionId);
        }

        @Override
        public synchronized int unregisterAllByOwner(String ownerId) {
            if (!this.extensionId.equals(ownerId)) {
                return 0;
            }
            return parent.unregisterAllByOwner(extensionId);
        }

        @Override
        public CapabilityRegistry scoped(String extId) {
            return parent.scoped(extId);
        }
    }
}
