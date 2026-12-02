package dev.kairo.platform.web;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.form.FormController;
import dev.kairo.components.input.InputComponents;
import dev.kairo.components.list.KairoListDiff;
import dev.kairo.components.navigation.NavigationComponents;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.navigation.Router;
import dev.kairo.renderer.web.WebRenderer;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.KairoRuntime;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Manages per-tab KairoRuntime sessions, WebRenderer instances, and patch sequencing for Kairo Web.
 */
public final class WebSessionManager {
    public static final class Session {
        private final String sessionId;
        private final String reconnectToken;
        private final KairoRuntime runtime;
        private final WebRenderer renderer;
        private final ResourceManager resourceManager;
        private long sequence = 0;

        public Session(String sessionId, String reconnectToken, KairoRuntime runtime, WebRenderer renderer, ResourceManager resourceManager) {
            this.sessionId = sessionId;
            this.reconnectToken = reconnectToken;
            this.runtime = runtime;
            this.renderer = renderer;
            this.resourceManager = resourceManager;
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
        }
    }

    private final Map<String, Session> sessions = new LinkedHashMap<>();
    private final ResourceManager resourceManager;
    private final ComponentRegistry registry;
    private final dev.kairo.ir.IRDocument cachedRoutesDoc;
    private final CssStylesheet cachedStylesheet;

    public WebSessionManager(ResourceManager resourceManager) {
        this.resourceManager = resourceManager;
        this.registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        FormController.registerAll(registry);
        KairoListDiff.registerAll(registry);
        Router.registerAll(registry);
        NavigationComponents.registerAll(registry);

        String routesXml = resolveFirstAvailableText(resourceManager, new String[] { "kairo/routes.xml", "routes.xml" });
        String css = resolveFirstAvailableText(resourceManager, new String[] { "kairo/app.css", "app.css", "kairo/login.css", "login.css" });
        logInfo("Preloaded resources: routesXml="
                + (routesXml != null ? routesXml.length() + " chars" : "MISSING")
                + ", css=" + (css != null ? css.length() + " chars" : "none"));
        this.cachedRoutesDoc = routesXml != null ? new dev.kairo.xml.KairoXmlParser().parseDocument("<routes.xml>", routesXml) : null;
        this.cachedStylesheet = css != null ? new KairoCssParser().parse(css) : CssStylesheet.empty();
    }

    public synchronized Session createSession(String initialPath, int width, int height) {
        long startNs = System.nanoTime();
        String sessionId = UUID.randomUUID().toString();
        String reconnectToken = UUID.randomUUID().toString();
        logInfo("Creating session " + sessionId + " (path=" + initialPath + ", viewport=" + width + "x" + height + ")");

        WebRenderer renderer = new WebRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setResourceManager(resourceManager);

        int w = width > 0 ? width : 1280;
        int h = height > 0 ? height : 800;
        LayoutConstraints viewport = LayoutConstraints.fixed(w, h);

        if (cachedRoutesDoc != null) {
            try {
                runtime.mountRoutes(cachedRoutesDoc, cachedStylesheet, viewport);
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

        Session session = new Session(sessionId, reconnectToken, runtime, renderer, resourceManager);
        sessions.put(sessionId, session);
        long elapsedMs = Math.max(1L, (System.nanoTime() - startNs) / 1_000_000L);
        logInfo("Session " + sessionId + " ready in " + elapsedMs + "ms (activeSessions=" + sessions.size() + ")");
        return session;
    }

    public synchronized Session getSession(String sessionId) {
        return sessions.get(sessionId);
    }

    public synchronized void removeSession(String sessionId) {
        Session s = sessions.remove(sessionId);
        if (s != null) {
            s.destroy();
            logInfo("Session " + sessionId + " removed (activeSessions=" + sessions.size() + ")");
        }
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
