package dev.kairo.cli;

import dev.kairo.core.Diagnostic;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;

/**
 * Kairo CLI orchestrating project scaffolding (create), toolchain/architecture verification (doctor),
 * declarative XML/.kcss static validation (inspect), and Gradle/ADB build lifecycle (build, run, clean, test).
 */
public final class KairoCli {
    private static final String VERSION = "kairo-cli 0.1.0-v1";

    private KairoCli() {}

    public static void main(String[] args) {
        int code = execute(args, System.out, System.err);
        if (code != 0) {
            System.exit(code);
        }
    }

    public static int execute(String[] args, PrintStream out, PrintStream err) {
        if (args == null || args.length == 0
                || "--help".equals(args[0]) || "-h".equals(args[0]) || "help".equals(args[0])) {
            printHelp(out);
            return 0;
        }
        String command = args[0];
        Path workDir = resolveOptionPath(args, "--dir", Path.of(".").toAbsolutePath().normalize());

        try {
            return switch (command) {
                case "create" -> handleCreate(args, workDir, out, err);
                case "starters", "templates" -> handleStarters(out);
                case "doctor" -> handleDoctor(workDir, out);
                case "inspect" -> handleInspect(args, workDir, out, err);
                case "apk" -> handleApk(args, workDir, out, err);
                case "android-dev" -> handleAndroidDev(args, workDir, out, err);
                case "windows" -> handleWindows(args, workDir, false, out, err);
                case "windows-dev" -> handleWindows(args, workDir, true, out, err);
                case "msix" -> handleMsix(args, workDir, out, err);
                case "ios-dev" -> handleIosDev(args, workDir, out, err);
                case "xcframework" -> handleXcframework(args, workDir, out, err);
                case "web" -> handleWeb(args, workDir, out, err);
                case "build" -> new GradleRunner().execute(GradleRunner.Action.BUILD, workDir, out, err);
                case "run" -> new GradleRunner().execute(GradleRunner.Action.RUN, workDir, out, err);
                case "clean" -> new GradleRunner().execute(GradleRunner.Action.CLEAN, workDir, out, err);
                case "test" -> new GradleRunner().execute(GradleRunner.Action.TEST, workDir, out, err);
                case "extension" -> new ExtensionCommand().execute(args, workDir, out, err);
                case "--version", "-v" -> {
                    out.println(VERSION);
                    yield 0;
                }
                default -> {
                    err.println("Unknown command: " + command);
                    printHelp(out);
                    yield 1;
                }
            };
        } catch (Exception ex) {
            err.println("Error: " + ex.getMessage());
            ex.printStackTrace(err);
            return 1;
        }
    }

    private static int handleApk(String[] args, Path workDir, PrintStream out, PrintStream err) {
        boolean release = hasFlag(args, "--release");
        GradleRunner.Action action = release ? GradleRunner.Action.APK_RELEASE : GradleRunner.Action.APK;
        return new GradleRunner().execute(action, workDir, out, err);
    }

    private static int handleAndroidDev(String[] args, Path workDir, PrintStream out, PrintStream err) {
        String portStr = resolveOptionValue(args, "--port");
        int port = portStr != null ? Integer.parseInt(portStr) : dev.kairo.runtime.dev.DevBridgeProtocol.DEFAULT_PORT;
        String pkg = resolveOptionValue(args, "--package");
        if (pkg == null || pkg.isBlank()) {
            pkg = AndroidDevBridgeCommand.resolveApplicationId(workDir);
        }
        String activity = resolveOptionValue(args, "--activity");
        if (activity == null || activity.isBlank()) {
            activity = "dev.kairo.platform.android.KairoMainActivity";
        }
        String adb = AndroidDevBridgeCommand.resolveAdbExecutable(resolveOptionValue(args, "--adb"));
        boolean useAdb = !hasFlag(args, "--no-adb");
        boolean launchActivity = !hasFlag(args, "--no-launch");
        Path watchDir = dev.kairo.runtime.dev.KairoDevBridgeServer.resolveWatchRoot(workDir);

        AndroidDevBridgeCommand.LaunchConfig config = new AndroidDevBridgeCommand.LaunchConfig(
                workDir,
                watchDir,
                port,
                pkg,
                activity,
                adb,
                useAdb,
                launchActivity
        );
        return new AndroidDevBridgeCommand().execute(config, out, err);
    }

