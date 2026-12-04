# `kairo-events` — Arquitetura do Módulo

- **Responsabilidade:** Modelo unificado de eventos de UI (`UIEvent`, `CommonEvents` como `ClickEvent`, `InputEvent`, `ChangeEvent`, `FocusEvent`, `SubmitEvent`, `ScrollEvent`) e despacho tipado (`EventDispatcher`).
- **Dependências:** `kairo-core`, `kairo-lifecycle`.
- **Fronteira:** Núcleo neutro; adaptadores de plataforma convertem eventos nativos em `CommonEvents` antes de os entregar ao runtime.
