package dev.kairo.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Scaffolds standalone Kairo v1 projects from curated starter templates
 * ({@code basic}, {@code dashboard}, {@code tabs}) with cross-platform Android,
 * Web, and Desktop readiness plus offline JUnit 5 test coverage.
 */
public final class ProjectScaffolder {
    public enum StarterTemplate {
        BASIC("basic", "Minimal reactive counter + input starter (Android, Web & testkit)"),
        DASHBOARD("dashboard", "Multi-screen telemetry & KPI dashboard with Line/Bar/Pie Charts + WebMain"),
        TABS("tabs", "Multi-screen navigation & task manager starter with forms, toggles + WebMain");

        private final String id;
        private final String description;

        StarterTemplate(String id, String description) {
            this.id = id;
            this.description = description;
        }

        public String id() {
            return id;
        }

        public String description() {
            return description;
        }

        public static StarterTemplate fromCli(String raw) {
            if (raw == null || raw.isBlank()) {
                return BASIC;
            }
            String norm = raw.trim().toLowerCase(Locale.ROOT);
            for (StarterTemplate t : values()) {
                if (t.id.equals(norm)) {
                    return t;
                }
            }
            throw new IllegalArgumentException(
                    "Unknown starter template '" + raw + "'. Available starters: basic, dashboard, tabs"
            );
        }
    }

    private static final Pattern VALID_PROJECT_NAME = Pattern.compile("^[a-zA-Z][a-zA-Z0-9_-]{0,63}$");
    private static final Pattern VALID_PACKAGE = Pattern.compile("^[a-z][a-z0-9_]*(\\.[a-z][a-z0-9_]*)+$");

    public record ScaffoldResult(Path projectRoot, List<Path> createdFiles, StarterTemplate template) {
        public ScaffoldResult(Path projectRoot, List<Path> createdFiles) {
            this(projectRoot, createdFiles, StarterTemplate.BASIC);
        }
    }

    public ScaffoldResult create(String rawName, Path parentDirectory, String basePackage) throws IOException {
        return create(rawName, parentDirectory, basePackage, StarterTemplate.BASIC);
    }

    public ScaffoldResult create(
            String rawName,
            Path parentDirectory,
            String basePackage,
            StarterTemplate template) throws IOException {
        StarterTemplate chosen = template != null ? template : StarterTemplate.BASIC;
        if (rawName == null || !VALID_PROJECT_NAME.matcher(rawName.trim()).matches()) {
            throw new IllegalArgumentException(
                    "Invalid project name '" + rawName + "'. Use letters, digits, '-' or '_' starting with a letter."
            );
        }
        String projectName = rawName.trim();
        String pkg = (basePackage == null || basePackage.isBlank())
                ? "com.example." + projectName.toLowerCase(Locale.ROOT).replace('-', '_')
                : basePackage.trim();
        if (!VALID_PACKAGE.matcher(pkg).matches()) {
            throw new IllegalArgumentException("Invalid Java package name: " + pkg);
        }

        Path parentNorm = parentDirectory.toAbsolutePath().normalize();
        Path root = parentNorm.resolve(projectName).normalize();
        if (!root.startsWith(parentNorm)) {
            throw new SecurityException("Path traversal rejected when scaffolding project");
        }
        if (Files.exists(root)) {
            throw new IOException("Target project directory already exists: " + root);
        }

        List<Path> created = new ArrayList<>();
        String packagePath = pkg.replace('.', '/');

        return switch (chosen) {
            case BASIC -> scaffoldBasic(root, projectName, pkg, packagePath, created);
            case DASHBOARD -> scaffoldDashboard(root, projectName, pkg, packagePath, created);
            case TABS -> scaffoldTabs(root, projectName, pkg, packagePath, created);
        };
    }

