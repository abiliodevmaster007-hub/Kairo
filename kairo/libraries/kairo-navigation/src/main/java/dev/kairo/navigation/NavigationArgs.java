package dev.kairo.navigation;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

/**
 * Platform-independent typed argument container transported between Kairo Views
 * without Android Bundle dependencies.
 */
public final class NavigationArgs {
    private static final NavigationArgs EMPTY = new NavigationArgs(Map.of());

    private final Map<String, Object> values;

    private NavigationArgs(Map<String, Object> values) {
        if (values == null || values.isEmpty()) {
            this.values = Collections.emptyMap();
        } else {
            this.values = Collections.unmodifiableMap(new LinkedHashMap<>(values));
        }
    }

    public static NavigationArgs empty() {
        return EMPTY;
    }

    public static NavigationArgs of(Map<String, ?> values) {
        if (values == null || values.isEmpty()) {
            return EMPTY;
        }
        return new NavigationArgs(new LinkedHashMap<>(values));
    }

    public static NavigationArgs of(String key1, Object value1) {
        Map<String, Object> map = new LinkedHashMap<>(1);
        putChecked(map, key1, value1);
        return new NavigationArgs(map);
    }

    public static NavigationArgs of(String key1, Object value1, String key2, Object value2) {
        Map<String, Object> map = new LinkedHashMap<>(2);
        putChecked(map, key1, value1);
        putChecked(map, key2, value2);
        return new NavigationArgs(map);
    }

    public static NavigationArgs of(
            String key1, Object value1,
            String key2, Object value2,
            String key3, Object value3) {
        Map<String, Object> map = new LinkedHashMap<>(3);
        putChecked(map, key1, value1);
        putChecked(map, key2, value2);
        putChecked(map, key3, value3);
        return new NavigationArgs(map);
    }

    public static NavigationArgs of(
            String key1, Object value1,
            String key2, Object value2,
            String key3, Object value3,
            String key4, Object value4) {
        Map<String, Object> map = new LinkedHashMap<>(4);
        putChecked(map, key1, value1);
        putChecked(map, key2, value2);
        putChecked(map, key3, value3);
        putChecked(map, key4, value4);
        return new NavigationArgs(map);
    }

    public static NavigationArgs ofEntries(Object... keyValues) {
        if (keyValues == null || keyValues.length == 0) {
            return EMPTY;
        }
        if ((keyValues.length & 1) != 0) {
            throw new IllegalArgumentException("NavigationArgs.ofEntries requires key-value pairs");
        }
        Map<String, Object> map = new LinkedHashMap<>(keyValues.length / 2);
        for (int i = 0; i < keyValues.length; i += 2) {
            if (!(keyValues[i] instanceof String key)) {
                throw new IllegalArgumentException("NavigationArgs key at index " + i + " must be a String");
            }
            putChecked(map, key, keyValues[i + 1]);
        }
        return new NavigationArgs(map);
    }

    public static Builder builder() {
        return new Builder();
    }

    public static final class Builder {
        private final Map<String, Object> map = new LinkedHashMap<>();

        public Builder set(String key, Object value) {
            putChecked(map, key, value);
            return this;
        }

        public Builder putAll(Map<String, ?> entries) {
            if (entries != null) {
                for (Map.Entry<String, ?> e : entries.entrySet()) {
                    putChecked(map, e.getKey(), e.getValue());
                }
            }
            return this;
        }

        public NavigationArgs build() {
            return map.isEmpty() ? EMPTY : new NavigationArgs(map);
        }
    }

    private static void putChecked(Map<String, Object> map, String key, Object value) {
        if (key == null || key.trim().isEmpty()) {
            throw new IllegalArgumentException("NavigationArgs key cannot be null or blank");
        }
        map.put(key.trim(), value);
    }

    public NavigationArgs withFallbackParams(Map<String, String> params, Map<String, String> queryParams) {
        boolean hasParams = params != null && !params.isEmpty();
        boolean hasQuery = queryParams != null && !queryParams.isEmpty();
        if (!hasParams && !hasQuery) {
            return this;
        }
        Map<String, Object> merged = new LinkedHashMap<>();
        if (hasQuery) {
            merged.putAll(queryParams);
        }
        if (hasParams) {
            merged.putAll(params);
        }
        merged.putAll(values);
        return new NavigationArgs(merged);
    }

    public boolean isEmpty() {
        return values.isEmpty();
    }

