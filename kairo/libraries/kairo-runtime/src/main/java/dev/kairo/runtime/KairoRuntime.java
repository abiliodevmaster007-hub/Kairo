package dev.kairo.runtime;

import dev.kairo.api.extension.RendererDelegate;
import dev.kairo.api.extension.RendererDelegateRegistry;
import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.api.SemanticIRValidator;
import dev.kairo.components.api.SlotProjection;
import dev.kairo.core.Diagnostic;
import dev.kairo.core.KairoId;
import dev.kairo.core.SourceLocation;
import dev.kairo.core.StableKey;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.EventDispatcher;
import dev.kairo.events.UIEvent;
import dev.kairo.ir.BindingSpec;
import dev.kairo.ir.ComponentDefinition;
import dev.kairo.ir.IRDocument;
import dev.kairo.ir.NodeIR;
import dev.kairo.ir.expr.ExprNode;
import dev.kairo.ir.expr.ExpressionDependencyCollector;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.lifecycle.Disposable;
import dev.kairo.lifecycle.LifecycleScope;
import dev.kairo.navigation.NavigationArgs;
import dev.kairo.navigation.NavigationController;
import dev.kairo.navigation.Router;
import dev.kairo.navigation.Transition;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.Renderer;
import dev.kairo.resources.KairoI18n;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.introspection.ActionMetadata;
import dev.kairo.runtime.introspection.ModelMetadata;
import dev.kairo.runtime.introspection.PropertyMetadata;
import dev.kairo.runtime.introspection.TypeResolver;
import dev.kairo.runtime.introspection.UIModelIntrospector;
import dev.kairo.state.KairoRuntimeEnvironment;
import dev.kairo.state.ReactiveRuntimeConfig;
import dev.kairo.state.ReactiveSource;
import dev.kairo.state.State;
import dev.kairo.state.TwoWayLoopGuard;
import dev.kairo.state.UiScheduler;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.StyleEngine;
import dev.kairo.style.StyleResolutionResult;
import dev.kairo.style.ThemeRegistry;
import dev.kairo.style.ViewportCapabilities;
import dev.kairo.style.VisualState;
import dev.kairo.xml.KairoXmlParser;
import dev.kairo.xml.XmlHotReloader;

