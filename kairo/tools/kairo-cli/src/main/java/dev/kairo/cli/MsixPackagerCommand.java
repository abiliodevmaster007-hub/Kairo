package dev.kairo.cli;

import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.stream.Stream;

/**
 * CLI orchestrator for {@code kairo msix}: resolves CMake x64/ARM64 native build,
 * minimal JDK 17 {@code jlink} runtime, {@code AppxManifest.xml} generation, and
 * Windows SDK {@code MakeAppx.exe} / {@code signtool.exe} MSIX packaging.
 */
public final class MsixPackagerCommand {
    public record MsixConfig(
            Path projectDir,
            String arch,
            String identityName,
            String publisher,
            String publisherDisplayName,
            String displayName,
            String version,
            Path certPfx,
            boolean dryRun,
            boolean skipNative
    ) {
        public static MsixConfig defaults(Path projectDir) {
            return new MsixConfig(
                    projectDir,
                    "x64",
                    "dev.kairo.DesktopApp",
                    "CN=Kairo",
                    "Kairo",
                    "Kairo Desktop",
                    "0.1.0.0",
                    null,
                    false,
                    false
            );
        }
    }

    public record MsixPlan(
            Path kairoRoot,
            Path cppSourceDir,
            Path cmakeBuildDir,
            Path stagingDir,
            Path outputMsix,
            String arch,
            String cmakeArch,
            String renderedManifest,
            List<List<String>> commands
    ) {}

    public MsixPlan resolvePlan(MsixConfig config) throws IOException {
        Path normalized = config.projectDir().toAbsolutePath().normalize();
        Path kairoRoot = resolveKairoRoot(normalized);
        String normalizedArch = normalizeArch(config.arch());
        String cmakeArch = "arm64".equals(normalizedArch) ? "ARM64" : "x64";

        Path cppSourceDir = kairoRoot.resolve("libraries/kairo-renderer-windows/src/main/cpp");
        Path cmakeBuildDir = kairoRoot.resolve("libraries/kairo-renderer-windows/build/cmake/" + normalizedArch);
        Path stagingDir = normalized.resolve("build/msix/" + normalizedArch + "/staging");
        Path outputMsix = normalized.resolve("build/msix/" + normalizedArch + "/KairoDesktop-" + normalizedArch + ".msix");

        String manifest = renderManifest(kairoRoot, config, normalizedArch);
        List<List<String>> commands = new ArrayList<>();

        if (!config.skipNative()) {
            commands.add(List.of(
                    "cmake", "-S", cppSourceDir.toString(), "-B", cmakeBuildDir.toString(), "-A", cmakeArch
            ));
            commands.add(List.of(
                    "cmake", "--build", cmakeBuildDir.toString(), "--config", "Release"
            ));
        }

        commands.add(List.of(
                resolveJlinkExecutable(),
                "--add-modules", "java.base,java.logging,java.xml,java.desktop",
                "--strip-debug",
                "--no-header-files",
                "--no-man-pages",
                "--compress=2",
                "--output", stagingDir.resolve("runtime").toString()
        ));

        commands.add(List.of(
                resolveSdkTool("MakeAppx.exe"), "pack", "/o",
                "/d", stagingDir.toString(),
                "/p", outputMsix.toString()
        ));

        if (config.certPfx() != null) {
            commands.add(List.of(
                    resolveSdkTool("signtool.exe"), "sign", "/fd", "SHA256",
                    "/f", config.certPfx().toAbsolutePath().normalize().toString(),
                    outputMsix.toString()
            ));
        }

        return new MsixPlan(
                kairoRoot,
                cppSourceDir,
                cmakeBuildDir,
                stagingDir,
                outputMsix,
                normalizedArch,
                cmakeArch,
                manifest,
                List.copyOf(commands)
        );
    }

