package dev.kairo.web;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.list.KairoListDiff;
import dev.kairo.core.KairoId;
import dev.kairo.css.CssStylesheet;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.platform.web.WebServerProtocol;
import dev.kairo.platform.web.WebSessionManager;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.web.WebRenderer;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.VirtualNode;
import dev.kairo.state.State;
import dev.kairo.xml.KairoXmlParser;
import dev.kairo.xml.XmlDirectoryWatcher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

final class KairoWebIntegrationTest {

    @Test
    void verifiesWebServerProtocolEncodingAndParsing() {
        KairoId id = KairoId.of("btn_login");
        RenderPatch patch = new RenderPatch.UpdateProp(id, "text", "Entrar");
        String json = WebServerProtocol.encodePatchBatch("sess_123", 1L, List.of(patch));

        assertThat(json).contains("patchBatch");
        assertThat(json).contains("sess_123");
        assertThat(json).contains("updateProp");
        assertThat(json).contains("btn_login");

        String eventJson = "{\"eventType\":\"click\",\"targetId\":\"btn_login\"}";
        UIEvent event = WebServerProtocol.parseUiEvent(eventJson);
        assertThat(event).isInstanceOf(CommonEvents.ClickEvent.class);
        assertThat(event.target()).isEqualTo(id);
    }

    @Test
    void verifiesWebSessionManagerLoadsLoginSliceRoutes() throws IOException {
        Path resDir = locateKairoDirectory()
                .resolve("examples/enterprise-dashboard/src/main/res/kairo")
                .normalize();

        var builder = ResourceManager.inMemoryBuilder();
        if (Files.isDirectory(resDir)) {
            try (var walk = Files.walk(resDir)) {
                walk.filter(Files::isRegularFile).forEach(p -> {
                    try {
                        String rel = resDir.relativize(p).toString().replace('\\', '/');
                        byte[] bytes = Files.readAllBytes(p);
                        builder.putBytes(rel, bytes, null);
                        builder.putBytes("kairo/" + rel, bytes, null);
                    } catch (IOException ignored) {}
                });
            }
        }

        ResourceManager rm = new ResourceManager(builder.build());
        WebSessionManager sessionManager = new WebSessionManager(rm);

        WebSessionManager.Session session = sessionManager.createSession("/", 1280, 800);
        assertThat(session).isNotNull();
        assertThat(session.sessionId()).isNotNull();
        assertThat(session.runtime()).isNotNull();
        assertThat(session.renderer()).isNotNull();

        assertThat(session.runtime().navigation().currentEntry()).isNotNull();
        assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("login");

        session.destroy();
    }

    @Test
    void verifiesMobileLoginToMainDashboardTasksFormProfileAndDrawerNavigation() throws IOException {
        Path resDir = locateKairoDirectory()
                .resolve("examples/login-slice/src/main/res/kairo")
                .normalize();

        var builder = ResourceManager.inMemoryBuilder();
        if (Files.isDirectory(resDir)) {
            try (var walk = Files.walk(resDir)) {
                walk.filter(Files::isRegularFile).forEach(p -> {
                    try {
                        String rel = resDir.relativize(p).toString().replace('\\', '/');
                        byte[] bytes = Files.readAllBytes(p);
                        builder.putBytes(rel, bytes, null);
                        builder.putBytes("kairo/" + rel, bytes, null);
                    } catch (IOException ignored) {}
                });
            }
        }

        ResourceManager rm = new ResourceManager(builder.build());
        WebSessionManager sessionManager = new WebSessionManager(rm);
        WebSessionManager.Session session = sessionManager.createSession("/", 360, 711);

        try {
            VirtualNode loginRoot = session.runtime().currentTree();
            assertThat(loginRoot).isNotNull();

            KairoId emailId = requireNodeId(loginRoot, "email");
            KairoId passwordId = requireNodeId(loginRoot, "password");
            KairoId submitId = requireNodeId(loginRoot, "submit");

            session.renderer().dispatchEvent(new CommonEvents.InputEvent(emailId, "abilio@kairo.dev", 0, 0));
            session.renderer().dispatchEvent(new CommonEvents.InputEvent(passwordId, "kairo123", 0, 0));
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(submitId));

            assertThat(session.runtime().navigation().currentEntry()).isNotNull();
            assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("dashboard");

            VirtualNode mainRoot = session.runtime().currentTree();
            assertThat(mainRoot).isNotNull();
            assertNodeFitsViewport(requireNode(mainRoot, "appTopBar"), 360, 711);
            assertNodeFitsViewport(requireNode(mainRoot, "btnToggleDrawer"), 360, 711);
            assertNodeFitsViewport(requireNode(mainRoot, "btnNotifications"), 360, 711);
            assertNodeFitsViewport(requireNode(mainRoot, "btnTopProfile"), 360, 711);
            assertNodeFitsViewport(requireNode(mainRoot, "appNavBar"), 360, 711);

            KairoId quickTasksId = requireNodeId(mainRoot, "quickTasksCard");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(quickTasksId));
            assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("tasks");

