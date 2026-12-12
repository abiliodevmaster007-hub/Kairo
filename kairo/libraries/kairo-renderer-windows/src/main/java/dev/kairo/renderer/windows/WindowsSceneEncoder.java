package dev.kairo.renderer.windows;

import dev.kairo.layout.LayoutBounds;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;

import java.util.Map;
import java.util.Set;

/**
 * Encodes Kairo ComputedStyle, LayoutBounds, props and VisualStates into a compact
 * retained primitive snapshot consumed by the Direct2D/DirectWrite C++17 scene graph.
 */
public final class WindowsSceneEncoder {
    public static final int FLAG_DISABLED = 1;
    public static final int FLAG_FOCUSED = 1 << 1;
    public static final int FLAG_PRESSED = 1 << 2;
    public static final int FLAG_ERROR = 1 << 3;
    public static final int FLAG_CHECKED = 1 << 4;
    public static final int FLAG_SELECTED = 1 << 5;
    public static final int FLAG_HOVER = 1 << 6;
    public static final int FLAG_PASSWORD = 1 << 7;
    public static final int FLAG_TEXT_NODE = 1 << 8;
    public static final int FLAG_INPUT_NODE = 1 << 9;
    public static final int FLAG_SCROLLABLE = 1 << 10;
    public static final int FLAG_CHECKBOX_NODE = 1 << 11;
    public static final int FLAG_SWITCH_NODE = 1 << 12;
    public static final int FLAG_SELECT_NODE = 1 << 13;
    public static final int FLAG_TEXT_AREA_NODE = 1 << 14;
    public static final int FLAG_PROGRESS_NODE = 1 << 15;
    public static final int FLAG_BUTTON_NODE = 1 << 16;

    public record EncodedVisualNode(
            String componentType,
            LayoutBounds bounds,
            int backgroundArgb,
            int borderArgb,
            float borderWidthPx,
            float cornerRadiusPx,
            float opacity,
            int visualFlags,
            boolean clipChildren,
            boolean visible,
            int textArgb,
            float fontSizePx,
            boolean bold,
            String fontFamily,
            String textAlign,
            String textContent,
            float padTopPx,
            float padRightPx,
            float padBottomPx,
            float padLeftPx,
            float progressFraction
    ) {}

    private WindowsSceneEncoder() {}

    public static int encodeVisualFlags(
            String componentType,
            Set<VisualState> states,
            Map<String, String> props) {
        int flags = 0;
        if (states != null) {
            for (VisualState state : states) {
                switch (state) {
                    case DISABLED -> flags |= FLAG_DISABLED;
                    case FOCUSED -> flags |= FLAG_FOCUSED;
                    case PRESSED -> flags |= FLAG_PRESSED;
                    case ERROR -> flags |= FLAG_ERROR;
                    case CHECKED -> flags |= FLAG_CHECKED;
                    case SELECTED -> flags |= FLAG_SELECTED;
                    case HOVER -> flags |= FLAG_HOVER;
                }
            }
        }
        if (isTextBearingComponent(componentType)) {
            flags |= FLAG_TEXT_NODE;
        }
        if (isButtonComponent(componentType)) {
            flags |= FLAG_BUTTON_NODE;
        }
        if ("Input".equals(componentType) || "TextArea".equals(componentType) || "Select".equals(componentType)) {
            flags |= FLAG_INPUT_NODE;
        }
        if ("TextArea".equals(componentType)) {
            flags |= FLAG_TEXT_AREA_NODE;
        }
        if ("Checkbox".equals(componentType)) {
            flags |= FLAG_CHECKBOX_NODE;
        }
        if ("Switch".equals(componentType)) {
            flags |= FLAG_SWITCH_NODE;
        }
        if ("Select".equals(componentType)) {
            flags |= FLAG_SELECT_NODE;
        }
        if ("Progress".equals(componentType)) {
            flags |= FLAG_PROGRESS_NODE;
        }
        if ("Scroll".equals(componentType) || "List".equals(componentType)) {
            flags |= FLAG_SCROLLABLE;
        }
        if (props != null) {
            String checked = props.get("checked");
            if ("true".equalsIgnoreCase(checked) || "1".equals(checked)) {
                flags |= FLAG_CHECKED;
            }
            String type = props.get("type");
            if ("password".equalsIgnoreCase(type) || "true".equalsIgnoreCase(props.get("password"))) {
                flags |= FLAG_PASSWORD;
            }
        }
        return flags;
    }

