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

## 2. Contrato Java (`KairoView<S>`)

Duas formas ergonómicas são suportadas nativamente sem implementar `exposedBindings()`, `twoWayStringStates()` ou `actions()`:

1. **Estado Imutável (`KairoView<S>`):**
   - Estender `KairoView<S>` e sobrescrever `protected S initialState()`.
   - Atualizar estado com `setState(s -> ...)` e ler via `state()`.
2. **Estado Reativo Granular (`State<T>`, `Derived<T>`, `ObservableList<T>`):**
   - Declarar campos `State<T>`, `Derived<T>` ou `ObservableList<T>` na própria classe `KairoView` (ou modelo POJO).
   - O runtime subscreve todas as fontes reativas automaticamente e suporta sincronização bidirecional direta em `{state.campo}`.

---

## 3. Contrato XML Declarativo (`{...}` e `{{ ... }}`)

- **Expressões de Ligação:** `{expr}` (e `{{ expr }}` por retrocompatibilidade) em atributos (`value="{state.email}"`, `enabled="{state.canSubmit}"`, `if="{state.message != ''}"`) e conteúdo textual de elementos (`<Text>{state.message}</Text>`, `<Button>{state.loading ? "A autenticar..." : "Entrar"}</Button>`).
- **Gramática Segura de Expressões:** Identificadores, navegação por ponto (`state.user.name`), literais (`"txt"`, `'txt'`, números, `true`, `false`, `null`), operadores (`!`, `-`, `*`, `/`, `+`, `<`, `<=`, `>`, `>=`, `==`, `!=`, `&&`, `||`), ternário (`cond ? a : b`) e chamadas de ação seguras (`openUser(item.id)`). Construções imperativas (`;`, `=`, `new `, `Runtime`, `System.`, `Class.`) são rejeitadas com `EXPR_UNSAFE`.
- **Renderização Condicional:** `if="{cond}"` (ou `when="{cond}"`) remove/insere subárvores no renderizador e liberta imediatamente scopes e listeners dos nós ocultados.
- **Listas Declarativas:** `<Item for="state.users" key="id">` expande com variáveis locais `item` e `index` e reconcilia em complexidade `O(n)` por chave estável.
- **Componentes Declarativos:** `<component name="Nome">` define templates reutilizáveis com props locais, `<slot>` e encaminhamento isolado de eventos por instância.
