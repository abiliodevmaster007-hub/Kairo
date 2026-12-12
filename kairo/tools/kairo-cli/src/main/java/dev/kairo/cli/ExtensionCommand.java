package dev.kairo.cli;

import dev.kairo.api.extension.ExtensionMetadata;
import dev.kairo.extension.runtime.ExtensionDependencyResolver;
import dev.kairo.extension.runtime.ExtensionManifestParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Enumeration;
import java.util.List;
import java.util.Locale;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * CLI handlers for {@code kairo extension <create|inspect|install|list|remove>}.
 */
public final class ExtensionCommand {
    public int execute(String[] args, Path workDir, PrintStream out, PrintStream err) throws IOException {
        if (args == null || args.length < 2) {
            printUsage(out);
            return 1;
        }
        String sub = args[1];
        Path extensionsDir = resolveExtensionsDir(args, workDir);
        return switch (sub) {
            case "list" -> handleList(extensionsDir, out);
            case "inspect" -> handleInspect(args, workDir, out, err);
            case "install" -> handleInstall(args, workDir, extensionsDir, out, err);
            case "remove" -> handleRemove(args, extensionsDir, out, err);
            case "create" -> handleCreate(args, workDir, out, err);
            default -> {
                err.println("Unknown extension subcommand: " + sub);
                printUsage(out);
                yield 1;
            }
        };
    }

