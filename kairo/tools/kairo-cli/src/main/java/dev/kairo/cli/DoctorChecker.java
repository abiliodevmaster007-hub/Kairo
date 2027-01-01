package dev.kairo.cli;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Verifies local toolchain readiness (Java 17+, Gradle Wrapper, Android SDK) and
 * checks neutral Java sources against forbidden platform toolkit imports.
 */
public final class DoctorChecker {
    public record CheckResult(String label, boolean ok, String detail) {}

    public record DoctorReport(List<CheckResult> checks) {
        public boolean isHealthy() {
            return checks.stream().allMatch(CheckResult::ok);
        }
    }

    public DoctorReport run(Path projectDir) {
        List<CheckResult> checks = new ArrayList<>();

        int javaFeature = Runtime.version().feature();
        checks.add(new CheckResult(
                "Java Runtime",
                javaFeature >= 17,
                System.getProperty("java.version") + " (baseline: 17+)"
        ));

        boolean hasGradlew = Files.exists(projectDir.resolve("gradlew"))
                || Files.exists(projectDir.resolve("gradlew.bat"));
        checks.add(new CheckResult(
                "Gradle Wrapper",
                hasGradlew,
                hasGradlew ? "gradlew found in " + projectDir.getFileName() : "missing gradlew in " + projectDir
        ));

        String androidSdk = System.getenv("ANDROID_HOME");
        if (androidSdk == null || androidSdk.isBlank()) {
            androidSdk = System.getenv("ANDROID_SDK_ROOT");
        }
        boolean hasSdk = androidSdk != null && !androidSdk.isBlank() && Files.isDirectory(Path.of(androidSdk));
        checks.add(new CheckResult(
                "Android SDK",
                hasSdk,
                hasSdk ? androidSdk : "Set ANDROID_HOME or ANDROID_SDK_ROOT for APK packaging"
        ));

        if (hasSdk) {
            Path sdkPath = Path.of(androidSdk);
            boolean hasPlatform = Files.isDirectory(sdkPath.resolve("platforms/android-35"));
            boolean hasBuildTools = Files.isDirectory(sdkPath.resolve("build-tools"));
            boolean hasNdk = Files.isDirectory(sdkPath.resolve("ndk"));
            checks.add(new CheckResult(
                    "Android APK Toolchain",
                    hasPlatform && hasBuildTools && hasNdk,
                    "platform-35=" + hasPlatform + ", build-tools=" + hasBuildTools + ", ndk=" + hasNdk
            ));
        }

        boolean hasJlink = Files.isRegularFile(Path.of(
                System.getProperty("java.home", ""), "bin",
                isWindowsHost() ? "jlink.exe" : "jlink"));
        if (isWindowsHost()) {
            boolean hasCmake = isCommandOnPath("cmake.exe") || isCommandOnPath("cmake");
            boolean hasMakeAppx = isCommandOnPath("MakeAppx.exe") || isMakeAppxInSdk();
            checks.add(new CheckResult(
                    "Windows D2D/MSIX Toolchain",
                    hasCmake && hasJlink && hasMakeAppx,
                    "cmake=" + hasCmake + ", jlink=" + hasJlink + ", MakeAppx=" + hasMakeAppx
            ));
        } else {
            checks.add(new CheckResult(
                    "Windows D2D/MSIX Toolchain",
                    true,
                    "jlink=" + hasJlink + " (native Win32/Direct2D C++ & MakeAppx run on Windows 10/11)"
            ));
        }

        if (isMacHost()) {
            boolean hasXcode = isCommandOnPath("xcodebuild");
            boolean hasXcrun = isCommandOnPath("xcrun");
            boolean hasNativeImage = isCommandOnPath("native-image");
            checks.add(new CheckResult(
                    "iOS 16+ Metal/Gluon Toolchain",
                    hasXcode && hasXcrun,
                    "xcodebuild=" + hasXcode + ", xcrun=" + hasXcrun + ", native-image=" + hasNativeImage
            ));
        } else {
            checks.add(new CheckResult(
                    "iOS 16+ Metal/Gluon Toolchain",
                    true,
                    "Native Metal/Skia XCFramework & Gluon Substrate iOS builds require macOS + Xcode (iOS 16+ SDK)"
            ));
        }

        List<String> boundaryViolations = scanNeutralImports(projectDir);
        checks.add(new CheckResult(
                "Neutral Architecture Guard",
                boundaryViolations.isEmpty(),
                boundaryViolations.isEmpty()
                        ? "Zero forbidden platform imports in neutral sources"
                        : "Violations: " + String.join(", ", boundaryViolations)
        ));

        dev.kairo.extension.runtime.ExtensionManager extManager = new dev.kairo.extension.runtime.ExtensionManager(
                new dev.kairo.components.api.ComponentRegistry(),
                new dev.kairo.core.CapabilityRegistry()
        );
        int extCount = 0;
        try {
            extCount = extManager.discoverClasspath().size();
        } catch (RuntimeException ignored) {
            // Optional extension discovery check
        }
        checks.add(new CheckResult(
                "Kairo Extensions",
                true,
                extCount > 0 ? extCount + " classpath extension(s) discovered (Charts ready)" : "none discovered"
        ));

        boolean hasNode = isCommandOnPath(isWindowsHost() ? "node.exe" : "node");
        checks.add(new CheckResult(
                "Browser E2E (Node/Playwright)",
                true,
                hasNode ? "node detected on PATH (ready for tests/web-tests/e2e)" : "node not found on PATH (optional for browser E2E)"
        ));

        return new DoctorReport(checks);
    }

