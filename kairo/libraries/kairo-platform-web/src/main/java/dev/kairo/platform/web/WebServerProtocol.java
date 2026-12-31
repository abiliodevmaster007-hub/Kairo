package dev.kairo.platform.web;

import dev.kairo.async.OfflineSyncQueue;
import dev.kairo.core.KairoId;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Lightweight JSON encoder and decoder for Kairo Web protocol (RenderPatch v1).
 */
public final class WebServerProtocol {
    private WebServerProtocol() {}

    public static String encodePatchBatch(String sessionId, long seq, List<RenderPatch> patches) {
        return encodePatchBatch(sessionId, seq, patches, null);
    }

    public static String encodePatchBatch(String sessionId, long seq, List<RenderPatch> patches, String activeTheme) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"patchBatch\",\"sessionId\":\"").append(escapeJson(sessionId))
          .append("\",\"seq\":").append(seq);
        if (activeTheme != null && !activeTheme.isBlank()) {
            sb.append(",\"theme\":\"").append(escapeJson(activeTheme)).append('"');
        }
        sb.append(",\"patches\":[");
        for (int i = 0; i < patches.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(encodePatch(patches.get(i)));
        }
        sb.append("]}");
        return sb.toString();
    }

    public static String encodeWelcome(String sessionId, String reconnectToken, String backendName) {
        return encodeWelcome(sessionId, reconnectToken, backendName, null);
    }

    public static String encodeWelcome(String sessionId, String reconnectToken, String backendName, String activeTheme) {
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"welcome\",\"sessionId\":\"").append(escapeJson(sessionId))
          .append("\",\"reconnectToken\":\"").append(escapeJson(reconnectToken))
          .append("\",\"backend\":\"").append(escapeJson(backendName)).append('"');
        if (activeTheme != null && !activeTheme.isBlank()) {
            sb.append(",\"theme\":\"").append(escapeJson(activeTheme)).append('"');
        }
        sb.append('}');
        return sb.toString();
    }

    public static String encodeThemeSync(String sessionId, String activeTheme) {
        String normalized = (activeTheme != null && !activeTheme.isBlank()) ? activeTheme : "dark";
        return "{\"type\":\"themeSync\",\"sessionId\":\"" + escapeJson(sessionId)
                + "\",\"theme\":\"" + escapeJson(normalized) + "\"}";
    }

    public static String encodeRouteSync(String sessionId, String routeName, String path) {
        return "{\"type\":\"routeSync\",\"sessionId\":\"" + sessionId + "\",\"routeName\":\"" + (routeName != null ? routeName : "") + "\",\"path\":\"" + (path != null ? path : "") + "\"}";
    }

    public static String encodeSyncStatus(String sessionId, OfflineSyncQueue.QueueSnapshot snapshot) {
        if (snapshot == null) {
            return "{\"type\":\"syncStatus\",\"sessionId\":\"" + escapeJson(sessionId) + "\",\"online\":true,\"status\":\"IDLE\",\"pendingCount\":0,\"deadLetterCount\":0}";
        }
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"syncStatus\",\"sessionId\":\"").append(escapeJson(sessionId))
          .append("\",\"online\":").append(snapshot.online())
          .append(",\"status\":\"").append(escapeJson(snapshot.status().name()))
          .append("\",\"pendingCount\":").append(snapshot.pendingCount())
          .append(",\"deadLetterCount\":").append(snapshot.deadLetterCount())
          .append(",\"lastSyncedAtMillis\":").append(snapshot.lastSyncedAtMillis());
        if (snapshot.lastError() != null) {
            sb.append(",\"lastError\":\"").append(escapeJson(snapshot.lastError())).append('"');
        }
        sb.append('}');
        return sb.toString();
    }

    public static Boolean parseConnectivityOnline(String json) {
        if (json == null || json.isBlank()) {
            return null;
        }
        String raw = extractJsonField(json, "online");
        if (raw == null) {
            return null;
        }
        if ("true".equalsIgnoreCase(raw.trim())) {
            return Boolean.TRUE;
        }
        if ("false".equalsIgnoreCase(raw.trim())) {
            return Boolean.FALSE;
        }
        return null;
    }

    private static String encodePatch(RenderPatch patch) {
        if (patch instanceof RenderPatch.CreateNode c) {
            return "{\"op\":\"create\",\"id\":\"" + escapeJson(c.id().toString())
                    + "\",\"componentType\":\"" + escapeJson(c.componentType())
                    + "\",\"props\":" + encodeStringMap(c.props())
                    + ",\"style\":" + encodeStyle(c.style()) + "}";
        } else if (patch instanceof RenderPatch.UpdateProp p) {
            String valJson = p.value() != null ? "\"" + escapeJson(p.value()) + "\"" : "null";
            return "{\"op\":\"updateProp\",\"id\":\"" + escapeJson(p.id().toString())
                    + "\",\"property\":\"" + escapeJson(p.property())
                    + "\",\"value\":" + valJson + "}";
        } else if (patch instanceof RenderPatch.UpdateStyle s) {
            return "{\"op\":\"updateStyle\",\"id\":\"" + escapeJson(s.id().toString())
                    + "\",\"style\":" + encodeStyle(s.style()) + "}";
        } else if (patch instanceof RenderPatch.UpdateBounds b) {
            LayoutBounds lb = b.bounds();
            return "{\"op\":\"updateBounds\",\"id\":\"" + escapeJson(b.id().toString())
                    + "\",\"x\":" + lb.x() + ",\"y\":" + lb.y()
                    + ",\"width\":" + lb.width() + ",\"height\":" + lb.height() + "}";
        } else if (patch instanceof RenderPatch.UpdateVisualStates vs) {
            StringBuilder statesJson = new StringBuilder("[");
            boolean first = true;
            if (vs.states() != null) {
                for (VisualState st : vs.states()) {
                    if (!first) statesJson.append(',');
                    first = false;
                    statesJson.append('"').append(escapeJson(st.name())).append('"');
                }
            }
            statesJson.append(']');
            return "{\"op\":\"updateVisualStates\",\"id\":\"" + escapeJson(vs.id().toString())
                    + "\",\"states\":" + statesJson + "}";
        } else if (patch instanceof RenderPatch.InsertChild ins) {
            return "{\"op\":\"insertChild\",\"parentId\":\"" + escapeJson(ins.parentId().toString())
                    + "\",\"childId\":\"" + escapeJson(ins.childId().toString())
                    + "\",\"index\":" + ins.index() + "}";
        } else if (patch instanceof RenderPatch.MoveChild mov) {
            return "{\"op\":\"moveChild\",\"parentId\":\"" + escapeJson(mov.parentId().toString())
                    + "\",\"childId\":\"" + escapeJson(mov.childId().toString())
                    + "\",\"fromIndex\":" + mov.fromIndex() + ",\"toIndex\":" + mov.toIndex() + "}";
        } else if (patch instanceof RenderPatch.RemoveNode rem) {
            return "{\"op\":\"removeNode\",\"id\":\"" + escapeJson(rem.id().toString()) + "\"}";
        }
        return "{\"op\":\"unknown\"}";
    }

    private static String encodeStyle(ComputedStyle style) {
        return style == null ? "{}" : encodeStringMap(style.asMap());
    }

    private static String encodeStringMap(Map<String, String> map) {
        if (map == null || map.isEmpty()) {
            return "{}";
        }
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (entry.getKey() == null || entry.getValue() == null) continue;
            if (!first) sb.append(',');
            first = false;
            sb.append('"').append(escapeJson(entry.getKey())).append("\":\"")
              .append(escapeJson(entry.getValue())).append('"');
        }
        sb.append('}');
        return sb.toString();
    }

    public static UIEvent parseUiEvent(String json) {
        if (json == null || json.isBlank()) return null;
        try {
            String targetIdStr = extractJsonField(json, "targetId");
            if (targetIdStr == null) targetIdStr = extractJsonField(json, "id");
            String eventType = extractJsonField(json, "eventType");
            if (eventType == null) eventType = extractJsonField(json, "type");
            String value = extractJsonField(json, "value");

            if (targetIdStr == null || eventType == null) return null;
            KairoId targetId = KairoId.of(targetIdStr);

            return switch (eventType.toLowerCase()) {
                case "click", "commonevents$clickevent", "clickevent" -> new CommonEvents.ClickEvent(targetId);
                case "input", "commonevents$inputevent", "inputevent" -> new CommonEvents.InputEvent(targetId, value != null ? value : "", 0, 0);
                case "change", "commonevents$changeevent", "changeevent" -> {
                    boolean boolVal = "true".equalsIgnoreCase(value);
                    yield new CommonEvents.ChangeEvent<>(targetId, !boolVal, boolVal);
                }
                case "submit", "commonevents$submitevent", "submitevent" -> new CommonEvents.SubmitEvent(targetId);
                case "focus", "commonevents$focusevent", "focusevent" -> new CommonEvents.FocusEvent(targetId, true);
                case "scroll", "commonevents$scrollevent", "scrollevent" -> new CommonEvents.ScrollEvent(
                        targetId,
                        parseDoubleField(json, "offsetX", "scrollX"),
                        parseDoubleField(json, "offsetY", "scrollY")
                );
                default -> new CommonEvents.ClickEvent(targetId);
            };
        } catch (Throwable ex) {
            System.err.println("[KairoWeb] [WARN] Failed to parse UIEvent payload: " + ex.getMessage());
            ex.printStackTrace(System.err);
            return null;
        }
    }

    private static double parseDoubleField(String json, String primary, String fallback) {
        String raw = extractJsonField(json, primary);
        if (raw == null && fallback != null) {
            raw = extractJsonField(json, fallback);
        }
        if (raw == null || raw.isBlank()) {
            return 0.0;
        }
        try {
            double parsed = Double.parseDouble(raw.trim());
            return Double.isFinite(parsed) ? parsed : 0.0;
        } catch (NumberFormatException ex) {
            return 0.0;
        }
    }

    public static String extractJsonField(String json, String field) {
        String search = "\"" + field + "\":";
        int idx = json.indexOf(search);
        if (idx == -1) return null;
        int start = idx + search.length();
        while (start < json.length() && Character.isWhitespace(json.charAt(start))) start++;
        if (start >= json.length()) return null;
        char quote = json.charAt(start);
        if (quote == '"') {
            StringBuilder out = new StringBuilder();
            int i = start + 1;
            while (i < json.length()) {
                char c = json.charAt(i);
                if (c == '\\' && i + 1 < json.length()) {
                    char next = json.charAt(i + 1);
                    switch (next) {
                        case '"' -> out.append('"');
                        case '\\' -> out.append('\\');
                        case 'n' -> out.append('\n');
                        case 'r' -> out.append('\r');
                        case 't' -> out.append('\t');
                        default -> out.append(next);
                    }
                    i += 2;
                    continue;
                }
                if (c == '"') break;
                out.append(c);
                i++;
            }
            return out.toString();
        } else {
            int end = start;
            while (end < json.length() && json.charAt(end) != ',' && json.charAt(end) != '}' && json.charAt(end) != ']') end++;
            return json.substring(start, end).trim();
        }
    }

    private static String escapeJson(String raw) {
        if (raw == null) return "";
        return raw.replace("\\", "\\\\")
                .replace("\"", "\\\"")
                .replace("\n", "\\n")
                .replace("\r", "\\r")
                .replace("\t", "\\t");
    }
}
