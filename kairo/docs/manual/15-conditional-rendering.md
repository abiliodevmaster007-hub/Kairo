# Capítulo 15 — Conditional Rendering

## O que é
A renderização condicional (`if="{cond}"` ou `when="{cond}"`) permite incluir ou remover dinamicamente qualquer componente ou subárvore inteira da interface com base no estado atual.

## Porque existe
Esconder apenas visualmente (`opacity: 0`) mantém componentes pesados montados na memória, com listeners ativos e espaço reservado no layout. Com `if="{...}"`, nós falsos não são montados — não ocupam espaço e têm os seus *scopes* e eventos libertados imediatamente.

## Quando utilizar
Para mensagens de erro/sucesso, estados de carregamento (*loading*), gavetas laterais (`Drawer`), modais em `Stack`, banners e secções dependentes de permissões.

## Como utilizar

Adicione o atributo `if` (ou `when`) a qualquer tag XML:
```xml
<Text id="errBanner" class="error-text" if="{errorMessage != ''}">{errorMessage}</Text>
```

Ou combine vários estados mutualmente exclusivos:
```xml
<Column gap="8">
  <Progress if="{loading}" indeterminate="true"/>
  <Text if="{!loading &amp;&amp; itemsEmpty}" value="Nenhum resultado encontrado."/>
  <List if="{!loading &amp;&amp; !itemsEmpty}" items="{items}" key="id">...</List>
</Column>
```

### Diferença entre `if` e `visible`
- **`if="{cond}"` / `when="{cond}"`**: monta e desmonta a subárvore do renderer (remove listeners, liberta layout).
- **`visible="{cond}"`**: controla a visibilidade mantendo o nó configurado conforme suporte do renderer. Prefira `if` para alertas, drawers e grandes blocos condicionais.

## Exemplos práticos
No `main.xml` do exemplo `login-slice`, o menu lateral (`Drawer`) e o fundo escuro só existem na árvore enquanto `drawerOpen` for `true`:
```xml
<Box id="drawerBackdrop" class="drawer-backdrop" if="{drawerOpen}" onClick="closeDrawer"/>
<Drawer id="appDrawer" class="drawer" if="{drawerOpen}" open="{drawerOpen}">
  ...
</Drawer>
```

## Erros comuns
- **Esquecer que `id="meuNo"` dentro de um bloco `if` desaparece quando a condição é falsa:** se tentar ler ou interagir com esse nó no `TreeInspector` ou em testes enquanto a condição for falsa, ele não estará na `currentTree()`.
- **Usar `&&` literal em atributos XML:** escreva sempre `&amp;&amp;` ou mova a condição para um método Java (`public boolean showBanner()`).

## Limitações conhecidas
- Na v1 não existe diretiva `<else>` separada no XML; utilize duas condições complementares ou um método/ternário Java.
