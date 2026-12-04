# `kairo-runtime` — Arquitetura do Módulo

- **Responsabilidade:** Orquestrador central do framework (`KairoRuntime`, `KairoView<S>`, `KairoScreen`, `Reconciler`, `VirtualNode`, `ExpressionEvaluator`, `DeclarativeModelValidator`, `UIModelIntrospector`, `RuntimeMetrics`).
- **Dependências:** `kairo-core`, `kairo-async`, `kairo-ir`, `kairo-style`, `kairo-state`, `kairo-events`, `kairo-lifecycle`, `kairo-layout`, `kairo-components-api`, `kairo-renderer-api`, `kairo-navigation`, `kairo-resources`, `kairo-xml`.
- **Fronteira:** Núcleo neutro; nunca referencia SDK Android, DOM Web ou bibliotecas gráficas concretas.
