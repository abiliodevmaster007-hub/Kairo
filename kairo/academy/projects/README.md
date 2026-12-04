# Projetos Práticos & Projeto Final — Kairo Academy

Cada bloco da **Kairo Academy** culmina num mini-projeto que evolui para o projeto integrador **Kairo TaskFlow**.

---

## 1. Mini-Projetos Progressivos

1. **Cartão de Visita Interativo (Curso 01)** — Um ecrã único com `@UIState` e KCSS básico.
2. **Contador de Pomodoros (Curso 02)** — Execução local em `kairo web` e inspeção em `/devtools`.
3. **Resumo de Perfil (Curso 03)** — Composição com `Scroll`, `Card`, `Row`, `Column`, `Image`, `Divider`.
4. **Sistema de Temas Claro/Escuro (Curso 04)** — Biblioteca reutilizável de `Theme { ... }` e estados `:pressed`/`:disabled`.
5. **Calculadora de Orçamento (Curso 05)** — `State<T>`, `Derived<T>`, `ObservableList<T>` e `State.transaction(...)`.
6. **App de 3 Áreas (Curso 06)** — `routes.xml`, `Slot`, `Fragment`, `NavigationArgs` e `RouteGuard`.
7. **Formulário de Conta (Curso 07)** — `@UIExpose`, `@UIAction`, `@Stateless` e `FormController`.
8. **Pesquisa Cancelável (Curso 08)** — `FutureState<T>` com `CancellationToken` e `onExit()`.
9. **Leitor de Notas Offline-First (Curso 09)** — `<List>` virtualizada + `OfflineSyncQueue`.

---

## 2. Projeto Final: **Kairo TaskFlow** (Curso 10)

Uma aplicação completa de produtividade multiplataforma (Web e Android) composta por:

### Requisitos Funcionais
- **Autenticação:** Ecrã de login (`history="false"`) com validação e redirecionamento via `navigate().replace("app")`.
- **Shell Principal:** `TopBar` + `Slot` + `NavBar` com as secções *Tarefas*, *Novo Registo* e *Perfil/Definições*.
- **Gestão de Tarefas:** Criação, marcação como concluída, remoção, filtro (*Todas / Pendentes / Concluídas*) e lista virtualizada com `StableKey`.
- **Resiliência Offline:** Fila `OfflineSyncQueue` com `FileOfflineActionStore` e política de tentativas exponencial.
- **Idiomas:** Alternância PT/EN ao vivo com `KairoI18n`.

### Critérios de Aceitação Técnica
- Zero APIs específicas de Android ou Web dentro da pasta `src/main/java` da aplicação.
- Folha `.css` validada sem propriedades proibidas.
- Campos secretos anotados com `sensitive="true"`.
- Cobertura de testes automatizados com `FakeRenderer` e `KairoTestKit`.
