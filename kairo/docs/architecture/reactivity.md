# Arquitetura de Reatividade (`kairo-state`)

O sistema reativo em `kairo-state` garante propagação determinística, coalescência transacional sem *glitches* e segurança de thread para UI.

---

## 1. Grafo de Dependências Automático

1. Quando um `Derived<T>` é avaliado (ou o runtime avalia um binding `{expr}`), chama `State.beginTracking()`, empurrando um `Set<ReactiveSource>` para a pilha `ThreadLocal` `TRACKING_STACK`.
2. Cada leitura a `State.get()`, `Derived.get()` ou `ObservableList.snapshot()/size()/get()` invoca `State.recordRead(this)`, registando automaticamente a fonte no topo da pilha.
3. No `finally`, `State.endTracking()` devolve o conjunto exato de dependências lidas nessa execução, permitindo subscrever novas fontes e cancelar fontes que deixaram de ser lidas (por exemplo, ramos condicionais).
4. `State.untracked(...)` e `State.peek()` permitem ler sem criar dependência.

---

## 2. Transações Sem Glitches (`TransactionBuffer`)

Alterar vários estados relacionados (`firstName`, `lastName`) um após o outro poderia deixar um `Derived` ou listener num estado intermédio inconsistente (*glitch*).
- `State.transaction(() -> { ... })` cria um `TransactionBuffer` na thread atual.
- Mutações em `State` e `ObservableList` acumulam-se no buffer sem disparar listeners imediatamente.
- No `flushTransaction(tx)`:
  1. Os `dirtyStates` enfileiram os `Derived` dependentes e agendam listeners (coalescidos por `(owner, listener)` via `ListenerKey`).
  2. Os `dirtyDeriveds` são recalculados até estabilizar.
  3. Só depois os callbacks de listeners e batches de `ObservableList` são entregues, seguidos pelos `postFlushHooks` (como o ciclo de reconciliação do runtime).

---

## 3. Proteção Contra Ciclos e Erros

- **`MAX_FLUSH_ROUNDS = 100`** e **`derivedFlushCounts > 32`**: Lançam `IllegalStateException` se listeners ou `Derived` criarem loops infinitos de mutação.
- **Recuperação em `Derived`**: Se um `Derived` já inicializado falhar numa recomputação subsequente, mantém as subscrições antigas + as descobertas antes da exceção e reporta via `ReactiveErrorHandler`, permitindo recuperação automática quando a dependência volta a um valor válido.
- **`TwoWayLoopGuard`**: Impede realimentação circular entre edição no campo de texto e atualização programática do modelo (`Origin.VIEW` vs `Origin.MODEL`).

---

## 4. Política de Threads (`ConcurrencyPolicy`)

Todas as mutações verificam `ReactiveRuntimeConfig.checkUiThreadOrDispatch(...)`:
- `DISPATCH_TO_UI` *(padrão)*: Reencaminha mutações vindas de threads de background para `UiScheduler`.
- `STRICT_THROW`: Falha imediatamente com `IllegalStateException` em violações de thread (útil em auditoria rigorosa).
- `IMMEDIATE`: Executa diretamente na thread chamadora.
