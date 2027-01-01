# Architecture Decision Records (ADRs)

Os **ADRs** registam as decisões estruturais irreversíveis ou de alto impacto do framework Kairo, preservando o contexto, as alternativas consideradas e as consequências para futuros contribuidores.

| ID | Decisão | Estado |
|---|---|---|
| [ADR-001](./ADR-001-neutral-core-architecture.md) | Núcleo 100% neutro de plataforma validado por ArchUnit | Aceite |
| [ADR-002](./ADR-002-kcss-dialect-without-web-quirks.md) | Dialeto KCSS estrito sem propriedades acopladas ao DOM Web | Aceite |
| [ADR-003](./ADR-003-safe-introspection-and-expression-ast.md) | Introspeção explícita e AST restrita de expressões XML | Aceite |
| [ADR-004](./ADR-004-virtual-list-windowing-and-recycling.md) | Diff incremental por `StableKey` e janela virtualizada em listas | Aceite |
| [ADR-005](./ADR-005-offline-first-queue-and-devtools-protocol.md) | Fila offline-first durável e protocolo isolado `/devtools` | Aceite |
| [ADR-006](./ADR-006-runtime-environment-and-scheduler-isolation.md) | Isolamento de scheduler e configurações por instância com `KairoRuntimeEnvironment` | Aceite |
| [ADR-007](./ADR-007-capability-registry-ownership-and-extension-trust.md) | Propriedade explícita em `CapabilityRegistry` e política de confiança de extensões | Aceite |
| [ADR-008](./ADR-008-model-metadata-provider-aot-preparation.md) | Abstração de metadados de modelo para preparação AOT (`ModelMetadataProvider`) | Aceite |
| [ADR-009](./ADR-009-typed-rendering-api-and-render-backend.md) | API tipada de renderização e contrato de backend gráfico para a v2 (`TypedValue`, `TypedRenderPatch`, `RenderBackend`) | Aceite |
