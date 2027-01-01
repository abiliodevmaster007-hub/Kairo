# Kairo Academic & Research Portal

Este portal reúne a literatura acadêmica, relatórios técnicos formais e especificações científicas que fundamentam a arquitetura, semântica operacional e garantias teóricas do framework **Kairo**.

---

## 📚 Publicações & Documentos Científicos

1. **[White Paper & Relatório Técnico](./WHITE_PAPER.md)**  
   *Kairo: A Memory-Bounded, Platform-Neutral Declarative UI Framework with Zero-Reflection Reactive Reification and Deterministic Offline-First Streaming*  
   Artigo completo em formato de conferência internacional (ACM / IEEE SE) documentando a motivação, arquitetura de núcleo neutro, modelo reativo livre de *glitches*, algoritmo reconciliador $O(N)$, provas de complexidade e avaliação empírica de desempenho.

2. **[Especificação Formal & Semântica Operacional](./FORMAL_SPECIFICATION.md)**  
   Definição matemática estrita da Árvore de Representação Intermediária (IR AST $\mathcal{T}$), autômato de estados de ciclo de vida $(\mathcal{S}, \to)$, sistema de tipos de propriedades, resolução de cascata de tokens e prova formal do limite de memória $\mathcal{O}(K)$ em listas virtualizadas.

3. **[Currículo Universitário & Guia Pedagógico (Kairo Academy)](../../academy/ACADEMIC_SYLLABUS.md)**  
   Plano de curso universitário semestral de 15 semanas (*CS 482/682: Modern Declarative Multi-Platform Systems Engineering*), com carga horária, créditos ECTS, laboratórios práticos semanais, critérios de avaliação segundo a Taxonomia de Bloom e projeto integrador.

---

## 🔬 Pilares Científicos e Contribuições do Kairo

O Kairo resolve problemas abertos em engenharia de software multiplataforma corporativa:

```
                  ┌────────────────────────────────────────┐
                  │          Kairo Declarative Core         │
                  │   (Pure Java 17, Zero Native Imports)   │
                  └───────────────────┬────────────────────┘
                                      │
            ┌─────────────────────────┼─────────────────────────┐
            ▼                         ▼                         ▼
   ┌──────────────────┐      ┌──────────────────┐      ┌──────────────────┐
   │ Reactive DAG &   │      │ O(N) Reconciler  │      │ Bounded Virtual  │
   │ Glitch-Free State│      │ & RenderPatch v1 │      │ List Recycler    │
   └────────┬─────────┘      └────────┬─────────┘      └────────┬─────────┘
            │                         │                         │
            └─────────────────────────┼─────────────────────────┘
                                      ▼
                  ┌────────────────────────────────────────┐
                  │       Platform Renders & Adapters      │
                  ├───────────────────┬────────────────────┤
                  │ Android (Canvas/  │ Web (RFC-6455 WS/  │
                  │ Views/SDF Native) │ DOM/DevTools)      │
                  └───────────────────┴────────────────────┘
```

1. **Neutralidade Estrita com Verificação por ArchUnit:**  
   Isolamento estrito onde o núcleo do framework e o código da aplicação compartilham 100% de neutralidade, sem runtime bridges pesados (JNI/C++ restrito ao adaptador de hardware; DOM/Web restrito ao servidor de patching).
2. **Reatividade Reificada em Grafo Acíclico Dirigido (DAG):**  
   Garantia matemática de avaliação livre de inconsistências temporárias (*glitches*) com transações atômicas `State.transaction(...)` e subscrições finas sem reflexão em runtime.
3. **Reconciliação e Patching Incremental em Tempo Linear:**  
   Algoritmo de diffing estrutural em $O(N)$ nós com reconciliação de identidade estável (`StableKey`) que emite lotes vetorizados de `RenderPatch` v1.
4. **Listas Virtualizadas com Limite Superior Estrito de Alocação $\mathcal{O}(K)$:**  
   Provisão dinâmica de janelas de visualização onde o número de nós renderizados depende estritamente do viewport e do *overscan*, mantendo alocação de memória quase nula durante *scroll* de $10^5$ elementos.
5. **Resiliência Offline com Fila Transacional At-Least-Once:**  
   Fila com *write-ahead log* idempotente, coalescência de mutações e re-sincronização transparente com *exponential backoff*.

---

## 📖 Como Citar o Kairo (BibTeX)

Se utilizares o framework Kairo em trabalhos acadêmicos, teses de graduação/mestrado ou publicações científicas, utiliza a seguinte citação formal:

```bibtex
@article{kairo_declarative_ui_2026,
  author    = {Kairo Engineering Team and Contributors},
  title     = {Kairo: A Memory-Bounded, Platform-Neutral Declarative UI Framework with Zero-Reflection Reactive Reification and Deterministic Offline-First Streaming},
  journal   = {Technical Report / White Paper Series on Software Engineering Systems},
  year      = {2026},
  volume    = {1},
  number    = {1},
  pages     = {1--32},
  publisher = {Kairo Open Source Project},
  url       = {https://github.com/kairo-ui/kairo/tree/main/docs/academic}
}
```
