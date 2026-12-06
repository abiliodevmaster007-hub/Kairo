# `kairo-style` — Arquitetura do Módulo

- **Responsabilidade:** Motor de cascata e resolução de estilos (`StyleEngine`, `ComputedStyle`, `StyleResolutionResult`, `ThemeRegistry`, `VisualState`, `ViewportCapabilities`), com pré-compilação indexada por `#id`/tipo/classe e cache LRU limitada (`resolutionCache`, `inlineStyleCache`).
- **Dependências:** `kairo-core`, `kairo-ir`, `kairo-css-parser`.
- **Fronteira:** Núcleo neutro; calcula estilos tipados por nó e estado visual (`PRESSED`, `FOCUSED`, `DISABLED`, `SELECTED`, `CHECKED`, `ERROR`) antes da entrega ao renderer.
