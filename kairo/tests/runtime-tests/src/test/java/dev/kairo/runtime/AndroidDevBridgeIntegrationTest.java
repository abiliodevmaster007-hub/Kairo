package dev.kairo.runtime;

import dev.kairo.annotations.UIState;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.navigation.NavigationComponents;
import dev.kairo.core.KairoId;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.events.CommonEvents;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.navigation.Router;
import dev.kairo.resources.OverlayResourceLoader;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.dev.DevBridgeProtocol;
import dev.kairo.runtime.dev.KairoDevBridgeClient;
import dev.kairo.runtime.dev.KairoDevBridgeServer;
import dev.kairo.runtime.dev.KairoDevBridgeSession;
import dev.kairo.state.UiScheduler;
import dev.kairo.testkit.FakeRenderer;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.assertj.core.api.Assertions.assertThat;

final class AndroidDevBridgeIntegrationTest {

    public static final class BridgeCounterView extends KairoScreen {
        @UIState
        int count = 0;

        public String counterText() {
            return "Count=" + count;
        }

        public void increment() {
            count++;
        }
    }

    @Test
    void streamsAuthenticatedLoopbackHotReloadAndRecoversFromErrorsAndDeletions(@TempDir Path tempDir) throws Exception {
        Path watchRoot = tempDir.resolve("src/main/res/kairo");
        Files.createDirectories(watchRoot.resolve("fragments"));
        Files.createDirectories(watchRoot.resolve("styles"));

        String baseRoutes = """
                <Routes start="home">
                  <Route name="home" path="/" view="fragments/counter.xml" shell="shell.xml" slot="content"/>
                  <Route name="about" path="/about" view="fragments/about.xml" shell="shell.xml" slot="content"/>
                </Routes>
                """;
        String baseShell = """
                <Screen id="shellRoot">
                  <Column>
                    <Text id="shellTitle" class="header" value="Android Shell"/>
                    <Slot id="mainSlot" name="content"/>
                  </Column>
                </Screen>
                """;
        String baseCounterXml = """
                <Fragment id="fragRoot" target="dev.kairo.runtime.AndroidDevBridgeIntegrationTest$BridgeCounterView">
                  <Column>
                    <Text id="counterLabel" value="{counterText}"/>
                    <Button id="incBtn" onClick="increment">+1</Button>
                  </Column>
                </Fragment>
                """;
        String baseAboutXml = """
                <Fragment id="aboutRoot">
                  <Text id="aboutLabel" value="Fallback About"/>
                </Fragment>
                """;
        String baseTokensCss = ".header { color: #FFFFFF; }";
        String baseAppCss = """
                @import "./styles/tokens.kcss";
                .badge { color: #E4E4E7; }
                """;

        Files.writeString(watchRoot.resolve("routes.xml"), baseRoutes, StandardCharsets.UTF_8);
        Files.writeString(watchRoot.resolve("shell.xml"), baseShell, StandardCharsets.UTF_8);
        Files.writeString(watchRoot.resolve("fragments/counter.xml"), baseCounterXml, StandardCharsets.UTF_8);
        Files.writeString(watchRoot.resolve("fragments/about.xml"), baseAboutXml, StandardCharsets.UTF_8);
        Files.writeString(watchRoot.resolve("styles/tokens.kcss"), baseTokensCss, StandardCharsets.UTF_8);
        Files.writeString(watchRoot.resolve("app.kcss"), baseAppCss, StandardCharsets.UTF_8);

        ResourceManager.Loader fallbackLoader = ResourceManager.inMemoryBuilder()
                .putText("kairo/routes.xml", baseRoutes, "application/xml")
                .putText("kairo/shell.xml", baseShell, "application/xml")
                .putText("kairo/fragments/counter.xml", baseCounterXml, "application/xml")
                .putText("kairo/fragments/about.xml", baseAboutXml, "application/xml")
                .putText("kairo/styles/tokens.kcss", baseTokensCss, "text/kairo-style")
                .putText("kairo/app.kcss", baseAppCss, "text/kairo-style")
                .build();
        OverlayResourceLoader overlayLoader = new OverlayResourceLoader(fallbackLoader);
        ResourceManager resources = new ResourceManager(overlayLoader);

        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        Router.registerAll(registry);
        NavigationComponents.registerAll(registry);

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setResourceManager(resources);
        runtime.setBaseStylesheetPath("kairo/app.kcss");

        ExecutorService uiExecutor = Executors.newSingleThreadExecutor(r -> new Thread(r, "test-android-ui-thread"));
        AtomicReference<Thread> uiThreadRef = new AtomicReference<>();
        CountDownLatch uiInit = new CountDownLatch(1);
        uiExecutor.execute(() -> {
            uiThreadRef.set(Thread.currentThread());
            uiInit.countDown();
        });
        assertThat(uiInit.await(3, TimeUnit.SECONDS)).isTrue();

        UiScheduler uiScheduler = new UiScheduler() {
            @Override
            public boolean isUiThread() {
                return Thread.currentThread() == uiThreadRef.get();
            }

            @Override
            public void execute(Runnable task) {
                uiExecutor.execute(task);
            }

            @Override
            public void executeDelayed(Runnable task, long delayMillis) {
                uiExecutor.execute(task);
            }
        };

        AtomicBoolean allRuntimeUpdatesOnUiThread = new AtomicBoolean(true);
        runtime.addHotReloadListener(outcome -> {
            if (!uiScheduler.isUiThread()) {
                allRuntimeUpdatesOnUiThread.set(false);
            }
        });

        // Initial mount on simulated Android UI thread
        CountDownLatch mounted = new CountDownLatch(1);
        uiScheduler.execute(() -> {
            CssStylesheet parsedBase = new KairoCssParser().parse(baseAppCss);
            runtime.mountRoutes(baseRoutes, parsedBase, LayoutConstraints.fixed(390, 844));
            KairoId incBtn = renderer.findByLogicalId("incBtn").id();
            renderer.dispatch(new CommonEvents.ClickEvent(incBtn));
            mounted.countDown();
        });
        assertThat(mounted.await(3, TimeUnit.SECONDS)).isTrue();
        assertThat(renderer.findByLogicalId("counterLabel").props.get("value")).isEqualTo("Count=1");
        assertThat(renderer.findByLogicalId("shellTitle").style.get("color")).isEqualTo("#FFFFFF");

        String token = DevBridgeProtocol.generateSessionToken();
        List<DevBridgeProtocol.ReloadResultMessage> serverAckResults = new CopyOnWriteArrayList<>();
        List<DevBridgeProtocol.ReloadResultMessage> overlayFailures = new CopyOnWriteArrayList<>();
        List<String> overlayRecoveries = new CopyOnWriteArrayList<>();

        KairoDevBridgeServer server = new KairoDevBridgeServer(tempDir, 0, token);
        server.addReloadResultListener(serverAckResults::add);

        KairoDevBridgeSession session = new KairoDevBridgeSession(runtime, overlayLoader, resources, uiScheduler);
        session.addDiagnosticObserver(new KairoDevBridgeSession.DiagnosticObserver() {
            @Override
            public void onReloadApplied(String targetPath) {
                overlayRecoveries.add(targetPath);
            }

            @Override
            public void onReloadFailed(DevBridgeProtocol.ReloadResultMessage failure) {
                overlayFailures.add(failure);
            }
        });

        server.start();
        int port = server.port();
        KairoDevBridgeClient client = new KairoDevBridgeClient("127.0.0.1", port, token, "dev.kairo.test", session);
        try {
            // 1. Unauthenticated connection must receive HTTP 401 and never register
            assertThat(sendRawUpgradeStatus(port, "wrong-token")).isEqualTo(401);
            assertThat(server.connectedClientCount()).isZero();

            // 2. Authorized client connects and receives baseline
            client.start();
            assertThat(awaitCondition(() -> client.isConnected() && server.connectedClientCount() == 1, 5_000)).isTrue();

            // 3. Edit imported .kcss token file on disk -> pushes resourceChanged -> updates rendered CSS style
            Files.writeString(watchRoot.resolve("styles/tokens.kcss"), ".header { color: #38BDF8; }", StandardCharsets.UTF_8);
            server.watcher().scanOnce();
            assertThat(awaitCondition(
                    () -> "#38BDF8".equals(renderer.findByLogicalId("shellTitle").style.get("color")),
                    5_000
            )).isTrue();

            // 4. Edit XML fragment on disk -> keeps live @UIState Count=1 and adds new widget
            String editedCounterXml = """
                    <Fragment id="fragRoot" target="dev.kairo.runtime.AndroidDevBridgeIntegrationTest$BridgeCounterView">
                      <Column>
                        <Text id="hotBanner" value="Updated Live"/>
                        <Text id="counterLabel" value="{counterText}"/>
                        <Button id="incBtn" onClick="increment">+1</Button>
                      </Column>
                    </Fragment>
                    """;
            Files.writeString(watchRoot.resolve("fragments/counter.xml"), editedCounterXml, StandardCharsets.UTF_8);
            server.watcher().scanOnce();
            assertThat(awaitCondition(() -> renderer.findByLogicalId("hotBanner") != null, 5_000)).isTrue();
            assertThat(renderer.findByLogicalId("counterLabel").props.get("value")).isEqualTo("Count=1");

            // 5. Invalid XML + invalid web-CSS -> rejected, UI stays intact, host and DiagnosticObserver receive failure
            Files.writeString(watchRoot.resolve("fragments/counter.xml"), "<Fragment id=\"fragRoot\"><Broken", StandardCharsets.UTF_8);
            server.watcher().scanOnce();
            assertThat(awaitCondition(() -> !overlayFailures.isEmpty()
                    && serverAckResults.stream().anyMatch(r -> !r.applied()), 5_000)).isTrue();
            assertThat(renderer.findByLogicalId("hotBanner")).isNotNull();
            assertThat(renderer.findByLogicalId("counterLabel").props.get("value")).isEqualTo("Count=1");

            // Invalid web CSS (`float: left`) must also fail cleanly without wiping valid styles
            int priorFailures = overlayFailures.size();
            Files.writeString(watchRoot.resolve("styles/tokens.kcss"), ".header { float: left; }", StandardCharsets.UTF_8);
            server.watcher().scanOnce();
            assertThat(awaitCondition(() -> overlayFailures.size() > priorFailures, 5_000)).isTrue();
            assertThat(renderer.findByLogicalId("shellTitle").style.get("color")).isEqualTo("#38BDF8");

            // 6. Fixing broken files clears error overlay
            int recoveriesBefore = overlayRecoveries.size();
            Files.writeString(watchRoot.resolve("fragments/counter.xml"), editedCounterXml, StandardCharsets.UTF_8);
            Files.writeString(watchRoot.resolve("styles/tokens.kcss"), ".header { color: #22C55E; }", StandardCharsets.UTF_8);
            server.watcher().scanOnce();
            assertThat(awaitCondition(
                    () -> overlayRecoveries.size() > recoveriesBefore
                            && "#22C55E".equals(renderer.findByLogicalId("shellTitle").style.get("color")),
                    5_000
            )).isTrue();

            // 7. Deleting overridden XML restores fallback APK asset
            Files.deleteIfExists(watchRoot.resolve("fragments/counter.xml"));
            server.watcher().scanOnce();
            assertThat(awaitCondition(() -> renderer.findByLogicalId("hotBanner") == null, 5_000)).isTrue();
            assertThat(overlayLoader.hasOverride("fragments/counter.xml")).isFalse();
            assertThat(resources.resolveText("kairo/fragments/counter.xml").orElse("")).contains("incBtn");

            // 8. Reconnect receives baseline overrides freshly
            client.stop();
            assertThat(awaitCondition(() -> !client.isConnected(), 3_000)).isTrue();

            String modifiedAboutXml = "<Fragment id=\"aboutRoot\"><Text id=\"aboutLabel\" value=\"Override About\"/></Fragment>";
            Files.writeString(watchRoot.resolve("fragments/about.xml"), modifiedAboutXml, StandardCharsets.UTF_8);
            server.watcher().scanOnce();

            KairoDevBridgeClient reconnected = new KairoDevBridgeClient("127.0.0.1", port, token, "dev.kairo.test", session);
            try {
                reconnected.start();
                assertThat(awaitCondition(
                        () -> reconnected.isConnected()
                                && overlayLoader.hasOverride("fragments/about.xml")
                                && resources.resolveText("kairo/fragments/about.xml").map(s -> s.contains("Override About")).orElse(false),
                        5_000
                )).isTrue();
            } finally {
                reconnected.close();
            }

            assertThat(allRuntimeUpdatesOnUiThread.get()).isTrue();
        } finally {
            client.close();
            session.dispose();
            server.close();
            CountDownLatch destroyed = new CountDownLatch(1);
            uiScheduler.execute(() -> {
                runtime.destroy();
                destroyed.countDown();
            });
            destroyed.await(3, TimeUnit.SECONDS);
            uiExecutor.shutdownNow();
        }
    }

