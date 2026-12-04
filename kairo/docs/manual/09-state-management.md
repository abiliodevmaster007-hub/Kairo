# Capítulo 09 — State Management

## O que é
A gestão de estado no Kairo garante que, sempre que os dados do ecrã mudam, apenas os nós visuais dependentes dessa informação são recalculados e atualizados através de patches incrementais.

## Porque existe
Gerir manualmente `TextView.setText`, visibilidade e recriação de listas gera inconsistências visuais e código difícil de manter. Com estado reativo, a UI é sempre uma função determinística do estado atual.

## Quando utilizar
Sempre que um ecrã possua valores que mudam ao longo do tempo (texto digitado, carregamentos, contadores, filtros, sessões ou listas).

## Como utilizar

O Kairo oferece **três abordagens ergonómicas**:

### 1. `@UIState` em `KairoScreen` / `KairoView` (Recomendado para a maioria dos ecrãs)
Declare campos Java normais anotados com `@UIState`. O runtime monitoriza alterações feitas dentro de ações de UI ou `setState(...)`:
```java
public final class CounterView extends KairoScreen {
    @UIState
    int count = 0;

    public void increment() {
        count++;
    }
}
```

### 2. Primitivos Reativos Explícitos (`State<T>`, `Derived<T>`, `ObservableList<T>`)
Ideais para estado partilhado entre módulos ou dependências computadas complexas sem glitchess:
```java
State<Integer> price = State.of(100);
State<Integer> qty = State.of(2);
Derived<Integer> total = Derived.derive(() -> price.get() * qty.get());
ObservableList<String> items = ObservableList.of("Item A", "Item B");
```

### 3. Batching de múltiplas atualizações (`State.transaction`)
Evita recomputações intermédias quando várias variáveis mudam em conjunto:
```java
State.transaction(() -> {
    price.set(120);
    qty.set(3);
}); // Recomputa uma única vez no fim
```

## Exemplos práticos
Em XML, basta referenciar o nome do campo ou método:
```xml
<Text value="Total: {total}"/>
<Button onClick="increment">+1 ({count})</Button>
```

## Erros comuns
- **Alterar estado numa thread em segundo plano com `ConcurrencyPolicy.STRICT_THROW`:** mutações diretas em `State<T>` fora da UI thread respeitam o `ReactiveRuntimeConfig`. Prefira `FutureState` ou `setState(() -> ...)` no callback de UI.
- **Esquecer de remover campos auxiliares não visuais do tracking:** marque contadores internos, caches ou clientes HTTP com `@Stateless`.

## Limitações conhecidas
- Ciclos em `Derived` (A depende de B que depende de A) são bloqueados em runtime com erro explícito (máximo de `100` rondas de propagação por transação).
- A introspecção de `@UIState` deteta alterações em ações invocadas pelo Kairo e dentro de `setState(...)`; alterações externas fora desses contextos exigem `setState(...)` ou `State<T>`.
