# Capítulo 14 — UIExpose

## O que é
Um conjunto pequeno e explícito de anotações (`@UIState`, `@Stateless`, `@UIExpose`, `@UIAction` e `@Id`) em `kairo-annotations` que controla exatamente o que é visível para o XML, rastreado pelo runtime e exposto ao Inspetor.

## Porque existe
Expor automaticamente todos os campos privados de uma classe quebraria encapsulamento e desperdiçaria memória a monitorizar dependências que não são visuais (como loggers, tokens de cancelamento ou repositórios). Ao mesmo tempo, usar nomes explícitos evita reflexão cega perigosa.

## Quando utilizar
- **`@UIState`**: campos que pertencem ao estado visual da interface.
- **`@Stateless`**: campos públicos ou protegidos que **nunca** devem acionar recomputações.
- **`@UIExpose`**: expor explicitamente um campo privado específico (com alias opcional) sem o tornar `public` em Java.
- **`@UIAction`**: documentar/anotar explicitamente um método como ação invocável pelo XML (excluindo-o da lista de propriedades computadas).

## Como utilizar

```java
package com.exemplo;

import dev.kairo.annotations.Stateless;
import dev.kairo.annotations.UIAction;
import dev.kairo.annotations.UIExpose;
import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

public final class InvoiceView extends KairoScreen {

    @UIState
    double subtotal = 150.0;

    @UIExpose(alias = "taxLabel")
    private final String taxDescription = "IVA 23%";

    @Stateless
    public int internalAuditCounter = 0;

    @UIAction
    public void recalculate() {
        internalAuditCounter++;
        subtotal += 10.0;
    }
}
```

## Exemplos práticos
Se quiser evitar que um getter auxiliar sem parâmetros seja tratado como ação ou vice-versa:
- Métodos `public String formattedTotal()` sem `@UIAction` ficam acessíveis como `{formattedTotal}`.
- Métodos marcados com `@UIAction` são registados apenas como handlers de eventos, mesmo que devolvam um valor.

## Erros comuns
- **Colocar `@UIState` e `@Stateless` no mesmo campo:** é uma contradição semântica; o `UIModelIntrospector` regista um erro de validação explícito (`cannot declare both @UIState and @Stateless`).
- **Anotar um `State<T>` com `@UIState` e esperar reatribuição de campo:** campos `State<T>` já são reativos por si só; nunca reatribua o objeto `State`, atualize o valor com `.set(...)`.

## Limitações conhecidas
- `@UIExpose` em métodos ou campos requer que o pacote/módulo permita acesso em runtime quando executado em JVMs modulares estritas (ou mantenha membros acessíveis na mesma hierarquia).
