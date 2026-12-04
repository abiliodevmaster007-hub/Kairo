# Curso 08 — Asynchronous Operations

**Objetivo:** Executar operações demoradas fora da thread de UI com `FutureState<T>`, evitar sobrescritas de pedidos antigos (proteção de geração) e cancelar trabalho ao sair do ecrã.

---

## Videoaulas

1. **Aula 8.1 — Porque a UI thread não pode bloquear** (10 min): `Schedulers.IO`, `Schedulers.COMPUTE` e `Schedulers.ui()`.
2. **Aula 8.2 — Os 5 estados de `FutureState<T>`** (14 min): `IDLE`, `RUNNING`, `SUCCESS`, `ERROR` e `CANCELLED`.
3. **Aula 8.3 — Cancelamento cooperativo e `LifecycleScope`** (12 min): `CancellationToken`, `reload()`, `retry()` e `onExit()`.

---

## Exemplo Prático

```java
package com.academy.async;

import dev.kairo.annotations.UIState;
import dev.kairo.async.FutureState;
import dev.kairo.runtime.KairoScreen;

public final class WeatherScreen extends KairoScreen {
    private final FutureState<String> forecastFuture = new FutureState<>();

    @UIState
    boolean loading = false;

    @UIState
    String forecastText = "Ainda não carregado.";

    @UIState
    String errorText = "";

    @Override
    protected void onInitialize() {
        forecastFuture
                .onSuccess(result -> {
                    loading = false;
                    errorText = "";
                    forecastText = result;
                })
                .onError(err -> {
                    loading = false;
                    errorText = "Erro: " + err.getMessage();
                });
    }

    public void loadForecast() {
        loading = true;
        errorText = "";
        forecastFuture.launch(token -> {
            Thread.sleep(250);
            token.throwIfCancelled();
            return "Lisboa: 22°C, céu limpo";
        });
    }

    public void cancelRequest() {
        forecastFuture.cancel();
        loading = false;
    }

    @Override
    protected void onExit() {
        forecastFuture.cancel();
    }
}
```

---

## Exercícios

1. Dispara `loadForecast()` duas vezes seguidas e verifica que apenas a geração mais recente atualiza `forecastText`.
2. Adiciona um botão `Tentar novamente` visível apenas quando `errorText != ''` que chama `forecastFuture.retry()`.

---

## Mini-Projeto do Módulo

**Pesquisa com Debounce/Cancelamento**: Campo de busca que cancela o pedido anterior antes de lançar um novo `FutureState<List<String>>`.

## Ligação ao Projeto Final

Adiciona carregamento assíncrono de tarefas remotas, barra de progresso (`<Progress>`) e recuperação de erros ao **Kairo TaskFlow**.
