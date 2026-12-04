package dev.kairo.runtime;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.list.KairoListDiff;
import dev.kairo.core.KairoId;
import dev.kairo.css.CssStylesheet;
import dev.kairo.events.CommonEvents;
import dev.kairo.layout.OverflowPolicy;
import dev.kairo.state.State;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

final class ListVirtualizationTest {

    public record RowEntry(String id, String title) {}

    @Test
    void virtualizesTenThousandItemListWithItemForAndUpdatesIncrementallyOnScroll() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        KairoListDiff.registerAll(registry);

        String xml = """
                <Screen id="root">
                  <List id="bigList"
                        items="{rows}"
                        key="id"
                        estimatedItemHeight="50"
                        overscan="2"
                        onScroll="handleScroll"
                        style="height: 500px">
                    <Item for="{rows}" key="{item.id}">
                      <Row class="row">
                        <Text value="{item.title}"/>
                      </Row>
                    </Item>
                  </List>
                </Screen>
                """;
        var doc = new KairoXmlParser().parseDocument("virtual_list.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        List<RowEntry> tenThousand = generateRows(10_000);
        State<List<RowEntry>> rowsState = State.of(tenThousand);
        AtomicInteger scrollCallbackCount = new AtomicInteger();

        KairoRuntime.ScreenModel model = modelOf(
                Map.of("rows", () -> rowsState),
                Map.of("handleScroll", scrollCallbackCount::incrementAndGet)
        );

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setStrictConsistencyChecks(true);
        runtime.mount(doc, CssStylesheet.empty(), model, Fixtures.STANDARD_PHONE);
        runtime.verifyRendererConsistency();

        KairoId listId = renderer.findByLogicalId("bigList").id();
        KairoRuntime.VirtualListWindow initialWindow = runtime.virtualListWindow(listId);
        assertThat(initialWindow).isNotNull();
        assertThat(initialWindow.totalItems()).isEqualTo(10_000);
        assertThat(initialWindow.startIndex()).isZero();
        assertThat(initialWindow.endIndex()).isEqualTo(11);
        assertThat(initialWindow.mountedItemCount()).isEqualTo(12);
        assertThat(initialWindow.topSpacerHeight()).isZero();
        assertThat(initialWindow.bottomSpacerHeight()).isEqualTo(499_400.0);
        assertThat(initialWindow.totalContentHeight()).isEqualTo(500_000.0);

        // Only Screen + List + 12*(Row + Text) + bottomSpacer = 27 mounted nodes (never 20,000+)
        assertThat(renderer.mountedIds().size()).isLessThan(40);
        assertThat(runtime.lastMetrics().layoutNodesProcessed()).isLessThan(40);
        assertThat(runtime.overflowInfo(listId).policy()).isEqualTo(OverflowPolicy.SCROLL);

        // Sub-row scroll offset should update scrollOffsetY without needless tree rebuilds
        int batchesBeforeJitter = runtime.patchHistory().size();
        renderer.dispatch(new CommonEvents.ScrollEvent(listId, 0.0, 12.0));
        assertThat(runtime.scrollOffsetY(listId)).isEqualTo(12.0);
        assertThat(scrollCallbackCount.get()).isEqualTo(1);
        assertThat(runtime.patchHistory().size()).isEqualTo(batchesBeforeJitter);

        // Deep scroll to item 500 (scrollY = 25,000px) updates active slice + spacers
        renderer.dispatch(new CommonEvents.ScrollEvent(listId, 0.0, 25_000.0));
        runtime.verifyRendererConsistency();

        KairoRuntime.VirtualListWindow midWindow = runtime.virtualListWindow(listId);
        assertThat(midWindow.startIndex()).isEqualTo(498);
        assertThat(midWindow.endIndex()).isEqualTo(511);
        assertThat(midWindow.mountedItemCount()).isEqualTo(14);
        assertThat(midWindow.topSpacerHeight()).isEqualTo(24_900.0);
        assertThat(midWindow.bottomSpacerHeight()).isEqualTo(474_400.0);
        assertThat(renderer.mountedIds().size()).isLessThan(45);

        VirtualNode listNode = runtime.currentTree().children().get(0);
        assertThat(listNode.children().get(0).props()).containsEntry("__virtualSpacer", "__virtual_spacer_top");
        assertThat(listNode.children().get(0).bounds().height()).isEqualTo(24_900.0);
        assertThat(listNode.children().get(listNode.children().size() - 1).props())
                .containsEntry("__virtualSpacer", "__virtual_spacer_bottom");
        assertThat(listNode.children().get(listNode.children().size() - 1).bounds().height()).isEqualTo(474_400.0);

        runtime.destroy();
        assertThat(renderer.mountedIds()).isEmpty();
    }

