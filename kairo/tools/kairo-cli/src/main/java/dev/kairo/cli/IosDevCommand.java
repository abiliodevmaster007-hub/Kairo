package dev.kairo.cli;

import dev.kairo.runtime.dev.DevBridgeProtocol;
import dev.kairo.runtime.dev.KairoDevBridgeServer;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Path;
import java.util.List;

/**
 * CLI orchestrator for {@code kairo ios-dev}: starts a loopback WebSocket overlay server
 * ({@link KairoDevBridgeServer}) with a per-session authentication token so debug iOS 16+
 * simulator/device builds reload XML, {@code .kcss}, i18n, and asset changes live without
 * violating iOS W^X code-signing rules.
 */
public final class IosDevCommand {
    public record LaunchConfig(
            Path projectDir,
            Path watchDir,
            int port,
            String bundleId,
            String simulatorDevice,
            boolean launchSimulator,
            boolean dryRun
    ) {}

    public int execute(LaunchConfig config, PrintStream out, PrintStream err) {
        String sessionToken = DevBridgeProtocol.generateSessionToken();
        if (config.dryRun()) {
            out.println("[KairoCLI] (dry-run) iOS 16+ Live Overlay Bridge");
            out.println("  watchDir: " + config.watchDir());
            out.println("  port: " + config.port());
            out.println("  bundleId: " + config.bundleId());
            out.println("  simulator: " + config.simulatorDevice());
            out.println("  simctl: " + String.join(" ", buildSimctlLaunchCommand(
                    config.simulatorDevice(), config.bundleId(), config.port(), sessionToken)));
            return 0;
        }

        try (KairoDevBridgeServer server = new KairoDevBridgeServer(config.watchDir(), config.port(), sessionToken)) {
            server.addClientConnectedListener(remote ->
                    out.println("[KairoCLI] iOS debug client authenticated and connected (" + remote + ")"));
            server.addReloadResultListener(result -> {
                if (result.applied()) {
                    out.println("[IOS-HOT-RELOAD] [OK] " + result.targetPath());
                } else {
                    err.println("[IOS-HOT-RELOAD] [ERR] " + result.targetPath() + ": " + result.errorMessage());
                }
            });

            server.start();
            int actualPort = server.port();
            out.println("[KairoCLI] iOS Live Overlay Bridge listening on 127.0.0.1:" + actualPort);
            out.println("[KairoCLI] Watching declarative resources: " + server.watchDir());
            out.println("[KairoCLI] Note: XML/KCSS/asset changes reload live; Java edits trigger AOT rebuild.");

            if (config.launchSimulator() && isMacOs()) {
                List<String> simCmd = buildSimctlLaunchCommand(
                        config.simulatorDevice(), config.bundleId(), actualPort, sessionToken);
                try {
                    Process proc = new ProcessBuilder(simCmd).inheritIO().start();
                    int code = proc.waitFor();
                    if (code != 0) {
                        err.println("[KairoCLI] Warning: xcrun simctl launch exited with code " + code);
                    }
                } catch (IOException | InterruptedException ex) {
                    if (ex instanceof InterruptedException) {
                        Thread.currentThread().interrupt();
                    }
                    err.println("[KairoCLI] Warning: Could not launch iOS Simulator: " + ex.getMessage());
                }
            } else if (config.launchSimulator()) {
                out.println("[KairoCLI] Non-macOS host detected; simulator launch skipped. Connect debug client to ws://127.0.0.1:"
                        + actualPort + DevBridgeProtocol.WS_PATH);
            }

            out.println("Press Ctrl+C to stop kairo ios-dev.");
            try {
                Thread.currentThread().join();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
            }
            return 0;
        } catch (IOException ex) {
            err.println("[KairoCLI] Failed to start iOS dev bridge: " + ex.getMessage());
            return 1;
        }
    }

    static List<String> buildSimctlLaunchCommand(String device, String bundleId, int port, String token) {
        return List.of(
                "xcrun", "simctl", "launch",
                device != null && !device.trim().isEmpty() ? device.trim() : "booted",
                bundleId != null && !bundleId.trim().isEmpty() ? bundleId.trim() : "dev.kairo.ios.app",
                "--kairo-dev-enabled",
                "--kairo-dev-port", String.valueOf(port),
                "--kairo-dev-token", token
        );
    }

    private static boolean isMacOs() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
    }
}
