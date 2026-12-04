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
    boolean telemetryEnabled = true;

    @UIState
    String statusCode = "";

    @UIState
    String statusArg = "";

    @Override
    protected void onInitialize() {
        LoginI18n.registerDefaults(i18n());
    }

    public String userRole() {
        return t("profile.role");
    }

    public String selectedLanguage() {
        return i18n().displayName();
    }

    public String settingsStatus() {
        if (statusCode == null || statusCode.isEmpty()) {
            return "";
        }
        return statusArg == null || statusArg.isEmpty()
                ? t(statusCode)
                : t(statusCode, statusArg);
    }

    public void onTelemetryChanged(Object value) {
        if (value instanceof Boolean b) {
            telemetryEnabled = b;
        } else if (value != null) {
            telemetryEnabled = Boolean.parseBoolean(value.toString());
        }
        statusCode = telemetryEnabled ? "profile.status.telemetryOn" : "profile.status.telemetryOff";
        statusArg = "";
    }

    public void onLanguageChanged(String value) {
        i18n().setLanguage(value);
        statusCode = "profile.status.langSelected";
        statusArg = i18n().displayName();
    }

    public void openSettings() {
        statusCode = "profile.status.saved";
        statusArg = i18n().displayName();
    }

    public void logout() {
        navigate().replace("login");
    }
}