    public int execute(MsixConfig config, PrintStream out, PrintStream err) {
        try {
            MsixPlan plan = resolvePlan(config);
            out.println("[KairoMSIX] Target architecture: " + plan.arch() + " (CMake " + plan.cmakeArch() + ")");
            out.println("[KairoMSIX] Staging dir: " + plan.stagingDir());
            out.println("[KairoMSIX] Output MSIX: " + plan.outputMsix());

            if (config.dryRun()) {
                Files.createDirectories(plan.stagingDir());
                Files.writeString(plan.stagingDir().resolve("AppxManifest.xml"), plan.renderedManifest(), StandardCharsets.UTF_8);
                for (List<String> cmd : plan.commands()) {
                    out.println("  [DRY-RUN] " + String.join(" ", cmd));
                }
                return 0;
            }

            if (!isWindowsOs()) {
                err.println("MSIX packaging requires Windows 10/11 (MSVC, CMake, Windows SDK MakeAppx.exe). "
                        + "Use --dry-run on Linux/macOS to inspect and stage AppxManifest.xml.");
                return 1;
            }

            Files.createDirectories(plan.cmakeBuildDir());
            Files.createDirectories(plan.stagingDir());
            Files.createDirectories(plan.outputMsix().getParent());
            Files.writeString(plan.stagingDir().resolve("AppxManifest.xml"), plan.renderedManifest(), StandardCharsets.UTF_8);

            stageAppResourcesAndLibs(plan);
            stageLogoAssets(plan.stagingDir().resolve("Assets"));

            Path launcherDir = plan.stagingDir().resolve("bin");
            Files.createDirectories(launcherDir);
            String debugCmd = "@echo off\r\n"
                    + "set APP_ROOT=%~dp0..\r\n"
                    + "\"%APP_ROOT%\\runtime\\bin\\java.exe\" "
                    + "-Dkairo.windows.nativeLib=\"%APP_ROOT%\\native\\" + plan.arch() + "\\kairo_render_win.dll\" "
                    + "-cp \"%APP_ROOT%\\app\\libs\\*\" dev.kairo.platform.windows.KairoWindowsApplication "
                    + "--dir \"%APP_ROOT%\\app\" --title \"" + config.displayName() + "\" --no-watch\r\n";
            Files.writeString(launcherDir.resolve("KairoLogin-Debug.cmd"), debugCmd, StandardCharsets.US_ASCII);

            boolean stagedBuiltArtifacts = false;
            for (List<String> cmd : plan.commands()) {
                if (!stagedBuiltArtifacts && !cmd.isEmpty() && cmd.get(0).toLowerCase(Locale.ROOT).contains("makeappx")) {
                    stageBuiltNativeBinaries(plan);
                    stagedBuiltArtifacts = true;
                }
                out.println("-> Executing: " + String.join(" ", cmd));
                ProcessBuilder pb = new ProcessBuilder(cmd)
                        .directory(plan.kairoRoot().toFile())
                        .inheritIO();
                Process proc = pb.start();
                int exit = proc.waitFor();
                if (exit != 0) {
                    err.println("Command failed with exit code " + exit + ": " + String.join(" ", cmd));
                    return exit;
                }
            }
            out.println("MSIX package ready: " + plan.outputMsix());
            return 0;
        } catch (IllegalArgumentException ex) {
            err.println("Invalid MSIX option: " + ex.getMessage());
            return 1;
        } catch (IOException ex) {
            err.println("MSIX packaging I/O failure: " + ex.getMessage());
            return 1;
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            err.println("MSIX packaging interrupted");
            return 1;
        }
    }

    public static String normalizeArch(String rawArch) {
        if (rawArch == null || rawArch.isBlank()) {
            return "x64";
        }
        String lower = rawArch.trim().toLowerCase(Locale.ROOT);
        if ("x64".equals(lower) || "x86_64".equals(lower) || "amd64".equals(lower)) {
            return "x64";
        }
        if ("arm64".equals(lower) || "aarch64".equals(lower)) {
            return "arm64";
        }
        throw new IllegalArgumentException("Unsupported architecture '" + rawArch + "' (expected x64 or arm64)");
    }

    static Path resolveKairoRoot(Path projectDir) {
        Path current = projectDir;
        for (int depth = 0; depth < 4 && current != null; depth++) {
            if (Files.isDirectory(current.resolve("libraries/kairo-renderer-windows"))) {
                return current;
            }
            Path nested = current.resolve("kairo");
            if (Files.isDirectory(nested.resolve("libraries/kairo-renderer-windows"))) {
                return nested;
            }
            current = current.getParent();
        }
        return projectDir;
    }

