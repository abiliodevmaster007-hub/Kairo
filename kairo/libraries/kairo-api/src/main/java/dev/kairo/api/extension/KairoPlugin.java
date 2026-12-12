package dev.kairo.api.extension;

/**
 * Specialized extension contract for feature plugins with explicit activation and stop hooks.
 */
public interface KairoPlugin extends KairoExtension {
    String pluginId();

    default void onActivate() {}

    default void onStop() {}
}
