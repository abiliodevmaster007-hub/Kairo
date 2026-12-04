# Receita: Como Construir Formulários com Vários Controlos e Validação

**Objetivo:** Combinar `Input`, `TextArea`, `Select`, `Switch` e `Checkbox` dentro de um formulário completo, com sincronização reativa, feedback por campo e `safeSnapshot()`.

---

## 1. Estrutura XML (`src/main/res/kairo/profile-form.xml`)

```xml
<Fragment id="profileFormFragment" target="com.exemplo.app.ProfileFormFragment" class="form-page">
  <Scroll axis="vertical">
    <Column class="form-body" gap="14" padding="20">
      <Text class="form-heading" value="Preferências do Projeto"/>

      <Form id="projectForm" validateOn="change" onSubmit="submitForm">
        <FormField name="projectName" label="Nome do projeto">
          <Input id="projectNameInput"
                 placeholder="Ex.: Kairo Portal"
                 value="{projectName}"
                 error="{projectNameHasError}"
                 onChange="onProjectNameChanged"/>
        </FormField>
        <Text class="err-text" if="{projectNameError != ''}" value="{projectNameError}"/>

        <FormField name="environment" label="Ambiente alvo">
          <Select id="envSelect"
                  options="Development,Staging,Production"
                  value="{environment}"
                  onChange="onEnvironmentChanged"/>
        </FormField>

        <FormField name="notes" label="Notas de lançamento">
          <TextArea id="notesArea"
                    rows="4"
                    maxLength="280"
                    placeholder="Descreve o resumo da versão..."
                    value="{notes}"
                    onChange="onNotesChanged"/>
        </FormField>

        <FormField name="apiToken" label="Token de integração" sensitive="true">
          <Input id="tokenInput"
                 type="password"
                 placeholder="kairo_live_..."
                 value="{apiToken}"
                 error="{tokenHasError}"
                 onChange="onTokenChanged"/>
        </FormField>
        <Text class="err-text" if="{tokenError != ''}" value="{tokenError}"/>

        <Switch id="telemetrySwitch"
                label="Ativar modo estrito de diagnóstico"
                checked="{strictDiagnostics}"
                onChange="onStrictChanged"/>

        <Checkbox id="confirmCheck"
                  label="Confirmo as alterações de configuração"
                  checked="{confirmed}"
                  onChange="onConfirmedChanged"/>

        <Row gap="10">
          <Button variant="secondary" onClick="resetForm">Repor</Button>
          <Button class="btn-save" enabled="{confirmed}" onClick="submitForm">Guardar</Button>
        </Row>
      </Form>

      <Card if="{summaryText != ''}" class="summary-card" padding="12">
        <Text value="{summaryText}"/>
      </Card>
    </Column>
  </Scroll>
</Fragment>
```

---

## 2. Estilização KCSS (`src/main/res/kairo/profile-form.css`)

```css
.form-page {
  background-color: #F8FAFC;
}

.form-body {
  background-color: #FFFFFF;
  border-radius: 12px;
}

.form-heading {
  font-size: 20px;
  font-weight: 700;
}

.err-text {
  color: #DC2626;
  font-size: 12px;
}

.btn-save {
  background-color: #1D4ED8;
  color: #FFFFFF;
  border-radius: 8px;
  padding: 10px;
}

.summary-card {
  background-color: #ECFDF5;
  border: 1px solid #86EFAC;
  border-radius: 8px;
}
```

---

## 3. Controller Java (`src/main/java/com/exemplo/app/ProfileFormFragment.java`)

```java
package com.exemplo.app;

import dev.kairo.annotations.UIState;
import dev.kairo.components.form.FormController;
import dev.kairo.components.form.FormController.FieldState;
import dev.kairo.components.form.FormController.ValidateOn;
import dev.kairo.components.form.FormController.Validators;
import dev.kairo.runtime.KairoScreen;

import java.util.Map;

public final class ProfileFormFragment extends KairoScreen {

    private final FormController form = new FormController(ValidateOn.CHANGE);
    private final FieldState projectNameField = form.field("projectName");
    private final FieldState tokenField = form.field("apiToken").sensitive(true);

    @UIState
    String environment = "Development";

    @UIState
    String notes = "";

    @UIState
    boolean strictDiagnostics = true;

    @UIState
    boolean confirmed = false;

    @UIState
    String summaryText = "";

    @UIState
    int version = 0;

    public ProfileFormFragment() {
        projectNameField.addValidator(Validators.required("Indica um nome de projeto."));
        projectNameField.addValidator(Validators.minLength(3, "Mínimo 3 caracteres."));

        tokenField.addValidator(Validators.required("O token é obrigatório."));
        tokenField.addValidator(Validators.minLength(10, "Token demasiado curto."));
    }

    public String projectName() { return projectNameField.value.get(); }
    public String projectNameError() { return orEmpty(projectNameField.error.get()); }
    public boolean projectNameHasError() { return projectNameField.hasError.get(); }

    public String apiToken() { return tokenField.value.get(); }
    public String tokenError() { return orEmpty(tokenField.error.get()); }
    public boolean tokenHasError() { return tokenField.hasError.get(); }

    public void onProjectNameChanged(String v) { form.setValue("projectName", v); version++; }
    public void onTokenChanged(String v) { form.setValue("apiToken", v); version++; }

    public void onEnvironmentChanged(String v) {
        environment = v == null || v.isBlank() ? "Development" : v;
    }

    public void onNotesChanged(String v) {
        notes = v == null ? "" : v;
    }

    public void onStrictChanged(Object v) {
        strictDiagnostics = parseBool(v);
    }

    public void onConfirmedChanged(Object v) {
        confirmed = parseBool(v);
    }

    public void submitForm() {
        boolean ok = form.submit(() -> {
            Map<String, String> snapshot = form.safeSnapshot();
            summaryText = "Guardado: " + snapshot.get("projectName")
                    + " | Ambiente: " + environment
                    + " | Token: " + snapshot.get("apiToken");
        });
        if (!ok) {
            summaryText = "";
        }
        version++;
    }

    public void resetForm() {
        form.reset();
        environment = "Development";
        notes = "";
        strictDiagnostics = true;
        confirmed = false;
        summaryText = "";
        version++;
    }

    private static boolean parseBool(Object v) {
        return v instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(v));
    }

    private static String orEmpty(String s) {
        return s == null ? "" : s;
    }
}
```

---

## 4. Erros comuns a evitar

1. **Assumir que `Switch` e `Checkbox` enviam sempre `Boolean` primitivo:** Conforme o adaptador de evento, `onChange` pode entregar `Boolean` ou `String`. Usar um helper `parseBool(Object)` funciona em ambas as plataformas.
2. **Passar opções mal formatadas em `<Select>`:** A propriedade `options` espera uma lista separada por vírgulas (`"Development,Staging,Production"`).
3. **Misturar `onInput` e `onChange` sem necessidade:** `onChange` já cobre a atualização controlada do campo na maioria dos cenários de formulário.
