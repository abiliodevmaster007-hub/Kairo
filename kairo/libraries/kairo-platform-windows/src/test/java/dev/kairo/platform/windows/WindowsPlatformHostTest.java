package dev.kairo.platform.windows;

import dev.kairo.ir.IRDocument;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class WindowsPlatformHostTest {

    @TempDir
    Path tempDir;

    @Test
    void loadsValidResourcesAndRejectsPathTraversal() throws Exception {
        Path resDir = tempDir.resolve("kairo");
        Files.createDirectories(resDir.resolve("screens"));
        Files.writeString(resDir.resolve("screens/home.xml"), "<Screen id=\"home\"><Text text=\"Hi\"/></Screen>", StandardCharsets.UTF_8);

        WindowsResourceLoader loader = new WindowsResourceLoader(tempDir);
        assertThat(loader.load("screens/home.xml")).isPresent();
        assertThatThrownBy(() -> loader.load("../secrets.txt"))
                .isInstanceOf(SecurityException.class);
    }

    @Test
    void schedulerDrainsPendingTasksAndHostBootstrapsCapabilities() throws Exception {
        Win32UiScheduler scheduler = Win32UiScheduler.install();
        AtomicBoolean ranOnUi = new AtomicBoolean(false);
        Thread bg = new Thread(() -> scheduler.execute(() -> ranOnUi.set(true)));
        scheduler.bindCurrentThreadAsUiThread(() -> {});
        bg.start();
        bg.join();
        assertThat(scheduler.drainPending()).isEqualTo(1);
        assertThat(ranOnUi).isTrue();
        scheduler.close();

        Path resRoot = tempDir.resolve("app/kairo");
        Files.createDirectories(resRoot.resolve("screens"));
        Files.writeString(
                resRoot.resolve("routes.xml"),
                "<Routes initial=\"home\"><Route name=\"home\" view=\"screens/home.xml\" model=\"\" title=\"Home\"/></Routes>",
                StandardCharsets.UTF_8
        );
        Files.writeString(
                resRoot.resolve("screens/home.xml"),
                "<Screen id=\"home\" title=\"Home\"><Column style=\"padding: 16px\"><Text id=\"greeting\" text=\"Hello Windows\"/></Column></Screen>",
                StandardCharsets.UTF_8
        );
        Files.writeString(
                resRoot.resolve("app.kcss"),
                "Screen { background: #09090B; }\nText { color: #F4F4F5; font-size: 16px; }\n",
                StandardCharsets.UTF_8
        );

        KairoWindowsApplication.WindowOptions opts = new KairoWindowsApplication.WindowOptions(
                "Test App",
                800,
                600,
                tempDir.resolve("app"),
                false,
                true,
                false,
                "kairo-windows-test"
        );
        try (KairoWindowsApplication.RunningApp app = KairoWindowsApplication.launch(opts)) {
            assertThat(app.routesPath()).isEqualTo("routes.xml");
            assertThat(app.stylesheetPath()).isEqualTo("app.kcss");
            assertThat(app.host().capabilities().find("clipboard", WindowsPlatformHost.WindowsClipboardCapability.class))
                    .isPresent()
                    .get()
                    .satisfies(clip -> {
                        clip.copyText("kairo-win");
                        assertThat(clip.pasteText()).contains("kairo-win");
                    });
            assertThat(app.host().renderer().mountedIds()).isNotEmpty();
            assertThat(app.host().extensionManager()).isNotNull();
            assertThat(app.host().extensionManager().componentRegistry().contains("Chart")).isTrue();
            assertThat(app.host().extensionManager().stateOf("charts"))
                    .isEqualTo(dev.kairo.api.extension.ExtensionLifecycleState.ACTIVE);

            IRDocument reloadedDoc = app.host().hotReloader().reload(
                    "screens/home.xml",
                    "<Screen id=\"home\" title=\"Home\"><Column style=\"padding: 16px\"><Text id=\"greeting\" text=\"Reloaded!\"/></Column></Screen>"
            );
            app.host().scheduler().drainPending();
            assertThat(reloadedDoc).isNotNull();
            assertThat(app.host().lastHotReloadOutcome()).satisfies(outcome -> {
                assertThat(outcome).isNotNull();
                assertThat(outcome.applied()).isTrue();
            });
        }
    }

    @Test
    void parsesCliWindowOptionsCleanly() {
        KairoWindowsApplication.WindowOptions opts = KairoWindowsApplication.parseArgs(new String[]{
                "--dir", tempDir.toString(),
                "--title", "My Kairo App",
                "--width", "1280",
                "--height", "800",
                "--no-watch",
                "--headless",
                "--app-id", "acme.app"
        });
        assertThat(opts.title()).isEqualTo("My Kairo App");
        assertThat(opts.widthDip()).isEqualTo(1280);
        assertThat(opts.heightDip()).isEqualTo(800);
        assertThat(opts.watch()).isFalse();
        assertThat(opts.headlessOffscreen()).isTrue();
        assertThat(opts.appId()).isEqualTo("acme.app");
    }

    @Test
    void keepsDesktopThemeTokensUnscaledInDipsAcrossWindowsDpiSettings() {
        var scale100 = WindowsPlatformHost.buildDesktopTokens(1.0f);
        var scale150 = WindowsPlatformHost.buildDesktopTokens(1.5f);
        var scale200 = WindowsPlatformHost.buildDesktopTokens(2.0f);

        assertThat(scale150).isEqualTo(scale100);
        assertThat(scale200).isEqualTo(scale100);
        assertThat(scale200.get("spacing.lg")).isEqualTo("20px");
        assertThat(scale200.get("drawer.width")).isEqualTo("264px");
        assertThat(scale200.get("border.thin")).isEqualTo("1px");
    }
}
