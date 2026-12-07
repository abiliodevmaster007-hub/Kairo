package dev.kairo.navigation;

import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.components.api.ComponentDescriptor.ChildrenPolicy;
import dev.kairo.components.api.ComponentDescriptor.LayoutAxisHint;
import dev.kairo.components.api.ComponentDescriptor.SemanticRole;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.Diagnostic;
import dev.kairo.ir.IRDocument;
import dev.kairo.ir.NodeIR;
import dev.kairo.lifecycle.Disposable;
import dev.kairo.state.Derived;
import dev.kairo.state.State;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Platform-independent Router supporting declarative &lt;Routes&gt;/&lt;Route&gt;, named and
 * parameterized path routes, direct XML view navigation, typed NavigationArgs,
 * history="false" entries, navigation guards, and back-stack operations.
 */
public final class Router {
    public record RouteDefinition(
            String name,
            String pattern,
            String viewPath,
            String screenName,
            boolean history,
            Transition transition,
            String shellView,
            String slotName,
            String initialRoute
    ) {
        public RouteDefinition {
            name = normalizeOptional(name);
            pattern = normalizeOptional(pattern);
            viewPath = normalizeOptional(viewPath);
            screenName = normalizeOptional(screenName);
            transition = transition == null ? Transition.none() : transition;
            shellView = normalizeOptional(shellView);
            slotName = normalizeOptional(slotName);
            initialRoute = normalizeOptional(initialRoute);
        }

        public RouteDefinition(
                String name,
                String pattern,
                String viewPath,
                String screenName,
                boolean history,
                Transition transition) {
            this(name, pattern, viewPath, screenName, history, transition, null, null, null);
        }

        public RouteDefinition(String pattern, String screenName) {
            this(null, pattern, null, screenName, true, Transition.none(), null, null, null);
        }

        public static RouteDefinition named(
                String name,
                String viewPath,
                boolean history,
                Transition transition) {
            return new RouteDefinition(name, null, viewPath, null, history, transition, null, null, null);
        }

        public String targetIdentifier() {
            if (name != null) return name;
            if (pattern != null) return pattern;
            if (viewPath != null) return viewPath;
            return screenName;
        }
    }

    public record BackStackEntry(
            String path,
            String screenName,
            Map<String, String> params,
            Map<String, String> queryParams,
            String routeName,
            String viewPath,
            NavigationArgs args,
            boolean history,
            Transition transition,
            String shellView,
            String slotName
    ) {
        public BackStackEntry {
            params = params == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(params));
            queryParams = queryParams == null ? Collections.emptyMap() : Collections.unmodifiableMap(new LinkedHashMap<>(queryParams));
            args = args == null ? NavigationArgs.empty() : args;
            transition = transition == null ? Transition.none() : transition;
            shellView = normalizeOptional(shellView);
            slotName = normalizeOptional(slotName);
        }

        public BackStackEntry(
                String path,
                String screenName,
                Map<String, String> params,
                Map<String, String> queryParams,
                String routeName,
                String viewPath,
                NavigationArgs args,
                boolean history,
                Transition transition) {
            this(path, screenName, params, queryParams, routeName, viewPath, args, history, transition, null, null);
        }

        public BackStackEntry(String path, String screenName, Map<String, String> params) {
            this(path, screenName, params, Map.of(), null, null, NavigationArgs.empty().withFallbackParams(params, Map.of()), true, Transition.none(), null, null);
        }

