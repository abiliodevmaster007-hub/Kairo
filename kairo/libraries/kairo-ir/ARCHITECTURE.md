# `kairo-ir` — Arquitetura do Módulo

- **Responsabilidade:** Representação Intermediária (IR) independente de formato de origem (`IRDocument`, `NodeIR`, `BindingSpec`, `ComponentDefinition`) e AST segura para expressões declarativas (`ExprNode`, `ExpressionDependencyCollector`).
- **Dependências:** `kairo-core`.
- **Fronteira:** Núcleo neutro; nunca acopla sintaxe XML bruta diretamente ao `Renderer`.
- **Invariante:** A gramática em `expr/` restringe operações autorizadas para impedir reflexão arbitrária ou chamadas de sistema (ver ADR-003).
