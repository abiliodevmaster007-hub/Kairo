# `kairo-renderer-windows` — Arquitetura do Módulo

- **Responsabilidade:** Implementação Windows da interface `Renderer` usando Win32 + DXGI + Direct2D 1.1 + DirectWrite via ponte JNI C++17 (`src/main/cpp/kairo_win_engine.cpp`), aplicação atómica de lotes com journal incremental `O(P)` (`BatchUndoJournal`), suporte a hover/foco/scroll/IME/DPI e `LeafMeasurer` apoiado em DirectWrite com degradação segura para JVM headless na CI Linux.
- **Dependências:** `kairo-renderer-api`, `kairo-state`, `kairo-components-input`, `kairo-resources`.
- **Fronteira:** Única camada de rendering autorizada a carregar a DLL nativa Win32/Direct2D e traduzir mensagens Win32 (`WM_*`, DPI, rato, teclado, IMM32) para `UIEvent` do Kairo.
