package dev.kairo.cli;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.api.SemanticIRValidator;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.form.FormController;
import dev.kairo.components.input.InputComponents;
import dev.kairo.components.list.KairoListDiff;
import dev.kairo.components.navigation.NavigationComponents;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.core.Diagnostic;
import dev.kairo.css.KairoCssParser;
import dev.kairo.extension.runtime.ExtensionManager;
import dev.kairo.ir.IRDocument;
import dev.kairo.ir.IRValidator;
import dev.kairo.navigation.Router;
import dev.kairo.xml.KairoXmlParser;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.stream.Stream;

/**
 * Validates Kairo declarative XML screens and .kcss stylesheets offline across a project,
 * surfacing Diagnostics with exact file:line:column locations.
 */
public final class ProjectInspector {
    public record InspectionReport(
            int xmlFilesChecked,
            int styleFilesChecked,
            List<Diagnostic> diagnostics
    ) {
        public boolean hasErrors() {
            return diagnostics.stream().anyMatch(d -> d.severity() == Diagnostic.Severity.ERROR);
        }
    }

    private final ComponentRegistry registry;

    public ProjectInspector() {
        this.registry = createDefaultRegistry();
    }

    public static ComponentRegistry createDefaultRegistry() {
        ComponentRegistry reg = new ComponentRegistry();
        BasicComponents.registerAll(reg);
        InputComponents.registerAll(reg);
        FormController.registerAll(reg);
        KairoListDiff.registerAll(reg);
        Router.registerAll(reg);
        NavigationComponents.registerAll(reg);

        ExtensionManager extensionManager = new ExtensionManager(reg, new CapabilityRegistry());
        try {
            extensionManager.discoverClasspath();
            extensionManager.validateAll();
            extensionManager.loadAll();
            extensionManager.initializeAll();
            extensionManager.activateAll();
        } catch (RuntimeException ignored) {
            // Optional classpath extensions may not be present in minimal distributions
        }
        return reg;
    }

    public InspectionReport inspectProject(Path projectDir) throws IOException {
        List<Diagnostic> allDiagnostics = new ArrayList<>();
        KairoXmlParser xmlParser = new KairoXmlParser();
        IRValidator irValidator = new IRValidator();
        SemanticIRValidator semanticValidator = new SemanticIRValidator();
        KairoCssParser cssParser = new KairoCssParser();

        int xmlCount = 0;
        int cssCount = 0;

        Path searchRoot = Files.isDirectory(projectDir.resolve("src"))
                ? projectDir.resolve("src")
                : projectDir;

        try (Stream<Path> walk = Files.walk(searchRoot)) {
            List<Path> files = walk.filter(Files::isRegularFile).sorted().toList();
            for (Path file : files) {
                String pathStr = file.toString().replace('\\', '/');
                if (pathStr.contains("/build/") || pathStr.contains("/.gradle/")) {
                    continue;
                }
                boolean isKairoPath = pathStr.contains("/kairo/") || pathStr.contains("\\kairo\\")
                        || pathStr.endsWith("/routes.xml") || pathStr.endsWith(".kcss");
                if (pathStr.endsWith(".xml") && isKairoPath) {
                    xmlCount++;
                    String content = Files.readString(file, StandardCharsets.UTF_8);
                    IRDocument doc = xmlParser.parseDocument(projectDir.relativize(file).toString(), content);
                    Diagnostic.Bag irBag = doc.root() != null ? irValidator.validate(doc.root()) : doc.diagnostics();
                    Diagnostic.Bag semBag = semanticValidator.validate(doc, registry);
                    allDiagnostics.addAll(irBag.all());
                    semBag.all().forEach(d -> {
                        if (!allDiagnostics.contains(d)) {
                            allDiagnostics.add(d);
                        }
                    });
                } else if (pathStr.endsWith(".kcss")
                        || (pathStr.endsWith(".css") && pathStr.contains("/kairo/"))) {
                    cssCount++;
                    String content = Files.readString(file, StandardCharsets.UTF_8);
                    KairoCssParser.ParseResult parsed = cssParser.parseWithDiagnostics(
                            projectDir.relativize(file).toString(),
                            content
                    );
                    allDiagnostics.addAll(parsed.diagnostics().all());
                }
            }
        }
        return new InspectionReport(xmlCount, cssCount, List.copyOf(allDiagnostics));
    }

    public static String formatJson(InspectionReport report) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\n");
        sb.append("  \"xmlFilesChecked\": ").append(report.xmlFilesChecked()).append(",\n");
        sb.append("  \"styleFilesChecked\": ").append(report.styleFilesChecked()).append(",\n");
        sb.append("  \"hasErrors\": ").append(report.hasErrors()).append(",\n");
        sb.append("  \"diagnostics\": [");
        List<Diagnostic> diags = report.diagnostics();
        for (int i = 0; i < diags.size(); i++) {
            Diagnostic d = diags.get(i);
            if (i > 0) sb.append(",");
            sb.append("\n    {")
              .append("\"severity\":\"").append(escapeJson(d.severity().name())).append("\",")
              .append("\"code\":\"").append(escapeJson(d.code())).append("\",")
              .append("\"message\":\"").append(escapeJson(d.message())).append("\"")
              .append("}");
        }
        if (!diags.isEmpty()) sb.append("\n  ");
        sb.append("]\n}");
        return sb.toString();
    }

    private static String escapeJson(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r");
    }
}
