package dev.kairo.renderer.ios;

import dev.kairo.core.KairoId;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.renderer.api.RenderBackend;
import dev.kairo.renderer.api.RenderEngineStats;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.Renderer;
import dev.kairo.renderer.api.TypedRenderPatch;
import dev.kairo.renderer.api.TypedValue;
import dev.kairo.resources.ResourceManager;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Consumer;

/**
 * iOS 16+ hardware-accelerated {@link RenderBackend} backed by Skia over Metal ({@code CAMetalLayer})
 * and CoreText glyph shaping.
 *
 * <p>Consumes both standard {@link RenderPatch} and zero-parse {@link TypedRenderPatch} batches
 * with atomic {@code O(P)} rollback via {@link IosBatchUndoJournal}. Synchronizes native UIKit
 * overlays for text input ({@link IosTextInputAdapter}) and VoiceOver ({@link IosAccessibilityAdapter}).</p>
 */
public final class MetalSkiaBackend implements RenderBackend {
    static final int SCENE_MAGIC = 0x4B494F53; // "KIOS"
    static final int SCENE_VERSION = 1;

    public record TransitionSpec(String type, String direction, int durationMillis, boolean reversed) {}

    public static final class NodeRecord {
        final KairoId id;
        final String componentType;
        final Map<String, String> props = new LinkedHashMap<>();
        final Map<String, TypedValue> typedProps = new LinkedHashMap<>();
        final List<KairoId> childIds = new ArrayList<>();
        KairoId parentId;
        ComputedStyle style = ComputedStyle.empty();
        LayoutBounds bounds = LayoutBounds.ZERO;
        Set<VisualState> visualStates = Set.of();
        double scrollOffsetX;
        double scrollOffsetY;

        NodeRecord(KairoId id, String componentType) {
            this.id = id;
            this.componentType = componentType;
        }

        String stringProp(String key) {
            TypedValue tv = typedProps.get(key);
            if (tv != null) {
                return tv.asString();
            }
            return props.get(key);
        }

        TypedValue typedProp(String key) {
            TypedValue tv = typedProps.get(key);
            if (tv != null) {
                return tv;
            }
            String s = props.get(key);
            return s != null ? new TypedValue.StringValue(s) : null;
        }
    }

    private final ResourceManager resourceManager;
    private final Map<KairoId, NodeRecord> nodes = new LinkedHashMap<>();
    private final IosBatchUndoJournal<NodeRecord> undoJournal = new IosBatchUndoJournal<>();
    private final IosTextInputAdapter textInputAdapter = new IosTextInputAdapter();
    private final IosAccessibilityAdapter accessibilityAdapter = new IosAccessibilityAdapter();

    private long surfaceHandle;
    private int surfaceWidthPx;
    private int surfaceHeightPx;
    private float scaleFactor = 2.0f;
    private boolean frameOpen;
    private boolean sceneDirty;

    private KairoId rootNodeId;
    private Consumer<UIEvent> eventSink = ignored -> {};
    private KairoId hoveredNodeId;
    private KairoId pressedNodeId;
    private KairoId focusedNodeId;
    private TransitionSpec pendingTransition;

    private long totalPatchesApplied;
    private int lastPatchBatchSize;
    private long lastFrameDurationMicros;
    private long leafMeasureCalls;
    private long lastLeafMeasureMicros;
    private final LayoutEngine.LeafMeasurer cachedLeafMeasurer;

    public MetalSkiaBackend() {
        this(null);
    }

    public MetalSkiaBackend(ResourceManager resourceManager) {
        this.resourceManager = resourceManager;
        this.cachedLeafMeasurer = (node, constraints) -> {
            long startNs = System.nanoTime();
            try {
                return measureLeafInternal(node.componentType(), node.style(), node.props(), constraints.maxWidth());
            } finally {
                leafMeasureCalls++;
                lastLeafMeasureMicros = Math.max(0L, (System.nanoTime() - startNs) / 1_000L);
            }
        };
    }

    @Override
    public String backendName() {
        return IosNativeBridge.isNativeAccelerated() ? "kairo-ios+metal-skia-v2" : "kairo-ios-headless-v2";
    }

    public boolean isNativeAccelerated() {
        return IosNativeBridge.isNativeAccelerated();
    }

    public ResourceManager resourceManager() {
        return resourceManager;
    }

    public IosTextInputAdapter textInputAdapter() {
        return textInputAdapter;
    }

