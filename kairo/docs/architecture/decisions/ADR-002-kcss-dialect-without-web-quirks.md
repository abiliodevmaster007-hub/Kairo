# ADR-002: Dialeto KCSS Estrito Sem Quirks do DOM Web

- **Estado:** Aceite
- **Contexto:** Permitir CSS Web arbitrário (`float`, `position: fixed`, `z-index`, `display: grid`, `calc()`, `@media`, `@keyframes`, combinadores `>`, `+`, `~`, `*`, `!important`) quebraria a paridade entre Android nativo e Web ou obrigaria a embutir um motor de browser completo dentro de aplicações Android.
- **Decisão:** O `kairo-css-parser` e o `kairo-style` implementam um subconjunto determinístico (**KCSS**) com blocos `Theme { ... }`, `token(...)`, cores `#RRGGBB` / `#AARRGGBB`, pseudo-estados `VisualState` e rejeição explícita em tempo de parse de propriedades e seletores exclusivos de browser.
- **Consequências:**
  - Positivo: O mesmo ficheiro `.css` produz aparência previsível em Android e Web; erros de propriedades não portáveis falham cedo com diagnóstico claro.
  - Negativo: Autores habituados a CSS Web avançado precisam de usar componentes de layout Kairo (`Row`, `Column`, `Stack`) em vez de `grid` ou `position: fixed`.
