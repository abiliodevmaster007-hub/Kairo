# ADR-003: Introspeção Explícita e AST Restrita de Expressões XML

- **Estado:** Aceite
- **Contexto:** Expressões em templates XML (`value="{...}"`, `if="{...}"`, `onClick="..."`) precisam de ergonomia simples sem introduzir vulnerabilidades de injeção de código ou reflexão irrestrita (como `Class.forName` ou `Runtime.exec`).
- **Decisão:** O `kairo-ir` compila expressões para uma AST segura (`ExprNode`), enquanto `UIModelIntrospector` e `DeclarativeModelValidator` indexam apenas membros públicos e explicitamente anotados (`@UIState`, `@UIExpose`, `@UIAction`, `@Stateless`) do controller/modelo autorizado.
- **Consequências:**
  - Positivo: Zero reflexão arbitrária sobre o classpath; dependências exatas são extraídas estaticamente e dinamicamente via `ExpressionDependencyCollector`.
  - Negativo: Funções ou propriedades de utilidade devem ser declaradas explicitamente no `KairoScreen`/`KairoView` ou registadas em helpers seguros (como `t(...)` do `KairoI18n`).
