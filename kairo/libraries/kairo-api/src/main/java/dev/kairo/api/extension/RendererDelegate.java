package dev.kairo.api.extension;

import dev.kairo.core.KairoId;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.style.ComputedStyle;

import java.util.Map;

/**
 * Optional backend-specific rendering delegate registered by a custom component extension.
 * When no delegate matches the active renderer backend, Kairo falls back to portable IR expansion.
 */
public interface RendererDelegate {
    String ALL_BACKENDS = "*";

    default String backendName() {
        return ALL_BACKENDS;
    }

    default LayoutEngine.LeafMeasurer leafMeasurer() {
        return null;
    }

    default void onMountNode(
            KairoId id,
            String componentType,
            Map<String, String> props,
            ComputedStyle style) {}

    default void onUpdateProps(
            KairoId id,
            String componentType,
            Map<String, String> props,
            ComputedStyle style) {}

    default void onUpdateBounds(
            KairoId id,
            String componentType,
            LayoutBounds bounds,
            Map<String, String> props,
            ComputedStyle style) {}

    default void onUnmountNode(KairoId id, String componentType) {}
}
