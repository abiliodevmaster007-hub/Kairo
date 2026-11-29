package dev.kairo.examples.login;

import dev.kairo.annotations.UIAction;
import dev.kairo.annotations.UIExpose;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.state.Derived;
import dev.kairo.state.State;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;
import java.util.function.Supplier;

/**
 * 100% platform-neutral Java 17 screen model for the Kairo Auth + 19-Component Studio Showcase.
 * Contains zero android.* imports and runs identically on JVM TestKit and Android devices.
 */
public final class LoginScreenModel implements KairoRuntime.ScreenModel {
    private final Consumer<String> themeSwitcher;

    @UIExpose public final State<String> email = State.of("");
    @UIExpose public final State<String> password = State.of("");
    @UIExpose public final State<String> feedback = State.of("Preencha os campos ou toque em Demo.");
    @UIExpose public final State<String> sessionNotes = State.of("");
    @UIExpose public final State<String> rememberSession = State.of("true");
    @UIExpose public final State<String> lightTheme = State.of("false");
    @UIExpose public final State<String> deploymentTarget = State.of("android");
    @UIExpose public final State<Integer> manualBoost = State.of(0);
    @UIExpose public final State<Boolean> submittedOnce = State.of(false);
    @UIExpose public final State<Boolean> authenticatedState = State.of(false);

    @UIExpose public final Derived<Boolean> canSubmit = Derived.derive(
            () -> !email.get().isBlank() && !password.get().isBlank()
    );

    @UIExpose public final Derived<Boolean> emailHasError = Derived.derive(() -> {
        String current = email.get().trim();
        if (current.isEmpty()) {
            return submittedOnce.get();
        }
        return submittedOnce.get() && !current.contains("@");
    });

    @UIExpose public final Derived<Boolean> passwordHasError = Derived.derive(() -> {
        String current = password.get();
        if (current.isEmpty()) {
            return submittedOnce.get();
        }
        return submittedOnce.get() && current.length() < 6;
    });

    @UIExpose public final Derived<Integer> completionScore = Derived.derive(() -> {
        int score = 20;
        if (email.get().trim().contains("@")) score += 25;
        if (password.get().length() >= 6) score += 25;
        if (!sessionNotes.get().isBlank()) score += 10;
        if ("true".equalsIgnoreCase(rememberSession.get())) score += 10;
        if (authenticatedState.get()) score += 10;
        score += manualBoost.get();
        return Math.max(0, Math.min(100, score));
    });

    @UIExpose public final Derived<String> completionLabel = Derived.derive(
            () -> completionScore.get() + "% Pronto"
    );

    @UIExpose public final Derived<String> statusSummary = Derived.derive(() -> {
        if (authenticatedState.get()) {
            return "Autenticado como " + email.get().trim() + " • Alvo: " + targetDisplayName(deploymentTarget.get());
        }
        return "Estado: Pronto para validação • " + completionScore.get() + "% completo";
    });

    @UIExpose public final Derived<String> telemetrySummary = Derived.derive(() -> {
        String maskedEmail = email.get().isBlank() ? "(vazio)" : email.get().trim();
        String maskedPass = password.get().isEmpty() ? "(vazia)" : "•••••• (" + password.get().length() + " chars)";
        String themeLabel = "true".equalsIgnoreCase(lightTheme.get()) ? "Light Porcelain" : "Dark Obsidian";
        String persistLabel = "true".equalsIgnoreCase(rememberSession.get()) ? "Ativa" : "Desativada";
        String notesState = sessionNotes.get().isBlank()
                ? "Sem notas"
                : sessionNotes.get().trim().length() + " chars";
        return "Conta: " + maskedEmail
                + "\nSegredo: " + maskedPass
                + "\nAutenticado: " + (authenticatedState.get() ? "Sim" : "Não")
                + "  |  Sessão: " + persistLabel
                + "\nTema: " + themeLabel
                + "  |  Runtime: " + targetDisplayName(deploymentTarget.get())
                + "\nNotas: " + notesState;
    });

