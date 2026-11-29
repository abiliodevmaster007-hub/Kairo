package dev.kairo.runtime.introspection;

import dev.kairo.state.State;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.List;

/**
 * Introspected action method descriptor supporting 0-arg, typed 1-arg event payload,
 * and explicit parameterized action invocations with diagnostics metadata.
 */
public final class ActionMetadata {
    public enum Issue {
        NONE,
        PRIVATE,
        AMBIGUOUS
    }

    private final String name;
    private final Method method;
    private final Class<?>[] parameterTypes;
    private final Issue issue;

    public ActionMetadata(String name, Method method, Issue issue) {
        this.name = name;
        this.method = method;
        this.parameterTypes = method != null ? method.getParameterTypes() : new Class<?>[0];
        this.issue = issue;
    }

    public String name() { return name; }
    public Method method() { return method; }
    public Class<?>[] parameterTypes() { return parameterTypes; }
    public Issue issue() { return issue; }
    public boolean isValid() { return issue == Issue.NONE && method != null; }

    public Object invoke(Object target, List<Object> explicitArgs, Object eventPayload) {
        if (!isValid() || target == null) {
            if (issue == Issue.PRIVATE) {
                throw new IllegalStateException("Action method '" + name + "' is private and cannot be invoked by Kairo");
            }
            if (issue == Issue.AMBIGUOUS) {
                throw new IllegalStateException("Action method '" + name + "' has ambiguous overloads");
            }
            return null;
        }
        final Object[] argsToPass;
        if (parameterTypes.length == 0) {
            argsToPass = new Object[0];
        } else if (explicitArgs != null && !explicitArgs.isEmpty()) {
            if (explicitArgs.size() != parameterTypes.length) {
                throw new IllegalArgumentException(
                        "Action '" + name + "' expects " + parameterTypes.length + " argument(s) but received " + explicitArgs.size()
                );
            }
            argsToPass = new Object[parameterTypes.length];
            for (int i = 0; i < parameterTypes.length; i++) {
                argsToPass[i] = TypeResolver.coerceArgument(parameterTypes[i], explicitArgs.get(i));
            }
        } else if (parameterTypes.length == 1) {
            argsToPass = new Object[]{ TypeResolver.coerceArgument(parameterTypes[0], eventPayload) };
        } else {
            throw new IllegalArgumentException(
                    "Action '" + name + "' expects " + parameterTypes.length + " arguments"
            );
        }

        Object[] holder = new Object[1];
        State.transaction(() -> {
            try {
                holder[0] = method.invoke(target, argsToPass);
            } catch (IllegalAccessException ex) {
                throw new IllegalStateException("Cannot access action method '" + name + "'", ex);
            } catch (InvocationTargetException ex) {
                Throwable cause = ex.getCause();
                if (cause instanceof RuntimeException re) {
                    throw re;
                }
                throw new IllegalStateException("Action '" + name + "' threw checked exception", cause);
            }
        });
        return holder[0];
    }
}
