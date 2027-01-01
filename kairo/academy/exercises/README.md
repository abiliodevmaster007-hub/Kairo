# Banco de Exercícios Práticos & Laboratórios — Kairo Academy

Este diretório reúne o banco oficial de exercícios práticos dos 10 cursos da **Kairo Academy** e os roteiros de laboratório correspondentes do [Currículo Universitário (ACADEMIC_SYLLABUS.md)](../ACADEMIC_SYLLABUS.md).

---

## 📋 Mapa de Exercícios por Módulo

| Módulo | Exercício Prático Principal | Arquétipo CLI | Verificação Automática | Critério Objetivo de Sucesso |
|---|---|---|---|---|
| **Curso 01** | Cartão de Visita Reativo | `basic` | `kairo inspect src/main/res/kairo` | Alterna visibilidade e estado `@UIState` via `onClick` com zero manipulação imperativa de DOM ou View. |
| **Curso 02** | Contador de Pomodoros & DevTools | `basic` | `kairo doctor` | Projeto validado sem erros estruturais; ciclo de renderização e logs visíveis no WebSocket `/devtools`. |
| **Curso 03** | Layout Multi-Bloco com Gráficos | `basic` | `kairo inspect src/main/res/kairo` | Política `SINGLE` respeitada no `<Scroll>`; integração válida de `<Chart type="bar" .../>` com dados numéricos. |
| **Curso 04** | Sistema de Tokens & Tema Claro/Escuro | `basic` | `FakeRenderer` + `kairo inspect` | Cascata `Theme { ... }` sem cores *hardcoded*; `switchTheme()` atualiza nós de UI sem reinicialização. |
| **Curso 05** | Orçamento com Reatividade Glitch-Free | `basic` | JUnit (`StateTest`) | `Derived<T>` computa totais sem valores intermediários espúrios; `State.transaction(...)` emite 1 notificação. |
| **Curso 06** | Shell de 3 Abas & Guarda de Acesso | `tabs` | `NavigationTest` | `<Slot>` realiza transição de fragmentos preservando barra de navegação; rota restrita redireciona para login. |
| **Curso 07** | Formulário Seguro com Controller Puro | `basic` | `FormControllerTest` | `@UIExpose` expõe apenas métodos permitidos; `safeSnapshot()` mascara campos `sensitive="true"`. |
| **Curso 08** | Pesquisa Concorrente Cancelável | `basic` | `FutureStateTest` | `FutureState.launch(...)` cancela busca anterior antes de nova emissão; zero condições de corrida (*race conditions*). |
| **Curso 09** | Lista Virtualizada com Fila Offline | `basic` | `OfflineQueueTest` | 10.000 itens rolam com $\mathcal{O}(K)$ nós na memória; ações offline são persistidas no WAL e reenviadas. |
| **Curso 10** | Suíte de Testes Fim a Fim | `dashboard` | `FullFrameBenchmarkTest` | Tempo de quadro $< 16.67\text{ ms}$; testes de unidade passam via `FakeRenderer` com cobertura $> 80\%$. |

---

## 🧪 Guias de Execução dos Exercícios

### Exercício 01: Cartão de Visita Reativo
- **Objetivo:** Compreender a separação entre marcação (`.xml`), estilo (`.kcss`) e lógica reativa (`.java`).
- **Passos:**
  1. Cria um ecrã `BusinessCardScreen` estendendo `KairoScreen`.
  2. Define o modelo de estado com campos para nome, cargo e `State<Boolean> expanded`.
  3. No XML, associa o botão ao método `toggleDetails()` via `onClick="toggleDetails"`.
- **Comando de Verificação:** `kairo inspect src/main/res/kairo`

### Exercício 02: Pomodoro e Inspeção de Runtime
- **Objetivo:** Usar as ferramentas CLI do Kairo para diagnosticar integridade de layout e assets.
- **Passos:**
  1. Cria um projeto com `kairo create pomodoro --template basic`.
  2. Inicia o servidor com `kairo web --port 8080`.
  3. Acede a `http://localhost:8080/devtools` e confirma que os nós da árvore exibem os seus `id` lógicos e métricas de frame.
- **Comando de Verificação:** `kairo doctor`

### Exercício 03: Layouts Complexos e Gráficos SVG
- **Objetivo:** Dominar a política de filhos e embutir componentes visuais avançados.
- **Passos:**
  1. Monta um ecrã com cabeçalho fixo e conteúdo rolável usando `<Scroll>`.
  2. Insere um `<Column>` contendo cartões e um componente `<Chart type="bar" data="{weeklyScores}" />`.
  3. Valida que nenhum elemento no XML viola regras de nesting (e.g. colocar múltiplos filhos diretos num `<Scroll>`).
