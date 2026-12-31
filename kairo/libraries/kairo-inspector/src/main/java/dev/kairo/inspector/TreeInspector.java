package dev.kairo.inspector;

import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.core.Diagnostic;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.navigation.Router;
import dev.kairo.renderer.api.RenderEngineStats;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.Renderer;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.KairoView;
import dev.kairo.runtime.RuntimeMetrics;
import dev.kairo.runtime.VirtualNode;
import dev.kairo.runtime.introspection.ModelMetadata;
import dev.kairo.runtime.introspection.PropertyMetadata;
import dev.kairo.runtime.introspection.UIModelIntrospector;
import dev.kairo.state.Derived;
import dev.kairo.state.ObservableList;
import dev.kairo.state.State;
import dev.kairo.style.StyleResolutionResult;
import dev.kairo.style.StyleTrace;
import dev.kairo.style.VisualState;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Supplier;

/**
 * DevTools inspector reporting virtual tree, computed styles, cascade traces, reactive bindings,
 * @UIState/State<T> models, offline sync status, renderer stats, and diagnostics while strictly
 * masking sensitive inputs via SecretRedactor.
 */
public final class TreeInspector {

    public record StateEntry(
            String scope,
            String name,
            String kind,
            String value
    ) {}

    public record NodeSnapshot(
            String id,
            String componentType,
            String logicalId,
            String stableKey,
            double x,
            double y,
            double width,
            double height,
            String overflowPolicy,
            List<String> visualStates,
            Map<String, String> props,
            Map<String, String> style,
            KairoRuntime.VirtualListWindow virtualListWindow,
            List<NodeSnapshot> children
    ) {}

    public record PerformanceSnapshot(
            double treeConstructionMillis,
            double styleResolutionMillis,
            double layoutMillis,
            double leafMeasureMillis,
            double layoutMeasureMillis,
            double layoutDistributeMillis,
            double layoutOverflowMillis,
            double reconciliationMillis,
            double patchApplicationMillis,
            double totalMillis,
            double p95TotalMillis,
            int framesOver16Ms,
            int leafMeasureCalls,
            int nodesRebuilt,
            int nodesCreated,
            int nodesChanged,
            int nodesMoved,
            int nodesRemoved,
            int layoutNodesProcessed,
            int patchesEmitted
    ) {
        public PerformanceSnapshot(
                double treeConstructionMillis,
                double styleResolutionMillis,
                double layoutMillis,
                double reconciliationMillis,
                double patchApplicationMillis,
                double totalMillis,
                int nodesRebuilt,
                int nodesCreated,
                int nodesChanged,
                int nodesMoved,
                int nodesRemoved,
                int layoutNodesProcessed,
                int patchesEmitted) {
            this(
                    treeConstructionMillis,
                    styleResolutionMillis,
                    layoutMillis,
                    0.0,
                    0.0,
                    0.0,
                    0.0,
                    reconciliationMillis,
                    patchApplicationMillis,
                    totalMillis,
                    totalMillis,
                    0,
                    0,
                    nodesRebuilt,
                    nodesCreated,
                    nodesChanged,
                    nodesMoved,
                    nodesRemoved,
                    layoutNodesProcessed,
                    patchesEmitted
            );
        }
    }

    public record InspectorSnapshot(
            String runtimeState,
            String routeName,
            String routePath,
            String viewPath,
            String theme,
            String locale,
            int totalPatches,
            int retainedIdentities,
            boolean consistent,
            String consistencyError,
            String backendName,
            boolean nativeAccelerated,
            int mountedNodes,
            OfflineSyncQueue.QueueSnapshot offlineSync,
            PerformanceSnapshot performance,
            List<StateEntry> stateEntries,
            NodeSnapshot tree
    ) {}

    public String dumpTree(KairoRuntime runtime) {
        VirtualNode root = runtime.currentTree();
        if (root == null) return "<unmounted>";
        StringBuilder sb = new StringBuilder();
        dumpNode(runtime, root, 0, sb);
        return sb.toString();
    }

