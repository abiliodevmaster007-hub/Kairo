package dev.kairo.renderer.ios;

import dev.kairo.core.KairoId;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.TypedRenderPatch;
import dev.kairo.renderer.api.TypedValue;
import dev.kairo.style.ComputedStyle;
import org.junit.jupiter.api.Test;

import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MetalSkiaBackendTest {

    @Test
    void appliesTypedRenderPatchesWithoutStringParsing() {
        IosSkiaRenderer renderer = new IosSkiaRenderer();
        MetalSkiaBackend backend = renderer.backend();
        KairoId root = new KairoId(1L, "root");
        KairoId badge = new KairoId(2L, "badge");

        renderer.mountRoot(root, "Box", ignored -> {});
        renderer.apply(List.of(
                new TypedRenderPatch.CreateTypedNode(
                        badge,
                        "Text",
                        Map.of(
                                "count", new TypedValue.IntValue(42),
                                "accent", new TypedValue.ColorValue("#2563EB"),
                                "text", new TypedValue.StringValue("Hello iOS")
                        ),
                        ComputedStyle.empty()
                ),
                new RenderPatch.InsertChild(root, badge, 0),
                new TypedRenderPatch.UpdateTypedProp(badge, "count", new TypedValue.IntValue(99))
        ));

        assertThat(backend.typedPropOf(badge, "count")).isEqualTo(new TypedValue.IntValue(99));
        assertThat(backend.typedPropOf(badge, "accent")).isEqualTo(new TypedValue.ColorValue("#2563EB"));
        assertThat(backend.mountedIds()).containsExactlyInAnyOrder(root, badge);

        byte[] encoded = backend.encodeSceneCommands();
        ByteBuffer buf = ByteBuffer.wrap(encoded);
        assertThat(buf.getInt()).isEqualTo(MetalSkiaBackend.SCENE_MAGIC);
        assertThat(buf.getInt()).isEqualTo(MetalSkiaBackend.SCENE_VERSION);
    }

    @Test
    void rollsBackStringAndTypedPropsAtomicallyOnFailingBatch() {
        MetalSkiaBackend backend = new MetalSkiaBackend();
        KairoId root = new KairoId(1L, "root");
        KairoId child = new KairoId(2L, "child");
        KairoId missing = new KairoId(999L, "missing");

        backend.mountRoot(root, "Box", ignored -> {});
        backend.applyPatches(List.of(
                new TypedRenderPatch.CreateTypedNode(
                        child,
                        "Text",
                        Map.of("count", new TypedValue.IntValue(10), "text", new TypedValue.StringValue("Before")),
                        ComputedStyle.empty()
                ),
                new RenderPatch.InsertChild(root, child, 0)
        ));

        assertThatThrownBy(() -> backend.applyPatches(List.of(
                new TypedRenderPatch.UpdateTypedProp(child, "count", new TypedValue.IntValue(77)),
                new RenderPatch.UpdateProp(child, "text", "After"),
                new RenderPatch.InsertChild(root, missing, 1)
        ))).isInstanceOf(IllegalStateException.class);

        assertThat(backend.typedPropOf(child, "count")).isEqualTo(new TypedValue.IntValue(10));
        assertThat(backend.typedPropOf(child, "text").asString()).isEqualTo("Before");
    }

    @Test
    void synchronizesNativeImeAndVoiceOverActions() {
        MetalSkiaBackend backend = new MetalSkiaBackend();
        List<UIEvent> events = new ArrayList<>();
        KairoId root = new KairoId(1L, "root");
        KairoId btn = new KairoId(2L, "btn");
        KairoId input = new KairoId(3L, "input");

        backend.mountRoot(root, "Box", events::add);
        backend.setAccessibilityEnabled(true);
        backend.applyPatches(List.of(
                new RenderPatch.CreateNode(btn, "Button", Map.of("text", "Save"), ComputedStyle.empty()),
                new RenderPatch.UpdateBounds(btn, new LayoutBounds(10, 10, 120, 44)),
                new RenderPatch.CreateNode(input, "TextInput", Map.of("placeholder", "Email", "keyboardType", "email"), ComputedStyle.empty()),
                new RenderPatch.UpdateBounds(input, new LayoutBounds(10, 70, 220, 44)),
                new RenderPatch.InsertChild(root, btn, 0),
                new RenderPatch.InsertChild(root, input, 1)
        ));
        backend.flushFrame();

        assertThat(backend.accessibilityAdapter().lastSnapshot()).hasSize(2);
        backend.dispatchAccessibilityAction(btn, "activate");
        assertThat(events).anyMatch(e -> e instanceof CommonEvents.ClickEvent c && c.target().equals(btn));

        backend.dispatchTouchDown(25, 85);
        assertThat(backend.textInputAdapter().currentState().active()).isTrue();
        assertThat(backend.textInputAdapter().currentState().keyboardType()).isEqualTo("email");

        backend.dispatchTextInputChanged("a@b.com", 7, 7, -1, 0);
        assertThat(events).anyMatch(e -> e instanceof CommonEvents.InputEvent ie && "a@b.com".equals(ie.value()));
    }
}
