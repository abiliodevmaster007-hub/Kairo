package dev.kairo.inspector;

import dev.kairo.annotations.UIState;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.input.InputComponents;
import dev.kairo.core.KairoId;
import dev.kairo.core.StableKey;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.lifecycle.Disposable;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.KairoView;
import dev.kairo.runtime.VirtualNode;
import dev.kairo.state.State;
import dev.kairo.style.ComputedStyle;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Supplier;

import static org.assertj.core.api.Assertions.assertThat;

final class TreeInspectorTest {

    public static final class SampleInspectorView extends KairoView<Void> {
        @UIState
        String username = "maria";

        @UIState
        String secretToken = "top-secret-jwt";

        public final State<Integer> clickCount = State.of(0);

        public void increment() {
            clickCount.set(clickCount.get() + 1);
            setState(() -> username = "maria-updated");
        }
    }

    @Test
    void redactsPasswordsTokensPinsAndSensitivePropsWithoutLeakingSecrets() {
        VirtualNode passwordInput = new VirtualNode(
                KairoId.next("userPassword"),
                "Input",
                "userPassword",
                StableKey.of("pw"),
                Map.of("type", "password", "value", "SuperSecret123!"),
                ComputedStyle.empty(),
                Set.of(),
                Map.of(),
                List.of()
        );
        VirtualNode apiTokenNode = new VirtualNode(
                KairoId.next("apiToken"),
                "Input",
                "apiToken",
                null,
                Map.of("value", "sk_live_987654321", "sensitive", "true"),
                ComputedStyle.empty(),
                Set.of(),
                Map.of(),
                List.of()
        );
        VirtualNode safeNode = new VirtualNode(
                KairoId.next("email"),
                "Input",
                "email",
                null,
                Map.of("value", "dev@kairo.dev"),
                ComputedStyle.empty(),
                Set.of(),
                Map.of(),
                List.of()
        );

        assertThat(SecretRedactor.redactNodeProp(passwordInput, "value", "SuperSecret123!"))
                .isEqualTo(SecretRedactor.REDACTED_MASK);
        assertThat(SecretRedactor.redactNodeProp(apiTokenNode, "value", "sk_live_987654321"))
                .isEqualTo(SecretRedactor.REDACTED_MASK);
        assertThat(SecretRedactor.redactNodeProp(safeNode, "value", "dev@kairo.dev"))
                .isEqualTo("dev@kairo.dev");
    }

    @Test
    void dumpBindingsMasksSecretsAndExposesSafeFields() {
        State<String> email = State.of("ana@kairo.dev");
        State<String> authToken = State.of("secret_bearer_token_abc");
        State<String> password = State.of("hunter2");

        KairoRuntime.ScreenModel model = new KairoRuntime.ScreenModel() {
            @Override
            public Map<String, Supplier<Object>> exposedBindings() {
                return Map.of("email", () -> email, "authToken", () -> authToken);
            }

            @Override
            public Map<String, State<String>> twoWayStringStates() {
                return Map.of("email", email, "password", password);
            }

            @Override
            public Map<String, Runnable> actions() {
                return Map.of();
            }
        };

        String dump = new TreeInspector().dumpBindings(model);
        assertThat(dump).contains("email = ana@kairo.dev");
        assertThat(dump).contains("authToken = ••••••");
        assertThat(dump).contains("bind:password = ••••••");
        assertThat(dump).doesNotContain("secret_bearer_token_abc");
        assertThat(dump).doesNotContain("hunter2");
    }