    public IosAccessibilityAdapter accessibilityAdapter() {
        return accessibilityAdapter;
    }

    public LayoutEngine.LeafMeasurer leafMeasurer() {
        return cachedLeafMeasurer;
    }

    public long surfaceHandle() {
        return surfaceHandle;
    }

    public float scaleFactor() {
        return scaleFactor;
    }

    public TransitionSpec pendingTransition() {
        return pendingTransition;
    }

    @Override
    public void initializeSurface(Object nativeWindowHandle, int width, int height) {
        initializeSurface(nativeWindowHandle, width, height, scaleFactor);
    }

    public void initializeSurface(Object metalLayerHandle, int widthPx, int heightPx, float scaleFactor) {
        this.surfaceWidthPx = Math.max(1, widthPx);
        this.surfaceHeightPx = Math.max(1, heightPx);
        this.scaleFactor = scaleFactor > 0f ? scaleFactor : 2.0f;
        this.surfaceHandle = IosNativeBridge.driver().createSurface(
                metalLayerHandle,
                this.surfaceWidthPx,
                this.surfaceHeightPx,
                this.scaleFactor
        );
        this.sceneDirty = true;
    }

    @Override
    public void resizeSurface(int width, int height) {
        resizeSurface(width, height, this.scaleFactor);
    }

    public void resizeSurface(int widthPx, int heightPx, float scaleFactor) {
        this.surfaceWidthPx = Math.max(1, widthPx);
        this.surfaceHeightPx = Math.max(1, heightPx);
        this.scaleFactor = scaleFactor > 0f ? scaleFactor : this.scaleFactor;
        if (this.surfaceHandle != 0L) {
            IosNativeBridge.driver().resizeSurface(this.surfaceHandle, this.surfaceWidthPx, this.surfaceHeightPx, this.scaleFactor);
        }
        this.sceneDirty = true;
    }

    @Override
    public void beginFrame() {
        if (!frameOpen) {
            frameOpen = true;
            if (surfaceHandle != 0L) {
                IosNativeBridge.driver().beginFrame(surfaceHandle);
            }
        }
    }

    @Override
    public void applyPatches(List<RenderPatch> patches) {
        if (patches == null || patches.isEmpty()) {
            return;
        }
        IosPatchValidator.validate(patches);
        undoJournal.beginBatch(rootNodeId);
        try {
            for (RenderPatch patch : patches) {
                applySingle(patch);
            }
            undoJournal.reset();
            lastPatchBatchSize = patches.size();
            totalPatchesApplied += patches.size();
            sceneDirty = true;
        } catch (RuntimeException ex) {
            rollbackBatch();
            throw ex;
        }
    }

    @Override
    public void endFrame() {
        long startNs = System.nanoTime();
        try {
            if (sceneDirty) {
                byte[] commands = encodeSceneCommands();
                if (surfaceHandle != 0L) {
                    IosNativeBridge.driver().commitDrawCommands(surfaceHandle, commands);
                }
                if (accessibilityAdapter.isEnabled()) {
                    accessibilityAdapter.sync(surfaceHandle, rootNodeId, nodes);
                }
                syncFocusedInputIfActive();
                sceneDirty = false;
                pendingTransition = null;
            }
            if (frameOpen && surfaceHandle != 0L) {
                IosNativeBridge.driver().endFrame(surfaceHandle);
            }
        } finally {
            frameOpen = false;
            lastFrameDurationMicros = Math.max(0L, (System.nanoTime() - startNs) / 1_000L);
        }
    }

    public void flushFrame() {
        if (!sceneDirty && !frameOpen) {
            return;
        }
        beginFrame();
        endFrame();
    }

    @Override
    public void setAccessibilityEnabled(boolean enabled) {
        accessibilityAdapter.setEnabled(surfaceHandle, enabled);
        if (enabled && rootNodeId != null) {
            accessibilityAdapter.sync(surfaceHandle, rootNodeId, nodes);
        }
    }

    public void prepareTransition(String type, String direction, int durationMillis, boolean reversed) {
        this.pendingTransition = new TransitionSpec(
                type != null ? type : "fade",
                direction != null ? direction : "forward",
                Math.max(0, durationMillis),
                reversed
        );
        this.sceneDirty = true;
    }

    public void handleMemoryWarning() {
        if (surfaceHandle != 0L) {
            IosNativeBridge.driver().releaseTransientCaches(surfaceHandle);
        }
    }

