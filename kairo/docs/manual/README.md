# Kairo Developer Manual

Bem-vindo ao **Kairo Developer Manual** — o guia oficial e progressivo para construir aplicações nativas Android e Web com o framework **Kairo**.

> **A quem se destina este manual?**  
> Este manual foi escrito para **programadores de aplicações** (quer venham de Java puro, de XML/HTML, ou nunca tenham construído interfaces declarativas). Não precisa de conhecer o código-fonte interno do Kairo para dominar todos os capítulos.  
> Se o seu objetivo for contribuir para o motor interno do framework, consulte o [Kairo Contributor Manual](../architecture/README.md).

---

## Como ler este manual

- **Se já domina Java, mas nunca usou UI declarativa:** leia com atenção os capítulos 1, 5, 8 e 9 para compreender como a interface passa a ser uma projeção automática do estado em vez de mutações imperativas de Views.
- **Se conhece XML/CSS, mas pouco Java:** comece pelos capítulos 5, 6, 7 e 12 — o Kairo mantém a lógica de negócio simples em métodos Java diretos sem precisar de programação reativa complexa logo no início.
- **Se prefere aprender resolvendo problemas reais:** salte para o [Kairo Cookbook](../cookbook/README.md) ou siga os cursos guiados da [Kairo Academy](../../academy/README.md).

---

## Índice dos 30 Capítulos

### Parte I — Fundamentos & Ecossistema
1. [Introduction](01-introduction.md) — O que é o Kairo, objetivos e filosofia
2. [Getting Started](02-getting-started.md) — Instalação, requisitos e primeira execução
3. [Project Structure](03-project-structure.md) — Organização de ficheiros e recursos
4. [Kairo CLI](04-kairo-cli.md) — `create`, `doctor`, `inspect`, `web`, `apk`, `test`

### Parte II — Interface Declarativa, Estilos & Layout
5. [XML Fundamentals](05-xml-fundamentals.md) — Sintaxe declarativa, expressões `{...}` e segurança
6. [Components](06-components.md) — Catálogo oficial de widgets neutros
7. [Styling (KCSS)](07-styling.md) — Dialeto `.kcss`, tokens, temas e cascata
8. [Layout System](08-layout-system.md) — `Column`, `Row`, `Box`, `Stack`, `Scroll` e modelo matemático

### Parte III — Estado, Eventos & Navegação
9. [State Management](09-state-management.md) — `@UIState`, `State<T>`, `Derived<T>` e `ObservableList<T>`
10. [Events](10-events.md) — `onClick`, `onChange`, `onInput`, `onSubmit` e ciclo de despacho
11. [Navigation](11-navigation.md) — `routes.xml`, `Router`, `NavigationController`, `Slot` e `Fragment`
12. [Java Integration](12-java-integration.md) — Como ligar XML e Java sem boilerplate
13. [Controllers](13-controllers.md) — `KairoScreen`, `KairoView<S>` e controllers dedicados
14. [UIExpose](14-uiexpose.md) — Introspecção segura, `@UIExpose`, `@UIAction` e `@Stateless`

### Parte IV — Interfaces Dinâmicas, Dados & Recursos
15. [Conditional Rendering](15-conditional-rendering.md) — `if`, `when` e ciclo de vida condicional
16. [Lists](16-lists.md) — `<List>`, `<Item for="...">`, `StableKey` e virtualização de 10.000+ itens
17. [Async Operations](17-async-operations.md) — `FutureState`, cancelamento e `OfflineSyncQueue`
18. [Resources](18-resources.md) — Imagens locais, `ResourceManager`, segurança e i18n (`KairoI18n`)
19. [Forms](19-forms.md) — `Form`, `FormField`, `FormController` e validação declarativa
20. [Lifecycle](20-lifecycle.md) — `onInitialize`, `onEnter`, `onExit`, `LifecycleScope` e `unmount`

### Parte V — Composição, Multiplataforma & Produção
21. [Components Advanced](21-components-advanced.md) — `TopBar`, `NavBar`, `Drawer`, `FloatActionButton` e acessibilidade
22. [Reusable Components](22-reusable-components.md) — `<component name="...">`, props locais e `<slot>`
23. [Architecture](23-architecture.md) — Visão prática de como XML, Java e Renderers colaboram
24. [Platform Support](24-platform-support.md) — Execução idêntica em Android nativo e Web
25. [Debugging](25-debugging.md) — Diagnósticos XML/KCSS, `SecretRedactor`, Hot Reload e DevTools WebSocket
26. [Performance](26-performance.md) — Métricas por frame, reconciliação `O(1)` e virtualização
27. [Testing](27-testing.md) — `FakeRenderer`, `TestScheduler` e testes sem emulador
28. [Build & Deployment](28-build-and-deployment.md) — Empacotamento Web, APK headless e CI
29. [Complete Applications](29-complete-applications.md) — Arquitetura de uma aplicação multi-ecrã completa
30. [Best Practices](30-best-practices.md) — Recomendações, antipadrões e limitações oficiais
