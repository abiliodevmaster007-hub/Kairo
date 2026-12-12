package dev.kairo.layout;

import dev.kairo.core.KairoId;
import dev.kairo.style.ComputedStyle;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Pass 1 of Kairo Layout Engine: recursive intrinsic measurement with additive padding/margins,
 * min/max clamping, wrap line estimation, Scroll viewport expansion, and leaf-only LeafMeasurer calls.
 */
final class MeasurePass {
    Map<KairoId, LayoutEngine.MeasuredSize> execute(
            LayoutEngine.LayoutNode root,
            LayoutConstraints rootConstraints,
            LayoutEngine.LeafMeasurer leafMeasurer) {
        Map<KairoId, LayoutEngine.MeasuredSize> measured = new LinkedHashMap<>();
        measureNode(root, rootConstraints, leafMeasurer, measured);
        return measured;
    }

    private LayoutEngine.MeasuredSize measureNode(
            LayoutEngine.LayoutNode node,
            LayoutConstraints incoming,
            LayoutEngine.LeafMeasurer leafMeasurer,
            Map<KairoId, LayoutEngine.MeasuredSize> out) {
        double minW = LayoutStyleReader.minWidth(node);
        double maxW = LayoutStyleReader.maxWidth(node);
        double minH = LayoutStyleReader.minHeight(node);
        double maxH = LayoutStyleReader.maxHeight(node);

        LayoutConstraints nodeConstraints = new LayoutConstraints(
                Math.max(incoming.minWidth(), minW),
                Math.min(incoming.maxWidth(), maxW),
                Math.max(incoming.minHeight(), minH),
                Math.min(incoming.maxHeight(), maxH)
        );

        LayoutSize wSpec = LayoutStyleReader.size(node, "width", new LayoutSize.Auto());
        LayoutSize hSpec = LayoutStyleReader.size(node, "height", new LayoutSize.Auto());

        double effMaxW = nodeConstraints.maxWidth();
        if (wSpec instanceof LayoutSize.Fixed fixed) {
            effMaxW = Math.min(effMaxW, LayoutStyleReader.clampDimension(fixed.px(), minW, maxW));
        } else if (wSpec instanceof LayoutSize.Percent pct && Double.isFinite(incoming.maxWidth())) {
            effMaxW = Math.min(effMaxW, LayoutStyleReader.clampDimension(incoming.maxWidth() * pct.fraction(), minW, maxW));
        }
        double effMaxH = nodeConstraints.maxHeight();
        if (hSpec instanceof LayoutSize.Fixed fixed) {
            effMaxH = Math.min(effMaxH, LayoutStyleReader.clampDimension(fixed.px(), minH, maxH));
        } else if (hSpec instanceof LayoutSize.Percent pct && Double.isFinite(incoming.maxHeight())) {
            effMaxH = Math.min(effMaxH, LayoutStyleReader.clampDimension(incoming.maxHeight() * pct.fraction(), minH, maxH));
        }
        LayoutConstraints effectiveConstraints = new LayoutConstraints(
                nodeConstraints.minWidth(),
                Math.max(nodeConstraints.minWidth(), effMaxW),
                nodeConstraints.minHeight(),
                Math.max(nodeConstraints.minHeight(), effMaxH)
        );

        if (node.children().isEmpty()) {
            boolean deterministicW = wSpec instanceof LayoutSize.Fixed
                    || (wSpec instanceof LayoutSize.Percent && Double.isFinite(incoming.maxWidth()));
            boolean deterministicH = hSpec instanceof LayoutSize.Fixed
                    || (hSpec instanceof LayoutSize.Percent && Double.isFinite(incoming.maxHeight()));
            double w;
            double h;
            if (deterministicW && deterministicH) {
                w = resolveMeasuredDimension(wSpec, 0.0, incoming.maxWidth(), minW, maxW);
                h = resolveMeasuredDimension(hSpec, 0.0, incoming.maxHeight(), minH, maxH);
            } else {
                LayoutEngine.MeasuredSize leaf = leafMeasurer.measureLeaf(node, effectiveConstraints);
                w = resolveMeasuredDimension(wSpec, leaf.width(), incoming.maxWidth(), minW, maxW);
                h = resolveMeasuredDimension(hSpec, leaf.height(), incoming.maxHeight(), minH, maxH);
            }
            LayoutEngine.MeasuredSize result = new LayoutEngine.MeasuredSize(
                    nodeConstraints.clampWidth(w),
                    nodeConstraints.clampHeight(h)
            );
            out.put(node.id(), result);
            return result;
        }

        ComputedStyle.EdgeInsets padding = LayoutStyleReader.padding(node);
        double gap = LayoutStyleReader.gap(node);
        LayoutEngine.Axis axis = LayoutStyleReader.axis(node);
        boolean isScroll = "Scroll".equals(node.componentType())
                || "List".equals(node.componentType())
                || LayoutStyleReader.overflowPolicy(node) == OverflowPolicy.SCROLL;

        double innerMaxW = Double.isFinite(effectiveConstraints.maxWidth())
                ? Math.max(0, effectiveConstraints.maxWidth() - padding.horizontal())
                : Double.POSITIVE_INFINITY;
        double innerMaxH = Double.isFinite(effectiveConstraints.maxHeight())
                ? Math.max(0, effectiveConstraints.maxHeight() - padding.vertical())
                : Double.POSITIVE_INFINITY;

        if (isScroll && axis == LayoutEngine.Axis.VERTICAL) {
            innerMaxH = Double.POSITIVE_INFINITY;
        } else if (isScroll && axis == LayoutEngine.Axis.HORIZONTAL) {
            innerMaxW = Double.POSITIVE_INFINITY;
        }

        LayoutConstraints baseInner = LayoutConstraints.atMost(innerMaxW, innerMaxH);
        boolean wrap = LayoutStyleReader.wrap(node);

        double contentW = 0;
        double contentH = 0;

        if (axis == LayoutEngine.Axis.OVERLAY) {
            for (LayoutEngine.LayoutNode child : node.children()) {
                ComputedStyle.EdgeInsets cmMargin = LayoutStyleReader.margin(child);
                LayoutEngine.MeasuredSize cs = measureNode(child, baseInner.shrinkBy(cmMargin), leafMeasurer, out);
                contentW = Math.max(contentW, cs.width() + cmMargin.horizontal());
                contentH = Math.max(contentH, cs.height() + cmMargin.vertical());
            }
        } else if (axis == LayoutEngine.Axis.HORIZONTAL && !wrap && Double.isFinite(innerMaxW)) {
            int count = node.children().size();
            ComputedStyle.EdgeInsets[] margins = new ComputedStyle.EdgeInsets[count];
            LayoutSize[] cwSpecs = new LayoutSize[count];
            double[] cMinWs = new double[count];
            double[] cMaxWs = new double[count];
            double[] cGrows = new double[count];
            double[] cShrinks = new double[count];
            double[] baseWidths = new double[count];
            LayoutEngine.MeasuredSize[] childSizes = new LayoutEngine.MeasuredSize[count];

            double fixedAndMargins = count > 1 ? (count - 1) * gap : 0.0;
            double totalGrowWeight = 0.0;
            double totalShrinkWeighted = 0.0;

            for (int i = 0; i < count; i++) {
                LayoutEngine.LayoutNode child = node.children().get(i);
                margins[i] = LayoutStyleReader.margin(child);
                cwSpecs[i] = LayoutStyleReader.size(child, "width", new LayoutSize.Auto());
                cMinWs[i] = LayoutStyleReader.minWidth(child);
                cMaxWs[i] = LayoutStyleReader.maxWidth(child);
                cGrows[i] = cwSpecs[i] instanceof LayoutSize.Fill fill
                        ? fill.weight()
                        : LayoutStyleReader.grow(child);
                cShrinks[i] = LayoutStyleReader.shrink(child);

                if (cGrows[i] > 0) {
                    totalGrowWeight += cGrows[i];
                    baseWidths[i] = cMinWs[i];
                    fixedAndMargins += cMinWs[i] + margins[i].horizontal();
                } else {
                    childSizes[i] = measureNode(child, baseInner.shrinkBy(margins[i]), leafMeasurer, out);
                    double availMain = Math.max(0.0, innerMaxW - margins[i].horizontal());
                    double resolvedChildW = resolveMeasuredDimension(
                            cwSpecs[i], childSizes[i].width(), availMain, cMinWs[i], cMaxWs[i]);
                    baseWidths[i] = resolvedChildW;
                    fixedAndMargins += resolvedChildW + margins[i].horizontal();
                    totalShrinkWeighted += cShrinks[i] * Math.max(0.0, resolvedChildW - cMinWs[i]);
                }
            }

            double remaining = innerMaxW - fixedAndMargins;
            if (totalGrowWeight > 0) {
                double[] allocWidths = new double[count];
                boolean[] frozen = new boolean[count];
                double rem = Math.max(0.0, remaining);
                double weightSum = totalGrowWeight;
                for (int iter = 0; iter < count && rem > 1e-6 && weightSum > 0; iter++) {
                    boolean clampedAny = false;
                    for (int i = 0; i < count; i++) {
                        if (frozen[i] || cGrows[i] <= 0) continue;
                        double candidate = baseWidths[i] + rem * (cGrows[i] / weightSum);
                        if (Double.isFinite(cMaxWs[i]) && candidate >= cMaxWs[i]) {
                            allocWidths[i] = Math.max(baseWidths[i], cMaxWs[i]);
                            rem -= (allocWidths[i] - baseWidths[i]);
                            weightSum -= cGrows[i];
                            frozen[i] = true;
                            clampedAny = true;
                        }
                    }
                    if (!clampedAny) break;
                }
                for (int i = 0; i < count; i++) {
                    if (cGrows[i] > 0) {
                        if (!frozen[i]) {
                            double share = (rem > 0 && weightSum > 0) ? rem * (cGrows[i] / weightSum) : 0.0;
                            allocWidths[i] = LayoutStyleReader.clampDimension(baseWidths[i] + share, cMinWs[i], cMaxWs[i]);
                        }
                        LayoutEngine.LayoutNode child = node.children().get(i);
                        double childMaxW = allocWidths[i] > 0.5
                                ? allocWidths[i]
                                : Math.max(0.0, innerMaxW - margins[i].horizontal());
                        double childMaxH = Double.isFinite(innerMaxH)
                                ? Math.max(0.0, innerMaxH - margins[i].vertical())
                                : Double.POSITIVE_INFINITY;
                        childSizes[i] = measureNode(
                                child,
                                LayoutConstraints.atMost(childMaxW, childMaxH),
                                leafMeasurer,
                                out);
                    }
                }
            } else if (remaining < -0.5 && totalShrinkWeighted > 0) {
                double[] shrunkWidths = new double[count];
                boolean[] frozen = new boolean[count];
                double budget = -remaining;
                double shrinkWeightSum = totalShrinkWeighted;
                for (int iter = 0; iter < count && budget > 1e-6 && shrinkWeightSum > 0; iter++) {
                    boolean clampedAny = false;
                    for (int i = 0; i < count; i++) {
                        if (frozen[i] || cGrows[i] > 0 || cShrinks[i] <= 0) continue;
                        double reducible = Math.max(0.0, baseWidths[i] - cMinWs[i]);
                        double share = budget * ((cShrinks[i] * reducible) / shrinkWeightSum);
                        if (share >= reducible) {
                            shrunkWidths[i] = cMinWs[i];
                            budget -= reducible;
                            shrinkWeightSum -= cShrinks[i] * reducible;
                            frozen[i] = true;
                            clampedAny = true;
                        }
                    }
                    if (!clampedAny) break;
                }
                for (int i = 0; i < count; i++) {
                    if (cGrows[i] > 0 || cShrinks[i] <= 0) continue;
                    if (!frozen[i]) {
                        double reducible = Math.max(0.0, baseWidths[i] - cMinWs[i]);
                        double share = (shrinkWeightSum > 0 && budget > 0)
                                ? budget * ((cShrinks[i] * reducible) / shrinkWeightSum)
                                : 0.0;
                        shrunkWidths[i] = Math.max(cMinWs[i], baseWidths[i] - share);
                    }
                    if (shrunkWidths[i] + 0.5 < baseWidths[i] && shrunkWidths[i] > 0.5) {
                        LayoutEngine.LayoutNode child = node.children().get(i);
                        double childMaxH = Double.isFinite(innerMaxH)
                                ? Math.max(0.0, innerMaxH - margins[i].vertical())
                                : Double.POSITIVE_INFINITY;
                        childSizes[i] = measureNode(
                                child,
                                LayoutConstraints.atMost(shrunkWidths[i], childMaxH),
                                leafMeasurer,
                                out);
                    }
                }
            }

            double lineW = 0.0;
            double lineH = 0.0;
            for (int i = 0; i < count; i++) {
                double cw = childSizes[i].width() + margins[i].horizontal();
                double ch = childSizes[i].height() + margins[i].vertical();
                lineW = (i == 0) ? cw : (lineW + gap + cw);
                lineH = Math.max(lineH, ch);
            }
            contentW = lineW;
            contentH = lineH;
        } else if (axis == LayoutEngine.Axis.HORIZONTAL) {
            double lineW = 0;
            double lineH = 0;
            int lineItems = 0;
            for (LayoutEngine.LayoutNode child : node.children()) {
                ComputedStyle.EdgeInsets cmMargin = LayoutStyleReader.margin(child);
                LayoutEngine.MeasuredSize cs = measureNode(child, baseInner.shrinkBy(cmMargin), leafMeasurer, out);
                double cw = cs.width() + cmMargin.horizontal();
                double ch = cs.height() + cmMargin.vertical();
                double nextLineW = lineItems == 0 ? cw : lineW + gap + cw;
                if (wrap && Double.isFinite(innerMaxW) && lineItems > 0 && nextLineW > innerMaxW + 0.5) {
                    contentW = Math.max(contentW, lineW);
                    contentH += lineH + gap;
                    lineW = cw;
                    lineH = ch;
                    lineItems = 1;
                } else {
                    lineW = nextLineW;
                    lineH = Math.max(lineH, ch);
                    lineItems++;
                }
            }
            contentW = Math.max(contentW, lineW);
            contentH += lineH;
        } else {
            double colW = 0;
            double colH = 0;
            int colItems = 0;
            for (LayoutEngine.LayoutNode child : node.children()) {
                ComputedStyle.EdgeInsets cmMargin = LayoutStyleReader.margin(child);
                LayoutEngine.MeasuredSize cs = measureNode(child, baseInner.shrinkBy(cmMargin), leafMeasurer, out);
                double cw = cs.width() + cmMargin.horizontal();
                double ch = cs.height() + cmMargin.vertical();
                double nextColH = colItems == 0 ? ch : colH + gap + ch;
                if (wrap && Double.isFinite(innerMaxH) && colItems > 0 && nextColH > innerMaxH + 0.5) {
                    contentH = Math.max(contentH, colH);
                    contentW += colW + gap;
                    colH = ch;
                    colW = cw;
                    colItems = 1;
                } else {
                    colH = nextColH;
                    colW = Math.max(colW, cw);
                    colItems++;
                }
            }
            contentH = Math.max(contentH, colH);
            contentW += colW;
        }

        double rawW = contentW + padding.horizontal();
        double rawH = contentH + padding.vertical();
        double resolvedW = resolveMeasuredDimension(wSpec, rawW, incoming.maxWidth(), minW, maxW);
        double resolvedH = resolveMeasuredDimension(hSpec, rawH, incoming.maxHeight(), minH, maxH);

        LayoutEngine.MeasuredSize result = new LayoutEngine.MeasuredSize(
                nodeConstraints.clampWidth(resolvedW),
                nodeConstraints.clampHeight(resolvedH)
        );
        out.put(node.id(), result);
        return result;
    }

    private static double resolveMeasuredDimension(
            LayoutSize spec,
            double intrinsic,
            double available,
            double minVal,
            double maxVal) {
        double v;
        if (spec instanceof LayoutSize.Fixed fixed) {
            v = fixed.px();
        } else if (spec instanceof LayoutSize.Percent pct && Double.isFinite(available)) {
            v = available * pct.fraction();
        } else {
            v = intrinsic;
        }
        return LayoutStyleReader.clampDimension(v, minVal, maxVal);
    }
}
