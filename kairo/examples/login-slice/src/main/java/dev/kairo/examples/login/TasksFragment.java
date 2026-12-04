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

        public TaskItem withTitle(String nextTitle) {
            return new TaskItem(id, nextTitle, done);
        }
    }

    @UIState
    String taskInputText = "";

    @UIState
    List<TaskItem> tasks = new ArrayList<>();

    private int nextTaskId = 5;
    private final Runnable localeListener = this::refreshDefaultTaskTitles;

    public TasksFragment() {
        seedDefaultTasks();
    }

    @Override
    protected void onInitialize() {
        LoginI18n.registerDefaults(i18n());
        refreshDefaultTaskTitles();
        i18n().addLocaleListener(localeListener);
    }

    @Override
    protected void onExit() {
        i18n().removeLocaleListener(localeListener);
    }

    private void seedDefaultTasks() {
        tasks.clear();
        tasks.add(new TaskItem("1", t("tasks.default.1"), true));
        tasks.add(new TaskItem("2", t("tasks.default.2"), true));
        tasks.add(new TaskItem("3", t("tasks.default.3"), false));
        tasks.add(new TaskItem("4", t("tasks.default.4"), false));
    }

    private void refreshDefaultTaskTitles() {
        for (int i = 0; i < tasks.size(); i++) {
            TaskItem item = tasks.get(i);
            String id = item.id();
            if ("1".equals(id) || "2".equals(id) || "3".equals(id) || "4".equals(id)) {
                tasks.set(i, item.withTitle(t("tasks.default." + id)));
            }
        }
    }

    public String statusText() {
        int doneCount = 0;
        for (int i = 0; i < tasks.size(); i++) {
            if (tasks.get(i).done()) {
                doneCount++;
            }
        }
        return t("tasks.status", tasks.size(), doneCount);
    }

    public void onTaskInputChanged(String text) {
        taskInputText = text == null ? "" : text;
    }

    public void addTask() {
        if (!taskInputText.isBlank()) {
            String newId = String.valueOf(nextTaskId++);
            tasks.add(0, new TaskItem(newId, taskInputText.trim(), false));
            taskInputText = "";
        }
    }

    public void toggleTask(String id) {
        for (int i = 0; i < tasks.size(); i++) {
            TaskItem item = tasks.get(i);
            if (item.id().equals(id)) {
                tasks.set(i, item.withDone(!item.done()));
                return;
            }
        }
    }

    public void deleteTask(String id) {
        for (int i = 0; i < tasks.size(); i++) {
            if (tasks.get(i).id().equals(id)) {
                tasks.remove(i);
                return;
            }
        }
    }

    public void clearAll() {
        tasks.clear();
    }
}
