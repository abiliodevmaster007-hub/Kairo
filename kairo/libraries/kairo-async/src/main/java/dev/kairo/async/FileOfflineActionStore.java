package dev.kairo.async;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * Atomic UTF-8 file-backed store for OfflineSyncQueue.
 * Uses only Android-safe JDK APIs (no Files.readString/writeString or Java 11+ String helpers)
 * so Kairo architecture checks pass cleanly on both JVM and Android ART.
 */
public final class FileOfflineActionStore implements OfflineActionStore {
    private static final String HEADER = "KAIRO_OFFLINE_QUEUE_V1";
    private final Path filePath;

    public FileOfflineActionStore(Path filePath) {
        this.filePath = Objects.requireNonNull(filePath, "filePath cannot be null");
    }

    public Path filePath() {
        return filePath;
    }

    @Override
    public synchronized QueuePersistenceState load() {
        if (!Files.exists(filePath)) {
            return QueuePersistenceState.empty();
        }
        try {
            byte[] rawBytes = readFileBytes(filePath);
            if (rawBytes.length == 0) {
                return QueuePersistenceState.empty();
            }
            String content = new String(rawBytes, StandardCharsets.UTF_8);
            List<OfflineSyncQueue.QueuedAction> pending = new ArrayList<>();
            List<OfflineSyncQueue.DeadLetterAction> deadLetters = new ArrayList<>();

            int start = 0;
            int len = content.length();
            boolean sawHeader = false;
            while (start <= len) {
                int nl = content.indexOf('\n', start);
                String line = nl >= 0 ? content.substring(start, nl) : content.substring(start);
                if (line.endsWith("\r")) {
                    line = line.substring(0, line.length() - 1);
                }
                start = nl >= 0 ? nl + 1 : len + 1;

                if (line.isEmpty()) {
                    continue;
                }
                if (!sawHeader && HEADER.equals(line)) {
                    sawHeader = true;
                    continue;
                }
                parseLine(line, pending, deadLetters);
            }
            return new QueuePersistenceState(pending, deadLetters);
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to load offline action store from " + filePath, ex);
        }
    }

