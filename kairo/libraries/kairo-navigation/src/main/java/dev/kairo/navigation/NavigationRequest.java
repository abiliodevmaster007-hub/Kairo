package dev.kairo.navigation;

/**
 * Immutable representation of an executed or requested navigation transition.
 */
public record NavigationRequest(
        Action action,
        String target,
        NavigationArgs args,
        Transition transition,
        boolean back
) {
    public enum Action {
        START,
        TO,
        TO_VIEW,
        REPLACE,
        BACK,
        CLEAR_AND_TO
    }

    public NavigationRequest {
        args = args == null ? NavigationArgs.empty() : args;
        transition = transition == null ? Transition.none() : transition;
    }
}
