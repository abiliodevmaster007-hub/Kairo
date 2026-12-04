# Capítulo 26 — Performance

## O que é
As técnicas, garantias algorítmicas e ferramentas de medição (`RuntimeMetrics`) integradas no Kairo para manter renderizações rápidas mesmo com milhares de elementos.

## Porque existe
Interfaces móveis precisam de responder abaixo dos `16 ms` por frame para garantir fluidez de 60 fps. O Kairo mede cada etapa do frame e evita reconstruções globais desnecessárias.

## Quando utilizar
Ao construir ecrãs complexos, feeds longos ou otimizar animações de scroll e respostas de formulários.

## Como utilizar

### 1. Ler métricas por frame (`RuntimeMetrics`)
```java
RuntimeMetrics m = runtime.lastMetrics();
// Tempos em ms: treeConstructionMillis(), styleResolutionMillis(),
// layoutMillis(), reconciliationMillis(), patchApplicationMillis(), totalMillis()
// Cardinalidades: nodesCreated(), nodesChanged(), nodesMoved(), nodesRemoved(), patchesEmitted()
```

### 2. Reconciliação `O(1)` com chaves estáveis (`StableKey`)
Em listas dinâmicas ou blocos condicionais repetidos, defina sempre `key="{item.id}"` para que o `Reconciler` reutilize nós em `O(1)` sem destruir e recriar elementos do renderer.

### 3. Virtualização de Listas & Pooling de Nós
Configure `estimatedItemHeight` e `overscan` em `<List>`:
- Em **WebRenderer**, elementos DOM fora da janela entram num *pool* de reciclagem em vez de serem alocados do zero a cada scroll.
- Em **Android**, as vistas de item são recicladas pelo motor nativo.

### 4. Batching de Estado
Agrupe múltiplas atualizações consecutivas dentro de `State.transaction(() -> { ... })` ou `runtime.batch(...)` para executar **apenas um passe** de layout e reconciliação no fim.

## Exemplos práticos
Verificação de orçamento de frame em testes:
```java
RuntimeMetrics m = runtime.lastMetrics();
assertThat(m.totalMillis()).isLessThan(16.0);
```

## Erros comuns
- **Usar `<Scroll><Column>` com `Item for` em vez de `<List>` para 1.000 itens:** sem `<List>`, todos os 1.000 nós são criados e medidos de imediato.
- **Executar I/O ou parsing pesado dentro de getters ligados ao XML:** getters são avaliados na construção da árvore. Carregue dados antecipadamente com `FutureState`.

## Limitações conhecidas
- Recompute reentrante possui guarda de limite (`MAX_RECOMPUTE_PASSES = 32`); atualizações que disparem loops infinitos de estado serão interrompidas com exceção explícita.
