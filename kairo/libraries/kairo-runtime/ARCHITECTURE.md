# `kairo-runtime` — Arquitetura do Módulo

- **Responsabilidade:** Orquestrador central do framework (`KairoRuntime`, `KairoView<S>`, `KairoScreen`, `Reconciler`, `VirtualNode`, `ExpressionEvaluator`, `DeclarativeModelValidator`, `UIModelIntrospector`, `RuntimeMetrics`) mais transporte WebSocket RFC-6455 neutro para sessões de desenvolvimento (`dev.kairo.runtime.dev.*`).
- **Dependências:** `kairo-core`, `kairo-async`, `kairo-ir`, `kairo-style`, `kairo-state`, `kairo-events`, `kairo-lifecycle`, `kairo-layout`, `kairo-components-api`, `kairo-renderer-api`, `kairo-navigation`, `kairo-resources`, `kairo-xml`.
- **Fronteira:** Núcleo neutro; nunca referencia SDK Android, DOM Web ou bibliotecas gráficas concretas (compatível com Android API 16+ sem `java.util.Base64`).
