package dev.kairo.platform.web;

import dev.kairo.async.FileOfflineActionStore;
import dev.kairo.async.OfflineActionStore;
import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.form.FormController;
import dev.kairo.components.input.InputComponents;
import dev.kairo.components.list.KairoListDiff;
import dev.kairo.components.navigation.NavigationComponents;
import dev.kairo.core.CapabilityRegistry;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.extension.runtime.ExtensionManager;
import dev.kairo.inspector.TreeInspector;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.lifecycle.Disposable;
import dev.kairo.navigation.Router;
import dev.kairo.renderer.web.WebRenderer;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.xml.XmlHotReloader;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

/**
 * Manages per-tab KairoRuntime sessions, WebRenderer instances, patch sequencing,
 * and TreeInspector access for Kairo Web and WebSocket DevTools.
 */
public final class WebSessionManager {
    public static final class Session {
        private final String sessionId;
        private final String reconnectToken;
        private final KairoRuntime runtime;
        private final WebRenderer renderer;
        private final ResourceManager resourceManager;
        private final AutoCloseable extensionAttachment;
        private long sequence = 0;

        public Session(String sessionId, String reconnectToken, KairoRuntime runtime, WebRenderer renderer, ResourceManager resourceManager) {
            this(sessionId, reconnectToken, runtime, renderer, resourceManager, null);
        }

        public Session(String sessionId, String reconnectToken, KairoRuntime runtime, WebRenderer renderer, ResourceManager resourceManager, AutoCloseable extensionAttachment) {
            this.sessionId = sessionId;
            this.reconnectToken = reconnectToken;
            this.runtime = runtime;
            this.renderer = renderer;
            this.resourceManager = resourceManager;
            this.extensionAttachment = extensionAttachment;
        }

        public String sessionId() { return sessionId; }
        public String reconnectToken() { return reconnectToken; }
        public KairoRuntime runtime() { return runtime; }
        public WebRenderer renderer() { return renderer; }
        public ResourceManager resourceManager() { return resourceManager; }
        public synchronized long nextSeq() { return ++sequence; }

        public void destroy() {
            try {
                runtime.destroy();
            } catch (Throwable ex) {
                logError("Failed to destroy runtime for session " + sessionId, ex);
            }
            if (extensionAttachment != null) {
                try {
                    extensionAttachment.close();
                } catch (Throwable ex) {
                    logWarn("Failed to detach extension runtime for session " + sessionId + ": " + ex.getMessage());
                }
            }
        }
    }

    private final Map<String, Session> sessions = new LinkedHashMap<>();
    private final CopyOnWriteArrayList<Runnable> sessionListeners = new CopyOnWriteArrayList<>();
    private final ResourceManager resourceManager;
    private final Path offlineStoreDir;
    private final ComponentRegistry registry;
    private final ExtensionManager extensionManager;
    private final XmlHotReloader hotReloader = new XmlHotReloader();
    private final TreeInspector inspector = new TreeInspector();
    private volatile dev.kairo.ir.IRDocument cachedRoutesDoc;
    private volatile CssStylesheet cachedStylesheet;

    public WebSessionManager(ResourceManager resourceManager) {
        this(resourceManager, null);
    }