    private static String renderManifest(Path kairoRoot, MsixConfig config, String arch) throws IOException {
        Path templatePath = kairoRoot.resolve("packaging/kairo-windows-msix/AppxManifest.xml.template");
        String template;
        if (Files.isRegularFile(templatePath)) {
            template = Files.readString(templatePath, StandardCharsets.UTF_8);
        } else {
            template = DEFAULT_MANIFEST_TEMPLATE;
        }
        return template
                .replace("{{IDENTITY_NAME}}", config.identityName())
                .replace("{{PUBLISHER}}", config.publisher())
                .replace("{{PUBLISHER_DISPLAY_NAME}}", config.publisherDisplayName())
                .replace("{{VERSION}}", config.version())
                .replace("{{ARCH}}", arch)
                .replace("{{DISPLAY_NAME}}", config.displayName())
                .replace("{{DESCRIPTION}}", "Declarative Kairo Desktop Application");
    }

    private static String resolveJlinkExecutable() {
        String javaHome = System.getProperty("java.home");
        if (javaHome != null && !javaHome.isBlank()) {
            String binName = isWindowsOs() ? "jlink.exe" : "jlink";
            Path candidate = Path.of(javaHome, "bin", binName);
            if (Files.isRegularFile(candidate)) {
                return candidate.toAbsolutePath().normalize().toString();
            }
        }
        return "jlink";
    }

    private static String resolveSdkTool(String toolName) {
        if (isCommandAvailable(toolName)) {
            return toolName;
        }
        String hostArch = System.getProperty("os.arch", "").toLowerCase(Locale.ROOT);
        String preferredDir = hostArch.contains("aarch64") || hostArch.contains("arm64") ? "arm64" : "x64";
        List<String> roots = List.of(
                "C:/Program Files (x86)/Windows Kits/10/bin",
                "C:/Program Files/Windows Kits/10/bin"
        );
        for (String root : roots) {
            Path rootPath = Path.of(root);
            if (Files.isDirectory(rootPath)) {
                try (Stream<Path> walk = Files.walk(rootPath, 4)) {
                    List<Path> matches = walk
                            .filter(p -> toolName.equalsIgnoreCase(p.getFileName().toString()))
                            .toList();
                    Optional<Path> hostMatch = matches.stream()
                            .filter(p -> p.toString().toLowerCase(Locale.ROOT).contains("\\" + preferredDir + "\\")
                                    || p.toString().toLowerCase(Locale.ROOT).contains("/" + preferredDir + "/"))
                            .findFirst();
                    if (hostMatch.isPresent()) {
                        return hostMatch.get().toAbsolutePath().normalize().toString();
                    }
                    if (!matches.isEmpty()) {
                        return matches.get(0).toAbsolutePath().normalize().toString();
                    }
                } catch (IOException ignored) {}
            }
        }
        return toolName;
    }

    private static void stageAppResourcesAndLibs(MsixPlan plan) throws IOException {
        Path appResTarget = plan.stagingDir().resolve("app/kairo");
        Files.createDirectories(appResTarget);
        Path loginRes = plan.kairoRoot().resolve("examples/enterprise-dashboard/src/main/res/kairo");
        if (Files.isDirectory(loginRes)) {
            copyTree(loginRes, appResTarget);
        }
        Path distLibs = plan.kairoRoot().resolve("tools/kairo-cli/build/install/kairo/lib");
        if (Files.isDirectory(distLibs)) {
            Path targetLibs = plan.stagingDir().resolve("app/libs");
            Files.createDirectories(targetLibs);
            copyTree(distLibs, targetLibs);
        }
    }