    private static int handleWindows(
            String[] args,
            Path workDir,
            boolean defaultWatch,
            PrintStream out,
            PrintStream err) {
        String title = resolveOptionValue(args, "--title");
        if (title == null || title.isBlank()) {
            title = "Kairo Windows";
        }
        String widthStr = resolveOptionValue(args, "--width");
        int width = widthStr != null ? Integer.parseInt(widthStr) : 1080;
        String heightStr = resolveOptionValue(args, "--height");
        int height = heightStr != null ? Integer.parseInt(heightStr) : 720;
        boolean watch = hasFlag(args, "--watch") || (defaultWatch && !hasFlag(args, "--no-watch"));
        boolean headless = hasFlag(args, "--headless");
        boolean dryRun = hasFlag(args, "--dry-run");
        String nativeLibStr = resolveOptionValue(args, "--native-lib");
        Path nativeLib = nativeLibStr != null ? Path.of(nativeLibStr).toAbsolutePath().normalize() : null;

        WindowsRunnerCommand.LaunchConfig config = new WindowsRunnerCommand.LaunchConfig(
                workDir,
                title,
                width,
                height,
                watch,
                headless,
                dryRun,
                nativeLib
        );
        return new WindowsRunnerCommand().execute(config, out, err);
    }

    private static int handleMsix(String[] args, Path workDir, PrintStream out, PrintStream err) {
        String arch = resolveOptionValue(args, "--arch");
        String identity = resolveOptionValue(args, "--identity");
        String publisher = resolveOptionValue(args, "--publisher");
        String publisherDisplay = resolveOptionValue(args, "--publisher-display");
        String displayName = resolveOptionValue(args, "--display-name");
        String version = resolveOptionValue(args, "--version");
        String certStr = resolveOptionValue(args, "--cert");
        MsixPackagerCommand.MsixConfig config = new MsixPackagerCommand.MsixConfig(
                workDir,
                arch != null ? arch : "x64",
                identity != null ? identity : "dev.kairo.DesktopApp",
                publisher != null ? publisher : "CN=Kairo",
                publisherDisplay != null ? publisherDisplay : "Kairo",
                displayName != null ? displayName : "Kairo Desktop",
                version != null ? version : "0.1.0.0",
                certStr != null ? Path.of(certStr).toAbsolutePath().normalize() : null,
                hasFlag(args, "--dry-run"),
                hasFlag(args, "--skip-native")
        );
        return new MsixPackagerCommand().execute(config, out, err);
    }

    private static int handleIosDev(String[] args, Path workDir, PrintStream out, PrintStream err) {
        String portStr = resolveOptionValue(args, "--port");
        int port = portStr != null ? Integer.parseInt(portStr) : dev.kairo.runtime.dev.DevBridgeProtocol.DEFAULT_PORT;
        String bundleId = resolveOptionValue(args, "--bundle-id");
        String simDevice = resolveOptionValue(args, "--device");
        Path watchDir = dev.kairo.runtime.dev.KairoDevBridgeServer.resolveWatchRoot(workDir);
        IosDevCommand.LaunchConfig config = new IosDevCommand.LaunchConfig(
                workDir,
                watchDir,
                port,
                bundleId != null ? bundleId : "dev.kairo.ios.app",
                simDevice != null ? simDevice : "booted",
                !hasFlag(args, "--no-launch"),
                hasFlag(args, "--dry-run")
        );
        return new IosDevCommand().execute(config, out, err);
    }

    private static int handleXcframework(String[] args, Path workDir, PrintStream out, PrintStream err) {
        String outStr = resolveOptionValue(args, "--out");
        String skiaStr = resolveOptionValue(args, "--skia-dir");
        XcframeworkCommand.PackConfig config = new XcframeworkCommand.PackConfig(
                workDir,
                outStr != null ? Path.of(outStr).toAbsolutePath().normalize() : null,
                skiaStr != null ? Path.of(skiaStr).toAbsolutePath().normalize() : null,
                hasFlag(args, "--dry-run")
        );
        return new XcframeworkCommand().execute(config, out, err);
    }

    private static int handleStarters(PrintStream out) {
        out.println("Available Kairo Starter Templates:");
        for (ProjectScaffolder.StarterTemplate t : ProjectScaffolder.StarterTemplate.values()) {
            out.println("  - " + t.id() + ": " + t.description());
        }
        out.println("Usage: kairo create <project-name> --template <basic|dashboard|tabs> [--package <pkg>]");
        return 0;
    }

