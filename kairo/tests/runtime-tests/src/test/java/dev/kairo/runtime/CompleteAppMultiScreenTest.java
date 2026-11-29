package dev.kairo.runtime;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.form.FormController;
import dev.kairo.components.input.InputComponents;
import dev.kairo.components.list.KairoListDiff;
import dev.kairo.components.navigation.NavigationComponents;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.navigation.Router;
import dev.kairo.testkit.EventTestDriver;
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
    void verifiesMultiScreenApplicationAllComponentsAndTransitions() throws Exception {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        FormController.registerAll(registry);
        KairoListDiff.registerAll(registry);
        Router.registerAll(registry);
        NavigationComponents.registerAll(registry);

        Path resDir = Path.of("").toAbsolutePath().endsWith("runtime-tests")
                ? Path.of("../../examples/login-slice/src/main/res/kairo")
                : Path.of("examples/login-slice/src/main/res/kairo");

        String routesXml = Files.readString(resDir.resolve("routes.xml"), StandardCharsets.UTF_8);
        String loginXml = Files.readString(resDir.resolve("login.xml"), StandardCharsets.UTF_8);
        String dashboardXml = Files.readString(resDir.resolve("dashboard.xml"), StandardCharsets.UTF_8);
        String tasksXml = Files.readString(resDir.resolve("tasks.xml"), StandardCharsets.UTF_8);
        String formXml = Files.readString(resDir.resolve("form.xml"), StandardCharsets.UTF_8);
        String profileXml = Files.readString(resDir.resolve("profile.xml"), StandardCharsets.UTF_8);
        String css = Files.readString(resDir.resolve("login.css"), StandardCharsets.UTF_8);

        KairoXmlParser parser = new KairoXmlParser();
        var routesDoc = parser.parseDocument("routes.xml", routesXml);
        assertThat(routesDoc.diagnostics().hasErrors()).isFalse();

        var loginDoc = parser.parseDocument("login.xml", loginXml);
        assertThat(loginDoc.diagnostics().hasErrors()).isFalse();

        var dashDoc = parser.parseDocument("dashboard.xml", dashboardXml);
        assertThat(dashDoc.diagnostics().hasErrors()).isFalse();

        var tasksDoc = parser.parseDocument("tasks.xml", tasksXml);
        assertThat(tasksDoc.diagnostics().hasErrors()).isFalse();

        var formDoc = parser.parseDocument("form.xml", formXml);
        assertThat(formDoc.diagnostics().hasErrors()).isFalse();

        var profileDoc = parser.parseDocument("profile.xml", profileXml);
        assertThat(profileDoc.diagnostics().hasErrors()).isFalse();

        CssStylesheet sheet = new KairoCssParser().parse(css);
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);

        runtime.registerXmlView("login.xml", loginXml);
        runtime.registerXmlView("dashboard.xml", dashboardXml);
        runtime.registerXmlView("tasks.xml", tasksXml);
        runtime.registerXmlView("form.xml", formXml);
        runtime.registerXmlView("profile.xml", profileXml);

        runtime.mountRoutes(routesDoc, sheet, Fixtures.STANDARD_PHONE);

        // 1. Initial Screen: Login
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("login");
        assertThat(renderer.findByLogicalId("heading").props.get("text")).isEqualTo("Entrar na conta");

        EventTestDriver driver = new EventTestDriver(renderer);

        // Type credentials and log in
        driver.typeText("email", "abilio@kairo.dev");
        driver.typeText("password", "master123");
        driver.click("submit");

        // 2. Transitioned to Dashboard
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("dashboard");
        assertThat(renderer.findByLogicalId("widgetCountText").props.get("text")).isEqualTo("47 Componentes");
        assertThat(renderer.findByLogicalId("dashBannerText").props.get("text")).contains("Kairo");

        // Navigate to Tasks screen via button
        driver.click("btnOpenTasks");
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("tasks");

        // 3. Tasks Screen: Add item and verify
        driver.typeText("taskInput", "Testar reconciliacao");
        driver.click("btnAddTask");

        // Navigate to Form screen
        runtime.navigation().to("form");
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("form");

        // 4. Form Screen: Type in form and submit
        driver.typeText("formName", "Abílio DevMaster");
        driver.click("btnSubmitForm");
        assertThat(renderer.findByLogicalId("formFeedback").props.get("text")).contains("Abílio DevMaster");

        // Navigate to Profile screen
        runtime.navigation().to("profile");
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("profile");
        assertThat(renderer.findByLogicalId("profUserName").props.get("text")).isEqualTo("Abílio DevMaster");

        // 5. Logout returns to login
        driver.click("btnLogout");
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("login");
        assertThat(renderer.findByLogicalId("heading").props.get("text")).isEqualTo("Entrar na conta");

        runtime.destroy();
        assertThat(renderer.mountedIds()).isEmpty();
    }
}
