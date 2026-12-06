package dev.kairo.renderer.android;

import dev.kairo.core.KairoId;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

final class BatchUndoJournalTest {

    private static final class FakeRecord {
        final KairoId id;
        KairoId parentId;
        final List<KairoId> childIds = new ArrayList<>();
        final Map<String, String> props = new LinkedHashMap<>();
        ComputedStyle style = ComputedStyle.empty();
        LayoutBounds bounds = LayoutBounds.ZERO;
        Set<VisualState> visualStates = Set.of();

        FakeRecord(KairoId id) {
            this.id = id;
        }
    }

    @Test
    void capturesOnlyTouchedNodesInOPWithoutFullTreeSnapshot() {
        BatchUndoJournal<FakeRecord> journal = new BatchUndoJournal<>();
        Map<KairoId, FakeRecord> tree = new LinkedHashMap<>();
        List<KairoId> ids = new ArrayList<>();
        for (int i = 0; i < 500; i++) {
            KairoId id = KairoId.next("n" + i);
            ids.add(id);
            FakeRecord rec = new FakeRecord(id);
            rec.props.put("text", "item-" + i);
            tree.put(id, rec);
        }

        journal.beginBatch(ids.get(0));
        FakeRecord touchedA = tree.get(ids.get(42));
        FakeRecord touchedB = tree.get(ids.get(300));
        journal.recordPropUndo(touchedA.id, touchedA, "text", true, "item-42");
        journal.recordBoundsUndo(touchedB.id, touchedB, touchedB.bounds);

        assertThat(journal.touchedNodeCount()).isEqualTo(2);
        journal.reset();
        assertThat(journal.touchedNodeCount()).isZero();
    }

