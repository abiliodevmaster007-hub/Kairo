package dev.kairo.platform.ios;

import dev.kairo.async.FutureState;
import dev.kairo.renderer.ios.IosNativeBridge;
import dev.kairo.state.UiScheduler;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dispatches Kairo {@link FutureState} and {@link dev.kairo.state.State} mutations onto
 * the iOS GCD main queue when linked to the native runtime, or onto a deterministic
 * pure-JVM scheduler when running headless tests (e.g., Linux CI).
 */
public final class IosMainScheduler implements FutureState.Scheduler, UiScheduler, AutoCloseable {
    private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
    private final ScheduledExecutorService timerExecutor;
    private final AtomicBoolean closed = new AtomicBoolean(false);
    private volatile Thread uiThread;

    public IosMainScheduler() {
        this.uiThread = Thread.currentThread();
        this.timerExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "kairo-ios-ui-timer");
            t.setDaemon(true);
            return t;
        });
    }

    public void bindCurrentThreadAsUiThread() {
        this.uiThread = Thread.currentThread();
    }

    @Override
    public boolean isUiThread() {
        if (IosNativeBridge.isNativeAccelerated()) {
            return IosNativeBridge.driver().isMainQueue();
        }
        return Thread.currentThread() == uiThread;
    }

    @Override
    public void execute(Runnable task) {
        if (task == null || closed.get()) {
            return;
        }
        if (isUiThread()) {
            task.run();
            return;
        }
        if (IosNativeBridge.isNativeAccelerated()) {
            IosNativeBridge.driver().dispatchOnMainQueue(task);
        } else {
            queue.offer(task);
            timerExecutor.execute(this::drainPending);
        }
    }

    @Override
    public void executeDelayed(Runnable task, long delayMillis) {
        if (task == null || closed.get()) {
            return;
        }
        if (delayMillis <= 0L) {
            execute(task);
            return;
        }
        timerExecutor.schedule(() -> execute(task), delayMillis, TimeUnit.MILLISECONDS);
    }

    public int drainPending() {
        int executed = 0;
        Runnable next;
        while ((next = queue.poll()) != null) {
            next.run();
            executed++;
        }
        return executed;
    }

    public int pendingCount() {
        return queue.size();
    }

    @Override
    public void close() {
        closed.set(true);
        queue.clear();
        timerExecutor.shutdownNow();
    }
}
