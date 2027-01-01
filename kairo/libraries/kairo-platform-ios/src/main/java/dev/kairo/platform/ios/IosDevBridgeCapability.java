package dev.kairo.platform.ios;

import dev.kairo.core.CapabilityRegistry;
import dev.kairo.resources.OverlayResourceLoader;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.dev.DevBridgeProtocol;
import dev.kairo.xml.XmlHotReloader;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Debug-only iOS live-reload capability connecting to {@code kairo ios-dev} over RFC-6455 WebSocket
 * ({@link DevBridgeProtocol}) to apply XML, {@code .kcss}, i18n, and asset overlays into
 * {@link OverlayResourceLoader}.
 *
 * <p>Strictly disabled in release builds so App Store binaries never open dev sockets.
 * Respects iOS W^X rules: only declarative resources reload live; Java changes trigger rebuild.</p>
 */
public final class IosDevBridgeCapability implements CapabilityRegistry.Capability, AutoCloseable {
    public record DevErrorSnapshot(String targetPath, String message, long timestampMillis) {}

    private final boolean debugBuild;
    private final String appId;
    private final OverlayResourceLoader overlayLoader;
    private final XmlHotReloader hotReloader;
    private final IosMainScheduler scheduler;
    private final KairoRuntime runtime;
    private final AtomicBoolean connected = new AtomicBoolean(false);
    private final AtomicBoolean closing = new AtomicBoolean(false);
    private final AtomicReference<DevErrorSnapshot> lastError = new AtomicReference<>();
    private final Object writeLock = new Object();
    private final SecureRandom rng = new SecureRandom();

    private volatile Socket socket;
    private volatile OutputStream outputStream;
    private Thread readerThread;

    public IosDevBridgeCapability(
            boolean debugBuild,
            String appId,
            OverlayResourceLoader overlayLoader,
            XmlHotReloader hotReloader,
            IosMainScheduler scheduler,
            KairoRuntime runtime) {
        this.debugBuild = debugBuild;
        this.appId = appId != null ? appId : "kairo-ios-app";
        this.overlayLoader = overlayLoader;
        this.hotReloader = hotReloader;
        this.scheduler = scheduler;
        this.runtime = runtime;
    }

    @Override
    public String id() {
        return "dev-bridge";
    }

    @Override
    public boolean isAvailable() {
        return debugBuild;
    }

    public boolean isConnected() {
        return connected.get();
    }

    public DevErrorSnapshot lastError() {
        return lastError.get();
    }

    public void clearError() {
        lastError.set(null);
    }

    public void connect(String host, int port, String token) throws IOException {
        if (!debugBuild) {
            throw new SecurityException("IosDevBridgeCapability is disabled in release builds");
        }
        String safeHost = (host == null || host.trim().isEmpty()) ? "127.0.0.1" : host.trim();
        int safePort = port > 0 ? port : DevBridgeProtocol.DEFAULT_PORT;
        closing.set(false);

        Socket s = new Socket(safeHost, safePort);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();

        String wsKey = DevBridgeProtocol.generateWebSocketClientKey(rng);
        String handshake = "GET " + DevBridgeProtocol.WS_PATH + " HTTP/1.1\r\n"
                + "Host: " + safeHost + ":" + safePort + "\r\n"
                + "Upgrade: websocket\r\n"
                + "Connection: Upgrade\r\n"
                + "Sec-WebSocket-Key: " + wsKey + "\r\n"
                + "Sec-WebSocket-Version: 13\r\n"
                + (token != null && !token.trim().isEmpty()
                        ? DevBridgeProtocol.HEADER_TOKEN + ": " + token.trim() + "\r\n"
                        : "")
                + "\r\n";
        out.write(handshake.getBytes(StandardCharsets.US_ASCII));
        out.flush();

        DevBridgeProtocol.HttpResponseHead resp = DevBridgeProtocol.readHttpResponseHead(in);
        if (resp == null || resp.statusCode() != 101) {
            s.close();
            throw new IOException("kairo ios-dev WebSocket handshake failed: "
                    + (resp != null ? resp.statusLine() : "no response"));
        }

        this.socket = s;
        this.outputStream = out;
        connected.set(true);

        String hello = DevBridgeProtocol.encodeClientHello("ios", appId);
        DevBridgeProtocol.sendClientFrame(out, writeLock, rng, 0x1, hello.getBytes(StandardCharsets.UTF_8));

        readerThread = new Thread(() -> readLoop(in), "kairo-ios-dev-bridge");
        readerThread.setDaemon(true);
        readerThread.start();
    }

