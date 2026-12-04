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

    @Override
    protected void onInitialize() {
        LoginI18n.registerDefaults(i18n());
    }

    public String bannerText() {
        return quickPingCount == 0
                ? t("dash.bannerInitial", totalWidgets)
                : t("dash.bannerUpdated", quickPingCount);
    }

    public String widgetSummary() {
        return t("dash.widgetsActive", totalWidgets);
    }

    public String pingButtonText() {
        return quickPingCount == 0
                ? t("dash.syncState")
                : t("dash.syncedCount", quickPingCount);
    }

    public void triggerPing() {
        quickPingCount++;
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
