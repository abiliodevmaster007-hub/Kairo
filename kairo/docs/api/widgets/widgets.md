# API Reference: Widgets & Componentes XML (v1)

Todos os componentes oficiais do Kairo v1 são independentes de plataforma e descritos pelos seus `ComponentDescriptor`. Cada widget abaixo funciona tanto em **Android** como em **Web** (`kairo web`) e em **testes** (`FakeRenderer`).

---

## 1. Layout e Estrutura (`kairo-components-basic`)

| Tag XML | SemanticRole | Axis Hint | Filhos | Props Principais (padrão) | Eventos |
|---|---|---|---|---|---|
| `Screen` | `CONTAINER` | `VERTICAL` | `MULTIPLE` | `id`, `target`, `initialRoute`, `title`, `padding` (`"0"`), `gap` (`"0"`) | — |
| `Column` | `CONTAINER` | `VERTICAL` | `MULTIPLE` | `gap` (`"0"`), `padding` (`"0"`), `align` (`"stretch"`), `wrap` (`"nowrap"`) | — |
| `Row` | `CONTAINER` | `HORIZONTAL` | `MULTIPLE` | `gap` (`"0"`), `padding` (`"0"`), `align` (`"center"`), `wrap` (`"nowrap"`) | — |
| `Box` | `CONTAINER` | `OVERLAY` | `MULTIPLE` | `padding` (`"0"`), `align` (`"start"`) | `onClick` (`ClickEvent`) |
| `Stack` | `CONTAINER` | `OVERLAY` | `MULTIPLE` | `padding` (`"0"`), `align` (`"center"`) | — |
| `Scroll` | `CONTAINER` | `VERTICAL` | `SINGLE` | `axis` (`"vertical"`), `padding` (`"0"`), `showsIndicator` (`true`) | `onScroll` (`ScrollEvent`) |
| `Card` | `CONTAINER` | `VERTICAL` | `MULTIPLE` | `padding` (`"16"`), `elevation` (`"2"`), `variant` (`"elevated"`), `disabled` (`false`), `enabled` (`true`) | `onClick`, `onFocus` |
| `Divider` | `CONTAINER` | `LEAF` | `NONE` | `orientation` (`"horizontal"`), `thickness` (`"1"`) | — |
| `Item` | `CONTAINER` | `VERTICAL` | `MULTIPLE` | `for` (**obrigatório**), `key` | — |

> **Nota sobre `<Scroll>`:** Aceita apenas **1 filho direto** (`ChildrenPolicy.SINGLE`). Envolve sempre vários elementos num `<Column>` ou `<Row>`.

---

## 2. Texto, Media, Ações e Feedback (`kairo-components-basic`)

| Tag XML | SemanticRole | Filhos | Props Principais (padrão) | Eventos |
|---|---|---|---|---|
| `Text` | `TEXT` | `NONE` | `value` (`""`), `text` (`""`), `maxLines`, `selectable` (`false`), `heading` (`false`) | — |
| `Button` | `BUTTON` | `NONE` *(ou texto interno)* | `text` (`""`), `disabled` (`false`), `enabled` (`true`), `variant` (`"primary"`) | `onClick` (`ClickEvent`), `onFocus` (`FocusEvent`) |
| `Image` | `IMAGE` | `NONE` | `src` (**obrigatório**), `alt` (**obrigatório**), `fit` (`"contain"`) | — |
| `Progress` | `PROGRESS` | `NONE` | `value` (`Double`), `max` (`1.0`), `indeterminate` (`true`) | — |

---

## 3. Input e Seleção (`kairo-components-input`)

| Tag XML | SemanticRole | Filhos | Props Principais (padrão) | Eventos |
|---|---|---|---|---|
| `Input` | `INPUT` | `NONE` | `value` (`""`), `label` (`""`), `placeholder` (`""`), `hint` (`""`), `type` (`"text"`), `maxLength`, `disabled` (`false`), `enabled` (`true`), `error` (`false`) | `onInput`, `onChange`, `onFocus`, `onSubmit` |
| `TextArea` | `INPUT` | `NONE` | `value` (`""`), `label` (`""`), `placeholder` (`""`), `hint` (`""`), `rows` (`4`), `maxLength`, `disabled` (`false`), `enabled` (`true`), `error` (`false`) | `onInput`, `onChange`, `onFocus` |
| `Checkbox` | `CHECKBOX` | `NONE` | `checked` (`false`), `label` (`""`), `disabled` (`false`), `enabled` (`true`), `error` (`false`) | `onChange`, `onFocus` |
| `Switch` | `SWITCH` | `NONE` | `checked` (`false`), `label` (`""`), `disabled` (`false`), `enabled` (`true`) | `onChange`, `onFocus` |
| `Select` | `SELECT` | `NONE` | `value` (`""`), `options` (`""`), `placeholder` (`""`), `disabled` (`false`), `enabled` (`true`), `error` (`false`) | `onChange`, `onFocus` |

