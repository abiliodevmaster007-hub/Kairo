package dev.kairo.enterprise;

import dev.kairo.enterprise.models.DashboardScreenModel;
import dev.kairo.enterprise.services.PublicApiClientService;
import dev.kairo.extensions.charts.ChartsExtension;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.extension.runtime.ExtensionManager;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.css.CssStylesheet;
import dev.kairo.xml.KairoXmlParser;
import dev.kairo.ir.IRDocument;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

final class EnterpriseDashboardTest {

    @Test
    void runsEnterpriseDashboardWithChartsAndPublicApiIntegration() throws Exception {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);

        ExtensionManager manager = new ExtensionManager(registry, new CapabilityRegistry());
        manager.discoverClasspath();
        manager.validateAll();
        manager.loadAll();
        manager.initializeAll();
        manager.activateAll();
        manager.services().register(new PublicApiClientService());

        assertThat(registry.contains("Chart")).isTrue();
        assertThat(manager.services().find(PublicApiClientService.SERVICE_ID, PublicApiClientService.class)).isPresent();

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        AutoCloseable extensionAttachment = manager.attachRuntime(runtime);
        try {
            String xml = """
                    <Screen id="dash" target="dev.kairo.enterprise.models.DashboardScreenModel">
                      <Column gap="12">
                        <Text id="dashTitle" value="{welcomeTitle}"/>
                        <Button id="refreshBtn" text="Refresh" onClick="refreshTelemetry"/>
                      </Column>
                    </Screen>
                    """;
            IRDocument doc = new KairoXmlParser().parseDocument("dash.xml", xml);
            DashboardScreenModel model = new DashboardScreenModel();
            runtime.mountValidated(doc, CssStylesheet.empty(), model, Fixtures.STANDARD_PHONE);

            FakeRenderer.FakeNode titleNode = renderer.findByLogicalId("dashTitle");
            assertThat(titleNode).isNotNull();
            assertThat(titleNode.props.get("value")).contains("Kairo Enterprise");

            FakeRenderer.FakeNode btnNode = renderer.findByLogicalId("refreshBtn");
            assertThat(btnNode).isNotNull();
            renderer.dispatch(new dev.kairo.events.CommonEvents.ClickEvent(btnNode.id()));

            assertThat(model.activeUsersCount.get()).isEqualTo("1,504");
            runtime.destroy();
        } finally {
            extensionAttachment.close();
        }
    }
}
