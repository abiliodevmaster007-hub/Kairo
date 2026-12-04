package dev.kairo.renderer.android;

import android.content.Context;
import android.graphics.Bitmap;
import android.view.Surface;
import android.view.View;
import android.view.ViewGroup;
import dev.kairo.core.KairoId;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.renderer.api.RenderEngineStats;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.Renderer;
import dev.kairo.resources.ResourceManager;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Modular Android rendering engine coordinating:
 * - KairoLayoutHostGroup positioning strictly from kairo-layout bounds
 * - Surface & typography styling via KairoStyleApplier
 * - IME/cursor protection via KairoImeBridge & Accessibility via KairoAccessibilityBridge
 * - Optional C++17 native scene-graph & SDF rasterizer via KairoNativeEngine
 */
public final class KairoRenderEngine {
    private static final KairoId MEASURE_SCRATCH_ID = new KairoId(Long.MAX_VALUE, "__kairo_measure__");

    static final class NodeRecord {
        final KairoId id;
        final String componentType;
        final View view;
        final Map<String, String> props = new LinkedHashMap<>();
        final List<KairoId> childIds = new ArrayList<>();
        KairoId parentId;
        ComputedStyle style = ComputedStyle.empty();
        LayoutBounds bounds = LayoutBounds.ZERO;
        Set<VisualState> visualStates = Set.of();

        NodeRecord(KairoId id, String componentType, View view) {
            this.id = id;
            this.componentType = componentType;
            this.view = view;
        }
    }

    private final KairoLayoutHostGroup rootContainer;
    private final KairoImeBridge imeBridge = new KairoImeBridge();
    private final KairoViewFactory viewFactory;
    private final KairoNativeEngine nativeEngine = new KairoNativeEngine();

    private final Map<KairoId, NodeRecord> nodes = new LinkedHashMap<>();
    private KairoId rootNodeId;
    private Consumer<UIEvent> eventSink = ignored -> {};

    private long totalPatchesApplied;
    private int lastPatchBatchSize;
    private long lastFrameDurationMicros;

    public KairoRenderEngine(Context context, ResourceManager resourceManager) {
        Objects.requireNonNull(context, "androidContext cannot be null");
        this.rootContainer = new KairoLayoutHostGroup(context);
        this.viewFactory = new KairoViewFactory(context, imeBridge, resourceManager);
    }

    public KairoLayoutHostGroup rootContainerView() {
        return rootContainer;
    }

    public KairoImeBridge imeBridge() {
        return imeBridge;
    }

    public KairoNativeEngine nativeEngine() {
        return nativeEngine;
    }

    public boolean isNativeAccelerated() {
        return nativeEngine.isActive();
    }

    public LayoutEngine.LeafMeasurer leafMeasurer() {
        return (node, constraints) -> {
            View view = viewFactory.createMeasureView(node.componentType());
            if (node.props() != null) {
                for (Map.Entry<String, String> entry : node.props().entrySet()) {
                    viewFactory.applyProperty(MEASURE_SCRATCH_ID, view, node.componentType(), entry.getKey(), entry.getValue());
                }
            }
            KairoSceneEncoder.EncodedVisualNode encoded = KairoSceneEncoder.encode(
                    node.componentType(),
                    node.style(),
                    LayoutBounds.ZERO,
                    Set.of(),
                    node.props()
            );
            KairoStyleApplier.apply(view, node.style(), encoded);
            viewFactory.applyNodeVisualStyle(MEASURE_SCRATCH_ID, view, encoded);
            viewFactory.cleanupNode(MEASURE_SCRATCH_ID);

            int wSpec = Double.isFinite(constraints.maxWidth())
                    ? View.MeasureSpec.makeMeasureSpec(Math.max(0, (int) constraints.maxWidth()), View.MeasureSpec.AT_MOST)
                    : View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            int hSpec = Double.isFinite(constraints.maxHeight())
                    ? View.MeasureSpec.makeMeasureSpec(Math.max(0, (int) constraints.maxHeight()), View.MeasureSpec.AT_MOST)
                    : View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
            view.measure(wSpec, hSpec);

            double measuredW = view.getMeasuredWidth();
            double measuredH = view.getMeasuredHeight();
            if ("Divider".equals(node.componentType()) && measuredH <= 0) {
                measuredH = 1.0;
            } else if ("Progress".equals(node.componentType()) && measuredH <= 0) {
                measuredH = 16.0;
            }
            return new LayoutEngine.MeasuredSize(measuredW, measuredH);
        };
    }

