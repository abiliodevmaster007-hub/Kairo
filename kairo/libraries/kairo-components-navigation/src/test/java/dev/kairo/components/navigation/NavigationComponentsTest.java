package dev.kairo.components.navigation;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.api.SemanticIRValidator;
import dev.kairo.core.Diagnostic;
import dev.kairo.core.SourceLocation;
import dev.kairo.ir.IRDocument;
import dev.kairo.ir.NodeIR;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

final class NavigationComponentsTest {
    @Test
    void registersAndValidatesStructuralNavigationComponents() {
        ComponentRegistry registry = new ComponentRegistry();
        NavigationComponents.registerAll(registry);

        assertThat(registry.contains("Screen")).isTrue();
        assertThat(registry.contains("Fragment")).isTrue();
        assertThat(registry.contains("Slot")).isTrue();
        assertThat(registry.contains("NavBar")).isTrue();
        assertThat(registry.contains("NavItem")).isTrue();
        assertThat(registry.contains("TopBar")).isTrue();
        assertThat(registry.contains("TopBarTitle")).isTrue();
        assertThat(registry.contains("Drawer")).isTrue();
        assertThat(registry.contains("DrawerItem")).isTrue();
        assertThat(registry.contains("FloatActionButton")).isTrue();

        NodeIR screenNode = new NodeIR(
                "Screen",
                null,
                null,
                List.of(),
                Map.of("initialRoute", "home"),
                Map.of(),
                Map.of(),
                null,
                List.of(
                        new NodeIR("TopBar", null, null, List.of(), Map.of(), Map.of(), Map.of(), null,
                                List.of(new NodeIR("TopBarTitle", null, null, List.of(), Map.of("text", "Kairo"), Map.of(), Map.of(), null, List.of(), SourceLocation.UNKNOWN)),
                                SourceLocation.UNKNOWN),
                        new NodeIR("Slot", "content", null, List.of(), Map.of("name", "content"), Map.of(), Map.of(), null, List.of(), SourceLocation.UNKNOWN),
                        new NodeIR("NavBar", null, null, List.of(), Map.of(), Map.of(), Map.of(), null,
                                List.of(new NodeIR("NavItem", null, null, List.of(), Map.of("route", "home", "text", "Início"), Map.of(), Map.of(), null, List.of(), SourceLocation.UNKNOWN)),
                                SourceLocation.UNKNOWN),
                        new NodeIR("FloatActionButton", null, null, List.of(), Map.of("icon", "plus.svg", "onClick", "create"), Map.of(), Map.of(), null, List.of(), SourceLocation.UNKNOWN)
                ),
                SourceLocation.UNKNOWN
        );

        IRDocument doc = new IRDocument("app.xml", screenNode, List.of(), Map.of(), new Diagnostic.Bag());
        SemanticIRValidator validator = new SemanticIRValidator();
        Diagnostic.Bag bag = validator.validate(doc, registry);

        assertThat(bag.hasErrors()).isFalse();
    }
}
