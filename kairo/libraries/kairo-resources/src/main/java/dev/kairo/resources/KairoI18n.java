package dev.kairo.resources;

import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Lightweight localization and internationalization manager for Kairo applications.
 * Supports multi-language dictionaries, parameter interpolation, and reactive locale listeners.
 */
public final class KairoI18n {
    public static final Locale PORTUGUESE = new Locale("pt");
    public static final Locale ENGLISH = Locale.ENGLISH;

    private final Map<Locale, Map<String, String>> translations = new ConcurrentHashMap<>();
    private final List<Runnable> localeListeners = new CopyOnWriteArrayList<>();
    private volatile Locale currentLocale = PORTUGUESE;

    public void setLocale(Locale locale) {
        if (locale == null) {
            return;
        }
        Locale prev = this.currentLocale;
        if (!Objects.equals(prev, locale)) {
            this.currentLocale = locale;
            notifyLocaleListeners();
        }
    }

    public void setLanguage(String languageOrDisplayName) {
        setLocale(resolveLocale(languageOrDisplayName));
    }

    public Locale getLocale() {
        return currentLocale;
    }

    public String languageCode() {
        String lang = currentLocale.getLanguage();
        return lang == null || lang.isEmpty() ? "pt" : lang.toLowerCase(Locale.ROOT);
    }

    public String displayName() {
        return isEnglish() ? "English" : "Português";
    }

    public boolean isEnglish() {
        return "en".equalsIgnoreCase(currentLocale.getLanguage());
    }

    public boolean isPortuguese() {
        return "pt".equalsIgnoreCase(currentLocale.getLanguage());
    }

    public void addLocaleListener(Runnable listener) {
        if (listener != null && !localeListeners.contains(listener)) {
            localeListeners.add(listener);
        }
    }

    public void removeLocaleListener(Runnable listener) {
        if (listener != null) {
            localeListeners.remove(listener);
        }
    }

    public void addTranslations(Locale locale, Map<String, String> bundle) {
        if (locale != null && bundle != null) {
            translations.computeIfAbsent(locale, l -> new ConcurrentHashMap<>()).putAll(bundle);
        }
    }

    public String t(String key) {
        if (key == null) {
            return "";
        }
        Locale active = currentLocale;
        Map<String, String> exact = translations.get(active);
        if (exact != null && exact.containsKey(key)) {
            return exact.get(key);
        }
        String activeLang = active.getLanguage();
        if (activeLang != null && !activeLang.isEmpty()) {
            for (Map.Entry<Locale, Map<String, String>> entry : translations.entrySet()) {
                if (activeLang.equalsIgnoreCase(entry.getKey().getLanguage())
                        && entry.getValue().containsKey(key)) {
                    return entry.getValue().get(key);
                }
            }
        }
        for (Map<String, String> b : translations.values()) {
            if (b.containsKey(key)) {
                return b.get(key);
            }
        }
        return key;
    }

    public String t(String key, Object... args) {
        String resolved = t(key);
        if (args == null || args.length == 0 || resolved.isEmpty()) {
            return resolved;
        }
        String out = resolved;
        for (int i = 0; i < args.length; i++) {
            String replacement = args[i] == null ? "" : String.valueOf(args[i]);
            out = out.replace("{" + i + "}", replacement);
        }
        return out;
    }

    public Map<String, String> getBundle(Locale locale) {
        Map<String, String> b = translations.get(locale);
        return b != null ? Collections.unmodifiableMap(b) : Collections.emptyMap();
    }

    public void clear() {
        translations.clear();
    }

    public static Locale resolveLocale(String languageOrDisplayName) {
        if (languageOrDisplayName == null) {
            return PORTUGUESE;
        }
        String normalized = languageOrDisplayName.trim().toLowerCase(Locale.ROOT);
        if (normalized.isEmpty()) {
            return PORTUGUESE;
        }
        if ("en".equals(normalized)
                || normalized.startsWith("en-")
                || normalized.startsWith("en_")
                || "english".equals(normalized)
                || "inglês".equals(normalized)
                || "ingles".equals(normalized)) {
            return ENGLISH;
        }
        if ("pt".equals(normalized)
                || normalized.startsWith("pt-")
                || normalized.startsWith("pt_")
                || "português".equals(normalized)
                || "portugues".equals(normalized)) {
            return PORTUGUESE;
        }
        return new Locale(normalized);
    }

    private void notifyLocaleListeners() {
        for (Runnable listener : localeListeners) {
            listener.run();
        }
    }
}
