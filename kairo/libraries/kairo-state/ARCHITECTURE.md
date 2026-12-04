# `kairo-state` — Arquitetura do Módulo

- **Responsabilidade:** Motor reativo sem *glitches* (`State<T>`, `Derived<T>`, `ObservableList<T>`), transações coalescidas (`State.transaction`), deteção de ciclos, política de thread (`UiScheduler`, `ConcurrencyPolicy`, `ReactiveRuntimeConfig`) e proteção bidirecional (`TwoWayLoopGuard`).
- **Dependências:** `kairo-core`, `kairo-lifecycle`.
- **Fronteira:** Núcleo neutro; plataformas injetam apenas a implementação de `UiScheduler` no arranque.
