# `kairo-layout` — Arquitetura do Módulo

- **Responsabilidade:** Motor de cálculo geométrico neutro (`LayoutEngine`, `LayoutMetrics`, `LayoutBounds`, `LayoutConstraints`), suportando fluxos verticais, horizontais, sobreposição (`Stack`/`Box`), `padding`, `gap`, alinhamento, fast-path para folhas com dimensões fixas/percentuais determinísticas, cache incremental LRU de medição de folhas (`leafCacheHits()`/`invalidateLeafCache()`) e telemetria das sub-fases (`measure`, `distribute`, `overflow` e `leafMeasure`).
- **Dependências:** `kairo-core`, `kairo-style`.
- **Fronteira:** Núcleo neutro; não depende de `MeasureSpec` do Android nem do motor de layout do browser.
