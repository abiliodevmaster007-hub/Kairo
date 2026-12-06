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

---

## 6. Instrumentação, Caches Incrementais e Orçamento de Frame (`16,67 ms`)

- **Cascata Indexada e Cache LRU (`StyleEngine`)**: folhas de estilo são pré-compiladas em baldes (`#id`, tipo, `.classe` e regras universais) evitando varreduras `O(N * R)`, com cache LRU de estilos inline (`512` entradas) e de resoluções completas (`2048` entradas) chaveada por tokens efetivos, capacidades, estado visual e apenas propriedades herdáveis do nó pai (ignorando alterações não herdáveis e evitando rastreio de ancestrais quando não há regras descendentes).
- **Medição Incremental e Fast-Path (`LayoutEngine` / `MeasurePass`)**: nós folha com dimensões determinísticas em ambos os eixos (`Fixed` ou `Percent` sob viewport finito) saltam o `LeafMeasurer`, enquanto folhas intrínsecas partilham uma cache LRU (`4096` entradas) preservada entre frames pela reutilização de instância de `LeafMeasurer` nos renderers (`KairoRenderEngine`, `WebRenderer`, `FakeRenderer`) e invalidada em hot reload, troca de idioma e desmontagem (`KairoViewFactory.createMeasureView(...)` também limpa *scratch views* Android antes da reutilização).
- **Fast-Paths Zero-Allocation (`Reconciler`, `KairoRuntime`, `ComponentRegistry`)**: `ComponentDescriptor.defaultProperties()` é cacheado por descritor e consultado sem `Optional` via `findOrNull`/`findExpanderOrNull`; `buildNode` e `toLayoutNode` evitam alocar coleções de ancestrais, filhos, estados e eventos em nós folha e usam `VirtualNode.ofTrusted(...)`; e o `Reconciler` aplica fast-paths de referência (`prev == next`) e correspondência posicional `O(n)` sem `HashMap`, LIS ou `IndexedBlockList` quando a ordem e chaves dos filhos se mantêm.
- **Aplicação Incremental `O(P)` no Android (`KairoRenderEngine` / `BatchUndoJournal`)**: lotes de patches usam um journal de rollback `O(P)` por nó tocado (sem snapshot global `O(N)` da árvore), ignoram patches sem alteração de valor, desanexam nós removidos em `O(1)` via `parentId` e só propagam limites relativos aos filhos quando `(x, y)` do nó pai muda.
- O `LayoutEngine` regista `LayoutMetrics` por execução (`measureNanos`, `distributeNanos`, `overflowNanos`, `leafMeasureNanos`, `leafMeasureCalls`), isolando o custo de medição de folhas do cálculo geométrico.
- O `KairoRuntime` consolida cada frame num `RuntimeMetrics`, mantém até 4096 frames em `metricsSummary()` (`p50`, `p95`, máximos, médias e contagem acima de `16,67 ms`) e expõe `styleCacheHits()` e `layoutLeafCacheHits()`.
- O `KairoRenderEngine` expõe `leafMeasureCalls` e `lastLeafMeasureMicros` em `RenderEngineStats`, e o `TreeInspector` publica todos os indicadores em `dumpPerformanceReport`, `collectSnapshot`, `/devtools` e `/devtools/snapshot.json`.
- A suíte `FullFramePerformanceBenchmarkTest` valida todo o pipeline fim-a-fim em cenários realistas de digitação em `<Form>`/`<Input>`, scroll em `<List>` virtualizada, troca de rota em `<Slot>` e coalescência com `runtime.batch(...)`.
