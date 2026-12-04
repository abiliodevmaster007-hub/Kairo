# Curso 01 — Introduction to Kairo

**Público-alvo:** Iniciantes em UI declarativa, programadores Java sem experiência prévia em XML de UI, ou autores Web/XML novos em Java.

---

## Videoaulas

1. **Aula 1.1 — Porque existe o Kairo** (10 min): Separação limpa entre estrutura (XML), aparência (KCSS) e comportamento (Java).
2. **Aula 1.2 — Uma base de código, múltiplos destinos** (12 min): Como a Virtual UI Tree e o `Renderer` abstraem Android e Web sem expor APIs nativas à app.
3. **Aula 1.3 — Visão geral do ecossistema de aprendizagem** (8 min): Quando usar o Manual, o Cookbook, a API Reference e a Academy.

---

## Exemplo Prático — O "Triângulo Kairo" mínimo

```xml
<!-- Estrutura: welcome.xml -->
<Screen id="welcome" target="com.academy.WelcomeScreen" class="welcome-page">
  <Column gap="12" padding="24">
    <Text class="title" value="{headline}"/>
    <Button onClick="greet">Dizer Olá</Button>
  </Column>
</Screen>
```

```css
/* Aparência: welcome.css */
.welcome-page { background-color: #F8FAFC; }
.title { font-size: 24px; font-weight: 700; color: #0F172A; }
```

```java
// Comportamento: WelcomeScreen.java
package com.academy;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

public final class WelcomeScreen extends KairoScreen {
    @UIState
    String headline = "Bem-vindo à Kairo Academy";

    public void greet() {
        headline = "Olá! O teu primeiro evento Kairo funcionou.";
    }
}
```

---

## Exercícios

1. Identifica nos 3 ficheiros acima qual deles define **layout**, qual define **cor/tipografia** e qual define **estado/evento**.
2. Altera o texto inicial de `headline` e adiciona um segundo `<Button>` que repõe a mensagem original.

---

## Mini-Projeto do Módulo

Cria um ecrã de apresentação pessoal ("Cartão de Visita Interativo") com nome, função e um botão que alterna entre "Disponível para projetos" e "Em foco".

## Ligação ao Projeto Final

Prepara os alicerces conceituais para a **Kairo TaskFlow**, a aplicação completa de gestão de tarefas e notas que construirás até ao Curso 10.
