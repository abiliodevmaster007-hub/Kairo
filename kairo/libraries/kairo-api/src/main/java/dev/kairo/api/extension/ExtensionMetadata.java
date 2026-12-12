package dev.kairo.api.extension;

import java.util.Collections;
import java.util.List;
import java.util.Objects;

/**
 * Immutable metadata parsed from an extension's extension.json descriptor.
 */
public record ExtensionMetadata(
        String id,
        String name,
        String version,
        String kairoVersion,
        String entryPoint,
        String description,
        String author,
        List<ExtensionDependency> dependencies,
        DiscoveryMode discoveryMode
) {
    public enum DiscoveryMode {
        MANIFEST,
        SERVICE_LOADER,
        HYBRID
    }

    public ExtensionMetadata {
        id = requireNonBlank(id, "id");
        name = requireNonBlank(name, "name");
        version = requireNonBlank(version, "version");
        kairoVersion = requireNonBlank(kairoVersion, "kairoVersion");
        entryPoint = entryPoint == null ? "" : entryPoint.trim();
        description = description == null ? "" : description.trim();
        author = author == null ? "" : author.trim();
        dependencies = dependencies == null
                ? Collections.emptyList()
                : Collections.unmodifiableList(dependencies);
        discoveryMode = discoveryMode == null ? DiscoveryMode.HYBRID : discoveryMode;
        if (discoveryMode == DiscoveryMode.MANIFEST && entryPoint.isEmpty()) {
            throw new IllegalArgumentException("extension.json 'entryPoint' cannot be blank when discoveryMode is MANIFEST");
        }
    }

    public ExtensionMetadata(
            String id,
            String name,
            String version,
            String kairoVersion,
            String entryPoint) {
        this(id, name, version, kairoVersion, entryPoint, "", "", Collections.emptyList(), DiscoveryMode.HYBRID);
    }

    private static String requireNonBlank(String value, String field) {
        Objects.requireNonNull(value, "extension.json '" + field + "' cannot be null");
        String trimmed = value.trim();
        if (trimmed.isEmpty()) {
            throw new IllegalArgumentException("extension.json '" + field + "' cannot be blank");
        }
        return trimmed;
    }
}
