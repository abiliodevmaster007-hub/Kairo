# ADR-006: Isolamento de Scheduler e Configurações por Instância com `KairoRuntimeEnvironment`

- **Estado:** Aceite
- **Contexto:**
  Originalmente, as configurações de UI thread (`UiScheduler`), política de concorrência (`ConcurrencyPolicy`) e tratamento de erros reativos (`ReactiveErrorHandler`) eram armazenadas em campos estáticos globais em `ReactiveRuntimeConfig` e `KairoSchedulers`.
  Em processos multi-tenant (por exemplo, um servidor Web hospedando múltiplas sessões com runtimes independentes, aplicações desktop multi-janela ou suítes de testes concurrentes em JUnit), a configuração global provocava interferência cruzada (*cross-talk*), onde a alteração do scheduler num runtime sobrescrevia o comportamento de todos os outros.
- **Decisão:**
  1. Introduzir o contrato `KairoRuntimeEnvironment` encapsulando `UiScheduler`, `ConcurrencyPolicy`, `ReactiveErrorHandler` e `Clock`.
  2. Associar cada instância de `KairoRuntime` ao seu próprio `KairoRuntimeEnvironment` (injetado via construtor ou assumindo o ambiente padrão).
  3. Durante as operações críticas do runtime (`mount`, `recompute`, `dispatchEvent`, `batch`), envolver a execução através de `ReactiveRuntimeConfig.withEnvironment(this.environment, ...)`, utilizando escopo thread-local (*ambient environment*).
  4. Preservar 100% de compatibilidade retroativa na API pública da v1 (`ReactiveRuntimeConfig.setUiScheduler(...)`, `State.of(...)`, `ObservableList.of(...)` e `FutureState.Schedulers.ui()`).
- **Consequências:**
  - **Positivo:** Permite a coexistência segura de múltiplos runtimes isolados no mesmo processo JVM com schedulers distintos; prepara a infraestrutura para compilação AOT e execução em ambientes multi-janela e multi-sessão.
  - **Positivo:** Código existente da v1 continua a funcionar sem qualquer alteração sintática ou quebra de contratos.
  - **Neutro:** Métodos reativos consultam o ambiente ativo através de verificação leve em ThreadLocal com fallback para a referência atómica global.
