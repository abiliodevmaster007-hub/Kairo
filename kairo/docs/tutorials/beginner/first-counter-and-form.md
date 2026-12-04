# Tutorial Iniciante: O Teu Primeiro Contador e Formulário no Kairo

Neste tutorial vais criar a tua primeira aplicação Kairo do zero. Mesmo que nunca tenhas usado XML com Java, vais entender cada peça à medida que a construímos.

---

## Passo 1 — Criar e verificar o projeto

Executa o CLI do Kairo para gerar a estrutura base e confirmar o ambiente:

```bash
kairo create primeiro-app
cd primeiro-app
kairo doctor
```

O comando cria a separação clássica do Kairo:
- `src/main/res/kairo/` — Ficheiros visuais (`.xml` e `.css`).
- `src/main/java/` — Lógica da aplicação (`.java`).
- `src/test/java/` — Testes automatizados.

---

## Passo 2 — Descrever o ecrã em XML (`src/main/res/kairo/home.xml`)

No Kairo, o XML responde à pergunta **"o que aparece no ecrã e em que ordem?"**.

```xml
<Screen id="homeScreen" target="com.exemplo.app.HomeScreen" class="page">
  <Column class="card" gap="14" padding="20">
    <Text class="heading" value="Olá, Kairo!"/>
    <Text id="counterLabel" class="counter" value="{counterLabel}"/>

    <Row gap="10" align="center">
      <Button id="btnMinus" variant="secondary" onClick="decrement">-1</Button>
      <Button id="btnPlus" onClick="increment">+1</Button>
      <Button id="btnReset" variant="secondary" onClick="reset">Zerar</Button>
    </Row>

    <Divider/>

    <Input id="nameField"
           label="O teu nome"
           placeholder="Escreve o teu nome"
           value="{visitorName}"
           onChange="onNameChanged"/>

    <Text class="greeting" if="{visitorName != ''}" value="{personalGreeting}"/>
  </Column>
</Screen>
```

### Para quem vem apenas do Java:
- `<Screen target="com.exemplo.app.HomeScreen">` diz ao Kairo qual classe Java controla este XML.
- `{counterLabel}` e `{visitorName}` lêem diretamente métodos públicos ou campos `@UIState` dessa classe Java.
- `onClick="increment"` chama o método `public void increment()` quando o utilizador toca no botão.

### Para quem vem apenas do XML/HTML:
- `<Column>` empilha elementos na vertical; `<Row>` coloca-os lado a lado.
- `if="{visitorName != ''}"` decide se o nó `<Text>` entra na árvore ou desaparece.

---

## Passo 3 — Adicionar estilo em KCSS (`src/main/res/kairo/home.css`)

O KCSS (`.css` no Kairo) responde à pergunta **"como isto parece visualmente?"**, com tokens nativos que funcionam em Android e Web.

```css
Theme {
  color.bg: #F3F6FA;
  color.surface: #FFFFFF;
  color.primary: #2563EB;
  color.text: #0F172A;
}

.page {
  background-color: token(color.bg);
  padding: 24px;
}

.card {
  background-color: token(color.surface);
  border-radius: 12px;
}

.heading {
  font-size: 24px;
  font-weight: 700;
  color: token(color.text);
}

.counter {
  font-size: 18px;
  color: token(color.primary);
  font-weight: 600;
}

.greeting {
  font-size: 15px;
  color: #0F766E;
}
```

---

## Passo 4 — Criar o Controller Java (`src/main/java/com/exemplo/app/HomeScreen.java`)

```java
package com.exemplo.app;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

public final class HomeScreen extends KairoScreen {

    @UIState
    int count = 0;

    @UIState
    String visitorName = "";

    public String counterLabel() {
        return "Valor atual: " + count;
    }

    public String personalGreeting() {
        return "Bem-vindo ao Kairo, " + visitorName.trim() + "!";
    }

    public void increment() {
        count++;
    }

    public void decrement() {
        if (count > 0) {
            count--;
        }
    }

    public void reset() {
        count = 0;
    }

    public void onNameChanged(String nextValue) {
        visitorName = nextValue == null ? "" : nextValue;
    }
}
```

Repara no quanto é limpo:
1. Não precisas de atualizar manualmente o texto no ecrã (`setText(...)`).
2. Sempre que mudas `count` ou `visitorName`, o Kairo reavalia `{counterLabel}` e `{personalGreeting}` automaticamente porque ambos os campos têm `@UIState`.

---

## Passo 5 — Executar no Browser com Hot Reload

```bash
kairo web --dir src/main/res/kairo --port 8080
```

Abre:
- `http://localhost:8080/` para testar os botões e o input.
- `http://localhost:8080/devtools` noutra aba para veres `count` e `visitorName` a mudar em tempo real a cada clique.

---

## Próximo Passo

Avança para o [Tutorial Intermédio: Shell com Vários Ecrãs e Listas](../intermediate/multi-screen-shell-and-lists.md).
