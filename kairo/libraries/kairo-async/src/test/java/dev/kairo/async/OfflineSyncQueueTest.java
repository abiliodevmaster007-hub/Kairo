package dev.kairo.async;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

final class OfflineSyncQueueTest {

    @Test
    void queuesActionsWhenOfflineAndFlushesWhenOnline() {
        OfflineSyncQueue queue = new OfflineSyncQueue();
        List<String> synced = new ArrayList<>();
        queue.setSyncHandler(action -> synced.add(action.actionType()));

        queue.setOnline(false);
        queue.enqueue("1", "update_task", "payload1");
        queue.enqueue("2", "complete_task", "payload2");

        assertThat(queue.getPendingActions()).hasSize(2);
        assertThat(queue.pendingCountState().get()).isEqualTo(2);
        assertThat(queue.syncStatusState().get()).isEqualTo(OfflineSyncQueue.SyncStatus.OFFLINE);
        assertThat(synced).isEmpty();

        queue.setOnline(true);
        assertThat(queue.getPendingActions()).isEmpty();
        assertThat(queue.pendingCountState().get()).isZero();
        assertThat(queue.syncStatusState().get()).isEqualTo(OfflineSyncQueue.SyncStatus.IDLE);
        assertThat(synced).containsExactly("update_task", "complete_task");
    }

    @Test
    void preservesTrailingQueuedActionsWhenHeadFailsAndRecoversOnSubsequentFlush() {
        OfflineSyncQueue queue = new OfflineSyncQueue();
        queue.setOnline(false);
        queue.enqueue("1", "create", "a");
        queue.enqueue("2", "update", "b");
        queue.enqueue("3", "complete", "c");

        AtomicBoolean failFirst = new AtomicBoolean(true);
        List<String> synced = new ArrayList<>();
        queue.setActionExecutor(action -> {
            if ("1".equals(action.id()) && failFirst.getAndSet(false)) {
                throw new IllegalStateException("Temporary network timeout");
            }
            synced.add(action.id());
        });

        queue.setOnline(true);
        assertThat(queue.metrics().failedAttemptCount()).isEqualTo(1L);
        // Actions 2 and 3 MUST NOT be dropped when action 1 fails in FIFO mode.
        assertThat(queue.getPendingActions())
                .extracting(OfflineSyncQueue.QueuedAction::id)
                .containsExactly("1", "2", "3");
        assertThat(queue.getPendingActions().get(0).attempts()).isEqualTo(1);
        assertThat(queue.lastErrorState().get()).isEqualTo("Temporary network timeout");

        OfflineSyncQueue.FlushResult recovery = queue.flush();
        assertThat(recovery.succeeded()).isEqualTo(3);
        assertThat(queue.getPendingActions()).isEmpty();
        assertThat(synced).containsExactly("1", "2", "3");
        assertThat(queue.lastErrorState().get()).isNull();
    }

    @Test
    void enforcesExponentialBackoffOnFlushDueAndMovesPoisonPillsToDeadLetterQueue() {
        AtomicLong fakeClock = new AtomicLong(1_000L);
        OfflineSyncQueue.RetryPolicy policy = new OfflineSyncQueue.RetryPolicy(3, 100L, 2.0, 1_000L);
        OfflineSyncQueue queue = new OfflineSyncQueue(
                OfflineActionStore.inMemory(),
                policy,
                OfflineSyncQueue.DuplicatePolicy.KEEP_ALL,
                fakeClock::get
        );

        List<String> synced = new ArrayList<>();
        queue.setOnline(false);
        queue.enqueue("poison", "bad_mutation", "broken");
        queue.enqueue("healthy", "good_mutation", "ok");

        queue.setActionExecutor(action -> {
            if ("poison".equals(action.id())) {
                throw new IllegalArgumentException("HTTP 422 validation error");
            }
            synced.add(action.id());
        });

        queue.setOnline(true);
        // Attempt 1 failed -> attempts=1, nextRetryAt = 1000 + 100 = 1100
        assertThat(queue.getPendingActions()).hasSize(2);
        assertThat(queue.getPendingActions().get(0).attempts()).isEqualTo(1);
        assertThat(synced).isEmpty();

        // Too early at 1050ms -> flushDue skips retry
        fakeClock.set(1_050L);
        OfflineSyncQueue.FlushResult skipped = queue.flushDue();
        assertThat(skipped.attempted()).isZero();

        // Attempt 2 at 1100ms -> attempts=2, nextRetryAt = 1100 + 200 = 1300
        fakeClock.set(1_100L);
        queue.flushDue();
        assertThat(queue.getPendingActions().get(0).attempts()).isEqualTo(2);

        // Attempt 3 at 1300ms -> reaches maxAttempts(3), moves to deadLetters, and healthy proceeds!
        fakeClock.set(1_300L);
        OfflineSyncQueue.FlushResult finalPass = queue.flushDue();
        assertThat(finalPass.deadLettered()).isEqualTo(1);
        assertThat(finalPass.succeeded()).isEqualTo(1);
        assertThat(queue.getPendingActions()).isEmpty();
        assertThat(queue.getDeadLetterActions()).hasSize(1);
        assertThat(queue.getDeadLetterActions().get(0).action().id()).isEqualTo("poison");
        assertThat(queue.deadLetterCountState().get()).isEqualTo(1);
        assertThat(synced).containsExactly("healthy");

        // Recover poison pill after handler bug is fixed
        queue.setActionExecutor(action -> synced.add("recovered:" + action.id()));
        assertThat(queue.retryDeadLetter("poison")).isTrue();
        assertThat(queue.getDeadLetterActions()).isEmpty();
        assertThat(synced).containsExactly("healthy", "recovered:poison");
    }

