# Curso 09 — APIs and Data

**Objetivo:** Consumir APIs externas com segurança, renderizar grandes coleções usando `<List>` com `StableKey`, `estimatedItemHeight` e `overscan`, e persistir mutações offline com `OfflineSyncQueue`.

---

## Videoaulas

1. **Aula 9.1 — Consumo de APIs REST em background** (15 min): `java.net.http.HttpClient` dentro de `FutureState<T>` + mapeamento para `record` imutável.
2. **Aula 9.2 — Listas virtualizadas e `KairoListDiff`** (14 min): Como chaves estáveis evitam perda de estado e reconstruções totais.
3. **Aula 9.3 — Estratégia Offline-First com `OfflineSyncQueue`** (15 min): `FileOfflineActionStore`, `RetryPolicy` e `DuplicatePolicy`.

---

## Exemplo Prático

```java
// Exemplo de sincronização + lista imutável
public record RemoteTask(String id, String title, boolean done) {}

// No XML:
// <List items="{tasks}" key="id" estimatedItemHeight="64" overscan="4" emptyMessage="Sem tarefas.">
//   <Item for="{tasks}" key="{item.id}">
//     <Card><Text value="{item.title}"/></Card>
//   </Item>
// </List>
```

Configuração da fila persistente no controller ou serviço:

```java
OfflineSyncQueue queue = new OfflineSyncQueue(
        new FileOfflineActionStore(Path.of(".kairo-sync/tasks.json")),
        new RetryPolicy(3, 250L, 2.0, 10_000L),
        DuplicatePolicy.COALESCE_LATEST,
        System::currentTimeMillis
);
```

---

## Exercícios

1. Liga `FutureState<List<RemoteTask>>` a uma `<List>` com `estimatedItemHeight="60"` e `overscan="5"`.
2. Simula modo offline (`queue.setOnline(false)`), enfileira 3 edições com a mesma `dedupeKey` em `COALESCE_LATEST` e confirma que apenas a última versão fica na fila.

---

## Mini-Projeto do Módulo

**Leitor de Notas Offline-First**: Lista pesquisável que continua a aceitar criações/edições offline e sincroniza quando a ligação regressa.

## Ligação ao Projeto Final

Integra persistência offline, deduplicação e sincronização automática de tarefas no **Kairo TaskFlow**.
