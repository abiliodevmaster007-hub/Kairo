# Kairo — Ecossistema de UI Declarativa Java-First

O **Kairo** é um framework modular de interfaces declarativas em **Java 17** onde constróis ecrãs e fluxos completos usando **XML + KCSS + Java** para **Android** e **Web** a partir de uma única base de código limpa e testável.

---

## Escolhe o Teu Caminho de Aprendizagem

> **Não sabes por onde começar?**
> - **Nunca usaste Kairo ou UI declarativa?** Começa pelo [Tutorial Iniciante](./docs/tutorials/beginner/first-counter-and-form.md) ou pela [Kairo Academy](./academy/README.md).
> - **Queres resolver um problema prático agora (Login, Listas, Navegação)?** Vai direto ao [Kairo Cookbook](./docs/cookbook/README.md).
> - **Queres dominar todas as funcionalidades em profundidade?** Lê o [Kairo Developer Manual](./docs/manual/README.md) (30 capítulos).
> - **Queres contribuir para o próprio framework Kairo?** Consulta o [Kairo Contributor Manual](./docs/architecture/README.md).

---

## Mapa da Documentação

| Recurso | Finalidade | Público | Onde está |
|---|---|---|---|
| **Kairo Developer Manual** | Ensinar todas as funcionalidades em 30 capítulos progressivos | Desenvolvedores de apps | [docs/manual/](./docs/manual/README.md) |
| **Kairo Cookbook** | Receitas completas (XML + KCSS + Java) para problemas reais | Desenvolvedores de apps | [docs/cookbook/](./docs/cookbook/README.md) |
| **Kairo Academy** | 10 cursos progressivos com videoaulas, exercícios e projeto final | Iniciantes e devs | [academy/](./academy/README.md) |
| **Tutoriais Passo a Passo** | Percursos guiados de nível Iniciante, Intermédio e Avançado | Todos | [docs/tutorials/](./docs/tutorials/README.md) |
| **API Reference** | Contratos públicos de Widgets, Anotações, State e Runtime | Desenvolvedores de apps | [docs/api/](./docs/api/README.md) |
| **Exemplos Oficiais** | Guia das apps `examples/login-slice` e `examples/gallery` | Todos | [docs/examples/](./docs/examples/README.md) |
| **Kairo Contributor Manual** | Arquitetura interna, rendering, reatividade, ADRs e módulos | Contribuidores do core | [docs/architecture/](./docs/architecture/README.md) |

---

## Arranque Rápido

```bash
# 1. Validar ambiente e executar todos os testes na JVM
./gradlew :tests:architecture-tests:test
./gradlew test

# 2. Correr o exemplo principal no browser com Hot Reload e DevTools
./gradlew :tools:kairo-cli:run --args="web --dir examples/login-slice/src/main/res/kairo --port 8080"
# App:      http://localhost:8080/
# DevTools: http://localhost:8080/devtools

# 3. Iterar em XML e KCSS ao vivo num emulador/dispositivo Android (debug build via adb reverse)
./gradlew :tools:kairo-cli:run --args="android-dev --dir packaging/kairo-android-apk"
```

---

## Arquitetura Modular em Resumo

- **Núcleo neutro (sem imports Android/Web):** `kairo-annotations`, `kairo-core`, `kairo-ir`, `kairo-xml`, `kairo-css-parser`, `kairo-style`, `kairo-layout`, `kairo-state`, `kairo-events`, `kairo-lifecycle`, `kairo-async`, `kairo-resources`, `kairo-navigation`, `kairo-components-*`, `kairo-runtime`, `kairo-inspector`, `kairo-testkit`.
- **Fronteira de Plataforma:** `kairo-renderer-android` + `kairo-platform-android` (Android Views/Canvas + JNI C++17) e `kairo-renderer-web` + `kairo-platform-web` (Web + WebSocket DevTools).
- **Documentação técnica histórica do projeto:** [Plano em 12 Etapas](docs/12_ETAPAS.md) · [Diário das Etapas](docs/DIARIO_ETAPAS.md) · [Contratos v1](docs/COMPONENTES_CONTRATOS_v1.md).
