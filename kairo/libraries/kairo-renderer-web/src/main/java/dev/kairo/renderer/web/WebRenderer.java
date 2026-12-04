package dev.kairo.renderer.web;

import dev.kairo.core.KairoId;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.renderer.api.RenderHandle;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.Renderer;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Queue;
import java.util.Set;
import java.util.function.Consumer;

/**
     * Web DOM Renderer implementing the Kairo Renderer contract.
     * Collects and serializes RenderPatch batches to be broadcast via WebSocket to the TypeScript Web client.
     */
public final class WebRenderer implements Renderer {
    private static final int MAX_NODE_POOL_SIZE = 64;

    public static final class WebNode implements RenderHandle {
        private KairoId id;
        private final String componentType;
        private final Map<String, String> props = new LinkedHashMap<>();
        private final List<KairoId> childOrder = new ArrayList<>();
        private ComputedStyle style = ComputedStyle.empty();
        private LayoutBounds bounds = LayoutBounds.ZERO;
        private Set<VisualState> visualStates = Set.of();

        public WebNode(KairoId id, String componentType, Map<String, String> props, ComputedStyle style) {
            this.id = id;
            this.componentType = componentType;
            if (props != null) this.props.putAll(props);
            if (style != null) this.style = style;
        }

        void reset(KairoId nextId, Map<String, String> nextProps, ComputedStyle nextStyle) {
            this.id = nextId;
            this.props.clear();
            if (nextProps != null) this.props.putAll(nextProps);
            this.childOrder.clear();
            this.style = nextStyle != null ? nextStyle : ComputedStyle.empty();
            this.bounds = LayoutBounds.ZERO;
            this.visualStates = Set.of();
        }

        @Override public KairoId id() { return id; }
        @Override public String componentType() { return componentType; }
        public Map<String, String> props() { return props; }
        public List<KairoId> childOrder() { return childOrder; }
        public ComputedStyle style() { return style; }
        public LayoutBounds bounds() { return bounds; }
        public Set<VisualState> visualStates() { return visualStates; }
    }

    private final Map<KairoId, WebNode> nodes = new LinkedHashMap<>();
    private final Map<String, Queue<WebNode>> nodePools = new LinkedHashMap<>();
    private final List<RenderPatch> pendingPatches = new ArrayList<>();
    private final List<RenderPatch> allAppliedPatches = new ArrayList<>();
    private KairoId rootId;
    private Consumer<UIEvent> eventSink = ignored -> {};
    private Consumer<List<RenderPatch>> patchListener = ignored -> {};
    private long recycledAllocations;
    private long freshAllocations;

    public int getNodePoolSize(String type) {
        Queue<WebNode> q = nodePools.get(type);
        return q != null ? q.size() : 0;
    }

    public int totalPooledNodes() {
        int total = 0;
        for (Queue<WebNode> q : nodePools.values()) {
            total += q.size();
        }
        return total;
    }

    public long recycledAllocations() {
        return recycledAllocations;
    }

    public long freshAllocations() {
        return freshAllocations;
    }

    @Override
    public Capabilities capabilities() {
        return new Capabilities(true, true, true, "web-dom");
    }