    public AndroidRenderer.AndroidViewHandle mountRoot(
            KairoId rootId,
            String componentType,
            Consumer<UIEvent> eventSink) {
        unmountRoot();
        this.eventSink = eventSink != null ? eventSink : ignored -> {};
        View rootView = viewFactory.createView(rootId, componentType, this.eventSink);
        NodeRecord rec = new NodeRecord(rootId, componentType, rootView);
        rec.parentId = null;
        nodes.put(rootId, rec);
        this.rootNodeId = rootId;
        rootContainer.addView(rootView);
        rootContainer.setChildBounds(rootView, LayoutBounds.ZERO);
        nativeEngine.setRoot(rootId.value());
        syncVisuals(rec);
        return new AndroidRenderer.AndroidViewHandle(rootId, componentType, rootView);
    }

    private record NodeSnapshot(
            KairoId id,
            String componentType,
            View view,
            KairoId parentId,
            Map<String, String> props,
            List<KairoId> childIds,
            ComputedStyle style,
            LayoutBounds bounds,
            Set<VisualState> visualStates
    ) {}

    public void applyBatch(List<RenderPatch> patchBatch) {
        if (patchBatch == null || patchBatch.isEmpty()) {
            lastPatchBatchSize = 0;
            return;
        }
        RenderPatchBatchValidator.validate(patchBatch);

        Map<KairoId, NodeSnapshot> snapshot = captureSnapshot();
        KairoId prevRootId = this.rootNodeId;

        List<NodeRecord> removedForPool = new ArrayList<>();
        long startNs = System.nanoTime();
        try {
            for (RenderPatch patch : patchBatch) {
                if (patch instanceof RenderPatch.CreateNode create) {
                    handleCreateNode(create);
                } else if (patch instanceof RenderPatch.UpdateProp prop) {
                    handleUpdateProp(prop);
                } else if (patch instanceof RenderPatch.UpdateStyle stylePatch) {
                    handleUpdateStyle(stylePatch);
                } else if (patch instanceof RenderPatch.UpdateVisualStates vsPatch) {
                    handleUpdateVisualStates(vsPatch);
                } else if (patch instanceof RenderPatch.UpdateBounds boundsPatch) {
                    handleUpdateBounds(boundsPatch);
                } else if (patch instanceof RenderPatch.InsertChild insert) {
                    handleInsertChild(insert);
                } else if (patch instanceof RenderPatch.MoveChild move) {
                    handleMoveChild(move);
                } else if (patch instanceof RenderPatch.RemoveNode remove) {
                    handleRemoveNode(remove, removedForPool);
                }
            }
            for (int i = 0; i < removedForPool.size(); i++) {
                NodeRecord removed = removedForPool.get(i);
                viewFactory.recycleView(removed.id, removed.componentType, removed.view);
            }
            lastPatchBatchSize = patchBatch.size();
            totalPatchesApplied += patchBatch.size();
            lastFrameDurationMicros = Math.max(1L, (System.nanoTime() - startNs) / 1_000L);
        } catch (RuntimeException ex) {
            restoreSnapshot(snapshot, prevRootId);
            throw ex;
        }
    }

    private Map<KairoId, NodeSnapshot> captureSnapshot() {
        Map<KairoId, NodeSnapshot> snapshot = new LinkedHashMap<>(nodes.size());
        for (NodeRecord rec : nodes.values()) {
            snapshot.put(rec.id, new NodeSnapshot(
                    rec.id,
                    rec.componentType,
                    rec.view,
                    rec.parentId,
                    new LinkedHashMap<>(rec.props),
                    new ArrayList<>(rec.childIds),
                    rec.style,
                    rec.bounds,
                    Set.copyOf(rec.visualStates)
            ));
        }
        return snapshot;
    }

