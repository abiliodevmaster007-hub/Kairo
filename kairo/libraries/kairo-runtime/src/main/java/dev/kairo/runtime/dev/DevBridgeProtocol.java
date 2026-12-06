package dev.kairo.runtime.dev;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Pure-Java RFC-6455 WebSocket framing, constant-time token verification, and minimal JSON
 * codec for Kairo's debug-only Android hot-reload development bridge.
 * Avoids java.util.Base64 and Java 11+ library overloads so Android API 16+ runtimes execute cleanly.
 */
public final class DevBridgeProtocol {
    public static final int DEFAULT_PORT = 4590;
    public static final String WS_PATH = "/kairo-dev";
    public static final String HEADER_TOKEN = "x-kairo-dev-token";

    public static final String INTENT_EXTRA_ENABLED = "kairo.dev.enabled";
    public static final String INTENT_EXTRA_HOST = "kairo.dev.host";
    public static final String INTENT_EXTRA_PORT = "kairo.dev.port";
    public static final String INTENT_EXTRA_TOKEN = "kairo.dev.token";

    private static final String WS_GUID = "258EAFA5-E914-47DA-95CA-C5AB0DC85B11";
    private static final int MAX_FRAME_BYTES = 16 * 1024 * 1024;
    private static final char[] B64_STD =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789+/".toCharArray();
    private static final char[] B64_URL =
            "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789-_".toCharArray();

    private DevBridgeProtocol() {}

    public record HttpHeaders(String method, String target, Map<String, String> headers) {}

    public record HttpResponseHead(int statusCode, String statusLine, Map<String, String> headers) {}

    public record WsFrame(int opcode, byte[] payload) {}

    public record DiagnosticEntry(
            String code,
            String severity,
            String fileName,
            int line,
            int column,
            String message
    ) {}

    public record ReloadResultMessage(
            boolean applied,
            String targetPath,
            String errorMessage,
            List<DiagnosticEntry> diagnostics
    ) {}

    public static String generateSessionToken() {
        byte[] raw = new byte[32];
        new SecureRandom().nextBytes(raw);
        return encodeBase64UrlNoPad(raw);
    }

    public static boolean constantTimeEquals(String expected, String actual) {
        if (expected == null || actual == null) {
            return false;
        }
        String trimmedExpected = expected.trim();
        String trimmedActual = actual.trim();
        if (trimmedExpected.isEmpty() || trimmedActual.isEmpty()) {
            return false;
        }
        return MessageDigest.isEqual(
                trimmedExpected.getBytes(StandardCharsets.UTF_8),
                trimmedActual.getBytes(StandardCharsets.UTF_8)
        );
    }

