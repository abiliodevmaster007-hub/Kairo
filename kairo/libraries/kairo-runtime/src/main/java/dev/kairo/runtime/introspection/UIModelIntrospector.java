package dev.kairo.runtime.introspection;

import dev.kairo.annotations.Stateless;
import dev.kairo.annotations.UIAction;
import dev.kairo.annotations.UIExpose;
import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.KairoScreen;
import dev.kairo.runtime.KairoView;
import dev.kairo.state.Derived;
import dev.kairo.state.ObservableList;
import dev.kairo.state.State;

import java.lang.reflect.Field;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.BiConsumer;

/**
 * Reflection-cached (zero external dependencies, Android ART safe) introspector for KairoView,
 * KairoScreen, optional controllers, ScreenModel, Java records, POJOs, and data items.
 */
public final class UIModelIntrospector {
    private static final Set<String> EXCLUDED_METHODS = Set.of(
            "getClass", "hashCode", "equals", "toString", "wait", "notify", "notifyAll",
            "initialState", "createController", "state", "controller", "stateSource", "uiStateSource",
            "setState", "setStateValue", "ensureInitialized",
            "navigate", "args", "onEnter", "onExit",
            "exposedBindings", "twoWayStringStates", "actions"
    );

    private static final ConcurrentHashMap<Class<?>, ModelMetadata> CACHE = new ConcurrentHashMap<>();
    private static final java.util.concurrent.atomic.AtomicReference<ModelMetadataProvider> REGISTERED_PROVIDER =
            new java.util.concurrent.atomic.AtomicReference<>(ModelMetadataProvider.REFLECTION_FALLBACK);

    private UIModelIntrospector() {}

    public static void registerProvider(ModelMetadataProvider provider) {
        REGISTERED_PROVIDER.set(provider != null ? provider : ModelMetadataProvider.REFLECTION_FALLBACK);
        CACHE.clear();
    }

    public static ModelMetadataProvider currentProvider() {
        return REGISTERED_PROVIDER.get();
    }

    public static ModelMetadata introspect(Object instanceOrClass) {
        if (instanceOrClass == null) {
            return new ModelMetadata(Object.class, Object.class, Map.of(), Map.of(), Map.of());
        }
        Class<?> cls = instanceOrClass instanceof Class<?> c ? c : instanceOrClass.getClass();
        ModelMetadataProvider provider = REGISTERED_PROVIDER.get();
        if (provider != null) {
            java.util.Optional<ModelMetadata> resolved = provider.resolve(cls);
            if (resolved.isPresent()) {
                return resolved.get();
            }
        }
        return CACHE.computeIfAbsent(cls, UIModelIntrospector::buildMetadata);
    }

    private static ModelMetadata buildMetadata(Class<?> cls) {
        Map<String, PropertyMetadata> properties = new LinkedHashMap<>();
        Map<String, ActionMetadata> actions = new LinkedHashMap<>();
        List<String> validationErrors = new ArrayList<>();

        collectClassMembers(cls, properties, actions, validationErrors);

        Class<?> stateClass = Object.class;
        Map<String, PropertyMetadata> stateProperties = new LinkedHashMap<>();
        Map<String, ActionMetadata> stateActions = new LinkedHashMap<>();
        if (KairoView.class.isAssignableFrom(cls)) {
            stateClass = TypeResolver.resolveSuperclassTypeArgument(cls, KairoView.class);
            if (stateClass != Object.class && stateClass != Void.class) {
                ModelMetadata stateMeta = introspect(stateClass);
                stateProperties.putAll(stateMeta.properties());
                stateActions.putAll(stateMeta.actions());
                validationErrors.addAll(stateMeta.validationErrors());
            }
        }
        return new ModelMetadata(cls, stateClass, properties, stateProperties, actions, stateActions, validationErrors);
    }

