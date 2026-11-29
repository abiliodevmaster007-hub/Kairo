package dev.kairo.examples.login;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

public final class DashboardScreen extends KairoScreen {

    @UIState
    int totalWidgets = 47;

    @UIState
    boolean notificationsOpen = false;

    public void openNotifications() {
        notificationsOpen = !notificationsOpen;
    }

    public void goToTasks() {
        navigate().to("tasks");
    }

    public void goToForm() {
        navigate().to("form");
    }

    public void openNewAction() {
        navigate().to("tasks");
    }

    public void logout() {
        navigate().replace("login");
    }
}
