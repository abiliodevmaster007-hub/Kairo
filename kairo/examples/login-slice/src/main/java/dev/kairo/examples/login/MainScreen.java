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
    int notificationsCount = 2;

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
            case "tasks" -> "Tarefas e Listas";
            case "form" -> "Formulário e Validação";
            case "profile" -> "Perfil e Definições";
            default -> "Painel Principal";
        };
    }

    public String currentSubtitle() {
        return switch (currentRoute()) {
            case "tasks" -> "Fragment isolado com reconciliação de lista";
            case "form" -> "Fragment isolado de formulário declarativo";
            case "profile" -> "Fragment isolado de sessão e preferências";
            default -> "Shell único + Fragments isolados no Slot";
        };
    }

    public String drawerToggleText() {
        return drawerOpen ? "Fechar" : "Menu";
    }

    public String notificationsLabel() {
        return "Alertas (" + notificationsCount + ")";
    }
}
