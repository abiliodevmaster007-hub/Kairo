package dev.kairo.runtime;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.input.InputComponents;
import dev.kairo.core.Diagnostic;
import dev.kairo.core.KairoId;
import dev.kairo.css.CssStylesheet;
import dev.kairo.events.CommonEvents;
import dev.kairo.ir.IRDocument;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.state.ObservableList;
import dev.kairo.state.State;
import dev.kairo.testkit.EventTestDriver;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.Fixtures;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

final class XmlTurbinadoPhaseTest {

    // -------------------------------------------------------------------------
    // Phase 1-3: Zero-boilerplate KairoView + State<T> + auto two-way + typed action
    // -------------------------------------------------------------------------

    static final class ReactiveFieldView extends KairoView<Void> {
        final State<String> name = State.of("Inicial");
        final State<String> callbackLog = State.of("");
        final State<Boolean> agreed = State.of(false);

        public void onNameChanged(String value) {
            callbackLog.set("changed:" + value);
        }

        public void onSubmit() {
            callbackLog.set("submitted:" + name.get() + ":" + agreed.get());
        }
    }

    @Test
    void bindsReactiveFieldsAutomaticallyWithoutManualMapsOrBindPrefix() {
        ComponentRegistry registry = baseRegistry();
        String xml = """
                <Screen id="root">
                  <Column>
                    <Input id="nameInput" value="{state.name}" onChange="onNameChanged"/>
                    <Text id="nameMirror">{state.name}</Text>
                    <Text id="logText">{state.callbackLog}</Text>
                    <Checkbox id="agreeCheck" checked="{state.agreed}" label="Aceito"/>
                    <Button id="goBtn" onClick="onSubmit">Enviar</Button>
                  </Column>
                </Screen>
                """;
        IRDocument doc = new KairoXmlParser().parseDocument("reactive.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        ReactiveFieldView view = new ReactiveFieldView();
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        EventTestDriver driver = new EventTestDriver(renderer);

        runtime.mountValidated(doc, CssStylesheet.empty(), view, Fixtures.STANDARD_PHONE);
        assertThat(renderer.findByLogicalId("nameMirror").props.get("text")).isEqualTo("Inicial");

        driver.typeText("nameInput", "Ana");
        assertThat(view.name.get()).isEqualTo("Ana");
        assertThat(view.callbackLog.get()).isEqualTo("changed:Ana");
        assertThat(renderer.findByLogicalId("nameMirror").props.get("text")).isEqualTo("Ana");

        var check = renderer.findByLogicalId("agreeCheck");
        renderer.dispatch(new CommonEvents.ChangeEvent<>(check.id(), false, true));
        assertThat(view.agreed.get()).isTrue();

        driver.click("goBtn");
        assertThat(view.callbackLog.get()).isEqualTo("submitted:Ana:true");

        runtime.destroy();
    }

    // -------------------------------------------------------------------------
    // Phase 1-4 & 11 target DX: Immutable KairoView<RecordState> + ternaries + if
    // -------------------------------------------------------------------------

    record AuthUiState(String email, String password, String message, boolean loading) {
        AuthUiState withEmail(String next) { return new AuthUiState(next, password, message, loading); }
        AuthUiState withPassword(String next) { return new AuthUiState(email, next, message, loading); }
        AuthUiState clearMessage() { return new AuthUiState(email, password, "", loading); }
        AuthUiState withMessage(String next) { return new AuthUiState(email, password, next, loading); }
        AuthUiState withLoading(boolean next) { return new AuthUiState(email, password, message, next); }
        boolean canSubmit() { return !loading && !email.isBlank() && !password.isBlank(); }
    }

    static final class TargetAuthView extends KairoView<AuthUiState> {
        @Override
        protected AuthUiState initialState() {
            return new AuthUiState("", "", "", false);
        }

        public void onEmailChanged(String value) {
            setState(s -> s.withEmail(value).clearMessage());
        }

        public void onPasswordChanged(String value) {
            setState(s -> s.withPassword(value).clearMessage());
        }

        public void onSubmit() {
            if (!state().email().contains("@")) {
                setState(s -> s.withMessage("Introduza um email válido."));
                return;
            }
            setState(s -> s.withLoading(true).withMessage("Sessão pronta."));
        }
    }

    @Test
    void executesExactTargetXmlAndJavaContractWithTernaryAndConditionalFeedback() {
        ComponentRegistry registry = baseRegistry();
        String xml = """
                <Column id="root" class="screen">
                  <Text class="title">Entrar na conta</Text>
                  <Input id="email" hint="Email" value="{state.email}" onChange="onEmailChanged"/>
                  <Input id="password" type="password" hint="Palavra-passe" value="{state.password}" onChange="onPasswordChanged"/>
                  <Text id="feedback" if="{state.message != ''}">{state.message}</Text>
                  <Button id="submit" enabled="{state.canSubmit}" onClick="onSubmit">
                    {state.loading ? "A autenticar..." : "Entrar"}
                  </Button>
                </Column>
                """;
        IRDocument doc = new KairoXmlParser().parseDocument("auth.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        TargetAuthView view = new TargetAuthView();
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        EventTestDriver driver = new EventTestDriver(renderer);

        runtime.mountValidated(doc, CssStylesheet.empty(), view, Fixtures.STANDARD_PHONE);
        assertThat(renderer.findByLogicalId("feedback")).isNull();
        assertThat(renderer.findByLogicalId("submit").props.get("enabled")).isEqualTo("false");
        assertThat(renderer.findByLogicalId("submit").props.get("text")).isEqualTo("Entrar");

        driver.typeText("email", "invalido");
        driver.typeText("password", "123456");
        assertThat(renderer.findByLogicalId("submit").props.get("enabled")).isEqualTo("true");

        driver.click("submit");
        assertThat(renderer.findByLogicalId("feedback")).isNotNull();
        assertThat(renderer.findByLogicalId("feedback").props.get("text")).isEqualTo("Introduza um email válido.");

        driver.typeText("email", "dev@kairo.dev");
        assertThat(renderer.findByLogicalId("feedback")).isNull();

        driver.click("submit");
        assertThat(renderer.findByLogicalId("feedback").props.get("text")).isEqualTo("Sessão pronta.");
        assertThat(renderer.findByLogicalId("submit").props.get("text")).isEqualTo("A autenticar...");

        runtime.destroy();
    }

    // -------------------------------------------------------------------------
    // Phase 5 & 10: Conditional subtree unmounting & immediate listener disposal
    // -------------------------------------------------------------------------

    static final class ConditionalView extends KairoView<Void> {
        final State<Boolean> visiblePanel = State.of(true);
        final State<String> globalTitle = State.of("Global OK");
    }

    @Test
    void conditionalIfRemovesSubtreeAndDisposesScopedListenersImmediately() {
        ComponentRegistry registry = baseRegistry();
        String xml = """
                <Screen id="root">
                  <Text id="globalTitle">{state.globalTitle}</Text>
                  <Column id="panel" if="{state.visiblePanel}">
                    <Button id="panelBtn">Ação</Button>
                  </Column>
                </Screen>
                """;
        IRDocument doc = new KairoXmlParser().parseDocument("cond_cleanup.xml", xml);
        ConditionalView view = new ConditionalView();
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);

        runtime.mountValidated(doc, CssStylesheet.empty(), view, Fixtures.STANDARD_PHONE);
        KairoId panelBtnId = renderer.findByLogicalId("panelBtn").id();
        AtomicInteger clicks = new AtomicInteger();
        runtime.addEventListener(panelBtnId, CommonEvents.ClickEvent.class, e -> clicks.incrementAndGet());
        assertThat(runtime.listenerCount(panelBtnId)).isEqualTo(1);

        view.visiblePanel.set(false);
        assertThat(renderer.findByLogicalId("panel")).isNull();
        assertThat(renderer.findByLogicalId("panelBtn")).isNull();
        assertThat(runtime.listenerCount(panelBtnId)).isZero();
        assertThat(runtime.ownedNodeScopeCount()).isZero();
        assertThat(renderer.findByLogicalId("globalTitle").props.get("text")).isEqualTo("Global OK");

        view.visiblePanel.set(true);
        assertThat(renderer.findByLogicalId("panelBtn")).isNotNull();

        runtime.destroy();
        assertThat(runtime.lifecycleScope().isDestroyed()).isTrue();
        assertThat(runtime.ownedNodeScopeCount()).isZero();
    }

    // -------------------------------------------------------------------------
    // Phase 6: Dependency graph avoids re-evaluating unaffected bindings
    // -------------------------------------------------------------------------

    static final class SelectiveCounterView extends KairoView<Void> {
        final State<String> title = State.of("Título Fixo");
        final State<Integer> counter = State.of(0);
    }

    @Test
    void changingCounterDoesNotReEvaluateUnrelatedTitleBinding() {
        ComponentRegistry registry = baseRegistry();
        String xml = """
                <Screen id="root">
                  <Text id="title">{state.title}</Text>
                  <Text id="counter">{state.counter}</Text>
                </Screen>
                """;
        IRDocument doc = new KairoXmlParser().parseDocument("selective.xml", xml);
        SelectiveCounterView view = new SelectiveCounterView();
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);

        runtime.mountValidated(doc, CssStylesheet.empty(), view, Fixtures.STANDARD_PHONE);
        runtime.resetExpressionEvaluationCount();

        view.counter.set(42);
        assertThat(renderer.findByLogicalId("counter").props.get("text")).isEqualTo("42");
        assertThat(renderer.findByLogicalId("title").props.get("text")).isEqualTo("Título Fixo");
        assertThat(runtime.expressionEvaluationCount()).isEqualTo(1L);

        runtime.destroy();
    }