- **Comando de Verificação:** `kairo inspect src/main/res/kairo`

### Exercício 04: Tokens KCSS e Alternância de Tema em Runtime
- **Objetivo:** Implementar um Design System com suporte a modo claro e escuro.
- **Passos:**
  1. Declara tokens semânticos no topo do ficheiro `.kcss` usando blocos `Theme { ... }`.
  2. Cria variantes para `:dark` alterando os valores de `color-bg` e `color-text`.
  3. Liga o evento de clique a `switchTheme()` no modelo de ecrã para acionar o bridge de tema do `KairoView`.
- **Critério:** Nenhuma propriedade proibida da web (e.g., `calc()`, `z-index`, `float`) deve constar na folha de estilos.

### Exercício 05: Reatividade Livre de Glitches
- **Objetivo:** Evitar inconsistências temporárias através de avaliação topológica e transações atômicas.
- **Passos:**
  1. Cria um estado base `State<Double> subtotal` e `State<Double> taxRate`.
  2. Constrói `Derived<Double> total = Derived.from(subtotal, taxRate, (s, t) -> s * (1.0 + t))`.
  3. Altera ambos os valores dentro de `State.transaction(() -> { ... })` e valida que a UI é atualizada apenas uma vez.

### Exercício 06: Arquitetura de Navegação em Abas
- **Objetivo:** Estruturar rotas com persistência de casca (Shell).
- **Passos:**
  1. Configura `routes.xml` com `<Route path="home" fragment="home_view" />` e rotas irmãs.
  2. Implementa um `RouteGuard` que avalia se o utilizador está autenticado antes de permitir a entrada.
  3. Usa `navigate().to("details", NavigationArgs.of("id", "42"))` para passar argumentos tipados.

### Exercício 07: Controladores Puros e Proteção de Dados
- **Objetivo:** Isolar lógica de apresentação e proteger credenciais sensíveis.
- **Passos:**
  1. Marca campos de formulário como senhas com o atributo `sensitive="true"`.
  2. Cria um `FormController` com regras de validação para tamanho mínimo e e-mail.
  3. Executa `safeSnapshot()` e confirma que nenhum dado confidencial é emitido em texto simples.

### Exercício 08: Operações Assíncronas Canceláveis
- **Objetivo:** Lidar com requisições HTTP e operações em segundo plano sem congelar a UI.
- **Passos:**
  1. Usa `FutureState<List<User>> searchResults = FutureState.empty()`.
  2. Dispara a busca com cancelamento prévio do token pendente.
  3. No gancho `onExit()` do ciclo de vida, invoca o cancelamento automático de tarefas ativas.

### Exercício 09: Listas Virtualizadas e Fila Offline
- **Objetivo:** Garantir escalabilidade de memória e tolerância a falhas de conectividade.
- **Passos:**
  1. Constrói uma `<List items="{orders}" estimatedItemHeight="56">` com `<Item for="order" key="{order.id}">`.
  2. Cria uma ação offline com `OfflineSyncQueue.enqueue(new SyncAction("create_order", payload))`.
  3. Simula perda de conexão e valida que o arquivo local armazena as operações pendentes.

### Exercício 10: Testes Unitários de Interface com FakeRenderer
- **Objetivo:** Validar a árvore visual sem emulador ou browser.
- **Passos:**
  1. Instancia `KairoTestKit` e monta o ecrã com `FakeRenderer`.
  2. Emite eventos sintéticos de clique com `testKit.click("submitButton")`.
  3. Valida asserções no nó renderizado com `assertThat(testKit.findText("statusLabel")).isEqualTo("Salvo com sucesso")`.

---

## 💡 Dicas de Autoavaliação e Boas Práticas

1. **Escape de Caracteres Especiais no XML:** Símbolos lógicos como `&&` e `<` dentro de atributos devem ser escapados (`&amp;&amp;`, `&lt;`) ou isolados em métodos do modelo Java.
2. **Identidade Estável em Listas:** Nunca omita o atributo `key` no nó `<Item for="...">`. A reconciliação linear $\mathcal{O}(N)$ e a reciclagem de nós dependem da estabilidade dessa chave.
3. **Isolamento de Plataforma:** Nunca importe pacotes nativos de Android ou da Web nos controladores. Use as interfaces neutras do Kairo para garantir que o código compila e executa de forma idêntica em qualquer plataforma.

