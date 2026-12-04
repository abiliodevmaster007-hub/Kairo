# Capítulo 12 — Java Integration

## O que é
A ponte declarativa entre XML e Java: como o Kairo liga atributos XML (`value="{nome}"`, `onClick="salvar"`) a campos, getters e métodos da sua classe Java sem exigir geração manual de boilerplate.

## Porque existe
Se o desenvolvedor precisasse de registar manualmente centenas de `Map.of(...)` e `findViewById(...)`, perderia toda a produtividade da UI declarativa. O Kairo faz a ligação segura através do `UIModelIntrospector` e valida as assinaturas antes de renderizar.

## Quando utilizar
Em todas as Views da aplicação; compreender estas regras evita erros silenciosos de ligação.

## Como utilizar

No XML, aponte o elemento raiz (`Screen` ou `Fragment`) para a classe Java através de `target`:
```xml
<Screen id="home" target="com.exemplo.HomeView">
  <Text value="{welcomeText}"/>
  <Button enabled="{canContinue}" onClick="continueFlow">Continuar</Button>
</Screen>
```

No Java, o Kairo resolve automaticamente:
1. **Campos `@UIState`** (ex: `welcomeText`, `loading`, `items`).
2. **Campos públicos reativos** (`State<T>`, `Derived<T>`, `ObservableList<T>`).
3. **Getters e métodos computados sem parâmetros com retorno** (ex: `public boolean canContinue()` pode ser ligado como `{canContinue}`).
4. **Métodos de ação públicos** (`public void continueFlow()` ou com parâmetros passados pelo XML).

### Dica para quem vem só de XML/Web
Não precisa de interfaces especiais nem anotações complexas nos métodos de ação: basta criar um `public void nomeDaAcao() { ... }` na classe Java indicada no atributo `target` do XML.

## Exemplos práticos
```java
package com.exemplo;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

public final class HomeView extends KairoScreen {
    @UIState
    String userName = "Ana";

    @UIState
    boolean acceptedTerms = false;

    public String welcomeText() {
        return "Bem-vinda, " + userName;
    }

    public boolean canContinue() {
        return acceptedTerms;
    }

    public void continueFlow() {
        navigate().to("dashboard");
    }
}
```

## Erros comuns
- **Classe declarada em `target` sem construtor público/sem argumentos (`NoSuchMethodException`):** quando o `Router` instancia a vista a partir do XML, exige um construtor de zero argumentos (`public HomeView() {}` implícito ou explícito).
- **Métodos `private` chamados pelo XML:** métodos `private` não podem ser invocados por ações declarativas (`ActionMetadata.Issue.PRIVATE`). Torne os handlers `public` (ou package-private se aplicável conforme regras de módulo).
- **Sobrecarga ambígua (`overloading`) de handlers com o mesmo nome:** evite criar dois métodos `save()` e `save(String)` na mesma View; dê nomes distintos (`saveAll` / `saveItem`).

## Limitações conhecidas
- Classes alvo referenciadas em `target="..."` precisam de ser visíveis ao `ClassLoader` da aplicação e não podem ser classes anónimas ou internas não-estáticas sem construtor vazio.
