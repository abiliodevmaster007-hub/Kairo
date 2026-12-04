# Capítulo 08 — Layout System

## O que é
O motor de layout neutro do Kairo (`kairo-layout`) executa o cálculo determinístico de posições e tamanhos (`MeasurePass -> DistributePass -> OverflowPass`) em Java puro, antes de emitir qualquer `LayoutBounds` para Android ou Web.

## Porque existe
Se o posicionamento dependesse das regras específicas de CSS Grid/Flexbox do navegador ou do `ConstraintLayout` do Android, pequenas diferenças geométricas quebrariam a consistência visual. Com um motor único de 3 passagens, as dimensões são matematicamente idênticas nas duas plataformas.

## Quando utilizar
Sempre que posicionar contentores (`Column`, `Row`, `Box`, `Stack`, `Scroll`) e controlar dimensionamento responsivo com `fill`, `grow`, `wrap`, `gap` e `align`.

## Como utilizar

### Contentores principais
- **`Column`**: organiza filhos de cima para baixo (eixo principal = vertical).
- **`Row`**: organiza filhos da esquerda para a direita (eixo principal = horizontal).
- **`Stack`**: coloca todos os filhos sobrepostos no mesmo retângulo (ideal para *drawers*, *modals* e FABs).
- **`Box`**: caixa de alinhamento simples que suporta `onClick` e um ou mais filhos.
- **`Scroll`**: permite deslizar conteúdo maior que o ecrã (deve ter **um único filho**).

### Propriedades essenciais de dimensão e alinhamento
- `width: fill` / `height: fill`: expande o componente para ocupar o espaço disponível no contentor pai.
- `grow: 1`: dentro de `Row` ou `Column`, distribui o espaço livre restante proporcionalmente entre irmãos.
- `min-width`, `max-width`, `min-height`, `max-height`: limitam o crescimento ou encolhimento sem estourar limites.
- `gap`: espaçamento fixo entre irmãos consecutivos.
- `padding` e `margin`: espaçamento interno e externo estritamente aditivos (`top right bottom left` ou valor único).
- `align`: `start`, `center`, `end` ou `stretch`.
- `wrap`: quando ativado numa `Row` ou `Column`, quebra itens que excedam o eixo principal para a linha/coluna seguinte.

## Exemplos práticos

### Barra superior responsiva com título expansível
```xml
<Row class="topbar" gap="10" align="center">
  <Button id="menuBtn">☰</Button>
  <Column style="grow: 1; min-width: 0px;">
    <Text value="Painel Principal"/>
  </Column>
  <Button id="profileBtn">AD</Button>
</Row>
```
Repare em `min-width: 0px` combinado com `grow: 1`: permite que a coluna central encolha corretamente em ecrãs estreitos (como 360px no telemóvel) sem empurrar o botão da direita para fora do ecrã.

## Erros comuns
- **Usar `width: fill` num filho de `Row` com múltiplos irmãos sem `grow: 1`:** cada filho com `fill` competirá pela largura disponível; para divisão proporcional de colunas iguais, combine `width: fill; grow: 1;`.
- **Esquecer que `Scroll` precisa de altura definida (ou `height: fill` / `grow: 1`) no pai:** sem altura limitada, o `Scroll` cresce indefinidamente em vez de ativar deslocamento.

## Limitações conhecidas
- Não existe `display: grid` na v1. Grelhas regulares devem ser compostas combinando `Column` + `Row` ou `Row` com `wrap`.
- Para listas com centenas ou milhares de registos, nunca use `<Scroll><Column>...`; utilize `<List>` virtualizada (Capítulo 16).
