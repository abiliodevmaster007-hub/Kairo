package dev.kairo.enterprise.models;

import dev.kairo.enterprise.services.PublicApiClientService;
import dev.kairo.runtime.KairoScreen;
import dev.kairo.state.State;

public final class UsersScreenModel extends KairoScreen {
    public final State<String> fetchStatus = new State<>("Click 'Fetch Users from API' to load live JSONPlaceholder users.");
    public final State<String> usersSummary = new State<>("No users loaded yet.");

    public void navDashboard() { navigate().to("dashboard"); }
    public void navAnalytics() { navigate().to("analytics"); }
    public void navUsers() { navigate().to("users"); }
    public void navSettings() { navigate().to("settings"); }

    public void fetchApiUsers() {
        fetchStatus.set("Fetching users from JSONPlaceholder...");
        PublicApiClientService client = new PublicApiClientService();
        client.fetchUsersJsonAsync().thenAccept(json -> {
            if (json.startsWith("[")) {
                int userCount = json.split("},").length;
                fetchStatus.set("Successfully fetched " + userCount + " users from public API.");
                usersSummary.set("Sample JSON response preview: " + json.substring(0, Math.min(120, json.length())) + "...");
            } else {
                fetchStatus.set("Fetch completed with status/error.");
                usersSummary.set(json);
            }
        });
    }
}
