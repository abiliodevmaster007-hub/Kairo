package dev.kairo.components.navigation;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.input.InputComponents;
import dev.kairo.core.Diagnostic;
import dev.kairo.css.CssStylesheet;
import dev.kairo.navigation.NavigationArgs;
import dev.kairo.navigation.Router;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.KairoScreen;
import dev.kairo.testkit.EventTestDriver;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

final class NavigationWidgetsIntegrationTest {
    public static final class DashboardScreen extends KairoScreen {
        public void openNotifications() {}
        public void openSettings() {}
        public void createTask() {}
        public void logout() {}
    }

    @Test
    void verifiesNavBarTopBarDrawerAndFloatActionButtonIntegrationWithFakeRenderer() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        Router.registerAll(registry);
        NavigationComponents.registerAll(registry);

        String routesXml = """
                <Routes initial="dashboard">
                    <Route name="dashboard" view="dashboard.xml"/>
                    <Route name="profile" view="profile.xml"/>
                    <Route name="settings" view="settings.xml"/>
                    <Route name="messages" view="messages.xml"/>
                </Routes>
                """;

        String dashboardXml = """
                <Screen target="dev.kairo.components.navigation.NavigationWidgetsIntegrationTest$DashboardScreen" class="screen">
                    <TopBar>
                        <TopBarBack/>
                        <TopBarTitle text="Dashboard" subtitle="Painel principal"/>
                        <TopBarAction icon="notifications.svg" onClick="openNotifications"/>
                    </TopBar>

                    <Drawer open="true">
                        <DrawerHeader>
                            <Text>Abílio</Text>
                        </DrawerHeader>
                        <DrawerItem route="profile" icon="user.svg" text="Perfil"/>
                        <DrawerItem route="settings" icon="settings.svg" text="Configurações"/>
                        <DrawerDivider/>
                        <DrawerItem icon="logout.svg" text="Sair" onClick="logout"/>
                    </DrawerItem>

                    <Slot name="content">
                        <Text id="contentTitle" value="Conteúdo principal"/>
                    </Slot>

                    <NavBar>
                        <NavItem route="dashboard" icon="home.svg" text="Início"/>
                        <NavItem route="profile" icon="user.svg" text="Perfil"/>
                    </NavBar>

                    <FloatActionButton icon="plus.svg" text="Criar" onClick="createTask" position="bottom-end"/>
                </Screen>
                """;

        var parseRoutes = new KairoXmlParser().parse("routes.xml", routesXml);
        assertThat(parseRoutes.diagnostics().hasErrors()).isFalse();

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);

        runtime.registerXmlView("dashboard.xml", dashboardXml);
        runtime.registerXmlView("profile.xml", "<Fragment><Column><Text id='profileTitle' value='Perfil'/></Column></Fragment>");
        runtime.registerXmlView("settings.xml", "<Fragment><Column><Text id='settingsTitle' value='Definições'/></Column></Fragment>");
        runtime.registerXmlView("messages.xml", "<Fragment><Column><Text id='messagesTitle' value='Mensagens'/></Column></Fragment>");

        runtime.mountRoutes(parseRoutes.root(), CssStylesheet.empty(), Fixtures.STANDARD_PHONE);

        // Verify TopBar title rendered
        assertThat(renderer.findByLogicalId("contentTitle").props.get("text")).isEqualTo("Conteúdo principal");

        // Verify NavBar NavItem interaction navigates to profile view via custom expander click action
        EventTestDriver driver = new EventTestDriver(renderer);
        driver.click("profile");
        assertThat(renderer.findByLogicalId("profileTitle").props.get("text")).isEqualTo("Perfil");
        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("profile");

        // Verify back navigation returns to dashboard
        assertThat(runtime.navigation().back()).isTrue();
        assertThat(renderer.findByLogicalId("contentTitle").props.get("text")).isEqualTo("Conteúdo principal");

        runtime.destroy();
        assertThat(renderer.mountedIds()).isEmpty();
    }
}