        public BackStackEntry(
                String path,
                String screenName,
                Map<String, String> params,
                Map<String, String> queryParams) {
            this(path, screenName, params, queryParams, null, null, NavigationArgs.empty().withFallbackParams(params, queryParams), true, Transition.none(), null, null);
        }
    }

    public record NavigationEvent(
            NavigationRequest.Action action,
            BackStackEntry entry,
            Transition transition,
            boolean back
    ) {}

    @FunctionalInterface
    public interface NavigationListener {
        void onNavigation(NavigationEvent event);
    }

    public sealed interface GuardDecision {
        record Allow() implements GuardDecision {}
        record Redirect(String targetPath) implements GuardDecision {}
        record Block(String reason) implements GuardDecision {}
    }

    @FunctionalInterface
    public interface RouteGuard {
        GuardDecision evaluate(BackStackEntry destination);
    }

    private static final int MAX_REDIRECT_HOPS = 8;

    private final List<RouteDefinition> routes = new ArrayList<>();
    private final List<RouteGuard> guards = new ArrayList<>();
    private final CopyOnWriteArrayList<NavigationListener> navigationListeners = new CopyOnWriteArrayList<>();
    private final Deque<BackStackEntry> stack = new ArrayDeque<>();
    private final Map<BackStackEntry, Map<String, Object>> entrySavedState = new IdentityHashMap<>();
    private final State<BackStackEntry> current = State.of(null);
    private final State<Integer> stackDepth = State.of(0);
    private final State<Boolean> currentInHistory = State.of(false);
    public final Derived<Boolean> canGoBack = Derived.derive(
            () -> current.get() != null && (Boolean.TRUE.equals(currentInHistory.get()) ? stackDepth.get() > 1 : stackDepth.get() >= 1)
    );
    private BackStackEntry activeEntry;
    private String initialRouteTarget;
    private String lastBlockedReason;

    public void registerRoute(String pattern, String screenName) {
        if (pattern == null || pattern.trim().isEmpty()) {
            throw new IllegalArgumentException("Route pattern cannot be null or blank");
        }
        if (screenName == null || screenName.trim().isEmpty()) {
            throw new IllegalArgumentException("Route screenName cannot be null or blank");
        }
        registerRoute(new RouteDefinition(null, pattern.trim(), null, screenName.trim(), true, Transition.none()));
    }

    public void registerNamedRoute(String name, String viewPath) {
        registerNamedRoute(name, viewPath, true, Transition.none());
    }

    public void registerNamedRoute(String name, String viewPath, boolean history, Transition transition) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Route name cannot be null or blank");
        }
        if (viewPath == null || viewPath.trim().isEmpty()) {
            throw new IllegalArgumentException("Route viewPath cannot be null or blank");
        }
        registerRoute(RouteDefinition.named(name.trim(), viewPath.trim(), history, transition));
    }

    public void registerRoute(RouteDefinition definition) {
        if (definition == null) {
            throw new IllegalArgumentException("RouteDefinition cannot be null");
        }
        if (definition.name() == null && definition.pattern() == null) {
            throw new IllegalArgumentException("RouteDefinition must define a 'name' or 'pattern'");
        }
        if (definition.viewPath() == null && definition.screenName() == null) {
            throw new IllegalArgumentException("RouteDefinition must define a 'viewPath' or 'screenName'");
        }
        routes.add(definition);
        if (initialRouteTarget == null) {
            initialRouteTarget = definition.targetIdentifier();
        }
    }

    public List<RouteDefinition> registerRoutes(IRDocument document) {
        return registerRoutes(document, null);
    }

    public List<RouteDefinition> registerRoutes(IRDocument document, Diagnostic.Bag diagnostics) {
        if (document == null || document.root() == null) {
            return List.of();
        }
        return registerRoutes(document.root(), diagnostics);
    }

    public List<RouteDefinition> registerRoutes(NodeIR routesNode) {
        return registerRoutes(routesNode, null);
    }

    public List<RouteDefinition> registerRoutes(NodeIR routesNode, Diagnostic.Bag diagnostics) {
        if (routesNode == null) {
            return List.of();
        }
        if (!"Routes".equals(routesNode.componentType())) {
            for (NodeIR child : routesNode.children()) {
                if ("Routes".equals(child.componentType())) {
                    return registerRoutes(child, diagnostics);
                }
            }
            return List.of();
        }
        String explicitInitial = firstNonBlank(
                routesNode.properties().get("initial"),
                routesNode.properties().get("initialRoute"),
                routesNode.properties().get("initialPath")
        );
        if (explicitInitial != null) {
            this.initialRouteTarget = explicitInitial;
        }
        List<RouteDefinition> registered = new ArrayList<>();
        registerRouteChildren(routesNode.children(), null, null, registered, diagnostics);
        return Collections.unmodifiableList(registered);
    }

    private void registerRouteChildren(
            List<NodeIR> children,
            String inheritedShell,
            String inheritedSlot,
            List<RouteDefinition> registered,
            Diagnostic.Bag diagnostics) {
        for (NodeIR child : children) {
            if (!"Route".equals(child.componentType())) {
                continue;
            }
            String name = normalizeOptional(child.properties().get("name"));
            String view = normalizeOptional(child.properties().get("view"));
            String pattern = normalizeOptional(child.properties().get("path"));
            String screen = normalizeOptional(child.properties().get("screen"));
            String shell = firstNonBlank(child.properties().get("shell"), inheritedShell);
            String slot = firstNonBlank(child.properties().get("slot"), inheritedSlot);
            String childInitial = firstNonBlank(
                    child.properties().get("initialRoute"),
                    child.properties().get("initial")
            );
            String historyRaw = child.properties().get("history");
            boolean history = historyRaw == null || !"false".equalsIgnoreCase(historyRaw.trim());
            Transition transition = Transition.fromName(child.properties().get("transition"));
            boolean isInitial = "true".equalsIgnoreCase(child.properties().get("initial"));

            if (name == null && pattern == null) {
                if (diagnostics != null) {
                    diagnostics.error("NAV_ROUTE_MISSING_ID", "<Route> requires 'name' or 'path'", child.sourceLocation());
                    continue;
                }
                throw new IllegalArgumentException("<Route> requires 'name' or 'path'");
            }
            if (view == null && screen == null) {
                if (diagnostics != null) {
                    diagnostics.error("NAV_ROUTE_MISSING_TARGET", "<Route> requires 'view' or 'screen'", child.sourceLocation());
                    continue;
                }
                throw new IllegalArgumentException("<Route> requires 'view' or 'screen'");
            }

            boolean hasNestedRoutes = false;
            for (NodeIR nested : child.children()) {
                if ("Route".equals(nested.componentType())) {
                    hasNestedRoutes = true;
                    break;
                }
            }
            if (hasNestedRoutes && childInitial == null) {
                for (NodeIR nested : child.children()) {
                    if ("Route".equals(nested.componentType())) {
                        childInitial = firstNonBlank(
                                nested.properties().get("name"),
                                nested.properties().get("path")
                        );
                        if (childInitial != null) break;
                    }
                }
            }

            RouteDefinition def = new RouteDefinition(
                    name, pattern, view, screen, history, transition,
                    shell, slot != null ? slot : (shell != null ? "content" : null),
                    hasNestedRoutes ? childInitial : null
            );
            registerRoute(def);
            registered.add(def);
            if (isInitial) {
                this.initialRouteTarget = def.targetIdentifier();
            }

            if (hasNestedRoutes) {
                String nextShell = view != null ? view : shell;
                String nextSlot = slot != null ? slot : "content";
                registerRouteChildren(child.children(), nextShell, nextSlot, registered, diagnostics);
            }
        }
    }

    public List<RouteDefinition> routes() {
        return Collections.unmodifiableList(new ArrayList<>(routes));
    }

    public String initialRouteTarget() {
        return initialRouteTarget;
    }

    public void setInitialRouteTarget(String target) {
        this.initialRouteTarget = normalizeOptional(target);
    }

    public Disposable addNavigationListener(NavigationListener listener) {
        if (listener == null) {
            return () -> {};
        }
        navigationListeners.add(listener);
        return () -> navigationListeners.remove(listener);
    }

    public void addGuard(RouteGuard guard) {
        if (guard != null) {
            guards.add(guard);
        }
    }

    public State<BackStackEntry> current() {
        return current;
    }

    public String lastBlockedReason() {
        return lastBlockedReason;
    }

    public List<BackStackEntry> backStack() {
        return Collections.unmodifiableList(new ArrayList<>(stack));
    }

    public boolean navigate(String path) {
        return to(path, NavigationArgs.empty(), null);
    }

    public boolean startInitial() {
        if (initialRouteTarget == null) {
            return false;
        }
        return start(initialRouteTarget, NavigationArgs.empty(), null);
    }

    public boolean start(String routeOrPath, NavigationArgs args, Transition transitionOverride) {
        Optional<BackStackEntry> resolved = resolveRouteWithGuards(routeOrPath, args, transitionOverride, 0);
        if (!resolved.isPresent()) return false;
        BackStackEntry entry = resolved.get();
        State.transaction(() -> {
            stack.clear();
            entrySavedState.clear();
            if (entry.history()) {
                stack.push(entry);
            }
            activeEntry = entry;
            currentInHistory.set(entry.history());
            stackDepth.set(stack.size());
            current.set(entry);
        });
        notifyListeners(new NavigationEvent(NavigationRequest.Action.START, entry, entry.transition(), false));
        return true;
    }

    public boolean to(String routeOrPath, NavigationArgs args, Transition transitionOverride) {
        Optional<BackStackEntry> resolved = resolveRouteWithGuards(routeOrPath, args, transitionOverride, 0);
        if (!resolved.isPresent()) return false;
        BackStackEntry entry = resolved.get();
        State.transaction(() -> {
            if (entry.history()) {
                stack.push(entry);
            }
            activeEntry = entry;
            currentInHistory.set(entry.history());
            stackDepth.set(stack.size());
            current.set(entry);
        });
        notifyListeners(new NavigationEvent(NavigationRequest.Action.TO, entry, entry.transition(), false));
        return true;
    }

    public boolean toView(String xmlViewPath, NavigationArgs args, Transition transitionOverride) {
        Optional<BackStackEntry> resolved = resolveViewWithGuards(xmlViewPath, args, transitionOverride, 0);
        if (!resolved.isPresent()) return false;
        BackStackEntry entry = resolved.get();
        State.transaction(() -> {
            if (entry.history()) {
                stack.push(entry);
            }
            activeEntry = entry;
            currentInHistory.set(entry.history());
            stackDepth.set(stack.size());
            current.set(entry);
        });
        notifyListeners(new NavigationEvent(NavigationRequest.Action.TO_VIEW, entry, entry.transition(), false));
        return true;
    }

    public boolean replace(String path) {
        return replace(path, NavigationArgs.empty(), null);
    }

    public boolean replace(String routeOrPath, NavigationArgs args, Transition transitionOverride) {
        Optional<BackStackEntry> resolved = resolveRouteWithGuards(routeOrPath, args, transitionOverride, 0);
        if (!resolved.isPresent()) return false;
        BackStackEntry entry = resolved.get();
        State.transaction(() -> {
            BackStackEntry previous = activeEntry;
            if (!stack.isEmpty() && (previous == null || previous.history())) {
                BackStackEntry popped = stack.pop();
                entrySavedState.remove(popped);
            }
            if (entry.history()) {
                stack.push(entry);
            }
            activeEntry = entry;
            currentInHistory.set(entry.history());
            stackDepth.set(stack.size());
            current.set(entry);
        });
        notifyListeners(new NavigationEvent(NavigationRequest.Action.REPLACE, entry, entry.transition(), false));
        return true;
    }

    public boolean replaceView(String xmlViewPath, NavigationArgs args, Transition transitionOverride) {
        Optional<BackStackEntry> resolved = resolveViewWithGuards(xmlViewPath, args, transitionOverride, 0);
        if (!resolved.isPresent()) return false;
        BackStackEntry entry = resolved.get();
        State.transaction(() -> {
            BackStackEntry previous = activeEntry;
            if (!stack.isEmpty() && (previous == null || previous.history())) {
                BackStackEntry popped = stack.pop();
                entrySavedState.remove(popped);
            }
            if (entry.history()) {
                stack.push(entry);
            }
            activeEntry = entry;
            currentInHistory.set(entry.history());
            stackDepth.set(stack.size());
            current.set(entry);
        });
        notifyListeners(new NavigationEvent(NavigationRequest.Action.REPLACE, entry, entry.transition(), false));
        return true;
    }

    /**
     * Clears previous navigation history while keeping the currently active View visible
     * as the new initial root without triggering re-entry lifecycle hooks.
     */
    public void clearHistoryKeepingCurrent() {
        State.transaction(() -> {
            BackStackEntry active = activeEntry;
            Map<String, Object> activeSaved = active != null ? entrySavedState.get(active) : null;
            stack.clear();
            entrySavedState.clear();
            if (active != null && active.history()) {
                stack.push(active);
                if (activeSaved != null) {
                    entrySavedState.put(active, activeSaved);
                }
                currentInHistory.set(true);
            } else {
                currentInHistory.set(false);
            }
            stackDepth.set(stack.size());
        });
    }

    public boolean navigateAndClearStack(String path) {
        return clearAndTo(path, NavigationArgs.empty(), null);
    }

    public boolean clearAndTo(String routeOrPath, NavigationArgs args, Transition transitionOverride) {
        Optional<BackStackEntry> resolved = resolveRouteWithGuards(routeOrPath, args, transitionOverride, 0);
        if (!resolved.isPresent()) return false;
        BackStackEntry entry = resolved.get();
        State.transaction(() -> {
            stack.clear();
            entrySavedState.clear();
            if (entry.history()) {
                stack.push(entry);
            }
            activeEntry = entry;
            currentInHistory.set(entry.history());
            stackDepth.set(stack.size());
            current.set(entry);
        });
        notifyListeners(new NavigationEvent(NavigationRequest.Action.CLEAR_AND_TO, entry, entry.transition(), false));
        return true;
    }

    public boolean clearAndToView(String xmlViewPath, NavigationArgs args, Transition transitionOverride) {
        Optional<BackStackEntry> resolved = resolveViewWithGuards(xmlViewPath, args, transitionOverride, 0);
        if (!resolved.isPresent()) return false;
        BackStackEntry entry = resolved.get();
        State.transaction(() -> {
            stack.clear();
            entrySavedState.clear();
            if (entry.history()) {
                stack.push(entry);
            }
            activeEntry = entry;
            currentInHistory.set(entry.history());
            stackDepth.set(stack.size());
            current.set(entry);
        });
        notifyListeners(new NavigationEvent(NavigationRequest.Action.CLEAR_AND_TO, entry, entry.transition(), false));
        return true;
    }

    public boolean back() {
        BackStackEntry leaving = activeEntry;
        if (leaving == null) {
            return false;
        }
        boolean leavingInHistory = leaving.history();
        if (leavingInHistory) {
            if (stack.size() <= 1) {
                return false;
            }
        } else {
            if (stack.isEmpty()) {
                return false;
            }
        }
        BackStackEntry[] targetHolder = new BackStackEntry[1];
        State.transaction(() -> {
            if (leavingInHistory && !stack.isEmpty()) {
                BackStackEntry popped = stack.pop();
                entrySavedState.remove(popped);
            }
            BackStackEntry target = stack.peek();
            targetHolder[0] = target;
            activeEntry = target;
            currentInHistory.set(target != null && target.history());
            stackDepth.set(stack.size());
            current.set(target);
        });
        Transition reversed = leaving.transition().reversed();
        notifyListeners(new NavigationEvent(NavigationRequest.Action.BACK, targetHolder[0], reversed, true));
        return true;
    }

    public boolean popToRoot() {
        if (stack.isEmpty()) return false;
        BackStackEntry active = activeEntry;
        boolean activeInHistory = active != null && active.history();
        if (activeInHistory && stack.size() <= 1) {
            return false;
        }
        BackStackEntry[] rootHolder = new BackStackEntry[1];
        State.transaction(() -> {
            while (stack.size() > 1) {
                BackStackEntry popped = stack.pop();
                entrySavedState.remove(popped);
            }
            BackStackEntry root = stack.peek();
            rootHolder[0] = root;
            activeEntry = root;
            currentInHistory.set(root != null && root.history());
            stackDepth.set(stack.size());
            current.set(root);
        });
        Transition reversed = active != null ? active.transition().reversed() : Transition.none();
        notifyListeners(new NavigationEvent(NavigationRequest.Action.BACK, rootHolder[0], reversed, true));
        return true;
    }

    public void saveCurrentEntryState(String key, Object value) {
        BackStackEntry cur = activeEntry;
        if (cur == null || key == null) return;
        entrySavedState.computeIfAbsent(cur, ignored -> new LinkedHashMap<>()).put(key, value);
    }

    public Object readCurrentEntryState(String key) {
        BackStackEntry cur = activeEntry;
        if (cur == null || key == null) return null;
        Map<String, Object> state = entrySavedState.get(cur);
        return state != null ? state.get(key) : null;
    }

    public void dispose() {
        State.transaction(() -> {
            stack.clear();
            entrySavedState.clear();
            activeEntry = null;
            currentInHistory.set(false);
            stackDepth.set(0);
            current.set(null);
        });
        navigationListeners.clear();
        canGoBack.dispose();
    }

    private void notifyListeners(NavigationEvent event) {
        for (NavigationListener listener : navigationListeners) {
            listener.onNavigation(event);
        }
    }

    private Optional<BackStackEntry> resolveRouteWithGuards(
            String target,
            NavigationArgs args,
            Transition transitionOverride,
            int hop) {
        if (hop > MAX_REDIRECT_HOPS) {
            this.lastBlockedReason = "Too many route redirects (" + MAX_REDIRECT_HOPS + ")";
            return Optional.empty();
        }
        Optional<BackStackEntry> match = matchRoute(target, args, transitionOverride);
        if (!match.isPresent()) return Optional.empty();
        return applyGuards(match.get(), args, transitionOverride, hop);
    }

    private Optional<BackStackEntry> resolveViewWithGuards(
            String xmlViewPath,
            NavigationArgs args,
            Transition transitionOverride,
            int hop) {
        if (hop > MAX_REDIRECT_HOPS) {
            this.lastBlockedReason = "Too many route redirects (" + MAX_REDIRECT_HOPS + ")";
            return Optional.empty();
        }
        Optional<BackStackEntry> match = matchDirectView(xmlViewPath, args, transitionOverride);
        if (!match.isPresent()) return Optional.empty();
        return applyGuards(match.get(), args, transitionOverride, hop);
    }

    private Optional<BackStackEntry> applyGuards(
            BackStackEntry candidate,
            NavigationArgs args,
            Transition transitionOverride,
            int hop) {
        for (RouteGuard guard : guards) {
            GuardDecision decision = guard.evaluate(candidate);
            if (decision instanceof GuardDecision.Redirect redirect) {
                return resolveRouteWithGuards(redirect.targetPath(), args, transitionOverride, hop + 1);
            }
            if (decision instanceof GuardDecision.Block block) {
                this.lastBlockedReason = block.reason();
                return Optional.empty();
            }
        }
        this.lastBlockedReason = null;
        return Optional.of(candidate);
    }

    private Optional<BackStackEntry> matchRoute(
            String fullTarget,
            NavigationArgs explicitArgs,
            Transition transitionOverride) {
        if (!validateTargetSafety(fullTarget)) {
            return Optional.empty();
        }
        int qIdx = fullTarget.indexOf('?');
        String cleanTarget = (qIdx >= 0 ? fullTarget.substring(0, qIdx) : fullTarget).trim();
        Map<String, String> queryParams = qIdx >= 0 ? parseQuery(fullTarget.substring(qIdx + 1)) : Map.of();

        // 1. Named route exact match
        for (RouteDefinition def : routes) {
            if (def.name() != null && def.name().equals(cleanTarget)) {
                if (def.initialRoute() != null && !def.initialRoute().equals(cleanTarget)) {
                    Optional<BackStackEntry> delegated = matchRoute(def.initialRoute(), explicitArgs, transitionOverride);
                    if (delegated.isPresent()) {
                        return delegated;
                    }
                }
                NavigationArgs merged = (explicitArgs == null ? NavigationArgs.empty() : explicitArgs)
                        .withFallbackParams(Map.of(), queryParams);
                Transition effTransition = transitionOverride != null ? transitionOverride : def.transition();
                return Optional.of(new BackStackEntry(
                        fullTarget,
                        def.screenName() != null ? def.screenName() : def.name(),
                        Map.of(),
                        queryParams,
                        def.name(),
                        def.viewPath(),
                        merged,
                        def.history(),
                        effTransition,
                        def.shellView(),
                        def.slotName()
                ));
            }
        }

        // 2. Path pattern match
        String[] actualSegments = splitPath(cleanTarget);
        RouteDefinition wildcard = null;

        for (RouteDefinition def : routes) {
            if (def.pattern() == null) {
                continue;
            }
            if ("*".equals(def.pattern().trim())) {
                wildcard = def;
                continue;
            }
            String[] patternSegments = splitPath(def.pattern());
            if (actualSegments.length != patternSegments.length) continue;

            Map<String, String> params = new LinkedHashMap<>();
            boolean matched = true;
            for (int i = 0; i < patternSegments.length; i++) {
                String p = patternSegments[i];
                String a = actualSegments[i];
                if (p.startsWith(":")) {
                    params.put(p.substring(1), a);
                } else if (!p.equals(a)) {
                    matched = false;
                    break;
                }
            }
            if (matched) {
                Map<String, String> unmodifiableParams = Collections.unmodifiableMap(params);
                NavigationArgs merged = (explicitArgs == null ? NavigationArgs.empty() : explicitArgs)
                        .withFallbackParams(unmodifiableParams, queryParams);
                Transition effTransition = transitionOverride != null ? transitionOverride : def.transition();
                return Optional.of(new BackStackEntry(
                        fullTarget,
                        def.screenName() != null ? def.screenName() : def.targetIdentifier(),
                        unmodifiableParams,
                        queryParams,
                        def.name(),
                        def.viewPath(),
                        merged,
                        def.history(),
                        effTransition,
                        def.shellView(),
                        def.slotName()
                ));
            }
        }

        if (wildcard != null) {
            NavigationArgs merged = (explicitArgs == null ? NavigationArgs.empty() : explicitArgs)
                    .withFallbackParams(Map.of(), queryParams);
            Transition effTransition = transitionOverride != null ? transitionOverride : wildcard.transition();
            return Optional.of(new BackStackEntry(
                    fullTarget,
                    wildcard.screenName() != null ? wildcard.screenName() : wildcard.targetIdentifier(),
                    Map.of(),
                    queryParams,
                    wildcard.name(),
                    wildcard.viewPath(),
                    merged,
                    wildcard.history(),
                    effTransition,
                    wildcard.shellView(),
                    wildcard.slotName()
            ));
        }

        this.lastBlockedReason = "Route not found: " + cleanTarget;
        return Optional.empty();
    }

    private Optional<BackStackEntry> matchDirectView(
            String rawViewPath,
            NavigationArgs explicitArgs,
            Transition transitionOverride) {
        if (!validateTargetSafety(rawViewPath)) {
            return Optional.empty();
        }
        String trimmed = rawViewPath.trim();
        for (RouteDefinition def : routes) {
            if (def.viewPath() != null && def.viewPath().equals(trimmed)) {
                Transition effTransition = transitionOverride != null ? transitionOverride : def.transition();
                NavigationArgs merged = explicitArgs == null ? NavigationArgs.empty() : explicitArgs;
                return Optional.of(new BackStackEntry(
                        trimmed,
                        def.screenName() != null ? def.screenName() : def.targetIdentifier(),
                        Map.of(),
                        Map.of(),
                        def.name(),
                        def.viewPath(),
                        merged,
                        def.history(),
                        effTransition,
                        def.shellView(),
                        def.slotName()
                ));
            }
        }
        Transition effTransition = transitionOverride != null ? transitionOverride : Transition.none();
        NavigationArgs safeArgs = explicitArgs == null ? NavigationArgs.empty() : explicitArgs;
        return Optional.of(new BackStackEntry(
                trimmed,
                trimmed,
                Map.of(),
                Map.of(),
                null,
                trimmed,
                safeArgs,
                true,
                effTransition
        ));
    }

    private boolean validateTargetSafety(String fullPath) {
        if (fullPath == null || fullPath.trim().isEmpty()) {
            this.lastBlockedReason = "Route target cannot be null or blank";
            return false;
        }
        for (int i = 0; i < fullPath.length(); i++) {
            char ch = fullPath.charAt(i);
            if (ch < 0x20 || ch == 0x7F) {
                this.lastBlockedReason = "Control characters are forbidden in route path";
                return false;
            }
        }
        int qIdx = fullPath.indexOf('?');
        String cleanPath = qIdx >= 0 ? fullPath.substring(0, qIdx) : fullPath;
        String[] actualSegments = splitPath(cleanPath);
        for (String seg : actualSegments) {
            if ("..".equals(seg) || ".".equals(seg)) {
                this.lastBlockedReason = "Relative traversal segments are forbidden in route path";
                return false;
            }
        }
        return true;
    }

    private static String normalizeOptional(String raw) {
        if (raw == null) return null;
        String trimmed = raw.trim();
        return trimmed.isEmpty() ? null : trimmed;
    }

    private static String firstNonBlank(String... candidates) {
        for (String c : candidates) {
            String n = normalizeOptional(c);
            if (n != null) return n;
        }
        return null;
    }

    private static String[] splitPath(String path) {
        String trimmed = path.startsWith("/") ? path.substring(1) : path;
        if (trimmed.isEmpty()) return new String[]{""};
        return trimmed.split("/");
    }

    private static Map<String, String> parseQuery(String query) {
        if (query == null || query.trim().isEmpty()) return Map.of();
        Map<String, String> map = new LinkedHashMap<>();
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                map.put(pair.substring(0, eq).trim(), pair.substring(eq + 1).trim());
            } else if (!pair.trim().isEmpty()) {
                map.put(pair.trim(), "true");
            }
        }
        return Collections.unmodifiableMap(map);
    }

    public static void registerAll(ComponentRegistry registry) {
        registry.register(ComponentDescriptor.builder("Routes")
                .role(SemanticRole.NAVIGATION)
                .axis(LayoutAxisHint.OVERLAY)
                .children(ChildrenPolicy.MULTIPLE)
                .prop("initial", String.class, "")
                .prop("initialRoute", String.class, "")
                .prop("initialPath", String.class, "/")
                .build());
        registry.register(ComponentDescriptor.builder("Route")
                .role(SemanticRole.NAVIGATION)
                .axis(LayoutAxisHint.LEAF)
                .children(ChildrenPolicy.MULTIPLE)
                .prop("name", String.class, "")
                .prop("view", String.class, "")
                .prop("path", String.class, "")
                .prop("screen", String.class, "")
                .prop("shell", String.class, "")
                .prop("slot", String.class, "")
                .prop("initialRoute", String.class, "")
                .prop("history", Boolean.class, "true")
                .prop("transition", String.class, "none")
                .prop("initial", Boolean.class, "false")
                .build());
    }
}
