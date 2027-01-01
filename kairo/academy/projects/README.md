# Projetos Práticos & Projeto Final Integrador — Kairo Academy

Cada bloco temático da **Kairo Academy** culmina num projeto prático progressivo. Os 9 mini-projetos preparam os alunos para o projeto final de nível de produção: **Kairo TaskFlow** ou **Kairo Enterprise Dashboard**.

---

## 🚀 Arquétipos de Starters Oficiais (CLI)

Os alunos podem inicializar qualquer projeto utilizando os modelos pré-configurados do CLI:

```bash
# Listar starters disponíveis com descrição e componentes incluídos
kairo starters

# 1. Starter Básico (Ecrã único, formulário e reatividade direta)
kairo create meu-contador --template basic

# 2. Starter com Abas (Navegação com Slot, Fragment e NavBar persistente)
kairo create minha-app-abas --template tabs

# 3. Starter Corporativo (Dashboard analítico, gráficos SVG, temas e tabelas)
kairo create meu-dashboard --template dashboard
```

---

## 🛠️ 1. Mini-Projetos Progressivos (Cursos 01 a 09)

| # | Mini-Projeto | Curso | Template Base | Funcionalidades Principais | Critério de Validação |
|---|---|---|---|---|---|
| **01** | **Cartão de Visita Interativo** | 01 | `basic` | Layout declarativo com `Card`, `Text`, `Button` e `@UIState`. | Alterna visibilidade de contactos sem mutação direta de nós de UI. |
| **02** | **Contador de Pomodoros com Hot Reload** | 02 | `basic` | Estrutura modular Kairo, execução no `kairo web` e inspeção no `/devtools`. | `kairo doctor` reporta 0 avisos; WebSocket do DevTools transmite métricas. |
| **03** | **Painel de Perfil e Gráficos de Hábito** | 03 | `basic` | `Scroll`, `Row`, `Column`, `Divider`, `Image` e `<BarChart>` de minutos focados. | Respeito estrito da política de filhos (`Scroll` aceita 1 filho de layout). |
| **04** | **Design System com Troca de Temas** | 04 | `basic` | Folha `.kcss` com cascata de tokens (`Theme { ... }`), modo `:pressed` e suporte a tema claro e escuro. | Zero cores hexadecimais repetidas; `switchTheme()` recalcula tokens em runtime. |
| **05** | **Calculadora de Orçamento Reativa** | 05 | `basic` | `State<T>`, `Derived<T>`, `ObservableList<T>` e `State.transaction(...)`. | Múltiplas mutações em lote notificam a interface exatamente uma vez (sem *glitches*). |
| **06** | **Shell com 3 Abas e Guarda de Rota** | 06 | `tabs` | `routes.xml`, `Slot`, `Fragment`, `NavigationArgs` e `RouteGuard`. | Redirecionamento condicional para login quando token de sessão for nulo. |
| **07** | **Formulário de Conta com Redação Segura** | 07 | `basic` | `KairoScreen`, `KairoView<S>`, `@UIExpose`, `@UIAction` e `sensitive="true"`. | `safeSnapshot()` mascara campos de senha como `"••••••"` no inspetor. |
| **08** | **Pesquisa de Usuários Cancelável** | 08 | `basic` | `FutureState<T>`, `Schedulers.io()` e cancelamento automático via `onExit()`. | Nova digitação cancela a requisição anterior sem condições de corrida (*race conditions*). |
| **09** | **Gestor de Notas Offline-First** | 09 | `basic` | `<List>` virtualizada com `StableKey` e `OfflineSyncQueue` com *write-ahead log*. | Ações efetuadas sem rede são persistidas em disco e reenviadas com *backoff*. |

---

## 🏆 2. Projetos Finais Integradores (Curso 10 / Capstone)

Os alunos escolhem uma de duas trilhas de projeto final para submissão e avaliação formal:

### Trilha A: **Kairo TaskFlow** (App de Produtividade Multiplataforma)
- **Autenticação:** Ecrã de login seguro com `history="false"` e navegação atômica `replace("app")`.
- **Navegação Shell:** Barra superior com título dinâmico, `Slot` de navegação central e `NavBar` inferior fixa.
- **Lista Virtualizada:** Coleção de centenas de tarefas com `StableKey`, paginação suave e `estimatedItemHeight="64"`.
- **Fila Offline:** `OfflineSyncQueue` com idempotência e re-tentativa exponencial ao recuperar conexão.
- **Internacionalização:** Suporte multilíngue em tempo real (Português e Inglês) usando `KairoI18n`.

### Trilha B: **Kairo Enterprise Dashboard** (Painel Corporativo de Analytics)
- **Navegação Modular:** 3 ecrãs completos interligados (`dashboard`, `analytics`, `settings`).
- **Suíte de Gráficos Nativos:** Integração com o módulo de extensões (`ChartsExtension`) exibindo tendências de requisições (`<Chart type="line" .../>`), distribuição (`<Chart type="bar" .../>`) e proporções (`<Chart type="pie" .../>`).
- **Alternância de Tema Dinâmico:** Botão de tema claro/escuro que invoca `switchTheme()` através do `KairoView` bridge com re-computação imediata de tokens KCSS.
- **Tabela de Transações:** Lista de dados com renderização condicionada por status (`completed`, `pending`, `failed`).

---

## 📊 Grelha de Avaliação Acadêmica (Rubrica Oficial)

Para cursos universitários e certificação profissional, o projeto integrador é avaliado segundo 5 dimensões objetivas (total de 100 pontos):

| Dimensão | Peso | Critérios de Excelência (Nota Máxima) | Penalizações Comuns |
|---|---|---|---|
| **1. Neutralidade de Arquitetura** | **20%** | Zero imports de `android.*`, `java.awt.*` ou `org.w3c.dom.*` em `src/main/java`. Conformidade total com regras ArchUnit. | -10 pontos por import acidental de plataforma. |
| **2. Reatividade & Grafo de Estados** | **20%** | Uso rigoroso de `State<T>`, `Derived<T>`, `ObservableList<T>` e `State.transaction(...)`. Ausência completa de *glitches*. | -5 pontos por notificação redundante fora de transação. |
| **3. Design System & Temas KCSS** | **20%** | Definição completa de tokens semânticos (`color-bg`, `color-surface`, `color-primary`, `color-text`). Suporte a tema claro e escuro. | -5 pontos por cores hexadecimais *hardcoded* nos seletores. |
| **4. Visualização & Performance** | **20%** | Uso de gráficos nativos e listas virtualizadas com `StableKey`. Tempo de reconciliação de frame mantido dentro do orçamento orçamental ($< 16.67\text{ ms}$). | -5 pontos por lista sem chaves estáveis. |
| **5. Testabilidade & Fila Offline** | **20%** | Suíte de testes automatizados com `FakeRenderer` e `KairoTestKit`. Testes para enfileiramento e reenvio de ações offline. | -10 pontos por ausência de testes unitários automatizados. |

