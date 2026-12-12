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
}
