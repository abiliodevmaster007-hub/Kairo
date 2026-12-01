package dev.kairo.core;

import java.util.Objects;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Logical identity inside Kairo's virtual UI tree. Distinct from native renderer handles.
 */
public record KairoId(long value, String logicalId) {
    private static final AtomicLong SEQUENCE = new AtomicLong(1);

    public KairoId {
        if (value <= 0) {
            throw new IllegalArgumentException("KairoId value must be positive");
        }
    }

    public static KairoId next(String logicalId) {
        return new KairoId(SEQUENCE.getAndIncrement(), logicalId);
    }

    public static KairoId anonymous() {
        return new KairoId(SEQUENCE.getAndIncrement(), null);
    }

    public static KairoId of(String raw) {
        if (raw == null || raw.isBlank()) {
            return new KairoId(1, null);
        }
        String trimmed = raw.trim();
        if (trimmed.startsWith("KairoId#") && trimmed.endsWith(")")) {
            int openParen = trimmed.lastIndexOf('(');
            if (openParen > 8) {
                String logical = trimmed.substring(8, openParen);
                String numPart = trimmed.substring(openParen + 1, trimmed.length() - 1);
                try {
                    return new KairoId(Long.parseLong(numPart), logical);
                } catch (NumberFormatException ignored) {}
            }
        } else if (trimmed.startsWith("KairoId(") && trimmed.endsWith(")")) {
            String numPart = trimmed.substring(8, trimmed.length() - 1);
            try {
                return new KairoId(Long.parseLong(numPart), null);
            } catch (NumberFormatException ignored) {}
        }
        try {
            long val = Long.parseLong(trimmed);
            return new KairoId(val, null);
        } catch (NumberFormatException e) {
            return new KairoId(1, trimmed);
        }
    }

    public boolean hasLogicalId() {
        return logicalId != null && !logicalId.isBlank();
    }

    @Override
    public String toString() {
        return hasLogicalId() ? "KairoId#" + logicalId + "(" + value + ")" : "KairoId(" + value + ")";
    }

    @Override
    public boolean equals(Object o) {
        if (this == o) return true;
        if (!(o instanceof KairoId other)) return false;
        return value == other.value && Objects.equals(logicalId, other.logicalId);
    }
}
