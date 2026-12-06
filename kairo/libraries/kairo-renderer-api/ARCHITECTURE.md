# `kairo-renderer-api` — Arquitetura do Módulo

- **Responsabilidade:** Contrato opaco entre o núcleo neutro (`KairoRuntime`) e todos os destinos gráficos (`Renderer`, `RenderPatch`, `RenderEngineStats`, `RendererCapabilities`).
- **Dependências:** `kairo-core`, `kairo-ir`, `kairo-style`, `kairo-layout`, `kairo-events`.
- **Fronteira:** Única ponte autorizada entre o núcleo neutro e `kairo-renderer-android` / `kairo-renderer-web`.
