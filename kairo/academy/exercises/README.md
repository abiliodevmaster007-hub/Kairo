# Banco de Exercícios — Kairo Academy

Este diretório reúne os exercícios práticos dos 10 cursos da **Kairo Academy** e critérios objetivos para saberes se dominaste cada módulo.

---

## Mapa de Exercícios por Curso

| Curso | Exercício Prático Principal | Critério de Sucesso |
|---|---|---|
| **Curso 01** | Cartão de Visita Interativo | Alterna estado `@UIState` com `onClick` sem manipulação manual de DOM/View |
| **Curso 02** | Contador de Pomodoros | Projeto criado com `kairo create`, validado por `kairo doctor` e observado em `/devtools` |
| **Curso 03** | Layout Multi-bloco com `Scroll` | Nenhum erro de política `SINGLE` no `<Scroll>`; uso correto de `Image` com `src` e `alt` |
| **Curso 04** | Tema com Tokens | Zero cores hardcoded repetidas; zero propriedades web proibidas (`z-index`, `calc`) |
| **Curso 05** | Orçamento com `Derived<T>` | Múltiplas atualizações dentro de `State.transaction(...)` disparam apenas 1 notificação |
| **Curso 06** | Shell com 3 Abas + Detalhe | `Slot` troca fragmentos mantendo `TopBar`/`NavBar`; `GuardDecision` protege rota privada |
| **Curso 07** | Formulário com `FormController` | `safeSnapshot()` mascara campo `sensitive="true"` como `"••••••"` |
| **Curso 08** | Pesquisa Cancelável | Nova pesquisa cancela a anterior via `FutureState.launch(...)` sem *race condition* |
| **Curso 09** | Lista com `StableKey` + Fila Offline | Mutações em lista preservam itens existentes; `COALESCE_LATEST` reduz ações repetidas |
| **Curso 10** | App Internacionalizada + Testes | Suíte JUnit passa com `FakeRenderer` e `KairoI18n` atualiza UI em PT e EN |

## Dicas de Autoavaliação

1. Se encontrares um erro de parsing XML envolvendo `&&` ou `<`, lembra-te de escapar (`&amp;&amp;`, `&lt;`) ou mover a expressão booleana para um método Java no controlador.
2. Verifica sempre no `/devtools` se todos os nós críticos de UI têm `id` lógico e `StableKey` único em listas.
