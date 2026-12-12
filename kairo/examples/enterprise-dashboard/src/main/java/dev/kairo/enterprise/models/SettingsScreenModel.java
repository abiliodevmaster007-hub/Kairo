package dev.kairo.enterprise.models;

import dev.kairo.runtime.KairoScreen;
import dev.kairo.state.State;

public final class SettingsScreenModel extends KairoScreen {
    public final State<String> themeStatus = new State<>("Dark (Default)");

    public void navDashboard() { navigate("dashboard"); }
    public void navAnalytics() { navigate("analytics"); }
    public void navUsers() { navigate("users"); }
    public void navSettings() { navigate("settings"); }

    public void toggleTheme() {
        if ("Dark (Default)".equals(themeStatus.get())) {
            themeStatus.set("High-Contrast Enterprise");
        } else {
            themeStatus.set("Dark (Default)");
        }
    }
}
