# Capítulo 16 — Lists

## O que é
As listas declarativas (`<List>` com `<Item for="..." key="...">`) renderizam coleções dinâmicas de dados com reconciliação `O(1)` por chave estável e **virtualização automática por janela visível** (`ListWindow` / `VirtualListWindow`).

## Porque existe
Criar milhares de nós nativos Android ou DOM de uma só vez esgotaria a memória e causaria engasgos no scroll. O `<List>` do Kairo materializa apenas os itens dentro do *viewport* mais uma margem (`overscan`), reciclando vistas/elementos enquanto o utilizador faz scroll.

## Quando utilizar
Em catálogos de produtos, tabelas, listas de tarefas, feeds de atividade ou qualquer lista com dimensão dinâmica ou grande (até 10.000+ elementos).

## Como utilizar

### Estrutura XML
```xml
<List id="tasksList"
      class="tasks-list"
      items="{tasks}"
      key="id"
      estimatedItemHeight="56"
      overscan="2"
      emptyMessage="Sem tarefas por agora">
  <Item for="{tasks}" key="{item.id}">
    <Card class="task-card">
      <Row class="task-row" align="center" gap="10">
        <Checkbox checked="{item.done}" onChange="toggleTask(item.id)"/>
        <Text value="{item.title}"/>
        <Button onClick="deleteTask(item.id)">Apagar</Button>
      </Row>
    </Card>
  </Item>
</List>
```

### Variáveis locais do `<Item>`
Dentro de `<Item for="...">`:
- `{item}` representa o elemento atual da coleção.
- `{index}` representa o índice inteiro base 0 desse elemento na lista completa.

## Exemplos práticos
No Java (`KairoScreen`), altere normalmente a lista anotada com `@UIState` (ou `ObservableList<T>`):
```java
@UIState
List<TaskItem> tasks = new ArrayList<>();

public void addTask(String title) {
    tasks.add(0, new TaskItem(UUID.randomUUID().toString(), title, false));
}
```
Com `estimatedItemHeight="56"` e `overscan="2"`, numa lista de 10.000 itens, o renderer mantém tipicamente apenas cerca de 15–25 nós montados na memória durante todo o scroll.

## Erros comuns
- **Omitir ou usar índices como `key` quando a lista permite inserções/eliminações/reordenações:** se usar `{index}` como chave, remover o primeiro item baralha estados internos como checkboxes ou inputs. Use sempre um ID estável único (`key="{item.id}"`).
- **Não definir `height` (ou `height: fill; grow: 1;`) no `<List>`:** o `List` precisa de altura restrita para calcular a janela visível de virtualização.

## Limitações conhecidas
- Na v1, a altura virtualizada assume altura uniforme estimada (`estimatedItemHeight`, padrão automático quando omitido). Alturas variáveis heterogéneas extremas devem configurar um valor próximo da altura média dos cartões.
