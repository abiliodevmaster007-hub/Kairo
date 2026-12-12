package dev.kairo.api.extension;

import java.util.Objects;

/**
 * Declares a required extension dependency and semantic version constraint.
 */
public record ExtensionDependency(
        String id,
        String versionRange,
        boolean optional
) {
    public ExtensionDependency {
        Objects.requireNonNull(id, "dependency id cannot be null");
        if (id.trim().isEmpty()) {
            throw new IllegalArgumentException("dependency id cannot be blank");
        }
        id = id.trim();
        versionRange = (versionRange == null || versionRange.trim().isEmpty()) ? "*" : versionRange.trim();
    }

    public ExtensionDependency(String id, String versionRange) {
        this(id, versionRange, false);
    }
}
