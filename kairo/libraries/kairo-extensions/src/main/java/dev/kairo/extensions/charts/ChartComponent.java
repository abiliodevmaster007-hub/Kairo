package dev.kairo.extensions.charts;

import dev.kairo.api.extension.KairoComponent;
import dev.kairo.components.api.ComponentDescriptor;
import dev.kairo.core.SourceLocation;
import dev.kairo.ir.NodeIR;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Official starter {@link KairoComponent} rendering {@code <Chart type="line|bar|pie" .../>}
 * by expanding into portable Kairo IR primitives.
 */
public final class ChartComponent implements KairoComponent {
    @Override
    public ComponentDescriptor describe(String tag) {
        return ComponentDescriptor.builder(tag)
                .role(ComponentDescriptor.SemanticRole.CONTAINER)
                .axis(ComponentDescriptor.LayoutAxisHint.VERTICAL)
                .children(ComponentDescriptor.ChildrenPolicy.NONE)
                .prop("type", String.class, "line")
                .prop("title", String.class, "")
                .prop("data", String.class, "24,58,42,86")
                .prop("color", String.class, "#2563EB")
                .prop("height", String.class, "160")
                .prop("showLegend", Boolean.class, "true")
                .build();
    }

    private static final String[] PIE_PALETTE = {
            "#2563EB", "#10B981", "#F59E0B", "#EF4444", "#8B5CF6", "#06B6D4"
    };

    @Override
    public NodeIR expand(NodeIR invocation, Map<String, NodeIR> namedSlots) {
        Map<String, String> props = invocation.properties();
        SourceLocation loc = invocation.sourceLocation();
        String chartType = props.getOrDefault("type", "line").trim().toLowerCase(Locale.ROOT);
        String title = props.getOrDefault("title", "");
        String rawData = props.getOrDefault("data", "24,58,42,86");
        String accent = props.getOrDefault("color", "#2563EB");
        String heightProp = props.getOrDefault("height", "160");
        boolean showLegend = !"false".equalsIgnoreCase(props.getOrDefault("showLegend", "true"));

        int plotHeight = parsePlotHeight(heightProp);
        int maxBarPx = Math.max(60, Math.min(220, plotHeight - 52));

        List<Double> values = ChartDataService.parseSeries(rawData);
        double max = 1.0;
        double min = values.isEmpty() ? 0.0 : Double.POSITIVE_INFINITY;
        double total = 0.0;
        for (Double v : values) {
            double safe = Math.max(0.0, v);
            if (safe > max) {
                max = safe;
            }
            if (safe < min) {
                min = safe;
            }
            total += safe;
        }
        if (!Double.isFinite(min)) {
            min = 0.0;
        }

        int count = values.size();
        int barWidth = count <= 5 ? 34 : (count <= 8 ? 26 : 18);
        int gapPx = count <= 5 ? 10 : (count <= 8 ? 8 : 6);

        List<NodeIR> columnChildren = new ArrayList<>();
        if (!title.isEmpty()) {
            columnChildren.add(new NodeIR(
                    "Text",
                    null,
                    null,
                    Collections.singletonList("kairo-chart-title"),
                    textProps(title),
                    Collections.emptyMap(),
                    Collections.emptyMap(),
                    null,
                    Collections.emptyList(),
                    loc
            ));
        }

        List<NodeIR> seriesNodes = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            double val = Math.max(0.0, values.get(i));
            long barPx = Math.max(12L, Math.round((val / max) * maxBarPx));
            String pointAccent = "pie".equals(chartType)
                    ? (i == 0 ? accent : PIE_PALETTE[i % PIE_PALETTE.length])
                    : accent;

            Map<String, String> barProps = new LinkedHashMap<>();
            barProps.put("align", "end");
            barProps.put("chartPoint", String.valueOf(val));
            List<NodeIR> barChildren = new ArrayList<>();

            if ("line".equals(chartType)) {
                String fill = ChartDataService.tintColor(pointAccent, 24);
                barProps.put("style",
                        "width: " + barWidth + "px; height: " + barPx
                                + "px; background: " + fill
                                + "; border-width: 1px; border-color: " + pointAccent
                                + "; border-radius: 4px;");
                Map<String, String> capProps = new LinkedHashMap<>();
                capProps.put("align", "start");
                capProps.put("style",
                        "width: " + barWidth + "px; height: 6px; background: "
                                + pointAccent + "; border-radius: 3px;");
                barChildren.add(new NodeIR(
                        "Box",
                        null,
                        null,
                        Collections.singletonList("kairo-chart-bar-cap"),
                        Collections.unmodifiableMap(capProps),
                        Collections.emptyMap(),
                        Collections.emptyMap(),
                        null,
                        Collections.emptyList(),
                        loc
                ));
                if (barPx >= 32 && barWidth >= 26) {
                    barChildren.add(valueLabelNode(
                            ChartDataService.formatPoint(val),
                            barWidth,
                            6,
                            "#F8FAFC",
                            loc
                    ));
                }
            } else if ("pie".equals(chartType)) {
                double sharePct = total > 0.0 ? (val / total) * 100.0 : 0.0;
                String shareText = Math.round(sharePct) + "%";
                barProps.put("chartShare", shareText);
                barProps.put("style",
                        "width: " + barWidth + "px; height: " + barPx
                                + "px; background: " + pointAccent
                                + "; border-radius: 6px;");
                if (barPx >= 20 && barWidth >= 26) {
                    barChildren.add(valueLabelNode(shareText, barWidth, 2, "#FFFFFF", loc));
                }
            } else {
                barProps.put("style",
                        "width: " + barWidth + "px; height: " + barPx
                                + "px; background: " + pointAccent
                                + "; border-radius: 6px;");
                if (barPx >= 20 && barWidth >= 26) {
                    barChildren.add(valueLabelNode(
                            ChartDataService.formatPoint(val),
                            barWidth,
                            2,
                            "#FFFFFF",
                            loc
                    ));
                }
            }

            seriesNodes.add(new NodeIR(
                    "Box",
                    "pt-" + i,
                    "pt-" + i,
                    Collections.singletonList("kairo-chart-bar"),
                    Collections.unmodifiableMap(barProps),
                    Collections.emptyMap(),
                    Collections.emptyMap(),
                    null,
                    Collections.unmodifiableList(barChildren),
                    loc
            ));
        }