    @Test
    void supportsTemplateTagVirtualizationAndDisablingVirtualization() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        KairoListDiff.registerAll(registry);

        String templateXml = """
                <Screen id="root">
                  <List id="tplList" items="{rows}" key="item.id" estimatedItemHeight="40" overscan="1" style="height: 200px">
                    <template>
                      <Text value="{item.title}"/>
                    </template>
                  </List>
                </Screen>
                """;
        var doc = new KairoXmlParser().parseDocument("tpl_list.xml", templateXml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        State<List<RowEntry>> rowsState = State.of(generateRows(5_000));
        KairoRuntime.ScreenModel model = modelOf(Map.of("rows", () -> rowsState), Map.of());

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.mount(doc, CssStylesheet.empty(), model, Fixtures.STANDARD_PHONE);

        KairoId listId = renderer.findByLogicalId("tplList").id();
        KairoRuntime.VirtualListWindow win = runtime.virtualListWindow(listId);
        assertThat(win.totalItems()).isEqualTo(5_000);
        assertThat(win.startIndex()).isZero();
        assertThat(win.endIndex()).isEqualTo(5); // 5 visible + 1 overscan
        assertThat(renderer.mountedIds().size()).isLessThan(15);

        renderer.dispatch(new CommonEvents.ScrollEvent(listId, 0.0, 4_000.0));
        KairoRuntime.VirtualListWindow scrolledWin = runtime.virtualListWindow(listId);
        assertThat(scrolledWin.startIndex()).isEqualTo(99);
        assertThat(scrolledWin.endIndex()).isEqualTo(105);
        runtime.verifyRendererConsistency();
        runtime.destroy();

        // Explicit virtualized="false" mounts all items with zero spacer nodes
        String unvirtualizedXml = """
                <Screen id="root">
                  <List id="flatList" items="{rows}" key="id" virtualized="false">
                    <Item for="{rows}" key="{item.id}">
                      <Text value="{item.title}"/>
                    </Item>
                  </List>
                </Screen>
                """;
        var flatDoc = new KairoXmlParser().parseDocument("flat_list.xml", unvirtualizedXml);
        State<List<RowEntry>> smallRows = State.of(generateRows(30));
        KairoRuntime flatRuntime = new KairoRuntime(registry, renderer);
        flatRuntime.mount(flatDoc, CssStylesheet.empty(), modelOf(Map.of("rows", () -> smallRows), Map.of()), Fixtures.STANDARD_PHONE);
        VirtualNode flatList = flatRuntime.currentTree().children().get(0);
        assertThat(flatList.children()).hasSize(30);
        assertThat(flatList.children().get(0).props()).doesNotContainKey("__virtualSpacer");
        flatRuntime.destroy();
    }

    @Test
    void evictsScrolledOffIdentitiesAfterGraceFramesKeepingRetainedIdentitiesBounded() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        KairoListDiff.registerAll(registry);

        String xml = """
                <Screen id="root">
                  <List id="bigList" items="{rows}" key="id" estimatedItemHeight="50" overscan="2" style="height: 400px">
                    <Item for="{rows}" key="{item.id}">
                      <Text value="{item.title}"/>
                    </Item>
                  </List>
                </Screen>
                """;
        var doc = new KairoXmlParser().parseDocument("gc_list.xml", xml);
        State<List<RowEntry>> rowsState = State.of(generateRows(10_000));

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setIdentityGraceFrames(2);
        runtime.mount(doc, CssStylesheet.empty(), modelOf(Map.of("rows", () -> rowsState), Map.of()), Fixtures.STANDARD_PHONE);

        KairoId listId = renderer.findByLogicalId("bigList").id();
        for (int step = 1; step <= 8; step++) {
            renderer.dispatch(new CommonEvents.ScrollEvent(listId, 0.0, step * 5_000.0));
        }
        // Advance past grace window with no further active-window changes
        for (int g = 0; g <= runtime.identityGraceFrames(); g++) {
            runtime.recompute();
        }
        // Root + List + 2 spacers + 12 active Text items = ~16 identities retained
        assertThat(runtime.retainedIdentityCount()).isLessThan(30);
        runtime.destroy();
    }

    private static List<RowEntry> generateRows(int count) {
        List<RowEntry> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new RowEntry("row-" + i, "Item #" + i));
        }
        return list;
    }

    private static KairoRuntime.ScreenModel modelOf(
            Map<String, Supplier<Object>> bindings,
            Map<String, Runnable> actions) {
        return new KairoRuntime.ScreenModel() {
            @Override
            public Map<String, Supplier<Object>> exposedBindings() { return bindings; }

            @Override
            public Map<String, State<String>> twoWayStringStates() { return Map.of(); }

            @Override
            public Map<String, Runnable> actions() { return actions; }
        };
    }
}