    public LoginScreenModel() {
        this(ignored -> {});
    }

    public LoginScreenModel(Consumer<String> themeSwitcher) {
        this.themeSwitcher = themeSwitcher != null ? themeSwitcher : ignored -> {};
    }

    @UIAction
    public void submit() {
        submittedOnce.set(true);
        String currentEmail = email.get().trim();
        if (!currentEmail.contains("@")) {
            feedback.set("Introduza um email válido.");
            authenticatedState.set(false);
            return;
        }
        if (password.get().length() < 6) {
            feedback.set("A palavra-passe precisa de pelo menos 6 caracteres.");
            authenticatedState.set(false);
            return;
        }
        authenticatedState.set(true);
        feedback.set("Sessão pronta para " + currentEmail);
    }

    @UIAction
    public void demoFill() {
        email.set("dev@kairo.dev");
        password.set("kairo123");
        sessionNotes.set("19 componentes Kairo validados em tempo real.");
        submittedOnce.set(false);
        authenticatedState.set(false);
        feedback.set("Credenciais demo preenchidas. Toque em Entrar.");
    }

    @UIAction
    public void resetForm() {
        email.set("");
        password.set("");
        sessionNotes.set("");
        rememberSession.set("true");
        deploymentTarget.set("android");
        manualBoost.set(0);
        submittedOnce.set(false);
        authenticatedState.set(false);
        feedback.set("Formulário reiniciado.");
    }

    @UIAction
    public void increaseBoost() {
        manualBoost.set(Math.min(40, manualBoost.get() + 10));
    }

    @UIAction
    public void decreaseBoost() {
        manualBoost.set(Math.max(-30, manualBoost.get() - 10));
    }

    @UIAction
    public void applyTheme() {
        String nextTheme = "true".equalsIgnoreCase(lightTheme.get()) ? "light" : "dark";
        themeSwitcher.accept(nextTheme);
    }

    public boolean isAuthenticated() {
        return authenticatedState.get();
    }

    private static String targetDisplayName(String code) {
        if ("desktop".equals(code)) return "Desktop JVM";
        if ("wasm".equals(code)) return "Web Canvas";
        return "Samsung S25 ARM64";
    }

    @Override
    public Map<String, Supplier<Object>> exposedBindings() {
        Map<String, Supplier<Object>> map = new LinkedHashMap<>();
        map.put("email", () -> email);
        map.put("password", () -> password);
        map.put("feedback", () -> feedback);
        map.put("sessionNotes", () -> sessionNotes);
        map.put("rememberSession", () -> rememberSession);
        map.put("lightTheme", () -> lightTheme);
        map.put("deploymentTarget", () -> deploymentTarget);
        map.put("manualBoost", () -> manualBoost);
        map.put("canSubmit", () -> canSubmit);
        map.put("emailHasError", () -> emailHasError);
        map.put("passwordHasError", () -> passwordHasError);
        map.put("completionScore", () -> completionScore);
        map.put("completionLabel", () -> completionLabel);
        map.put("statusSummary", () -> statusSummary);
        map.put("telemetrySummary", () -> telemetrySummary);
        return Collections.unmodifiableMap(map);
    }

    @Override
    public Map<String, State<String>> twoWayStringStates() {
        Map<String, State<String>> map = new LinkedHashMap<>();
        map.put("email", email);
        map.put("password", password);
        map.put("sessionNotes", sessionNotes);
        map.put("rememberSession", rememberSession);
        map.put("lightTheme", lightTheme);
        map.put("deploymentTarget", deploymentTarget);
        return Collections.unmodifiableMap(map);
    }

    @Override
    public Map<String, Runnable> actions() {
        Map<String, Runnable> map = new LinkedHashMap<>();
        map.put("submit", this::submit);
        map.put("demoFill", this::demoFill);
        map.put("resetForm", this::resetForm);
        map.put("increaseBoost", this::increaseBoost);
        map.put("decreaseBoost", this::decreaseBoost);
        map.put("applyTheme", this::applyTheme);
        return Collections.unmodifiableMap(map);
    }
}
