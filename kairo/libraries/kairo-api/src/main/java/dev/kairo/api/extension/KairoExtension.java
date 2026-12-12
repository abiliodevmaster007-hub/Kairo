package dev.kairo.api.extension;

/**
 * Primary lifecycle contract implemented by every dynamic Kairo extension.
 */
public interface KairoExtension {
    void initialize(KairoContext context);

    void register();

    void shutdown();
}
