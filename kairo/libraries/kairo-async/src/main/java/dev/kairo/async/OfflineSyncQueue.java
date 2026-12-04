package dev.kairo.async;

import dev.kairo.lifecycle.Disposable;
import dev.kairo.state.State;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.Consumer;
import java.util.function.LongSupplier;

/**
 * Durable, thread-safe offline-first action queue for Kairo.
 * Supports:
 * - Immediate offline queueing with automatic flush on connectivity restoration
 * - Pluggable persistence via OfflineActionStore (in-memory or FileOfflineActionStore)
 * - FIFO preservation without dropping trailing items on failure
 * - Exponential backoff RetryPolicy and Dead-Letter Queue (DLQ) recovery
 * - Idempotent deduplication policies (KEEP_ALL, COALESCE_LATEST, DROP_IF_PENDING)
 * - Reactive State<T> observables for KairoRuntime XML bindings and Async flushing
 */
public final class OfflineSyncQueue {
    public enum SyncStatus {
        IDLE,
        OFFLINE,
        SYNCING,
        RETRY_SCHEDULED,
        ERROR
    }

    public enum DuplicatePolicy {
        KEEP_ALL,
        COALESCE_LATEST,
        DROP_IF_PENDING
    }

    @FunctionalInterface
    public interface SyncExecutor {
        void execute(QueuedAction action) throws Exception;
    }

    public record RetryPolicy(
            int maxAttempts,
            long initialBackoffMillis,
            double backoffMultiplier,
            long maxBackoffMillis
    ) {
        public static final RetryPolicy DEFAULT = new RetryPolicy(3, 250L, 2.0, 30_000L);
        public static final RetryPolicy NONE = new RetryPolicy(1, 0L, 1.0, 0L);

        public RetryPolicy {
            if (maxAttempts < 1) {
                throw new IllegalArgumentException("maxAttempts must be >= 1");
            }
            if (initialBackoffMillis < 0) {
                throw new IllegalArgumentException("initialBackoffMillis must be >= 0");
            }
            if (backoffMultiplier < 1.0) {
                throw new IllegalArgumentException("backoffMultiplier must be >= 1.0");
            }
            if (maxBackoffMillis < 0) {
                throw new IllegalArgumentException("maxBackoffMillis must be >= 0");
            }
        }

        public long computeBackoffMillis(int failedAttemptCount) {
            if (initialBackoffMillis <= 0L || failedAttemptCount <= 0) {
                return 0L;
            }
            double raw = initialBackoffMillis * Math.pow(backoffMultiplier, Math.max(0, failedAttemptCount - 1));
            long rounded = raw >= Long.MAX_VALUE ? maxBackoffMillis : Math.round(raw);
            return maxBackoffMillis > 0L ? Math.min(maxBackoffMillis, rounded) : rounded;
        }
    }

    public record QueuedAction(
            String id,
            String actionType,
            String payload,
            long timestamp,
            String dedupeKey,
            int attempts,
            long nextRetryAtMillis,
            String lastError
    ) {
        public QueuedAction(String id, String actionType, String payload, long timestamp) {
            this(id, actionType, payload, timestamp, null, 0, 0L, null);
        }

        public QueuedAction {
            id = (id == null || id.isBlank()) ? UUID.randomUUID().toString() : id;
            actionType = Objects.requireNonNull(actionType, "actionType cannot be null");
            payload = payload != null ? payload : "";
            dedupeKey = (dedupeKey == null || dedupeKey.isBlank()) ? null : dedupeKey;
            attempts = Math.max(0, attempts);
            nextRetryAtMillis = Math.max(0L, nextRetryAtMillis);
        }
    }

    public record DeadLetterAction(
            QueuedAction action,
            String error,
            long failedAtMillis
    ) {
        public DeadLetterAction {
            Objects.requireNonNull(action, "action cannot be null");
        }
    }