    private static void collectClassMembers(
            Class<?> cls,
            Map<String, PropertyMetadata> properties,
            Map<String, ActionMetadata> actions,
            List<String> validationErrors) {
        Map<String, List<Method>> groupedMethods = new LinkedHashMap<>();
        boolean isRecord = isRecordClass(cls);

        Class<?> cursor = cls;
        while (cursor != null
                && cursor != Object.class
                && cursor != KairoView.class
                && cursor != KairoScreen.class) {
            for (Field f : cursor.getDeclaredFields()) {
                if (f.isSynthetic() || Modifier.isStatic(f.getModifiers())) {
                    continue;
                }
                boolean hasUiState = f.isAnnotationPresent(UIState.class);
                boolean hasStateless = f.isAnnotationPresent(Stateless.class);
                if (hasUiState && hasStateless) {
                    validationErrors.add(
                            "Field '" + f.getName() + "' on " + cursor.getSimpleName()
                                    + " cannot declare both @UIState and @Stateless"
                    );
                }
                boolean isExposed = hasUiState
                        || hasStateless
                        || !Modifier.isPrivate(f.getModifiers())
                        || f.isAnnotationPresent(UIExpose.class);
                if (!isExposed) {
                    continue;
                }
                safeMakeAccessible(f);
                String name = f.getName();
                Class<?> rawType = f.getType();
                boolean isStateWrapper = State.class.isAssignableFrom(rawType);
                boolean isReactiveType = isStateWrapper
                        || Derived.class.isAssignableFrom(rawType)
                        || ObservableList.class.isAssignableFrom(rawType);
                boolean stateless = hasStateless;
                boolean uiState = hasUiState && !hasStateless && !isReactiveType;
                boolean reactive = !stateless && isReactiveType;
                boolean canWriteField = uiState && !Modifier.isFinal(f.getModifiers());
                boolean writableState = !stateless && (isStateWrapper || canWriteField);
                BiConsumer<Object, Object> rawWriter = canWriteField
                        ? (target, val) -> writeField(f, target, val)
                        : null;
                Class<?> valueType = TypeResolver.resolveUnwrappedType(f.getGenericType(), rawType);
                Class<?> elemType = TypeResolver.resolveElementType(f.getGenericType(), rawType);
                properties.putIfAbsent(name, new PropertyMetadata(
                        name,
                        valueType,
                        elemType,
                        writableState,
                        reactive,
                        uiState,
                        stateless,
                        false,
                        target -> readField(f, target),
                        rawWriter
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

                if (m.getParameterTypes().length == 0 && m.getReturnType() != void.class && !m.isAnnotationPresent(UIAction.class)) {
                    registerPropertyMethod(m, isRecord, properties);
                }
            }
        }
    }

    private static void registerPropertyMethod(
            Method m,
            boolean isRecord,
            Map<String, PropertyMetadata> properties) {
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
        boolean computedMethod = !isRecord && !reactive;
        Class<?> valueType = TypeResolver.resolveUnwrappedType(m.getGenericReturnType(), rawType);
        Class<?> elemType = TypeResolver.resolveElementType(m.getGenericReturnType(), rawType);

        for (String propName : propNames) {
            properties.putIfAbsent(propName, new PropertyMetadata(
                    propName,
                    valueType,
                    elemType,
                    writableState,
                    reactive,
                    false,
                    false,
                    computedMethod,
                    target -> invokeZeroArg(m, target),
                    null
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

    private static void writeField(Field f, Object target, Object val) {
        if (target == null) {
            return;
        }
        try {
            Object coerced = TypeResolver.coerceArgument(f.getType(), val);
            f.set(target, coerced);
        } catch (IllegalAccessException ex) {
            throw new IllegalStateException("Cannot write @UIState field '" + f.getName() + "'", ex);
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

    private static boolean isRecordClass(Class<?> type) {
        if (type == null) {
            return false;
        }
        Class<?> sup = type.getSuperclass();
        if (sup == null) {
            return false;
        }
        String superName = sup.getName();
        return "java.lang.Record".equals(superName)
                || "com.android.tools.r8.RecordTag".equals(superName);
    }
}
