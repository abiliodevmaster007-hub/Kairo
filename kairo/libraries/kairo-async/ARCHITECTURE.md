# `kairo-async` — Arquitetura do Módulo

- **Responsabilidade:** Execução assíncrona cooperativa com cancelamento (`FutureState<T>`, `CancellationToken`, `KairoSchedulers`, `AsyncResult`) e fila offline-first durável (`OfflineSyncQueue`, `OfflineActionStore`, `FileOfflineActionStore`).
- **Dependências:** `kairo-core`, `kairo-state`, `kairo-lifecycle`.
- **Fronteira:** Núcleo neutro em Java 17; suporta agendamento em IO/Compute/UI sem APIs Android/Web diretas.
