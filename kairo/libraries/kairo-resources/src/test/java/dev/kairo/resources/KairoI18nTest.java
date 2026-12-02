package dev.kairo.resources;

import org.junit.jupiter.api.Test;
import java.util.Locale;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

final class KairoI18nTest {

    @Test
    void managesTranslationsAndLocaleLookup() {
        KairoI18n i18n = new KairoI18n();
        i18n.addTranslations(Locale.ENGLISH, Map.of("welcome", "Welcome", "tasks", "Tasks"));
        i18n.addTranslations(new Locale("pt"), Map.of("welcome", "Bem-vindo", "tasks", "Tarefas"));

        i18n.setLocale(Locale.ENGLISH);
        assertThat(i18n.t("welcome")).isEqualTo("Welcome");
        assertThat(i18n.t("tasks")).isEqualTo("Tasks");

        i18n.setLocale(new Locale("pt"));
        assertThat(i18n.t("welcome")).isEqualTo("Bem-vindo");
        assertThat(i18n.t("tasks")).isEqualTo("Tarefas");

        // Missing key fallback
        assertThat(i18n.t("missing.key")).isEqualTo("missing.key");
    }
}
