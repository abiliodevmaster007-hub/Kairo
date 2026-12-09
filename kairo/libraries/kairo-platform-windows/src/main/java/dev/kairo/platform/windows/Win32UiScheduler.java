package dev.kairo.platform.windows;

import dev.kairo.async.FutureState;
import dev.kairo.async.KairoSchedulers;
import dev.kairo.state.ReactiveRuntimeConfig;
import dev.kairo.state.UiScheduler;

import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Dispatches Kairo {@link FutureState} and {@link dev.kairo.state.State} mutations onto
 * the Win32 HWND message thread when native windowing is active, or onto a clean
 * headless JVM scheduler when running without a native HWND (e.g., Linux CI tests).
 */
public final class Win32UiScheduler implements FutureState.Scheduler, UiScheduler, AutoCloseable {
    private final ConcurrentLinkedQueue<Runnable> queue = new ConcurrentLinkedQueue<>();
    private final ScheduledExecutorService timerExecutor;
    private final AtomicBoolean closed = new AtomicBoolean(false);

    private volatile Thread uiThread;
    private volatile Runnable nativeSignalHook;

    public Win32UiScheduler() {
        this.uiThread = Thread.currentThread();
        this.timerExecutor = Executors.newSingleThreadScheduledExecutor(r -> {
            Thread t = new Thread(r, "kairo-win-ui-timer");
            t.setDaemon(true);
            return t;
        });
    }

    public static Win32UiScheduler install() {
        Win32UiScheduler scheduler = new Win32UiScheduler();
        KairoSchedulers.setUiScheduler(scheduler);
        ReactiveRuntimeConfig.setUiScheduler(scheduler);
        return scheduler;
    }

    public void bindCurrentThreadAsUiThread(Runnable signalHook) {
        this.uiThread = Thread.currentThread();
        this.nativeSignalHook = signalHook;
    }

    @Override
    public boolean isUiThread() {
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
        queue.offer(task);
        Runnable hook = this.nativeSignalHook;
        if (hook != null) {
            hook.run();
        } else {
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
