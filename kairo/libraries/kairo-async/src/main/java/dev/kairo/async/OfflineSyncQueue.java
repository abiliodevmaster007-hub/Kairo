package dev.kairo.async;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.function.Consumer;

/**
 * Offline-first action queue that queues mutations/actions when offline
 * and automatically flushes/syncs them when connection is restored.
 */
public final class OfflineSyncQueue {
    public record QueuedAction(String id, String actionType, String payload, long timestamp) {}

    private final List<QueuedAction> queue = new ArrayList<>();
    private boolean online = true;
    private Consumer<QueuedAction> syncHandler = action -> {};

    public synchronized void setOnline(boolean online) {
        boolean wasOffline = !this.online;
        this.online = online;
        if (online && wasOffline) {
            flush();
        }
    }

    public synchronized boolean isOnline() {
        return online;
    }

    public synchronized void setSyncHandler(Consumer<QueuedAction> handler) {
        this.syncHandler = handler != null ? handler : action -> {};
    }

    public synchronized void enqueue(String id, String actionType, String payload) {
        QueuedAction action = new QueuedAction(id, actionType, payload != null ? payload : "", System.currentTimeMillis());
        queue.add(action);
        if (online) {
            flush();
        }
    }

    public synchronized void flush() {
        if (!online || queue.isEmpty()) return;
        List<QueuedAction> toFlush = new ArrayList<>(queue);
        queue.clear();
        for (QueuedAction action : toFlush) {
            try {
                syncHandler.accept(action);
            } catch (Exception e) {
                queue.add(action);
                break;
            }
        }
    }

    public synchronized List<QueuedAction> getPendingActions() {
        return Collections.unmodifiableList(new ArrayList<>(queue));
    }

    public synchronized void clear() {
        queue.clear();
    }
}
