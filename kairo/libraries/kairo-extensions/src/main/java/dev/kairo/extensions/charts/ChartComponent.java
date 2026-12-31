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

    @Override
    public NodeIR expand(NodeIR invocation, Map<String, NodeIR> namedSlots) {
        Map<String, String> props = invocation.properties();
        SourceLocation loc = invocation.sourceLocation();
        String chartType = props.getOrDefault("type", "line").trim().toLowerCase(Locale.ROOT);
        String title = props.getOrDefault("title", "");
        String rawData = props.getOrDefault("data", "24,58,42,86");
        String accent = props.getOrDefault("color", "#2563EB");
        String height = props.getOrDefault("height", "160");
        boolean showLegend = !"false".equalsIgnoreCase(props.getOrDefault("showLegend", "true"));

        List<Double> values = ChartDataService.parseSeries(rawData);
        double max = 1.0;
        for (Double v : values) {
            if (v > max) {
                max = v;
            }
        }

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
        for (int i = 0; i < values.size(); i++) {
            double val = Math.max(0.0, values.get(i));
            long barPx = Math.max(10L, Math.round((val / max) * 120.0));
            Map<String, String> barProps = new LinkedHashMap<>();
            barProps.put("align", "end");
            barProps.put("style", "width: 28px; height: " + barPx + "px; background: " + accent + "; border-radius: 4px;");
            barProps.put("chartPoint", String.valueOf(val));
            seriesNodes.add(new NodeIR(
                    "Box",
                    "pt-" + i,
                    "pt-" + i,
                    Collections.singletonList("kairo-chart-bar"),
                    Collections.unmodifiableMap(barProps),
                    Collections.emptyMap(),
                    Collections.emptyMap(),
                    null,
                    Collections.emptyList(),
                    loc
            ));
        }

        Map<String, String> plotProps = new LinkedHashMap<>();
        plotProps.put("gap", "8");
        plotProps.put("align", "end");
        plotProps.put("chartType", chartType);
        plotProps.put("style", "min-height: " + height + "px; padding: 12px;");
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
            String summary = "Chart[" + chartType + "] (" + values.size() + " points)";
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

    private static Map<String, String> textProps(String text) {
        Map<String, String> map = new LinkedHashMap<>();
        map.put("text", text);
        map.put("value", text);
        return Collections.unmodifiableMap(map);
    }
}
