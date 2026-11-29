package dev.kairo.runtime;

import dev.kairo.state.State;

import java.util.function.UnaryOperator;

/**
 * Base class for declarative Kairo views supporting both immutable state records (initialState / setState)
 * and granular reactive State / Derived / ObservableList fields without manual binding boilerplate.
 */
public abstract class KairoView<S> {
    private final State<S> state = State.of(null);
    private boolean initialized;

    protected S initialState() {
        return null;
    }

    public final S state() {
        ensureInitialized();
        return state.get();
    }

    public final State<S> stateSource() {
        ensureInitialized();
        return state;
    }

    protected final void setState(UnaryOperator<S> updater) {
        if (updater == null) {
            return;
        }
        ensureInitialized();
        State.transaction(() -> state.update(updater));
    }

    protected final void setStateValue(S nextState) {
        ensureInitialized();
        State.transaction(() -> state.set(nextState));
    }

    public final void ensureInitialized() {
        if (!initialized) {
            initialized = true;
            state.set(initialState());
        }
    }
}