    public record FlushResult(
            int attempted,
            int succeeded,
            int failed,
            int deadLettered,
            int remaining
    ) {
        public static FlushResult empty(int remaining) {
            return new FlushResult(0, 0, 0, 0, remaining);
        }
    }

    public record QueueSnapshot(
            boolean online,
            SyncStatus status,
            int pendingCount,
            int deadLetterCount,
            String lastError,
            long lastSyncedAtMillis
    ) {}

    public record QueueMetrics(
            long enqueuedCount,
            long coalescedCount,
            long droppedDuplicateCount,
            long succeededCount,
            long failedAttemptCount,
            long deadLetteredCount,
            int pendingCount,
            int deadLetterCount,
            boolean online,
            SyncStatus status
    ) {}

    private final Object lock = new Object();
    private final OfflineActionStore store;
    private final LongSupplier clock;
    private final List<QueuedAction> queue = new ArrayList<>();
    private final List<DeadLetterAction> deadLetters = new ArrayList<>();
    private final CopyOnWriteArrayList<Consumer<QueueSnapshot>> listeners = new CopyOnWriteArrayList<>();

    private final State<Boolean> onlineState;
    private final State<Integer> pendingCountState;
    private final State<Integer> deadLetterCountState;
    private final State<SyncStatus> syncStatusState;
    private final State<String> lastErrorState = State.of(null);
    private final State<Long> lastSyncedAtState = State.of(0L);

    private final AtomicLong enqueuedCount = new AtomicLong();
    private final AtomicLong coalescedCount = new AtomicLong();
    private final AtomicLong droppedDuplicateCount = new AtomicLong();
    private final AtomicLong succeededCount = new AtomicLong();
    private final AtomicLong failedAttemptCount = new AtomicLong();
    private final AtomicLong deadLetteredCount = new AtomicLong();

    private RetryPolicy retryPolicy;
    private DuplicatePolicy duplicatePolicy;
    private boolean preserveOrderOnFailure = true;
    private boolean online = true;
    private boolean flushing = false;
    private String lastError = null;
    private long lastSyncedAtMillis = 0L;
    private SyncExecutor syncExecutor = action -> {};

    public OfflineSyncQueue() {
        this(OfflineActionStore.inMemory(), RetryPolicy.DEFAULT, DuplicatePolicy.KEEP_ALL, System::currentTimeMillis);
    }

    public OfflineSyncQueue(OfflineActionStore store) {
        this(store, RetryPolicy.DEFAULT, DuplicatePolicy.KEEP_ALL, System::currentTimeMillis);
    }

    public OfflineSyncQueue(
            OfflineActionStore store,
            RetryPolicy retryPolicy,
            DuplicatePolicy duplicatePolicy,
            LongSupplier clock) {
        this.store = store != null ? store : OfflineActionStore.inMemory();
        this.retryPolicy = retryPolicy != null ? retryPolicy : RetryPolicy.DEFAULT;
        this.duplicatePolicy = duplicatePolicy != null ? duplicatePolicy : DuplicatePolicy.KEEP_ALL;
        this.clock = clock != null ? clock : System::currentTimeMillis;

        OfflineActionStore.QueuePersistenceState loaded = this.store.load();
        if (loaded != null) {
            this.queue.addAll(loaded.pending());
            this.deadLetters.addAll(loaded.deadLetters());
        }

        this.onlineState = State.of(this.online);
        this.pendingCountState = State.of(this.queue.size());
        this.deadLetterCountState = State.of(this.deadLetters.size());
        this.syncStatusState = State.of(computeStatusLocked());
    }

    public State<Boolean> onlineState() {
        return onlineState;
    }

    public State<Integer> pendingCountState() {
        return pendingCountState;
    }

    public State<Integer> deadLetterCountState() {
        return deadLetterCountState;
    }

    public State<SyncStatus> syncStatusState() {
        return syncStatusState;
    }

    public State<String> lastErrorState() {
        return lastErrorState;
    }

    public State<Long> lastSyncedAtState() {
        return lastSyncedAtState;
    }

