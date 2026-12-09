package dev.kairo.cli;

import dev.kairo.platform.windows.KairoWindowsApplication;
import dev.kairo.renderer.windows.WindowsNativeEngine;

import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * CLI orchestrator for {@code kairo windows} and {@code kairo windows-dev}.
 * Resolves native C++ Direct2D/DirectWrite DLL when built, mounts the project via
 * {@link KairoWindowsApplication}, and enables live XML/KCSS hot-reload in dev mode.
 */
public final class WindowsRunnerCommand {
    public record LaunchConfig(
            Path workDir,
            String title,
            int widthDip,
            int heightDip,
            boolean watch,
            boolean headlessOffscreen,
            boolean dryRun,
            Path explicitNativeLib
    ) {}

    public int execute(LaunchConfig config, PrintStream out, PrintStream err) {
        Path normalized = config.workDir().toAbsolutePath().normalize();
        Path nativeLib = resolveNativeLibrary(normalized, config.explicitNativeLib());
        if (nativeLib != null) {
            System.setProperty("kairo.windows.nativeLib", nativeLib.toString());
        }

        out.println("[KairoCLI] Kairo Windows Desktop ("
                + (config.watch() ? "live hot-reload ON" : "static bundle")
                + ", nativeD2D=" + (nativeLib != null ? nativeLib : "headless-fallback") + ")");
        out.println("[KairoCLI]   projectDir=" + normalized
                + ", size=" + config.widthDip() + "x" + config.heightDip());

        if (config.dryRun()) {
            return 0;
        }

        try {
            KairoWindowsApplication.WindowOptions opts = new KairoWindowsApplication.WindowOptions(
                    config.title(),
                    config.widthDip(),
                    config.heightDip(),
                    normalized,
                    config.watch(),
                    config.headlessOffscreen(),
                    !config.headlessOffscreen() || WindowsNativeEngine.isNativeLibraryLoaded(),
                    "kairo-cli-windows"
            );
            try (KairoWindowsApplication.RunningApp app = KairoWindowsApplication.launch(opts)) {
                out.println("[KairoCLI] Mounted routes (" + app.routesPath() + ") via "
                        + app.host().renderer().capabilities().backendName());
                if (app.host().renderer().isNativeAccelerated()) {
                    return app.runEventLoop();
                }
                if (config.watch()) {
                    out.println("[KairoCLI] Native DLL (kairo_render_win.dll) not loaded on this host; "
                            + "running headless watch verification (Ctrl+C to stop).");
                    Thread.currentThread().join();
                }
                return 0;
            }
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return 0;
        } catch (Exception ex) {
            err.println("Failed to launch Kairo Windows host: " + ex.getMessage());
            return 1;
        }
    }

    public static Path resolveNativeLibrary(Path projectDir, Path explicitPath) {
        if (explicitPath != null && Files.isRegularFile(explicitPath)) {
            return explicitPath.toAbsolutePath().normalize();
        }
        List<Path> candidates = List.of(
                projectDir.resolve("native/x64/kairo_render_win.dll"),
                projectDir.resolve("libraries/kairo-renderer-windows/build/cmake/x64/Release/kairo_render_win.dll"),
                projectDir.resolve("libraries/kairo-renderer-windows/build/cmake/arm64/Release/kairo_render_win.dll"),
                projectDir.resolve("kairo/libraries/kairo-renderer-windows/build/cmake/x64/Release/kairo_render_win.dll"),
                projectDir.resolve("build/windows/kairo_render_win.dll")
        );
        for (Path candidate : candidates) {
            if (Files.isRegularFile(candidate)) {
                return candidate.toAbsolutePath().normalize();
            }
        }
        return null;
    }
}
