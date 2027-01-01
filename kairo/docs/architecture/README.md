# Kairo Contributor Manual — Arquitetura Interna & Fundamentos Científicos

Bem-vindo ao **Kairo Contributor Manual**. Este manual destina-se a engenheiros e pesquisadores que pretendem **desenvolver, manter, auditar formalmente ou estender o motor do framework Kairo** (e não apenas criar aplicações sobre ele).

> **Separação fundamental de públicos**
> - **Queres criar aplicações *com* Kairo?** Vai ao [Kairo Developer Manual](../manual/README.md), ao [Cookbook](../cookbook/README.md) ou à [Kairo Academy](../../academy/README.md).
> - **Queres estudar as provas matemáticas e semântica operacional?** Consulta o [Academic & Research Portal](../academic/README.md).
> - **Queres modificar o Runtime, adicionar widgets ao catálogo oficial, suportar novas plataformas ou otimizar pipelines de renderização?** Estás no sítio certo.

---

## 🔬 Fundações Científicas & Especificações Formais

Antes de propor alterações estruturais no núcleo do framework, é recomendada a leitura dos documentos formais:

- 📑 **[Academic White Paper](../academic/WHITE_PAPER.md):** Formalização dos Axiomas I–III de neutralidade estrita, Teorema de Reatividade Livre de Glitches (Avaliação em Ordenação Topológica), Prova de Reconciliação Linear $\mathcal{O}(N)$ e Limite Superior de Memória $\mathcal{O}(K)$ em virtualização.
- 📐 **[Especificação Matemática Formal](../academic/FORMAL_SPECIFICATION.md):** Tipos de nós da árvore $\mathcal{T}$, julgamentos de bem-formação $\Gamma, \Delta \vdash T$, semântica denotacional do diff $\mathcal{D}_{\text{diff}}$, autômato finito de ciclo de vida $(\mathcal{S}, \to)$ e invariantes de resolução de tokens KCSS.
- 🎓 **[Currículo Universitário Integrado](../../academy/ACADEMIC_SYLLABUS.md):** Roteiro pedagógico semestral adotado em cursos avançados de sistemas de software declarativos.

---

## 🗺️ Perguntas que este Manual responde

1. **Como está organizado o código-fonte e o grafo de dependências?** → [Visão Geral & Guias de Contribuição](./overview.md)
2. **Como funciona o `KairoRuntime` e a introspecção segura?** → [Arquitetura do Runtime](./runtime.md)
3. **Como funciona a Virtual UI Tree, Layout e `RenderPatch`?** → [Arquitetura de Rendering](./rendering.md)
4. **Como funciona o sistema de reatividade sem *glitches*?** → [Arquitetura de Reatividade](./reactivity.md)
5. **Porque foram tomadas determinadas decisões técnicas?** → [ADRs — Architecture Decision Records](./decisions/README.md)

---

## 🧩 Subsistemas Centrais & Fronteiras de Módulo

### 1. Sistema de Starters & Scaffolding (`kairo-cli`)
O CLI implementa o comando `kairo starters` e o gerador parametrizado `kairo create <nome> --template <basic|dashboard|tabs>`. Cada modelo gera uma estrutura de pastas limpa, ficheiros `.xml`, `.kcss`, modelos Java reativos e controladores isolados em conformidade estrita com o `XML_TURBINADO_CONTRACT.md`.

### 2. Motor de Temas em Runtime & Cascata de Tokens
O `KairoView` disponibiliza o bridge `switchTheme()` e `toggleTheme()`, que instrui o compilador e reconciliador KCSS a reavaliar os blocos de tokens dinâmicos (`Theme { ... }`) para classes semânticas (`:light`, `:dark`). Os nós dependentes sofrem emissão de `RenderPatch.UpdateProperty` sem desmontagem de estado.

### 3. Protocolo WebSocket de DevTools (RFC-6455)
O `kairo-platform-web` expõe um servidor WebSocket sob `/devtools/ws` que transmite mensagens vetorizadas de telemetria, árvore de inspeção IR, logs e métricas de frame em tempo real, sem dependência de bibliotecas externas pesadas.

### 4. Suíte Nativa de Gráficos (`kairo-extensions` / `ChartsExtension`)
Componente declarativo `<Chart type="line|bar|pie" ... />` que converte séries numéricas e rótulos diretamente em primitivas de desenho vetorial com suporte a responsividade e renderização tanto na Web (SVG puro) quanto no Android (Canvas/SDF nativo).

---

## 📁 Documentos por Módulo

Cada biblioteca em `/kairo/libraries/<modulo>/` e ferramenta em `/kairo/tools/kairo-cli/` possui o seu próprio `ARCHITECTURE.md` detalhando responsabilidades, dependências reais e regras de fronteira.

---

## 🛡️ Verificação Obrigatória Antes de Qualquer PR

```bash
# 1. Verifica regras ArchUnit (zero imports de plataforma nos módulos neutros)
./gradlew :tests:architecture-tests:test

# 2. Executa todos os testes unitários e de aceitação
./gradlew test

# 3. Executa a validação de integridade do CLI
./gradlew :tools:kairo-cli:run --args="doctor --dir ."
```

