package dev.kairo.runtime.introspection;

import dev.kairo.state.Derived;
import dev.kairo.state.ObservableList;
import dev.kairo.state.State;

import java.lang.reflect.ParameterizedType;
import java.lang.reflect.Type;
import java.lang.reflect.WildcardType;
import java.util.Collection;
import java.util.List;
import java.util.function.Supplier;

/**
 * Android-safe type resolution and safe argument coercion utilities using standard JDK reflection.
 */
public final class TypeResolver {
    private TypeResolver() {}

    public static Class<?> box(Class<?> type) {
        if (type == null || !type.isPrimitive()) {
            return type;
        }
        if (type == boolean.class) return Boolean.class;
        if (type == int.class) return Integer.class;
        if (type == long.class) return Long.class;
        if (type == double.class) return Double.class;
        if (type == float.class) return Float.class;
        if (type == short.class) return Short.class;
        if (type == byte.class) return Byte.class;
        if (type == char.class) return Character.class;
        return Object.class;
    }

    public static Class<?> resolveUnwrappedType(Type genericType, Class<?> rawType) {
        if (rawType == State.class || rawType == Derived.class || rawType == Supplier.class) {
            Class<?> arg = firstTypeArgument(genericType);
            return arg != null ? box(arg) : Object.class;
        }
        if (rawType == ObservableList.class) {
            return ObservableList.class;
        }
        return box(rawType);
    }

    public static Class<?> resolveElementType(Type genericType, Class<?> rawType) {
        if (rawType == State.class || rawType == Derived.class) {
            if (genericType instanceof ParameterizedType pt && pt.getActualTypeArguments().length > 0) {
                Type inner = pt.getActualTypeArguments()[0];
                if (inner instanceof ParameterizedType innerPt && innerPt.getActualTypeArguments().length > 0) {
                    return box(toClass(innerPt.getActualTypeArguments()[0]));
                }
            }
            return Object.class;
        }
        if (ObservableList.class.isAssignableFrom(rawType)
                || Collection.class.isAssignableFrom(rawType)
                || List.class.isAssignableFrom(rawType)) {
            Class<?> arg = firstTypeArgument(genericType);
            return arg != null ? box(arg) : Object.class;
        }
        if (rawType != null && rawType.isArray()) {
            return box(rawType.getComponentType());
        }
        return Object.class;
    }

    public static Class<?> resolveSuperclassTypeArgument(Class<?> subClass, Class<?> targetBaseClass) {
        Type current = subClass;
        while (current != null && current != Object.class) {
            if (current instanceof ParameterizedType pt) {
                Class<?> raw = toClass(pt.getRawType());
                if (raw == targetBaseClass && pt.getActualTypeArguments().length > 0) {
                    Class<?> resolved = toClass(pt.getActualTypeArguments()[0]);
                    return resolved != null ? resolved : Object.class;
                }
                current = raw != null ? raw.getGenericSuperclass() : null;
            } else if (current instanceof Class<?> cls) {
                if (cls == targetBaseClass) {
                    return Object.class;
                }
                current = cls.getGenericSuperclass();
            } else {
                break;
            }
        }
        return Object.class;
    }

    public static Class<?> firstTypeArgument(Type genericType) {
        if (genericType instanceof ParameterizedType pt && pt.getActualTypeArguments().length > 0) {
            return toClass(pt.getActualTypeArguments()[0]);
        }
        return null;
    }

    public static Class<?> toClass(Type type) {
        if (type instanceof Class<?> cls) {
            return cls;
        }
        if (type instanceof ParameterizedType pt) {
            return toClass(pt.getRawType());
        }
        if (type instanceof WildcardType wt && wt.getUpperBounds().length > 0) {
            return toClass(wt.getUpperBounds()[0]);
        }
        return Object.class;
    }

    public static boolean isCompatible(Class<?> expectedRaw, Class<?> actualRaw) {
        Class<?> expected = box(expectedRaw);
        Class<?> actual = box(actualRaw);
        if (expected == null || actual == null) return true;
        if (expected == Object.class || actual == Object.class) return true;
        if (expected.isAssignableFrom(actual)) return true;
        if (Number.class.isAssignableFrom(expected) && Number.class.isAssignableFrom(actual)) {
            return true;
        }
        return false;
    }

    public static Object coerceArgument(Class<?> targetType, Object rawValue) {
        if (rawValue == null) {
            if (targetType == boolean.class) return Boolean.FALSE;
            if (targetType == int.class) return 0;
            if (targetType == long.class) return 0L;
            if (targetType == double.class) return 0.0d;
            if (targetType == float.class) return 0.0f;
            return null;
        }
        Class<?> boxed = box(targetType);
        if (boxed.isInstance(rawValue)) {
            return rawValue;
        }
        if (boxed == String.class) {
            return String.valueOf(rawValue);
        }
        if (boxed == Boolean.class) {
            if (rawValue instanceof Boolean b) return b;
            if (rawValue instanceof Number n) return n.doubleValue() != 0.0;
            return Boolean.parseBoolean(String.valueOf(rawValue).trim());
        }
        if (boxed == Integer.class) {
            if (rawValue instanceof Number n) return n.intValue();
            return Integer.valueOf(String.valueOf(rawValue).trim());
        }
        if (boxed == Long.class) {
            if (rawValue instanceof Number n) return n.longValue();
            return Long.valueOf(String.valueOf(rawValue).trim());
        }
        if (boxed == Double.class) {
            if (rawValue instanceof Number n) return n.doubleValue();
            return Double.valueOf(String.valueOf(rawValue).trim());
        }
        if (boxed == Float.class) {
            if (rawValue instanceof Number n) return n.floatValue();
            return Float.valueOf(String.valueOf(rawValue).trim());
        }
        throw new IllegalArgumentException(
                "Cannot convert value of type " + rawValue.getClass().getSimpleName()
                        + " to " + targetType.getSimpleName()
        );
    }

    public static String friendlyName(Class<?> type) {
        if (type == null) return "Object";
        Class<?> boxed = box(type);
        return boxed.getSimpleName();
    }
}
