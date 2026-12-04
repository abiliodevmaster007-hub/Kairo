# API Reference: Estado & Reatividade (`kairo-state`)

Pacote: `dev.kairo.state`

O sistema reativo do Kairo é neutro de plataforma, livre de *glitches* (atualizações inconsistentes intermediárias) e protegido contra ciclos infinitos.

---

## `State<T>`

Contentor de valor reativo observável.

### Métodos principais

| Assinatura | Descrição |
|---|---|
| `static <T> State<T> of(T initialValue)` | Cria um novo estado com valor inicial. |
| `T get()` | Lê o valor atual e **regista a dependência** se chamado dentro de um `Derived` ou avaliação de binding. |
| `T peek()` | Lê o valor atual **sem registar dependência**. |
| `void set(T nextValue)` | Atualiza o valor (se diferente segundo `Objects.equals`) e propaga alterações dentro de uma transação implícita ou ativa. |
| `void update(UnaryOperator<T> updater)` | Lê o valor atual e aplica `updater` de forma segura na thread de UI. |
| `Disposable subscribe(Consumer<T> listener)` | Subscreve alterações futuras e devolve um `Disposable` para cancelar. |
| `static void transaction(Runnable block)` | Agrupa múltiplas mutações de `State` e `ObservableList` num único flush coalescido. |
| `static <T> T untracked(Supplier<T> supplier)` | Executa `supplier` sem capturar leituras reativas na pilha de rastreamento. |

```java
State<Integer> count = State.of(0);
State<String> label = State.of("Itens");

State.transaction(() -> {
    count.set(5);
    label.set("Selecionados");
});
```

---

## `Derived<T>`

Computação reativa cacheada que rastreia automaticamente quaisquer `State<T>`, `Derived<T>` ou `ObservableList<T>` lidos durante a sua execução.

### Métodos principais

| Assinatura | Descrição |
|---|---|
| `static <T> Derived<T> derive(Supplier<T> computer)` | Cria e calcula imediatamente o valor derivado. |
| `T get()` | Devolve o valor em cache e regista dependência caso esteja dentro de outro `Derived`. |
| `Disposable subscribe(Consumer<T> listener)` | Notifica quando o valor computado muda efetivamente. |
| `void dispose()` | Limpa todas as subscrições internas e liberta recursos. |
| `boolean isDisposed()` | Indica se já foi descartado. |

- **Deteção de ciclos:** Lança `IllegalStateException("Cyclic Derived dependency detected")` em dependências circulares (`A -> B -> A`).

---

## `ObservableList<T>`

Coleção observável que emite mutações granulares em vez de invalidar apenas uma lista opaca.

### `Mutation<T>` (`sealed interface`)
- `Added<T>(int index, T item)`
- `Removed<T>(int index, T item)`
- `Updated<T>(int index, T previousItem, T newItem)`
- `Moved<T>(int fromIndex, int toIndex, T item)`
- `Cleared<T>()`
- `ReplacedAll<T>(List<T> previous, List<T> current)`
- `Batch<T>(List<Mutation<T>> mutations)`

### Métodos principais
- `static <T> ObservableList<T> of()` / `of(List<T> initial)`
- `List<T> snapshot()`, `int size()`, `boolean isEmpty()`, `T get(int index)` (registam leitura reativa)
- `void add(T item)`, `void add(int index, T item)`, `void removeAt(int index)`, `boolean remove(T item)`
- `set(int index, T item)`, `move(int from, int to)`, `clear()`, `setAll(List<T> next)`
- `Disposable subscribe(Consumer<Mutation<T>> listener)`

---

## `UiScheduler`, `ConcurrencyPolicy` e `ReactiveRuntimeConfig`

Controlam em que thread as mutações reativas ocorrem e como erros são reportados.

### `ConcurrencyPolicy`
- `DISPATCH_TO_UI` *(padrão)*: Mutações chamadas fora da UI thread são reencaminhadas para o `UiScheduler` configurado.
- `STRICT_THROW`: Lança `IllegalStateException` se `State.set` / `ObservableList` for mutado fora da UI thread.
- `IMMEDIATE`: Executa diretamente na thread chamadora (útil em testes síncronos específicos).

### `ReactiveRuntimeConfig`
- `setUiScheduler(UiScheduler scheduler)`
- `setConcurrencyPolicy(ConcurrencyPolicy policy)`
- `setErrorHandler(ReactiveErrorHandler handler)`
- `resetDefaults()`

---

## `TwoWayLoopGuard`

Evita ciclos infinitos em bindings bidirecionais (`value` entre modelo e widget de input).

```java
TwoWayLoopGuard guard = new TwoWayLoopGuard();
guard.runFromView(() -> modelState.set(textFromInput));
guard.runFromModel(() -> widget.setText(modelState.get()));
```
