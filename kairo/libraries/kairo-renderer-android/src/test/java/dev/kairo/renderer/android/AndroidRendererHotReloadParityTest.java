package dev.kairo.renderer.android;

import dev.kairo.core.KairoId;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

final class AndroidRendererHotReloadParityTest {

    @Test
    void validatesHotReloadStyleAndPropPatchBatchesAndEncodesUpdatedVisualAppearance() {
        KairoId cardId = KairoId.next("card");
        KairoId titleId = KairoId.next("title");

        ComputedStyle initialStyle = new ComputedStyle(Map.of(
                "background", "#18181B",
                "border-color", "#3F3F46",
                "border-width", "1px",
                "radius", "12px",
                "color", "#F4F4F5"
        ));
        ComputedStyle reloadedStyle = new ComputedStyle(Map.of(
                "background", "#0F172A",
                "border-color", "#38BDF8",
                "border-width", "2px",
                "radius", "16px",
                "color", "#38BDF8",
                "font-size", "20px",
                "font-weight", "bold"
        ));

        List<RenderPatch> hotReloadBatch = List.of(
                new RenderPatch.UpdateStyle(cardId, reloadedStyle),
                new RenderPatch.UpdateBounds(cardId, new LayoutBounds(0, 0, 360, 140)),
                new RenderPatch.UpdateStyle(titleId, reloadedStyle),
                new RenderPatch.UpdateProp(titleId, "value", "Hot Reloaded"),
                new RenderPatch.UpdateVisualStates(cardId, Set.of(VisualState.FOCUSED))
        );

        assertThatCode(() -> RenderPatchBatchValidator.validate(hotReloadBatch)).doesNotThrowAnyException();

        KairoSceneEncoder.EncodedVisualNode before = KairoSceneEncoder.encode(
                "Card",
                initialStyle,
                new LayoutBounds(0, 0, 360, 140),
                Set.of(),
                Map.of()
        );
        KairoSceneEncoder.EncodedVisualNode after = KairoSceneEncoder.encode(
                "Card",
                reloadedStyle,
                new LayoutBounds(0, 0, 360, 140),
                Set.of(VisualState.FOCUSED),
                Map.of()
        );

        assertThat(before.backgroundArgb()).isEqualTo(0xFF18181B);
        assertThat(after.backgroundArgb()).isEqualTo(0xFF0F172A);
        assertThat(after.borderArgb()).isEqualTo(0xFF38BDF8);
        assertThat(after.borderWidthPx()).isEqualTo(2.0f);
        assertThat(after.cornerRadiusPx()).isEqualTo(16.0f);
        assertThat(after.textArgb()).isEqualTo(0xFF38BDF8);
        assertThat(after.fontSizePx()).isEqualTo(20.0f);
        assertThat(after.bold()).isTrue();
        assertThat(after.visualFlags() & KairoSceneEncoder.FLAG_FOCUSED).isNotZero();
    }
}
