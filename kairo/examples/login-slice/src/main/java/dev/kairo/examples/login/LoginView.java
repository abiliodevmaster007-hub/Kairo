package dev.kairo.examples.login;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

/**
 * Pure declarative KairoScreen for the Sign-In app using @UIState fields.
 */
public final class LoginView extends KairoScreen {

    @UIState
    String email = "";

    @UIState
    String password = "";

    @UIState
    String message = "";

    @UIState
    boolean loading = false;

    @UIState
    boolean authenticated = false;

    public boolean canSubmit() {
        return !loading && !email.isBlank() && !password.isBlank();
    }

    public void onEmailChanged(String value) {
        email = value == null ? "" : value;
        message = "";
    }

    public void onPasswordChanged(String value) {
        password = value == null ? "" : value;
        message = "";
    }

    public void onSubmit() {
        String trimmedEmail = email.trim();
        if (!trimmedEmail.contains("@")) {
            loading = false;
            authenticated = false;
            message = "Introduza um email válido.";
            return;
        }
        if (password.length() < 6) {
            loading = false;
            authenticated = false;
            message = "A palavra-passe precisa de pelo menos 6 caracteres.";
            return;
        }
        loading = true;
        authenticated = true;
        message = "Sessão pronta para " + trimmedEmail;

        try {
            navigate().replace("dashboard");
        } catch (IllegalStateException ignored) {
            // NavigationController not attached when mounted in single-view test
        }
    }

    public boolean isAuthenticated() {
        return authenticated;
    }
}
