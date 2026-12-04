# `kairo-core` — Arquitetura do Módulo

- **Responsabilidade:** Primitivas fundamentais partilhadas por todo o pipeline: identificadores (`KairoId`, `StableKey`, `ComponentIdentity`), diagnósticos estruturados (`Diagnostic`, `SourceLocation`) e resultados (`Result`).
- **Dependências:** `kairo-annotations`.
- **Fronteira:** Núcleo neutro sem imports Android, Swing, JavaFX ou Web.
- **Regras:** Todas as identidades estáveis de lista devem passar por `StableKey` (não nulo e não vazio).
