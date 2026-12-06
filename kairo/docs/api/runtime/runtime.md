# API Reference: Runtime, Async, Navegação, i18n e Inspector

Esta secção reúne as classes públicas centrais usadas para controlar ecrãs, navegação, tarefas assíncronas, internacionalização, recursos locais e inspeção em tempo real.

---

## 1. `KairoScreen` e `KairoView<S>` (`kairo-runtime`)

Base para todos os controladores declarativos ligados a `<Screen target="...">` ou `<Fragment target="...">`.

- `KairoScreen` estende `KairoView<Void>` para uso simples sem record de estado separado (usando `@UIState` / `@Stateless`).
- `KairoView<S>` permite usar um controlador tipado `S` (`createController()` / `initialState()`) e atualizações via `setState(UnaryOperator<S>)` ou `setState(Runnable)`.

### Hooks de ciclo de vida
- `protected void onInitialize()` — Chamado uma única vez na primeira montagem do ecrã/fragmento.
- `protected void onEnter(NavigationArgs args)` — Chamado estritamente quando a navegação entra na view (nunca em `recompute()`).
- `protected void onExit()` — Chamado quando a view ou fragmento sai de cena.

### Helpers integrados em `KairoView`
- `navigate()` → `NavigationController` acoplado ao runtime.
- `args()` → `NavigationArgs` da entrada de navegação atual.
- `i18n()` / `t(key, args...)` → Acesso ao gestor `KairoI18n`.
- `offlineQueue()` / `enqueueOffline(...)` / `isOnline()` / `pendingSyncCount()` / `syncStatus()`.

---

## 2. `KairoRuntime` (`kairo-runtime`)

Motor principal que liga XML IR, CSS/Temas, introspector, layout, árvore virtual e `Renderer`.

### Principais métodos de ciclo de vida e montagem
- `new KairoRuntime(Renderer renderer, RendererCapabilities capabilities)`
- `mount(IRDocument doc, CssStylesheet stylesheet, Viewport viewport)`
- `mountRoutes(IRDocument routesDoc, CssStylesheet stylesheet, Viewport viewport)`
- `navigation()` → `NavigationController`
- `router()` → `Router`
- `i18n()` → `KairoI18n`
- `dispatchEvent(KairoId nodeId, String eventName, UIEvent event)`
- `attachHotReloader(XmlHotReloader)` / `attachHotReloader(XmlHotReloader, UiScheduler)` / `addHotReloadListener(Consumer<HotReloadOutcome>)`
- `setBaseStylesheetPath(String)` / `hotReloadXml(viewPath, newXml)` / `hotReloadStylesheet(cssPath, cssSource)` / `hotReloadDeleted(resourcePath)`
- `lastMetrics()` → `RuntimeMetrics` (inclui `leafMeasureMillis()`, `layoutMeasureMillis()`, `layoutDistributeMillis()`, `layoutOverflowMillis()`, `leafMeasureCalls()`)
- `metricsHistory()` → `List<RuntimeMetrics>` · `metricsSummary()` → `RuntimeMetrics.FrameStatsSummary` (`p50TotalMillis`, `p95TotalMillis`, `maxTotalMillis`, `avgLeafMeasureMillis`, `totalLeafMeasureCalls`, `framesOver16Ms`)
- `styleCacheHits()` · `layoutLeafCacheHits()` → Contadores incrementais das caches LRU de cascata KCSS e de medição de folhas
- `dispose()` / `destroy()`

---

## 3. `FutureState<T>` (`kairo-async`)

Estado assíncrono cooperativo vinculado opcionalmente a um `LifecycleScope`, com proteção contra sobrescrita de gerações antigas.

### Estados reativos expostos
- `status` (`State<Status>`: `IDLE`, `RUNNING`, `SUCCESS`, `ERROR`, `CANCELLED`)
- `value` (`State<T>`), `error` (`State<Throwable>`)
- `isIdle`, `isLoading`, `isSuccess`, `isError`, `isCancelled`, `isDone` (`Derived<Boolean>`)

### Métodos principais
- `FutureState.run(scope, work)` / `FutureState.run(scope, workerScheduler, uiScheduler, work)`
- `launch(Callable<T> work)` / `launch(CancellableWork<T> work)`
- `reload()`, `retry()`, `cancel()`, `dispose()`
- `onSuccess(Consumer<T>)`, `onError(Consumer<Throwable>)`, `onCancel(Runnable)`
- `Schedulers.IO`, `Schedulers.COMPUTE`, `Schedulers.IMMEDIATE`, `Schedulers.ui()`

---

## 4. `OfflineSyncQueue` (`kairo-async`)

Fila durável e thread-safe para operações offline-first.

- **Construtores:** `new OfflineSyncQueue()`, `new OfflineSyncQueue(OfflineActionStore)`, `new OfflineSyncQueue(store, retryPolicy, duplicatePolicy, clock)`
- **Políticas:**
  - `DuplicatePolicy`: `KEEP_ALL`, `COALESCE_LATEST`, `DROP_IF_PENDING`
  - `RetryPolicy(maxAttempts, initialBackoffMillis, backoffMultiplier, maxBackoffMillis)` (`DEFAULT`, `NONE`)
