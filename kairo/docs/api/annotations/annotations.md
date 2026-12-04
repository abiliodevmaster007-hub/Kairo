# API Reference: Anotações Declarativas (`kairo-annotations`)

Pacote: `dev.kairo.annotations`

As anotações do Kairo eliminam boilerplate de getters/setters manuais e ligam campos e métodos Java diretamente à árvore XML de forma segura (sem reflexão arbitrária sobre tipos privados ou não autorizados).

---

## `@UIState`

- **Alvo:** Campo (`ElementType.FIELD`)
- **Retenção:** `RUNTIME`
- **Finalidade:** Marca um campo de um `KairoScreen` ou `KairoView<S>` como estado reativo gerido automaticamente pelo `KairoRuntime`.

```java
@UIState
String email = "";

@UIState
List<TaskItem> tasks = new ArrayList<>();
```

**Comportamento:**
- Reatribuições ao campo ou mutações observadas durante ações de UI ou `setState(...)` disparam apenas os bindings que dependem desse campo.
- Visível no painel `/devtools` (exceto quando associado a contexto sensível).

---

## `@Stateless`

- **Alvo:** Campo (`ElementType.FIELD`)
- **Retenção:** `RUNTIME`
- **Finalidade:** Marca um campo ou dependência estática (ex.: logger, formatter, repositório) que **não** participa na reatividade e é excluído do rastreamento de estado e do inspetor de estado mutável.

```java
@Stateless
final DateTimeFormatter formatter = DateTimeFormatter.ISO_LOCAL_DATE;
```

---

## `@UIExpose`

- **Alvo:** Campo ou Método (`ElementType.FIELD`, `ElementType.METHOD`)
- **Retenção:** `RUNTIME`
- **Parâmetro:** `String alias() default ""`
- **Finalidade:** Expõe explicitamente um atributo ou método para o avaliador seguro de expressões XML, opcionalmente com um nome alternativo (`alias`).

```java
@UIExpose(alias = "displayName")
public String formatFullName() {
    return firstName + " " + lastName;
}
```

Uso no XML:
```xml
<Text value="{displayName}"/>
```

---

## `@UIAction`

- **Alvo:** Método (`ElementType.METHOD`)
- **Retenção:** `RUNTIME`
- **Parâmetro:** `String value() default ""`
- **Finalidade:** Marca explicitamente um método Java como ação invocável por atributos de evento XML (`onClick`, `onChange`, `onSubmit`, etc.). Permite definir um alias quando `value` é preenchido.

```java
@UIAction("saveProfile")
public void onSaveClicked() {
    // ação invocável por onClick="saveProfile"
}
```

---

## `@UIComponent`

- **Alvo:** Classe (`ElementType.TYPE`)
- **Retenção:** `RUNTIME`
- **Parâmetro:** `String tag()` (obrigatório)
- **Finalidade:** Declara uma tag XML customizada reutilizável associada a um componente ou controlador Java.

```java
@UIComponent(tag = "UserBadge")
public final class UserBadgeComponent {
    // lógica do componente
}
```

---

## `@Id`

- **Alvo:** Campo ou Parâmetro (`ElementType.FIELD`, `ElementType.PARAMETER`)
- **Retenção:** `RUNTIME`
- **Parâmetro:** `String value()` (obrigatório)
- **Finalidade:** Liga um identificador lógico (`id="..."` no XML) a um campo ou parâmetro tipado.

```java
@Id("submitBtn")
ButtonHandle submitButton;
```

---

## Regras de Segurança na Introspeção

O `DeclarativeModelValidator` e o `UIModelIntrospector`:
1. Nunca permitem invocação de métodos arbitrários de `java.lang.Runtime`, reflexão ou I/O a partir de expressões XML.
2. Só resolvem identificadores públicos do modelo/`KairoScreen` ou membros explicitamente anotados (`@UIState`, `@UIExpose`, `@UIAction`).