    private static int sendRawUpgradeStatus(int port, String token) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("127.0.0.1", port), 2_000);
            OutputStream out = socket.getOutputStream();
            InputStream in = socket.getInputStream();
            String wsKey = DevBridgeProtocol.generateWebSocketClientKey(new SecureRandom());
            String req = "GET " + DevBridgeProtocol.WS_PATH + " HTTP/1.1\r\n"
                    + "Host: 127.0.0.1:" + port + "\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Key: " + wsKey + "\r\n"
                    + "Sec-WebSocket-Version: 13\r\n"
                    + "X-Kairo-Dev-Token: " + token + "\r\n\r\n";
            out.write(req.getBytes(StandardCharsets.US_ASCII));
            out.flush();
            DevBridgeProtocol.HttpResponseHead resp = DevBridgeProtocol.readHttpResponseHead(in);
            return resp != null ? resp.statusCode() : -1;
        }
    }

    private static boolean awaitCondition(BooleanSupplier condition, long timeoutMillis) throws InterruptedException {
        long deadline = System.currentTimeMillis() + timeoutMillis;
        while (System.currentTimeMillis() < deadline) {
            if (condition.getAsBoolean()) {
                return true;
            }
            Thread.sleep(20L);
        }
        return condition.getAsBoolean();
    }
}