- **Métodos:** `setOnline(boolean)`, `setActionExecutor(SyncExecutor)`, `enqueue(id, type, payload, dedupeKey)`, `flush()`, `flushDue()`, `flushAsync()`, `flushAsync(Scheduler)`
- **Estados observáveis:** `onlineState()`, `pendingCountState()`, `deadLetterCountState()`, `syncStatusState()`, `lastErrorState()`, `lastSyncedAtState()`

---

## 5. `NavigationController` e `Router` (`kairo-navigation`)

### `NavigationController`
- `to(routeOrPath)`, `to(routeOrPath, args)`, `to(routeOrPath, args, transition)`
- `toView(xmlViewPath)`, `replace(routeOrPath)`, `replaceView(xmlViewPath)`
- `back()`, `popToRoot()`, `clear()`, `clearAndTo(routeOrPath)`
- `addGuard(RouteGuard)`, `addNavigationListener(NavigationListener)`
- `currentEntry()`, `current()`, `canGoBack()`, `backStack()`, `lastBlockedReason()`

### `Router.GuardDecision`
- `new Router.GuardDecision.Allow()`
- `new Router.GuardDecision.Redirect(String targetPath)`
- `new Router.GuardDecision.Block(String reason)`

---

## 6. `KairoI18n` e `ResourceManager` (`kairo-resources`)

### `KairoI18n`
- Constantes: `KairoI18n.PORTUGUESE`, `KairoI18n.ENGLISH`
- `addTranslations(Locale, Map<String, String>)`
- `setLocale(Locale)` / `setLanguage(String)` — dispara automaticamente re-render nos ecrãs e fragmentos ativos
- `t(String key, Object... args)` — substitui placeholders `{0}`, `{1}`, ...
- `addLocaleListener(Runnable)` / `removeLocaleListener(Runnable)`

### `ResourceManager` e `OverlayResourceLoader`
- Resolve exclusivamente recursos locais com normalização de caminhos e bloqueio de *path traversal* ou URIs remotas (`http://`, `https://`, `file://`).
- `Loader.classpath(classLoader, basePrefix)` / `ResourceManager.inMemoryBuilder()` / `ResourceManager.inMemory(Map<String, String>)`
- `OverlayResourceLoader(fallback)` — camada mutável *thread-safe* para sessões dev (Android Hot Reload) com suporte a `putOverrideText`, `removeOverride`, `replaceAllTextOverrides` e `loadFromFallbackOnly`.
- `resolve(String rawPath)` → `Optional<LocalResource>` · `invalidateVariants(String rawPath)` → limpa chaves normais, canónicas e prefixadas `kairo/`.

---

## 7. `TreeInspector` e `XmlHotReloader` (`kairo-inspector` / `kairo-xml`)

`TreeInspector` gera snapshots estruturados JSON para o endpoint `/devtools` (WebSocket e HTTP) e `/devtools/snapshot.json`, bem como traços de cascata KCSS (`styleTraceJson` / `dumpStyleTraceByLogicalId`). `XmlHotReloader` e `XmlDirectoryWatcher` coordenam recarregamento seguro em memória ou disco (`reload`, `reloadXml`, `reloadStylesheet`, `reloadResource`, `deleteResource`, `DeleteEvent`, `reportExternalFailure`).

- **Métodos principais (`TreeInspector`):**
  - `collectSnapshot(KairoRuntime runtime, Renderer renderer)` → `InspectorSnapshot`
  - `snapshotJson(KairoRuntime runtime, Renderer renderer)` / `snapshotJson(String sessionId, KairoRuntime runtime, Renderer renderer)`
  - `styleTraceJson(KairoRuntime runtime, String logicalId)` / `styleTraceJson(String sessionId, KairoRuntime runtime, String logicalId)`
- **Campos serializados no snapshot:**
  - Árvore virtual (`VirtualNode` com IDs, classes, `bounds`, `overflowPolicy`, `visualStates`, `props`, `style` e `StableKey`).
  - Estado mutável inspecionado (com redação automática de campos sensíveis via `SecretRedactor`).
  - Métricas de reconciliação, sub-fases de layout e medição de folhas (`performance`: `leafMeasureMillis`, `layoutMeasureMillis`, `layoutDistributeMillis`, `layoutOverflowMillis`, `leafMeasureCalls`, `p95TotalMillis`, `framesOver16Ms`), `RenderEngineStats` (`leafMeasureCalls`, `lastLeafMeasureMicros`) e janela de listas virtualizadas (`virtualListWindow`: `startIndex`, `endIndex`, `totalItems`, `estimatedItemHeight`, `scrollOffsetY`, `viewportHeight`, `topSpacerHeight`, `bottomSpacerHeight`, `totalContentHeight`).
- **Ponte Dev Android (`dev.kairo.runtime.dev.*`):** `KairoDevBridgeServer`, `KairoDevBridgeClient`, `KairoDevBridgeSession` e `DevBridgeProtocol` operam em Java puro sobre loopback RFC-6455 (`127.0.0.1`) com autenticação por token em tempo constante (`MessageDigest.isEqual`).
