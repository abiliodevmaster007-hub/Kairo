package dev.kairo.runtime;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.input.InputComponents;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.extension.runtime.ExtensionManager;
import dev.kairo.navigation.Router;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

final class CompleteAppMultiScreenTest {
    @Test
    void enterpriseDashboardMultiScreenNavigationLoadsCleanly() throws Exception {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        Router.registerAll(registry);

        ExtensionManager manager = new ExtensionManager(registry, new CapabilityRegistry());
        manager.discoverClasspath();
        manager.validateAll();
        manager.loadAll();
        manager.initializeAll();
        manager.activateAll();
        assertThat(registry.contains("Chart")).isTrue();

        Path resDir = Path.of("").toAbsolutePath().endsWith("runtime-tests")
                ? Path.of("../../examples/enterprise-dashboard/src/main/res/kairo")
                : Path.of("examples/enterprise-dashboard/src/main/res/kairo");

        String routesXml = Files.readString(resDir.resolve("routes.xml"), StandardCharsets.UTF_8);
        String dashboardXml = Files.readString(resDir.resolve("screens/dashboard.xml"), StandardCharsets.UTF_8);
        String analyticsXml = Files.readString(resDir.resolve("screens/analytics.xml"), StandardCharsets.UTF_8);
        String css = Files.readString(resDir.resolve("app.kcss"), StandardCharsets.UTF_8);

        KairoXmlParser parser = new KairoXmlParser();
        var routesDoc = parser.parseDocument("routes.xml", routesXml);
        CssStylesheet sheet = new KairoCssParser().parse(css);

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        AutoCloseable extensionAttachment = manager.attachRuntime(runtime);
        try {
            runtime.registerXmlView("screens/dashboard.xml", dashboardXml);
            runtime.registerXmlView("screens/analytics.xml", analyticsXml);

            runtime.mountRoutes(routesDoc, sheet, Fixtures.STANDARD_PHONE);
            assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("dashboard");

            runtime.navigation().to("analytics");
            assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("analytics");

            runtime.destroy();
        } finally {
            extensionAttachment.close();
        }
    }
}
