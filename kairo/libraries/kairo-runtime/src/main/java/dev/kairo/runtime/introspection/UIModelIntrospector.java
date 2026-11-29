package dev.kairo.runtime.introspection;

import dev.kairo.annotations.UIAction;
import dev.kairo.annotations.UIExpose;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.KairoView;
import dev.kairo.state.Derived;
import dev.kairo.state.ObservableList;
import dev.kairo.state.State;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Reflection-cached (zero external dependencies, Android ART safe) introspector for KairoView,
 * ScreenModel, Java records, POJOs, and data items.
 */
public final class UIModelIntrospector {
    private static final Set<String> EXCLUDED_METHODS = Set.of(
            "getClass", "hashCode", "equals", "toString", "wait", "notify", "notifyAll",
            "initialState", "state", "stateSource", "setState", "setStateValue", "ensureInitialized",
            "exposedBindings", "twoWayStringStates", "actions"
    );

    private static final ConcurrentHashMap<Class<?>, ModelMetadata> CACHE = new ConcurrentHashMap<>();

    private UIModelIntrospector() {}

    public static ModelMetadata introspect(Object instanceOrClass) {
        if (instanceOrClass == null) {
            return new ModelMetadata(Object.class, Object.class, Map.of(), Map.of(), Map.of());
        }
        Class<?> cls = instanceOrClass instanceof Class<?> c ? c : instanceOrClass.getClass();
        return CACHE.computeIfAbsent(cls, UIModelIntrospector::buildMetadata);
    }

    private static ModelMetadata buildMetadata(Class<?> cls) {
        Map<String, PropertyMetadata> properties = new LinkedHashMap<>();
        Map<String, ActionMetadata> actions = new LinkedHashMap<>();

        collectClassMembers(cls, properties, actions);

        Class<?> stateClass = Object.class;
        Map<String, PropertyMetadata> stateProperties = new LinkedHashMap<>();
        if (KairoView.class.isAssignableFrom(cls)) {
            stateClass = TypeResolver.resolveSuperclassTypeArgument(cls, KairoView.class);
            if (stateClass != Object.class && stateClass != Void.class) {
                ModelMetadata stateMeta = introspect(stateClass);
                stateProperties.putAll(stateMeta.properties());
            }
        }
        return new ModelMetadata(cls, stateClass, properties, stateProperties, actions);
    }

