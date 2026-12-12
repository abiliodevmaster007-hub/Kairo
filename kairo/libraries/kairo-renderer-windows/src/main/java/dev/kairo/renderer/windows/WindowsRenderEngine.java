package dev.kairo.renderer.windows;

import dev.kairo.core.KairoId;
import dev.kairo.events.CommonEvents;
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
 * Modular Windows Direct2D/DirectWrite rendering engine coordinating:
 * - Atomic RenderPatch batches with O(P) rollback via BatchUndoJournal
 * - DirectWrite text measurement with proportional headless fallback
 * - Pointer hover, press, focus, wheel scrolling, keyboard & clipboard editing
 * - Native C++17 Win32/DXGI/Direct2D scene-graph synchronization
 */
public final class WindowsRenderEngine {
    public interface WindowHostCallbacks {
        default void onResize(int widthDip, int heightDip, float dpiScale) {}
        default void onUiSignal() {}
        default void onCloseRequested() {}
    }

    static final class NodeRecord {
        final KairoId id;
        final String componentType;
        final Map<String, String> props = new LinkedHashMap<>();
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
    }

    private static final int VK_BACK = 0x08;
    private static final int VK_TAB = 0x09;
    private static final int VK_RETURN = 0x0D;
    private static final int VK_ESCAPE = 0x1B;
    private static final int VK_END = 0x23;
    private static final int VK_HOME = 0x24;
    private static final int VK_LEFT = 0x25;
    private static final int VK_RIGHT = 0x27;
    private static final int VK_DELETE = 0x2E;
    private static final int VK_A = 0x41;
    private static final int VK_C = 0x43;
    private static final int VK_V = 0x56;

    private final ResourceManager resourceManager;
    private final WindowsNativeEngine nativeEngine = new WindowsNativeEngine();
    private final Map<KairoId, NodeRecord> nodes = new LinkedHashMap<>();
    private final Map<Long, KairoId> idByValue = new LinkedHashMap<>();
    private final BatchUndoJournal<NodeRecord> undoJournal = new BatchUndoJournal<>();

    private KairoId rootNodeId;
    private Consumer<UIEvent> eventSink = ignored -> {};
    private WindowHostCallbacks hostCallbacks = new WindowHostCallbacks() {};

    private KairoId hoveredNodeId;
    private KairoId pressedNodeId;
    private KairoId focusedNodeId;
    private int selectionStart;
    private int selectionEnd;

    private long totalPatchesApplied;
    private int lastPatchBatchSize;
    private long lastFrameDurationMicros;
    private long totalLeafMeasureCalls;
    private long lastLeafMeasureMicros;
    private volatile int actualClientWidthDip;
    private volatile int actualClientHeightDip;

    private final LayoutEngine.LeafMeasurer cachedLeafMeasurer;

    public WindowsRenderEngine() {
        this(null);
    }

    public WindowsRenderEngine(ResourceManager resourceManager) {
        this.resourceManager = resourceManager;
        this.cachedLeafMeasurer = (node, constraints) -> {
            long startNs = System.nanoTime();
            try {
                return measureLeafInternal(node.componentType(), node.style(), node.props(), constraints.maxWidth());
            } finally {
                totalLeafMeasureCalls++;
                lastLeafMeasureMicros = Math.max(0L, (System.nanoTime() - startNs) / 1_000L);
            }
        };
    }

    public ResourceManager resourceManager() {
        return resourceManager;
    }

    public WindowsNativeEngine nativeEngine() {
        return nativeEngine;
    }

    public boolean isNativeAccelerated() {
        return nativeEngine.isActive();
    }

    public LayoutEngine.LeafMeasurer leafMeasurer() {
        return cachedLeafMeasurer;
    }

    public void setHostCallbacks(WindowHostCallbacks callbacks) {
        this.hostCallbacks = callbacks != null ? callbacks : new WindowHostCallbacks() {};
    }

