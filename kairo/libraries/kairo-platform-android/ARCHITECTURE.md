# `kairo-platform-android` — Arquitetura do Módulo

- **Responsabilidade:** Host Android que liga ciclo de vida nativo (`KairoMainActivity`, `AndroidPlatformHost`), `AndroidMainScheduler` (`UiScheduler`), carregamento de assets (`AndroidResourceLoader` envolto em `OverlayResourceLoader`), persistência offline e ponte de Hot Reload exclusiva de debug (`AndroidDevBridgeCapability` + `AndroidDevErrorOverlay`).
- **Dependências:** Núcleo Kairo completo + `kairo-renderer-android`.
- **Fronteira:** Fronteira Android; aplica `ReactiveRuntimeConfig.setUiScheduler(...)` e restringe rede/overlay de dev estritamente a builds com `FLAG_DEBUGGABLE` ativo.
