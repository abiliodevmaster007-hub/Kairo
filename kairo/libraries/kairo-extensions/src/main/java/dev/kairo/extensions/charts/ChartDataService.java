package dev.kairo.extensions.charts;

import dev.kairo.api.extension.KairoService;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Sample KairoService provided by the official Charts extension to parse and normalize series values.
 */
public final class ChartDataService implements KairoService {
    public static final String SERVICE_ID = "charts.data";

    private volatile boolean active;

    @Override
    public String serviceId() {
        return SERVICE_ID;
    }

    @Override
    public void start() {
        this.active = true;
    }

    @Override
    public void stop() {
        this.active = false;
    }

    public boolean isActive() {
        return active;
    }

    public static List<Double> parseSeries(String rawData) {
        if (rawData == null || rawData.trim().isEmpty()) {
            return Collections.emptyList();
        }
        String[] tokens = rawData.split(",");
        List<Double> values = new ArrayList<>(tokens.length);
        for (String token : tokens) {
            String trimmed = token.trim();
            if (!trimmed.isEmpty()) {
                try {
                    values.add(Double.valueOf(trimmed));
                } catch (NumberFormatException ignored) {
                    // Ignore malformed point
                }
            }
        }
        return Collections.unmodifiableList(values);
    }

    public static String formatPoint(double value) {
        if (!Double.isFinite(value)) {
            return "0";
        }
        long rounded = Math.round(value);
        if (Math.abs(value - rounded) < 0.005) {
            return String.valueOf(rounded);
        }
        String formatted = String.format(java.util.Locale.ROOT, "%.1f", value);
        return formatted.endsWith(".0") ? formatted.substring(0, formatted.length() - 2) : formatted;
    }

    public static String tintColor(String hexColor, int alphaPercent) {
        if (hexColor == null) {
            return "#382563EB";
        }
        String trimmed = hexColor.trim();
        if (trimmed.length() == 7 && trimmed.charAt(0) == '#') {
            int clamped = Math.max(0, Math.min(100, alphaPercent));
            int alpha = Math.round((clamped / 100.0f) * 255.0f);
            String alphaHex = String.format(java.util.Locale.ROOT, "%02X", alpha);
            return "#" + alphaHex + trimmed.substring(1);
        }
        return trimmed;
    }
}