    public void mountRoot(KairoId rootId, String componentType, Consumer<UIEvent> eventSink) {
        if (rootId == null) {
            throw new IllegalArgumentException("rootId cannot be null");
        }
        this.eventSink = eventSink != null ? eventSink : ignored -> {};
        this.rootNodeId = rootId;
        nodes.computeIfAbsent(rootId, id -> new NodeRecord(id, componentType != null ? componentType : "Box"));
        sceneDirty = true;
    }

    public void unmountRoot() {
        nodes.clear();
        rootNodeId = null;
        hoveredNodeId = null;
        pressedNodeId = null;
        focusedNodeId = null;
        textInputAdapter.blur(surfaceHandle);
        sceneDirty = true;
    }

    public Set<KairoId> mountedIds() {
        return Collections.unmodifiableSet(nodes.keySet());
    }

    public TypedValue typedPropOf(KairoId id, String property) {
        NodeRecord rec = nodes.get(id);
        return rec != null ? rec.typedProp(property) : null;
    }

    public Renderer.RendererTreeSnapshot inspectTree() {
        Map<KairoId, Renderer.RendererNodeSnapshot> snap = new LinkedHashMap<>(nodes.size());
        for (NodeRecord rec : nodes.values()) {
            snap.put(rec.id, new Renderer.RendererNodeSnapshot(rec.id, rec.componentType, rec.childIds));
        }
        return new Renderer.RendererTreeSnapshot(rootNodeId, snap);
    }

    public RenderEngineStats stats() {
        return new RenderEngineStats(
                backendName(),
                isNativeAccelerated(),
                nodes.size(),
                lastPatchBatchSize,
                totalPatchesApplied,
                lastFrameDurationMicros,
                leafMeasureCalls,
                lastLeafMeasureMicros
        );
    }

    // --- Touch, iPad Pointer & Scroll Event Routing ---

    public KairoId hitTest(double x, double y) {
        if (rootNodeId == null) {
            return null;
        }
        return hitTestRecursive(rootNodeId, x, y);
    }

    public void dispatchTouchDown(double x, double y) {
        KairoId hit = hitTest(x, y);
        pressedNodeId = hit;
        if (hit != null) {
            eventSink.accept(new CommonEvents.PointerPressEvent(hit, true));
            NodeRecord rec = nodes.get(hit);
            if (isInputNode(rec)) {
                focusNode(rec);
            } else if (focusedNodeId != null && !focusedNodeId.equals(hit)) {
                blurFocusedNode();
            }
        } else if (focusedNodeId != null) {
            blurFocusedNode();
        }
    }

    public void dispatchTouchUp(double x, double y) {
        KairoId previous = pressedNodeId;
        pressedNodeId = null;
        KairoId hit = hitTest(x, y);
        if (previous != null) {
            eventSink.accept(new CommonEvents.PointerPressEvent(previous, false));
            if (previous.equals(hit)) {
                eventSink.accept(new CommonEvents.ClickEvent(previous));
            }
        }
    }

    public void dispatchPointerHover(double x, double y) {
        KairoId hit = hitTest(x, y);
        if (hoveredNodeId != null && !hoveredNodeId.equals(hit)) {
            eventSink.accept(new CommonEvents.HoverEvent(hoveredNodeId, false));
        }
        if (hit != null && !hit.equals(hoveredNodeId)) {
            eventSink.accept(new CommonEvents.HoverEvent(hit, true));
        }
        hoveredNodeId = hit;
    }

    public void dispatchScroll(double x, double y, double deltaX, double deltaY) {
        KairoId target = hitTest(x, y);
        while (target != null) {
            NodeRecord rec = nodes.get(target);
            if (rec == null) {
                break;
            }
            if (isScrollableNode(rec)) {
                rec.scrollOffsetX = Math.max(0.0, rec.scrollOffsetX + deltaX);
                rec.scrollOffsetY = Math.max(0.0, rec.scrollOffsetY + deltaY);
                eventSink.accept(new CommonEvents.ScrollEvent(rec.id, rec.scrollOffsetX, rec.scrollOffsetY));
                sceneDirty = true;
                return;
            }
            target = rec.parentId;
        }
    }

    public void dispatchAccessibilityAction(KairoId nodeId, String actionName) {
        accessibilityAdapter.performAction(nodeId, actionName, eventSink);
    }

