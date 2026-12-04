package dev.kairo.resources;

import org.junit.jupiter.api.Test;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

final class KairoI18nTest {

    @Test
    void managesTranslationsAndLocaleLookup() {
        KairoI18n i18n = new KairoI18n();
        assertThat(i18n.languageCode()).isEqualTo("pt");

        i18n.addTranslations(Locale.ENGLISH, Map.of(
                "welcome", "Welcome",
                "tasks", "Tasks",
                "greet", "Ready for {0} ({1})"
        ));
        i18n.addTranslations(new Locale("pt"), Map.of(
                "welcome", "Bem-vindo",
                "tasks", "Tarefas",
                "greet", "Sessão pronta para {0} ({1})"
        ));

        AtomicInteger listenerCalls = new AtomicInteger();
        i18n.addLocaleListener(listenerCalls::incrementAndGet);

        assertThat(i18n.t("welcome")).isEqualTo("Bem-vindo");
        assertThat(i18n.t("greet", "dev@kairo.dev", "2x")).isEqualTo("Sessão pronta para dev@kairo.dev (2x)");

        i18n.setLocale(Locale.ENGLISH);
        assertThat(listenerCalls.get()).isEqualTo(1);
        assertThat(i18n.t("welcome")).isEqualTo("Welcome");
        assertThat(i18n.t("tasks")).isEqualTo("Tasks");
        assertThat(i18n.t("greet", "dev@kairo.dev", "2x")).isEqualTo("Ready for dev@kairo.dev (2x)");

        i18n.setLanguage("Português");
        assertThat(listenerCalls.get()).isEqualTo(2);
        assertThat(i18n.t("welcome")).isEqualTo("Bem-vindo");
        assertThat(i18n.t("tasks")).isEqualTo("Tarefas");

        // Missing key fallback
        assertThat(i18n.t("missing.key")).isEqualTo("missing.key");
    }
}
