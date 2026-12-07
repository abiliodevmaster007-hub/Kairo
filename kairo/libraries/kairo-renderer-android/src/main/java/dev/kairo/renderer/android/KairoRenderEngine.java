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
    private final BatchUndoJournal<NodeRecord> undoJournal = new BatchUndoJournal<>();
    private KairoId rootNodeId;
    private Consumer<UIEvent> eventSink = ignored -> {};

    private long totalPatchesApplied;
    private int lastPatchBatchSize;
    private long lastFrameDurationMicros;
    private long totalLeafMeasureCalls;
    private long lastLeafMeasureMicros;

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

    private final LayoutEngine.LeafMeasurer cachedLeafMeasurer;

    public KairoRenderEngine(Context context, ResourceManager resourceManager) {
        Objects.requireNonNull(context, "androidContext cannot be null");
        this.rootContainer = new KairoLayoutHostGroup(context);
        this.viewFactory = new KairoViewFactory(context, imeBridge, resourceManager);
        this.cachedLeafMeasurer = (node, constraints) -> {
            long startNs = System.nanoTime();
            try {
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
            } finally {
                totalLeafMeasureCalls++;
                lastLeafMeasureMicros = Math.max(0L, (System.nanoTime() - startNs) / 1_000L);
            }
        };
    }

    public LayoutEngine.LeafMeasurer leafMeasurer() {
        return cachedLeafMeasurer;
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

    public void applyBatch(List<RenderPatch> patchBatch) {
        if (patchBatch == null || patchBatch.isEmpty()) {
            lastPatchBatchSize = 0;
            return;
        }
        RenderPatchBatchValidator.validate(patchBatch);

        undoJournal.beginBatch(this.rootNodeId);
        List<NodeRecord> removedForPool = new ArrayList<>();
        long startNs = System.nanoTime();
        try {
            for (int i = 0; i < patchBatch.size(); i++) {
                RenderPatch patch = patchBatch.get(i);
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
            rollbackBatch();
            throw ex;
        } finally {
            undoJournal.reset();
        }
    }

    private void rollbackBatch() {
        List<KairoId> createdIds = undoJournal.createdIds();
        for (int i = createdIds.size() - 1; i >= 0; i--) {
            KairoId createdId = createdIds.get(i);
            NodeRecord createdRec = nodes.remove(createdId);
            if (createdRec != null && createdRec.view.getParent() instanceof ViewGroup vg) {
                if (vg instanceof KairoLayoutHostGroup host) {
                    host.clearChildBounds(createdRec.view);
                }
                vg.removeView(createdRec.view);
            }
            viewFactory.cleanupNode(createdId);
            nativeEngine.removeNode(createdId.value());
        }

        for (BatchUndoJournal.NodeUndo<NodeRecord> entry : undoJournal.existingEntries()) {
            NodeRecord rec = entry.record;
            nodes.put(rec.id, rec);

            if (entry.hasParentUndo) {
                rec.parentId = entry.origParentId;
            }
            if (entry.hasChildIdsUndo) {
                rec.childIds.clear();
                rec.childIds.addAll(entry.origChildIds);
            }
            if (entry.hasStyleUndo) {
                rec.style = entry.origStyle;
            }
            if (entry.hasBoundsUndo) {
                rec.bounds = entry.origBounds;
            }
            if (entry.hasVisualStatesUndo) {
                rec.visualStates = entry.origVisualStates;
            }
            if (entry.hasPropsUndo) {
                if (entry.fullPropsSnapshot != null) {
                    for (String currentKey : new ArrayList<>(rec.props.keySet())) {
                        if (!entry.fullPropsSnapshot.containsKey(currentKey)) {
                            viewFactory.applyProperty(rec.id, rec.view, rec.componentType, currentKey, null);
                        }
                    }
                    rec.props.clear();
                    rec.props.putAll(entry.fullPropsSnapshot);
                    for (Map.Entry<String, String> prop : rec.props.entrySet()) {
                        viewFactory.applyProperty(rec.id, rec.view, rec.componentType, prop.getKey(), prop.getValue());
                    }
                } else if (entry.propUndo != null) {
                    for (Map.Entry<String, String> propDelta : entry.propUndo.entrySet()) {
                        String key = propDelta.getKey();
                        String origVal = propDelta.getValue();
                        if (origVal == BatchUndoJournal.MISSING_PROP_SENTINEL) {
                            rec.props.remove(key);
                            viewFactory.applyProperty(rec.id, rec.view, rec.componentType, key, null);
                        } else {
                            rec.props.put(key, origVal);
                            viewFactory.applyProperty(rec.id, rec.view, rec.componentType, key, origVal);
                        }
                    }
                }
            }
        }

        this.rootNodeId = undoJournal.prevRootId();
        if (this.rootNodeId != null) {
            nativeEngine.setRoot(this.rootNodeId.value());
            NodeRecord rootRec = nodes.get(this.rootNodeId);
            if (rootRec != null && rootRec.view.getParent() != rootContainer) {
                if (rootRec.view.getParent() instanceof ViewGroup oldParent) {
                    if (oldParent instanceof KairoLayoutHostGroup oldHost) {
                        oldHost.clearChildBounds(rootRec.view);
                    }
                    oldParent.removeView(rootRec.view);
                }
                rootContainer.addView(rootRec.view);
                rootContainer.setChildBounds(rootRec.view, resolveRelativeBounds(rootRec));
            }
        }

        for (BatchUndoJournal.NodeUndo<NodeRecord> entry : undoJournal.existingEntries()) {
            NodeRecord rec = entry.record;
            if (entry.hasChildIdsUndo) {
                ViewGroup host = resolveChildHost(rec.view);
                if (host != null) {
                    host.removeAllViews();
                    for (int i = 0; i < rec.childIds.size(); i++) {
                        NodeRecord child = nodes.get(rec.childIds.get(i));
                        if (child != null) {
                            if (child.view.getParent() instanceof ViewGroup wrongParent && wrongParent != host) {
                                if (wrongParent instanceof KairoLayoutHostGroup wrongHost) {
                                    wrongHost.clearChildBounds(child.view);
                                }
                                wrongParent.removeView(child.view);
                            }
                            host.addView(child.view);
                            if (host instanceof KairoLayoutHostGroup group) {
                                group.setChildBounds(child.view, resolveRelativeBounds(child));
                            }
                        }
                    }
                }
                syncNativeChildren(rec);
            }
            if (entry.wasRemoved || entry.hasPropsUndo || entry.hasStyleUndo || entry.hasVisualStatesUndo) {
                syncVisuals(rec);
                if (entry.hasBoundsUndo) {
                    applyBoundsToParentHostAndNative(rec);
                }
            } else if (entry.hasBoundsUndo) {
                applyBoundsToParentHostAndNative(rec);
            }
            if (entry.hasBoundsUndo && !rec.childIds.isEmpty()) {
                for (int i = 0; i < rec.childIds.size(); i++) {
                    NodeRecord child = nodes.get(rec.childIds.get(i));
                    if (child != null) {
                        applyBoundsToParentHostAndNative(child);
                    }
                }
            }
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
                lastFrameDurationMicros,
                totalLeafMeasureCalls,
                lastLeafMeasureMicros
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
            undoJournal.recordCreated(create.id());
        } else {
            undoJournal.recordStyleUndo(rec.id, rec, rec.style);
            for (String key : create.props().keySet()) {
                String prevVal = rec.props.get(key);
                boolean hadKey = prevVal != null || rec.props.containsKey(key);
                undoJournal.recordPropUndo(rec.id, rec, key, hadKey, prevVal);
            }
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
        String prevVal = rec.props.get(prop.property());
        boolean hadKey = prevVal != null || rec.props.containsKey(prop.property());
        if (prop.value() == null ? !hadKey : prop.value().equals(prevVal)) {
            return;
        }
        undoJournal.recordPropUndo(rec.id, rec, prop.property(), hadKey, prevVal);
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
        ComputedStyle nextStyle = stylePatch.style() != null ? stylePatch.style() : ComputedStyle.empty();
        if (Objects.equals(rec.style, nextStyle)) {
            return;
        }
        undoJournal.recordStyleUndo(rec.id, rec, rec.style);
        rec.style = nextStyle;
        syncVisuals(rec);
    }

    private void handleUpdateVisualStates(RenderPatch.UpdateVisualStates vsPatch) {
        NodeRecord rec = nodes.get(vsPatch.id());
        if (rec == null) return;
        Set<VisualState> incoming = vsPatch.states() != null ? vsPatch.states() : Set.of();
        if (Objects.equals(rec.visualStates, incoming)) {
            return;
        }
        undoJournal.recordVisualStatesUndo(rec.id, rec, rec.visualStates);
        rec.visualStates = incoming.isEmpty() ? Set.of() : Set.copyOf(incoming);
        syncVisuals(rec);
    }

    private void handleUpdateBounds(RenderPatch.UpdateBounds boundsPatch) {
        NodeRecord rec = nodes.get(boundsPatch.id());
        if (rec == null) return;
        LayoutBounds nextBounds = boundsPatch.bounds() != null ? boundsPatch.bounds() : LayoutBounds.ZERO;
        LayoutBounds prevBounds = rec.bounds;
        if (nextBounds.equals(prevBounds)) {
            return;
        }
        undoJournal.recordBoundsUndo(rec.id, rec, prevBounds);
        rec.bounds = nextBounds;
        applyBoundsToParentHostAndNative(rec);
        if (!rec.childIds.isEmpty() && BatchUndoJournal.shouldPropagateBoundsToChildren(prevBounds, nextBounds)) {
            for (int i = 0; i < rec.childIds.size(); i++) {
                NodeRecord child = nodes.get(rec.childIds.get(i));
                if (child != null) {
                    applyBoundsToParentHostAndNative(child);
                }
            }
        }
    }

    private void handleInsertChild(RenderPatch.InsertChild insert) {
        NodeRecord parent = nodes.get(insert.parentId());
        NodeRecord child = nodes.get(insert.childId());
        if (parent == null || child == null) return;

        undoJournal.recordStructureUndo(parent.id, parent, parent.parentId, parent.childIds);
        undoJournal.recordParentPointerUndo(child.id, child, child.parentId);

        if (child.parentId != null && !Objects.equals(child.parentId, parent.id)) {
            NodeRecord prevParent = nodes.get(child.parentId);
            if (prevParent != null) {
                undoJournal.recordStructureUndo(prevParent.id, prevParent, prevParent.parentId, prevParent.childIds);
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

        undoJournal.recordStructureUndo(parent.id, parent, parent.parentId, parent.childIds);
        undoJournal.recordParentPointerUndo(child.id, child, child.parentId);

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
        boolean detachedFromDirectParent = false;
        if (rec != null && rec.parentId != null) {
            NodeRecord parentRec = nodes.get(rec.parentId);
            if (parentRec != null && parentRec.childIds.contains(targetId)) {
                undoJournal.recordStructureUndo(parentRec.id, parentRec, parentRec.parentId, parentRec.childIds);
                parentRec.childIds.remove(targetId);
                syncNativeChildren(parentRec);
                detachedFromDirectParent = true;
            }
        }
        if (!detachedFromDirectParent && !Objects.equals(targetId, this.rootNodeId)) {
            for (NodeRecord parentRec : nodes.values()) {
                if (parentRec.childIds.contains(targetId)) {
                    undoJournal.recordStructureUndo(parentRec.id, parentRec, parentRec.parentId, parentRec.childIds);
                    parentRec.childIds.remove(targetId);
                    syncNativeChildren(parentRec);
                }
            }
        }
        snapshotSubtreeBeforeRemove(targetId);
        if (rec != null) {
            rec.parentId = null;
            if (rec.view.getParent() instanceof ViewGroup vg) {
                if (vg instanceof KairoLayoutHostGroup host) {
                    host.clearChildBounds(rec.view);
                }
                vg.removeView(rec.view);
            }
        }
        removeSubtreeRecords(targetId, removedForPool);
        nativeEngine.removeNode(targetId.value());
    }

    private void snapshotSubtreeBeforeRemove(KairoId id) {
        NodeRecord rec = nodes.get(id);
        if (rec == null) {
            return;
        }
        undoJournal.recordFullRemoveUndo(
                rec.id,
                rec,
                rec.parentId,
                rec.childIds,
                rec.props,
                rec.style,
                rec.bounds,
                rec.visualStates
        );
        for (int i = 0; i < rec.childIds.size(); i++) {
            snapshotSubtreeBeforeRemove(rec.childIds.get(i));
        }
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
            for (int i = 0; i < rec.childIds.size(); i++) {
                removeSubtreeRecords(rec.childIds.get(i), removedForPool);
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