    public WebSessionManager(ResourceManager resourceManager, Path offlineStoreDir) {
        this.resourceManager = resourceManager;
        this.offlineStoreDir = offlineStoreDir;
        this.registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        FormController.registerAll(registry);
        KairoListDiff.registerAll(registry);
        Router.registerAll(registry);
        NavigationComponents.registerAll(registry);

        this.extensionManager = new ExtensionManager(registry, new CapabilityRegistry());
        try {
            this.extensionManager.discoverClasspath();
            this.extensionManager.validateAll();
            this.extensionManager.loadAll();
            this.extensionManager.initializeAll();
            this.extensionManager.activateAll();
            logInfo("Activated classpath extensions: " + this.extensionManager.listExtensions().size());
        } catch (Throwable ex) {
            logWarn("Classpath extension activation skipped: " + ex.getMessage());
        }

        String routesXml = resolveFirstAvailableText(resourceManager, new String[] { "kairo/routes.xml", "routes.xml" });
        String css = resolveFirstAvailableText(resourceManager, new String[] { "kairo/app.kcss", "app.kcss", "kairo/app.css", "app.css", "kairo/login.css", "login.css" });
        logInfo("Preloaded resources: routesXml="
                + (routesXml != null ? routesXml.length() + " chars" : "MISSING")
                + ", css=" + (css != null ? css.length() + " chars" : "none"));
        this.cachedRoutesDoc = routesXml != null ? new dev.kairo.xml.KairoXmlParser().parseDocument("<routes.xml>", routesXml) : null;
        this.cachedStylesheet = css != null ? new KairoCssParser().parse(css) : CssStylesheet.empty();

        this.hotReloader.addEventListener(event -> {
            if (event == null) return;
            onResourceHotReloaded(event);
        });
    }

    public Session createSession(String initialPath, int width, int height) {
        long startNs = System.nanoTime();
        String sessionId = UUID.randomUUID().toString();
        String reconnectToken = UUID.randomUUID().toString();
        logInfo("Creating session " + sessionId + " (path=" + initialPath + ", viewport=" + width + "x" + height + ")");

        WebRenderer renderer = new WebRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        AutoCloseable extensionAttachment = extensionManager.attachRuntime(runtime);
        runtime.setResourceManager(resourceManager);
        runtime.attachHotReloader(hotReloader);
        if (offlineStoreDir != null) {
            OfflineActionStore store = new FileOfflineActionStore(offlineStoreDir.resolve("kairo-offline-queue.dat"));
            runtime.setOfflineSyncQueue(new OfflineSyncQueue(store));
        }

        int w = width > 0 ? width : 1280;
        int h = height > 0 ? height : 800;
        LayoutConstraints viewport = LayoutConstraints.fixed(w, h);

        dev.kairo.ir.IRDocument routesDocSnapshot;
        CssStylesheet stylesheetSnapshot;
        synchronized (this) {
            routesDocSnapshot = this.cachedRoutesDoc;
            stylesheetSnapshot = this.cachedStylesheet;
        }

        if (routesDocSnapshot != null) {
            try {
                runtime.mountRoutes(routesDocSnapshot, stylesheetSnapshot, viewport);
                logInfo("Session " + sessionId + " mounted initial route: "
                        + (runtime.navigation().currentEntry() != null ? runtime.navigation().currentEntry().routeName() : "<none>"));
                if (initialPath != null && !initialPath.isBlank() && !"/".equals(initialPath)) {
                    boolean navigated = runtime.navigation().to(initialPath);
                    logInfo("Session " + sessionId + " initial navigation to '" + initialPath + "' -> " + navigated);
                }
            } catch (Throwable ex) {
                logError("Session " + sessionId + " failed to mount routes", ex);
                throw ex;
            }
        } else {
            logWarn("Session " + sessionId + " started without routes.xml (checked kairo/routes.xml, routes.xml)");
        }

        Session session = new Session(sessionId, reconnectToken, runtime, renderer, resourceManager, extensionAttachment);
        int activeCount;
        synchronized (this) {
            sessions.put(sessionId, session);
            activeCount = sessions.size();
        }
        long elapsedMs = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
        logInfo("Session " + sessionId + " ready in " + elapsedMs + "ms (activeSessions=" + activeCount + ")");
        notifySessionListeners();
        return session;
    }

    public synchronized Session getSession(String sessionId) {
        return sessions.get(sessionId);
    }

    public synchronized Session latestSession() {
        Session last = null;
        for (Session s : sessions.values()) {
            last = s;
        }
        return last;
    }

    public synchronized List<String> listSessionIds() {
        return Collections.unmodifiableList(new ArrayList<>(sessions.keySet()));
    }