    private int handleList(Path extensionsDir, PrintStream out) throws IOException {
        if (!Files.isDirectory(extensionsDir)) {
            out.println("No extensions installed (directory not found: " + extensionsDir + ")");
            return 0;
        }
        List<Path> bundles = new ArrayList<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(extensionsDir)) {
            for (Path entry : stream) {
                if (Files.isDirectory(entry) && Files.isRegularFile(entry.resolve("extension.json"))) {
                    bundles.add(entry);
                }
            }
        }
        bundles.sort(Comparator.comparing(p -> p.getFileName().toString()));
        if (bundles.isEmpty()) {
            out.println("No extensions installed in " + extensionsDir);
            return 0;
        }
        out.println("Installed Kairo extensions (" + bundles.size() + "):");
        for (Path bundle : bundles) {
            ExtensionMetadata meta = ExtensionManifestParser.parseFile(bundle.resolve("extension.json"));
            out.println("  - " + meta.id() + " (" + meta.version() + ") [" + meta.name()
                    + "] kairo=" + meta.kairoVersion() + " entryPoint=" + meta.entryPoint());
        }
        return 0;
    }

    private int handleInspect(String[] args, Path workDir, PrintStream out, PrintStream err) throws IOException {
        if (args.length < 3 || args[2].startsWith("--")) {
            err.println("Usage: kairo extension inspect <extension-dir-or-zip>");
            return 1;
        }
        Path target = workDir.resolve(args[2]).toAbsolutePath().normalize();
        ExtensionMetadata meta;
        if (Files.isDirectory(target)) {
            meta = ExtensionManifestParser.parseFile(target.resolve("extension.json"));
        } else if (Files.isRegularFile(target) && target.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
            meta = readManifestFromZip(target);
        } else {
            err.println("Extension target not found: " + target);
            return 1;
        }
        String hostVersion = resolveOptionValue(args, "--kairo-version");
        if (hostVersion != null && !hostVersion.trim().isEmpty()) {
            ExtensionDependencyResolver.validateCompatibility(meta, hostVersion);
        }
        out.println("Extension ID:   " + meta.id());
        out.println("Name:           " + meta.name());
        out.println("Version:        " + meta.version());
        out.println("Kairo Version:  " + meta.kairoVersion());
        out.println("EntryPoint:     " + meta.entryPoint());
        out.println("Discovery Mode: " + meta.discoveryMode());
        out.println("Dependencies:   " + meta.dependencies().size());
        return 0;
    }

    private int handleInstall(String[] args, Path workDir, Path extensionsDir, PrintStream out, PrintStream err)
            throws IOException {
        if (args.length < 3 || args[2].startsWith("--")) {
            err.println("Usage: kairo extension install <source-dir-or-zip> [--dir <project>] [--extensions-dir <dir>]");
            return 1;
        }
        Path source = Path.of(args[2]);
        if (!source.isAbsolute()) {
            source = workDir.resolve(source);
        }
        source = source.toAbsolutePath().normalize();
        if (!Files.exists(source)) {
            err.println("Extension source not found: " + source);
            return 1;
        }

        Files.createDirectories(extensionsDir);
        Path tempExtract = null;
        try {
            Path bundleRoot = source;
            if (Files.isRegularFile(source)
                    && source.getFileName().toString().toLowerCase(Locale.ROOT).endsWith(".zip")) {
                tempExtract = Files.createTempDirectory("kairo-ext-install-");
                unzipSafely(source, tempExtract);
                bundleRoot = resolveExtractedRoot(tempExtract);
            }
            if (!Files.isDirectory(bundleRoot) || !Files.isRegularFile(bundleRoot.resolve("extension.json"))) {
                err.println("Invalid extension package: missing extension.json in " + bundleRoot);
                return 1;
            }
            ExtensionMetadata meta = ExtensionManifestParser.parseFile(bundleRoot.resolve("extension.json"));
            validateSafeSegment(meta.id());

            Path dest = extensionsDir.resolve(meta.id()).normalize();
            if (!dest.startsWith(extensionsDir)) {
                throw new IOException("Blocked unsafe extension install path: " + dest);
            }
            if (Files.exists(dest)) {
                deleteRecursively(dest);
            }
            copyDirectory(bundleRoot, dest);
            out.println("Installed extension '" + meta.id() + "' (" + meta.version() + ") to " + dest);
            return 0;
        } finally {
            if (tempExtract != null && Files.exists(tempExtract)) {
                deleteRecursively(tempExtract);
            }
        }
    }

    private int handleRemove(String[] args, Path extensionsDir, PrintStream out, PrintStream err) throws IOException {
        if (args.length < 3 || args[2].startsWith("--")) {
            err.println("Usage: kairo extension remove <extension-id> [--dir <project>] [--extensions-dir <dir>]");
            return 1;
        }
        String extId = args[2].trim();
        validateSafeSegment(extId);
        Path target = extensionsDir.resolve(extId).normalize();
        if (!target.startsWith(extensionsDir)) {
            throw new IOException("Blocked unsafe path: " + target);
        }
        if (!Files.exists(target)) {
            err.println("Extension '" + extId + "' is not installed at " + target);
            return 1;
        }
        deleteRecursively(target);
        out.println("Removed extension '" + extId + "' from " + target);
        return 0;
    }

    private int handleCreate(String[] args, Path workDir, PrintStream out, PrintStream err) throws IOException {
        if (args.length < 3 || args[2].startsWith("--")) {
            err.println("Usage: kairo extension create <extension-id> [--dir <parent>] [--package <pkg>]");
            return 1;
        }
        String rawId = args[2].trim();
        validateSafeSegment(rawId);
        String pkg = resolveOptionValue(args, "--package");
        if (pkg == null || pkg.trim().isEmpty()) {
            pkg = "com.example." + rawId.replace('-', '.');
        } else {
            pkg = pkg.trim();
        }
        String classPrefix = toPascalCase(rawId);
        String extClassName = classPrefix + "Extension";
        String compClassName = classPrefix + "Component";
        String tagName = classPrefix;

        Path root = workDir.resolve(rawId + "-extension").normalize();
        if (!root.startsWith(workDir)) {
            throw new IOException("Blocked unsafe target path: " + root);
        }
        Path pkgPath = root.resolve("src/main/java/" + pkg.replace('.', '/'));
        Path servicesDir = root.resolve("src/main/resources/META-INF/services");
        Files.createDirectories(pkgPath);
        Files.createDirectories(servicesDir);

        String manifestJson = """
                {
                  "id": "%s",
                  "name": "Kairo %s",
                  "version": "1.0.0",
                  "kairoVersion": "*",
                  "entryPoint": "%s.%s"
                }
                """.formatted(rawId, classPrefix, pkg, extClassName);
        Files.write(root.resolve("extension.json"), manifestJson.getBytes(StandardCharsets.UTF_8));

        String buildGradle = """
                plugins {
                    id("java-library")
                }

                java {
                    toolchain {
                        languageVersion.set(JavaLanguageVersion.of(17))
                    }
                }

                dependencies {
                    compileOnly("dev.kairo:kairo-api:0.1.0-SNAPSHOT")
                }
                """;
        Files.write(root.resolve("build.gradle.kts"), buildGradle.getBytes(StandardCharsets.UTF_8));

        String extSource = """
                package %s;

                import dev.kairo.api.extension.KairoContext;
                import dev.kairo.api.extension.KairoExtension;

                public final class %s implements KairoExtension {
                    private KairoContext context;

                    @Override
                    public void initialize(KairoContext context) {
                        this.context = context;
                    }

                    @Override
                    public void register() {
                        context.components().register("%s", %s.class);
                    }

                    @Override
                    public void shutdown() {
                        this.context = null;
                    }
                }
                """.formatted(pkg, extClassName, tagName, compClassName);
        Files.write(pkgPath.resolve(extClassName + ".java"), extSource.getBytes(StandardCharsets.UTF_8));

        String compSource = """
                package %s;

                import dev.kairo.api.extension.KairoComponent;
                import dev.kairo.components.api.ComponentDescriptor;
                import dev.kairo.core.SourceLocation;
                import dev.kairo.ir.NodeIR;

                import java.util.List;
                import java.util.Map;

                public final class %s implements KairoComponent {
                    @Override
                    public ComponentDescriptor describe(String tag) {
                        return ComponentDescriptor.builder(tag)
                                .role(ComponentDescriptor.SemanticRole.CONTAINER)
                                .axis(ComponentDescriptor.LayoutAxisHint.VERTICAL)
                                .children(ComponentDescriptor.ChildrenPolicy.NONE)
                                .prop("label", String.class, "%s")
                                .build();
                    }

                    @Override
                    public NodeIR expand(NodeIR invocation, Map<String, NodeIR> namedSlots) {
                        String label = invocation.properties().getOrDefault("label", "%s");
                        SourceLocation loc = invocation.sourceLocation();
                        return new NodeIR(
                                "Text",
                                invocation.logicalId(),
                                invocation.stableKeyExpr(),
                                invocation.styleClasses(),
                                Map.of("text", label, "value", label),
                                Map.of(),
                                Map.of(),
                                invocation.slotName(),
                                List.of(),
                                loc
                        );
                    }
                }
                """.formatted(pkg, compClassName, tagName, tagName);
        Files.write(pkgPath.resolve(compClassName + ".java"), compSource.getBytes(StandardCharsets.UTF_8));

        Files.write(
                servicesDir.resolve("dev.kairo.api.extension.KairoExtension"),
                (pkg + "." + extClassName + "\n").getBytes(StandardCharsets.UTF_8)
        );
        out.println("Created Kairo extension project at: " + root);
        return 0;
    }

    private static Path resolveExtensionsDir(String[] args, Path workDir) {
        String custom = resolveOptionValue(args, "--extensions-dir");
        if (custom != null && !custom.trim().isEmpty()) {
            Path p = Path.of(custom.trim());
            return (p.isAbsolute() ? p : workDir.resolve(p)).toAbsolutePath().normalize();
        }
        return workDir.resolve("extensions").toAbsolutePath().normalize();
    }

    private static String resolveOptionValue(String[] args, String flag) {
        for (int i = 0; i < args.length - 1; i++) {
            if (flag.equals(args[i])) {
                return args[i + 1];
            }
        }
        return null;
    }

    private static ExtensionMetadata readManifestFromZip(Path zipPath) throws IOException {
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                String name = entry.getName();
                if (!entry.isDirectory() && ("extension.json".equals(name) || name.endsWith("/extension.json"))) {
                    try (InputStream in = zip.getInputStream(entry)) {
                        return ExtensionManifestParser.parseStream(in);
                    }
                }
            }
        }
        throw new IOException("No extension.json found inside archive: " + zipPath);
    }

    private static void unzipSafely(Path zipPath, Path targetDir) throws IOException {
        try (ZipFile zip = new ZipFile(zipPath.toFile())) {
            Enumeration<? extends ZipEntry> entries = zip.entries();
            while (entries.hasMoreElements()) {
                ZipEntry entry = entries.nextElement();
                Path outPath = targetDir.resolve(entry.getName()).normalize();
                if (!outPath.startsWith(targetDir)) {
                    throw new IOException("Blocked zip-slip entry: " + entry.getName());
                }
                if (entry.isDirectory()) {
                    Files.createDirectories(outPath);
                } else {
                    Files.createDirectories(outPath.getParent());
                    try (InputStream in = zip.getInputStream(entry)) {
                        ByteArrayOutputStream baos = new ByteArrayOutputStream();
                        byte[] buf = new byte[4096];
                        int n;
                        while ((n = in.read(buf)) != -1) {
                            baos.write(buf, 0, n);
                        }
                        Files.write(outPath, baos.toByteArray());
                    }
                }
            }
        }
    }

    private static Path resolveExtractedRoot(Path tempDir) throws IOException {
        if (Files.isRegularFile(tempDir.resolve("extension.json"))) {
            return tempDir;
        }
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(tempDir)) {
            for (Path child : stream) {
                if (Files.isDirectory(child) && Files.isRegularFile(child.resolve("extension.json"))) {
                    return child;
                }
            }
        }
        return tempDir;
    }

    private static void copyDirectory(Path src, Path dst) throws IOException {
        Files.createDirectories(dst);
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(src)) {
            for (Path entry : stream) {
                Path target = dst.resolve(entry.getFileName().toString());
                if (Files.isDirectory(entry)) {
                    copyDirectory(entry, target);
                } else if (Files.isRegularFile(entry)) {
                    Files.copy(entry, target);
                }
            }
        }
    }

    private static void deleteRecursively(Path path) throws IOException {
        if (!Files.exists(path)) {
            return;
        }
        if (Files.isDirectory(path)) {
            try (DirectoryStream<Path> stream = Files.newDirectoryStream(path)) {
                for (Path child : stream) {
                    deleteRecursively(child);
                }
            }
        }
        Files.deleteIfExists(path);
    }

    private static void validateSafeSegment(String segment) throws IOException {
        if (segment == null || segment.trim().isEmpty()
                || segment.contains("..") || segment.contains("/") || segment.contains("\\")) {
            throw new IOException("Invalid extension identifier: " + segment);
        }
    }

    private static String toPascalCase(String raw) {
        String[] parts = raw.split("[^a-zA-Z0-9]+");
        StringBuilder sb = new StringBuilder();
        for (String p : parts) {
            if (!p.isEmpty()) {
                sb.append(Character.toUpperCase(p.charAt(0)));
                if (p.length() > 1) {
                    sb.append(p.substring(1));
                }
            }
        }
        return sb.length() == 0 ? "Custom" : sb.toString();
    }

    private static void printUsage(PrintStream out) {
        out.println("""
                Usage: kairo extension <command>
                  kairo extension create <id> [--dir <dir>] [--package <pkg>]
                  kairo extension inspect <extension-dir-or-zip> [--kairo-version <ver>]
                  kairo extension install <source-dir-or-zip> [--dir <project>] [--extensions-dir <dir>]
                  kairo extension list [--dir <project>] [--extensions-dir <dir>]
                  kairo extension remove <id> [--dir <project>] [--extensions-dir <dir>]
                """);
    }
}
