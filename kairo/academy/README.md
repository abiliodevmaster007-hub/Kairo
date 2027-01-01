# Kairo Academy & University Curriculum

A **Kairo Academy** é o ecossistema pedagógico oficial do framework **Kairo**. Abrange desde o currículo universitário de 15 semanas (*Computer Science / Software Engineering*) até percursos práticos modulares para programadores corporativos e iniciantes em desenvolvimento declarativo multiplataforma.

> **Como está organizado cada curso:**
> - **Videoaulas e Aulas Teóricas:** Roteiro modular com fundamentos científicos e diagramas de arquitetura.
> - **Exemplos Práticos:** Projetos funcionais em Java 17, XML e KCSS sem qualquer dependência nativa de plataforma.
> - **Starters Oficiais:** Criação instantânea com `kairo create <app> --template <basic|dashboard|tabs>`.
> - **Banco de Exercícios:** Desafios graduados com validação automatizada e critérios formais de correção.
> - **Mini-Projetos Progressivos:** Aplicações incrementais que culminam no projeto integrador (**Kairo TaskFlow** e **Enterprise Dashboard**).

---

## 🎓 Adoção Acadêmica & Currículo Universitário

Para departamentos de Ciência da Computação, Engenharia de Software e programas de pós-graduação, o Kairo disponibiliza um programa pedagógico completo, estruturado segundo a Taxonomia de Bloom e compatível com sistemas de créditos internacionais:

- 📋 **[Plano de Curso Universitário (CS 482 / CS 682)](./ACADEMIC_SYLLABUS.md)**  
  *Modern Declarative Multi-Platform Systems Engineering* (6.0 ECTS / 4.0 US Credits). Inclui cronograma de 15 semanas, 12 roteiros de laboratório prático, bibliografia científica e grelha de avaliação.
- 📑 **[White Paper & Relatório Técnico Científico](../docs/academic/WHITE_PAPER.md)**  
  *Kairo: A Memory-Bounded, Platform-Neutral Declarative UI Framework with Zero-Reflection Reactive Reification and Deterministic Offline-First Streaming*.
- 📐 **[Especificação Matemática Formal](../docs/academic/FORMAL_SPECIFICATION.md)**  
  Semântica operacional estruturada, autômato de ciclo de vida $(\mathcal{S}, \to)$, sistema de tipos e provas de complexidade $\mathcal{O}(N)$ e $\mathcal{O}(K)$.
- 🏛️ **[Portal de Pesquisa e Literatura Acadêmica](../docs/academic/README.md)**  
  Índice unificado para pesquisadores, teses e citações BibTeX.

---

## 📚 Currículo dos 10 Cursos

| Curso | Tema | Foco Teórico & Prático | Ferramentas & Componentes |
|---|---|---|---|
| [Curso 01](./courses/course-01-introduction-to-kairo.md) | Introduction to Kairo | Filosofia declarativa, neutralidade Android/Web e isolamento de runtime | `kairo-core`, `kairo-ir`, neutralidade ArchUnit |
| [Curso 02](./courses/course-02-creating-your-first-application.md) | Creating Your First Application | Kairo CLI, `kairo doctor`, `kairo starters`, templates (`basic`, `dashboard`, `tabs`) e servidor Web | `kairo-cli`, `kairo web`, `kairo inspect` |
| [Curso 03](./courses/course-03-xml-and-components.md) | XML and Components | Sintaxe declarativa, árvore de layout (`Column`, `Row`, `Stack`, `Scroll`), widgets base e gráficos nativos | `Box`, `Text`, `Button`, `<Chart type="line\|bar\|pie" />` |
| [Curso 04](./courses/course-04-styling-with-kcss.md) | Styling with KCSS | Sistema de design por tokens, cascata determinística, alternância dinâmica de tema claro/escuro em runtime | `Theme { ... }`, `token(...)`, `:pressed`, `:disabled`, `KairoView` |
| [Curso 05](./courses/course-05-state-and-reactivity.md) | State and Reactivity | Grafo Acíclico Dirigido (DAG) reativo sem *glitches*, `@UIState`, transações atômicas | `State<T>`, `Derived<T>`, `ObservableList<T>`, `State.transaction(...)` |
| [Curso 06](./courses/course-06-navigation-and-routes.md) | Navigation and Routes | Roteamento declarativo, resolução de rotas, `Slot`, `Fragment`, passagem de argumentos tipados e guardas de rota | `routes.xml`, `Slot`, `Fragment`, `NavigationArgs`, `GuardDecision` |
| [Curso 07](./courses/course-07-java-controllers.md) | Java Controllers | Controladores puros, isolamento de lógica, introspecção em tempo de compilação e mascaramento de dados sensíveis | `KairoScreen`, `KairoView<S>`, `@UIExpose`, `@UIAction`, `sensitive="true"` |
| [Curso 08](./courses/course-08-asynchronous-operations.md) | Asynchronous Operations | Operações assíncronas com concorrência segura, ciclo de vida com cancelamento automático no `onExit()` | `FutureState<T>`, `Schedulers`, `CancellationToken`, estados de carga/erro |
| [Curso 09](./courses/course-09-apis-and-data.md) | APIs and Data | Listas virtualizadas de alta performance com alocação limitada $\mathcal{O}(K)$, `StableKey` e sincronização offline-first | `<List>`, `overscan`, `OfflineSyncQueue`, *write-ahead log*, coalescência |
| [Curso 10](./courses/course-10-building-complete-applications.md) | Building Complete Applications | Arquitetura corporativa fim a fim, internacionalização dinâmica (i18n), DevTools ao vivo via WebSocket e testes de regressão | `KairoI18n`, `/devtools`, `FakeRenderer`, `KairoTestKit`, build APK/Web |

---

## 🛠️ Materiais Complementares da Academy

- 🎯 **[Projetos Práticos & Projeto Final](./projects/README.md)** — Guias de implementação para os 9 mini-projetos progressivos e especificações completas do **Kairo TaskFlow** e do **Enterprise Dashboard**.
- 🧪 **[Banco de Exercícios & Critérios de Avaliação](./exercises/README.md)** — Desafios com rubricas objetivas de autoavaliação, testes de unidade e verificação estática.
- 🎨 **[Assets e Recursos Pedagógicos](./assets/README.md)** — Modelos visuais, diagramas de fluxo de dados, vetores e convenções de empacotamento neutro.