    private ScaffoldResult scaffoldBasic(
            Path root,
            String projectName,
            String pkg,
            String packagePath,
            List<Path> created) throws IOException {
        created.add(write(root.resolve("settings.gradle.kts"),
                "rootProject.name = \"" + projectName + "\"\n"));

        created.add(write(root.resolve("gradle.properties"), """
                org.gradle.jvmargs=-Xmx1536m
                android.useAndroidX=true
                """));

        created.add(write(root.resolve("build.gradle.kts"), """
                plugins {
                    id("java-library")
                }

                java {
                    toolchain {
                        languageVersion.set(JavaLanguageVersion.of(17))
                    }
                }

                repositories {
                    mavenCentral()
                    google()
                }

                dependencies {
                    implementation("dev.kairo:kairo-core:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-runtime:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-components-basic:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-components-input:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-renderer-android:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-platform-android:0.1.0-SNAPSHOT")
                    testImplementation("dev.kairo:kairo-testkit:0.1.0-SNAPSHOT")
                    testImplementation("org.junit.jupiter:junit-jupiter:5.11.0")
                }

                tasks.withType<Test>().configureEach {
                    useJUnitPlatform()
                }
                """));

        created.add(write(root.resolve("src/main/res/kairo/app.kcss"), """
                Theme {
                  color.primary: #4F46E5;
                  color.surface: #09090B;
                  color.text: #F4F4F5;
                  spacing.md: 16px;
                  radius.md: 8px;
                }

                Theme light {
                  color.surface: #FAFAFA;
                  color.text: #18181B;
                }

                Screen.app-screen {
                  background: token(color.surface);
                  color: token(color.text);
                  padding: token(spacing.md);
                }

                .title {
                  font-size: 22px;
                  font-weight: bold;
                }

                Button.primary {
                  background: token(color.primary);
                  color: #FFFFFF;
                  radius: token(radius.md);
                }
                """));

        created.add(write(root.resolve("src/main/res/kairo/screens/main.xml"), """
                <Screen id="main" class="app-screen">
                  <Column gap="16" padding="24">
                    <Text id="headline" class="title" value="{{ greeting }}"/>
                    <Input id="nameInput" bind:value="name" placeholder="Seu nome"/>
                    <Button id="actionBtn" class="primary" onClick="increment">Incrementar</Button>
                  </Column>
                </Screen>
                """));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/MainScreenModel.java"), """
                package %s;

                import dev.kairo.runtime.KairoRuntime;
                import dev.kairo.state.Derived;
                import dev.kairo.state.State;

                import java.util.Map;
                import java.util.function.Supplier;

                public final class MainScreenModel implements KairoRuntime.ScreenModel {
                    public final State<String> name = State.of("Kairo");
                    public final State<Integer> count = State.of(0);
                    public final Derived<String> greeting = Derived.derive(
                            () -> "Olá, " + name.get() + " (" + count.get() + ")"
                    );

                    public void increment() {
                        count.set(count.get() + 1);
                    }

                    @Override
                    public Map<String, Supplier<Object>> exposedBindings() {
                        return Map.of(
                                "name", () -> name,
                                "count", () -> count,
                                "greeting", () -> greeting
                        );
                    }

                    @Override
                    public Map<String, State<String>> twoWayStringStates() {
                        return Map.of("name", name);
                    }

                    @Override
                    public Map<String, Runnable> actions() {
                        return Map.of("increment", this::increment);
                    }
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/MainActivity.java"), """
                package %s;

                import android.app.Activity;
                import android.os.Bundle;
                import android.util.DisplayMetrics;
                import dev.kairo.components.api.ComponentRegistry;
                import dev.kairo.components.basic.BasicComponents;
                import dev.kairo.components.input.InputComponents;
                import dev.kairo.css.KairoCssParser;
                import dev.kairo.layout.LayoutConstraints;
                import dev.kairo.platform.android.AndroidPlatformHost;
                import dev.kairo.xml.KairoXmlParser;

                public final class MainActivity extends Activity {
                    private AndroidPlatformHost.MountedHost host;

                    @Override
                    protected void onCreate(Bundle savedInstanceState) {
                        super.onCreate(savedInstanceState);
                        ComponentRegistry registry = new ComponentRegistry();
                        BasicComponents.registerAll(registry);
                        InputComponents.registerAll(registry);

                        AndroidPlatformHost platform = new AndroidPlatformHost();
                        host = platform.bootstrap(this, registry);

                        String xml = host.resourceManager().resolveText("screens/main.xml").orElseThrow();
                        String css = host.resourceManager().resolveText("app.kcss").orElseThrow();

                        DisplayMetrics metrics = getResources().getDisplayMetrics();
                        host.runtime().mount(
                                new KairoXmlParser().parse("main.xml", xml).root(),
                                new KairoCssParser().parse(css),
                                new MainScreenModel(),
                                LayoutConstraints.fixed(metrics.widthPixels, metrics.heightPixels)
                        );
                        setContentView(host.renderer().rootContainerView());
                    }

                    @Override
                    protected void onDestroy() {
                        if (host != null) {
                            host.destroy();
                        }
                        super.onDestroy();
                    }
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("src/test/java/" + packagePath + "/MainScreenTest.java"), """
                package %s;

                import dev.kairo.components.api.ComponentRegistry;
                import dev.kairo.components.basic.BasicComponents;
                import dev.kairo.components.input.InputComponents;
                import dev.kairo.css.KairoCssParser;
                import dev.kairo.events.CommonEvents;
                import dev.kairo.layout.LayoutConstraints;
                import dev.kairo.runtime.KairoRuntime;
                import dev.kairo.testkit.FakeRenderer;
                import dev.kairo.xml.KairoXmlParser;
                import org.junit.jupiter.api.Test;

                import java.nio.file.Files;
                import java.nio.file.Path;

                import static org.assertj.core.api.Assertions.assertThat;

                final class MainScreenTest {
                    @Test
                    void rendersAndUpdatesCountWithoutEmulator() throws Exception {
                        ComponentRegistry registry = new ComponentRegistry();
                        BasicComponents.registerAll(registry);
                        InputComponents.registerAll(registry);

                        FakeRenderer renderer = new FakeRenderer();
                        KairoRuntime runtime = new KairoRuntime(registry, renderer);
                        MainScreenModel model = new MainScreenModel();

                        String xml = Files.readString(Path.of("src/main/res/kairo/screens/main.xml"));
                        String css = Files.readString(Path.of("src/main/res/kairo/app.kcss"));

                        runtime.mount(
                                new KairoXmlParser().parse("main.xml", xml).root(),
                                new KairoCssParser().parse(css),
                                model,
                                LayoutConstraints.fixed(390, 844)
                        );
                        assertThat(renderer.findByLogicalId("headline").props.get("value")).isEqualTo("Olá, Kairo (0)");

                        renderer.dispatch(new CommonEvents.ClickEvent(renderer.findByLogicalId("actionBtn").id()));
                        assertThat(renderer.findByLogicalId("headline").props.get("value")).isEqualTo("Olá, Kairo (1)");
                        runtime.destroy();
                    }
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("README.md"), """
                # %s (Kairo v1 - Starter: basic)

                Quick start:
                - `kairo doctor --dir .`
                - `kairo inspect .`
                - `kairo test --dir .`
                - `kairo build --dir .`
                """.formatted(projectName)));

        return new ScaffoldResult(root, created, StarterTemplate.BASIC);
    }

    private ScaffoldResult scaffoldDashboard(
            Path root,
            String projectName,
            String pkg,
            String packagePath,
            List<Path> created) throws IOException {
        created.add(write(root.resolve("settings.gradle.kts"),
                "rootProject.name = \"" + projectName + "\"\n"));

        created.add(write(root.resolve("gradle.properties"), """
                org.gradle.jvmargs=-Xmx1536m
                android.useAndroidX=true
                """));

        created.add(write(root.resolve("build.gradle.kts"), """
                plugins {
                    id("java-library")
                }

                java {
                    toolchain {
                        languageVersion.set(JavaLanguageVersion.of(17))
                    }
                }

                repositories {
                    mavenCentral()
                    google()
                }

                dependencies {
                    implementation("dev.kairo:kairo-core:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-runtime:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-navigation:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-components-basic:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-components-input:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-components-navigation:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-extension-runtime:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-extensions:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-platform-android:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-platform-web:0.1.0-SNAPSHOT")
                    testImplementation("dev.kairo:kairo-testkit:0.1.0-SNAPSHOT")
                    testImplementation("org.junit.jupiter:junit-jupiter:5.11.0")
                    testImplementation("org.assertj:assertj-core:3.26.3")
                }

                tasks.withType<Test>().configureEach {
                    useJUnitPlatform()
                }
                """));

        created.add(write(root.resolve("src/main/res/kairo/routes.xml"), """
                <Routes initial="dashboard">
                  <Route name="dashboard" path="/" view="screens/dashboard.xml"/>
                  <Route name="analytics" path="/analytics" view="screens/analytics.xml"/>
                  <Route name="settings" path="/settings" view="screens/settings.xml"/>
                </Routes>
                """));

        created.add(write(root.resolve("src/main/res/kairo/app.kcss"), """
                Theme {
                  color.primary: #2563EB;
                  color.surface: #09090B;
                  color.cardBg: #18181B;
                  color.secondaryBg: #27272A;
                  color.border: #27272A;
                  color.text: #F4F4F5;
                  color.muted: #A1A1AA;
                  color.success: #34D399;
                }

                Theme dark {
                  color.surface: #09090B;
                  color.cardBg: #18181B;
                  color.secondaryBg: #27272A;
                  color.border: #27272A;
                  color.text: #F4F4F5;
                  color.muted: #A1A1AA;
                }

                Theme light {
                  color.surface: #F8FAFC;
                  color.cardBg: #FFFFFF;
                  color.secondaryBg: #E2E8F0;
                  color.border: #CBD5E1;
                  color.text: #0F172A;
                  color.muted: #475569;
                }

                Screen {
                  background: token(color.surface);
                  color: token(color.text);
                }

                Scroll {
                  width: 100%;
                  height: 100%;
                }

                Column.screen-body {
                  padding: 16px;
                }

                Card.kpi-card {
                  width: 100%;
                  max-width: 320px;
                  background: token(color.cardBg);
                  border-width: 1px;
                  border-color: token(color.border);
                  border-radius: 12px;
                  padding: 16px;
                }

                Card.chart-card {
                  width: 100%;
                  max-width: 440px;
                  background: token(color.cardBg);
                  border-width: 1px;
                  border-color: token(color.border);
                  border-radius: 12px;
                  padding: 16px;
                }

                Text.heading {
                  font-size: 20px;
                  font-weight: bold;
                  color: token(color.text);
                }

                Text.subheading {
                  font-size: 13px;
                  color: token(color.muted);
                }

                Text.kpi-value {
                  font-size: 24px;
                  font-weight: bold;
                  color: token(color.text);
                }

                Button.primary {
                  background: token(color.primary);
                  color: #FFFFFF;
                  border-radius: 8px;
                  padding: 10px 14px;
                }

                Button.secondary {
                  background: token(color.secondaryBg);
                  color: token(color.text);
                  border-radius: 8px;
                  padding: 10px 14px;
                }
                """));

        created.add(write(root.resolve("src/main/res/kairo/screens/dashboard.xml"), """
                <Screen id="dashboard" target="%s.DashboardScreenModel">
                  <Scroll>
                    <Column class="screen-body" gap="16">
                      <Column gap="8">
                        <Text id="dashHeading" class="heading" value="{titleText}"/>
                        <Text class="subheading" value="Live cross-platform starter for Android, Web &amp; Desktop"/>
                        <Row gap="8" wrap="wrap">
                          <Button class="primary" text="Overview" onClick="navDashboard"/>
                          <Button id="navAnalyticsBtn" class="secondary" text="Analytics" onClick="navAnalytics"/>
                          <Button id="navSettingsBtn" class="secondary" text="Settings" onClick="navSettings"/>
                        </Row>
                      </Column>

                      <Row gap="12" wrap="wrap">
                        <Card class="kpi-card">
                          <Column gap="6">
                            <Text class="subheading" value="Active Sessions"/>
                            <Text id="kpiUsers" class="kpi-value" value="{activeUsers}"/>
                            <Button id="refreshBtn" class="primary" text="Refresh" onClick="refreshMetrics"/>
                          </Column>
                        </Card>
                        <Card class="chart-card">
                          <Column gap="8">
                            <Text class="subheading" value="Throughput"/>
                            <Chart id="overviewChart" type="line" title="Requests / Sec" data="{throughputSeries}" color="#2563EB" height="175" showLegend="true"/>
                          </Column>
                        </Card>
                      </Row>
                    </Column>
                  </Scroll>
                </Screen>
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/res/kairo/screens/analytics.xml"), """
                <Screen id="analytics" target="%s.AnalyticsScreenModel">
                  <Scroll>
                    <Column class="screen-body" gap="16">
                      <Row gap="8" wrap="wrap">
                        <Button id="navDashboardBtn" class="secondary" text="Overview" onClick="navDashboard"/>
                        <Button class="primary" text="Analytics" onClick="navAnalytics"/>
                        <Button class="secondary" text="Settings" onClick="navSettings"/>
                      </Row>
                      <Row gap="12" wrap="wrap">
                        <Card class="chart-card">
                          <Chart id="lineChart" type="line" title="Revenue Trend" data="{lineData}" color="#2563EB" height="180" showLegend="true"/>
                        </Card>
                        <Card class="chart-card">
                          <Chart id="barChart" type="bar" title="Regional Load" data="{barData}" color="#10B981" height="180" showLegend="true"/>
                        </Card>
                        <Card class="chart-card">
                          <Chart id="pieChart" type="pie" title="Traffic Mix" data="{pieData}" color="#8B5CF6" height="180" showLegend="true"/>
                        </Card>
                      </Row>
                      <Button id="randomizeBtn" class="primary" text="Cycle Dataset" onClick="cycleData"/>
                    </Column>
                  </Scroll>
                </Screen>
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/res/kairo/screens/settings.xml"), """
                <Screen id="settings" target="%s.SettingsScreenModel">
                  <Scroll>
                    <Column class="screen-body" gap="16">
                      <Text class="heading" value="Workspace Settings"/>
                      <Row gap="8" wrap="wrap">
                        <Button class="secondary" text="Overview" onClick="navDashboard"/>
                        <Button class="secondary" text="Analytics" onClick="navAnalytics"/>
                        <Button class="primary" text="Settings" onClick="navSettings"/>
                      </Row>
                      <Card class="kpi-card">
                        <Column gap="8">
                          <Text value="{modeLabel}"/>
                          <Button id="toggleModeBtn" class="primary" text="Toggle Mode" onClick="toggleMode"/>
                        </Column>
                      </Card>
                    </Column>
                  </Scroll>
                </Screen>
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/DashboardScreenModel.java"), """
                package %s;

                import dev.kairo.runtime.KairoScreen;
                import dev.kairo.state.State;

                public final class DashboardScreenModel extends KairoScreen {
                    public final State<String> titleText = new State<>("%s Dashboard");
                    public final State<String> activeUsers = new State<>("1,240");
                    public final State<String> throughputSeries = new State<>("32,48,44,68,85");

                    public void navDashboard() { navigate().to("dashboard"); }
                    public void navAnalytics() { navigate().to("analytics"); }
                    public void navSettings() { navigate().to("settings"); }

                    public void refreshMetrics() {
                        activeUsers.set("1,318");
                        throughputSeries.set("40,56,62,79,94");
                    }
                }
                """.formatted(pkg, projectName)));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/AnalyticsScreenModel.java"), """
                package %s;

                import dev.kairo.runtime.KairoScreen;
                import dev.kairo.state.State;

                public final class AnalyticsScreenModel extends KairoScreen {
                    public final State<String> lineData = new State<>("25,42,38,65,88");
                    public final State<String> barData = new State<>("64,48,82,53,76");
                    public final State<String> pieData = new State<>("44,28,16,12");
                    private int step;

                    public void navDashboard() { navigate().to("dashboard"); }
                    public void navAnalytics() { navigate().to("analytics"); }
                    public void navSettings() { navigate().to("settings"); }

                    public void cycleData() {
                        step = step == 0 ? 1 : 0;
                        if (step == 1) {
                            lineData.set("34,58,52,79,96");
                            barData.set("72,61,90,48,84");
                            pieData.set("38,31,19,12");
                        } else {
                            lineData.set("25,42,38,65,88");
                            barData.set("64,48,82,53,76");
                            pieData.set("44,28,16,12");
                        }
                    }
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/SettingsScreenModel.java"), """
                package %s;

                import dev.kairo.navigation.NavigationArgs;
                import dev.kairo.runtime.KairoScreen;
                import dev.kairo.state.State;

                public final class SettingsScreenModel extends KairoScreen {
                    public final State<String> modeLabel = new State<>("Theme: dark");

                    @Override
                    protected void onInitialize() {
                        syncLabel();
                    }

                    @Override
                    protected void onEnter(NavigationArgs args) {
                        syncLabel();
                    }

                    public void navDashboard() { navigate().to("dashboard"); }
                    public void navAnalytics() { navigate().to("analytics"); }
                    public void navSettings() { navigate().to("settings"); }

                    public void toggleMode() {
                        super.toggleTheme();
                        syncLabel();
                    }

                    private void syncLabel() {
                        modeLabel.set("Theme: " + activeTheme());
                    }
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/MainActivity.java"), """
                package %s;

                import dev.kairo.platform.android.KairoMainActivity;

                public final class MainActivity extends KairoMainActivity {
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/WebMain.java"), """
                package %s;

                import dev.kairo.platform.web.KairoWebServer;
                import dev.kairo.resources.ResourceManager;

                import java.nio.file.Files;
                import java.nio.file.Path;
                import java.util.Optional;

                public final class WebMain {
                    public static void main(String[] args) throws Exception {
                        Path resDir = Path.of("src/main/res/kairo").toAbsolutePath().normalize();
                        ResourceManager rm = new ResourceManager(path -> {
                            try {
                                String rel = path.startsWith("kairo/") ? path.substring("kairo/".length()) : path;
                                Path target = resDir.resolve(rel).normalize();
                                if (target.startsWith(resDir) && Files.isRegularFile(target)) {
                                    return Optional.of(new ResourceManager.LocalResource(path, Files.readAllBytes(target), null));
                                }
                            } catch (Exception ignored) {
                            }
                            return Optional.empty();
                        });
                        KairoWebServer server = new KairoWebServer(3030, rm);
                        server.enableHotReload(resDir);
                        server.start();
                        Thread.currentThread().join();
                    }
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("src/test/java/" + packagePath + "/DashboardStarterTest.java"), """
                package %s;

                import dev.kairo.components.api.ComponentRegistry;
                import dev.kairo.components.basic.BasicComponents;
                import dev.kairo.components.input.InputComponents;
                import dev.kairo.components.navigation.NavigationComponents;
                import dev.kairo.core.CapabilityRegistry;
                import dev.kairo.css.CssStylesheet;
                import dev.kairo.css.KairoCssParser;
                import dev.kairo.events.CommonEvents;
                import dev.kairo.extension.runtime.ExtensionManager;
                import dev.kairo.navigation.Router;
                import dev.kairo.runtime.KairoRuntime;
                import dev.kairo.testkit.FakeRenderer;
                import dev.kairo.testkit.Fixtures;
                import dev.kairo.xml.KairoXmlParser;
                import org.junit.jupiter.api.Test;

                import java.nio.file.Files;
                import java.nio.file.Path;

                import static org.assertj.core.api.Assertions.assertThat;

                final class DashboardStarterTest {
                    @Test
                    void rendersDashboardChartsAndNavigatesBetweenRoutes() throws Exception {
                        ComponentRegistry registry = new ComponentRegistry();
                        BasicComponents.registerAll(registry);
                        InputComponents.registerAll(registry);
                        Router.registerAll(registry);
                        NavigationComponents.registerAll(registry);

                        ExtensionManager manager = new ExtensionManager(registry, new CapabilityRegistry());
                        manager.discoverClasspath();
                        manager.validateAll();
                        manager.loadAll();
                        manager.initializeAll();
                        manager.activateAll();
                        assertThat(registry.contains("Chart")).isTrue();

                        Path kairoDir = Path.of("src/main/res/kairo");
                        String routesXml = Files.readString(kairoDir.resolve("routes.xml"));
                        String dashboardXml = Files.readString(kairoDir.resolve("screens/dashboard.xml"));
                        String analyticsXml = Files.readString(kairoDir.resolve("screens/analytics.xml"));
                        String settingsXml = Files.readString(kairoDir.resolve("screens/settings.xml"));
                        CssStylesheet sheet = new KairoCssParser().parse(Files.readString(kairoDir.resolve("app.kcss")));

                        FakeRenderer renderer = new FakeRenderer();
                        KairoRuntime runtime = new KairoRuntime(registry, renderer);
                        AutoCloseable attachment = manager.attachRuntime(runtime);
                        try {
                            runtime.registerXmlView("screens/dashboard.xml", dashboardXml);
                            runtime.registerXmlView("screens/analytics.xml", analyticsXml);
                            runtime.registerXmlView("screens/settings.xml", settingsXml);
                            runtime.mountRoutes(new KairoXmlParser().parseDocument("routes.xml", routesXml), sheet, Fixtures.STANDARD_PHONE);

                            assertThat(renderer.findByLogicalId("overviewChart")).isNotNull();
                            renderer.dispatch(new CommonEvents.ClickEvent(renderer.findByLogicalId("refreshBtn").id()));
                            assertThat(renderer.findByLogicalId("kpiUsers").props.get("value")).isEqualTo("1,318");

                            renderer.dispatch(new CommonEvents.ClickEvent(renderer.findByLogicalId("navAnalyticsBtn").id()));
                            assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("analytics");
                            assertThat(renderer.findByLogicalId("pieChart")).isNotNull();
                            runtime.destroy();
                        } finally {
                            attachment.close();
                        }
                    }
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("README.md"), """
                # %s (Kairo v1 - Starter: dashboard)

                Multi-screen starter featuring Routes, KPI Cards, Line/Bar/Pie Charts, Android host (`MainActivity`), and Live Web Server (`WebMain`).

                Quick start:
                - `kairo inspect .`
                - `kairo web --dir . --port 3030`
                - `kairo windows-dev --dir .`
                - `kairo test --dir .`
                """.formatted(projectName)));

        return new ScaffoldResult(root, created, StarterTemplate.DASHBOARD);
    }

    private ScaffoldResult scaffoldTabs(
            Path root,
            String projectName,
            String pkg,
            String packagePath,
            List<Path> created) throws IOException {
        created.add(write(root.resolve("settings.gradle.kts"),
                "rootProject.name = \"" + projectName + "\"\n"));

        created.add(write(root.resolve("gradle.properties"), """
                org.gradle.jvmargs=-Xmx1536m
                android.useAndroidX=true
                """));

        created.add(write(root.resolve("build.gradle.kts"), """
                plugins {
                    id("java-library")
                }

                java {
                    toolchain {
                        languageVersion.set(JavaLanguageVersion.of(17))
                    }
                }

                repositories {
                    mavenCentral()
                    google()
                }

                dependencies {
                    implementation("dev.kairo:kairo-core:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-runtime:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-navigation:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-components-basic:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-components-input:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-components-navigation:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-platform-android:0.1.0-SNAPSHOT")
                    implementation("dev.kairo:kairo-platform-web:0.1.0-SNAPSHOT")
                    testImplementation("dev.kairo:kairo-testkit:0.1.0-SNAPSHOT")
                    testImplementation("org.junit.jupiter:junit-jupiter:5.11.0")
                    testImplementation("org.assertj:assertj-core:3.26.3")
                }

                tasks.withType<Test>().configureEach {
                    useJUnitPlatform()
                }
                """));

        created.add(write(root.resolve("src/main/res/kairo/routes.xml"), """
                <Routes initial="home">
                  <Route name="home" path="/" view="screens/home.xml"/>
                  <Route name="tasks" path="/tasks" view="screens/tasks.xml"/>
                </Routes>
                """));

        created.add(write(root.resolve("src/main/res/kairo/app.kcss"), """
                Theme {
                  color.primary: #4F46E5;
                  color.surface: #09090B;
                  color.cardBg: #18181B;
                  color.border: #27272A;
                  color.text: #F4F4F5;
                  color.muted: #A1A1AA;
                }

                Screen {
                  background: token(color.surface);
                  color: token(color.text);
                }

                Scroll {
                  width: 100%;
                  height: 100%;
                }

                Column.screen-body {
                  padding: 16px;
                }

                Card.panel {
                  width: 100%;
                  max-width: 480px;
                  background: token(color.cardBg);
                  border-width: 1px;
                  border-color: token(color.border);
                  border-radius: 12px;
                  padding: 16px;
                }

                Text.heading {
                  font-size: 20px;
                  font-weight: bold;
                  color: token(color.text);
                }

                Text.subheading {
                  font-size: 13px;
                  color: token(color.muted);
                }

                Button.primary {
                  background: token(color.primary);
                  color: #FFFFFF;
                  border-radius: 8px;
                  padding: 10px 14px;
                }

                Button.secondary {
                  background: #27272A;
                  color: token(color.text);
                  border-radius: 8px;
                  padding: 10px 14px;
                }
                """));

        created.add(write(root.resolve("src/main/res/kairo/screens/home.xml"), """
                <Screen id="home" target="%s.HomeScreenModel">
                  <Scroll>
                    <Column class="screen-body" gap="16">
                      <Text id="homeTitle" class="heading" value="{headline}"/>
                      <Row gap="8" wrap="wrap">
                        <Button class="primary" text="Home" onClick="navHome"/>
                        <Button id="navTasksBtn" class="secondary" text="Tasks" onClick="navTasks"/>
                      </Row>
                      <Card class="panel">
                        <Column gap="12">
                          <Input id="workspaceInput" bind:value="workspaceName" placeholder="Workspace name"/>
                          <Button id="saveWorkspaceBtn" class="primary" text="Update Workspace" onClick="applyWorkspace"/>
                          <Text id="workspaceStatus" class="subheading" value="{statusText}"/>
                        </Column>
                      </Card>
                    </Column>
                  </Scroll>
                </Screen>
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/res/kairo/screens/tasks.xml"), """
                <Screen id="tasks" target="%s.TasksScreenModel">
                  <Scroll>
                    <Column class="screen-body" gap="16">
                      <Text class="heading" value="Team Tasks"/>
                      <Row gap="8" wrap="wrap">
                        <Button id="navHomeBtn" class="secondary" text="Home" onClick="navHome"/>
                        <Button class="primary" text="Tasks" onClick="navTasks"/>
                      </Row>
                      <Card class="panel">
                        <Column gap="12">
                          <Input id="taskTitleInput" bind:value="draftTitle" placeholder="New task title"/>
                          <Button id="addTaskBtn" class="primary" text="Add Task" onClick="addTask"/>
                          <Text id="tasksSummary" value="{tasksSummary}"/>
                        </Column>
                      </Card>
                    </Column>
                  </Scroll>
                </Screen>
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/HomeScreenModel.java"), """
                package %s;

                import dev.kairo.runtime.KairoScreen;
                import dev.kairo.state.State;

                public final class HomeScreenModel extends KairoScreen {
                    public final State<String> headline = new State<>("%s Workspace");
                    public final State<String> workspaceName = new State<>("Core Team");
                    public final State<String> statusText = new State<>("Active workspace: Core Team");

                    public void navHome() { navigate().to("home"); }
                    public void navTasks() { navigate().to("tasks"); }

                    public void applyWorkspace() {
                        String next = workspaceName.get().trim();
                        statusText.set("Active workspace: " + (next.isEmpty() ? "Core Team" : next));
                    }
                }
                """.formatted(pkg, projectName)));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/TasksScreenModel.java"), """
                package %s;

                import dev.kairo.runtime.KairoScreen;
                import dev.kairo.state.State;

                public final class TasksScreenModel extends KairoScreen {
                    public final State<String> draftTitle = new State<>("");
                    public final State<String> tasksSummary = new State<>("1. Ship Kairo Starter (Open)");
                    private int count = 1;

                    public void navHome() { navigate().to("home"); }
                    public void navTasks() { navigate().to("tasks"); }

                    public void addTask() {
                        String title = draftTitle.get().trim();
                        if (title.isEmpty()) {
                            return;
                        }
                        count++;
                        tasksSummary.set(tasksSummary.get() + " | " + count + ". " + title);
                        draftTitle.set("");
                    }
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/MainActivity.java"), """
                package %s;

                import dev.kairo.platform.android.KairoMainActivity;

                public final class MainActivity extends KairoMainActivity {
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("src/main/java/" + packagePath + "/WebMain.java"), """
                package %s;

                import dev.kairo.platform.web.KairoWebServer;
                import dev.kairo.resources.ResourceManager;

                import java.nio.file.Files;
                import java.nio.file.Path;
                import java.util.Optional;

                public final class WebMain {
                    public static void main(String[] args) throws Exception {
                        Path resDir = Path.of("src/main/res/kairo").toAbsolutePath().normalize();
                        ResourceManager rm = new ResourceManager(path -> {
                            try {
                                String rel = path.startsWith("kairo/") ? path.substring("kairo/".length()) : path;
                                Path target = resDir.resolve(rel).normalize();
                                if (target.startsWith(resDir) && Files.isRegularFile(target)) {
                                    return Optional.of(new ResourceManager.LocalResource(path, Files.readAllBytes(target), null));
                                }
                            } catch (Exception ignored) {
                            }
                            return Optional.empty();
                        });
                        KairoWebServer server = new KairoWebServer(3030, rm);
                        server.enableHotReload(resDir);
                        server.start();
                        Thread.currentThread().join();
                    }
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("src/test/java/" + packagePath + "/TabsStarterTest.java"), """
                package %s;

                import dev.kairo.components.api.ComponentRegistry;
                import dev.kairo.components.basic.BasicComponents;
                import dev.kairo.components.input.InputComponents;
                import dev.kairo.components.navigation.NavigationComponents;
                import dev.kairo.css.CssStylesheet;
                import dev.kairo.css.KairoCssParser;
                import dev.kairo.events.CommonEvents;
                import dev.kairo.navigation.Router;
                import dev.kairo.runtime.KairoRuntime;
                import dev.kairo.testkit.FakeRenderer;
                import dev.kairo.testkit.Fixtures;
                import dev.kairo.xml.KairoXmlParser;
                import org.junit.jupiter.api.Test;

                import java.nio.file.Files;
                import java.nio.file.Path;

                import static org.assertj.core.api.Assertions.assertThat;

                final class TabsStarterTest {
                    @Test
                    void navigatesToTasksAndAppendsTaskItem() throws Exception {
                        ComponentRegistry registry = new ComponentRegistry();
                        BasicComponents.registerAll(registry);
                        InputComponents.registerAll(registry);
                        Router.registerAll(registry);
                        NavigationComponents.registerAll(registry);

                        Path kairoDir = Path.of("src/main/res/kairo");
                        String routesXml = Files.readString(kairoDir.resolve("routes.xml"));
                        String homeXml = Files.readString(kairoDir.resolve("screens/home.xml"));
                        String tasksXml = Files.readString(kairoDir.resolve("screens/tasks.xml"));
                        CssStylesheet sheet = new KairoCssParser().parse(Files.readString(kairoDir.resolve("app.kcss")));

                        FakeRenderer renderer = new FakeRenderer();
                        KairoRuntime runtime = new KairoRuntime(registry, renderer);
                        runtime.registerXmlView("screens/home.xml", homeXml);
                        runtime.registerXmlView("screens/tasks.xml", tasksXml);
                        runtime.mountRoutes(new KairoXmlParser().parseDocument("routes.xml", routesXml), sheet, Fixtures.STANDARD_PHONE);

                        renderer.dispatch(new CommonEvents.ClickEvent(renderer.findByLogicalId("navTasksBtn").id()));
                        assertThat(runtime.navigation().currentEntry().routeName()).isEqualTo("tasks");

                        renderer.dispatch(new CommonEvents.InputEvent(renderer.findByLogicalId("taskTitleInput").id(), "Review PR", 0, 9));
                        renderer.dispatch(new CommonEvents.ClickEvent(renderer.findByLogicalId("addTaskBtn").id()));
                        assertThat(renderer.findByLogicalId("tasksSummary").props.get("value")).contains("Review PR");
                        runtime.destroy();
                    }
                }
                """.formatted(pkg)));

        created.add(write(root.resolve("README.md"), """
                # %s (Kairo v1 - Starter: tabs)

                Multi-screen starter featuring Routes, Form Inputs, Android host (`MainActivity`), and Live Web Server (`WebMain`).

                Quick start:
                - `kairo inspect .`
                - `kairo web --dir . --port 3030`
                - `kairo test --dir .`
                """.formatted(projectName)));

        return new ScaffoldResult(root, created, StarterTemplate.TABS);
    }

    private static Path write(Path target, String content) throws IOException {
        Path parent = target.getParent();
        if (parent != null) {
            Files.createDirectories(parent);
        }
        return Files.writeString(target, content, StandardCharsets.UTF_8);
    }
}