    public static ComputedStyle.EdgeInsets resolvePadding(String componentType, ComputedStyle style) {
        ComputedStyle safeStyle = style != null ? style : ComputedStyle.empty();
        if (safeStyle.hasBoxProperty("padding")) {
            return safeStyle.getBoxInsets("padding");
        }
        if (isButtonComponent(componentType)) {
            return new ComputedStyle.EdgeInsets(9.0, 14.0, 9.0, 14.0);
        }
        if ("Input".equals(componentType) || "TextArea".equals(componentType) || "Select".equals(componentType)) {
            return new ComputedStyle.EdgeInsets(9.0, 12.0, 9.0, 12.0);
        }
        if ("Badge".equals(componentType) || "DrawerBadge".equals(componentType)) {
            return new ComputedStyle.EdgeInsets(4.0, 8.0, 4.0, 8.0);
        }
        return ComputedStyle.EdgeInsets.ZERO;
    }

    public static EncodedVisualNode encode(
            String componentType,
            ComputedStyle style,
            LayoutBounds bounds,
            Set<VisualState> states,
            Map<String, String> props) {
        ComputedStyle safeStyle = style != null ? style : ComputedStyle.empty();
        LayoutBounds safeBounds = bounds != null ? bounds : LayoutBounds.ZERO;
        int flags = encodeVisualFlags(componentType, states, props);

        boolean isInputControl = (flags & FLAG_INPUT_NODE) != 0;
        boolean isButton = (flags & FLAG_BUTTON_NODE) != 0;
        boolean isBadge = "Badge".equals(componentType) || "DrawerBadge".equals(componentType);

        String bgStr = safeStyle.get("background");
        if (bgStr == null) {
            bgStr = safeStyle.get("background-color");
        }
        int defaultBg = ("Divider".equals(componentType) || "DrawerDivider".equals(componentType))
                ? 0xFF27272A
                : (isInputControl ? 0xFF18181B : (isButton ? 0xFF27272A : 0x00000000));
        int bgArgb = WindowsColorParser.parseArgb(bgStr, defaultBg);

        if ((flags & FLAG_HOVER) != 0 && isButton && WindowsColorParser.hasVisibleAlpha(bgArgb)) {
            bgArgb = brightenArgb(bgArgb, 14);
        }
        if ((flags & FLAG_PRESSED) != 0 && isButton && WindowsColorParser.hasVisibleAlpha(bgArgb)) {
            bgArgb = brightenArgb(bgArgb, -16);
        }

        String borderColorStr = safeStyle.get("border-color");
        float borderWidth = (float) Math.max(0.0, safeStyle.getPx("border-width", 0.0));
        int borderArgb = WindowsColorParser.parseArgb(borderColorStr, 0x00000000);
        if ((flags & FLAG_ERROR) != 0 && !WindowsColorParser.hasVisibleAlpha(borderArgb)) {
            borderArgb = 0xFFEF4444;
            if (borderWidth <= 0.0f) {
                borderWidth = 1.5f;
            }
        } else if ((flags & FLAG_FOCUSED) != 0 && !WindowsColorParser.hasVisibleAlpha(borderArgb) && isInputControl) {
            borderArgb = 0xFF6366F1;
            if (borderWidth <= 0.0f) {
                borderWidth = 1.5f;
            }
        } else if ((flags & FLAG_HOVER) != 0 && !WindowsColorParser.hasVisibleAlpha(borderArgb) && isInputControl) {
            borderArgb = 0xFF52525B;
            if (borderWidth <= 0.0f) {
                borderWidth = 1.0f;
            }
        } else if (isInputControl && !WindowsColorParser.hasVisibleAlpha(borderArgb)) {
            borderArgb = 0xFF3F3F46;
            if (borderWidth <= 0.0f) {
                borderWidth = 1.0f;
            }
        }

        double defaultRadius = "Card".equals(componentType)
                ? 10.0
                : (isInputControl || isButton ? 6.0 : 0.0);
        float radius = (float) Math.max(0.0, safeStyle.getPx("radius",
                safeStyle.getPx("border-radius", defaultRadius)));

        float opacity = (float) Math.max(0.0, Math.min(1.0, safeStyle.getDouble("opacity", 1.0)));
        if ((flags & FLAG_DISABLED) != 0 && opacity > 0.55f) {
            opacity = 0.55f;
        }

        String overflow = safeStyle.get("overflow");
        if (overflow == null && props != null) {
            overflow = props.get("overflow");
        }
        boolean clipChildren = "clip".equalsIgnoreCase(overflow)
                || "hidden".equalsIgnoreCase(overflow)
                || "scroll".equalsIgnoreCase(overflow)
                || "Scroll".equals(componentType)
                || "List".equals(componentType);

        boolean visible = true;
        if (props != null && "false".equalsIgnoreCase(props.get("visible"))) {
            visible = false;
        }

        int textArgb = WindowsColorParser.parseArgb(safeStyle.get("color"), 0xFFF4F4F5);
        float fontSize = (float) safeStyle.getPx("font-size", 14.0);
        if (fontSize <= 0.0f) {
            fontSize = 14.0f;
        }
        String fontWeight = safeStyle.get("font-weight");
        boolean bold = "bold".equalsIgnoreCase(fontWeight)
                || "600".equals(fontWeight)
                || "700".equals(fontWeight);
        String fontFamily = safeStyle.get("font-family");
        if (fontFamily == null || fontFamily.isBlank()) {
            fontFamily = "Segoe UI";
        }
        String textAlign = safeStyle.get("text-align");
        if (textAlign == null || textAlign.isBlank()) {
            textAlign = (isButton || isBadge) ? "center" : "left";
        }

        ComputedStyle.EdgeInsets pad = resolvePadding(componentType, safeStyle);
        float progressFraction = resolveProgressFraction(componentType, props);
        String textContent = resolveTextContent(componentType, flags, props);

        return new EncodedVisualNode(
                componentType,
                safeBounds,
                bgArgb,
                borderArgb,
                borderWidth,
                radius,
                opacity,
                flags,
                clipChildren,
                visible,
                textArgb,
                fontSize,
                bold,
                fontFamily,
                textAlign,
                textContent,
                (float) Math.max(0.0, pad.top()),
                (float) Math.max(0.0, pad.right()),
                (float) Math.max(0.0, pad.bottom()),
                (float) Math.max(0.0, pad.left()),
                progressFraction
        );
    }

