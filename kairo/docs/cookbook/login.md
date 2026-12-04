# Receita: Como Criar um Formulário de Login Completo

**Objetivo:** Construir uma tela de login funcional com validação de email e palavra-passe, estado de carregamento, mensagens de erro reativas e redirecionamento para o ecrã principal.

---

## 1. Estrutura XML (`src/main/res/kairo/login.xml`)

```xml
<Screen id="loginScreen" target="com.exemplo.app.LoginScreen" class="login-page">
  <Column id="cardContainer" class="login-card" gap="12" padding="24">
    <Text id="title" class="login-title" value="Entrar na Conta"/>
    <Text id="subtitle" class="login-subtitle" value="Usa as tuas credenciais para continuar"/>

    <Input id="emailInput"
           class="login-field"
           type="email"
           label="Email"
           placeholder="nome@empresa.com"
           value="{email}"
           error="{hasEmailError}"
           onChange="onEmailChanged"/>

    <Input id="passwordInput"
           class="login-field"
           type="password"
           label="Palavra-passe"
           placeholder="Mínimo 6 caracteres"
           value="{password}"
           error="{hasPasswordError}"
           onChange="onPasswordChanged"
           onSubmit="submitLogin"/>

    <Text id="errorBanner"
          class="error-banner"
          if="{errorMessage != ''}"
          value="{errorMessage}"/>

    <Row class="loading-row" align="center" gap="8" if="{loading}">
      <Progress indeterminate="true"/>
      <Text value="A autenticar..."/>
    </Row>

    <Button id="submitBtn"
            class="primary-button"
            enabled="{canSubmit}"
            onClick="submitLogin">{loading ? 'A entrar...' : 'Entrar'}</Button>
  </Column>
</Screen>
```

---

## 2. Estilização KCSS (`src/main/res/kairo/login.css`)

```css
Theme {
  color.bg: #F4F7FB;
  color.surface: #FFFFFF;
  color.primary: #2563EB;
  color.primaryPressed: #1D4ED8;
  color.text: #0F172A;
  color.muted: #64748B;
  color.danger: #DC2626;
  color.dangerBg: #FEF2F2;
  color.border: #CBD5E1;
  radius.md: 10px;
}

.login-page {
  background-color: token(color.bg);
  padding: 24px;
}

.login-card {
  background-color: token(color.surface);
  border-radius: token(radius.md);
  border: 1px solid token(color.border);
}

.login-title {
  font-size: 24px;
  font-weight: 700;
  color: token(color.text);
}

.login-subtitle {
  font-size: 14px;
  color: token(color.muted);
}

.login-field {
  border-radius: token(radius.md);
}

.error-banner {
  background-color: token(color.dangerBg);
  color: token(color.danger);
  padding: 10px;
  border-radius: 8px;
  font-size: 13px;
}

.primary-button {
  background-color: token(color.primary);
  color: #FFFFFF;
  border-radius: token(radius.md);
  padding: 12px;
}

.primary-button:pressed {
  background-color: token(color.primaryPressed);
}

.primary-button:disabled {
  opacity: 0.5;
}
```

---

## 3. Controller Java (`src/main/java/com/exemplo/app/LoginScreen.java`)

```java
package com.exemplo.app;

import dev.kairo.annotations.UIState;
import dev.kairo.async.FutureState;
import dev.kairo.runtime.KairoScreen;

public final class LoginScreen extends KairoScreen {

    private final FutureState<Boolean> authRequest = new FutureState<>();

    @UIState
    String email = "";

    @UIState
    String password = "";

    @UIState
    String errorMessage = "";

    @UIState
    boolean hasEmailError = false;

    @UIState
    boolean hasPasswordError = false;

    @UIState
    boolean loading = false;

    @Override
    protected void onInitialize() {
        authRequest
                .onSuccess(ok -> {
                    loading = false;
                    if (Boolean.TRUE.equals(ok)) {
                        navigate().replace("dashboard");
                    } else {
                        hasPasswordError = true;
                        errorMessage = "Credenciais inválidas.";
                    }
                })
                .onError(err -> {
                    loading = false;
                    errorMessage = "Falha ao ligar ao servidor: " + err.getMessage();
                });
    }

    @Override
    protected void onExit() {
        authRequest.cancel();
    }

    public boolean canSubmit() {
        return !loading && !email.isBlank() && !password.isBlank();
    }

    public void onEmailChanged(String value) {
        email = value == null ? "" : value;
        hasEmailError = false;
        errorMessage = "";
    }

    public void onPasswordChanged(String value) {
        password = value == null ? "" : value;
        hasPasswordError = false;
        errorMessage = "";
    }

    public void submitLogin() {
        if (loading) {
            return;
        }

        String normalizedEmail = email.trim();
        if (!normalizedEmail.contains("@") || !normalizedEmail.contains(".")) {
            hasEmailError = true;
            errorMessage = "Introduz um endereço de email válido.";
            return;
        }

        if (password.length() < 6) {
            hasPasswordError = true;
            errorMessage = "A palavra-passe precisa de pelo menos 6 caracteres.";
            return;
        }

        loading = true;
        errorMessage = "";

        authRequest.launch(token -> {
            // Simulação de pedido HTTP fora da UI thread
            Thread.sleep(300);
            token.throwIfCancelled();
            return "demo@kairo.dev".equalsIgnoreCase(normalizedEmail) && "123456".equals(password);
        });
    }
}
```

---

## 4. Como funciona

1. **Estado declarativo com `@UIState`**: Cada vez que `email`, `password`, `errorMessage` ou `loading` muda dentro do controller, o Kairo agenda automaticamente uma nova avaliação da árvore virtual (Virtual UI Tree).
2. **Expressão segura no botão**: `enabled="{canSubmit}"` invoca o método público `canSubmit()` sem precisar de escrever `&&` dentro de XML.
3. **Execução assíncrona segura**: `launch(...)` corre o trabalho bloqueante fora da thread principal e garante que os callbacks de sucesso e erro atualizam o `@UIState` de volta na thread de UI.
4. **`navigate().replace("dashboard")`**: Troca o ecrã de login pelo painel principal removendo o login da pilha de histórico, para que o botão "Voltar" não regresse ao formulário já autenticado.

---

## 5. Erros comuns a evitar

| Erro comum | Sintoma | Como corrigir |
|---|---|---|
| Escrever `enabled="{!loading && !email.isBlank()}"` no XML | Erro de parsing XML (`The entity name must immediately follow the '&'`) | Usa `&amp;&amp;` ou, melhor ainda, cria um método Java `canSubmit()`. |
| Esquecer `navigate().replace(...)` e usar `navigate().to(...)` | O utilizador clica em "Voltar" e volta ao ecrã de login | Usa `replace(...)` após autenticação bem-sucedida. |
| Usar `z-index`, `calc()` ou `box-shadow` no `.css` | Erro de validação KCSS no arranque | Usa apenas propriedades suportadas pelo KCSS (`elevation`, tokens em `Theme { ... }`). |
| Fazer `Thread.sleep` ou chamadas de rede diretamente em `submitLogin()` | Bloqueia a UI e falha na política de concorrência | Executa trabalho demorado com `launch(...)` ou `FutureState<T>`. |
| Registar password em logs de debug | Fuga de credenciais | Nunca imprima `password`; para formulários estruturados, marca o campo como `sensitive="true"`. |