    private void restoreSnapshot(
            Map<KairoId, NodeSnapshot> snapshot,
            KairoId prevRootId) {
        for (KairoId currentId : new ArrayList<>(nodes.keySet())) {
            if (!snapshot.containsKey(currentId)) {
                viewFactory.cleanupNode(currentId);
            }
        }
        rootContainer.removeAllViews();
        nodes.clear();
        this.rootNodeId = prevRootId;
        nativeEngine.clear();
        if (prevRootId != null) {
            nativeEngine.setRoot(prevRootId.value());
        }

        for (NodeSnapshot snap : snapshot.values()) {
            ViewGroup host = resolveChildHost(snap.view());
            if (host != null) {
                host.removeAllViews();
            }
            NodeRecord restored = new NodeRecord(snap.id(), snap.componentType(), snap.view());
            restored.parentId = snap.parentId();
            restored.props.putAll(snap.props());
            restored.childIds.addAll(snap.childIds());
            restored.style = snap.style();
            restored.bounds = snap.bounds();
            restored.visualStates = snap.visualStates();
            nodes.put(restored.id, restored);
        }

        NodeRecord rootRec = prevRootId != null ? nodes.get(prevRootId) : null;
        if (rootRec != null) {
            rootContainer.addView(rootRec.view);
            rootContainer.setChildBounds(rootRec.view, resolveRelativeBounds(rootRec));
        }

        for (NodeRecord rec : nodes.values()) {
            ViewGroup host = resolveChildHost(rec.view);
            if (host != null) {
                for (KairoId childId : rec.childIds) {
                    NodeRecord child = nodes.get(childId);
                    if (child != null) {
                        host.addView(child.view);
                        if (host instanceof KairoLayoutHostGroup group) {
                            group.setChildBounds(child.view, resolveRelativeBounds(child));
                        }
                    }
                }
            }
            for (Map.Entry<String, String> prop : rec.props.entrySet()) {
                viewFactory.applyProperty(rec.id, rec.view, rec.componentType, prop.getKey(), prop.getValue());
            }
            syncVisuals(rec);
            syncNativeChildren(rec);
        }
    }

    public void unmountRoot() {
        rootContainer.removeAllViews();
        for (KairoId id : new ArrayList<>(nodes.keySet())) {
            viewFactory.cleanupNode(id);
        }
        nodes.clear();
        rootNodeId = null;
        nativeEngine.clear();
        viewFactory.getRecyclingPool().clear();
    }

    public void destroy() {
        unmountRoot();
        nativeEngine.close();
    }

    public KairoViewFactory.ViewRecyclingPool recyclingPool() {
        return viewFactory.getRecyclingPool();
    }

    public Set<KairoId> mountedIds() {
        return Collections.unmodifiableSet(nodes.keySet());
    }

    public Renderer.RendererTreeSnapshot inspectTree() {
        Map<KairoId, Renderer.RendererNodeSnapshot> treeNodes = new LinkedHashMap<>(nodes.size());
        for (NodeRecord rec : nodes.values()) {
            treeNodes.put(rec.id, new Renderer.RendererNodeSnapshot(rec.id, rec.componentType, rec.childIds));
        }
        return new Renderer.RendererTreeSnapshot(rootNodeId, treeNodes);
    }

    public RenderEngineStats stats() {
        String backend = nativeEngine.isActive() ? "android-views+cpp-sdf-v1" : "android-views-canvas-v1";
        return new RenderEngineStats(
                backend,
                nativeEngine.isActive(),
                nodes.size(),
                lastPatchBatchSize,
                totalPatchesApplied,
                lastFrameDurationMicros
        );
    }

    public boolean renderNativeSceneToBitmap(Bitmap bitmap) {
        return nativeEngine.renderToBitmap(bitmap);
    }

    public boolean renderNativeSceneToSurface(Surface surface) {
        return nativeEngine.renderToSurface(surface);
    }

