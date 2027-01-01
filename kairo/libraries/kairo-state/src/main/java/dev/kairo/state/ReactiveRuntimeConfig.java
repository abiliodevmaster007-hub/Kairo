package dev.kairo.state;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.Supplier;

/**
 * Thread-safe reactive runtime configuration controlling UI scheduler affinity,
 * background mutation ConcurrencyPolicy, and isolated ReactiveErrorHandler reporting.
 *
 * <p>Supports both global defaults for backwards compatibility and scoped/ambient
 * {@link KairoRuntimeEnvironment} instances for isolated multi-runtime execution.</p>
 */
public final class ReactiveRuntimeConfig {
    private static final AtomicReference<KairoRuntimeEnvironment> GLOBAL_ENVIRONMENT =
            new AtomicReference<>(KairoRuntimeEnvironment.defaultEnvironment());

    private static final ThreadLocal<KairoRuntimeEnvironment> AMBIENT_ENVIRONMENT = new ThreadLocal<>();

    private ReactiveRuntimeConfig() {}

    /**
     * Returns the active {@link KairoRuntimeEnvironment}.
     * Checks thread-local ambient scope first, falling back to the global environment.
     */
    public static KairoRuntimeEnvironment currentEnvironment() {
        KairoRuntimeEnvironment ambient = AMBIENT_ENVIRONMENT.get();
        if (ambient != null) {
            return ambient;
        }
        return GLOBAL_ENVIRONMENT.get();
    }

    /**
     * Executes an action within the scope of a specific {@link KairoRuntimeEnvironment}.
     */
    public static void withEnvironment(KairoRuntimeEnvironment environment, Runnable action) {
        Objects.requireNonNull(environment, "environment cannot be null");
        Objects.requireNonNull(action, "action cannot be null");
        KairoRuntimeEnvironment previous = AMBIENT_ENVIRONMENT.get();
        AMBIENT_ENVIRONMENT.set(environment);
        try {
            action.run();
        } finally {
            if (previous != null) {
                AMBIENT_ENVIRONMENT.set(previous);
            } else {
                AMBIENT_ENVIRONMENT.remove();
            }
        }
    }

    /**
     * Evaluates a supplier within the scope of a specific {@link KairoRuntimeEnvironment}.
     */
    public static <T> T withEnvironment(KairoRuntimeEnvironment environment, Supplier<T> supplier) {
        Objects.requireNonNull(environment, "environment cannot be null");
        Objects.requireNonNull(supplier, "supplier cannot be null");
        KairoRuntimeEnvironment previous = AMBIENT_ENVIRONMENT.get();
        AMBIENT_ENVIRONMENT.set(environment);
        try {
            return supplier.get();
        } finally {
            if (previous != null) {
                AMBIENT_ENVIRONMENT.set(previous);
            } else {
                AMBIENT_ENVIRONMENT.remove();
            }
        }
    }

    public static UiScheduler uiScheduler() {
        return currentEnvironment().uiScheduler();
    }

    public static void setUiScheduler(UiScheduler scheduler) {
        Objects.requireNonNull(scheduler, "scheduler cannot be null");
        GLOBAL_ENVIRONMENT.updateAndGet(env -> env.withUiScheduler(scheduler));
    }

    public static ConcurrencyPolicy concurrencyPolicy() {
        return currentEnvironment().concurrencyPolicy();
    }

    public static void setConcurrencyPolicy(ConcurrencyPolicy policy) {
        Objects.requireNonNull(policy, "policy cannot be null");
        GLOBAL_ENVIRONMENT.updateAndGet(env -> env.withConcurrencyPolicy(policy));
    }

    public static ReactiveErrorHandler errorHandler() {
        return currentEnvironment().errorHandler();
    }

    public static void setErrorHandler(ReactiveErrorHandler handler) {
        Objects.requireNonNull(handler, "handler cannot be null");
        GLOBAL_ENVIRONMENT.updateAndGet(env -> env.withErrorHandler(handler));
    }

    public static void setGlobalEnvironment(KairoRuntimeEnvironment environment) {
        GLOBAL_ENVIRONMENT.set(Objects.requireNonNull(environment, "environment cannot be null"));
    }

    public static void resetDefaults() {
        GLOBAL_ENVIRONMENT.set(KairoRuntimeEnvironment.defaultEnvironment());
        AMBIENT_ENVIRONMENT.remove();
    }

    static boolean checkUiThreadOrDispatch(Runnable uiTask, String actionLabel) {
        KairoRuntimeEnvironment ambient = AMBIENT_ENVIRONMENT.get();
        KairoRuntimeEnvironment env = ambient != null ? ambient : GLOBAL_ENVIRONMENT.get();
        ConcurrencyPolicy policy = env.concurrencyPolicy();
        if (policy == ConcurrencyPolicy.IMMEDIATE) {
            return true;
        }
        UiScheduler scheduler = env.uiScheduler();
        if (scheduler.isUiThread()) {
            return true;
        }
        if (policy == ConcurrencyPolicy.STRICT_THROW) {
            throw new IllegalStateException(
                    actionLabel + " attempted off UI thread [" + Thread.currentThread().getName()
                            + "] while STRICT_THROW policy is active."
            );
        }
        Runnable dispatched = ambient != null
                ? () -> withEnvironment(ambient, uiTask)
                : uiTask;
        scheduler.execute(dispatched);
        return false;
    }

    static void reportListenerError(String source, Throwable error) {
        ReactiveErrorHandler handler = currentEnvironment().errorHandler();
        try {
            handler.onListenerError(source, error);
        } catch (RuntimeException ignored) {
            // Never allow a faulty error handler to disrupt remaining reactive flush delivery.
        }
    }

    static void reportDerivedError(Derived<?> derived, Throwable error) {
        ReactiveErrorHandler handler = currentEnvironment().errorHandler();
        try {
            handler.onDerivedError(derived, error);
        } catch (RuntimeException ignored) {
            // Best-effort isolation
        }
    }

    static void reportTransactionError(Throwable error) {
        ReactiveErrorHandler handler = currentEnvironment().errorHandler();
        try {
            handler.onTransactionError(error);
        } catch (RuntimeException ignored) {
            // Best-effort isolation
        }
    }
}
