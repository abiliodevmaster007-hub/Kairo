# Capítulo 26 — Performance

## O que é
As técnicas, garantias algorítmicas e ferramentas de medição (`RuntimeMetrics`) integradas no Kairo para manter renderizações rápidas mesmo com milhares de elementos.

## Porque existe
Interfaces móveis precisam de responder abaixo dos `16 ms` por frame para garantir fluidez de 60 fps. O Kairo mede cada etapa do frame e evita reconstruções globais desnecessárias.

## Quando utilizar
Ao construir ecrãs complexos, feeds longos ou otimizar animações de scroll e respostas de formulários.

## Como utilizar

### 1. Ler métricas por frame e sub-fases de layout (`RuntimeMetrics`)
```java
RuntimeMetrics m = runtime.lastMetrics();
// Fases principais (ms):
//   treeConstructionMillis(), styleResolutionMillis(), layoutMillis(),
//   reconciliationMillis(), patchApplicationMillis(), totalMillis()
// Sub-fases de layout e medição de folhas:
//   layoutMeasureMillis(), layoutDistributeMillis(), layoutOverflowMillis(),
//   leafMeasureMillis(), leafMeasureCalls()
// Cardinalidades:
//   nodesRebuilt(), layoutNodesProcessed(),
//   nodesCreated(), nodesChanged(), nodesMoved(), nodesRemoved(), patchesEmitted()
```
No `LayoutEngine`, `LayoutResult.metrics()` (`LayoutEngine.LayoutMetrics`) expõe ainda os tempos exatos em nanossegundos de `measureNanos()`, `distributeNanos()`, `overflowNanos()`, `leafMeasureNanos()` e `leafMeasureCalls()`. No Android, `RenderEngineStats` (`renderer.engineStats()`) contabiliza também `leafMeasureCalls()` e `lastLeafMeasureMicros()`.

### 2. Resumo agregado e percentis (`FrameStatsSummary`)
```java
RuntimeMetrics.FrameStatsSummary summary = runtime.metricsSummary();
// Ou sobre um subconjunto de frames (ex.: após warm-up):
RuntimeMetrics.FrameStatsSummary slice = RuntimeMetrics.summarize(typingFrames);
// p50TotalMillis(), p95TotalMillis(), maxTotalMillis(),
// avgLeafMeasureMillis(), totalLeafMeasureCalls(), framesOver16Ms() (> 16.67 ms)
```
O histórico em `KairoRuntime` retém até `4096` frames e é inspecionado em tempo real em `/devtools` (`Total / p95 Frame` e `Leaf Measurer`), em `/devtools/snapshot.json` e via `TreeInspector.dumpPerformanceReport(runtime)`.

### 3. Reconciliação `O(1)` com chaves estáveis (`StableKey`)
Em listas dinâmicas ou blocos condicionais repetidos, defina sempre `key="{item.id}"` para que o `Reconciler` reutilize nós em `O(1)` sem destruir e recriar elementos do renderer.

### 4. Virtualização de Listas & Pooling de Nós
Configure `estimatedItemHeight` e `overscan` em `<List>`:
- Em **WebRenderer**, elementos DOM fora da janela entram num *pool* de reciclagem em vez de serem alocados do zero a cada scroll.
- Em **Android**, as vistas de item são recicladas pelo motor nativo (`KairoViewFactory.ViewRecyclingPool`).

### 5. Cache Indexada de Estilos (`StyleEngine`) e Medição Incremental (`LayoutEngine`)
Para evitar recalcular nós intactos a cada frame:
- **Seletores indexados + LRU (`StyleEngine`)**: regras `.kcss` são pré-compiladas por identificador (`#id`), tipo de componente (`Text`) e classe (`.cls`), mantendo uma cache LRU até `2048` resoluções completas (`styleCacheHits()` / `cacheMisses()`), cache de parse inline (`512` entradas) e filtro estrito de propriedades herdáveis no nó pai.
- **Fast-path determinístico + cache de folhas (`LayoutEngine` / `MeasurePass`)**: folhas com `width` e `height` determinísticos (`Fixed` ou `Percent` finito em ambos os eixos) ignoram totalmente o `LeafMeasurer`; folhas intrínsecas inalteradas reutilizam resultados de uma cache LRU (`4096` entradas, `layoutLeafCacheHits()`), limpa automaticamente em hot reload, troca de idioma e desmontagem.
- **Reutilização de `LeafMeasurer` e reset de vistas de medição**: `KairoRenderEngine`, `WebRenderer` e `FakeRenderer` mantêm uma única instância de `LeafMeasurer`, e `KairoViewFactory.createMeasureView(...)` repõe o estado das *scratch views* Android antes de cada medição real.

