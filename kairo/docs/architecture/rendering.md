# Arquitetura de Rendering — Virtual UI Tree, Layout e `RenderPatch`

O Kairo nunca acopla o `KairoRuntime` diretamente a `android.view.View` nem a elementos DOM HTML. Em vez disso, produz uma **Virtual UI Tree** imutável/incremental e traduz alterações em operações atómicas (`RenderPatch`).

---

## 1. Virtual UI Tree (`VirtualNode`)

Cada nó avaliado no runtime produz um `VirtualNode` contendo:
- `KairoId` único e `StableKey` opcional (para listas e elementos reutilizáveis).
- Tipo de componente validado (`Column`, `Text`, `Button`, `List`, etc.).
- Propriedades resolvidas (`props()`), estilos computados (`style()` via `StyleEngine`), eventos ligados e `LayoutBounds` calculados (`x`, `y`, `width`, `height`).

---

## 2. Cascata de Estilo (`kairo-style`)

1. `KairoCssParser` transforma o ficheiro `.css` em `CssStylesheet`, rejeitando de imediato seletores ou propriedades web não suportadas (ADR-002).
2. `StyleEngine` aplica regras por ordem de especificidade (`tag`, `.class`, `#id`, pseudo-estados `VisualState` como `PRESSED`, `FOCUSED`, `DISABLED`, `SELECTED`, `CHECKED`, `ERROR`) e resolve `token(...)` contra o `ThemeRegistry` ativo.

---

## 3. Motor de Layout Neutro (`kairo-layout`)

O `LayoutEngine` calcula coordenadas explícitas independentemente da plataforma:
- Respeita `LayoutAxisHint` (`VERTICAL` em `Column`/`Screen`, `HORIZONTAL` em `Row`/`TopBar`/`NavBar`, `OVERLAY` em `Box`/`Stack`).
- Aplica `padding`, `gap`, alinhamentos (`align`), tamanhos e restrições de viewport (`LayoutConstraints`).
- Para listas virtualizadas (`<List virtualized="true">`), calcula janelas (`VirtualListWindow`) usando `estimatedItemHeight`, `scrollOffsetY`, `viewportHeight` e `overscan`, gerando espaçadores superior/inferior sem materializar 10 000 nós de uma vez.

---

## 4. Protocolo `Reconciler` → `RenderPatch` → `Renderer`

O `Reconciler` compara a `VirtualNode` tree anterior com a nova usando `KairoId` e `StableKey`:
- Emite apenas deltas (`CreateNode`, `RemoveNode`, `UpdateProps`, `UpdateStyle`, `UpdateBounds`, `MoveChild`, etc.) num lote ordenado.
- O `Renderer` alvo (`WebRenderer`, `AndroidRenderer` ou `FakeRenderer`) aplica o lote de `RenderPatch` no seu thread/engine nativo.
- Os eventos de entrada do utilizador fazem o caminho inverso: plataforma → `CommonEvents` → `KairoRuntime.dispatchEvent(...)` → método Java do controlador → novo ciclo reativo.
