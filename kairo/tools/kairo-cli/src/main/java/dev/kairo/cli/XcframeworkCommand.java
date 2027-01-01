package dev.kairo.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Locale;

/**
 * CLI orchestrator for {@code kairo xcframework}: packages Kairo iOS 16+ Metal/Skia bridge
 * slices ({@code ios-arm64} and {@code ios-arm64-simulator}) into {@code KairoIos.xcframework}.
 */
public final class XcframeworkCommand {
    public record PackConfig(
            Path projectDir,
            Path outputDir,
            Path skiaIosDir,
            boolean dryRun
    ) {}

    public int execute(PackConfig config, PrintStream out, PrintStream err) {
        Path normalized = config.projectDir().toAbsolutePath().normalize();
        Path script = resolvePackScript(normalized);
        Path outDir = config.outputDir() != null
                ? config.outputDir().toAbsolutePath().normalize()
                : normalized.resolve("build/ios");

        List<String> cmd = List.of("bash", script.toString(), outDir.toString());
        if (config.dryRun()) {
            out.println("[KairoCLI] (dry-run) XCFramework Packaging Plan");
            out.println("  script: " + script);
            out.println("  outputDir: " + outDir);
            out.println("  skiaIosDir: " + (config.skiaIosDir() != null ? config.skiaIosDir() : "(none - Metal surface bridge only)"));
            out.println("  command: " + String.join(" ", cmd));
            return 0;
        }

        boolean isMac = System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("mac");
        if (!isMac) {
            err.println("[KairoCLI] ERROR: Building KairoIos.xcframework requires macOS with Xcode (iOS 16+ SDK). Run with --dry-run to inspect the plan.");
            return 1;
        }
        if (!Files.isRegularFile(script)) {
            err.println("[KairoCLI] ERROR: Missing packaging script at " + script);
            return 1;
        }
        try {
            ProcessBuilder pb = new ProcessBuilder(cmd).inheritIO();
            if (config.skiaIosDir() != null) {
                pb.environment().put("SKIA_IOS_DIR", config.skiaIosDir().toAbsolutePath().normalize().toString());
            }
            int code = pb.start().waitFor();
            return code;
        } catch (IOException | InterruptedException ex) {
            if (ex instanceof InterruptedException) {
                Thread.currentThread().interrupt();
            }
            err.println("[KairoCLI] Failed to package XCFramework: " + ex.getMessage());
            return 1;
        }
    }

    private static Path resolvePackScript(Path startDir) {
        Path cursor = startDir;
        while (cursor != null) {
            Path candidate = cursor.resolve("libraries/kairo-platform-ios/src/main/native/scripts/build_xcframework.sh");
            if (Files.isRegularFile(candidate)) {
                return candidate;
            }
            Path nested = cursor.resolve("kairo/libraries/kairo-platform-ios/src/main/native/scripts/build_xcframework.sh");
            if (Files.isRegularFile(nested)) {
                return nested;
            }
            cursor = cursor.getParent();
        }
        return startDir.resolve("libraries/kairo-platform-ios/src/main/native/scripts/build_xcframework.sh");
    }
}
