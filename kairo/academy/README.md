# Kairo Academy

A **Kairo Academy** é o currículo estruturado de aprendizagem progressiva do framework **Kairo**. Foi desenhada para ensinar tanto quem vem apenas do Java, como quem conhece XML/HTML, ou quem está a começar do zero em aplicações declarativas multiplataforma.

> **Como está organizado cada curso**
> - **Videoaulas:** Roteiro modular de aulas curtas com objetivos claros.
> - **Exemplos práticos:** Código XML, KCSS e Java funcional.
> - **Exercícios:** Desafios práticos para consolidar cada aula.
> - **Mini-projeto:** Aplicação pequena construída ao fim do módulo.
> - **Ligação ao Projeto Final:** Evolução contínua rumo a uma aplicação completa de produção.

---

## Currículo dos 10 Cursos

| Curso | Tema | Foco Principal |
|---|---|---|
| [Curso 01](./courses/course-01-introduction-to-kairo.md) | Introduction to Kairo | Filosofia declarativa, neutralidade Android/Web, ecossistema |
| [Curso 02](./courses/course-02-creating-your-first-application.md) | Creating Your First Application | Kairo CLI, `kairo doctor`, estrutura de pastas e `kairo web` |
| [Curso 03](./courses/course-03-xml-and-components.md) | XML and Components | Sintaxe declarativa, layout (`Column`, `Row`, `Stack`), widgets base |
| [Curso 04](./courses/course-04-styling-with-kcss.md) | Styling with KCSS | Seletores, `Theme { ... }`, `token(...)`, estados `:pressed`/`:disabled` |
| [Curso 05](./courses/course-05-state-and-reactivity.md) | State and Reactivity | `@UIState`, `State<T>`, `Derived<T>`, `ObservableList<T>`, transações |
| [Curso 06](./courses/course-06-navigation-and-routes.md) | Navigation and Routes | `routes.xml`, `Slot`, `Fragment`, `NavigationArgs`, `GuardDecision` |
| [Curso 07](./courses/course-07-java-controllers.md) | Java Controllers | `KairoScreen`, `KairoView<S>`, `@UIExpose`, `@UIAction`, `@Stateless` |
| [Curso 08](./courses/course-08-asynchronous-operations.md) | Asynchronous Operations | `FutureState<T>`, `Schedulers`, cancelamento no `onExit()`, estados UI |
| [Curso 09](./courses/course-09-apis-and-data.md) | APIs and Data | Consumo de APIs REST em background, listas com `StableKey`, `OfflineSyncQueue` |
| [Curso 10](./courses/course-10-building-complete-applications.md) | Building Complete Applications | Arquitetura fim a fim, i18n, `/devtools`, `KairoTestKit` e build APK/Web |

---

## Materiais Complementares da Academy

- [Banco de Exercícios](./exercises/README.md) — Desafios graduados por curso e critérios de autoavaliação.
- [Projetos Práticos e Projeto Final](./projects/README.md) — Especificação dos mini-projetos e do projeto integrador (**Kairo TaskFlow**).
- [Assets e Recursos para Aulas](./assets/README.md) — Guiões visuais, diagramas e convenções de recursos locais.