    private static boolean isWindowsHost() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("win");
    }

    private static boolean isMacHost() {
        return System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
    }

    private static boolean isCommandOnPath(String executable) {
        String pathEnv = System.getenv("PATH");
        if (pathEnv == null || pathEnv.isBlank()) {
            return false;
        }
        String sep = java.io.File.pathSeparator;
        for (String dir : pathEnv.split(java.util.regex.Pattern.quote(sep))) {
            if (!dir.isBlank() && Files.isRegularFile(Path.of(dir.trim(), executable))) {
                return true;
            }
        }
        return false;
    }

    private static boolean isMakeAppxInSdk() {
        Path kitsBin = Path.of("C:/Program Files (x86)/Windows Kits/10/bin");
        if (!Files.isDirectory(kitsBin)) {
            return false;
        }
        try (Stream<Path> walk = Files.walk(kitsBin, 3)) {
            return walk.anyMatch(p -> "MakeAppx.exe".equalsIgnoreCase(p.getFileName().toString()));
        } catch (IOException ignored) {
            return false;
        }
    }

    static List<String> scanNeutralImports(Path projectDir) {
        Path srcDir = projectDir.resolve("src");
        Path librariesDir = projectDir.resolve("libraries");
        List<String> violations = new ArrayList<>();

        scanDirectory(librariesDir, violations);
        if (Files.isDirectory(srcDir)) {
            scanDirectory(srcDir, violations);
        }
        return violations;
    }

    private static void scanDirectory(Path root, List<String> violations) {
        if (!Files.isDirectory(root)) return;
        try (Stream<Path> walk = Files.walk(root)) {
            walk.filter(p -> p.toString().endsWith(".java")).forEach(file -> {
                String pathStr = file.toString().replace('\\', '/');
                if (pathStr.contains("renderer-android")
                        || pathStr.contains("platform-android")
                        || pathStr.contains("/android/")
                        || pathStr.contains("renderer-windows")
                        || pathStr.contains("platform-windows")
                        || pathStr.contains("/windows/")
                        || pathStr.contains("renderer-ios")
                        || pathStr.contains("platform-ios")
                        || pathStr.contains("/ios/")) {
                    return;
                }
                try {
                    String content = Files.readString(file, StandardCharsets.UTF_8);
                    for (String line : content.split("\n")) {
                        String trimmed = line.trim();
                        if (trimmed.startsWith("import android.")
                                || trimmed.startsWith("import androidx.")
                                || trimmed.startsWith("import javafx.")
                                || trimmed.startsWith("import javax.swing.")
                                || trimmed.startsWith("import java.awt.")
                                || trimmed.startsWith("import org.lwjgl.")
                                || trimmed.startsWith("import org.jetbrains.skija.")
                                || trimmed.startsWith("import org.reflections.")) {
                            violations.add(root.relativize(file) + " -> " + trimmed);
                        }
                    }
                } catch (IOException ignored) {}
            });
        } catch (IOException ignored) {}
    }
}
