package dev.kairo.renderer.api;

import java.io.Serializable;
import java.util.Objects;

/**
 * Strongly typed value container representing property values across platforms (v1 and v2),
 * supporting strings, numbers, booleans, colors, resources, and binary blobs without
 * parsing overhead during render patching.
 */
public sealed interface TypedValue extends Serializable {
    enum Type { STRING, INT, LONG, DOUBLE, BOOLEAN, COLOR, RESOURCE, BYTES, OBJECT }

    Type type();

    record StringValue(String value) implements TypedValue {
        public StringValue { Objects.requireNonNull(value, "value cannot be null"); }
        @Override public Type type() { return Type.STRING; }
    }

    record IntValue(int value) implements TypedValue {
        @Override public Type type() { return Type.INT; }
    }

    record LongValue(long value) implements TypedValue {
        @Override public Type type() { return Type.LONG; }
    }

    record DoubleValue(double value) implements TypedValue {
        @Override public Type type() { return Type.DOUBLE; }
    }

    record BooleanValue(boolean value) implements TypedValue {
        @Override public Type type() { return Type.BOOLEAN; }
    }

    record ColorValue(String hexOrRgba) implements TypedValue {
        public ColorValue { Objects.requireNonNull(hexOrRgba, "hexOrRgba cannot be null"); }
        @Override public Type type() { return Type.COLOR; }
    }

    record ResourceValue(String pathOrUri) implements TypedValue {
        public ResourceValue { Objects.requireNonNull(pathOrUri, "pathOrUri cannot be null"); }
        @Override public Type type() { return Type.RESOURCE; }
    }

    record BytesValue(byte[] data) implements TypedValue {
        @Override public Type type() { return Type.BYTES; }
    }

    record ObjectValue(Object value) implements TypedValue {
        @Override public Type type() { return Type.OBJECT; }
    }

    static TypedValue of(Object val) {
        if (val instanceof TypedValue tv) return tv;
        if (val instanceof String s) return new StringValue(s);
        if (val instanceof Integer i) return new IntValue(i);
        if (val instanceof Long l) return new LongValue(l);
        if (val instanceof Double d) return new DoubleValue(d);
        if (val instanceof Boolean b) return new BooleanValue(b);
        if (val instanceof byte[] bytes) return new BytesValue(bytes);
        return new ObjectValue(val);
    }

    default String asString() {
        return switch (this) {
            case StringValue s -> s.value();
            case ColorValue c -> c.hexOrRgba();
            case ResourceValue r -> r.pathOrUri();
            case IntValue i -> String.valueOf(i.value());
            case LongValue l -> String.valueOf(l.value());
            case DoubleValue d -> String.valueOf(d.value());
            case BooleanValue b -> String.valueOf(b.value());
            case BytesValue ignored -> "[binary bytes]";
            case ObjectValue o -> o.value() != null ? o.value().toString() : "";
        };
    }
}
