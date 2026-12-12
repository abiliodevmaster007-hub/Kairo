package dev.kairo.api.extension;

import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.components.api.ComponentRegistry;

/**
 * Public registration API allowing extensions to contribute custom UI components and optional renderer delegates
 * without modifying Kairo's internal implementation.
 */
public interface ComponentRegistrar {
    void register(String tag, Class<? extends KairoComponent> componentClass);

    void register(ComponentDescriptor descriptor);

    void register(ComponentDescriptor descriptor, ComponentRegistry.CustomComponentExpander expander);

    void register(ComponentDescriptor descriptor, KairoComponent component);

    void registerDelegate(String tag, String backendName, RendererDelegate delegate);

    default void registerDelegate(String tag, RendererDelegate delegate) {
        String backend = delegate != null && delegate.backendName() != null
                ? delegate.backendName()
                : RendererDelegate.ALL_BACKENDS;
        registerDelegate(tag, backend, delegate);
    }

    boolean isRegistered(String tag);
}