    @Test
    void rollsBackPropDeltasStyleBoundsCreatedAndRemovedNodesAtomically() {
        BatchUndoJournal<FakeRecord> journal = new BatchUndoJournal<>();
        KairoId rootId = KairoId.next("root");
        KairoId existingId = KairoId.next("existing");
        KairoId removedId = KairoId.next("removed");
        KairoId createdId = KairoId.next("created");

        FakeRecord root = new FakeRecord(rootId);
        root.childIds.add(existingId);
        root.childIds.add(removedId);

        FakeRecord existing = new FakeRecord(existingId);
        existing.parentId = rootId;
        existing.props.put("text", "before");
        existing.props.put("stale", "drop");
        ComputedStyle origStyle = new ComputedStyle(Map.of("color", "#111111"));
        existing.style = origStyle;
        existing.bounds = new LayoutBounds(10, 20, 100, 40);
        existing.visualStates = Set.of(VisualState.FOCUSED);

        FakeRecord removed = new FakeRecord(removedId);
        removed.parentId = rootId;
        removed.props.put("label", "initial-label");

        Map<KairoId, FakeRecord> records = new LinkedHashMap<>();
        records.put(rootId, root);
        records.put(existingId, existing);
        records.put(removedId, removed);

        journal.beginBatch(rootId);

        // Mutate existing props multiple times, add a brand new key, remove an old key
        journal.recordPropUndo(existingId, existing, "text", true, existing.props.get("text"));
        existing.props.put("text", "after-1");
        journal.recordPropUndo(existingId, existing, "text", true, existing.props.get("text"));
        existing.props.put("text", "after-2");

        journal.recordPropUndo(existingId, existing, "added", false, null);
        existing.props.put("added", "ephemeral");

        journal.recordPropUndo(existingId, existing, "stale", true, existing.props.get("stale"));
        existing.props.remove("stale");

        journal.recordStyleUndo(existingId, existing, existing.style);
        existing.style = new ComputedStyle(Map.of("color", "#FFFFFF"));

        journal.recordBoundsUndo(existingId, existing, existing.bounds);
        existing.bounds = new LayoutBounds(50, 60, 200, 80);

        journal.recordVisualStatesUndo(existingId, existing, existing.visualStates);
        existing.visualStates = Set.of(VisualState.PRESSED);

        // Create a new node and insert under root
        records.put(createdId, new FakeRecord(createdId));
        journal.recordCreated(createdId);
        assertThat(journal.isCreatedInBatch(createdId)).isTrue();
        journal.recordStructureUndo(rootId, root, root.parentId, root.childIds);
        root.childIds.add(createdId);

        // Mutate a node before removing it, ensuring pre-batch state wins
        journal.recordPropUndo(removedId, removed, "label", true, removed.props.get("label"));
        removed.props.put("label", "mutated-before-remove");
        journal.recordFullRemoveUndo(
                removedId,
                removed,
                removed.parentId,
                removed.childIds,
                removed.props,
                removed.style,
                removed.bounds,
                removed.visualStates
        );
        root.childIds.remove(removedId);
        removed.parentId = null;
        removed.childIds.clear();
        records.remove(removedId);

        // Perform rollback
        for (KairoId cid : journal.createdIds()) {
            records.remove(cid);
        }
        for (BatchUndoJournal.NodeUndo<FakeRecord> u : journal.existingEntries()) {
            FakeRecord rec = u.record;
            records.put(rec.id, rec);
            if (u.hasParentUndo) rec.parentId = u.origParentId;
            if (u.hasChildIdsUndo) {
                rec.childIds.clear();
                rec.childIds.addAll(u.origChildIds);
            }
            if (u.hasStyleUndo) rec.style = u.origStyle;
            if (u.hasBoundsUndo) rec.bounds = u.origBounds;
            if (u.hasVisualStatesUndo) rec.visualStates = u.origVisualStates;
            if (u.hasPropsUndo) {
                if (u.fullPropsSnapshot != null) {
                    rec.props.clear();
                    rec.props.putAll(u.fullPropsSnapshot);
                } else if (u.propUndo != null) {
                    for (Map.Entry<String, String> delta : u.propUndo.entrySet()) {
                        if (delta.getValue() == BatchUndoJournal.MISSING_PROP_SENTINEL) {
                            rec.props.remove(delta.getKey());
                        } else {
                            rec.props.put(delta.getKey(), delta.getValue());
                        }
                    }
                }
            }
        }

        assertThat(records).containsOnlyKeys(rootId, existingId, removedId);
        assertThat(root.childIds).containsExactly(existingId, removedId);
        assertThat(existing.props).containsExactlyEntriesOf(Map.of("text", "before", "stale", "drop"));
        assertThat(existing.style).isEqualTo(origStyle);
        assertThat(existing.bounds).isEqualTo(new LayoutBounds(10, 20, 100, 40));
        assertThat(existing.visualStates).containsExactly(VisualState.FOCUSED);
        assertThat(removed.parentId).isEqualTo(rootId);
        assertThat(removed.props).containsExactlyEntriesOf(Map.of("label", "initial-label"));
    }

    @Test
    void propagatesChildBoundsOnlyWhenParentOriginChanges() {
        LayoutBounds base = new LayoutBounds(12, 24, 300, 200);
        LayoutBounds resizeOnly = new LayoutBounds(12, 24, 360, 480);
        LayoutBounds shiftedX = new LayoutBounds(16, 24, 300, 200);
        LayoutBounds shiftedY = new LayoutBounds(12, 32, 300, 200);

        assertThat(BatchUndoJournal.shouldPropagateBoundsToChildren(base, resizeOnly)).isFalse();
        assertThat(BatchUndoJournal.shouldPropagateBoundsToChildren(base, shiftedX)).isTrue();
        assertThat(BatchUndoJournal.shouldPropagateBoundsToChildren(base, shiftedY)).isTrue();
        assertThat(BatchUndoJournal.shouldPropagateBoundsToChildren(null, base)).isTrue();
        assertThat(BatchUndoJournal.shouldPropagateBoundsToChildren(base, null)).isTrue();
    }
}
