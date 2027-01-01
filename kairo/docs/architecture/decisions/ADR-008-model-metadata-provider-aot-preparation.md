# ADR-008: Abstração de Metadados de Modelo para Preparação AOT (`ModelMetadataProvider`)

- **Estado:** Aceite
- **Contexto:**
  O motor de reatividade e o `UIModelIntrospector` do Kairo utilizavam exclusivamente reflexão dinâmica (`getDeclaredFields`, `getDeclaredMethods`, `setAccessible`) e caches em memória para mapear propriedades `@UIState`, `@UIExpose` e ações associadas a ecrãs e view models. Embora altamente otimizado para a JVM e Android ART, este modelo representa uma barreira técnica para compilação estricta **AOT (Ahead-of-Time)** (como GraalVM Native Image restrito ou ambientes iOS/SubstrateVM onde a reflexão irrestrita é desaconselhada ou indisponível).
- **Decisão:**
  1. Introduzir a interface contratual `ModelMetadataProvider` no pacote `dev.kairo.runtime.introspection`.
  2. Adicionar o mecanismo de registo estático opcional `UIModelIntrospector.registerProvider(ModelMetadataProvider)` mantendo a estratégia base de reflexão por omissão (`ModelMetadataProvider.REFLECTION_FALLBACK`).
  3. Permitir que ferramentas de build (CLI ou geradores de código) ou runtimes direcionados a iOS/AOT forneçam metadados gerados em tempo de compilação sem alterar as assinaturas públicas consumidas pelo `KairoRuntime`.
- **Consequências:**
  - **Positivo:** Prepara o motor do Kairo para suporte nativo AOT (iOS e binários estáticos) sem perda de compatibilidade ou performance na JVM e Android.
  - **Positivo:** Código existente continua a funcionar exatamente igual sem qualquer intervenção do programador.
  - **Positivo:** Testado com sucesso através de suíte dedicada de testes unitários para verificação de interceptação de metadados.
