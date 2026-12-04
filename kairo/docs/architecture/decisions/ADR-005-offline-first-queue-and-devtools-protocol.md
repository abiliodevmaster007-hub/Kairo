# ADR-005: Fila Offline-First Durável e Protocolo Isolado `/devtools`

- **Estado:** Aceite
- **Contexto:** Aplicações móveis e web precisam continuar operacionais sem rede e, ao mesmo tempo, desenvolvedores precisam de inspecionar árvore e estado ao vivo sem poluir a interface da aplicação final com painéis de debug.
- **Decisão:**
  1. `OfflineSyncQueue` oferece fila durável (`OfflineActionStore` / `FileOfflineActionStore`), políticas explícitas (`RetryPolicy`, `DuplicatePolicy`) e fila *dead-letter*.
  2. `TreeInspector` e `KairoWebServer` expõem telemetria de runtime estritamente em `/devtools` (HTTP + WebSocket) e `/devtools/snapshot.json` com redação obrigatória de campos sensíveis (`"••••••"`), deixando `/` 100% limpo.
- **Consequências:**
  - Positivo: Experiência do utilizador final livre de banners de diagnóstico; inspeção ao vivo rica para o programador sem vazar segredos.
  - Negativo: Exige que novos controladores marquem campos secretos com `sensitive="true"` / `sensitive(true)` para preservar a proteção de redação.
