# Arquitetura do `KairoRuntime`

O módulo `kairo-runtime` é o ponto central de coordenação entre ficheiros declarativos (XML/KCSS), classes Java do utilizador (`KairoScreen` / `KairoView<S>`) e o `Renderer` de destino.

---

## 1. Pipeline de Execução do Runtime

```
XML (.xml) ──▶ KairoXmlParser ──▶ IRDocument (NodeIR)
                                        │
KCSS (.css) ─▶ KairoCssParser ──▶ StyleEngine
                                        │
Java Target ─▶ UIModelIntrospector ─────┼──▶ KairoRuntime
                                        │      ├── ExpressionEvaluator (AST segura)
                                        │      ├── Dependency Tracking (ReactiveSource)
                                        │      ├── Scoped Loops (<Item for="...">) & <Slot>
                                        │      ├── LayoutEngine
                                        │      └── Reconciler ──▶ RenderPatch[] ──▶ Renderer
```

---

## 2. Introspeção Segura (`UIModelIntrospector` e `DeclarativeModelValidator`)

Em vez de varrer toda a API JVM por reflexão livre durante cada render:
1. O `DeclarativeModelValidator` valida o modelo uma vez segundo regras explícitas.
2. O `UIModelIntrospector` constrói `ModelMetadata` com `PropertyMetadata` (campos `@UIState`, campos/getters `@UIExpose`, propriedades públicas) e `ActionMetadata` (métodos públicos e `@UIAction`).
3. Campos marcados com `@Stateless` são ignorados na captura de estado mutável.
4. O `ExpressionEvaluator` executa apenas a gramática restrita de expressões AST (`ExprNode`), bloqueando reflexão dinâmica, chamadas de sistema ou acessos fora do escopo autorizado.

---

## 3. Rastreamento de `@UIState` e Reconciliação Incremental

- Para campos `State<T>`, `Derived<T>` e `ObservableList<T>`, o runtime assina diretamente o `ReactiveSource`.
- Para campos simples anotados com `@UIState` num `KairoScreen`, o `KairoRuntime` mantém `UiStateEntry` (com `UiStateToken` e `lastSnapshot`).
- Após eventos de UI, callbacks assíncronos ou `setState(...)`, os snapshots alterados invalidam apenas os `CachedBinding` que dependem desses `UiStateToken`, sem reavaliar expressões não afetadas.

---

## 4. Integração com Navegação e Fragmentos

- Quando `mountRoutes(routesDoc, stylesheet, viewport)` é chamado, o `Router` regista definições hierárquicas (`<Route>` dentro de `<Route>`).
- Ao navegar para uma rota com sub-rota em `<Slot name="content"/>`:
  - O shell (`Screen`) permanece montado e preserva o seu controlador.
  - O fragmento anterior no slot recebe `onExit()`, o novo recebe `ensureInitialized()` + `onEnter(NavigationArgs)` e apenas a subárvore do slot é reconciliada.
- Cada view montada partilha o mesmo `KairoI18n` e `OfflineSyncQueue` do runtime via `attachI18n(...)` e `attachOfflineSyncQueue(...)`.

---

## 5. Hot Reload, `@import` de KCSS e Ponte Dev Android (`dev.kairo.runtime.dev`)

- `attachHotReloader(XmlHotReloader, UiScheduler)` garante execução segura na thread de UI (Android `MainLooper` ou executor Web) e trata tanto `ReloadEvent` como `DeleteEvent` (`hotReloadDeleted(...)` restaura automaticamente o recurso de *fallback* quando existir).
- `hotReloadStylesheet(...)` valida sintaxe e propriedades permitidas via `KairoCssParser.parseWithDiagnostics(...)` **antes** de mutar o estilo ativo e resolve `@import` recursivos preservando a folha base (`rawBaseNavigationStylesheet`).
- O subpacote neutro `dev.kairo.runtime.dev` fornece `DevBridgeProtocol` (RFC-6455 sem `java.util.Base64` para compatibilidade Android API 16+), `KairoDevBridgeServer` (`127.0.0.1` + validação de token em tempo constante), `KairoDevBridgeClient` e `KairoDevBridgeSession`.