    public boolean createWindow(String title, int widthDip, int heightDip, boolean headlessOffscreen) {
        return nativeEngine.createWindow(title, widthDip, heightDip, headlessOffscreen, new WindowsNativeEngine.NativeEventListener() {
            @Override
            public void onResize(int w, int h, float dpiScale) {
                actualClientWidthDip = w;
                actualClientHeightDip = h;
                hostCallbacks.onResize(w, h, dpiScale);
            }

            @Override
            public void onMouseMove(float dipX, float dipY) {
                dispatchPointerMove(dipX, dipY);
            }

            @Override
            public void onMouseDown(float dipX, float dipY, int button) {
                dispatchPointerDown(dipX, dipY, button);
            }

            @Override
            public void onMouseUp(float dipX, float dipY, int button) {
                dispatchPointerUp(dipX, dipY, button);
            }

            @Override
            public void onMouseWheel(float dipX, float dipY, float deltaY) {
                dispatchMouseWheel(dipX, dipY, deltaY);
            }

            @Override
            public void onKeyDown(int vkCode, boolean shift, boolean ctrl) {
                dispatchKeyDown(vkCode, shift, ctrl);
            }

            @Override
            public void onCharInput(char ch) {
                dispatchCharInput(ch);
            }

            @Override
            public void onUiSignal() {
                hostCallbacks.onUiSignal();
            }

            @Override
            public void onCloseRequested() {
                hostCallbacks.onCloseRequested();
            }
        });
    }

    public boolean pollEvents() {
        return nativeEngine.pollEvents();
    }

    public int runEventLoop() {
        return nativeEngine.runEventLoop();
    }

    public void postUiSignal() {
        nativeEngine.postUiSignal();
    }

    public void closeWindow() {
        nativeEngine.closeWindow();
    }

    public void setWindowTitle(String title) {
        nativeEngine.setWindowTitle(title);
    }

    public float dpiScale() {
        return nativeEngine.dpiScale();
    }

    public int actualClientWidthDip() {
        return actualClientWidthDip;
    }

    public int actualClientHeightDip() {
        return actualClientHeightDip;
    }

    public byte[] snapshotBgra(int widthPx, int heightPx) {
        return nativeEngine.snapshotBgra(widthPx, heightPx);
    }

    public WindowsRenderer.WindowsHandle mountRoot(
            KairoId rootId,
            String componentType,
            Consumer<UIEvent> sink) {
        unmountRoot();
        this.eventSink = sink != null ? sink : ignored -> {};
        NodeRecord rec = new NodeRecord(rootId, componentType);
        nodes.put(rootId, rec);
        idByValue.put(rootId.value(), rootId);
        this.rootNodeId = rootId;
        nativeEngine.setRoot(rootId.value());
        syncVisuals(rec);
        return new WindowsRenderer.WindowsHandle(rootId, componentType);
    }