---

## 4. Formulários (`kairo-components-form`)

| Tag XML | SemanticRole | Filhos | Props Principais (padrão) | Eventos |
|---|---|---|---|---|
| `Form` | `FORM` | `MULTIPLE` | `validateOn` (`"submit"` — `"submit"`, `"blur"`, `"change"`), `disabled` (`false`), `enabled` (`true`) | `onSubmit` (`SubmitEvent`) |
| `FormField` | `CONTAINER` | `SINGLE` | `name` (**obrigatório**), `label` (`""`), `helperText` (`""`), `sensitive` (`false`) | — |

> **Segurança:** Definir `sensitive="true"` no `FormField` (ou `.sensitive(true)` no `FieldState`) faz com que `FormController.safeSnapshot()` e `TreeInspector` (`/devtools`) redatem automaticamente o valor com `"••••••"`.

---

## 5. Listas (`kairo-components-list`)

| Tag XML | SemanticRole | Filhos | Props Principais (padrão) | Eventos |
|---|---|---|---|---|
| `List` | `LIST` | `TEMPLATE` | `items` (**obrigatório**), `key` (**obrigatório**), `virtualized` (`true`), `estimatedItemHeight` (`56.0`), `overscan` (`4`), `emptyMessage` (`""`) | `onScroll` (`ScrollEvent`) |

**Padrão obrigatório:**
```xml
<List items="{tasks}" key="id" estimatedItemHeight="64" overscan="4" emptyMessage="Sem itens">
  <Item for="{tasks}" key="{item.id}">
    <Card><Text value="{item.title}"/></Card>
  </Item>
</List>
```

---

## 6. Navegação, Shell e Menus (`kairo-navigation` e `kairo-components-navigation`)

### Rotas e Composição de Shell
| Tag XML | Filhos | Props Principais |
|---|---|---|
| `Routes` | `MULTIPLE` (`<Route>`) | `initial`, `initialRoute`, `initialPath` (`"/"`) |
| `Route` | `MULTIPLE` (sub-rotas) | `name`, `view`, `path`, `screen`, `shell`, `slot`, `initialRoute`, `history` (`true`), `transition` (`"none"`), `initial` (`false`) |
| `Fragment` | `MULTIPLE` | `target` (classe `KairoScreen` / `KairoView`) |
| `Slot` | `MULTIPLE` | `name` (`"default"`) |

### `TopBar` e subcomponentes
- `TopBar`: `visible` (`true`), `enabled` (`true`) — expande para `Row`
- `TopBarBack`: `icon` (`"arrow-left.svg"`), `onClick` (`"navigate().back()"`)
- `TopBarTitle`: `text`, `subtitle`
- `TopBarAction`: `icon`, `text`, `onClick`, `enabled` (`true`), `visible` (`true`)
- `TopBarActions`, `TopBarLeading`, `TopBarCenter`, `TopBarTrailing`: contentores horizontais
- `TopBarLogo`: `src` (**obrigatório**)

### `NavBar` e `Drawer`
- `NavBar`: `visible` (`true`), `enabled` (`true`)
- `NavItem`: `route`, `icon`, `text`, `enabled` (`true`), `visible` (`true`), `selected` (`false`), `onClick`
- `Drawer`: `visible` (`true`), `enabled` (`true`), `open` (`false`)
- `DrawerHeader`, `DrawerFooter`: blocos verticais de topo/rodapé
- `DrawerSection`, `DrawerGroup`: `title`, `expanded` (`true` em `DrawerGroup`)
- `DrawerItem`: `route`, `icon`, `text`, `onClick`, `enabled` (`true`), `visible` (`true`), `selected` (`false`)
- `DrawerSubItem`: `route`, `text`, `onClick`
- `DrawerDivider`: separador visual
- `DrawerBadge`: `value`

### Ação Flutuante
- `FloatActionButton`: `icon`, `text`, `onClick`, `position` (`"bottom-end"`), `size` (`"normal"`), `visible` (`true`), `enabled` (`true`)

---

## 7. Atributos Globais Suportados em Qualquer Elemento

- `id`: Identificador lógico usado em CSS (`#meuId`), testes (`FakeRenderer.findById`) e `/devtools`.
- `class`: Uma ou mais classes KCSS separadas por espaços (`class="card primary"`).
- `if`: Expressão booleana para renderização condicional (`if="{count > 0}"`).
- `key`: Chave estável para reconciliação incremental (`key="{item.id}"`).
- `visible` / `enabled`: Controlo declarativo de visibilidade e interatividade.
