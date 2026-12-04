# Guia dos Projetos de Exemplo (`examples/`)

O repositório Kairo inclui duas aplicações de referência na pasta `/kairo/examples/` que demonstram padrões reais usando exclusivamente APIs públicas da v1.

---

## 1. `examples/login-slice`

Uma aplicação completa com autenticação, shell com `NavBar`, `TopBar`, `Slot` e 4 fragmentos intercambiáveis, além de internacionalização dinâmica (`KairoI18n`) em Português e Inglês.

### Ficheiros principais
- **Rotas:** `src/main/res/kairo/routes.xml` (`login` e shell `main` com sub-rotas `dashboard`, `tasks`, `form`, `profile`).
- **Ecrã de Login:** `src/main/res/kairo/login.xml` + `LoginView.java` (`@UIState`, validação e `navigate().replace("main")`).
- **Shell Principal:** `src/main/res/kairo/main.xml` + `MainScreen.java` (`TopBar`, `Slot`, `NavBar`).
- **Fragmento de Tarefas:** `src/main/res/kairo/fragments/tasks.xml` + `TasksFragment.java` (`List`, `<Item for="...">`, `key`, adicionar/marcar/remover).
- **Fragmento de Formulário:** `src/main/res/kairo/fragments/form.xml` + `AppFormFragment.java` (`Input`, `TextArea`, `Select`, `Switch`, `Checkbox`).
- **i18n Partilhado:** `LoginI18n.java` com alternância de idioma ao vivo em todos os ecrãs e fragmentos ativos.

### Como explorar
```bash
kairo web --dir examples/login-slice/src/main/res/kairo --port 8080
```

---

## 2. `examples/gallery`

A suíte oficial de aceitação de v1 (**Kairo Gallery**), cobrindo as **12 categorias** obrigatórias da versão 1:

1. Layout (`Column`, `Row`, `Box`, `Stack`, `Scroll`)
2. Texto e ações (`Text`, `Button`)
3. Input (`Input`, `TextArea`)
4. Seleção (`Checkbox`, `Switch`, `Select`)
5. Media e superfície (`Image`, `Card`, `Divider`)
6. Feedback (`Progress`)
7. Form (`Form`, `FormField`, validação e submissão)
8. Listas (10 000 itens, `StableKey` e `KairoListDiff`)
9. Navegação (`Router`, `Route`, `GuardDecision`, `push`/`pop`/`replace`/back)
10. Async (`FutureState`: loading, erro, sucesso, cancelamento)
11. Temas e estados (`pressed`, `focused`, `disabled`, `selected`, `checked`, `error`)
12. Stress (aninhamento profundo, listas grandes, texto longo)

### Ficheiros principais
- `src/main/java/dev/kairo/gallery/GalleryApp.java`
- `src/main/res/kairo/screens/index.xml` e `src/main/res/kairo/gallery.css`
- `src/test/java/dev/kairo/gallery/GalleryAcceptanceTest.java`

### Como executar os testes de aceitação
```bash
./gradlew :examples:gallery:test
```
