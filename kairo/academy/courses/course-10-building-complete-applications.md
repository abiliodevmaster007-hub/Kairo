# Curso 10 — Building Complete Applications

**Objetivo:** Unir arquitetura de ecrãs, internacionalização (`KairoI18n`), testes automatizados (`KairoTestKit`), inspeção em tempo real (`/devtools`) e empacotamento Android/Web num projeto pronto para produção.

---

## Videoaulas

1. **Aula 10.1 — Arquitetura de uma app Kairo real** (14 min): Organizar pacotes, `routes.xml`, temas e serviços.
2. **Aula 10.2 — Internacionalização ao vivo (`KairoI18n`) e recursos locais (`ResourceManager`)** (12 min).
3. **Aula 10.3 — Testes automatizados com `FakeRenderer` e `KairoTestKit`** (15 min).
4. **Aula 10.4 — Build & Distribuição: `kairo web` e `kairo apk --release`** (12 min).

---

## Exemplo Prático — Alternar idioma ao vivo + Teste

```java
// Dentro de um KairoScreen:
public void switchToEnglish() {
    i18n().setLanguage("en");
}

public String greeting() {
    return t("app.welcome", "Equipa");
}
```

Teste de integração sem UI com `FakeRenderer`:

```java
FakeRenderer renderer = new FakeRenderer();
KairoRuntime runtime = new KairoRuntime(renderer, RendererCapabilities.webDefault());
var parsed = new KairoXmlParser().parseDocument("routes.xml", routesXml);
runtime.mountRoutes(parsed, stylesheet, KairoTestHarness.phoneViewport());
assertThat(renderer.findById("tasksList")).isNotNull();
```

---

## Exercícios

1. Adiciona traduções PT e EN no projeto final usando `KairoI18n.addTranslations(...)` e valida a mudança instantânea no XML via `{t('...')}`.
2. Executa `kairo doctor`, `./gradlew test`, `kairo web` e verifica `/devtools` sem campos sensíveis expostos.

---

## Projeto Final da Academy — **Kairo TaskFlow**

Constrói e valida a aplicação completa especificada em [Projetos da Academy](../projects/README.md), reunindo:
- Login com validação e `navigate().replace(...)`
- Shell persistente (`TopBar`, `Slot`, `NavBar`) com 3 fragmentos
- Lista virtualizada de tarefas com `StableKey`
- Formulário com `FormController` + `sensitive="true"`
- Operações assíncronas com `FutureState<T>` + `OfflineSyncQueue`
- Suíte de testes automatizados com `KairoTestKit`.
