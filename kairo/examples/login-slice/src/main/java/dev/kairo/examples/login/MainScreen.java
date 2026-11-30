package dev.kairo.examples.login;

import dev.kairo.annotations.UIState;
import dev.kairo.navigation.Router;
import dev.kairo.runtime.KairoScreen;

/**
 * Persistent Shell controller holding shared chrome state (TopBar, Drawer, NavBar, FAB)
 * while isolated <Fragment> screens swap inside <Slot name="content"/>.
 */
public final class MainScreen extends KairoScreen {

    @UIState
    boolean drawerOpen = false;

    @UIState
    int notificationsCount = 3;

    @UIState
    String shellStatus = "";

    public void toggleDrawer() {
        drawerOpen = !drawerOpen;
    }

    public void closeDrawer() {
        drawerOpen = false;
    }

    public void openRouteFromDrawer(String route) {
        drawerOpen = false;
        if (route != null && !route.isBlank()) {
            navigate().to(route);
        }
    }

    public void openProfile() {
        drawerOpen = false;
        navigate().to("profile");
    }

    public void openNotifications() {
        notificationsCount++;
        shellStatus = "Alertas do Shell: " + notificationsCount + " notificações ativas";
    }

    public void onFabClick() {
        drawerOpen = false;
        String active = currentRoute();
        if ("tasks".equals(active)) {
            navigate().to("form");
        } else {
            navigate().to("tasks");
        }
    }

    public void logout() {
        drawerOpen = false;
        shellStatus = "";
        navigate().replace("login");
    }

    public String currentRoute() {
        try {
            Router.BackStackEntry entry = navigate().currentEntry();
            if (entry != null && entry.routeName() != null && !entry.routeName().isBlank()) {
                return entry.routeName();
            }
        } catch (IllegalStateException ignored) {
            // Standalone unit verification fallback
        }
        return "dashboard";
    }

    public String currentTitle() {
        return switch (currentRoute()) {
            case "tasks" -> "Tarefas & List Diff";
            case "form" -> "Formulário & Validação";
            case "profile" -> "Perfil de Utilizador";
            default -> "Painel Geral";
        };
    }

    public String currentSubtitle() {
        return switch (currentRoute()) {
            case "tasks" -> "Reconciliação com StableKey";
            case "form" -> "Campos tipados";
            case "profile" -> "Sessão Ativa";
            default -> "Visão Executiva";
        };
    }

    public String drawerToggleText() {
        return drawerOpen ? "✕" : "☰";
    }

    public String notificationsLabel() {
        return notificationsCount > 0 ? String.valueOf(notificationsCount) : "0";
    }
}
