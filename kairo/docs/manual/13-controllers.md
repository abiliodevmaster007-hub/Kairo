# Capítulo 13 — Controllers

## O que é
Os **Controllers** em Kairo definem onde vive o estado e os comandos da interface. O framework suporta desde vistas autocontidas (`KairoScreen`) até arquiteturas com controller separado (`KairoView<Controller>`) ou modelo de estado imutável.

## Porque existe
Nem todos os ecrãs têm a mesma complexidade. Um diálogo simples precisa apenas de dois campos `@UIState`, enquanto um módulo financeiro pode beneficiar de separar a lógica pura num `Controller` testável de forma isolada.

## Quando utilizar
- **`KairoScreen` (`extends KairoScreen`)**: ecrãs e fragmentos simples/médios com `@UIState` direto.
- **`KairoView<S>` com `createController()`**: quando quer isolar o estado e os comandos numa classe POJO separada da vista.
- **`KairoView<S>` com record imutável e `initialState()` + `setState(s -> ...)`**: quando prefere arquitetura unidirecional imutável (estilo Redux/MVI).

## Como utilizar

### Estilo 1 — Direto com `KairoScreen` (mais comum)
```java
public final class TasksScreen extends KairoScreen {
    @UIState String filter = "";
    public void clearFilter() { filter = ""; }
}
```

### Estilo 2 — Controller dedicado com `KairoView<AuthController>`
```java
public final class AuthView extends KairoView<AuthController> {
    @Override
    protected AuthController createController() {
        return new AuthController();
    }
}
```
No XML associado, pode ligar tanto `{email}` como `{state.email}` ou `{controller.email}`.

### Estilo 3 — Estado Imutável com Java Record
```java
public record CounterState(int count, boolean busy) {}

public final class CounterView extends KairoView<CounterState> {
    @Override
    protected CounterState initialState() {
        return new CounterState(0, false);
    }

    public void increment() {
        setState(s -> new CounterState(s.count() + 1, s.busy()));
    }
}
```

## Exemplos práticos
Para ecrãs de produção com alta testabilidade (como o `examples/login-slice`), `KairoScreen` oferece o equilíbrio ideal entre concisão e clareza. Quando múltiplos ecrãs partilham regras complexas, injete serviços num controller via `createController()`.

## Erros comuns
- **Misturar mutação direta em records sem chamar `setState(...)`:** um record é imutável; use sempre `setState(prev -> new Record(...))` ou `setStateValue(...)`.
- **Implementar `ScreenModel` manualmente sem necessidade:** a interface `KairoRuntime.ScreenModel` existe para cenários avançados/baixo nível; em aplicações normais use `KairoScreen` ou `KairoView<S>`.

## Limitações conhecidas
- Se usar `KairoView<S>` com `initialState()` **e** `createController()`, `initialState()` tem precedência quando não retorna `null`.
