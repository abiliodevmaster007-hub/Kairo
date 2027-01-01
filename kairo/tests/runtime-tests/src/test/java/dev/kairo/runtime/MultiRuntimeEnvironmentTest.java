package dev.kairo.runtime;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.css.CssStylesheet;
import dev.kairo.events.CommonEvents;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.state.ConcurrencyPolicy;
import dev.kairo.state.KairoRuntimeEnvironment;
import dev.kairo.state.State;
import dev.kairo.state.UiScheduler;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

final class MultiRuntimeEnvironmentTest {

    @Test
    void separateRuntimesOperateUnderIndependentSchedulersWithoutStaticCrossTalk() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);

        List<String> executionsA = new CopyOnWriteArrayList<>();
        List<String> executionsB = new CopyOnWriteArrayList<>();

        UiScheduler schedulerA = new UiScheduler() {
            private final ThreadLocal<Boolean> onUiThread = ThreadLocal.withInitial(() -> false);

            @Override
            public boolean isUiThread() {
                return onUiThread.get();
            }

            @Override
            public void execute(Runnable task) {
                executionsA.add("runtimeA-scheduler");
                boolean prev = onUiThread.get();
                onUiThread.set(true);
                try {
                    task.run();
                } finally {
                    onUiThread.set(prev);
                }
            }

            @Override
            public void executeDelayed(Runnable task, long delayMillis) {
                execute(task);
            }
        };

        UiScheduler schedulerB = new UiScheduler() {
            private final ThreadLocal<Boolean> onUiThread = ThreadLocal.withInitial(() -> false);

            @Override
            public boolean isUiThread() {
                return onUiThread.get();
            }

            @Override
            public void execute(Runnable task) {
                executionsB.add("runtimeB-scheduler");
                boolean prev = onUiThread.get();
                onUiThread.set(true);
                try {
                    task.run();
                } finally {
                    onUiThread.set(prev);
                }
            }

            @Override
            public void executeDelayed(Runnable task, long delayMillis) {
                execute(task);
            }
        };

        KairoRuntimeEnvironment envA = KairoRuntimeEnvironment.builder()
                .uiScheduler(schedulerA)
                .concurrencyPolicy(ConcurrencyPolicy.DISPATCH_TO_UI)
                .build();

        KairoRuntimeEnvironment envB = KairoRuntimeEnvironment.builder()
                .uiScheduler(schedulerB)
                .concurrencyPolicy(ConcurrencyPolicy.DISPATCH_TO_UI)
                .build();

        FakeRenderer rendererA = new FakeRenderer();
        FakeRenderer rendererB = new FakeRenderer();

        KairoRuntime runtimeA = new KairoRuntime(registry, rendererA, envA);
        KairoRuntime runtimeB = new KairoRuntime(registry, rendererB, envB);

        String xml = """
                <Screen id="root">
                  <Column id="col">
                    <Text id="label" value="{{ count }}"/>
                    <Button id="btn" onClick="increment">Add</Button>
                  </Column>
                </Screen>
                """;
        var doc = new KairoXmlParser().parse("app.xml", xml);

        State<Integer> countA = State.of(100);
        State<Integer> countB = State.of(200);

        KairoRuntime.ScreenModel modelA = new KairoRuntime.ScreenModel() {
            @Override
            public Map<String, Supplier<Object>> exposedBindings() {
                return Map.of("count", () -> countA);
            }

            @Override
            public Map<String, State<String>> twoWayStringStates() {
                return Map.of();
            }

            @Override
            public Map<String, Runnable> actions() {
                return Map.of("increment", () -> countA.set(countA.peek() + 1));
            }
        };

        KairoRuntime.ScreenModel modelB = new KairoRuntime.ScreenModel() {
            @Override
            public Map<String, Supplier<Object>> exposedBindings() {
                return Map.of("count", () -> countB);
            }

            @Override
            public Map<String, State<String>> twoWayStringStates() {
                return Map.of();
            }

            @Override
            public Map<String, Runnable> actions() {
                return Map.of("increment", () -> countB.set(countB.peek() + 1));
            }
        };

        runtimeA.mount(doc.root(), CssStylesheet.empty(), modelA, Fixtures.STANDARD_PHONE);
        runtimeB.mount(doc.root(), CssStylesheet.empty(), modelB, Fixtures.STANDARD_PHONE);

        assertThat(rendererA.findByLogicalId("label").props.get("value")).isEqualTo("100");
        assertThat(rendererB.findByLogicalId("label").props.get("value")).isEqualTo("200");

        // Dispatch click to runtimeA
        FakeRenderer.FakeNode btnA = rendererA.findByLogicalId("btn");
        runtimeA.dispatchEvent(new CommonEvents.ClickEvent(btnA.id()));

        assertThat(rendererA.findByLogicalId("label").props.get("value")).isEqualTo("101");
        assertThat(rendererB.findByLogicalId("label").props.get("value")).isEqualTo("200");
        assertThat(executionsA).isNotEmpty();
        assertThat(executionsB).isEmpty(); // Runtime B had zero executions

        // Dispatch click to runtimeB
        FakeRenderer.FakeNode btnB = rendererB.findByLogicalId("btn");
        runtimeB.dispatchEvent(new CommonEvents.ClickEvent(btnB.id()));

        assertThat(rendererA.findByLogicalId("label").props.get("value")).isEqualTo("101");
        assertThat(rendererB.findByLogicalId("label").props.get("value")).isEqualTo("201");
        assertThat(executionsB).isNotEmpty();
    }
}
