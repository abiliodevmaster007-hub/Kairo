package dev.kairo.runtime;

import dev.kairo.annotations.UIState;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.form.FormController;
import dev.kairo.components.input.InputComponents;
import dev.kairo.components.list.KairoListDiff;
import dev.kairo.components.navigation.NavigationComponents;
import dev.kairo.core.KairoId;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.events.CommonEvents;
import dev.kairo.navigation.Router;
import dev.kairo.state.State;
import dev.kairo.testkit.EventTestDriver;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Full-frame performance benchmark suite exercising end-to-end XML build,
 * KCSS resolution, LayoutEngine (measure/distribute/overflow), leaf measurer,
 * Reconciler diffing, and Renderer patch application across realistic interactions.
 */
final class FullFramePerformanceBenchmarkTest {

    public record CatalogItem(String id, String label) {}

    public static final class BenchFormScreen extends KairoScreen {
        @UIState
        String query = "";

        public final State<List<CatalogItem>> rows = State.of(buildItems(500));

        public String querySummary() {
            return "Filtro: " + query;
        }

        public void onQueryChanged(String next) {
            setState(() -> query = next != null ? next : "");
        }

        public void onSubmit() {}
    }

    public static final class BenchShellView extends KairoView<Void> {
        @UIState
        String headerTitle = "Painel Bench";

        @UIState
        int badgeCount = 1;

        public void ping() {
            setState(() -> badgeCount++);
        }
    }

    public static final class BenchListFragment extends KairoView<Void> {
        @UIState
        String query = "";

        public final State<List<CatalogItem>> items = State.of(buildItems(500));

        public void onQueryChanged(String next) {
            setState(() -> query = next != null ? next : "");
        }

        public void openDetail() {
            navigate().to("detail");
        }
    }

    public static final class BenchDetailFragment extends KairoView<Void> {
        @UIState
        String note = "Detalhes";

        public void goBack() {
            navigate().back();
        }
    }

