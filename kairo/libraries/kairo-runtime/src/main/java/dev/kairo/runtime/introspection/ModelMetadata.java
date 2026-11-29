package dev.kairo.runtime.introspection;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable cached metadata describing an introspected view, model, or data record class.
 */
public final class ModelMetadata {
    private final Class<?> targetClass;
    private final Class<?> stateClass;
    private final Map<String, PropertyMetadata> properties;
    private final Map<String, PropertyMetadata> stateProperties;
    private final Map<String, ActionMetadata> actions;

    public ModelMetadata(
            Class<?> targetClass,
            Class<?> stateClass,
            Map<String, PropertyMetadata> properties,
            Map<String, PropertyMetadata> stateProperties,
            Map<String, ActionMetadata> actions) {
        this.targetClass = targetClass;
        this.stateClass = stateClass == null ? Object.class : stateClass;
        this.properties = Collections.unmodifiableMap(new LinkedHashMap<>(properties));
        this.stateProperties = Collections.unmodifiableMap(new LinkedHashMap<>(stateProperties));
        this.actions = Collections.unmodifiableMap(new LinkedHashMap<>(actions));
    }

    public Class<?> targetClass() { return targetClass; }
    public Class<?> stateClass() { return stateClass; }
    public Map<String, PropertyMetadata> properties() { return properties; }
    public Map<String, PropertyMetadata> stateProperties() { return stateProperties; }
    public Map<String, ActionMetadata> actions() { return actions; }

    public PropertyMetadata findProperty(String name) {
        return properties.get(name);
    }

    public PropertyMetadata findStateProperty(String name) {
        PropertyMetadata fromState = stateProperties.get(name);
        return fromState != null ? fromState : properties.get(name);
    }

    public ActionMetadata findAction(String name) {
        return actions.get(name);
    }
}