            KairoId toggleDrawerId = requireNodeId(session.runtime().currentTree(), "btnToggleDrawer");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(toggleDrawerId));
            VirtualNode withDrawer = session.runtime().currentTree();
            assertThat(findNode(withDrawer, "appDrawer")).isNotNull();

            KairoId drawerItemFormId = requireNodeId(withDrawer, "drawerItemForm");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(drawerItemFormId));
            assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("form");

            VirtualNode formTree = session.runtime().currentTree();
            assertThat(findNode(formTree, "appDrawer")).isNull();
            assertNodeFitsViewport(requireNode(formTree, "formTerms"), 360, 711);
            assertNodeFitsViewport(requireNode(formTree, "formNotifications"), 360, 711);

            KairoId navProfileId = requireNodeId(formTree, "navProfile");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(navProfileId));
            assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("profile");

            VirtualNode profileTree = session.runtime().currentTree();
            assertNodeFitsViewport(requireNode(profileTree, "profTelemetry"), 360, 711);
            assertNodeFitsViewport(requireNode(profileTree, "profLang"), 360, 711);
        } finally {
            session.destroy();
        }
    }

    @Test
    void verifiesWebRendererNodeRecyclingAcrossVirtualizedScrollAndScrollEventParsing() {
        String scrollJson = "{\"eventType\":\"scroll\",\"targetId\":\"bigList\",\"offsetX\":0,\"offsetY\":25000}";
        UIEvent parsed = WebServerProtocol.parseUiEvent(scrollJson);
        assertThat(parsed).isInstanceOf(CommonEvents.ScrollEvent.class);
        CommonEvents.ScrollEvent scroll = (CommonEvents.ScrollEvent) parsed;
        assertThat(scroll.offsetX()).isZero();
        assertThat(scroll.offsetY()).isEqualTo(25_000.0);

        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        KairoListDiff.registerAll(registry);

        String xml = """
                <Screen id="root">
                  <List id="bigList" items="{items}" key="id" estimatedItemHeight="50" overscan="2" style="height: 400px">
                    <Item for="{items}" key="{item.id}">
                      <Row class="row">
                        <Text value="{item.label}"/>
                      </Row>
                    </Item>
                  </List>
                </Screen>
                """;
        var doc = new KairoXmlParser().parseDocument("web_virtual.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        List<Map<String, String>> items = new ArrayList<>(10_000);
        for (int i = 0; i < 10_000; i++) {
            items.add(Map.of("id", "k-" + i, "label", "Linha " + i));
        }
        State<List<Map<String, String>>> itemsState = State.of(items);
        KairoRuntime.ScreenModel model = new KairoRuntime.ScreenModel() {
            @Override
            public Map<String, Supplier<Object>> exposedBindings() {
                return Map.of("items", () -> itemsState);
            }

            @Override
            public Map<String, State<String>> twoWayStringStates() {
                return Map.of();
            }

            @Override
            public Map<String, Runnable> actions() {
                return Map.of();
            }
        };

        WebRenderer webRenderer = new WebRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, webRenderer);
        runtime.setStrictConsistencyChecks(true);
        runtime.mount(doc, CssStylesheet.empty(), model, LayoutConstraints.fixed(390, 844));
        runtime.verifyRendererConsistency();

        KairoId listId = requireNodeId(runtime.currentTree(), "bigList");
        assertThat(webRenderer.mountedIds().size()).isLessThan(35);

        webRenderer.dispatchEvent(new CommonEvents.ScrollEvent(listId, 0.0, 12_000.0));
        webRenderer.dispatchEvent(new CommonEvents.ScrollEvent(listId, 0.0, 25_000.0));
        webRenderer.dispatchEvent(new CommonEvents.ScrollEvent(listId, 0.0, 0.0));
        runtime.verifyRendererConsistency();

        assertThat(webRenderer.recycledAllocations()).isGreaterThan(0L);
        assertThat(webRenderer.mountedIds().size()).isLessThan(35);

        runtime.destroy();
        assertThat(webRenderer.mountedIds()).isEmpty();
    }

    @Test
    void verifiesWebOfflineConnectivityProtocolAndPersistentSessionQueue(@TempDir Path tempDir) {
        assertThat(WebServerProtocol.parseConnectivityOnline("{\"type\":\"connectivity\",\"online\":false}"))
                .isEqualTo(Boolean.FALSE);
        assertThat(WebServerProtocol.parseConnectivityOnline("{\"type\":\"connectivity\",\"online\":true}"))
                .isEqualTo(Boolean.TRUE);

        ResourceManager resources = ResourceManager.inMemory(Map.of(
                "kairo/routes.xml", "<Routes start=\"home\"><Route name=\"home\" path=\"/\" view=\"home.xml\"/></Routes>",
                "kairo/home.xml", "<Screen id=\"homeRoot\"><Text id=\"label\" value=\"Web Offline\"/></Screen>"
        ));
        WebSessionManager manager = new WebSessionManager(resources, tempDir);
        WebSessionManager.Session session = manager.createSession("/", 1280, 800);
        try {
            List<String> flushed = new ArrayList<>();
            session.runtime().offlineQueue().setActionExecutor(a -> flushed.add(a.actionType()));
            session.runtime().setOnline(false);
            session.runtime().offlineQueue().enqueue("web-1", "save_form", "{}");

            String statusJson = WebServerProtocol.encodeSyncStatus(
                    session.sessionId(),
                    session.runtime().offlineQueue().snapshot()
            );
            assertThat(statusJson).contains("\"type\":\"syncStatus\"");
            assertThat(statusJson).contains("\"online\":false");
            assertThat(statusJson).contains("\"pendingCount\":1");
            assertThat(Files.exists(tempDir.resolve("kairo-offline-queue.dat"))).isTrue();

            session.runtime().setOnline(true);
            assertThat(flushed).containsExactly("save_form");
            assertThat(session.runtime().offlineQueue().getPendingActions()).isEmpty();
        } finally {
            session.destroy();
        }
    }

    @Test
    void verifiesWebSessionHotReloadUpdatesMountedDomAndPreservesSessionState(@TempDir Path tempDir) throws IOException {
        Path homeXmlFile = tempDir.resolve("home.xml");
        Path cssFile = tempDir.resolve("app.css");
        Path routesFile = tempDir.resolve("routes.xml");

        Files.write(routesFile, "<Routes start=\"home\"><Route name=\"home\" path=\"/\" view=\"home.xml\"/></Routes>".getBytes(StandardCharsets.UTF_8));
        Files.write(cssFile, ".lbl { color: #FFFFFF; }".getBytes(StandardCharsets.UTF_8));
        Files.write(homeXmlFile, "<Screen id=\"homeRoot\"><Text id=\"label\" class=\"lbl\" value=\"Before Reload\"/></Screen>".getBytes(StandardCharsets.UTF_8));

        ResourceManager.Loader diskLoader = normalizedPath -> {
            try {
                Path target = tempDir.resolve(normalizedPath.startsWith("kairo/") ? normalizedPath.substring(6) : normalizedPath);
                if (Files.isRegularFile(target)) {
                    return java.util.Optional.of(new ResourceManager.LocalResource(normalizedPath, Files.readAllBytes(target), null));
                }
            } catch (IOException ignored) {}
            return java.util.Optional.empty();
        };

        WebSessionManager manager = new WebSessionManager(new ResourceManager(diskLoader));
        XmlDirectoryWatcher watcher = new XmlDirectoryWatcher(tempDir, manager.hotReloader());
        watcher.primeBaseline();

        WebSessionManager.Session session = manager.createSession("/", 1280, 800);
        try {
            assertThat(requireNode(session.runtime().currentTree(), "label").props().get("value"))
                    .isEqualTo("Before Reload");

            // Edit XML & CSS on disk and scan
            Files.write(homeXmlFile, "<Screen id=\"homeRoot\"><Text id=\"label\" class=\"lbl\" value=\"After Hot Reload\"/></Screen>".getBytes(StandardCharsets.UTF_8));
            Files.write(cssFile, ".lbl { color: #10B981; }".getBytes(StandardCharsets.UTF_8));

            int changed = watcher.scanOnce();
            assertThat(changed).isEqualTo(2);

            VirtualNode updatedLabel = requireNode(session.runtime().currentTree(), "label");
            assertThat(updatedLabel.props().get("value")).isEqualTo("After Hot Reload");
            assertThat(updatedLabel.style().asMap().get("color")).isEqualTo("#10B981");
            assertThat(session.renderer().drainPendingPatches()).isNotEmpty();
        } finally {
            session.destroy();
        }
    }

    @Test
    void verifiesDevToolsWebSocketStreamsLiveStateSnapshotsAndStyleTrace() throws Exception {
        ResourceManager resources = ResourceManager.inMemory(Map.of(
                "kairo/routes.xml", "<Routes start=\"home\"><Route name=\"home\" path=\"/\" view=\"home.xml\"/></Routes>",
                "kairo/app.css", ".hero { color: #818CF8; }",
                "kairo/home.xml", "<Screen id=\"homeRoot\"><Text id=\"title\" class=\"hero\" value=\"Initial Title\"/></Screen>"
        ));

        var server = new dev.kairo.platform.web.KairoWebServer(0, resources);
        server.start();
        try {
            WebSessionManager.Session session = server.sessionManager().createSession("/", 1024, 768);
            try {
                // Verify HTTP endpoints: /devtools UI and /devtools/snapshot.json
                var httpClient = java.net.http.HttpClient.newHttpClient();
                var devtoolsHtmlResp = httpClient.send(
                        java.net.http.HttpRequest.newBuilder()
                                .uri(java.net.URI.create("http://127.0.0.1:" + server.port() + "/devtools"))
                                .GET()
                                .build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString()
                );
                assertThat(devtoolsHtmlResp.statusCode()).isEqualTo(200);
                assertThat(devtoolsHtmlResp.body()).contains("Kairo DevTools");

                var jsonResp = httpClient.send(
                        java.net.http.HttpRequest.newBuilder()
                                .uri(java.net.URI.create("http://127.0.0.1:" + server.port() + "/devtools/snapshot.json?sessionId=" + session.sessionId()))
                                .GET()
                                .build(),
                        java.net.http.HttpResponse.BodyHandlers.ofString()
                );
                assertThat(jsonResp.statusCode()).isEqualTo(200);
                assertThat(jsonResp.body()).contains("\"type\":\"inspectorSnapshot\"");
                assertThat(jsonResp.body()).contains("Initial Title");

                // Connect over WebSocket to /devtools and verify live push updates + styleTrace
                java.util.concurrent.BlockingQueue<String> messages = new java.util.concurrent.LinkedBlockingQueue<>();
                java.net.http.WebSocket devWs = httpClient.newWebSocketBuilder()
                        .buildAsync(
                                java.net.URI.create("ws://127.0.0.1:" + server.port() + "/devtools?sessionId=" + session.sessionId()),
                                new java.net.http.WebSocket.Listener() {
                                    private final StringBuilder buf = new StringBuilder();

                                    @Override
                                    public java.util.concurrent.CompletionStage<?> onText(
                                            java.net.http.WebSocket webSocket,
                                            CharSequence data,
                                            boolean last) {
                                        buf.append(data);
                                        if (last) {
                                            messages.add(buf.toString());
                                            buf.setLength(0);
                                        }
                                        webSocket.request(1);
                                        return null;
                                    }
                                }
                        )
                        .get(5, java.util.concurrent.TimeUnit.SECONDS);

                String firstMsg = pollUntilContains(messages, "\"type\":\"inspectorSnapshot\"");
                assertThat(firstMsg).contains("Initial Title");

                // Request styleTrace for node "title"
                devWs.sendText("{\"type\":\"inspectStyleTrace\",\"logicalId\":\"title\"}", true)
                        .get(5, java.util.concurrent.TimeUnit.SECONDS);
                String traceMsg = pollUntilContains(messages, "\"type\":\"styleTrace\"");
                assertThat(traceMsg).contains("#818CF8");

                // Mutate mounted tree via hot reload and verify DevTools receives live updated snapshot
                boolean reloaded = server.hotReloader().reloadXml(
                        "home.xml",
                        "<Screen id=\"homeRoot\"><Text id=\"title\" class=\"hero\" value=\"Live Mutated Title\"/></Screen>"
                );
                assertThat(reloaded).isTrue();
                String liveUpdate = pollUntilContains(messages, "Live Mutated Title");
                assertThat(liveUpdate).contains("\"type\":\"inspectorSnapshot\"");

                devWs.sendClose(java.net.http.WebSocket.NORMAL_CLOSURE, "done").get(3, java.util.concurrent.TimeUnit.SECONDS);
            } finally {
                session.destroy();
            }
        } finally {
            server.stop();
        }
    }

    private static String pollUntilContains(java.util.concurrent.BlockingQueue<String> queue, String needle) throws InterruptedException {
        long deadline = System.nanoTime() + java.util.concurrent.TimeUnit.SECONDS.toNanos(5);
        while (System.nanoTime() < deadline) {
            long remMs = Math.max(50L, java.util.concurrent.TimeUnit.NANOSECONDS.toMillis(deadline - System.nanoTime()));
            String msg = queue.poll(remMs, java.util.concurrent.TimeUnit.MILLISECONDS);
            if (msg != null && msg.contains(needle)) {
                return msg;
            }
        }
        throw new AssertionError("Timed out waiting for DevTools WebSocket message containing: " + needle);
    }

    private static VirtualNode requireNode(VirtualNode root, String logicalId) {
        VirtualNode found = findNode(root, logicalId);
        assertThat(found).as("node with logicalId=%s", logicalId).isNotNull();
        return found;
    }

    private static KairoId requireNodeId(VirtualNode root, String logicalId) {
        return requireNode(root, logicalId).id();
    }

    private static VirtualNode findNode(VirtualNode node, String logicalId) {
        if (node == null) return null;
        if (logicalId.equals(node.logicalId())) {
            return node;
        }
        for (VirtualNode child : node.children()) {
            VirtualNode match = findNode(child, logicalId);
            if (match != null) return match;
        }
        return null;
    }

    private static void assertNodeFitsViewport(VirtualNode node, double maxW, double maxH) {
        LayoutBounds b = node.bounds();
        assertThat(b.width()).as("width of %s", node.logicalId()).isGreaterThan(0.0);
        assertThat(b.height()).as("height of %s", node.logicalId()).isGreaterThan(0.0);
        assertThat(b.x()).as("x of %s", node.logicalId()).isGreaterThanOrEqualTo(0.0);
        assertThat(b.x() + b.width()).as("right edge of %s", node.logicalId()).isLessThanOrEqualTo(maxW + 1.0);
        assertThat(b.y()).as("y of %s", node.logicalId()).isGreaterThanOrEqualTo(0.0);
        assertThat(b.y() + b.height()).as("bottom edge of %s", node.logicalId()).isLessThanOrEqualTo(maxH + 1.0);
    }

    private static Path locateKairoDirectory() {
        Path candidate = Path.of("").toAbsolutePath().normalize();
        for (int depth = 0; candidate != null && depth < 8; depth++) {
            if (Files.isRegularFile(candidate.resolve("settings.gradle.kts"))
                    && Files.isDirectory(candidate.resolve("examples/enterprise-dashboard/src/main/res/kairo"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException("Cannot locate kairo/examples/enterprise-dashboard/src/main/res/kairo");
    }
}
