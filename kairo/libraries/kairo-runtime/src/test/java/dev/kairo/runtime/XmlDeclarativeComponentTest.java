package dev.kairo.runtime;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.events.CommonEvents;
import dev.kairo.ir.IRDocument;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.navigation.Router;
import dev.kairo.resources.ResourceManager;
import dev.kairo.state.State;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

final class XmlDeclarativeComponentTest {

    public static final class NotificationController {
        public final State<String> badge = new State<>("NEW");

        public void onNotificationClicked() {
            badge.set("READ");
        }
    }

    public static final class ParentScreenModel extends KairoScreen {
        public final State<String> parentTitle = new State<>("Mensagem Global do Sistema");
        public final AtomicBoolean parentDismissed = new AtomicBoolean(false);

        public void triggerDismiss() {
            parentDismissed.set(true);
        }
    }

    @Test
    void expandsDeclarativeComponentWithParentInheritanceAndSlots() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);

        String xml = """
                <Screen id="main" target="dev.kairo.runtime.XmlDeclarativeComponentTest$ParentScreenModel">
                  <component name="Notificacao" props="title,severity,dismissible">
                    <Card class="notificacao-card sev-{severity}">
                      <Column class="notif-col">
                        <Text id="notifTitle" class="title">{title}</Text>
                        <Slot name="content">
                          <Text class="fallback-desc">Conteúdo padrão</Text>
                        </Slot>
                        <Button id="dismissBtn" if="{dismissible}" onClick="triggerDismiss">Fechar</Button>
                      </Column>
                    </Card>
                  </component>

                  <Column id="root">
                    <Notificacao 
                      title="{state.parentTitle}" 
                      severity="warning" 
                      dismissible="true">
                      <Text slot="content" id="customSlotText">Atenção requerida na base de dados.</Text>
                    </Notificacao>
                  </Column>
                </Screen>
                """;

        IRDocument parsed = new KairoXmlParser().parseDocument("notif.xml", xml);
        assertThat(parsed.diagnostics().hasErrors()).isFalse();
        assertThat(parsed.componentDefinitions()).containsKey("Notificacao");

        CssStylesheet sheet = new KairoCssParser().parse("Card.sev-warning { background: #B45309; }");
        ParentScreenModel model = new ParentScreenModel();

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.mountValidated(parsed, sheet, model, Fixtures.STANDARD_PHONE);

        FakeRenderer.FakeNode titleNode = renderer.findByLogicalId("notifTitle");
        assertThat(titleNode).isNotNull();
        assertThat(titleNode.props.get("text")).isEqualTo("Mensagem Global do Sistema");

        FakeRenderer.FakeNode slotNode = renderer.findByLogicalId("customSlotText");
        assertThat(slotNode).isNotNull();
        assertThat(slotNode.props.get("text")).isEqualTo("Atenção requerida na base de dados.");

        FakeRenderer.FakeNode dismissBtn = renderer.findByLogicalId("dismissBtn");
        assertThat(dismissBtn).isNotNull();
        renderer.dispatch(new CommonEvents.ClickEvent(dismissBtn.id()));
        assertThat(model.parentDismissed.get()).isTrue();

        runtime.destroy();
    }

    @Test
    void expandsDeclarativeComponentWithDedicatedController() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);

        String xml = """
                <Screen id="main">
                  <component name="WidgetBadge" target="dev.kairo.runtime.XmlDeclarativeComponentTest$NotificationController">
                    <Row id="badgeRow" class="badge-row" onClick="onNotificationClicked">
                      <Text id="badgeText" value="{badge}"/>
                    </Row>
                  </component>

                  <Column id="root">
                    <WidgetBadge id="myBadge"/>
                  </Column>
                </Screen>
                """;

        IRDocument parsed = new KairoXmlParser().parseDocument("badge.xml", xml);
        assertThat(parsed.diagnostics().hasErrors()).isFalse();

        KairoScreen model = new KairoScreen() {};
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.mountValidated(parsed, CssStylesheet.empty(), model, Fixtures.STANDARD_PHONE);

        FakeRenderer.FakeNode textNode = renderer.findByLogicalId("badgeText");
        assertThat(textNode).isNotNull();
        assertThat(textNode.props.get("value")).isEqualTo("NEW");

        FakeRenderer.FakeNode rowNode = renderer.findByLogicalId("badgeRow");
        assertThat(rowNode).isNotNull();
        renderer.dispatch(new CommonEvents.ClickEvent(rowNode.id()));

        assertThat(renderer.findByLogicalId("badgeText").props.get("value")).isEqualTo("READ");

        runtime.destroy();
    }

    @Test
    void resolvesExternalXmlComponentImportsRelativeToCaller() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        Router.registerAll(registry);

        String componentXml = """
                <component name="Notificacao" props="title,dismissible">
                  <Card class="notificacao-card">
                    <Column>
                      <Text id="extNotifTitle" value="{title}"/>
                      <Button id="extDismissBtn" if="{dismissible}" onClick="triggerDismiss" text="Fechar"/>
                    </Column>
                  </Card>
                </component>
                """;

        String screenXml = """
                <Screen id="home" target="dev.kairo.runtime.XmlDeclarativeComponentTest$ParentScreenModel">
                  <import src="../components/notificacao.xml" as="Notificacao"/>
                  <Column id="root">
                    <Notificacao title="{state.parentTitle}" dismissible="true"/>
                  </Column>
                </Screen>
                """;

        String routesXml = """
                <Routes start="home">
                  <Route name="home" path="/" view="screens/home.xml"/>
                </Routes>
                """;

        ResourceManager resources = ResourceManager.inMemory(Map.of(
                "kairo/routes.xml", routesXml,
                "kairo/components/notificacao.xml", componentXml,
                "kairo/screens/home.xml", screenXml
        ));

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setResourceManager(resources);
        runtime.mountRoutes(routesXml, CssStylesheet.empty(), LayoutConstraints.fixed(390, 844));

        FakeRenderer.FakeNode titleNode = renderer.findByLogicalId("extNotifTitle");
        assertThat(titleNode).isNotNull();
        assertThat(titleNode.props.get("value")).isEqualTo("Mensagem Global do Sistema");

        FakeRenderer.FakeNode btn = renderer.findByLogicalId("extDismissBtn");
        assertThat(btn).isNotNull();
        renderer.dispatch(new CommonEvents.ClickEvent(btn.id()));

        ParentScreenModel screenModel = (ParentScreenModel) runtime.activeModel();
        assertThat(screenModel.parentDismissed.get()).isTrue();

        runtime.destroy();
    }
}
