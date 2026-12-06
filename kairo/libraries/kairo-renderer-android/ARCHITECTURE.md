# `kairo-renderer-android` — Arquitetura do Módulo

- **Responsabilidade:** Implementação Android da interface `Renderer` usando Views/Canvas Android, aplicação atómica de lotes com journal incremental `O(P)` (`BatchUndoJournal`), filtro no-op e propagação de limites relativos consciente da origem do pai, `LeafMeasurer` reutilizado entre frames (`RenderEngineStats`) com reposição segura das *scratch views* de medição (`KairoViewFactory`) e motor nativo C++17 via JNI (`src/main/cpp/kairo_render_engine.cpp`).
- **Dependências:** `kairo-renderer-api`, `kairo-state`, `kairo-components-input`, `kairo-resources`.
- **Fronteira:** Única camada de rendering autorizada a importar pacotes `android.*` e bibliotecas NDK/JNI (ver ADR-001).