    private static int handleCreate(String[] args, Path parentDir, PrintStream out, PrintStream err)
            throws IOException {
        if (args.length < 2 || args[1].startsWith("--")) {
            err.println("Usage: kairo create <project-name> [--dir <parent>] [--package <pkg>] [--template <basic|dashboard|tabs>]");
            return 1;
        }
        String name = args[1];
        String pkg = resolveOptionValue(args, "--package");
        String templateRaw = resolveOptionValue(args, "--template");
        if (templateRaw == null) {
            templateRaw = resolveOptionValue(args, "--starter");
        }
        ProjectScaffolder.StarterTemplate template = ProjectScaffolder.StarterTemplate.fromCli(templateRaw);
        ProjectScaffolder.ScaffoldResult result = new ProjectScaffolder().create(name, parentDir, pkg, template);
        out.println("Created Kairo v1 project (" + result.template().id() + ") at: " + result.projectRoot());
        out.println("Files generated: " + result.createdFiles().size());
        out.println("Next steps:");
        out.println("  1. kairo inspect " + result.projectRoot());
        if (result.template() != ProjectScaffolder.StarterTemplate.BASIC) {
            out.println("  2. kairo web --dir " + result.projectRoot() + " --port 3030");
        }
        out.println("  3. kairo test --dir " + result.projectRoot());
        return 0;
    }

    private static int handleDoctor(Path projectDir, PrintStream out) {
        DoctorChecker.DoctorReport report = new DoctorChecker().run(projectDir);
        for (DoctorChecker.CheckResult check : report.checks()) {
            String tag = check.ok() ? "[OK]   " : "[WARN] ";
            out.println(tag + check.label() + ": " + check.detail());
        }
        return 0;
    }

    private static int handleInspect(String[] args, Path defaultDir, PrintStream out, PrintStream err)
            throws IOException {
        Path target = defaultDir;
        if (args.length >= 2 && !args[1].startsWith("--")) {
            target = Path.of(args[1]).toAbsolutePath().normalize();
        }
        boolean json = hasFlag(args, "--json") || "json".equalsIgnoreCase(resolveOptionValue(args, "--format"));
        ProjectInspector.InspectionReport report = new ProjectInspector().inspectProject(target);
        if (json) {
            out.println(ProjectInspector.formatJson(report));
        } else {
            out.println("Inspected XML=" + report.xmlFilesChecked()
                    + ", KCSS=" + report.styleFilesChecked()
                    + ", Diagnostics=" + report.diagnostics().size());
            for (Diagnostic d : report.diagnostics()) {
                (d.severity() == Diagnostic.Severity.ERROR ? err : out).println("  " + d);
            }
        }
        return report.hasErrors() ? 1 : 0;
    }

    private static boolean hasFlag(String[] args, String flag) {
        for (String arg : args) {
            if (flag.equals(arg)) {
                return true;
            }
        }
        return false;
    }

    private static String resolveOptionValue(String[] args, String flag) {
        for (int i = 0; i < args.length - 1; i++) {
            if (flag.equals(args[i])) {
                return args[i + 1];
            }
        }
        return null;
    }

    private static Path resolveOptionPath(String[] args, String flag, Path fallback) {
        String raw = resolveOptionValue(args, flag);
        return raw != null ? Path.of(raw).toAbsolutePath().normalize() : fallback;
    }