    public int size() {
        return values.size();
    }

    public boolean contains(String key) {
        return key != null && values.containsKey(key);
    }

    public Set<String> keys() {
        return values.keySet();
    }

    public Map<String, Object> asMap() {
        return values;
    }

    public Object get(String key) {
        return key == null ? null : values.get(key);
    }

    public String getString(String key) {
        if (!contains(key)) {
            throw new IllegalArgumentException("Missing navigation argument '" + key + "'");
        }
        Object val = values.get(key);
        return val == null ? null : String.valueOf(val);
    }

    public String getString(String key, String defaultValue) {
        if (!contains(key)) {
            return defaultValue;
        }
        Object val = values.get(key);
        return val == null ? defaultValue : String.valueOf(val);
    }

    public int getInt(String key) {
        if (!contains(key)) {
            throw new IllegalArgumentException("Missing integer navigation argument '" + key + "'");
        }
        Object val = values.get(key);
        if (val instanceof Number n) {
            return n.intValue();
        }
        if (val instanceof String s) {
            return Integer.parseInt(s.trim());
        }
        throw new IllegalArgumentException("Navigation argument '" + key + "' is not an int: " + val);
    }

    public int getInt(String key, int defaultValue) {
        if (!contains(key) || values.get(key) == null) {
            return defaultValue;
        }
        return getInt(key);
    }

    public long getLong(String key) {
        if (!contains(key)) {
            throw new IllegalArgumentException("Missing long navigation argument '" + key + "'");
        }
        Object val = values.get(key);
        if (val instanceof Number n) {
            return n.longValue();
        }
        if (val instanceof String s) {
            return Long.parseLong(s.trim());
        }
        throw new IllegalArgumentException("Navigation argument '" + key + "' is not a long: " + val);
    }

    public long getLong(String key, long defaultValue) {
        if (!contains(key) || values.get(key) == null) {
            return defaultValue;
        }
        return getLong(key);
    }

    public double getDouble(String key) {
        if (!contains(key)) {
            throw new IllegalArgumentException("Missing double navigation argument '" + key + "'");
        }
        Object val = values.get(key);
        if (val instanceof Number n) {
            return n.doubleValue();
        }
        if (val instanceof String s) {
            return Double.parseDouble(s.trim());
        }
        throw new IllegalArgumentException("Navigation argument '" + key + "' is not a double: " + val);
    }

    public double getDouble(String key, double defaultValue) {
        if (!contains(key) || values.get(key) == null) {
            return defaultValue;
        }
        return getDouble(key);
    }

    public boolean getBoolean(String key) {
        if (!contains(key)) {
            throw new IllegalArgumentException("Missing boolean navigation argument '" + key + "'");
        }
        Object val = values.get(key);
        if (val instanceof Boolean b) {
            return b;
        }
        if (val instanceof Number n) {
            return n.doubleValue() != 0.0;
        }
        if (val instanceof String s) {
            return Boolean.parseBoolean(s.trim());
        }
        throw new IllegalArgumentException("Navigation argument '" + key + "' is not a boolean: " + val);
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        if (!contains(key) || values.get(key) == null) {
            return defaultValue;
        }
        return getBoolean(key);
    }

    public <T> T get(String key, Class<T> type) {
        Objects.requireNonNull(type, "type cannot be null");
        if (!contains(key)) {
            throw new IllegalArgumentException("Missing navigation argument '" + key + "'");
        }
        Object val = values.get(key);
        if (val == null) {
            return null;
        }
        if (type.isInstance(val)) {
            return type.cast(val);
        }
        throw new IllegalArgumentException(
                "Navigation argument '" + key + "' expected " + type.getSimpleName()
                        + " but was " + val.getClass().getSimpleName()
        );
    }

    public <T> Optional<T> find(String key, Class<T> type) {
        Objects.requireNonNull(type, "type cannot be null");
        if (!contains(key)) {
            return Optional.empty();
        }
        Object val = values.get(key);
        return type.isInstance(val) ? Optional.of(type.cast(val)) : Optional.empty();
    }

    @Override
    public boolean equals(Object obj) {
        if (this == obj) return true;
        if (!(obj instanceof NavigationArgs other)) return false;
        return Objects.equals(values, other.values);
    }

    @Override
    public int hashCode() {
        return Objects.hashCode(values);
    }

    @Override
    public String toString() {
        return "NavigationArgs" + values;
    }
}
