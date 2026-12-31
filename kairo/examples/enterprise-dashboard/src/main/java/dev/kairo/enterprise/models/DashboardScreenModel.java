package dev.kairo.enterprise.models;

import dev.kairo.runtime.KairoScreen;
import dev.kairo.state.State;

public final class DashboardScreenModel extends KairoScreen {
    public final State<String> welcomeTitle = new State<>("Kairo Enterprise Telemetry & Analytics Hub");
    public final State<String> activeUsersCount = new State<>("1,482");
    public final State<String> systemHealthStatus = new State<>("Optimal (99.99%)");
    public final State<String> apiLatencyText = new State<>("42ms");
    public final State<String> statusMessage = new State<>("Ready. Connected to public API gateway.");

    public void navDashboard() {
        navigate().to("dashboard");
    }

    public void navAnalytics() {
        navigate().to("analytics");
    }

    public void navUsers() {
        navigate().to("users");
    }

    public void navSettings() {
        navigate().to("settings");
    }

    public void refreshTelemetry() {
        activeUsersCount.set("1,504");
        apiLatencyText.set("38ms");
        statusMessage.set("Telemetry successfully refreshed at " + System.currentTimeMillis());
    }

    public void triggerAlert() {
        statusMessage.set("WARNING: Simulated enterprise alert dispatched successfully.");
    }
}
