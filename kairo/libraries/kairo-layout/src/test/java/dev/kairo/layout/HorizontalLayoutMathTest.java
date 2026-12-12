package dev.kairo.layout;

import dev.kairo.core.KairoId;
import dev.kairo.style.ComputedStyle;
import org.assertj.core.data.Offset;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

final class HorizontalLayoutMathTest {
    private static final Offset<Double> EPS = Offset.offset(0.01);
    private final LayoutEngine engine = new LayoutEngine();

    private LayoutEngine.LeafMeasurer leaf(double w, double h) {
        return (node, c) -> new LayoutEngine.MeasuredSize(w, h);
    }

    @Test
    void computesExactHorizontalFillWeightsWithFixedAndGap() {
        KairoId rowId = KairoId.next("row");
        KairoId a = KairoId.next("a");
        KairoId b = KairoId.next("b");
        KairoId c = KairoId.next("c");

        // Parent width=300, gap=10 -> total gap=20. A=100, remaining=180 -> B(fill 1)=60, C(fill 2)=120.
        var row = new LayoutEngine.LayoutNode(rowId, "Row", LayoutEngine.Axis.HORIZONTAL,
                new ComputedStyle(Map.of("gap", "10")), Map.of(),
                List.of(
                        new LayoutEngine.LayoutNode(a, "Box", LayoutEngine.Axis.VERTICAL, new ComputedStyle(Map.of("width", "100", "height", "40")), Map.of(), List.of()),
                        new LayoutEngine.LayoutNode(b, "Box", LayoutEngine.Axis.VERTICAL, new ComputedStyle(Map.of("width", "fill(1)", "height", "40")), Map.of(), List.of()),
                        new LayoutEngine.LayoutNode(c, "Box", LayoutEngine.Axis.VERTICAL, new ComputedStyle(Map.of("width", "fill(2)", "height", "40")), Map.of(), List.of())
                ));

        var res = engine.compute(row, LayoutConstraints.fixed(300, 100), leaf(50, 40));
        LayoutBounds ba = res.boundsByNode().get(a);
        LayoutBounds bb = res.boundsByNode().get(b);
        LayoutBounds bc = res.boundsByNode().get(c);

        assertThat(ba.x()).isCloseTo(0.0, EPS);
        assertThat(ba.width()).isCloseTo(100.0, EPS);
        assertThat(bb.x()).isCloseTo(110.0, EPS);
        assertThat(bb.width()).isCloseTo(60.0, EPS);
        assertThat(bc.x()).isCloseTo(180.0, EPS);
        assertThat(bc.width()).isCloseTo(120.0, EPS);
        assertThat(bc.right()).isCloseTo(300.0, EPS);
    }

    @Test
    void alignsCrossAxisStartCenterEndAndStretch() {
        KairoId rowId = KairoId.next("row");
        KairoId s = KairoId.next("start");
        KairoId ctr = KairoId.next("center");
        KairoId end = KairoId.next("end");
        KairoId str = KairoId.next("stretch");

        var row = new LayoutEngine.LayoutNode(rowId, "Row", LayoutEngine.Axis.HORIZONTAL,
                new ComputedStyle(Map.of("align", "start")), Map.of(),
                List.of(
                        new LayoutEngine.LayoutNode(s, "Box", LayoutEngine.Axis.VERTICAL, new ComputedStyle(Map.of("width", "50", "height", "40", "align", "start")), Map.of(), List.of()),
                        new LayoutEngine.LayoutNode(ctr, "Box", LayoutEngine.Axis.VERTICAL, new ComputedStyle(Map.of("width", "50", "height", "40", "align", "center")), Map.of(), List.of()),
                        new LayoutEngine.LayoutNode(end, "Box", LayoutEngine.Axis.VERTICAL, new ComputedStyle(Map.of("width", "50", "height", "40", "align", "end")), Map.of(), List.of()),
                        new LayoutEngine.LayoutNode(str, "Box", LayoutEngine.Axis.VERTICAL, new ComputedStyle(Map.of("width", "50", "height", "fill")), Map.of(), List.of())
                ));

        var res = engine.compute(row, LayoutConstraints.fixed(300, 120), leaf(50, 40));
        assertThat(res.boundsByNode().get(s).y()).isCloseTo(0.0, EPS);
        assertThat(res.boundsByNode().get(ctr).y()).isCloseTo(40.0, EPS);
        assertThat(res.boundsByNode().get(end).y()).isCloseTo(80.0, EPS);
        assertThat(res.boundsByNode().get(str).y()).isCloseTo(0.0, EPS);
        assertThat(res.boundsByNode().get(str).height()).isCloseTo(120.0, EPS);
    }