    private void handleCreateNode(RenderPatch.CreateNode create) {
        NodeRecord rec = nodes.get(create.id());
        if (rec == null) {
            View view = viewFactory.createView(create.id(), create.componentType(), eventSink);
            rec = new NodeRecord(create.id(), create.componentType(), view);
            nodes.put(create.id(), rec);
        }
        rec.style = create.style() != null ? create.style() : ComputedStyle.empty();
        for (Map.Entry<String, String> entry : create.props().entrySet()) {
            rec.props.put(entry.getKey(), entry.getValue());
            viewFactory.applyProperty(rec.id, rec.view, rec.componentType, entry.getKey(), entry.getValue());
        }
        syncVisuals(rec);
    }

    private void handleUpdateProp(RenderPatch.UpdateProp prop) {
        NodeRecord rec = nodes.get(prop.id());
        if (rec == null) return;
        if (prop.value() == null) {
            rec.props.remove(prop.property());
        } else {
            rec.props.put(prop.property(), prop.value());
        }
        viewFactory.applyProperty(rec.id, rec.view, rec.componentType, prop.property(), prop.value());
        if ("visible".equals(prop.property()) || "overflow".equals(prop.property())) {
            syncVisuals(rec);
        }
    }

    private void handleUpdateStyle(RenderPatch.UpdateStyle stylePatch) {
        NodeRecord rec = nodes.get(stylePatch.id());
        if (rec == null) return;
        rec.style = stylePatch.style() != null ? stylePatch.style() : ComputedStyle.empty();
        syncVisuals(rec);
    }

    private void handleUpdateVisualStates(RenderPatch.UpdateVisualStates vsPatch) {
        NodeRecord rec = nodes.get(vsPatch.id());
        if (rec == null) return;
        rec.visualStates = vsPatch.states() != null ? Set.copyOf(vsPatch.states()) : Set.of();
        syncVisuals(rec);
    }

    private void handleUpdateBounds(RenderPatch.UpdateBounds boundsPatch) {
        NodeRecord rec = nodes.get(boundsPatch.id());
        if (rec == null) return;
        rec.bounds = boundsPatch.bounds() != null ? boundsPatch.bounds() : LayoutBounds.ZERO;
        applyBoundsToParentHostAndNative(rec);
        for (int i = 0; i < rec.childIds.size(); i++) {
            NodeRecord child = nodes.get(rec.childIds.get(i));
            if (child != null) {
                applyBoundsToParentHostAndNative(child);
            }
        }
    }

    private void handleInsertChild(RenderPatch.InsertChild insert) {
        NodeRecord parent = nodes.get(insert.parentId());
        NodeRecord child = nodes.get(insert.childId());
        if (parent == null || child == null) return;

        if (child.parentId != null && !Objects.equals(child.parentId, parent.id)) {
            NodeRecord prevParent = nodes.get(child.parentId);
            if (prevParent != null) {
                prevParent.childIds.remove(child.id);
                syncNativeChildren(prevParent);
            }
        }
        child.parentId = parent.id;

        ViewGroup container = resolveChildHost(parent.view);
        if (container != null) {
            if (child.view.getParent() instanceof ViewGroup oldParent) {
                if (oldParent instanceof KairoLayoutHostGroup oldHost && oldParent != container) {
                    oldHost.clearChildBounds(child.view);
                }
                oldParent.removeView(child.view);
            }
            int idx = Math.max(0, Math.min(insert.index(), container.getChildCount()));
            container.addView(child.view, idx);
            applyBoundsToParentHostAndNative(child);
        }

        parent.childIds.remove(child.id);
        int listIdx = Math.max(0, Math.min(insert.index(), parent.childIds.size()));
        parent.childIds.add(listIdx, child.id);
        syncNativeChildren(parent);
    }

    private void handleMoveChild(RenderPatch.MoveChild move) {
        NodeRecord parent = nodes.get(move.parentId());
        NodeRecord child = nodes.get(move.childId());
        if (parent == null || child == null) return;

        child.parentId = parent.id;
        ViewGroup container = resolveChildHost(parent.view);
        if (container != null) {
            container.removeView(child.view);
            int idx = Math.max(0, Math.min(move.toIndex(), container.getChildCount()));
            container.addView(child.view, idx);
            applyBoundsToParentHostAndNative(child);
        }

        parent.childIds.remove(child.id);
        int listIdx = Math.max(0, Math.min(move.toIndex(), parent.childIds.size()));
        parent.childIds.add(listIdx, child.id);
        syncNativeChildren(parent);
    }

