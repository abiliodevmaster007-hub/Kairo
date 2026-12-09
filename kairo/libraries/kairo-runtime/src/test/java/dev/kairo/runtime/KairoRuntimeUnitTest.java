package dev.kairo.runtime;

import dev.kairo.annotations.Stateless;
import dev.kairo.annotations.UIAction;
import dev.kairo.annotations.UIState;
import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.Diagnostic;
import dev.kairo.core.KairoId;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.ir.IRDocument;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.renderer.api.RenderHandle;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.Renderer;
import dev.kairo.runtime.dev.DevBridgeProtocol;
import dev.kairo.runtime.introspection.ModelMetadata;
import dev.kairo.runtime.introspection.UIModelIntrospector;
import dev.kairo.state.Derived;
import dev.kairo.state.State;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.assertj.core.api.Assertions.assertThat;

public final class KairoRuntimeUnitTest {

    public record Row(String id, String title) {}

    public static final class SampleScreen extends KairoScreen {
        @UIState
        public String query = "";

        @UIState
        public int count = 0;

        @Stateless
        public final String subtitle = "Painel";

        public final State<Boolean> visible = State.of(true);
        public final Derived<String> summary = Derived.derive(() -> subtitle + ": " + count);
        public final State<List<Row>> rows = State.of(buildRows(40));

        public String formattedCount() {
            return "Total=" + count;
        }

        @UIAction
        public void increment() {
            setState(() -> count++);
        }

        public void onQueryChange(String value) {
            setState(() -> query = value != null ? value : "");
        }
    }

