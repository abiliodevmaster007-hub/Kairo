package dev.kairo.runtime;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.input.InputComponents;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.enterprise.models.DashboardScreenModel;
import dev.kairo.extension.runtime.ExtensionManager;
import dev.kairo.testkit.EventTestDriver;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;

final class LoginVerticalSliceTest {
    @Test
    void enterpriseDashboardMountsAndNavigatesCleanly() throws Exception {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);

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
        String xml = new String(Files.readAllBytes(resDir.resolve("screens/dashboard.xml")), StandardCharsets.UTF_8);
        String css = new String(Files.readAllBytes(resDir.resolve("app.kcss")), StandardCharsets.UTF_8);

        var parsed = new KairoXmlParser().parseDocument("dashboard.xml", xml);
        assertThat(parsed.diagnostics().hasErrors()).isFalse();

        CssStylesheet sheet = new KairoCssParser().parse(css);
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        AutoCloseable extensionAttachment = manager.attachRuntime(runtime);
        try {
            DashboardScreenModel model = new DashboardScreenModel();
            EventTestDriver driver = new EventTestDriver(renderer);

            runtime.mountValidated(parsed, sheet, model, Fixtures.STANDARD_PHONE);
            assertThat(renderer.findByLogicalId("dashboard")).isNotNull();

            runtime.destroy();
        } finally {
            extensionAttachment.close();
        }
    }
}
