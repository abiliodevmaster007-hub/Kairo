package dev.kairo.xml;

import dev.kairo.core.Diagnostic;
import dev.kairo.ir.IRDocument;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiConsumer;
import java.util.function.Consumer;

/**
 * Hot reloader for Kairo XML views/fragments and .kcss/.css stylesheets.
 * Detects content changes, parses and validates updated sources, preserves the last known valid
 * IRDocument on syntax errors (preventing broken UI states), and emits structured reload/error events.
 */
public final class XmlHotReloader {
    public enum ResourceKind {
        XML,
        STYLESHEET,
        UNKNOWN
    }

    public record ReloadEvent(
            String fileName,
            ResourceKind kind,
            IRDocument document,
            String source,
            long version,
            long timestampMillis
    ) {}

    public record DeleteEvent(
            String fileName,
            ResourceKind kind,
            long version,
            long timestampMillis
    ) {}

    public record ReloadFailure(
            String fileName,
            ResourceKind kind,
            Diagnostic.Bag diagnostics,
            String message,
            long timestampMillis
    ) {}

    public record HotReloadMetrics(
            long reloadsApplied,
            long errorsRejected,
            long unchangedSkipped,
            long cssReloadsApplied,
            long lastReloadTimestampMillis,
            int trackedFileCount
    ) {}

    private final KairoXmlParser parser = new KairoXmlParser();
    private final Object lock = new Object();
    private final Map<String, String> lastSeenSources = new LinkedHashMap<>();
    private final Map<String, IRDocument> lastValidDocuments = new LinkedHashMap<>();
    private final Map<String, Diagnostic.Bag> lastDiagnostics = new LinkedHashMap<>();

    private final CopyOnWriteArrayList<Consumer<IRDocument>> docListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<ReloadEvent>> eventListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<DeleteEvent>> deleteListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<BiConsumer<String, String>> stylesheetListeners = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<ReloadFailure>> errorListeners = new CopyOnWriteArrayList<>();

    private final AtomicLong versionCounter = new AtomicLong();
    private final AtomicLong reloadsApplied = new AtomicLong();
    private final AtomicLong errorsRejected = new AtomicLong();
    private final AtomicLong unchangedSkipped = new AtomicLong();
    private final AtomicLong cssReloadsApplied = new AtomicLong();
    private volatile long lastReloadTimestampMillis = 0L;

    private volatile Consumer<IRDocument> primaryReloadListener = doc -> {};

    public void setReloadListener(Consumer<IRDocument> listener) {
        this.primaryReloadListener = listener != null ? listener : doc -> {};
    }

    public void addDocumentListener(Consumer<IRDocument> listener) {
        if (listener != null) {
            docListeners.add(listener);
        }
    }

    public void removeDocumentListener(Consumer<IRDocument> listener) {
        docListeners.remove(listener);
    }

    public void addEventListener(Consumer<ReloadEvent> listener) {
        if (listener != null) {
            eventListeners.add(listener);
        }
    }

    public void removeEventListener(Consumer<ReloadEvent> listener) {
        eventListeners.remove(listener);
    }

    public void addDeleteListener(Consumer<DeleteEvent> listener) {
        if (listener != null) {
            deleteListeners.add(listener);
        }
    }

    public void removeDeleteListener(Consumer<DeleteEvent> listener) {
        deleteListeners.remove(listener);
    }

    public void setStylesheetListener(BiConsumer<String, String> listener) {
        stylesheetListeners.clear();
        if (listener != null) {
            stylesheetListeners.add(listener);
        }
    }

    public void addStylesheetListener(BiConsumer<String, String> listener) {
        if (listener != null) {
            stylesheetListeners.add(listener);
        }
    }

    public void setErrorListener(Consumer<ReloadFailure> listener) {
        errorListeners.clear();
        if (listener != null) {
            errorListeners.add(listener);
        }
    }

    public void addErrorListener(Consumer<ReloadFailure> listener) {
        if (listener != null) {
            errorListeners.add(listener);
        }
    }

    public void removeErrorListener(Consumer<ReloadFailure> listener) {
        errorListeners.remove(listener);
    }

    public IRDocument reload(String fileName, String newXmlSource) {
        if (fileName == null) {
            return null;
        }
        String normalizedSource = newXmlSource != null ? newXmlSource : "";
        synchronized (lock) {
            String cached = lastSeenSources.get(fileName);
            if (cached != null && cached.equals(normalizedSource)) {
                unchangedSkipped.incrementAndGet();
                return null;
            }
            lastSeenSources.put(fileName, normalizedSource);
        }

        IRDocument doc = parser.parseDocument(fileName, normalizedSource);
        long now = System.currentTimeMillis();
        if (doc.diagnostics().hasErrors()) {
            errorsRejected.incrementAndGet();
            synchronized (lock) {
                lastDiagnostics.put(fileName, doc.diagnostics());
            }
            ReloadFailure failure = new ReloadFailure(
                    fileName,
                    ResourceKind.XML,
                    doc.diagnostics(),
                    firstErrorMessage(doc.diagnostics()),
                    now
            );
            notifyError(failure);
            return doc;
        }

        long version = versionCounter.incrementAndGet();
        synchronized (lock) {
            lastValidDocuments.put(fileName, doc);
            lastDiagnostics.remove(fileName);
        }
        reloadsApplied.incrementAndGet();
        lastReloadTimestampMillis = now;

        primaryReloadListener.accept(doc);
        for (Consumer<IRDocument> listener : docListeners) {
            listener.accept(doc);
        }
        ReloadEvent event = new ReloadEvent(fileName, ResourceKind.XML, doc, normalizedSource, version, now);
        for (Consumer<ReloadEvent> listener : eventListeners) {
            listener.accept(event);
        }
        return doc;
    }

