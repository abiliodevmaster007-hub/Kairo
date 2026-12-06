# `kairo-cli` — Arquitetura do Módulo

- **Responsabilidade:** Ferramenta de linha de comandos oficial do Kairo (`KairoCli`, `ProjectScaffolder`, `AndroidDevBridgeCommand`), fornecendo os comandos `create`, `doctor`, `inspect`, `web`, `android-dev`, `apk`, `build`, `run`, `clean` e `test`.
- **Dependências:** Módulos core/IR/parsers/componentes/navegação, `kairo-runtime`, `kairo-inspector`, `kairo-platform-web` e `kairo-resources`.
- **Fronteira:** Camada de tooling; coordena `kairo web` e a ponte loopback `adb reverse` de `kairo android-dev` sem acoplar lógica de CLI dentro do runtime das apps.
