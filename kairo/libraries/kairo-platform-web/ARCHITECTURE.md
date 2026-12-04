# `kairo-platform-web` — Arquitetura do Módulo

- **Responsabilidade:** Servidor HTTP + WebSocket para execução Web (`KairoWebServer`, `WebSessionManager`), hot reload de `.xml`/`.css` e canal isolado de inspeção em tempo real `/devtools` e `/devtools/snapshot.json` (ver ADR-005).
- **Dependências:** Módulos do núcleo Kairo, `kairo-inspector` e `kairo-renderer-web`.
- **Fronteira:** Host Web; mantém `/` exclusivo para a UI limpa da aplicação e `/devtools` exclusivo para ferramentas de desenvolvimento.