    public void applyBatch(List<RenderPatch> patchBatch) {
        if (patchBatch == null || patchBatch.isEmpty()) {
            lastPatchBatchSize = 0;
            return;
        }
        WindowsPatchValidator.validate(patchBatch);

        undoJournal.beginBatch(this.rootNodeId);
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
                    handleRemoveNode(remove);
                }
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
            nodes.remove(createdId);
            idByValue.remove(createdId.value());
            nativeEngine.removeNode(createdId.value());
        }

        for (BatchUndoJournal.NodeUndo<NodeRecord> entry : undoJournal.existingEntries()) {
            NodeRecord rec = entry.record;
            nodes.put(rec.id, rec);
            idByValue.put(rec.id.value(), rec.id);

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
                    rec.props.clear();
                    rec.props.putAll(entry.fullPropsSnapshot);
                } else if (entry.propUndo != null) {
                    for (Map.Entry<String, String> propDelta : entry.propUndo.entrySet()) {
                        String key = propDelta.getKey();
                        String origVal = propDelta.getValue();
                        if (origVal == BatchUndoJournal.MISSING_PROP_SENTINEL) {
                            rec.props.remove(key);
                        } else {
                            rec.props.put(key, origVal);
                        }
                    }
                }
            }
        }

        this.rootNodeId = undoJournal.prevRootId();
        if (this.rootNodeId != null) {
            nativeEngine.setRoot(this.rootNodeId.value());
        }

        for (BatchUndoJournal.NodeUndo<NodeRecord> entry : undoJournal.existingEntries()) {
            NodeRecord rec = entry.record;
            if (entry.hasChildIdsUndo) {
                syncNativeChildren(rec);
            }
            if (entry.wasRemoved || entry.hasPropsUndo || entry.hasStyleUndo
                    || entry.hasVisualStatesUndo || entry.hasBoundsUndo) {
                syncVisuals(rec);
            }
            if (entry.hasBoundsUndo && !rec.childIds.isEmpty()) {
                for (int i = 0; i < rec.childIds.size(); i++) {
                    NodeRecord child = nodes.get(rec.childIds.get(i));
                    if (child != null) {
                        syncVisuals(child);
                    }
                }
            }
        }
    }

    public void flushFrame() {
        nativeEngine.renderFrame();
    }

    public void unmountRoot() {
        nodes.clear();
        idByValue.clear();
        rootNodeId = null;
        hoveredNodeId = null;
        pressedNodeId = null;
        focusedNodeId = null;
        selectionStart = 0;
        selectionEnd = 0;
        nativeEngine.clear();
    }

    public void destroy() {
        unmountRoot();
        nativeEngine.close();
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
        String backend = nativeEngine.isActive() ? "kairo-windows+d2d-v1" : "kairo-windows-headless-v1";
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

    public KairoId hoveredNodeId() {
        return hoveredNodeId;
    }

    public KairoId focusedNodeId() {
        return focusedNodeId;
    }

    public double scrollOffsetY(KairoId nodeId) {
        NodeRecord rec = nodes.get(nodeId);
        return rec != null ? rec.scrollOffsetY : 0.0;
    }

    public KairoId hitTestNode(double dipX, double dipY) {
        if (nativeEngine.isActive()) {
            long hitVal = nativeEngine.hitTest((float) dipX, (float) dipY);
            if (hitVal >= 0) {
                KairoId found = idByValue.get(hitVal);
                if (found != null) {
                    return found;
                }
            }
        }
        if (rootNodeId == null) {
            return null;
        }
        return hitTestRecursive(nodes.get(rootNodeId), dipX, dipY, 0.0, 0.0);
    }

    private KairoId hitTestRecursive(
            NodeRecord rec,
            double targetX,
            double targetY,
            double scrollAccX,
            double scrollAccY) {
        if (rec == null || "false".equalsIgnoreCase(rec.props.get("visible"))) {
            return null;
        }
        if (rec.bounds == null || rec.bounds.width() <= 0 || rec.bounds.height() <= 0) {
            return null;
        }
        double left = rec.bounds.x() - scrollAccX;
        double top = rec.bounds.y() - scrollAccY;
        double right = left + rec.bounds.width();
        double bottom = top + rec.bounds.height();
        boolean inside = targetX >= left && targetX <= right && targetY >= top && targetY <= bottom;
        if (!inside) {
            return null;
        }
        double childScrollX = scrollAccX + rec.scrollOffsetX;
        double childScrollY = scrollAccY + rec.scrollOffsetY;
        for (int i = rec.childIds.size() - 1; i >= 0; i--) {
            NodeRecord child = nodes.get(rec.childIds.get(i));
            KairoId hit = hitTestRecursive(child, targetX, targetY, childScrollX, childScrollY);
            if (hit != null) {
                return hit;
            }
        }
        return rec.id;
    }

    public void dispatchPointerMove(double dipX, double dipY) {
        KairoId nextHover = hitTestNode(dipX, dipY);
        if (Objects.equals(nextHover, hoveredNodeId)) {
            return;
        }
        if (hoveredNodeId != null) {
            emitEvent(new CommonEvents.HoverEvent(hoveredNodeId, false));
        }
        hoveredNodeId = nextHover;
        if (hoveredNodeId != null) {
            emitEvent(new CommonEvents.HoverEvent(hoveredNodeId, true));
        }
    }

    public void dispatchPointerDown(double dipX, double dipY, int button) {
        if (button != 0) {
            return;
        }
        KairoId target = hitTestNode(dipX, dipY);
        pressedNodeId = target;
        if (target != null) {
            emitEvent(new CommonEvents.PointerPressEvent(target, true));
        }
        updateFocus(resolveFocusableTarget(target));
    }

    public void dispatchPointerUp(double dipX, double dipY, int button) {
        if (button != 0) {
            return;
        }
        KairoId releasedOver = hitTestNode(dipX, dipY);
        KairoId previouslyPressed = pressedNodeId;
        pressedNodeId = null;
        if (previouslyPressed != null) {
            emitEvent(new CommonEvents.PointerPressEvent(previouslyPressed, false));
        }
        if (previouslyPressed != null && Objects.equals(previouslyPressed, releasedOver)) {
            NodeRecord targetRec = nodes.get(previouslyPressed);
            if (targetRec != null && !isDisabled(targetRec)) {
                if ("Checkbox".equals(targetRec.componentType) || "Switch".equals(targetRec.componentType)) {
                    boolean prevChecked = "true".equalsIgnoreCase(targetRec.props.get("checked"));
                    boolean nextChecked = !prevChecked;
                    emitEvent(new CommonEvents.ChangeEvent<>(previouslyPressed, prevChecked, nextChecked));
                }
                emitEvent(new CommonEvents.ClickEvent(previouslyPressed));
            }
        }
    }

    public void dispatchMouseWheel(double dipX, double dipY, double deltaY) {
        KairoId hit = hitTestNode(dipX, dipY);
        NodeRecord scrollContainer = findNearestScrollable(hit);
        if (scrollContainer == null) {
            return;
        }
        double contentBottom = scrollContainer.bounds.y();
        for (int i = 0; i < scrollContainer.childIds.size(); i++) {
            NodeRecord child = nodes.get(scrollContainer.childIds.get(i));
            if (child != null && child.bounds != null) {
                contentBottom = Math.max(contentBottom, child.bounds.y() + child.bounds.height());
            }
        }
        double scrollPadBottom = scrollContainer.style != null
                ? Math.max(0.0, scrollContainer.style.getBoxInsets("padding").bottom())
                : 0.0;
        double contentHeight = Math.max(0.0, contentBottom - scrollContainer.bounds.y() + scrollPadBottom);
        double maxScroll = Math.max(0.0, contentHeight - scrollContainer.bounds.height());
        double nextY = Math.max(0.0, Math.min(maxScroll, scrollContainer.scrollOffsetY - deltaY));
        if (Double.compare(nextY, scrollContainer.scrollOffsetY) != 0) {
            scrollContainer.scrollOffsetY = nextY;
            nativeEngine.setScrollOffset(scrollContainer.id.value(),
                    (float) scrollContainer.scrollOffsetX, (float) nextY);
            emitEvent(new CommonEvents.ScrollEvent(scrollContainer.id, scrollContainer.scrollOffsetX, nextY));
        }
    }

    public void dispatchKeyDown(int vkCode, boolean shiftPressed, boolean ctrlPressed) {
        KairoId target = focusedNodeId;
        if (target == null) {
            return;
        }
        NodeRecord rec = nodes.get(target);
        if (rec == null || isDisabled(rec)) {
            return;
        }
        String keyName = mapVirtualKeyName(vkCode);
        emitEvent(new CommonEvents.KeyEvent(target, keyName, shiftPressed, ctrlPressed));

        if (!isEditable(rec)) {
            if (vkCode == VK_RETURN || vkCode == 0x20) {
                emitEvent(new CommonEvents.ClickEvent(target));
            } else if (vkCode == VK_ESCAPE) {
                updateFocus(null);
            }
            return;
        }

        String value = currentValue(rec);
        int len = value.length();
        clampSelection(len);

        if (ctrlPressed && vkCode == VK_A) {
            selectionStart = 0;
            selectionEnd = len;
            syncNativeFocusCaret(rec, value);
            return;
        }
        if (ctrlPressed && vkCode == VK_C) {
            int s0 = Math.min(selectionStart, selectionEnd);
            int s1 = Math.max(selectionStart, selectionEnd);
            if (s1 > s0 && (WindowsSceneEncoder.encodeVisualFlags(rec.componentType, rec.visualStates, rec.props)
                    & WindowsSceneEncoder.FLAG_PASSWORD) == 0) {
                WindowsNativeEngine.setClipboardText(value.substring(s0, s1));
            }
            return;
        }
        if (ctrlPressed && vkCode == VK_V) {
            String clip = WindowsNativeEngine.getClipboardText();
            if (clip != null && !clip.isEmpty()) {
                replaceSelectionAndEmitInput(rec, value, clip);
            }
            return;
        }

        switch (vkCode) {
            case VK_LEFT -> {
                int nextPos = Math.max(0, Math.min(selectionStart, selectionEnd) - 1);
                if (selectionStart != selectionEnd && !shiftPressed) {
                    nextPos = Math.min(selectionStart, selectionEnd);
                }
                if (shiftPressed) {
                    selectionEnd = Math.max(0, selectionEnd - 1);
                } else {
                    selectionStart = nextPos;
                    selectionEnd = nextPos;
                }
                syncNativeFocusCaret(rec, value);
            }
            case VK_RIGHT -> {
                int nextPos = Math.min(len, Math.max(selectionStart, selectionEnd) + 1);
                if (selectionStart != selectionEnd && !shiftPressed) {
                    nextPos = Math.max(selectionStart, selectionEnd);
                }
                if (shiftPressed) {
                    selectionEnd = Math.min(len, selectionEnd + 1);
                } else {
                    selectionStart = nextPos;
                    selectionEnd = nextPos;
                }
                syncNativeFocusCaret(rec, value);
            }
            case VK_HOME -> {
                if (shiftPressed) {
                    selectionEnd = 0;
                } else {
                    selectionStart = 0;
                    selectionEnd = 0;
                }
                syncNativeFocusCaret(rec, value);
            }
            case VK_END -> {
                if (shiftPressed) {
                    selectionEnd = len;
                } else {
                    selectionStart = len;
                    selectionEnd = len;
                }
                syncNativeFocusCaret(rec, value);
            }
            case VK_BACK -> {
                int s0 = Math.min(selectionStart, selectionEnd);
                int s1 = Math.max(selectionStart, selectionEnd);
                if (s1 > s0) {
                    replaceRangeAndEmitInput(rec, value, s0, s1, "");
                } else if (s0 > 0) {
                    replaceRangeAndEmitInput(rec, value, s0 - 1, s0, "");
                }
            }
            case VK_DELETE -> {
                int s0 = Math.min(selectionStart, selectionEnd);
                int s1 = Math.max(selectionStart, selectionEnd);
                if (s1 > s0) {
                    replaceRangeAndEmitInput(rec, value, s0, s1, "");
                } else if (s0 < len) {
                    replaceRangeAndEmitInput(rec, value, s0, s0 + 1, "");
                }
            }
            case VK_RETURN -> {
                if ("TextArea".equals(rec.componentType)) {
                    replaceSelectionAndEmitInput(rec, value, "\n");
                } else {
                    emitEvent(new CommonEvents.SubmitEvent(target));
                }
            }
            case VK_ESCAPE -> updateFocus(null);
            case VK_TAB -> focusNextEditable(!shiftPressed);
            default -> {
                // Other keys emit KeyEvent only
            }
        }
    }

    public void dispatchCharInput(char ch) {
        if (focusedNodeId == null) {
            return;
        }
        NodeRecord rec = nodes.get(focusedNodeId);
        if (rec == null || isDisabled(rec) || !isEditable(rec)) {
            return;
        }
        if (ch < 0x20 || ch == 0x7F) {
            return;
        }
        replaceSelectionAndEmitInput(rec, currentValue(rec), String.valueOf(ch));
    }

    private void replaceSelectionAndEmitInput(NodeRecord rec, String current, String inserted) {
        int s0 = Math.min(selectionStart, selectionEnd);
        int s1 = Math.max(selectionStart, selectionEnd);
        replaceRangeAndEmitInput(rec, current, s0, s1, inserted);
    }

    private void replaceRangeAndEmitInput(
            NodeRecord rec,
            String current,
            int start,
            int end,
            String inserted) {
        int safeStart = Math.max(0, Math.min(start, current.length()));
        int safeEnd = Math.max(safeStart, Math.min(end, current.length()));
        String nextValue = current.substring(0, safeStart) + inserted + current.substring(safeEnd);
        int nextCaret = safeStart + inserted.length();
        selectionStart = nextCaret;
        selectionEnd = nextCaret;
        rec.props.put("value", nextValue);
        syncVisuals(rec);
        syncNativeFocusCaret(rec, nextValue);
        emitEvent(new CommonEvents.InputEvent(rec.id, nextValue, selectionStart, selectionEnd));
    }

    private void updateFocus(KairoId nextFocused) {
        if (Objects.equals(focusedNodeId, nextFocused)) {
            return;
        }
        if (focusedNodeId != null) {
            emitEvent(new CommonEvents.FocusEvent(focusedNodeId, false));
        }
        focusedNodeId = nextFocused;
        if (focusedNodeId != null) {
            NodeRecord rec = nodes.get(focusedNodeId);
            int len = rec != null ? currentValue(rec).length() : 0;
            selectionStart = len;
            selectionEnd = len;
            syncNativeFocusCaret(rec, rec != null ? currentValue(rec) : "");
            emitEvent(new CommonEvents.FocusEvent(focusedNodeId, true));
        } else {
            nativeEngine.setFocusedNode(-1L, 0.0f, 0.0f, 16.0f);
        }
    }

    private void focusNextEditable(boolean forward) {
        List<KairoId> focusables = new ArrayList<>();
        for (NodeRecord rec : nodes.values()) {
            if ((isEditable(rec) || "Button".equals(rec.componentType)) && !isDisabled(rec)) {
                focusables.add(rec.id);
            }
        }
        if (focusables.isEmpty()) {
            return;
        }
        int idx = focusedNodeId != null ? focusables.indexOf(focusedNodeId) : -1;
        int nextIdx;
        if (idx < 0) {
            nextIdx = 0;
        } else if (forward) {
            nextIdx = (idx + 1) % focusables.size();
        } else {
            nextIdx = (idx - 1 + focusables.size()) % focusables.size();
        }
        updateFocus(focusables.get(nextIdx));
    }

    private KairoId resolveFocusableTarget(KairoId hit) {
        KairoId cursor = hit;
        while (cursor != null) {
            NodeRecord rec = nodes.get(cursor);
            if (rec == null) {
                return null;
            }
            if ((isEditable(rec) || "Button".equals(rec.componentType)
                    || "Checkbox".equals(rec.componentType)
                    || "Switch".equals(rec.componentType)) && !isDisabled(rec)) {
                return rec.id;
            }
            cursor = rec.parentId;
        }
        return null;
    }

    private NodeRecord findNearestScrollable(KairoId startId) {
        KairoId cursor = startId;
        while (cursor != null) {
            NodeRecord rec = nodes.get(cursor);
            if (rec == null) {
                return null;
            }
            if ("Scroll".equals(rec.componentType) || "List".equals(rec.componentType)) {
                return rec;
            }
            cursor = rec.parentId;
        }
        return null;
    }

    private void syncNativeFocusCaret(NodeRecord rec, String value) {
        if (rec == null || !nativeEngine.isActive()) {
            return;
        }
        ComputedStyle.EdgeInsets pad = WindowsSceneEncoder.resolvePadding(rec.componentType, rec.style);
        double borderWidth = rec.style != null ? Math.max(0.0, rec.style.getPx("border-width", 0.0)) : 0.0;
        double padLeft = pad.left() + borderWidth;
        float fontSize = rec.style != null ? (float) rec.style.getPx("font-size", 14.0) : 14.0f;
        int caretIdx = Math.max(0, Math.min(selectionEnd, value.length()));
        float caretX = (float) (rec.bounds.x() + padLeft + caretIdx * fontSize * 0.48);
        float caretY = (float) (rec.bounds.y() + Math.max(4.0, (rec.bounds.height() - fontSize * 1.25) / 2.0));
        nativeEngine.setFocusedNode(rec.id.value(), caretX, caretY, fontSize * 1.25f);
    }

    private static boolean isEditable(NodeRecord rec) {
        return rec != null && ("Input".equals(rec.componentType) || "TextArea".equals(rec.componentType));
    }

    private static boolean isDisabled(NodeRecord rec) {
        return rec != null && (rec.visualStates.contains(VisualState.DISABLED)
                || "true".equalsIgnoreCase(rec.props.get("disabled")));
    }

    private static String currentValue(NodeRecord rec) {
        if (rec == null) {
            return "";
        }
        String v = rec.props.get("value");
        return v != null ? v : "";
    }

    private void clampSelection(int length) {
        selectionStart = Math.max(0, Math.min(selectionStart, length));
        selectionEnd = Math.max(0, Math.min(selectionEnd, length));
    }

    private void emitEvent(UIEvent event) {
        if (eventSink != null && event != null) {
            eventSink.accept(event);
        }
    }

    private static String mapVirtualKeyName(int vkCode) {
        return switch (vkCode) {
            case VK_RETURN -> "Enter";
            case VK_ESCAPE -> "Escape";
            case VK_TAB -> "Tab";
            case VK_BACK -> "Backspace";
            case VK_DELETE -> "Delete";
            case VK_LEFT -> "ArrowLeft";
            case 0x26 -> "ArrowUp";
            case VK_RIGHT -> "ArrowRight";
            case 0x28 -> "ArrowDown";
            case VK_HOME -> "Home";
            case VK_END -> "End";
            case 0x20 -> "Space";
            default -> "VK_" + vkCode;
        };
    }

    private LayoutEngine.MeasuredSize measureLeafInternal(
            String componentType,
            ComputedStyle style,
            Map<String, String> props,
            double maxWidth) {
        ComputedStyle safeStyle = style != null ? style : ComputedStyle.empty();
        if ("Divider".equals(componentType) || "DrawerDivider".equals(componentType)) {
            double thickness = safeStyle.getPx("height", safeStyle.getPx("border-width", 1.0));
            return new LayoutEngine.MeasuredSize(0.0, Math.max(1.0, thickness));
        }
        if ("Progress".equals(componentType)) {
            double h = safeStyle.getPx("height", 6.0);
            return new LayoutEngine.MeasuredSize(120.0, Math.max(2.0, h));
        }
        if ("Spacer".equals(componentType)) {
            return new LayoutEngine.MeasuredSize(0.0, 0.0);
        }
        if ("Spinner".equals(componentType)) {
            return new LayoutEngine.MeasuredSize(24.0, 24.0);
        }
        if ("Image".equals(componentType) || "TopBarLogo".equals(componentType)) {
            double imgW = safeStyle.getPx("width", 32.0);
            double imgH = safeStyle.getPx("height", 32.0);
            return new LayoutEngine.MeasuredSize(Math.max(1.0, imgW), Math.max(1.0, imgH));
        }

        WindowsSceneEncoder.EncodedVisualNode encoded = WindowsSceneEncoder.encode(
                componentType,
                safeStyle,
                LayoutBounds.ZERO,
                Set.of(),
                props
        );

        double padH = Math.max(0.0, encoded.padLeftPx()) + Math.max(0.0, encoded.padRightPx());
        double padV = Math.max(0.0, encoded.padTopPx()) + Math.max(0.0, encoded.padBottomPx());
        double borderTotal = Math.max(0.0, encoded.borderWidthPx()) * 2.0;
        double selectArrowExtra = "Select".equals(componentType)
                ? Math.max(0.0, 24.0 - encoded.padRightPx())
                : 0.0;
        boolean isSwitch = "Switch".equals(componentType);
        boolean isCheckbox = "Checkbox".equals(componentType);
        boolean isSingleLineInput = "Input".equals(componentType) || "Select".equals(componentType);
        double controlPrefixW = isCheckbox ? 26.0 : (isSwitch ? 50.0 : 0.0);

        String text = encoded.textContent();
        if (text == null || text.isEmpty()) {
            if ("Input".equals(componentType) || "TextArea".equals(componentType) || "Select".equals(componentType)) {
                text = " ";
            } else if (isSwitch) {
                return new LayoutEngine.MeasuredSize(
                        Math.ceil(40.0 + padH + borderTotal),
                        Math.ceil(Math.max(24.0, 22.0 + padV + borderTotal))
                );
            } else if (isCheckbox) {
                return new LayoutEngine.MeasuredSize(
                        Math.ceil(18.0 + padH + borderTotal),
                        Math.ceil(Math.max(24.0, 18.0 + padV + borderTotal))
                );
            } else {
                text = "";
            }
        }

        double chromeW = padH + borderTotal + controlPrefixW + selectArrowExtra;
        double textMaxW = Double.isFinite(maxWidth) && maxWidth > 0.0
                ? Math.max(1.0, maxWidth - chromeW)
                : 1_000_000.0;
        double measureConstraintW = isSingleLineInput ? 1_000_000.0 : textMaxW;

        double measuredTextW;
        double measuredTextH;
        float[] nativeMeasured = nativeEngine.isActive()
                ? nativeEngine.measureText(text, encoded.fontFamily(), encoded.fontSizePx(),
                        encoded.bold(), (float) measureConstraintW)
                : null;
        if (nativeMeasured != null && nativeMeasured.length >= 2) {
            measuredTextW = nativeMeasured[0];
            measuredTextH = nativeMeasured[1];
        } else {
            double avgCharW = encoded.fontSizePx() * (encoded.bold() ? 0.58 : 0.54);
            double singleLineW = text.length() * avgCharW;
            double lineH = Math.ceil(encoded.fontSizePx() * 1.35);
            if (!isSingleLineInput && Double.isFinite(maxWidth) && singleLineW > textMaxW && textMaxW > 1.0) {
                int lines = Math.max(1, (int) Math.ceil(singleLineW / textMaxW));
                measuredTextW = textMaxW;
                measuredTextH = lines * lineH;
            } else {
                measuredTextW = singleLineW;
                measuredTextH = lineH;
            }
        }

        if (isSingleLineInput && Double.isFinite(maxWidth) && maxWidth > 0.0) {
            measuredTextW = Math.min(measuredTextW, textMaxW);
        }

        double totalW = Math.ceil(measuredTextW + chromeW);
        if (Double.isFinite(maxWidth) && maxWidth > 0.0) {
            totalW = Math.min(totalW, maxWidth);
        }
        double totalH = Math.ceil(measuredTextH + padV + borderTotal);
        if (isCheckbox || isSwitch) {
            totalH = Math.max(totalH, Math.ceil(Math.max(24.0, 22.0 + padV + borderTotal)));
        } else if ("TextArea".equals(componentType)) {
            totalH = Math.max(totalH, 76.0);
        }
        return new LayoutEngine.MeasuredSize(totalW, totalH);
    }

    private void handleCreateNode(RenderPatch.CreateNode create) {
        NodeRecord rec = nodes.get(create.id());
        if (rec == null) {
            rec = new NodeRecord(create.id(), create.componentType());
            nodes.put(create.id(), rec);
            idByValue.put(create.id().value(), create.id());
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
        rec.props.putAll(create.props());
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
        syncVisuals(rec);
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
        syncVisuals(rec);
        if (!rec.childIds.isEmpty() && BatchUndoJournal.shouldPropagateBoundsToChildren(prevBounds, nextBounds)) {
            for (int i = 0; i < rec.childIds.size(); i++) {
                NodeRecord child = nodes.get(rec.childIds.get(i));
                if (child != null) {
                    syncVisuals(child);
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
        parent.childIds.remove(child.id);
        int listIdx = Math.max(0, Math.min(insert.index(), parent.childIds.size()));
        parent.childIds.add(listIdx, child.id);
        syncVisuals(child);
        syncNativeChildren(parent);
    }

    private void handleMoveChild(RenderPatch.MoveChild move) {
        NodeRecord parent = nodes.get(move.parentId());
        NodeRecord child = nodes.get(move.childId());
        if (parent == null || child == null) return;

        undoJournal.recordStructureUndo(parent.id, parent, parent.parentId, parent.childIds);
        undoJournal.recordParentPointerUndo(child.id, child, child.parentId);

        child.parentId = parent.id;
        parent.childIds.remove(child.id);
        int listIdx = Math.max(0, Math.min(move.toIndex(), parent.childIds.size()));
        parent.childIds.add(listIdx, child.id);
        syncVisuals(child);
        syncNativeChildren(parent);
    }

    private void handleRemoveNode(RenderPatch.RemoveNode remove) {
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
        }
        removeSubtreeRecords(targetId);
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

    private void removeSubtreeRecords(KairoId id) {
        NodeRecord rec = nodes.remove(id);
        idByValue.remove(id.value());
        if (Objects.equals(hoveredNodeId, id)) hoveredNodeId = null;
        if (Objects.equals(pressedNodeId, id)) pressedNodeId = null;
        if (Objects.equals(focusedNodeId, id)) focusedNodeId = null;
        if (rec != null) {
            rec.parentId = null;
            for (int i = 0; i < rec.childIds.size(); i++) {
                removeSubtreeRecords(rec.childIds.get(i));
            }
            rec.childIds.clear();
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

    private void syncVisuals(NodeRecord rec) {
        if (rec == null) return;
        WindowsSceneEncoder.EncodedVisualNode encoded = WindowsSceneEncoder.encode(
                rec.componentType,
                rec.style,
                resolveRelativeBounds(rec),
                rec.visualStates,
                rec.props
        );
        nativeEngine.upsertNode(rec.id.value(), encoded);
    }

    private void syncNativeChildren(NodeRecord parent) {
        if (!nativeEngine.isActive() || parent == null) return;
        long[] ids = new long[parent.childIds.size()];
        for (int i = 0; i < parent.childIds.size(); i++) {
            ids[i] = parent.childIds.get(i).value();
        }
        nativeEngine.setChildren(parent.id.value(), ids);
    }
}