    public void setRetryPolicy(RetryPolicy retryPolicy) {
        synchronized (lock) {
            this.retryPolicy = Objects.requireNonNull(retryPolicy, "retryPolicy cannot be null");
        }
    }

    public RetryPolicy retryPolicy() {
        synchronized (lock) {
            return retryPolicy;
        }
    }

    public void setDuplicatePolicy(DuplicatePolicy duplicatePolicy) {
        synchronized (lock) {
            this.duplicatePolicy = Objects.requireNonNull(duplicatePolicy, "duplicatePolicy cannot be null");
        }
    }

    public DuplicatePolicy duplicatePolicy() {
        synchronized (lock) {
            return duplicatePolicy;
        }
    }

    public void setPreserveOrderOnFailure(boolean preserveOrderOnFailure) {
        synchronized (lock) {
            this.preserveOrderOnFailure = preserveOrderOnFailure;
        }
    }

    public boolean isPreserveOrderOnFailure() {
        synchronized (lock) {
            return preserveOrderOnFailure;
        }
    }

    public void setOnline(boolean online) {
        boolean shouldFlush;
        QueueSnapshot snap;
        synchronized (lock) {
            boolean wasOffline = !this.online;
            this.online = online;
            shouldFlush = online && wasOffline && !queue.isEmpty() && !flushing;
            snap = snapshotLocked();
        }
        publishReactiveState(snap);
        if (shouldFlush) {
            flush();
        }
    }

    public boolean isOnline() {
        synchronized (lock) {
            return online;
        }
    }

    public void setSyncHandler(Consumer<QueuedAction> handler) {
        synchronized (lock) {
            if (handler == null) {
                this.syncExecutor = action -> {};
            } else {
                this.syncExecutor = handler::accept;
            }
        }
    }

    public void setActionExecutor(SyncExecutor executor) {
        synchronized (lock) {
            this.syncExecutor = executor != null ? executor : (action -> {});
        }
    }

    public QueuedAction enqueue(String actionType, String payload) {
        return enqueue(UUID.randomUUID().toString(), actionType, payload, null);
    }

    public QueuedAction enqueue(String id, String actionType, String payload) {
        return enqueue(id, actionType, payload, null);
    }

    public QueuedAction enqueue(String id, String actionType, String payload, String dedupeKey) {
        QueuedAction storedAction;
        boolean shouldFlush;
        QueueSnapshot snap;
        synchronized (lock) {
            long now = clock.getAsLong();
            QueuedAction incoming = new QueuedAction(id, actionType, payload, now, dedupeKey, 0, 0L, null);
            int existingIdx = findDuplicateIndexLocked(incoming);
            if (existingIdx >= 0 && duplicatePolicy == DuplicatePolicy.DROP_IF_PENDING) {
                droppedDuplicateCount.incrementAndGet();
                storedAction = queue.get(existingIdx);
                snap = snapshotLocked();
                shouldFlush = false;
            } else if (existingIdx >= 0 && duplicatePolicy == DuplicatePolicy.COALESCE_LATEST) {
                QueuedAction prev = queue.get(existingIdx);
                storedAction = new QueuedAction(
                        prev.id(),
                        incoming.actionType(),
                        incoming.payload(),
                        now,
                        incoming.dedupeKey() != null ? incoming.dedupeKey() : prev.dedupeKey(),
                        0,
                        0L,
                        null
                );
                queue.set(existingIdx, storedAction);
                coalescedCount.incrementAndGet();
                persistLocked();
                snap = snapshotLocked();
                shouldFlush = this.online && !this.flushing;
            } else {
                queue.add(incoming);
                storedAction = incoming;
                enqueuedCount.incrementAndGet();
                persistLocked();
                snap = snapshotLocked();
                shouldFlush = this.online && !this.flushing;
            }
        }
        publishReactiveState(snap);
        if (shouldFlush) {
            flush();
        }
        return storedAction;
    }

    public FlushResult flush() {
        return executeFlushPass(true);
    }

    public FlushResult flushDue() {
        return executeFlushPass(false);
    }