        Map<String, String> plotProps = new LinkedHashMap<>();
        plotProps.put("gap", String.valueOf(gapPx));
        plotProps.put("align", "end");
        plotProps.put("chartType", chartType);
        plotProps.put("chartSeries", joinFormattedPoints(values));
        plotProps.put("chartColor", accent);
        plotProps.put("chartPalette", buildChartPalette(accent));
        plotProps.put("style", "min-height: " + plotHeight + "px; padding: 12px;");
        columnChildren.add(new NodeIR(
                "Row",
                null,
                null,
                Collections.singletonList("kairo-chart-series"),
                Collections.unmodifiableMap(plotProps),
                Collections.emptyMap(),
                Collections.emptyMap(),
                null,
                Collections.unmodifiableList(seriesNodes),
                loc
        ));

        if (showLegend) {
            String summary = "Chart[" + chartType + "] (" + count + " points)";
            columnChildren.add(new NodeIR(
                    "Text",
                    null,
                    null,
                    Collections.singletonList("kairo-chart-legend"),
                    textProps(summary),
                    Collections.emptyMap(),
                    Collections.emptyMap(),
                    null,
                    Collections.emptyList(),
                    loc
            ));
        }

        List<String> classes = new ArrayList<>(invocation.styleClasses());
        if (!classes.contains("kairo-chart")) {
            classes.add("kairo-chart");
        }
        classes.add("kairo-chart-" + chartType);

        Map<String, String> cardProps = new LinkedHashMap<>();
        cardProps.put("padding", "12");
        cardProps.put("chartType", chartType);
        cardProps.put("chartMin", ChartDataService.formatPoint(min));
        cardProps.put("chartMax", ChartDataService.formatPoint(max));
        cardProps.put("chartTotal", ChartDataService.formatPoint(total));

        NodeIR bodyColumn = new NodeIR(
                "Column",
                null,
                null,
                Collections.singletonList("kairo-chart-body"),
                Collections.singletonMap("gap", "8"),
                Collections.emptyMap(),
                Collections.emptyMap(),
                null,
                Collections.unmodifiableList(columnChildren),
                loc
        );

        return new NodeIR(
                "Card",
                invocation.logicalId(),
                invocation.stableKeyExpr(),
                Collections.unmodifiableList(classes),
                Collections.unmodifiableMap(cardProps),
                Collections.emptyMap(),
                invocation.eventHandlers(),
                invocation.slotName(),
                Collections.singletonList(bodyColumn),
                loc
        );
    }

    private static int parsePlotHeight(String rawHeight) {
        if (rawHeight == null || rawHeight.trim().isEmpty()) {
            return 160;
        }
        String digits = rawHeight.trim().toLowerCase(Locale.ROOT).replace("px", "").trim();
        try {
            return Math.max(100, Math.min(420, Integer.parseInt(digits)));
        } catch (NumberFormatException ignored) {
            return 160;
        }
    }

    private static NodeIR valueLabelNode(String label, int barWidth, int topOffset, String color, SourceLocation loc) {
        Map<String, String> props = textProps(label);
        Map<String, String> mutable = new LinkedHashMap<>(props);
        mutable.put("align", "start");
        mutable.put("style",
                "width: " + barWidth + "px; height: 16px; margin: " + topOffset
                        + "px 0px 0px 0px; font-size: 10px; font-weight: bold; color: "
                        + color + "; text-align: center;");
        return new NodeIR(
                "Text",
                null,
                null,
                Collections.singletonList("kairo-chart-value"),
                Collections.unmodifiableMap(mutable),
                Collections.emptyMap(),
                Collections.emptyMap(),
                null,
                Collections.emptyList(),
                loc
        );
    }

    private static String joinFormattedPoints(List<Double> values) {
        if (values.isEmpty()) {
            return "";
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < values.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ChartDataService.formatPoint(Math.max(0.0, values.get(i))));
        }
        return sb.toString();
    }

    private static String buildChartPalette(String accent) {
        StringBuilder sb = new StringBuilder(accent);
        for (int i = 1; i < PIE_PALETTE.length; i++) {
            sb.append(',').append(PIE_PALETTE[i]);
        }
        return sb.toString();
    }

    private static Map<String, String> textProps(String text) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("text", text);
        map.put("value", text);
        return Collections.unmodifiableMap(map);
    }
}