### 6. Batching de Estado
Agrupe múltiplas atualizações consecutivas dentro de `State.transaction(() -> { ... })` ou `runtime.batch(...)` para executar **apenas um passe** de layout e reconciliação no fim.

### 7. Fast-Paths Zero-Allocation no `Reconciler`, `KairoRuntime` e `ComponentRegistry`
- **Fast-path posicional e de identidade no `Reconciler`**: quando `prev == next`, o `diff` retorna de imediato (`List.of()`); quando o número, tipos e chaves/IDs lógicos dos filhos coincidem na mesma posição, `reconcileChildren` ignora completamente as alocações de `HashMap`, `IdentityHashMap`, LIS e `IndexedBlockList`, reconciliando os filhos em linha em `O(n)` sem alocação adicional. Mapas `props` idênticos por referência (`prevProps == nextProps`) e nós folha sem filhos também saltam iterações desnecessárias.
- **Construção enxuta de `VirtualNode` / `LayoutNode`**: `ComponentDescriptor.defaultProperties()` é pré-calculado uma única vez na construção do descritor; `ComponentRegistry.findOrNull(...)` e `findExpanderOrNull(...)` evitam alocar `Optional` e lambdas por nó em `buildNode` e `toLayoutNode`; nós folha sem `<Slot>` ou filhos não alocam listas de ancestrais, filhos nem mapas mutáveis de eventos/`writableBindings`; e `VirtualNode.ofTrusted(...)` reutiliza coleções já imutáveis/exclusivas sem clonar tabelas em `Map.copyOf`/`Set.copyOf`/`List.copyOf`.

### 8. Journal Incremental `O(P)` e Saltos No-Op no Renderer Android (`KairoRenderEngine`)
- **Rollback incremental `O(P)` (`BatchUndoJournal`)**: em vez de clonar toda a árvore montada (`O(N)`) a cada frame em `captureSnapshot()`, `KairoRenderEngine.applyBatch(...)` regista deltas de propriedades, estilo, limites, estado visual e filhos **apenas para os nós efetivamente tocados** pelos patches do lote, garantindo reversão atómica completa em caso de erro sem penalizar frames normais nem frames pequenos em árvores grandes.
- **Remoção `O(1)`, filtro no-op e limites relativos**: `UpdateProp`, `UpdateStyle`, `UpdateVisualStates` e `UpdateBounds` ignoram mutações idênticas; `RemoveNode` desanexa via `parentId` em `O(1)`; e `handleUpdateBounds` só propaga recálculo de limites relativos aos filhos quando a origem `(x, y)` do nó pai se altera (`BatchUndoJournal.shouldPropagateBoundsToChildren`). No `WebRenderer`, foi também removida a acumulação histórica sem limite (`allAppliedPatches`).

## Exemplos práticos
Verificação de orçamento de frame completo e caches ativas (`FullFramePerformanceBenchmarkTest`):
```java
RuntimeMetrics m = runtime.lastMetrics();
assertThat(m.totalMillis()).isLessThan(16.67);
assertThat(runtime.metricsSummary().p95TotalMillis()).isLessThan(16.67);
assertThat(runtime.styleCacheHits()).isPositive();
assertThat(runtime.layoutLeafCacheHits()).isPositive();
```
Executar a suíte de benchmark fim-a-fim (digitação em `<Form>`/`<Input>`, scroll em `<List>` virtualizada, transições `<Slot>` e `runtime.batch`):
```bash
./gradlew :tests:runtime-tests:test --tests dev.kairo.runtime.FullFramePerformanceBenchmarkTest
./gradlew :libraries:kairo-renderer-android:test --tests dev.kairo.renderer.android.BatchUndoJournalTest
```

## Erros comuns
- **Usar `<Scroll><Column>` com `Item for` em vez de `<List>` para 1.000 itens:** sem `<List>`, todos os 1.000 nós são criados e medidos de imediato.
- **Executar I/O ou parsing pesado dentro de getters ligados ao XML:** getters são avaliados na construção da árvore. Carregue dados antecipadamente com `FutureState`.
- **Medir apenas o `Reconciler` isolado:** o custo real de um frame inclui construção da árvore, cascata CSS, sub-fases de `LayoutEngine`, chamadas a `LeafMeasurer` e aplicação de patches no renderer.

## Limitações conhecidas
- Recompute reentrante possui guarda de limite (`MAX_RECOMPUTE_PASSES = 32`); atualizações que disparem loops infinitos de estado serão interrompidas com exceção explícita.
