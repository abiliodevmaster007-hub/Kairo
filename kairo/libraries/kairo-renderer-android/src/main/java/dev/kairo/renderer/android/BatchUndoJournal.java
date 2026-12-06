package dev.kairo.renderer.android;

import dev.kairo.core.KairoId;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * O(P) lazy per-batch undo journal for atomic {@link KairoRenderEngine} rollback.
 * Records original state only for nodes actually mutated during a patch batch,
 * eliminating O(N) full-tree deep cloning on normal non-failing frames.
 */
final class BatchUndoJournal<R> {
    static final String MISSING_PROP_SENTINEL = new String("<kairo_missing_prop>");

    static final class NodeUndo<R> {
        final KairoId id;
        final R record;

        boolean hasParentUndo;
        KairoId origParentId;

        boolean hasChildIdsUndo;
        List<KairoId> origChildIds;

        boolean hasPropsUndo;
        Map<String, String> propUndo;
        Map<String, String> fullPropsSnapshot;

        boolean hasStyleUndo;
        ComputedStyle origStyle;

        boolean hasBoundsUndo;
        LayoutBounds origBounds;

        boolean hasVisualStatesUndo;
        Set<VisualState> origVisualStates;

        boolean wasRemoved;

        NodeUndo(KairoId id, R record) {
            this.id = id;
            this.record = record;
        }
    }

    private KairoId prevRootId;
    private final Map<KairoId, NodeUndo<R>> existingEntries = new LinkedHashMap<>();
    private final List<KairoId> createdIds = new ArrayList<>();
    private final Set<KairoId> createdIdSet = new HashSet<>();

    void beginBatch(KairoId currentRootId) {
        reset();
        this.prevRootId = currentRootId;
    }

    void reset() {
        prevRootId = null;
        existingEntries.clear();
        createdIds.clear();
        createdIdSet.clear();
    }

    KairoId prevRootId() {
        return prevRootId;
    }

    List<KairoId> createdIds() {
        return createdIds;
    }

    Collection<NodeUndo<R>> existingEntries() {
        return existingEntries.values();
    }

    int touchedNodeCount() {
        return existingEntries.size() + createdIds.size();
    }

    boolean isCreatedInBatch(KairoId id) {
        return id != null && createdIdSet.contains(id);
    }

    void recordCreated(KairoId id) {
        if (id != null && createdIdSet.add(id)) {
            createdIds.add(id);
        }
    }

    private NodeUndo<R> getOrCreateEntry(KairoId id, R record) {
        NodeUndo<R> entry = existingEntries.get(id);
        if (entry == null) {
            entry = new NodeUndo<>(id, record);
            existingEntries.put(id, entry);
        }
        return entry;
    }

    void recordPropUndo(KairoId id, R record, String property, boolean hadKey, String previousValue) {
        if (id == null || record == null || property == null || isCreatedInBatch(id)) {
            return;
        }
        NodeUndo<R> entry = getOrCreateEntry(id, record);
        entry.hasPropsUndo = true;
        if (entry.fullPropsSnapshot != null) {
            return;
        }
        if (entry.propUndo == null) {
            entry.propUndo = new LinkedHashMap<>(4);
        }
        if (!entry.propUndo.containsKey(property)) {
            entry.propUndo.put(property, hadKey ? previousValue : MISSING_PROP_SENTINEL);
        }
    }

    void recordStyleUndo(KairoId id, R record, ComputedStyle previousStyle) {
        if (id == null || record == null || isCreatedInBatch(id)) {
            return;
        }
        NodeUndo<R> entry = getOrCreateEntry(id, record);
        if (!entry.hasStyleUndo) {
            entry.hasStyleUndo = true;
            entry.origStyle = previousStyle;
        }
    }

    void recordBoundsUndo(KairoId id, R record, LayoutBounds previousBounds) {
        if (id == null || record == null || isCreatedInBatch(id)) {
            return;
        }
        NodeUndo<R> entry = getOrCreateEntry(id, record);
        if (!entry.hasBoundsUndo) {
            entry.hasBoundsUndo = true;
            entry.origBounds = previousBounds;
        }
    }

    void recordVisualStatesUndo(KairoId id, R record, Set<VisualState> previousStates) {
        if (id == null || record == null || isCreatedInBatch(id)) {
            return;
        }
        NodeUndo<R> entry = getOrCreateEntry(id, record);
        if (!entry.hasVisualStatesUndo) {
            entry.hasVisualStatesUndo = true;
            entry.origVisualStates = previousStates;
        }
    }

    void recordParentPointerUndo(KairoId id, R record, KairoId previousParentId) {
        if (id == null || record == null || isCreatedInBatch(id)) {
            return;
        }
        NodeUndo<R> entry = getOrCreateEntry(id, record);
        if (!entry.hasParentUndo) {
            entry.hasParentUndo = true;
            entry.origParentId = previousParentId;
        }
    }

    void recordStructureUndo(KairoId id, R record, KairoId previousParentId, List<KairoId> currentChildIds) {
        if (id == null || record == null || isCreatedInBatch(id)) {
            return;
        }
        NodeUndo<R> entry = getOrCreateEntry(id, record);
        if (!entry.hasParentUndo) {
            entry.hasParentUndo = true;
            entry.origParentId = previousParentId;
        }
        if (!entry.hasChildIdsUndo) {
            entry.hasChildIdsUndo = true;
            entry.origChildIds = new ArrayList<>(currentChildIds);
        }
    }

    void recordFullRemoveUndo(
            KairoId id,
            R record,
            KairoId previousParentId,
            List<KairoId> currentChildIds,
            Map<String, String> currentProps,
            ComputedStyle currentStyle,
            LayoutBounds currentBounds,
            Set<VisualState> currentVisualStates) {
        if (id == null || record == null || isCreatedInBatch(id)) {
            return;
        }
        NodeUndo<R> entry = getOrCreateEntry(id, record);
        entry.wasRemoved = true;
        if (!entry.hasParentUndo) {
            entry.hasParentUndo = true;
            entry.origParentId = previousParentId;
        }
        if (!entry.hasChildIdsUndo) {
            entry.hasChildIdsUndo = true;
            entry.origChildIds = new ArrayList<>(currentChildIds);
        }
        if (entry.fullPropsSnapshot == null) {
            entry.hasPropsUndo = true;
            Map<String, String> restored = new LinkedHashMap<>(currentProps);
            if (entry.propUndo != null) {
                for (Map.Entry<String, String> delta : entry.propUndo.entrySet()) {
                    if (delta.getValue() == MISSING_PROP_SENTINEL) {
                        restored.remove(delta.getKey());
                    } else {
                        restored.put(delta.getKey(), delta.getValue());
                    }
                }
            }
            entry.fullPropsSnapshot = restored;
        }
        if (!entry.hasStyleUndo) {
            entry.hasStyleUndo = true;
            entry.origStyle = currentStyle;
        }
        if (!entry.hasBoundsUndo) {
            entry.hasBoundsUndo = true;
            entry.origBounds = currentBounds;
        }
        if (!entry.hasVisualStatesUndo) {
            entry.hasVisualStatesUndo = true;
            entry.origVisualStates = currentVisualStates;
        }
    }

    static boolean shouldPropagateBoundsToChildren(LayoutBounds previousBounds, LayoutBounds nextBounds) {
        if (previousBounds == null || nextBounds == null) {
            return true;
        }
        return Double.compare(previousBounds.x(), nextBounds.x()) != 0
                || Double.compare(previousBounds.y(), nextBounds.y()) != 0;
    }
}