    public String dumpStyleTraceByLogicalId(KairoRuntime runtime, String logicalId) {
        VirtualNode root = runtime.currentTree();
        if (root == null) return "<unmounted>";
        VirtualNode target = findByLogicalId(root, logicalId);
        if (target == null) return "<node not found: " + logicalId + ">";
        StyleResolutionResult result = runtime.styleTrace(target.id());
        if (result == null) return "<no style trace>";
        StringBuilder sb = new StringBuilder();
        sb.append("StyleTrace ").append(target.componentType()).append("#").append(logicalId)
                .append(" theme=").append(runtime.activeTheme()).append('\n');
        for (StyleTrace.Entry entry : result.trace()) {
            sb.append("  [").append(entry.origin()).append("] ")
                    .append(entry.selectorOrLabel())
                    .append(" spec=").append(entry.specificity())
                    .append(" -> ").append(entry.declarations())
                    .append('\n');
        }
        sb.append("  => computed=").append(result.style().asMap());
        return sb.toString();
    }

    public String dumpBindings(KairoRuntime.ScreenModel model) {
        if (model == null) return "<no model>";
        StringBuilder sb = new StringBuilder("Bindings:\n");
        for (Map.Entry<String, Supplier<Object>> entry : model.exposedBindings().entrySet()) {
            try {
                Object raw = entry.getValue().get();
                Object unwrapped = unwrapReactive(raw);
                String masked = SecretRedactor.redactBindingValue(entry.getKey(), unwrapped);
                sb.append("  ").append(entry.getKey()).append(" = ").append(masked).append('\n');
            } catch (RuntimeException ex) {
                sb.append("  ").append(entry.getKey()).append(" = <error: ").append(ex.getMessage()).append(">\n");
            }
        }
        for (Map.Entry<String, State<String>> entry : model.twoWayStringStates().entrySet()) {
            String masked = SecretRedactor.redactBindingValue(entry.getKey(), entry.getValue().get());
            sb.append("  bind:").append(entry.getKey()).append(" = ").append(masked).append('\n');
        }
        return sb.toString();
    }

    public String dumpModelState(KairoRuntime runtime) {
        if (runtime == null) return "<no runtime>";
        List<StateEntry> entries = collectStateEntries(runtime);
        if (entries.isEmpty()) {
            return "Model State: <empty>";
        }
        StringBuilder sb = new StringBuilder("Model State:\n");
        for (StateEntry entry : entries) {
            sb.append("  [").append(entry.scope()).append("] ")
                    .append(entry.name())
                    .append(" (").append(entry.kind()).append(") = ")
                    .append(entry.value())
                    .append('\n');
        }
        return sb.toString();
    }

    public String dumpPerformanceReport(KairoRuntime runtime) {
        if (runtime == null) return "<no runtime>";
        RuntimeMetrics m = runtime.lastMetrics();
        RuntimeMetrics.FrameStatsSummary summary = runtime.metricsSummary();
        return String.format(
                Locale.US,
                """
                Runtime Performance:
                  Tree construction:      %.3f ms
                  Style resolution:       %.3f ms
                  Layout:                 %.3f ms (measure=%.3f ms, distribute=%.3f ms, overflow=%.3f ms)
                  Leaf measure:           %.3f ms (%d calls)
                  Reconciliation:         %.3f ms
                  Patch application:      %.3f ms
                  Total:                  %.3f ms (p95=%.3f ms, >16.67ms=%d/%d)
                  Nodes rebuilt:          %d
                  Nodes created:          %d
                  Nodes changed:          %d
                  Nodes moved:            %d
                  Nodes removed:          %d
                  Layout nodes processed: %d
                  Render patches:         %d
                """,
                m.treeConstructionMillis(),
                m.styleResolutionMillis(),
                m.layoutMillis(),
                m.layoutMeasureMillis(),
                m.layoutDistributeMillis(),
                m.layoutOverflowMillis(),
                m.leafMeasureMillis(),
                m.leafMeasureCalls(),
                m.reconciliationMillis(),
                m.patchApplicationMillis(),
                m.totalMillis(),
                summary.p95TotalMillis(),
                summary.framesOver16Ms(),
                summary.frameCount(),
                m.nodesRebuilt(),
                m.nodesCreated(),
                m.nodesChanged(),
                m.nodesMoved(),
                m.nodesRemoved(),
                m.layoutNodesProcessed(),
                m.patchesEmitted()
        );
    }