    // -------------------------------------------------------------------------
    // Phase 7: Declarative <Item for="state.users" key="id"> incremental loops
    // -------------------------------------------------------------------------

    public record UserItem(int id, String name) {}

    static final class UsersListView extends KairoView<Void> {
        final ObservableList<UserItem> users = ObservableList.of(List.of(
                new UserItem(1, "Alice"),
                new UserItem(2, "Bruno"),
                new UserItem(3, "Carla")
        ));
        final List<Integer> openedIds = new ArrayList<>();

        public void openUser(int id) {
            openedIds.add(id);
        }
    }

    @Test
    void itemForLoopReconcilesIncrementallyAndPassesItemArgToAction() {
        ComponentRegistry registry = baseRegistry();
        String xml = """
                <Screen id="root">
                  <Column id="usersList">
                    <Item for="state.users" key="id">
                      <Row class="user-row">
                        <Text>{item.name}</Text>
                        <Button onClick="openUser(item.id)">Abrir</Button>
                      </Row>
                    </Item>
                  </Column>
                </Screen>
                """;
        IRDocument doc = new KairoXmlParser().parseDocument("users.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        UsersListView view = new UsersListView();
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.mountValidated(doc, CssStylesheet.empty(), view, Fixtures.STANDARD_PHONE);

        var rows = runtime.currentTree().children().get(0).children();
        assertThat(rows).hasSize(3);
        KairoId brunoRowId = rows.get(1).id();
        KairoId brunoButtonId = rows.get(1).children().get(1).id();

        renderer.dispatch(new CommonEvents.ClickEvent(brunoButtonId));
        assertThat(view.openedIds).containsExactly(2);

        // Reorder [Carla, Alice, Bruno] -> zero CreateNode or RemoveNode patches
        view.users.setAll(List.of(
                new UserItem(3, "Carla"),
                new UserItem(1, "Alice"),
                new UserItem(2, "Bruno")
        ));
        List<RenderPatch> reorderPatches = runtime.patchHistory().get(runtime.patchHistory().size() - 1);
        assertThat(reorderPatches)
                .noneMatch(p -> p instanceof RenderPatch.CreateNode || p instanceof RenderPatch.RemoveNode);
        assertThat(runtime.currentTree().children().get(0).children().get(2).id()).isEqualTo(brunoRowId);

        // Add Diana -> creates only Diana's row, keeping Bruno intact
        view.users.add(new UserItem(4, "Diana"));
        assertThat(runtime.currentTree().children().get(0).children()).hasSize(4);

        runtime.destroy();
    }

    // -------------------------------------------------------------------------
    // Phase 8: Declarative <component name="..."> with isolated props, events, slots
    // -------------------------------------------------------------------------

    static final class ComponentsScreenView extends KairoView<Void> {
        final State<String> email = State.of("");
        final State<String> password = State.of("");
        final State<String> note = State.of("Conteúdo do slot");

        public void onEmailChanged(String val) {
            email.set("email:" + val);
        }

        public void onPasswordChanged(String val) {
            password.set("pass:" + val);
        }
    }

    @Test
    void declarativeComponentsIsolateInstancePropsEventsAndSlots() {
        ComponentRegistry registry = baseRegistry();
        String xml = """
                <kairo>
                  <component name="AppInput">
                    <Column class="app-input">
                      <Text class="label">{label}</Text>
                      <Input value="{value}" hint="{hint}" onChange="onChange"/>
                    </Column>
                  </component>

                  <component name="PanelBox">
                    <Card>
                      <Text>{title}</Text>
                      <slot/>
                    </Card>
                  </component>

                  <Screen id="root">
                    <AppInput id="emailField" label="Email" hint="Email" value="{state.email}" onChange="onEmailChanged"/>
                    <AppInput id="passField" label="Password" hint="Password" value="{state.password}" onChange="onPasswordChanged"/>
                    <PanelBox id="infoPanel" title="Painel">
                      <Text id="slotChild">{state.note}</Text>
                    </PanelBox>
                  </Screen>
                </kairo>
                """;
        IRDocument doc = new KairoXmlParser().parseDocument("components.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();

        ComponentsScreenView view = new ComponentsScreenView();
        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.mountValidated(doc, CssStylesheet.empty(), view, Fixtures.STANDARD_PHONE);

        VirtualNode screen = runtime.currentTree();
        VirtualNode emailComp = screen.children().get(0);
        VirtualNode passComp = screen.children().get(1);
        assertThat(emailComp.children().get(0).props().get("text")).isEqualTo("Email");
        assertThat(passComp.children().get(0).props().get("text")).isEqualTo("Password");
        assertThat(renderer.findByLogicalId("slotChild").props.get("text")).isEqualTo("Conteúdo do slot");

        // Trigger input on first AppInput only -> invokes onEmailChanged without touching passField
        KairoId emailInnerInput = emailComp.children().get(1).id();
        renderer.dispatch(new CommonEvents.InputEvent(emailInnerInput, "a@b.c", 5, 5));
        assertThat(view.email.get()).isEqualTo("email:a@b.c");
        assertThat(view.password.get()).isEmpty();

        runtime.destroy();
    }

    // -------------------------------------------------------------------------
    // Phase 9: Type diagnostics, missing properties, private & ambiguous actions
    // -------------------------------------------------------------------------

    static final class DiagnosticTestView extends KairoView<AuthUiState> {
        @Override
        protected AuthUiState initialState() {
            return new AuthUiState("user@kairo.dev", "123456", "", false);
        }

        private void secretAction() {}
        public void overloadedAction() {}
        public void overloadedAction(String arg) {}
        public void needsInt(int count) {}
    }

    @Test
    void reportsStructuredDiagnosticsForTypeMismatchMissingPropsAndInvalidActions() {
        ComponentRegistry registry = baseRegistry();
        String brokenXml = """
                <Screen id="broken">
                  <Button id="submit" enabled="{state.email}" onClick="doesNotExist">Enviar</Button>
                  <Text id="missingProp">{state.nonExistent}</Text>
                  <Button id="privBtn" onClick="secretAction">Privado</Button>
                  <Button id="ambBtn" onClick="overloadedAction">Ambíguo</Button>
                  <Button id="argBtn" onClick="needsInt(state.email)">TipoErrado</Button>
                  <Text id="constTxt">{'const'}</Text>
                </Screen>
                """;
        IRDocument doc = new KairoXmlParser().parseDocument("broken.xml", brokenXml);
        KairoRuntime runtime = new KairoRuntime(registry, new FakeRenderer());

        Diagnostic.Bag diag = runtime.validate(doc, new DiagnosticTestView());
        assertThat(diag.hasErrors()).isTrue();
        assertThat(diag.all())
                .extracting(Diagnostic::code)
                .contains(
                        "BIND_TYPE_MISMATCH",
                        "BIND_UNKNOWN_PROPERTY",
                        "ACTION_NOT_FOUND",
                        "ACTION_PRIVATE",
                        "ACTION_AMBIGUOUS",
                        "ACTION_ARG_MISMATCH",
                        "BIND_CONSTANT_EXPR"
                );

        Diagnostic typeMismatch = diag.all().stream()
                .filter(d -> "BIND_TYPE_MISMATCH".equals(d.code()))
                .findFirst()
                .orElseThrow();
        assertThat(typeMismatch.message())
                .contains("File: broken.xml")
                .contains("Element: <Button id=\"submit\">")
                .contains("Property: enabled")
                .contains("Expected: Boolean")
                .contains("Received: String")
                .contains("Expression: state.email");
    }

    private static ComponentRegistry baseRegistry() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        return registry;
    }
}
