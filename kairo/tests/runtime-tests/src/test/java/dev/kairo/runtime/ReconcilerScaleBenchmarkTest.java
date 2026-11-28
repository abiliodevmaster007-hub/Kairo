package dev.kairo.runtime;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.core.KairoId;
import dev.kairo.core.SourceLocation;
import dev.kairo.core.StableKey;
import dev.kairo.css.CssStylesheet;
import dev.kairo.events.CommonEvents;
import dev.kairo.ir.NodeIR;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.style.ComputedStyle;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

final class ReconcilerScaleBenchmarkTest {

    @Test
    void keyedReconciliationScalesLinearlyAcrossTenToTenThousandChildren() {
        Reconciler reconciler = new Reconciler();
        int[] scales = { 10, 100, 1_000, 10_000 };

        for (int size : scales) {
            List<VirtualNode> prevChildren = new ArrayList<>(size);
            List<VirtualNode> nextTailToHead = new ArrayList<>(size);
            List<VirtualNode> nextHeadToTail = new ArrayList<>(size);
            for (int i = 0; i < size; i++) {
                StableKey key = StableKey.of("row-" + i);
                KairoId id = KairoId.next("r" + i);
                prevChildren.add(rowNode(id, key, "Item " + i));
            }
            nextTailToHead.add(prevChildren.get(size - 1));
            for (int i = 0; i < size - 1; i++) {
                nextTailToHead.add(prevChildren.get(i));
            }
            for (int i = 1; i < size; i++) {
                nextHeadToTail.add(prevChildren.get(i));
            }
            nextHeadToTail.add(prevChildren.get(0));

            VirtualNode prevRoot = new VirtualNode(KairoId.next("list"), "Column", "list", null,
                    Map.of(), ComputedStyle.empty(), Set.of(), Map.of(), prevChildren);
            VirtualNode tailRotatedRoot = new VirtualNode(prevRoot.id(), "Column", "list", null,
                    Map.of(), ComputedStyle.empty(), Set.of(), Map.of(), nextTailToHead);
            VirtualNode headRotatedRoot = new VirtualNode(prevRoot.id(), "Column", "list", null,
                    Map.of(), ComputedStyle.empty(), Set.of(), Map.of(), nextHeadToTail);

            long startNs = System.nanoTime();
            List<RenderPatch> patchesTail = reconciler.diff(prevRoot, tailRotatedRoot);
            List<RenderPatch> patchesHead = reconciler.diff(prevRoot, headRotatedRoot);
            long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

            assertThat(patchesTail).hasSize(1);
            assertThat(patchesTail.get(0)).isInstanceOf(RenderPatch.MoveChild.class);
            assertThat(patchesHead).hasSize(1);
            assertThat(patchesHead.get(0)).isInstanceOf(RenderPatch.MoveChild.class);
            assertThat(elapsedMs).isLessThan(2_000L);
        }
    }

    @Test
    void handlesFullTenThousandItemReversalAndMixedBatchWithinBudgetAndExactOrder() {
        Reconciler reconciler = new Reconciler();
        int size = 10_000;
        List<VirtualNode> prevChildren = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            prevChildren.add(rowNode(KairoId.next("rev" + i), StableKey.of("rev-" + i), "Item " + i));
        }
        List<VirtualNode> reversed = new ArrayList<>(prevChildren);
        Collections.reverse(reversed);

        VirtualNode prevRoot = new VirtualNode(KairoId.next("col"), "Column", "col", null,
                Map.of(), ComputedStyle.empty(), Set.of(), Map.of(), prevChildren);
        VirtualNode nextRoot = new VirtualNode(prevRoot.id(), "Column", "col", null,
                Map.of(), ComputedStyle.empty(), Set.of(), Map.of(), reversed);

        long startNs = System.nanoTime();
        List<RenderPatch> patches = reconciler.diff(prevRoot, nextRoot);
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

        assertThat(patches).hasSize(size - 1);
        assertThat(elapsedMs).isLessThan(2_000L);

        FakeRenderer renderer = new FakeRenderer();
        renderer.mountRoot(prevRoot.id(), prevRoot.componentType(), ignored -> {});
        renderer.apply(reconciler.diff(null, prevRoot));
        renderer.apply(patches);

