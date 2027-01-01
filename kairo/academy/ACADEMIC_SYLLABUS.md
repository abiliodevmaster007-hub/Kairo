# Plano Curricular Acadêmico Universitário (Syllabus)

**Código da Disciplina:** CS 482 (Graduação Avançada) / CS 682 (Mestrado em Engenharia Informática)  
**Denominação:** Engenharia de Sistemas Multiplataforma Declarativos & Reativos (*Modern Declarative Multi-Platform Systems Engineering*)  
**Carga Horária:** 60 horas letivas (30h teóricas + 30h laboratoriais) + 90 horas de trabalho autônomo  
**Créditos:** 6.0 ECTS / 4.0 US Semester Credits  
**Pré-requisitos:** Programação Orientada a Objetos Avançada (Java), Estruturas de Dados e Algoritmos, Redes de Computadores  

---

## 1. Ementa do Curso

Estudo rigoroso dos princípios arquiteturais, semântica operacional e engenharia de software subjacentes aos frameworks modernos de interface gráfica declarativa e reativa. Análise da transição histórica entre grafos imperativos de widgets (`findViewById`, manipulação direta de DOM) e reconciliação determinística de representações intermediárias imutáveis ($\text{UI} = f(\text{State})$).

O curso utiliza o framework **Kairo** como base pedagógica e experimental, permitindo aos estudantes analisar em profundidade o código-fonte de um compilador declarativo, um motor reativo livre de *glitches*, um reconciliador linear $\mathcal{O}(N)$, um sistema de estilização por tokens e adaptadores nativos para Android e Web.

---

## 2. Objetivos de Aprendizagem (Taxonomia de Bloom)

Ao concluir a disciplina com aproveitamento, o estudante será capaz de:

| Nível Cognitivo | Objetivo de Aprendizagem Específico |
|---|---|
| **Lembrar & Compreender** | Explicar a diferença conceitual e computacional entre manipulação imperativa de árvores de UI e reconciliação declarativa; justificar a necessidade de neutralidade de plataforma estrita via ArchUnit. |
| **Aplicar** | Desenvolver aplicações cliente multiplataforma completas utilizando XML para estrutura, KCSS para estilo tipado e controladores Java para comportamento reativo. |
| **Analisar** | Inspecionar grafos de dependência reativos com `State<T>` e `Derived<T>`, diagnosticando e eliminando ciclos ou inconsistências temporárias (*glitches*); analisar o consumo de memória de listas virtualizadas. |
| **Avaliar** | Comparar criticamente métricas de desempenho (p95 latency, alocação por frame, pegada de memória) entre Kairo, React Native, Flutter e Jetpack Compose. |
| **Criar / Sintetizar** | Projetar novos componentes declarativos compostos, implementar adaptadores de plataforma para novos destinos (Desktop / Web) e construir aplicações resilientes offline-first com filas transacionais. |

---

## 3. Estrutura Semana a Semana (15 Semanas)

### Módulo I: Fundamentos & Arquitetura de Núcleo Neutro

#### Semana 1: A Crise do Desenvolvimento Multiplataforma & O Paradigma Declarativo
* **Teórica:** A evolução das UIs: de Smalltalk MVC a grafos declarativos; as limitações dos WebViews e o custo das pontes assíncronas (JS bridges).
* **Laboratório 1:** Configuração do ambiente Kairo CLI, validação de toolchain com `kairo doctor`, compilação e teste do starter `basic`.
* **Leitura Obrigatória:** White Paper Kairo, Seções 1 e 2; Cardelli & Wegner (1985).

#### Semana 2: Fronteiras de Módulos & Invariante de Isolamento com ArchUnit
* **Teórica:** Modularidade estrita; o conceito de "Núcleo Neutro"; como impedir o vazamento de dependências de plataforma usando análise estática de bytecode.
* **Laboratório 2:** Execução e extensão da suíte `:tests:architecture-tests`; identificação e refatoração de violações de import de plataforma.
* **Leitura Obrigatória:** ADR-001 (Neutral Core Architecture); Overview da Arquitetura Kairo.

