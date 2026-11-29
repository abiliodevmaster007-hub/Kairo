package dev.kairo.navigation;

import dev.kairo.core.Diagnostic;
import dev.kairo.core.SourceLocation;
import dev.kairo.ir.IRDocument;
import dev.kairo.ir.NodeIR;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class NavigationControllerTest {
    private static NodeIR routeNode(Map<String, String> props) {
        return new NodeIR(
                "Route",
                null,
                null,
                List.of(),
                props,
                Map.of(),
                Map.of(),
                null,
                List.of(),
                SourceLocation.UNKNOWN
        );
    }

    @Test
    void registersDeclarativeRoutesHandlesHistoryFalseReplaceClearAndTransitions() {
        NodeIR routesNode = new NodeIR(
                "Routes",
                null,
                null,
                List.of(),
                Map.of(),
                Map.of(),
                Map.of(),
                null,
                List.of(
                        routeNode(Map.of("view", "login.xml", "name", "login", "history", "false")),
                        routeNode(Map.of("view", "home.xml", "name", "home", "transition", "fade")),
                        routeNode(Map.of("view", "users.xml", "name", "users", "transition", "slide")),
                        routeNode(Map.of("view", "userDetails.xml", "name", "userDetails", "transition", "slideRight"))
                ),
                SourceLocation.UNKNOWN
        );
        IRDocument routesDoc = new IRDocument("routes.xml", routesNode, List.of(), Map.of(), new Diagnostic.Bag());

        NavigationController controller = new NavigationController();
        List<Router.NavigationEvent> events = new ArrayList<>();
        controller.addNavigationListener(events::add);

        Diagnostic.Bag diagnostics = new Diagnostic.Bag();
        List<Router.RouteDefinition> registered = controller.registerRoutes(routesDoc, diagnostics);
        assertThat(diagnostics.hasErrors()).isFalse();
        assertThat(registered).hasSize(4);

        assertThat(controller.startInitial()).isTrue();
        assertThat(controller.currentEntry().routeName()).isEqualTo("login");
        assertThat(controller.currentEntry().viewPath()).isEqualTo("login.xml");
        assertThat(controller.backStack()).isEmpty();
        assertThat(controller.canGoBack().get()).isFalse();
        assertThat(controller.back()).isFalse();

        // Navigate from history="false" route -> home (history="true")
        assertThat(controller.to("home")).isTrue();
        assertThat(controller.currentEntry().routeName()).isEqualTo("home");
        assertThat(controller.backStack()).hasSize(1);
        assertThat(controller.canGoBack().get()).isFalse();
        assertThat(controller.back()).isFalse();

        // Navigate with typed NavigationArgs and slide transition
        NavigationArgs userArgs = NavigationArgs.of(
                "userId", 25,
                "username", "Abilio",
                "admin", true,
                "score", 9.5
        );
        assertThat(controller.to("userDetails", userArgs)).isTrue();
        assertThat(controller.currentEntry().routeName()).isEqualTo("userDetails");
        assertThat(controller.currentEntry().args().getInt("userId")).isEqualTo(25);
        assertThat(controller.currentEntry().args().getString("username")).isEqualTo("Abilio");
        assertThat(controller.currentEntry().args().getBoolean("admin")).isTrue();
        assertThat(controller.currentEntry().args().getDouble("score")).isEqualTo(9.5);
        assertThat(controller.canGoBack().get()).isTrue();
        assertThat(controller.backStack()).hasSize(2);

        // Back automatically reverses slide direction
        assertThat(controller.back()).isTrue();
        assertThat(controller.currentEntry().routeName()).isEqualTo("home");
        Router.NavigationEvent backEvent = events.get(events.size() - 1);
        assertThat(backEvent.back()).isTrue();
        assertThat(backEvent.transition().type()).isEqualTo(Transition.Type.SLIDE);
        assertThat(backEvent.transition().direction()).isEqualTo(Transition.Direction.LEFT);

        // Direct XML view navigation
        assertThat(controller.toView("standalone.xml", NavigationArgs.of("source", "menu"))).isTrue();
        assertThat(controller.currentEntry().viewPath()).isEqualTo("standalone.xml");
        assertThat(controller.currentEntry().args().getString("source")).isEqualTo("menu");
        assertThat(controller.canGoBack().get()).isTrue();

        // Replace replaces current top without adding depth
        assertThat(controller.replace("users")).isTrue();
        assertThat(controller.currentEntry().routeName()).isEqualTo("users");
        assertThat(controller.backStack()).hasSize(2);

        // clear() keeps current active view as new initial root without triggering another NavigationEvent
        int eventCountBeforeClear = events.size();
        controller.clear();
        assertThat(events).hasSize(eventCountBeforeClear);
        assertThat(controller.currentEntry().routeName()).isEqualTo("users");
        assertThat(controller.backStack()).hasSize(1);
        assertThat(controller.canGoBack().get()).isFalse();

        // clearAndTo resets stack to target
        assertThat(controller.clearAndTo("login")).isTrue();
        assertThat(controller.currentEntry().routeName()).isEqualTo("login");
        assertThat(controller.backStack()).isEmpty();

        controller.dispose();
    }

    @Test
    void navigationArgsValidatesPairsAndTypedAccessors() {
        NavigationArgs args = NavigationArgs.builder()
                .set("id", "42")
                .set("active", "true")
                .set("ratio", 1.75)
                .build();

        assertThat(args.getInt("id")).isEqualTo(42);
        assertThat(args.getLong("id")).isEqualTo(42L);
        assertThat(args.getBoolean("active")).isTrue();
        assertThat(args.getDouble("ratio")).isEqualTo(1.75);
        assertThat(args.getString("missing", "fallback")).isEqualTo("fallback");
        assertThat(args.contains("id")).isTrue();

        assertThatThrownBy(() -> NavigationArgs.ofEntries("oddKeyOnly"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> args.getInt("missing"))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
