# ADR-004: Diff Incremental por `StableKey` e Janela Virtualizada em Listas

- **Estado:** Aceite
- **Contexto:** Reconstruir todos os nós de UI quando um único item muda ou ao percorrer listas com mais de 10 000 registos degrada o framerate tanto em Android como no browser e perde estado local de foco/input.
- **Decisão:** `<List>` exige `key` e funciona com `KairoListDiff` (operações `Insert`, `Remove`, `Update`, `Move` e deteção `DuplicateKeyError` via `StableKey`) em conjunto com `ListWindow` / `VirtualListWindow` (`estimatedItemHeight` + `overscan`).
- **Consequências:**
  - Positivo: Mutações em listas grandes produzem apenas os patches necessários e mantêm uso constante de nós montados na viewport.
  - Negativo: Exige chaves estáveis e únicas por item (duplicados são rejeitados explicitamente em vez de corromperem o estado silenciosamente).