    private static void collectClassMembers(
            Class<?> cls,
            Map<String, PropertyMetadata> properties,
            Map<String, ActionMetadata> actions) {
        Map<String, List<Method>> groupedMethods = new LinkedHashMap<>();

        Class<?> cursor = cls;
        while (cursor != null
                && cursor != Object.class
                && cursor != KairoView.class) {
            for (Field f : cursor.getDeclaredFields()) {
                if (f.isSynthetic() || Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                boolean isExposed = !Modifier.isPrivate(f.getModifiers()) || f.isAnnotationPresent(UIExpose.class);
                if (!isExposed) {
                    continue;
                }
                safeMakeAccessible(f);
                String name = f.getName();
                Class<?> rawType = f.getType();
                boolean writableState = State.class.isAssignableFrom(rawType);
                boolean reactive = writableState
                        || Derived.class.isAssignableFrom(rawType)
                        || ObservableList.class.isAssignableFrom(rawType);
                Class<?> valueType = TypeResolver.resolveUnwrappedType(f.getGenericType(), rawType);
                Class<?> elemType = TypeResolver.resolveElementType(f.getGenericType(), rawType);
                properties.putIfAbsent(name, new PropertyMetadata(
                        name,
                        valueType,
                        elemType,
                        writableState,
                        reactive,
                        target -> readField(f, target)
                ));
            }

            for (Method m : cursor.getDeclaredMethods()) {
                if (m.isSynthetic() || m.isBridge() || Modifier.isStatic(m.getModifiers())) {
                    continue;
                }
                String mName = m.getName();
                if (EXCLUDED_METHODS.contains(mName)) {
                    continue;
                }
                if (KairoRuntime.ScreenModel.class.isAssignableFrom(cursor)
                        && (mName.equals("exposedBindings") || mName.equals("twoWayStringStates") || mName.equals("actions"))) {
                    continue;
                }
                groupedMethods.computeIfAbsent(mName, ignored -> new ArrayList<>()).add(m);
            }
            cursor = cursor.getSuperclass();
        }

        for (Map.Entry<String, List<Method>> entry : groupedMethods.entrySet()) {
            String methodName = entry.getKey();
            List<Method> overloads = entry.getValue();
            List<Method> accessibleCandidates = new ArrayList<>();
            List<Method> privateCandidates = new ArrayList<>();
            for (Method m : overloads) {
                if (Modifier.isPrivate(m.getModifiers())) {
                    privateCandidates.add(m);
                } else {
                    accessibleCandidates.add(m);
                }
            }

            if (accessibleCandidates.size() > 1) {
                actions.put(methodName, new ActionMetadata(methodName, accessibleCandidates.get(0), ActionMetadata.Issue.AMBIGUOUS));
            } else if (accessibleCandidates.isEmpty() && !privateCandidates.isEmpty()) {
                actions.put(methodName, new ActionMetadata(methodName, privateCandidates.get(0), ActionMetadata.Issue.PRIVATE));
            } else if (accessibleCandidates.size() == 1) {
                Method m = accessibleCandidates.get(0);
                safeMakeAccessible(m);
                actions.put(methodName, new ActionMetadata(methodName, m, ActionMetadata.Issue.NONE));

                if (m.getParameterCount() == 0 && m.getReturnType() != void.class && !m.isAnnotationPresent(UIAction.class)) {
                    registerPropertyMethod(m, properties);
                }
            }
        }
    }

    private static void registerPropertyMethod(Method m, Map<String, PropertyMetadata> properties) {
        String methodName = m.getName();
        List<String> propNames = new ArrayList<>(2);
        if (methodName.startsWith("get") && methodName.length() > 3 && Character.isUpperCase(methodName.charAt(3))) {
            propNames.add(decapitalize(methodName.substring(3)));
        } else if (methodName.startsWith("is") && methodName.length() > 2 && Character.isUpperCase(methodName.charAt(2))
                && (m.getReturnType() == boolean.class || m.getReturnType() == Boolean.class)) {
            propNames.add(decapitalize(methodName.substring(2)));
        }
        propNames.add(methodName);

        Class<?> rawType = m.getReturnType();
        boolean writableState = State.class.isAssignableFrom(rawType);
        boolean reactive = writableState
                || Derived.class.isAssignableFrom(rawType)
                || ObservableList.class.isAssignableFrom(rawType);
        Class<?> valueType = TypeResolver.resolveUnwrappedType(m.getGenericReturnType(), rawType);
        Class<?> elemType = TypeResolver.resolveElementType(m.getGenericReturnType(), rawType);

        for (String propName : propNames) {
            properties.putIfAbsent(propName, new PropertyMetadata(
                    propName,
                    valueType,
                    elemType,
                    writableState,
                    reactive,
                    target -> invokeZeroArg(m, target)
            ));
        }
    }

    private static String decapitalize(String raw) {
        if (raw == null || raw.isEmpty()) return raw;
        return Character.toLowerCase(raw.charAt(0)) + raw.substring(1);
    }

    private static void safeMakeAccessible(java.lang.reflect.AccessibleObject obj) {
        try {
            obj.setAccessible(true);
        } catch (RuntimeException ignored) {
            // Android / module encapsulation fallback
        }
    }

    private static Object readField(Field f, Object target) {
        try {
            return f.get(target);
        } catch (IllegalAccessException ex) {
            return null;
        }
    }

    private static Object invokeZeroArg(Method m, Object target) {
        try {
            return m.invoke(target);
        } catch (IllegalAccessException ex) {
            return null;
        } catch (InvocationTargetException ex) {
            Throwable cause = ex.getCause();
            if (cause instanceof RuntimeException re) {
                throw re;
            }
            throw new IllegalStateException("Property accessor '" + m.getName() + "' failed", cause);
        }
    }
}
