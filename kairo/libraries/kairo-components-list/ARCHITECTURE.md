# `kairo-components-list` — Arquitetura do Módulo

- **Responsabilidade:** Regista `<List>` e implementa diff incremental baseado em `StableKey` (`KairoListDiff`) e cálculo de janela virtualizada (`ListWindow`) para listas com 10 000+ itens (ver ADR-004).
- **Dependências:** `kairo-components-api`, `kairo-state`.
- **Fronteira:** Núcleo neutro; emite operações `Insert`/`Remove`/`Update`/`Move`/`DuplicateKeyError`.