#### Semana 3: Gramática Declarativa, Parser XML & Representação Intermediária (IR)
* **Teórica:** Compiladores de UI: lexing, parsing e construção da AST; o modelo `NodeIR`; verificação semântica de políticas de filhos (`NONE`, `SINGLE`, `MULTIPLE`, `TEMPLATE`).
* **Laboratório 3:** Inspeção do parser `KairoXmlParser` e validação semântica de layouts inválidos via diagnósticos de linha/coluna.
* **Trabalho Prático:** Início do Mini-Projeto 1 (Cartão de Visita Interativo).

---

### Módulo II: Estilos, Layout & Reatividade Teórica

#### Semana 4: O Dialeto KCSS & A Cascata de Tokens Multicamadas
* **Teórica:** Por que evitar CSS Web completo em UI nativa; resolução de tokens em 3 níveis (Base $\to$ Active Theme $\to$ Overrides); cache LRU de estilos computados.
* **Laboratório 4:** Criação de temas claro e escuro intercambiáveis via `Theme light` e `Theme dark`; parametrização com `token(...)`.
* **Leitura Obrigatória:** ADR-002 (KCSS Dialect Without Web Quirks).

#### Semana 5: Grafos de Dependência Reativa (DAG) & Prova de Glitch-Freedom
* **Teórica:** Semântica operacional de `State<T>`, `Derived<T>` e `ObservableList<T>`; ordenação topológica de avaliações; transações atômicas `State.transaction(...)`.
* **Laboratório 5:** Implementação de grafo reativo para um carrinho de compras; verificação em JUnit de que transações disparam apenas 1 evento de renderização.
* **Leitura Obrigatória:** White Paper Kairo, Seção 4; Cooper & Krishnamurthi (2006).

#### Semana 6: O Motor de Layout Neutro & Distribuição Flexível
* **Teórica:** Algoritmos de caixa e resolução de restrições (`LayoutConstraints`: min/max width/height); alinhamento em eixos `Row` e `Column` com gaps.
* **Laboratório 6:** Criação de um dashboard responsivo adaptável a resoluções de desktop (1280x800) e mobile (390x844).

---

### Módulo III: Reconciliação, Desempenho & Virtualização

#### Semana 7: Reconciliação Linear $\mathcal{O}(N)$ & Emissão de `RenderPatch`
* **Teórica:** Algoritmos de árvore: Zhang-Shasha versus heurísticas lineares com chaves de identidade estável (`StableKey`); vetorização de instruções `RenderPatch`.
* **Laboratório 7:** Instrumentação do `Reconciler`; medição do número de patches emitidos durante mutações pontuais em formulários.
* **Leitura Obrigatória:** White Paper Kairo, Seção 5; Myers (1986).

#### Semana 8: Listas Virtualizadas & Prova do Limite de Memória $\mathcal{O}(K)$
* **Teórica:** Problema da explosão de heap em listas longas; computação de janela de visualização em $\mathcal{O}(1)$; reciclagem de nós sem desalocação de memória.
* **Laboratório 8:** Teste de estresse com `<List>` virtualizada contendo $10.000$ itens; validação de que os nós montados permanecem estritamente abaixo de $35$.
* **Avaliação Intermédia:** Entrega e Defesa do Projeto Parcial (Arquitetura e Reatividade).

---

### Módulo IV: Plataformas, Resiliência & Tooling

#### Semana 9: Adaptador Android & Renderização por Hardware (Canvas / SDF Native)
* **Teórica:** Arquitetura do Android View System; integração de SurfaceView com C++17 assinado por campos de distância (SDF); o ciclo de vida de Activities.
* **Laboratório 9:** Execução da app de teste no emulador Android com debug bridge ativo sobre `adb reverse` e live hot reload de XML.

