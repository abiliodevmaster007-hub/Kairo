# `kairo-renderer-web` — Arquitetura do Módulo

- **Responsabilidade:** Implementação Web da interface `Renderer` de `kairo-renderer-api`, traduzindo `RenderPatch` e `VirtualNode` em representação Web serializável/DOM e despacho de eventos do browser.
- **Dependências:** `kairo-renderer-api`, `kairo-core`, `kairo-layout`, `kairo-style`, `kairo-events`.
- **Fronteira:** Camada de plataforma Web; nunca é importada pelos módulos neutros do núcleo.
