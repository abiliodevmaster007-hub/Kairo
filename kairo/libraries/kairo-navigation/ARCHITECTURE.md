# `kairo-navigation` — Arquitetura do Módulo

- **Responsabilidade:** Motor de roteamento (`Router`, `NavigationController`, `NavigationArgs`, `Transition`) com suporte a `<Routes>`/`<Route>`, rotas aninhadas em `<Slot>`, histórico/back-stack e `RouteGuard` (`Allow`, `Redirect`, `Block`).
- **Dependências:** `kairo-core`, `kairo-state`, `kairo-components-api`.
- **Fronteira:** Núcleo neutro; estado de navegação (`current`, `canGoBack`) exposto como `State`/`Derived`.