    @Test
    void typingInFormInsideComplexScreenMeetsBudgetAndReportsGranularMetrics() {
        ComponentRegistry registry = fullRegistry();

        String xml = """
                <Screen id="benchFormScreen" target="dev.kairo.runtime.FullFramePerformanceBenchmarkTest$BenchFormScreen">
                  <Column id="rootCol" padding="12" gap="8">
                    <TopBar id="topBar" title="Benchmarks"/>
                    <Text id="statusLabel" class="subtitle" value="{querySummary}"/>
                    <Form id="searchForm">
                      <Input id="searchInput" class="field" value="{query}" onChange="onQueryChanged"/>
                      <Button id="submitBtn" class="btn" onClick="onSubmit">Aplicar</Button>
                    </Form>
                    <List id="catalogList"
                          items="{rows}"
                          key="id"
                          estimatedItemHeight="44"
                          overscan="2"
                          style="height: 440px">
                      <Item for="{rows}" key="{item.id}">
                        <Row class="row-item">
                          <Text value="{item.label}"/>
                        </Row>
                      </Item>
                    </List>
                  </Column>
                </Screen>
                """;

        var doc = new KairoXmlParser().parseDocument("bench_form.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        CssStylesheet sheet = new KairoCssParser().parse("""
                Screen { background: #0F172A; }
                .subtitle { color: #94A3B8; font-size: 14px; }
                .field { background: #1E293B; color: #F8FAFC; padding: 8px; }
                .btn { background: #4F46E5; color: #FFFFFF; radius: 8px; }
                .row-item { padding: 6px; }
                """);

        BenchFormScreen screenModel = new BenchFormScreen();
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.mount(doc, sheet, screenModel, Fixtures.STANDARD_PHONE);
        runtime.verifyRendererConsistency();

        EventTestDriver driver = new EventTestDriver(renderer);
        // Warm-up JIT and caching paths, then measure 50 incremental typing frames
        for (int i = 0; i < 25; i++) {
            driver.typeText("searchInput", "warm-" + i);
        }
        int historyAfterWarmup = runtime.metricsHistory().size();

        for (int i = 0; i < 50; i++) {
            driver.typeText("searchInput", "kairo-item-" + i);
        }

        List<RuntimeMetrics> allFrames = runtime.metricsHistory();
        List<RuntimeMetrics> typingFrames = allFrames.subList(historyAfterWarmup, allFrames.size());
        assertThat(typingFrames).hasSize(50);

        RuntimeMetrics.FrameStatsSummary summary = RuntimeMetrics.summarize(typingFrames);
        for (RuntimeMetrics frame : typingFrames) {
            assertThat(frame.nodesCreated()).isZero();
            assertThat(frame.nodesMoved()).isZero();
            assertThat(frame.nodesRemoved()).isZero();
            assertThat(frame.nodesChanged()).isGreaterThanOrEqualTo(1);
            assertThat(frame.layoutMillis()).isGreaterThanOrEqualTo(0.0);
            assertThat(frame.leafMeasureCalls()).isPositive();
            assertThat(frame.leafMeasureNanos()).isLessThanOrEqualTo(frame.totalNanos());
            assertThat(frame.layoutMeasureNanos()).isLessThanOrEqualTo(frame.layoutNanos() + 500_000L);
        }

        assertThat(summary.frameCount()).isEqualTo(50);
        assertThat(summary.p95TotalMillis()).isLessThan(25.0);
        assertThat(summary.maxTotalMillis()).isLessThan(50.0);
        assertThat(runtime.styleCacheHits()).isPositive();
        assertThat(runtime.layoutLeafCacheHits()).isPositive();

        runtime.verifyRendererConsistency();
        runtime.destroy();
    }

    @Test
    void scrollingVirtualizedListThroughTwoThousandItemsMaintainsLowNodeCountAndFrameBudget() {
        ComponentRegistry registry = fullRegistry();

        String xml = """
                <Screen id="scrollBench">
                  <List id="scrollList"
                        items="{rows}"
                        key="id"
                        estimatedItemHeight="48"
                        overscan="2"
                        style="height: 480px">
                    <Item for="{rows}" key="{item.id}">
                      <Row class="row">
                        <Text value="{item.label}"/>
                      </Row>
                    </Item>
                  </List>
                </Screen>
                """;

        var doc = new KairoXmlParser().parseDocument("bench_scroll.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        State<List<CatalogItem>> rows = State.of(buildItems(2_000));
        KairoRuntime.ScreenModel model = new KairoRuntime.ScreenModel() {
            @Override public Map<String, Supplier<Object>> exposedBindings() { return Map.of("rows", () -> rows); }
            @Override public Map<String, State<String>> twoWayStringStates() { return Map.of(); }
            @Override public Map<String, Runnable> actions() { return Map.of(); }
        };

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.mount(doc, CssStylesheet.empty(), model, Fixtures.STANDARD_PHONE);
        KairoId listId = renderer.findByLogicalId("scrollList").id();

        // Warm up JIT, reconciler block-list paths, and grace-frame identity eviction
        for (int warm = 1; warm <= 10; warm++) {
            renderer.dispatch(new CommonEvents.ScrollEvent(listId, 0.0, warm * 1_920.0));
            assertThat(renderer.mountedIds().size()).isLessThan(50);
        }

        int beforeScrollFrames = runtime.metricsHistory().size();
        for (int step = 11; step <= 40; step++) {
            renderer.dispatch(new CommonEvents.ScrollEvent(listId, 0.0, step * 1_920.0));
            assertThat(renderer.mountedIds().size()).isLessThan(50);
        }
        for (int step = 39; step >= 30; step--) {
            renderer.dispatch(new CommonEvents.ScrollEvent(listId, 0.0, step * 1_920.0));
            assertThat(renderer.mountedIds().size()).isLessThan(50);
        }

        List<RuntimeMetrics> scrollFrames = runtime.metricsHistory()
                .subList(beforeScrollFrames, runtime.metricsHistory().size());
        assertThat(scrollFrames).isNotEmpty();

        RuntimeMetrics.FrameStatsSummary summary = RuntimeMetrics.summarize(scrollFrames);
        assertThat(summary.p95TotalMillis()).isLessThan(16.67);
        assertThat(runtime.styleCacheHits()).isPositive();
        assertThat(runtime.layoutLeafCacheHits()).isPositive();
        runtime.verifyRendererConsistency();
        runtime.destroy();
    }

    @Test
    void slotRouteTransitionsAndStateTransactionsProduceCleanSingleFrameMetrics() {
        ComponentRegistry registry = fullRegistry();

        String routesXml = """
                <Routes initial="list">
                  <Route name="shell" view="shell.xml" shell="true">
                    <Route name="list" path="/list" view="fragments/list.xml"/>
                    <Route name="detail" path="/detail" view="fragments/detail.xml"/>
                  </Route>
                </Routes>
                """;
        String shellXml = """
                <Screen id="benchShell" target="dev.kairo.runtime.FullFramePerformanceBenchmarkTest$BenchShellView">
                  <Column id="shellCol" padding="8" gap="8">
                    <TopBar id="shellTop" title="{headerTitle}"/>
                    <Text id="pingCount" value="{badgeCount}"/>
                    <Button id="pingBtn" onClick="ping">Ping</Button>
                    <Slot id="mainSlot" name="content"/>
                  </Column>
                </Screen>
                """;
        String listFragXml = """
                <Fragment id="listFrag" target="dev.kairo.runtime.FullFramePerformanceBenchmarkTest$BenchListFragment">
                  <Column gap="8">
                    <Input id="fragInput" value="{query}" onChange="onQueryChanged"/>
                    <Button id="btnOpenDetail" onClick="openDetail">Abrir</Button>
                    <List id="fragList" items="{items}" key="id" estimatedItemHeight="44" style="height: 360px">
                      <Item for="{items}" key="{item.id}">
                        <Text value="{item.label}"/>
                      </Item>
                    </List>
                  </Column>
                </Fragment>
                """;
        String detailFragXml = """
                <Fragment id="detailFrag" target="dev.kairo.runtime.FullFramePerformanceBenchmarkTest$BenchDetailFragment">
                  <Column gap="8">
                    <Text id="detailText" value="{note}"/>
                    <Button id="btnBack" onClick="goBack">Voltar</Button>
                  </Column>
                </Fragment>
                """;

        KairoXmlParser parser = new KairoXmlParser();
        var routesDoc = parser.parseDocument("routes.xml", routesXml);
        assertThat(routesDoc.diagnostics().hasErrors()).isFalse();

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.registerXmlView("shell.xml", shellXml);
        runtime.registerXmlView("fragments/list.xml", listFragXml);
        runtime.registerXmlView("fragments/detail.xml", detailFragXml);
        runtime.mountRoutes(routesDoc, CssStylesheet.empty(), Fixtures.STANDARD_PHONE);
        runtime.verifyRendererConsistency();

        int framesAfterMount = runtime.metricsHistory().size();
        EventTestDriver driver = new EventTestDriver(renderer);
        driver.click("btnOpenDetail");
        runtime.verifyRendererConsistency();
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("detail");
        assertThat(runtime.metricsHistory().size()).isGreaterThan(framesAfterMount);

        driver.click("btnBack");
        runtime.verifyRendererConsistency();
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("list");

        // Coalesced batch must emit 1 single runtime frame across multiple updates
        int framesBeforeBatch = runtime.metricsHistory().size();
        runtime.batch(() -> {
            driver.click("pingBtn");
            driver.click("pingBtn");
            driver.typeText("fragInput", "coalesced");
        });
        assertThat(runtime.metricsHistory().size() - framesBeforeBatch).isEqualTo(1);
        assertThat(renderer.findByLogicalId("pingCount").props.get("text")).isEqualTo("3");
        assertThat(runtime.metricsSummary().frameCount()).isEqualTo(runtime.metricsHistory().size());

        runtime.destroy();
    }

    private static ComponentRegistry fullRegistry() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        FormController.registerAll(registry);
        KairoListDiff.registerAll(registry);
        Router.registerAll(registry);
        NavigationComponents.registerAll(registry);
        return registry;
    }

    private static List<CatalogItem> buildItems(int count) {
        List<CatalogItem> items = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            items.add(new CatalogItem("item-" + i, "Registo #" + i));
        }
        return items;
    }
}