    public static String computeWebSocketAccept(String key) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest((key.trim() + WS_GUID).getBytes(StandardCharsets.US_ASCII));
            return encodeBase64Std(digest, true);
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-1 unavailable", ex);
        }
    }

    public static String generateWebSocketClientKey(SecureRandom rng) {
        byte[] nonce = new byte[16];
        rng.nextBytes(nonce);
        return encodeBase64Std(nonce, true);
    }

    public static HttpHeaders readHttpRequestHead(InputStream in) throws IOException {
        String requestLine = readAsciiLine(in);
        if (requestLine == null || requestLine.isEmpty()) {
            return null;
        }
        String[] parts = requestLine.split(" ");
        if (parts.length < 2) {
            return null;
        }
        Map<String, String> headers = new LinkedHashMap<>();
        String line;
        while ((line = readAsciiLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                String k = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String v = line.substring(colon + 1).trim();
                headers.put(k, v);
            }
        }
        return new HttpHeaders(parts[0], parts[1], headers);
    }

    public static HttpResponseHead readHttpResponseHead(InputStream in) throws IOException {
        String statusLine = readAsciiLine(in);
        if (statusLine == null || statusLine.isEmpty()) {
            return null;
        }
        String[] parts = statusLine.split(" ");
        int code = -1;
        if (parts.length >= 2) {
            try {
                code = Integer.parseInt(parts[1]);
            } catch (NumberFormatException ignored) {
                code = -1;
            }
        }
        Map<String, String> headers = new LinkedHashMap<>();
        String line;
        while ((line = readAsciiLine(in)) != null && !line.isEmpty()) {
            int colon = line.indexOf(':');
            if (colon > 0) {
                String k = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
                String v = line.substring(colon + 1).trim();
                headers.put(k, v);
            }
        }
        return new HttpResponseHead(code, statusLine, headers);
    }

    public static void writeHttpResponse(
            OutputStream out,
            int status,
            String reason,
            String contentType,
            byte[] body) throws IOException {
        byte[] payload = body != null ? body : new byte[0];
        String head = "HTTP/1.1 " + status + " " + reason + "\r\n"
                + "Content-Type: " + contentType + "\r\n"
                + "Content-Length: " + payload.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n";
        out.write(head.getBytes(StandardCharsets.US_ASCII));
        if (payload.length > 0) {
            out.write(payload);
        }
        out.flush();
    }

    public static void sendServerFrame(OutputStream out, Object lock, int opcode, byte[] data) throws IOException {
        byte[] payload = data != null ? data : new byte[0];
        synchronized (lock) {
            out.write(0x80 | (opcode & 0x0F));
            writePayloadLength(out, payload.length, false);
            if (payload.length > 0) {
                out.write(payload);
            }
            out.flush();
        }
    }

    public static void sendClientFrame(
            OutputStream out,
            Object lock,
            SecureRandom rng,
            int opcode,
            byte[] data) throws IOException {
        byte[] payload = data != null ? data : new byte[0];
        byte[] mask = new byte[4];
        rng.nextBytes(mask);
        synchronized (lock) {
            out.write(0x80 | (opcode & 0x0F));
            writePayloadLength(out, payload.length, true);
            out.write(mask);
            if (payload.length > 0) {
                byte[] masked = new byte[payload.length];
                for (int i = 0; i < payload.length; i++) {
                    masked[i] = (byte) (payload[i] ^ mask[i % 4]);
                }
                out.write(masked);
            }
            out.flush();
        }
    }

    public static WsFrame readFrame(InputStream in) throws IOException {
        ByteArrayOutputStream fragmented = null;
        int initialOpcode = -1;
        while (true) {
            int b1 = in.read();
            if (b1 == -1) return null;
            int b2 = in.read();
            if (b2 == -1) return null;

            boolean fin = (b1 & 0x80) != 0;
            int opcode = b1 & 0x0F;
            boolean masked = (b2 & 0x80) != 0;
            long payloadLength = b2 & 0x7F;
            if (payloadLength == 126) {
                int hi = in.read();
                int lo = in.read();
                if (hi == -1 || lo == -1) return null;
                payloadLength = ((hi & 0xFF) << 8) | (lo & 0xFF);
            } else if (payloadLength == 127) {
                payloadLength = 0;
                for (int i = 0; i < 8; i++) {
                    int b = in.read();
                    if (b == -1) return null;
                    payloadLength = (payloadLength << 8) | (b & 0xFF);
                }
            }
            if (payloadLength < 0 || payloadLength > MAX_FRAME_BYTES) {
                return null;
            }

            byte[] masks = new byte[4];
            if (masked) {
                for (int i = 0; i < 4; i++) {
                    int m = in.read();
                    if (m == -1) return null;
                    masks[i] = (byte) m;
                }
            }

            byte[] payload = new byte[(int) payloadLength];
            int read = 0;
            while (read < payloadLength) {
                int r = in.read(payload, read, (int) payloadLength - read);
                if (r == -1) break;
                read += r;
            }
            if (read < payloadLength) {
                return null;
            }
            if (masked) {
                for (int i = 0; i < payload.length; i++) {
                    payload[i] = (byte) (payload[i] ^ masks[i % 4]);
                }
            }

            if ((opcode & 0x08) != 0) {
                return new WsFrame(opcode, payload);
            }
            if (opcode != 0) {
                if (fin && fragmented == null) {
                    return new WsFrame(opcode, payload);
                }
                initialOpcode = opcode;
                fragmented = new ByteArrayOutputStream(payload.length);
                fragmented.write(payload);
            } else if (fragmented != null) {
                if (fragmented.size() + payload.length > MAX_FRAME_BYTES) {
                    return null;
                }
                fragmented.write(payload);
                if (fin) {
                    return new WsFrame(initialOpcode, fragmented.toByteArray());
                }
            } else {
                return new WsFrame(opcode, payload);
            }
        }
    }

    public static String encodeBaseline(Map<String, String> files, long version) {
        StringBuilder sb = new StringBuilder(512);
        sb.append("{\"type\":\"baseline\",\"version\":").append(version).append(",\"files\":{");
        if (files != null) {
            boolean first = true;
            for (Map.Entry<String, String> entry : files.entrySet()) {
                if (entry.getKey() == null || entry.getValue() == null) {
                    continue;
                }
                if (!first) sb.append(',');
                first = false;
                appendJsonString(sb, entry.getKey());
                sb.append(':');
                appendJsonString(sb, entry.getValue());
            }
        }
        sb.append("}}");
        return sb.toString();
    }

    public static String encodeResourceChanged(String path, String content, long version) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\"type\":\"resourceChanged\",\"version\":").append(version).append(",\"path\":");
        appendJsonString(sb, path);
        sb.append(",\"content\":");
        appendJsonString(sb, content != null ? content : "");
        sb.append('}');
        return sb.toString();
    }

    public static String encodeResourceDeleted(String path, long version) {
        StringBuilder sb = new StringBuilder(128);
        sb.append("{\"type\":\"resourceDeleted\",\"version\":").append(version).append(",\"path\":");
        appendJsonString(sb, path);
        sb.append('}');
        return sb.toString();
    }

    public static String encodeClientHello(String platform, String appId) {
        StringBuilder sb = new StringBuilder(128);
        sb.append("{\"type\":\"clientHello\",\"platform\":");
        appendJsonString(sb, platform != null ? platform : "android");
        sb.append(",\"appId\":");
        appendJsonString(sb, appId != null ? appId : "");
        sb.append('}');
        return sb.toString();
    }

    public static String encodeReloadResult(ReloadResultMessage result) {
        StringBuilder sb = new StringBuilder(256);
        sb.append("{\"type\":\"reloadResult\",\"applied\":").append(result.applied())
                .append(",\"targetPath\":");
        appendJsonString(sb, result.targetPath() != null ? result.targetPath() : "");
        sb.append(",\"errorMessage\":");
        appendJsonString(sb, result.errorMessage() != null ? result.errorMessage() : "");
        sb.append(",\"diagnostics\":[");
        List<DiagnosticEntry> diags = result.diagnostics();
        if (diags != null) {
            for (int i = 0; i < diags.size(); i++) {
                DiagnosticEntry d = diags.get(i);
                if (i > 0) sb.append(',');
                sb.append("{\"code\":");
                appendJsonString(sb, d.code());
                sb.append(",\"severity\":");
                appendJsonString(sb, d.severity());
                sb.append(",\"fileName\":");
                appendJsonString(sb, d.fileName());
                sb.append(",\"line\":").append(d.line())
                        .append(",\"column\":").append(d.column())
                        .append(",\"message\":");
                appendJsonString(sb, d.message());
                sb.append('}');
            }
        }
        sb.append("]}");
        return sb.toString();
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> parseJsonObject(String json) {
        if (json == null || json.trim().isEmpty()) {
            return Map.of();
        }
        JsonParser parser = new JsonParser(json);
        Object parsed = parser.parseValue();
        if (parsed instanceof Map<?, ?> map) {
            return (Map<String, Object>) map;
        }
        return Map.of();
    }

    public static String stringField(Map<String, Object> map, String key) {
        if (map == null || key == null) {
            return null;
        }
        Object v = map.get(key);
        return v != null ? String.valueOf(v) : null;
    }

    public static boolean booleanField(Map<String, Object> map, String key, boolean fallback) {
        if (map == null || key == null) {
            return fallback;
        }
        Object v = map.get(key);
        if (v instanceof Boolean b) {
            return b;
        }
        if (v != null) {
            return Boolean.parseBoolean(String.valueOf(v));
        }
        return fallback;
    }

    public static int intField(Map<String, Object> map, String key, int fallback) {
        if (map == null || key == null) {
            return fallback;
        }
        Object v = map.get(key);
        if (v instanceof Number n) {
            return n.intValue();
        }
        if (v != null) {
            try {
                return Integer.parseInt(String.valueOf(v));
            } catch (NumberFormatException ignored) {
                return fallback;
            }
        }
        return fallback;
    }

    @SuppressWarnings("unchecked")
    public static Map<String, String> stringMapField(Map<String, Object> map, String key) {
        Map<String, String> out = new LinkedHashMap<>();
        if (map == null || key == null) {
            return out;
        }
        Object raw = map.get(key);
        if (raw instanceof Map<?, ?> nested) {
            for (Map.Entry<?, ?> entry : nested.entrySet()) {
                if (entry.getKey() != null && entry.getValue() != null) {
                    out.put(String.valueOf(entry.getKey()), String.valueOf(entry.getValue()));
                }
            }
        }
        return out;
    }

    @SuppressWarnings("unchecked")
    public static ReloadResultMessage decodeReloadResult(Map<String, Object> msg) {
        boolean applied = booleanField(msg, "applied", false);
        String targetPath = stringField(msg, "targetPath");
        String errorMessage = stringField(msg, "errorMessage");
        List<DiagnosticEntry> entries = new ArrayList<>();
        Object rawDiags = msg != null ? msg.get("diagnostics") : null;
        if (rawDiags instanceof List<?> list) {
            for (Object item : list) {
                if (item instanceof Map<?, ?> m) {
                    Map<String, Object> dm = (Map<String, Object>) m;
                    entries.add(new DiagnosticEntry(
                            stringField(dm, "code"),
                            stringField(dm, "severity"),
                            stringField(dm, "fileName"),
                            intField(dm, "line", 0),
                            intField(dm, "column", 0),
                            stringField(dm, "message")
                    ));
                }
            }
        }
        return new ReloadResultMessage(applied, targetPath, errorMessage, entries);
    }

    private static void writePayloadLength(OutputStream out, int len, boolean maskedFlag) throws IOException {
        int maskBit = maskedFlag ? 0x80 : 0x00;
        if (len <= 125) {
            out.write(maskBit | len);
        } else if (len <= 65535) {
            out.write(maskBit | 126);
            out.write((len >> 8) & 0xFF);
            out.write(len & 0xFF);
        } else {
            out.write(maskBit | 127);
            for (int i = 7; i >= 0; i--) {
                out.write((len >> (8 * i)) & 0xFF);
            }
        }
    }

    private static String readAsciiLine(InputStream in) throws IOException {
        ByteArrayOutputStream buf = new ByteArrayOutputStream(128);
        int b;
        while ((b = in.read()) != -1) {
            if (b == '\n') {
                break;
            }
            if (b != '\r') {
                buf.write(b);
            }
            if (buf.size() > 16_384) {
                throw new IOException("HTTP header line too long");
            }
        }
        if (b == -1 && buf.size() == 0) {
            return null;
        }
        return new String(buf.toByteArray(), StandardCharsets.US_ASCII);
    }

    private static String encodeBase64Std(byte[] input, boolean pad) {
        return encodeBase64(input, B64_STD, pad);
    }

    private static String encodeBase64UrlNoPad(byte[] input) {
        return encodeBase64(input, B64_URL, false);
    }

    private static String encodeBase64(byte[] input, char[] alphabet, boolean pad) {
        StringBuilder sb = new StringBuilder(((input.length + 2) / 3) * 4);
        int i = 0;
        while (i < input.length) {
            int b0 = input[i++] & 0xFF;
            boolean hasB1 = i < input.length;
            int b1 = hasB1 ? (input[i++] & 0xFF) : 0;
            boolean hasB2 = i < input.length;
            int b2 = hasB2 ? (input[i++] & 0xFF) : 0;

            int triple = (b0 << 16) | (b1 << 8) | b2;
            sb.append(alphabet[(triple >> 18) & 0x3F]);
            sb.append(alphabet[(triple >> 12) & 0x3F]);
            if (hasB1) {
                sb.append(alphabet[(triple >> 6) & 0x3F]);
            } else if (pad) {
                sb.append('=');
            }
            if (hasB2) {
                sb.append(alphabet[triple & 0x3F]);
            } else if (pad) {
                sb.append('=');
            }
        }
        return sb.toString();
    }

    private static void appendJsonString(StringBuilder sb, String value) {
        if (value == null) {
            sb.append("null");
            return;
        }
        sb.append('"');
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            switch (c) {
                case '"' -> sb.append("\\\"");
                case '\\' -> sb.append("\\\\");
                case '\b' -> sb.append("\\b");
                case '\f' -> sb.append("\\f");
                case '\n' -> sb.append("\\n");
                case '\r' -> sb.append("\\r");
                case '\t' -> sb.append("\\t");
                default -> {
                    if (c < 0x20) {
                        sb.append("\\u00");
                        sb.append(Character.forDigit((c >> 4) & 0xF, 16));
                        sb.append(Character.forDigit(c & 0xF, 16));
                    } else {
                        sb.append(c);
                    }
                }
            }
        }
        sb.append('"');
    }

    private static final class JsonParser {
        private final String src;
        private int pos;

        JsonParser(String src) {
            this.src = src;
        }

        Object parseValue() {
            skipWhitespace();
            if (pos >= src.length()) {
                return null;
            }
            char c = src.charAt(pos);
            return switch (c) {
                case '{' -> parseObject();
                case '[' -> parseArray();
                case '"' -> parseString();
                case 't', 'f' -> parseBoolean();
                case 'n' -> parseNull();
                default -> parseNumber();
            };
        }

        private Map<String, Object> parseObject() {
            Map<String, Object> map = new LinkedHashMap<>();
            pos++; // '{'
            skipWhitespace();
            if (pos < src.length() && src.charAt(pos) == '}') {
                pos++;
                return map;
            }
            while (pos < src.length()) {
                skipWhitespace();
                if (pos >= src.length() || src.charAt(pos) != '"') {
                    break;
                }
                String key = parseString();
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ':') {
                    pos++;
                }
                Object val = parseValue();
                map.put(key, val);
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                    continue;
                }
                if (pos < src.length() && src.charAt(pos) == '}') {
                    pos++;
                    break;
                }
                break;
            }
            return map;
        }

        private List<Object> parseArray() {
            List<Object> list = new ArrayList<>();
            pos++; // '['
            skipWhitespace();
            if (pos < src.length() && src.charAt(pos) == ']') {
                pos++;
                return list;
            }
            while (pos < src.length()) {
                list.add(parseValue());
                skipWhitespace();
                if (pos < src.length() && src.charAt(pos) == ',') {
                    pos++;
                    continue;
                }
                if (pos < src.length() && src.charAt(pos) == ']') {
                    pos++;
                    break;
                }
                break;
            }
            return list;
        }

        private String parseString() {
            StringBuilder sb = new StringBuilder();
            pos++; // '"'
            while (pos < src.length()) {
                char c = src.charAt(pos++);
                if (c == '"') {
                    return sb.toString();
                }
                if (c == '\\' && pos < src.length()) {
                    char esc = src.charAt(pos++);
                    switch (esc) {
                        case '"' -> sb.append('"');
                        case '\\' -> sb.append('\\');
                        case '/' -> sb.append('/');
                        case 'b' -> sb.append('\b');
                        case 'f' -> sb.append('\f');
                        case 'n' -> sb.append('\n');
                        case 'r' -> sb.append('\r');
                        case 't' -> sb.append('\t');
                        case 'u' -> {
                            if (pos + 4 <= src.length()) {
                                String hex = src.substring(pos, pos + 4);
                                sb.append((char) Integer.parseInt(hex, 16));
                                pos += 4;
                            }
                        }
                        default -> sb.append(esc);
                    }
                } else {
                    sb.append(c);
                }
            }
            return sb.toString();
        }

        private Object parseBoolean() {
            if (src.startsWith("true", pos)) {
                pos += 4;
                return Boolean.TRUE;
            }
            if (src.startsWith("false", pos)) {
                pos += 5;
                return Boolean.FALSE;
            }
            return null;
        }

        private Object parseNull() {
            if (src.startsWith("null", pos)) {
                pos += 4;
            }
            return null;
        }

        private Object parseNumber() {
            int start = pos;
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if ((c >= '0' && c <= '9') || c == '-' || c == '+' || c == '.' || c == 'e' || c == 'E') {
                    pos++;
                } else {
                    break;
                }
            }
            String token = src.substring(start, pos);
            if (token.isEmpty()) {
                if (pos < src.length()) pos++;
                return null;
            }
            try {
                if (token.indexOf('.') >= 0 || token.indexOf('e') >= 0 || token.indexOf('E') >= 0) {
                    return Double.parseDouble(token);
                }
                return Long.parseLong(token);
            } catch (NumberFormatException ignored) {
                return 0L;
            }
        }

        private void skipWhitespace() {
            while (pos < src.length()) {
                char c = src.charAt(pos);
                if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                    pos++;
                } else {
                    break;
                }
            }
        }
    }
}