    public String dumpSnapshot(KairoRuntime runtime, KairoRuntime.ScreenModel model, Renderer renderer) {
        StringBuilder sb = new StringBuilder();
        sb.append("=== Kairo Inspector Snapshot ===\n");
        sb.append("state=").append(runtime.state())
                .append(" theme=").append(runtime.activeTheme())
                .append(" totalPatches=").append(totalPatchCount(runtime))
                .append(" retainedIdentities=").append(runtime.retainedIdentityCount());
        if (renderer != null) {
            RenderEngineStats stats = renderer.engineStats();
            sb.append(" backend=").append(stats.backendName())
                    .append(" nativeCpp=").append(stats.nativeAccelerated())
                    .append(" mountedNodes=").append(stats.mountedNodes());
        }
        try {
            runtime.verifyRendererConsistency();
            sb.append(" consistent=true");
        } catch (RuntimeException consistencyEx) {
            sb.append(" consistent=false consistencyError=").append(consistencyEx.getMessage());
        }
        sb.append('\n');
        sb.append(dumpPerformanceReport(runtime));
        sb.append(dumpTree(runtime));
        if (model != null) {
            sb.append(dumpBindings(model));
        } else {
            sb.append(dumpModelState(runtime));
        }
        return sb.toString();
    }

    public InspectorSnapshot collectSnapshot(KairoRuntime runtime, Renderer renderer) {
        if (runtime == null) {
            return new InspectorSnapshot(
                    "NULL",
                    null,
                    null,
                    null,
                    null,
                    null,
                    0,
                    0,
                    true,
                    null,
                    "none",
                    false,
                    0,
                    null,
                    new PerformanceSnapshot(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0),
                    List.of(),
                    null
            );
        }

        Router.BackStackEntry entry = runtime.navigation() != null ? runtime.navigation().currentEntry() : null;
        String routeName = entry != null ? entry.routeName() : null;
        String routePath = entry != null ? entry.path() : null;
        String viewPath = entry != null ? entry.viewPath() : null;
        String locale = runtime.locale() != null ? runtime.locale().toLanguageTag() : "";

        boolean consistent = true;
        String consistencyError = null;
        try {
            runtime.verifyRendererConsistency();
        } catch (RuntimeException ex) {
            consistent = false;
            consistencyError = ex.getMessage();
        }

        String backendName = "none";
        boolean nativeAccelerated = false;
        int mountedNodes = 0;
        if (renderer != null) {
            RenderEngineStats stats = renderer.engineStats();
            backendName = stats.backendName();
            nativeAccelerated = stats.nativeAccelerated();
            mountedNodes = stats.mountedNodes();
        }

        RuntimeMetrics m = runtime.lastMetrics();
        RuntimeMetrics.FrameStatsSummary summary = runtime.metricsSummary();
        PerformanceSnapshot perf = new PerformanceSnapshot(
                m.treeConstructionMillis(),
                m.styleResolutionMillis(),
                m.layoutMillis(),
                m.leafMeasureMillis(),
                m.layoutMeasureMillis(),
                m.layoutDistributeMillis(),
                m.layoutOverflowMillis(),
                m.reconciliationMillis(),
                m.patchApplicationMillis(),
                m.totalMillis(),
                summary.p95TotalMillis(),
                summary.framesOver16Ms(),
                m.leafMeasureCalls(),
                m.nodesRebuilt(),
                m.nodesCreated(),
                m.nodesChanged(),
                m.nodesMoved(),
                m.nodesRemoved(),
                m.layoutNodesProcessed(),
                m.patchesEmitted()
        );

        OfflineSyncQueue.QueueSnapshot offlineSync = runtime.offlineQueue() != null
                ? runtime.offlineQueue().snapshot()
                : null;

        List<StateEntry> stateEntries = collectStateEntries(runtime);
        VirtualNode root = runtime.currentTree();
        NodeSnapshot tree = root != null ? buildNodeSnapshot(runtime, root) : null;

        return new InspectorSnapshot(
                String.valueOf(runtime.state()),
                routeName,
                routePath,
                viewPath,
                runtime.activeTheme(),
                locale,
                totalPatchCount(runtime),
                runtime.retainedIdentityCount(),
                consistent,
                consistencyError,
                backendName,
                nativeAccelerated,
                mountedNodes,
                offlineSync,
                perf,
                stateEntries,
                tree
        );
    }

