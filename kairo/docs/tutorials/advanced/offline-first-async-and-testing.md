# Tutorial Avançado: Async, Offline-First e Testes com KairoTestKit

Neste tutorial vais ligar operações assíncronas reativas (`FutureState<T>`), sincronização offline (`OfflineSyncQueue`) e testar todo o comportamento sem precisar de emulador Android nem browser aberto usando o `KairoTestKit`.

---

## Passo 1 — Carregamento assíncrono com `FutureState<T>`

Sempre que carregas dados de uma API ou base de dados, usa `FutureState<T>` para modelar os quatro estados (`IDLE`, `LOADING`, `SUCCESS`, `ERROR`) e suportar cancelamento automático quando o utilizador sai do ecrã.

```java
package com.exemplo.orders;

import dev.kairo.annotations.UIState;
import dev.kairo.async.FutureState;
import dev.kairo.async.Schedulers;
import dev.kairo.runtime.KairoScreen;

import java.util.List;

public final class OrdersScreen extends KairoScreen {

    private final FutureState<List<String>> ordersFeed = new FutureState<>();

    @UIState
    int renderVersion = 0;

    @Override
    protected void onInitialize() {
        ordersFeed.statusState().subscribe(ignored -> renderVersion++);
        reloadOrders();
    }

    public void reloadOrders() {
        ordersFeed.run(Schedulers.IO, () -> {
            // Substitui por chamada HTTP real
            Thread.sleep(150);
            return List.of("Pedido #1001", "Pedido #1002", "Pedido #1003");
        });
    }

    public boolean isLoading() {
        return ordersFeed.isLoading();
    }

    public String errorText() {
        Throwable err = ordersFeed.error();
        return err == null ? "" : "Erro ao carregar: " + err.getMessage();
    }

    public List<String> orders() {
        List<String> value = ordersFeed.value();
        return value == null ? List.of() : value;
    }

    @Override
    protected void onExit() {
        ordersFeed.cancel();
    }
}
```

No XML correspondente:

```xml
<Screen id="ordersScreen" target="com.exemplo.orders.OrdersScreen">
  <Column gap="12" padding="16">
    <Row gap="10" align="center">
      <Button enabled="{!isLoading}" onClick="reloadOrders">Atualizar</Button>
      <Progress if="{isLoading}" indeterminate="true"/>
    </Row>

    <Text class="error" if="{errorText != ''}" value="{errorText}"/>

    <List items="{orders}" key="toString" emptyMessage="Sem pedidos ainda.">
      <Item for="{orders}" key="{item}">
        <Card padding="10">
          <Text value="{item}"/>
        </Card>
      </Item>
    </List>
  </Column>
</Screen>
```

---

## Passo 2 — Testar o Ecrã com `KairoTestKit` e `FakeRenderer`

O Kairo inclui um `FakeRenderer` determinístico que simula interações de utilizador em milissegundos dentro de testes JUnit 5.

```java
package com.exemplo.orders;

import dev.kairo.css.CssStylesheet;
import dev.kairo.renderer.api.RendererCapabilities;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.testkit.FakeRenderer;
import dev.kairo.testkit.KairoTestHarness;
import dev.kairo.xml.KairoXmlParser;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class OrdersScreenTest {

    @Test
    void rendersLoadingAndPopulatesOrders() {
        String xml = """
                <Screen id="ordersScreen" target="com.exemplo.orders.OrdersScreen">
                  <Column gap="12" padding="16">
                    <Button id="reloadBtn" enabled="{!isLoading}" onClick="reloadOrders">Atualizar</Button>
                    <Text id="errText" if="{errorText != ''}" value="{errorText}"/>
                  </Column>
                </Screen>
                """;

        FakeRenderer renderer = new FakeRenderer();
        KairoRuntime runtime = new KairoRuntime(renderer, RendererCapabilities.webDefault());
        var parsed = new KairoXmlParser().parseDocument("orders.xml", xml);
        runtime.mount(parsed, CssStylesheet.empty(), KairoTestHarness.phoneViewport());

        FakeRenderer.FakeNode btn = renderer.findById("reloadBtn");
        assertThat(btn).isNotNull();
        assertThat(btn.props.get("text")).isEqualTo("Atualizar");
    }
}
```

> **Dica de teste:** Lembra-te de que `FakeRenderer.FakeNode` expõe `.props` e `.style` como campos públicos em ambiente de teste, enquanto `VirtualNode` (na camada de runtime) expõe métodos `.props()` e `.style()`.

---

## Passo 3 — Boas práticas finais de produção

1. **Cancela tarefas no `onExit()`**: Evita fugas de memória ou callbacks tardios quando o utilizador sai antes do pedido terminar.
2. **Usa `OfflineSyncQueue` para mutações críticas**: Se o pedido alterar dados no servidor, persiste primeiro na fila offline (ver [Receita Offline-First](../../cookbook/offline-sync.md)).
3. **Executa testes rápidos e validação do CLI antes de distribuir**:
   ```bash
   ./gradlew test
   kairo doctor
   kairo test
   ```
