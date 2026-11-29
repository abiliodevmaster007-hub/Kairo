# Kairo — XML Turbinado: Contrato Oficial de Developer Experience (Fase 0)

Este documento congela o contrato declarativo entre o programador Kairo e o runtime do framework.

---

## 1. Matriz de Responsabilidades

| Responsabilidade | Programador | Kairo Runtime |
| :--- | :--- | :--- |
| Definir estado inicial | Declara `State` / `initialState()` em `KairoView<S>` | Lê automaticamente via introspecção segura |
| Alterar estado | Chama `setState(...)` ou atualiza `State<T>` | Agenda recomputação em batch e aplica diff incremental |
| Escrever regras e handlers | Declara métodos Java (`onSubmit`, `onEmailChanged(String)`) | Descobre, valida assinaturas e liga eventos do XML |
| Descrever UI e expressões | Escreve XML com `{state.*}`, ternários, `if`, `<Item>` | Faz parsing, constrói AST, infere dependências e avalia |
| Ligação bidirecional | Usa `<Input value="{state.email}" .../>` ou `onChange` | Sincroniza entrada do utilizador <-> modelo com guarda anti-loop |
| Validação e Diagnósticos | Corrige erros reportados | Reporta ficheiro, linha, elemento, propriedade e tipos |
| Ciclo de vida e limpeza | Zero gestão manual de listeners ou mapas | Descarta subscrições e listeners em desmontagem/condicionais |

---

## 2. Contrato Java (`KairoScreen` e `KairoView<S>`)

Três formas ergonómicas são suportadas nativamente sem implementar `exposedBindings()`, `twoWayStringStates()` ou `actions()`:

1. **Campos `@UIState` & `@Stateless` Diretos (`KairoScreen` / `KairoView<Void>`):**
   - Declarar variáveis Java normais (primitivos ou classes/objetos) com `@UIState` diretamente na View, e marcar campos internos não visuais com `@Stateless`.
   - O runtime faz tracking seletivo por campo sem boilerplate; atualizações assíncronas podem ser agrupadas com `setState(() -> { ... })`.
2. **Controller Opcional (`KairoView<Controller>`):**
   - Declarar um controller dedicado via `protected Controller createController()` (ou `initialState()`), ligando `{campo}`, `{state.campo}` ou `{controller.campo}` e ações no controller ou na View.
3. **Estado Imutável ou Reativo Explícito (`State<T>`, `Derived<T>`, `ObservableList<T>`):**
   - Suporte contínuo a records imutáveis com `initialState()` / `setState(s -> ...)` e campos reativos `State<T>`, `Derived<T>`, `ObservableList<T>`.

---

## 3. Contrato XML Declarativo (`{...}` e `{{ ... }}`)

- **Expressões de Ligação:** `{expr}` (e `{{ expr }}` por retrocompatibilidade) em atributos (`value="{state.email}"`, `enabled="{state.canSubmit}"`, `if="{state.message != ''}"`) e conteúdo textual de elementos (`<Text>{state.message}</Text>`, `<Button>{state.loading ? "A autenticar..." : "Entrar"}</Button>`).
- **Gramática Segura de Expressões:** Identificadores, navegação por ponto (`state.user.name`), literais (`"txt"`, `'txt'`, números, `true`, `false`, `null`), operadores (`!`, `-`, `*`, `/`, `+`, `<`, `<=`, `>`, `>=`, `==`, `!=`, `&&`, `||`), ternário (`cond ? a : b`) e chamadas de ação seguras (`openUser(item.id)`). Construções imperativas (`;`, `=`, `new `, `Runtime`, `System.`, `Class.`) são rejeitadas com `EXPR_UNSAFE`.
- **Renderização Condicional:** `if="{cond}"` (ou `when="{cond}"`) remove/insere subárvores no renderizador e liberta imediatamente scopes e listeners dos nós ocultados.
- **Listas Declarativas:** `<Item for="state.users" key="id">` expande com variáveis locais `item` e `index` e reconcilia em complexidade `O(n)` por chave estável.
- **Componentes Declarativos:** `<component name="Nome">` define templates reutilizáveis com props locais, `<slot>` e encaminhamento isolado de eventos por instância.