    private void handleRemoveNode(RenderPatch.RemoveNode remove, List<NodeRecord> removedForPool) {
        KairoId targetId = remove.id();
        NodeRecord rec = nodes.get(targetId);
        if (rec != null) {
            rec.parentId = null;
            if (rec.view.getParent() instanceof ViewGroup vg) {
                if (vg instanceof KairoLayoutHostGroup host) {
                    host.clearChildBounds(rec.view);
                }
                vg.removeView(rec.view);
            }
        }
        for (NodeRecord parentRec : nodes.values()) {
            if (parentRec.childIds.remove(targetId)) {
                syncNativeChildren(parentRec);
            }
        }
        removeSubtreeRecords(targetId, removedForPool);
        nativeEngine.removeNode(targetId.value());
    }

    private void removeSubtreeRecords(KairoId id, List<NodeRecord> removedForPool) {
        NodeRecord rec = nodes.remove(id);
        viewFactory.cleanupNode(id);
        if (rec != null) {
            rec.parentId = null;
            if (rec.view instanceof KairoLayoutHostGroup.KairoScrollView scroll) {
                scroll.contentHost().removeAllViews();
            } else if (rec.view instanceof ViewGroup vg) {
                vg.removeAllViews();
            }
            for (KairoId childId : List.copyOf(rec.childIds)) {
                removeSubtreeRecords(childId, removedForPool);
            }
            rec.childIds.clear();
            removedForPool.add(rec);
        }
    }

    private LayoutBounds resolveRelativeBounds(NodeRecord rec) {
        if (rec == null || rec.bounds == null) {
            return LayoutBounds.ZERO;
        }
        if (rec.parentId == null) {
            return new LayoutBounds(0.0, 0.0, rec.bounds.width(), rec.bounds.height());
        }
        NodeRecord parent = nodes.get(rec.parentId);
        if (parent == null || parent.bounds == null) {
            return rec.bounds;
        }
        return new LayoutBounds(
                rec.bounds.x() - parent.bounds.x(),
                rec.bounds.y() - parent.bounds.y(),
                rec.bounds.width(),
                rec.bounds.height()
        );
    }

    private void applyBoundsToParentHostAndNative(NodeRecord rec) {
        LayoutBounds relBounds = resolveRelativeBounds(rec);
        if (rec.view.getParent() instanceof KairoLayoutHostGroup parentGroup) {
            parentGroup.setChildBounds(rec.view, relBounds);
        }
        syncNativeOnly(rec);
    }

    private ViewGroup resolveChildHost(View parentView) {
        if (parentView instanceof KairoLayoutHostGroup.KairoScrollView scrollView) {
            return scrollView.contentHost();
        }
        if (parentView instanceof ViewGroup vg) {
            return vg;
        }
        return null;
    }

    private void syncVisuals(NodeRecord rec) {
        KairoSceneEncoder.EncodedVisualNode encoded = KairoSceneEncoder.encode(
                rec.componentType,
                rec.style,
                resolveRelativeBounds(rec),
                rec.visualStates,
                rec.props
        );
        KairoStyleApplier.apply(rec.view, rec.style, encoded);
        viewFactory.applyNodeVisualStyle(rec.id, rec.view, encoded);
        nativeEngine.upsertNode(rec.id.value(), encoded);
    }

    private void syncNativeOnly(NodeRecord rec) {
        if (!nativeEngine.isActive()) return;
        KairoSceneEncoder.EncodedVisualNode encoded = KairoSceneEncoder.encode(
                rec.componentType,
                rec.style,
                resolveRelativeBounds(rec),
                rec.visualStates,
                rec.props
        );
        nativeEngine.upsertNode(rec.id.value(), encoded);
    }

    private void syncNativeChildren(NodeRecord parent) {
        if (!nativeEngine.isActive()) return;
        long[] ids = new long[parent.childIds.size()];
        for (int i = 0; i < parent.childIds.size(); i++) {
            ids[i] = parent.childIds.get(i).value();
        }
        nativeEngine.setChildren(parent.id.value(), ids);
    }
}
