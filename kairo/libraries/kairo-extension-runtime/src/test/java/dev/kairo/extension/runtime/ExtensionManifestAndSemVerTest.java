package dev.kairo.extension.runtime;

import dev.kairo.api.extension.ExtensionDependency;
import dev.kairo.api.extension.ExtensionException;
import dev.kairo.api.extension.ExtensionMetadata;
import org.junit.jupiter.api.Test;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class ExtensionManifestAndSemVerTest {

    @Test
    void parsesFullExtensionJsonWithObjectAndArrayDependencies() {
        String objectDepsJson = """
                {
                  "id": "charts",
                  "name": "Kairo Charts",
                  "version": "1.2.3",
                  "kairoVersion": "0.1",
                  "entryPoint": "com.example.ChartsExtension",
                  "description": "Data visualization widgets",
                  "author": "Kairo Team",
                  "discoveryMode": "MANIFEST",
                  "dependencies": {
                    "core-theme": "^1.0.0",
                    "data-format": ">=2.0.0 <3.0.0"
                  }
                }
                """;

        ExtensionMetadata meta = ExtensionManifestParser.parseJson(objectDepsJson);
        assertThat(meta.id()).isEqualTo("charts");
        assertThat(meta.name()).isEqualTo("Kairo Charts");
        assertThat(meta.version()).isEqualTo("1.2.3");
        assertThat(meta.kairoVersion()).isEqualTo("0.1");
        assertThat(meta.entryPoint()).isEqualTo("com.example.ChartsExtension");
        assertThat(meta.discoveryMode()).isEqualTo(ExtensionMetadata.DiscoveryMode.MANIFEST);
        assertThat(meta.dependencies()).containsExactly(
                new ExtensionDependency("core-theme", "^1.0.0", false),
                new ExtensionDependency("data-format", ">=2.0.0 <3.0.0", false)
        );

        String arrayDepsJson = """
                {
                  "id": "analytics",
                  "name": "Analytics",
                  "version": "2.0.0",
                  "kairoVersion": "*",
                  "discoveryMode": "SERVICE_LOADER",
                  "dependencies": [
                    "charts",
                    { "id": "telemetry", "version": "~1.4.0", "optional": true }
                  ]
                }
                """;
        ExtensionMetadata arrayMeta = ExtensionManifestParser.parseJson(arrayDepsJson);
        assertThat(arrayMeta.discoveryMode()).isEqualTo(ExtensionMetadata.DiscoveryMode.SERVICE_LOADER);
        assertThat(arrayMeta.dependencies()).containsExactly(
                new ExtensionDependency("charts", "*", false),
                new ExtensionDependency("telemetry", "~1.4.0", true)
        );
    }

    @Test
    void matchesSemVerExactPrefixCaretTildeWildcardAndRangeComparators() {
        assertThat(SemVer.matches("1.0.0", "1.0.0")).isTrue();
        assertThat(SemVer.matches("1.0.4", "1.0")).isTrue();
        assertThat(SemVer.matches("1.2.9", "1.*")).isTrue();
        assertThat(SemVer.matches("2.0.0", "1.0")).isFalse();

        assertThat(SemVer.matches("1.5.2", "^1.2.0")).isTrue();
        assertThat(SemVer.matches("2.0.0", "^1.2.0")).isFalse();
        assertThat(SemVer.matches("0.2.5", "^0.2.1")).isTrue();
        assertThat(SemVer.matches("0.3.0", "^0.2.1")).isFalse();

        assertThat(SemVer.matches("1.4.8", "~1.4.2")).isTrue();
        assertThat(SemVer.matches("1.5.0", "~1.4.2")).isFalse();

        assertThat(SemVer.matches("0.1.0-preview", ">=0.1.0 <0.2.0")).isTrue();
        assertThat(SemVer.matches("0.2.0", ">=0.1.0 <0.2.0")).isFalse();
    }

    @Test
    void sortsDependenciesTopologicallyAndAllowsOptionalMissingDependencies() {
        ExtensionMetadata base = new ExtensionMetadata(
                "base-ui", "Base UI", "1.1.0", "0.1", "dev.example.BaseExt"
        );
        ExtensionMetadata charts = new ExtensionMetadata(
                "charts",
                "Charts",
                "1.0.0",
                "0.1",
                "dev.example.ChartsExt",
                "",
                "",
                List.of(
                        new ExtensionDependency("base-ui", "^1.0.0", false),
                        new ExtensionDependency("optional-metrics", "^1.0.0", true)
                ),
                ExtensionMetadata.DiscoveryMode.MANIFEST
        );
        ExtensionMetadata dashboard = new ExtensionMetadata(
                "dashboard",
                "Dashboard",
                "1.0.0",
                "0.1",
                "dev.example.DashboardExt",
                "",
                "",
                List.of(new ExtensionDependency("charts", "1.0.0", false)),
                ExtensionMetadata.DiscoveryMode.MANIFEST
        );

        Map<String, ExtensionMetadata> unordered = new LinkedHashMap<>();
        unordered.put(dashboard.id(), dashboard);
        unordered.put(charts.id(), charts);
        unordered.put(base.id(), base);

        List<String> order = ExtensionDependencyResolver.validateAndSort(unordered, "0.1.0-preview");
        assertThat(order).containsExactly("base-ui", "charts", "dashboard");
    }

    @Test
    void rejectsMissingRequiredDependencyVersionMismatchIncompatibleKairoAndCycles() {
        ExtensionMetadata needsMissing = new ExtensionMetadata(
                "plugin-a", "A", "1.0.0", "*", "a.Ext", "", "",
                List.of(new ExtensionDependency("missing-dep", "^1.0.0", false)),
                ExtensionMetadata.DiscoveryMode.MANIFEST
        );
        assertThatThrownBy(() -> ExtensionDependencyResolver.validateAndSort(
                Map.of("plugin-a", needsMissing), "0.1.0-preview"
        ))
                .isInstanceOf(ExtensionException.class)
                .hasMessageContaining("Missing required dependency 'missing-dep'");

        ExtensionMetadata wrongKairo = new ExtensionMetadata(
                "plugin-b", "B", "1.0.0", ">=2.0.0", "b.Ext"
        );
        assertThatThrownBy(() -> ExtensionDependencyResolver.validateAndSort(
                Map.of("plugin-b", wrongKairo), "0.1.0-preview"
        ))
                .isInstanceOf(ExtensionException.class)
                .hasMessageContaining("Incompatible Kairo version");

        ExtensionMetadata v1 = new ExtensionMetadata("core-ext", "Core", "1.0.0", "*", "c.Ext");
        ExtensionMetadata consumer = new ExtensionMetadata(
                "consumer", "Consumer", "1.0.0", "*", "d.Ext", "", "",
                List.of(new ExtensionDependency("core-ext", "^2.0.0", false)),
                ExtensionMetadata.DiscoveryMode.MANIFEST
        );
        assertThatThrownBy(() -> ExtensionDependencyResolver.validateAndSort(
                Map.of("core-ext", v1, "consumer", consumer), "0.1.0"
        ))
                .isInstanceOf(ExtensionException.class)
                .hasMessageContaining("Dependency version mismatch");

        ExtensionMetadata cycleA = new ExtensionMetadata(
                "cycle-a", "A", "1.0.0", "*", "a.Ext", "", "",
                List.of(new ExtensionDependency("cycle-b", "*", false)),
                ExtensionMetadata.DiscoveryMode.MANIFEST
        );
        ExtensionMetadata cycleB = new ExtensionMetadata(
                "cycle-b", "B", "1.0.0", "*", "b.Ext", "", "",
                List.of(new ExtensionDependency("cycle-a", "*", false)),
                ExtensionMetadata.DiscoveryMode.MANIFEST
        );
        assertThatThrownBy(() -> ExtensionDependencyResolver.validateAndSort(
                Map.of("cycle-a", cycleA, "cycle-b", cycleB), "0.1.0"
        ))
                .isInstanceOf(ExtensionException.class)
                .hasMessageContaining("Circular extension dependency detected");
    }
}
