# `kairo-components-form` — Arquitetura do Módulo

- **Responsabilidade:** Regista `<Form>` e `<FormField>` e fornece `FormController`, `FieldState`, `Validators` e redação automática de campos sensíveis (`safeSnapshot()`).
- **Dependências:** `kairo-components-api`, `kairo-state`.
- **Fronteira:** Núcleo neutro; sem dependências de Android/Web.
