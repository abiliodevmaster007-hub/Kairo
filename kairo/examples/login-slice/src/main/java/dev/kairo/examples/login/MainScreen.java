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
    boolean noticeVisible = false;

    @Override
    protected void onInitialize() {
        LoginI18n.registerDefaults(i18n());
    }

    public void toggleDrawer() {
        drawerOpen = !drawerOpen;
    }

    public void closeDrawer() {
        drawerOpen = false;
    }

    public void toggleLanguage() {
        i18n().setLanguage(i18n().isEnglish() ? "pt" : "en");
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
        noticeVisible = true;
    }

    public String shellStatus() {
        return noticeVisible ? t("shell.noticeAlerts", notificationsCount) : "";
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
        noticeVisible = false;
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
            case "tasks" -> t("route.tasks.title");
            case "form" -> t("route.form.title");
            case "profile" -> t("route.profile.title");
            default -> t("route.dashboard.title");
        };
    }

    public String currentSubtitle() {
        return switch (currentRoute()) {
            case "tasks" -> t("route.tasks.subtitle");
            case "form" -> t("route.form.subtitle");
            case "profile" -> t("route.profile.subtitle");
            default -> t("route.dashboard.subtitle");
        };
    }

    public String drawerToggleText() {
        return drawerOpen ? "✕" : "☰";
    }

    public String notificationsLabel() {
        return notificationsCount > 0 ? String.valueOf(notificationsCount) : "0";
    }

    public String languageCodeLabel() {
        return t("common.langCode");
    }
}
