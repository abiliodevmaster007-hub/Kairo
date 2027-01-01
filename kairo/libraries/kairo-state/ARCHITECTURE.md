# `kairo-state` — Arquitetura do Módulo

- **Responsabilidade:** Motor reativo sem *glitches* (`State<T>`, `Derived<T>`, `ObservableList<T>`), transações coalescidas (`State.transaction`), deteção de ciclos, isolamento de execução por instância (`KairoRuntimeEnvironment`), política de thread (`UiScheduler`, `ConcurrencyPolicy`, `ReactiveRuntimeConfig`) e proteção bidirecional (`TwoWayLoopGuard`).
- **Dependências:** `kairo-core`, `kairo-lifecycle`.
- **Fronteira:** Núcleo neutro; plataformas injetam a implementação de `UiScheduler` no `KairoRuntimeEnvironment` da instância ou globalmente no arranque.
