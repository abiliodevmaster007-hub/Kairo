package dev.kairo.enterprise.models;

import dev.kairo.runtime.KairoScreen;
import dev.kairo.state.State;

public final class SettingsScreenModel extends KairoScreen {
    public final State<String> themeStatus = new State<>("Dark (Default)");

    public void navDashboard() { navigate().to("dashboard"); }
    public void navAnalytics() { navigate().to("analytics"); }
    public void navUsers() { navigate().to("users"); }
    public void navSettings() { navigate().to("settings"); }

    public void toggleTheme() {
        if ("Dark (Default)".equals(themeStatus.get())) {
            themeStatus.set("High-Contrast Enterprise");
        } else {
            themeStatus.set("Dark (Default)");
        }
    }
}
