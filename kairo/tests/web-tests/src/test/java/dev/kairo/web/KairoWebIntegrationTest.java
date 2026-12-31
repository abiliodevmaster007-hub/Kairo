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
        String json = WebServerProtocol.encodePatchBatch("sess_123", 1L, List.of(patch), "light");

        assertThat(json).contains("patchBatch");
        assertThat(json).contains("sess_123");
        assertThat(json).contains("updateProp");
        assertThat(json).contains("btn_login");
        assertThat(json).contains("\"theme\":\"light\"");

        String welcomeJson = WebServerProtocol.encodeWelcome("sess_123", "tok", "web-dom", "dark");
        assertThat(welcomeJson).contains("\"theme\":\"dark\"");
        assertThat(WebServerProtocol.encodeThemeSync("sess_123", "light")).contains("\"type\":\"themeSync\"");

        String eventJson = "{\"eventType\":\"click\",\"targetId\":\"btn_login\"}";
        UIEvent event = WebServerProtocol.parseUiEvent(eventJson);
        assertThat(event).isInstanceOf(CommonEvents.ClickEvent.class);
        assertThat(event.target()).isEqualTo(id);
    }

    @Test
    void verifiesWebSessionManagerLoadsEnterpriseDashboardRoutes() throws IOException {
        Path resDir = locateKairoDirectory()
                .resolve("examples/enterprise-dashboard/src/main/res/kairo")
                .normalize();

        ResourceManager rm = loadResourceManager(resDir);
        WebSessionManager sessionManager = new WebSessionManager(rm);

        WebSessionManager.Session session = sessionManager.createSession("/", 1280, 800);
        assertThat(session).isNotNull();
        assertThat(session.sessionId()).isNotNull();
        assertThat(session.runtime()).isNotNull();
        assertThat(session.renderer()).isNotNull();

        assertThat(session.runtime().navigation().currentEntry()).isNotNull();
        assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("dashboard");

        session.destroy();
    }

    @Test
    void verifiesEnterpriseDashboardNavigationAndActions() throws IOException {
        Path resDir = locateKairoDirectory()
                .resolve("examples/enterprise-dashboard/src/main/res/kairo")
                .normalize();

        ResourceManager rm = loadResourceManager(resDir);
        WebSessionManager sessionManager = new WebSessionManager(rm);
        WebSessionManager.Session session = sessionManager.createSession("/", 1280, 800);

        try {
            VirtualNode dashboardRoot = session.runtime().currentTree();
            assertThat(dashboardRoot).isNotNull();
            assertThat(session.runtime().navigation().currentEntry()).isNotNull();
            assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("dashboard");
            assertNodeFitsViewport(requireNode(dashboardRoot, "dashboard"), 1280, 800);
            assertThat(findNode(dashboardRoot, "dashboardThroughputChart")).isNotNull();
            assertChartSeriesBottomAligned(dashboardRoot);

            VirtualNode triggerAlertBtn = findButtonByText(dashboardRoot, "Trigger Alert");
            assertThat(triggerAlertBtn).isNotNull();
            assertThat(triggerAlertBtn.props()).containsEntry("__hasClick", "true");
            assertThat(hasNonClickableCardWithClickFlag(dashboardRoot)).isFalse();

            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(triggerAlertBtn.id()));
            assertThat(containsTextValue(session.runtime().currentTree(),
                    "WARNING: Simulated enterprise alert dispatched successfully.")).isTrue();
            assertThat(containsTextValue(session.runtime().currentTree(), "1,482")).isTrue();

            KairoId refreshBtnId = requireButtonIdByText(session.runtime().currentTree(), "Refresh Telemetry");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(refreshBtnId));
            assertThat(containsTextValue(session.runtime().currentTree(), "1,504")).isTrue();

            KairoId analyticsBtnId = requireButtonIdByText(session.runtime().currentTree(), "Analytics");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(analyticsBtnId));
            assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("analytics");
            VirtualNode analyticsRoot = session.runtime().currentTree();
            assertThat(analyticsRoot).isNotNull();
            assertThat(findNode(analyticsRoot, "revenueChart")).isNotNull();
            assertThat(findNode(analyticsRoot, "trafficChart")).isNotNull();
            assertThat(findNode(analyticsRoot, "shareChart")).isNotNull();
            List<VirtualNode> chartBars = new ArrayList<>();
            collectNodesByPrefix(analyticsRoot, "pt-", chartBars);
            assertThat(chartBars).hasSize(15);
            assertThat(chartBars.stream().map(VirtualNode::id).distinct().count()).isEqualTo(15);
            assertChartSeriesBottomAligned(analyticsRoot);

            KairoId usersBtnId = requireButtonIdByText(analyticsRoot, "Users");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(usersBtnId));
            assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("users");
            VirtualNode usersRoot = session.runtime().currentTree();
            assertThat(usersRoot).isNotNull();
            assertNodeFitsViewport(requireNode(usersRoot, "users"), 1280, 800);

            KairoId settingsBtnId = requireButtonIdByText(usersRoot, "Settings");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(settingsBtnId));
            assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("settings");
            VirtualNode settingsRoot = session.runtime().currentTree();
            assertThat(settingsRoot).isNotNull();
            assertNodeFitsViewport(requireNode(settingsRoot, "settings"), 1280, 800);

            assertThat(session.runtime().activeTheme()).isEqualTo("dark");
            assertThat(containsTextValue(settingsRoot, "Dark (Default)")).isTrue();
            assertThat(requireNode(settingsRoot, "settings").style().asMap().get("background")).isEqualTo("#0F172A");

            KairoId toggleThemeBtnId = requireButtonIdByText(settingsRoot, "Toggle Dark/Light");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(toggleThemeBtnId));
            assertThat(session.runtime().activeTheme()).isEqualTo("light");
            assertThat(containsTextValue(session.runtime().currentTree(), "Light")).isTrue();
            assertThat(requireNode(session.runtime().currentTree(), "settings").style().asMap().get("background")).isEqualTo("#F8FAFC");

            KairoId backToDashboardBtnId = requireButtonIdByText(session.runtime().currentTree(), "Dashboard");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(backToDashboardBtnId));
            assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("dashboard");
            assertThat(session.runtime().activeTheme()).isEqualTo("light");
            assertThat(requireNode(session.runtime().currentTree(), "dashboard").style().asMap().get("background")).isEqualTo("#F8FAFC");
        } finally {
            session.destroy();
        }
    }

    @Test
    void verifiesEnterpriseDashboardMobileViewportAndCharts() throws Exception {
        Path resDir = locateKairoDirectory()
                .resolve("examples/enterprise-dashboard/src/main/res/kairo")
                .normalize();

        ResourceManager rm = loadResourceManager(resDir);
        WebSessionManager sessionManager = new WebSessionManager(rm);
        WebSessionManager.Session session = sessionManager.createSession("/", 390, 844);

        try {
            VirtualNode dashboardRoot = session.runtime().currentTree();
            assertThat(dashboardRoot).isNotNull();
            assertNodeFitsViewport(requireNode(dashboardRoot, "dashboard"), 390, 844);
            assertThat(findNode(dashboardRoot, "dashboardThroughputChart")).isNotNull();
            assertThat(requireNode(dashboardRoot, "btnRefreshTelemetry").props()).containsEntry("__hasClick", "true");
            assertThat(requireNode(dashboardRoot, "btnTriggerAlert").props()).containsEntry("__hasClick", "true");

            KairoId analyticsBtnId = requireButtonIdByText(dashboardRoot, "Analytics");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(analyticsBtnId));
            assertThat(session.runtime().navigation().currentEntry().routeName()).isEqualTo("analytics");

            VirtualNode analyticsRoot = session.runtime().currentTree();
            assertThat(analyticsRoot).isNotNull();
            assertNodeFitsViewport(requireNode(analyticsRoot, "analytics"), 390, 844);
            assertThat(findNode(analyticsRoot, "revenueChart")).isNotNull();
            assertThat(findNode(analyticsRoot, "trafficChart")).isNotNull();
            assertThat(findNode(analyticsRoot, "shareChart")).isNotNull();

            List<VirtualNode> chartBars = new ArrayList<>();
            collectNodesByPrefix(analyticsRoot, "pt-", chartBars);
            assertThat(chartBars).hasSize(15);
            assertThat(chartBars.stream().map(VirtualNode::id).distinct().count()).isEqualTo(15);
            assertChartSeriesBottomAligned(analyticsRoot);
            for (VirtualNode bar : chartBars) {
                assertThat(bar.bounds().x() + bar.bounds().width())
                        .as("bar %s fits within 390px mobile viewport", bar.logicalId())
                        .isLessThanOrEqualTo(391.0);
            }

            KairoId usersBtnId = requireButtonIdByText(analyticsRoot, "Users");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(usersBtnId));
            assertNodeFitsViewport(requireNode(session.runtime().currentTree(), "users"), 390, 844);

            KairoId settingsBtnId = requireButtonIdByText(session.runtime().currentTree(), "Settings");
            session.renderer().dispatchEvent(new CommonEvents.ClickEvent(settingsBtnId));
            assertNodeFitsViewport(requireNode(session.runtime().currentTree(), "settings"), 390, 844);
        } finally {
            session.destroy();
        }

        var server = new dev.kairo.platform.web.KairoWebServer(0, rm);
        server.start();
        try {
            var httpClient = java.net.http.HttpClient.newHttpClient();
            var htmlResp = httpClient.send(
                    java.net.http.HttpRequest.newBuilder()
                            .uri(java.net.URI.create("http://127.0.0.1:" + server.port() + "/"))
                            .GET()
                            .build(),
                    java.net.http.HttpResponse.BodyHandlers.ofString()
            );
            assertThat(htmlResp.statusCode()).isEqualTo(200);
            String compact = htmlResp.body().replaceAll("\\s+", " ");
            assertThat(compact).contains("viewport-fit=cover");
            assertThat(compact).contains("'&w=' + initW + '&h=' + initH");
            assertThat(compact).contains("input.k-node, textarea.k-node, select.k-node { pointer-events: auto;");
            assertThat(compact).contains("button.k-node { pointer-events: auto;");
            assertThat(compact).contains("label.k-check-wrap { pointer-events: auto;");
            assertThat(compact).contains("div.k-clickable { cursor: pointer; pointer-events: auto;");
            assertThat(compact).contains("div.k-scrollable, div.k-selectable { pointer-events: auto;");
            assertThat(compact).contains("div.k-chart-svg-host { pointer-events: auto; overflow: hidden; touch-action: pan-y;");
            assertThat(compact).contains("function scheduleScrollEvent(id, el)");
            assertThat(compact).contains("function renderChartSvg(id, el)");
            assertThat(compact).contains("type === 'Scroll' || type === 'List'");
        } finally {
            server.stop();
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

    private static ResourceManager loadResourceManager(Path resDir) throws IOException {
        var builder = ResourceManager.inMemoryBuilder();
        assertThat(Files.isDirectory(resDir)).as("resource dir %s", resDir).isTrue();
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
        return new ResourceManager(builder.build());
    }

    private static VirtualNode requireNode(VirtualNode root, String logicalId) {
        VirtualNode found = findNode(root, logicalId);
        assertThat(found).as("node with logicalId=%s", logicalId).isNotNull();
        return found;
    }

    private static KairoId requireNodeId(VirtualNode root, String logicalId) {
        return requireNode(root, logicalId).id();
    }

    private static KairoId requireButtonIdByText(VirtualNode root, String text) {
        VirtualNode found = findButtonByText(root, text);
        assertThat(found).as("Button with text=%s", text).isNotNull();
        return found.id();
    }

    private static VirtualNode findButtonByText(VirtualNode node, String text) {
        if (node == null) return null;
        if ("Button".equals(node.componentType()) && text.equals(node.props().get("text"))) {
            return node;
        }
        for (VirtualNode child : node.children()) {
            VirtualNode match = findButtonByText(child, text);
            if (match != null) return match;
        }
        return null;
    }

    private static boolean containsTextValue(VirtualNode node, String expected) {
        if (node == null) return false;
        String value = node.props().get("value");
        if (value != null && value.contains(expected)) {
            return true;
        }
        for (VirtualNode child : node.children()) {
            if (containsTextValue(child, expected)) return true;
        }
        return false;
    }

    private static boolean hasNonClickableCardWithClickFlag(VirtualNode node) {
        if (node == null) return false;
        if ("Card".equals(node.componentType())
                && !node.eventHandlers().containsKey("onClick")
                && "true".equals(node.props().get("__hasClick"))) {
            return true;
        }
        for (VirtualNode child : node.children()) {
            if (hasNonClickableCardWithClickFlag(child)) return true;
        }
        return false;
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

    private static VirtualNode requireChartSeriesRow(VirtualNode root, String chartLogicalId) {
        VirtualNode card = requireNode(root, chartLogicalId);
        VirtualNode row = findFirstRowWithChartSeries(card);
        assertThat(row).as("Row with chartSeries inside %s", chartLogicalId).isNotNull();
        return row;
    }

    private static VirtualNode findFirstRowWithChartSeries(VirtualNode node) {
        if (node == null) return null;
        if ("Row".equals(node.componentType()) && node.props().containsKey("chartSeries")) {
            return node;
        }
        for (VirtualNode child : node.children()) {
            VirtualNode match = findFirstRowWithChartSeries(child);
            if (match != null) return match;
        }
        return null;
    }

    private static void collectNodesByPrefix(VirtualNode node, String prefix, List<VirtualNode> out) {
        if (node == null) return;
        if (node.logicalId() != null && node.logicalId().startsWith(prefix)) {
            out.add(node);
        }
        for (VirtualNode child : node.children()) {
            collectNodesByPrefix(child, prefix, out);
        }
    }

    private static void assertChartSeriesBottomAligned(VirtualNode node) {
        if (node == null) return;
        if ("Row".equals(node.componentType()) && node.props().containsKey("chartType")) {
            List<VirtualNode> bars = node.children();
            assertThat(bars).hasSize(5);
            double expectedBottom = bars.get(0).bounds().y() + bars.get(0).bounds().height();
            for (VirtualNode bar : bars) {
                double barBottom = bar.bounds().y() + bar.bounds().height();
                assertThat(Math.abs(barBottom - expectedBottom))
                        .as("bar %s bottom aligned with baseline", bar.logicalId())
                        .isLessThanOrEqualTo(0.5);
            }
            assertThat(bars.get(0).bounds().y())
                    .as("shortest bar starts lower than tallest bar")
                    .isGreaterThan(bars.get(4).bounds().y());
        }
        for (VirtualNode child : node.children()) {
            assertChartSeriesBottomAligned(child);
        }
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
