package dev.kairo.runtime;

import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.api.SlotProjection;
import dev.kairo.core.KairoId;
import dev.kairo.core.StableKey;
import dev.kairo.css.CssStylesheet;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.EventDispatcher;
import dev.kairo.events.UIEvent;
import dev.kairo.ir.BindingSpec;
import dev.kairo.ir.NodeIR;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.lifecycle.Disposable;
import dev.kairo.lifecycle.LifecycleScope;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.Renderer;
import dev.kairo.state.ReactiveSource;
import dev.kairo.state.State;
import dev.kairo.state.TwoWayLoopGuard;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.StyleEngine;
import dev.kairo.style.StyleResolutionResult;
import dev.kairo.style.ThemeRegistry;
import dev.kairo.style.ViewportCapabilities;
import dev.kairo.style.VisualState;

import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Orchestrates XML IR -> Reactive State/Derived/ObservableList -> Conditional & Keyed Subtrees ->
 * Style Cascade -> Kairo Layout -> Incremental RenderPatches -> EventDispatcher.
 */
public final class KairoRuntime {
    public enum RuntimeState {
        UNMOUNTED,
        MOUNTING,
        MOUNTED,
        RECONCILING,
        UNMOUNTING,
        DISPOSED
    }

    public interface ScreenModel {
        Map<String, Supplier<Object>> exposedBindings();
        Map<String, State<String>> twoWayStringStates();
        Map<String, Runnable> actions();
    }

    private record FrameBuildResult(
            VirtualNode tree,
            Map<KairoId, VirtualNode> nodeIndex,
            Map<KairoId, KairoId> parentByNode,
            Map<KairoId, StyleResolutionResult> styleTraces,
            LayoutEngine.LayoutResult layoutResult,
            long treeBuildNanos,
            long styleNanos,
            long layoutNanos,
            int nodesRebuilt,
            int layoutNodesProcessed
    ) {}

    private static final int DEFAULT_IDENTITY_GRACE_FRAMES = 8;
    private static final int MAX_RECOMPUTE_PASSES = 32;

    private final ComponentRegistry registry;
    private final Renderer renderer;
    private final StyleEngine styleEngine = new StyleEngine();
    private final ThemeRegistry themeRegistry = new ThemeRegistry();
    private final LayoutEngine layoutEngine = new LayoutEngine();
    private final ExpressionEvaluator evaluator = new ExpressionEvaluator();
    private final Reconciler reconciler = new Reconciler();
    private final LifecycleScope lifecycleScope = new LifecycleScope();
    private final TwoWayLoopGuard twoWayGuard = new TwoWayLoopGuard();
    private final EventDispatcher eventDispatcher = new EventDispatcher();

    private static final class IdentityEntry {
        final KairoId id;
        long lastSeenGeneration;
        int inactiveFrames;

        IdentityEntry(KairoId id, long lastSeenGeneration) {
            this.id = id;
            this.lastSeenGeneration = lastSeenGeneration;
        }
    }

    private final Map<String, IdentityEntry> stableNodeIds = new LinkedHashMap<>();
    private final Map<KairoId, LifecycleScope> nodeScopes = new LinkedHashMap<>();
    private final Map<KairoId, VirtualNode> nodeIndex = new LinkedHashMap<>();
    private final Map<KairoId, KairoId> parentByNode = new LinkedHashMap<>();
    private final Map<KairoId, StyleResolutionResult> styleTraces = new LinkedHashMap<>();
    private final Set<KairoId> pressedNodeIds = new HashSet<>();
    private KairoId focusedNodeId;
    private KairoId hoveredNodeId;

    private RuntimeState runtimeState = RuntimeState.UNMOUNTED;
    private boolean strictConsistencyChecks;
    private NodeIR rootIR;
    private CssStylesheet stylesheet;
    private ScreenModel model;
    private LayoutConstraints viewport = LayoutConstraints.fixed(390, 844);
    private ViewportCapabilities viewportCapabilities = ViewportCapabilities.DEFAULT;
    private VirtualNode currentTree;
    private KairoId mountedRootId;
    private LayoutEngine.LayoutResult lastLayoutResult;
    private RuntimeMetrics lastMetrics = RuntimeMetrics.ZERO;
    private final List<List<RenderPatch>> patchHistory = new ArrayList<>();
    private final List<RuntimeMetrics> metricsHistory = new ArrayList<>();
    private long renderGeneration = 0L;
    private int identityGraceFrames = DEFAULT_IDENTITY_GRACE_FRAMES;
    private boolean recomputeQueued;

    public KairoRuntime(ComponentRegistry registry, Renderer renderer) {
        this.registry = registry;
        this.renderer = renderer;
    }

    public RuntimeState state() {
        return runtimeState;
    }

    public void setStrictConsistencyChecks(boolean enabled) {
        this.strictConsistencyChecks = enabled;
    }

    public boolean strictConsistencyChecks() {
        return strictConsistencyChecks;
    }

    public LifecycleScope lifecycleScope() {
        return lifecycleScope;
    }

    public void setIdentityGraceFrames(int graceFrames) {
        this.identityGraceFrames = Math.max(0, graceFrames);
    }

