# Curso 02 — Creating Your First Application

**Objetivo:** Instalar/usar o Kairo CLI, gerar um projeto válido, validar dependências com `kairo doctor` e correr a aplicação ao vivo no browser.

---

## Videoaulas

1. **Aula 2.1 — Anatomia do `kairo create`** (10 min): `src/main/res/kairo/`, código Java, `build.gradle.kts` e testes.
2. **Aula 2.2 — Diagnóstico com `kairo doctor` e `kairo inspect`** (10 min): Identificar erros de ambiente e validar rotas/componentes antes de correr.
3. **Aula 2.3 — Hot Reload em `kairo web` e inspeção em `/devtools`** (15 min): Iterar UI sem reiniciar o servidor.

---

## Exemplo Prático

```bash
kairo create academy-starter
cd academy-starter
kairo doctor
kairo web --dir src/main/res/kairo --port 8080
```

Ecrã inicial mínimo em `src/main/res/kairo/index.xml`:

```xml
<Screen id="starterScreen" target="com.academy.StarterScreen" class="starter">
  <Column gap="12" padding="20">
    <Text class="heading" value="Projeto Ativo"/>
    <Text value="{statusText}"/>
    <Button onClick="checkIn">Registar Check-in</Button>
  </Column>
</Screen>
```

```java
package com.academy;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

public final class StarterScreen extends KairoScreen {
    @UIState
    int checkIns = 0;

    public String statusText() {
        return "Check-ins realizados hoje: " + checkIns;
    }

    public void checkIn() {
        checkIns++;
    }
}
```

---

## Exercícios

1. Executa `kairo web` e altera o valor de `padding="20"` para `padding="32"` no XML com a aba do browser aberta.
2. Abre `http://localhost:8080/devtools` e observa `checkIns` a aumentar em tempo real a cada clique.

---

## Mini-Projeto do Módulo

**Contador de Pomodoros Simples**: Um ecrã com contagem de sessões concluídas, botão `+1 Sessão` e botão `Reiniciar Dia`.

## Ligação ao Projeto Final

Estabelece a estrutura de projeto `taskflow-app/` que receberá novos ecrãs, estilos e estado nos próximos cursos.