    public void dispatchTextInputChanged(String text, int selStart, int selEnd, int markedStart, int markedLen) {
        textInputAdapter.handleNativeTextChanged(text, selStart, selEnd, markedStart, markedLen, eventSink);
    }

    public void dispatchTextInputSubmit() {
        textInputAdapter.handleNativeSubmit(eventSink);
    }

    @Override
    public void dispose() {
        unmountRoot();
        if (surfaceHandle != 0L) {
            IosNativeBridge.driver().disposeSurface(surfaceHandle);
            surfaceHandle = 0L;
        }
        frameOpen = false;
    }

    // --- Patch Application & Rollback ---

    private void applySingle(RenderPatch patch) {
        if (patch instanceof RenderPatch.CreateNode create) {
            NodeRecord rec = new NodeRecord(create.id(), create.componentType());
            if (create.props() != null) {
                rec.props.putAll(create.props());
            }
            if (create.style() != null) {
                rec.style = create.style();
            }
            nodes.put(rec.id, rec);
            undoJournal.recordCreated(rec.id);
            if (rootNodeId == null) {
                rootNodeId = rec.id;
            }
        } else if (patch instanceof TypedRenderPatch.CreateTypedNode createTyped) {
            NodeRecord rec = new NodeRecord(createTyped.id(), createTyped.componentType());
            if (createTyped.props() != null) {
                rec.typedProps.putAll(createTyped.props());
                for (Map.Entry<String, TypedValue> e : createTyped.props().entrySet()) {
                    rec.props.put(e.getKey(), e.getValue() != null ? e.getValue().asString() : "");
                }
            }
            if (createTyped.style() != null) {
                rec.style = createTyped.style();
            }
            nodes.put(rec.id, rec);
            undoJournal.recordCreated(rec.id);
            if (rootNodeId == null) {
                rootNodeId = rec.id;
            }
        } else if (patch instanceof RenderPatch.UpdateProp prop) {
            NodeRecord rec = nodes.get(prop.id());
            if (rec != null) {
                boolean hadKey = rec.props.containsKey(prop.property());
                String prev = rec.props.get(prop.property());
                undoJournal.recordPropUndo(rec.id, rec, prop.property(), hadKey, prev);
                if (rec.typedProps.containsKey(prop.property())) {
                    undoJournal.recordTypedPropUndo(rec.id, rec, prop.property(), true, rec.typedProps.get(prop.property()));
                    rec.typedProps.remove(prop.property());
                }
                if (prop.value() == null) {
                    rec.props.remove(prop.property());
                } else {
                    rec.props.put(prop.property(), prop.value());
                }
            }
        } else if (patch instanceof TypedRenderPatch.UpdateTypedProp typedProp) {
            NodeRecord rec = nodes.get(typedProp.id());
            if (rec != null) {
                boolean hadTyped = rec.typedProps.containsKey(typedProp.property());
                TypedValue prevTyped = rec.typedProps.get(typedProp.property());
                undoJournal.recordTypedPropUndo(rec.id, rec, typedProp.property(), hadTyped, prevTyped);
                boolean hadStr = rec.props.containsKey(typedProp.property());
                String prevStr = rec.props.get(typedProp.property());
                undoJournal.recordPropUndo(rec.id, rec, typedProp.property(), hadStr, prevStr);
                if (typedProp.value() == null) {
                    rec.typedProps.remove(typedProp.property());
                    rec.props.remove(typedProp.property());
                } else {
                    rec.typedProps.put(typedProp.property(), typedProp.value());
                    rec.props.put(typedProp.property(), typedProp.value().asString());
                }
            }
        } else if (patch instanceof RenderPatch.UpdateStyle stylePatch) {
            NodeRecord rec = nodes.get(stylePatch.id());
            if (rec != null) {
                undoJournal.recordStyleUndo(rec.id, rec, rec.style);
                rec.style = stylePatch.style() != null ? stylePatch.style() : ComputedStyle.empty();
            }
        } else if (patch instanceof RenderPatch.UpdateBounds boundsPatch) {
            NodeRecord rec = nodes.get(boundsPatch.id());
            if (rec != null) {
                undoJournal.recordBoundsUndo(rec.id, rec, rec.bounds);
                rec.bounds = boundsPatch.bounds() != null ? boundsPatch.bounds() : LayoutBounds.ZERO;
            }
        } else if (patch instanceof RenderPatch.UpdateVisualStates vsPatch) {
            NodeRecord rec = nodes.get(vsPatch.id());
            if (rec != null) {
                undoJournal.recordVisualStatesUndo(rec.id, rec, rec.visualStates);
                rec.visualStates = vsPatch.states() != null ? Set.copyOf(vsPatch.states()) : Set.of();
            }
        } else if (patch instanceof RenderPatch.InsertChild insert) {
            NodeRecord parent = nodes.get(insert.parentId());
            NodeRecord child = nodes.get(insert.childId());
            if (parent == null || child == null) {
                throw new IllegalStateException("InsertChild target missing: parent=" + insert.parentId() + ", child=" + insert.childId());
            }
            if (isAncestor(child.id, parent.id)) {
                throw new IllegalStateException("InsertChild would introduce cycle between " + parent.id + " and " + child.id);
            }
            undoJournal.recordStructureUndo(parent.id, parent, parent.parentId, parent.childIds);
            undoJournal.recordParentPointerUndo(child.id, child, child.parentId);
            if (child.parentId != null && !child.parentId.equals(parent.id)) {
                NodeRecord oldParent = nodes.get(child.parentId);
                if (oldParent != null) {
                    undoJournal.recordStructureUndo(oldParent.id, oldParent, oldParent.parentId, oldParent.childIds);
                    oldParent.childIds.remove(child.id);
                }
            }
            parent.childIds.remove(child.id);
            int clamped = Math.max(0, Math.min(insert.index(), parent.childIds.size()));
            parent.childIds.add(clamped, child.id);
            child.parentId = parent.id;
        } else if (patch instanceof RenderPatch.MoveChild move) {
            NodeRecord parent = nodes.get(move.parentId());
            if (parent != null) {
                undoJournal.recordStructureUndo(parent.id, parent, parent.parentId, parent.childIds);
                if (parent.childIds.remove(move.childId())) {
                    int clamped = Math.max(0, Math.min(move.toIndex(), parent.childIds.size()));
                    parent.childIds.add(clamped, move.childId());
                }
            }
        } else if (patch instanceof RenderPatch.RemoveNode remove) {
            removeSubtree(remove.id());
        }
    }

