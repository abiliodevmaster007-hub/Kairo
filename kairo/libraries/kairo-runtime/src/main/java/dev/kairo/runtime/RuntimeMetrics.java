package dev.kairo.runtime;

import dev.kairo.core.KairoId;
import dev.kairo.renderer.api.RenderPatch;

import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Per-frame runtime timing, layout sub-pass breakdown, leaf measurement cost,
 * and reconciliation cardinality metrics for KairoRuntime and Kairo Inspector diagnostics.
 */
public record RuntimeMetrics(
        long treeConstructionNanos,
        long styleResolutionNanos,
        long layoutNanos,
        long reconciliationNanos,
        long patchApplicationNanos,
        long totalNanos,
        int nodesRebuilt,
        int layoutNodesProcessed,
        int nodesCreated,
        int nodesChanged,
        int nodesMoved,
        int nodesRemoved,
        int patchesEmitted,
        long leafMeasureNanos,
        long layoutMeasureNanos,
        long layoutDistributeNanos,
        long layoutOverflowNanos,
        int leafMeasureCalls
) {
    public static final double FRAME_BUDGET_60FPS_MILLIS = 16.67;

    public static final RuntimeMetrics ZERO = new RuntimeMetrics(
            0L, 0L, 0L, 0L, 0L, 0L, 0, 0, 0, 0, 0, 0, 0, 0L, 0L, 0L, 0L, 0
    );

    public record FrameStatsSummary(
            int frameCount,
            double avgTotalMillis,
            double p50TotalMillis,
            double p95TotalMillis,
            double maxTotalMillis,
            double avgTreeConstructionMillis,
            double avgStyleResolutionMillis,
            double avgLayoutMillis,
            double avgLeafMeasureMillis,
            double avgReconciliationMillis,
            double avgPatchApplicationMillis,
            long totalLeafMeasureCalls,
            double avgNodesRebuilt,
            int framesOver16Ms
    ) {
        public static final FrameStatsSummary EMPTY = new FrameStatsSummary(
                0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0.0, 0L, 0.0, 0
        );
    }

    public RuntimeMetrics(
            long treeConstructionNanos,
            long styleResolutionNanos,
            long layoutNanos,
            long reconciliationNanos,
            long patchApplicationNanos,
            long totalNanos,
            int nodesRebuilt,
            int layoutNodesProcessed,
            int nodesCreated,
            int nodesChanged,
            int nodesMoved,
            int nodesRemoved,
            int patchesEmitted) {
        this(
                treeConstructionNanos,
                styleResolutionNanos,
                layoutNanos,
                reconciliationNanos,
                patchApplicationNanos,
                totalNanos,
                nodesRebuilt,
                layoutNodesProcessed,
                nodesCreated,
                nodesChanged,
                nodesMoved,
                nodesRemoved,
                patchesEmitted,
                0L, 0L, 0L, 0L, 0
        );
    }

    public static RuntimeMetrics fromFrame(
            long treeConstructionNanos,
            long styleResolutionNanos,
            long layoutNanos,
            long reconciliationNanos,
            long patchApplicationNanos,
            long totalNanos,
            int nodesRebuilt,
            int layoutNodesProcessed,
            List<RenderPatch> patches) {
        return fromFrame(
                treeConstructionNanos,
                styleResolutionNanos,
                layoutNanos,
                reconciliationNanos,
                patchApplicationNanos,
                totalNanos,
                nodesRebuilt,
                layoutNodesProcessed,
                patches,
                0L,
                0L,
                0L,
                0L,
                0
        );
    }

    public static RuntimeMetrics fromFrame(
            long treeConstructionNanos,
            long styleResolutionNanos,
            long layoutNanos,
            long reconciliationNanos,
            long patchApplicationNanos,
            long totalNanos,
            int nodesRebuilt,
            int layoutNodesProcessed,
            List<RenderPatch> patches,
            long leafMeasureNanos,
            long layoutMeasureNanos,
            long layoutDistributeNanos,
            long layoutOverflowNanos,
            int leafMeasureCalls) {
        Set<KairoId> createdIds = new HashSet<>();
        Set<KairoId> changedIds = new HashSet<>();
        int moved = 0;
        int removed = 0;

        if (patches != null) {
            for (RenderPatch patch : patches) {
                if (patch instanceof RenderPatch.CreateNode cn) {
                    createdIds.add(cn.id());
                } else if (patch instanceof RenderPatch.RemoveNode) {
                    removed++;
                } else if (patch instanceof RenderPatch.MoveChild mc) {
                    moved++;
                    if (!createdIds.contains(mc.childId())) {
                        changedIds.add(mc.childId());
                    }
                } else if (patch instanceof RenderPatch.UpdateProp up) {
                    if (!createdIds.contains(up.id())) {
                        changedIds.add(up.id());
                    }
                } else if (patch instanceof RenderPatch.UpdateStyle us) {
                    if (!createdIds.contains(us.id())) {
                        changedIds.add(us.id());
                    }
                } else if (patch instanceof RenderPatch.UpdateVisualStates uv) {
                    if (!createdIds.contains(uv.id())) {
                        changedIds.add(uv.id());
                    }
                } else if (patch instanceof RenderPatch.UpdateBounds ub) {
                    if (!createdIds.contains(ub.id())) {
                        changedIds.add(ub.id());
                    }
                }
            }
        }

        return new RuntimeMetrics(
                Math.max(0L, treeConstructionNanos),
                Math.max(0L, styleResolutionNanos),
                Math.max(0L, layoutNanos),
                Math.max(0L, reconciliationNanos),
                Math.max(0L, patchApplicationNanos),
                Math.max(0L, totalNanos),
                Math.max(0, nodesRebuilt),
                Math.max(0, layoutNodesProcessed),
                createdIds.size(),
                changedIds.size(),
                moved,
                removed,
                patches != null ? patches.size() : 0,
                Math.max(0L, leafMeasureNanos),
                Math.max(0L, layoutMeasureNanos),
                Math.max(0L, layoutDistributeNanos),
                Math.max(0L, layoutOverflowNanos),
                Math.max(0, leafMeasureCalls)
        );
    }

    public static FrameStatsSummary summarize(List<RuntimeMetrics> frames) {
        if (frames == null || frames.isEmpty()) {
            return FrameStatsSummary.EMPTY;
        }
        int n = frames.size();
        double[] totals = new double[n];
        double sumTotal = 0.0;
        double sumBuild = 0.0;
        double sumStyle = 0.0;
        double sumLayout = 0.0;
        double sumLeaf = 0.0;
        double sumReconcile = 0.0;
        double sumPatch = 0.0;
        long sumLeafCalls = 0L;
        long sumNodesRebuilt = 0L;
        int overBudget = 0;

        for (int i = 0; i < n; i++) {
            RuntimeMetrics m = frames.get(i);
            double totalMs = m.totalMillis();
            totals[i] = totalMs;
            sumTotal += totalMs;
            sumBuild += m.treeConstructionMillis();
            sumStyle += m.styleResolutionMillis();
            sumLayout += m.layoutMillis();
            sumLeaf += m.leafMeasureMillis();
            sumReconcile += m.reconciliationMillis();
            sumPatch += m.patchApplicationMillis();
            sumLeafCalls += m.leafMeasureCalls();
            sumNodesRebuilt += m.nodesRebuilt();
            if (totalMs > FRAME_BUDGET_60FPS_MILLIS) {
                overBudget++;
            }
        }

        Arrays.sort(totals);
        double p50 = percentileSorted(totals, 0.50);
        double p95 = percentileSorted(totals, 0.95);
        double max = totals[n - 1];

        return new FrameStatsSummary(
                n,
                sumTotal / n,
                p50,
                p95,
                max,
                sumBuild / n,
                sumStyle / n,
                sumLayout / n,
                sumLeaf / n,
                sumReconcile / n,
                sumPatch / n,
                sumLeafCalls,
                (double) sumNodesRebuilt / n,
                overBudget
        );
    }

    private static double percentileSorted(double[] sorted, double p) {
        if (sorted.length == 0) {
            return 0.0;
        }
        if (sorted.length == 1) {
            return sorted[0];
        }
        int idx = (int) Math.ceil(p * sorted.length) - 1;
        int clamped = Math.max(0, Math.min(sorted.length - 1, idx));
        return sorted[clamped];
    }

    public double treeConstructionMillis() {
        return treeConstructionNanos / 1_000_000.0;
    }

    public double styleResolutionMillis() {
        return styleResolutionNanos / 1_000_000.0;
    }

    public double layoutMillis() {
        return layoutNanos / 1_000_000.0;
    }

    public double reconciliationMillis() {
        return reconciliationNanos / 1_000_000.0;
    }

    public double patchApplicationMillis() {
        return patchApplicationNanos / 1_000_000.0;
    }

    public double totalMillis() {
        return totalNanos / 1_000_000.0;
    }

    public double leafMeasureMillis() {
        return leafMeasureNanos / 1_000_000.0;
    }

    public double layoutMeasureMillis() {
        return layoutMeasureNanos / 1_000_000.0;
    }

    public double layoutDistributeMillis() {
        return layoutDistributeNanos / 1_000_000.0;
    }

    public double layoutOverflowMillis() {
        return layoutOverflowNanos / 1_000_000.0;
    }
}
