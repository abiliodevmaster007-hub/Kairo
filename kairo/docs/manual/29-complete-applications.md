# Capítulo 29 — Complete Applications

## O que é
Um guia integrador mostrando como combinar todos os pilares do Kairo — `routes.xml`, shell persistente com `TopBar`/`Drawer`/`NavBar`, fragmentos isolados com `@UIState`, `Form`, `List`, `KairoI18n`, `FutureState` e `OfflineSyncQueue` — numa aplicação real coesa.

## Porque existe
Aprender funcionalidades isoladas é fácil; o verdadeiro desafio em aplicações reais é saber como dividir responsabilidades entre ecrã de shell, fragmentos, dados partilhados e serviços sem criar código acoplado.

## Quando utilizar
Ao arquitetar aplicações reais de produção com múltiplos fluxos de utilizador.

## Como utilizar (Arquitetura Recomendada)

1. **`routes.xml`**: centraliza a entrada (`initial="login"`), ecrãs principais e sub-rotas em `slot="content"`.
2. **Shell (`MainScreen` + `main.xml`)**: mantém apenas estado de moldura global (`drawerOpen`, título da rota ativa, badge de notificações, barra inferior). Nunca guarda dados internos dos formulários ou listas dos filhos.
3. **Fragmentos isolados (`TasksFragment`, `AppFormFragment`, `ProfileFragment`)**: cada módulo tem o seu `.xml` e a sua classe `KairoScreen` dedicada com o próprio `@UIState`.
4. **Recursos Partilhados no Runtime**: idioma (`i18n()`), navegação (`navigate()`) e fila offline (`offlineQueue()`) são geridos pelo `KairoRuntime` e partilhados de forma segura entre o Shell e todos os Fragmentos.
5. **Tema Global (`app.css` / `login.css`)**: declara tokens semânticos (`Theme { color.primary: ...; }`) no topo e aplica classes consistentes a todos os módulos.

## Exemplos práticos
Explore o módulo completo `/kairo/examples/login-slice`:
- **LoginView (`login.xml`)** -> valida credenciais e chama `navigate().replace("main")`.
- **MainScreen (`main.xml`)** -> fornece `TopBar`, `NavBar`, `Drawer`, `FloatActionButton` e `<Slot name="content"/>`.
- **4 Fragmentos reais** -> `DashboardFragment`, `TasksFragment` (lista dinâmica), `AppFormFragment` (formulário multi-campo) e `ProfileFragment` (seletor de idioma PT/EN em tempo real e sessão).

## Erros comuns
- **Guardar listas e estados de formulário de todos os ecrãs dentro de uma única classe gigante:** dificulta testes e causa recomputações desnecessárias. Isole cada sub-ecrã no seu próprio `Fragment` + `KairoScreen`.
- **Duplicar definições de `Theme` em vários CSS sem fusão intencional:** mantenha um único ficheiro de tokens base.

## Limitações conhecidas
- Na v1, cada `<Slot>` renderiza o fragmento ativo no momento; navegação com múltiplas pilhas paralelas independentes (ex: uma back-stack separada por cada tab inferior) requer gestão explícita de estado de rota ou implementação na v2.
