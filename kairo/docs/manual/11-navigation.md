# Capítulo 11 — Navigation

## O que é
O sistema de navegação declarativa (`kairo-navigation`) coordena transições entre ecrãs completos (`Screen`) e fragmentos encaixados (`Fragment` dentro de `<Slot>`), com histórico (*back stack*), parâmetros de rota e *guards* de proteção.

## Porque existe
Permite definir todo o mapa da aplicação num único ficheiro (`routes.xml`) e navegar com comandos simples (`navigate().to("profile")`), preservando barras superiores, menus e drawers sem recriar o ecrã inteiro.

## Quando utilizar
Em qualquer aplicação com dois ou mais ecrãs ou com shell persistente (TopBar + Bottom NavBar + conteúdo variável).

## Como utilizar

### 1. Definir `routes.xml`
```xml
<Routes initial="login">
  <Route name="login" view="login.xml" history="false" transition="fade"/>
  <Route name="main" view="main.xml" initialRoute="dashboard" transition="fade">
    <Route name="dashboard" view="fragments/dashboard.xml" slot="content" transition="fade"/>
    <Route name="tasks" view="fragments/tasks.xml" slot="content" transition="slide"/>
    <Route name="userDetail" path="/users/:id" view="fragments/user.xml" slot="content"/>
  </Route>
</Routes>
```

### 2. Declarar o `<Slot>` no shell (`main.xml`)
```xml
<Screen id="mainScreen" target="com.exemplo.MainScreen">
  <Column style="width: fill; height: fill;">
    <TopBar>...</TopBar>
    <Slot name="content" style="width: fill; grow: 1;"/>
    <NavBar>
      <NavItem route="dashboard" text="Início"/>
      <NavItem route="tasks" text="Tarefas"/>
    </NavBar>
  </Column>
</Screen>
```

### 3. Navegar no Java (`KairoView` / `KairoScreen`)
```java
navigate().to("tasks");
navigate().to("userDetail", NavigationArgs.of("id", "42"));
navigate().replace("main");       // Substitui o ecrã atual sem voltar atrás
navigate().back();                // Volta no histórico
navigate().clearAndTo("login");   // Limpa histórico completo (logout)
```

### Route Guards (ex: rotas autenticadas)
```java
runtime.navigation().addGuard(dest -> {
    if ("profile".equals(dest.routeName()) && !session.isLoggedIn()) {
        return new Router.GuardDecision.Redirect("login");
    }
    return new Router.GuardDecision.Allow();
});
```

## Exemplos práticos
Num `Fragment`, pode ler argumentos da rota através de `onEnter`:
```java
@Override
protected void onEnter(NavigationArgs args) {
    String userId = args.getString("id", "");
}
```

## Erros comuns
- **Chamar `navigate()` dentro do construtor da classe Java:** a `NavigationController` só é anexada quando o `KairoRuntime` monta a vista. Use `onEnter(NavigationArgs)` ou ações de utilizador.
- **Esquecer `slot="content"` em rotas filhas:** sem `slot`, a rota tenta substituir o ecrã inteiro em vez de montar o fragmento dentro do `<Slot>`.

## Limitações conhecidas
- Na v1, transições visuais (`fade`, `slide`) são registadas nos metadados do `Router` e repassadas ao renderer; animações personalizadas complexas entre elementos partilhados (*shared-element transitions*) estão planeadas para v2.