    private void removeSubtree(KairoId id) {
        NodeRecord rec = nodes.get(id);
        if (rec == null) {
            return;
        }
        if (rec.parentId != null) {
            NodeRecord parent = nodes.get(rec.parentId);
            if (parent != null) {
                undoJournal.recordStructureUndo(parent.id, parent, parent.parentId, parent.childIds);
                parent.childIds.remove(id);
            }
        }
        List<KairoId> childrenCopy = new ArrayList<>(rec.childIds);
        for (KairoId childId : childrenCopy) {
            removeSubtree(childId);
        }
        undoJournal.recordFullRemoveUndo(
                rec.id,
                rec,
                rec.parentId,
                rec.childIds,
                rec.props,
                rec.typedProps,
                rec.style,
                rec.bounds,
                rec.visualStates
        );
        nodes.remove(id);
        if (id.equals(focusedNodeId)) {
            blurFocusedNode();
        }
        if (id.equals(hoveredNodeId)) {
            hoveredNodeId = null;
        }
        if (id.equals(pressedNodeId)) {
            pressedNodeId = null;
        }
        if (id.equals(rootNodeId)) {
            rootNodeId = null;
        }
    }

    private void rollbackBatch() {
        for (IosBatchUndoJournal.NodeUndo<NodeRecord> entry : undoJournal.existingEntries()) {
            NodeRecord rec = entry.record;
            if (entry.wasRemoved) {
                nodes.put(entry.id, rec);
            }
            if (entry.hasParentUndo) {
                rec.parentId = entry.origParentId;
            }
            if (entry.hasChildIdsUndo && entry.origChildIds != null) {
                rec.childIds.clear();
                rec.childIds.addAll(entry.origChildIds);
            }
            if (entry.fullPropsSnapshot != null) {
                rec.props.clear();
                rec.props.putAll(entry.fullPropsSnapshot);
            } else if (entry.propUndo != null) {
                for (Map.Entry<String, String> delta : entry.propUndo.entrySet()) {
                    if (delta.getValue() == IosBatchUndoJournal.MISSING_PROP_SENTINEL) {
                        rec.props.remove(delta.getKey());
                    } else {
                        rec.props.put(delta.getKey(), delta.getValue());
                    }
                }
            }
            if (entry.fullTypedPropsSnapshot != null) {
                rec.typedProps.clear();
                rec.typedProps.putAll(entry.fullTypedPropsSnapshot);
            } else if (entry.typedPropUndo != null) {
                for (Map.Entry<String, TypedValue> delta : entry.typedPropUndo.entrySet()) {
                    if (delta.getValue() == IosBatchUndoJournal.MISSING_TYPED_PROP_SENTINEL) {
                        rec.typedProps.remove(delta.getKey());
                    } else {
                        rec.typedProps.put(delta.getKey(), delta.getValue());
                    }
                }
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
        }
        for (KairoId createdId : undoJournal.createdIds()) {
            nodes.remove(createdId);
        }
        rootNodeId = undoJournal.prevRootId();
        undoJournal.reset();
    }

    private boolean isAncestor(KairoId potentialAncestor, KairoId nodeId) {
        KairoId cursor = nodeId;
        while (cursor != null) {
            if (cursor.equals(potentialAncestor)) {
                return true;
            }
            NodeRecord rec = nodes.get(cursor);
            cursor = rec != null ? rec.parentId : null;
        }
        return false;
    }

    private KairoId hitTestRecursive(KairoId nodeId, double x, double y) {
        NodeRecord rec = nodes.get(nodeId);
        if (rec == null) {
            return null;
        }
        for (int i = rec.childIds.size() - 1; i >= 0; i--) {
            KairoId hit = hitTestRecursive(rec.childIds.get(i), x, y);
            if (hit != null) {
                return hit;
            }
        }
        if (rec.bounds != null && rec.bounds.contains(x, y)) {
            return rec.id;
        }
        return null;
    }

    private void focusNode(NodeRecord rec) {
        if (focusedNodeId != null && !focusedNodeId.equals(rec.id)) {
            eventSink.accept(new CommonEvents.FocusEvent(focusedNodeId, false));
        }
        focusedNodeId = rec.id;
        eventSink.accept(new CommonEvents.FocusEvent(rec.id, true));
        boolean secure = "password".equalsIgnoreCase(rec.stringProp("type"))
                || "true".equalsIgnoreCase(rec.stringProp("secure"));
        boolean multiline = rec.componentType != null
                && rec.componentType.toLowerCase(Locale.ROOT).contains("textarea");
        textInputAdapter.focus(
                surfaceHandle,
                rec.id,
                rec.bounds,
                rec.stringProp("value") != null ? rec.stringProp("value") : rec.stringProp("text"),
                rec.stringProp("keyboardType"),
                secure,
                multiline
        );
    }

    private void blurFocusedNode() {
        if (focusedNodeId != null) {
            KairoId prev = focusedNodeId;
            focusedNodeId = null;
            eventSink.accept(new CommonEvents.FocusEvent(prev, false));
        }
        textInputAdapter.blur(surfaceHandle);
    }

    private void syncFocusedInputIfActive() {
        if (focusedNodeId == null) {
            return;
        }
        NodeRecord rec = nodes.get(focusedNodeId);
        if (rec == null) {
            blurFocusedNode();
            return;
        }
        String text = rec.stringProp("value") != null ? rec.stringProp("value") : rec.stringProp("text");
        textInputAdapter.updateBoundsAndText(surfaceHandle, rec.id, rec.bounds, text);
    }

    private static boolean isInputNode(NodeRecord rec) {
        if (rec == null || rec.componentType == null) {
            return false;
        }
        String t = rec.componentType.toLowerCase(Locale.ROOT);
        return t.contains("input") || t.contains("textarea") || t.contains("textfield");
    }

    private static boolean isScrollableNode(NodeRecord rec) {
        if (rec == null || rec.componentType == null) {
            return false;
        }
        String t = rec.componentType.toLowerCase(Locale.ROOT);
        return t.contains("scroll") || t.contains("list");
    }

    private LayoutEngine.MeasuredSize measureLeafInternal(
            String componentType,
            ComputedStyle style,
            Map<String, String> props,
            double maxWidth) {
        String text = props != null ? props.getOrDefault("text", props.getOrDefault("label", "")) : "";
        float fontSize = (float) (style != null ? style.getPx("font-size", 15.0) : 15.0);
        String fontFamily = style != null ? style.getOrDefault("font-family", ".SFUI") : ".SFUI";
        int fontWeight = style != null ? (int) Math.round(style.getDouble("font-weight", 400)) : 400;
        float finiteMax = Double.isFinite(maxWidth) && maxWidth > 0 ? (float) maxWidth : 10_000f;

        double[] nativeSize = IosNativeBridge.driver().measureTextCoreText(text, fontFamily, fontSize, fontWeight, finiteMax);
        if (nativeSize != null && nativeSize.length >= 2) {
            return new LayoutEngine.MeasuredSize(nativeSize[0], nativeSize[1]);
        }

        // Proportional pure-JVM fallback matching CoreText SF Pro average advance metrics
        String type = componentType != null ? componentType.toLowerCase(Locale.ROOT) : "";
        if (type.contains("button")) {
            double w = Math.max(64.0, text.length() * fontSize * 0.56 + 28.0);
            double h = Math.max(40.0, fontSize * 1.4 + 16.0);
            return new LayoutEngine.MeasuredSize(Math.min(finiteMax, w), h);
        }
        if (type.contains("input") || type.contains("textfield")) {
            return new LayoutEngine.MeasuredSize(Math.min(finiteMax, 220.0), Math.max(40.0, fontSize * 1.4 + 16.0));
        }
        if (type.contains("textarea")) {
            return new LayoutEngine.MeasuredSize(Math.min(finiteMax, 240.0), 88.0);
        }
        if (text.isEmpty()) {
            return new LayoutEngine.MeasuredSize(0.0, fontSize * 1.25);
        }
        double estimatedW = text.length() * fontSize * 0.54;
        if (estimatedW <= finiteMax) {
            return new LayoutEngine.MeasuredSize(estimatedW, fontSize * 1.3);
        }
        int lines = Math.max(1, (int) Math.ceil(estimatedW / finiteMax));
        return new LayoutEngine.MeasuredSize(finiteMax, lines * fontSize * 1.3);
    }

    /**
     * Serializes the retained scene graph into a compact big-endian binary buffer consumed
     * by the C++ Metal/Skia engine without per-node JNI string allocations.
     */
    byte[] encodeSceneCommands() {
        ByteArrayOutputStream baos = new ByteArrayOutputStream(Math.max(128, nodes.size() * 64));
        try (DataOutputStream out = new DataOutputStream(baos)) {
            out.writeInt(SCENE_MAGIC);
            out.writeInt(SCENE_VERSION);
            out.writeInt(surfaceWidthPx);
            out.writeInt(surfaceHeightPx);
            out.writeFloat(scaleFactor);
            out.writeLong(rootNodeId != null ? rootNodeId.value() : -1L);
            out.writeInt(nodes.size());
            for (NodeRecord rec : nodes.values()) {
                out.writeLong(rec.id.value());
                writeUtf(out, rec.componentType);
                out.writeDouble(rec.bounds.x());
                out.writeDouble(rec.bounds.y());
                out.writeDouble(rec.bounds.width());
                out.writeDouble(rec.bounds.height());
                out.writeDouble(rec.scrollOffsetX);
                out.writeDouble(rec.scrollOffsetY);
                int bgArgb = IosColorParser.parseArgb(
                        rec.style != null ? rec.style.get("background-color") : null,
                        0x00000000
                );
                int fgArgb = IosColorParser.parseArgb(
                        rec.style != null ? rec.style.get("color") : null,
                        0xFF111827
                );
                float radius = (float) (rec.style != null ? rec.style.getPx("border-radius", 0.0) : 0.0);
                float fontSize = (float) (rec.style != null ? rec.style.getPx("font-size", 15.0) : 15.0);
                out.writeInt(bgArgb);
                out.writeInt(fgArgb);
                out.writeFloat(radius);
                out.writeFloat(fontSize);
                writeUtf(out, rec.stringProp("text"));
                out.writeInt(rec.childIds.size());
                for (KairoId childId : rec.childIds) {
                    out.writeLong(childId.value());
                }
            }
            out.flush();
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to encode Metal/Skia scene graph", ex);
        }
        return baos.toByteArray();
    }

    private static void writeUtf(DataOutputStream out, String value) throws IOException {
        byte[] bytes = value != null ? value.getBytes(StandardCharsets.UTF_8) : new byte[0];
        out.writeInt(bytes.length);
        if (bytes.length > 0) {
            out.write(bytes);
        }
    }
}
