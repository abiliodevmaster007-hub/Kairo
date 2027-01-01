# ADR-009: API Tipada de Renderização e Contrato de Backend Gráfico para a v2 (`TypedValue`, `TypedRenderPatch`, `RenderBackend`)

- **Estado:** Aceite
- **Contexto:**
  Na v1, as propriedades e mutações despachadas pelo reconciliador para os adaptadores de plataforma (`RenderPatch`) eram transportadas principalmente como mapas baseados em strings (`Map<String, String>`). Embora perfeitamente adequado para Android Views e DOM Web, este modelo introduz sobrecarga de parsing de tipos em motores gráficos acelerados por hardware (Skia / Metal / Vulkan / Direct3D) e limita a representação de recursos binários, texturas e cores formatadas.
- **Decisão:**
  1. Introduzir o contrato selado `TypedValue` na camada `kairo-renderer-api` suportando os tipos `STRING`, `INT`, `LONG`, `DOUBLE`, `BOOLEAN`, `COLOR`, `RESOURCE`, `BYTES` e `OBJECT`.
  2. Adicionar a interface selada `TypedRenderPatch` estendendo `RenderPatch`, introduzindo operações eficientes (`CreateTypedNode`, `UpdateTypedProp`) com valores fortemente tipados.
  3. Definir o contrato abstrato `RenderBackend` para gerir superfícies de desenho aceleradas, ciclo de vida de frames, sincronização de patches e acessibilidade nativa independentemente do ecossistema de Views/DOM.
- **Consequências:**
  - **Positivo:** Elimina conversões repetitivas de strings em renderizadores de alta performance;
  - **Positivo:** Prepara o framework Kairo para a arquitetura de renderização própria da v2 sem quebrar a interoperabilidade com os renderers existentes da v1;
  - **Positivo:** Validado com testes unitários na API de rendering.
