package dev.kairo.examples.login;

import dev.kairo.runtime.KairoView;

/**
 * Pure declarative KairoView for the Sign-In app.
 */
public final class LoginView extends KairoView<LoginState> {

    @Override
    protected LoginState initialState() {
        return LoginState.initial();
    }

    public void onEmailChanged(String value) {
        setState(s -> s.withEmail(value).clearMessage());
    }

    public void onPasswordChanged(String value) {
        setState(s -> s.withPassword(value).clearMessage());
    }

    public void onSubmit() {
        LoginState current = state();
        String trimmedEmail = current.email().trim();
        if (!trimmedEmail.contains("@")) {
            setState(s -> s.withSubmission(false, false, "Introduza um email válido."));
            return;
        }
        if (current.password().length() < 6) {
            setState(s -> s.withSubmission(false, false, "A palavra-passe precisa de pelo menos 6 caracteres."));
            return;
        }
        setState(s -> s.withSubmission(true, true, "Sessão pronta para " + trimmedEmail));
    }

    public boolean isAuthenticated() {
        return state().authenticated();
    }
}
