package dev.kairo.web;

import dev.kairo.core.KairoId;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.platform.web.WebServerProtocol;
import dev.kairo.platform.web.WebSessionManager;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.resources.ResourceManager;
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
