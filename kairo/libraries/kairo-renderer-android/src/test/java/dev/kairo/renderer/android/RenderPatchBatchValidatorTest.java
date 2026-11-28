package dev.kairo.renderer.android;

import dev.kairo.core.KairoId;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;
import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class RenderPatchBatchValidatorTest {

    @Test
    void acceptsValidMixedPatchBatches() {
        KairoId parent = KairoId.next("col");
        KairoId child = KairoId.next("btn");

        List<RenderPatch> batch = List.of(
                new RenderPatch.CreateNode(parent, "Column", Map.of(), ComputedStyle.empty()),
                new RenderPatch.CreateNode(child, "Button", Map.of("text", "Go"), ComputedStyle.empty()),
                new RenderPatch.UpdateProp(child, "disabled", "false"),
                new RenderPatch.UpdateStyle(child, ComputedStyle.empty()),
                new RenderPatch.UpdateVisualStates(child, Set.of(VisualState.FOCUSED)),
                new RenderPatch.UpdateBounds(child, new LayoutBounds(0, 0, 120, 44)),
                new RenderPatch.InsertChild(parent, child, 0),
                new RenderPatch.MoveChild(parent, child, 0, 0),
                new RenderPatch.RemoveNode(child)
        );

        assertThatCode(() -> RenderPatchBatchValidator.validate(batch)).doesNotThrowAnyException();
        assertThatCode(() -> RenderPatchBatchValidator.validate(null)).doesNotThrowAnyException();
        assertThatCode(() -> RenderPatchBatchValidator.validate(List.of())).doesNotThrowAnyException();
    }

    @Test
    void rejectsMalformedCyclicAndNegativeIndexPatchesBeforeMutation() {
        KairoId a = KairoId.next("a");
        KairoId b = KairoId.next("b");

        assertThatThrownBy(() -> RenderPatchBatchValidator.validate(Arrays.asList((RenderPatch) null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("null entry");

        assertThatThrownBy(() -> RenderPatchBatchValidator.validate(
                List.of(new RenderPatch.CreateNode(a, "   ", Map.of(), ComputedStyle.empty()))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("componentType");

        assertThatThrownBy(() -> RenderPatchBatchValidator.validate(
                List.of(new RenderPatch.UpdateProp(a, "", "val"))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("property");

        assertThatThrownBy(() -> RenderPatchBatchValidator.validate(
                List.of(new RenderPatch.InsertChild(a, a, 0))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("itself");

        assertThatThrownBy(() -> RenderPatchBatchValidator.validate(
                List.of(new RenderPatch.InsertChild(a, b, -1))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negative");

        assertThatThrownBy(() -> RenderPatchBatchValidator.validate(
                List.of(new RenderPatch.MoveChild(a, a, 0, 1))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("itself");

        assertThatThrownBy(() -> RenderPatchBatchValidator.validate(
                List.of(new RenderPatch.MoveChild(a, b, 0, -2))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("negative");

        assertThatThrownBy(() -> RenderPatchBatchValidator.validate(
                List.of(new RenderPatch.RemoveNode(null))))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("RemoveNode.id");
    }
}