    @Test
    void measuresHorizontalFlexChildrenAtAllocatedWidthSoWrappedRowHeightDoesNotOverlap() {
        KairoId colId = KairoId.next("col");
        KairoId rowId = KairoId.next("row");
        KairoId flexText = KairoId.next("flexText");
        KairoId fixedBtn = KairoId.next("fixedBtn");
        KairoId belowBox = KairoId.next("below");

        // Parent width = 300. Row has fixedBtn (180px) + gap (10) -> flexText gets 110px.
        // Leaf measurer wraps at maxWidth <= 110px to 2 lines (height=40), whereas at 300px it is 1 line (height=20).
        LayoutEngine.LeafMeasurer wrappingLeaf = (node, c) -> {
            if (node.id().equals(fixedBtn)) {
                return new LayoutEngine.MeasuredSize(180.0, 24.0);
            }
            if (node.id().equals(flexText)) {
                double maxW = c.maxWidth();
                int lines = (Double.isFinite(maxW) && maxW < 150.0) ? 2 : 1;
                return new LayoutEngine.MeasuredSize(Math.min(150.0, maxW), lines * 20.0);
            }
            return new LayoutEngine.MeasuredSize(50.0, 20.0);
        };

        var row = new LayoutEngine.LayoutNode(rowId, "Row", LayoutEngine.Axis.HORIZONTAL,
                new ComputedStyle(Map.of("gap", "10")), Map.of(),
                List.of(
                        new LayoutEngine.LayoutNode(flexText, "Text", LayoutEngine.Axis.VERTICAL,
                                new ComputedStyle(Map.of("grow", "1")), Map.of("value", "Wrapping Title"), List.of()),
                        new LayoutEngine.LayoutNode(fixedBtn, "Button", LayoutEngine.Axis.VERTICAL,
                                new ComputedStyle(Map.of("width", "180", "height", "24")), Map.of(), List.of())
                ));
        var below = new LayoutEngine.LayoutNode(belowBox, "Box", LayoutEngine.Axis.VERTICAL,
                new ComputedStyle(Map.of("height", "30")), Map.of(), List.of());
        var col = new LayoutEngine.LayoutNode(colId, "Column", LayoutEngine.Axis.VERTICAL,
                new ComputedStyle(Map.of("gap", "10")), Map.of(), List.of(row, below));

        var res = engine.compute(col, LayoutConstraints.fixed(300, 300), wrappingLeaf);
        assertThat(res.boundsByNode().get(flexText).width()).isCloseTo(110.0, EPS);
        assertThat(res.boundsByNode().get(flexText).height()).isCloseTo(40.0, EPS);
        assertThat(res.boundsByNode().get(rowId).height()).isCloseTo(40.0, EPS);
        assertThat(res.boundsByNode().get(belowBox).y()).isCloseTo(50.0, EPS);
    }

    @Test
    void honorsIndividualPaddingMarginOverridesAndPercentWithMarginBounds() {
        KairoId colId = KairoId.next("col");
        KairoId rowId = KairoId.next("row");
        KairoId pctChild = KairoId.next("pctChild");

        // Column 300x200 with padding: 10px, padding-left: 24px -> innerX = 24, innerW = 300 - 34 = 266.
        // Row has width: 100% and margin: 8px, margin-right: 16px -> marginH = 24, width = 266 - 24 = 242, right = 24 + 8 + 242 = 274 (274 + 16 margin-right = 290, + 10 pad-right = 300).
        var row = new LayoutEngine.LayoutNode(rowId, "Row", LayoutEngine.Axis.HORIZONTAL,
                new ComputedStyle(Map.of("width", "100%", "height", "40", "margin", "8", "margin-right", "16")),
                Map.of(),
                List.of(new LayoutEngine.LayoutNode(pctChild, "Box", LayoutEngine.Axis.VERTICAL,
                        new ComputedStyle(Map.of("width", "100%", "height", "20", "margin-left", "10")), Map.of(), List.of())));
        var col = new LayoutEngine.LayoutNode(colId, "Column", LayoutEngine.Axis.VERTICAL,
                new ComputedStyle(Map.of("padding", "10", "padding-left", "24")), Map.of(), List.of(row));

        var res = engine.compute(col, LayoutConstraints.fixed(300, 200), leaf(40, 20));
        LayoutBounds rowBounds = res.boundsByNode().get(rowId);
        LayoutBounds childBounds = res.boundsByNode().get(pctChild);
        assertThat(rowBounds.x()).isCloseTo(32.0, EPS);
        assertThat(rowBounds.width()).isCloseTo(242.0, EPS);
        assertThat(childBounds.x()).isCloseTo(42.0, EPS);
        assertThat(childBounds.width()).isCloseTo(232.0, EPS);
        assertThat(res.overflowByNode().get(colId)).isFalse();
        assertThat(res.overflowByNode().get(rowId)).isFalse();
    }
}
