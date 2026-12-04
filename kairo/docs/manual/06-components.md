# Capítulo 06 — Components

## O que é
Os **Componentes** (ou widgets) são os blocos visuais neutros do Kairo. Cada tag XML corresponde a um `ComponentDescriptor` registado no `ComponentRegistry` e mapeado para vistas nativas Android (`View` / `ViewGroup`) ou elementos DOM na Web.

## Porque existe
Um conjunto finito e rigoroso de componentes neutros garante que a mesma UI funciona exatamente igual em Android e na Web sem depender de classes de UI específicas de plataforma.

## Quando utilizar
Sempre que construir qualquer ecrã, formulário, lista ou barra de navegação.

## Como utilizar

Os componentes oficiais da v1 dividem-se em 6 grupos:

### 1. Estrutura & Contentores
- `Screen`: raiz de um ecrã completo (`id`, `target`, `initialRoute`). Aceita múltiplos filhos.
- `Fragment`: raiz de um ecrã modular carregado dentro de um `<Slot>` (`target`).
- `Slot`: área onde a navegação injeta fragmentos (`name`).
- `Column`: empilha filhos verticalmente (`gap`, `padding`, `align`, `wrap`).
- `Row`: alinha filhos horizontalmente (`gap`, `padding`, `align`, `wrap`).
- `Box`: contentor único ou empilhado simples com clique opcional (`onClick`, `padding`, `align`).
- `Stack`: sobrepõe filhos em camadas Z (ex: fundo + drawer + botão flutuante).
- `Scroll`: contentor rolável com **apenas 1 filho** (`axis="vertical"`, `showsIndicator`, `onScroll`).

### 2. Texto & Ações
- `Text`: texto simples ou multi-linha (`value`, `text`, conteúdo textual, `maxLines`, `selectable`, `heading`).
- `Button`: botão clicável (`text` ou conteúdo interno, `disabled`, `enabled`, `variant`, `onClick`, `onFocus`).

### 3. Input & Seleção
- `Input`: caixa de texto de linha única (`type="text|email|password|number"`, `value`, `hint`, `placeholder`, `maxLength`, `error`, `onInput`, `onChange`, `onSubmit`).
- `TextArea`: texto multi-linha (`rows`, `value`, `placeholder`, `maxLength`, `onInput`, `onChange`).
- `Checkbox`: caixa de seleção booleana (`checked`, `label`, `disabled`, `onChange`).
- `Switch`: interruptor booleano (`checked`, `label`, `disabled`, `onChange`).
- `Select`: seletor de opções (`options="A,B,C"` ou `valor:Etiqueta|...`, `value`, `placeholder`, `onChange`).

### 4. Superfície, Media & Feedback
- `Card`: cartão com elevação e borda (`elevation`, `padding`, `variant`, `onClick`).
- `Image`: imagem local (`src*`, `alt*`, `fit="contain|cover"`).
- `Divider`: linha separadora (`orientation`, `thickness`).
- `Progress`: barra de progresso (`value`, `max`, `indeterminate`).

### 5. Formulários & Listas
- `Form` e `FormField`: validação coordenada e proteção de campos sensíveis (`validateOn`, `name*`, `sensitive`).
- `List` e `Item`: lista virtualizada com janela visível (`items*`, `key`, `estimatedItemHeight`, `overscan`, `emptyMessage`).

### 6. Navegação Estrutural
- `Routes`, `Route`, `TopBar` (+ subtags), `NavBar`, `NavItem`, `Drawer` (+ subtags) e `FloatActionButton`.

### Atributos Universais
Todos os componentes aceitam: `id`, `class`, `style`, `key`, `slot`, `if`, `when`, `visible`, `enabled` e `accessibilityLabel`.

## Exemplos práticos
```xml
<Card class="info-card" elevation="2">
  <Row gap="12" align="center">
    <Image src="images/kairo_emblem.png" alt="Logo Kairo" fit="contain"/>
    <Column gap="4">
      <Text class="title" value="Projeto Kairo"/>
      <Progress value="0.75" max="1.0" indeterminate="false"/>
    </Column>
  </Row>
</Card>
```

## Erros comuns
- **Colocar dois filhos dentro de `<Scroll>`:** o componente `Scroll` tem política `ChildrenPolicy.SINGLE`. Envolva sempre os filhos numa única `<Column>`.
- **Colocar texto solto como filho de `<Row>` sem `<Text>`:** `Text` é obrigatório para renderizar strings visuais.

## Limitações conhecidas
- Na v1 não existem componentes `RichText` (HTML/Markdown embutido dentro de texto) nem `Dialog` modal nativo separado (use `<Stack>` com camada condicional `if="{dialogOpen}"`).
- `<Image>` aceita apenas caminhos locais servidos pelo `ResourceManager`.
