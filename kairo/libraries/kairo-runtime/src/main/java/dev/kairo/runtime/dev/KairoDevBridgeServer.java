package dev.kairo.runtime.dev;

import dev.kairo.resources.OverlayResourceLoader;
import dev.kairo.xml.XmlDirectoryWatcher;
import dev.kairo.xml.XmlHotReloader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Debug-only host WebSocket server bound strictly to 127.0.0.1 for streaming live XML/CSS
 * edits and deletions over adb reverse into a running Android Kairo application.
 */
public final class KairoDevBridgeServer implements AutoCloseable {
    private static final class ClientConnection {
        final Socket socket;
        final OutputStream out;
        final Object writeLock = new Object();

        ClientConnection(Socket socket, OutputStream out) {
            this.socket = socket;
            this.out = out;
        }
    }

    private final Path watchDir;
    private final int requestedPort;
    private final String sessionToken;
    private final XmlHotReloader hotReloader;
    private final CopyOnWriteArrayList<ClientConnection> clients = new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<DevBridgeProtocol.ReloadResultMessage>> resultListeners =
            new CopyOnWriteArrayList<>();
    private final CopyOnWriteArrayList<Consumer<String>> clientConnectListeners = new CopyOnWriteArrayList<>();
    private final AtomicBoolean running = new AtomicBoolean(false);

    private ServerSocket serverSocket;
    private XmlDirectoryWatcher watcher;
    private ExecutorService executor;
    private Thread acceptThread;

    public KairoDevBridgeServer(Path projectOrResDir, int requestedPort, String sessionToken) {
        this.watchDir = resolveWatchRoot(Objects.requireNonNull(projectOrResDir, "projectDir cannot be null"));
        this.requestedPort = Math.max(0, requestedPort);
        if (sessionToken == null || sessionToken.trim().isEmpty()) {
            throw new IllegalArgumentException("sessionToken cannot be null or blank");
        }
        this.sessionToken = sessionToken.trim();
        this.hotReloader = new XmlHotReloader();
    }

    public static Path resolveWatchRoot(Path rawDir) {
        Path normalized = rawDir.toAbsolutePath().normalize();
        Path androidResKairo = normalized.resolve("src/main/res/kairo");
        if (Files.isDirectory(androidResKairo)) {
            return androidResKairo;
        }
        Path nestedKairo = normalized.resolve("kairo");
        if (Files.isDirectory(nestedKairo) && Files.isRegularFile(nestedKairo.resolve("routes.xml"))) {
            return nestedKairo;
        }
        return normalized;
    }

    public Path watchDir() {
        return watchDir;
    }

    public int port() {
        return serverSocket != null ? serverSocket.getLocalPort() : requestedPort;
    }

    public boolean isRunning() {
        return running.get();
    }

    public int connectedClientCount() {
        return clients.size();
    }

    public XmlDirectoryWatcher watcher() {
        return watcher;
    }

    public void addReloadResultListener(Consumer<DevBridgeProtocol.ReloadResultMessage> listener) {
        if (listener != null) {
            resultListeners.add(listener);
        }
    }

    public void addClientConnectedListener(Consumer<String> listener) {
        if (listener != null) {
            clientConnectListeners.add(listener);
        }
    }

