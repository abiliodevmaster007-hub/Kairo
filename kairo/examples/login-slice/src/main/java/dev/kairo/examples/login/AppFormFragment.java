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
    String feedbackCode = "";

    @UIState
    String feedbackArg1 = "";

    @UIState
    String feedbackArg2 = "";

    @Override
    protected void onInitialize() {
        LoginI18n.registerDefaults(i18n());
    }

    public String feedbackMessage() {
        if (feedbackCode == null || feedbackCode.isEmpty()) {
            return "";
        }
        return t(feedbackCode, feedbackArg1, feedbackArg2);
    }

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
            feedbackCode = "form.errName";
            feedbackArg1 = "";
            feedbackArg2 = "";
            return;
        }
        if (!email.contains("@")) {
            feedbackCode = "form.errEmail";
            feedbackArg1 = "";
            feedbackArg2 = "";
            return;
        }
        if (!termsAccepted) {
            feedbackCode = "form.errTerms";
            feedbackArg1 = "";
            feedbackArg2 = "";
            return;
        }
        feedbackCode = "form.submitted";
        feedbackArg1 = fullName;
        feedbackArg2 = category;
    }

    public void resetForm() {
        fullName = "";
        email = "";
        category = "Arquitetura";
        bio = "";
        notificationsEnabled = true;
        termsAccepted = false;
        feedbackCode = "form.resetDone";
        feedbackArg1 = "";
        feedbackArg2 = "";
    }
}
