package dev.kairo.runtime;

import dev.kairo.state.State;

import java.util.function.UnaryOperator;

/**
 * Base class for declarative Kairo views supporting:
 * 1) @UIState / @Stateless fields directly on the View (controller-less) or via KairoScreen,
 * 2) Optional Controller classes via KairoView<Controller> (createController / initialState),
 * 3) Immutable state records (initialState / setState(UnaryOperator<S>)) and State<T> fields.
 */
public abstract class KairoView<S> {
    private final State<S> state = State.of(null);
    private final State<Long> uiStatePulse = State.of(0L);
    private boolean initialized;

    protected S initialState() {
        return null;
    }

    protected S createController() {
        return null;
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
        }
    }
}
