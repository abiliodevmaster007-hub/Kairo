package dev.kairo.examples.login;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

/**
 * Pure declarative KairoScreen for the Sign-In app using @UIState fields and shared KairoI18n.
 */
public final class LoginView extends KairoScreen {

    @UIState
    String email = "";

    @UIState
    String password = "";

    @UIState
    String messageCode = "";

    @UIState
    String messageArg = "";

    @UIState
    boolean loading = false;

    @UIState
    boolean authenticated = false;

    @Override
    protected void onInitialize() {
        LoginI18n.registerDefaults(i18n());
    }

    public boolean canSubmit() {
        return !loading && !email.isBlank() && !password.isBlank();
    }

    public String message() {
        if (messageCode == null || messageCode.isEmpty()) {
            return "";
        }
        return messageArg == null || messageArg.isEmpty()
                ? t(messageCode)
                : t(messageCode, messageArg);
    }

    public void toggleLanguage() {
        i18n().setLanguage(i18n().isEnglish() ? "pt" : "en");
    }

    public String languageToggleLabel() {
        return t("common.langToggle");
    }

    public void onEmailChanged(String value) {
        email = value == null ? "" : value;
        messageCode = "";
        messageArg = "";
    }

    public void onPasswordChanged(String value) {
        password = value == null ? "" : value;
        messageCode = "";
        messageArg = "";
    }

    public void onSubmit() {
        String trimmedEmail = email.trim();
        if (!trimmedEmail.contains("@")) {
            loading = false;
            authenticated = false;
            messageCode = "login.errInvalidEmail";
            messageArg = "";
            return;
        }
        if (password.length() < 6) {
            loading = false;
            authenticated = false;
            messageCode = "login.errShortPassword";
            messageArg = "";
            return;
        }
        loading = true;
        authenticated = true;
        messageCode = "login.sessionReady";
        messageArg = trimmedEmail;

        try {
            navigate().replace("main");
        } catch (IllegalStateException ignored) {
            // NavigationController not attached when mounted in single-view test
        }
    }

    public boolean isAuthenticated() {
        return authenticated;
    }
}
