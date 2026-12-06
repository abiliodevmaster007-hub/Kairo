# `kairo-components-api` — Arquitetura do Módulo

- **Responsabilidade:** Metadados e contratos de catálogo de componentes (`ComponentDescriptor` com `defaultProperties()` pré-calculado, `ComponentRegistry` com lookups diretos sem alocação de `Optional`, `SemanticIRValidator`, `SlotProjection`, `ChildrenPolicy`, `SemanticRole`, `LayoutAxisHint`).
- **Dependências:** `kairo-core`, `kairo-ir`, `kairo-layout`, `kairo-style`, `kairo-events`, `kairo-lifecycle`.
- **Fronteira:** Núcleo neutro; todos os pacotes `kairo-components-*` registam os seus widgets através desta API.
