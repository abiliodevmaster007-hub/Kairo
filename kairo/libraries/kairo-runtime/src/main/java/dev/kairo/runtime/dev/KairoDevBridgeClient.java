package dev.kairo.runtime.dev;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Lightweight pure-Java RFC-6455 WebSocket client with per-session header authentication,
 * exponential backoff reconnection, and lifecycle-managed clean shutdown.
 */
public final class KairoDevBridgeClient implements AutoCloseable {
    private static final long INITIAL_BACKOFF_MS = 250L;
    private static final long MAX_BACKOFF_MS = 5000L;

    private final String host;
    private final int port;
    private final String sessionToken;
    private final String appId;
    private final KairoDevBridgeSession session;
    private final SecureRandom rng = new SecureRandom();
    private final Object writeLock = new Object();
    private final AtomicBoolean running = new AtomicBoolean(false);
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final CountDownLatch firstConnectAttemptLatch = new CountDownLatch(1);

    private volatile Consumer<String> errorLogger = ignored -> {};
    private volatile Socket activeSocket;
    private volatile OutputStream activeOut;
    private Thread clientThread;

    public KairoDevBridgeClient(
            String host,
            int port,
            String sessionToken,
            String appId,
            KairoDevBridgeSession session) {
        this.host = (host == null || host.trim().isEmpty()) ? "127.0.0.1" : host.trim();
        this.port = port;
        if (sessionToken == null || sessionToken.trim().isEmpty()) {
            throw new IllegalArgumentException("sessionToken cannot be null or blank");
        }
        this.sessionToken = sessionToken.trim();
        this.appId = appId != null ? appId : "";
        this.session = Objects.requireNonNull(session, "session cannot be null");
    }

    public void setErrorLogger(Consumer<String> errorLogger) {
        this.errorLogger = errorLogger != null ? errorLogger : ignored -> {};
    }

    public boolean isRunning() {
        return running.get();
    }

    public boolean isConnected() {
        return connected.get();
    }

    public boolean awaitInitialAttempt(long timeoutMillis) {
        try {
            return firstConnectAttemptLatch.await(Math.max(0L, timeoutMillis), TimeUnit.MILLISECONDS);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            return false;
        }
    }

    public synchronized void start() {
        if (running.get()) {
            return;
        }
        running.set(true);
        clientThread = new Thread(this::connectionLoop, "kairo-android-dev-bridge");
        clientThread.setDaemon(true);
        clientThread.start();
    }

    public synchronized void stop() {
        running.set(false);
        connected.set(false);
        Socket sock = activeSocket;
        activeSocket = null;
        activeOut = null;
        if (sock != null) {
            try {
                sock.close();
            } catch (IOException ignored) {
                // Best effort socket teardown
            }
        }
        Thread t = clientThread;
        clientThread = null;
        if (t != null && Thread.currentThread() != t) {
            t.interrupt();
            try {
                t.join(500L);
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt();
            }
        }
    }

    @Override
    public void close() {
        stop();
    }

