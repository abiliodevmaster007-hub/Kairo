package dev.kairo.extensions.charts;

import dev.kairo.api.extension.ComponentRegistrar;
import dev.kairo.api.extension.IntegrationRegistry;
import dev.kairo.api.extension.KairoComponent;
import dev.kairo.api.extension.KairoContext;
import dev.kairo.api.extension.ExtensionMetadata;
import dev.kairo.api.extension.KairoIntegration;
import dev.kairo.api.extension.KairoService;
import dev.kairo.api.extension.RendererDelegate;
import dev.kairo.api.extension.ServiceRegistry;
import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.core.SourceLocation;
import dev.kairo.ir.NodeIR;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

final class ChartExtensionUnitTest {

    @Test
    void parsesSeriesAndExpandsChartIntoCardColumnRowAndLegend() {
        List<Double> values = ChartDataService.parseSeries("12, 48.5, invalid, 96");
        assertThat(values).containsExactly(12.0, 48.5, 96.0);
        assertThat(ChartDataService.parseSeries("   ")).isEmpty();

        ChartComponent chart = new ChartComponent();
        ComponentDescriptor descriptor = chart.describe("Chart");
        assertThat(descriptor.supportsProp("type")).isTrue();
        assertThat(descriptor.supportsProp("data")).isTrue();

        NodeIR invocation = new NodeIR(
                "Chart",
                "revChart",
                null,
                List.of("custom-cls"),
                Map.of("type", "bar", "title", "Monthly", "data", "10,50", "showLegend", "true"),
                Collections.emptyMap(),
                Collections.emptyMap(),
                null,
                Collections.emptyList(),
                SourceLocation.UNKNOWN
        );

        NodeIR expanded = chart.expand(invocation, Collections.emptyMap());
        assertThat(expanded.componentType()).isEqualTo("Card");
        assertThat(expanded.logicalId()).isEqualTo("revChart");
        assertThat(expanded.styleClasses()).contains("custom-cls", "kairo-chart", "kairo-chart-bar");
        assertThat(expanded.children()).hasSize(1);
        NodeIR col = expanded.children().get(0);
        assertThat(col.componentType()).isEqualTo("Column");
        assertThat(col.children()).hasSize(3);
        assertThat(col.children().get(0).properties().get("text")).isEqualTo("Monthly");
        assertThat(col.children().get(1).children()).hasSize(2);
        assertThat(col.children().get(2).properties().get("text")).isEqualTo("Chart[bar] (2 points)");
    }

    @Test
    void registersChartComponentAndServiceThroughChartsExtension() {
        ComponentRegistry registry = new ComponentRegistry();
        ChartsExtension ext = new ChartsExtension();
        ExtensionMetadata meta = new ExtensionMetadata(
                "charts", "Kairo Charts", "1.0.0", "*", ChartsExtension.class.getName());

        KairoContext ctx = new KairoContext() {
            private final CapabilityRegistry caps = new CapabilityRegistry();
            private KairoService registeredSvc;

            @Override public String kairoVersion() { return "0.1.0"; }
            @Override public ExtensionMetadata extensionMetadata() { return meta; }
            @Override public ComponentRegistrar components() {
                return new ComponentRegistrar() {
                    @Override public void register(String tag, Class<? extends KairoComponent> componentClass) {
                        registry.registerCustom(new ChartComponent().describe(tag), new ChartComponent()::expand);
                    }
                    @Override public void register(ComponentDescriptor descriptor) { registry.register(descriptor); }
                    @Override public void register(ComponentDescriptor descriptor, ComponentRegistry.CustomComponentExpander expander) {
                        registry.registerCustom(descriptor, expander);
                    }
                    @Override public void register(ComponentDescriptor descriptor, KairoComponent component) {
                        registry.registerCustom(descriptor, component::expand);
                    }
                    @Override public void registerDelegate(String tag, String backendName, RendererDelegate delegate) {}
                    @Override public boolean isRegistered(String tag) { return registry.contains(tag); }
                };
            }
            @Override public ServiceRegistry services() {
                return new ServiceRegistry() {
                    @Override public <T extends KairoService> void register(String id, Class<T> serviceType, T instance) {
                        registeredSvc = instance;
                    }
                    @Override @SuppressWarnings("unchecked") public <T> Optional<T> find(String id, Class<T> expectedType) {
                        return expectedType.isInstance(registeredSvc) ? Optional.of((T) registeredSvc) : Optional.empty();
                    }
                    @Override @SuppressWarnings("unchecked") public <T> Optional<T> find(Class<T> serviceType) {
                        return serviceType.isInstance(registeredSvc) ? Optional.of((T) registeredSvc) : Optional.empty();
                    }
                    @Override public Map<String, KairoService> all() { return Collections.emptyMap(); }
                };
            }
            @Override public IntegrationRegistry integrations() {
                return new IntegrationRegistry() {
                    @Override public void register(KairoIntegration integration) {}
                    @Override public Optional<KairoIntegration> find(String id) { return Optional.empty(); }
                    @Override public <T extends KairoIntegration> Optional<T> find(String id, Class<T> expectedType) { return Optional.empty(); }
                    @Override public Map<String, KairoIntegration> all() { return Collections.emptyMap(); }
                };
            }
            @Override public CapabilityRegistry capabilities() { return caps; }
            @Override public void onShutdown(AutoCloseable cleanupHook) {}
            @Override public void logInfo(String message) {}
            @Override public void logWarn(String message) {}
            @Override public void logError(String message, Throwable error) {}
        };

        ext.initialize(ctx);
        ext.register();
        assertThat(registry.contains("Chart")).isTrue();
        assertThat(ctx.services().find(ChartDataService.class)).isPresent();
        ext.shutdown();
    }
}
