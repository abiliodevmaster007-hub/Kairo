package dev.kairo.runtime;

import dev.kairo.annotations.UIState;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.navigation.NavigationComponents;
import dev.kairo.core.KairoId;
import dev.kairo.css.CssStylesheet;
import dev.kairo.events.CommonEvents;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.navigation.Router;
import dev.kairo.resources.ResourceManager;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.xml.KairoXmlParser;
import dev.kairo.xml.XmlHotReloader;
import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

final class XmlHotReloadRuntimeTest {

    public static final class CounterScreen extends KairoScreen {
        @UIState
        int count = 0;

        public String counterLabel() {
            return "Count=" + count;
        }

        public void increment() {
            count++;
        }
    }

    @Test
    void hotReloadsSingleViewXmlWithoutLosingLiveUiStateAndRollsBackBrokenEdits() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);

        String xmlV1 = """
                <Screen id="root" target="dev.kairo.runtime.XmlHotReloadRuntimeTest$CounterScreen">
                  <Column>
                    <Text id="counterText" value="{counterLabel}"/>
                    <Button id="btnInc" onClick="increment">+1</Button>
                  </Column>
                </Screen>
                """;
        var docV1 = new KairoXmlParser().parseDocument("counter.xml", xmlV1);
        assertThat(docV1.diagnostics().hasErrors()).isFalse();

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        XmlHotReloader reloader = new XmlHotReloader();
        runtime.attachHotReloader(reloader);

        CounterScreen model = new CounterScreen();
        runtime.mount(docV1, CssStylesheet.empty(), model, LayoutConstraints.fixed(390, 844));

        KairoId btnId = findNodeId(runtime.currentTree(), "btnInc");
        renderer.dispatch(new CommonEvents.ClickEvent(btnId));
        renderer.dispatch(new CommonEvents.ClickEvent(btnId));
        assertThat(model.count).isEqualTo(2);
        assertThat(renderer.findById(findNodeId(runtime.currentTree(), "counterText")).props.get("value"))
                .isEqualTo("Count=2");

        // Hot-reload XML with an extra badge and updated button text while keeping live count == 2
        String xmlV2 = """
                <Screen id="root" target="dev.kairo.runtime.XmlHotReloadRuntimeTest$CounterScreen">
                  <Column>
                    <Text id="hotBadge" value="Live Reloaded"/>
                    <Text id="counterText" value="{counterLabel}"/>
                    <Button id="btnInc" onClick="increment">Add One</Button>
                  </Column>
                </Screen>
                """;
        reloader.reload("counter.xml", xmlV2);

        assertThat(model.count).isEqualTo(2);
        assertThat(renderer.findById(findNodeId(runtime.currentTree(), "hotBadge")).props.get("value"))
                .isEqualTo("Live Reloaded");
        assertThat(renderer.findById(findNodeId(runtime.currentTree(), "counterText")).props.get("value"))
                .isEqualTo("Count=2");
        assertThat(renderer.findById(findNodeId(runtime.currentTree(), "btnInc")).props.get("text"))
                .isEqualTo("Add One");

        // Broken binding/XML edit must be rejected cleanly without corrupting the live screen
        KairoRuntime.HotReloadOutcome badOutcome = runtime.hotReloadXml(
                "counter.xml",
                "<Screen id=\"root\"><UnknownWidget/></Screen>"
        );
        assertThat(badOutcome.applied()).isFalse();
        assertThat(badOutcome.rolledBack()).isTrue();
        assertThat(findNodeId(runtime.currentTree(), "hotBadge")).isNotNull();
        assertThat(model.count).isEqualTo(2);

        runtime.destroy();
    }

    @Test
    void hotReloadsActiveShellFragmentAndStylesheetPreservingFragmentState() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        Router.registerAll(registry);
        NavigationComponents.registerAll(registry);

        String routesXml = """
                <Routes start="home">
                  <Route name="home" path="/" view="fragments/counter.xml" shell="shell.xml" slot="content"/>
                </Routes>
                """;
        String shellXml = """
                <Screen id="shellRoot">
                  <Column>
                    <Text id="shellHeader" class="header" value="Kairo Shell"/>
                    <Slot id="mainSlot" name="content"/>
                  </Column>
                </Screen>
                """;
        String fragXmlV1 = """
                <Fragment id="fragRoot" target="dev.kairo.runtime.XmlHotReloadRuntimeTest$CounterScreen">
                  <Column>
                    <Text id="fragCounter" value="{counterLabel}"/>
                    <Button id="fragBtn" onClick="increment">Inc</Button>
                  </Column>
                </Fragment>
                """;
        String cssV1 = ".header { color: #FFFFFF; }";

        ResourceManager rm = ResourceManager.inMemory(Map.of(
                "kairo/routes.xml", routesXml,
                "kairo/shell.xml", shellXml,
                "kairo/fragments/counter.xml", fragXmlV1,
                "kairo/app.css", cssV1
        ));

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setResourceManager(rm);
        XmlHotReloader reloader = new XmlHotReloader();
        runtime.attachHotReloader(reloader);

        runtime.mountRoutes(routesXml, new dev.kairo.css.KairoCssParser().parse(cssV1), LayoutConstraints.fixed(390, 844));
        KairoId fragBtn = findNodeId(runtime.currentTree(), "fragBtn");
        renderer.dispatch(new CommonEvents.ClickEvent(fragBtn));
        assertThat(renderer.findById(findNodeId(runtime.currentTree(), "fragCounter")).props.get("value"))
                .isEqualTo("Count=1");

        // Hot-reload fragment XML through reloader (keeping live @UIState count=1 inside fragment!)
        String fragXmlV2 = """
                <Fragment id="fragRoot" target="dev.kairo.runtime.XmlHotReloadRuntimeTest$CounterScreen">
                  <Column>
                    <Text id="fragTitle" value="Hot Fragment"/>
                    <Text id="fragCounter" value="{counterLabel}"/>
                    <Button id="fragBtn" onClick="increment">Inc</Button>
                  </Column>
                </Fragment>
                """;
        reloader.reload("fragments/counter.xml", fragXmlV2);
        assertThat(findNodeId(runtime.currentTree(), "fragTitle")).isNotNull();
        assertThat(renderer.findById(findNodeId(runtime.currentTree(), "fragCounter")).props.get("value"))
                .isEqualTo("Count=1");

        // Hot-reload CSS stylesheet and verify style update patch is reflected
        reloader.reloadStylesheet("app.css", ".header { color: #38BDF8; }");
        KairoId headerId = findNodeId(runtime.currentTree(), "shellHeader");
        assertThat(renderer.findById(headerId).style.get("color")).isEqualTo("#38BDF8");

        runtime.destroy();
    }

    private static KairoId findNodeId(VirtualNode node, String logicalId) {
        if (node == null) return null;
        if (logicalId.equals(node.logicalId())) {
            return node.id();
        }
        for (VirtualNode child : node.children()) {
            KairoId found = findNodeId(child, logicalId);
            if (found != null) return found;
        }
        return null;
    }
}
