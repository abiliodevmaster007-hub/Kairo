package dev.kairo.renderer.android;

import dev.kairo.renderer.api.RenderEngineStats;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

final class RenderEngineStatsTest {

    @Test
    void preservesBackwardsCompatibleConstructorAndTracksLeafMeasurementFields() {
        RenderEngineStats legacy = new RenderEngineStats(
                "android-views-canvas-v1",
                false,
                12,
                4,
                28L,
                420L
        );
        assertThat(legacy.backendName()).isEqualTo("android-views-canvas-v1");
        assertThat(legacy.mountedNodes()).isEqualTo(12);
        assertThat(legacy.leafMeasureCalls()).isZero();
        assertThat(legacy.lastLeafMeasureMicros()).isZero();

        RenderEngineStats instrumented = new RenderEngineStats(
                "android-views+cpp-sdf-v1",
                true,
                24,
                7,
                110L,
                950L,
                18L,
                64L
        );
        assertThat(instrumented.nativeAccelerated()).isTrue();
        assertThat(instrumented.leafMeasureCalls()).isEqualTo(18L);
        assertThat(instrumented.lastLeafMeasureMicros()).isEqualTo(64L);
    }
}