    @Test
    void masksCredentialShapedValuesAndHandlesFailingBindingsInInspector() {
        assertThat(SecretRedactor.redactBindingValue("header", "Bearer abc.def.ghi"))
                .isEqualTo(SecretRedactor.REDACTED_MASK);
        assertThat(SecretRedactor.redactBindingValue("field", "AIzaSyDummyValue123"))
                .isEqualTo(SecretRedactor.REDACTED_MASK);

        KairoRuntime.ScreenModel flakyModel = new KairoRuntime.ScreenModel() {
            @Override
            public Map<String, Supplier<Object>> exposedBindings() {
                return Map.of(
                        "safe", () -> "ok",
                        "broken", () -> { throw new IllegalStateException("eval boom"); }
                );
            }

            @Override public Map<String, State<String>> twoWayStringStates() { return Map.of(); }
            @Override public Map<String, Runnable> actions() { return Map.of(); }
        };

        String dump = new TreeInspector().dumpBindings(flakyModel);
        assertThat(dump).contains("safe = ok");
        assertThat(dump).contains("broken = <error: eval boom>");
    }

    @Test
    void collectSnapshotAndJsonInspectUiStateMaskSecretsAndNotifyFrameListeners() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        AtomicInteger frameCommits = new AtomicInteger(0);
        Disposable frameSub = runtime.addFrameListener(frameCommits::incrementAndGet);

        String xml = """
                <Screen id="rootScreen">
                  <Text id="greeting" class="headline" value="{username}"/>
                  <Input id="secretInput" type="password" value="{secretToken}"/>
                </Screen>
                """;
        var doc = new KairoXmlParser().parseDocument("inspector_view.xml", xml);
        CssStylesheet sheet = new KairoCssParser().parse(".headline { color: #38BDF8; font-size: 18px; }");
        SampleInspectorView view = new SampleInspectorView();

        runtime.mount(doc, sheet, view, LayoutConstraints.fixed(400, 700));
        assertThat(frameCommits.get()).isEqualTo(1);

        TreeInspector inspector = new TreeInspector();
        TreeInspector.InspectorSnapshot initialSnap = inspector.collectSnapshot(runtime, renderer);
        assertThat(initialSnap.consistent()).isTrue();
        assertThat(initialSnap.performance().leafMeasureCalls()).isEqualTo(2);
        assertThat(initialSnap.performance().p95TotalMillis()).isGreaterThanOrEqualTo(0.0);
        assertThat(initialSnap.stateEntries())
                .anySatisfy(e -> {
                    assertThat(e.name()).isEqualTo("username");
                    assertThat(e.value()).isEqualTo("maria");
                })
                .anySatisfy(e -> {
                    assertThat(e.name()).isEqualTo("secretToken");
                    assertThat(e.value()).isEqualTo(SecretRedactor.REDACTED_MASK);
                });

        String json = inspector.snapshotJson("sess-1", runtime, renderer);
        assertThat(json).contains("\"type\":\"inspectorSnapshot\"");
        assertThat(json).contains("\"active\":true");
        assertThat(json).contains("\"sessionId\":\"sess-1\"");
        assertThat(json).contains("\"leafMeasureMillis\":");
        assertThat(json).contains("\"layoutMeasureMillis\":");
        assertThat(json).contains("\"p95TotalMillis\":");
        assertThat(json).contains("\"framesOver16Ms\":");
        assertThat(json).contains("\"leafMeasureCalls\":2");
        assertThat(json).contains("\"username\"");
        assertThat(json).contains("\"maria\"");
        assertThat(json).contains(SecretRedactor.REDACTED_MASK);
        assertThat(json).doesNotContain("top-secret-jwt");

        String traceJson = inspector.styleTraceJson("sess-1", runtime, "greeting");
        assertThat(traceJson).contains("\"type\":\"styleTrace\"");
        assertThat(traceJson).contains("\"found\":true");
        assertThat(traceJson).contains("#38BDF8");

        view.increment();
        assertThat(frameCommits.get()).isGreaterThanOrEqualTo(2);

        String updatedJson = inspector.snapshotJson("sess-1", runtime, renderer);
        assertThat(updatedJson).contains("maria-updated");
        assertThat(updatedJson).doesNotContain("top-secret-jwt");

        frameSub.dispose();
        runtime.destroy();
    }
}
