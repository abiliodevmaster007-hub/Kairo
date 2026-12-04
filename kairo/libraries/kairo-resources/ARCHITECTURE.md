# `kairo-resources` — Arquitetura do Módulo

- **Responsabilidade:** Gestão segura de recursos locais empacotados (`ResourceManager`, `ResourceCache`, `ResourcePathValidator`) com rejeição de *path traversal* e URIs remotas, mais internacionalização reativa (`KairoI18n`).
- **Dependências:** `kairo-core`.
- **Fronteira:** Núcleo neutro; plataformas plugam carregadores específicos (ex.: `AssetManager` ou disco) via `ResourceManager.Loader`.
