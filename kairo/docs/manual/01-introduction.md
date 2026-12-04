# Capítulo 01 — Introduction

## O que é
O **Kairo** é um framework de interface gráfica declarativa desenhado especificamente para **Java 17+**. Separa de forma clara a estrutura da interface (**XML**), o aspeto visual (**Kairo CSS / `.kcss`**) e a lógica de negócio (**Java**), permitindo executar o mesmo código em **Android nativo** e na **Web**.

## Porque existe
No ecossistema Java tradicional, construir interfaces modernas obrigava frequentemente a escolher entre:
- APIs imperativas verbosas (`findViewById`, mutação manual de vistas, gestão propensa a fugas de memória de *listeners*);
- ou mudar completamente de linguagem (como Kotlin/Compose ou TypeScript/React).

O Kairo resolve este problema permitindo escrever UI declarativa moderna mantendo a equipa em Java puro, com garantias formais de segurança e isolamento da plataforma Android.

## Quando utilizar
- **Excelente escolha para:** aplicações Android em Java, protótipos multiplataforma Android + Web com código único, sistemas empresariais que valorizam validação estática em tempo de parse, segurança de recursos e testabilidade rápida na JVM sem emulador.
- **Evitar quando:** precisa de jogos 3D (OpenGL/Vulkan direto) ou funcionalidades proprietárias iOS/Desktop em produção na v1.

## Como utilizar (Os 3 ficheiros fundamentais)

Se vem de **Java**, pense no XML como o *layout* que lê os seus métodos e campos Java.  
Se vem de **XML/Web**, pense na classe Java como o controlador de estado que fornece valores e reage aos cliques.

### 1. Estrutura (`hello.xml`)
```xml
<Screen id="hello" target="com.exemplo.HelloView" class="page">
  <Column class="card">
    <Text id="greeting" class="title" value="{message}"/>
    <Button id="btn" class="primary" onClick="changeMessage">Mudar Texto</Button>
  </Column>
</Screen>
```

### 2. Estilo (`app.kcss`)
```css
Theme {
  color.primary: #4F46E5;
  color.surface: #09090B;
  color.text: #F4F4F5;
}

Screen.page {
  background: token(color.surface);
  padding: 24px;
}

.title {
  color: token(color.text);
  font-size: 20px;
  font-weight: 700;
}

Button.primary {
  background: token(color.primary);
  color: #FFFFFF;
  border-radius: 10px;
  padding: 10px 16px;
}
```

### 3. Lógica (`HelloView.java`)
```java
package com.exemplo;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

public final class HelloView extends KairoScreen {
    @UIState
    String message = "Olá, Kairo!";

    public void changeMessage() {
        message = "Interface atualizada automaticamente!";
    }
}
```

## Erros comuns
- **Procurar elementos na árvore para os alterar manualmente:** no Kairo nunca chama `label.setText(...)`. Altere o campo `@UIState` (`message = ...`) e o runtime atualiza apenas o nó afetado.
- **Usar JavaScript ou código Java arbitrário nas chaves `{...}`:** expressões como `{message.length()}` ou `{new Date()}` são bloqueadas por segurança (`EXPR_UNSAFE`). Use métodos públicos simples na classe Java.

## Limitações conhecidas
- Na versão v1, os alvos oficiais de produção são **Android (API 26+)** e **Kairo Web**. Desktop Skia e iOS estão fora do escopo da v1.
- Não existe `eval()` dinâmico em runtime nem reflexão arbitrária sobre classes não registadas.
