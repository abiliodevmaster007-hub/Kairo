package dev.kairo.renderer.android;

import dev.kairo.renderer.api.RenderPatch;

import java.util.List;
import java.util.Objects;

/**
 * Pure-JVM pre-validator for {@link RenderPatch} batches applied by {@link KairoRenderEngine}.
 * Rejects malformed or cyclic child operations before any Android View or native C++ mutation runs.
 */
final class RenderPatchBatchValidator {
    private RenderPatchBatchValidator() {}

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
                if (create.componentType() == null || create.componentType().isBlank()) {
                    throw new IllegalArgumentException("CreateNode.componentType cannot be blank at index " + i);
                }
            } else if (patch instanceof RenderPatch.UpdateProp prop) {
                requireId(prop.id(), "UpdateProp.id", i);
                if (prop.property() == null || prop.property().isBlank()) {
                    throw new IllegalArgumentException("UpdateProp.property cannot be blank at index " + i);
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
