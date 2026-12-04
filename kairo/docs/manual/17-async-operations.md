# Capítulo 17 — Async Operations

## O que é
O módulo `kairo-async` oferece duas peças complementares para operações fora da UI thread e resiliência à falta de conectividade: **`FutureState<T>`** (tarefas assíncronas ligadas ao `LifecycleScope`) e **`OfflineSyncQueue`** (fila durável *offline-first* com *retry*, backoff exponencial e *Dead-Letter Queue*).

## Porque existe
Threads soltas e `CompletableFuture` sem controlo causam *memory leaks*, atualizações obsoletas (*race conditions*) depois de o utilizador mudar de ecrã e perda de dados quando cai a rede móvel.

## Quando utilizar
- **`FutureState<T>`**: chamadas HTTP, consultas pesadas a base de dados local, leitura de ficheiros grandes.
- **`OfflineSyncQueue`**: submissões de formulários, criação/edição de registos ou ações críticas que precisam de sobreviver a quedas de rede e reinícios da aplicação.

## Como utilizar

### 1. `FutureState<T>`
```java
FutureState<String> profileLoad = FutureState.run(
        lifecycleScope,
        FutureState.Schedulers.IO,
        FutureState.Schedulers.ui(),
        token -> {
            token.throwIfCancelled();
            return repository.fetchProfile(token);
        }
);
```
`FutureState` expõe estados reativos prontos para o XML: `status` (`IDLE`, `RUNNING`, `SUCCESS`, `ERROR`, `CANCELLED`), `isLoading`, `isSuccess`, `isError`, `value` e `error`. Quando a vista é desmontada, `LifecycleScope` cancela automaticamente o token e ignora resultados tardios graças ao *generation guard*.

### 2. `OfflineSyncQueue` (Offline-First)
Em qualquer `KairoView` / `KairoScreen`, tem acesso direto aos utilitários nativos:
```java
enqueueOffline("req-101", "create_order", "{\"total\":49.90}", "order:101");
```
E no XML pode ligar diretamente propriedades reativas ou no Java consultar:
- `isOnline()`, `pendingSyncCount()`, `syncStatus()`
- `runtime.offlineQueue().setActionExecutor(action -> apiClient.send(action))`
- Persistência em disco via `new OfflineSyncQueue(new FileOfflineActionStore(path))`.

## Exemplos práticos
Se estiver offline, `enqueueOffline(...)` grava a ação no armazenamento local, coloca `syncStatus` em `OFFLINE` e executa o envio automaticamente mal `runtime.setOnline(true)` seja sinalizado pelo host Android ou Web.

## Erros comuns
- **Ignorar `token.throwIfCancelled()` dentro de ciclos demorados:** verificação cooperativa garante que trabalho cancelado para imediatamente.
- **Usar `ExecutorService` próprio para atualizar `@UIState` diretamente:** encaminhe resultados através de `FutureState` ou `UiScheduler`.

## Limitações conhecidas
- Na v1, a fila `OfflineSyncQueue` fornece toda a infraestrutura de persistência, políticas de duplicação (`KEEP_ALL`, `COALESCE_LATEST`, `DROP_IF_PENDING`), *backoff* exponencial e DLQ; o adaptador concreto de transporte HTTP (`ActionExecutor`) é registado pela aplicação.
