package dev.kairo.examples.login;

import dev.kairo.annotations.UIState;
import dev.kairo.runtime.KairoScreen;

/**
 * Completely isolated Fragment controller for Form & declarative validation inputs.
 */
public final class AppFormFragment extends KairoScreen {

    @UIState
    String fullName = "Abílio DevMaster";

    @UIState
    String email = "abilio@kairo.dev";

    @UIState
    String category = "Arquitetura";

    @UIState
    String bio = "Engenheiro focado em UI declarativa de alta performance para Android e JVM.";

    @UIState
    boolean notificationsEnabled = true;

    @UIState
    boolean termsAccepted = true;

    @UIState
    String feedbackMessage = "";

    public void onNameChanged(String value) {
        fullName = value == null ? "" : value;
    }

    public void onEmailChanged(String value) {
        email = value == null ? "" : value;
    }

    public void onCategoryChanged(String value) {
        category = value == null ? "Arquitetura" : value;
    }

    public void onBioChanged(String value) {
        bio = value == null ? "" : value;
    }

    public void onNotificationsChanged(Object value) {
        if (value instanceof Boolean b) {
            notificationsEnabled = b;
        } else if (value != null) {
            notificationsEnabled = Boolean.parseBoolean(value.toString());
        }
    }

    public void onTermsChanged(Object value) {
        if (value instanceof Boolean b) {
            termsAccepted = b;
        } else if (value != null) {
            termsAccepted = Boolean.parseBoolean(value.toString());
        }
    }

    public void submitForm() {
        if (fullName.isBlank()) {
            feedbackMessage = "Por favor indique o seu nome completo.";
            return;
        }
        if (!email.contains("@")) {
            feedbackMessage = "Por favor indique um email válido.";
            return;
        }
        if (!termsAccepted) {
            feedbackMessage = "É necessário aceitar os termos de conformidade.";
            return;
        }
        feedbackMessage = "Registo submetido com sucesso para " + fullName + " (" + category + ")!";
    }

    public void resetForm() {
        fullName = "";
        email = "";
        category = "Arquitetura";
        bio = "";
        notificationsEnabled = true;
        termsAccepted = false;
        feedbackMessage = "Formulário reiniciado";
    }
}