#### Semana 10: Adaptador Web & Protocolo de Streaming WebSocket RFC-6455
* **Teórica:** Arquitetura de servidores HTTP/1.1 puros sem dependências de frameworks pesados; upgrade para WebSocket; streaming de `patchBatch` e despacho de `UIEvent`.
* **Laboratório 10:** Análise de tráfego de rede no browser; validação de que a latência de round-trip de eventos permanece abaixo de $8\text{ ms}$.

#### Semana 11: Tooling de Inspeção & O Protocolo DevTools Kairo
* **Teórica:** Engenharia de ferramentas para desenvolvedores; endpoints `/devtools` e `/devtools/snapshot.json`; inspeção de árvore virtual e rastreamento de cascata de CSS.
* **Laboratório 11:** Depuração ao vivo de uma aplicação com estado incorreto utilizando a interface web do DevTools do Kairo.

#### Semana 12: Arquitetura Offline-First & Fila com Write-Ahead Log (WAL)
* **Teórica:** Tolerância a partições de rede (Teorema CAP); persistência em disco com `FileOfflineActionStore`; coalescência de mutações repetidas e *exponential backoff*.
* **Laboratório 12:** Simulação de modo avião e desconexão de rede; enfileiramento de ações e sincronização automática ao restabelecer conectividade.
* **Leitura Obrigatória:** ADR-005 (Offline-First Queue and DevTools Protocol).

---

### Módulo V: Visualização, Capstone & Síntese Industrial

#### Semana 13: Visualização de Dados & Paridade de Gráficos SVG
* **Teórica:** Matemática de visualização gráfica: interpolação de curvas de Bezier/Polylines em gráficos de linha, barras dimensionadas e arcos trigonométricos de pizza/donut.
* **Laboratório 13:** Construção de painel analítico com telemetria em tempo real, alternância de tema claro/escuro e adaptação automática de contraste de rótulos.

#### Semana 14: Navegação Declarativa, Guards de Rota & Padrão Shell/Slot
* **Teórica:** Roteamento com suporte a histórico; ecrãs persistentes (*Shell*) versus fragmentos dinâmicos (*Slots*); interceptação e controle de acesso via `GuardDecision`.
* **Laboratório 14:** Implementação de fluxo de autenticação com ecrã de login sem histórico e redirecionamento protegido para área restrita.

#### Semana 15: Defesa do Projeto Capstone (**Kairo TaskFlow**) & Avaliação Final
* **Apresentação e Defesa dos Projetos Finais:** Demonstração da aplicação multiplataforma completa com suíte de testes automatizados, resiliência offline e paridade Web/Android.

---

## 4. Avaliação e Critérios de Classificação

A classificação final do estudante será calculada com base na seguinte ponderação:

* **30% — Laboratórios Práticos Semanais (10 entregas):** Avaliação de código limpo, testes unitários com `FakeRenderer` e ausência de violações de arquitetura.
* **25% — Teste Intermédio Teórico-Prático (Semana 8):** Resolução formal de problemas de reatividade, algoritmos de reconciliação e análise de complexidade.
* **35% — Projeto Final Capstone (Kairo TaskFlow):** Aplicação de produção multiplataforma avaliada pelos critérios de conformidade técnica, resiliência offline e testes.
* **10% — Participação e Discussões de Artigos:** Apresentação crítica dos textos seminais e ADRs do framework.

---

## 5. Bibliografia e Recursos Recomendados

### Artigos Científicos Seminais
1. **Myers, E. W.** (1986). *An O(ND) difference algorithm and its variations.* Algorithmica, 1(1-4), 251-266.
2. **Cooper, G. H., & Krishnamurthi, S.** (2006). *Embedding dynamic dataflow in a call-by-value language.* In ECOOP 2006.
3. **Cardelli, L., & Wegner, P.** (1985). *On understanding types, data abstraction, and polymorphism.* ACM CSUR.

### Documentação e Manuais Oficiais do Kairo
1. *Kairo Architecture Overview & ADR Collection* (`docs/architecture/`).
2. *Kairo Developer Manual — 30 Chapters* (`docs/manual/`).
3. *Kairo White Paper & Formal Specification* (`docs/academic/`).