    private static boolean isTextBearingComponent(String componentType) {
        return "Text".equals(componentType)
                || "Button".equals(componentType)
                || "Badge".equals(componentType)
                || "DrawerBadge".equals(componentType)
                || "TopBarTitle".equals(componentType)
                || "TopBarAction".equals(componentType)
                || "TopBarBack".equals(componentType)
                || "NavItem".equals(componentType)
                || "DrawerItem".equals(componentType)
                || "DrawerSubItem".equals(componentType)
                || "FloatActionButton".equals(componentType);
    }

    private static boolean isButtonComponent(String componentType) {
        return "Button".equals(componentType)
                || "TopBarAction".equals(componentType)
                || "TopBarBack".equals(componentType)
                || "FloatActionButton".equals(componentType);
    }

    private static float resolveProgressFraction(String componentType, Map<String, String> props) {
        if (!"Progress".equals(componentType) || props == null) {
            return 0.0f;
        }
        if ("true".equalsIgnoreCase(props.get("indeterminate"))) {
            return -1.0f;
        }
        String rawVal = props.get("value");
        if (rawVal == null || rawVal.isBlank()) {
            return -1.0f;
        }
        try {
            double val = Double.parseDouble(rawVal.trim());
            double max = 1.0;
            String rawMax = props.get("max");
            if (rawMax != null && !rawMax.isBlank()) {
                double parsedMax = Double.parseDouble(rawMax.trim());
                if (parsedMax > 0.0) {
                    max = parsedMax;
                }
            }
            return (float) Math.max(0.0, Math.min(1.0, val / max));
        } catch (NumberFormatException ex) {
            return 0.0f;
        }
    }

    private static String resolveTextContent(String componentType, int flags, Map<String, String> props) {
        if (props == null || props.isEmpty()) {
            return "";
        }
        if ((flags & (FLAG_TEXT_NODE | FLAG_INPUT_NODE | FLAG_CHECKBOX_NODE | FLAG_SWITCH_NODE)) == 0) {
            return "";
        }
        String raw = props.get("value");
        if (raw == null) {
            raw = props.get("text");
        }
        if (raw == null) {
            raw = props.get("label");
        }
        if (raw == null && (flags & FLAG_INPUT_NODE) != 0) {
            raw = props.get("placeholder");
        }
        if (raw == null) {
            return "";
        }
        if ((flags & FLAG_PASSWORD) != 0 && (flags & FLAG_INPUT_NODE) != 0 && props.get("value") != null) {
            StringBuilder masked = new StringBuilder(raw.length());
            for (int i = 0; i < raw.length(); i++) {
                masked.append('\u2022');
            }
            return masked.toString();
        }
        return raw;
    }

    private static int brightenArgb(int argb, int delta) {
        int a = (argb >>> 24) & 0xFF;
        int r = clampByte(((argb >>> 16) & 0xFF) + delta);
        int g = clampByte(((argb >>> 8) & 0xFF) + delta);
        int b = clampByte((argb & 0xFF) + delta);
        return (a << 24) | (r << 16) | (g << 8) | b;
    }

    private static int clampByte(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
