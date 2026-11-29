package dev.kairo.navigation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;

/**
 * Platform-independent navigation transition specification (none, fade, slide, or custom)
 * with automatic back-direction reversal.
 */
public final class Transition {
    public enum Type {
        NONE,
        FADE,
        SLIDE,
        CUSTOM
    }

    public enum Direction {
        NONE,
        LEFT,
        RIGHT,
        UP,
        DOWN;

        public Direction reversed() {
            return switch (this) {
                case LEFT -> RIGHT;
                case RIGHT -> LEFT;
                case UP -> DOWN;
                case DOWN -> UP;
                case NONE -> NONE;
            };
        }
    }

    private static final int DEFAULT_DURATION_MILLIS = 260;
    private static final Transition NONE_INSTANCE = new Transition(Type.NONE, Direction.NONE, 0, "none", Map.of());
    private static final Transition FADE_INSTANCE = new Transition(Type.FADE, Direction.NONE, DEFAULT_DURATION_MILLIS, "fade", Map.of());
    private static final Transition SLIDE_LEFT_INSTANCE = new Transition(Type.SLIDE, Direction.LEFT, DEFAULT_DURATION_MILLIS, "slide", Map.of());
    private static final Transition SLIDE_RIGHT_INSTANCE = new Transition(Type.SLIDE, Direction.RIGHT, DEFAULT_DURATION_MILLIS, "slide", Map.of());
    private static final Transition SLIDE_UP_INSTANCE = new Transition(Type.SLIDE, Direction.UP, DEFAULT_DURATION_MILLIS, "slide", Map.of());
    private static final Transition SLIDE_DOWN_INSTANCE = new Transition(Type.SLIDE, Direction.DOWN, DEFAULT_DURATION_MILLIS, "slide", Map.of());

    private final Type type;
    private final Direction direction;
    private final int durationMillis;
    private final String name;
    private final Map<String, String> options;

    private Transition(
            Type type,
            Direction direction,
            int durationMillis,
            String name,
            Map<String, String> options) {
        this.type = type;
        this.direction = direction;
        this.durationMillis = Math.max(0, durationMillis);
        this.name = name;
        this.options = options == null || options.isEmpty()
                ? Collections.emptyMap()
                : Collections.unmodifiableMap(new LinkedHashMap<>(options));
    }

    public static Transition none() {
        return NONE_INSTANCE;
    }

    public static Transition fade() {
        return FADE_INSTANCE;
    }

    public static Transition fade(int durationMillis) {
        return new Transition(Type.FADE, Direction.NONE, durationMillis, "fade", Map.of());
    }

    public static Transition slideLeft() {
        return SLIDE_LEFT_INSTANCE;
    }

    public static Transition slideRight() {
        return SLIDE_RIGHT_INSTANCE;
    }

    public static Transition slideUp() {
        return SLIDE_UP_INSTANCE;
    }

    public static Transition slideDown() {
        return SLIDE_DOWN_INSTANCE;
    }

    public static Transition slide(Direction direction, int durationMillis) {
        Direction resolved = direction == null || direction == Direction.NONE ? Direction.LEFT : direction;
        return new Transition(Type.SLIDE, resolved, durationMillis, "slide", Map.of());
    }

    public static Transition custom(String name) {
        return custom(name, DEFAULT_DURATION_MILLIS, Map.of());
    }

    public static Transition custom(String name, int durationMillis, Map<String, String> options) {
        if (name == null || name.trim().isEmpty()) {
            throw new IllegalArgumentException("Custom transition name cannot be null or blank");
        }
        return new Transition(Type.CUSTOM, Direction.NONE, durationMillis, name.trim(), options);
    }

    public static Transition fromName(String rawSpec) {
        if (rawSpec == null || rawSpec.trim().isEmpty()) {
            return NONE_INSTANCE;
        }
        String trimmed = rawSpec.trim();
        String lower = trimmed.toLowerCase(Locale.ROOT);
        return switch (lower) {
            case "none" -> NONE_INSTANCE;
            case "fade" -> FADE_INSTANCE;
            case "slide", "slideleft", "slide-left", "slide_left" -> SLIDE_LEFT_INSTANCE;
            case "slideright", "slide-right", "slide_right" -> SLIDE_RIGHT_INSTANCE;
            case "slideup", "slide-up", "slide_up" -> SLIDE_UP_INSTANCE;
            case "slidedown", "slide-down", "slide_down" -> SLIDE_DOWN_INSTANCE;
            default -> custom(trimmed);
        };
    }

    public Type type() { return type; }
    public Direction direction() { return direction; }
    public int durationMillis() { return durationMillis; }
    public String name() { return name; }
    public Map<String, String> options() { return options; }

    public Transition reversed() {
        if (type != Type.SLIDE || direction == Direction.NONE) {
            return this;
        }
        return new Transition(Type.SLIDE, direction.reversed(), durationMillis, name, options);
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof Transition other)) return false;
        return durationMillis == other.durationMillis
                && type == other.type
                && direction == other.direction
                && Objects.equals(name, other.name)
                && Objects.equals(options, other.options);
    }

    @Override
    public int hashCode() {
        return Objects.hash(type, direction, durationMillis, name, options);
    }

    @Override
    public String toString() {
        if (type == Type.SLIDE) {
            return "Transition(SLIDE:" + direction + ", " + durationMillis + "ms)";
        }
        return "Transition(" + name + ", " + durationMillis + "ms)";
    }
}
