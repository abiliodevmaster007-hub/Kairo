package dev.kairo.examples.login;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

public final class ProfileScreen extends KairoScreen {

    @UIState
    boolean settingsOpen = false;

    public void openSettings() {
        settingsOpen = !settingsOpen;
    }

    public void logout() {
        navigate().replace("login");
    }

    public void goBack() {
        navigate().back();
    }
}
