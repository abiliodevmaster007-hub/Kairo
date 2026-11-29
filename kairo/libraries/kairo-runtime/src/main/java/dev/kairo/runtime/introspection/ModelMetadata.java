package dev.kairo.runtime.introspection;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Immutable cached metadata describing an introspected view, optional controller, model, or data record class.
 */
public final class ModelMetadata {
    public record ResolvedAction(ActionMetadata metadata, boolean onStateTarget) {}

    private final Class<?> targetClass;
    private final Class<?> stateClass;
    private final Map<String, PropertyMetadata> properties;
    private final Map<String, PropertyMetadata> stateProperties;
    private final Map<String, ActionMetadata> actions;
    private final Map<String, ActionMetadata> stateActions;
    private final List<String> validationErrors;

    public ModelMetadata(
            Class<?> targetClass,
            Class<?> stateClass,
            Map<String, PropertyMetadata> properties,
            Map<String, PropertyMetadata> stateProperties,
            Map<String, ActionMetadata> actions) {
        this(targetClass, stateClass, properties, stateProperties, actions, Map.of(), List.of());
    }

    public ModelMetadata(
            Class<?> targetClass,
            Class<?> stateClass,
            Map<String, PropertyMetadata> properties,
            Map<String, PropertyMetadata> stateProperties,
            Map<String, ActionMetadata> actions,
            Map<String, ActionMetadata> stateActions,
            List<String> validationErrors) {
        this.targetClass = targetClass;
        this.stateClass = stateClass == null ? Object.class : stateClass;
        this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        this.stateProperties = Collections.unmodifiableMap(new LinkedHashMap<>(stateProperties));
        this.actions = Collections.unmodifiableMap(new LinkedHashMap<>(actions));
        this.stateActions = Collections.unmodifiableMap(new LinkedHashMap<>(stateActions));
        this.validationErrors = validationErrors == null ? List.of() : Collections.unmodifiableList(validationErrors);
    }

    public Class<?> targetClass() { return targetClass; }
    public Class<?> stateClass() { return stateClass; }
    public Class<?> effectiveStateClass() {
        return stateClass != Object.class && stateClass != Void.class ? stateClass : targetClass;
    }
    public Map<String, PropertyMetadata> properties() { return properties; }
    public Map<String, PropertyMetadata> stateProperties() { return stateProperties; }
    public Map<String, ActionMetadata> actions() { return actions; }
    public Map<String, ActionMetadata> stateActions() { return stateActions; }
    public List<String> validationErrors() { return validationErrors; }

    public PropertyMetadata findProperty(String name) {
        return properties.get(name);
    }

    public PropertyMetadata findStateProperty(String name) {
        PropertyMetadata fromState = stateProperties.get(name);
        return fromState != null ? fromState : properties.get(name);
    }

    public ResolvedAction resolveAction(String name) {
        ActionMetadata direct = actions.get(name);
        if (direct != null) {
            return new ResolvedAction(direct, false);
        }
        ActionMetadata fromController = stateActions.get(name);
        if (fromController != null) {
            return new ResolvedAction(fromController, true);
        }
        return null;
    }

    public ActionMetadata findAction(String name) {
        ResolvedAction resolved = resolveAction(name);
        return resolved != null ? resolved.metadata() : null;
    }
}
