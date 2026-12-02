package dev.kairo.xml;

import dev.kairo.ir.IRDocument;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Hot reloader for XML fragments that detects changes in XML source content,
 * re-parses and validates them, and pushes live updates to the Kairo runtime/renderer.
 */
public final class XmlHotReloader {
    private final KairoXmlParser parser = new KairoXmlParser();
    private final Map<String, String> fragmentCache = new ConcurrentHashMap<>();
    private Consumer<IRDocument> reloadListener = doc -> {};

    public void setReloadListener(Consumer<IRDocument> listener) {
        this.reloadListener = listener != null ? listener : doc -> {};
    }

    public IRDocument reload(String fileName, String newXmlSource) {
        String cached = fragmentCache.get(fileName);
        if (cached != null && cached.equals(newXmlSource)) {
            return null;
        }
        fragmentCache.put(fileName, newXmlSource != null ? newXmlSource : "");
        IRDocument doc = parser.parseDocument(fileName, newXmlSource);
        if (doc.diagnostics().hasErrors()) {
            return doc;
        }
        reloadListener.accept(doc);
        return doc;
    }

    public boolean isCached(String fileName, String xmlSource) {
        String cached = fragmentCache.get(fileName);
        return cached != null && cached.equals(xmlSource);
    }

    public void clear() {
        fragmentCache.clear();
    }
}