    public Disposable addSessionListener(Runnable listener) {
        Objects.requireNonNull(listener, "listener cannot be null");
        sessionListeners.add(listener);
        return () -> sessionListeners.remove(listener);
    }

    public void removeSession(String sessionId) {
        Session removed;
        int remaining;
        synchronized (this) {
            removed = sessions.remove(sessionId);
            remaining = sessions.size();
        }
        if (removed != null) {
            removed.destroy();
            logInfo("Session " + sessionId + " removed (activeSessions=" + remaining + ")");
            notifySessionListeners();
        }
    }

    public TreeInspector inspector() {
        return inspector;
    }

    public String inspectSessionSnapshotJson(String sessionId) {
        Session target;
        synchronized (this) {
            target = (sessionId != null && !sessionId.isBlank()) ? sessions.get(sessionId) : latestSession();
        }
        if (target == null) {
            return "{\"type\":\"inspectorSnapshot\",\"active\":false,\"sessionId\":null,\"stateEntries\":[],\"tree\":null}";
        }
        return inspector.snapshotJson(target.sessionId(), target.runtime(), target.renderer());
    }

    public String inspectStyleTraceJson(String sessionId, String logicalId) {
        Session target;
        synchronized (this) {
            target = (sessionId != null && !sessionId.isBlank()) ? sessions.get(sessionId) : latestSession();
        }
        if (target == null) {
            return "{\"type\":\"styleTrace\",\"found\":false,\"entries\":[],\"computed\":{}}";
        }
        return inspector.styleTraceJson(target.sessionId(), target.runtime(), logicalId);
    }

    public XmlHotReloader hotReloader() {
        return hotReloader;
    }

    public ExtensionManager extensionManager() {
        return extensionManager;
    }

    public synchronized boolean applyHotReload(String resourcePath, String content) {
        return hotReloader.reloadResource(resourcePath, content);
    }

    private void notifySessionListeners() {
        for (Runnable listener : sessionListeners) {
            try {
                listener.run();
            } catch (RuntimeException ignored) {
                // Listeners must not disrupt session lifecycle
            }
        }
    }

    private synchronized void onResourceHotReloaded(XmlHotReloader.ReloadEvent event) {
        String fileName = event.fileName();
        if (fileName == null) return;
        if (resourceManager != null) {
            try {
                resourceManager.invalidate(fileName);
                if (!fileName.startsWith("kairo/")) {
                    resourceManager.invalidate("kairo/" + fileName);
                }
            } catch (RuntimeException ignored) {
                // Ignore invalid paths outside standard resource root
            }
        }
        String canonical = fileName.startsWith("kairo/") ? fileName.substring("kairo/".length()) : fileName;
        if (event.kind() == XmlHotReloader.ResourceKind.XML && "routes.xml".equals(canonical) && event.document() != null) {
            this.cachedRoutesDoc = event.document();
        } else if (event.kind() == XmlHotReloader.ResourceKind.STYLESHEET) {
            this.cachedStylesheet = new KairoCssParser().parse(event.source());
        }
        logInfo("Hot reload applied for '" + fileName + "' (activeSessions=" + sessions.size() + ")");
    }

    private static String resolveFirstAvailableText(ResourceManager rm, String[] candidates) {
        if (rm == null || candidates == null) return null;
        for (String path : candidates) {
            if (path == null || path.isBlank()) continue;
            Optional<String> found = rm.resolveText(path);
            if (found.isPresent()) {
                logInfo("Resolved resource: " + path);
                return found.get();
            }
        }
        return null;
    }

    private static void logInfo(String message) {
        System.out.println(Instant.now() + " [KairoWeb] [INFO] " + message);
    }

    private static void logWarn(String message) {
        System.err.println(Instant.now() + " [KairoWeb] [WARN] " + message);
    }

    private static void logError(String message, Throwable ex) {
        System.err.println(Instant.now() + " [KairoWeb] [ERROR] " + message + ": " + ex.getMessage());
        ex.printStackTrace(System.err);
    }
}
