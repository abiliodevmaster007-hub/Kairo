package dev.kairo.state;

import java.util.Objects;
import java.util.function.Supplier;

/**
 * Encapsulates an isolated execution environment for a {@code KairoRuntime} instance,
 * including UI thread scheduler affinity, concurrency policies, reactive error handlers,
 * and execution clock.
 *
 * <p>Enables safe multi-tenant and multi-window runtime execution within the same JVM process
 * without static cross-talk or global scheduler interference.</p>
 */
public final class KairoRuntimeEnvironment {
    private final UiScheduler uiScheduler;
    private final ConcurrencyPolicy concurrencyPolicy;
    private final ReactiveErrorHandler errorHandler;
    private final Supplier<Long> clockMillis;

    private static final KairoRuntimeEnvironment DEFAULT_INSTANCE = new KairoRuntimeEnvironment(
            UiScheduler.IMMEDIATE,
            ConcurrencyPolicy.DISPATCH_TO_UI,
            ReactiveErrorHandler.PRINT_STDERR,
            System::currentTimeMillis
    );

    public KairoRuntimeEnvironment(
            UiScheduler uiScheduler,
            ConcurrencyPolicy concurrencyPolicy,
            ReactiveErrorHandler errorHandler
    ) {
        this(uiScheduler, concurrencyPolicy, errorHandler, System::currentTimeMillis);
    }

    public KairoRuntimeEnvironment(
            UiScheduler uiScheduler,
            ConcurrencyPolicy concurrencyPolicy,
            ReactiveErrorHandler errorHandler,
            Supplier<Long> clockMillis
    ) {
        this.uiScheduler = Objects.requireNonNull(uiScheduler, "uiScheduler cannot be null");
        this.concurrencyPolicy = Objects.requireNonNull(concurrencyPolicy, "concurrencyPolicy cannot be null");
        this.errorHandler = Objects.requireNonNull(errorHandler, "errorHandler cannot be null");
        this.clockMillis = Objects.requireNonNull(clockMillis, "clockMillis cannot be null");
    }

    public static KairoRuntimeEnvironment defaultEnvironment() {
        return DEFAULT_INSTANCE;
    }

    public UiScheduler uiScheduler() {
        return uiScheduler;
    }

    public ConcurrencyPolicy concurrencyPolicy() {
        return concurrencyPolicy;
    }

    public ReactiveErrorHandler errorHandler() {
        return errorHandler;
    }

    public long currentTimeMillis() {
        return clockMillis.get();
    }

    public Supplier<Long> clock() {
        return clockMillis;
    }

    public KairoRuntimeEnvironment withUiScheduler(UiScheduler scheduler) {
        return new KairoRuntimeEnvironment(scheduler, this.concurrencyPolicy, this.errorHandler, this.clockMillis);
    }

    public KairoRuntimeEnvironment withConcurrencyPolicy(ConcurrencyPolicy policy) {
        return new KairoRuntimeEnvironment(this.uiScheduler, policy, this.errorHandler, this.clockMillis);
    }

    public KairoRuntimeEnvironment withErrorHandler(ReactiveErrorHandler handler) {
        return new KairoRuntimeEnvironment(this.uiScheduler, this.concurrencyPolicy, handler, this.clockMillis);
    }

    public KairoRuntimeEnvironment withClock(Supplier<Long> clockSupplier) {
        return new KairoRuntimeEnvironment(this.uiScheduler, this.concurrencyPolicy, this.errorHandler, clockSupplier);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private UiScheduler uiScheduler = UiScheduler.IMMEDIATE;
        private ConcurrencyPolicy concurrencyPolicy = ConcurrencyPolicy.DISPATCH_TO_UI;
        private ReactiveErrorHandler errorHandler = ReactiveErrorHandler.PRINT_STDERR;
        private Supplier<Long> clockMillis = System::currentTimeMillis;

        public Builder uiScheduler(UiScheduler scheduler) {
            this.uiScheduler = scheduler;
            return this;
        }

        public Builder concurrencyPolicy(ConcurrencyPolicy policy) {
            this.concurrencyPolicy = policy;
            return this;
        }

        public Builder errorHandler(ReactiveErrorHandler handler) {
            this.errorHandler = handler;
            return this;
        }

        public Builder clock(Supplier<Long> clock) {
            this.clockMillis = clock;
            return this;
        }

        public KairoRuntimeEnvironment build() {
            return new KairoRuntimeEnvironment(uiScheduler, concurrencyPolicy, errorHandler, clockMillis);
        }
    }

    @Override
    public String toString() {
        return "KairoRuntimeEnvironment{" +
                "uiScheduler=" + uiScheduler.getClass().getSimpleName() +
                ", concurrencyPolicy=" + concurrencyPolicy +
                ", errorHandler=" + errorHandler.getClass().getSimpleName() +
                '}';
    }
}