    public List<StateEntry> collectStateEntries(KairoRuntime runtime) {
        if (runtime == null) {
            return List.of();
        }
        List<StateEntry> out = new ArrayList<>();
        Object active = runtime.activeModel();
        if (active != null) {
            collectModelStateEntries("root", active, out);
        }
        Map<String, Object> slots = runtime.activeSlotModels();
        if (slots != null) {
            for (Map.Entry<String, Object> entry : slots.entrySet()) {
                if (entry.getValue() != null) {
                    collectModelStateEntries("slot:" + entry.getKey(), entry.getValue(), out);
                }
            }
        }
        return Collections.unmodifiableList(out);
    }

    public String snapshotJson(KairoRuntime runtime, Renderer renderer) {
        return snapshotJson(null, runtime, renderer);
    }

    public String snapshotJson(String sessionId, KairoRuntime runtime, Renderer renderer) {
        InspectorSnapshot s = collectSnapshot(runtime, renderer);
        StringBuilder sb = new StringBuilder(1024);
        sb.append("{\"type\":\"inspectorSnapshot\"");
        sb.append(",\"active\":").append(runtime != null);
        if (sessionId != null) {
            sb.append(",\"sessionId\":");
            appendJsonString(sb, sessionId);
        }
        sb.append(",\"runtimeState\":");
        appendJsonString(sb, s.runtimeState());
        sb.append(",\"routeName\":");
        appendJsonStringOrNull(sb, s.routeName());
        sb.append(",\"routePath\":");
        appendJsonStringOrNull(sb, s.routePath());
        sb.append(",\"viewPath\":");
        appendJsonStringOrNull(sb, s.viewPath());
        sb.append(",\"theme\":");
        appendJsonStringOrNull(sb, s.theme());
        sb.append(",\"locale\":");
        appendJsonStringOrNull(sb, s.locale());
        sb.append(",\"totalPatches\":").append(s.totalPatches());
        sb.append(",\"retainedIdentities\":").append(s.retainedIdentities());
        sb.append(",\"consistent\":").append(s.consistent());
        sb.append(",\"consistencyError\":");
        appendJsonStringOrNull(sb, s.consistencyError());
        sb.append(",\"backend\":");
        appendJsonStringOrNull(sb, s.backendName());
        sb.append(",\"nativeAccelerated\":").append(s.nativeAccelerated());
        sb.append(",\"mountedNodes\":").append(s.mountedNodes());

        sb.append(",\"offlineSync\":");
        OfflineSyncQueue.QueueSnapshot sync = s.offlineSync();
        if (sync == null) {
            sb.append("null");
        } else {
            sb.append("{\"online\":").append(sync.online())
                    .append(",\"status\":");
            appendJsonString(sb, sync.status().name());
            sb.append(",\"pendingCount\":").append(sync.pendingCount())
                    .append(",\"deadLetterCount\":").append(sync.deadLetterCount())
                    .append(",\"lastSyncedAtMillis\":").append(sync.lastSyncedAtMillis())
                    .append(",\"lastError\":");
            appendJsonStringOrNull(sb, sync.lastError());
            sb.append('}');
        }

        PerformanceSnapshot p = s.performance();
        sb.append(",\"performance\":{")
                .append("\"treeConstructionMillis\":").append(formatNum(p.treeConstructionMillis()))
                .append(",\"styleResolutionMillis\":").append(formatNum(p.styleResolutionMillis()))
                .append(",\"layoutMillis\":").append(formatNum(p.layoutMillis()))
                .append(",\"leafMeasureMillis\":").append(formatNum(p.leafMeasureMillis()))
                .append(",\"layoutMeasureMillis\":").append(formatNum(p.layoutMeasureMillis()))
                .append(",\"layoutDistributeMillis\":").append(formatNum(p.layoutDistributeMillis()))
                .append(",\"layoutOverflowMillis\":").append(formatNum(p.layoutOverflowMillis()))
                .append(",\"reconciliationMillis\":").append(formatNum(p.reconciliationMillis()))
                .append(",\"patchApplicationMillis\":").append(formatNum(p.patchApplicationMillis()))
                .append(",\"totalMillis\":").append(formatNum(p.totalMillis()))
                .append(",\"p95TotalMillis\":").append(formatNum(p.p95TotalMillis()))
                .append(",\"framesOver16Ms\":").append(p.framesOver16Ms())
                .append(",\"leafMeasureCalls\":").append(p.leafMeasureCalls())
                .append(",\"nodesRebuilt\":").append(p.nodesRebuilt())
                .append(",\"nodesCreated\":").append(p.nodesCreated())
                .append(",\"nodesChanged\":").append(p.nodesChanged())
                .append(",\"nodesMoved\":").append(p.nodesMoved())
                .append(",\"nodesRemoved\":").append(p.nodesRemoved())
                .append(",\"layoutNodesProcessed\":").append(p.layoutNodesProcessed())
                .append(",\"patchesEmitted\":").append(p.patchesEmitted())
                .append('}');

        sb.append(",\"stateEntries\":[");
        for (int i = 0; i < s.stateEntries().size(); i++) {
            if (i > 0) sb.append(',');
            StateEntry se = s.stateEntries().get(i);
            sb.append("{\"scope\":");
            appendJsonString(sb, se.scope());
            sb.append(",\"name\":");
            appendJsonString(sb, se.name());
            sb.append(",\"kind\":");
            appendJsonString(sb, se.kind());
            sb.append(",\"value\":");
            appendJsonStringOrNull(sb, se.value());
            sb.append('}');
        }
        sb.append(']');

        sb.append(",\"tree\":");
        appendNodeSnapshotJson(sb, s.tree());
        sb.append('}');
        return sb.toString();
    }