    public void flushAsync() {
        flushAsync(KairoSchedulers.io());
    }

    public void flushAsync(FutureState.Scheduler scheduler) {
        FutureState.Scheduler target = scheduler != null ? scheduler : KairoSchedulers.io();
        synchronized (lock) {
            if (!online || queue.isEmpty() || flushing) {
                return;
            }
        }
        target.execute(this::flushDue);
    }

    private FlushResult executeFlushPass(boolean ignoreBackoff) {
        SyncExecutor executorSnapshot;
        RetryPolicy policySnapshot;
        boolean preserveOrder;
        QueueSnapshot startSnap;

        synchronized (lock) {
            if (!online || queue.isEmpty() || flushing) {
                return FlushResult.empty(queue.size());
            }
            flushing = true;
            executorSnapshot = syncExecutor;
            policySnapshot = retryPolicy;
            preserveOrder = preserveOrderOnFailure;
            startSnap = snapshotLocked();
        }
        publishReactiveState(startSnap);

        int attempted = 0;
        int succeeded = 0;
        int failed = 0;
        int deadLettered = 0;
        Set<String> attemptedIds = new HashSet<>();

        try {
            while (true) {
                QueuedAction candidate = null;
                boolean stopPass = false;
                long now = clock.getAsLong();

                synchronized (lock) {
                    if (!online || queue.isEmpty()) {
                        break;
                    }
                    for (int i = 0; i < queue.size(); i++) {
                        QueuedAction item = queue.get(i);
                        if (attemptedIds.contains(item.id())) {
                            continue;
                        }
                        if (!ignoreBackoff && item.nextRetryAtMillis() > now) {
                            if (preserveOrder) {
                                stopPass = true;
                                break;
                            }
                            continue;
                        }
                        candidate = item;
                        break;
                    }
                }

                if (stopPass || candidate == null) {
                    break;
                }

                attemptedIds.add(candidate.id());
                attempted++;

                Exception failure = null;
                try {
                    executorSnapshot.execute(candidate);
                } catch (Exception ex) {
                    failure = ex;
                } catch (Throwable t) {
                    failure = new RuntimeException(t.getMessage() != null ? t.getMessage() : t.getClass().getSimpleName(), t);
                }

                QueueSnapshot stepSnap;
                boolean shouldAbort = false;

                synchronized (lock) {
                    int currentIdx = findIndexByIdLocked(candidate.id());
                    if (failure == null) {
                        succeeded++;
                        succeededCount.incrementAndGet();
                        lastSyncedAtMillis = clock.getAsLong();
                        lastError = null;
                        if (currentIdx >= 0) {
                            QueuedAction current = queue.get(currentIdx);
                            // Preserve if payload/timestamp was coalesced while in flight.
                            if (current.timestamp() == candidate.timestamp()
                                    && Objects.equals(current.payload(), candidate.payload())
                                    && Objects.equals(current.actionType(), candidate.actionType())) {
                                queue.remove(currentIdx);
                            } else {
                                // Updated while syncing; allow re-sync on subsequent pass if needed.
                                attemptedIds.remove(candidate.id());
                            }
                        }
                        persistLocked();
                    } else {
                        failed++;
                        failedAttemptCount.incrementAndGet();
                        String errMsg = extractErrorMessage(failure);
                        lastError = errMsg;
                        int nextAttempts = candidate.attempts() + 1;

                        if (nextAttempts >= policySnapshot.maxAttempts()) {
                            deadLettered++;
                            deadLetteredCount.incrementAndGet();
                            QueuedAction exhausted = new QueuedAction(
                                    candidate.id(),
                                    candidate.actionType(),
                                    candidate.payload(),
                                    candidate.timestamp(),
                                    candidate.dedupeKey(),
                                    nextAttempts,
                                    0L,
                                    errMsg
                            );
                            if (currentIdx >= 0) {
                                queue.remove(currentIdx);
                            }
                            deadLetters.add(new DeadLetterAction(exhausted, errMsg, clock.getAsLong()));
                            persistLocked();
                        } else {
                            long backoffMs = policySnapshot.computeBackoffMillis(nextAttempts);
                            long nextRetryAt = clock.getAsLong() + backoffMs;
                            QueuedAction retried = new QueuedAction(
                                    candidate.id(),
                                    candidate.actionType(),
                                    candidate.payload(),
                                    candidate.timestamp(),
                                    candidate.dedupeKey(),
                                    nextAttempts,
                                    nextRetryAt,
                                    errMsg
                            );
                            if (currentIdx >= 0) {
                                queue.set(currentIdx, retried);
                            } else {
                                queue.add(0, retried);
                            }
                            persistLocked();
                            if (preserveOrder) {
                                shouldAbort = true;
                            }
                        }
                    }
                    stepSnap = snapshotLocked();
                }

                publishReactiveState(stepSnap);
                if (shouldAbort) {
                    break;
                }
            }
        } finally {
            QueueSnapshot endSnap;
            synchronized (lock) {
                flushing = false;
                endSnap = snapshotLocked();
            }
            publishReactiveState(endSnap);
        }
        int remaining;
        synchronized (lock) {
            remaining = queue.size();
        }
        return new FlushResult(attempted, succeeded, failed, deadLettered, remaining);
    }

