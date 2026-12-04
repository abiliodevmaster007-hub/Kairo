# `kairo-layout` — Arquitetura do Módulo

- **Responsabilidade:** Motor de cálculo geométrico neutro (`LayoutEngine`, `LayoutBounds`, `LayoutConstraints`), suportando fluxos verticais, horizontais, sobreposição (`Stack`/`Box`), `padding`, `gap` e alinhamento.
- **Dependências:** `kairo-core`, `kairo-style`.
- **Fronteira:** Núcleo neutro; não depende de `MeasureSpec` do Android nem do motor de layout do browser.