    @Override
    public LayoutEngine.LeafMeasurer leafMeasurer() {
        return (node, constraints) -> {
            String type = node.componentType();
            ComputedStyle style = node.style();
            Map<String, String> props = node.props();

            double fontSize = parsePx(style != null ? style.get("font-size") : null, 14.0);
            ComputedStyle.EdgeInsets padding = ComputedStyle.EdgeInsets.parse(
                    style != null && style.get("padding") != null
                            ? style.get("padding")
                            : (props != null ? props.get("padding") : null)
            );
            double border = parsePx(style != null ? style.get("border-width") : null, 0.0);
            double borderTotal = border > 0 ? border * 2.0 : 0.0;

            if ("Button".equals(type)
                    || "TopBarAction".equals(type)
                    || "TopBarBack".equals(type)
                    || "NavItem".equals(type)
                    || "DrawerItem".equals(type)
                    || "DrawerSubItem".equals(type)
                    || "FloatActionButton".equals(type)) {
                String text = props != null
                        ? props.getOrDefault("text", props.getOrDefault("value", ""))
                        : "";
                double padH = padding.horizontal() > 0 ? padding.horizontal() : 20.0;
                double padV = padding.vertical() > 0 ? padding.vertical() : 16.0;
                double charW = fontSize * 0.58;
                double textW = text.isEmpty() ? fontSize : Math.max(fontSize * 0.85, text.length() * charW);
                double w = textW + padH + borderTotal;
                double h = Math.max(fontSize * 1.35 + padV + borderTotal, 28.0);
                return new LayoutEngine.MeasuredSize(Math.min(constraints.maxWidth(), w), h);
            }

            if ("Checkbox".equals(type) || "Switch".equals(type)) {
                String label = props != null
                        ? props.getOrDefault("label", props.getOrDefault("text", props.getOrDefault("value", "")))
                        : "";
                double controlW = "Switch".equals(type) ? 34.0 : 22.0;
                double charW = fontSize * 0.58;
                double textW = label.isEmpty() ? 0.0 : (8.0 + label.length() * charW);
                double w = controlW + textW + padding.horizontal();
                double h = Math.max(26.0, fontSize * 1.45 + padding.vertical());
                return new LayoutEngine.MeasuredSize(Math.min(constraints.maxWidth(), w), h);
            }

            if ("Input".equals(type) || "TextArea".equals(type) || "Select".equals(type)) {
                double defaultH = "TextArea".equals(type) ? 84.0 : 40.0;
                double w = Double.isFinite(constraints.maxWidth()) ? constraints.maxWidth() : 220.0;
                return new LayoutEngine.MeasuredSize(w, defaultH);
            }

            if ("Text".equals(type) || "TopBarTitle".equals(type) || "DrawerBadge".equals(type)) {
                String text = props != null
                        ? props.getOrDefault("value", props.getOrDefault("text", ""))
                        : "";
                double padH = padding.horizontal();
                double padV = padding.vertical();
                double charW = fontSize * 0.56;
                double lineH = fontSize * 1.38;

                double singleLineW = text.isEmpty() ? 0.0 : Math.max(fontSize * 0.65, text.length() * charW);
                double maxW = constraints.maxWidth();
                double availTextW = Double.isFinite(maxW) ? Math.max(20.0, maxW - padH - borderTotal) : Double.POSITIVE_INFINITY;

                int lines = 1;
                if (!text.isEmpty()) {
                    String[] explicitLines = text.split("\n", -1);
                    lines = 0;
                    double longestLineW = 0.0;
                    for (String line : explicitLines) {
                        double lineW = Math.max(fontSize * 0.65, line.length() * charW);
                        longestLineW = Math.max(longestLineW, lineW);
                        if (Double.isFinite(availTextW) && lineW > availTextW) {
                            lines += Math.max(1, (int) Math.ceil(lineW / availTextW));
                        } else {
                            lines += 1;
                        }
                    }
                    singleLineW = longestLineW;
                }

                double w = Double.isFinite(maxW)
                        ? Math.min(maxW, (lines > 1 ? maxW : singleLineW + padH + borderTotal))
                        : (singleLineW + padH + borderTotal);
                double h = Math.max(lineH + padV + borderTotal, lines * lineH + padV + borderTotal);
                return new LayoutEngine.MeasuredSize(w, h);
            }

            if ("Image".equals(type) || "TopBarLogo".equals(type)) {
                return new LayoutEngine.MeasuredSize(32, 32);
            }
            if ("Divider".equals(type) || "DrawerDivider".equals(type)) {
                return new LayoutEngine.MeasuredSize(constraints.maxWidth(), 1);
            }
            if ("Progress".equals(type)) {
                return new LayoutEngine.MeasuredSize(constraints.maxWidth(), 6);
            }
            return new LayoutEngine.MeasuredSize(Math.min(constraints.maxWidth(), 120), 40);
        };
    }

