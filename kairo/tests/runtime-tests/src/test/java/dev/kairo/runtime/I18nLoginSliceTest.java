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

final class I18nLoginSliceTest {

    @Test
    void switchesLanguageLiveBetweenPortugueseAndEnglishAcrossLoginShellAndFragments() throws Exception {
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
        String mainXml = Files.readString(resDir.resolve("main.xml"), StandardCharsets.UTF_8);
        String navbarXml = Files.readString(resDir.resolve("components/navbar.xml"), StandardCharsets.UTF_8);
        String drawerXml = Files.readString(resDir.resolve("components/drawer.xml"), StandardCharsets.UTF_8);
        String dashboardXml = Files.readString(resDir.resolve("fragments/dashboard.xml"), StandardCharsets.UTF_8);
        String tasksXml = Files.readString(resDir.resolve("fragments/tasks.xml"), StandardCharsets.UTF_8);
        String formXml = Files.readString(resDir.resolve("fragments/form.xml"), StandardCharsets.UTF_8);
        String profileXml = Files.readString(resDir.resolve("fragments/profile.xml"), StandardCharsets.UTF_8);
        String css = Files.readString(resDir.resolve("login.css"), StandardCharsets.UTF_8);

        KairoXmlParser parser = new KairoXmlParser();
        var routesDoc = parser.parseDocument("routes.xml", routesXml);
        CssStylesheet sheet = new KairoCssParser().parse(css);

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.registerXmlView("login.xml", loginXml);
        runtime.registerXmlView("main.xml", mainXml);
        runtime.registerXmlView("components/navbar.xml", navbarXml);
        runtime.registerXmlView("components/drawer.xml", drawerXml);
        runtime.registerXmlView("fragments/dashboard.xml", dashboardXml);
        runtime.registerXmlView("fragments/tasks.xml", tasksXml);
        runtime.registerXmlView("fragments/form.xml", formXml);
        runtime.registerXmlView("fragments/profile.xml", profileXml);

        runtime.mountRoutes(routesDoc, sheet, Fixtures.STANDARD_PHONE);
        EventTestDriver driver = new EventTestDriver(renderer);

        // Default is Portuguese
        assertThat(renderer.findByLogicalId("heading").props.get("text")).isEqualTo("Entrar na conta");
        assertThat(renderer.findByLogicalId("submit").props.get("text")).isEqualTo("Entrar");

        // Trigger validation error in PT, then switch live to EN
        driver.typeText("email", "invalido");
        driver.typeText("password", "kairo123");
        driver.click("submit");
        assertThat(renderer.findByLogicalId("feedback").props.get("text"))
                .isEqualTo("Introduza um email válido.");

        driver.click("btnLangToggle");
        assertThat(runtime.locale().getLanguage()).isEqualTo("en");
        assertThat(renderer.findByLogicalId("heading").props.get("text")).isEqualTo("Sign in to account");
        assertThat(renderer.findByLogicalId("password").props.get("hint")).isEqualTo("Password");
        assertThat(renderer.findByLogicalId("submit").props.get("text")).isEqualTo("Sign In");
        assertThat(renderer.findByLogicalId("feedback").props.get("text"))
                .isEqualTo("Enter a valid email.");

        // Sign in and verify Dashboard + Shell chrome in EN
        driver.typeText("email", "abilio@kairo.dev");
        driver.click("submit");
        assertThat(renderer.findByLogicalId("shellTopTitle_title").props.get("text")).isEqualTo("Dashboard");
        assertThat(renderer.findByLogicalId("navTasks").props.get("text")).isEqualTo("Tasks");
        assertThat(renderer.findByLogicalId("widgetCountText").props.get("text")).isEqualTo("47 Active");

        // Switch to Profile and toggle back to Português via Profile <Select>
        driver.click("navProfile");
        assertThat(renderer.findByLogicalId("shellTopTitle_title").props.get("text")).isEqualTo("User Profile");
        assertThat(renderer.findByLogicalId("profUserRole").props.get("text")).isEqualTo("Software Engineer");
        assertThat(renderer.findByLogicalId("btnLogout").props.get("text")).isEqualTo("Sign Out");

        driver.selectOption("profLang", "Português");
        assertThat(runtime.locale().getLanguage()).isEqualTo("pt");
        assertThat(renderer.findByLogicalId("shellTopTitle_title").props.get("text")).isEqualTo("Perfil de Utilizador");
        assertThat(renderer.findByLogicalId("profUserRole").props.get("text")).isEqualTo("Engenheiro de Software");
        assertThat(renderer.findByLogicalId("btnLogout").props.get("text")).isEqualTo("Terminar Sessão");

        // Switch via TopBar language button to EN and inspect Tasks
        driver.click("btnLang");
        assertThat(runtime.locale().getLanguage()).isEqualTo("en");
        driver.click("navTasks");
        assertThat(renderer.findByLogicalId("shellTopTitle_title").props.get("text")).isEqualTo("Tasks & List Diff");
        assertThat(renderer.findByLogicalId("taskStatus").props.get("text")).contains("Items (4)");

        runtime.destroy();
    }
}
