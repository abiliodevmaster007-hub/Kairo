package dev.kairo.examples.login;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

public final class TasksScreen extends KairoScreen {

    public static final class TaskItem {
        private final String id;
        private final String title;
        private final boolean done;

        public TaskItem(String id, String title, boolean done) {
            this.id = id;
            this.title = title;
            this.done = done;
        }

        public String id() { return id; }
        public String title() { return title; }
        public boolean done() { return done; }

        public TaskItem withDone(boolean nextDone) {
            return new TaskItem(id, title, nextDone);
        }
    }

    @UIState
    String taskInputText = "";

    @UIState
    String statusText = "2 tarefas registadas";

    @UIState
    List<TaskItem> tasks = new ArrayList<>();

    public TasksScreen() {
        tasks.add(new TaskItem("1", "Validar arquitetura neutra", true));
        tasks.add(new TaskItem("2", "Testar componentes de navegação", false));
    }

    public void onTaskInputChanged(String text) {
        taskInputText = text == null ? "" : text;
    }

    public void addTask() {
        if (!taskInputText.isBlank()) {
            String newId = String.valueOf(System.currentTimeMillis());
            tasks.add(new TaskItem(newId, taskInputText.trim(), false));
            taskInputText = "";
            statusText = tasks.size() + " tarefas registadas";
        }
    }

    public void toggleTask() {
        // Toggle the first pending task for test interaction
        if (!tasks.isEmpty()) {
            TaskItem first = tasks.get(0);
            tasks.set(0, first.withDone(!first.done()));
        }
    }

    public void deleteTask() {
        if (!tasks.isEmpty()) {
            tasks.remove(tasks.size() - 1);
            statusText = tasks.size() + " tarefas registadas";
        }
    }

    public void clearAll() {
        tasks.clear();
        statusText = "0 tarefas registadas";
    }

    public void goBack() {
        navigate().back();
    }
}
