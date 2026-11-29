package dev.kairo.examples.login;

import dev.kairo.annotations.UIAction;
import dev.kairo.annotations.UIExpose;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.state.Derived;
import dev.kairo.state.State;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Supplier;

/**
 * Platform-neutral ScreenModel for legacy Sign-In binding verification.
 */
public final class LoginScreenModel implements KairoRuntime.ScreenModel {
    @UIExpose public final State<String> email = State.of("");
    @UIExpose public final State<String> password = State.of("");
    @UIExpose public final State<String> feedback = State.of("");
    @UIExpose public final State<Boolean> authenticatedState = State.of(false);

    @UIExpose public final Derived<Boolean> canSubmit = Derived.derive(
            () -> !email.get().isBlank() && !password.get().isBlank()
    );

    @UIAction
    public void submit() {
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

    public boolean isAuthenticated() {
        return authenticatedState.get();
    }

    @Override
    public Map<String, Supplier<Object>> exposedBindings() {
        Map<String, Supplier<Object>> map = new LinkedHashMap<>();
        map.put("email", () -> email);
        map.put("password", () -> password);
        map.put("feedback", () -> feedback);
        map.put("canSubmit", () -> canSubmit);
        return Collections.unmodifiableMap(map);
    }

    @Override
    public Map<String, State<String>> twoWayStringStates() {
        Map<String, State<String>> map = new LinkedHashMap<>();
        map.put("email", email);
        map.put("password", password);
        return Collections.unmodifiableMap(map);
    }

    @Override
    public Map<String, Runnable> actions() {
        Map<String, Runnable> map = new LinkedHashMap<>();
        map.put("submit", this::submit);
        return Collections.unmodifiableMap(map);
    }
}
