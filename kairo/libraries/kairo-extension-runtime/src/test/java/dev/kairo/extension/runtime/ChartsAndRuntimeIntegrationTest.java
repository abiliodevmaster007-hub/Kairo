package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ExtensionLifecycleState;
import dev.kairo.api.extension.ExtensionMetadata;
import dev.kairo.api.extension.KairoComponent;
import dev.kairo.api.extension.KairoContext;
import dev.kairo.api.extension.KairoExtension;
import dev.kairo.api.extension.RendererDelegate;
import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.core.Diagnostic;
import dev.kairo.core.KairoId;
import dev.kairo.css.CssStylesheet;
import dev.kairo.extensions.charts.ChartDataService;
import dev.kairo.ir.IRDocument;
import dev.kairo.ir.NodeIR;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.KairoScreen;
import dev.kairo.state.State;
import dev.kairo.style.ComputedStyle;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

final class ChartsAndRuntimeIntegrationTest {

    public static final class AnalyticsScreenModel extends KairoScreen {
        public final State<String> points = new State<>("10,40,25,80");
        public final State<String> gaugeLabel = new State<>("72%");
    }

    @Test
    void discoversChartsExtensionViaServiceLoaderRendersChartTagAndUnloadsCleanly() throws Exception {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);

        ExtensionManager manager = new ExtensionManager(registry, new CapabilityRegistry());
        List<ExtensionMetadata> found = manager.discoverClasspath();
        assertThat(found).extracting(ExtensionMetadata::id).contains("charts");

        manager.validateAll();
        manager.loadAll();
        manager.initializeAll();
        manager.activateAll();

