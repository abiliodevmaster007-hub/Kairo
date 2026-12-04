# Receita: Como Criar uma Lista Dinâmica e Eficiente

**Objetivo:** Renderizar uma lista dinâmica com criação, alternância de estado (concluído/pendente), filtragem e remoção de itens sem reconstruir toda a árvore visual.

---

## 1. Estrutura XML (`src/main/res/kairo/tasks.xml`)

```xml
<Screen id="tasksScreen" target="com.exemplo.app.TasksScreen" class="tasks-page">
  <Column class="tasks-shell" gap="12" padding="16">
    <Text class="tasks-header" value="{summaryText}"/>

    <Row class="tasks-input-bar" gap="8" align="center">
      <Input id="newTaskInput"
             class="task-input"
             placeholder="Nova tarefa..."
             value="{draftTitle}"
             onChange="onDraftChanged"
             onSubmit="addTask"/>
      <Button id="addTaskBtn"
              class="btn-add"
              enabled="{canAddTask}"
              onClick="addTask">Adicionar</Button>
    </Row>

    <Row class="filter-bar" gap="8">
      <Button variant="{filterMode == 'ALL' ? 'primary' : 'secondary'}" onClick="setFilter('ALL')">Todas</Button>
      <Button variant="{filterMode == 'OPEN' ? 'primary' : 'secondary'}" onClick="setFilter('OPEN')">Pendentes</Button>
      <Button variant="{filterMode == 'DONE' ? 'primary' : 'secondary'}" onClick="setFilter('DONE')">Concluídas</Button>
    </Row>

    <List id="tasksList"
          class="tasks-list"
          items="{visibleTasks}"
          key="id"
          virtualized="true"
          estimatedItemHeight="64"
          overscan="4"
          emptyMessage="Nenhuma tarefa encontrada.">
      <Item for="{visibleTasks}" key="{item.id}">
        <Card class="task-card" elevation="1" padding="12">
          <Row class="task-row" gap="10" align="center">
            <Checkbox checked="{item.done}" onChange="toggleTask(item.id)"/>
            <Text class="task-title" value="{item.title}"/>
            <Button class="btn-remove" onClick="deleteTask(item.id)">Remover</Button>
          </Row>
        </Card>
      </Item>
    </List>
  </Column>
</Screen>
```

---

## 2. Estilização KCSS (`src/main/res/kairo/tasks.css`)

```css
Theme {
  color.bg: #F1F5F9;
  color.surface: #FFFFFF;
  color.primary: #2563EB;
  color.danger: #DC2626;
  radius.card: 10px;
}

.tasks-page {
  background-color: token(color.bg);
}

.tasks-header {
  font-size: 20px;
  font-weight: 700;
}

.tasks-list {
  gap: 8px;
}

.task-card {
  background-color: token(color.surface);
  border-radius: token(radius.card);
}

.btn-add {
  background-color: token(color.primary);
  color: #FFFFFF;
  border-radius: 8px;
  padding: 10px;
}

.btn-remove {
  color: token(color.danger);
}
```

---

## 3. Controller Java (`src/main/java/com/exemplo/app/TasksScreen.java`)

```java
package com.exemplo.app;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

import java.util.ArrayList;
import java.util.List;

public final class TasksScreen extends KairoScreen {

    public record TaskItem(String id, String title, boolean done) {
        public TaskItem toggle() {
            return new TaskItem(id, title, !done);
        }
    }

    @UIState
    String draftTitle = "";

    @UIState
    String filterMode = "ALL";

    @UIState
    List<TaskItem> items = new ArrayList<>();

    private int nextId = 4;

    public TasksScreen() {
        items.add(new TaskItem("1", "Configurar projeto Kairo", true));
        items.add(new TaskItem("2", "Criar primeira receita do Cookbook", false));
        items.add(new TaskItem("3", "Testar virtualização com chaves estáveis", false));
    }

    public List<TaskItem> visibleTasks() {
        return switch (filterMode) {
            case "OPEN" -> items.stream().filter(t -> !t.done()).toList();
            case "DONE" -> items.stream().filter(TaskItem::done).toList();
            default -> List.copyOf(items);
        };
    }

    public String summaryText() {
        long done = items.stream().filter(TaskItem::done).count();
        return "Tarefas: " + done + " de " + items.size() + " concluídas";
    }

    public boolean canAddTask() {
        return !draftTitle.isBlank();
    }

    public void onDraftChanged(String value) {
        draftTitle = value == null ? "" : value;
    }

    public void setFilter(String mode) {
        filterMode = mode == null ? "ALL" : mode;
    }

    public void addTask() {
        if (draftTitle.isBlank()) {
            return;
        }
        items.add(0, new TaskItem(String.valueOf(nextId++), draftTitle.trim(), false));
        draftTitle = "";
    }

    public void toggleTask(String id) {
        for (int i = 0; i < items.size(); i++) {
            TaskItem current = items.get(i);
            if (current.id().equals(id)) {
                items.set(i, current.toggle());
                return;
            }
        }
    }

    public void deleteTask(String id) {
        items.removeIf(t -> t.id().equals(id));
    }
}
```

---

## 4. Como funciona a reconciliação por `key`

1. **`key="id"` no `<List>` e `key="{item.id}"` no `<Item>`**: O algoritmo `KairoListDiff` compara a lista anterior e a próxima usando `StableKey`. Quando inserimos no início (`items.add(0, ...)`), o Kairo emite apenas um `Insert` no índice 0 e reutiliza os nós existentes via `Move`, sem destruir o estado dos restantes cartões.
2. **Virtualização (`virtualized="true"`)**: Para listas com milhares de registos, apenas a janela visível (`estimatedItemHeight` + `overscan`) é materializada para o renderer Web/Android.
3. **Imutabilidade dos itens (`record TaskItem`)**: Criar uma nova instância via `current.toggle()` garante que `Objects.equals(prevItem, nextItem)` deteta exatamente o item alterado e emite um `Update` cirúrgico.

---

## 5. Erros comuns a evitar

| Erro comum | Consequência | Solução |
|---|---|---|
| Usar o índice do loop ou texto mutável como `key` | Estado errado aplicado ao item errado após reordenar/remover; colisões se houver títulos iguais | Usa sempre um identificador único e imutável (`item.id`). |
| Duas linhas com a mesma chave `id` | `KairoListDiff` devolve `DuplicateKeyError` para proteger a integridade da UI | Garante unicidade dos IDs antes de adicionar à lista. |
| Esquecer `estimatedItemHeight` em listas altas | Cálculo inicial de janela menos preciso antes da primeira medição | Define um valor próximo da altura média em `dp`/`px`. |
| Mutar um campo interno do item sem substituir o objeto na lista | `Objects.equals` pode considerar os itens iguais se `equals()` não comparar o campo alterado | Usa `record` imutável e `items.set(i, updated)`. |
