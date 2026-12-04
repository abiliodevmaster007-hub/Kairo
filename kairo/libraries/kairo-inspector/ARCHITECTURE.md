# `kairo-inspector` — Arquitetura do Módulo

- **Responsabilidade:** Constrói snapshots estruturados e JSON da árvore virtual, estado mutável do controlador (com redação obrigatória de campos sensíveis) e métricas de layout/reconciliação (`TreeInspector`).
- **Dependências:** `kairo-runtime`.
- **Fronteira:** Núcleo neutro; consumido pelo servidor Web DevTools (`/devtools` e `/devtools/snapshot.json`) e ferramentas CLI (`kairo inspect`).
