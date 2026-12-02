package dev.kairo.resources;

import java.util.Collections;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Lightweight localization and internationalization manager for Kairo applications.
 * Supports multi-language dictionaries and locale-aware string lookup.
 */
public final class KairoI18n {
    private final Map<Locale, Map<String, String>> translations = new HashMap<>();
    private Locale currentLocale = Locale.ENGLISH;

    public void setLocale(Locale locale) {
        if (locale != null) {
            this.currentLocale = locale;
        }
    }

    public Locale getLocale() {
        return currentLocale;
    }

    public void addTranslations(Locale locale, Map<String, String> bundle) {
        if (locale != null && bundle != null) {
            translations.computeIfAbsent(locale, l -> new HashMap<>()).putAll(bundle);
        }
    }

    public String t(String key) {
        if (key == null) return "";
        Map<String, String> bundle = translations.get(currentLocale);
        if (bundle != null && bundle.containsKey(key)) {
            return bundle.get(key);
        }
        for (Map<String, String> b : translations.values()) {
            if (b.containsKey(key)) {
                return b.get(key);
            }
        }
        return key;
    }

    public Map<String, String> getBundle(Locale locale) {
        Map<String, String> b = translations.get(locale);
        return b != null ? Collections.unmodifiableMap(b) : Collections.emptyMap();
    }

    public void clear() {
        translations.clear();
    }
}
