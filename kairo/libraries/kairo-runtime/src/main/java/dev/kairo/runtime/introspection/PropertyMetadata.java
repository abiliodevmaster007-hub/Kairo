package dev.kairo.runtime.introspection;

import dev.kairo.state.ReactiveSource;
import dev.kairo.state.State;

import java.util.function.BiConsumer;
import java.util.function.Function;

/**
 * Introspected property descriptor for a KairoView, optional controller, ScreenModel, record, or data item.
 */
public final class PropertyMetadata {
    private final String name;
    private final Class<?> valueType;
    private final Class<?> elementType;
    private final boolean writableState;
    private final boolean reactive;
    private final boolean uiState;
    private final boolean stateless;
    private final boolean computedMethod;
    private final Function<Object, Object> rawReader;
    private final BiConsumer<Object, Object> rawWriter;

    public PropertyMetadata(
            String name,
            Class<?> valueType,
            Class<?> elementType,
            boolean writableState,
            boolean reactive,
            Function<Object, Object> rawReader) {
        this(name, valueType, elementType, writableState, reactive, false, false, false, rawReader, null);
    }

    public PropertyMetadata(
            String name,
            Class<?> valueType,
            Class<?> elementType,
            boolean writableState,
            boolean reactive,
            boolean uiState,
            boolean stateless,
            boolean computedMethod,
            Function<Object, Object> rawReader,
            BiConsumer<Object, Object> rawWriter) {
        this.name = name;
        this.valueType = valueType == null ? Object.class : valueType;
        this.elementType = elementType == null ? Object.class : elementType;
        this.writableState = writableState;
        this.reactive = reactive;
        this.uiState = uiState;
        this.stateless = stateless;
        this.computedMethod = computedMethod;
        this.rawReader = rawReader;
        this.rawWriter = rawWriter;
    }

    public String name() { return name; }
    public Class<?> valueType() { return valueType; }
    public Class<?> elementType() { return elementType; }
    public boolean writableState() { return writableState; }
    public boolean reactive() { return reactive; }
    public boolean uiState() { return uiState; }
    public boolean stateless() { return stateless; }
    public boolean computedMethod() { return computedMethod; }
    public boolean writableField() { return rawWriter != null; }

    public Object readRaw(Object target) {
        return target == null ? null : rawReader.apply(target);
    }

    public void writeRaw(Object target, Object value) {
        if (target == null || rawWriter == null) {
            return;
        }
        rawWriter.accept(target, value);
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
