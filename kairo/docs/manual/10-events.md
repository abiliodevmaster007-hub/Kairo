# Capítulo 10 — Events

## O que é
O sistema de eventos do Kairo (`kairo-events`) modela todas as interações do utilizador (cliques, digitação, seleção, submissão, foco e scroll) através de classes tipadas independentes de Android ou DOM.

## Porque existe
Impede que `View.OnClickListener`, `TextWatcher` ou `Event` do browser contaminem o código da aplicação, mantendo a lógica portável e fácil de simular em testes unitários.

## Quando utilizar
Sempre que um botão, campo de entrada, checkbox, interruptor, cartão ou lista precisar de responder a ações do utilizador.

## Como utilizar

### Eventos suportados e assinaturas Java
| Evento XML | Disparo | Assinatura típica no método Java |
| :--- | :--- | :--- |
| `onClick` | Toque/clique (`Button`, `Card`, `Box`) | `public void save()` ou `public void open(String id)` |
| `onInput` | Cada tecla ou seleção (`Input`, `TextArea`, `Select`) | `public void onSearch(String value)` |
| `onChange` | Alteração de valor (`Input`, `Checkbox`, `Switch`, `Select`) | `public void onToggle(Object checked)` / `onEmail(String val)` |
| `onSubmit` | Tecla Enter ou submissão de `Form` | `public void onSubmit()` |
| `onFocus` | Ganho/perda de foco | `public void onFieldFocus()` |
| `onScroll` | Deslocamento em `Scroll` ou `List` | gerido automaticamente ou via handler |

### Como passar argumentos da UI para Java
Dentro de loops `<Item for="...">`, pode passar atributos do item diretamente na chamada:
```xml
<Button onClick="deleteTask(item.id)">Remover</Button>
```

## Exemplos práticos

```xml
<Column gap="10">
  <Input id="search" placeholder="Pesquisar..." value="{query}" onInput="onQueryChanged"/>
  <Switch id="darkSwitch" label="Modo escuro" checked="{darkMode}" onChange="onDarkModeChanged"/>
  <Button id="applyBtn" onClick="applyFilter">Aplicar</Button>
</Column>
```
```java
public void onQueryChanged(String value) {
    query = value == null ? "" : value;
}

public void onDarkModeChanged(Object value) {
    darkMode = value instanceof Boolean b ? b : Boolean.parseBoolean(String.valueOf(value));
}
```

## Erros comuns
- **Esperar que `onClick="meuMetodo()"` funcione de forma diferente de `onClick="meuMetodo"`:** para métodos sem argumentos, ambos funcionam, mas o padrão idiomático é `onClick="meuMetodo"`.
- **Assinar `onChange(boolean)` num XML que envia `Object` ou `String`:** aceitar `Object` (ou `String` em `Input`) torna o handler resiliente tanto em Android como Web.

## Limitações conhecidas
- Gestos avançados multi-toque (pinch-to-zoom, drag-and-drop arbitrário) não fazem parte da v1.
- Eventos propagam do alvo até à raiz seguindo a árvore virtual; não exponha lógica dependente de coordenadas de rato brutas fora do renderer.
