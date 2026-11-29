package dev.kairo.ir;

import dev.kairo.core.SourceLocation;

import java.util.List;

/**
 * Declarative &lt;component name="..."&gt; template definition parsed from Kairo XML.
 */
public record ComponentDefinition(
        String name,
        List<String> declaredProps,
        NodeIR templateRoot,
        SourceLocation sourceLocation) {
    public ComponentDefinition {
        declaredProps = declaredProps == null ? List.of() : List.copyOf(declaredProps);
        sourceLocation = sourceLocation == null ? SourceLocation.UNKNOWN : sourceLocation;
    }
}
