package dev.kairo.navigation;

import dev.kairo.core.Diagnostic;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

final class RoutesXmlTest {
    @Test
    void parsesAndRegistersRoutesFromXmlSuccessfully() {
        String xml = """
                <Routes initial="home">
                    <Route name="login" view="login.xml" history="false" transition="none"/>
                    <Route name="home" view="home.xml" transition="fade" initial="true"/>
                    <Route path="/items/:itemId" screen="ItemDetail" transition="slide"/>
                    <Route path="*" screen="NotFound"/>
                </Routes>
                """;

        var parseResult = new KairoXmlParser().parse("app-routes.xml", xml);
        assertThat(parseResult.diagnostics().hasErrors()).isFalse();

        Router router = new Router();
        Diagnostic.Bag regDiag = new Diagnostic.Bag();
        List<Router.RouteDefinition> routes = router.registerRoutes(parseResult.root(), regDiag);
        assertThat(regDiag.hasErrors()).isFalse();
        assertThat(routes).hasSize(4);

        assertThat(router.initialRouteTarget()).isEqualTo("home");

        // Verify named route registration
        assertThat(router.navigate("login")).isTrue();
        assertThat(router.current().get().viewPath()).isEqualTo("login.xml");
        assertThat(router.current().get().history()).isIsFalse();

        // Verify path parameter routing
        assertThat(router.navigate("/items/99")).isTrue();
        assertThat(router.current().get().screenName()).isEqualTo("ItemDetail");
        assertThat(router.current().get().params()).containsEntry("itemId", "99");
        assertThat(router.current().get().transition().type()).isEqualTo(Transition.Type.SLIDE);

        // Verify wildcard route
        assertThat(router.navigate("/some/unknown/path")).isTrue();
        assertThat(router.current().get().screenName()).isEqualTo("NotFound");
    }

    @Test
    void catchesMissingRouteAttributesAndDiagnostics() {
        String invalidXml = """
                <Routes>
                    <Route history="true"/>
                    <Route name="bad" />
                </Routes>
                """;

        var parseResult = new KairoXmlParser().parse("invalid-routes.xml", invalidXml);
        Router router = new Router();
        Diagnostic.Bag regDiag = new Diagnostic.Bag();
        router.registerRoutes(parseResult.root(), regDiag);

        assertThat(regDiag.hasErrors()).isTrue();
    }
}
