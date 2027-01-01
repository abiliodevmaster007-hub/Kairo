package dev.kairo.renderer.api;

import dev.kairo.core.KairoId;
import dev.kairo.style.ComputedStyle;

import java.util.Map;

/**
 * Extension to {@link RenderPatch} supporting strongly typed property mutations (`UpdateTypedProp`)
 * to eliminate string parsing overhead in high-performance v2 graphic backends.
 */
public sealed interface TypedRenderPatch extends RenderPatch permits
        TypedRenderPatch.CreateTypedNode,
        TypedRenderPatch.UpdateTypedProp {
    record CreateTypedNode(KairoId id, String componentType, Map<String, TypedValue> props, ComputedStyle style) implements TypedRenderPatch {}
    record UpdateTypedProp(KairoId id, String property, TypedValue value) implements TypedRenderPatch {}
}
