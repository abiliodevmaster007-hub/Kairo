package dev.kairo.runtime;

import dev.kairo.annotations.UIState;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.input.InputComponents;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.navigation.NavigationArgs;
import dev.kairo.navigation.Router;
import dev.kairo.resources.ResourceManager;
import dev.kairo.testkit.EventTestDriver;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class NavigationIntegrationTest {
    public static final class LoginScreen extends KairoScreen {
        static final AtomicInteger ENTER_COUNT = new AtomicInteger();

        @UIState String email = "abilio@kairo.dev";

        @Override
        protected void onEnter(NavigationArgs args) {
            ENTER_COUNT.incrementAndGet();
        }

        public void signIn() {
            setState(() -> email = "signed@kairo.dev");
            navigate().replace("home");
        }
    }

    public static final class HomeScreen extends KairoScreen {
        static final AtomicInteger ENTER_COUNT = new AtomicInteger();

        @UIState String welcome = "Inicio";

        @Override
        protected void onEnter(NavigationArgs args) {
            ENTER_COUNT.incrementAndGet();
        }

        public void openUserDetails() {
            navigate().to("userDetails", NavigationArgs.of(
                    "userId", 25,
                    "username", "Abilio"
            ));
        }

        public void openPureAboutView() {
            navigate().toView("about.xml", NavigationArgs.of("origin", "home"));
        }
    }

    public static final class UserDetailsView extends KairoScreen {
        static final AtomicInteger ENTER_COUNT = new AtomicInteger();
        static final List<String> ENTERED_USERS = new ArrayList<>();

        @UIState int userId;
        @UIState String username = "";

        @Override
        protected void onEnter(NavigationArgs args) {
            ENTER_COUNT.incrementAndGet();
            this.userId = args.getInt("userId");
            this.username = args.getString("username");
            ENTERED_USERS.add(this.username + "#" + this.userId);
        }

        public void renameUser() {
            setState(() -> username = "Abilio Atualizado");
        }

        public void goBack() {
            navigate().back();
        }
    }

    public static final class RedirectingSplashView extends KairoScreen {
        static final AtomicInteger ENTER_COUNT = new AtomicInteger();

        @Override
        protected void onEnter(NavigationArgs args) {
            ENTER_COUNT.incrementAndGet();
            navigate().replace("home");
        }
    }

    private static final String ROUTES_XML = """
            <Routes>
                <Route view="login.xml" name="login" history="false"/>
                <Route view="home.xml" name="home" transition="fade"/>
                <Route view="users.xml" name="users"/>
                <Route view="userDetails.xml" name="userDetails" transition="slide"/>
            </Routes>
            """;

    private static final String LOGIN_XML = """
            <Column target="dev.kairo.runtime.NavigationIntegrationTest$LoginScreen" class="screen">
                <Text id="loginTitle" value="Entrar"/>
                <Button id="loginBtn" onClick="signIn">Entrar</Button>
            </Column>
            """;

    private static final String HOME_XML = """
            <Column target="dev.kairo.runtime.NavigationIntegrationTest$HomeScreen" class="screen">
                <Text id="homeTitle" value="{{ welcome }}"/>
                <Button id="openDetailsBtn" onClick="openUserDetails">Detalhes</Button>
                <Button id="goUsersBtn" onClick="navigate('users')">Utilizadores</Button>
                <Button id="openAboutBtn" onClick="openPureAboutView">Sobre</Button>
            </Column>
            """;

    private static final String USERS_XML = """
            <Column class="screen">
                <Text id="usersTitle">Lista de utilizadores</Text>
                <Button id="usersBackBtn" onClick="navigate().back()">Voltar</Button>
            </Column>
            """;

    private static final String USER_DETAILS_XML = """
            <Column target="dev.kairo.runtime.NavigationIntegrationTest$UserDetailsView" class="screen">
                <Text id="detailUsername" value="{{ username }}"/>
                <Text id="detailUserId" value="{{ userId }}"/>
                <Button id="renameBtn" onClick="renameUser">Renomear</Button>
                <Button id="backBtn" onClick="goBack">Voltar</Button>
            </Column>
            """;

    private static final String ABOUT_XML = """
            <Column class="screen">
                <Text id="aboutText">Sobre a aplicacao</Text>
                <Button id="aboutBackBtn" onClick="navigate().back()">Voltar</Button>
            </Column>
            """;

    private static ComponentRegistry createRegistry() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        Router.registerAll(registry);
        return registry;
    }

    @Test
    void executesDeclarativeRoutesTargetInstantiationPureViewsArgsOnEnterBackReplaceAndClear() {
        LoginScreen.ENTER_COUNT.set(0);
        HomeScreen.ENTER_COUNT.set(0);
        UserDetailsView.ENTER_COUNT.set(0);
        UserDetailsView.ENTERED_USERS.clear();

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(createRegistry(), renderer);
        EventTestDriver driver = new EventTestDriver(renderer);

        runtime.registerXmlView("login.xml", LOGIN_XML);
        runtime.registerXmlView("home.xml", HOME_XML);
        runtime.registerXmlView("users.xml", USERS_XML);
        runtime.registerXmlView("userDetails.xml", USER_DETAILS_XML);
        runtime.registerXmlView("about.xml", ABOUT_XML);

        CssStylesheet sheet = new KairoCssParser().parse(Fixtures.LOGIN_CSS);
        runtime.mountRoutes(ROUTES_XML, sheet, Fixtures.STANDARD_PHONE);

        // Initial route: login (history="false"), onEnter invoked once
        assertThat(renderer.findByLogicalId("loginTitle").props.get("text")).isEqualTo("Entrar");
        assertThat(LoginScreen.ENTER_COUNT.get()).isEqualTo(1);
        assertThat(runtime.navigation().backStack()).isEmpty();
        assertThat(runtime.navigation().canGoBack().get()).isFalse();

        // Clicking loginBtn executes signIn() -> state change + replace("home")
        driver.click("loginBtn");
        assertThat(renderer.findByLogicalId("homeTitle").props.get("text")).isEqualTo("Inicio");
        assertThat(HomeScreen.ENTER_COUNT.get()).isEqualTo(1);
        assertThat(renderer.lastTransition()).isEqualTo(
                new FakeRenderer.TransitionRecord("FADE", "NONE", 260, false)
        );
        // Because login had history="false", back() from home cannot go back to login
        assertThat(runtime.navigation().backStack()).hasSize(1);
        assertThat(runtime.navigation().canGoBack().get()).isFalse();
        assertThat(runtime.navigation().back()).isFalse();

        // Click openDetailsBtn -> navigate().to("userDetails", NavigationArgs.of("userId", 25, "username", "Abilio"))
        driver.click("openDetailsBtn");
        assertThat(renderer.findByLogicalId("detailUsername").props.get("text")).isEqualTo("Abilio");
        assertThat(renderer.findByLogicalId("detailUserId").props.get("text")).isEqualTo("25");
        assertThat(UserDetailsView.ENTER_COUNT.get()).isEqualTo(1);
        assertThat(UserDetailsView.ENTERED_USERS).containsExactly("Abilio#25");
        assertThat(renderer.lastTransition()).isEqualTo(
                new FakeRenderer.TransitionRecord("SLIDE", "LEFT", 260, false)
        );

        // Mutating @UIState and recomputing MUST NOT re-trigger onEnter
        driver.click("renameBtn");
        runtime.recompute();
        assertThat(renderer.findByLogicalId("detailUsername").props.get("text")).isEqualTo("Abilio Atualizado");
        assertThat(UserDetailsView.ENTER_COUNT.get()).isEqualTo(1);

        // Back from userDetails returns to home with reversed slide transition (RIGHT) and re-enters HomeScreen
        driver.click("backBtn");
        assertThat(renderer.findByLogicalId("homeTitle").props.get("text")).isEqualTo("Inicio");
        assertThat(HomeScreen.ENTER_COUNT.get()).isEqualTo(2);
        assertThat(renderer.lastTransition()).isEqualTo(
                new FakeRenderer.TransitionRecord("SLIDE", "RIGHT", 260, true)
        );

        // XML declarative navigation action: onClick="navigate('users')" -> pure XML view without target
        driver.click("goUsersBtn");
        assertThat(renderer.findByLogicalId("usersTitle").props.get("text")).isEqualTo("Lista de utilizadores");

        // XML declarative navigation().back() -> back to home
        driver.click("usersBackBtn");
        assertThat(renderer.findByLogicalId("homeTitle").props.get("text")).isEqualTo("Inicio");

        // Direct view navigation to pure XML view via toView("about.xml", args)
        driver.click("openAboutBtn");
        assertThat(renderer.findByLogicalId("aboutText").props.get("text")).isEqualTo("Sobre a aplicacao");
        assertThat(runtime.navigation().currentEntry().args().getString("origin")).isEqualTo("home");

        // clear() drops prior history without re-invoking onEnter
        int homeCountBeforeClear = HomeScreen.ENTER_COUNT.get();
        runtime.navigation().clear();
        assertThat(runtime.navigation().backStack()).hasSize(1);
        assertThat(runtime.navigation().canGoBack().get()).isFalse();
        assertThat(renderer.findByLogicalId("aboutText").props.get("text")).isEqualTo("Sobre a aplicacao");
        assertThat(HomeScreen.ENTER_COUNT.get()).isEqualTo(homeCountBeforeClear);

        // clearAndTo("login") resets stack cleanly
        assertThat(runtime.navigation().clearAndTo("login")).isTrue();
        assertThat(renderer.findByLogicalId("loginTitle").props.get("text")).isEqualTo("Entrar");
        assertThat(runtime.navigation().backStack()).isEmpty();
        assertThat(LoginScreen.ENTER_COUNT.get()).isEqualTo(2);

        runtime.destroy();
        assertThat(renderer.mountedIds()).isEmpty();
        assertThat(runtime.retainedListenerDisposableCount()).isZero();
        assertThat(runtime.ownedNodeScopeCount()).isZero();
    }

    @Test
    void plainMountAndRecomputeNeverInvokeOnEnterWhileReentrantOnEnterRedirectWorks() {
        UserDetailsView.ENTER_COUNT.set(0);
        HomeScreen.ENTER_COUNT.set(0);
        RedirectingSplashView.ENTER_COUNT.set(0);

        // 1. Plain mount() + recompute() + setState() must NEVER call onEnter
        FakeRenderer standaloneRenderer = new FakeRenderer();
        KairoRuntime standalone = new KairoRuntime(createRegistry(), standaloneRenderer);
        UserDetailsView directView = new UserDetailsView();
        var doc = new KairoXmlParser().parseDocument("userDetails.xml", USER_DETAILS_XML);
        standalone.mount(doc, CssStylesheet.empty(), directView, Fixtures.STANDARD_PHONE);
        standalone.recompute();
        directView.renameUser();
        assertThat(UserDetailsView.ENTER_COUNT.get()).isZero();
        standalone.destroy();

        // 2. Two independent KairoRuntime instances run concurrently without shared singleton interference
        FakeRenderer rendererA = new FakeRenderer();
        FakeRenderer rendererB = new FakeRenderer();
        KairoRuntime runtimeA = new KairoRuntime(createRegistry(), rendererA);
        KairoRuntime runtimeB = new KairoRuntime(createRegistry(), rendererB);

        String splashXml = """
                <Column target="dev.kairo.runtime.NavigationIntegrationTest$RedirectingSplashView" class="screen">
                    <Text id="splashText">A carregar</Text>
                </Column>
                """;
        runtimeA.registerXmlView("splash.xml", splashXml);
        runtimeA.registerXmlView("home.xml", HOME_XML);
        runtimeA.mountRoutes("""
                <Routes>
                    <Route view="splash.xml" name="splash" history="false"/>
                    <Route view="home.xml" name="home"/>
                </Routes>
                """, CssStylesheet.empty(), Fixtures.STANDARD_PHONE);

        // Redirect inside RedirectingSplashView.onEnter immediately replaces splash with home
        assertThat(RedirectingSplashView.ENTER_COUNT.get()).isEqualTo(1);
        assertThat(rendererA.findByLogicalId("homeTitle").props.get("text")).isEqualTo("Inicio");
        assertThat(runtimeA.navigation().currentEntry().routeName()).isEqualTo("home");

        // ResourceManager-backed runtime B resolves XML + imported .kcss stylesheet
        ResourceManager resources = new ResourceManager(
                ResourceManager.inMemoryBuilder()
                        .putText("kairo/about.xml", """
                                <Column class="screen">
                                    <style src="app.kcss"/>
                                    <Text id="aboutResText">Via ResourceManager</Text>
                                </Column>
                                """, "text/xml")
                        .putText("kairo/app.kcss", ".screen { padding: 16px; }", "text/css")
                        .build()
        );
        runtimeB.setResourceManager(resources);
        runtimeB.registerXmlView("users.xml", USERS_XML);
        runtimeB.mountRoutes("""
                <Routes>
                    <Route view="about.xml" name="about"/>
                    <Route view="users.xml" name="users"/>
                </Routes>
                """, CssStylesheet.empty(), Fixtures.STANDARD_PHONE);

        assertThat(rendererB.findByLogicalId("aboutResText").props.get("text")).isEqualTo("Via ResourceManager");
        // Verify runtimeA and runtimeB histories remain completely independent
        assertThat(runtimeA.navigation().currentEntry().routeName()).isEqualTo("home");
        assertThat(runtimeB.navigation().currentEntry().routeName()).isEqualTo("about");

        // Unresolvable target / view throws a clear error
        assertThatThrownBy(() -> runtimeB.navigation().toView("missing_view.xml"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Cannot resolve XML view 'missing_view.xml'");

        runtimeA.destroy();
        runtimeB.destroy();
    }
}
