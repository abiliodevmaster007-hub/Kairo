package dev.kairo.layout;

import dev.kairo.core.KairoId;
import dev.kairo.style.ComputedStyle;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Platform-independent Kairo Layout Engine orchestrating:
 * 1) MeasurePass -> 2) DistributePass -> 3) OverflowPass.
 * Includes a bounded incremental leaf-measurement cache across frames when
 * LeafMeasurer identity, style, props, and clamped constraints match.
 */
public final class LayoutEngine {
    public enum Axis { VERTICAL, HORIZONTAL, OVERLAY }

    public interface LeafMeasurer {
        MeasuredSize measureLeaf(LayoutNode node, LayoutConstraints constraints);
    }

    public record MeasuredSize(double width, double height) {}

    public record LayoutNode(
            KairoId id,
            String componentType,
            Axis axis,
            ComputedStyle style,
            Map<String, String> props,
            List<LayoutNode> children
    ) {}

    public record LayoutMetrics(
            long measureNanos,
            long distributeNanos,
            long overflowNanos,
            long leafMeasureNanos,
            int leafMeasureCalls
    ) {
        public static final LayoutMetrics ZERO = new LayoutMetrics(0L, 0L, 0L, 0L, 0);
    }

    public record LayoutResult(
            Map<KairoId, LayoutBounds> boundsByNode,
            Map<KairoId, Boolean> overflowByNode,
            Map<KairoId, OverflowPolicy.OverflowInfo> overflowDetails,
            Map<KairoId, MeasuredSize> measuredSizes,
            LayoutMetrics metrics
    ) {
        public LayoutResult(
                Map<KairoId, LayoutBounds> boundsByNode,
                Map<KairoId, Boolean> overflowByNode) {
            this(boundsByNode, overflowByNode, Map.of(), Map.of(), LayoutMetrics.ZERO);
        }

        public LayoutResult(
                Map<KairoId, LayoutBounds> boundsByNode,
                Map<KairoId, Boolean> overflowByNode,
                Map<KairoId, OverflowPolicy.OverflowInfo> overflowDetails,
                Map<KairoId, MeasuredSize> measuredSizes) {
            this(boundsByNode, overflowByNode, overflowDetails, measuredSizes, LayoutMetrics.ZERO);
        }
    }

    private record LeafCacheKey(
            String componentType,
            ComputedStyle style,
            Map<String, String> props,
            LayoutConstraints constraints
    ) {}

    private static final int MAX_LEAF_CACHE_ENTRIES = 4096;

    private final MeasurePass measurePass = new MeasurePass();
    private final DistributePass distributePass = new DistributePass();
    private final OverflowPass overflowPass = new OverflowPass();
    private final Map<LeafCacheKey, MeasuredSize> leafCache =
            new LinkedHashMap<>(256, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<LeafCacheKey, MeasuredSize> eldest) {
                    return size() > MAX_LEAF_CACHE_ENTRIES;
                }
            };
    private LeafMeasurer cachedMeasurerOwner;
    private long leafCacheHits;
    private long leafCacheMisses;

    public long leafCacheHits() {
        return leafCacheHits;
    }

    public long leafCacheMisses() {
        return leafCacheMisses;
    }

    public synchronized void invalidateLeafCache() {
        leafCache.clear();
    }

    public LayoutResult compute(LayoutNode root, LayoutConstraints rootConstraints, LeafMeasurer leafMeasurer) {
        if (leafMeasurer != cachedMeasurerOwner) {
            synchronized (this) {
                if (leafMeasurer != cachedMeasurerOwner) {
                    leafCache.clear();
                    cachedMeasurerOwner = leafMeasurer;
                }
            }
        }

        long[] leafMeasureNanos = new long[1];
        int[] leafMeasureCalls = new int[1];
        LeafMeasurer timedMeasurer = (node, constraints) -> {
            LeafCacheKey key = new LeafCacheKey(node.componentType(), node.style(), node.props(), constraints);
            synchronized (this) {
                MeasuredSize cached = leafCache.get(key);
                if (cached != null) {
                    leafCacheHits++;
                    return cached;
                }
                leafCacheMisses++;
            }
            long leafStart = System.nanoTime();
            MeasuredSize size = leafMeasurer != null
                    ? leafMeasurer.measureLeaf(node, constraints)
                    : new MeasuredSize(0.0, 0.0);
            leafMeasureNanos[0] += Math.max(0L, System.nanoTime() - leafStart);
            leafMeasureCalls[0]++;
            synchronized (this) {
                leafCache.put(key, size);
            }
            return size;
        };

        long measureStart = System.nanoTime();
        Map<KairoId, MeasuredSize> measured = measurePass.execute(root, rootConstraints, timedMeasurer);
        long measureNanos = Math.max(0L, System.nanoTime() - measureStart);

        MeasuredSize rootMeasured = measured.get(root.id());
        LayoutSize rootWSpec = LayoutStyleReader.size(root, "width", new LayoutSize.Fill(1));
        LayoutSize rootHSpec = LayoutStyleReader.size(root, "height", new LayoutSize.Fill(1));
        double rootW = rootConstraints.clampWidth(resolveRootDimension(rootWSpec, rootMeasured.width(), rootConstraints.maxWidth()));
        double rootH = rootConstraints.clampHeight(resolveRootDimension(rootHSpec, rootMeasured.height(), rootConstraints.maxHeight()));

        long distributeStart = System.nanoTime();
        Map<KairoId, LayoutBounds> bounds = distributePass.execute(root, new LayoutBounds(0, 0, rootW, rootH), measured);
        long distributeNanos = Math.max(0L, System.nanoTime() - distributeStart);

        long overflowStart = System.nanoTime();
        OverflowPass.Result overflowResult = overflowPass.execute(root, bounds);
        long overflowNanos = Math.max(0L, System.nanoTime() - overflowStart);

        LayoutMetrics layoutMetrics = new LayoutMetrics(
                measureNanos,
                distributeNanos,
                overflowNanos,
                leafMeasureNanos[0],
                leafMeasureCalls[0]
        );

        return new LayoutResult(
                Collections.unmodifiableMap(bounds),
                Collections.unmodifiableMap(overflowResult.overflowFlags()),
                Collections.unmodifiableMap(overflowResult.details()),
                Collections.unmodifiableMap(measured),
                layoutMetrics
        );
    }

    private static double resolveRootDimension(LayoutSize spec, double intrinsic, double available) {
        if (spec instanceof LayoutSize.Fixed fixed) return fixed.px();
        if (spec instanceof LayoutSize.Percent pct && Double.isFinite(available)) return available * pct.fraction();
        if (spec instanceof LayoutSize.Fill) return Double.isFinite(available) ? available : intrinsic;
        return intrinsic;
    }
}
