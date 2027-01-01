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
        if (this instanceof StringValue s) return s.value();
        if (this instanceof ColorValue c) return c.hexOrRgba();
        if (this instanceof ResourceValue r) return r.pathOrUri();
        if (this instanceof IntValue i) return String.valueOf(i.value());
        if (this instanceof LongValue l) return String.valueOf(l.value());
        if (this instanceof DoubleValue d) return String.valueOf(d.value());
        if (this instanceof BooleanValue b) return String.valueOf(b.value());
        if (this instanceof BytesValue) return "[binary bytes]";
        if (this instanceof ObjectValue o) return o.value() != null ? o.value().toString() : "";
        return "";
    }
}