    public synchronized void start() throws IOException {
        if (running.get()) {
            return;
        }
        serverSocket = new ServerSocket();
        serverSocket.setReuseAddress(true);
        InetAddress loopback = InetAddress.getByName("127.0.0.1");
        serverSocket.bind(new InetSocketAddress(loopback, requestedPort));

        watcher = new XmlDirectoryWatcher(watchDir, hotReloader, 45L);
        watcher.primeBaseline();

        hotReloader.addEventListener(event -> {
            String canonical = canonicalSafe(event.fileName());
            if (canonical != null) {
                broadcastJson(DevBridgeProtocol.encodeResourceChanged(canonical, event.source(), event.version()));
            }
        });
        hotReloader.addErrorListener(failure -> {
            if (failure == null || failure.kind() == XmlHotReloader.ResourceKind.UNKNOWN) {
                return;
            }
            String canonical = canonicalSafe(failure.fileName());
            if (canonical == null) {
                return;
            }
            String source = hotReloader.lastSeenSource(failure.fileName());
            if (source == null) {
                try {
                    Path p = watchDir.resolve(canonical);
                    if (Files.isRegularFile(p)) {
                        source = new String(readFileBytes(p), StandardCharsets.UTF_8);
                    }
                } catch (IOException ignored) {
                    // Best-effort read of offending source
                }
            }
            if (source != null) {
                broadcastJson(DevBridgeProtocol.encodeResourceChanged(canonical, source, failure.timestampMillis()));
            }
        });
        hotReloader.addDeleteListener(event -> {
            String canonical = canonicalSafe(event.fileName());
            if (canonical != null) {
                broadcastJson(DevBridgeProtocol.encodeResourceDeleted(canonical, event.version()));
            }
        });

        watcher.start();
        executor = Executors.newCachedThreadPool(r -> {
            Thread t = new Thread(r, "kairo-dev-bridge-client");
            t.setDaemon(true);
            return t;
        });
        running.set(true);

        acceptThread = new Thread(this::acceptLoop, "kairo-dev-bridge-accept");
        acceptThread.setDaemon(true);
        acceptThread.start();
    }

