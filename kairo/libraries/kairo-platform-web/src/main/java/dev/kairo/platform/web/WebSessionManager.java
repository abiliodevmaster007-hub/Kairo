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

import java.util.LinkedHashMap;
import java.util.List;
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
            } catch (Throwable ignored) {}
        }
    }

    private final Map<String, Session> sessions = new LinkedHashMap<>();
    private final ResourceManager resourceManager;
    private final ComponentRegistry registry;

    public WebSessionManager(ResourceManager resourceManager) {
        this.resourceManager = resourceManager;
        this.registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        FormController.registerAll(registry);
        KairoListDiff.registerAll(registry);
        Router.registerAll(registry);
        NavigationComponents.registerAll(registry);
    }

    public synchronized Session createSession(String initialPath, int width, int height) {
        String sessionId = UUID.randomUUID().toString();
        String reconnectToken = UUID.randomUUID().toString();

        WebRenderer renderer = new WebRenderer();
        KairoRuntime runtime = new KairoRuntime(registry, renderer);
        runtime.setResourceManager(resourceManager);

        String routesXml = resolveFirstAvailableText(resourceManager, new String[] { "kairo/routes.xml", "routes.xml" });
        String css = resolveFirstAvailableText(resourceManager, new String[] { "kairo/app.css", "app.css", "kairo/login.css", "login.css" });
        CssStylesheet stylesheet = css != null ? new KairoCssParser().parse(css) : CssStylesheet.empty();

        int w = width > 0 ? width : 1280;
        int h = height > 0 ? height : 800;
        LayoutConstraints viewport = LayoutConstraints.fixed(w, h);

        if (routesXml != null) {
            runtime.mountRoutes(routesXml, stylesheet, viewport);
            if (initialPath != null && !initialPath.isBlank() && !"/".equals(initialPath)) {
                runtime.navigation().to(initialPath);
            }
        }

        Session session = new Session(sessionId, reconnectToken, runtime, renderer, resourceManager);
        sessions.put(sessionId, session);
        return session;
    }

    public synchronized Session getSession(String sessionId) {
        return sessions.get(sessionId);
    }

    public synchronized void removeSession(String sessionId) {
        Session s = sessions.remove(sessionId);
        if (s != null) {
            s.destroy();
        }
    }

    private static String resolveFirstAvailableText(ResourceManager rm, String[] candidates) {
        if (rm == null || candidates == null) return null;
        for (String path : candidates) {
            if (path == null || path.isBlank()) continue;
            Optional<String> found = rm.resolveText(path);
            if (found.isPresent()) return found.get();
        }
        return null;
    }
}
