# `kairo-testkit` — Arquitetura do Módulo

- **Responsabilidade:** Infraestrutura determinística de testes sem UI (`FakeRenderer`, `KairoTestHarness`) que permite montar ecrãs, despachar eventos e inspecionar `FakeNode`s na JVM em milissegundos.
- **Dependências:** `kairo-runtime`, `kairo-async`.
- **Fronteira:** Núcleo neutro para testes unitários, de integração e aceitação (`GalleryAcceptanceTest`).
