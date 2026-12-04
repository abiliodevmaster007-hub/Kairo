# Receita: Sincronização Offline-First com Fila Persistente

**Objetivo:** Permitir que o utilizador crie ou atualize registos mesmo sem ligação à internet, guardando as ações numa fila persistente com política de tentativas (`RetryPolicy`) e deduplicação (`DuplicatePolicy`).

---

## 1. Estrutura XML (`src/main/res/kairo/notes-sync.xml`)

```xml
<Screen id="notesSyncScreen" target="com.exemplo.app.NotesSyncScreen" class="sync-page">
  <Column gap="12" padding="20">
    <Row gap="10" align="center">
      <Switch id="onlineToggle" label="Simular ligação ativa" checked="{online}" onChange="onNetworkToggled"/>
      <Text class="badge" value="{syncBadge}"/>
    </Row>

    <Row gap="8" align="center">
      <Input id="noteInput"
             placeholder="Escreve uma nota rápida..."
             value="{noteText}"
             onChange="onNoteTextChanged"/>
      <Button onClick="saveNote">Guardar Nota</Button>
    </Row>

    <Row gap="8">
      <Button variant="secondary" enabled="{online}" onClick="flushNow">Sincronizar Agora</Button>
      <Text class="pending-count" value="{pendingLabel}"/>
    </Row>
  </Column>
</Screen>
```

---

## 2. Controller Java (`src/main/java/com/exemplo/app/NotesSyncScreen.java`)

```java
package com.exemplo.app;

import dev.kairo.annotations.UIState;
import dev.kairo.async.FileOfflineActionStore;
import dev.kairo.async.FutureState;
import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.async.OfflineSyncQueue.DuplicatePolicy;
import dev.kairo.async.OfflineSyncQueue.FlushResult;
import dev.kairo.async.OfflineSyncQueue.RetryPolicy;
import dev.kairo.runtime.KairoScreen;

import java.nio.file.Path;
import java.util.UUID;

public final class NotesSyncScreen extends KairoScreen {

    private final OfflineSyncQueue queue;

    @UIState
    boolean online = false;

    @UIState
    String noteText = "";

    @UIState
    int pendingCount = 0;

    @UIState
    String lastEvent = "Pronto";

    public NotesSyncScreen() {
        this.queue = new OfflineSyncQueue(
                new FileOfflineActionStore(Path.of(".kairo-sync/notes-queue.json")),
                new RetryPolicy(3, 200L, 2.0, 5_000L),
                DuplicatePolicy.DROP_IF_PENDING,
                System::currentTimeMillis
        );
        this.queue.setActionExecutor(action -> {
            if (!online) {
                throw new IllegalStateException("Sem ligação à rede");
            }
            // Substitui aqui pela chamada HTTP real usando action.actionType() e action.payload()
        });
        this.queue.setOnline(false);
        this.pendingCount = queue.pendingCountState().get();
    }

    public String syncBadge() {
        return online ? "ONLINE — " + lastEvent : "OFFLINE — " + lastEvent;
    }

    public String pendingLabel() {
        return "Pendentes na fila: " + pendingCount;
    }

    public void onNoteTextChanged(String v) {
        noteText = v == null ? "" : v;
    }

    public void onNetworkToggled(Object value) {
        online = value instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(value));
        queue.setOnline(online);
        pendingCount = queue.pendingCountState().get();
        if (online) {
            lastEvent = "Ligação restaurada";
        }
    }

    public void saveNote() {
        if (noteText.isBlank()) {
            return;
        }
        String noteId = UUID.randomUUID().toString();
        String payload = noteText.trim();
        noteText = "";

        queue.enqueue(noteId, "create-note", payload, noteId);
        pendingCount = queue.pendingCountState().get();
        lastEvent = online ? "Enviada" : "Guardada localmente";
    }

    public void flushNow() {
        FutureState.Schedulers.IO.execute(() -> {
            FlushResult result = queue.flush();
            FutureState.Schedulers.ui().execute(() -> {
                pendingCount = result.remaining();
                lastEvent = "Sincronizadas: " + result.succeeded() + ", falhas: " + result.failed();
            });
        });
    }
}
```

---

## 3. Como funciona

1. **Armazenamento durável**: `FileOfflineActionStore` persiste pendentes e *dead-letters* em disco para sobreviver a reinícios da aplicação.
2. **Deduplicação**: `DuplicatePolicy.DROP_IF_PENDING` (ou `COALESCE_LATEST` / `KEEP_ALL`) evita envios repetidos usando o parâmetro `dedupeKey`.
3. **Reenvio automático com backoff**: `RetryPolicy(3, 200L, 2.0, 5_000L)` aplica backoff exponencial e move falhas permanentes para a fila de dead-letters após atingir `maxAttempts`.
4. **Drenagem automática ao ficar online**: Chamar `queue.setOnline(true)` dispara automaticamente uma passagem de sincronização se existirem ações pendentes.

---

## 4. Erros comuns a evitar

- **Não registar `setActionExecutor(...)` no arranque:** Sem executor configurado após reiniciar a app, ações antigas carregadas do ficheiro são consumidas pelo executor vazio padrão.
- **Executar `queue.flush()` com chamadas HTTP diretamente na thread de UI:** Envolve o `flush()` num `FutureState.Schedulers.IO` ou usa `queue.flushAsync()`.
- **Guardar segredos sem cifrar no JSON local:** Mantém apenas identificadores e payloads operacionais na fila local.