    public synchronized void stop() {
        if (!running.compareAndSet(true, false) && serverSocket == null && watcher == null) {
            return;
        }
        if (watcher != null) {
            watcher.close();
            watcher = null;
        }
        for (ClientConnection conn : clients) {
            try {
                DevBridgeProtocol.sendServerFrame(conn.out, conn.writeLock, 0x8, new byte[0]);
            } catch (IOException ignored) {
                // Best effort close frame
            }
            try {
                conn.socket.close();
            } catch (IOException ignored) {
                // Ignore socket close failure
            }
        }
        clients.clear();
        if (serverSocket != null) {
            try {
                serverSocket.close();
            } catch (IOException ignored) {
                // Ignore serverSocket close failure
            }
            serverSocket = null;
        }
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    @Override
    public void close() {
        stop();
    }

    private void acceptLoop() {
        while (running.get() && serverSocket != null && !serverSocket.isClosed()) {
            try {
                Socket client = serverSocket.accept();
                ExecutorService pool = executor;
                if (pool != null && running.get()) {
                    pool.submit(() -> handleClient(client));
                } else {
                    client.close();
                }
            } catch (IOException ex) {
                if (running.get()) {
                    // Socket error during accept while running
                }
            }
        }
    }

    private void handleClient(Socket socket) {
        ClientConnection registered = null;
        try (socket) {
            socket.setTcpNoDelay(true);
            InputStream in = socket.getInputStream();
            OutputStream out = socket.getOutputStream();

            DevBridgeProtocol.HttpHeaders request = DevBridgeProtocol.readHttpRequestHead(in);
            if (request == null) {
                return;
            }
            String pathOnly = request.target();
            int qIdx = pathOnly.indexOf('?');
            if (qIdx >= 0) {
                pathOnly = pathOnly.substring(0, qIdx);
            }

            if (!"GET".equalsIgnoreCase(request.method()) || !DevBridgeProtocol.WS_PATH.equals(pathOnly)) {
                DevBridgeProtocol.writeHttpResponse(out, 404, "Not Found", "text/plain",
                        "Not Found".getBytes(StandardCharsets.UTF_8));
                return;
            }

            String presentedToken = request.headers().get(DevBridgeProtocol.HEADER_TOKEN);
            if (!DevBridgeProtocol.constantTimeEquals(sessionToken, presentedToken)) {
                DevBridgeProtocol.writeHttpResponse(out, 401, "Unauthorized", "text/plain",
                        "Unauthorized".getBytes(StandardCharsets.UTF_8));
                return;
            }

            String upgrade = request.headers().get("upgrade");
            String wsKey = request.headers().get("sec-websocket-key");
            if (!"websocket".equalsIgnoreCase(upgrade) || wsKey == null || wsKey.trim().isEmpty()) {
                DevBridgeProtocol.writeHttpResponse(out, 400, "Bad Request", "text/plain",
                        "Bad WebSocket Upgrade".getBytes(StandardCharsets.UTF_8));
                return;
            }

            String accept = DevBridgeProtocol.computeWebSocketAccept(wsKey);
            String handshake = "HTTP/1.1 101 Switching Protocols\r\n"
                    + "Upgrade: websocket\r\n"
                    + "Connection: Upgrade\r\n"
                    + "Sec-WebSocket-Accept: " + accept + "\r\n\r\n";
            out.write(handshake.getBytes(StandardCharsets.US_ASCII));
            out.flush();

            registered = new ClientConnection(socket, out);
            clients.add(registered);

            sendBaseline(registered);
            String remote = String.valueOf(socket.getRemoteSocketAddress());
            for (Consumer<String> listener : clientConnectListeners) {
                listener.accept(remote);
            }

            while (running.get() && !socket.isClosed()) {
                DevBridgeProtocol.WsFrame frame = DevBridgeProtocol.readFrame(in);
                if (frame == null) {
                    break;
                }
                if (frame.opcode() == 0x8) {
                    DevBridgeProtocol.sendServerFrame(out, registered.writeLock, 0x8, new byte[0]);
                    break;
                }
                if (frame.opcode() == 0x9) {
                    DevBridgeProtocol.sendServerFrame(out, registered.writeLock, 0xA, frame.payload());
                    continue;
                }
                if (frame.opcode() == 0x1) {
                    String json = new String(frame.payload(), StandardCharsets.UTF_8);
                    handleClientMessage(json);
                }
            }
        } catch (IOException ignored) {
            // Normal disconnect or server shutdown
        } finally {
            if (registered != null) {
                clients.remove(registered);
            }
        }
    }

    private void sendBaseline(ClientConnection conn) throws IOException {
        Map<String, String> cleanFiles = new LinkedHashMap<>();
        XmlDirectoryWatcher w = watcher;
        if (w != null) {
            Map<String, String> snapshot = w.snapshotTrackedFiles();
            for (Map.Entry<String, String> entry : snapshot.entrySet()) {
                String canonical = canonicalSafe(entry.getKey());
                if (canonical != null && entry.getValue() != null) {
                    cleanFiles.put(canonical, entry.getValue());
                }
            }
        }
        String payload = DevBridgeProtocol.encodeBaseline(cleanFiles, System.currentTimeMillis());
        DevBridgeProtocol.sendServerFrame(conn.out, conn.writeLock, 0x1, payload.getBytes(StandardCharsets.UTF_8));
    }

    private void broadcastJson(String json) {
        if (!running.get() || json == null) {
            return;
        }
        byte[] bytes = json.getBytes(StandardCharsets.UTF_8);
        for (ClientConnection conn : clients) {
            try {
                DevBridgeProtocol.sendServerFrame(conn.out, conn.writeLock, 0x1, bytes);
            } catch (IOException ex) {
                clients.remove(conn);
                try {
                    conn.socket.close();
                } catch (IOException ignored) {
                    // Ignore close error
                }
            }
        }
    }

    private void handleClientMessage(String json) {
        Map<String, Object> msg = DevBridgeProtocol.parseJsonObject(json);
        String type = DevBridgeProtocol.stringField(msg, "type");
        if ("reloadResult".equals(type)) {
            DevBridgeProtocol.ReloadResultMessage result = DevBridgeProtocol.decodeReloadResult(msg);
            for (Consumer<DevBridgeProtocol.ReloadResultMessage> listener : resultListeners) {
                listener.accept(result);
            }
        }
    }

    private static String canonicalSafe(String rawPath) {
        if (rawPath == null || rawPath.trim().isEmpty()) {
            return null;
        }
        try {
            return OverlayResourceLoader.canonicalKey(rawPath);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private static byte[] readFileBytes(Path file) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        try (InputStream in = Files.newInputStream(file)) {
            int n;
            while ((n = in.read(buf)) >= 0) {
                if (n > 0) {
                    out.write(buf, 0, n);
                }
            }
        }
        return out.toByteArray();
    }
}
