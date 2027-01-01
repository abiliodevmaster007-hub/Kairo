# Visão Geral da Arquitetura & Guia de Contribuição

## 1. Organização do Código-Fonte

O repositório Kairo é composto por módulos Gradle estritamente estratificados:

| Camada | Módulos | Responsabilidade |
|---|---|---|
| **Fundações & Contratos** | `kairo-annotations`, `kairo-core`, `kairo-ir`, `kairo-renderer-api` | Tipos base (`Diagnostic`, `StableKey`, `KairoId`), IR e contratos opacos de rendering |
| **Parsing & Estilo** | `kairo-xml`, `kairo-css-parser`, `kairo-style`, `kairo-layout` | Parsers XML/KCSS, cascata de temas/tokens e motor de layout neutro |
| **Estado, Eventos & Lifecycle** | `kairo-state`, `kairo-events`, `kairo-lifecycle`, `kairo-async` | Reatividade sem *glitches*, eventos tipados, escopos descartáveis e fila offline |
| **Catálogo de Componentes** | `kairo-components-api`, `basic`, `input`, `form`, `list`, `navigation` | Descritores, validadores semânticos, expanders e dif de listas |
| **Orquestração & Serviços** | `kairo-navigation`, `kairo-resources`, `kairo-runtime` | Router, i18n/recursos locais, introspeção, reconciler e runtime |
| **Implementações de Plataforma** | `kairo-renderer-android`, `kairo-platform-android`, `kairo-renderer-web`, `kairo-platform-web`, `kairo-renderer-windows`, `kairo-platform-windows` | Únicas camadas que conhecem SDK Android/JNI, HTTP/WebSocket/DOM ou Win32 GDI/DirectX |
| **Qualidade & Tooling** | `kairo-inspector`, `kairo-testkit`, `tools/kairo-cli` | Snapshot DevTools, `FakeRenderer` e CLI multiplataforma |

---

## 2. Regra Invariante de Fronteira (ArchUnit)

Nenhum módulo neutro pode importar `android.*`, `androidx.*`, `javafx.*`, `javax.swing.*`, `org.jetbrains.skija.*`, `org.lwjgl.*` ou `org.reflections.*`.

A suíte `:tests:architecture-tests` verifica essa invariante automaticamente. Se adicionares um novo módulo neutro, regista-o também nessa verificação.

---

## 3. Como Adicionar um Novo Widget Oficial

1. **Definir o contrato (`kairo-components-*`):**
   - Regista um `ComponentDescriptor` no `ComponentRegistry` indicando `SemanticRole`, `LayoutAxisHint`, `ChildrenPolicy` (`NONE`, `SINGLE`, `MULTIPLE`, `TEMPLATE`), props, defaults e eventos suportados.
   - Se for um componente composto expansível (como `TopBar` ou `NavBar`), usa `registry.registerCustom(descriptor, expander)`.
2. **Suporte de Layout (se necessário em `kairo-layout`):**
   - Garante que o nó é medido e posicionado corretamente pelo `LayoutEngine`.
3. **Implementação nos Renderers:**
   - **Web (`kairo-renderer-web`)**: Mapeia a tag e propriedades no renderizador Web.
   - **Android (`kairo-renderer-android`)**: Mapeia para View/Canvas Android no adaptador correspondente.
   - **`FakeRenderer` (`kairo-testkit`)**: Garante que nós do novo tipo podem ser inspecionados nos testes.
4. **Documentação & Testes:**
   - Adiciona testes unitários + caso no `examples/gallery`.
   - Atualiza [API Reference de Widgets](../api/widgets/widgets.md) e o capítulo correspondente do Manual.

---

## 4. Como Adicionar uma Nova Plataforma Alvo (ex.: Desktop)

1. Cria `kairo-renderer-<plataforma>` dependendo apenas de `kairo-renderer-api`, `kairo-core`, `kairo-layout`, `kairo-style`, `kairo-events`.
2. Implementa `Renderer` para aplicar `RenderPatch` incrementalmente (`CreateNode`, `UpdateProps`, `UpdateStyle`, `UpdateBounds`, `RemoveNode`, `ReorderChildren`).
3. Cria `kairo-platform-<plataforma>` ligando o `UiScheduler` nativo (através de `KairoRuntimeEnvironment` na instância do runtime ou via `ReactiveRuntimeConfig.setUiScheduler(...)`), o carregador de recursos (`ResourceManager.Loader`) e o loop de eventos para `runtime.dispatchEvent(...)`.
4. Nunca exponhas tipos da nova plataforma nos módulos neutros.

---

## 5. Como Executar Testes e Evitar Regressões

- **Testes de fronteira:** `./gradlew :tests:architecture-tests:test`
- **Testes de regressão completa:** `./gradlew test` (inclui `GalleryAcceptanceTest`, `TreeInspectorTest`, `KairoWebIntegrationTest`, `ReactiveStateTest`, etc.)
- **Regra de ouro contra regressões:** Qualquer correção de bug no `KairoRuntime`, `Reconciler`, `Router` ou `KairoCssParser` deve incluir um teste reproduzível em JUnit usando `FakeRenderer` / `KairoTestHarness`.
