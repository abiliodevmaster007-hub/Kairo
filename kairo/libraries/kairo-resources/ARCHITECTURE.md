# `kairo-resources` — Arquitetura do Módulo

- **Responsabilidade:** Gestão segura de recursos locais empacotados (`ResourceManager`, `OverlayResourceLoader`, `ResourceCache`, `ResourcePathValidator`) com rejeição de *path traversal* e URIs remotas, sobreposição mutável em memória para Hot Reload (aliasing canónico e `kairo/`) com invalidação de variantes, mais internacionalização reativa (`KairoI18n`).
- **Dependências:** `kairo-core`.
- **Fronteira:** Núcleo neutro; plataformas plugam carregadores específicos (ex.: `AssetManager` com `OverlayResourceLoader` em dev, ou disco) via `ResourceManager.Loader`.
