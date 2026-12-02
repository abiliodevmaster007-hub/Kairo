package dev.kairo.web;

import dev.kairo.core.KairoId;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.platform.web.WebServerProtocol;
import dev.kairo.platform.web.WebSessionManager;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.VirtualNode;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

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
                    && Files.isDirectory(candidate.resolve("examples/login-slice/src/main/res/kairo"))) {
                return candidate;
            }
            candidate = candidate.getParent();
        }
        throw new IllegalStateException("Cannot locate kairo/examples/login-slice/src/main/res/kairo");
    }
}