    public String styleTraceJson(KairoRuntime runtime, String logicalId) {
        return styleTraceJson(null, runtime, logicalId);
    }

    public String styleTraceJson(String sessionId, KairoRuntime runtime, String logicalId) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"type\":\"styleTrace\"");
        if (sessionId != null) {
            sb.append(",\"sessionId\":");
            appendJsonString(sb, sessionId);
        }
        sb.append(",\"logicalId\":");
        appendJsonStringOrNull(sb, logicalId);

        VirtualNode root = runtime != null ? runtime.currentTree() : null;
        VirtualNode target = (root != null && logicalId != null) ? findByLogicalId(root, logicalId) : null;
        if (target == null) {
            sb.append(",\"found\":false,\"entries\":[],\"computed\":{}}");
            return sb.toString();
        }
        StyleResolutionResult result = runtime.styleTrace(target.id());
        sb.append(",\"found\":true,\"nodeId\":");
        appendJsonString(sb, String.valueOf(target.id()));
        sb.append(",\"componentType\":");
        appendJsonString(sb, target.componentType());
        sb.append(",\"theme\":");
        appendJsonStringOrNull(sb, runtime.activeTheme());
        sb.append(",\"entries\":[");
        if (result != null) {
            List<StyleTrace.Entry> entries = result.trace();
            for (int i = 0; i < entries.size(); i++) {
                if (i > 0) sb.append(',');
                StyleTrace.Entry e = entries.get(i);
                sb.append("{\"origin\":");
                appendJsonString(sb, String.valueOf(e.origin()));
                sb.append(",\"selectorOrLabel\":");
                appendJsonStringOrNull(sb, e.selectorOrLabel());
                sb.append(",\"specificity\":");
                appendJsonStringOrNull(sb, e.specificity() != null ? e.specificity().toString() : null);
                sb.append(",\"sourceOrder\":").append(e.sourceOrder());
                sb.append(",\"declarations\":");
                appendStringMapJson(sb, e.declarations());
                sb.append('}');
            }
        }
        sb.append("],\"computed\":");
        appendStringMapJson(sb, result != null ? result.style().asMap() : Map.of());
        sb.append('}');
        return sb.toString();
    }

    public String formatDiagnostics(Diagnostic.Bag diagnostics) {
        if (diagnostics == null || diagnostics.all().isEmpty()) {
            return "Diagnostics: 0 issues";
        }
        StringBuilder sb = new StringBuilder();
        for (Diagnostic d : diagnostics.all()) {
            sb.append(d).append('\n');
        }
        return sb.toString();
    }

    public int totalPatchCount(KairoRuntime runtime) {
        int sum = 0;
        for (List<RenderPatch> batch : runtime.patchHistory()) {
            sum += batch.size();
        }
        return sum;
    }

    private void collectModelStateEntries(String scope, Object model, List<StateEntry> out) {
        if (model instanceof KairoRuntime.ScreenModel screenModel) {
            for (Map.Entry<String, Supplier<Object>> entry : screenModel.exposedBindings().entrySet()) {
                String name = entry.getKey();
                try {
                    Object raw = entry.getValue().get();
                    String kind = classifyValueKind(raw, false, false, false);
                    Object unwrapped = unwrapReactive(raw);
                    String masked = SecretRedactor.redactBindingValue(name, formatInspectValue(unwrapped));
                    out.add(new StateEntry(scope, name, kind, masked));
                } catch (RuntimeException ex) {
                    out.add(new StateEntry(scope, name, "error", "<error: " + ex.getMessage() + ">"));
                }
            }
            for (Map.Entry<String, State<String>> entry : screenModel.twoWayStringStates().entrySet()) {
                String name = entry.getKey();
                String masked = SecretRedactor.redactBindingValue(name, entry.getValue().get());
                out.add(new StateEntry(scope, "bind:" + name, "twoWay", masked));
            }
            return;
        }

        ModelMetadata meta = UIModelIntrospector.introspect(model);
        for (PropertyMetadata prop : meta.properties().values()) {
            if (prop.stateless()) {
                continue;
            }
            addIntrospectedProperty(scope, model, prop, out);
        }

        if (model instanceof KairoView<?> kv) {
            Object stateObj = kv.state();
            if (stateObj != null && stateObj != model) {
                ModelMetadata stateMeta = UIModelIntrospector.introspect(stateObj);
                String stateScope = scope + ".state";
                for (PropertyMetadata prop : stateMeta.properties().values()) {
                    if (prop.stateless()) {
                        continue;
                    }
                    addIntrospectedProperty(stateScope, stateObj, prop, out);
                }
            }
        }
    }

    private void addIntrospectedProperty(
            String scope,
            Object target,
            PropertyMetadata prop,
            List<StateEntry> out) {
        String name = prop.name();
        try {
            Object raw = prop.readRaw(target);
            String kind = classifyValueKind(raw, prop.uiState(), prop.reactive(), prop.computedMethod());
            Object unwrapped = unwrapReactive(raw);
            String masked = SecretRedactor.redactBindingValue(name, formatInspectValue(unwrapped));
            out.add(new StateEntry(scope, name, kind, masked));
        } catch (RuntimeException ex) {
            out.add(new StateEntry(scope, name, "error", "<error: " + ex.getMessage() + ">"));
        }
    }

    private static String classifyValueKind(
            Object raw,
            boolean isUiState,
            boolean isReactive,
            boolean isComputedMethod) {
        if (raw instanceof State<?>) return "State";
        if (raw instanceof Derived<?>) return "Derived";
        if (raw instanceof ObservableList<?>) return "ObservableList";
        if (isUiState) return "@UIState";
        if (isReactive) return "Reactive";
        if (isComputedMethod) return "Computed";
        return "Property";
    }

    private static String formatInspectValue(Object value) {
        if (value == null) {
            return "null";
        }
        if (value instanceof Collection<?> col) {
            return "[" + col.size() + " items]";
        }
        if (value instanceof Map<?, ?> map) {
            return "{" + map.size() + " entries}";
        }
        return String.valueOf(value);
    }

    private NodeSnapshot buildNodeSnapshot(KairoRuntime runtime, VirtualNode node) {
        var overflow = runtime.overflowInfo(node.id());
        String overflowPolicy = (overflow != null && overflow.hasOverflow() && overflow.policy() != null)
                ? overflow.policy().name()
                : null;

        List<String> visualStates = new ArrayList<>();
        for (VisualState vs : node.visualStates()) {
            visualStates.add(vs.name());
        }

        Map<String, String> maskedProps = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : node.props().entrySet()) {
            String key = entry.getKey();
            if (key == null || key.startsWith("__")) {
                continue;
            }
            maskedProps.put(key, SecretRedactor.redactNodeProp(node, key, entry.getValue()));
        }

        Map<String, String> computedStyle = node.style() != null
                ? new LinkedHashMap<>(node.style().asMap())
                : Map.of();

        KairoRuntime.VirtualListWindow listWindow = runtime.virtualListWindow(node.id());

        List<NodeSnapshot> childSnapshots = new ArrayList<>(node.children().size());
        for (VirtualNode child : node.children()) {
            childSnapshots.add(buildNodeSnapshot(runtime, child));
        }

        LayoutBounds b = node.bounds() != null ? node.bounds() : LayoutBounds.ZERO;
        return new NodeSnapshot(
                String.valueOf(node.id()),
                node.componentType(),
                node.logicalId(),
                node.stableKey() != null ? String.valueOf(node.stableKey()) : null,
                b.x(),
                b.y(),
                b.width(),
                b.height(),
                overflowPolicy,
                Collections.unmodifiableList(visualStates),
                Collections.unmodifiableMap(maskedProps),
                Collections.unmodifiableMap(computedStyle),
                listWindow,
                Collections.unmodifiableList(childSnapshots)
        );
    }

    private Object unwrapReactive(Object raw) {
        Object cur = raw;
        int guard = 0;
        while (guard++ < 8) {
            if (cur instanceof State<?> s) {
                cur = s.get();
            } else if (cur instanceof Derived<?> d) {
                cur = d.get();
            } else if (cur instanceof ObservableList<?> ol) {
                cur = ol.snapshot();
            } else {
                break;
            }
        }
        return cur;
    }

    private VirtualNode findByLogicalId(VirtualNode node, String logicalId) {
        if (logicalId.equals(node.logicalId())) return node;
        for (VirtualNode child : node.children()) {
            VirtualNode found = findByLogicalId(child, logicalId);
            if (found != null) return found;
        }
        return null;
    }

    private void dumpNode(KairoRuntime runtime, VirtualNode node, int depth, StringBuilder sb) {
        var overflow = runtime.overflowInfo(node.id());
        String overflowTag = (overflow != null && overflow.hasOverflow())
                ? " overflow=" + overflow.policy()
                : "";
        for (int i = 0; i < depth; i++) {
            sb.append("  ");
        }
        sb.append(node.componentType())
                .append(node.logicalId() != null ? "#" + node.logicalId() : "")
                .append(" bounds=").append(node.bounds())
                .append(overflowTag)
                .append(" props=").append(maskProps(node))
                .append('\n');
        for (VirtualNode child : node.children()) {
            dumpNode(runtime, child, depth + 1, sb);
        }
    }

    private String maskProps(VirtualNode node) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (var entry : node.props().entrySet()) {
            if (entry.getKey().startsWith("__")) continue;
            if (!first) sb.append(", ");
            first = false;
            String val = SecretRedactor.redactNodeProp(node, entry.getKey(), entry.getValue());
            sb.append(entry.getKey()).append("=").append(val);
        }
        return sb.append("}").toString();
    }

    private static void appendNodeSnapshotJson(StringBuilder sb, NodeSnapshot node) {
        if (node == null) {
            sb.append("null");
            return;
        }
        sb.append("{\"id\":");
        appendJsonString(sb, node.id());
        sb.append(",\"componentType\":");
        appendJsonString(sb, node.componentType());
        sb.append(",\"logicalId\":");
        appendJsonStringOrNull(sb, node.logicalId());
        sb.append(",\"stableKey\":");
        appendJsonStringOrNull(sb, node.stableKey());
        sb.append(",\"bounds\":{\"x\":").append(formatNum(node.x()))
                .append(",\"y\":").append(formatNum(node.y()))
                .append(",\"width\":").append(formatNum(node.width()))
                .append(",\"height\":").append(formatNum(node.height()))
                .append('}');
        sb.append(",\"overflowPolicy\":");
        appendJsonStringOrNull(sb, node.overflowPolicy());

        sb.append(",\"visualStates\":[");
        for (int i = 0; i < node.visualStates().size(); i++) {
            if (i > 0) sb.append(',');
            appendJsonString(sb, node.visualStates().get(i));
        }
        sb.append(']');

        sb.append(",\"props\":");
        appendStringMapJson(sb, node.props());
        sb.append(",\"style\":");
        appendStringMapJson(sb, node.style());

        sb.append(",\"virtualListWindow\":");
        KairoRuntime.VirtualListWindow vw = node.virtualListWindow();
        if (vw == null) {
            sb.append("null");
        } else {
            sb.append("{\"startIndex\":").append(vw.startIndex())
                    .append(",\"endIndex\":").append(vw.endIndex())
                    .append(",\"totalItems\":").append(vw.totalItems())
                    .append(",\"estimatedItemHeight\":").append(formatNum(vw.estimatedItemHeight()))
                    .append(",\"scrollOffsetY\":").append(formatNum(vw.scrollOffsetY()))
                    .append(",\"viewportHeight\":").append(formatNum(vw.viewportHeight()))
                    .append(",\"topSpacerHeight\":").append(formatNum(vw.topSpacerHeight()))
                    .append(",\"bottomSpacerHeight\":").append(formatNum(vw.bottomSpacerHeight()))
                    .append(",\"totalContentHeight\":").append(formatNum(vw.totalContentHeight()))
                    .append('}');
        }

        sb.append(",\"children\":[");
        for (int i = 0; i < node.children().size(); i++) {
            if (i > 0) sb.append(',');
            appendNodeSnapshotJson(sb, node.children().get(i));
        }
        sb.append("]}");
    }

    private static void appendStringMapJson(StringBuilder sb, Map<String, String> map) {
        if (map == null || map.isEmpty()) {
            sb.append("{}");
            return;
        }
        sb.append('{');
        boolean first = true;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (entry.getKey() == null) continue;
            if (!first) sb.append(',');
            first = false;
            appendJsonString(sb, entry.getKey());
            sb.append(':');
            appendJsonStringOrNull(sb, entry.getValue());
        }
        sb.append('}');
    }

    private static void appendJsonStringOrNull(StringBuilder sb, String value) {
        if (value == null) {
            sb.append("null");
        } else {
            appendJsonString(sb, value);
        }
    }

    private static void appendJsonString(StringBuilder sb, String raw) {
        if (raw == null) {
            sb.append("\"\"");
            return;
        }
        sb.append('"');
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append(String.format(Locale.US, "\\u%04x", (int) c));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    private static String formatNum(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        if (value == Math.rint(value) && Math.abs(value) < 1_000_000_000.0d) {
            return Long.toString((long) value);
        }
        return String.format(Locale.US, "%.3f", value);
    }
}