    private static int handleWeb(String[] args, Path workDir, PrintStream out, PrintStream err) {
        String portStr = resolveOptionValue(args, "--port");
        int port = portStr != null ? Integer.parseInt(portStr) : 3030;
        Path resolvedRoot = resolveWebResourceRoot(workDir);
        out.println("[KairoCLI] Starting Kairo Web Server...");
        out.println("[KairoCLI]   port=" + port + ", workDir=" + resolvedRoot + " (exists=" + java.nio.file.Files.isDirectory(resolvedRoot) + ")");
        out.println("[KairoCLI]   routes.xml exists: direct="
                + java.nio.file.Files.isRegularFile(resolvedRoot.resolve("routes.xml"))
                + ", nested=" + java.nio.file.Files.isRegularFile(resolvedRoot.resolve("kairo/routes.xml")));
        try {
            dev.kairo.resources.ResourceManager.Loader diskLoader = normalizedPath -> {
                try {
                    java.nio.file.Path target = resolvedRoot.resolve(normalizedPath).normalize();
                    if (java.nio.file.Files.exists(target) && java.nio.file.Files.isRegularFile(target)) {
                        byte[] bytes = java.nio.file.Files.readAllBytes(target);
                        return java.util.Optional.of(new dev.kairo.resources.ResourceManager.LocalResource(normalizedPath, bytes, null));
                    }
                    java.nio.file.Path prefixed = resolvedRoot.resolve("kairo/" + normalizedPath).normalize();
                    if (java.nio.file.Files.exists(prefixed) && java.nio.file.Files.isRegularFile(prefixed)) {
                        byte[] bytes = java.nio.file.Files.readAllBytes(prefixed);
                        return java.util.Optional.of(new dev.kairo.resources.ResourceManager.LocalResource(normalizedPath, bytes, null));
                    }
                } catch (Exception ex) {
                    err.println("[KairoCLI] [WARN] Disk resource read failed for '" + normalizedPath + "': " + ex.getMessage());
                    ex.printStackTrace(err);
                }
                return java.util.Optional.empty();
            };
            dev.kairo.resources.ResourceManager rm = new dev.kairo.resources.ResourceManager(diskLoader);
            dev.kairo.platform.web.KairoWebServer server = new dev.kairo.platform.web.KairoWebServer(port, rm);
            boolean watch = !hasFlag(args, "--no-watch");
            if (watch) {
                server.enableHotReload(resolvedRoot);
            }
            server.start();
            out.println("Kairo Web Server started at http://localhost:" + port + " (project dir: " + resolvedRoot
                    + ", hotReload=" + watch + ")");
            out.println("Press Ctrl+C to stop.");
            Thread.currentThread().join();
            return 0;
        } catch (Throwable ex) {
            err.println("Failed to start Kairo Web Server: " + ex.getMessage());
            ex.printStackTrace(err);
            return 1;
        }
    }

    static Path resolveWebResourceRoot(Path rawDir) {
        if (rawDir == null) {
            return Path.of(".").toAbsolutePath().normalize();
        }
        Path normalized = rawDir.toAbsolutePath().normalize();
        if (java.nio.file.Files.isRegularFile(normalized.resolve("routes.xml"))
                || java.nio.file.Files.isRegularFile(normalized.resolve("kairo/routes.xml"))) {
            return normalized;
        }
        return dev.kairo.runtime.dev.KairoDevBridgeServer.resolveWatchRoot(normalized);
    }

    private static void printHelp(PrintStream out) {
        out.println("""
                Kairo CLI v0.1 (Declarative Java UI for Android, iOS, Windows & Web)
                Commands:
                  kairo create <name> [--template <id>] [--dir <dir>]     Create starter project (basic | dashboard | tabs)
                  kairo starters                                          List official starter templates
                  kairo doctor [--dir <dir>]                              Verify Java 17+, Gradle, SDKs, Extensions & ArchGuard
                  kairo inspect [dir] [--json]                            Validate XML, Routes, Charts & .kcss diagnostics
                  kairo web [--dir <dir>] [--port <port>] [--no-watch]    Start Kairo Web Server (JVM 17 + WebSocket)
                  kairo windows [--dir <dir>] [--title <t>]               Launch Windows native desktop host (Win32/Direct2D)
                  kairo windows-dev [--dir <dir>]                         Launch Windows desktop host with live hot-reload
                  kairo msix [--dir <dir>] [--arch x64|arm64] [--dry-run] Package MSIX installer for Windows
                  kairo ios-dev [--dir <dir>] [--port <port>] [--dry-run] Live XML/KCSS overlay bridge for iOS 16+ simulator
                  kairo xcframework [--dir <dir>] [--out <d>] [--dry-run] Package KairoIos.xcframework (arm64 device + sim)
                  kairo android-dev [--dir <dir>] [--port <port>]         Live hot-reload bridge over adb reverse
                  kairo apk [--dir <dir>] [--release]                     Package Android APK cleanly (no Android Studio)
                  kairo build | run | clean | test [--dir <dir>]          Gradle project lifecycle commands
                  kairo extension <create|inspect|install|list|remove>    Manage dynamic Kairo extensions
                """);
    }
}