        assertThat(manager.stateOf("charts")).isEqualTo(ExtensionLifecycleState.ACTIVE);
        assertThat(registry.contains("Chart")).isTrue();
        ChartDataService dataService = manager.services()
                .find(ChartDataService.SERVICE_ID, ChartDataService.class)
                .orElseThrow();
        assertThat(dataService.isActive()).isTrue();

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        AutoCloseable extensionAttachment = manager.attachRuntime(runtime);
        try {
            String xml = """
                    <Screen id="analytics" target="dev.kairo.extension.runtime.ChartsAndRuntimeIntegrationTest$AnalyticsScreenModel">
                      <Chart id="salesChart" type="line" title="Revenue" data="{points}" />
                    </Screen>
                    """;
            IRDocument doc = new KairoXmlParser().parseDocument("analytics.xml", xml);
            AnalyticsScreenModel model = new AnalyticsScreenModel();

            runtime.mountValidated(doc, CssStylesheet.empty(), model, Fixtures.STANDARD_PHONE);

            FakeRenderer.FakeNode chartCard = renderer.findByLogicalId("salesChart");
            assertThat(chartCard).isNotNull();
            assertThat(chartCard.componentType()).isEqualTo("Card");
            assertThat(chartCard.props.get("chartType")).isEqualTo("line");

            FakeRenderer.FakeNode bar0 = renderer.findByLogicalId("pt-0");
            FakeRenderer.FakeNode bar3 = renderer.findByLogicalId("pt-3");
            assertThat(bar0).isNotNull();
            assertThat(bar3).isNotNull();
            assertThat(bar3.props.get("chartPoint")).isEqualTo("80.0");

            // Reactive data update re-expands Chart IR
            model.points.set("10,120");
            assertThat(renderer.findByLogicalId("pt-1").props.get("chartPoint")).isEqualTo("120.0");

            // Unload extension -> <Chart /> is no longer valid in ComponentRegistry
            manager.unload("charts");
            assertThat(manager.stateOf("charts")).isEqualTo(ExtensionLifecycleState.UNLOADED);
            assertThat(registry.contains("Chart")).isFalse();
            assertThat(dataService.isActive()).isFalse();

            Diagnostic.Bag postUnloadDiag = runtime.validate(doc, model);
            assertThat(postUnloadDiag.hasErrors()).isTrue();
            assertThat(postUnloadDiag.all()).anyMatch(d -> "SEM_UNKNOWN_COMPONENT".equals(d.code()));

            runtime.destroy();
        } finally {
            extensionAttachment.close();
        }
    }

    @Test
    void invokesOptionalRendererDelegateLifecycleAndLeafMeasurerDuringKairoRuntimeRender() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        ExtensionManager manager = new ExtensionManager(registry, new CapabilityRegistry());

        List<String> delegateEvents = new ArrayList<>();
        RendererDelegate gaugeDelegate = new RendererDelegate() {
            @Override
            public String backendName() {
                return "fake-testkit";
            }

            @Override
            public LayoutEngine.LeafMeasurer leafMeasurer() {
                return (node, constraints) -> new LayoutEngine.MeasuredSize(140, 72);
            }

            @Override
            public void onMountNode(KairoId id, String componentType, Map<String, String> props, ComputedStyle style) {
                delegateEvents.add("mount:" + componentType + ":" + props.get("label"));
            }

            @Override
            public void onUpdateProps(KairoId id, String componentType, Map<String, String> props, ComputedStyle style) {
                delegateEvents.add("props:" + componentType + ":" + props.get("label"));
            }

            @Override
            public void onUpdateBounds(
                    KairoId id,
                    String componentType,
                    LayoutBounds bounds,
                    Map<String, String> props,
                    ComputedStyle style) {
                delegateEvents.add("bounds:" + bounds.width() + "x" + bounds.height());
            }

            @Override
            public void onUnmountNode(KairoId id, String componentType) {
                delegateEvents.add("unmount:" + componentType);
            }
        };

        KairoComponent nativeGauge = new KairoComponent() {
            @Override
            public ComponentDescriptor describe(String tag) {
                return ComponentDescriptor.builder(tag)
                        .role(ComponentDescriptor.SemanticRole.CONTAINER)
                        .axis(ComponentDescriptor.LayoutAxisHint.LEAF)
                        .children(ComponentDescriptor.ChildrenPolicy.NONE)
                        .prop("label", String.class, "")
                        .build();
            }

            @Override
            public NodeIR expand(NodeIR invocation, Map<String, NodeIR> namedSlots) {
                return invocation;
            }

            @Override
            public boolean usesIrExpansion() {
                return false;
            }

            @Override
            public RendererDelegate rendererDelegate() {
                return gaugeDelegate;
            }
        };

        // Wire via ExtensionManager-scoped context by attaching a custom extension context directly
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setRendererDelegateRegistry(manager.rendererDelegates());

        KairoExtension synthetic = new KairoExtension() {
            private KairoContext context;

            @Override
            public void initialize(KairoContext context) {
                this.context = context;
            }

            @Override
            public void register() {
                context.components().register(nativeGauge.describe("NativeGauge"), nativeGauge);
            }

            @Override
            public void shutdown() {}
        };
        ExtensionMetadata meta = new ExtensionMetadata("native-gauge", "Native Gauge", "1.0.0", "*", synthetic.getClass().getName());
        synthetic.initialize(new ScopedKairoContext(
                "0.1.0-preview",
                meta,
                registry,
                manager.rendererDelegates(),
                (DefaultServiceRegistry) manager.services(),
                (DefaultIntegrationRegistry) manager.integrations(),
                manager.capabilityRegistry(),
                msg -> {}
        ));
        synthetic.register();

        String xml = """
                <Screen id="home" target="dev.kairo.extension.runtime.ChartsAndRuntimeIntegrationTest$AnalyticsScreenModel">
                  <Row>
                    <NativeGauge id="gauge" label="{gaugeLabel}" />
                  </Row>
                </Screen>
                """;
        IRDocument doc = new KairoXmlParser().parseDocument("gauge.xml", xml);
        AnalyticsScreenModel model = new AnalyticsScreenModel();
        runtime.mountValidated(doc, CssStylesheet.empty(), model, Fixtures.STANDARD_PHONE);

        FakeRenderer.FakeNode mountedGauge = renderer.findByLogicalId("gauge");
        assertThat(mountedGauge).isNotNull();
        assertThat(mountedGauge.componentType()).isEqualTo("NativeGauge");
        assertThat(mountedGauge.bounds.width()).isEqualTo(140);
        assertThat(mountedGauge.bounds.height()).isEqualTo(72);
        assertThat(delegateEvents).contains("mount:NativeGauge:72%", "bounds:140.0x72.0");

        model.gaugeLabel.set("95%");
        assertThat(delegateEvents).contains("props:NativeGauge:95%");

        runtime.destroy();
        assertThat(delegateEvents).contains("unmount:NativeGauge");
    }
}