    private static double parsePx(String raw, double fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String first = raw.trim().split("\\s+")[0]
                .replace("px", "")
                .replace("dp", "")
                .trim();
        try {
            return Double.parseDouble(first);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    @Override
    public RenderHandle mountRoot(KairoId rootId, String componentType, Consumer<UIEvent> eventSink) {
        this.eventSink = eventSink != null ? eventSink : ignored -> {};
        nodes.clear();
        nodePools.clear();
        pendingPatches.clear();
        allAppliedPatches.clear();
        recycledAllocations = 0L;
        freshAllocations = 0L;
        this.rootId = rootId;
        WebNode root = acquireOrCreate(rootId, componentType, Map.of(), ComputedStyle.empty());
        nodes.put(rootId, root);
        return root;
    }

    @Override
    public void apply(List<RenderPatch> patchBatch) {
        if (patchBatch == null || patchBatch.isEmpty()) {
            return;
        }
        for (RenderPatch patch : patchBatch) {
            if (patch instanceof RenderPatch.CreateNode create) {
                WebNode existing = nodes.get(create.id());
                if (existing != null) {
                    existing.reset(create.id(), create.props(), create.style());
                } else {
                    nodes.put(create.id(), acquireOrCreate(create.id(), create.componentType(), create.props(), create.style()));
                }
            } else if (patch instanceof RenderPatch.UpdateProp prop) {
                WebNode node = nodes.get(prop.id());
                if (node != null) {
                    if (prop.value() == null) node.props.remove(prop.property());
                    else node.props.put(prop.property(), prop.value());
                }
            } else if (patch instanceof RenderPatch.UpdateStyle stylePatch) {
                WebNode node = nodes.get(stylePatch.id());
                if (node != null) node.style = stylePatch.style();
            } else if (patch instanceof RenderPatch.UpdateVisualStates vsPatch) {
                WebNode node = nodes.get(vsPatch.id());
                if (node != null) node.visualStates = Set.copyOf(vsPatch.states());
            } else if (patch instanceof RenderPatch.UpdateBounds boundsPatch) {
                WebNode node = nodes.get(boundsPatch.id());
                if (node != null) node.bounds = boundsPatch.bounds();
            } else if (patch instanceof RenderPatch.InsertChild insert) {
                WebNode parent = nodes.get(insert.parentId());
                if (parent != null) {
                    parent.childOrder.remove(insert.childId());
                    int idx = Math.max(0, Math.min(insert.index(), parent.childOrder.size()));
                    parent.childOrder.add(idx, insert.childId());
                }
            } else if (patch instanceof RenderPatch.MoveChild move) {
                WebNode parent = nodes.get(move.parentId());
                if (parent != null) {
                    parent.childOrder.remove(move.childId());
                    int idx = Math.max(0, Math.min(move.toIndex(), parent.childOrder.size()));
                    parent.childOrder.add(idx, move.childId());
                }
            } else if (patch instanceof RenderPatch.RemoveNode remove) {
                removeSubtree(remove.id());
            }
        }
        pendingPatches.addAll(patchBatch);
        allAppliedPatches.addAll(patchBatch);
        patchListener.accept(patchBatch);
    }

    private WebNode acquireOrCreate(
            KairoId id,
            String componentType,
            Map<String, String> props,
            ComputedStyle style) {
        String poolKey = componentType != null ? componentType : "Box";
        Queue<WebNode> pool = nodePools.get(poolKey);
        if (pool != null) {
            WebNode recycled = pool.poll();
            if (recycled != null) {
                recycled.reset(id, props, style);
                recycledAllocations++;
                return recycled;
            }
        }
        freshAllocations++;
        return new WebNode(id, poolKey, props, style);
    }

    private void recycleNode(WebNode removed) {
        if (removed == null || removed.componentType == null) {
            return;
        }
        removed.reset(null, Map.of(), ComputedStyle.empty());
        Queue<WebNode> pool = nodePools.computeIfAbsent(removed.componentType, k -> new ArrayDeque<>());
        if (pool.size() < MAX_NODE_POOL_SIZE) {
            pool.offer(removed);
        }
    }

    private void removeSubtree(KairoId id) {
        WebNode removed = nodes.remove(id);
        if (removed != null) {
            for (KairoId childId : List.copyOf(removed.childOrder)) {
                removeSubtree(childId);
            }
            recycleNode(removed);
        }
        for (WebNode node : nodes.values()) {
            node.childOrder.remove(id);
        }
    }

    @Override
    public void unmountRoot(KairoId rootId) {
        nodes.clear();
        nodePools.clear();
        pendingPatches.clear();
        this.rootId = null;
    }

    @Override
    public Set<KairoId> mountedIds() {
        return Set.copyOf(nodes.keySet());
    }

    @Override
    public RendererTreeSnapshot inspectTree() {
        Map<KairoId, RendererNodeSnapshot> treeNodes = new LinkedHashMap<>(nodes.size());
        for (WebNode node : nodes.values()) {
            treeNodes.put(node.id(), new RendererNodeSnapshot(node.id(), node.componentType(), node.childOrder));
        }
        return new RendererTreeSnapshot(rootId, treeNodes);
    }

    public void setPatchListener(Consumer<List<RenderPatch>> listener) {
        this.patchListener = listener != null ? listener : ignored -> {};
    }

    public List<RenderPatch> drainPendingPatches() {
        List<RenderPatch> drained = List.copyOf(pendingPatches);
        pendingPatches.clear();
        return drained;
    }

    public void dispatchEvent(UIEvent event) {
        eventSink.accept(event);
    }

    public KairoId rootId() {
        return rootId;
    }

    public Map<KairoId, WebNode> nodes() {
        return nodes;
    }
}