    private void readLoop(InputStream in) {
        try {
            while (!closing.get()) {
                DevBridgeProtocol.WsFrame frame = DevBridgeProtocol.readFrame(in);
                if (frame == null || frame.opcode() == 0x8) {
                    break;
                }
                if (frame.opcode() == 0x9) {
                    OutputStream out = outputStream;
                    if (out != null) {
                        DevBridgeProtocol.sendClientFrame(out, writeLock, rng, 0xA, frame.payload());
                    }
                    continue;
                }
                if (frame.opcode() == 0x1) {
                    String json = new String(frame.payload(), StandardCharsets.UTF_8);
                    handleMessage(json);
                }
            }
        } catch (IOException ignored) {
            // Connection closed by host
        } finally {
            connected.set(false);
        }
    }

    void handleMessage(String json) {
        Map<String, Object> msg = DevBridgeProtocol.parseJsonObject(json);
        String type = DevBridgeProtocol.stringField(msg, "type");
        if ("baseline".equals(type)) {
            Map<String, String> files = DevBridgeProtocol.stringMapField(msg, "files");
            for (Map.Entry<String, String> e : files.entrySet()) {
                overlayLoader.putOverride(e.getKey(), e.getValue().getBytes(StandardCharsets.UTF_8));
            }
            lastError.set(null);
            scheduler.execute(() -> triggerReload("baseline", null));
        } else if ("resourceChanged".equals(type)) {
            String path = DevBridgeProtocol.stringField(msg, "path");
            String content = DevBridgeProtocol.stringField(msg, "content");
            String safeContent = content != null ? content : "";
            if (path != null) {
                overlayLoader.putOverride(path, safeContent.getBytes(StandardCharsets.UTF_8));
                lastError.set(null);
                scheduler.execute(() -> triggerReload(path, safeContent));
            }
        } else if ("resourceDeleted".equals(type)) {
            String path = DevBridgeProtocol.stringField(msg, "path");
            if (path != null) {
                overlayLoader.removeOverride(path);
                scheduler.execute(() -> triggerReload(path, null));
            }
        }
    }

    private void triggerReload(String targetPath, String content) {
        try {
            if (hotReloader != null && targetPath != null && content != null) {
                hotReloader.reloadResource(targetPath, content);
            } else if (runtime != null) {
                runtime.notifyExtensionsChanged();
            }
            sendReloadResult(true, targetPath, "");
        } catch (RuntimeException ex) {
            String err = ex.getMessage() != null ? ex.getMessage() : ex.toString();
            lastError.set(new DevErrorSnapshot(targetPath, err, System.currentTimeMillis()));
            sendReloadResult(false, targetPath, err);
        }
    }

    private void sendReloadResult(boolean applied, String targetPath, String errorMessage) {
        OutputStream out = outputStream;
        if (out == null || !connected.get()) {
            return;
        }
        try {
            String payload = DevBridgeProtocol.encodeReloadResult(
                    new DevBridgeProtocol.ReloadResultMessage(applied, targetPath, errorMessage, java.util.List.of())
            );
            DevBridgeProtocol.sendClientFrame(out, writeLock, rng, 0x1, payload.getBytes(StandardCharsets.UTF_8));
        } catch (IOException ignored) {
            // Best-effort dev notification
        }
    }

    @Override
    public void close() {
        closing.set(true);
        connected.set(false);
        Socket s = socket;
        socket = null;
        outputStream = null;
        if (s != null) {
            try {
                s.close();
            } catch (IOException ignored) {
                // Best-effort close
            }
        }
    }
}
