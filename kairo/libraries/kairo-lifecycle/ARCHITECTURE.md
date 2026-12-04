# `kairo-lifecycle` — Arquitetura do Módulo

- **Responsabilidade:** Contratos de ciclo de vida e limpeza determinística de recursos (`LifecycleScope`, `Disposable`).
- **Dependências:** `kairo-core`.
- **Fronteira:** Núcleo neutro; permite vincular subscrições reativas e tarefas `FutureState` ao tempo de vida de montagens de ecrã/fragmento.
