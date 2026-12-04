# Capítulo 23 — Architecture

## O que é
Uma visão prática, orientada ao programador de aplicações, do pipeline completo que transforma XML + `.kcss` + Java numa interface nativa rápida e determinística.

## Porque existe
Entender o fluxo em 6 fases ajuda a diagnosticar rapidamente porque é que um estilo não aplicou, porque um componente mudou de tamanho ou como os patches incrementais minimizam trabalho na UI thread.

## Quando utilizar
Quando quiser compreender o ciclo completo de um frame no Kairo sem precisar de ler o código-fonte do motor.

## Como utilizar (O pipeline em 6 passos)

1. **Parsing & IR (`kairo-xml` + `kairo-ir`)**:  
   XML é validado contra XXE, compilado para AST/NodeIR com localizações exatas de ficheiro/linha e expressões `{...}` pré-validadas.
2. **Introspecção & Bindings (`UIModelIntrospector`)**:  
   Associa atributos e eventos do `NodeIR` a `@UIState`, `State<T>`, getters e métodos Java de forma segura.
3. **Resolução de Estilos (`kairo-style` + `kairo-css-parser`)**:  
   Aplica tokens de tema, cascata `.kcss`, especificidade exata `(ID, Classes+States, Types)`, herança tipográfica e guarda o *style trace*.
4. **Layout Neutro (`kairo-layout`)**:  
   Calcula `MeasurePass`, `DistributePass` e `OverflowPass`, gerando `LayoutBounds` absolutos/relativos independentes da plataforma.
5. **Reconciliação (`Reconciler`)**:  
   Compara árvore anterior vs nova em complexidade `O(1)` por `StableKey`/`logicalId`, gerando apenas o conjunto mínimo de `RenderPatch` (`CreateNode`, `UpdateProp`, `UpdateStyle`, `UpdateBounds`, `MoveChild`, `RemoveNode`).
6. **Aplicação Nativa (`Renderer`)**:  
   Envia o lote de patches para `AndroidRenderer` (Views/Canvas + C++17 NDK) ou `WebRenderer` (WebSocket -> DOM).

## Exemplos práticos
Por causa desta arquitetura em pipeline, os módulos de negócio (`kairo-runtime`, `kairo-state`, `kairo-layout`) nunca importam `android.*` nem bibliotecas web — uma regra verificada automaticamente em cada build pelos testes de arquitetura (**ArchUnit**).

## Erros comuns
- **Tentar manipular diretamente a View Android ou o DOM HTML fora de um adaptador de renderer:** rompe o sincronismo entre `currentTree()` e o renderer nativo (detetado por `runtime.verifyRendererConsistency()`).

## Limitações conhecidas
- Cada instância de `KairoRuntime` deve receber as suas atualizações na thread de UI configurada (ou via `UiScheduler` / `State.transaction`).
