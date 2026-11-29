package dev.kairo.xml;

import dev.kairo.ir.IRDocument;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

final class KairoXmlPipelineTest {
    @Test
    void parsesDocumentWithImportsStyleAndSourceLocations() {
        String xml = """
                <kairo>
                  <import component="dev.kairo.gallery.UserCard" as="UserCard"/>
                  <style src="styles/login.kcss"/>
                  <Screen id="login" class="login-page">
                    <Column gap="16" padding="24">
                      <Text id="title" value="Entrar"/>
                      <Input id="email" bind:value="email" placeholder="Email"/>
                      <Button id="submit" disabled="{{ !canSubmit }}" onClick="submit">Entrar</Button>
                    </Column>
                  </Screen>
                </kairo>
                """;

        IRDocument doc = new KairoXmlParser().parseDocument("login.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();
        assertThat(doc.styleImports()).containsExactly("styles/login.kcss");
        assertThat(doc.componentImports()).containsEntry("UserCard", "dev.kairo.gallery.UserCard");
        assertThat(doc.root().componentType()).isEqualTo("Screen");
        assertThat(doc.root().sourceLocation().file()).isEqualTo("login.xml");
        assertThat(doc.root().sourceLocation().line()).isEqualTo(4);
    }

    @Test
    void rejectsDtdAndExternalEntitiesForXxeSafety() {
        String malicious = """
                <?xml version="1.0"?>
                <!DOCTYPE foo [ <!ENTITY xxe SYSTEM "file:///etc/passwd"> ]>
                <Screen id="bad"><Text value="&xxe;"/></Screen>
                """;

        IRDocument doc = new KairoXmlParser().parseDocument("evil.xml", malicious);
        assertThat(doc.diagnostics().hasErrors()).isTrue();
        assertThat(doc.diagnostics().all()).anyMatch(d -> d.code().equals("XML_SYNTAX"));
    }

    @Test
    void rejectsUnsafeExpressionsAndWebOnlyInlineCss() {
        String xml = """
                <Screen id="s1">
                  <Text id="t1" style="float: left; position: fixed;" value="{{ Runtime.getRuntime().exec() }}"/>
                </Screen>
                """;

        IRDocument doc = new KairoXmlParser().parseDocument("bad_expr.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isTrue();
        assertThat(doc.diagnostics().all())
                .extracting(d -> d.code())
                .contains("STYLE_WEB_CSS_UNSUPPORTED", "EXPR_UNSAFE");
    }

    @Test
    void reportsDiagnosticWhenXmlSourceIsNull() {
        IRDocument doc = new KairoXmlParser().parseDocument("missing.xml", null);
        assertThat(doc.diagnostics().hasErrors()).isTrue();
        assertThat(doc.root()).isNull();
        assertThat(doc.diagnostics().all())
                .extracting(d -> d.code())
                .contains("XML_NULL_SOURCE");
    }

    @Test
    void parsesSingleBraceBindingsTernariesLoopsAndComponentDefinitions() {
        String xml = """
                <kairo>
                  <component name="AppInput">
                    <Column class="field">
                      <Text>{label}</Text>
                      <Input value="{value}" hint="{hint}" onChange="onChange"/>
                    </Column>
                  </component>

                  <Screen id="home">
                    <AppInput id="emailField" label="Email" hint="you@kairo.dev" value="{state.email}" onChange="onEmailChanged"/>
                    <Text id="greeting">Olá {state.name}!</Text>
                    <Button id="submit" enabled="{state.canSubmit}" onClick="onSubmit">
                      {state.loading ? "A autenticar..." : "Entrar"}
                    </Button>
                    <Item for="state.users" key="id">
                      <Text>{item.name}</Text>
                    </Item>
                  </Screen>
                </kairo>
                """;

        IRDocument doc = new KairoXmlParser().parseDocument("turbinado.xml", xml);
        assertThat(doc.diagnostics().hasErrors()).isFalse();
        assertThat(doc.componentDefinitions()).containsKey("AppInput");
        assertThat(doc.root().children()).hasSize(4);

        var button = doc.root().children().get(2);
        assertThat(button.bindings().get("enabled").expression()).isEqualTo("state.canSubmit");
        assertThat(button.bindings().get("text").expression())
                .isEqualTo("state.loading ? \"A autenticar...\" : \"Entrar\"");

        var greeting = doc.root().children().get(1);
        assertThat(greeting.bindings().get("text").expression())
                .contains("\"Olá \"")
                .contains("(state.name)");

        var itemLoop = doc.root().children().get(3);
        assertThat(itemLoop.componentType()).isEqualTo("Item");
        assertThat(itemLoop.bindings().get("for").expression()).isEqualTo("state.users");
        assertThat(itemLoop.stableKeyExpr()).isEqualTo("id");
    }
}