    @Test
    void persistsAndReloadsPendingAndDeadLetterActionsAcrossRestart(@TempDir Path tempDir) {
        Path storeFile = tempDir.resolve("offline-queue.dat");
        AtomicLong clock = new AtomicLong(5_000L);

        OfflineSyncQueue firstInstance = new OfflineSyncQueue(
                new FileOfflineActionStore(storeFile),
                new OfflineSyncQueue.RetryPolicy(2, 0L, 1.0, 0L),
                OfflineSyncQueue.DuplicatePolicy.COALESCE_LATEST,
                clock::get
        );
        firstInstance.setOnline(false);
        firstInstance.enqueue("t1", "edit_note", "Line 1\nLine 2\t\"quoted\"\\", "note:42");
        firstInstance.enqueue("t2", "edit_note", "Updated\nLine 2", "note:42");
        firstInstance.enqueue("t3", "sync_profile", "bio=kairo", "profile");

        // Trigger dead-letter on t1/t2 (which coalesced) while keeping t3 queued offline after
        AtomicInteger calls = new AtomicInteger();
        firstInstance.setActionExecutor(action -> {
            calls.incrementAndGet();
            if ("note:42".equals(action.dedupeKey())) {
                throw new RuntimeException("Permanent\nFailure\tDetails");
            }
            throw new RuntimeException("Transient\tNetwork");
        });
        firstInstance.setOnline(true);
        // Retry once more to exhaust maxAttempts=2 for note:42, then go offline before t3 exhausts
        firstInstance.flush();
        firstInstance.setOnline(false);

        assertThat(firstInstance.getDeadLetterActions()).hasSize(1);
        assertThat(firstInstance.getPendingActions()).hasSize(1);

        // Recreate queue from disk after simulated process restart
        OfflineSyncQueue restarted = new OfflineSyncQueue(new FileOfflineActionStore(storeFile));
        assertThat(restarted.getDeadLetterActions()).hasSize(1);
        assertThat(restarted.getDeadLetterActions().get(0).action().payload()).isEqualTo("Updated\nLine 2");
        assertThat(restarted.getDeadLetterActions().get(0).error()).isEqualTo("Permanent\nFailure\tDetails");
        assertThat(restarted.getPendingActions()).hasSize(1);
        assertThat(restarted.getPendingActions().get(0).actionType()).isEqualTo("sync_profile");
        assertThat(restarted.getPendingActions().get(0).payload()).isEqualTo("bio=kairo");

        assertThat(restarted.isOnline()).isTrue();
        assertThat(restarted.isOnline()).isTrue();
        List<String> flushed = new ArrayList<>();
        restarted.setActionExecutor(action -> flushed.add(action.actionType() + ":" + action.payload()));
        restarted.setOnline(true);

        assertThat(flushed).containsExactly("sync_profile:bio=kairo");
        assertThat(restarted.getPendingActions()).isEmpty();
    }

    @Test
    void respectsDuplicatePoliciesDropAndCoalesce() {
        OfflineSyncQueue dropQueue = new OfflineSyncQueue();
        dropQueue.setDuplicatePolicy(OfflineSyncQueue.DuplicatePolicy.DROP_IF_PENDING);
        dropQueue.setOnline(false);

        dropQueue.enqueue("a", "toggle", "v1", "task:1");
        dropQueue.enqueue("b", "toggle", "v2", "task:1");

        assertThat(dropQueue.getPendingActions()).hasSize(1);
        assertThat(dropQueue.getPendingActions().get(0).payload()).isEqualTo("v1");
        assertThat(dropQueue.metrics().droppedDuplicateCount()).isEqualTo(1L);

        OfflineSyncQueue coalesceQueue = new OfflineSyncQueue();
        coalesceQueue.setDuplicatePolicy(OfflineSyncQueue.DuplicatePolicy.COALESCE_LATEST);
        coalesceQueue.setOnline(false);

        coalesceQueue.enqueue("a", "rename", "First", "task:9");
        coalesceQueue.enqueue("b", "rename", "Latest", "task:9");

        assertThat(coalesceQueue.getPendingActions()).hasSize(1);
        assertThat(coalesceQueue.getPendingActions().get(0).payload()).isEqualTo("Latest");
        assertThat(coalesceQueue.metrics().coalescedCount()).isEqualTo(1L);
    }
}
