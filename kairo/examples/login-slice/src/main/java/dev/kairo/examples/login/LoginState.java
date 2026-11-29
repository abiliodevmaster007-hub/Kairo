package dev.kairo.examples.login;

/**
 * Immutable UI state record for the declarative Kairo Sign-In app.
 */
public record LoginState(
        String email,
        String password,
        String message,
        boolean loading,
        boolean authenticated) {

    public static LoginState initial() {
        return new LoginState("", "", "", false, false);
    }

    public LoginState withEmail(String nextEmail) {
        return new LoginState(
                nextEmail == null ? "" : nextEmail,
                password,
                message,
                loading,
                authenticated
        );
    }

    public LoginState withPassword(String nextPassword) {
        return new LoginState(
                email,
                nextPassword == null ? "" : nextPassword,
                message,
                loading,
                authenticated
        );
    }

    public LoginState withMessage(String nextMessage) {
        return new LoginState(
                email,
                password,
                nextMessage == null ? "" : nextMessage,
                loading,
                authenticated
        );
    }

    public LoginState clearMessage() {
        return withMessage("");
    }

    public LoginState withLoading(boolean nextLoading) {
        return new LoginState(
                email,
                password,
                message,
                nextLoading,
                authenticated
        );
    }

    public LoginState withSubmission(boolean nextLoading, boolean nextAuthenticated, String nextMessage) {
        return new LoginState(
                email,
                password,
                nextMessage == null ? "" : nextMessage,
                nextLoading,
                nextAuthenticated
        );
    }

    public boolean canSubmit() {
        return !loading && !email.isBlank() && !password.isBlank();
    }
}
