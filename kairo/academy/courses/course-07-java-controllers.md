# Curso 07 — Java Controllers

**Objetivo:** Estruturar lógica limpa em `KairoScreen` e `KairoView<S>`, usando `@UIState`, `@Stateless`, `@UIExpose`, `@UIAction` e `FormController` de forma testável.

---

## Videoaulas

1. **Aula 7.1 — `KairoScreen` vs `KairoView<S>`** (12 min): Quando usar campos `@UIState` diretos e quando separar um controlador ou `record` de estado.
2. **Aula 7.2 — Exposição explícita e segura (`@UIExpose`, `@UIAction`, `@Stateless`)** (14 min).
3. **Aula 7.3 — Ciclo de vida do controlador (`onInitialize`, `onEnter`, `onExit`)** (12 min).

---

## Exemplo Prático

```java
package com.academy.controllers;

import dev.kairo.annotations.Stateless;
import dev.kairo.annotations.UIAction;
import dev.kairo.annotations.UIExpose;
import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

import java.time.format.DateTimeFormatter;

public final class ProfileController extends KairoScreen {

    @Stateless
    final DateTimeFormatter dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE;

    @UIState
    String displayName = "Ana Costa";

    @UIState
    boolean editing = false;

    @UIExpose(alias = "profileTitle")
    public String formattedHeader() {
        return "Perfil: " + displayName;
    }

    @UIAction("toggleEditMode")
    public void onToggleEdit() {
        editing = !editing;
    }
}
```

Uso no XML:
```xml
<Screen id="profile" target="com.academy.controllers.ProfileController">
  <Column gap="12" padding="20">
    <Text value="{profileTitle}"/>
    <Button onClick="toggleEditMode">{editing ? 'Concluir' : 'Editar'}</Button>
  </Column>
</Screen>
```

---

## Exercícios

1. Marca uma dependência auxiliar (ex.: um serviço ou formatador) com `@Stateless` e confirma que não entra no estado mutável inspecionado.
2. Cria um formulário usando `FormController` com 2 validadores encadeados (`Validators.compose(...)`) e testa `safeSnapshot()`.

---

## Mini-Projeto do Módulo

**Controlador de Formulário de Conta**: Nome, email, palavra-passe sensível e alternador de notificações com validação por campo.

## Ligação ao Projeto Final

Isola toda a lógica de validação e gestão de tarefas e utilizador do **Kairo TaskFlow** em controladores limpos.
