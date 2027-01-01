# Kairo — Ecossistema de UI Declarativa Java-First

O **Kairo** é um framework modular de interfaces declarativas em **Java 17** onde constróis ecrãs e fluxos completos usando **XML + KCSS + Java** para **Android** e **Web** a partir de uma única base de código limpa, formalmente especificada e altamente testável.

---

## Escolhe o Teu Caminho de Aprendizagem

> **Não sabes por onde começar?**
> - **Pesquisadores, Acadêmicos e Estudantes:** Lê o [White Paper & Especificação Formal](./docs/academic/README.md) e o [Currículo Universitário CS 482/682](./academy/ACADEMIC_SYLLABUS.md).
> - **Nunca usaste Kairo ou UI declarativa?** Começa pelo [Tutorial Iniciante](./docs/tutorials/beginner/first-counter-and-form.md) ou pela [Kairo Academy](./academy/README.md).
> - **Queres resolver um problema prático agora (Login, Listas, Navegação)?** Vai direto ao [Kairo Cookbook](./docs/cookbook/README.md).
> - **Queres dominar todas as funcionalidades em profundidade?** Lê o [Kairo Developer Manual](./docs/manual/README.md) (30 capítulos).
> - **Queres contribuir para o próprio framework Kairo?** Consulta o [Kairo Contributor Manual](./docs/architecture/README.md).

---

## Mapa da Documentação

| Recurso | Finalidade | Público | Onde está |
|---|---|---|---|
| **Academic & Research Portal** | White Paper científico, Especificação Matemática Formal e Citação BibTeX | Pesquisadores e Universidades | [docs/academic/](./docs/academic/README.md) |
| **Kairo Academy & Syllabus** | 10 cursos progressivos e currículo universitário de 15 semanas (6 ECTS) | Estudantes, Professores e Devs | [academy/](./academy/README.md) |
| **Kairo Developer Manual** | Ensinar todas as funcionalidades do framework em 30 capítulos progressivos | Desenvolvedores de apps | [docs/manual/](./docs/manual/README.md) |
| **Kairo Cookbook** | Receitas completas (XML + KCSS + Java) para problemas práticos reais | Desenvolvedores de apps | [docs/cookbook/](./docs/cookbook/README.md) |
| **Tutoriais Passo a Passo** | Percursos guiados de nível Iniciante, Intermédio e Avançado | Todos | [docs/tutorials/](./docs/tutorials/README.md) |
| **API Reference** | Contratos públicos de Widgets, Anotações, State, Charts e Runtime | Desenvolvedores de apps | [docs/api/](./docs/api/README.md) |
| **Exemplos Oficiais** | Apps completas: `enterprise-dashboard`, `login-slice` e `gallery` | Todos | [docs/examples/](./docs/examples/README.md) |
| **Kairo Contributor Manual** | Arquitetura interna, rendering, reatividade, ADRs e módulos | Contribuidores do core | [docs/architecture/](./docs/architecture/README.md) |

---

## ⚡ Arranque Rápido

### Usando o Kairo CLI
```bash
# 1. Explorar os arquétipos oficiais de starter
kairo starters

# 2. Inicializar um projeto (escolhe entre: basic, tabs, dashboard)
kairo create meu-projeto --template dashboard

# 3. Inspecionar sintaxe XML e folhas de estilo KCSS
kairo inspect src/main/res/kairo

# 4. Iniciar servidor de desenvolvimento Web com Hot Reload e DevTools
kairo web --dir src/main/res/kairo --port 8080
# App:      http://localhost:8080/
# DevTools: http://localhost:8080/devtools
```

### Usando o Gradle Diretamente
```bash
# Executar a verificação estática de arquitetura (zero imports nativos nos módulos neutros)
./gradlew :tests:architecture-tests:test

# Executar a suíte de testes unitários
./gradlew test

# Executar o painel corporativo oficial no browser
./gradlew :tools:kairo-cli:run --args="web --dir examples/enterprise-dashboard/src/main/res/kairo --port 8080"
```

---

## 🔬 Garantias Teóricas & Pilares Científicos

O Kairo assenta em fundações de engenharia de software formalmente comprovadas:

1. **Reatividade Reificada em Grafo DAG:** Livre de *glitches* temporários e ciclos espúrios com transações atômicas `State.transaction(...)` sem reflexão em runtime.
2. **Reconciliação Linear $\mathcal{O}(N)$:** Algoritmo estrutural que compara a árvore virtual e emite lotes vetorizados de `RenderPatch` v1 em tempo determinístico.
3. **Listas Virtualizadas com Limite Estrito de Memória $\mathcal{O}(K)$:** Janela de nós proporcional ao viewport e *overscan*, mantendo alocação desprezível mesmo sob listas com centenas de milhares de registos.
4. **Troca Dinâmica de Tema (Light/Dark):** Avaliação de tokens semânticos em cascata permitindo alternância instantânea em runtime através do bridge `KairoView`.
5. **Componentes Nativos de Visualização de Dados:** Suíte oficial de gráficos (`kairo-extensions`) com suporte declarativo a `<Chart type="line|bar|pie" ... />` com renderização responsiva em SVG e Canvas.
6. **Resiliência Offline com Write-Ahead Log:** Fila de sincronização `OfflineSyncQueue` com garantia de entrega *at-least-once*, coalescência e retentativa exponencial.

---

## Arquitetura Modular em Resumo

- **Núcleo neutro (sem imports Android/Web):** `kairo-annotations`, `kairo-core`, `kairo-ir`, `kairo-xml`, `kairo-css-parser`, `kairo-style`, `kairo-layout`, `kairo-state`, `kairo-events`, `kairo-lifecycle`, `kairo-async`, `kairo-resources`, `kairo-navigation`, `kairo-components-*`, `kairo-runtime`, `kairo-inspector`, `kairo-testkit`.
- **Fronteira de Plataforma:** `kairo-renderer-android` + `kairo-platform-android` (Android Views/Canvas + JNI C++17 SDF) e `kairo-renderer-web` + `kairo-platform-web` (Web + WebSocket DevTools RFC-6455).
- **Documentação de Pesquisa e Especificações:** [White Paper Científico](docs/academic/WHITE_PAPER.md) · [Especificação Formal](docs/academic/FORMAL_SPECIFICATION.md) · [Currículo Acadêmico](academy/ACADEMIC_SYLLABUS.md) · [Contratos v1](docs/COMPONENTES_CONTRATOS_v1.md).
