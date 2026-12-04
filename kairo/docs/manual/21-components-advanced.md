# Capítulo 21 — Components Advanced

## O que é
Os componentes estruturais avançados de navegação (`kairo-components-navigation`) — `TopBar`, `NavBar`, `Drawer` e `FloatActionButton` — além de propriedades de acessibilidade (`accessibilityLabel`) e elevação.

## Porque existe
Permite montar a arquitetura visual completa de uma aplicação móvel ou web (cabeçalho com ações, barra inferior por abas, gaveta lateral e botão flutuante) de forma declarativa, mantendo acessibilidade nativa e estilização total em `.kcss`.

## Quando utilizar
Em ecrãs principais (*shells*) com múltiplas rotas internas ligadas a um `<Slot>`.

## Como utilizar

### `TopBar` e subcomponentes
Aceita `TopBarLeading`, `TopBarCenter`, `TopBarTrailing`, `TopBarLogo`, `TopBarTitle`, `TopBarBack`, `TopBarAction` e `TopBarActions`:
```xml
<TopBar id="appTopBar" class="topbar">
  <TopBarLeading>
    <TopBarAction id="menuBtn" text="☰" onClick="toggleDrawer"/>
    <TopBarLogo src="images/kairo_emblem.png"/>
  </TopBarLeading>
  <TopBarCenter>
    <TopBarTitle text="{currentTitle}" subtitle="{currentSubtitle}"/>
  </TopBarCenter>
  <TopBarTrailing>
    <TopBarAction id="profileBtn" text="AD" onClick="openProfile"/>
  </TopBarTrailing>
</TopBar>
```

### `NavBar` e `Drawer`
- `<NavBar>` contém `<NavItem route="..." text="..." selected="{...}"/>`. Ao clicar num `NavItem` com `route`, o Kairo gera automaticamente `navigate('...')` se `onClick` não for sobrescrito.
- `<Drawer>` organiza secções com `DrawerHeader`, `DrawerSection`, `DrawerItem`, `DrawerSubItem`, `DrawerDivider`, `DrawerBadge` e `DrawerFooter`.

### `FloatActionButton`
Colocado tipicamente dentro de um `<Stack>` raiz:
```xml
<FloatActionButton id="shellFab" class="shell-fab" text="+" position="bottom-end" onClick="onFabClick"/>
```

## Exemplos práticos
Veja a implementação completa e responsiva (testada de `360x711` até desktop `1280x800`) em `/kairo/examples/login-slice/src/main/res/kairo/main.xml`.

## Erros comuns
- **Colocar `<Drawer>` dentro de `<Column>` normal em vez de `<Stack>`:** numa `Column`, o Drawer empurra o restante conteúdo para baixo em vez de sobrepor o ecrã. Use sempre `<Stack>` como contentor raiz do shell.
- **Esquecer `accessibilityLabel` em botões só com ícones ou símbolos (`☰`, `+`):** prejudica leitores de ecrã Android e Web.

## Limitações conhecidas
- Na v1, a animação de abertura/fecho do `Drawer` usa renderização condicional instantânea (`if="{drawerOpen}"`); transições com gesto de arrasto lateral (*swipe-to-open*) ficam para versões futuras.