    public boolean reloadStylesheet(String fileName, String newCssSource) {
        if (fileName == null) {
            return false;
        }
        String normalizedSource = newCssSource != null ? newCssSource : "";
        synchronized (lock) {
            String cached = lastSeenSources.get(fileName);
            if (cached != null && cached.equals(normalizedSource)) {
                unchangedSkipped.incrementAndGet();
                return false;
            }
            lastSeenSources.put(fileName, normalizedSource);
        }

        long now = System.currentTimeMillis();
        long version = versionCounter.incrementAndGet();
        cssReloadsApplied.incrementAndGet();
        lastReloadTimestampMillis = now;

        for (BiConsumer<String, String> listener : stylesheetListeners) {
            listener.accept(fileName, normalizedSource);
        }
        ReloadEvent event = new ReloadEvent(fileName, ResourceKind.STYLESHEET, null, normalizedSource, version, now);
        for (Consumer<ReloadEvent> listener : eventListeners) {
            listener.accept(event);
        }
        return true;
    }

    public boolean reloadXml(String fileName, String newXmlSource) {
        IRDocument doc = reload(fileName, newXmlSource);
        return doc != null && !doc.diagnostics().hasErrors();
    }

    public boolean reloadResource(String fileName, String source) {
        ResourceKind kind = classifyResource(fileName);
        if (kind == ResourceKind.XML) {
            return reloadXml(fileName, source);
        }
        if (kind == ResourceKind.STYLESHEET) {
            return reloadStylesheet(fileName, source);
        }
        return false;
    }

    public boolean deleteResource(String fileName) {
        if (fileName == null || fileName.trim().isEmpty()) {
            return false;
        }
        ResourceKind kind = classifyResource(fileName);
        if (kind == ResourceKind.UNKNOWN) {
            return false;
        }
        synchronized (lock) {
            lastSeenSources.remove(fileName);
            lastValidDocuments.remove(fileName);
            lastDiagnostics.remove(fileName);
        }
        long now = System.currentTimeMillis();
        long version = versionCounter.incrementAndGet();
        lastReloadTimestampMillis = now;
        DeleteEvent event = new DeleteEvent(fileName, kind, version, now);
        for (Consumer<DeleteEvent> listener : deleteListeners) {
            try {
                listener.accept(event);
            } catch (RuntimeException ignored) {
                // Keep watcher resilient
            }
        }
        return true;
    }

    public void reportExternalFailure(
            String fileName,
            ResourceKind kind,
            Diagnostic.Bag diagnostics,
            String message) {
        if (fileName == null) {
            return;
        }
        Diagnostic.Bag effectiveDiag = diagnostics != null ? diagnostics : new Diagnostic.Bag();
        String effectiveMsg = (message != null && !message.trim().isEmpty())
                ? message
                : firstErrorMessage(effectiveDiag);
        synchronized (lock) {
            lastDiagnostics.put(fileName, effectiveDiag);
        }
        errorsRejected.incrementAndGet();
        notifyError(new ReloadFailure(
                fileName,
                kind != null ? kind : classifyResource(fileName),
                effectiveDiag,
                effectiveMsg,
                System.currentTimeMillis()
        ));
    }

    public static ResourceKind classifyResource(String fileName) {
        if (fileName == null) {
            return ResourceKind.UNKNOWN;
        }
        String lower = fileName.toLowerCase(Locale.ROOT);
        if (lower.endsWith(".xml")) {
            return ResourceKind.XML;
        }
        if (lower.endsWith(".kcss") || lower.endsWith(".css")) {
            return ResourceKind.STYLESHEET;
        }
        return ResourceKind.UNKNOWN;
    }

    public boolean isCached(String fileName, String xmlSource) {
        synchronized (lock) {
            String cached = lastSeenSources.get(fileName);
            return cached != null && cached.equals(xmlSource);
        }
    }

    public IRDocument lastValidDocument(String fileName) {
        synchronized (lock) {
            return lastValidDocuments.get(fileName);
        }
    }

    public String lastSeenSource(String fileName) {
        synchronized (lock) {
            return lastSeenSources.get(fileName);
        }
    }

    public Diagnostic.Bag lastDiagnostics(String fileName) {
        synchronized (lock) {
            return lastDiagnostics.get(fileName);
        }
    }

    public Set<String> trackedFiles() {
        synchronized (lock) {
            return Collections.unmodifiableSet(new java.util.LinkedHashSet<>(lastSeenSources.keySet()));
        }
    }

    public HotReloadMetrics metrics() {
        int count;
        synchronized (lock) {
            count = lastSeenSources.size();
        }
        return new HotReloadMetrics(
                reloadsApplied.get(),
                errorsRejected.get(),
                unchangedSkipped.get(),
                cssReloadsApplied.get(),
                lastReloadTimestampMillis,
                count
        );
    }

    public void clear() {
        synchronized (lock) {
            lastSeenSources.clear();
            lastValidDocuments.clear();
            lastDiagnostics.clear();
        }
    }

    private void notifyError(ReloadFailure failure) {
        for (Consumer<ReloadFailure> listener : errorListeners) {
            try {
                listener.accept(failure);
            } catch (RuntimeException ignored) {
                // Keep hot reload loop resilient to faulty error observers.
            }
        }
    }

    private static String firstErrorMessage(Diagnostic.Bag diagnostics) {
        if (diagnostics == null) {
            return "Unknown XML parse error";
        }
        for (Diagnostic d : diagnostics.all()) {
            if (d.severity() == Diagnostic.Severity.ERROR) {
                return d.toString();
            }
        }
        return "XML validation failed";
    }
}
