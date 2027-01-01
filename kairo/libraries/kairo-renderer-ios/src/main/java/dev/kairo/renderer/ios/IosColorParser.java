package dev.kairo.renderer.ios;

import java.util.Locale;

/**
 * Pure ARGB (0xAARRGGBB) color parser for iOS Metal/Skia scene rendering.
 * Converts KCSS hex, rgb(), rgba(), and named color strings to packed 32-bit ARGB integers.
 */
public final class IosColorParser {
    private IosColorParser() {}

    public static int parseArgb(String raw, int fallbackArgb) {
        if (raw == null || raw.trim().isEmpty()) {
            return fallbackArgb;
        }
        String s = raw.trim().toLowerCase(Locale.ROOT);
        switch (s) {
            case "transparent":
                return 0x00000000;
            case "black":
                return 0xFF000000;
            case "white":
                return 0xFFFFFFFF;
            case "red":
                return 0xFFEF4444;
            default:
                break;
        }
        if (s.startsWith("rgb(")) {
            try {
                String inner = s.substring(4, s.indexOf(')'));
                String[] parts = inner.split(",");
                int r = clamp(Integer.parseInt(parts[0].trim()));
                int g = clamp(Integer.parseInt(parts[1].trim()));
                int b = clamp(Integer.parseInt(parts[2].trim()));
                return 0xFF000000 | (r << 16) | (g << 8) | b;
            } catch (Exception ignored) {
                return fallbackArgb;
            }
        }
        if (s.startsWith("rgba(")) {
            try {
                String inner = s.substring(5, s.indexOf(')'));
                String[] parts = inner.split(",");
                int r = clamp(Integer.parseInt(parts[0].trim()));
                int g = clamp(Integer.parseInt(parts[1].trim()));
                int b = clamp(Integer.parseInt(parts[2].trim()));
                float a = Float.parseFloat(parts[3].trim());
                int alpha = Math.max(0, Math.min(255, Math.round(a * 255.0f)));
                return (alpha << 24) | (r << 16) | (g << 8) | b;
            } catch (Exception ignored) {
                return fallbackArgb;
            }
        }
        if (s.startsWith("#")) {
            String hex = s.substring(1);
            try {
                if (hex.length() == 3) {
                    int r = Integer.parseInt(hex.substring(0, 1), 16) * 17;
                    int g = Integer.parseInt(hex.substring(1, 2), 16) * 17;
                    int b = Integer.parseInt(hex.substring(2, 3), 16) * 17;
                    return (0xFF << 24) | (r << 16) | (g << 8) | b;
                }
                if (hex.length() == 6) {
                    return 0xFF000000 | Integer.parseInt(hex, 16);
                }
                if (hex.length() == 8) {
                    return (int) Long.parseLong(hex, 16);
                }
            } catch (NumberFormatException ignored) {
                return fallbackArgb;
            }
        }
        return fallbackArgb;
    }

    public static boolean hasVisibleAlpha(int argb) {
        return ((argb >>> 24) & 0xFF) > 0;
    }

    private static int clamp(int v) {
        return Math.max(0, Math.min(255, v));
    }
}