    public int identityGraceFrames() {
        return identityGraceFrames;
    }

    public int retainedIdentityCount() {
        return stableNodeIds.size();
    }

    public int listenerCount(KairoId nodeId) {
        return eventDispatcher.listenerCount(nodeId);
    }

    public int ownedNodeScopeCount() {
        return nodeScopes.size();
    }

    public int retainedListenerDisposableCount() {
        int total = 0;
        for (LifecycleScope scope : nodeScopes.values()) {
            total += scope.activeMountDisposableCount();
        }
        return total;
    }

    public void mount(NodeIR rootIR, CssStylesheet stylesheet, ScreenModel model, LayoutConstraints viewport) {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            throw new IllegalStateException("Cannot mount a destroyed KairoRuntime");
        }
        if (runtimeState != RuntimeState.UNMOUNTED || lifecycleScope.isMounted() || currentTree != null || mountedRootId != null) {
            unmount();
        }
        runtimeState = RuntimeState.MOUNTING;
        this.rootIR = rootIR;
        this.stylesheet = stylesheet;
        this.model = model;
        this.viewport = viewport;

        try {
            lifecycleScope.onMount();
            subscribeModelDependencies();

            long frameStart = System.nanoTime();
            FrameBuildResult frame = buildAndLayoutFrame();
            Set<KairoId> previousActiveIds = commitStagedFrame(frame);
            evictExpiredIdentitiesAndCleanState(previousActiveIds);

            List<RenderPatch> patches = List.of();
            long reconcileNanos = 0L;
            long patchNanos = 0L;
            if (frame.tree() != null) {
                long recStart = System.nanoTime();
                patches = reconciler.diff(null, frame.tree());
                reconcileNanos = System.nanoTime() - recStart;
                long applyStart = System.nanoTime();
                mountNewRoot(frame.tree(), patches);
                patchNanos = System.nanoTime() - applyStart;
            } else {
                mountedRootId = null;
            }
            long totalNanos = System.nanoTime() - frameStart;
            recordMetrics(frame, reconcileNanos, patchNanos, totalNanos, patches);
            this.currentTree = frame.tree();
            runtimeState = RuntimeState.MOUNTED;
            if (strictConsistencyChecks) {
                verifyRendererConsistency();
            }
        } catch (RuntimeException ex) {
            try {
                unmount();
            } catch (RuntimeException cleanupEx) {
                ex.addSuppressed(cleanupEx);
            }
            throw ex;
        }
    }

    public void batch(Runnable mutations) {
        State.transaction(mutations);
    }

    public void setTheme(String themeName) {
        if (runtimeState == RuntimeState.DISPOSED) {
            throw new IllegalStateException("Cannot set theme on a destroyed KairoRuntime");
        }
        themeRegistry.setActiveTheme(themeName);
        if (runtimeState == RuntimeState.MOUNTED || runtimeState == RuntimeState.RECONCILING) {
            recompute();
        }
    }

    public String activeTheme() {
        return themeRegistry.activeTheme();
    }

    public void updateTheme(Map<String, String> tokens) {
        if (runtimeState == RuntimeState.DISPOSED) {
            throw new IllegalStateException("Cannot update theme on a destroyed KairoRuntime");
        }
        themeRegistry.putTokens(tokens);
        if (runtimeState == RuntimeState.MOUNTED || runtimeState == RuntimeState.RECONCILING) {
            recompute();
        }
    }

    public void setViewportCapabilities(ViewportCapabilities capabilities) {
        if (runtimeState == RuntimeState.DISPOSED) {
            throw new IllegalStateException("Cannot update viewport capabilities on a destroyed KairoRuntime");
        }
        this.viewportCapabilities = capabilities != null ? capabilities : ViewportCapabilities.DEFAULT;
        if (runtimeState == RuntimeState.MOUNTED || runtimeState == RuntimeState.RECONCILING) {
            recompute();
        }
    }

    public StyleResolutionResult styleTrace(KairoId id) {
        return styleTraces.get(id);
    }

    public <E extends UIEvent> Disposable addEventListener(KairoId nodeId, Class<E> type, Consumer<E> handler) {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            return () -> {};
        }
        return registerNodeDisposable(nodeId, eventDispatcher.addListener(nodeId, type, handler));
    }

    public <E extends UIEvent> Disposable addCaptureEventListener(KairoId nodeId, Class<E> type, Consumer<E> handler) {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            return () -> {};
        }
        return registerNodeDisposable(nodeId, eventDispatcher.addCaptureListener(nodeId, type, handler));
    }

    public void recompute() {
        if (rootIR == null
                || runtimeState == RuntimeState.UNMOUNTED
                || runtimeState == RuntimeState.MOUNTING
                || runtimeState == RuntimeState.UNMOUNTING
                || runtimeState == RuntimeState.DISPOSED
                || !lifecycleScope.isMounted()) {
            return;
        }
        if (runtimeState == RuntimeState.RECONCILING) {
            recomputeQueued = true;
            return;
        }
        runtimeState = RuntimeState.RECONCILING;
        int passes = 0;
        try {
            do {
                if (++passes > MAX_RECOMPUTE_PASSES) {
                    throw new IllegalStateException(
                            "Exceeded maximum reentrant recompute passes (" + MAX_RECOMPUTE_PASSES + ")"
                    );
                }
                recomputeQueued = false;
                long frameStart = System.nanoTime();
                VirtualNode prev = this.currentTree;
                FrameBuildResult frame = buildAndLayoutFrame();
                VirtualNode next = frame.tree();

                Map<KairoId, VirtualNode> prevNodeIndex = new LinkedHashMap<>(nodeIndex);
                Map<KairoId, KairoId> prevParentByNode = new LinkedHashMap<>(parentByNode);
                Map<KairoId, StyleResolutionResult> prevStyleTraces = new LinkedHashMap<>(styleTraces);
                LayoutEngine.LayoutResult prevLayoutResult = this.lastLayoutResult;

                Set<KairoId> previousActiveIds = commitStagedFrame(frame);

                List<RenderPatch> patches = List.of();
                long reconcileNanos = 0L;
                long patchNanos = 0L;

                try {
                    if (prev == null && next != null) {
                        long recStart = System.nanoTime();
                        patches = reconciler.diff(null, next);
                        reconcileNanos = System.nanoTime() - recStart;
                        long applyStart = System.nanoTime();
                        mountNewRoot(next, patches);
                        patchNanos = System.nanoTime() - applyStart;
                    } else if (prev != null && next == null) {
                        long applyStart = System.nanoTime();
                        unmountCurrentRoot(prev.id());
                        patchNanos = System.nanoTime() - applyStart;
                    } else if (prev != null && next != null
                            && (!Objects.equals(prev.id(), next.id()) || !prev.componentType().equals(next.componentType()))) {
                        long recStart = System.nanoTime();
                        patches = reconciler.diff(null, next);
                        reconcileNanos = System.nanoTime() - recStart;
                        long applyStart = System.nanoTime();
                        replaceRoot(prev, next, patches);
                        patchNanos = System.nanoTime() - applyStart;
                    } else if (prev != null && next != null) {
                        long recStart = System.nanoTime();
                        patches = reconciler.diff(prev, next);
                        reconcileNanos = System.nanoTime() - recStart;
                        if (!patches.isEmpty()) {
                            long applyStart = System.nanoTime();
                            applyPatches(patches);
                            patchNanos = System.nanoTime() - applyStart;
                        }
                    }
                } catch (RuntimeException applyEx) {
                    if (mountedRootId != null && prev != null && Objects.equals(prev.id(), mountedRootId)) {
                        restoreCommittedFrame(prevNodeIndex, prevParentByNode, prevStyleTraces, prevLayoutResult);
                    } else if (mountedRootId == null && currentTree == null) {
                        clearCommittedFrame();
                    }
                    throw applyEx;
                }

                evictExpiredIdentitiesAndCleanState(previousActiveIds);
                long totalNanos = System.nanoTime() - frameStart;
                recordMetrics(frame, reconcileNanos, patchNanos, totalNanos, patches);
                this.currentTree = next;
                if (strictConsistencyChecks) {
                    verifyRendererConsistency();
                }
            } while (recomputeQueued);
        } finally {
            recomputeQueued = false;
            if (runtimeState == RuntimeState.RECONCILING) {
                runtimeState = RuntimeState.MOUNTED;
            }
        }
    }

    public void unmount() {
        if (runtimeState == RuntimeState.UNMOUNTED
                || runtimeState == RuntimeState.UNMOUNTING
                || runtimeState == RuntimeState.DISPOSED) {
            return;
        }
        runtimeState = RuntimeState.UNMOUNTING;
        try {
            if (mountedRootId != null) {
                renderer.unmountRoot(mountedRootId);
                mountedRootId = null;
            } else if (currentTree != null) {
                renderer.unmountRoot(currentTree.id());
            }
            for (KairoId id : new ArrayList<>(nodeIndex.keySet())) {
                eventDispatcher.clearListeners(id);
            }
            for (KairoId id : new ArrayList<>(nodeScopes.keySet())) {
                eventDispatcher.clearListeners(id);
                disposeNodeScope(id);
            }
            nodeScopes.clear();
            nodeIndex.clear();
            parentByNode.clear();
            styleTraces.clear();
            pressedNodeIds.clear();
            focusedNodeId = null;
            hoveredNodeId = null;
            recomputeQueued = false;
            lifecycleScope.onUnmount();
            currentTree = null;
            lastLayoutResult = null;
            lastMetrics = RuntimeMetrics.ZERO;
        } finally {
            if (runtimeState == RuntimeState.UNMOUNTING) {
                runtimeState = RuntimeState.UNMOUNTED;
            }
        }
    }

    private void mountNewRoot(VirtualNode root, List<RenderPatch> patches) {
        renderer.mountRoot(root.id(), root.componentType(), this::dispatchEvent);
        mountedRootId = root.id();
        try {
            applyPatches(patches);
        } catch (RuntimeException ex) {
            try {
                renderer.unmountRoot(root.id());
            } catch (RuntimeException cleanupEx) {
                ex.addSuppressed(cleanupEx);
            }
            mountedRootId = null;
            this.currentTree = null;
            throw ex;
        }
    }

    private void unmountCurrentRoot(KairoId prevRootId) {
        clearNodeInteractionAndScope(prevRootId);
        if (mountedRootId != null) {
            renderer.unmountRoot(mountedRootId);
            mountedRootId = null;
        } else if (prevRootId != null) {
            renderer.unmountRoot(prevRootId);
        }
    }

    private void replaceRoot(VirtualNode prev, VirtualNode next, List<RenderPatch> patches) {
        clearNodeInteractionAndScope(prev.id());
        if (mountedRootId != null) {
            renderer.unmountRoot(mountedRootId);
            mountedRootId = null;
        }
        try {
            mountNewRoot(next, patches);
        } catch (RuntimeException ex) {
            this.currentTree = null;
            throw ex;
        }
    }

    private void clearNodeInteractionAndScope(KairoId nodeId) {
        if (nodeId == null) return;
        pressedNodeIds.remove(nodeId);
        if (Objects.equals(focusedNodeId, nodeId)) {
            focusedNodeId = null;
        }
        if (Objects.equals(hoveredNodeId, nodeId)) {
            hoveredNodeId = null;
        }
        disposeNodeScope(nodeId);
        eventDispatcher.clearListeners(nodeId);
    }

    private Disposable registerNodeDisposable(KairoId nodeId, Disposable raw) {
        if (raw == null) {
            return () -> {};
        }
        LifecycleScope nodeScope = nodeScopes.computeIfAbsent(nodeId, ignored -> lifecycleScope.createChildScope());
        AtomicBoolean disposed = new AtomicBoolean(false);
        final Disposable[] holder = new Disposable[1];
        Disposable managed = () -> {
            if (disposed.compareAndSet(false, true)) {
                try {
                    raw.dispose();
                } finally {
                    nodeScope.releaseMountDisposable(holder[0]);
                    if (nodeScope.activeMountDisposableCount() == 0
                            && !nodeScope.isDestroyed()
                            && nodeScopes.get(nodeId) == nodeScope) {
                        disposeNodeScope(nodeId);
                    }
                }
            }
        };
        holder[0] = managed;
        return nodeScope.ownForMount(managed);
    }

    private void disposeNodeScope(KairoId nodeId) {
        LifecycleScope scope = nodeScopes.remove(nodeId);
        if (scope != null && !scope.isDestroyed()) {
            scope.onDestroy();
        }
    }

    public void destroy() {
        if (runtimeState == RuntimeState.DISPOSED) {
            return;
        }
        unmount();
        stableNodeIds.clear();
        rootIR = null;
        stylesheet = null;
        model = null;
        recomputeQueued = false;
        lifecycleScope.onDestroy();
        runtimeState = RuntimeState.DISPOSED;
    }

    public void verifyRendererConsistency() {
        Renderer.RendererTreeSnapshot snapshot = renderer.inspectTree();
        if (snapshot == null) {
            return;
        }
        if (currentTree == null) {
            if (snapshot.rootId() != null || !snapshot.nodes().isEmpty()) {
                throw new IllegalStateException(
                        "Renderer divergence: runtime tree is null, but renderer retains root="
                                + snapshot.rootId() + " with " + snapshot.nodes().size() + " nodes"
                );
            }
            return;
        }
        if (!Objects.equals(currentTree.id(), snapshot.rootId())) {
            throw new IllegalStateException(
                    "Renderer divergence: expected root " + currentTree.id() + " but renderer had " + snapshot.rootId()
            );
        }
        Set<KairoId> visited = new HashSet<>();
        verifyNodeConsistency(currentTree, snapshot, visited);
        if (visited.size() != snapshot.nodes().size()) {
            throw new IllegalStateException(
                    "Renderer divergence: runtime tree has " + visited.size()
                            + " nodes, but renderer has " + snapshot.nodes().size() + " mounted nodes"
            );
        }
    }

    private void verifyNodeConsistency(
            VirtualNode expected,
            Renderer.RendererTreeSnapshot snapshot,
            Set<KairoId> visited) {
        if (!visited.add(expected.id())) {
            throw new IllegalStateException("Duplicate node id in VirtualNode tree: " + expected.id());
        }
        Renderer.RendererNodeSnapshot actual = snapshot.nodes().get(expected.id());
        if (actual == null) {
            throw new IllegalStateException("Renderer divergence: missing node " + expected.id());
        }
        if (!Objects.equals(expected.componentType(), actual.componentType())) {
            throw new IllegalStateException(
                    "Renderer divergence for " + expected.id() + ": expected type "
                            + expected.componentType() + " but renderer had " + actual.componentType()
            );
        }
        List<KairoId> expectedChildIds = new ArrayList<>(expected.children().size());
        for (VirtualNode child : expected.children()) {
            expectedChildIds.add(child.id());
        }
        if (!expectedChildIds.equals(actual.childIds())) {
            throw new IllegalStateException(
                    "Renderer divergence in child order for " + expected.id()
                            + ": expected " + expectedChildIds + " but renderer had " + actual.childIds()
            );
        }
        for (VirtualNode child : expected.children()) {
            verifyNodeConsistency(child, snapshot, visited);
        }
    }

    public VirtualNode currentTree() {
        return currentTree;
    }

    public LayoutEngine.LayoutResult lastLayoutResult() {
        return lastLayoutResult;
    }

    public RuntimeMetrics lastMetrics() {
        return lastMetrics;
    }

    public List<RuntimeMetrics> metricsHistory() {
        return List.copyOf(metricsHistory);
    }

    public dev.kairo.layout.OverflowPolicy.OverflowInfo overflowInfo(KairoId nodeId) {
        return lastLayoutResult != null ? lastLayoutResult.overflowDetails().get(nodeId) : null;
    }

    public List<List<RenderPatch>> patchHistory() {
        return List.copyOf(patchHistory);
    }

    public void dispatchEvent(UIEvent event) {
        if (event == null
                || runtimeState != RuntimeState.MOUNTED
                || !lifecycleScope.isMounted()) {
            return;
        }
        VirtualNode target = nodeIndex.get(event.target());
        if (target == null) return;

        List<KairoId> path = buildPathFromRoot(target.id());
        eventDispatcher.dispatch(event, path);
        if (event.isDefaultPrevented()) {
            return;
        }

        if (event instanceof CommonEvents.InputEvent inputEvent) {
            String bindTarget = findTwoWayExpression(target);
            if (bindTarget != null && model != null) {
                State<String> state = model.twoWayStringStates().get(bindTarget);
                if (state != null) {
                    twoWayGuard.runFromView(() -> State.transaction(() -> state.set(inputEvent.value())));
                }
            }
        } else if (event instanceof CommonEvents.ClickEvent) {
            invokeAction(target.eventHandlers().get("onClick"));
        } else if (event instanceof CommonEvents.ChangeEvent<?> changeEvent) {
            String nextStr = changeEvent.newValue() == null ? "" : String.valueOf(changeEvent.newValue());
            String bindProp = changeEvent.newValue() instanceof Boolean
                    ? findTwoWayExpression(target, "checked")
                    : findTwoWayExpression(target, "value");
            if (bindProp == null) {
                bindProp = findTwoWayExpression(target, "value");
            }
            if (bindProp == null) {
                bindProp = findTwoWayExpression(target, "checked");
            }
            final String resolvedBindProp = bindProp;
            final String onChangeHandler = target.eventHandlers().get("onChange");
            State.transaction(() -> {
                if (resolvedBindProp != null && model != null) {
                    State<String> state = model.twoWayStringStates().get(resolvedBindProp);
                    if (state != null) {
                        twoWayGuard.runFromView(() -> state.set(nextStr));
                    }
                }
                if (onChangeHandler != null && model != null) {
                    Runnable action = model.actions().get(onChangeHandler);
                    if (action != null) {
                        action.run();
                    }
                }
            });
        } else if (event instanceof CommonEvents.SubmitEvent) {
            invokeAction(target.eventHandlers().get("onSubmit"));
        } else if (event instanceof CommonEvents.FocusEvent focusEvent) {
            KairoId nextFocused = focusEvent.focused() ? target.id() : null;
            if (!Objects.equals(focusedNodeId, nextFocused)) {
                focusedNodeId = nextFocused;
                recompute();
            }
        } else if (event instanceof CommonEvents.PointerPressEvent pressEvent) {
            boolean changed = pressEvent.pressed()
                    ? pressedNodeIds.add(target.id())
                    : pressedNodeIds.remove(target.id());
            if (changed) {
                recompute();
            }
        } else if (event instanceof CommonEvents.HoverEvent hoverEvent) {
            KairoId nextHovered = hoverEvent.hovered() ? target.id() : null;
            if (!Objects.equals(hoveredNodeId, nextHovered)) {
                hoveredNodeId = nextHovered;
                recompute();
            }
        }
    }

    private void invokeAction(String handlerName) {
        if (handlerName == null || model == null) return;
        Runnable action = model.actions().get(handlerName);
        if (action != null) {
            State.transaction(action);
        }
    }

    private List<KairoId> buildPathFromRoot(KairoId targetId) {
        List<KairoId> path = new ArrayList<>();
        KairoId cursor = targetId;
        while (cursor != null) {
            path.add(cursor);
            cursor = parentByNode.get(cursor);
        }
        Collections.reverse(path);
        return path;
    }

    private String findTwoWayExpression(VirtualNode node) {
        return findTwoWayExpression(node, "value");
    }

    private String findTwoWayExpression(VirtualNode node, String property) {
        return node.props().get("__bind:" + property);
    }

    private void subscribeModelDependencies() {
        if (model == null) return;
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (Supplier<Object> supplier : model.exposedBindings().values()) {
            Object obj = supplier.get();
            if (!seen.add(obj)) continue;
            if (obj instanceof ReactiveSource reactive) {
                lifecycleScope.ownForMount(reactive.subscribeAny(this::recompute));
            }
        }
        for (State<String> twoWay : model.twoWayStringStates().values()) {
            if (seen.add(twoWay)) {
                lifecycleScope.ownForMount(twoWay.subscribeAny(this::recompute));
            }
        }
    }

    private FrameBuildResult buildAndLayoutFrame() {
        long targetGeneration = renderGeneration + 1L;
        Map<KairoId, VirtualNode> nextNodeIndex = new LinkedHashMap<>();
        Map<KairoId, KairoId> nextParentByNode = new LinkedHashMap<>();
        Map<KairoId, StyleResolutionResult> nextStyleTraces = new LinkedHashMap<>();
        List<String> createdIdKeys = new ArrayList<>();
        long[] styleNanosAcc = new long[1];

        VirtualNode built;
        try {
            long buildStart = System.nanoTime();
            built = buildNode(
                    rootIR,
                    null,
                    "root",
                    ComputedStyle.empty(),
                    List.of(),
                    targetGeneration,
                    nextNodeIndex,
                    nextParentByNode,
                    nextStyleTraces,
                    createdIdKeys,
                    styleNanosAcc
            );
            long buildEnd = System.nanoTime();
            long treeBuildNanos = Math.max(0L, (buildEnd - buildStart) - styleNanosAcc[0]);
            int nodesRebuilt = nextNodeIndex.size();
            if (built == null) {
                renderGeneration = targetGeneration;
                return new FrameBuildResult(
                        null,
                        nextNodeIndex,
                        nextParentByNode,
                        nextStyleTraces,
                        null,
                        treeBuildNanos,
                        styleNanosAcc[0],
                        0L,
                        nodesRebuilt,
                        0
                );
            }

            long layoutStart = System.nanoTime();
            LayoutEngine.LayoutNode layoutRoot = toLayoutNode(built);
            LayoutEngine.LayoutResult layoutResult = layoutEngine.compute(layoutRoot, viewport, renderer.leafMeasurer());
            applyBounds(built, layoutResult.boundsByNode());
            long layoutNanos = Math.max(0L, System.nanoTime() - layoutStart);
            int layoutNodesProcessed = layoutResult.boundsByNode().size();
            renderGeneration = targetGeneration;
            return new FrameBuildResult(
                    built,
                    nextNodeIndex,
                    nextParentByNode,
                    nextStyleTraces,
                    layoutResult,
                    treeBuildNanos,
                    styleNanosAcc[0],
                    layoutNanos,
                    nodesRebuilt,
                    layoutNodesProcessed
            );
        } catch (RuntimeException ex) {
            for (String newKey : createdIdKeys) {
                stableNodeIds.remove(newKey);
            }
            for (IdentityEntry entry : stableNodeIds.values()) {
                if (entry.lastSeenGeneration == targetGeneration) {
                    entry.lastSeenGeneration = renderGeneration;
                }
            }
            throw ex;
        }
    }

    private Set<KairoId> commitStagedFrame(FrameBuildResult frame) {
        Set<KairoId> previousActiveIds = new HashSet<>(nodeIndex.keySet());
        nodeIndex.clear();
        nodeIndex.putAll(frame.nodeIndex());
        parentByNode.clear();
        parentByNode.putAll(frame.parentByNode());
        styleTraces.clear();
        styleTraces.putAll(frame.styleTraces());
        this.lastLayoutResult = frame.layoutResult();
        return previousActiveIds;
    }

    private void restoreCommittedFrame(
            Map<KairoId, VirtualNode> prevNodeIndex,
            Map<KairoId, KairoId> prevParentByNode,
            Map<KairoId, StyleResolutionResult> prevStyleTraces,
            LayoutEngine.LayoutResult prevLayoutResult) {
        nodeIndex.clear();
        nodeIndex.putAll(prevNodeIndex);
        parentByNode.clear();
        parentByNode.putAll(prevParentByNode);
        styleTraces.clear();
        styleTraces.putAll(prevStyleTraces);
        this.lastLayoutResult = prevLayoutResult;
    }

    private void clearCommittedFrame() {
        nodeIndex.clear();
        parentByNode.clear();
        styleTraces.clear();
        pressedNodeIds.clear();
        focusedNodeId = null;
        hoveredNodeId = null;
        this.lastLayoutResult = null;
    }

    private void evictExpiredIdentitiesAndCleanState(Set<KairoId> previousActiveIds) {
        for (KairoId prevId : previousActiveIds) {
            if (!nodeIndex.containsKey(prevId)) {
                pressedNodeIds.remove(prevId);
                if (Objects.equals(focusedNodeId, prevId)) {
                    focusedNodeId = null;
                }
                if (Objects.equals(hoveredNodeId, prevId)) {
                    hoveredNodeId = null;
                }
            }
        }
        var it = stableNodeIds.entrySet().iterator();
        while (it.hasNext()) {
            IdentityEntry entry = it.next().getValue();
            if (entry.lastSeenGeneration != renderGeneration) {
                entry.inactiveFrames++;
                if (entry.inactiveFrames > identityGraceFrames) {
                    disposeNodeScope(entry.id);
                    eventDispatcher.clearListeners(entry.id);
                    it.remove();
                }
            }
        }
    }

    private void recordMetrics(
            FrameBuildResult frame,
            long reconcileNanos,
            long patchNanos,
            long totalNanos,
            List<RenderPatch> patches) {
        RuntimeMetrics metrics = RuntimeMetrics.fromFrame(
                frame.treeBuildNanos(),
                frame.styleNanos(),
                frame.layoutNanos(),
                reconcileNanos,
                patchNanos,
                totalNanos,
                frame.nodesRebuilt(),
                frame.layoutNodesProcessed(),
                patches
        );
        this.lastMetrics = metrics;
        this.metricsHistory.add(metrics);
    }

    private VirtualNode buildNode(
            NodeIR ir,
            KairoId parentId,
            String pathKey,
            ComputedStyle parentStyle,
            List<StyleEngine.StyleContext> ancestors,
            long targetGeneration,
            Map<KairoId, VirtualNode> targetNodeIndex,
            Map<KairoId, KairoId> targetParentByNode,
            Map<KairoId, StyleResolutionResult> targetStyleTraces,
            List<String> createdIdKeys,
            long[] styleNanosAcc) {
        if (!evaluateConditionDirective(ir)) {
            return null;
        }
        ir = expandIfCustom(ir, 0);
        if (ir == null || !evaluateConditionDirective(ir)) {
            return null;
        }

        StableKey stableKey = resolveStableKey(ir);
        String idKey = stableKey != null
                ? "key:" + ir.componentType() + ":" + stableKey.value()
                : (ir.logicalId() != null
                    ? "id:" + ir.componentType() + ":" + ir.logicalId()
                    : "path:" + ir.componentType() + ":" + pathKey);
        IdentityEntry idEntry = stableNodeIds.get(idKey);
        if (idEntry == null) {
            idEntry = new IdentityEntry(KairoId.next(ir.logicalId()), targetGeneration);
            stableNodeIds.put(idKey, idEntry);
            createdIdKeys.add(idKey);
        } else {
            idEntry.lastSeenGeneration = targetGeneration;
            idEntry.inactiveFrames = 0;
        }
        KairoId id = idEntry.id;

        Map<String, String> props = new LinkedHashMap<>();
        registry.find(ir.componentType()).ifPresent(desc -> props.putAll(desc.defaultProperties()));
        props.putAll(ir.properties());
        props.remove("if");
        props.remove("when");

        Map<String, Supplier<Object>> scope = model != null ? model.exposedBindings() : Map.of();
        for (BindingSpec binding : ir.bindings().values()) {
            if ("if".equals(binding.targetProperty()) || "when".equals(binding.targetProperty())) {
                continue;
            }
            Object evaluated = evaluator.evaluate(binding.expression(), scope);
            props.put(binding.targetProperty(), String.valueOf(evaluated));
            if (binding.twoWay()) {
                props.put("__bind:" + binding.targetProperty(), binding.expression());
            }
        }

        Set<VisualState> states = EnumSet.noneOf(VisualState.class);
        if ("true".equalsIgnoreCase(props.get("disabled"))) states.add(VisualState.DISABLED);
        if ("true".equalsIgnoreCase(props.get("error"))) states.add(VisualState.ERROR);
        if ("true".equalsIgnoreCase(props.get("checked"))) states.add(VisualState.CHECKED);
        if ("true".equalsIgnoreCase(props.get("selected"))) states.add(VisualState.SELECTED);
        if (Objects.equals(focusedNodeId, id)) states.add(VisualState.FOCUSED);
        if (pressedNodeIds.contains(id)) states.add(VisualState.PRESSED);
        if (Objects.equals(hoveredNodeId, id)) states.add(VisualState.HOVER);

        long styleStart = System.nanoTime();
        StyleEngine.StyleContext styleCtx = StyleEngine.StyleContext.from(ir, states, ancestors);
        StyleResolutionResult styleResult = styleEngine.resolveWithTrace(
                stylesheet,
                styleCtx,
                parentStyle,
                themeRegistry,
                themeRegistry.activeTheme(),
                Map.of(),
                props.get("style"),
                viewportCapabilities
        );
        styleNanosAcc[0] += Math.max(0L, System.nanoTime() - styleStart);
        ComputedStyle style = styleResult.style();
        targetStyleTraces.put(id, styleResult);

        List<StyleEngine.StyleContext> childAncestors = new ArrayList<>(ancestors);
        childAncestors.add(styleCtx);

        List<VirtualNode> children = new ArrayList<>();
        for (int i = 0; i < ir.children().size(); i++) {
            NodeIR childIR = ir.children().get(i);
            String childKeyHint = childIR.stableKeyExpr() != null ? childIR.stableKeyExpr() : String.valueOf(i);
            VirtualNode childNode = buildNode(
                    childIR,
                    id,
                    pathKey + "/" + childKeyHint + ":" + childIR.componentType(),
                    style,
                    childAncestors,
                    targetGeneration,
                    targetNodeIndex,
                    targetParentByNode,
                    targetStyleTraces,
                    createdIdKeys,
                    styleNanosAcc
            );
            if (childNode != null) {
                children.add(childNode);
            }
        }

        VirtualNode node = new VirtualNode(id, ir.componentType(), ir.logicalId(), stableKey, props, style, states, ir.eventHandlers(), children);
        targetNodeIndex.put(id, node);
        if (parentId != null) {
            targetParentByNode.put(id, parentId);
        }
        return node;
    }

    private NodeIR expandIfCustom(NodeIR ir, int depth) {
        if (depth > 16) {
            throw new IllegalStateException("Custom component expansion exceeded max depth (16) for <" + ir.componentType() + ">");
        }
        var expanderOpt = registry.findExpander(ir.componentType());
        if (expanderOpt.isEmpty()) {
            return ir;
        }
        Map<String, String> mergedProps = new LinkedHashMap<>();
        registry.find(ir.componentType()).ifPresent(desc -> mergedProps.putAll(desc.defaultProperties()));
        mergedProps.putAll(ir.properties());
        Map<String, Supplier<Object>> scope = model != null ? model.exposedBindings() : Map.of();
        for (BindingSpec binding : ir.bindings().values()) {
            if (!"if".equals(binding.targetProperty()) && !"when".equals(binding.targetProperty())) {
                mergedProps.put(binding.targetProperty(), String.valueOf(evaluator.evaluate(binding.expression(), scope)));
            }
        }
        NodeIR normalized = new NodeIR(
                ir.componentType(),
                ir.logicalId(),
                ir.stableKeyExpr(),
                ir.styleClasses(),
                mergedProps,
                ir.bindings(),
                ir.eventHandlers(),
                ir.slotName(),
                ir.children(),
                ir.sourceLocation()
        );
        Map<String, NodeIR> slots = SlotProjection.extractSlots(normalized);
        NodeIR expanded = expanderOpt.get().expand(normalized, slots);
        NodeIR projected = SlotProjection.projectSlots(expanded, slots);
        if (projected == null) return null;

        List<String> combinedClasses = new ArrayList<>(projected.styleClasses());
        for (String cls : ir.styleClasses()) {
            if (!combinedClasses.contains(cls)) {
                combinedClasses.add(cls);
            }
        }
        String effectiveId = ir.logicalId() != null ? ir.logicalId() : projected.logicalId();
        NodeIR wrapped = new NodeIR(
                projected.componentType(),
                effectiveId,
                ir.stableKeyExpr() != null ? ir.stableKeyExpr() : projected.stableKeyExpr(),
                combinedClasses,
                projected.properties(),
                projected.bindings(),
                projected.eventHandlers(),
                ir.slotName(),
                projected.children(),
                projected.sourceLocation()
        );
        return expandIfCustom(wrapped, depth + 1);
    }

    private boolean evaluateConditionDirective(NodeIR ir) {
        BindingSpec condBinding = ir.bindings().get("if");
        if (condBinding == null) condBinding = ir.bindings().get("when");
        Map<String, Supplier<Object>> scope = model != null ? model.exposedBindings() : Map.of();
        if (condBinding != null) {
            return ExpressionEvaluator.asBoolean(evaluator.evaluate(condBinding.expression(), scope));
        }
        String staticCond = ir.properties().get("if");
        if (staticCond == null) staticCond = ir.properties().get("when");
        if (staticCond != null) {
            return !"false".equalsIgnoreCase(staticCond.trim());
        }
        return true;
    }

    private StableKey resolveStableKey(NodeIR ir) {
        if (ir.stableKeyExpr() == null || ir.stableKeyExpr().isBlank()) return null;
        String expr = ir.stableKeyExpr().trim();
        if (expr.startsWith("{{") && expr.endsWith("}}")) {
            String inner = expr.substring(2, expr.length() - 2).trim();
            Object resolved = evaluator.evaluate(inner, model != null ? model.exposedBindings() : Map.of());
            return StableKey.of(String.valueOf(resolved));
        }
        return StableKey.of(expr);
    }

    private LayoutEngine.LayoutNode toLayoutNode(VirtualNode node) {
        LayoutEngine.Axis axis = registry.find(node.componentType())
                .map(ComponentDescriptor::layoutAxis)
                .map(hint -> switch (hint) {
                    case HORIZONTAL -> LayoutEngine.Axis.HORIZONTAL;
                    case OVERLAY -> LayoutEngine.Axis.OVERLAY;
                    default -> LayoutEngine.Axis.VERTICAL;
                })
                .orElse(LayoutEngine.Axis.VERTICAL);

        List<LayoutEngine.LayoutNode> children = new ArrayList<>(node.children().size());
        for (VirtualNode child : node.children()) {
            children.add(toLayoutNode(child));
        }
        return new LayoutEngine.LayoutNode(node.id(), node.componentType(), axis, node.style(), node.props(), children);
    }

    private void applyBounds(VirtualNode node, Map<KairoId, LayoutBounds> boundsByNode) {
        node.setBounds(boundsByNode.getOrDefault(node.id(), LayoutBounds.ZERO));
        for (VirtualNode child : node.children()) {
            applyBounds(child, boundsByNode);
        }
    }

    private void applyPatches(List<RenderPatch> patches) {
        renderer.apply(patches);
        patchHistory.add(patches);
    }
}