    @Test
    void exercisesRuntimeLifecycleBindingsEventsVirtualListMetricsAndTeardown() {
        ComponentRegistry registry = basicTestRegistry();
        String xml = """
                <Screen id="screenRoot" target="dev.kairo.runtime.KairoRuntimeUnitTest$SampleScreen">
                  <Column id="mainCol" padding="12" gap="8">
                    <Text id="titleLabel" class="title" value="{formattedCount}"/>
                    <Text id="summaryLabel" value="{summary}" if="{visible}"/>
                    <Input id="queryInput" value="{query}" onChange="onQueryChange"/>
                    <Button id="incBtn" onClick="increment">Mais</Button>
                    <List id="itemsList" items="{rows}" key="id" estimatedItemHeight="40" overscan="1" style="height: 200px">
                      <Item for="{rows}" key="{item.id}">
                        <Text value="{item.title}"/>
                      </Item>
                    </List>
                  </Column>
                </Screen>
                """;
        IRDocument doc = new KairoXmlParser().parseDocument("sample_screen.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        CssStylesheet sheet = new KairoCssParser().parse("""
                Screen { background: #0F172A; }
                .title { color: #F8FAFC; font-size: 18px; }
                .title:focused { color: #38BDF8; }
                """);

        SampleScreen screen = new SampleScreen();
        DeclarativeModelValidator validator = new DeclarativeModelValidator();
        Diagnostic.Bag validation = validator.validate(doc, registry, screen);
        assertThat(validation.hasErrors()).isFalse();

        StubRenderer renderer = new StubRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setStrictConsistencyChecks(true);

        AtomicInteger frames = new AtomicInteger();
        var sub = runtime.addFrameListener(frames::incrementAndGet);

        runtime.mountValidated(doc, sheet, screen, LayoutConstraints.fixed(390, 844));
        assertThat(frames.get()).isEqualTo(1);
        assertThat(runtime.currentTree()).isNotNull();
        assertThat(runtime.lastMetrics().nodesCreated()).isPositive();
        assertThat(runtime.metricsHistory()).hasSize(1);

        VirtualNode titleNode = findByLogicalId(runtime.currentTree(), "titleLabel");
        assertThat(titleNode).isNotNull();
        assertThat(titleNode.props()).containsEntry("value", "Total=0");
        assertThat(runtime.styleTrace(titleNode.id())).isNotNull();

        VirtualNode btnNode = findByLogicalId(runtime.currentTree(), "incBtn");
        renderer.dispatch(new CommonEvents.ClickEvent(btnNode.id()));
        assertThat(findByLogicalId(runtime.currentTree(), "titleLabel").props()).containsEntry("value", "Total=1");

        VirtualNode inputNode = findByLogicalId(runtime.currentTree(), "queryInput");
        renderer.dispatch(new CommonEvents.InputEvent(inputNode.id(), "kairo", 0, 5));
        assertThat(screen.query).isEqualTo("kairo");

        renderer.dispatch(new CommonEvents.FocusEvent(titleNode.id(), true));
        renderer.dispatch(new CommonEvents.PointerPressEvent(btnNode.id(), true));
        renderer.dispatch(new CommonEvents.HoverEvent(btnNode.id(), true));

        VirtualNode listNode = findByLogicalId(runtime.currentTree(), "itemsList");
        assertThat(runtime.virtualListWindow(listNode.id())).isNotNull();
        renderer.dispatch(new CommonEvents.ScrollEvent(listNode.id(), 0.0, 10.0));
        assertThat(runtime.scrollOffsetY(listNode.id())).isEqualTo(10.0);
        renderer.dispatch(new CommonEvents.ScrollEvent(listNode.id(), 0.0, 600.0));
        assertThat(runtime.virtualListWindow(listNode.id()).startIndex()).isPositive();

        runtime.batch(() -> {
            screen.visible.set(false);
            screen.increment();
        });
        assertThat(findByLogicalId(runtime.currentTree(), "summaryLabel")).isNull();

        runtime.updateViewport(LayoutConstraints.fixed(412, 915));
        runtime.setTheme("dark");
        runtime.updateTheme(Map.of("accent", "#6366F1"));
        assertThat(runtime.activeTheme()).isEqualTo("dark");
        assertThat(runtime.lastLayoutResult()).isNotNull();
        assertThat(runtime.overflowInfo(listNode.id())).isNotNull();
        assertThat(runtime.patchHistory()).isNotEmpty();

        sub.dispose();
        runtime.unmount();
        assertThat(runtime.currentTree()).isNull();
        assertThat(renderer.mountedIds()).isEmpty();

        runtime.destroy();
        assertThat(runtime.metricsSummary().frameCount()).isZero();
        assertThat(runtime.lastMetrics()).isEqualTo(RuntimeMetrics.ZERO);
        screen.summary.dispose();
    }

    @Test
    void validatesConflictingAnnotationsAndInvalidBindings() {
        ModelMetadata meta = UIModelIntrospector.introspect(new SampleScreen());
        assertThat(meta.findProperty("query")).isNotNull();
        assertThat(meta.findAction("increment")).isNotNull();

        ComponentRegistry registry = basicTestRegistry();
        IRDocument invalidDoc = new KairoXmlParser().parseDocument(
                "invalid.xml",
                "<Screen id=\"root\"><Text value=\"{unknownProp}\"/><Button onClick=\"missingAction\">Go</Button></Screen>"
        );
        Diagnostic.Bag diag = new DeclarativeModelValidator().validate(invalidDoc, registry, new SampleScreen());
        assertThat(diag.hasErrors()).isTrue();
    }

    @Test
    void evaluatesArithmeticComparisonLogicalAndTemplateExpressions() {
        SampleScreen screen = new SampleScreen();
        screen.count = 3;
        ExpressionEvaluator evaluator = new ExpressionEvaluator();
        ExpressionEvaluator.EvaluationScope scope = ExpressionEvaluator.EvaluationScope.forModel(screen);

        assertThat(evaluator.evaluate("count", scope)).isEqualTo(3);
        assertThat(evaluator.evaluate("count + 2", scope))
                .isInstanceOf(Number.class)
                .satisfies(n -> assertThat(((Number) n).doubleValue()).isEqualTo(5.0));
        assertThat(evaluator.evaluate("count > 1 && !false", scope)).isEqualTo(true);
        assertThat(evaluator.evaluate("count == 3 ? 'ok' : 'no'", scope)).isEqualTo("ok");
        assertThat(evaluator.evaluate("subtitle", scope)).isEqualTo("Painel");

        ExpressionEvaluator.WritableBinding writable = scope.lookupWritableBinding("query");
        assertThat(writable).isNotNull();
        writable.set("updated");
        assertThat(writable.get()).isEqualTo("updated");

        screen.summary.dispose();
    }

    @Test
    void computesRuntimeMetricsAndSummariesAccurately() {
        KairoId a = KairoId.next("a");
        KairoId b = KairoId.next("b");
        List<RenderPatch> patches = List.of(
                new RenderPatch.CreateNode(a, "Text", Map.of("value", "hi"), ComputedStyle.empty()),
                new RenderPatch.UpdateProp(b, "value", "next"),
                new RenderPatch.UpdateStyle(b, ComputedStyle.empty()),
                new RenderPatch.UpdateBounds(b, new LayoutBounds(0, 0, 100, 40)),
                new RenderPatch.UpdateVisualStates(b, Set.of(VisualState.FOCUSED)),
                new RenderPatch.MoveChild(a, b, 0, 1),
                new RenderPatch.RemoveNode(KairoId.next("gone"))
        );
        RuntimeMetrics m1 = RuntimeMetrics.fromFrame(
                1_000_000L, 2_000_000L, 3_000_000L, 500_000L, 500_000L, 7_000_000L,
                5, 5, patches, 1_000_000L, 1_500_000L, 1_000_000L, 500_000L, 2
        );
        RuntimeMetrics m2 = new RuntimeMetrics(
                2_000_000L, 2_000_000L, 10_000_000L, 2_000_000L, 4_000_000L, 20_000_000L,
                8, 8, 1, 2, 0, 0, 3
        );
        assertThat(m1.nodesCreated()).isEqualTo(1);
        assertThat(m1.nodesChanged()).isEqualTo(1);
        assertThat(m1.nodesMoved()).isEqualTo(1);
        assertThat(m1.nodesRemoved()).isEqualTo(1);
        assertThat(m1.totalMillis()).isEqualTo(7.0);
        assertThat(m1.layoutMeasureMillis()).isEqualTo(1.5);
        assertThat(m1.layoutDistributeMillis()).isEqualTo(1.0);
        assertThat(m1.layoutOverflowMillis()).isEqualTo(0.5);

        RuntimeMetrics.FrameStatsSummary summary = RuntimeMetrics.summarize(List.of(m1, m2));
        assertThat(summary.frameCount()).isEqualTo(2);
        assertThat(summary.framesOver16Ms()).isEqualTo(1);
        assertThat(summary.maxTotalMillis()).isEqualTo(20.0);
        assertThat(RuntimeMetrics.summarize(List.of())).isEqualTo(RuntimeMetrics.FrameStatsSummary.EMPTY);
    }

    @Test
    void encodesAndDecodesDevBridgeProtocolMessagesAndWebSocketFrames() throws IOException {
        String token = DevBridgeProtocol.generateSessionToken();
        assertThat(token).isNotBlank();
        assertThat(DevBridgeProtocol.constantTimeEquals(token, token)).isTrue();
        assertThat(DevBridgeProtocol.constantTimeEquals(token, "wrong")).isFalse();
        assertThat(DevBridgeProtocol.computeWebSocketAccept("dGhlIHNhbXBsZSBub25jZQ=="))
                .isEqualTo("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=");
        assertThat(DevBridgeProtocol.generateWebSocketClientKey(new SecureRandom())).isNotBlank();

        String baselineJson = DevBridgeProtocol.encodeBaseline(Map.of("routes.xml", "<Routes/>"), 3L);
        Map<String, Object> parsedBaseline = DevBridgeProtocol.parseJsonObject(baselineJson);
        assertThat(DevBridgeProtocol.stringField(parsedBaseline, "type")).isEqualTo("baseline");
        assertThat(DevBridgeProtocol.stringMapField(parsedBaseline, "files")).containsEntry("routes.xml", "<Routes/>");

        String changedJson = DevBridgeProtocol.encodeResourceChanged("home.xml", "<Screen/>\n\"q\"", 4L);
        assertThat(DevBridgeProtocol.stringField(DevBridgeProtocol.parseJsonObject(changedJson), "path")).isEqualTo("home.xml");

        String deletedJson = DevBridgeProtocol.encodeResourceDeleted("old.xml", 5L);
        assertThat(DevBridgeProtocol.stringField(DevBridgeProtocol.parseJsonObject(deletedJson), "type")).isEqualTo("resourceDeleted");

        DevBridgeProtocol.ReloadResultMessage result = new DevBridgeProtocol.ReloadResultMessage(
                false,
                "home.xml",
                "Parse error",
                List.of(new DevBridgeProtocol.DiagnosticEntry("XML_ERR", "ERROR", "home.xml", 1, 2, "bad tag"))
        );
        String encodedResult = DevBridgeProtocol.encodeReloadResult(result);
        DevBridgeProtocol.ReloadResultMessage decodedResult =
                DevBridgeProtocol.decodeReloadResult(DevBridgeProtocol.parseJsonObject(encodedResult));
        assertThat(decodedResult.applied()).isFalse();
        assertThat(decodedResult.targetPath()).isEqualTo("home.xml");
        assertThat(decodedResult.diagnostics()).hasSize(1);

        ByteArrayOutputStream wsBytes = new ByteArrayOutputStream();
        Object lock = new Object();
        DevBridgeProtocol.sendClientFrame(wsBytes, lock, new SecureRandom(), 0x1, "hello".getBytes(StandardCharsets.UTF_8));
        DevBridgeProtocol.sendServerFrame(wsBytes, lock, 0x1, "world".getBytes(StandardCharsets.UTF_8));
        ByteArrayInputStream wsIn = new ByteArrayInputStream(wsBytes.toByteArray());
        DevBridgeProtocol.WsFrame f1 = DevBridgeProtocol.readFrame(wsIn);
        DevBridgeProtocol.WsFrame f2 = DevBridgeProtocol.readFrame(wsIn);
        assertThat(new String(f1.payload(), StandardCharsets.UTF_8)).isEqualTo("hello");
        assertThat(new String(f2.payload(), StandardCharsets.UTF_8)).isEqualTo("world");

        ByteArrayOutputStream httpOut = new ByteArrayOutputStream();
        DevBridgeProtocol.writeHttpResponse(httpOut, 200, "OK", "text/plain", "ok".getBytes(StandardCharsets.UTF_8));
        DevBridgeProtocol.HttpResponseHead resp = DevBridgeProtocol.readHttpResponseHead(
                new ByteArrayInputStream(httpOut.toByteArray())
        );
        assertThat(resp.statusCode()).isEqualTo(200);
    }

    private static List<Row> buildRows(int count) {
        List<Row> list = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            list.add(new Row("id-" + i, "Row #" + i));
        }
        return list;
    }

    private static VirtualNode findByLogicalId(VirtualNode node, String logicalId) {
        if (node == null) return null;
        if (logicalId.equals(node.logicalId())) return node;
        for (VirtualNode child : node.children()) {
            VirtualNode found = findByLogicalId(child, logicalId);
            if (found != null) return found;
        }
        return null;
    }

    private static ComponentRegistry basicTestRegistry() {
        ComponentRegistry registry = new ComponentRegistry();
        registry.register(ComponentDescriptor.builder("Screen")
                .role(ComponentDescriptor.SemanticRole.CONTAINER)
                .children(ComponentDescriptor.ChildrenPolicy.MULTIPLE)
                .prop("target", String.class)
                .build());
        registry.register(ComponentDescriptor.builder("Column")
                .role(ComponentDescriptor.SemanticRole.CONTAINER)
                .axis(ComponentDescriptor.LayoutAxisHint.VERTICAL)
                .children(ComponentDescriptor.ChildrenPolicy.MULTIPLE)
                .prop("padding", String.class)
                .prop("gap", String.class)
                .build());
        registry.register(ComponentDescriptor.builder("Box")
                .role(ComponentDescriptor.SemanticRole.CONTAINER)
                .children(ComponentDescriptor.ChildrenPolicy.MULTIPLE)
                .prop("width", String.class)
                .prop("height", String.class)
                .prop("accessibilityHidden", Boolean.class)
                .prop("__virtualSpacer", String.class)
                .build());
        registry.register(ComponentDescriptor.builder("Text")
                .role(ComponentDescriptor.SemanticRole.TEXT)
                .axis(ComponentDescriptor.LayoutAxisHint.LEAF)
                .children(ComponentDescriptor.ChildrenPolicy.NONE)
                .prop("value", String.class)
                .prop("visible", Boolean.class)
                .build());
        registry.register(ComponentDescriptor.builder("Button")
                .role(ComponentDescriptor.SemanticRole.BUTTON)
                .axis(ComponentDescriptor.LayoutAxisHint.LEAF)
                .children(ComponentDescriptor.ChildrenPolicy.MULTIPLE)
                .prop("text", String.class)
                .event("onClick", CommonEvents.ClickEvent.class)
                .build());
        registry.register(ComponentDescriptor.builder("Input")
                .role(ComponentDescriptor.SemanticRole.INPUT)
                .axis(ComponentDescriptor.LayoutAxisHint.LEAF)
                .children(ComponentDescriptor.ChildrenPolicy.NONE)
                .prop("value", String.class)
                .event("onChange", CommonEvents.InputEvent.class)
                .build());
        registry.register(ComponentDescriptor.builder("List")
                .role(ComponentDescriptor.SemanticRole.LIST)
                .axis(ComponentDescriptor.LayoutAxisHint.VERTICAL)
                .children(ComponentDescriptor.ChildrenPolicy.TEMPLATE)
                .prop("items", List.class)
                .prop("key", String.class)
                .prop("estimatedItemHeight", Double.class)
                .prop("overscan", Integer.class)
                .event("onScroll", CommonEvents.ScrollEvent.class)
                .build());
        registry.register(ComponentDescriptor.builder("Item")
                .role(ComponentDescriptor.SemanticRole.CONTAINER)
                .children(ComponentDescriptor.ChildrenPolicy.MULTIPLE)
                .prop("for", List.class)
                .prop("key", String.class)
                .build());
        return registry;
    }

    private static final class StubRenderer implements Renderer {
        private static final class StubNode {
            final KairoId id;
            final String componentType;
            final List<KairoId> childIds = new ArrayList<>();

            StubNode(KairoId id, String componentType) {
                this.id = id;
                this.componentType = componentType;
            }
        }

        private final Map<KairoId, StubNode> nodes = new LinkedHashMap<>();
        private final Map<KairoId, KairoId> parentById = new LinkedHashMap<>();
        private KairoId rootId;
        private Consumer<UIEvent> eventSink;

        @Override
        public Capabilities capabilities() {
            return new Capabilities(true, false, true, "stub");
        }

        @Override
        public LayoutEngine.LeafMeasurer leafMeasurer() {
            return (node, constraints) -> new LayoutEngine.MeasuredSize(
                    Math.min(120.0, constraints.maxWidth()),
                    Math.min(40.0, constraints.maxHeight())
            );
        }

        @Override
        public RenderHandle mountRoot(KairoId rootId, String componentType, Consumer<UIEvent> eventSink) {
            this.rootId = rootId;
            this.eventSink = eventSink;
            return new RenderHandle() {
                @Override public KairoId id() { return rootId; }
                @Override public String componentType() { return componentType; }
            };
        }

        @Override
        public void apply(List<RenderPatch> patchBatch) {
            for (RenderPatch patch : patchBatch) {
                if (patch instanceof RenderPatch.CreateNode cn) {
                    nodes.put(cn.id(), new StubNode(cn.id(), cn.componentType()));
                } else if (patch instanceof RenderPatch.InsertChild ic) {
                    StubNode parent = nodes.get(ic.parentId());
                    if (parent != null) {
                        KairoId prevParent = parentById.put(ic.childId(), ic.parentId());
                        if (prevParent != null && !prevParent.equals(ic.parentId())) {
                            StubNode oldParent = nodes.get(prevParent);
                            if (oldParent != null) {
                                oldParent.childIds.remove(ic.childId());
                            }
                        }
                        parent.childIds.remove(ic.childId());
                        int idx = Math.max(0, Math.min(parent.childIds.size(), ic.index()));
                        parent.childIds.add(idx, ic.childId());
                    }
                } else if (patch instanceof RenderPatch.MoveChild mc) {
                    StubNode parent = nodes.get(mc.parentId());
                    if (parent != null && parent.childIds.remove(mc.childId())) {
                        int idx = Math.max(0, Math.min(parent.childIds.size(), mc.toIndex()));
                        parent.childIds.add(idx, mc.childId());
                    }
                } else if (patch instanceof RenderPatch.RemoveNode rn) {
                    KairoId parentId = parentById.remove(rn.id());
                    if (parentId != null) {
                        StubNode parent = nodes.get(parentId);
                        if (parent != null) {
                            parent.childIds.remove(rn.id());
                        }
                    }
                    removeRecursive(rn.id());
                }
            }
        }

        private void removeRecursive(KairoId id) {
            parentById.remove(id);
            StubNode removed = nodes.remove(id);
            if (removed != null) {
                for (KairoId childId : new ArrayList<>(removed.childIds)) {
                    removeRecursive(childId);
                }
            }
        }

        @Override
        public void unmountRoot(KairoId rootId) {
            nodes.clear();
            parentById.clear();
            this.rootId = null;
            this.eventSink = null;
        }

        @Override
        public Set<KairoId> mountedIds() {
            return Collections.unmodifiableSet(new LinkedHashSet<>(nodes.keySet()));
        }

        @Override
        public RendererTreeSnapshot inspectTree() {
            Map<KairoId, RendererNodeSnapshot> snap = new LinkedHashMap<>();
            for (StubNode node : nodes.values()) {
                snap.put(node.id, new RendererNodeSnapshot(node.id, node.componentType, node.childIds));
            }
            return new RendererTreeSnapshot(rootId, snap);
        }

        void dispatch(UIEvent event) {
            if (eventSink != null) {
                eventSink.accept(event);
            }
        }
    }
}