        List<KairoId> expectedOrder = reversed.stream().map(VirtualNode::id).toList();
        assertThat(renderer.inspectTree().nodes().get(prevRoot.id()).childIds()).isEqualTo(expectedOrder);
    }

    @Test
    void handlesBulkInsertionsRemovalsAndMiddleShufflesAtOneThousandNodesWithRendererParity() {
        Reconciler reconciler = new Reconciler();
        int size = 1_000;
        List<VirtualNode> prevChildren = new ArrayList<>(size);
        for (int i = 0; i < size; i++) {
            prevChildren.add(rowNode(KairoId.next("n" + i), StableKey.of("k-" + i), "v" + i));
        }

        // Remove all even indices, keep odd indices reversed, append 200 new nodes
        List<VirtualNode> nextChildren = new ArrayList<>();
        for (int i = size - 1; i >= 0; i -= 2) {
            VirtualNode existing = prevChildren.get(i);
            nextChildren.add(rowNode(existing.id(), existing.stableKey(), "updated-" + i));
        }
        for (int i = 0; i < 200; i++) {
            nextChildren.add(rowNode(KairoId.next("new" + i), StableKey.of("new-" + i), "fresh-" + i));
        }

        VirtualNode prevRoot = new VirtualNode(KairoId.next("col"), "Column", "col", null,
                Map.of(), ComputedStyle.empty(), Set.of(), Map.of(), prevChildren);
        VirtualNode nextRoot = new VirtualNode(prevRoot.id(), "Column", "col", null,
                Map.of(), ComputedStyle.empty(), Set.of(), Map.of(), nextChildren);

        long startNs = System.nanoTime();
        List<RenderPatch> patches = reconciler.diff(prevRoot, nextRoot);
        long elapsedMs = (System.nanoTime() - startNs) / 1_000_000L;

        long removedCount = patches.stream().filter(RenderPatch.RemoveNode.class::isInstance).count();
        long createdCount = patches.stream().filter(RenderPatch.CreateNode.class::isInstance).count();
        assertThat(removedCount).isEqualTo(500);
        assertThat(createdCount).isEqualTo(200);
        assertThat(elapsedMs).isLessThan(2_000L);

        FakeRenderer renderer = new FakeRenderer();
        renderer.mountRoot(prevRoot.id(), prevRoot.componentType(), ignored -> {});
        renderer.apply(reconciler.diff(null, prevRoot));
        renderer.apply(patches);

        List<KairoId> expectedOrder = nextChildren.stream().map(VirtualNode::id).toList();
        assertThat(renderer.inspectTree().nodes().get(prevRoot.id()).childIds()).isEqualTo(expectedOrder);
    }

    @Test
    void longSessionDynamicKeyedChurnBoundsIdentitiesScopesAndListeners() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setIdentityGraceFrames(1);
        runtime.setStrictConsistencyChecks(true);

        KairoRuntime.ScreenModel emptyModel = new KairoRuntime.ScreenModel() {
            @Override public Map<String, java.util.function.Supplier<Object>> exposedBindings() { return Map.of(); }
            @Override public Map<String, dev.kairo.state.State<String>> twoWayStringStates() { return Map.of(); }
            @Override public Map<String, Runnable> actions() { return Map.of(); }
        };

        SourceLocation loc = new SourceLocation("churn.xml", 1, 1);
        for (int cycle = 0; cycle < 20; cycle++) {
            List<NodeIR> rows = new ArrayList<>(50);
            for (int i = 0; i < 50; i++) {
                String key = "item-" + cycle + "-" + i;
                rows.add(new NodeIR(
                        "Text",
                        key,
                        key,
                        List.of(),
                        Map.of("value", key),
                        Map.of(),
                        Map.of(),
                        null,
                        List.of(),
                        loc
                ));
            }
            NodeIR screen = new NodeIR("Screen", "rootScreen", null, List.of(),
                    Map.of(), Map.of(), Map.of(), null, rows, loc);
            runtime.mount(screen, CssStylesheet.empty(), emptyModel, Fixtures.STANDARD_PHONE);
            for (NodeIR row : rows) {
                KairoId rowId = renderer.findByLogicalId(row.logicalId()).id();
                runtime.addEventListener(rowId, CommonEvents.ClickEvent.class, e -> {});
            }
            assertThat(runtime.ownedNodeScopeCount()).isEqualTo(50);

            // Advance grace frames on an empty screen to force eviction
            NodeIR emptyScreen = new NodeIR("Screen", "rootScreen", null, List.of(),
                    Map.of(), Map.of(), Map.of(), null, List.of(), loc);
            runtime.mount(emptyScreen, CssStylesheet.empty(), emptyModel, Fixtures.STANDARD_PHONE);
            runtime.recompute();
            runtime.recompute();

            assertThat(runtime.retainedIdentityCount()).isEqualTo(1);
            assertThat(runtime.ownedNodeScopeCount()).isZero();
            assertThat(runtime.retainedListenerDisposableCount()).isZero();
        }

        runtime.destroy();
    }

    private static VirtualNode rowNode(KairoId id, StableKey key, String text) {
        return new VirtualNode(id, "Text", null, key,
                Map.of("value", text), ComputedStyle.empty(), Set.of(), Map.of(), List.of());
    }
}
