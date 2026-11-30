package dev.kairo.platform.web;

import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpHandler;
import com.sun.net.httpserver.HttpServer;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.resources.ResourceManager;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.Executors;

/**
 * Pure Java 17 HTTP and WebSocket server hosting Kairo Web applications.
 */
public final class KairoWebServer {
    private final int port;
    private final ResourceManager resourceManager;
    private final WebSessionManager sessionManager;
    private HttpServer httpServer;

    public KairoWebServer(int port, ResourceManager resourceManager) {
        this.port = port;
        this.resourceManager = resourceManager;
        this.sessionManager = new WebSessionManager(resourceManager);
    }

    public void start() throws IOException {
        httpServer = HttpServer.create(new InetSocketAddress(port), 0);
        httpServer.setExecutor(Executors.newCachedThreadPool());

        httpServer.createContext("/", new StaticHtmlHandler());
        httpServer.createContext("/assets/", new AssetHandler(resourceManager));
        httpServer.createContext("/ws", new WebSocketHandler(sessionManager));

        httpServer.start();
    }

    public void stop() {
        if (httpServer != null) {
            httpServer.stop(0);
        }
    }

    public int port() {
        return port;
    }

    private static final class StaticHtmlHandler implements HttpHandler {
        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String html = """
                    <!DOCTYPE html>
                    <html lang="pt" class="dark">
                    <head>
                        <meta charset="UTF-8">
                        <meta name="viewport" content="width=device-width, initial-scale=1.0">
                        <title>Kairo Web — UI Declarativa Java</title>
                        <script src="https://cdn.tailwindcss.com"></script>
                        <script>
                            tailwind.config = {
                                darkMode: 'class',
                                theme: { extend: { colors: { primary: '#4F46E5' } } }
                            };
                        </script>
                        <style>
                            body { background-color: #09090B; color: #F4F4F5; font-family: system-ui, -apple-system, sans-serif; overflow: hidden; margin: 0; padding: 0; }
                        </style>
                    </head>
                    <body>
                        <div id="kairo-root" class="relative w-screen h-screen overflow-hidden bg-[#09090B]"></div>
                        <script>
                            const wsProtocol = window.location.protocol === 'https:' ? 'wss:' : 'ws:';
                            const wsUrl = wsProtocol + '//' + window.location.host + '/ws?path=' + encodeURIComponent(window.location.pathname);
                            const ws = new WebSocket(wsUrl);
                            
                            const root = document.getElementById('kairo-root');
                            const domNodes = new Map();

                            ws.onopen = () => {
                                ws.send(JSON.stringify({ type: 'hello', width: window.innerWidth, height: window.innerHeight }));
                            };

                            ws.onmessage = (event) => {
                                try {
                                    const msg = JSON.parse(event.data);
                                    if (msg.type === 'patchBatch') {
                                        for (const patch of msg.patches) {
                                            applyPatch(patch);
                                        }
                                    } else if (msg.type === 'routeSync') {
                                        if (msg.path && window.location.pathname !== msg.path) {
                                            window.history.pushState({}, '', msg.path);
                                        }
                                    }
                                } catch (err) {
                                    console.error('Kairo WS Error:', err);
                                }
                            };

                            window.addEventListener('resize', () => {
                                if (ws.readyState === WebSocket.OPEN) {
                                    ws.send(JSON.stringify({ type: 'viewportResize', width: window.innerWidth, height: window.innerHeight }));
                                }
                            });

                            window.addEventListener('popstate', () => {
                                if (ws.readyState === WebSocket.OPEN) {
                                    ws.send(JSON.stringify({ type: 'historyPop', path: window.location.pathname }));
                                }
                            });

                            function applyPatch(patch) {
                                if (patch.op === 'create') {
                                    let el = document.createElement(getTagForComponent(patch.componentType));
                                    el.id = 'k_' + patch.id;
                                    el.className = 'absolute box-border transition-all duration-75 select-none';
                                    domNodes.set(patch.id, el);
                                    root.appendChild(el);
                                } else if (patch.op === 'updateBounds') {
                                    let el = domNodes.get(patch.id);
                                    if (el) {
                                        el.style.left = patch.x + 'px';
                                        el.style.top = patch.y + 'px';
                                        el.style.width = patch.width + 'px';
                                        el.style.height = patch.height + 'px';
                                    }
                                } else if (patch.op === 'updateProp') {
                                    let el = domNodes.get(patch.id);
                                    if (el) {
                                        if (patch.property === 'text' || patch.property === 'value') {
                                            if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') {
                                                if (document.activeElement !== el) el.value = patch.value;
                                            } else {
                                                el.textContent = patch.value;
                                            }
                                        } else if (patch.property === 'placeholder') {
                                            el.placeholder = patch.value;
                                        }
                                    }
                                } else if (patch.op === 'insertChild') {
                                    let parent = domNodes.get(patch.parentId);
                                    let child = domNodes.get(patch.childId);
                                    if (parent && child) {
                                        parent.appendChild(child);
                                    }
                                } else if (patch.op === 'removeNode') {
                                    let el = domNodes.get(patch.id);
                                    if (el) {
                                        el.remove();
                                        domNodes.delete(patch.id);
                                    }
                                }
                            }

                            function getTagForComponent(type) {
                                if (type === 'Input' || type === 'TextArea') return 'input';
                                if (type === 'Button') return 'button';
                                if (type === 'Image') return 'img';
                                return 'div';
                            }
                        </script>
                    </body>
                    </html>
                    """;
            byte[] bytes = html.getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().set("Content-Type", "text/html; charset=UTF-8");
            exchange.sendResponseHeaders(200, bytes.length);
            try (OutputStream os = exchange.getResponseBody()) {
                os.write(bytes);
            }
        }
    }

    private static final class AssetHandler implements HttpHandler {
        private final ResourceManager rm;

        public AssetHandler(ResourceManager rm) {
            this.rm = rm;
        }

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String uri = exchange.getRequestURI().getPath();
            String path = uri.startsWith("/assets/") ? uri.substring(8) : uri;
            Optional<ResourceManager.LocalResource> res = rm.resolve(path);
            if (res.isEmpty()) {
                res = rm.resolve("kairo/" + path);
            }
            if (res.isPresent()) {
                byte[] data = res.get().copyBytes();
                String mime = path.endsWith(".svg") ? "image/svg+xml" : (path.endsWith(".png") ? "image/png" : "text/plain");
                exchange.getResponseHeaders().set("Content-Type", mime);
                exchange.sendResponseHeaders(200, data.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(data);
                }
            } else {
                exchange.sendResponseHeaders(404, -1);
            }
        }
    }

    private static final class WebSocketHandler implements HttpHandler {
        private final WebSessionManager sessionManager;

        public WebSocketHandler(WebSessionManager sessionManager) {
            this.sessionManager = sessionManager;
        }

        @Override
        public void handle(HttpExchange exchange) throws IOException {
            String upgrade = exchange.getRequestHeaders().getFirst("Upgrade");
            if (upgrade == null || !upgrade.equalsIgnoreCase("websocket")) {
                exchange.sendResponseHeaders(400, -1);
                return;
            }

            String key = exchange.getRequestHeaders().getFirst("Sec-WebSocket-Key");
            String acceptKey = computeWebSocketAccept(key);

            exchange.getResponseHeaders().set("Upgrade", "websocket");
            exchange.getResponseHeaders().set("Connection", "Upgrade");
            exchange.getResponseHeaders().set("Sec-WebSocket-Accept", acceptKey);
            exchange.sendResponseHeaders(101, 0);

            try (InputStream in = exchange.getRequestBody(); OutputStream out = exchange.getResponseBody()) {
                String query = exchange.getRequestURI().getQuery();
                String path = "/";
                if (query != null && query.contains("path=")) {
                    path = java.net.URLDecoder.decode(query.split("path=")[1].split("&")[0], StandardCharsets.UTF_8);
                }

                WebSessionManager.Session session = sessionManager.createSession(path, 1280, 800);
                session.renderer().setPatchListener(patches -> {
                    try {
                        String json = WebServerProtocol.encodePatchBatch(session.sessionId(), session.nextSeq(), patches);
                        sendWebSocketMessage(out, json);
                    } catch (IOException ignored) {}
                });

                // Send initial welcome & pending patches
                String welcome = WebServerProtocol.encodeWelcome(session.sessionId(), session.reconnectToken(), "web-dom");
                sendWebSocketMessage(out, welcome);
                List<RenderPatch> initialPatches = session.renderer().drainPendingPatches();
                if (!initialPatches.isEmpty()) {
                    sendWebSocketMessage(out, WebServerProtocol.encodePatchBatch(session.sessionId(), session.nextSeq(), initialPatches));
                }

                byte[] buffer = new byte[1024];
                while (true) {
                    int b1 = in.read();
                    if (b1 == -1) break;
                    int b2 = in.read();
                    if (b2 == -1) break;

                    boolean masked = (b2 & 0x80) != 0;
                    long payloadLength = b2 & 0x7F;
                    if (payloadLength == 126) {
                        payloadLength = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF);
                    } else if (payloadLength == 127) {
                        payloadLength = 0;
                        for (int i = 0; i < 8; i++) payloadLength = (payloadLength << 8) | (in.read() & 0xFF);
                    }

                    byte[] masks = new byte[4];
                    if (masked) {
                        for (int i = 0; i < 4; i++) masks[i] = (byte) in.read();
                    }

                    byte[] payload = new byte[(int) payloadLength];
                    int read = 0;
                    while (read < payloadLength) {
                        int r = in.read(payload, read, (int) payloadLength - read);
                        if (r == -1) break;
                        read += r;
                    }

                    if (masked) {
                        for (int i = 0; i < payload.length; i++) {
                            payload[i] = (byte) (payload[i] ^ masks[i % 4]);
                        }
                    }

                    String text = new String(payload, StandardCharsets.UTF_8);
                    UIEvent event = WebServerProtocol.parseUiEvent(text);
                    if (event != null) {
                        session.renderer().dispatchEvent(event);
                    } else if (text.contains("viewportResize")) {
                        // Handle viewport resize
                        try {
                            int w = Integer.parseInt(WebServerProtocol.extractJsonField(text, "width"));
                            int h = Integer.parseInt(WebServerProtocol.extractJsonField(text, "height"));
                            session.runtime().updateViewport(LayoutConstraints.fixed(w, h));
                        } catch (Throwable ignored) {}
                    }
                }
                sessionManager.removeSession(session.sessionId());
            } catch (Throwable ignored) {}
        }

        private static String computeWebSocketAccept(String key) {
            try {
                MessageDigest md = MessageDigest.getInstance("SHA-1");
                byte[] hash = md.digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").getBytes(StandardCharsets.US_ASCII));
                return Base64.getEncoder().encodeToString(hash);
            } catch (java.security.NoSuchAlgorithmException e) {
                throw new RuntimeException(e);
            }
        }

        private static synchronized void sendWebSocketMessage(OutputStream out, String message) throws IOException {
            byte[] data = message.getBytes(StandardCharsets.UTF_8);
            out.write(0x81); // Text frame
            if (data.length <= 125) {
                out.write(data.length);
            } else if (data.length <= 65535) {
                out.write(126);
                out.write((data.length >> 8) & 0xFF);
                out.write(data.length & 0xFF);
            } else {
                out.write(127);
                for (int i = 7; i >= 0; i--) {
                    out.write((data.length >> (8 * i)) & 0xFF);
                }
            }
            out.write(data);
            out.flush();
        }
    }
}