    private static void stageBuiltNativeBinaries(MsixPlan plan) throws IOException {
        if (!Files.isDirectory(plan.cmakeBuildDir())) {
            return;
        }
        try (Stream<Path> walk = Files.walk(plan.cmakeBuildDir(), 4)) {
            for (Path file : walk.filter(Files::isRegularFile).toList()) {
                String name = file.getFileName().toString();
                if ("kairo_render_win.dll".equalsIgnoreCase(name)) {
                    Path dllOut = plan.stagingDir().resolve("native/" + plan.arch() + "/kairo_render_win.dll");
                    Files.createDirectories(dllOut.getParent());
                    Files.copy(file, dllOut, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                } else if ("KairoLauncher.exe".equalsIgnoreCase(name)) {
                    Path exeOut = plan.stagingDir().resolve("bin/KairoLauncher.exe");
                    Files.createDirectories(exeOut.getParent());
                    Files.copy(file, exeOut, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static void stageLogoAssets(Path assetsDir) throws IOException {
        Files.createDirectories(assetsDir);
        // Verified 1x1 dark (#09090B) RGBA PNG placeholder when invoked directly without package-msix.ps1
        byte[] minimalPng = new byte[]{
                (byte) 0x89, (byte) 0x50, (byte) 0x4E, (byte) 0x47, (byte) 0x0D, (byte) 0x0A, (byte) 0x1A, (byte) 0x0A,
                (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x0D, (byte) 0x49, (byte) 0x48, (byte) 0x44, (byte) 0x52,
                (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x01, (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x01,
                (byte) 0x08, (byte) 0x06, (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x1F, (byte) 0x15, (byte) 0xC4, (byte) 0x89,
                (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x0D, (byte) 0x49, (byte) 0x44, (byte) 0x41, (byte) 0x54,
                (byte) 0x78, (byte) 0x9C, (byte) 0x63, (byte) 0xE0, (byte) 0xE4, (byte) 0xE4, (byte) 0xFE, (byte) 0x0F,
                (byte) 0x00, (byte) 0x01, (byte) 0x59, (byte) 0x01, (byte) 0x1D, (byte) 0x31, (byte) 0x9A, (byte) 0xF4, (byte) 0x29,
                (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0x49, (byte) 0x45, (byte) 0x4E, (byte) 0x44,
                (byte) 0xAE, (byte) 0x42, (byte) 0x60, (byte) 0x82
        };
        for (String name : List.of("StoreLogo.png", "Square44x44Logo.png", "Square150x150Logo.png", "Wide310x150Logo.png")) {
            Path p = assetsDir.resolve(name);
            if (!Files.exists(p)) {
                Files.write(p, minimalPng);
            }
        }
    }

    private static void copyTree(Path source, Path target) throws IOException {
        try (Stream<Path> walk = Files.walk(source)) {
            for (Path src : walk.toList()) {
                Path rel = source.relativize(src);
                Path dst = target.resolve(rel.toString());
                if (Files.isDirectory(src)) {
                    Files.createDirectories(dst);
                } else {
                    Files.createDirectories(dst.getParent());
                    Files.copy(src, dst, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
                }
            }
        }
    }

    private static boolean isCommandAvailable(String cmd) {
        try {
            Process p = new ProcessBuilder(isWindowsOs() ? "where" : "which", cmd).start();
            return p.waitFor() == 0;
        } catch (Exception ignored) {
            return false;
        }
    }

    private static boolean isWindowsOs() {
        return System.getProperty("os.name", "").toLowerCase(Locale.ROOT).contains("win");
    }

    private static final String DEFAULT_MANIFEST_TEMPLATE = """
            <?xml version="1.0" encoding="utf-8"?>
            <Package
              xmlns="http://schemas.microsoft.com/appx/manifest/foundation/windows10"
              xmlns:uap="http://schemas.microsoft.com/appx/manifest/uap/windows10"
              xmlns:rescap="http://schemas.microsoft.com/appx/manifest/foundation/windows10/restrictedcapabilities"
              IgnorableNamespaces="uap rescap">
              <Identity
                Name="{{IDENTITY_NAME}}"
                Publisher="{{PUBLISHER}}"
                Version="{{VERSION}}"
                ProcessorArchitecture="{{ARCH}}" />
              <Properties>
                <DisplayName>{{DISPLAY_NAME}}</DisplayName>
                <PublisherDisplayName>{{PUBLISHER_DISPLAY_NAME}}</PublisherDisplayName>
                <Logo>Assets\\StoreLogo.png</Logo>
              </Properties>
              <Dependencies>
                <TargetDeviceFamily
                  Name="Windows.Desktop"
                  MinVersion="10.0.19041.0"
                  MaxVersionTested="10.0.26100.0" />
              </Dependencies>
              <Applications>
                <Application
                  Id="KairoApp"
                  Executable="bin\\KairoLauncher.exe"
                  EntryPoint="Windows.FullTrustApplication">
                  <uap:VisualElements
                    DisplayName="{{DISPLAY_NAME}}"
                    Description="{{DESCRIPTION}}"
                    BackgroundColor="#09090B"
                    Square150x150Logo="Assets\\Square150x150Logo.png"
                    Square44x44Logo="Assets\\Square44x44Logo.png" />
                </Application>
              </Applications>
              <Capabilities>
                <rescap:Capability Name="runFullTrust" />
                <Capability Name="internetClient" />
              </Capabilities>
            </Package>
            """;
}
