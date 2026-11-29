package dev.kairo.runtime.introspection;

import dev.kairo.state.ReactiveSource;
import dev.kairo.state.State;

import java.util.function.Function;

/**
 * Introspected property descriptor for a model, KairoView state object, or data item.
 */
public final class PropertyMetadata {
    private final String name;
    private final Class<?> valueType;
    private final Class<?> elementType;
    private final boolean writableState;
    private final boolean reactive;
    private final Function<Object, Object> rawReader;

    public PropertyMetadata(
            String name,
            Class<?> valueType,
            Class<?> elementType,
            boolean writableState,
            boolean reactive,
            Function<Object, Object> rawReader) {
        this.name = name;
        this.valueType = valueType == null ? Object.class : valueType;
        this.elementType = elementType == null ? Object.class : elementType;
        this.writableState = writableState;
        this.reactive = reactive;
        this.rawReader = rawReader;
    }

    public String name() { return name; }
    public Class<?> valueType() { return valueType; }
    public Class<?> elementType() { return elementType; }
    public boolean writableState() { return writableState; }
    public boolean reactive() { return reactive; }

    public Object readRaw(Object target) {
        return target == null ? null : rawReader.apply(target);
    }

    @SuppressWarnings("unchecked")
    public State<Object> readWritableState(Object target) {
        Object raw = readRaw(target);
        return raw instanceof State<?> s ? (State<Object>) s : null;
    }

    public ReactiveSource readReactiveSource(Object target) {
        Object raw = readRaw(target);
        return raw instanceof ReactiveSource rs ? rs : null;
    }
}
