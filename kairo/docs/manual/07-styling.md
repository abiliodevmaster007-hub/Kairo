# Capítulo 07 — Styling (KCSS)

## O que é
O **Kairo CSS (`.kcss` / `.css`)** é o dialeto de estilos do framework. Usa uma sintaxe familiar ao CSS para definir cores, tipografia, bordas, espaçamentos, tokens de tema e estados visuais, compilado para estilos nativos pelo `KairoCssParser` e `StyleEngine`.

## Porque existe
O CSS completo dos navegadores traz complexidades incompatíveis com renderização nativa determinística (como *float*, *margin collapsing*, *position: fixed*, `calc()` dinâmico e seletores complexos). O dialeto KCSS mantém a expressividade visual sem sacrificar desempenho ou previsibilidade entre Android e Web.

## Quando utilizar
Para definir temas (`Theme` base e variações como `Theme light`), reutilizar classes de design e estilizar estados de interação (`:pressed`, `:focused`, `:selected`, `:disabled`).

## Como utilizar

### Seletores suportados
- **Por tipo:** `Button`, `Text`, `Card`
- **Por classe:** `.primary-btn`, `.field`
- **Por ID:** `#submit`
- **Descendente simples:** `Card Text`, `Screen.login-page Column.screen`
- **Listas separadas por vírgula:** `Input, TextArea, Select`
- **Pseudo-estados:** `:pressed`, `:focused`, `:disabled`, `:selected`, `:checked`, `:error` (e `:hover` apenas quando suportado pela plataforma)

### Tokens e Temas
Defina variáveis globais em `Theme { ... }` e use-as com `token(nome.do.token)`:

```css
Theme {
  color.primary: #4F46E5;
  color.surface: #09090B;
  color.text: #F4F4F5;
  spacing.md: 14px;
  radius.sm: 10px;
}

Theme light {
  color.surface: #FAFAFA;
  color.text: #18181B;
}

Screen {
  background: token(color.surface);
  color: token(color.text);
}

Button.primary-btn {
  background: token(color.primary);
  color: #FFFFFF;
  border-radius: token(radius.sm);
  padding: 10px token(spacing.md);
}

Button.primary-btn:pressed {
  background: #4338CA;
}

Button:disabled {
  opacity: 0.45;
}
```

### Ordem de especificidade
A especificidade é exata por tuplo `(IDs, Classes+Estados, Tipos)`:
`#submit` vence `.primary-btn`, que vence `Button`. Em empate, vence a última regra declarada; atributos inline `style="..."` têm prioridade sobre regras de folha de estilo.

## Exemplos práticos
Pode alterar o tema em tempo de execução no Java:
```java
runtime.setTheme("light");
// ou atualizar um token dinamicamente:
runtime.updateTheme(Map.of("color.primary", "#10B981"));
```

## Erros comuns
- **Usar propriedades web não suportadas:** `display: grid`, `position: fixed`, `float`, `z-index`, `!important`, `calc(...)`, `@media`, `@keyframes`, ou seletores `>`, `+`, `~`, `*` são **rejeitados explicitamente em tempo de parse**.
- **Esperar que `margin` colapse entre irmãos:** no Kairo, `margin` e `padding` são estritamente aditivos.
- **Esperar que `background` seja herdado pelos filhos:** apenas propriedades tipográficas (`color`, `font-size`, `font-weight`, `font-family`, `text-align`, `line-height`) são herdadas.

## Limitações conhecidas
- Cores em formato `#RRGGBB` ou `#AARRGGBB` (o canal alfa vem primeiro no formato 8 dígitos, ex: `#99000000`).
- Sem animações `@keyframes` na v1.
