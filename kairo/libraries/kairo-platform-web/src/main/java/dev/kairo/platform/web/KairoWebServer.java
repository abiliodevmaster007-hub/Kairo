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
import java.time.Instant;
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
        logInfo("HTTP/WebSocket server listening on port " + port);
    }

    public void stop() {
        if (httpServer != null) {
            logInfo("Stopping HTTP/WebSocket server on port " + port);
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
            logInfo("HTTP " + exchange.getRequestMethod() + " " + exchange.getRequestURI() + " -> 200 (index.html)");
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
            if (!res.isPresent()) {
                res = rm.resolve("kairo/" + path);
            }
            if (res.isPresent()) {
                byte[] data = res.get().copyBytes();
                String mime = path.endsWith(".svg") ? "image/svg+xml" : (path.endsWith(".png") ? "image/png" : "text/plain");
                logInfo("HTTP GET " + uri + " -> 200 (" + data.length + " bytes, " + mime + ")");
                exchange.getResponseHeaders().set("Content-Type", mime);
                exchange.sendResponseHeaders(200, data.length);
                try (OutputStream os = exchange.getResponseBody()) {
                    os.write(data);
                }
            } else {
                logWarn("HTTP GET " + uri + " -> 404 (asset not found)");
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
                logWarn("WS handshake rejected -> 400 (Upgrade=" + upgrade + ", uri=" + exchange.getRequestURI() + ")");
                exchange.sendResponseHeaders(400, -1);
                return;
            }

            String key = exchange.getRequestHeaders().getFirst("Sec-WebSocket-Key");
            if (key == null || key.isBlank()) {
                logWarn("WS handshake rejected -> 400 (missing Sec-WebSocket-Key)");
                exchange.sendResponseHeaders(400, -1);
                return;
            }
            String acceptKey = computeWebSocketAccept(key);

            exchange.getResponseHeaders().set("Upgrade", "websocket");
            exchange.getResponseHeaders().set("Connection", "Upgrade");
            exchange.getResponseHeaders().set("Sec-WebSocket-Accept", acceptKey);
            exchange.sendResponseHeaders(101, 0);

            WebSessionManager.Session session = null;
            try (InputStream in = exchange.getRequestBody(); OutputStream out = exchange.getResponseBody()) {
                String query = exchange.getRequestURI().getQuery();
                String path = "/";
                if (query != null && query.contains("path=")) {
                    path = java.net.URLDecoder.decode(query.split("path=")[1].split("&")[0], StandardCharsets.UTF_8);
                }
                logInfo("WS upgraded -> 101 (path=" + path + ")");

                session = sessionManager.createSession(path, 1280, 800);
                final WebSessionManager.Session activeSession = session;
                activeSession.renderer().setPatchListener(patches -> {
                    try {
                        String json = WebServerProtocol.encodePatchBatch(activeSession.sessionId(), activeSession.nextSeq(), patches);
                        sendWebSocketMessage(out, json);
                    } catch (IOException ex) {
                        logError("WS failed sending patch batch for session " + activeSession.sessionId(), ex);
                    }
                });

                // Send initial welcome & pending patches
                String welcome = WebServerProtocol.encodeWelcome(activeSession.sessionId(), activeSession.reconnectToken(), "web-dom");
                sendWebSocketMessage(out, welcome);
                List<RenderPatch> initialPatches = activeSession.renderer().drainPendingPatches();
                logInfo("WS session " + activeSession.sessionId() + " initial patches=" + initialPatches.size());
                if (!initialPatches.isEmpty()) {
                    sendWebSocketMessage(out, WebServerProtocol.encodePatchBatch(activeSession.sessionId(), activeSession.nextSeq(), initialPatches));
                }

                while (true) {
                    int b1 = in.read();
                    if (b1 == -1) break;
                    int b2 = in.read();
                    if (b2 == -1) break;

                    int opcode = b1 & 0x0F;
                    if (opcode == 8) {
                        logInfo("WS close frame received for session " + activeSession.sessionId());
                        break;
                    }

                    boolean masked = (b2 & 0x80) != 0;
                    long payloadLength = b2 & 0x7F;
                    if (payloadLength == 126) {
                        payloadLength = ((in.read() & 0xFF) << 8) | (in.read() & 0xFF);
                    } else if (payloadLength == 127) {
                        payloadLength = 0;
                        for (int i = 0; i < 8; i++) payloadLength = (payloadLength << 8) | (in.read() & 0xFF);
                    }
                    if (payloadLength < 0 || payloadLength > 10_485_760L) {
                        logWarn("WS rejected oversized frame (" + payloadLength + " bytes) on session " + activeSession.sessionId());
                        break;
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

                    if (opcode == 9 || opcode == 10) {
                        continue;
                    }

                    String text = new String(payload, StandardCharsets.UTF_8);
                    UIEvent event = WebServerProtocol.parseUiEvent(text);
                    if (event != null) {
                        activeSession.renderer().dispatchEvent(event);
                    } else if (text.contains("viewportResize")) {
                        try {
                            int w = Integer.parseInt(WebServerProtocol.extractJsonField(text, "width"));
                            int h = Integer.parseInt(WebServerProtocol.extractJsonField(text, "height"));
                            activeSession.runtime().updateViewport(LayoutConstraints.fixed(w, h));
                            logInfo("WS session " + activeSession.sessionId() + " viewport resized to " + w + "x" + h);
                        } catch (Throwable ex) {
                            logError("WS viewportResize parse error on session " + activeSession.sessionId(), ex);
                        }
                    } else if (text.contains("historyPop")) {
                        String nextPath = WebServerProtocol.extractJsonField(text, "path");
                        if (nextPath != null && !nextPath.isBlank()) {
                            boolean ok = activeSession.runtime().navigation().to(nextPath);
                            logInfo("WS session " + activeSession.sessionId() + " historyPop -> " + nextPath + " (" + ok + ")");
                        }
                    } else if (!text.contains("\"hello\"")) {
                        logWarn("WS session " + activeSession.sessionId() + " unhandled message: " + text);
                    }
                }
            } catch (Throwable ex) {
                logError("WS connection error" + (session != null ? " (session=" + session.sessionId() + ")" : ""), ex);
            } finally {
                if (session != null) {
                    sessionManager.removeSession(session.sessionId());
                }
            }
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
