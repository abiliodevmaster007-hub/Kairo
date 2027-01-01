# ADR-007: Propriedade Explícita em `CapabilityRegistry` e Política de Confiança de Extensões

- **Estado:** Aceite
- **Contexto:**
  Originalmente, o `CapabilityRegistry` era uma tabela global compartilhada sem rastreamento de propriedade por origem. Qualquer extensão através de `ScopedKairoContext.capabilities()` recebia uma referência direta ao registro raiz, permitindo potencialmente a revogação indevida de capacidades essenciais de plataforma (e.g. `android.clipboard` ou aceleradores gráficos nativos) ou de outras extensões. Adicionalmente, não existia distinção formal entre isolamento de ClassLoader e sandbox de permissões.
- **Decisão:**
  1. Estruturar o `CapabilityRegistry` com três origens explícitas (`Origin.PLATFORM`, `Origin.CORE`, `Origin.EXTENSION`) e anotação obrigatória de proprietário (`ownerId`).
  2. Implementar `CapabilityRegistry.scoped(extensionId)`, garantindo que extensões só possam registrar capacidades com origem `EXTENSION` e só possam remover capacidades que lhes pertençam. Qualquer tentativa de revogar ou sobrescrever capacidades de plataforma ou de terceiros é bloqueada com `SecurityException` ou `IllegalStateException`.
  3. Adicionar garantia de limpeza determinística via `unregisterAllByOwner(extensionId)` durante o ciclo de descarga (`cleanupAll()`) ou recarregamento (*hot reload*) de extensões.
  4. Introduzir o contrato de segurança `ExtensionPermission` (`COMPONENTS`, `SERVICES`, `INTEGRATIONS`, `CAPABILITIES`, `RENDERER_DELEGATES`, `ALL`) e a política `ExtensionTrustPolicy` no módulo neutro `kairo-api`, permitindo que o `ExtensionManager` valide permissões antes de autorizar registros no runtime.
- **Consequências:**
  - **Positivo:** Protege o núcleo do Kairo e os adaptadores de plataforma contra efeitos colaterais de extensões maliciosas ou defeituosas;
  - **Positivo:** Preserva 100% de compatibilidade retroativa com código existente através de registros padrão no escopo `CORE` e política de confiança permissiva por omissão;
  - **Positivo:** Estabelece a infraestrutura necessária para suportar futuras sandboxes AOT no iOS e ambientes corporativos restritos.
