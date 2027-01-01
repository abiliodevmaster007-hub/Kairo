package dev.kairo.renderer.ios;

import dev.kairo.core.KairoId;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutBounds;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Mirrors Kairo's retained scene nodes into a synchronized native {@code UIAccessibilityElement}
 * tree for VoiceOver, rotor navigation, and semantic actions on iPhone and iPad.
 */
public final class IosAccessibilityAdapter {
    public record AccessibilityNode(
            KairoId id,
            String role,
            String label,
            String value,
            String hint,
            LayoutBounds frame,
            boolean enabled,
            boolean focusable,
            boolean clickable,
            boolean scrollable,
            List<String> traits
    ) {}

    private volatile boolean enabled;
    private volatile List<AccessibilityNode> lastSnapshot = Collections.emptyList();

    public boolean isEnabled() {
        return enabled;
    }

    public void setEnabled(long surfaceHandle, boolean enabled) {
        this.enabled = enabled;
        IosNativeBridge.driver().setAccessibilityEnabled(surfaceHandle, enabled);
    }

    public List<AccessibilityNode> lastSnapshot() {
        return lastSnapshot;
    }

    public List<AccessibilityNode> buildSnapshot(
            KairoId rootId,
            Map<KairoId, MetalSkiaBackend.NodeRecord> nodes) {
        if (rootId == null || nodes == null || nodes.isEmpty()) {
            return Collections.emptyList();
        }
        List<AccessibilityNode> out = new ArrayList<>();
        collectRecursive(rootId, nodes, out);
        return Collections.unmodifiableList(out);
    }

    public void sync(
            long surfaceHandle,
            KairoId rootId,
            Map<KairoId, MetalSkiaBackend.NodeRecord> nodes) {
        if (!enabled) {
            return;
        }
        List<AccessibilityNode> snapshot = buildSnapshot(rootId, nodes);
        this.lastSnapshot = snapshot;
        IosNativeBridge.driver().syncAccessibilityTree(surfaceHandle, encodeJson(snapshot));
    }

    public boolean performAction(KairoId nodeId, String actionName, Consumer<UIEvent> eventSink) {
        if (nodeId == null || actionName == null || eventSink == null) {
            return false;
        }
        String normalized = actionName.trim().toLowerCase(Locale.ROOT);
        switch (normalized) {
            case "activate":
            case "click":
                eventSink.accept(new CommonEvents.ClickEvent(nodeId));
                return true;
            case "scroll_down":
                eventSink.accept(new CommonEvents.ScrollEvent(nodeId, 0, 120));
                return true;
            case "scroll_up":
                eventSink.accept(new CommonEvents.ScrollEvent(nodeId, 0, -120));
                return true;
            default:
                return false;
        }
    }

    private void collectRecursive(
            KairoId nodeId,
            Map<KairoId, MetalSkiaBackend.NodeRecord> nodes,
            List<AccessibilityNode> out) {
        MetalSkiaBackend.NodeRecord record = nodes.get(nodeId);
        if (record == null) {
            return;
        }
        String hidden = record.stringProp("aria-hidden");
        if ("true".equalsIgnoreCase(hidden)) {
            return;
        }
        String type = record.componentType != null ? record.componentType.toLowerCase(Locale.ROOT) : "";
        String explicitLabel = firstNonBlank(
                record.stringProp("accessibilityLabel"),
                record.stringProp("aria-label"),
                record.stringProp("label"),
                record.stringProp("text"),
                record.stringProp("title"),
                record.stringProp("placeholder")
        );
        boolean isButton = type.contains("button") || type.contains("fab") || "true".equalsIgnoreCase(record.stringProp("clickable"));
        boolean isInput = type.contains("input") || type.contains("text") && type.contains("field") || type.contains("textarea");
        boolean isScroll = type.contains("scroll") || type.contains("list");
        boolean isHeading = type.contains("heading") || "heading".equalsIgnoreCase(record.stringProp("role"));
        boolean isImage = type.contains("image") || type.contains("icon");
        boolean isDisabled = "true".equalsIgnoreCase(record.stringProp("disabled"))
                || "false".equalsIgnoreCase(record.stringProp("enabled"));

        List<String> traits = new ArrayList<>(3);
        if (isButton) traits.add("button");
        if (isHeading) traits.add("header");
        if (isImage) traits.add("image");
        if (isDisabled) traits.add("notEnabled");
        if (isInput) traits.add("textField");

        boolean meaningful = !explicitLabel.isEmpty() || isButton || isInput || isScroll || isImage;
        if (meaningful) {
            out.add(new AccessibilityNode(
                    record.id,
                    resolveRole(type, isButton, isInput, isScroll, isHeading, isImage),
                    explicitLabel,
                    firstNonBlank(record.stringProp("value"), isInput ? record.stringProp("text") : ""),
                    firstNonBlank(record.stringProp("accessibilityHint"), record.stringProp("hint")),
                    record.bounds,
                    !isDisabled,
                    isButton || isInput || isScroll,
                    isButton,
                    isScroll,
                    Collections.unmodifiableList(traits)
            ));
        }

        for (KairoId childId : record.childIds) {
            collectRecursive(childId, nodes, out);
        }
    }

    private static String resolveRole(
            String type,
            boolean isButton,
            boolean isInput,
            boolean isScroll,
            boolean isHeading,
            boolean isImage) {
        if (isButton) return "button";
        if (isInput) return "textbox";
        if (isScroll) return "scrollable";
        if (isHeading) return "heading";
        if (isImage) return "image";
        return type.isEmpty() ? "group" : type;
    }

    private static String firstNonBlank(String... candidates) {
        if (candidates == null) return "";
        for (String c : candidates) {
            if (c != null && !c.trim().isEmpty()) {
                return c.trim();
            }
        }
        return "";
    }

    static String encodeJson(List<AccessibilityNode> snapshot) {
        StringBuilder sb = new StringBuilder(256);
        sb.append('[');
        for (int i = 0; i < snapshot.size(); i++) {
            AccessibilityNode n = snapshot.get(i);
            if (i > 0) sb.append(',');
            sb.append("{\"id\":").append(n.id().value())
                    .append(",\"role\":");
            appendJsonString(sb, n.role());
            sb.append(",\"label\":");
            appendJsonString(sb, n.label());
            sb.append(",\"value\":");
            appendJsonString(sb, n.value());
            sb.append(",\"hint\":");
            appendJsonString(sb, n.hint());
            sb.append(",\"x\":").append(n.frame().x())
                    .append(",\"y\":").append(n.frame().y())
                    .append(",\"w\":").append(n.frame().width())
                    .append(",\"h\":").append(n.frame().height())
                    .append(",\"enabled\":").append(n.enabled())
                    .append(",\"focusable\":").append(n.focusable())
                    .append(",\"clickable\":").append(n.clickable())
                    .append(",\"scrollable\":").append(n.scrollable())
                    .append(",\"traits\":[");
            for (int t = 0; t < n.traits().size(); t++) {
                if (t > 0) sb.append(',');
                appendJsonString(sb, n.traits().get(t));
            }
            sb.append("]}");
        }
        sb.append(']');
        return sb.toString();
    }

    private static void appendJsonString(StringBuilder sb, String s) {
        sb.append('"');
        if (s != null) {
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                switch (c) {
                    case '"' -> sb.append("\\\"");
                    case '\\' -> sb.append("\\\\");
                    case '\n' -> sb.append("\\n");
                    case '\r' -> sb.append("\\r");
                    case '\t' -> sb.append("\\t");
                    default -> sb.append(c);
                }
            }
        }
        sb.append('"');
    }
}
