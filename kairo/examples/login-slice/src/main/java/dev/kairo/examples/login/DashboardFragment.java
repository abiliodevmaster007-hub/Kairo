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
    String bannerText = "47 widgets sincronizados via IR sem reconciliações desnecessárias.";

    public String widgetSummary() {
        return totalWidgets + " Ativos";
    }

    public String pingButtonText() {
        return quickPingCount == 0
                ? "Sincronizar Estado"
                : "Sincronizado (" + quickPingCount + "x)";
    }

    public void triggerPing() {
        quickPingCount++;
        bannerText = "Grafo atualizado (" + quickPingCount + "x) com Shell preservado.";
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