    public List<QueuedAction> getPendingActions() {
        synchronized (lock) {
            return Collections.unmodifiableList(new ArrayList<>(queue));
        }
    }

    public List<DeadLetterAction> getDeadLetterActions() {
        synchronized (lock) {
            return Collections.unmodifiableList(new ArrayList<>(deadLetters));
        }
    }

    public boolean removePending(String id) {
        if (id == null) return false;
        boolean removed = false;
        QueueSnapshot snap;
        synchronized (lock) {
            for (int i = 0; i < queue.size(); i++) {
                if (queue.get(i).id().equals(id)) {
                    queue.remove(i);
                    removed = true;
                    persistLocked();
                    break;
                }
            }
            snap = snapshotLocked();
        }
        if (removed) {
            publishReactiveState(snap);
        }
        return removed;
    }

    public boolean retryDeadLetter(String id) {
        if (id == null) return false;
        boolean moved = false;
        boolean shouldFlush = false;
        QueueSnapshot snap;
        synchronized (lock) {
            for (int i = 0; i < deadLetters.size(); i++) {
                DeadLetterAction dead = deadLetters.get(i);
                if (dead.action().id().equals(id)) {
                    deadLetters.remove(i);
                    QueuedAction reset = new QueuedAction(
                            dead.action().id(),
                            dead.action().actionType(),
                            dead.action().payload(),
                            clock.getAsLong(),
                            dead.action().dedupeKey(),
                            0,
                            0L,
                            null
                    );
                    queue.add(reset);
                    lastError = null;
                    persistLocked();
                    moved = true;
                    shouldFlush = online && !flushing;
                    break;
                }
            }
            snap = snapshotLocked();
        }
        if (moved) {
            publishReactiveState(snap);
            if (shouldFlush) {
                flush();
            }
        }
        return moved;
    }

    public int retryAllDeadLetters() {
        int count;
        boolean shouldFlush;
        QueueSnapshot snap;
        synchronized (lock) {
            count = deadLetters.size();
            if (count == 0) {
                return 0;
            }
            long now = clock.getAsLong();
            for (DeadLetterAction dead : deadLetters) {
                queue.add(new QueuedAction(
                        dead.action().id(),
                        dead.action().actionType(),
                        dead.action().payload(),
                        now,
                        dead.action().dedupeKey(),
                        0,
                        0L,
                        null
                ));
            }
            deadLetters.clear();
            lastError = null;
            persistLocked();
            shouldFlush = online && !flushing;
            snap = snapshotLocked();
        }
        publishReactiveState(snap);
        if (shouldFlush) {
            flush();
        }
        return count;
    }

