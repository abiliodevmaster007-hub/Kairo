package dev.kairo.cli;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

import static org.assertj.core.api.Assertions.assertThat;

final class KairoCliTest {

    @TempDir
    Path tempDir;

    @Test
    void scaffoldsCompleteProjectAndPassesOfflineInspect() throws Exception {
        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();

        int createCode = KairoCli.execute(
                new String[]{"create", "demo-app", "--dir", tempDir.toString(), "--package", "com.acme.demo"},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(createCode).isZero();
        Path projectRoot = tempDir.resolve("demo-app");
        assertThat(projectRoot.resolve("build.gradle.kts")).exists();
        assertThat(projectRoot.resolve("src/main/res/kairo/screens/main.xml")).exists();
        assertThat(projectRoot.resolve("src/main/res/kairo/app.kcss")).exists();
        assertThat(projectRoot.resolve("src/main/java/com/acme/demo/MainScreenModel.java")).exists();
        assertThat(projectRoot.resolve("src/test/java/com/acme/demo/MainScreenTest.java")).exists();

        outBuf.reset();
        errBuf.reset();
        int inspectCode = KairoCli.execute(
                new String[]{"inspect", projectRoot.toString()},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(inspectCode).isZero();
        assertThat(outBuf.toString(StandardCharsets.UTF_8)).contains("XML=1, KCSS=1, Diagnostics=0");
    }

    @Test
    void inspectReportsExactSemanticXmlAndWebCssErrors() throws Exception {
        KairoCli.execute(
                new String[]{"create", "broken-app", "--dir", tempDir.toString()},
                new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(new ByteArrayOutputStream())
        );
        Path projectRoot = tempDir.resolve("broken-app");
        Files.writeString(
                projectRoot.resolve("src/main/res/kairo/screens/main.xml"),
                "<Screen id=\"main\"><Div/></Screen>"
        );
        Files.writeString(
                projectRoot.resolve("src/main/res/kairo/app.kcss"),
                ".bad { float: left; }"
        );

        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int inspectCode = KairoCli.execute(
                new String[]{"inspect", projectRoot.toString()},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );

        assertThat(inspectCode).isEqualTo(1);
        String errors = errBuf.toString(StandardCharsets.UTF_8);
        assertThat(errors).contains("SEM_UNKNOWN_COMPONENT");
        assertThat(errors).contains("STYLE_WEB_CSS_UNSUPPORTED");
    }

    @Test
    void doctorDetectsNeutralBoundaryViolationsAndCreateRejectsInvalidNames() throws Exception {
        int badCreate = KairoCli.execute(
                new String[]{"create", "../escape", "--dir", tempDir.toString()},
                new PrintStream(new ByteArrayOutputStream()),
                new PrintStream(new ByteArrayOutputStream())
        );
        assertThat(badCreate).isEqualTo(1);

        Path badModel = tempDir.resolve("src/main/java/app/BadModel.java");
        Files.createDirectories(badModel.getParent());
        Files.writeString(badModel, "package app;\nimport android.widget.TextView;\nimport java.awt.Color;\npublic class BadModel {}");

        DoctorChecker.DoctorReport report = new DoctorChecker().run(tempDir);
        DoctorChecker.CheckResult archCheck = report.checks().stream()
                .filter(c -> c.label().equals("Neutral Architecture Guard"))
                .findFirst()
                .orElseThrow();
        assertThat(archCheck.ok()).isFalse();
        assertThat(archCheck.detail()).contains("android.widget.TextView").contains("java.awt.Color");
    }

    @Test
    void apkCommandResolvesIndependentPackagingModuleAndHandlesMissingTargetCleanly() throws Exception {
        Path monoRoot = tempDir.resolve("kairo-mono");
        Path apkModule = monoRoot.resolve("packaging/kairo-android-apk");
        Files.createDirectories(apkModule);
        Files.writeString(
                apkModule.resolve("build.gradle.kts"),
                "plugins { id(\"com.android.application\") version \"8.8.0\" }\n"
        );

        GradleRunner runner = new GradleRunner();
        GradleRunner.ExecutionPlan debugPlan = runner.resolvePlan(GradleRunner.Action.APK, monoRoot);
        assertThat(debugPlan.workingDirectory()).isEqualTo(apkModule.toAbsolutePath().normalize());
        assertThat(debugPlan.androidPackagingTarget()).isTrue();
        assertThat(debugPlan.command()).contains("assembleDebug", "--no-daemon");

        GradleRunner.ExecutionPlan releasePlan = runner.resolvePlan(GradleRunner.Action.APK_RELEASE, monoRoot);
        assertThat(releasePlan.command()).contains("assembleRelease", "--no-daemon");

        GradleRunner.ExecutionPlan buildPlan = runner.resolvePlan(GradleRunner.Action.BUILD, monoRoot);
        assertThat(buildPlan.workingDirectory()).isEqualTo(apkModule.toAbsolutePath().normalize());
        assertThat(buildPlan.command()).contains("assembleDebug");

        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int missingCode = KairoCli.execute(
                new String[]{"apk", "--dir", tempDir.resolve("empty-dir").toString()},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(missingCode).isEqualTo(1);
        assertThat(errBuf.toString(StandardCharsets.UTF_8)).contains("No Android packaging module");
    }

    @Test
    void buildsAdbReverseAndIntentCommandsForAndroidDevBridge() throws Exception {
        Path projectDir = tempDir.resolve("android-sample");
        Path resKairo = projectDir.resolve("src/main/res/kairo");
        Files.createDirectories(resKairo);
        Files.writeString(
                projectDir.resolve("build.gradle.kts"),
                "android { defaultConfig { applicationId = \"com.acme.sample\" } }\n"
        );

        assertThat(AndroidDevBridgeCommand.resolveApplicationId(projectDir)).isEqualTo("com.acme.sample");
        assertThat(dev.kairo.runtime.dev.KairoDevBridgeServer.resolveWatchRoot(projectDir))
                .isEqualTo(resKairo.toAbsolutePath().normalize());

        assertThat(AndroidDevBridgeCommand.buildAdbReverseCommand("adb", 18421))
                .containsExactly("adb", "reverse", "tcp:18421", "tcp:18421");
        assertThat(AndroidDevBridgeCommand.buildAdbReverseRemoveCommand("adb", 18421))
                .containsExactly("adb", "reverse", "--remove", "tcp:18421");

        java.util.List<String> launch = AndroidDevBridgeCommand.buildAdbLaunchCommand(
                "adb",
                "com.acme.sample",
                "dev.kairo.platform.android.KairoMainActivity",
                18421,
                "secret-token"
        );
        assertThat(launch).containsExactly(
                "adb", "shell", "am", "start", "-S", "-n",
                "com.acme.sample/dev.kairo.platform.android.KairoMainActivity",
                "--ez", dev.kairo.runtime.dev.DevBridgeProtocol.INTENT_EXTRA_ENABLED, "true",
                "--es", dev.kairo.runtime.dev.DevBridgeProtocol.INTENT_EXTRA_HOST, "127.0.0.1",
                "--ei", dev.kairo.runtime.dev.DevBridgeProtocol.INTENT_EXTRA_PORT, "18421",
                "--es", dev.kairo.runtime.dev.DevBridgeProtocol.INTENT_EXTRA_TOKEN, "secret-token"
        );

        ByteArrayOutputStream helpOut = new ByteArrayOutputStream();
        int helpCode = KairoCli.execute(new String[]{"help"}, new PrintStream(helpOut), new PrintStream(new ByteArrayOutputStream()));
        assertThat(helpCode).isZero();
        String helpText = helpOut.toString(StandardCharsets.UTF_8);
        assertThat(helpText).contains("kairo android-dev");
        assertThat(helpText).contains("kairo windows");
        assertThat(helpText).contains("kairo msix");
    }

    @Test
    void buildsMsixPlanAndManifestForX64AndArm64AndRunsWindowsDryRun() throws Exception {
        Path monoRoot = tempDir.resolve("kairo-win");
        Files.createDirectories(monoRoot.resolve("libraries/kairo-renderer-windows/src/main/cpp"));
        Files.createDirectories(monoRoot.resolve("packaging/kairo-windows-msix"));
        Files.writeString(
                monoRoot.resolve("packaging/kairo-windows-msix/AppxManifest.xml.template"),
                "<Package><Identity Name=\"{{IDENTITY_NAME}}\" Publisher=\"{{PUBLISHER}}\" Version=\"{{VERSION}}\" ProcessorArchitecture=\"{{ARCH}}\" /><DisplayName>{{DISPLAY_NAME}}</DisplayName></Package>",
                StandardCharsets.UTF_8
        );

        ByteArrayOutputStream outBuf = new ByteArrayOutputStream();
        ByteArrayOutputStream errBuf = new ByteArrayOutputStream();
        int x64Code = KairoCli.execute(
                new String[]{
                        "msix",
                        "--dir", monoRoot.toString(),
                        "--arch", "x64",
                        "--identity", "com.acme.KairoWin",
                        "--version", "1.2.3.0",
                        "--dry-run"
                },
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(x64Code).isZero();
        Path x64Manifest = monoRoot.resolve("build/msix/x64/staging/AppxManifest.xml");
        assertThat(x64Manifest).exists();
        assertThat(Files.readString(x64Manifest, StandardCharsets.UTF_8))
                .contains("Name=\"com.acme.KairoWin\"")
                .contains("ProcessorArchitecture=\"x64\"")
                .contains("Version=\"1.2.3.0\"");

        MsixPackagerCommand packager = new MsixPackagerCommand();
        MsixPackagerCommand.MsixPlan armPlan = packager.resolvePlan(new MsixPackagerCommand.MsixConfig(
                monoRoot, "arm64", "com.acme.KairoWin", "CN=Acme", "Acme",
                "Acme Kairo", "1.2.3.0", null, true, false
        ));
        assertThat(armPlan.cmakeArch()).isEqualTo("ARM64");
        assertThat(armPlan.commands()).anyMatch(cmd -> cmd.stream().anyMatch(arg -> arg.toLowerCase(Locale.ROOT).contains("makeappx")));
        assertThat(armPlan.commands()).anyMatch(cmd -> cmd.stream().anyMatch(arg -> arg.contains("jlink")));

        outBuf.reset();
        errBuf.reset();
        int winDry = KairoCli.execute(
                new String[]{"windows-dev", "--dir", monoRoot.toString(), "--dry-run", "--width", "1280", "--height", "720"},
                new PrintStream(outBuf),
                new PrintStream(errBuf)
        );
        assertThat(winDry).isZero();
        assertThat(outBuf.toString(StandardCharsets.UTF_8)).contains("live hot-reload ON").contains("1280x720");
    }

    @Test
    void launchesLoginSliceHeadlesslyViaWindowsHost() throws Exception {
        Path cwd = Path.of("").toAbsolutePath().normalize();
        Path loginRes = cwd.resolve("examples/enterprise-dashboard/src/main/res");
        if (!Files.isDirectory(loginRes)) {
            loginRes = cwd.resolve("../../examples/enterprise-dashboard/src/main/res").normalize();
        }
        if (!Files.isDirectory(loginRes)) {
            loginRes = cwd.resolve("kairo/examples/enterprise-dashboard/src/main/res").normalize();
        }
        assertThat(Files.isDirectory(loginRes)).isTrue();

        dev.kairo.platform.windows.KairoWindowsApplication.WindowOptions opts =
                new dev.kairo.platform.windows.KairoWindowsApplication.WindowOptions(
                        "Kairo Login",
                        1080,
                        720,
                        loginRes,
                        false,
                        true,
                        false,
                        "kairo-login-test"
                );
        try (dev.kairo.platform.windows.KairoWindowsApplication.RunningApp app =
                     dev.kairo.platform.windows.KairoWindowsApplication.launch(opts)) {
            assertThat(app.routesPath()).isEqualTo("routes.xml");
            assertThat(app.stylesheetPath()).isEqualTo("app.kcss");
            assertThat(app.host().renderer().mountedIds()).isNotEmpty();
            assertThat(app.runtime().navigation().currentEntry().routeName()).isEqualTo("dashboard");
        }
    }
}
