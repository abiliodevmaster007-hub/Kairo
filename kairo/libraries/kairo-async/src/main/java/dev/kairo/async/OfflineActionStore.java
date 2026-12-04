package dev.kairo.async;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Neutral persistence contract for OfflineSyncQueue pending and dead-letter actions.
 * Implementations may store actions in memory, local files, SQLite/SharedPreferences,
 * or browser-backed storage without coupling kairo-async to platform APIs.
 */
public interface OfflineActionStore {
    record QueuePersistenceState(
            List<OfflineSyncQueue.QueuedAction> pending,
            List<OfflineSyncQueue.DeadLetterAction> deadLetters
    ) {
        public QueuePersistenceState {
            pending = pending == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(pending));
            deadLetters = deadLetters == null
                    ? Collections.emptyList()
                    : Collections.unmodifiableList(new ArrayList<>(deadLetters));
        }

        public static QueuePersistenceState empty() {
            return new QueuePersistenceState(Collections.emptyList(), Collections.emptyList());
        }
    }

    QueuePersistenceState load();

    void save(QueuePersistenceState state);

    default void clear() {
        save(QueuePersistenceState.empty());
    }

    static OfflineActionStore inMemory() {
        return new OfflineActionStore() {
            private QueuePersistenceState current = QueuePersistenceState.empty();

            @Override
            public synchronized QueuePersistenceState load() {
                return current;
            }

            @Override
            public synchronized void save(QueuePersistenceState state) {
                current = state == null ? QueuePersistenceState.empty() : state;
            }
        };
    }
}
