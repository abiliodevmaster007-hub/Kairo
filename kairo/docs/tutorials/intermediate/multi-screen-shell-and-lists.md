# Tutorial Intermédio: Shell com Vários Ecrãs, Navegação e Listas

Neste tutorial vais transformar uma tela isolada numa aplicação estruturada com múltiplas páginas, barra superior (`TopBar`), barra inferior (`NavBar`), um contentor `<Slot>` para fragmentos e uma lista dinâmica com chaves estáveis.

---

## Passo 1 — Configurar o mapa de rotas (`src/main/res/kairo/routes.xml`)

```xml
<Routes initial="shell">
  <Route name="shell" view="shell.xml" initialRoute="catalog" transition="fade">
    <Route name="catalog" view="fragments/catalog.xml" slot="content" transition="fade"/>
    <Route name="cart" view="fragments/cart.xml" slot="content" transition="slide"/>
  </Route>
  <Route name="product" path="/product/{id}" view="product.xml" transition="slide"/>
</Routes>
```

Aqui definimos:
- `shell` como ecrã contentor persistente, abrindo por defeito o fragmento `catalog` dentro de `<Slot name="content"/>`.
- `product` como um ecrã completo independente com parâmetro dinâmico `{id}`.

---

## Passo 2 — Criar o Shell (`src/main/res/kairo/shell.xml`)

```xml
<Screen id="shellScreen" target="com.exemplo.shop.ShellScreen" class="shell">
  <TopBar class="topbar">
    <TopBarTitle text="Kairo Store" subtitle="Catálogo Multiplataforma"/>
    <TopBarAction text="Ajuda" onClick="openFeatured"/>
  </TopBar>

  <Slot name="content"/>

  <NavBar class="navbar">
    <NavItem route="catalog" text="Catálogo"/>
    <NavItem route="cart" text="Carrinho"/>
  </NavBar>
</Screen>
```

```java
package com.exemplo.shop;

import dev.kairo.navigation.NavigationArgs;
import dev.kairo.runtime.KairoScreen;

public final class ShellScreen extends KairoScreen {
    public void openFeatured() {
        navigate().to("product", NavigationArgs.builder().put("id", "featured-1").build());
    }
}
```

---

## Passo 3 — Fragmento com Lista Dinâmica (`src/main/res/kairo/fragments/catalog.xml`)

```xml
<Fragment id="catalogFragment" target="com.exemplo.shop.CatalogFragment">
  <Column gap="12" padding="16">
    <Input placeholder="Filtrar produtos..." value="{query}" onChange="onQueryChanged"/>

    <List id="catalogList"
          items="{filteredProducts}"
          key="id"
          estimatedItemHeight="72"
          overscan="3"
          emptyMessage="Nenhum produto corresponde ao filtro.">
      <Item for="{filteredProducts}" key="{item.id}">
        <Card padding="12" elevation="1" onClick="openProduct(item.id)">
          <Row align="center" gap="12">
            <Column gap="4">
              <Text class="item-name" value="{item.name}"/>
              <Text class="item-price" value="{item.priceLabel}"/>
            </Column>
            <Button onClick="openProduct(item.id)">Ver</Button>
          </Row>
        </Card>
      </Item>
    </List>
  </Column>
</Fragment>
```

### Controller `CatalogFragment.java`

```java
package com.exemplo.shop;

import dev.kairo.annotations.UIState;
import dev.kairo.navigation.NavigationArgs;
import dev.kairo.runtime.KairoScreen;

import java.util.List;

public final class CatalogFragment extends KairoScreen {

    public record Product(String id, String name, String priceLabel) {}

    private final List<Product> allProducts = List.of(
            new Product("k1", "Teclado Mecânico Kairo", "129 €"),
            new Product("k2", "Monitor 4K Declarativo", "499 €"),
            new Product("k3", "Rato Ergonómico", "79 €")
    );

    @UIState
    String query = "";

    public void onQueryChanged(String next) {
        query = next == null ? "" : next.trim().toLowerCase();
    }

    public List<Product> filteredProducts() {
        if (query.isEmpty()) {
            return allProducts;
        }
        return allProducts.stream()
                .filter(p -> p.name().toLowerCase().contains(query))
                .toList();
    }

    public void openProduct(String id) {
        navigate().to("product", NavigationArgs.builder().put("id", id).build());
    }
}
```

---

## Passo 4 — Ecrã de Detalhe (`src/main/res/kairo/product.xml` + `ProductScreen.java`)

```xml
<Screen id="productScreen" target="com.exemplo.shop.ProductScreen">
  <TopBar>
    <TopBarBack/>
    <TopBarTitle text="Detalhe do Produto"/>
  </TopBar>
  <Column gap="12" padding="20">
    <Text class="title" value="{headline}"/>
    <Button onClick="goBack">Voltar</Button>
  </Column>
</Screen>
```

```java
package com.exemplo.shop;

import dev.kairo.annotations.UIState;
import dev.kairo.navigation.NavigationArgs;
import dev.kairo.runtime.KairoScreen;

public final class ProductScreen extends KairoScreen {

    @UIState
    String productId = "";

    @Override
    protected void onEnter(NavigationArgs args) {
        productId = args.getString("id", "sem-id");
    }

    public String headline() {
        return "A visualizar produto #" + productId;
    }

    public void goBack() {
        navigate().back();
    }
}
```

---

## Próximo Passo

Avança para o [Tutorial Avançado: Async, Offline-First e Testes com KairoTestKit](../advanced/offline-first-async-and-testing.md).
