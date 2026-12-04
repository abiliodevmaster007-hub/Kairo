# `kairo-platform-android` — Arquitetura do Módulo

- **Responsabilidade:** Host Android que liga ciclo de vida nativo, `AndroidMainScheduler` (`UiScheduler`), carregamento de assets e `kairo-renderer-android` ao `KairoRuntime`.
- **Dependências:** Núcleo Kairo completo + `kairo-renderer-android`.
- **Fronteira:** Fronteira Android; aplica `ReactiveRuntimeConfig.setUiScheduler(...)` sem expor tipos Android às apps declarativas.
