package dev.kairo.state;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class RuntimeEnvironmentIsolationTest {

    @AfterEach
    void tearDown() {
        ReactiveRuntimeConfig.resetDefaults();
    }

    @Test
    void maintainsDefaultEnvironmentWhenNoAmbientConfigured() {
        KairoRuntimeEnvironment env = ReactiveRuntimeConfig.currentEnvironment();
        assertThat(env).isNotNull();
        assertThat(env.uiScheduler()).isSameAs(UiScheduler.IMMEDIATE);
        assertThat(env.concurrencyPolicy()).isEqualTo(ConcurrencyPolicy.DISPATCH_TO_UI);
        assertThat(env.errorHandler()).isSameAs(ReactiveErrorHandler.PRINT_STDERR);
    }

    @Test
    void isolatesSchedulersAcrossConcurrentEnvironmentsWithoutCrossTalk() throws Exception {
        List<String> envAExecutions = new CopyOnWriteArrayList<>();
        List<String> envBExecutions = new CopyOnWriteArrayList<>();

        UiScheduler schedulerA = new UiScheduler() {
            private final ThreadLocal<Boolean> onUiThread = ThreadLocal.withInitial(() -> false);

            @Override
            public boolean isUiThread() {
                return onUiThread.get();
            }

            @Override
            public void execute(Runnable task) {
                envAExecutions.add("envA-dispatch");
                boolean prev = onUiThread.get();
                onUiThread.set(true);
                try {
                    task.run();
                } finally {
                    onUiThread.set(prev);
                }
            }

            @Override
            public void executeDelayed(Runnable task, long delayMillis) {
                execute(task);
            }
        };

        UiScheduler schedulerB = new UiScheduler() {
            private final ThreadLocal<Boolean> onUiThread = ThreadLocal.withInitial(() -> false);

            @Override
            public boolean isUiThread() {
                return onUiThread.get();
            }

            @Override
            public void execute(Runnable task) {
                envBExecutions.add("envB-dispatch");
                boolean prev = onUiThread.get();
                onUiThread.set(true);
                try {
                    task.run();
                } finally {
                    onUiThread.set(prev);
                }
            }

            @Override
            public void executeDelayed(Runnable task, long delayMillis) {
                execute(task);
            }
        };

        KairoRuntimeEnvironment envA = KairoRuntimeEnvironment.builder()
                .uiScheduler(schedulerA)
                .concurrencyPolicy(ConcurrencyPolicy.DISPATCH_TO_UI)
                .build();

        KairoRuntimeEnvironment envB = KairoRuntimeEnvironment.builder()
                .uiScheduler(schedulerB)
                .concurrencyPolicy(ConcurrencyPolicy.DISPATCH_TO_UI)
                .build();

        State<Integer> stateA = State.of(10);
        State<Integer> stateB = State.of(20);

        CountDownLatch done = new CountDownLatch(2);
        List<Throwable> errors = new CopyOnWriteArrayList<>();

        Thread threadA = new Thread(() -> {
            try {
                ReactiveRuntimeConfig.withEnvironment(envA, () -> {
                    stateA.set(11);
                    stateA.set(12);
                });
            } catch (Throwable t) {
                errors.add(t);
            } finally {
                done.countDown();
            }
        });

        Thread threadB = new Thread(() -> {
            try {
                ReactiveRuntimeConfig.withEnvironment(envB, () -> {
                    stateB.set(21);
                    stateB.set(22);
                    stateB.set(23);
                });
            } catch (Throwable t) {
                errors.add(t);
            } finally {
                done.countDown();
            }
        });

        threadA.start();
        threadB.start();

        assertThat(done.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(errors).isEmpty();

        assertThat(stateA.peek()).isEqualTo(12);
        assertThat(stateB.peek()).isEqualTo(23);
        assertThat(envAExecutions).containsExactly("envA-dispatch", "envA-dispatch");
        assertThat(envBExecutions).containsExactly("envB-dispatch", "envB-dispatch", "envB-dispatch");
    }

    @Test
    void isolatesErrorHandlersPerEnvironment() {
        List<String> errorsA = new ArrayList<>();
        List<String> errorsB = new ArrayList<>();

        KairoRuntimeEnvironment envA = KairoRuntimeEnvironment.builder()
                .errorHandler(new ReactiveErrorHandler() {
                    @Override
                    public void onListenerError(String source, Throwable error) {}

                    @Override
                    public void onTransactionError(Throwable error) {
                        errorsA.add("A:" + error.getMessage());
                    }
                })
                .build();

        KairoRuntimeEnvironment envB = KairoRuntimeEnvironment.builder()
                .errorHandler(new ReactiveErrorHandler() {
                    @Override
                    public void onListenerError(String source, Throwable error) {}

                    @Override
                    public void onTransactionError(Throwable error) {
                        errorsB.add("B:" + error.getMessage());
                    }
                })
                .build();

        State<String> sA = State.of("initialA");
        State<String> sB = State.of("initialB");

        assertThatThrownBy(() -> {
            ReactiveRuntimeConfig.withEnvironment(envA, () -> {
                State.transaction(() -> {
                    sA.set("mutatedA");
                    throw new RuntimeException("failA");
                });
            });
        }).isInstanceOf(RuntimeException.class);

        assertThatThrownBy(() -> {
            ReactiveRuntimeConfig.withEnvironment(envB, () -> {
                State.transaction(() -> {
                    sB.set("mutatedB");
                    throw new RuntimeException("failB");
                });
            });
        }).isInstanceOf(RuntimeException.class);

        assertThat(errorsA).containsExactly("A:failA");
        assertThat(errorsB).containsExactly("B:failB");
    }

    @Test
    void allowsMockableClockProvider() {
        AtomicInteger step = new AtomicInteger(1000);
        KairoRuntimeEnvironment env = KairoRuntimeEnvironment.builder()
                .clock(() -> (long) step.getAndIncrement())
                .build();

        assertThat(env.currentTimeMillis()).isEqualTo(1000L);
        assertThat(env.currentTimeMillis()).isEqualTo(1001L);
    }
}
