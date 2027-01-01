package dev.kairo.platform.ios;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Immutable snapshot of iOS 16+ system traits and safe-area geometry propagated
 * into Kairo's KCSS theme tokens on launch and {@code traitCollectionDidChange}.
 */
public record IosTraits(
        double viewportWidthPt,
        double viewportHeightPt,
        float scaleFactor,
        double safeTopPt,
        double safeRightPt,
        double safeBottomPt,
        double safeLeftPt,
        double keyboardHeightPt,
        boolean darkMode,
        boolean reduceMotion,
        boolean voiceOverEnabled,
        double dynamicTypeScale,
        boolean isPad
) {
    public static IosTraits defaultPhone() {
        return new IosTraits(
                393.0,
                852.0,
                3.0f,
                59.0,
                0.0,
                34.0,
                0.0,
                0.0,
                false,
                false,
                false,
                1.0,
                false
        );
    }

    public static IosTraits defaultPad() {
        return new IosTraits(
                1024.0,
                768.0,
                2.0f,
                24.0,
                0.0,
                20.0,
                0.0,
                0.0,
                false,
                false,
                false,
                1.0,
                true
        );
    }

    public IosTraits withKeyboardHeight(double nextKeyboardHeightPt) {
        return new IosTraits(
                viewportWidthPt,
                viewportHeightPt,
                scaleFactor,
                safeTopPt,
                safeRightPt,
                safeBottomPt,
                safeLeftPt,
                Math.max(0.0, nextKeyboardHeightPt),
                darkMode,
                reduceMotion,
                voiceOverEnabled,
                dynamicTypeScale,
                isPad
        );
    }

    public Map<String, String> toThemeTokens() {
        double typeScale = dynamicTypeScale > 0.0 ? dynamicTypeScale : 1.0;
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("platform.os", "ios");
        tokens.put("platform.formFactor", isPad ? "tablet" : "phone");
        tokens.put("color.scheme", darkMode ? "dark" : "light");
        tokens.put("motion.scale", reduceMotion ? "0" : "1");
        tokens.put("a11y.fontScale", String.valueOf(typeScale));
        tokens.put("safeArea.top", px(safeTopPt));
        tokens.put("safeArea.right", px(safeRightPt));
        tokens.put("safeArea.bottom", px(safeBottomPt));
        tokens.put("safeArea.left", px(safeLeftPt));
        tokens.put("keyboard.height", px(keyboardHeightPt));
        tokens.put("spacing.xxs", "4px");
        tokens.put("spacing.xs", "6px");
        tokens.put("spacing.sm", "10px");
        tokens.put("spacing.md", "14px");
        tokens.put("spacing.lg", "20px");
        tokens.put("radius.xs", "6px");
        tokens.put("radius.sm", "10px");
        tokens.put("radius.md", "14px");
        tokens.put("radius.lg", "16px");
        tokens.put("border.thin", "1px");
        tokens.put("drawer.width", isPad ? "320px" : "280px");
        tokens.put("font.body", px(Math.round(15.0 * typeScale)));
        tokens.put("font.title", px(Math.round(22.0 * typeScale)));
        tokens.put("topbar.padV", "10px");
        tokens.put("navbar.padV", "8px");
        tokens.put("btn.padV", "10px");
        tokens.put("btn.padH", "16px");
        tokens.put("input.padV", "10px");
        tokens.put("input.padH", "12px");
        tokens.put("textarea.minH", "84px");
        return tokens;
    }

    private static String px(double v) {
        return Math.round(v) + "px";
    }
}