    public void clearDeadLetters() {
        QueueSnapshot snap;
        synchronized (lock) {
            deadLetters.clear();
            persistLocked();
            snap = snapshotLocked();
        }
        publishReactiveState(snap);
    }

    public void clear() {
        QueueSnapshot snap;
        synchronized (lock) {
            queue.clear();
            deadLetters.clear();
            lastError = null;
            store.clear();
            snap = snapshotLocked();
        }
        publishReactiveState(snap);
    }

    public QueueSnapshot snapshot() {
        synchronized (lock) {
            return snapshotLocked();
        }
    }

    public QueueMetrics metrics() {
        synchronized (lock) {
            return new QueueMetrics(
                    enqueuedCount.get(),
                    coalescedCount.get(),
                    droppedDuplicateCount.get(),
                    succeededCount.get(),
                    failedAttemptCount.get(),
                    deadLetteredCount.get(),
                    queue.size(),
                    deadLetters.size(),
                    online,
                    computeStatusLocked()
            );
        }
    }

    public Disposable addListener(Consumer<QueueSnapshot> listener) {
        if (listener == null) {
            return Disposable.empty();
        }
        listeners.add(listener);
        return () -> listeners.remove(listener);
    }

    private int findDuplicateIndexLocked(QueuedAction incoming) {
        String key = incoming.dedupeKey();
        if (key != null) {
            for (int i = 0; i < queue.size(); i++) {
                if (key.equals(queue.get(i).dedupeKey())) {
                    return i;
                }
            }
        }
        for (int i = 0; i < queue.size(); i++) {
            if (incoming.id().equals(queue.get(i).id())) {
                return i;
            }
        }
        return -1;
    }

    private int findIndexByIdLocked(String id) {
        for (int i = 0; i < queue.size(); i++) {
            if (id.equals(queue.get(i).id())) {
                return i;
            }
        }
        return -1;
    }

    private void persistLocked() {
        store.save(new OfflineActionStore.QueuePersistenceState(queue, deadLetters));
    }

    private SyncStatus computeStatusLocked() {
        if (flushing) {
            return SyncStatus.SYNCING;
        }
        if (!online) {
            return SyncStatus.OFFLINE;
        }
        if (!deadLetters.isEmpty() && lastError != null) {
            return SyncStatus.ERROR;
        }
        if (!queue.isEmpty()) {
            for (QueuedAction a : queue) {
                if (a.attempts() > 0) {
                    return SyncStatus.RETRY_SCHEDULED;
                }
            }
            return SyncStatus.RETRY_SCHEDULED;
        }
        return lastError != null ? SyncStatus.ERROR : SyncStatus.IDLE;
    }

    private QueueSnapshot snapshotLocked() {
        return new QueueSnapshot(
                online,
                computeStatusLocked(),
                queue.size(),
                deadLetters.size(),
                lastError,
                lastSyncedAtMillis
        );
    }

    private void publishReactiveState(QueueSnapshot snap) {
        Runnable apply = () -> {
            State.transaction(() -> {
                onlineState.set(snap.online());
                pendingCountState.set(snap.pendingCount());
                deadLetterCountState.set(snap.deadLetterCount());
                syncStatusState.set(snap.status());
                lastErrorState.set(snap.lastError());
                lastSyncedAtState.set(snap.lastSyncedAtMillis());
            });
            for (Consumer<QueueSnapshot> listener : listeners) {
                try {
                    listener.accept(snap);
                } catch (RuntimeException ignored) {
                    // Isolate observer errors from queue progress.
                }
            }
        };

        FutureState.Scheduler ui = KairoSchedulers.ui();
        if (ui == KairoSchedulers.immediate()) {
            apply.run();
        } else {
            ui.execute(apply);
        }
    }

    private static String extractErrorMessage(Exception ex) {
        if (ex == null) {
            return "Unknown sync error";
        }
        String msg = ex.getMessage();
        return (msg != null && !msg.isBlank()) ? msg : ex.getClass().getSimpleName();
    }
}
