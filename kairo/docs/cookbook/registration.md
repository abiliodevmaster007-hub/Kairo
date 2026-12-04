# Receita: Como Criar um Registo de Utilizador com Validação Segura

**Objetivo:** Construir um ecrã de criação de conta usando `<Form>`, `<FormField>` e `FormController` para validar nome, email, palavra-passe e confirmação de palavra-passe com redação automática de campos sensíveis.

---

## 1. Estrutura XML (`src/main/res/kairo/register.xml`)

```xml
<Screen id="registerScreen" target="com.exemplo.app.RegisterScreen" class="register-page">
  <Scroll axis="vertical">
    <Column class="register-container" gap="16" padding="24">
      <Text class="page-title" value="Criar Nova Conta"/>

      <Form id="registerForm" validateOn="blur" onSubmit="handleSubmit">
        <FormField name="name" label="Nome completo" helperText="Como aparecerá no teu perfil">
          <Input id="nameInput"
                 placeholder="Ex.: Maria Silva"
                 value="{nameValue}"
                 error="{nameHasError}"
                 onChange="onNameChanged"
                 onFocus="onNameFocus"/>
        </FormField>
        <Text class="field-error" if="{nameError != ''}" value="{nameError}"/>

        <FormField name="email" label="Email profissional">
          <Input id="emailInput"
                 type="email"
                 placeholder="maria@empresa.com"
                 value="{emailValue}"
                 error="{emailHasError}"
                 onChange="onEmailChanged"/>
        </FormField>
        <Text class="field-error" if="{emailError != ''}" value="{emailError}"/>

        <FormField name="password" label="Palavra-passe" sensitive="true">
          <Input id="passwordInput"
                 type="password"
                 placeholder="Mínimo 8 caracteres"
                 value="{passwordValue}"
                 error="{passwordHasError}"
                 onChange="onPasswordChanged"/>
        </FormField>
        <Text class="field-error" if="{passwordError != ''}" value="{passwordError}"/>

        <FormField name="confirmPassword" label="Confirmar palavra-passe" sensitive="true">
          <Input id="confirmInput"
                 type="password"
                 placeholder="Repete a palavra-passe"
                 value="{confirmValue}"
                 error="{confirmHasError}"
                 onChange="onConfirmChanged"/>
        </FormField>
        <Text class="field-error" if="{confirmError != ''}" value="{confirmError}"/>

        <Checkbox id="termsCheck"
                  label="Aceito os Termos de Utilização e Política de Privacidade"
                  checked="{acceptedTerms}"
                  error="{termsError}"
                  onChange="onTermsChanged"/>

        <Row gap="12" padding="8">
          <Button id="btnReset" variant="secondary" onClick="resetAll">Limpar</Button>
          <Button id="btnCreate"
                  class="btn-submit"
                  enabled="{canSubmit}"
                  onClick="handleSubmit">Criar Conta</Button>
        </Row>
      </Form>

      <Text id="statusMsg" class="status-ok" if="{statusMessage != ''}" value="{statusMessage}"/>
    </Column>
  </Scroll>
</Screen>
```

---

## 2. Estilização KCSS (`src/main/res/kairo/register.css`)

```css
Theme {
  color.bg: #F8FAFC;
  color.card: #FFFFFF;
  color.primary: #0F766E;
  color.error: #B91C1C;
  color.ok: #15803D;
  color.border: #CBD5E1;
}

.register-page {
  background-color: token(color.bg);
}

.register-container {
  background-color: token(color.card);
  border: 1px solid token(color.border);
  border-radius: 12px;
  padding: 24px;
}

.page-title {
  font-size: 22px;
  font-weight: 700;
}

.field-error {
  color: token(color.error);
  font-size: 12px;
}

.status-ok {
  color: token(color.ok);
  font-size: 14px;
  font-weight: 600;
}

.btn-submit {
  background-color: token(color.primary);
  color: #FFFFFF;
  border-radius: 8px;
  padding: 12px;
}
```

---

## 3. Controller Java (`src/main/java/com/exemplo/app/RegisterScreen.java`)

