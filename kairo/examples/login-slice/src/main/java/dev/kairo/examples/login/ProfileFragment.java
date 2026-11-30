package dev.kairo.examples.login;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

/**
 * Completely isolated Fragment controller for User Profile & Preferences.
 */
public final class ProfileFragment extends KairoScreen {

    @UIState
    String userName = "Abílio DevMaster";

    @UIState
    String userRole = "Engenheiro de Software";

    @UIState
    boolean telemetryEnabled = true;

    @UIState
    String selectedLanguage = "Português";

    @UIState
    String settingsStatus = "";

    public void onTelemetryChanged(Object value) {
        if (value instanceof Boolean b) {
            telemetryEnabled = b;
        } else if (value != null) {
            telemetryEnabled = Boolean.parseBoolean(value.toString());
        }
        settingsStatus = telemetryEnabled ? "Diagnóstico local ativo" : "Diagnóstico local pausado";
    }

    public void onLanguageChanged(String value) {
        selectedLanguage = value == null || value.isBlank() ? "Português" : value;
        settingsStatus = "Idioma selecionado: " + selectedLanguage;
    }

    public void openSettings() {
        settingsStatus = "Preferências guardadas (" + selectedLanguage + ")";
    }

    public void logout() {
        navigate().replace("login");
    }
}
