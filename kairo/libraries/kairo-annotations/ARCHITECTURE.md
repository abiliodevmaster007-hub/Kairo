# `kairo-annotations` — Arquitetura do Módulo

- **Responsabilidade:** Define as anotações declarativas de retenção `RUNTIME` usadas por controladores e componentes Kairo (`@UIState`, `@Stateless`, `@UIExpose`, `@UIAction`, `@UIComponent`, `@Id`).
- **Dependências:** Nenhuma dependência interna de outros módulos Kairo (módulo folha).
- **Fronteira:** 100% Java puro; não importa UI, reflexão externa nem SDKs de plataforma.
- **Consumidores principais:** `kairo-core`, `kairo-runtime` (`UIModelIntrospector`).