```java
package com.exemplo.app;

import dev.kairo.annotations.UIState;
import dev.kairo.components.form.FormController;
import dev.kairo.components.form.FormController.FieldState;
import dev.kairo.components.form.FormController.ValidateOn;
import dev.kairo.components.form.FormController.Validators;
import dev.kairo.runtime.KairoScreen;

import java.util.Map;

public final class RegisterScreen extends KairoScreen {

    private final FormController form = new FormController(ValidateOn.BLUR);
    private final FieldState nameField = form.field("name");
    private final FieldState emailField = form.field("email");
    private final FieldState passwordField = form.field("password").sensitive(true);
    private final FieldState confirmField = form.field("confirmPassword").sensitive(true);

    @UIState
    boolean acceptedTerms = false;

    @UIState
    boolean termsError = false;

    @UIState
    String statusMessage = "";

    @UIState
    int syncTick = 0;

    public RegisterScreen() {
        nameField.addValidator(Validators.required("O nome é obrigatório."));
        nameField.addValidator(Validators.minLength(3, "Introduz pelo menos 3 caracteres."));

        emailField.addValidator(Validators.required("O email é obrigatório."));
        emailField.addValidator(Validators.email("Formato de email inválido."));

        passwordField.addValidator(Validators.required("A palavra-passe é obrigatória."));
        passwordField.addValidator(Validators.minLength(8, "Mínimo de 8 caracteres."));

        confirmField.addValidator(Validators.required("Confirma a tua palavra-passe."));
        confirmField.addValidator(Validators.matches(passwordField, "As palavras-passe não coincidem."));
    }

    private void syncUi() {
        syncTick++;
    }

    public String nameValue() { return nameField.value.get(); }
    public String nameError() { return orEmpty(nameField.error.get()); }
    public boolean nameHasError() { return nameField.hasError.get(); }

    public String emailValue() { return emailField.value.get(); }
    public String emailError() { return orEmpty(emailField.error.get()); }
    public boolean emailHasError() { return emailField.hasError.get(); }

    public String passwordValue() { return passwordField.value.get(); }
    public String passwordError() { return orEmpty(passwordField.error.get()); }
    public boolean passwordHasError() { return passwordField.hasError.get(); }

    public String confirmValue() { return confirmField.value.get(); }
    public String confirmError() { return orEmpty(confirmField.error.get()); }
    public boolean confirmHasError() { return confirmField.hasError.get(); }

    public boolean canSubmit() {
        return !form.submitting.get() && acceptedTerms;
    }

    public void onNameChanged(String value) { form.setValue("name", value); syncUi(); }
    public void onNameFocus(boolean focused) { if (!focused) { form.blur("name"); syncUi(); } }
    public void onEmailChanged(String value) { form.setValue("email", value); syncUi(); }
    public void onPasswordChanged(String value) { form.setValue("password", value); syncUi(); }
    public void onConfirmChanged(String value) { form.setValue("confirmPassword", value); syncUi(); }

    public void onTermsChanged(Object checked) {
        acceptedTerms = checked instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(checked));
        if (acceptedTerms) {
            termsError = false;
        }
    }

    public void handleSubmit() {
        statusMessage = "";
        if (!acceptedTerms) {
            termsError = true;
            return;
        }
        boolean valid = form.submit(() -> {
            Map<String, String> auditSafe = form.safeSnapshot();
            // safeSnapshot() substitui password e confirmPassword por "••••••"
            statusMessage = "Conta preparada para " + auditSafe.get("name") + " (" + auditSafe.get("email") + ")";
        });
        if (!valid) {
            statusMessage = "";
        }
        syncUi();
    }

    public void resetAll() {
        form.reset();
        acceptedTerms = false;
        termsError = false;
        statusMessage = "";
        syncUi();
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }
}
```

---

## 4. Pontos-chave da Receita

- **`Validators.matches(passwordField, ...)`**: Compara dinamicamente o campo de confirmação com o valor atual de `passwordField`.
- **`sensitive(true)` + `sensitive="true"`**: Tanto o `FormController` como o `TreeInspector` ocultam o conteúdo real dos campos marcados como sensíveis (`safeSnapshot()` devolve `"••••••"`).
- **`FormController.submit(Runnable)`**: Marca todos os campos como `touched`, valida tudo numa única `State.transaction(...)` e só executa o callback se todos os validadores passarem.

---

## 5. Erros comuns a evitar

1. **Usar `Scroll` com vários filhos diretos:** `<Scroll>` aceita apenas **1 filho** (`ChildrenPolicy.SINGLE`). Envolve sempre os elementos internos num `<Column>`.
2. **Validar confirmação apenas com o valor antigo:** Como `Validators.matches` lê `other.value.get()` durante `validate()`, garante que chamas `form.validateAll()` ao submeter mesmo que o utilizador edite a palavra-passe depois da confirmação.
3. **Imprimir `form.field("password").value.get()` em logs:** Usa sempre `form.safeSnapshot()` quando precisares de inspecionar ou auditar os valores submetidos.
