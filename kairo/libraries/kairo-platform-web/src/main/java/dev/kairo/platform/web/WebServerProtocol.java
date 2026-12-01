package dev.kairo.platform.web;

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
        StringBuilder sb = new StringBuilder();
        sb.append("{\"type\":\"patchBatch\",\"sessionId\":\"").append(sessionId)
          .append("\",\"seq\":").append(seq)
          .append(",\"patches\":[");
        for (int i = 0; i < patches.size(); i++) {
            if (i > 0) sb.append(",");
            sb.append(encodePatch(patches.get(i)));
        }
        sb.append("]}");
        return sb.toString();
    }

    public static String encodeWelcome(String sessionId, String reconnectToken, String backendName) {
        return "{\"type\":\"welcome\",\"sessionId\":\"" + sessionId + "\",\"reconnectToken\":\"" + reconnectToken + "\",\"backend\":\"" + backendName + "\"}";
    }

    public static String encodeRouteSync(String sessionId, String routeName, String path) {
        return "{\"type\":\"routeSync\",\"sessionId\":\"" + sessionId + "\",\"routeName\":\"" + (routeName != null ? routeName : "") + "\",\"path\":\"" + (path != null ? path : "") + "\"}";
    }

    private static String encodePatch(RenderPatch patch) {
        if (patch instanceof RenderPatch.CreateNode c) {
            return "{\"op\":\"create\",\"id\":\"" + c.id() + "\",\"componentType\":\"" + c.componentType() + "\"}";
        } else if (patch instanceof RenderPatch.UpdateProp p) {
            String val = p.value() != null ? escapeJson(p.value()) : "";
            return "{\"op\":\"updateProp\",\"id\":\"" + p.id() + "\",\"property\":\"" + p.property() + "\",\"value\":\"" + val + "\"}";
        } else if (patch instanceof RenderPatch.UpdateStyle s) {
            return "{\"op\":\"updateStyle\",\"id\":\"" + s.id() + "\"}";
        } else if (patch instanceof RenderPatch.UpdateBounds b) {
            LayoutBounds lb = b.bounds();
            return "{\"op\":\"updateBounds\",\"id\":\"" + b.id() + "\",\"x\":" + lb.x() + ",\"y\":" + lb.y() + ",\"width\":" + lb.width() + ",\"height\":" + lb.height() + "}";
        } else if (patch instanceof RenderPatch.UpdateVisualStates vs) {
            return "{\"op\":\"updateVisualStates\",\"id\":\"" + vs.id() + "\"}";
        } else if (patch instanceof RenderPatch.InsertChild ins) {
            return "{\"op\":\"insertChild\",\"parentId\":\"" + ins.parentId() + "\",\"childId\":\"" + ins.childId() + "\",\"index\":" + ins.index() + "}";
        } else if (patch instanceof RenderPatch.MoveChild mov) {
            return "{\"op\":\"moveChild\",\"parentId\":\"" + mov.parentId() + "\",\"childId\":\"" + mov.childId() + "\",\"fromIndex\":" + mov.fromIndex() + ",\"toIndex\":" + mov.toIndex() + "}";
        } else if (patch instanceof RenderPatch.RemoveNode rem) {
            return "{\"op\":\"removeNode\",\"id\":\"" + rem.id() + "\"}";
        }
        return "{\"op\":\"unknown\"}";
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
                default -> new CommonEvents.ClickEvent(targetId);
            };
        } catch (Throwable ex) {
            System.err.println("[KairoWeb] [WARN] Failed to parse UIEvent payload: " + ex.getMessage());
            ex.printStackTrace(System.err);
            return null;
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
            int end = start + 1;
            while (end < json.length()) {
                if (json.charAt(end) == '"' && json.charAt(end - 1) != '\\') break;
                end++;
            }
            return json.substring(start + 1, end);
        } else {
            int end = start;
            while (end < json.length() && json.charAt(end) != ',' && json.charAt(end) != '}' && json.charAt(end) != ']') end++;
            return json.substring(start, end).trim();
        }
    }

    private static String escapeJson(String raw) {
        return raw.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "\\r");
    }
}
