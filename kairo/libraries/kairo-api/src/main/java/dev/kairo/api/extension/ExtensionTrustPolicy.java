package dev.kairo.api.extension;

/**
 * Trust policy contract evaluating whether an extension is granted specific permissions.
 */
@FunctionalInterface
public interface ExtensionTrustPolicy {
    ExtensionTrustPolicy PERMISSIVE = (extensionId, permission) -> true;
    ExtensionTrustPolicy STRICT = (extensionId, permission) -> false;

    boolean isPermissionGranted(String extensionId, ExtensionPermission permission);
}
