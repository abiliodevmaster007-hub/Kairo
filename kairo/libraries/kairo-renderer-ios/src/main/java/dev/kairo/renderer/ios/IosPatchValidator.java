package dev.kairo.renderer.ios;

import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.TypedRenderPatch;

import java.util.List;
import java.util.Objects;

/**
 * Pure-JVM pre-validator for {@link RenderPatch} and {@link TypedRenderPatch} batches
 * applied by {@link MetalSkiaBackend}. Rejects malformed or cyclic operations before
 * mutating retained scene state or crossing the native Metal/Skia bridge.
 */
final class IosPatchValidator {
    private IosPatchValidator() {}

    static void validate(List<RenderPatch> patchBatch) {
        if (patchBatch == null || patchBatch.isEmpty()) {
            return;
        }
        for (int i = 0; i < patchBatch.size(); i++) {
            RenderPatch patch = patchBatch.get(i);
            if (patch == null) {
                throw new IllegalArgumentException("Patch batch contains null entry at index " + i);
            }
            if (patch instanceof RenderPatch.CreateNode create) {
                requireId(create.id(), "CreateNode.id", i);
                if (create.componentType() == null || create.componentType().trim().isEmpty()) {
                    throw new IllegalArgumentException("CreateNode.componentType cannot be blank at index " + i);
                }
            } else if (patch instanceof TypedRenderPatch.CreateTypedNode createTyped) {
                requireId(createTyped.id(), "CreateTypedNode.id", i);
                if (createTyped.componentType() == null || createTyped.componentType().trim().isEmpty()) {
                    throw new IllegalArgumentException("CreateTypedNode.componentType cannot be blank at index " + i);
                }
            } else if (patch instanceof RenderPatch.UpdateProp prop) {
                requireId(prop.id(), "UpdateProp.id", i);
                if (prop.property() == null || prop.property().trim().isEmpty()) {
                    throw new IllegalArgumentException("UpdateProp.property cannot be blank at index " + i);
                }
            } else if (patch instanceof TypedRenderPatch.UpdateTypedProp typedProp) {
                requireId(typedProp.id(), "UpdateTypedProp.id", i);
                if (typedProp.property() == null || typedProp.property().trim().isEmpty()) {
                    throw new IllegalArgumentException("UpdateTypedProp.property cannot be blank at index " + i);
                }
            } else if (patch instanceof RenderPatch.UpdateStyle stylePatch) {
                requireId(stylePatch.id(), "UpdateStyle.id", i);
            } else if (patch instanceof RenderPatch.UpdateVisualStates vsPatch) {
                requireId(vsPatch.id(), "UpdateVisualStates.id", i);
            } else if (patch instanceof RenderPatch.UpdateBounds boundsPatch) {
                requireId(boundsPatch.id(), "UpdateBounds.id", i);
            } else if (patch instanceof RenderPatch.InsertChild insert) {
                requireId(insert.parentId(), "InsertChild.parentId", i);
                requireId(insert.childId(), "InsertChild.childId", i);
                if (Objects.equals(insert.parentId(), insert.childId())) {
                    throw new IllegalArgumentException("InsertChild cannot attach a node to itself at index " + i);
                }
                if (insert.index() < 0) {
                    throw new IllegalArgumentException("InsertChild.index cannot be negative at index " + i);
                }
            } else if (patch instanceof RenderPatch.MoveChild move) {
                requireId(move.parentId(), "MoveChild.parentId", i);
                requireId(move.childId(), "MoveChild.childId", i);
                if (Objects.equals(move.parentId(), move.childId())) {
                    throw new IllegalArgumentException("MoveChild cannot move a node inside itself at index " + i);
                }
                if (move.toIndex() < 0) {
                    throw new IllegalArgumentException("MoveChild.toIndex cannot be negative at index " + i);
                }
            } else if (patch instanceof RenderPatch.RemoveNode remove) {
                requireId(remove.id(), "RemoveNode.id", i);
            }
        }
    }

    private static void requireId(Object id, String field, int index) {
        if (id == null) {
            throw new IllegalArgumentException(field + " cannot be null at index " + index);
        }
    }
}
