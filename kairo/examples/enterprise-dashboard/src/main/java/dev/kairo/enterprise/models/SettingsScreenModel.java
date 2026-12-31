package dev.kairo.enterprise.models;

import dev.kairo.navigation.NavigationArgs;
import dev.kairo.runtime.KairoScreen;
import dev.kairo.state.State;

public final class SettingsScreenModel extends KairoScreen {
    public final State<String> themeStatus = new State<>("Dark (Default)");

    @Override
    protected void onInitialize() {
        syncThemeStatus();
    }

    @Override
    protected void onEnter(NavigationArgs args) {
        syncThemeStatus();
    }

    public void navDashboard() { navigate().to("dashboard"); }
    public void navAnalytics() { navigate().to("analytics"); }
    public void navUsers() { navigate().to("users"); }
    public void navSettings() { navigate().to("settings"); }

    public void toggleTheme() {
        super.toggleTheme();
        syncThemeStatus();
    }

    private void syncThemeStatus() {
        themeStatus.set("light".equalsIgnoreCase(activeTheme()) ? "Light" : "Dark (Default)");
    }
}
