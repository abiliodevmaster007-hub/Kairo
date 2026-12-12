package dev.kairo.api.extension;

/**
 * Unchecked runtime exception raised when extension discovery, validation, loading,
 * dependency resolution, or lifecycle execution fails.
 */
public class ExtensionException extends RuntimeException {
    private final String extensionId;

    public ExtensionException(String message) {
        super(message);
        this.extensionId = null;
    }

    public ExtensionException(String extensionId, String message) {
        super(extensionId != null && !extensionId.trim().isEmpty()
                ? "[" + extensionId + "] " + message
                : message);
        this.extensionId = extensionId;
    }

    public ExtensionException(String message, Throwable cause) {
        super(message, cause);
        this.extensionId = null;
    }

    public ExtensionException(String extensionId, String message, Throwable cause) {
        super(extensionId != null && !extensionId.trim().isEmpty()
                ? "[" + extensionId + "] " + message
                : message, cause);
        this.extensionId = extensionId;
    }

    public String extensionId() {
        return extensionId;
    }
}
