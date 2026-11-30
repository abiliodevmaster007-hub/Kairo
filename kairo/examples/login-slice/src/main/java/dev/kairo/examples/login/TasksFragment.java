package dev.kairo.examples.login;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

import java.util.ArrayList;
import java.util.List;

/**
 * Completely isolated Fragment controller for dynamic Tasks list management.
 */
public final class TasksFragment extends KairoScreen {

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
    String statusText = "Itens (4) · 2 concluídas";

    @UIState
    List<TaskItem> tasks = new ArrayList<>();

    private int nextTaskId = 5;

    public TasksFragment() {
        tasks.add(new TaskItem("1", "Validar arquitetura neutra (Zero platform imports)", true));
        tasks.add(new TaskItem("2", "Testar TopBar, Drawer, NavBar e FAB em runtime", true));
        tasks.add(new TaskItem("3", "Verificar reconciliação de List com StableKey", false));
        tasks.add(new TaskItem("4", "Empacotar APK Android via Kairo CLI", false));
    }

    public void onTaskInputChanged(String text) {
        taskInputText = text == null ? "" : text;
    }

    public void addTask() {
        if (!taskInputText.isBlank()) {
            String newId = String.valueOf(nextTaskId++);
            tasks.add(0, new TaskItem(newId, taskInputText.trim(), false));
            taskInputText = "";
            updateStatus();
        }
    }

    public void toggleTask(String id) {
        for (int i = 0; i < tasks.size(); i++) {
            TaskItem item = tasks.get(i);
            if (item.id().equals(id)) {
                tasks.set(i, item.withDone(!item.done()));
                updateStatus();
                return;
            }
        }
    }

    public void deleteTask(String id) {
        for (int i = 0; i < tasks.size(); i++) {
            if (tasks.get(i).id().equals(id)) {
                tasks.remove(i);
                updateStatus();
                return;
            }
        }
    }

    public void clearAll() {
        tasks.clear();
        updateStatus();
    }

    private void updateStatus() {
        int doneCount = 0;
        for (int i = 0; i < tasks.size(); i++) {
            if (tasks.get(i).done()) {
                doneCount++;
            }
        }
        statusText = "Itens (" + tasks.size() + ") · " + doneCount + " concluída(s)";
    }
}
