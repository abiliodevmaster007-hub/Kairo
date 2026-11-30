package dev.kairo.examples.login;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

/**
 * Completely isolated Fragment controller for the Dashboard route.
 */
public final class DashboardFragment extends KairoScreen {

    @UIState
    int totalWidgets = 47;

    @UIState
    int quickPingCount = 0;

    @UIState
    String bannerText = "Acesso rápido a todas as áreas do framework Kairo";

    public String widgetSummary() {
        return totalWidgets + " Componentes";
    }

    public String pingButtonText() {
        return quickPingCount == 0
                ? "Atualizar Estado do Fragment"
                : "Atualizações do Fragment: " + quickPingCount;
    }

    public void triggerPing() {
        quickPingCount++;
        bannerText = "Fragment Dashboard atualizado (" + quickPingCount + "x) com Shell intacto";
    }

    public void goToTasks() {
        navigate().to("tasks");
    }

    public void goToForm() {
        navigate().to("form");
    }

    public void goToProfile() {
        navigate().to("profile");
    }
}
