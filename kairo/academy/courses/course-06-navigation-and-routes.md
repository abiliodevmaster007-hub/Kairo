# Curso 06 — Navigation and Routes

**Objetivo:** Construir aplicações multi-ecrã com `routes.xml`, parâmetros dinâmicos, shell persistente (`TopBar` + `Slot` + `NavBar`), `NavigationArgs` e guardas de acesso.

---

## Videoaulas

1. **Aula 6.1 — Rotas nomeadas e rotas com parâmetros (`/items/{id}`)** (12 min).
2. **Aula 6.2 — Shell persistente com `<Slot>` e `<Fragment>`** (15 min): Trocar apenas o conteúdo central mantendo a barra superior/inferior.
3. **Aula 6.3 — Pilha de histórico, `replace`, `clearAndTo` e `RouteGuard`** (15 min).

---

## Exemplo Prático

```xml
<Routes initial="login">
  <Route name="login" view="login.xml" history="false" transition="fade"/>
  <Route name="app" view="shell.xml" initialRoute="tasks" transition="fade">
    <Route name="tasks" view="fragments/tasks.xml" slot="content" transition="fade"/>
    <Route name="settings" view="fragments/settings.xml" slot="content" transition="slide"/>
  </Route>
  <Route name="taskDetail" path="/tasks/{taskId}" view="task-detail.xml" transition="slide"/>
</Routes>
```

```java
// Navegar com argumentos a partir de um controller:
navigate().to("taskDetail", NavigationArgs.builder().put("taskId", "t-104").build());

// Proteger rotas no arranque:
runtime.router().addGuard(dest -> {
    if ("app".equals(dest.routeName()) && !authService.isLoggedIn()) {
        return new Router.GuardDecision.Redirect("login");
    }
    return new Router.GuardDecision.Allow();
});
```

---

## Exercícios

1. Adiciona uma terceira aba `"profile"` ao shell acima usando `<NavItem route="profile" text="Perfil"/>`.
2. Implementa `onEnter(NavigationArgs args)` num ecrã de detalhe para ler `taskId` e mostrar um botão `Voltar` com `navigate().back()`.

---

## Mini-Projeto do Módulo

**App de 3 Áreas**: Ecrã de boas-vindas sem histórico (`history="false"`), Shell com 2 abas em `<Slot>` e um ecrã de detalhe acessível a partir de qualquer aba.

## Ligação ao Projeto Final

Monta toda a estrutura de rotas e shell principal do **Kairo TaskFlow**.
