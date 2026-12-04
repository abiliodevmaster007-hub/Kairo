# `kairo-cli` — Arquitetura do Módulo

- **Responsabilidade:** Ferramenta de linha de comandos oficial do Kairo (`KairoCli`, `ProjectScaffolder`), fornecendo os comandos `create`, `doctor`, `inspect`, `web`, `apk`, `build`, `run`, `clean` e `test`.
- **Dependências:** Módulos core/IR/parsers/componentes/navegação, `kairo-inspector`, `kairo-platform-web` e `kairo-resources`.
- **Fronteira:** Camada de tooling; aciona o servidor Web em `kairo web` e coordena validações sem acoplar a lógica de CLI dentro do `KairoRuntime`.
