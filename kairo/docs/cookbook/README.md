# Kairo Cookbook

O **Kairo Cookbook** é um guia prático orientado a **problemas concretos**. Em vez de ler os 30 capítulos do [Kairo Developer Manual](../manual/README.md) em sequência antes de escrever código, aqui encontras receitas completas que podes copiar, executar, adaptar e entender passo a passo.

> **Como usar este Cookbook**
> 1. Escolhe o problema que queres resolver agora.
> 2. Copia os ficheiros **XML**, **KCSS** e **Java** completos da receita para o teu projeto (`kairo create meu-app`).
> 3. Executa com `./gradlew :app:run` ou `kairo web`.
> 4. Lê a secção **Erros comuns a evitar** para poupar tempo em depuração.

## Índice de Receitas

| Receita | Problema resolvido | Conceitos principais |
|---|---|---|
| [Formulário de Login](./login.md) | Autenticação com feedback e navegação pós-login | `@UIState`, `Input`, `Button`, `onChange`, `navigate().replace(...)` |
| [Registo de Utilizador](./registration.md) | Cadastro com confirmação de palavra-passe e redação segura | `Form`, `FormField`, `FormController`, `Validators.matches`, `sensitive="true"` |
| [Listas Dinâmicas e Virtualizadas](./lists.md) | Renderizar, adicionar, alternar e remover itens eficientes | `<List>`, `<Item for="...">`, `key`, `estimatedItemHeight`, `overscan` |
| [Navegação entre Páginas e Shell](./navigation.md) | Rotas nomeadas, parâmetros, guarda de acesso e `Slot`/`Fragment` | `routes.xml`, `NavigationArgs`, `Router.GuardDecision`, `NavBar`, `TopBar` |
| [Formulários Avançados e Controlos](./forms.md) | Campos de texto longo, `Select`, `Switch`, `Checkbox` e validação | `Input`, `TextArea`, `Select`, `Switch`, `Checkbox`, `FormController.safeSnapshot()` |
| [Sincronização Offline-First](./offline-sync.md) | Guardar ações sem rede e reenviar ao recuperar conectividade | `OfflineSyncQueue`, `FileOfflineActionStore`, `RetryPolicy`, `DuplicatePolicy` |
| [Hot Reload e DevTools ao Vivo](./hot-reload-and-devtools.md) | Iterar UI rapidamente no browser e inspecionar estado em tempo real | `kairo web`, WebSocket DevTools (`/devtools`), snapshots e inspeção de árvore |

## Precisas de aprender os fundamentos com calma?

- Se nunca usaste interfaces declarativas ou Java/XML antes, começa pelos [Tutoriais Passo a Passo](../tutorials/README.md) ou pela [Kairo Academy](../../academy/README.md).
- Para referência exaustiva de cada propriedade, consulta a [API Reference](../api/README.md) e o [Kairo Developer Manual](../manual/README.md).
