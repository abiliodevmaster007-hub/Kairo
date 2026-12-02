package dev.kairo.async;

import org.junit.jupiter.api.Test;
import java.util.ArrayList;
import java.util.List;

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
        assertThat(synced).isEmpty();

        queue.setOnline(true);
        assertThat(queue.getPendingActions()).isEmpty();
        assertThat(synced).containsExactly("update_task", "complete_task");
    }
}
