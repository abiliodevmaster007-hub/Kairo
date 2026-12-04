# Receita: Como Navegar entre Páginas e Usar Shell com Fragmentos

**Objetivo:** Configurar rotas declarativas em `routes.xml`, navegar entre ecrãs passando argumentos tipados, proteger rotas com guardas de sessão e compor um shell persistente com `<TopBar>`, `<Slot>` e `<NavBar>`.

---

## 1. Definição das Rotas (`src/main/res/kairo/routes.xml`)

```xml
<Routes initial="home">
  <Route name="home" view="home.xml" transition="fade"/>

  <Route name="details"
         path="/items/{id}"
         view="details.xml"
         transition="slide"/>

  <Route name="workspace" view="workspace.xml" initialRoute="feed" transition="fade">
    <Route name="feed" view="fragments/feed.xml" slot="content" transition="fade"/>
    <Route name="settings" view="fragments/settings.xml" slot="content" transition="slide"/>
  </Route>
</Routes>
```

---

## 2. Shell Principal com `Slot` e `NavBar` (`src/main/res/kairo/workspace.xml`)

```xml
<Screen id="workspaceScreen" target="com.exemplo.app.WorkspaceScreen" class="shell-page">
  <TopBar class="app-topbar">
    <TopBarBack onClick="goHome"/>
    <TopBarTitle text="Área de Trabalho" subtitle="Navegação aninhada"/>
    <TopBarAction text="Detalhe #42" onClick="openSampleDetails"/>
  </TopBar>

  <Slot name="content"/>

  <NavBar class="bottom-nav">
    <NavItem route="feed" text="Feed"/>
    <NavItem route="settings" text="Definições"/>
  </NavBar>
</Screen>
```

---

## 3. Ecrã de Destino com Parâmetros (`src/main/res/kairo/details.xml`)

```xml
<Screen id="detailsScreen" target="com.exemplo.app.DetailsScreen" class="details-page">
  <TopBar class="app-topbar">
    <TopBarBack/>
    <TopBarTitle text="Detalhe do Item"/>
  </TopBar>

  <Column gap="12" padding="20">
    <Text class="detail-id" value="{itemHeader}"/>
    <Text class="detail-source" value="{originLabel}"/>
    <Button onClick="goBack">Voltar à página anterior</Button>
  </Column>
</Screen>
```

---

## 4. Controllers Java

### `WorkspaceScreen.java`

```java
package com.exemplo.app;

import dev.kairo.navigation.NavigationArgs;
import dev.kairo.runtime.KairoScreen;

public final class WorkspaceScreen extends KairoScreen {

    public void openSampleDetails() {
        NavigationArgs args = NavigationArgs.builder()
                .put("id", "42")
                .put("source", "workspace")
                .build();
        navigate().to("details", args);
    }

    public void goHome() {
        navigate().replace("home");
    }
}
```

### `DetailsScreen.java`

```java
package com.exemplo.app;

import dev.kairo.annotations.UIState;
import dev.kairo.navigation.NavigationArgs;
import dev.kairo.runtime.KairoScreen;

public final class DetailsScreen extends KairoScreen {

    @UIState
    String itemId = "desconhecido";

    @UIState
    String origin = "direto";

    @Override
    protected void onEnter(NavigationArgs args) {
        itemId = args.getString("id", "desconhecido");
        origin = args.getString("source", "direto");
    }

    public String itemHeader() {
        return "Item selecionado: #" + itemId;
    }

    public String originLabel() {
        return "Origem da navegação: " + origin;
    }

    public void goBack() {
        navigate().back();
    }
}
```

---

## 5. Proteger uma rota com Guard no arranque (`AppBootstrap.java`)

```java
runtime.router().addGuard(destination -> {
    if ("workspace".equals(destination.routeName()) && !sessionStore.isAuthenticated()) {
        return new Router.GuardDecision.Redirect("home");
    }
    return new Router.GuardDecision.Allow();
});
```

---

## 6. Como funciona

- **`routes.xml` com rotas aninhadas**: Quando navegas para `workspace`, o Kairo monta `workspace.xml` e resolve automaticamente `initialRoute="feed"` dentro de `<Slot name="content"/>`. Quando navegas depois para `settings`, apenas o `<Fragment>` dentro do slot `content` muda; o `TopBar` e a `NavBar` mantêm-se montados.
- **`onEnter(NavigationArgs args)`**: Recebe tanto os parâmetros de caminho (`/items/{id}`) como os argumentos passados explicitamente por `NavigationArgs`.
- **`navigate().back()`**: Consome o `BackStackEntry` anterior no `Router` e restaura o ecrã anterior com o seu histórico preservado.

---

## 7. Erros comuns a evitar

| Erro comum | Causa | Correção |
|---|---|---|
| Esquecer `<Slot name="content"/>` no shell | Os fragmentos filhos nunca aparecem visualmente | Declara o `<Slot>` com o mesmo `name` definido no atributo `slot` do `<Route>`. |
| Usar `target="com.exemplo.DetailsScreen"` sem construtor vazio | O `Router` não consegue instanciar o controller ao navegar | Mantém sempre um construtor público sem argumentos. |
| Usar `navigate().back()` quando a rota anterior tinha `history="false"` | Não existe entrada anterior na pilha para regressar | Usa `history="false"` apenas em splash/login com `replace(...)`. |
| Guardar estado crítico do ecrã anterior esperando `onInitialize()` outra vez | `onInitialize()` corre na criação; navegações recebem dados novos em `onEnter(NavigationArgs)` | Lê os parâmetros dentro de `onEnter(...)`. |