import java.lang.reflect.Array;
import java.lang.reflect.Constructor;
import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.Executor;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * Orchestrates XML IR -> Introspected KairoView/ScreenModel -> Reactive Dependency Graph ->
 * Scoped Loops & Components -> Conditional Subtrees -> Style Cascade -> Kairo Layout ->
 * Incremental RenderPatches -> Typed EventDispatcher.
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

    private record ActionBinding(String actionExpr, ExpressionEvaluator.EvaluationScope scope) {}

    private static final class NodeRuntimeContext {
        final Map<String, ExpressionEvaluator.WritableBinding> writableBindings;
        final Map<String, ActionBinding> eventBindings;

        NodeRuntimeContext(
                Map<String, ExpressionEvaluator.WritableBinding> writableBindings,
                Map<String, ActionBinding> eventBindings) {
            this.writableBindings = writableBindings;
            this.eventBindings = eventBindings;
        }
    }

    private static final class UiStateToken implements ReactiveSource {
        private final String propertyName;

        UiStateToken(String propertyName) {
            this.propertyName = propertyName;
        }

        @Override
        public Disposable subscribeAny(Runnable listener) {
            return () -> {};
        }

        @Override
        public String toString() {
            return "UiStateToken(" + propertyName + ")";
        }
    }

    private static final class UiStateEntry {
        final Object owner;
        final PropertyMetadata property;
        final UiStateToken token;
        Object lastSnapshot;

        UiStateEntry(Object owner, PropertyMetadata property, Object initialSnapshot) {
            this.owner = owner;
            this.property = property;
            this.token = new UiStateToken(property.name());
            this.lastSnapshot = initialSnapshot;
        }
    }

    private record CachedBinding(
            String expression,
            Set<ReactiveSource> readSources,
            Map<String, Object> snapshotDeps,
            Object value) {}

    public record VirtualListWindow(
            int startIndex,
            int endIndex,
            int totalItems,
            double estimatedItemHeight,
            double scrollOffsetY,
            double viewportHeight,
            double topSpacerHeight,
            double bottomSpacerHeight,
            double totalContentHeight
    ) {
        public boolean isEmpty() {
            return endIndex < startIndex;
        }

        public int mountedItemCount() {
            return isEmpty() ? 0 : (endIndex - startIndex + 1);
        }
    }

    private record ScrollOffset(double x, double y) {
        static final ScrollOffset ZERO = new ScrollOffset(0.0, 0.0);
    }

    private record FrameBuildResult(
            VirtualNode tree,
            Map<KairoId, VirtualNode> nodeIndex,
            Map<KairoId, KairoId> parentByNode,
            Map<KairoId, StyleResolutionResult> styleTraces,
            Map<KairoId, NodeRuntimeContext> nodeContexts,
            Map<KairoId, VirtualListWindow> virtualListWindows,
            LayoutEngine.LayoutResult layoutResult,
            long treeBuildNanos,
            long styleNanos,
            long layoutNanos,
            long leafMeasureNanos,
            long layoutMeasureNanos,
            long layoutDistributeNanos,
            long layoutOverflowNanos,
            int nodesRebuilt,
            int layoutNodesProcessed,
            int leafMeasureCalls
    ) {}

    private record SlotFragmentMount(
            String routeName,
            String viewPath,
            IRDocument document,
            CssStylesheet stylesheet,
            Object model,
            ModelMetadata modelMetadata
    ) {}

    private static final int DEFAULT_IDENTITY_GRACE_FRAMES = 8;
    private static final int MAX_RECOMPUTE_PASSES = 32;

    public record ViewSource(String xml, CssStylesheet stylesheet) {
        public ViewSource(String xml) {
            this(xml, null);
        }
    }

    @FunctionalInterface
    public interface ViewSourceResolver {
        ViewSource resolve(String viewPath);
    }

    private final ComponentRegistry registry;
    private final Renderer renderer;
    private final NavigationController navigation;
    private final KairoXmlParser xmlParser = new KairoXmlParser();
    private final KairoCssParser cssParser = new KairoCssParser();
    private final StyleEngine styleEngine = new StyleEngine();
    private final ThemeRegistry themeRegistry = new ThemeRegistry();
    private final LayoutEngine layoutEngine = new LayoutEngine();
    private final ExpressionEvaluator evaluator = new ExpressionEvaluator();
    private final Reconciler reconciler = new Reconciler();
    private final LifecycleScope lifecycleScope = new LifecycleScope();
    private final TwoWayLoopGuard twoWayGuard = new TwoWayLoopGuard();
    private final EventDispatcher eventDispatcher = new EventDispatcher();
    private final KairoI18n i18n = new KairoI18n();
    private final State<Long> i18nPulse = State.of(0L);
    private final Runnable i18nListener = this::onLocaleChanged;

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
    private final Map<KairoId, NodeRuntimeContext> nodeContexts = new LinkedHashMap<>();
    private final Map<String, CachedBinding> bindingCache = new LinkedHashMap<>();
    private final Set<ReactiveSource> dirtySources = Collections.newSetFromMap(new IdentityHashMap<>());
    private final List<UiStateEntry> uiStateEntries = new ArrayList<>();
    private final Map<Object, Map<String, UiStateToken>> uiStateTokenIndex = new IdentityHashMap<>();
    private final State<Long> runtimeUiStatePulse = State.of(0L);
    private final Set<KairoId> pressedNodeIds = new HashSet<>();
    private final Map<String, ViewSource> registeredViews = new LinkedHashMap<>();
    private final Map<String, ParsedDocumentEntry> parsedDocumentCache = new LinkedHashMap<>();
    private final Map<KairoId, ScrollOffset> scrollOffsets = new LinkedHashMap<>();
    private final Map<KairoId, VirtualListWindow> virtualListWindows = new LinkedHashMap<>();
    private KairoId focusedNodeId;
    private KairoId hoveredNodeId;

    private record ParsedDocumentEntry(String xml, IRDocument document) {}

    private RuntimeState runtimeState = RuntimeState.UNMOUNTED;
    private boolean strictConsistencyChecks;
    private NodeIR rootIR;
    private Map<String, ComponentDefinition> componentDefinitions = Map.of();
    private final Map<String, Object> componentControllers = new LinkedHashMap<>();
    private CssStylesheet stylesheet;
    private Object model;
    private ModelMetadata modelMetadata;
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
    private ResourceManager resourceManager;
    private ViewSourceResolver viewSourceResolver;
    private CssStylesheet rawBaseNavigationStylesheet = CssStylesheet.empty();
    private CssStylesheet defaultNavigationStylesheet = CssStylesheet.empty();
    private String baseNavigationStylesheetPath;
    private LayoutConstraints navigationViewport = LayoutConstraints.fixed(390, 844);
    private boolean navigationHostActive;
    private boolean mountingFromNavigation;
    private long navigationSequence = 0L;
    private Disposable navigationSubscription;
    private String activeShellViewPath;
    private String activeRootViewPath;
    private IRDocument activeRootDocument;
    private final Map<String, SlotFragmentMount> activeSlotFragments = new LinkedHashMap<>();
    private final Map<String, CssStylesheet> hotReloadedStylesheets = new LinkedHashMap<>();
    private final List<Disposable> slotDisposables = new ArrayList<>();
    private final List<Disposable> offlineQueueDisposables = new ArrayList<>();
    private final List<Runnable> hotReloaderDetachHooks = new ArrayList<>();
    private final CopyOnWriteArrayList<Consumer<HotReloadOutcome>> hotReloadOutcomeListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Runnable> frameListeners = new CopyOnWriteArrayList<>();
    private OfflineSyncQueue offlineSyncQueue = new OfflineSyncQueue();
    private RendererDelegateRegistry rendererDelegateRegistry;
    private final Map<KairoId, String> activeDelegateNodes = new LinkedHashMap<>();
    private final KairoRuntimeEnvironment environment;

    public KairoRuntime(ComponentRegistry registry, Renderer renderer) {
        this(registry, renderer, new NavigationController(), KairoRuntimeEnvironment.defaultEnvironment());
    }

    public KairoRuntime(ComponentRegistry registry, Renderer renderer, NavigationController navigation) {
        this(registry, renderer, navigation, KairoRuntimeEnvironment.defaultEnvironment());
    }

    public KairoRuntime(ComponentRegistry registry, Renderer renderer, KairoRuntimeEnvironment environment) {
        this(registry, renderer, new NavigationController(), environment);
    }

    public KairoRuntime(
            ComponentRegistry registry,
            Renderer renderer,
            NavigationController navigation,
            KairoRuntimeEnvironment environment) {
        this.registry = Objects.requireNonNull(registry, "registry cannot be null");
        this.renderer = Objects.requireNonNull(renderer, "renderer cannot be null");
        this.navigation = Objects.requireNonNull(navigation, "navigation cannot be null");
        this.environment = Objects.requireNonNull(environment, "environment cannot be null");
        this.navigationSubscription = this.navigation.addNavigationListener(this::handleNavigationEvent);
        this.i18n.addLocaleListener(this.i18nListener);
    }

    public KairoRuntimeEnvironment environment() {
        return environment;
    }

    public NavigationController navigation() {
        return navigation;
    }

    public void setRendererDelegateRegistry(RendererDelegateRegistry registry) {
        this.rendererDelegateRegistry = registry;
        layoutEngine.invalidateLeafCache();
    }

    public RendererDelegateRegistry rendererDelegateRegistry() {
        return rendererDelegateRegistry;
    }

    public void notifyExtensionsChanged() {
        parsedDocumentCache.clear();
        bindingCache.clear();
        layoutEngine.invalidateLeafCache();
        if (runtimeState == RuntimeState.MOUNTED && lifecycleScope.isMounted()) {
            recompute();
        }
    }

    public Router router() {
        return navigation.router();
    }

    public KairoI18n i18n() {
        return i18n;
    }

    public void setLanguage(String language) {
        if (runtimeState == RuntimeState.DISPOSED) {
            throw new IllegalStateException("Cannot set language on a destroyed KairoRuntime");
        }
        i18n.setLanguage(language);
    }

    public void setLocale(Locale locale) {
        if (runtimeState == RuntimeState.DISPOSED) {
            throw new IllegalStateException("Cannot set locale on a destroyed KairoRuntime");
        }
        i18n.setLocale(locale);
    }

    public Locale locale() {
        return i18n.getLocale();
    }

    public OfflineSyncQueue offlineQueue() {
        return offlineSyncQueue;
    }

    public void setOfflineSyncQueue(OfflineSyncQueue queue) {
        if (runtimeState == RuntimeState.DISPOSED) {
            throw new IllegalStateException("Cannot configure OfflineSyncQueue on a destroyed KairoRuntime");
        }
        OfflineSyncQueue next = queue != null ? queue : new OfflineSyncQueue();
        if (this.offlineSyncQueue == next) {
            return;
        }
        this.offlineSyncQueue = next;
        if (this.model instanceof KairoView<?> kv) {
            kv.attachOfflineSyncQueue(next);
        }
        for (SlotFragmentMount mount : activeSlotFragments.values()) {
            if (mount.model() instanceof KairoView<?> slotKv) {
                slotKv.attachOfflineSyncQueue(next);
            }
        }
        if (lifecycleScope.isMounted() && runtimeState == RuntimeState.MOUNTED) {
            subscribeOfflineQueueDependencies();
            bindingCache.clear();
            recompute();
        }
    }

    public void setOnline(boolean online) {
        if (runtimeState == RuntimeState.DISPOSED) {
            throw new IllegalStateException("Cannot update connectivity on a destroyed KairoRuntime");
        }
        offlineSyncQueue.setOnline(online);
    }

    public boolean isOnline() {
        return offlineSyncQueue.isOnline();
    }

    public void setResourceManager(ResourceManager resourceManager) {
        this.resourceManager = resourceManager;
        this.parsedDocumentCache.clear();
    }

    public void setViewSourceResolver(ViewSourceResolver resolver) {
        this.viewSourceResolver = resolver;
        this.parsedDocumentCache.clear();
    }

    public void registerXmlView(String viewPath, String xml) {
        registerXmlView(viewPath, xml, null);
    }

    public void registerXmlView(String viewPath, String xml, CssStylesheet stylesheet) {
        if (viewPath == null || viewPath.trim().isEmpty()) {
            throw new IllegalArgumentException("viewPath cannot be null or blank");
        }
        if (xml == null) {
            throw new IllegalArgumentException("xml cannot be null");
        }
        String normalized = normalizeViewPath(viewPath);
        registeredViews.put(normalized, new ViewSource(xml, stylesheet));
        parsedDocumentCache.clear();
    }

    public record HotReloadOutcome(
            boolean applied,
            boolean rolledBack,
            String targetPath,
            String errorMessage,
            Diagnostic.Bag diagnostics
    ) {
        public static HotReloadOutcome applied(String targetPath) {
            return new HotReloadOutcome(true, false, targetPath, null, new Diagnostic.Bag());
        }

        public static HotReloadOutcome rejected(String targetPath, String errorMessage, Diagnostic.Bag diagnostics) {
            return new HotReloadOutcome(false, true, targetPath, errorMessage, diagnostics);
        }
    }

    public Disposable addHotReloadListener(Consumer<HotReloadOutcome> listener) {
        if (listener == null) {
            return () -> {};
        }
        hotReloadOutcomeListeners.add(listener);
        return () -> hotReloadOutcomeListeners.remove(listener);
    }

    public void attachHotReloader(XmlHotReloader reloader) {
        attachHotReloader(reloader, Runnable::run);
    }

    public void attachHotReloader(XmlHotReloader reloader, UiScheduler uiScheduler) {
        Executor dispatcher = uiScheduler != null ? uiScheduler::execute : Runnable::run;
        attachHotReloader(reloader, dispatcher);
    }

    public void attachHotReloader(XmlHotReloader reloader, Executor uiDispatcher) {
        if (reloader == null || runtimeState == RuntimeState.DISPOSED) {
            return;
        }
        Executor dispatcher = uiDispatcher != null ? uiDispatcher : Runnable::run;
        Consumer<XmlHotReloader.ReloadEvent> listener = event -> {
            if (event == null || runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
                return;
            }
            dispatcher.execute(() -> {
                if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
                    return;
                }
                HotReloadOutcome outcome = null;
                if (event.kind() == XmlHotReloader.ResourceKind.XML) {
                    outcome = hotReloadXml(event.fileName(), event.source());
                } else if (event.kind() == XmlHotReloader.ResourceKind.STYLESHEET) {
                    outcome = hotReloadStylesheet(event.fileName(), event.source());
                }
                if (outcome != null && !outcome.applied()) {
                    reloader.reportExternalFailure(
                            outcome.targetPath(),
                            event.kind(),
                            outcome.diagnostics(),
                            outcome.errorMessage()
                    );
                }
            });
        };
        Consumer<XmlHotReloader.DeleteEvent> deleteListener = event -> {
            if (event == null || runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
                return;
            }
            dispatcher.execute(() -> {
                if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
                    return;
                }
                HotReloadOutcome outcome = hotReloadDeleted(event.fileName());
                if (outcome != null && !outcome.applied()) {
                    reloader.reportExternalFailure(
                            outcome.targetPath(),
                            event.kind(),
                            outcome.diagnostics(),
                            outcome.errorMessage()
                    );
                }
            });
        };
        reloader.addEventListener(listener);
        reloader.addDeleteListener(deleteListener);
        hotReloaderDetachHooks.add(() -> {
            reloader.removeEventListener(listener);
            reloader.removeDeleteListener(deleteListener);
        });
    }

    public HotReloadOutcome hotReloadDocument(IRDocument document) {
        if (document == null) {
            return notifyHotReloadOutcome(HotReloadOutcome.rejected("<null>", "IRDocument cannot be null", new Diagnostic.Bag()));
        }
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            throw new IllegalStateException("Cannot hot reload on a destroyed KairoRuntime");
        }
        if (document.diagnostics().hasErrors()) {
            return notifyHotReloadOutcome(HotReloadOutcome.rejected(
                    "<document>",
                    firstDiagnosticError(document.diagnostics()),
                    document.diagnostics()
            ));
        }
        if (runtimeState == RuntimeState.MOUNTED && lifecycleScope.isMounted()) {
            Diagnostic.Bag validation = validate(document, this.model);
            if (validation.hasErrors()) {
                return notifyHotReloadOutcome(HotReloadOutcome.rejected(
                        activeRootViewPath != null ? activeRootViewPath : "<document>",
                        firstDiagnosticError(validation),
                        validation
                ));
            }
            this.activeRootDocument = document;
            this.rootIR = document.root();
            this.componentDefinitions = document.componentDefinitions();
            this.bindingCache.clear();
            this.layoutEngine.invalidateLeafCache();
            recompute();
            return notifyHotReloadOutcome(HotReloadOutcome.applied(activeRootViewPath != null ? activeRootViewPath : "<document>"));
        }
        return notifyHotReloadOutcome(HotReloadOutcome.applied("<unmounted>"));
    }

    public HotReloadOutcome hotReloadXml(String viewPath, String newXml) {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            throw new IllegalStateException("Cannot hot reload XML on a destroyed KairoRuntime");
        }
        if (viewPath == null || viewPath.isBlank() || newXml == null) {
            return notifyHotReloadOutcome(HotReloadOutcome.rejected(String.valueOf(viewPath), "viewPath and XML source cannot be null or blank", new Diagnostic.Bag()));
        }

        String normalized = normalizeViewPath(viewPath);
        String canonical = canonicalViewKey(normalized);

        IRDocument parsed = xmlParser.parseDocument(normalized, newXml);
        if (!parsed.diagnostics().hasErrors()) {
            parsed = resolveComponentImports(normalized, parsed, new HashSet<>());
        }
        if (parsed.diagnostics().hasErrors()) {
            return notifyHotReloadOutcome(HotReloadOutcome.rejected(normalized, firstDiagnosticError(parsed.diagnostics()), parsed.diagnostics()));
        }

        if ("routes.xml".equals(canonical) && navigationHostActive) {
            if (!registry.contains("Routes") || !registry.contains("Route")) {
                Router.registerAll(registry);
            }
            Diagnostic.Bag semDiag = new SemanticIRValidator().validate(parsed, registry);
            if (semDiag.hasErrors()) {
                return notifyHotReloadOutcome(HotReloadOutcome.rejected(normalized, firstDiagnosticError(semDiag), semDiag));
            }
            Diagnostic.Bag routeErrors = new Diagnostic.Bag();
            navigation.registerRoutes(parsed, routeErrors);
            if (routeErrors.hasErrors()) {
                return notifyHotReloadOutcome(HotReloadOutcome.rejected(normalized, firstDiagnosticError(routeErrors), routeErrors));
            }
            invalidateResourceAndCache(normalized, canonical, parsed, newXml);
            return notifyHotReloadOutcome(HotReloadOutcome.applied(normalized));
        }

        boolean mounted = (runtimeState == RuntimeState.MOUNTED && lifecycleScope.isMounted());
        if (mounted) {
            // Check active slot fragments first (preserving their live model & @UIState)
            String matchedSlot = null;
            SlotFragmentMount matchedMount = null;
            for (Map.Entry<String, SlotFragmentMount> entry : activeSlotFragments.entrySet()) {
                if (canonical.equals(canonicalViewKey(entry.getValue().viewPath()))) {
                    matchedSlot = entry.getKey();
                    matchedMount = entry.getValue();
                    break;
                }
            }
            if (matchedMount != null) {
                Diagnostic.Bag fragDiag = validate(parsed, matchedMount.model());
                if (fragDiag.hasErrors()) {
                    return notifyHotReloadOutcome(HotReloadOutcome.rejected(normalized, firstDiagnosticError(fragDiag), fragDiag));
                }
                invalidateResourceAndCache(normalized, canonical, parsed, newXml);
                CssStylesheet updatedFragSheet = resolveEffectiveStylesheet(parsed, new ViewSource(newXml), matchedMount.viewPath());
                if (this.stylesheet != null && updatedFragSheet != null && this.stylesheet != updatedFragSheet) {
                    updatedFragSheet = mergeStylesheets(List.of(this.stylesheet, updatedFragSheet));
                }
                activeSlotFragments.put(matchedSlot, new SlotFragmentMount(
                        matchedMount.routeName(),
                        matchedMount.viewPath(),
                        parsed,
                        updatedFragSheet,
                        matchedMount.model(),
                        matchedMount.modelMetadata()
                ));
                bindingCache.clear();
                recompute();
                return notifyHotReloadOutcome(HotReloadOutcome.applied(normalized));
            }

            boolean matchesShell = activeShellViewPath != null && canonical.equals(canonicalViewKey(activeShellViewPath));
            boolean matchesRoot = activeRootViewPath != null && canonical.equals(canonicalViewKey(activeRootViewPath));
            boolean matchesDirectSingleMount = (!navigationHostActive && activeShellViewPath == null && parsed.root() != null);

            if (matchesShell || matchesRoot || matchesDirectSingleMount) {
                Diagnostic.Bag rootDiag = validate(parsed, this.model);
                if (rootDiag.hasErrors()) {
                    return notifyHotReloadOutcome(HotReloadOutcome.rejected(normalized, firstDiagnosticError(rootDiag), rootDiag));
                }
                invalidateResourceAndCache(normalized, canonical, parsed, newXml);
                this.activeRootDocument = parsed;
                this.rootIR = parsed.root();
                this.componentDefinitions = parsed.componentDefinitions();
                if (matchesShell || matchesRoot) {
                    this.stylesheet = resolveEffectiveStylesheet(parsed, new ViewSource(newXml), normalized);
                }
                bindingCache.clear();
                recompute();
                return notifyHotReloadOutcome(HotReloadOutcome.applied(normalized));
            }
        }

        // Not currently mounted directly as root/fragment (e.g., imported <component> file or inactive route):
        invalidateResourceAndCache(normalized, canonical, parsed, newXml);
        parsedDocumentCache.clear();
        if (mounted) {
            HotReloadOutcome dependentOutcome = refreshMountedImportersIfAffected(normalized, canonical);
            if (dependentOutcome != null) {
                return notifyHotReloadOutcome(dependentOutcome);
            }
        }
        return notifyHotReloadOutcome(HotReloadOutcome.applied(normalized));
    }

    public HotReloadOutcome hotReloadStylesheet(String cssPath, String cssSource) {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            throw new IllegalStateException("Cannot hot reload stylesheet on a destroyed KairoRuntime");
        }
        if (cssPath == null || cssPath.isBlank() || cssSource == null) {
            return notifyHotReloadOutcome(HotReloadOutcome.rejected(String.valueOf(cssPath), "cssPath and CSS source cannot be null or blank", new Diagnostic.Bag()));
        }
        String normalized = normalizeViewPath(cssPath);
        String canonical = canonicalViewKey(normalized);

        KairoCssParser.ParseResult parsedResult = cssParser.parseWithDiagnostics(normalized, cssSource);
        if (parsedResult.diagnostics().hasErrors()) {
            return notifyHotReloadOutcome(HotReloadOutcome.rejected(
                    normalized,
                    firstDiagnosticError(parsedResult.diagnostics()),
                    parsedResult.diagnostics()
            ));
        }

        if (resourceManager != null) {
            resourceManager.invalidateVariants(normalized);
        }

        CssStylesheet parsedSheet = parsedResult.stylesheet();
        hotReloadedStylesheets.put(canonical, parsedSheet);
        hotReloadedStylesheets.put(normalized, parsedSheet);
        layoutEngine.invalidateLeafCache();

        applyStylesheetChangeToMountedState(canonical, parsedSheet, true);
        return notifyHotReloadOutcome(HotReloadOutcome.applied(normalized));
    }

    public HotReloadOutcome hotReloadDeleted(String resourcePath) {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            throw new IllegalStateException("Cannot process deleted resource on a destroyed KairoRuntime");
        }
        if (resourcePath == null || resourcePath.isBlank()) {
            return notifyHotReloadOutcome(HotReloadOutcome.applied("<empty>"));
        }
        String normalized = normalizeViewPath(resourcePath);
        String canonical = canonicalViewKey(normalized);

        if (resourceManager != null) {
            resourceManager.invalidateVariants(normalized);
        }
        parsedDocumentCache.remove(normalized);
        parsedDocumentCache.remove(canonical);
        hotReloadedStylesheets.remove(canonical);
        hotReloadedStylesheets.remove(normalized);
        layoutEngine.invalidateLeafCache();

        XmlHotReloader.ResourceKind kind = XmlHotReloader.classifyResource(normalized);
        if (resourceManager != null) {
            String fallbackText = resolveResourceTextWithFallback(canonical);
            if (fallbackText != null) {
                if (kind == XmlHotReloader.ResourceKind.XML) {
                    return hotReloadXml(normalized, fallbackText);
                }
                if (kind == XmlHotReloader.ResourceKind.STYLESHEET) {
                    return hotReloadStylesheet(normalized, fallbackText);
                }
            }
        }

        if (kind == XmlHotReloader.ResourceKind.STYLESHEET) {
            applyStylesheetChangeToMountedState(canonical, null, false);
        }
        return notifyHotReloadOutcome(HotReloadOutcome.applied(normalized));
    }

    private void applyStylesheetChangeToMountedState(String canonicalCssKey, CssStylesheet parsedSheet, boolean isUpdate) {
        boolean isExplicitBase = baseNavigationStylesheetPath != null
                && canonicalCssKey.equals(canonicalViewKey(baseNavigationStylesheetPath));
        boolean isImportedByBase = isStylesheetImported(rawBaseNavigationStylesheet, baseNavigationStylesheetPath, canonicalCssKey, new HashSet<>());
        boolean isImportedByActiveViews = isStylesheetReferencedByActiveViews(canonicalCssKey);
        boolean shouldReplaceBase = isExplicitBase
                || (isUpdate && parsedSheet != null && !isImportedByBase && !isImportedByActiveViews);

        if (shouldReplaceBase) {
            this.rawBaseNavigationStylesheet = parsedSheet;
            if (baseNavigationStylesheetPath == null) {
                baseNavigationStylesheetPath = canonicalCssKey;
            }
        } else if (!isUpdate && isExplicitBase) {
            this.rawBaseNavigationStylesheet = CssStylesheet.empty();
        }

        CssStylesheet resolvedBase = resolveStylesheetWithImports(
                rawBaseNavigationStylesheet != null ? rawBaseNavigationStylesheet : CssStylesheet.empty(),
                baseNavigationStylesheetPath,
                new HashSet<>()
        );
        if (resolvedBase == null) {
            resolvedBase = CssStylesheet.empty();
        }

        if (runtimeState == RuntimeState.MOUNTED && lifecycleScope.isMounted()) {
            if (defaultNavigationStylesheet == null || navigationHostActive || activeShellViewPath != null || activeRootViewPath != null) {
                this.defaultNavigationStylesheet = resolvedBase;
            } else {
                this.defaultNavigationStylesheet = resolvedBase;
            }

            String rootOrShellPath = activeShellViewPath != null ? activeShellViewPath : activeRootViewPath;
            if (activeRootDocument != null && rootOrShellPath != null) {
                this.stylesheet = resolveEffectiveStylesheet(activeRootDocument, new ViewSource(null, null), rootOrShellPath);
            } else {
                this.stylesheet = resolvedBase;
            }

            for (Map.Entry<String, SlotFragmentMount> entry : new ArrayList<>(activeSlotFragments.entrySet())) {
                SlotFragmentMount cur = entry.getValue();
                CssStylesheet updatedFragSheet = resolveEffectiveStylesheet(
                        cur.document(),
                        new ViewSource(null, null),
                        cur.viewPath()
                );
                if (this.stylesheet != null && updatedFragSheet != null && this.stylesheet != updatedFragSheet) {
                    updatedFragSheet = mergeStylesheets(List.of(this.stylesheet, updatedFragSheet));
                }
                activeSlotFragments.put(entry.getKey(), new SlotFragmentMount(
                        cur.routeName(),
                        cur.viewPath(),
                        cur.document(),
                        updatedFragSheet,
                        cur.model(),
                        cur.modelMetadata()
                ));
            }
            bindingCache.clear();
            recompute();
        } else {
            this.defaultNavigationStylesheet = resolvedBase;
        }
    }

    private boolean isStylesheetReferencedByActiveViews(String canonicalCssKey) {
        if (activeRootDocument != null && isDocumentReferencingStylesheet(activeRootDocument, activeShellViewPath != null ? activeShellViewPath : activeRootViewPath, canonicalCssKey)) {
            return true;
        }
        for (SlotFragmentMount mount : activeSlotFragments.values()) {
            if (isDocumentReferencingStylesheet(mount.document(), mount.viewPath(), canonicalCssKey)) {
                return true;
            }
        }
        return false;
    }

    private boolean isDocumentReferencingStylesheet(IRDocument doc, String viewPath, String canonicalCssKey) {
        if (doc == null || doc.styleImports().isEmpty()) {
            return false;
        }
        String parentDir = parentDirectory(viewPath != null ? normalizeViewPath(viewPath) : "");
        for (String imp : doc.styleImports()) {
            String resolved = resolveImportCandidateKey(imp, parentDir);
            if (canonicalCssKey.equals(resolved)) {
                return true;
            }
            CssStylesheet childSheet = lookupStylesheetForImport(imp, parentDir);
            if (isStylesheetImported(childSheet, resolved, canonicalCssKey, new HashSet<>())) {
                return true;
            }
        }
        return false;
    }

    private boolean isStylesheetImported(CssStylesheet sheet, String sheetPath, String targetCanonical, Set<String> visited) {
        if (sheet == null || sheet.imports().isEmpty() || targetCanonical == null) {
            return false;
        }
        String parentDir = parentDirectory(sheetPath != null ? normalizeViewPath(sheetPath) : "");
        for (String imp : sheet.imports()) {
            String candidateKey = resolveImportCandidateKey(imp, parentDir);
            if (targetCanonical.equals(candidateKey)) {
                return true;
            }
            if (visited.add(candidateKey)) {
                CssStylesheet nested = lookupStylesheetForImport(imp, parentDir);
                if (isStylesheetImported(nested, candidateKey, targetCanonical, visited)) {
                    return true;
                }
            }
        }
        return false;
    }

    private HotReloadOutcome notifyHotReloadOutcome(HotReloadOutcome outcome) {
        for (Consumer<HotReloadOutcome> listener : hotReloadOutcomeListeners) {
            try {
                listener.accept(outcome);
            } catch (RuntimeException ignored) {
                // Keep hot reload pipeline resilient
            }
        }
        return outcome;
    }

    private void invalidateResourceAndCache(String normalized, String canonical, IRDocument parsed, String xml) {
        if (resourceManager != null) {
            resourceManager.invalidateVariants(normalized);
        }
        parsedDocumentCache.put(normalized, new ParsedDocumentEntry(xml, parsed));
        parsedDocumentCache.put(canonical, new ParsedDocumentEntry(xml, parsed));
        if (registeredViews.containsKey(normalized)) {
            ViewSource existing = registeredViews.get(normalized);
            registeredViews.put(normalized, new ViewSource(xml, existing != null ? existing.stylesheet() : null));
        }
        if (registeredViews.containsKey(canonical)) {
            ViewSource existing = registeredViews.get(canonical);
            registeredViews.put(canonical, new ViewSource(xml, existing != null ? existing.stylesheet() : null));
        }
        layoutEngine.invalidateLeafCache();
    }

    private static String canonicalViewKey(String raw) {
        if (raw == null) {
            return "";
        }
        String n = normalizeViewPath(raw);
        if (n.startsWith("kairo/")) {
            return n.substring("kairo/".length());
        }
        return n;
    }

    private static String firstDiagnosticError(Diagnostic.Bag diagnostics) {
        if (diagnostics == null) {
            return "Hot reload validation failed";
        }
        for (Diagnostic d : diagnostics.all()) {
            if (d.severity() == Diagnostic.Severity.ERROR) {
                return d.toString();
            }
        }
        return "Hot reload validation failed";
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

    public long expressionEvaluationCount() {
        return evaluator.evaluationCount();
    }

    public void resetExpressionEvaluationCount() {
        evaluator.resetEvaluationCount();
    }

    public Diagnostic.Bag validate(IRDocument document, Object model) {
        Diagnostic.Bag sem = new SemanticIRValidator().validate(document, registry);
        if (model == null) {
            return sem;
        }
        Diagnostic.Bag combined = new Diagnostic.Bag();
        for (Diagnostic d : sem.all()) {
            combined.add(d);
        }
        Diagnostic.Bag modelDiag = new DeclarativeModelValidator().validate(document, registry, model);
        for (Diagnostic d : modelDiag.all()) {
            boolean duplicate = false;
            for (Diagnostic existing : combined.all()) {
                if (existing.code().equals(d.code())
                        && existing.message().equals(d.message())
                        && Objects.equals(existing.location(), d.location())) {
                    duplicate = true;
                    break;
                }
            }
            if (!duplicate) {
                combined.add(d);
            }
        }
        return combined;
    }

    public void setBaseStylesheetPath(String stylesheetPath) {
        this.baseNavigationStylesheetPath = stylesheetPath != null && !stylesheetPath.trim().isEmpty()
                ? canonicalViewKey(stylesheetPath)
                : null;
    }

    public void mountRoutes(String routesXml, CssStylesheet defaultStylesheet, LayoutConstraints viewport) {
        IRDocument routesDoc = xmlParser.parseDocument("<routes.xml>", routesXml);
        mountRoutes(routesDoc, defaultStylesheet, viewport);
    }

    public void mountRoutes(IRDocument routesDoc, CssStylesheet defaultStylesheet, LayoutConstraints viewport) {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            throw new IllegalStateException("Cannot mount routes on a destroyed KairoRuntime");
        }
        if (routesDoc == null) {
            throw new IllegalArgumentException("routesDoc cannot be null");
        }
        if (!registry.contains("Routes") || !registry.contains("Route")) {
            Router.registerAll(registry);
        }
        Diagnostic.Bag diag = new SemanticIRValidator().validate(routesDoc, registry);
        if (diag.hasErrors()) {
            throw new IllegalStateException(formatDiagnostics("Kairo declarative routes validation failed:", diag));
        }
        Diagnostic.Bag routeErrors = new Diagnostic.Bag();
        navigation.registerRoutes(routesDoc, routeErrors);
        if (routeErrors.hasErrors()) {
            throw new IllegalStateException(formatDiagnostics("Kairo route definition error:", routeErrors));
        }
        this.rawBaseNavigationStylesheet = defaultStylesheet != null ? defaultStylesheet : CssStylesheet.empty();
        this.defaultNavigationStylesheet = resolveStylesheetWithImports(
                this.rawBaseNavigationStylesheet,
                this.baseNavigationStylesheetPath,
                new HashSet<>()
        );
        this.navigationViewport = viewport != null ? viewport : this.navigationViewport;
        this.navigationHostActive = true;
        if (!navigation.startInitial()) {
            throw new IllegalStateException("No initial route could be started from <Routes>");
        }
    }

    public void mountNavigation(String initialRouteOrPath, CssStylesheet defaultStylesheet, LayoutConstraints viewport) {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            throw new IllegalStateException("Cannot mount navigation on a destroyed KairoRuntime");
        }
        this.rawBaseNavigationStylesheet = defaultStylesheet != null ? defaultStylesheet : CssStylesheet.empty();
        this.defaultNavigationStylesheet = resolveStylesheetWithImports(
                this.rawBaseNavigationStylesheet,
                this.baseNavigationStylesheetPath,
                new HashSet<>()
        );
        this.navigationViewport = viewport != null ? viewport : this.navigationViewport;
        this.navigationHostActive = true;
        if (!navigation.start(initialRouteOrPath)) {
            String reason = navigation.lastBlockedReason();
            throw new IllegalStateException(
                    "Failed to start initial navigation target '" + initialRouteOrPath + "'"
                            + (reason != null ? ": " + reason : "")
            );
        }
    }

    public void mountValidated(IRDocument document, CssStylesheet stylesheet, Object model, LayoutConstraints viewport) {
        Diagnostic.Bag diag = validate(document, model);
        if (diag.hasErrors()) {
            throw new IllegalStateException(formatDiagnostics("Kairo declarative validation failed:", diag));
        }
        mount(document, stylesheet, model, viewport);
    }

    private static String formatDiagnostics(String header, Diagnostic.Bag diag) {
        StringBuilder sb = new StringBuilder(header).append('\n');
        for (Diagnostic d : diag.all()) {
            if (d.severity() == Diagnostic.Severity.ERROR) {
                sb.append(d).append('\n');
            }
        }
        return sb.toString();
    }

    public void mount(IRDocument document, CssStylesheet stylesheet, Object model, LayoutConstraints viewport) {
        this.activeRootDocument = document;
        Map<String, ComponentDefinition> defs = document != null ? document.componentDefinitions() : Map.of();
        NodeIR docRoot = document != null ? document.root() : null;
        mountInternal(docRoot, defs, stylesheet, model, viewport);
    }

    public void mount(NodeIR rootIR, CssStylesheet stylesheet, ScreenModel model, LayoutConstraints viewport) {
        this.activeRootDocument = null;
        mountInternal(rootIR, Map.of(), stylesheet, model, viewport);
    }

    public void mount(NodeIR rootIR, CssStylesheet stylesheet, Object model, LayoutConstraints viewport) {
        this.activeRootDocument = null;
        mountInternal(rootIR, Map.of(), stylesheet, model, viewport);
    }

    private void mountInternal(
            NodeIR rootIR,
            Map<String, ComponentDefinition> componentDefinitions,
            CssStylesheet stylesheet,
            Object model,
            LayoutConstraints viewport) {
        ReactiveRuntimeConfig.withEnvironment(this.environment, () ->
                mountInternalCore(rootIR, componentDefinitions, stylesheet, model, viewport));
    }

    private void mountInternalCore(
            NodeIR rootIR,
            Map<String, ComponentDefinition> componentDefinitions,
            CssStylesheet stylesheet,
            Object model,
            LayoutConstraints viewport) {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            throw new IllegalStateException("Cannot mount a destroyed KairoRuntime");
        }
        if (runtimeState != RuntimeState.UNMOUNTED || lifecycleScope.isMounted() || currentTree != null || mountedRootId != null) {
            unmount();
        }
        runtimeState = RuntimeState.MOUNTING;
        if (!mountingFromNavigation) {
            this.activeRootViewPath = null;
        }
        this.rootIR = rootIR;
        this.componentDefinitions = componentDefinitions != null ? componentDefinitions : Map.of();
        this.stylesheet = stylesheet;
        this.model = model;
        this.modelMetadata = UIModelIntrospector.introspect(model);
        this.viewport = viewport;
        if (viewport != null) {
            this.navigationViewport = viewport;
        }
        if (stylesheet != null && !mountingFromNavigation) {
            this.rawBaseNavigationStylesheet = stylesheet;
            this.defaultNavigationStylesheet = resolveStylesheetWithImports(
                    stylesheet,
                    this.baseNavigationStylesheetPath,
                    new HashSet<>()
            );
        }
        if (model instanceof KairoView<?> kv) {
            kv.attachI18n(this.i18n);
            kv.attachOfflineSyncQueue(this.offlineSyncQueue);
            kv.attachThemeBridge(this::activeTheme, this::setTheme);
            if (!mountingFromNavigation) {
                kv.attachNavigationContext(navigation, NavigationArgs.empty());
            }
            kv.ensureInitialized();
        }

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
            notifyFrameListeners();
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
        ReactiveRuntimeConfig.withEnvironment(this.environment, () -> State.transaction(mutations));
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

    public void updateViewport(LayoutConstraints nextViewport) {
        if (runtimeState == RuntimeState.DISPOSED || nextViewport == null) {
            return;
        }
        if (Objects.equals(this.viewport, nextViewport)) {
            return;
        }
        this.viewport = nextViewport;
        this.navigationViewport = nextViewport;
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
        ReactiveRuntimeConfig.withEnvironment(this.environment, this::recomputeCore);
    }

    private void recomputeCore() {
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
        boolean frameCommitted = false;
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
                Map<KairoId, NodeRuntimeContext> prevNodeContexts = new LinkedHashMap<>(nodeContexts);
                Map<KairoId, VirtualListWindow> prevVirtualListWindows = new LinkedHashMap<>(virtualListWindows);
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
                        restoreCommittedFrame(
                                prevNodeIndex,
                                prevParentByNode,
                                prevStyleTraces,
                                prevNodeContexts,
                                prevVirtualListWindows,
                                prevLayoutResult
                        );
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
                frameCommitted = true;
            } while (recomputeQueued);
        } finally {
            recomputeQueued = false;
            if (runtimeState == RuntimeState.RECONCILING) {
                runtimeState = RuntimeState.MOUNTED;
            }
            if (frameCommitted && runtimeState == RuntimeState.MOUNTED) {
                notifyFrameListeners();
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
                unmountActiveDelegates();
                renderer.unmountRoot(mountedRootId);
                mountedRootId = null;
            } else if (currentTree != null) {
                unmountActiveDelegates();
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
            nodeContexts.clear();
            bindingCache.clear();
            layoutEngine.invalidateLeafCache();
            dirtySources.clear();
            disposeSlotSubscriptions();
            disposeOfflineQueueSubscriptions();
            activeShellViewPath = null;
            activeRootViewPath = null;
            activeSlotFragments.clear();
            uiStateEntries.clear();
            uiStateTokenIndex.clear();
            pressedNodeIds.clear();
            scrollOffsets.clear();
            virtualListWindows.clear();
            focusedNodeId = null;
            hoveredNodeId = null;
            componentControllers.clear();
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
        if (navigationSubscription != null) {
            navigationSubscription.dispose();
            navigationSubscription = null;
        }
        this.i18n.removeLocaleListener(this.i18nListener);
        for (int i = 0; i < hotReloaderDetachHooks.size(); i++) {
            try {
                hotReloaderDetachHooks.get(i).run();
            } catch (RuntimeException ignored) {
                // Best-effort cleanup
            }
        }
        hotReloaderDetachHooks.clear();
        unmount();
        navigation.dispose();
        registeredViews.clear();
        parsedDocumentCache.clear();
        hotReloadedStylesheets.clear();
        hotReloadOutcomeListeners.clear();
        viewSourceResolver = null;
        resourceManager = null;
        navigationHostActive = false;
        stableNodeIds.clear();
        scrollOffsets.clear();
        virtualListWindows.clear();
        layoutEngine.invalidateLeafCache();
        styleEngine.clearCaches();
        activeRootDocument = null;
        rootIR = null;
        componentDefinitions = Map.of();
        stylesheet = null;
        model = null;
        modelMetadata = null;
        recomputeQueued = false;
        metricsHistory.clear();
        frameListeners.clear();
        lifecycleScope.onDestroy();
        runtimeState = RuntimeState.DISPOSED;
    }

    private void handleNavigationEvent(Router.NavigationEvent event) {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            return;
        }
        Router.BackStackEntry entry = event.entry();
        if (entry == null) {
            return;
        }
        String viewPath = entry.viewPath();
        if (viewPath == null || viewPath.isBlank()) {
            if (navigationHostActive) {
                throw new IllegalStateException(
                        "Navigation target '" + entry.path() + "' does not declare an XML view path"
                );
            }
            return;
        }
        ViewSource source = resolveViewSource(viewPath);
        if (source == null) {
            if (navigationHostActive) {
                throw new IllegalStateException(
                        "Cannot resolve XML view '" + viewPath + "' for navigation target '" + entry.path() + "'"
                );
            }
            return;
        }

        final long mySequence = ++navigationSequence;

        IRDocument doc = parseDocumentCached(viewPath, source.xml());
        CssStylesheet effectiveSheet = resolveEffectiveStylesheet(doc, source, viewPath);
        Object targetModel = instantiateTargetModel(doc, viewPath);

        if (targetModel instanceof KairoView<?> kv) {
            kv.attachI18n(this.i18n);
            kv.attachOfflineSyncQueue(this.offlineSyncQueue);
            kv.attachThemeBridge(this::activeTheme, this::setTheme);
            kv.attachNavigationContext(navigation, entry.args());
            kv.ensureInitialized();
            kv.notifyOnEnter(entry.args());
        }

        if (mySequence != navigationSequence || runtimeState == RuntimeState.DISPOSED) {
            return;
        }

        String shellViewPath = entry.shellView();
        if (shellViewPath == null || shellViewPath.isBlank()) {
            Transition transition = event.transition() != null ? event.transition() : Transition.none();
            renderer.prepareTransition(
                    transition.type().name(),
                    transition.direction().name(),
                    transition.durationMillis(),
                    event.back()
            );

            boolean prevFlag = this.mountingFromNavigation;
            this.mountingFromNavigation = true;
            this.activeRootViewPath = normalizeViewPath(viewPath);
            try {
                mountValidated(doc, effectiveSheet, targetModel, navigationViewport);
            } finally {
                this.mountingFromNavigation = prevFlag;
            }
            return;
        }

        Diagnostic.Bag fragmentDiag = validate(doc, targetModel);
        if (fragmentDiag.hasErrors()) {
            throw new IllegalStateException(formatDiagnostics("Kairo declarative validation failed:", fragmentDiag));
        }

        String normalizedShellPath = normalizeViewPath(shellViewPath);
        String slotName = (entry.slotName() != null && !entry.slotName().isBlank())
                ? entry.slotName()
                : "content";
        ModelMetadata targetMeta = UIModelIntrospector.introspect(targetModel);
        CssStylesheet fragmentSheet = effectiveSheet;

        if (Objects.equals(normalizedShellPath, activeShellViewPath)
                && runtimeState == RuntimeState.MOUNTED
                && lifecycleScope.isMounted()) {
            if (this.stylesheet != null && fragmentSheet != null && this.stylesheet != fragmentSheet) {
                fragmentSheet = mergeStylesheets(List.of(this.stylesheet, fragmentSheet));
            }
            SlotFragmentMount nextMount = new SlotFragmentMount(
                    entry.routeName(),
                    normalizeViewPath(viewPath),
                    doc,
                    fragmentSheet,
                    targetModel,
                    targetMeta
            );
            Transition transition = event.transition() != null ? event.transition() : Transition.none();
            renderer.prepareTransition(
                    transition.type().name(),
                    transition.direction().name(),
                    transition.durationMillis(),
                    event.back()
            );
            SlotFragmentMount previousMount = activeSlotFragments.put(slotName, nextMount);
            if (previousMount != null && previousMount.model() instanceof KairoView<?> prevKv && prevKv != targetModel) {
                prevKv.notifyOnExit();
            }
            bindingCache.clear();
            refreshSlotSubscriptions();
            if (this.model instanceof KairoView<?> shellKv) {
                shellKv.attachThemeBridge(this::activeTheme, this::setTheme);
                shellKv.attachNavigationContext(navigation, entry.args());
            }
            recompute();
            return;
        }

        ViewSource shellSource = resolveViewSource(shellViewPath);
        if (shellSource == null) {
            if (navigationHostActive) {
                throw new IllegalStateException(
                        "Cannot resolve shell XML view '" + shellViewPath + "' for navigation target '" + entry.path() + "'"
                );
            }
            return;
        }

        IRDocument shellDoc = parseDocumentCached(shellViewPath, shellSource.xml());
        CssStylesheet shellSheet = resolveEffectiveStylesheet(shellDoc, shellSource, shellViewPath);
        Object shellModel = instantiateTargetModel(shellDoc, shellViewPath);
        if (shellModel instanceof KairoView<?> shellKv) {
            shellKv.attachI18n(this.i18n);
            shellKv.attachOfflineSyncQueue(this.offlineSyncQueue);
            shellKv.attachThemeBridge(this::activeTheme, this::setTheme);
            shellKv.attachNavigationContext(navigation, entry.args());
            shellKv.ensureInitialized();
            shellKv.notifyOnEnter(entry.args());
        }

        if (mySequence != navigationSequence || runtimeState == RuntimeState.DISPOSED) {
            return;
        }

        Diagnostic.Bag shellDiag = validate(shellDoc, shellModel);
        if (shellDiag.hasErrors()) {
            throw new IllegalStateException(formatDiagnostics("Kairo declarative validation failed:", shellDiag));
        }

        if (shellSheet != null && fragmentSheet != null && shellSheet != fragmentSheet) {
            fragmentSheet = mergeStylesheets(List.of(shellSheet, fragmentSheet));
        }
        SlotFragmentMount nextMount = new SlotFragmentMount(
                entry.routeName(),
                normalizeViewPath(viewPath),
                doc,
                fragmentSheet,
                targetModel,
                targetMeta
        );

        Transition transition = event.transition() != null ? event.transition() : Transition.none();
        renderer.prepareTransition(
                transition.type().name(),
                transition.direction().name(),
                transition.durationMillis(),
                event.back()
        );

        boolean prevFlag = this.mountingFromNavigation;
        this.mountingFromNavigation = true;
        try {
            if (runtimeState != RuntimeState.UNMOUNTED
                    || lifecycleScope.isMounted()
                    || currentTree != null
                    || mountedRootId != null) {
                unmount();
            }
            this.activeShellViewPath = normalizedShellPath;
            this.activeSlotFragments.clear();
            this.activeSlotFragments.put(slotName, nextMount);
            mount(shellDoc, shellSheet, shellModel, navigationViewport);
        } finally {
            this.mountingFromNavigation = prevFlag;
        }
    }

    private ViewSource resolveViewSource(String viewPath) {
        String normalized = normalizeViewPath(viewPath);
        ViewSource registered = registeredViews.get(normalized);
        if (registered != null) {
            return registered;
        }
        if (viewSourceResolver != null) {
            ViewSource custom = viewSourceResolver.resolve(normalized);
            if (custom != null) {
                return custom;
            }
        }
        if (resourceManager != null) {
            String xml = resolveResourceTextWithFallback(normalized);
            if (xml != null) {
                return new ViewSource(xml, null);
            }
        }
        return null;
    }

    private IRDocument parseDocumentCached(String viewPath, String xml) {
        String key = normalizeViewPath(viewPath);
        ParsedDocumentEntry cached = parsedDocumentCache.get(key);
        if (cached != null && Objects.equals(cached.xml(), xml)) {
            return cached.document();
        }
        IRDocument parsed = xmlParser.parseDocument(viewPath, xml);
        if (parsed != null && !parsed.diagnostics().hasErrors()) {
            parsed = resolveComponentImports(viewPath, parsed, new HashSet<>());
        }
        if (parsed != null && !parsed.diagnostics().hasErrors()) {
            parsedDocumentCache.put(key, new ParsedDocumentEntry(xml, parsed));
        }
        return parsed;
    }

    private HotReloadOutcome refreshMountedImportersIfAffected(String normalizedComponentPath, String canonicalComponentKey) {
        boolean anyRefreshed = false;
        String rootOrShellPath = activeShellViewPath != null ? activeShellViewPath : activeRootViewPath;
        if (rootOrShellPath != null) {
            ViewSource rootSource = resolveViewSource(rootOrShellPath);
            if (rootSource != null && rootSource.xml() != null) {
                IRDocument reParsed = parseDocumentCached(rootOrShellPath, rootSource.xml());
                if (reParsed != null && !reParsed.diagnostics().hasErrors()) {
                    Diagnostic.Bag rootDiag = validate(reParsed, this.model);
                    if (rootDiag.hasErrors()) {
                        return HotReloadOutcome.rejected(normalizedComponentPath, firstDiagnosticError(rootDiag), rootDiag);
                    }
                    this.activeRootDocument = reParsed;
                    this.rootIR = reParsed.root();
                    this.componentDefinitions = reParsed.componentDefinitions();
                    anyRefreshed = true;
                }
            }
        }
        for (Map.Entry<String, SlotFragmentMount> entry : new ArrayList<>(activeSlotFragments.entrySet())) {
            SlotFragmentMount cur = entry.getValue();
            if (cur == null || cur.viewPath() == null) continue;
            ViewSource fragSource = resolveViewSource(cur.viewPath());
            if (fragSource != null && fragSource.xml() != null) {
                IRDocument reParsed = parseDocumentCached(cur.viewPath(), fragSource.xml());
                if (reParsed != null && !reParsed.diagnostics().hasErrors()) {
                    Diagnostic.Bag fragDiag = validate(reParsed, cur.model());
                    if (fragDiag.hasErrors()) {
                        return HotReloadOutcome.rejected(normalizedComponentPath, firstDiagnosticError(fragDiag), fragDiag);
                    }
                    activeSlotFragments.put(entry.getKey(), new SlotFragmentMount(
                            cur.routeName(),
                            cur.viewPath(),
                            reParsed,
                            cur.stylesheet(),
                            cur.model(),
                            cur.modelMetadata()
                    ));
                    anyRefreshed = true;
                }
            }
        }
        if (anyRefreshed) {
            bindingCache.clear();
            recompute();
            return HotReloadOutcome.applied(normalizedComponentPath);
        }
        return null;
    }

    private IRDocument resolveComponentImports(String viewPath, IRDocument document, Set<String> activeAncestors) {
        if (document == null || document.componentImports().isEmpty()) {
            return document;
        }
        String normalizedSelf = normalizeViewPath(viewPath != null ? viewPath : "");
        String canonicalSelf = canonicalViewKey(normalizedSelf);
        String parentDir = parentDirectory(normalizedSelf);
        if (!canonicalSelf.isEmpty()) {
            activeAncestors.add(canonicalSelf);
        }

        Diagnostic.Bag mergedDiagnostics = new Diagnostic.Bag();
        document.diagnostics().all().forEach(mergedDiagnostics::add);
        List<String> mergedStyleImports = new ArrayList<>(document.styleImports());
        Map<String, ComponentDefinition> mergedDefs = new LinkedHashMap<>();

        for (Map.Entry<String, String> imp : document.componentImports().entrySet()) {
            String alias = imp.getKey();
            String rawTarget = imp.getValue();
            if (rawTarget == null || rawTarget.isBlank()) {
                continue;
            }
            if (!rawTarget.toLowerCase(Locale.ROOT).endsWith(".xml")) {
                continue;
            }

            ResolvedComponentSource resolved = resolveImportedXmlSource(rawTarget, parentDir);
            if (resolved == null) {
                SourceLocation loc = document.root() != null
                        ? document.root().sourceLocation()
                        : new SourceLocation(document.sourceFile(), 1, 1);
                mergedDiagnostics.error(
                        "XML_IMPORT_NOT_FOUND",
                        "Cannot resolve imported XML component '" + rawTarget + "'",
                        loc
                );
                continue;
            }

            String impCanonical = canonicalViewKey(resolved.path());
            if (activeAncestors.contains(impCanonical)) {
                continue;
            }
            activeAncestors.add(impCanonical);
            IRDocument impDoc;
            try {
                impDoc = xmlParser.parseDocument(resolved.path(), resolved.source().xml());
                if (impDoc != null && !impDoc.diagnostics().hasErrors() && !impDoc.componentImports().isEmpty()) {
                    impDoc = resolveComponentImports(resolved.path(), impDoc, activeAncestors);
                }
            } finally {
                activeAncestors.remove(impCanonical);
            }
            if (impDoc == null) {
                continue;
            }
            impDoc.diagnostics().all().forEach(mergedDiagnostics::add);
            for (String styleImp : impDoc.styleImports()) {
                if (!mergedStyleImports.contains(styleImp)) {
                    mergedStyleImports.add(styleImp);
                }
            }

            Map<String, ComponentDefinition> impDefs = impDoc.componentDefinitions();
            if (impDefs.containsKey(alias)) {
                mergedDefs.putAll(impDefs);
                mergedDefs.put(alias, impDefs.get(alias));
            } else if (impDefs.size() == 1 && !alias.equals(rawTarget)) {
                ComponentDefinition single = impDefs.values().iterator().next();
                mergedDefs.put(alias, single);
            } else {
                mergedDefs.putAll(impDefs);
            }
        }

        if (!canonicalSelf.isEmpty()) {
            activeAncestors.remove(canonicalSelf);
        }

        mergedDefs.putAll(document.componentDefinitions());
        return new IRDocument(
                document.sourceFile(),
                document.root(),
                mergedStyleImports,
                document.componentImports(),
                mergedDefs,
                mergedDiagnostics
        );
    }

    private record ResolvedComponentSource(String path, ViewSource source) {}

    private ResolvedComponentSource resolveImportedXmlSource(String rawTarget, String parentDir) {
        String normalizedImport = normalizeViewPath(rawTarget);
        if (parentDir != null && !parentDir.isEmpty() && !rawTarget.trim().startsWith("/")) {
            String relativePath = normalizeRelativeViewPath(parentDir, normalizedImport);
            if (!relativePath.isEmpty()) {
                ViewSource relSource = resolveViewSource(relativePath);
                if (relSource != null) {
                    return new ResolvedComponentSource(relativePath, relSource);
                }
            }
        }
        String collapsedDirect = normalizeRelativeViewPath("", normalizedImport);
        ViewSource directSource = resolveViewSource(collapsedDirect);
        if (directSource != null) {
            return new ResolvedComponentSource(collapsedDirect, directSource);
        }
        return null;
    }

    private static String normalizeRelativeViewPath(String baseDir, String rawPath) {
        String combined = (baseDir != null && !baseDir.isEmpty()) ? baseDir + "/" + rawPath : rawPath;
        String[] rawSegments = combined.replace('\\', '/').split("/");
        List<String> stack = new ArrayList<>(rawSegments.length);
        for (String seg : rawSegments) {
            if (seg.isEmpty() || ".".equals(seg)) {
                continue;
            }
            if ("..".equals(seg)) {
                if (!stack.isEmpty()) {
                    stack.remove(stack.size() - 1);
                }
            } else {
                stack.add(seg);
            }
        }
        return String.join("/", stack);
    }

    private String resolveResourceTextWithFallback(String rawPath) {
        var direct = resourceManager.resolveText(rawPath);
        if (direct.isPresent()) {
            return direct.get();
        }
        if (!rawPath.startsWith("kairo/")) {
            var prefixed = resourceManager.resolveText("kairo/" + rawPath);
            if (prefixed.isPresent()) {
                return prefixed.get();
            }
        }
        return null;
    }

    private CssStylesheet resolveEffectiveStylesheet(IRDocument doc, ViewSource source, String viewPath) {
        if (source.stylesheet() != null) {
            return source.stylesheet();
        }
        CssStylesheet base = defaultNavigationStylesheet != null ? defaultNavigationStylesheet : CssStylesheet.empty();
        if (doc == null || doc.styleImports().isEmpty() || resourceManager == null) {
            return base;
        }
        List<CssStylesheet> toMerge = new ArrayList<>();
        toMerge.add(base);
        String parentDir = parentDirectory(viewPath != null ? normalizeViewPath(viewPath) : "");
        Set<String> visited = new HashSet<>();
        for (String styleImport : doc.styleImports()) {
            String candidateKey = resolveImportCandidateKey(styleImport, parentDir);
            CssStylesheet imported = lookupStylesheetForImport(styleImport, parentDir);
            if (imported != null) {
                CssStylesheet expanded = resolveStylesheetWithImports(imported, candidateKey, visited);
                if (expanded != null) {
                    toMerge.add(expanded);
                }
            }
        }
        if (toMerge.size() == 1) {
            return base;
        }
        return mergeStylesheets(toMerge);
    }

    private CssStylesheet resolveStylesheetWithImports(CssStylesheet rootSheet, String sheetPath, Set<String> visited) {
        if (rootSheet == null) {
            return CssStylesheet.empty();
        }
        if (rootSheet.imports().isEmpty()) {
            return rootSheet;
        }
        List<CssStylesheet> ordered = new ArrayList<>();
        String parentDir = parentDirectory(sheetPath != null ? normalizeViewPath(sheetPath) : "");
        for (String imp : rootSheet.imports()) {
            String candidateKey = resolveImportCandidateKey(imp, parentDir);
            if (candidateKey.isEmpty() || !visited.add(candidateKey)) {
                continue;
            }
            CssStylesheet imported = lookupStylesheetForImport(imp, parentDir);
            if (imported != null) {
                ordered.add(resolveStylesheetWithImports(imported, candidateKey, visited));
            }
        }
        if (ordered.isEmpty()) {
            return rootSheet;
        }
        ordered.add(rootSheet);
        return mergeStylesheets(ordered);
    }

    private String resolveImportCandidateKey(String rawImport, String parentDir) {
        if (rawImport == null || rawImport.trim().isEmpty()) {
            return "";
        }
        String normalizedImport = normalizeViewPath(rawImport);
        String canonicalImport = canonicalViewKey(normalizedImport);
        if (hotReloadedStylesheets.containsKey(canonicalImport)) {
            return canonicalImport;
        }
        if (resourceManager != null && resolveResourceTextWithFallback(canonicalImport) != null) {
            return canonicalImport;
        }
        if (parentDir != null && !parentDir.isEmpty()) {
            String relative = canonicalViewKey(normalizeViewPath(parentDir + "/" + normalizedImport));
            if (hotReloadedStylesheets.containsKey(relative)) {
                return relative;
            }
            if (resourceManager != null && resolveResourceTextWithFallback(relative) != null) {
                return relative;
            }
        }
        return canonicalImport;
    }

    private CssStylesheet lookupStylesheetForImport(String rawImport, String parentDir) {
        String normalizedImport = normalizeViewPath(rawImport);
        String canonicalImport = canonicalViewKey(normalizedImport);
        CssStylesheet hot = hotReloadedStylesheets.get(canonicalImport);
        if (hot != null) {
            return hot;
        }
        String relCandidate = (parentDir != null && !parentDir.isEmpty())
                ? canonicalViewKey(normalizeViewPath(parentDir + "/" + normalizedImport))
                : null;
        if (relCandidate != null) {
            CssStylesheet hotRel = hotReloadedStylesheets.get(relCandidate);
            if (hotRel != null) {
                return hotRel;
            }
        }
        if (resourceManager == null) {
            return null;
        }
        String cssText = resolveResourceTextWithFallback(canonicalImport);
        if (cssText == null && relCandidate != null) {
            cssText = resolveResourceTextWithFallback(relCandidate);
        }
        return cssText != null ? cssParser.parse(cssText) : null;
    }

    private static CssStylesheet mergeStylesheets(List<CssStylesheet> sheets) {
        List<String> imports = new ArrayList<>();
        Map<String, String> tokens = new LinkedHashMap<>();
        Map<String, Map<String, String>> namedThemes = new LinkedHashMap<>();
        List<CssStylesheet.Rule> rules = new ArrayList<>();
        for (CssStylesheet sheet : sheets) {
            if (sheet == null) continue;
            imports.addAll(sheet.imports());
            tokens.putAll(sheet.tokens());
            for (Map.Entry<String, Map<String, String>> e : sheet.namedThemes().entrySet()) {
                namedThemes.computeIfAbsent(e.getKey(), ignored -> new LinkedHashMap<>())
                        .putAll(e.getValue());
            }
            rules.addAll(sheet.rules());
        }
        return new CssStylesheet(imports, tokens, namedThemes, rules);
    }

    private Object instantiateTargetModel(IRDocument doc, String viewPath) {
        NodeIR root = doc != null ? doc.root() : null;
        String targetClassName = root != null ? root.properties().get("target") : null;
        return instantiateTargetClass(targetClassName, "view '" + viewPath + "'");
    }

    private Object instantiateTargetClass(String targetClassName, String contextName) {
        if (targetClassName == null || targetClassName.trim().isEmpty()) {
            return new KairoScreen() {};
        }
        String fqcn = targetClassName.trim();
        final Class<?> cls;
        try {
            ClassLoader cl = Thread.currentThread().getContextClassLoader();
            cls = Class.forName(fqcn, true, cl != null ? cl : KairoRuntime.class.getClassLoader());
        } catch (ClassNotFoundException ex) {
            throw new IllegalStateException(
                    "Cannot find target class '" + fqcn + "' declared in " + contextName,
                    ex
            );
        }
        try {
            Constructor<?> ctor = cls.getDeclaredConstructor();
            try {
                ctor.setAccessible(true);
            } catch (RuntimeException ignored) {
                // Android ART / module encapsulation fallback
            }
            return ctor.newInstance();
        } catch (NoSuchMethodException ex) {
            throw new IllegalStateException(
                    "Target class '" + fqcn + "' declared in " + contextName
                            + " must declare a zero-argument constructor",
                    ex
            );
        } catch (InstantiationException | IllegalAccessException ex) {
            throw new IllegalStateException(
                    "Failed to instantiate target class '" + fqcn + "' declared in " + contextName,
                    ex
            );
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause() != null ? ex.getCause() : ex;
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException(
                    "Constructor of target class '" + fqcn + "' failed for " + contextName,
                    cause
            );
        }
    }

    private static String normalizeViewPath(String path) {
        String trimmed = path.trim();
        while (trimmed.startsWith("/")) {
            trimmed = trimmed.substring(1);
        }
        return trimmed;
    }

    private static String parentDirectory(String normalizedPath) {
        int idx = normalizedPath.lastIndexOf('/');
        return idx > 0 ? normalizedPath.substring(0, idx) : "";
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

    public RuntimeMetrics.FrameStatsSummary metricsSummary() {
        return RuntimeMetrics.summarize(metricsHistory);
    }

    public long styleCacheHits() {
        return styleEngine.cacheHits();
    }

    public long layoutLeafCacheHits() {
        return layoutEngine.leafCacheHits();
    }

    public dev.kairo.layout.OverflowPolicy.OverflowInfo overflowInfo(KairoId nodeId) {
        return lastLayoutResult != null ? lastLayoutResult.overflowDetails().get(nodeId) : null;
    }

    public VirtualListWindow virtualListWindow(KairoId listId) {
        return virtualListWindows.get(listId);
    }

    public double scrollOffsetY(KairoId nodeId) {
        return scrollOffsets.getOrDefault(nodeId, ScrollOffset.ZERO).y();
    }

    public List<List<RenderPatch>> patchHistory() {
        return List.copyOf(patchHistory);
    }

    public Object activeModel() {
        return model;
    }

    public Map<String, Object> activeSlotModels() {
        if (activeSlotFragments.isEmpty()) {
            return Map.of();
        }
        Map<String, Object> copy = new LinkedHashMap<>();
        for (Map.Entry<String, SlotFragmentMount> entry : activeSlotFragments.entrySet()) {
            if (entry.getValue() != null && entry.getValue().model() != null) {
                copy.put(entry.getKey(), entry.getValue().model());
            }
        }
        return Collections.unmodifiableMap(copy);
    }

    public Disposable addFrameListener(Runnable listener) {
        Objects.requireNonNull(listener, "listener cannot be null");
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            return () -> {};
        }
        frameListeners.add(listener);
        return () -> frameListeners.remove(listener);
    }

    private void notifyFrameListeners() {
        for (Runnable listener : frameListeners) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
                // DevTools/frame listeners must not break render commits
            }
        }
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    public void dispatchEvent(UIEvent event) {
        ReactiveRuntimeConfig.withEnvironment(this.environment, () -> dispatchEventCore(event));
    }

    @SuppressWarnings({"rawtypes", "unchecked"})
    private void dispatchEventCore(UIEvent event) {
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

        NodeRuntimeContext ctx = nodeContexts.get(target.id());

        if (event instanceof CommonEvents.InputEvent inputEvent) {
            ExpressionEvaluator.WritableBinding writable = resolveTargetWritableBinding(target, ctx, "value");
            ActionBinding onInput = resolveEventBinding(target, ctx, "onInput");
            ActionBinding onChange = resolveEventBinding(target, ctx, "onChange");
            State.transaction(() -> {
                if (writable != null) {
                    twoWayGuard.runFromView(() -> writable.set(inputEvent.value()));
                }
                if (onInput != null) {
                    invokeActionBinding(onInput, inputEvent.value());
                } else if (onChange != null) {
                    invokeActionBinding(onChange, inputEvent.value());
                }
                flushUiStateChangesAfterEvent();
            });
        } else if (event instanceof CommonEvents.ClickEvent) {
            ActionBinding onClick = resolveEventBinding(target, ctx, "onClick");
            if (onClick != null) {
                State.transaction(() -> {
                    invokeActionBinding(onClick, null);
                    flushUiStateChangesAfterEvent();
                });
            }
        } else if (event instanceof CommonEvents.ChangeEvent<?> changeEvent) {
            Object rawNew = changeEvent.newValue();
            String primaryProp = rawNew instanceof Boolean ? "checked" : "value";
            ExpressionEvaluator.WritableBinding writable = resolveTargetWritableBinding(target, ctx, primaryProp);
            if (writable == null) {
                writable = resolveTargetWritableBinding(target, ctx, "value");
            }
            if (writable == null) {
                writable = resolveTargetWritableBinding(target, ctx, "checked");
            }
            ActionBinding onChange = resolveEventBinding(target, ctx, "onChange");
            final ExpressionEvaluator.WritableBinding resolvedWritable = writable;
            State.transaction(() -> {
                if (resolvedWritable != null) {
                    Object currentVal = resolvedWritable.get();
                    Object nextTyped = (currentVal instanceof Boolean || rawNew instanceof Boolean)
                            ? (currentVal instanceof String ? String.valueOf(rawNew) : coerceBoolean(rawNew))
                            : (rawNew == null ? "" : String.valueOf(rawNew));
                    twoWayGuard.runFromView(() -> resolvedWritable.set(nextTyped));
                }
                if (onChange != null) {
                    invokeActionBinding(onChange, rawNew);
                }
                flushUiStateChangesAfterEvent();
            });
        } else if (event instanceof CommonEvents.SubmitEvent) {
            ActionBinding onSubmit = resolveEventBinding(target, ctx, "onSubmit");
            if (onSubmit != null) {
                State.transaction(() -> {
                    invokeActionBinding(onSubmit, null);
                    flushUiStateChangesAfterEvent();
                });
            }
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
        } else if (event instanceof CommonEvents.ScrollEvent scrollEvent) {
            double clampedX = Double.isFinite(scrollEvent.offsetX()) ? Math.max(0.0, scrollEvent.offsetX()) : 0.0;
            double clampedY = Double.isFinite(scrollEvent.offsetY()) ? Math.max(0.0, scrollEvent.offsetY()) : 0.0;
            ScrollOffset prevOffset = scrollOffsets.getOrDefault(target.id(), ScrollOffset.ZERO);
            boolean offsetChanged = Math.abs(prevOffset.x() - clampedX) > 0.1
                    || Math.abs(prevOffset.y() - clampedY) > 0.1;
            if (offsetChanged) {
                scrollOffsets.put(target.id(), new ScrollOffset(clampedX, clampedY));
            }
            ActionBinding onScroll = resolveEventBinding(target, ctx, "onScroll");
            if (onScroll != null) {
                State.transaction(() -> {
                    invokeActionBinding(onScroll, scrollEvent);
                    flushUiStateChangesAfterEvent();
                });
            }
            if (shouldRecomputeVirtualizedWindow(target.id(), clampedY)
                    && runtimeState == RuntimeState.MOUNTED
                    && lifecycleScope.isMounted()) {
                recompute();
            }
        }
    }

    private void flushUiStateChangesAfterEvent() {
        if (syncUiStateSnapshotsIntoDirtySources()) {
            runtimeUiStatePulse.set(runtimeUiStatePulse.peek() + 1L);
        }
    }

    private ExpressionEvaluator.WritableBinding resolveTargetWritableBinding(
            VirtualNode target, NodeRuntimeContext ctx, String property) {
        if (ctx != null && ctx.writableBindings.containsKey(property)) {
            return ctx.writableBindings.get(property);
        }
        String bindExpr = target.props().get("__bind:" + property);
        if (bindExpr != null && model instanceof ScreenModel sm) {
            State<String> legacy = sm.twoWayStringStates().get(bindExpr);
            if (legacy != null) {
                return ExpressionEvaluator.WritableBinding.fromState(legacy);
            }
        }
        return null;
    }

    private ActionBinding resolveEventBinding(VirtualNode target, NodeRuntimeContext ctx, String eventName) {
        if (ctx != null && ctx.eventBindings.containsKey(eventName)) {
            return ctx.eventBindings.get(eventName);
        }
        String raw = target.eventHandlers().get(eventName);
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return new ActionBinding(raw, ExpressionEvaluator.EvaluationScope.forModel(model, this::lookupUiStateToken, i18n, i18nPulse));
    }

    private void invokeActionBinding(ActionBinding binding, Object eventPayload) {
        if (binding == null || binding.actionExpr() == null || binding.actionExpr().isBlank()) {
            return;
        }
        Object actionModel = (binding.scope() != null && binding.scope().model() != null)
                ? binding.scope().model()
                : this.model;
        if (actionModel == null) {
            return;
        }
        ModelMetadata actionMeta = (binding.scope() != null && binding.scope().metadata() != null)
                ? binding.scope().metadata()
                : (actionModel == this.model ? this.modelMetadata : UIModelIntrospector.introspect(actionModel));

        ExprNode ast = ExpressionEvaluator.parseCached(binding.actionExpr());
        if (ast instanceof ExprNode.CallExpr chained
                && chained.target() instanceof ExprNode.CallExpr rootCall
                && rootCall.target() == null
                && "navigate".equals(rootCall.functionName())
                && rootCall.arguments().isEmpty()) {
            invokeBuiltInNavigateChain(chained, binding.scope());
            return;
        }

        String actionName;
        List<Object> explicitArgs;
        if (ast instanceof ExprNode.IdentifierExpr id) {
            actionName = id.name();
            explicitArgs = List.of();
        } else if (ast instanceof ExprNode.CallExpr call && call.target() == null) {
            actionName = call.functionName();
            explicitArgs = new ArrayList<>(call.arguments().size());
            for (ExprNode argNode : call.arguments()) {
                explicitArgs.add(evaluateAstNodeDirect(argNode, binding.scope()));
            }
        } else {
            return;
        }

        if (actionModel instanceof ScreenModel sm) {
            Runnable legacyAction = sm.actions().get(actionName);
            if (legacyAction != null) {
                legacyAction.run();
                return;
            }
        }
        if (actionMeta != null) {
            ModelMetadata.ResolvedAction resolved = actionMeta.resolveAction(actionName);
            if (resolved != null) {
                Object targetObj = resolved.onStateTarget() && actionModel instanceof KairoView<?> kv
                        ? kv.state()
                        : actionModel;
                resolved.metadata().invoke(targetObj, explicitArgs, eventPayload);
                return;
            }
        }
        if (binding.scope() != null && binding.scope().parent() != null) {
            ExpressionEvaluator.EvaluationScope pScope = binding.scope().parent();
            Object parentModel = pScope.model();
            ModelMetadata parentMeta = pScope.metadata();
            if (parentModel != null && parentMeta != null) {
                ModelMetadata.ResolvedAction resolved = parentMeta.resolveAction(actionName);
                if (resolved != null) {
                    Object targetObj = resolved.onStateTarget() && parentModel instanceof KairoView<?> kv
                            ? kv.state()
                            : parentModel;
                    resolved.metadata().invoke(targetObj, explicitArgs, eventPayload);
                    return;
                }
            }
            if (parentModel instanceof ScreenModel sm) {
                Runnable legacyAction = sm.actions().get(actionName);
                if (legacyAction != null) {
                    legacyAction.run();
                    return;
                }
            }
        }
        if ("navigate".equals(actionName) && explicitArgs.size() == 1 && explicitArgs.get(0) != null) {
            navigation.to(String.valueOf(explicitArgs.get(0)));
        } else if ("navigateBack".equals(actionName) && explicitArgs.isEmpty()) {
            navigation.back();
        }
    }

    private void invokeBuiltInNavigateChain(ExprNode.CallExpr call, ExpressionEvaluator.EvaluationScope scope) {
        String method = call.functionName();
        List<Object> args = new ArrayList<>(call.arguments().size());
        for (ExprNode argNode : call.arguments()) {
            args.add(evaluateAstNodeDirect(argNode, scope));
        }
        switch (method) {
            case "to" -> { if (args.size() == 1 && args.get(0) != null) navigation.to(String.valueOf(args.get(0))); }
            case "toView" -> { if (args.size() == 1 && args.get(0) != null) navigation.toView(String.valueOf(args.get(0))); }
            case "replace" -> { if (args.size() == 1 && args.get(0) != null) navigation.replace(String.valueOf(args.get(0))); }
            case "replaceView" -> { if (args.size() == 1 && args.get(0) != null) navigation.replaceView(String.valueOf(args.get(0))); }
            case "clearAndTo" -> { if (args.size() == 1 && args.get(0) != null) navigation.clearAndTo(String.valueOf(args.get(0))); }
            case "clearAndToView" -> { if (args.size() == 1 && args.get(0) != null) navigation.clearAndToView(String.valueOf(args.get(0))); }
            case "back" -> navigation.back();
            case "clear" -> navigation.clear();
            case "popToRoot" -> navigation.popToRoot();
            default -> {}
        }
    }

    private Object evaluateAstNodeDirect(ExprNode node, ExpressionEvaluator.EvaluationScope scope) {
        return evaluator.evaluateAst(node, scope);
    }

    private static Object unwrapDirect(Object val) {
        return val instanceof State<?> s ? s.get() : val;
    }

    private static Boolean coerceBoolean(Object val) {
        if (val instanceof Boolean b) return b;
        return Boolean.parseBoolean(String.valueOf(val));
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

    private void subscribeModelDependencies() {
        disposeSlotSubscriptions();
        uiStateEntries.clear();
        uiStateTokenIndex.clear();
        if (model == null) return;
        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());

        lifecycleScope.ownForMount(runtimeUiStatePulse.subscribeAny(this::onUiStateSyncPulse));
        lifecycleScope.ownForMount(i18nPulse.subscribeAny(() -> onSourceMutated(i18nPulse)));
        subscribeOfflineQueueDependencies();

        subscribeTargetModel(model, modelMetadata, seen, null);
        for (SlotFragmentMount slotMount : activeSlotFragments.values()) {
            subscribeTargetModel(slotMount.model(), slotMount.modelMetadata(), seen, slotDisposables);
        }
    }

    private void subscribeOfflineQueueDependencies() {
        disposeOfflineQueueSubscriptions();
        if (offlineSyncQueue == null || lifecycleScope.isDestroyed()) {
            return;
        }
        offlineQueueDisposables.add(offlineSyncQueue.onlineState().subscribeAny(
                () -> onSourceMutated(offlineSyncQueue.onlineState())));
        offlineQueueDisposables.add(offlineSyncQueue.pendingCountState().subscribeAny(
                () -> onSourceMutated(offlineSyncQueue.pendingCountState())));
        offlineQueueDisposables.add(offlineSyncQueue.deadLetterCountState().subscribeAny(
                () -> onSourceMutated(offlineSyncQueue.deadLetterCountState())));
        offlineQueueDisposables.add(offlineSyncQueue.syncStatusState().subscribeAny(
                () -> onSourceMutated(offlineSyncQueue.syncStatusState())));
        offlineQueueDisposables.add(offlineSyncQueue.lastErrorState().subscribeAny(
                () -> onSourceMutated(offlineSyncQueue.lastErrorState())));
        offlineQueueDisposables.add(offlineSyncQueue.lastSyncedAtState().subscribeAny(
                () -> onSourceMutated(offlineSyncQueue.lastSyncedAtState())));
    }

    private void disposeOfflineQueueSubscriptions() {
        for (int i = 0; i < offlineQueueDisposables.size(); i++) {
            try {
                offlineQueueDisposables.get(i).dispose();
            } catch (RuntimeException ignored) {
                // Best-effort cleanup
            }
        }
        offlineQueueDisposables.clear();
    }

    private void onLocaleChanged() {
        if (runtimeState == RuntimeState.DISPOSED || lifecycleScope.isDestroyed()) {
            return;
        }
        bindingCache.clear();
        layoutEngine.invalidateLeafCache();
        if (lifecycleScope.isMounted()
                && (runtimeState == RuntimeState.MOUNTED || runtimeState == RuntimeState.RECONCILING)) {
            State.transaction(() -> {
                i18nPulse.set(i18nPulse.peek() + 1L);
                onSourceMutated(i18nPulse);
            });
        }
    }

    private void refreshSlotSubscriptions() {
        disposeSlotSubscriptions();
        Set<Object> activeOwners = Collections.newSetFromMap(new IdentityHashMap<>());
        collectModelOwners(this.model, activeOwners);
        for (SlotFragmentMount mount : activeSlotFragments.values()) {
            collectModelOwners(mount.model(), activeOwners);
        }
        uiStateEntries.removeIf(entry -> !activeOwners.contains(entry.owner));
        uiStateTokenIndex.keySet().removeIf(owner -> !activeOwners.contains(owner));

        Set<Object> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        for (SlotFragmentMount slotMount : activeSlotFragments.values()) {
            subscribeTargetModel(slotMount.model(), slotMount.modelMetadata(), seen, slotDisposables);
        }
    }

    private static void collectModelOwners(Object targetObj, Set<Object> owners) {
        if (targetObj == null) {
            return;
        }
        owners.add(targetObj);
        if (targetObj instanceof KairoView<?> kv && kv.state() != null) {
            owners.add(kv.state());
        }
    }

    private void disposeSlotSubscriptions() {
        for (int i = 0; i < slotDisposables.size(); i++) {
            try {
                slotDisposables.get(i).dispose();
            } catch (RuntimeException ignored) {
                // Best-effort cleanup of replaced fragment subscriptions
            }
        }
        slotDisposables.clear();
    }

    private void ownSubscription(Disposable disposable, List<Disposable> targetSlotDisposables) {
        if (disposable == null) {
            return;
        }
        if (targetSlotDisposables != null) {
            targetSlotDisposables.add(disposable);
        } else {
            lifecycleScope.ownForMount(disposable);
        }
    }

    private void subscribeTargetModel(
            Object targetObj,
            ModelMetadata targetMeta,
            Set<Object> seen,
            List<Disposable> targetSlotDisposables) {
        if (targetObj == null) {
            return;
        }
        if (targetObj instanceof KairoView<?> kv) {
            ReactiveSource stateSrc = kv.stateSource();
            if (seen.add(stateSrc)) {
                ownSubscription(stateSrc.subscribeAny(() -> {
                    syncControllerRegistration(kv, seen, targetSlotDisposables);
                    onSourceMutated(stateSrc);
                }), targetSlotDisposables);
            }
            ReactiveSource uiStateSrc = kv.uiStateSource();
            if (seen.add(uiStateSrc)) {
                ownSubscription(uiStateSrc.subscribeAny(this::onUiStateSyncPulse), targetSlotDisposables);
            }
            syncControllerRegistration(kv, seen, targetSlotDisposables);
        }

        if (targetObj instanceof ScreenModel sm) {
            for (Supplier<Object> supplier : sm.exposedBindings().values()) {
                Object obj = supplier.get();
                if (!seen.add(obj)) continue;
                if (obj instanceof ReactiveSource reactive) {
                    ownSubscription(reactive.subscribeAny(() -> onSourceMutated(reactive)), targetSlotDisposables);
                }
            }
            for (State<String> twoWay : sm.twoWayStringStates().values()) {
                if (seen.add(twoWay)) {
                    ownSubscription(twoWay.subscribeAny(() -> onSourceMutated(twoWay)), targetSlotDisposables);
                }
            }
        }

        if (targetMeta != null) {
            registerObjectReactiveAndUiState(targetObj, targetMeta, seen, targetSlotDisposables);
        }
    }

    private void syncControllerRegistration(
            KairoView<?> kv,
            Set<Object> seen,
            List<Disposable> targetSlotDisposables) {
        Object stateObj = kv.state();
        if (stateObj == null) {
            return;
        }
        ModelMetadata stateMeta = UIModelIntrospector.introspect(stateObj);
        registerObjectReactiveAndUiState(stateObj, stateMeta, seen, targetSlotDisposables);
    }

    private void registerObjectReactiveAndUiState(
            Object owner,
            ModelMetadata meta,
            Set<Object> seen,
            List<Disposable> targetSlotDisposables) {
        if (owner == null || meta == null) return;
        for (PropertyMetadata prop : meta.properties().values()) {
            if (prop.reactive()) {
                ReactiveSource rs = prop.readReactiveSource(owner);
                if (rs != null && seen.add(rs)) {
                    ownSubscription(rs.subscribeAny(() -> onSourceMutated(rs)), targetSlotDisposables);
                }
            }
            if (prop.uiState()) {
                Map<String, UiStateToken> ownerTokens =
                        uiStateTokenIndex.computeIfAbsent(owner, ignored -> new LinkedHashMap<>());
                if (!ownerTokens.containsKey(prop.name())) {
                    Object initial = snapshotUiStateValue(prop.readRaw(owner));
                    UiStateEntry entry = new UiStateEntry(owner, prop, initial);
                    uiStateEntries.add(entry);
                    ownerTokens.put(prop.name(), entry.token);
                }
            }
        }
    }

    private ReactiveSource lookupUiStateToken(Object owner, String propertyName) {
        if (owner == null || propertyName == null) {
            return null;
        }
        Map<String, UiStateToken> ownerTokens = uiStateTokenIndex.get(owner);
        return ownerTokens != null ? ownerTokens.get(propertyName) : null;
    }

    private boolean syncUiStateSnapshotsIntoDirtySources() {
        boolean anyChanged = false;
        for (int i = 0; i < uiStateEntries.size(); i++) {
            UiStateEntry entry = uiStateEntries.get(i);
            Object current = entry.property.readRaw(entry.owner);
            if (!Objects.equals(entry.lastSnapshot, current)) {
                entry.lastSnapshot = snapshotUiStateValue(current);
                dirtySources.add(entry.token);
                anyChanged = true;
            }
        }
        return anyChanged;
    }

    private static Object snapshotUiStateValue(Object value) {
        if (value == null) return null;
        if (value instanceof List<?> list) {
            return new ArrayList<>(list);
        }
        if (value instanceof Set<?> set) {
            return new LinkedHashSet<>(set);
        }
        if (value instanceof Map<?, ?> map) {
            return new LinkedHashMap<>(map);
        }
        return value;
    }

    private void onUiStateSyncPulse() {
        syncUiStateSnapshotsIntoDirtySources();
        scheduleCoalescedRecompute();
    }

    private void onSourceMutated(ReactiveSource source) {
        dirtySources.add(source);
        scheduleCoalescedRecompute();
    }

    private void scheduleCoalescedRecompute() {
        State.schedulePostFlush(this, this::recomputeIfDirty);
    }

    private void recomputeIfDirty() {
        if (!dirtySources.isEmpty()
                && lifecycleScope.isMounted()
                && (runtimeState == RuntimeState.MOUNTED || runtimeState == RuntimeState.RECONCILING)) {
            recompute();
        }
    }

    private FrameBuildResult buildAndLayoutFrame() {
        syncUiStateSnapshotsIntoDirtySources();
        long targetGeneration = renderGeneration + 1L;
        Map<KairoId, VirtualNode> nextNodeIndex = new LinkedHashMap<>();
        Map<KairoId, KairoId> nextParentByNode = new LinkedHashMap<>();
        Map<KairoId, StyleResolutionResult> nextStyleTraces = new LinkedHashMap<>();
        Map<KairoId, NodeRuntimeContext> nextNodeContexts = new LinkedHashMap<>();
        Map<KairoId, VirtualListWindow> nextVirtualListWindows = new LinkedHashMap<>();
        List<String> createdIdKeys = new ArrayList<>();
        long[] styleNanosAcc = new long[1];
        Set<ReactiveSource> dirtySnapshot = dirtySources.isEmpty()
                ? Set.of()
                : Collections.newSetFromMap(new IdentityHashMap<>(dirtySources.size()));
        if (!dirtySources.isEmpty()) {
            for (ReactiveSource rs : dirtySources) {
                dirtySnapshot.add(rs);
            }
        }

        ExpressionEvaluator.EvaluationScope rootScope =
                ExpressionEvaluator.EvaluationScope.forModel(model, this::lookupUiStateToken, i18n, i18nPulse);
        Map<String, ActionBinding> emptyRedirects = Map.of();

        VirtualNode built;
        try {
            long buildStart = System.nanoTime();
            built = buildNode(
                    rootIR,
                    rootScope,
                    emptyRedirects,
                    "",
                    null,
                    "root",
                    ComputedStyle.empty(),
                    List.of(),
                    stylesheet,
                    componentDefinitions,
                    targetGeneration,
                    nextNodeIndex,
                    nextParentByNode,
                    nextStyleTraces,
                    nextNodeContexts,
                    nextVirtualListWindows,
                    createdIdKeys,
                    dirtySnapshot,
                    styleNanosAcc
            );
            long buildEnd = System.nanoTime();
            long treeBuildNanos = Math.max(0L, (buildEnd - buildStart) - styleNanosAcc[0]);
            int nodesRebuilt = nextNodeIndex.size();
            if (built == null) {
                renderGeneration = targetGeneration;
                dirtySources.removeAll(dirtySnapshot);
                return new FrameBuildResult(
                        null,
                        nextNodeIndex,
                        nextParentByNode,
                        nextStyleTraces,
                        nextNodeContexts,
                        nextVirtualListWindows,
                        null,
                        treeBuildNanos,
                        styleNanosAcc[0],
                        0L,
                        0L,
                        0L,
                        0L,
                        0L,
                        nodesRebuilt,
                        0,
                        0
                );
            }

            long layoutStart = System.nanoTime();
            LayoutEngine.LayoutNode layoutRoot = toLayoutNode(built);
            LayoutEngine.LayoutResult layoutResult = layoutEngine.compute(layoutRoot, viewport, resolveEffectiveLeafMeasurer());
            applyBounds(built, layoutResult.boundsByNode());
            long layoutNanos = Math.max(0L, System.nanoTime() - layoutStart);
            int layoutNodesProcessed = layoutResult.boundsByNode().size();
            LayoutEngine.LayoutMetrics lm = layoutResult.metrics() != null
                    ? layoutResult.metrics()
                    : LayoutEngine.LayoutMetrics.ZERO;
            renderGeneration = targetGeneration;
            dirtySources.removeAll(dirtySnapshot);
            return new FrameBuildResult(
                    built,
                    nextNodeIndex,
                    nextParentByNode,
                    nextStyleTraces,
                    nextNodeContexts,
                    nextVirtualListWindows,
                    layoutResult,
                    treeBuildNanos,
                    styleNanosAcc[0],
                    layoutNanos,
                    lm.leafMeasureNanos(),
                    lm.measureNanos(),
                    lm.distributeNanos(),
                    lm.overflowNanos(),
                    nodesRebuilt,
                    layoutNodesProcessed,
                    lm.leafMeasureCalls()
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
        nodeContexts.clear();
        nodeContexts.putAll(frame.nodeContexts());
        virtualListWindows.clear();
        if (frame.virtualListWindows() != null) {
            virtualListWindows.putAll(frame.virtualListWindows());
        }
        this.lastLayoutResult = frame.layoutResult();
        return previousActiveIds;
    }

    private void restoreCommittedFrame(
            Map<KairoId, VirtualNode> prevNodeIndex,
            Map<KairoId, KairoId> prevParentByNode,
            Map<KairoId, StyleResolutionResult> prevStyleTraces,
            Map<KairoId, NodeRuntimeContext> prevNodeContexts,
            Map<KairoId, VirtualListWindow> prevVirtualListWindows,
            LayoutEngine.LayoutResult prevLayoutResult) {
        nodeIndex.clear();
        nodeIndex.putAll(prevNodeIndex);
        parentByNode.clear();
        parentByNode.putAll(prevParentByNode);
        styleTraces.clear();
        styleTraces.putAll(prevStyleTraces);
        nodeContexts.clear();
        nodeContexts.putAll(prevNodeContexts);
        virtualListWindows.clear();
        virtualListWindows.putAll(prevVirtualListWindows);
        this.lastLayoutResult = prevLayoutResult;
    }

    private void clearCommittedFrame() {
        nodeIndex.clear();
        parentByNode.clear();
        styleTraces.clear();
        nodeContexts.clear();
        virtualListWindows.clear();
        scrollOffsets.clear();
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
                disposeNodeScope(prevId);
                eventDispatcher.clearListeners(prevId);
            }
        }
        List<String> expiredPrefixes = null;
        boolean hasCachedBindings = !bindingCache.isEmpty();
        var it = stableNodeIds.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, IdentityEntry> mapEntry = it.next();
            IdentityEntry entry = mapEntry.getValue();
            if (entry.lastSeenGeneration != renderGeneration) {
                entry.inactiveFrames++;
                if (entry.inactiveFrames > identityGraceFrames) {
                    scrollOffsets.remove(entry.id);
                    disposeNodeScope(entry.id);
                    eventDispatcher.clearListeners(entry.id);
                    if (hasCachedBindings) {
                        if (expiredPrefixes == null) {
                            expiredPrefixes = new ArrayList<>();
                        }
                        expiredPrefixes.add(mapEntry.getKey() + "::");
                    }
                    it.remove();
                }
            }
        }
        if (expiredPrefixes != null && !bindingCache.isEmpty()) {
            List<String> prefixes = expiredPrefixes;
            bindingCache.keySet().removeIf(k -> {
                for (int i = 0; i < prefixes.size(); i++) {
                    if (k.startsWith(prefixes.get(i))) {
                        return true;
                    }
                }
                return false;
            });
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
                patches,
                frame.leafMeasureNanos(),
                frame.layoutMeasureNanos(),
                frame.layoutDistributeNanos(),
                frame.layoutOverflowNanos(),
                frame.leafMeasureCalls()
        );
        this.lastMetrics = metrics;
        if (this.metricsHistory.size() >= 4096) {
            this.metricsHistory.remove(0);
        }
        this.metricsHistory.add(metrics);
    }

    private VirtualNode buildNode(
            NodeIR ir,
            ExpressionEvaluator.EvaluationScope scope,
            Map<String, ActionBinding> eventRedirects,
            String idNamespace,
            KairoId parentId,
            String pathKey,
            ComputedStyle parentStyle,
            List<StyleEngine.StyleContext> ancestors,
            CssStylesheet activeStylesheet,
            Map<String, ComponentDefinition> activeComponentDefs,
            long targetGeneration,
            Map<KairoId, VirtualNode> targetNodeIndex,
            Map<KairoId, KairoId> targetParentByNode,
            Map<KairoId, StyleResolutionResult> targetStyleTraces,
            Map<KairoId, NodeRuntimeContext> targetNodeContexts,
            Map<KairoId, VirtualListWindow> targetVirtualListWindows,
            List<String> createdIdKeys,
            Set<ReactiveSource> dirtySnapshot,
            long[] styleNanosAcc) {
        if (ir == null || !evaluateConditionDirective(ir, scope, pathKey, dirtySnapshot)) {
            return null;
        }

        // Phase 8: Declarative <component name="..."> instantiation with isolated props, events, and slots
        ComponentDefinition compDef = activeComponentDefs != null ? activeComponentDefs.get(ir.componentType()) : null;
        if (compDef != null && compDef.templateRoot() != null) {
            return buildDeclarativeComponent(
                    ir,
                    compDef,
                    scope,
                    eventRedirects,
                    idNamespace,
                    parentId,
                    pathKey,
                    parentStyle,
                    ancestors,
                    activeStylesheet,
                    activeComponentDefs,
                    targetGeneration,
                    targetNodeIndex,
                    targetParentByNode,
                    targetStyleTraces,
                    targetNodeContexts,
                    targetVirtualListWindows,
                    createdIdKeys,
                    dirtySnapshot,
                    styleNanosAcc
            );
        }

        NodeIR beforeExpand = ir;
        ir = expandIfCustom(ir, scope, 0);
        boolean customExpanded = (ir != beforeExpand);
        if (ir == null || !evaluateConditionDirective(ir, scope, pathKey, dirtySnapshot)) {
            return null;
        }

        StableKey stableKey = resolveStableKey(ir, scope);
        String idKey = stableKey != null
                ? "key:" + idNamespace + ir.componentType() + ":" + stableKey.value()
                : (ir.logicalId() != null
                    ? "id:" + idNamespace + ir.componentType() + ":" + ir.logicalId()
                    : "path:" + idNamespace + ir.componentType() + ":" + pathKey);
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

        ComponentDescriptor componentDesc = registry.findOrNull(ir.componentType());
        Map<String, String> defaultProps = componentDesc != null ? componentDesc.defaultProperties() : Map.of();
        Map<String, String> irProps = ir.properties();
        Map<String, BindingSpec> irBindings = ir.bindings();

        Map<String, String> mutableProps = null;
        if (!defaultProps.isEmpty() || !irProps.isEmpty() || !irBindings.isEmpty()) {
            int estimatedProps = defaultProps.size() + irProps.size() + irBindings.size();
            mutableProps = new LinkedHashMap<>(Math.max(4, estimatedProps * 2));
            if (!defaultProps.isEmpty()) {
                mutableProps.putAll(defaultProps);
            }
            if (!irProps.isEmpty()) {
                mutableProps.putAll(irProps);
                mutableProps.remove("if");
                mutableProps.remove("when");
                mutableProps.remove("for");
                mutableProps.remove("__forVar");
            }
        }

        boolean isListComponent = "List".equals(ir.componentType());
        Object evaluatedListItems = null;

        Map<String, ExpressionEvaluator.WritableBinding> writableBindings = null;
        if (!irBindings.isEmpty()) {
            for (BindingSpec binding : irBindings.values()) {
                String propName = binding.targetProperty();
                if ("if".equals(propName) || "when".equals(propName) || "for".equals(propName)) {
                    continue;
                }
                Object evaluated = evaluateCachedBinding(idKey + "::" + propName, binding.expression(), scope, dirtySnapshot);
                if (isListComponent && "items".equals(propName)) {
                    evaluatedListItems = evaluated;
                    if (evaluated instanceof List<?> list && list.size() > 32) {
                        mutableProps.put(propName, "[list:" + list.size() + "]");
                    } else {
                        mutableProps.put(propName, evaluated == null ? "" : String.valueOf(evaluated));
                    }
                } else {
                    mutableProps.put(propName, evaluated == null ? "" : String.valueOf(evaluated));
                }

                ExpressionEvaluator.WritableBinding resolvedWritable =
                        evaluator.resolveWritableBinding(binding.expression(), scope);
                if (resolvedWritable != null && isTwoWayEligibleProperty(ir.componentType(), propName, binding.twoWay())) {
                    if (writableBindings == null) {
                        writableBindings = new LinkedHashMap<>(4);
                    }
                    writableBindings.put(propName, resolvedWritable);
                }
                if (binding.twoWay()) {
                    mutableProps.put("__bind:" + propName, binding.expression());
                }
            }
        }

        if (mutableProps != null) {
            synchronizeTextAndEnabledProps(ir, mutableProps);
        }

        Map<String, ActionBinding> resolvedEvents = null;
        if (!ir.eventHandlers().isEmpty()) {
            resolvedEvents = new LinkedHashMap<>(Math.max(4, ir.eventHandlers().size() * 2));
            for (Map.Entry<String, String> ev : ir.eventHandlers().entrySet()) {
                String eventName = ev.getKey();
                String handlerExpr = ev.getValue();
                if (eventRedirects != null && eventRedirects.containsKey(handlerExpr)) {
                    ActionBinding redirected = eventRedirects.get(handlerExpr);
                    if (redirected != null) {
                        resolvedEvents.put(eventName, redirected);
                    }
                } else if (eventRedirects == null || eventRedirects.isEmpty() || !handlerExpr.equals(eventName)) {
                    resolvedEvents.put(eventName, new ActionBinding(handlerExpr, scope));
                }
            }
        }
        if (resolvedEvents != null && resolvedEvents.containsKey("onClick")) {
            if (mutableProps == null) {
                mutableProps = new LinkedHashMap<>(2);
            }
            mutableProps.put("__hasClick", "true");
        }
        Map<String, String> props = mutableProps == null || mutableProps.isEmpty()
                ? Map.of()
                : Collections.unmodifiableMap(mutableProps);

        EnumSet<VisualState> mutableStates = null;
        if ("true".equalsIgnoreCase(props.get("disabled")) || "false".equalsIgnoreCase(props.get("enabled"))) {
            mutableStates = EnumSet.of(VisualState.DISABLED);
        }
        if ("true".equalsIgnoreCase(props.get("error"))) {
            if (mutableStates == null) mutableStates = EnumSet.of(VisualState.ERROR);
            else mutableStates.add(VisualState.ERROR);
        }
        if ("true".equalsIgnoreCase(props.get("checked"))) {
            if (mutableStates == null) mutableStates = EnumSet.of(VisualState.CHECKED);
            else mutableStates.add(VisualState.CHECKED);
        }
        if ("true".equalsIgnoreCase(props.get("selected"))) {
            if (mutableStates == null) mutableStates = EnumSet.of(VisualState.SELECTED);
            else mutableStates.add(VisualState.SELECTED);
        }
        if (Objects.equals(focusedNodeId, id)) {
            if (mutableStates == null) mutableStates = EnumSet.of(VisualState.FOCUSED);
            else mutableStates.add(VisualState.FOCUSED);
        }
        if (pressedNodeIds.contains(id)) {
            if (mutableStates == null) mutableStates = EnumSet.of(VisualState.PRESSED);
            else mutableStates.add(VisualState.PRESSED);
        }
        if (Objects.equals(hoveredNodeId, id)) {
            if (mutableStates == null) mutableStates = EnumSet.of(VisualState.HOVER);
            else mutableStates.add(VisualState.HOVER);
        }
        Set<VisualState> states = mutableStates == null
                ? Set.of()
                : Collections.unmodifiableSet(mutableStates);

        long styleStart = System.nanoTime();
        StyleEngine.StyleContext styleCtx = StyleEngine.StyleContext.from(ir, states, ancestors);
        StyleResolutionResult styleResult = styleEngine.resolveWithTrace(
                activeStylesheet,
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

        SlotFragmentMount slotMount = "Slot".equals(ir.componentType())
                ? activeSlotFragments.get(props.getOrDefault("name", "default"))
                : null;
        boolean hasSlotFragment = slotMount != null && slotMount.document() != null && slotMount.document().root() != null;
        boolean hasRawChildren = !ir.children().isEmpty();

        List<VirtualNode> mutableChildren = null;
        if (hasSlotFragment || hasRawChildren) {
            List<StyleEngine.StyleContext> childAncestors = new ArrayList<>(ancestors.size() + 1);
            childAncestors.addAll(ancestors);
            childAncestors.add(styleCtx);

            if (hasSlotFragment) {
                mutableChildren = new ArrayList<>(1);
                String slotName = props.getOrDefault("name", "default");
                String routeKey = slotMount.routeName() != null ? slotMount.routeName() : slotMount.viewPath();
                String fragmentNamespace = idNamespace + "slot:" + slotName + ":" + routeKey + "::";
                String fragmentPathKey = pathKey + "/slot:" + slotName + ":" + routeKey;
                ExpressionEvaluator.EvaluationScope fragmentScope =
                        ExpressionEvaluator.EvaluationScope.forModel(slotMount.model(), this::lookupUiStateToken, i18n, i18nPulse);
                CssStylesheet fragmentSheet = slotMount.stylesheet() != null ? slotMount.stylesheet() : activeStylesheet;
                VirtualNode fragmentNode = buildNode(
                        slotMount.document().root(),
                        fragmentScope,
                        Map.of(),
                        fragmentNamespace,
                        id,
                        fragmentPathKey,
                        style,
                        childAncestors,
                        fragmentSheet,
                        slotMount.document().componentDefinitions(),
                        targetGeneration,
                        targetNodeIndex,
                        targetParentByNode,
                        targetStyleTraces,
                        targetNodeContexts,
                        targetVirtualListWindows,
                        createdIdKeys,
                        dirtySnapshot,
                        styleNanosAcc
                );
                if (fragmentNode != null) {
                    mutableChildren.add(fragmentNode);
                }
            } else {
                String childIdNamespace = customExpanded
                        ? idNamespace + (beforeExpand.logicalId() != null ? beforeExpand.logicalId() : pathKey) + "::"
                        : idNamespace;
                mutableChildren = new ArrayList<>(ir.children().size());
                for (int i = 0; i < ir.children().size(); i++) {
                    NodeIR childIR = ir.children().get(i);
                    if ("Item".equals(childIR.componentType())
                            || childIR.bindings().containsKey("for")
                            || childIR.properties().containsKey("for")) {
                        expandForDirective(
                                childIR,
                                scope,
                                eventRedirects,
                                childIdNamespace,
                                id,
                                ir.componentType(),
                                props,
                                style,
                                pathKey + "/item-" + i,
                                childAncestors,
                                activeStylesheet,
                                activeComponentDefs,
                                targetGeneration,
                                targetNodeIndex,
                                targetParentByNode,
                                targetStyleTraces,
                                targetNodeContexts,
                                targetVirtualListWindows,
                                createdIdKeys,
                                dirtySnapshot,
                                styleNanosAcc,
                                mutableChildren
                        );
                        continue;
                    }
                    if (isListComponent && "template".equals(childIR.componentType())) {
                        expandListTemplate(
                                ir,
                                childIR,
                                evaluatedListItems,
                                scope,
                                eventRedirects,
                                childIdNamespace,
                                id,
                                props,
                                style,
                                pathKey + "/tpl-" + i,
                                childAncestors,
                                activeStylesheet,
                                activeComponentDefs,
                                targetGeneration,
                                targetNodeIndex,
                                targetParentByNode,
                                targetStyleTraces,
                                targetNodeContexts,
                                targetVirtualListWindows,
                                createdIdKeys,
                                dirtySnapshot,
                                styleNanosAcc,
                                mutableChildren
                        );
                        continue;
                    }
                    String childKeyHint = childIR.stableKeyExpr() != null ? childIR.stableKeyExpr() : String.valueOf(i);
                    VirtualNode childNode = buildNode(
                            childIR,
                            scope,
                            eventRedirects,
                            childIdNamespace,
                            id,
                            pathKey + "/" + childKeyHint + ":" + childIR.componentType(),
                            style,
                            childAncestors,
                            activeStylesheet,
                            activeComponentDefs,
                            targetGeneration,
                            targetNodeIndex,
                            targetParentByNode,
                            targetStyleTraces,
                            targetNodeContexts,
                            targetVirtualListWindows,
                            createdIdKeys,
                            dirtySnapshot,
                            styleNanosAcc
                    );
                    if (childNode != null) {
                        mutableChildren.add(childNode);
                    }
                }
            }
        }

        List<VirtualNode> children = (mutableChildren == null || mutableChildren.isEmpty())
                ? List.of()
                : Collections.unmodifiableList(mutableChildren);
        Map<String, String> eventHandlers = ir.eventHandlers().isEmpty() ? Map.of() : ir.eventHandlers();

        VirtualNode node = VirtualNode.ofTrusted(
                id, ir.componentType(), ir.logicalId(), stableKey, props, style, states, eventHandlers, children);
        targetNodeIndex.put(id, node);
        if (parentId != null) {
            targetParentByNode.put(id, parentId);
        }
        targetNodeContexts.put(id, new NodeRuntimeContext(
                writableBindings == null ? Map.of() : Collections.unmodifiableMap(writableBindings),
                resolvedEvents == null ? Map.of() : Collections.unmodifiableMap(resolvedEvents)
        ));
        return node;
    }

    private VirtualNode buildDeclarativeComponent(
            NodeIR invocation,
            ComponentDefinition def,
            ExpressionEvaluator.EvaluationScope callerScope,
            Map<String, ActionBinding> callerEventRedirects,
            String callerIdNamespace,
            KairoId parentId,
            String pathKey,
            ComputedStyle parentStyle,
            List<StyleEngine.StyleContext> ancestors,
            CssStylesheet activeStylesheet,
            Map<String, ComponentDefinition> activeComponentDefs,
            long targetGeneration,
            Map<KairoId, VirtualNode> targetNodeIndex,
            Map<KairoId, KairoId> targetParentByNode,
            Map<KairoId, StyleResolutionResult> targetStyleTraces,
            Map<KairoId, NodeRuntimeContext> targetNodeContexts,
            Map<KairoId, VirtualListWindow> targetVirtualListWindows,
            List<String> createdIdKeys,
            Set<ReactiveSource> dirtySnapshot,
            long[] styleNanosAcc) {
        Map<String, Object> compProps = new LinkedHashMap<>();
        Map<String, ExpressionEvaluator.WritableBinding> compWritables = new LinkedHashMap<>();
        for (Map.Entry<String, String> entry : invocation.properties().entrySet()) {
            compProps.put(entry.getKey(), entry.getValue());
        }
        for (BindingSpec binding : invocation.bindings().values()) {
            String propName = binding.targetProperty();
            if ("if".equals(propName) || "when".equals(propName) || "for".equals(propName)) {
                continue;
            }
            Object evaluated = evaluateCachedBinding(
                    pathKey + "::comp::" + propName, binding.expression(), callerScope, dirtySnapshot);
            compProps.put(propName, evaluated);
            ExpressionEvaluator.WritableBinding wb = evaluator.resolveWritableBinding(binding.expression(), callerScope);
            if (wb != null) {
                compWritables.put(propName, wb);
            }
        }
        ExpressionEvaluator.EvaluationScope compScope;
        if (def.targetClass() != null && !def.targetClass().isBlank()) {
            String instanceKey = pathKey + "::" + def.name();
            Object controller = componentControllers.get(instanceKey);
            if (controller == null) {
                controller = instantiateTargetClass(def.targetClass(), "component '" + def.name() + "'");
                if (controller instanceof KairoView<?> compKv) {
                    compKv.attachI18n(this.i18n);
                    compKv.attachOfflineSyncQueue(this.offlineSyncQueue);
                    compKv.attachThemeBridge(this::activeTheme, this::setTheme);
                    compKv.ensureInitialized();
                }
                componentControllers.put(instanceKey, controller);
                if (lifecycleScope.isMounted() || runtimeState == RuntimeState.MOUNTING) {
                    ModelMetadata ctrlMeta = UIModelIntrospector.introspect(controller);
                    subscribeTargetModel(controller, ctrlMeta, Collections.newSetFromMap(new IdentityHashMap<>()), null);
                }
            }
            compScope = callerScope.childWithModel(controller, compProps, compWritables);
        } else {
            compScope = callerScope.child(compProps, compWritables);
        }

        Map<String, ActionBinding> mergedEventRedirects = new LinkedHashMap<>();
        for (Map.Entry<String, String> ev : invocation.eventHandlers().entrySet()) {
            String val = ev.getValue();
            if (callerEventRedirects != null && callerEventRedirects.containsKey(val)) {
                mergedEventRedirects.put(ev.getKey(), callerEventRedirects.get(val));
            } else {
                mergedEventRedirects.put(ev.getKey(), new ActionBinding(val, callerScope));
            }
        }

        Map<String, NodeIR> slots = SlotProjection.extractSlots(invocation);
        NodeIR projected = SlotProjection.projectSlots(def.templateRoot(), slots);
        if (projected == null) {
            return null;
        }
        List<String> combinedClasses = new ArrayList<>(projected.styleClasses());
        for (String cls : invocation.styleClasses()) {
            if (!combinedClasses.contains(cls)) {
                combinedClasses.add(cls);
            }
        }
        String effectiveId = projected.logicalId() != null ? projected.logicalId() : invocation.logicalId();
        NodeIR normalized = new NodeIR(
                projected.componentType(),
                effectiveId,
                invocation.stableKeyExpr() != null ? invocation.stableKeyExpr() : projected.stableKeyExpr(),
                combinedClasses,
                projected.properties(),
                projected.bindings(),
                projected.eventHandlers(),
                invocation.slotName(),
                projected.children(),
                invocation.sourceLocation()
        );

        String instanceNamespace = callerIdNamespace
                + (invocation.logicalId() != null ? invocation.logicalId() : pathKey)
                + "::";
        return buildNode(
                normalized,
                compScope,
                mergedEventRedirects,
                instanceNamespace,
                parentId,
                pathKey,
                parentStyle,
                ancestors,
                activeStylesheet,
                activeComponentDefs,
                targetGeneration,
                targetNodeIndex,
                targetParentByNode,
                targetStyleTraces,
                targetNodeContexts,
                targetVirtualListWindows,
                createdIdKeys,
                dirtySnapshot,
                styleNanosAcc
        );
    }

    private void expandListTemplate(
            NodeIR listIR,
            NodeIR templateNode,
            Object preEvaluatedItems,
            ExpressionEvaluator.EvaluationScope scope,
            Map<String, ActionBinding> eventRedirects,
            String idNamespace,
            KairoId listId,
            Map<String, String> listProps,
            ComputedStyle listStyle,
            String pathKey,
            List<StyleEngine.StyleContext> ancestors,
            CssStylesheet activeStylesheet,
            Map<String, ComponentDefinition> activeComponentDefs,
            long targetGeneration,
            Map<KairoId, VirtualNode> targetNodeIndex,
            Map<KairoId, KairoId> targetParentByNode,
            Map<KairoId, StyleResolutionResult> targetStyleTraces,
            Map<KairoId, NodeRuntimeContext> targetNodeContexts,
            Map<KairoId, VirtualListWindow> targetVirtualListWindows,
            List<String> createdIdKeys,
            Set<ReactiveSource> dirtySnapshot,
            long[] styleNanosAcc,
            List<VirtualNode> outChildren) {
        if (!evaluateConditionDirective(templateNode, scope, pathKey, dirtySnapshot)) {
            return;
        }
        Object rawItems = preEvaluatedItems;
        if (rawItems == null) {
            BindingSpec itemsBinding = listIR.bindings().get("items");
            String itemsExpr = itemsBinding != null ? itemsBinding.expression() : listIR.properties().get("items");
            if (itemsExpr != null && !itemsExpr.isBlank()) {
                rawItems = evaluator.evaluate(itemsExpr, scope);
            }
        }
        List<?> items = toListView(rawItems);
        if (items.isEmpty()) {
            targetVirtualListWindows.put(
                    listId,
                    computeVirtualListWindow(
                            0,
                            parsePositiveDouble(listProps.get("estimatedItemHeight"), 56.0),
                            0.0,
                            resolveListViewportHeight(listId, listProps, listStyle),
                            parseNonNegativeInt(listProps.get("overscan"), 4)
                    )
            );
            return;
        }
        String keyExpr = listIR.stableKeyExpr() != null ? listIR.stableKeyExpr() : listProps.get("key");
        expandVirtualizedRange(
                items,
                "item",
                keyExpr,
                templateNode,
                true,
                scope,
                eventRedirects,
                idNamespace,
                listId,
                "List",
                listProps,
                listStyle,
                pathKey,
                listStyle,
                ancestors,
                activeStylesheet,
                activeComponentDefs,
                targetGeneration,
                targetNodeIndex,
                targetParentByNode,
                targetStyleTraces,
                targetNodeContexts,
                targetVirtualListWindows,
                createdIdKeys,
                dirtySnapshot,
                styleNanosAcc,
                outChildren
        );
    }

    private void expandForDirective(
            NodeIR directiveNode,
            ExpressionEvaluator.EvaluationScope scope,
            Map<String, ActionBinding> eventRedirects,
            String idNamespace,
            KairoId parentId,
            String parentComponentType,
            Map<String, String> parentProps,
            ComputedStyle parentStyle,
            String pathKey,
            List<StyleEngine.StyleContext> ancestors,
            CssStylesheet activeStylesheet,
            Map<String, ComponentDefinition> activeComponentDefs,
            long targetGeneration,
            Map<KairoId, VirtualNode> targetNodeIndex,
            Map<KairoId, KairoId> targetParentByNode,
            Map<KairoId, StyleResolutionResult> targetStyleTraces,
            Map<KairoId, NodeRuntimeContext> targetNodeContexts,
            Map<KairoId, VirtualListWindow> targetVirtualListWindows,
            List<String> createdIdKeys,
            Set<ReactiveSource> dirtySnapshot,
            long[] styleNanosAcc,
            List<VirtualNode> outChildren) {
        if (!evaluateConditionDirective(directiveNode, scope, pathKey, dirtySnapshot)) {
            return;
        }
        BindingSpec forBinding = directiveNode.bindings().get("for");
        String forExpr = forBinding != null ? forBinding.expression() : directiveNode.properties().get("for");
        if (forExpr == null || forExpr.isBlank()) {
            return;
        }
        Object rawCollection = evaluator.evaluate(forExpr, scope);
        List<?> items = toListView(rawCollection);
        if (items.isEmpty()) {
            if ("List".equals(parentComponentType) && !"false".equalsIgnoreCase(parentProps.get("virtualized"))) {
                targetVirtualListWindows.put(
                        parentId,
                        computeVirtualListWindow(
                                0,
                                parsePositiveDouble(parentProps.get("estimatedItemHeight"), 56.0),
                                0.0,
                                resolveListViewportHeight(parentId, parentProps, parentStyle),
                                parseNonNegativeInt(parentProps.get("overscan"), 4)
                        )
                );
            }
            return;
        }
        String loopVar = directiveNode.properties().getOrDefault("__forVar", "item");
        String keyExpr = directiveNode.stableKeyExpr();
        boolean isItemTag = "Item".equals(directiveNode.componentType());

        expandVirtualizedRange(
                items,
                loopVar,
                keyExpr,
                directiveNode,
                isItemTag,
                scope,
                eventRedirects,
                idNamespace,
                parentId,
                parentComponentType,
                parentProps,
                parentStyle,
                pathKey,
                parentStyle,
                ancestors,
                activeStylesheet,
                activeComponentDefs,
                targetGeneration,
                targetNodeIndex,
                targetParentByNode,
                targetStyleTraces,
                targetNodeContexts,
                targetVirtualListWindows,
                createdIdKeys,
                dirtySnapshot,
                styleNanosAcc,
                outChildren
        );
    }

    private void expandVirtualizedRange(
            List<?> items,
            String loopVar,
            String keyExpr,
            NodeIR directiveNode,
            boolean unwrapChildren,
            ExpressionEvaluator.EvaluationScope scope,
            Map<String, ActionBinding> eventRedirects,
            String idNamespace,
            KairoId parentId,
            String parentComponentType,
            Map<String, String> parentProps,
            ComputedStyle parentStyle,
            String pathKey,
            ComputedStyle inheritedStyle,
            List<StyleEngine.StyleContext> ancestors,
            CssStylesheet activeStylesheet,
            Map<String, ComponentDefinition> activeComponentDefs,
            long targetGeneration,
            Map<KairoId, VirtualNode> targetNodeIndex,
            Map<KairoId, KairoId> targetParentByNode,
            Map<KairoId, StyleResolutionResult> targetStyleTraces,
            Map<KairoId, NodeRuntimeContext> targetNodeContexts,
            Map<KairoId, VirtualListWindow> targetVirtualListWindows,
            List<String> createdIdKeys,
            Set<ReactiveSource> dirtySnapshot,
            long[] styleNanosAcc,
            List<VirtualNode> outChildren) {
        int startIdx = 0;
        int endIdx = items.size() - 1;
        double topSpacerHeight = 0.0;
        double bottomSpacerHeight = 0.0;

        boolean virtualize = "List".equals(parentComponentType)
                && !"false".equalsIgnoreCase(parentProps.get("virtualized"));
        if (virtualize) {
            double estimatedItemHeight = parsePositiveDouble(parentProps.get("estimatedItemHeight"), 56.0);
            int overscan = parseNonNegativeInt(parentProps.get("overscan"), 4);
            double scrollY = scrollOffsets.getOrDefault(parentId, ScrollOffset.ZERO).y();
            double listViewportH = resolveListViewportHeight(parentId, parentProps, parentStyle);
            VirtualListWindow window = computeVirtualListWindow(
                    items.size(),
                    estimatedItemHeight,
                    scrollY,
                    listViewportH,
                    overscan
            );
            targetVirtualListWindows.put(parentId, window);
            startIdx = window.startIndex();
            endIdx = window.endIndex();
            topSpacerHeight = window.topSpacerHeight();
            bottomSpacerHeight = window.bottomSpacerHeight();
        }

        if (topSpacerHeight > 0.0) {
            outChildren.add(buildVirtualListSpacer(
                    "__virtual_spacer_top",
                    topSpacerHeight,
                    idNamespace,
                    parentId,
                    pathKey,
                    targetGeneration,
                    targetNodeIndex,
                    targetParentByNode,
                    targetStyleTraces,
                    targetNodeContexts,
                    createdIdKeys
            ));
        }

        for (int idx = startIdx; idx <= endIdx; idx++) {
            Object item = items.get(idx);
            Map<String, Object> loopLocals = new LinkedHashMap<>(2);
            loopLocals.put(loopVar, item);
            loopLocals.put("index", idx);
            ExpressionEvaluator.EvaluationScope itemScope = scope.child(loopLocals);

            String resolvedKey = resolveLoopItemKey(keyExpr, item, idx, itemScope);

            if (unwrapChildren) {
                for (int c = 0; c < directiveNode.children().size(); c++) {
                    NodeIR templateChild = directiveNode.children().get(c);
                    String childKey = c == 0
                            ? (templateChild.stableKeyExpr() != null ? templateChild.stableKeyExpr() : resolvedKey)
                            : resolvedKey + "#" + c;
                    NodeIR keyedChild = new NodeIR(
                            templateChild.componentType(),
                            templateChild.logicalId(),
                            childKey,
                            templateChild.styleClasses(),
                            templateChild.properties(),
                            templateChild.bindings(),
                            templateChild.eventHandlers(),
                            templateChild.slotName(),
                            templateChild.children(),
                            templateChild.sourceLocation()
                    );
                    VirtualNode built = buildNode(
                            keyedChild,
                            itemScope,
                            eventRedirects,
                            idNamespace,
                            parentId,
                            pathKey + "/k:" + resolvedKey + "/" + c,
                            inheritedStyle,
                            ancestors,
                            activeStylesheet,
                            activeComponentDefs,
                            targetGeneration,
                            targetNodeIndex,
                            targetParentByNode,
                            targetStyleTraces,
                            targetNodeContexts,
                            targetVirtualListWindows,
                            createdIdKeys,
                            dirtySnapshot,
                            styleNanosAcc
                    );
                    if (built != null) {
                        outChildren.add(built);
                    }
                }
            } else {
                Map<String, String> strippedProps = new LinkedHashMap<>(directiveNode.properties());
                strippedProps.remove("for");
                strippedProps.remove("__forVar");
                Map<String, BindingSpec> strippedBindings = new LinkedHashMap<>(directiveNode.bindings());
                strippedBindings.remove("for");
                NodeIR instanceNode = new NodeIR(
                        directiveNode.componentType(),
                        directiveNode.logicalId(),
                        resolvedKey,
                        directiveNode.styleClasses(),
                        strippedProps,
                        strippedBindings,
                        directiveNode.eventHandlers(),
                        directiveNode.slotName(),
                        directiveNode.children(),
                        directiveNode.sourceLocation()
                );
                VirtualNode built = buildNode(
                        instanceNode,
                        itemScope,
                        eventRedirects,
                        idNamespace,
                        parentId,
                        pathKey + "/k:" + resolvedKey,
                        inheritedStyle,
                        ancestors,
                        activeStylesheet,
                        activeComponentDefs,
                        targetGeneration,
                        targetNodeIndex,
                        targetParentByNode,
                        targetStyleTraces,
                        targetNodeContexts,
                        targetVirtualListWindows,
                        createdIdKeys,
                        dirtySnapshot,
                        styleNanosAcc
                );
                if (built != null) {
                    outChildren.add(built);
                }
            }
        }

        if (bottomSpacerHeight > 0.0) {
            outChildren.add(buildVirtualListSpacer(
                    "__virtual_spacer_bottom",
                    bottomSpacerHeight,
                    idNamespace,
                    parentId,
                    pathKey,
                    targetGeneration,
                    targetNodeIndex,
                    targetParentByNode,
                    targetStyleTraces,
                    targetNodeContexts,
                    createdIdKeys
            ));
        }
    }

    private VirtualNode buildVirtualListSpacer(
            String spacerRole,
            double heightPx,
            String idNamespace,
            KairoId parentId,
            String pathKey,
            long targetGeneration,
            Map<KairoId, VirtualNode> targetNodeIndex,
            Map<KairoId, KairoId> targetParentByNode,
            Map<KairoId, StyleResolutionResult> targetStyleTraces,
            Map<KairoId, NodeRuntimeContext> targetNodeContexts,
            List<String> createdIdKeys) {
        String idKey = "key:" + idNamespace + "Box:" + pathKey + "/" + spacerRole;
        IdentityEntry idEntry = stableNodeIds.get(idKey);
        if (idEntry == null) {
            idEntry = new IdentityEntry(KairoId.next(spacerRole), targetGeneration);
            stableNodeIds.put(idKey, idEntry);
            createdIdKeys.add(idKey);
        } else {
            idEntry.lastSeenGeneration = targetGeneration;
            idEntry.inactiveFrames = 0;
        }
        KairoId spacerId = idEntry.id;
        String heightStr = formatPxValue(heightPx);

        Map<String, String> spacerProps = new LinkedHashMap<>();
        spacerProps.put("width", "1");
        spacerProps.put("height", heightStr);
        spacerProps.put("accessibilityHidden", "true");
        spacerProps.put("__virtualSpacer", spacerRole);

        Map<String, String> styleMap = new LinkedHashMap<>();
        styleMap.put("width", "1px");
        styleMap.put("height", heightStr);
        styleMap.put("background", "transparent");
        ComputedStyle spacerStyle = new ComputedStyle(styleMap);

        targetStyleTraces.put(spacerId, new StyleResolutionResult(spacerStyle, List.of(), Map.of(), new Diagnostic.Bag()));
        VirtualNode spacer = new VirtualNode(
                spacerId,
                "Box",
                null,
                StableKey.of(spacerRole),
                spacerProps,
                spacerStyle,
                Set.of(),
                Map.of(),
                List.of()
        );
        targetNodeIndex.put(spacerId, spacer);
        if (parentId != null) {
            targetParentByNode.put(spacerId, parentId);
        }
        targetNodeContexts.put(spacerId, new NodeRuntimeContext(Map.of(), Map.of()));
        return spacer;
    }

    private boolean shouldRecomputeVirtualizedWindow(KairoId listId, double nextScrollY) {
        VirtualListWindow current = virtualListWindows.get(listId);
        if (current == null || current.totalItems() <= 0) {
            return false;
        }
        VirtualNode listNode = nodeIndex.get(listId);
        int overscan = parseNonNegativeInt(listNode != null ? listNode.props().get("overscan") : null, 4);
        double safeItemH = Math.max(
                1.0,
                Double.isFinite(current.estimatedItemHeight()) ? current.estimatedItemHeight() : 56.0
        );
        double safeViewportH = Math.max(
                1.0,
                Double.isFinite(current.viewportHeight()) ? current.viewportHeight() : 844.0
        );
        double totalH = current.totalItems() * safeItemH;
        double maxOffset = Math.max(0.0, totalH - safeViewportH);
        double clampedOffset = Math.max(0.0, Math.min(maxOffset, Double.isFinite(nextScrollY) ? nextScrollY : 0.0));

        int firstVisible = (int) Math.floor(clampedOffset / safeItemH);
        int lastVisible = (int) Math.ceil((clampedOffset + safeViewportH) / safeItemH) - 1;
        lastVisible = Math.max(firstVisible, Math.min(current.totalItems() - 1, lastVisible));

        if (overscan <= 0) {
            return firstVisible < current.startIndex() || lastVisible > current.endIndex();
        }
        boolean needsTopRefill = current.startIndex() > 0 && firstVisible <= current.startIndex();
        boolean needsBottomRefill = current.endIndex() < current.totalItems() - 1 && lastVisible >= current.endIndex();
        return firstVisible < current.startIndex()
                || lastVisible > current.endIndex()
                || needsTopRefill
                || needsBottomRefill;
    }

    private double resolveListViewportHeight(KairoId listId, Map<String, String> props, ComputedStyle style) {
        double rootH = (viewport != null && Double.isFinite(viewport.maxHeight()) && viewport.maxHeight() > 0.0)
                ? viewport.maxHeight()
                : 844.0;
        String[] candidates = new String[] {
                style != null ? style.get("height") : null,
                props != null ? props.get("height") : null,
                props != null ? props.get("viewportHeight") : null,
                style != null ? style.get("max-height") : null,
                props != null ? props.get("maxHeight") : null,
                props != null ? props.get("max-height") : null
        };
        for (String raw : candidates) {
            if (raw == null || raw.isBlank()) {
                continue;
            }
            String trimmed = raw.trim();
            if ("auto".equalsIgnoreCase(trimmed)) {
                continue;
            }
            if ("fill".equalsIgnoreCase(trimmed)) {
                if (lastLayoutResult != null) {
                    LayoutBounds lb = lastLayoutResult.boundsByNode().get(listId);
                    if (lb != null && lb.height() > 0.0) {
                        return lb.height();
                    }
                }
                return rootH;
            }
            if (trimmed.endsWith("%")) {
                try {
                    double pct = Double.parseDouble(trimmed.substring(0, trimmed.length() - 1).trim());
                    if (pct > 0.0) {
                        return rootH * (pct / 100.0);
                    }
                } catch (NumberFormatException ignored) {}
                continue;
            }
            double px = parsePositiveDouble(trimmed.replace("px", "").replace("dp", "").trim(), -1.0);
            if (px > 0.0) {
                return px;
            }
        }
        return rootH;
    }

    private static VirtualListWindow computeVirtualListWindow(
            int totalItems,
            double estimatedItemHeight,
            double scrollOffsetY,
            double viewportHeight,
            int overscanCount) {
        double safeItemH = Math.max(1.0, Double.isFinite(estimatedItemHeight) ? estimatedItemHeight : 56.0);
        double safeViewportH = Math.max(1.0, Double.isFinite(viewportHeight) ? viewportHeight : 844.0);
        if (totalItems <= 0) {
            return new VirtualListWindow(0, -1, 0, safeItemH, 0.0, safeViewportH, 0.0, 0.0, 0.0);
        }
        double safeScrollY = Double.isFinite(scrollOffsetY) ? scrollOffsetY : 0.0;
        double totalH = totalItems * safeItemH;
        double maxOffset = Math.max(0.0, totalH - safeViewportH);
        double clampedOffset = Math.max(0.0, Math.min(maxOffset, safeScrollY));

        int firstVisible = (int) Math.floor(clampedOffset / safeItemH);
        int lastVisible = (int) Math.ceil((clampedOffset + safeViewportH) / safeItemH) - 1;
        int overscan = Math.max(0, overscanCount);

        int start = Math.max(0, firstVisible - overscan);
        int end = Math.min(totalItems - 1, Math.max(start, lastVisible + overscan));

        double topSpacer = start * safeItemH;
        double bottomSpacer = Math.max(0.0, (totalItems - 1 - end) * safeItemH);
        return new VirtualListWindow(
                start,
                end,
                totalItems,
                safeItemH,
                clampedOffset,
                safeViewportH,
                topSpacer,
                bottomSpacer,
                totalH
        );
    }

    private static String formatPxValue(double px) {
        if (Math.abs(px - Math.rint(px)) < 1e-6) {
            return Long.toString(Math.round(px));
        }
        return Double.toString(px);
    }

    private static double parsePositiveDouble(String raw, double fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            double v = Double.parseDouble(raw.trim());
            return (Double.isFinite(v) && v > 0.0) ? v : fallback;
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private static int parseNonNegativeInt(String raw, int fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int v = Integer.parseInt(raw.trim());
            return Math.max(0, v);
        } catch (NumberFormatException ex) {
            return fallback;
        }
    }

    private String resolveLoopItemKey(
            String keyExpr,
            Object item,
            int index,
            ExpressionEvaluator.EvaluationScope itemScope) {
        if (keyExpr == null || keyExpr.isBlank()) {
            return String.valueOf(index);
        }
        String trimmed = keyExpr.trim();
        if (trimmed.startsWith("{{") && trimmed.endsWith("}}") && trimmed.length() >= 4) {
            trimmed = trimmed.substring(2, trimmed.length() - 2).trim();
        } else if (trimmed.startsWith("{") && trimmed.endsWith("}") && trimmed.length() >= 2) {
            trimmed = trimmed.substring(1, trimmed.length() - 1).trim();
        }
        Object directMember = ExpressionEvaluator.readRawProperty(item, trimmed);
        if (directMember != ExpressionEvaluator.PROPERTY_MISSING) {
            Object unwrapped = directMember instanceof State<?> s ? s.get() : directMember;
            if (unwrapped != null) {
                return String.valueOf(unwrapped);
            }
        }
        Object eval = evaluator.evaluate(trimmed, itemScope);
        return (eval == null || "".equals(eval)) ? String.valueOf(index) : String.valueOf(eval);
    }

    private static List<?> toListView(Object raw) {
        if (raw == null) return List.of();
        if (raw instanceof dev.kairo.state.ObservableList<?> ol) {
            return ol.snapshot();
        }
        if (raw instanceof List<?> list) {
            return list;
        }
        if (raw instanceof Iterable<?> it) {
            List<Object> out = new ArrayList<>();
            for (Object elem : it) {
                out.add(elem);
            }
            return out;
        }
        if (raw.getClass().isArray()) {
            int len = Array.getLength(raw);
            List<Object> out = new ArrayList<>(len);
            for (int i = 0; i < len; i++) {
                out.add(Array.get(raw, i));
            }
            return out;
        }
        return List.of();
    }

    private Object evaluateCachedBinding(
            String cacheKey,
            String expression,
            ExpressionEvaluator.EvaluationScope scope,
            Set<ReactiveSource> dirtySnapshot) {
        CachedBinding cached = bindingCache.get(cacheKey);
        if (cached != null && cached.expression().equals(expression) && !cached.readSources().isEmpty()) {
            boolean anySourceDirty = false;
            for (ReactiveSource rs : cached.readSources()) {
                if (dirtySnapshot.contains(rs)) {
                    anySourceDirty = true;
                    break;
                }
            }
            if (!anySourceDirty && !scope.isNested()) {
                return cached.value();
            }
            if (!cached.snapshotDeps().isEmpty()) {
                boolean depsUnchanged = true;
                for (Map.Entry<String, Object> dep : cached.snapshotDeps().entrySet()) {
                    Object curVal = readDependencyPathShallow(dep.getKey(), scope);
                    if (!Objects.equals(dep.getValue(), curVal)) {
                        depsUnchanged = false;
                        break;
                    }
                }
                if (depsUnchanged) {
                    return cached.value();
                }
            }
        }

        Set<ReactiveSource> reads = Collections.newSetFromMap(new IdentityHashMap<>());
        boolean[] uncacheable = new boolean[1];
        Object evaluated = evaluator.evaluateWithObserver(expression, scope, new ExpressionEvaluator.ReadObserver() {
            @Override
            public void onReactiveRead(ReactiveSource source) {
                reads.add(source);
            }

            @Override
            public void onUncacheableRead() {
                uncacheable[0] = true;
            }
        });

        if (!uncacheable[0] && !reads.isEmpty()) {
            Set<String> depPaths = ExpressionDependencyCollector.dependencies(ExpressionEvaluator.parseCached(expression));
            Map<String, Object> snapshots = new LinkedHashMap<>();
            for (String depPath : depPaths) {
                snapshots.put(depPath, readDependencyPathShallow(depPath, scope));
            }
            bindingCache.put(cacheKey, new CachedBinding(expression, reads, snapshots, evaluated));
        }
        return evaluated;
    }

    private Object readDependencyPathShallow(String dottedPath, ExpressionEvaluator.EvaluationScope scope) {
        if (dottedPath == null || dottedPath.isEmpty()) return null;
        String[] parts = dottedPath.split("\\.");
        Object cur = scope.lookupRootRaw(parts[0]);
        cur = unwrapShallow(cur);
        for (int i = 1; i < parts.length && cur != null; i++) {
            cur = ExpressionEvaluator.readRawProperty(cur, parts[i]);
            cur = unwrapShallow(cur);
        }
        return cur;
    }

    private static Object unwrapShallow(Object val) {
        Object cur = val;
        while (cur instanceof State<?> || cur instanceof dev.kairo.state.Derived<?> || cur instanceof Supplier<?>) {
            if (cur instanceof State<?> s) {
                cur = s.get();
            } else if (cur instanceof dev.kairo.state.Derived<?> d) {
                cur = d.get();
            } else if (cur instanceof Supplier<?> sup) {
                cur = sup.get();
            }
        }
        return cur;
    }

    private static boolean isTwoWayEligibleProperty(String componentType, String propName, boolean explicitTwoWay) {
        if (explicitTwoWay) return true;
        if ("value".equals(propName)) {
            return "Input".equals(componentType) || "TextArea".equals(componentType) || "Select".equals(componentType);
        }
        if ("checked".equals(propName)) {
            return "Checkbox".equals(componentType) || "Switch".equals(componentType);
        }
        return false;
    }

    private static void synchronizeTextAndEnabledProps(NodeIR ir, Map<String, String> props) {
        if ("Text".equals(ir.componentType())) {
            boolean hasText = ir.properties().containsKey("text") || ir.bindings().containsKey("text");
            boolean hasValue = ir.properties().containsKey("value") || ir.bindings().containsKey("value");
            if (hasText && !hasValue) {
                props.put("value", props.get("text"));
            } else if (hasValue && !hasText) {
                props.put("text", props.get("value"));
            }
        } else if ("Input".equals(ir.componentType()) || "TextArea".equals(ir.componentType())) {
            boolean hasPlaceholder = ir.properties().containsKey("placeholder") || ir.bindings().containsKey("placeholder");
            boolean hasHint = ir.properties().containsKey("hint") || ir.bindings().containsKey("hint");
            if (hasHint && !hasPlaceholder) {
                props.put("placeholder", props.get("hint"));
            } else if (hasPlaceholder && !hasHint) {
                props.put("hint", props.get("placeholder"));
            }
        }
        boolean hasDisabled = ir.properties().containsKey("disabled") || ir.bindings().containsKey("disabled");
        boolean hasEnabled = ir.properties().containsKey("enabled") || ir.bindings().containsKey("enabled");
        if (hasEnabled && !hasDisabled && props.containsKey("enabled")) {
            boolean isEnabled = !"false".equalsIgnoreCase(props.get("enabled"));
            props.put("disabled", String.valueOf(!isEnabled));
        } else if (hasDisabled && !hasEnabled && props.containsKey("disabled")) {
            boolean isDisabled = "true".equalsIgnoreCase(props.get("disabled"));
            props.put("enabled", String.valueOf(!isDisabled));
        }
    }

    private NodeIR expandIfCustom(NodeIR ir, ExpressionEvaluator.EvaluationScope scope, int depth) {
        if (depth > 16) {
            throw new IllegalStateException("Custom component expansion exceeded max depth (16) for <" + ir.componentType() + ">");
        }
        ComponentRegistry.CustomComponentExpander expander = registry.findExpanderOrNull(ir.componentType());
        if (expander == null) {
            return ir;
        }
        Map<String, String> mergedProps = new LinkedHashMap<>();
        ComponentDescriptor customDesc = registry.findOrNull(ir.componentType());
        if (customDesc != null && !customDesc.defaultProperties().isEmpty()) {
            mergedProps.putAll(customDesc.defaultProperties());
        }
        mergedProps.putAll(ir.properties());
        for (BindingSpec binding : ir.bindings().values()) {
            if (!"if".equals(binding.targetProperty())
                    && !"when".equals(binding.targetProperty())
                    && !"for".equals(binding.targetProperty())) {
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
        NodeIR expanded = expander.expand(normalized, slots);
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
        return expandIfCustom(wrapped, scope, depth + 1);
    }

    private boolean evaluateConditionDirective(
            NodeIR ir,
            ExpressionEvaluator.EvaluationScope scope,
            String pathKey,
            Set<ReactiveSource> dirtySnapshot) {
        BindingSpec condBinding = ir.bindings().get("if");
        if (condBinding == null) condBinding = ir.bindings().get("when");
        if (condBinding != null) {
            return ExpressionEvaluator.asBoolean(
                    evaluateCachedBinding(pathKey + "::cond::" + condBinding.targetProperty(), condBinding.expression(), scope, dirtySnapshot)
            );
        }
        String staticCond = ir.properties().get("if");
        if (staticCond == null) staticCond = ir.properties().get("when");
        if (staticCond != null) {
            return !"false".equalsIgnoreCase(staticCond.trim());
        }
        return true;
    }

    private StableKey resolveStableKey(NodeIR ir, ExpressionEvaluator.EvaluationScope scope) {
        if (ir.stableKeyExpr() == null || ir.stableKeyExpr().isBlank()) return null;
        String expr = ir.stableKeyExpr().trim();
        if (expr.startsWith("{{") && expr.endsWith("}}") && expr.length() >= 4) {
            String inner = expr.substring(2, expr.length() - 2).trim();
            Object resolved = evaluator.evaluate(inner, scope);
            return StableKey.of(String.valueOf(resolved));
        }
        if (expr.startsWith("{") && expr.endsWith("}") && expr.length() >= 2) {
            String inner = expr.substring(1, expr.length() - 1).trim();
            Object resolved = evaluator.evaluate(inner, scope);
            return StableKey.of(String.valueOf(resolved));
        }
        return StableKey.of(expr);
    }

    private LayoutEngine.LayoutNode toLayoutNode(VirtualNode node) {
        ComponentDescriptor descriptor = registry.findOrNull(node.componentType());
        LayoutEngine.Axis axis = LayoutEngine.Axis.VERTICAL;
        if (descriptor != null) {
            axis = switch (descriptor.layoutAxis()) {
                case HORIZONTAL -> LayoutEngine.Axis.HORIZONTAL;
                case OVERLAY -> LayoutEngine.Axis.OVERLAY;
                default -> LayoutEngine.Axis.VERTICAL;
            };
        }

        List<VirtualNode> nodeChildren = node.children();
        if (nodeChildren.isEmpty()) {
            return new LayoutEngine.LayoutNode(
                    node.id(), node.componentType(), axis, node.style(), node.props(), List.of());
        }
        List<LayoutEngine.LayoutNode> children = new ArrayList<>(nodeChildren.size());
        for (int i = 0; i < nodeChildren.size(); i++) {
            children.add(toLayoutNode(nodeChildren.get(i)));
        }
        return new LayoutEngine.LayoutNode(node.id(), node.componentType(), axis, node.style(), node.props(), children);
    }

    private void applyBounds(VirtualNode node, Map<KairoId, LayoutBounds> boundsByNode) {
        node.setBounds(boundsByNode.getOrDefault(node.id(), LayoutBounds.ZERO));
        for (VirtualNode child : node.children()) {
            applyBounds(child, boundsByNode);
        }
    }

    private LayoutEngine.LeafMeasurer resolveEffectiveLeafMeasurer() {
        LayoutEngine.LeafMeasurer base = renderer.leafMeasurer();
        RendererDelegateRegistry reg = this.rendererDelegateRegistry;
        if (reg == null) {
            return base;
        }
        String backend = renderer.capabilities() != null ? renderer.capabilities().backendName() : RendererDelegate.ALL_BACKENDS;
        return (node, constraints) -> {
            RendererDelegate delegate = reg.find(node.componentType(), backend);
            if (delegate != null) {
                LayoutEngine.LeafMeasurer custom = delegate.leafMeasurer();
                if (custom != null) {
                    return custom.measureLeaf(node, constraints);
                }
            }
            return base.measureLeaf(node, constraints);
        };
    }

    private void unmountActiveDelegates() {
        RendererDelegateRegistry reg = this.rendererDelegateRegistry;
        if (reg == null || activeDelegateNodes.isEmpty()) {
            activeDelegateNodes.clear();
            return;
        }
        String backend = renderer.capabilities() != null ? renderer.capabilities().backendName() : RendererDelegate.ALL_BACKENDS;
        for (Map.Entry<KairoId, String> entry : new ArrayList<>(activeDelegateNodes.entrySet())) {
            RendererDelegate delegate = reg.find(entry.getValue(), backend);
            if (delegate != null) {
                delegate.onUnmountNode(entry.getKey(), entry.getValue());
            }
        }
        activeDelegateNodes.clear();
    }

    private void applyPatches(List<RenderPatch> patches) {
        renderer.apply(patches);
        patchHistory.add(patches);
        dispatchDelegatesForPatches(patches);
    }

    private void dispatchDelegatesForPatches(List<RenderPatch> patches) {
        RendererDelegateRegistry reg = this.rendererDelegateRegistry;
        if (reg == null || patches == null || patches.isEmpty()) {
            return;
        }
        String backend = renderer.capabilities() != null ? renderer.capabilities().backendName() : RendererDelegate.ALL_BACKENDS;
        for (int i = 0; i < patches.size(); i++) {
            RenderPatch patch = patches.get(i);
            if (patch instanceof RenderPatch.CreateNode create) {
                RendererDelegate delegate = reg.find(create.componentType(), backend);
                if (delegate != null) {
                    activeDelegateNodes.put(create.id(), create.componentType());
                    delegate.onMountNode(create.id(), create.componentType(), create.props(), create.style());
                }
            } else if (patch instanceof RenderPatch.UpdateProp propPatch) {
                String compType = activeDelegateNodes.get(propPatch.id());
                if (compType != null) {
                    RendererDelegate delegate = reg.find(compType, backend);
                    VirtualNode vNode = nodeIndex.get(propPatch.id());
                    if (delegate != null && vNode != null) {
                        delegate.onUpdateProps(propPatch.id(), compType, vNode.props(), vNode.style());
                    }
                }
            } else if (patch instanceof RenderPatch.UpdateStyle stylePatch) {
                String compType = activeDelegateNodes.get(stylePatch.id());
                if (compType != null) {
                    RendererDelegate delegate = reg.find(compType, backend);
                    VirtualNode vNode = nodeIndex.get(stylePatch.id());
                    if (delegate != null && vNode != null) {
                        delegate.onUpdateProps(stylePatch.id(), compType, vNode.props(), stylePatch.style());
                    }
                }
            } else if (patch instanceof RenderPatch.UpdateBounds boundsPatch) {
                String compType = activeDelegateNodes.get(boundsPatch.id());
                if (compType != null) {
                    RendererDelegate delegate = reg.find(compType, backend);
                    VirtualNode vNode = nodeIndex.get(boundsPatch.id());
                    if (delegate != null) {
                        delegate.onUpdateBounds(
                                boundsPatch.id(),
                                compType,
                                boundsPatch.bounds(),
                                vNode != null ? vNode.props() : Map.of(),
                                vNode != null ? vNode.style() : ComputedStyle.empty()
                        );
                    }
                }
            } else if (patch instanceof RenderPatch.RemoveNode removePatch) {
                String compType = activeDelegateNodes.remove(removePatch.id());
                if (compType != null) {
                    RendererDelegate delegate = reg.find(compType, backend);
                    if (delegate != null) {
                        delegate.onUnmountNode(removePatch.id(), compType);
                    }
                }
            }
        }
    }
}
