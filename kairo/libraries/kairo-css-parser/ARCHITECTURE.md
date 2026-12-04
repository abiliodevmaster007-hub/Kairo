# `kairo-css-parser` — Arquitetura do Módulo

- **Responsabilidade:** Parser do dialeto KCSS (`KairoCssParser`, `CssStylesheet`), blocos `Theme { ... }`, variáveis `token(...)`, cores `#RRGGBB`/`#AARRGGBB` e rejeição explícita de recursos exclusivos de browser (`z-index`, `calc()`, `grid`, `position: fixed`, `!important`, `@media`, `@keyframes`, combinadores `>`, `+`, `~`, `*`).
- **Dependências:** `kairo-core`, `kairo-ir`.
- **Fronteira:** Núcleo neutro; sem acoplamento a CSS de browser (ver ADR-002).
