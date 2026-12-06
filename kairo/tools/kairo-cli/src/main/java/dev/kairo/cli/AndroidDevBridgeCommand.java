package dev.kairo.cli;

import dev.kairo.runtime.dev.DevBridgeProtocol;
import dev.kairo.runtime.dev.KairoDevBridgeServer;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * CLI orchestrator for {@code kairo android-dev}: starts a loopback WebSocket dev server,
 * configures {@code adb reverse}, generates an ephemeral per-session token, and launches
 * the debug Android Activity with hot-reload session extras.
 */
public final class AndroidDevBridgeCommand {
    private static final Pattern APP_ID_PATTERN =
            Pattern.compile("applicationId\\s*[=:]?\\s*[\"']([^\"']+)[\"']");

    public record LaunchConfig(
            Path projectDir,
            Path watchDir,
            int port,
            String applicationId,
            String activityClass,
            String adbExecutable,
            boolean useAdb,
            boolean launchActivity
    ) {}

    public int execute(LaunchConfig config, PrintStream out, PrintStream err) {
        String sessionToken = DevBridgeProtocol.generateSessionToken();
        try (KairoDevBridgeServer server = new KairoDevBridgeServer(config.watchDir(), config.port(), sessionToken)) {
            server.addClientConnectedListener(remote ->
                    out.println("[KairoCLI] Android debug client authenticated and connected (" + remote + ")"));
            server.addReloadResultListener(result -> {
                if (result.applied()) {
                    out.println("[HOT-RELOAD] [OK] " + result.targetPath());
                } else {
                    err.println("[HOT-RELOAD] [ERR] " + result.targetPath() + ": " + result.errorMessage());
                }
            });

            server.start();
            int actualPort = server.port();
            out.println("[KairoCLI] Android Hot-Reload Dev Bridge listening on 127.0.0.1:" + actualPort);
            out.println("[KairoCLI] Watching declarative resources: " + server.watchDir());

            Thread shutdownHook = new Thread(() -> {
                server.stop();
                if (config.useAdb()) {
                    runQuiet(buildAdbReverseRemoveCommand(config.adbExecutable(), actualPort));
                }
            }, "kairo-android-dev-shutdown");
            Runtime.getRuntime().addShutdownHook(shutdownHook);

            if (config.useAdb()) {
                List<String> reverseCmd = buildAdbReverseCommand(config.adbExecutable(), actualPort);
                int revCode = runAdbCommand(reverseCmd, err);
                if (revCode != 0) {
                    err.println("[KairoCLI] Warning: 'adb reverse' returned exit code " + revCode
                            + ". Ensure an emulator or USB-debugging device is connected.");
                } else {
                    out.println("[KairoCLI] adb reverse tcp:" + actualPort + " -> tcp:" + actualPort + " configured.");
                }

                if (config.launchActivity()) {
                    List<String> launchCmd = buildAdbLaunchCommand(
                            config.adbExecutable(),
                            config.applicationId(),
                            config.activityClass(),
                            actualPort,
                            sessionToken
                    );
                    int amCode = runAdbCommand(launchCmd, err);
                    if (amCode != 0) {
                        err.println("[KairoCLI] Warning: Failed to launch Android Activity (" + config.applicationId()
                                + "/" + config.activityClass() + ", exit=" + amCode + ").");
                    } else {
                        out.println("[KairoCLI] Launched debug Activity " + config.applicationId()
                                + "/" + config.activityClass() + " with per-session auth token.");
                    }
                }
            } else {
                out.println("[KairoCLI] --no-adb active: configure tunnel manually (adb reverse tcp:"
                        + actualPort + " tcp:" + actualPort + ").");
            }

            out.println("Press Ctrl+C to stop Android hot reload.");
            try {
                Thread.currentThread().join();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return 0;
        } catch (IOException ex) {
            err.println("Failed to start Android Dev Bridge: " + ex.getMessage());
            return 1;
        }
    }

    public static List<String> buildAdbReverseCommand(String adbBin, int port) {
        return List.of(adbBin, "reverse", "tcp:" + port, "tcp:" + port);
    }

    public static List<String> buildAdbReverseRemoveCommand(String adbBin, int port) {
        return List.of(adbBin, "reverse", "--remove", "tcp:" + port);
    }

    public static List<String> buildAdbLaunchCommand(
            String adbBin,
            String applicationId,
            String activityClass,
            int port,
            String sessionToken) {
        String component = applicationId + "/" + activityClass;
        return List.of(
                adbBin,
                "shell",
                "am",
                "start",
                "-S",
                "-n",
                component,
                "--ez",
                DevBridgeProtocol.INTENT_EXTRA_ENABLED,
                "true",
                "--es",
                DevBridgeProtocol.INTENT_EXTRA_HOST,
                "127.0.0.1",
                "--ei",
                DevBridgeProtocol.INTENT_EXTRA_PORT,
                Integer.toString(port),
                "--es",
                DevBridgeProtocol.INTENT_EXTRA_TOKEN,
                sessionToken
        );
    }

    public static String resolveApplicationId(Path projectDir) {
        Path normalized = projectDir.toAbsolutePath().normalize();
        List<Path> candidates = List.of(
                normalized.resolve("build.gradle.kts"),
                normalized.resolve("packaging/kairo-android-apk/build.gradle.kts"),
                normalized.resolve("kairo/packaging/kairo-android-apk/build.gradle.kts")
        );
        for (Path buildScript : candidates) {
            if (Files.isRegularFile(buildScript)) {
                try {
                    String content = Files.readString(buildScript, StandardCharsets.UTF_8);
                    Matcher matcher = APP_ID_PATTERN.matcher(content);
                    if (matcher.find()) {
                        return matcher.group(1).trim();
                    }
                } catch (IOException ignored) {
                    // Fall through to next candidate
                }
            }
        }
        return "dev.kairo.android.shell";
    }

    public static String resolveAdbExecutable(String explicitPath) {
        if (explicitPath != null && !explicitPath.isBlank()) {
            return explicitPath.trim();
        }
        boolean windows = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
        String exeName = windows ? "adb.exe" : "adb";
        for (String envVar : List.of("ANDROID_HOME", "ANDROID_SDK_ROOT")) {
            String sdk = System.getenv(envVar);
            if (sdk != null && !sdk.isBlank()) {
                Path candidate = Path.of(sdk, "platform-tools", exeName);
                if (Files.isRegularFile(candidate)) {
                    return candidate.toAbsolutePath().normalize().toString();
                }
            }
        }
        return "adb";
    }

    private static int runAdbCommand(List<String> cmd, PrintStream err) {
        try {
            Process process = new ProcessBuilder(cmd)
                    .redirectErrorStream(true)
                    .start();
            process.getInputStream().readAllBytes();
            return process.waitFor();
        } catch (IOException ex) {
            err.println("[KairoCLI] ADB invocation error: " + ex.getMessage());
            return 1;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return 1;
        }
    }

    private static void runQuiet(List<String> cmd) {
        try {
            Process p = new ProcessBuilder(cmd).start();
            p.waitFor();
        } catch (Exception ignored) {
            // Best-effort cleanup on JVM shutdown
        }
    }
}
