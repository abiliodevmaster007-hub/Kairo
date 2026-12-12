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
    void verifiesShellSlotAndIsolatedFragmentsAcrossAllRoutesWithoutLayoutRepetition() throws Exception {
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
        assertThat(routesDoc.diagnostics().hasErrors()).isFalse();

        assertThat(parser.parseDocument("login.xml", loginXml).diagnostics().hasErrors()).isFalse();
        assertThat(parser.parseDocument("main.xml", mainXml).diagnostics().hasErrors()).isFalse();
        assertThat(parser.parseDocument("components/navbar.xml", navbarXml).diagnostics().hasErrors()).isFalse();
        assertThat(parser.parseDocument("components/drawer.xml", drawerXml).diagnostics().hasErrors()).isFalse();
        assertThat(parser.parseDocument("fragments/dashboard.xml", dashboardXml).diagnostics().hasErrors()).isFalse();
        assertThat(parser.parseDocument("fragments/tasks.xml", tasksXml).diagnostics().hasErrors()).isFalse();
        assertThat(parser.parseDocument("fragments/form.xml", formXml).diagnostics().hasErrors()).isFalse();
        assertThat(parser.parseDocument("fragments/profile.xml", profileXml).diagnostics().hasErrors()).isFalse();

        KairoCssParser.ParseResult cssResult = new KairoCssParser().parseWithDiagnostics("login.css", css);
        assertThat(cssResult.diagnostics().all()).isEmpty();
        CssStylesheet sheet = cssResult.stylesheet();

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
        runtime.verifyRendererConsistency();

        // 1. Initial Screen: Login
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("login");
        assertThat(renderer.findByLogicalId("heading").props.get("text")).isEqualTo("Entrar na conta");
        assertThat(renderer.findByLogicalId("email").props).containsEntry("hint", "Email").containsEntry("placeholder", "Email");
        assertThat(renderer.findByLogicalId("password").props).containsEntry("hint", "Palavra-passe").containsEntry("placeholder", "Palavra-passe");

        EventTestDriver driver = new EventTestDriver(renderer);

        // Log in -> replaces into Shell route ("main" -> initialRoute "dashboard")
        driver.typeText("email", "abilio@kairo.dev");
        driver.typeText("password", "master123");
        driver.click("submit");
        runtime.verifyRendererConsistency();

        // 2. Shell mounted once with Dashboard fragment inside <Slot name="content">
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("dashboard");
        assertThat(runtime.navigation().currentEntry().shellView()).isEqualTo("main.xml");
        assertThat(renderer.findByLogicalId("mainScreen")).isNotNull();
        assertThat(renderer.findByLogicalId("mainSlot")).isNotNull();
        assertThat(renderer.findByLogicalId("appTopBar")).isNotNull();
        assertThat(renderer.findByLogicalId("appNavBar")).isNotNull();
        assertThat(renderer.findByLogicalId("navDash").childOrder).isEmpty();
        assertThat(renderer.findByLogicalId("btnNotifications").childOrder).isEmpty();
        assertThat(renderer.findByLogicalId("shellFab")).isNotNull();
        assertThat(renderer.findByLogicalId("shellFab").childOrder).isEmpty();
        assertThat(renderer.findByLogicalId("shellTopTitle_title").props.get("text")).isEqualTo("Painel Geral");
        assertThat(renderer.findByLogicalId("widgetCountText").props.get("text")).isEqualTo("47 Ativos");

        // Trigger isolated fragment state update + shell state update without recreating shell
        var shellRootId = renderer.findByLogicalId("mainScreen").id();
        driver.click("btnDashPing");
        assertThat(renderer.findByLogicalId("dashBannerText").props.get("text")).contains("1x");
        driver.click("btnNotifications");
        assertThat(renderer.findByLogicalId("shellNotice").props.get("text")).contains("4 notificações");
        assertThat(renderer.findByLogicalId("mainScreen").id()).isEqualTo(shellRootId);

        // 3. Swap to Tasks fragment via NavBar while preserving shell instance & shell state!
        driver.click("navTasks");
        runtime.verifyRendererConsistency();
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("tasks");
        assertThat(renderer.findByLogicalId("mainScreen").id()).isEqualTo(shellRootId);
        assertThat(renderer.findByLogicalId("shellTopTitle_title").props.get("text")).isEqualTo("Tarefas & List Diff");
        assertThat(renderer.findByLogicalId("shellNotice").props.get("text")).contains("4 notificações");
        assertThat(renderer.findByLogicalId("dashboardFragment")).isNull();
        assertThat(renderer.findByLogicalId("tasksFragment")).isNotNull();

        // Mutate isolated TasksFragment state
        driver.typeText("taskInput", "Testar reconciliacao");
        driver.click("btnAddTask");
        assertThat(renderer.findByLogicalId("taskStatus").props.get("text")).contains("Itens (5)");

        // 4. Open Shell Drawer and navigate to Form fragment
        driver.click("btnToggleDrawer");
        assertThat(renderer.findByLogicalId("appDrawer")).isNotNull();
        assertThat(renderer.findByLogicalId("drawerItemDash").childOrder).isEmpty();
        driver.click("drawerItemForm");
        runtime.verifyRendererConsistency();

        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("form");
        assertThat(renderer.findByLogicalId("mainScreen").id()).isEqualTo(shellRootId);
        assertThat(renderer.findByLogicalId("appDrawer")).isNull();
        assertThat(renderer.findByLogicalId("shellTopTitle_title").props.get("text")).isEqualTo("Formulário & Validação");
        assertThat(renderer.findByLogicalId("tasksFragment")).isNull();
        assertThat(renderer.findByLogicalId("formFragment")).isNotNull();

        driver.typeText("formName", "Abílio DevMaster");
        driver.click("btnSubmitForm");
        assertThat(renderer.findByLogicalId("formFeedback").props.get("text")).contains("Abílio DevMaster");

        // 5. Navigate to Profile fragment via NavBar & test Logout
        driver.click("navProfile");
        runtime.verifyRendererConsistency();
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("profile");
        assertThat(renderer.findByLogicalId("shellTopTitle_title").props.get("text")).isEqualTo("Perfil de Utilizador");
        assertThat(renderer.findByLogicalId("profUserName").props.get("text")).isEqualTo("Abílio DevMaster");

        // Back returns to form fragment inside same shell
        assertThat(runtime.navigation().back()).isTrue();
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("form");
        assertThat(renderer.findByLogicalId("mainScreen").id()).isEqualTo(shellRootId);

        // Logout via Drawer unmounts shell and returns to standalone Login
        driver.click("btnToggleDrawer");
        driver.click("drawerLogout");
        runtime.verifyRendererConsistency();
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("login");
        assertThat(renderer.findByLogicalId("mainScreen")).isNull();
        assertThat(renderer.findByLogicalId("heading").props.get("text")).isEqualTo("Entrar na conta");

        runtime.destroy();
        assertThat(renderer.mountedIds()).isEmpty();
    }
}
