# Kairo API Reference

Bem-vindo à referência técnica pública do framework **Kairo v1**. Aqui encontras os contratos exatos de widgets, anotações, primitivas de estado reativo e runtime multiplataforma.

## Secções da API

| Área | Documento | Conteúdo principal |
|---|---|---|
| **Widgets** | [Widgets & Componentes](./widgets/widgets.md) | Catálogo completo das tags XML (~38 componentes), propriedades, políticas de filhos e eventos |
| **Annotations** | [Anotações Declarativas](./annotations/annotations.md) | `@UIState`, `@Stateless`, `@UIExpose`, `@UIAction`, `@UIComponent`, `@Id` |
| **State** | [Estado & Reatividade](./state/state.md) | `State<T>`, `Derived<T>`, `ObservableList<T>`, `UiScheduler`, `ConcurrencyPolicy`, `TwoWayLoopGuard` |
| **Runtime** | [Runtime, Async & Navegação](./runtime/runtime.md) | `KairoRuntime`, `KairoScreen`, `KairoView<S>`, `FutureState<T>`, `OfflineSyncQueue`, `Router`, `KairoI18n`, `TreeInspector` |

## Notas de Versão (v1)

- O **Kairo** não expõe tipos nativos de Android (`View`, `Activity`) nem de browser (`HTMLElement`, `Window`) na camada pública de aplicação.
- Todas as APIs desta referência funcionam de forma idêntica nos alvos **Android**, **Web** (`kairo web`) e testes sem UI (`kairo-testkit`).
