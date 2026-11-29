package dev.kairo.navigation;

import dev.kairo.core.Diagnostic;
import dev.kairo.ir.IRDocument;
import dev.kairo.ir.NodeIR;
import dev.kairo.lifecycle.Disposable;
import dev.kairo.state.Derived;
import dev.kairo.state.State;

import java.util.List;
import java.util.Objects;

/**
 * Runtime-scoped global NavigationController providing Kairo's unified declarative
 * navigation API (to, toView, back, replace, clear, clearAndTo, guards, and transitions).
 */
public final class NavigationController {
    private final Router router;

    public NavigationController() {
        this(new Router());
    }

    public NavigationController(Router router) {
        this.router = Objects.requireNonNull(router, "router cannot be null");
    }

    public Router router() {
        return router;
    }

    public List<Router.RouteDefinition> registerRoutes(IRDocument document) {
        return router.registerRoutes(document);
    }

    public List<Router.RouteDefinition> registerRoutes(IRDocument document, Diagnostic.Bag diagnostics) {
        return router.registerRoutes(document, diagnostics);
    }

    public List<Router.RouteDefinition> registerRoutes(NodeIR routesNode) {
        return router.registerRoutes(routesNode);
    }

    public void registerRoute(String name, String xmlViewPath) {
        router.registerNamedRoute(name, xmlViewPath);
    }

    public void registerRoute(String name, String xmlViewPath, boolean history, Transition transition) {
        router.registerNamedRoute(name, xmlViewPath, history, transition);
    }

    public void registerPathRoute(String pattern, String screenName) {
        router.registerRoute(pattern, screenName);
    }

    public void addGuard(Router.RouteGuard guard) {
        router.addGuard(guard);
    }

    public Disposable addNavigationListener(Router.NavigationListener listener) {
        return router.addNavigationListener(listener);
    }

    public boolean startInitial() {
        return router.startInitial();
    }

    public boolean start(String routeOrPath) {
        return router.start(routeOrPath, NavigationArgs.empty(), null);
    }

    public boolean start(String routeOrPath, NavigationArgs args) {
        return router.start(routeOrPath, args, null);
    }

    public boolean to(String routeOrPath) {
        return router.to(routeOrPath, NavigationArgs.empty(), null);
    }

    public boolean to(String routeOrPath, NavigationArgs args) {
        return router.to(routeOrPath, args, null);
    }

    public boolean to(String routeOrPath, NavigationArgs args, Transition transition) {
        return router.to(routeOrPath, args, transition);
    }

    public boolean toView(String xmlViewPath) {
        return router.toView(xmlViewPath, NavigationArgs.empty(), null);
    }

    public boolean toView(String xmlViewPath, NavigationArgs args) {
        return router.toView(xmlViewPath, args, null);
    }

    public boolean toView(String xmlViewPath, NavigationArgs args, Transition transition) {
        return router.toView(xmlViewPath, args, transition);
    }

    public boolean back() {
        return router.back();
    }

    public boolean popToRoot() {
        return router.popToRoot();
    }

    public boolean replace(String routeOrPath) {
        return router.replace(routeOrPath, NavigationArgs.empty(), null);
    }

    public boolean replace(String routeOrPath, NavigationArgs args) {
        return router.replace(routeOrPath, args, null);
    }

    public boolean replace(String routeOrPath, NavigationArgs args, Transition transition) {
        return router.replace(routeOrPath, args, transition);
    }

    public boolean replaceView(String xmlViewPath) {
        return router.replaceView(xmlViewPath, NavigationArgs.empty(), null);
    }

    public boolean replaceView(String xmlViewPath, NavigationArgs args) {
        return router.replaceView(xmlViewPath, args, null);
    }

    public boolean replaceView(String xmlViewPath, NavigationArgs args, Transition transition) {
        return router.replaceView(xmlViewPath, args, transition);
    }

    /**
     * Clears all prior history while keeping the currently active View visible as the new root.
     */
    public void clear() {
        router.clearHistoryKeepingCurrent();
    }

    public boolean clearAndTo(String routeOrPath) {
        return router.clearAndTo(routeOrPath, NavigationArgs.empty(), null);
    }

    public boolean clearAndTo(String routeOrPath, NavigationArgs args) {
        return router.clearAndTo(routeOrPath, args, null);
    }

    public boolean clearAndTo(String routeOrPath, NavigationArgs args, Transition transition) {
        return router.clearAndTo(routeOrPath, args, transition);
    }

    public boolean clearAndToView(String xmlViewPath) {
        return router.clearAndToView(xmlViewPath, NavigationArgs.empty(), null);
    }

    public boolean clearAndToView(String xmlViewPath, NavigationArgs args) {
        return router.clearAndToView(xmlViewPath, args, null);
    }

    public Router.BackStackEntry currentEntry() {
        return router.current().get();
    }

    public State<Router.BackStackEntry> current() {
        return router.current();
    }

    public Derived<Boolean> canGoBack() {
        return router.canGoBack;
    }

    public List<Router.BackStackEntry> backStack() {
        return router.backStack();
    }

    public String lastBlockedReason() {
        return router.lastBlockedReason();
    }

    public void dispose() {
        router.dispose();
    }
}
