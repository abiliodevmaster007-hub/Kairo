# ADR-001: Núcleo 100% Neutro de Plataforma Validado por ArchUnit

- **Estado:** Aceite
- **Contexto:** Frameworks multiplataforma frequentemente deixam vazar tipos nativos (`android.content.Context`, `View`, `HTMLElement`) para camadas de estado, layout ou navegação, tornando impossível partilhar código ou correr testes rápidos na JVM.
- **Decisão:** Todo o núcleo do Kairo (`kairo-core`, `kairo-ir`, `kairo-xml`, `kairo-css-parser`, `kairo-style`, `kairo-state`, `kairo-layout`, `kairo-components-*`, `kairo-navigation`, `kairo-runtime`, `kairo-inspector`, `kairo-testkit`) é compilado em Java 17 puro sem qualquer importação de Android, JavaFX, Swing ou bibliotecas Web. Apenas `kairo-renderer-*` e `kairo-platform-*` interagem com APIs nativas através de `kairo-renderer-api`.
- **Consequências:**
  - Positivo: Testes de aceitação completos executam em milissegundos na JVM com `FakeRenderer`; adicionar novos alvos (Web, Desktop) não exige alterar o runtime.
  - Negativo: Exige contratos opacos (`RenderPatch`, `UiScheduler`, `ResourceManager.Loader`) e validação contínua com ArchUnit em `:tests:architecture-tests`.
