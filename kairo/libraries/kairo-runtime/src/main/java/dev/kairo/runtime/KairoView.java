package dev.kairo.runtime;

import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.navigation.NavigationArgs;
import dev.kairo.navigation.NavigationController;
import dev.kairo.resources.KairoI18n;
import dev.kairo.state.State;

import java.util.Locale;
import java.util.function.Consumer;
import java.util.function.Supplier;
import java.util.function.UnaryOperator;

/**
 * Base class for declarative Kairo views supporting:
 * 1) @UIState / @Stateless fields directly on the View (controller-less) or via KairoScreen,
 * 2) Optional Controller classes via KairoView<Controller> (createController / initialState),
 * 3) Immutable state records (initialState / setState(UnaryOperator<S>)) and State<T> fields,
 * 4) Runtime-scoped navigation via navigate(), args(), and onEnter(NavigationArgs).
 */
public abstract class KairoView<S> {
    private final State<S> state = State.of(null);
    private final State<Long> uiStatePulse = State.of(0L);
    private boolean initialized;
    private NavigationController navigationController;
    private NavigationArgs navigationArgs = NavigationArgs.empty();
    private KairoI18n i18n;
    private OfflineSyncQueue offlineSyncQueue;
    private Supplier<String> themeSupplier;
    private Consumer<String> themeSetter;
    private String fallbackTheme = "dark";

    protected S initialState() {
        return null;
    }

    protected S createController() {
        return null;
    }

    protected void onInitialize() {
    }

    /**
     * Navigation lifecycle hook invoked strictly when entering this View via navigation
     * (start, to, toView, replace, clearAndTo, back) — never during recompute() or state updates.
     */
    protected void onEnter(NavigationArgs args) {
    }

    /**
     * Navigation lifecycle hook invoked when this View or Fragment is swapped out or exited.
     */
    protected void onExit() {
    }

    protected final NavigationController navigate() {
        if (navigationController == null) {
            throw new IllegalStateException(
                    "NavigationController is not attached to " + getClass().getSimpleName()
                            + ". Mount the view through KairoRuntime before calling navigate()."
            );
        }
        return navigationController;
    }

    protected final NavigationArgs args() {
        return navigationArgs != null ? navigationArgs : NavigationArgs.empty();
    }

    protected final KairoI18n i18n() {
        if (i18n == null) {
            i18n = new KairoI18n();
        }
        return i18n;
    }

    protected final String t(String key, Object... args) {
        return i18n().t(key, args);
    }

    protected final OfflineSyncQueue offlineQueue() {
        if (offlineSyncQueue == null) {
            offlineSyncQueue = new OfflineSyncQueue();
        }
        return offlineSyncQueue;
    }

    protected final OfflineSyncQueue.QueuedAction enqueueOffline(String actionType, String payload) {
        return offlineQueue().enqueue(actionType, payload);
    }

    protected final OfflineSyncQueue.QueuedAction enqueueOffline(String id, String actionType, String payload) {
        return offlineQueue().enqueue(id, actionType, payload);
    }

    protected final OfflineSyncQueue.QueuedAction enqueueOffline(
            String id,
            String actionType,
            String payload,
            String dedupeKey) {
        return offlineQueue().enqueue(id, actionType, payload, dedupeKey);
    }

    protected final boolean isOnline() {
        return offlineQueue().onlineState().get();
    }

    protected final int pendingSyncCount() {
        return offlineQueue().pendingCountState().get();
    }

    protected final OfflineSyncQueue.SyncStatus syncStatus() {
        return offlineQueue().syncStatusState().get();
    }

    protected final String activeTheme() {
        return themeSupplier != null ? themeSupplier.get() : fallbackTheme;
    }

    protected final void setTheme(String themeName) {
        if (themeName == null || themeName.trim().isEmpty()) {
            throw new IllegalArgumentException("Theme name cannot be blank");
        }
        String normalized = themeName.trim().toLowerCase(Locale.ROOT);
        this.fallbackTheme = normalized;
        if (themeSetter != null) {
            themeSetter.accept(normalized);
        }
    }

    protected final String toggleTheme() {
        String next = "light".equalsIgnoreCase(activeTheme()) ? "dark" : "light";
        setTheme(next);
        return next;
    }

    final void attachI18n(KairoI18n i18n) {
        if (i18n != null) {
            this.i18n = i18n;
        }
    }

    final void attachOfflineSyncQueue(OfflineSyncQueue queue) {
        if (queue != null) {
            this.offlineSyncQueue = queue;
        }
    }

    final void attachThemeBridge(Supplier<String> activeThemeSupplier, Consumer<String> themeSetter) {
        this.themeSupplier = activeThemeSupplier;
        this.themeSetter = themeSetter;
    }

    final void attachNavigationContext(NavigationController controller, NavigationArgs args) {
        this.navigationController = controller;
        this.navigationArgs = args != null ? args : NavigationArgs.empty();
    }

    final void notifyOnEnter(NavigationArgs args) {
        NavigationArgs safeArgs = args != null ? args : NavigationArgs.empty();
        this.navigationArgs = safeArgs;
        onEnter(safeArgs);
    }

    final void notifyOnExit() {
        onExit();
    }

    public final S state() {
        ensureInitialized();
        return state.get();
    }

    public final S controller() {
        return state();
    }

    public final State<S> stateSource() {
        ensureInitialized();
        return state;
    }

    public final State<Long> uiStateSource() {
        return uiStatePulse;
    }

    protected final void setState(UnaryOperator<S> updater) {
        if (updater == null) {
            return;
        }
        ensureInitialized();
        State.transaction(() -> state.update(updater));
    }

    protected final void setState(Runnable updater) {
        if (updater == null) {
            return;
        }
        ensureInitialized();
        State.transaction(() -> {
            updater.run();
            uiStatePulse.set(uiStatePulse.peek() + 1L);
        });
    }

    protected final void setStateValue(S nextState) {
        ensureInitialized();
        State.transaction(() -> state.set(nextState));
    }

    public final void ensureInitialized() {
        if (!initialized) {
            initialized = true;
            S initial = initialState();
            if (initial == null) {
                initial = createController();
            }
            state.set(initial);
            onInitialize();
        }
    }
}
