package dev.kairo.examples.login;

import dev.kairo.resources.KairoI18n;

import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

/**
 * Shared Portuguese (default) and English translation bundles for examples/login-slice.
 */
public final class LoginI18n {
    private static final Map<String, String> PT_BUNDLE;
    private static final Map<String, String> EN_BUNDLE;

    static {
        Map<String, String> pt = new HashMap<>();
        pt.put("common.langToggle", "🌐 PT · English");
        pt.put("common.langCode", "PT");
        pt.put("common.logout", "Terminar Sessão");

        pt.put("login.heading", "Entrar na conta");
        pt.put("login.subtitle", "Acesso direto ao painel em Java.");
        pt.put("login.emailHint", "Email");
        pt.put("login.passwordHint", "Palavra-passe");
        pt.put("login.submit", "Entrar");
        pt.put("login.submitting", "A autenticar...");
        pt.put("login.errInvalidEmail", "Introduza um email válido.");
        pt.put("login.errShortPassword", "A palavra-passe precisa de pelo menos 6 caracteres.");
        pt.put("login.sessionReady", "Sessão pronta para {0}");

        pt.put("route.dashboard.title", "Painel Geral");
        pt.put("route.dashboard.subtitle", "Visão Executiva");
        pt.put("route.tasks.title", "Tarefas & List Diff");
        pt.put("route.tasks.subtitle", "Reconciliação com StableKey");
        pt.put("route.form.title", "Formulário & Validação");
        pt.put("route.form.subtitle", "Campos tipados");
        pt.put("route.profile.title", "Perfil de Utilizador");
        pt.put("route.profile.subtitle", "Sessão Ativa");

        pt.put("shell.noticeAlerts", "Alertas do Shell: {0} notificações ativas");
        pt.put("nav.home", "Início");
        pt.put("nav.tasks", "Tarefas");
        pt.put("nav.form", "Form");
        pt.put("nav.profile", "Perfil");

        pt.put("drawer.modules", "Módulos");
        pt.put("drawer.modulesUpper", "MÓDULOS");
        pt.put("drawer.dashboard", "Painel Geral");
        pt.put("drawer.tasks", "Tarefas e Listas");
        pt.put("drawer.form", "Formulário & Validação");
        pt.put("drawer.profile", "Perfil e Definições");

        pt.put("dash.bannerHeading", "Grafo de Cena Ativo");
        pt.put("dash.bannerInitial", "{0} widgets sincronizados via IR sem reconciliações desnecessárias.");
        pt.put("dash.bannerUpdated", "Grafo atualizado ({0}x) com Shell preservado.");
        pt.put("dash.totalWidgets", "Total Widgets");
        pt.put("dash.widgetsActive", "{0} Ativos");
        pt.put("dash.platform", "Plataforma");
        pt.put("dash.platformValue", "Android + C++");
        pt.put("dash.syncState", "Sincronizar Estado");
        pt.put("dash.syncedCount", "Sincronizado ({0}x)");
        pt.put("dash.quickActions", "Ações Rápidas");
        pt.put("dash.viewTasks", "Ver Tarefas");
        pt.put("dash.viewTasksSub", "List diff O(N)");
        pt.put("dash.formTitle", "Formulário");
        pt.put("dash.formSub", "Campos validados");
        pt.put("dash.complianceTitle", "Conformidade Arquitetural");
        pt.put("dash.complianceBadge", "100% Neutro");
        pt.put("dash.complianceDesc", "Zero dependências de android.* ou UI nos 47 módulos do core.");

        pt.put("tasks.inputPlaceholder", "Nova tarefa com StableKey...");
        pt.put("tasks.add", "+ Adicionar");
        pt.put("tasks.clearAll", "Limpar tudo");
        pt.put("tasks.empty", "Nenhuma tarefa registada");
        pt.put("tasks.delete", "Apagar");
        pt.put("tasks.status", "Itens ({0}) · {1} concluída(s)");
        pt.put("tasks.default.1", "Validar arquitetura neutra (Zero platform imports)");
        pt.put("tasks.default.2", "Testar TopBar, Drawer, NavBar e FAB em runtime");
        pt.put("tasks.default.3", "Verificar reconciliação de List com StableKey");
        pt.put("tasks.default.4", "Empacotar APK Android via Kairo CLI");

        pt.put("form.fullName", "Nome Completo");
        pt.put("form.fullNamePlaceholder", "Ex: Abílio DevMaster");
        pt.put("form.email", "Email de Contacto");
        pt.put("form.emailPlaceholder", "abilio@kairo.dev");
        pt.put("form.category", "Área de Especialização");
        pt.put("form.bio", "Biografia / Notas");
        pt.put("form.bioPlaceholder", "Descreva a sua experiência...");
        pt.put("form.notifications", "Alertas por Notificação");
        pt.put("form.termsLabel", "Termos e Condições");
        pt.put("form.termsAccept", "Aceito os termos de conformidade");
        pt.put("form.submit", "Submeter Formulário");
        pt.put("form.reset", "Limpar");
        pt.put("form.errName", "Por favor indique o seu nome completo.");
        pt.put("form.errEmail", "Por favor indique um email válido.");
        pt.put("form.errTerms", "É necessário aceitar os termos de conformidade.");
        pt.put("form.submitted", "Registo submetido com sucesso para {0} ({1})!");
        pt.put("form.resetDone", "Formulário reiniciado");

        pt.put("profile.role", "Engenheiro de Software");
        pt.put("profile.verified", "Sessão Verificada");
        pt.put("profile.telemetry", "Diagnóstico em Memória");
        pt.put("profile.languageLabel", "Idioma da Interface");
        pt.put("profile.status.telemetryOn", "Diagnóstico local ativo");
        pt.put("profile.status.telemetryOff", "Diagnóstico local pausado");
        pt.put("profile.status.langSelected", "Idioma selecionado: {0}");
        pt.put("profile.status.saved", "Preferências guardadas ({0})");
        PT_BUNDLE = Collections.unmodifiableMap(pt);

        Map<String, String> en = new HashMap<>();
        en.put("common.langToggle", "🌐 EN · Português");
        en.put("common.langCode", "EN");
        en.put("common.logout", "Sign Out");

        en.put("login.heading", "Sign in to account");
        en.put("login.subtitle", "Direct access to the Java panel.");
        en.put("login.emailHint", "Email");
        en.put("login.passwordHint", "Password");
        en.put("login.submit", "Sign In");
        en.put("login.submitting", "Authenticating...");
        en.put("login.errInvalidEmail", "Enter a valid email.");
        en.put("login.errShortPassword", "Password requires at least 6 characters.");
        en.put("login.sessionReady", "Session ready for {0}");

        en.put("route.dashboard.title", "Dashboard");
        en.put("route.dashboard.subtitle", "Executive Overview");
        en.put("route.tasks.title", "Tasks & List Diff");
        en.put("route.tasks.subtitle", "Reconciliation with StableKey");
        en.put("route.form.title", "Form & Validation");
        en.put("route.form.subtitle", "Typed fields");
        en.put("route.profile.title", "User Profile");
        en.put("route.profile.subtitle", "Active Session");

        en.put("shell.noticeAlerts", "Shell Alerts: {0} active notifications");
        en.put("nav.home", "Home");
        en.put("nav.tasks", "Tasks");
        en.put("nav.form", "Form");
        en.put("nav.profile", "Profile");

        en.put("drawer.modules", "Modules");
        en.put("drawer.modulesUpper", "MODULES");
        en.put("drawer.dashboard", "Dashboard");
        en.put("drawer.tasks", "Tasks & Lists");
        en.put("drawer.form", "Form & Validation");
        en.put("drawer.profile", "Profile & Settings");

        en.put("dash.bannerHeading", "Active Scene Graph");
        en.put("dash.bannerInitial", "{0} widgets synchronized via IR without unnecessary reconciliations.");
        en.put("dash.bannerUpdated", "Graph updated ({0}x) with Shell preserved.");
        en.put("dash.totalWidgets", "Total Widgets");
        en.put("dash.widgetsActive", "{0} Active");
        en.put("dash.platform", "Platform");
        en.put("dash.platformValue", "Android + C++");
        en.put("dash.syncState", "Sync State");
        en.put("dash.syncedCount", "Synced ({0}x)");
        en.put("dash.quickActions", "Quick Actions");
        en.put("dash.viewTasks", "View Tasks");
        en.put("dash.viewTasksSub", "List diff O(N)");
        en.put("dash.formTitle", "Form");
        en.put("dash.formSub", "Validated fields");
        en.put("dash.complianceTitle", "Architectural Compliance");
        en.put("dash.complianceBadge", "100% Neutral");
        en.put("dash.complianceDesc", "Zero android.* or UI dependencies across all 47 core modules.");

        en.put("tasks.inputPlaceholder", "New task with StableKey...");
        en.put("tasks.add", "+ Add");
        en.put("tasks.clearAll", "Clear all");
        en.put("tasks.empty", "No tasks recorded");
        en.put("tasks.delete", "Delete");
        en.put("tasks.status", "Items ({0}) · {1} completed");
        en.put("tasks.default.1", "Validate neutral architecture (Zero platform imports)");
        en.put("tasks.default.2", "Test TopBar, Drawer, NavBar and FAB at runtime");
        en.put("tasks.default.3", "Verify List reconciliation with StableKey");
        en.put("tasks.default.4", "Package Android APK via Kairo CLI");

        en.put("form.fullName", "Full Name");
        en.put("form.fullNamePlaceholder", "e.g. Abílio DevMaster");
        en.put("form.email", "Contact Email");
        en.put("form.emailPlaceholder", "abilio@kairo.dev");
        en.put("form.category", "Specialization Area");
        en.put("form.bio", "Bio / Notes");
        en.put("form.bioPlaceholder", "Describe your experience...");
        en.put("form.notifications", "Notification Alerts");
        en.put("form.termsLabel", "Terms and Conditions");
        en.put("form.termsAccept", "I accept the compliance terms");
        en.put("form.submit", "Submit Form");
        en.put("form.reset", "Reset");
        en.put("form.errName", "Please enter your full name.");
        en.put("form.errEmail", "Please enter a valid email.");
        en.put("form.errTerms", "You must accept the compliance terms.");
        en.put("form.submitted", "Registration submitted successfully for {0} ({1})!");
        en.put("form.resetDone", "Form reset");

        en.put("profile.role", "Software Engineer");
        en.put("profile.verified", "Verified Session");
        en.put("profile.telemetry", "In-Memory Diagnostics");
        en.put("profile.languageLabel", "Interface Language");
        en.put("profile.status.telemetryOn", "Local diagnostics active");
        en.put("profile.status.telemetryOff", "Local diagnostics paused");
        en.put("profile.status.langSelected", "Selected language: {0}");
        en.put("profile.status.saved", "Preferences saved ({0})");
        EN_BUNDLE = Collections.unmodifiableMap(en);
    }

    private LoginI18n() {
    }

    public static void registerDefaults(KairoI18n i18n) {
        if (i18n == null) {
            return;
        }
        if (i18n.getBundle(KairoI18n.PORTUGUESE).isEmpty()) {
            i18n.addTranslations(KairoI18n.PORTUGUESE, PT_BUNDLE);
        }
        if (i18n.getBundle(KairoI18n.ENGLISH).isEmpty()) {
            i18n.addTranslations(KairoI18n.ENGLISH, EN_BUNDLE);
        }
    }
}