    private void connectionLoop() {
        long backoff = INITIAL_BACKOFF_MS;
        while (running.get()) {
            boolean connectedThisRound = false;
            try (Socket socket = new Socket()) {
                socket.connect(new InetSocketAddress(host, port), 3000);
                socket.setTcpNoDelay(true);
                activeSocket = socket;
                InputStream in = socket.getInputStream();
                OutputStream out = socket.getOutputStream();
                activeOut = out;

                String wsKey = DevBridgeProtocol.generateWebSocketClientKey(rng);
                String request = "GET " + DevBridgeProtocol.WS_PATH + " HTTP/1.1\r\n"
                        + "Host: " + host + ":" + port + "\r\n"
                        + "Upgrade: websocket\r\n"
                        + "Connection: Upgrade\r\n"
                        + "Sec-WebSocket-Key: " + wsKey + "\r\n"
                        + "Sec-WebSocket-Version: 13\r\n"
                        + "X-Kairo-Dev-Token: " + sessionToken + "\r\n\r\n";
                out.write(request.getBytes(StandardCharsets.US_ASCII));
                out.flush();

                DevBridgeProtocol.HttpResponseHead resp = DevBridgeProtocol.readHttpResponseHead(in);
                String expectedAccept = DevBridgeProtocol.computeWebSocketAccept(wsKey);
                String actualAccept = resp != null ? resp.headers().get("sec-websocket-accept") : null;
                if (resp == null || resp.statusCode() != 101 || !expectedAccept.equals(actualAccept)) {
                    firstConnectAttemptLatch.countDown();
                    int code = resp != null ? resp.statusCode() : -1;
                    errorLogger.accept("Dev bridge handshake rejected (HTTP " + code + ")");
                    if (code == 401 || code == 403) {
                        // Invalid session token: stop retrying against unauthorized peer.
                        running.set(false);
                        break;
                    }
                    sleepBackoff(backoff);
                    backoff = Math.min(MAX_BACKOFF_MS, backoff * 2L);
                    continue;
                }

                connectedThisRound = true;
                connected.set(true);
                backoff = INITIAL_BACKOFF_MS;
                firstConnectAttemptLatch.countDown();

                String hello = DevBridgeProtocol.encodeClientHello("android", appId);
                sendTextFrame(hello);

                while (running.get() && !socket.isClosed()) {
                    DevBridgeProtocol.WsFrame frame = DevBridgeProtocol.readFrame(in);
                    if (frame == null) {
                        break;
                    }
                    if (frame.opcode() == 0x8) {
                        try {
                            DevBridgeProtocol.sendClientFrame(out, writeLock, rng, 0x8, new byte[0]);
                        } catch (IOException ignored) {
                            // Ignore
                        }
                        break;
                    }
                    if (frame.opcode() == 0x9) {
                        DevBridgeProtocol.sendClientFrame(out, writeLock, rng, 0xA, frame.payload());
                        continue;
                    }
                    if (frame.opcode() == 0x1) {
                        String text = new String(frame.payload(), StandardCharsets.UTF_8);
                        handleServerJson(text);
                    }
                }
            } catch (IOException ex) {
                firstConnectAttemptLatch.countDown();
                if (running.get() && !connectedThisRound) {
                    // Host might not be listening yet or adb reverse is restarting; backoff cleanly.
                }
            } finally {
                connected.set(false);
                activeSocket = null;
                activeOut = null;
            }

            if (running.get()) {
                sleepBackoff(backoff);
                backoff = Math.min(MAX_BACKOFF_MS, backoff * 2L);
            }
        }
    }

    private void handleServerJson(String json) {
        Map<String, Object> msg = DevBridgeProtocol.parseJsonObject(json);
        String type = DevBridgeProtocol.stringField(msg, "type");
        if ("baseline".equals(type)) {
            Map<String, String> files = DevBridgeProtocol.stringMapField(msg, "files");
            List<DevBridgeProtocol.ReloadResultMessage> results = session.applyBaseline(files);
            for (DevBridgeProtocol.ReloadResultMessage r : results) {
                sendTextFrameSafe(DevBridgeProtocol.encodeReloadResult(r));
            }
        } else if ("resourceChanged".equals(type)) {
            String path = DevBridgeProtocol.stringField(msg, "path");
            String content = DevBridgeProtocol.stringField(msg, "content");
            DevBridgeProtocol.ReloadResultMessage result = session.applyResourceChanged(path, content);
            sendTextFrameSafe(DevBridgeProtocol.encodeReloadResult(result));
        } else if ("resourceDeleted".equals(type)) {
            String path = DevBridgeProtocol.stringField(msg, "path");
            DevBridgeProtocol.ReloadResultMessage result = session.applyResourceDeleted(path);
            sendTextFrameSafe(DevBridgeProtocol.encodeReloadResult(result));
        }
    }

    private void sendTextFrame(String text) throws IOException {
        OutputStream out = activeOut;
        if (out != null) {
            DevBridgeProtocol.sendClientFrame(out, writeLock, rng, 0x1, text.getBytes(StandardCharsets.UTF_8));
        }
    }

    private void sendTextFrameSafe(String text) {
        try {
            sendTextFrame(text);
        } catch (IOException ignored) {
            // Connection closed before ack sent
        }
    }

    private void sleepBackoff(long millis) {
        try {
            Thread.sleep(millis);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
        }
    }
}
