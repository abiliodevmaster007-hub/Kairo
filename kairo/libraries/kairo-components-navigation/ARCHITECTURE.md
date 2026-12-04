# `kairo-components-navigation` — Arquitetura do Módulo

- **Responsabilidade:** Regista e expande componentes estruturais de navegação e shell (`Screen`, `Fragment`, `Slot`, `TopBar*`, `NavBar`, `NavItem`, `Drawer*`, `FloatActionButton`) para primitivas de layout (`Row`, `Column`, `Button`, `Text`, `Image`).
- **Dependências:** `kairo-core`, `kairo-ir`, `kairo-components-api`.
- **Fronteira:** Núcleo neutro; usa `registry.registerCustom(...)` para expandir widgets compostos no IR antes da avaliação de runtime.