    @Override
    public synchronized void save(QueuePersistenceState state) {
        QueuePersistenceState safe = state == null ? QueuePersistenceState.empty() : state;
        StringBuilder sb = new StringBuilder();
        sb.append(HEADER).append('\n');

        for (OfflineSyncQueue.QueuedAction action : safe.pending()) {
            appendPendingRecord(sb, action);
        }
        for (OfflineSyncQueue.DeadLetterAction dead : safe.deadLetters()) {
            appendDeadLetterRecord(sb, dead);
        }

        byte[] bytes = sb.toString().getBytes(StandardCharsets.UTF_8);
        try {
            Path parent = filePath.getParent();
            if (parent != null && !Files.exists(parent)) {
                Files.createDirectories(parent);
            }
            Path tempFile = parent != null
                    ? parent.resolve(filePath.getFileName().toString() + ".tmp")
                    : filePath.resolveSibling(filePath.getFileName().toString() + ".tmp");
            Files.write(tempFile, bytes);
            try {
                Files.move(tempFile, filePath, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            } catch (AtomicMoveNotSupportedException ignored) {
                Files.move(tempFile, filePath, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to save offline action store to " + filePath, ex);
        }
    }

    @Override
    public synchronized void clear() {
        try {
            if (Files.exists(filePath)) {
                Files.delete(filePath);
            }
        } catch (IOException ex) {
            throw new IllegalStateException("Failed to clear offline action store at " + filePath, ex);
        }
    }

    private static void appendPendingRecord(StringBuilder sb, OfflineSyncQueue.QueuedAction a) {
        sb.append("P\t")
                .append(escape(a.id())).append('\t')
                .append(escape(a.actionType())).append('\t')
                .append(escape(a.payload())).append('\t')
                .append(a.timestamp()).append('\t')
                .append(escapeNullable(a.dedupeKey())).append('\t')
                .append(a.attempts()).append('\t')
                .append(a.nextRetryAtMillis()).append('\t')
                .append(escapeNullable(a.lastError()))
                .append('\n');
    }

    private static void appendDeadLetterRecord(StringBuilder sb, OfflineSyncQueue.DeadLetterAction d) {
        OfflineSyncQueue.QueuedAction a = d.action();
        sb.append("D\t")
                .append(escape(a.id())).append('\t')
                .append(escape(a.actionType())).append('\t')
                .append(escape(a.payload())).append('\t')
                .append(a.timestamp()).append('\t')
                .append(escapeNullable(a.dedupeKey())).append('\t')
                .append(a.attempts()).append('\t')
                .append(a.nextRetryAtMillis()).append('\t')
                .append(escapeNullable(a.lastError())).append('\t')
                .append(escapeNullable(d.error())).append('\t')
                .append(d.failedAtMillis())
                .append('\n');
    }

    private static void parseLine(
            String line,
            List<OfflineSyncQueue.QueuedAction> pending,
            List<OfflineSyncQueue.DeadLetterAction> deadLetters) {
        List<String> cols = splitTabs(line);
        if (cols.isEmpty()) {
            return;
        }
        String kind = cols.get(0);
        if ("P".equals(kind) && cols.size() >= 9) {
            OfflineSyncQueue.QueuedAction action = parseAction(cols, 1);
            if (action != null) {
                pending.add(action);
            }
        } else if ("D".equals(kind) && cols.size() >= 11) {
            OfflineSyncQueue.QueuedAction action = parseAction(cols, 1);
            if (action != null) {
                String error = unescapeNullable(cols.get(9));
                long failedAt = parseLong(cols.get(10), System.currentTimeMillis());
                deadLetters.add(new OfflineSyncQueue.DeadLetterAction(action, error, failedAt));
            }
        }
    }

    private static OfflineSyncQueue.QueuedAction parseAction(List<String> cols, int offset) {
        String id = unescapeNullable(cols.get(offset));
        String actionType = unescapeNullable(cols.get(offset + 1));
        if (id == null || actionType == null) {
            return null;
        }
        String payload = unescape(cols.get(offset + 2));
        long timestamp = parseLong(cols.get(offset + 3), 0L);
        String dedupeKey = unescapeNullable(cols.get(offset + 4));
        int attempts = (int) parseLong(cols.get(offset + 5), 0L);
        long nextRetryAt = parseLong(cols.get(offset + 6), 0L);
        String lastError = unescapeNullable(cols.get(offset + 7));
        return new OfflineSyncQueue.QueuedAction(
                id,
                actionType,
                payload,
                timestamp,
                dedupeKey,
                attempts,
                nextRetryAt,
                lastError
        );
    }

    private static long parseLong(String raw, long fallback) {
        if (raw == null || raw.isEmpty()) {
            return fallback;
        }
        try {
            return Long.parseLong(raw);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private static List<String> splitTabs(String line) {
        List<String> parts = new ArrayList<>();
        int start = 0;
        int len = line.length();
        for (int i = 0; i <= len; i++) {
            if (i == len || line.charAt(i) == '\t') {
                parts.add(line.substring(start, i));
                start = i + 1;
            }
        }
        return parts;
    }

    private static String escapeNullable(String raw) {
        if (raw == null) {
            return "\\0";
        }
        return escape(raw);
    }

    private static String unescapeNullable(String raw) {
        if ("\\0".equals(raw)) {
            return null;
        }
        return unescape(raw);
    }

    private static String escape(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length() + 8);
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            switch (c) {
                case '\\' -> sb.append("\\\\");
                case '\t' -> sb.append("\\t");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                default -> sb.append(c);
            }
        }
        return sb.toString();
    }

    private static String unescape(String raw) {
        if (raw == null || raw.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder(raw.length());
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c == '\\' && i + 1 < raw.length()) {
                char next = raw.charAt(i + 1);
                switch (next) {
                    case '\\' -> sb.append('\\');
                    case 't' -> sb.append('\t');
                    case 'n' -> sb.append('\n');
                    case 'r' -> sb.append('\r');
                    case '0' -> {
                        // empty
                    }
                    default -> sb.append(next);
                }
                i++;
            } else {
                sb.append(c);
            }
        }
        return sb.toString();
    }

    private static byte[] readFileBytes(Path file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        try (InputStream in = Files.newInputStream(file)) {
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) {
                    out.write(buf, 0, n);
                }
            }
        }
        return out.toByteArray();
    }
}
