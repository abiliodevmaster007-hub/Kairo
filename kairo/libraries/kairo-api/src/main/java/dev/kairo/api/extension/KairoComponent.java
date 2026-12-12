package dev.kairo.api.extension;

import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.ir.NodeIR;

import java.util.Map;

/**
 * Contract for custom XML components contributed by extensions.
 * Components may expand into portable Kairo IR primitives and/or supply an optional {@link RendererDelegate}.
 */
public interface KairoComponent {
    default ComponentDescriptor describe(String tag) {
        return ComponentDescriptor.builder(tag)
                .role(ComponentDescriptor.SemanticRole.CONTAINER)
                .axis(ComponentDescriptor.LayoutAxisHint.VERTICAL)
                .children(ComponentDescriptor.ChildrenPolicy.MULTIPLE)
                .build();
    }

    NodeIR expand(NodeIR invocation, Map<String, NodeIR> namedSlots);

    default boolean usesIrExpansion() {
        return true;
    }

    default RendererDelegate rendererDelegate() {
        return null;
    }
}
