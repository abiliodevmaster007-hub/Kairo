package dev.kairo.renderer.windows;

import dev.kairo.core.KairoId;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutBounds;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.Renderer;
import dev.kairo.style.ComputedStyle;
import dev.kairo.style.VisualState;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

final class WindowsRendererTest {

    @Test
    void parsesHexRgbRgbaAndNamedColors() {
        assertThat(WindowsColorParser.parseArgb("#FFF", 0)).isEqualTo(0xFFFFFFFF);
        assertThat(WindowsColorParser.parseArgb("#6366F1", 0)).isEqualTo(0xFF6366F1);
        assertThat(WindowsColorParser.parseArgb("#8018181B", 0)).isEqualTo(0x8018181B);
        assertThat(WindowsColorParser.parseArgb("rgb(16, 32, 48)", 0)).isEqualTo(0xFF102030);
        assertThat(WindowsColorParser.parseArgb("rgba(255, 0, 128, 0.5)", 0)).isEqualTo(0x80FF0080);
        assertThat(WindowsColorParser.parseArgb("transparent", 1)).isEqualTo(0x00000000);
        assertThat(WindowsColorParser.parseArgb("not-a-color", 0xFF123456)).isEqualTo(0xFF123456);
    }

    @Test
    void encodesVisualStatesPasswordMaskingAndScrollingFlags() {
        WindowsSceneEncoder.EncodedVisualNode passwordInput = WindowsSceneEncoder.encode(
                "Input",
                ComputedStyle.empty(),
                new LayoutBounds(10, 20, 240, 42),
                Set.of(VisualState.FOCUSED, VisualState.ERROR),
                Map.of("type", "password", "value", "secret")
        );
        assertThat(passwordInput.textContent()).isEqualTo("\u2022\u2022\u2022\u2022\u2022\u2022");
        assertThat(passwordInput.borderArgb()).isEqualTo(0xFFEF4444);
        assertThat(passwordInput.borderWidthPx()).isEqualTo(1.5f);
        assertThat(passwordInput.fontFamily()).isEqualTo("Segoe UI");

        WindowsSceneEncoder.EncodedVisualNode buttonHover = WindowsSceneEncoder.encode(
                "Button",
                new ComputedStyle(Map.of("background", "#4F46E5", "font-weight", "bold")),
                new LayoutBounds(0, 0, 120, 38),
                Set.of(VisualState.HOVER),
                Map.of("text", "Sign In")
        );
        assertThat(buttonHover.bold()).isTrue();
        assertThat(buttonHover.textAlign()).isEqualTo("center");
        assertThat(buttonHover.backgroundArgb()).isNotEqualTo(0xFF4F46E5);

        WindowsSceneEncoder.EncodedVisualNode scrollNode = WindowsSceneEncoder.encode(
                "Scroll",
                ComputedStyle.empty(),
                new LayoutBounds(0, 0, 300, 400),
                Set.of(),
                Map.of()
        );
        assertThat(scrollNode.clipChildren()).isTrue();
        assertThat(scrollNode.visualFlags() & WindowsSceneEncoder.FLAG_SCROLLABLE).isNotZero();

        WindowsSceneEncoder.EncodedVisualNode checkboxNode = WindowsSceneEncoder.encode(
                "Checkbox",
                ComputedStyle.empty(),
                new LayoutBounds(0, 0, 160, 24),
                Set.of(),
                Map.of("label", "Remember me", "checked", "true")
        );
        assertThat(checkboxNode.componentType()).isEqualTo("Checkbox");
        assertThat(checkboxNode.visualFlags() & WindowsSceneEncoder.FLAG_CHECKBOX_NODE).isNotZero();
        assertThat(checkboxNode.visualFlags() & WindowsSceneEncoder.FLAG_CHECKED).isNotZero();
        assertThat(checkboxNode.textContent()).isEqualTo("Remember me");

        WindowsSceneEncoder.EncodedVisualNode switchNode = WindowsSceneEncoder.encode(
                "Switch",
                ComputedStyle.empty(),
                new LayoutBounds(0, 0, 160, 24),
                Set.of(),
                Map.of("label", "Dark mode", "checked", "false")
        );
        assertThat(switchNode.componentType()).isEqualTo("Switch");
        assertThat(switchNode.visualFlags() & WindowsSceneEncoder.FLAG_SWITCH_NODE).isNotZero();
        assertThat(switchNode.visualFlags() & WindowsSceneEncoder.FLAG_CHECKED).isZero();
    }

    @Test
    void validatesPatchBatchesBeforeMutation() {
        KairoId n1 = new KairoId(1, "root");
        assertThatThrownBy(() -> WindowsPatchValidator.validate(List.of(
                new RenderPatch.InsertChild(n1, n1, 0)
        ))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("itself");

        assertThatThrownBy(() -> WindowsPatchValidator.validate(List.of(
                new RenderPatch.CreateNode(n1, "   ", Map.of(), ComputedStyle.empty())
        ))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("componentType");

        assertThatThrownBy(() -> WindowsPatchValidator.validate(List.of(
                new RenderPatch.InsertChild(n1, new KairoId(2, "child"), -1)
        ))).isInstanceOf(IllegalArgumentException.class).hasMessageContaining("negative");
    }

    @Test
    void mountsReconcilesRollsBackAndMeasuresLeaves() {
        WindowsRenderer renderer = new WindowsRenderer();
        assertThat(renderer.capabilities().supportsHover()).isTrue();
        assertThat(renderer.capabilities().supportsTransitions()).isTrue();

        List<UIEvent> events = new ArrayList<>();
        KairoId rootId = new KairoId(1, "root");
        KairoId scrollId = new KairoId(2, "scroll");
        KairoId inputId = new KairoId(3, "email");
        KairoId buttonId = new KairoId(4, "submit");
        KairoId checkId = new KairoId(5, "remember");

        renderer.mountRoot(rootId, "Column", events::add);
        renderer.apply(List.of(
                new RenderPatch.UpdateBounds(rootId, new LayoutBounds(0, 0, 480, 640)),
                new RenderPatch.CreateNode(scrollId, "Scroll", Map.of(), ComputedStyle.empty()),
                new RenderPatch.UpdateBounds(scrollId, new LayoutBounds(0, 0, 480, 300)),
                new RenderPatch.InsertChild(rootId, scrollId, 0),
                new RenderPatch.CreateNode(inputId, "Input", Map.of("placeholder", "Email", "value", ""), ComputedStyle.empty()),
                new RenderPatch.UpdateBounds(inputId, new LayoutBounds(20, 20, 300, 42)),
                new RenderPatch.InsertChild(scrollId, inputId, 0),
                new RenderPatch.CreateNode(buttonId, "Button", Map.of("text", "Continue"), ComputedStyle.empty()),
                new RenderPatch.UpdateBounds(buttonId, new LayoutBounds(20, 80, 140, 40)),
                new RenderPatch.InsertChild(scrollId, buttonId, 1),
                new RenderPatch.CreateNode(checkId, "Checkbox", Map.of("label", "Keep session", "checked", "false"), ComputedStyle.empty()),
                new RenderPatch.UpdateBounds(checkId, new LayoutBounds(20, 520, 180, 28)),
                new RenderPatch.InsertChild(rootId, checkId, 1)
        ));

        Renderer.RendererTreeSnapshot snapshot = renderer.inspectTree();
        assertThat(snapshot.rootId()).isEqualTo(rootId);
        assertThat(renderer.mountedIds()).containsExactlyInAnyOrder(rootId, scrollId, inputId, buttonId, checkId);

        // Atomic rollback preserves prior valid tree on failure
        assertThatThrownBy(() -> renderer.apply(List.of(
                new RenderPatch.UpdateProp(buttonId, "text", "MutatedBeforeFailure"),
                new RenderPatch.InsertChild(buttonId, buttonId, 0)
        ))).isInstanceOf(IllegalArgumentException.class);
        assertThat(renderer.mountedIds()).hasSize(5);

        WindowsRenderEngine engine = renderer.renderEngine();

        // Pointer hover + click + checkbox change event
        engine.dispatchPointerMove(50, 95);
        assertThat(engine.hoveredNodeId()).isEqualTo(buttonId);
        engine.dispatchPointerDown(50, 95, 0);
        engine.dispatchPointerUp(50, 95, 0);
        assertThat(events).anyMatch(e -> e instanceof CommonEvents.HoverEvent he && he.hovered() && he.target().equals(buttonId));
        assertThat(events).anyMatch(e -> e instanceof CommonEvents.ClickEvent ce && ce.target().equals(buttonId));

        engine.dispatchPointerDown(30, 530, 0);
        engine.dispatchPointerUp(30, 530, 0);
        assertThat(events).anyMatch(e -> e instanceof CommonEvents.ChangeEvent<?> ch && ch.target().equals(checkId));

        // Focus input, type characters, Backspace, Return submit
        engine.dispatchPointerDown(40, 40, 0);
        engine.dispatchPointerUp(40, 40, 0);
        assertThat(engine.focusedNodeId()).isEqualTo(inputId);
        engine.dispatchCharInput('a');
        engine.dispatchCharInput('b');
        engine.dispatchKeyDown(0x08, false, false); // Backspace -> "a"
        engine.dispatchKeyDown(0x0D, false, false); // Return -> SubmitEvent
        assertThat(events).anyMatch(e -> e instanceof CommonEvents.InputEvent ie && "a".equals(ie.value()));
        assertThat(events).anyMatch(e -> e instanceof CommonEvents.SubmitEvent se && se.target().equals(inputId));

        // Wheel scroll clamping inside Scroll container
        engine.dispatchMouseWheel(50, 100, -100.0);
        assertThat(engine.scrollOffsetY(scrollId)).isEqualTo(0.0);

        // LeafMeasurer covers text, divider, progress
        LayoutEngine.LeafMeasurer measurer = renderer.leafMeasurer();
        LayoutEngine.MeasuredSize textSize = measurer.measureLeaf(
                new LayoutEngine.LayoutNode(
                        new KairoId(9, "lbl"),
                        "Text",
                        LayoutEngine.Axis.VERTICAL,
                        new ComputedStyle(Map.of("font-size", "16px")),
                        Map.of("text", "Hello Kairo Windows"),
                        List.of()
                ),
                LayoutConstraints.fixed(300, 100)
        );
        assertThat(textSize.width()).isGreaterThan(30.0);
        assertThat(textSize.height()).isGreaterThan(14.0);

        // Remove subtree cleans descendants
        renderer.apply(List.of(new RenderPatch.RemoveNode(scrollId)));
        assertThat(renderer.mountedIds()).containsExactlyInAnyOrder(rootId, checkId);
        assertThat(renderer.engineStats().totalPatchesApplied()).isGreaterThanOrEqualTo(14);

        if (WindowsNativeEngine.isNativeLibraryLoaded()) {
            assertThat(engine.createWindow("Kairo Test", 320, 240, true)).isTrue();
            byte[] pixels = engine.snapshotBgra(320, 240);
            assertThat(pixels).hasSize(320 * 240 * 4);
        }

        renderer.destroy();
        assertThat(renderer.mountedIds()).isEmpty();
    }

    @Test
    void resolvesShorthandPaddingSwitchLabelsCheckboxWrappingAndContainerTextSuppression() {
        WindowsSceneEncoder.EncodedVisualNode pillBtn = WindowsSceneEncoder.encode(
                "Button",
                new ComputedStyle(Map.of("padding", "4px 10px", "border-width", "1px")),
                new LayoutBounds(0, 0, 80, 28),
                Set.of(),
                Map.of("text", "OK")
        );
        assertThat(pillBtn.padTopPx()).isEqualTo(4.0f);
        assertThat(pillBtn.padRightPx()).isEqualTo(10.0f);
        assertThat(pillBtn.padBottomPx()).isEqualTo(4.0f);
        assertThat(pillBtn.padLeftPx()).isEqualTo(10.0f);
        assertThat(pillBtn.borderWidthPx()).isEqualTo(1.0f);

        WindowsSceneEncoder.EncodedVisualNode fabZeroPad = WindowsSceneEncoder.encode(
                "Button",
                new ComputedStyle(Map.of("padding", "0px")),
                new LayoutBounds(0, 0, 46, 46),
                Set.of(),
                Map.of("text", "+")
        );
        assertThat(fabZeroPad.padTopPx()).isEqualTo(0.0f);
        assertThat(fabZeroPad.padLeftPx()).isEqualTo(0.0f);

        WindowsSceneEncoder.EncodedVisualNode formField = WindowsSceneEncoder.encode(
                "FormField",
                ComputedStyle.empty(),
                new LayoutBounds(0, 0, 300, 60),
                Set.of(),
                Map.of("name", "email", "label", "E-mail")
        );
        assertThat(formField.textContent()).isEmpty();

        WindowsSceneEncoder.EncodedVisualNode progress = WindowsSceneEncoder.encode(
                "Progress",
                new ComputedStyle(Map.of("color", "#10B981")),
                new LayoutBounds(0, 0, 200, 5),
                Set.of(),
                Map.of("value", "0.75", "max", "1.0", "indeterminate", "false")
        );
        assertThat(progress.textContent()).isEmpty();
        assertThat(progress.visualFlags() & WindowsSceneEncoder.FLAG_PROGRESS_NODE).isNotZero();
        assertThat(progress.progressFraction()).isEqualTo(0.75f);

        WindowsRenderer renderer = new WindowsRenderer();
        LayoutEngine.LeafMeasurer measurer = renderer.leafMeasurer();

        LayoutEngine.MeasuredSize switchSize = measurer.measureLeaf(
                new LayoutEngine.LayoutNode(
                        new KairoId(20, "sw"),
                        "Switch",
                        LayoutEngine.Axis.VERTICAL,
                        new ComputedStyle(Map.of("font-size", "13px")),
                        Map.of("label", "Receber notificacoes por e-mail"),
                        List.of()
                ),
                LayoutConstraints.fixed(400, 100)
        );
        assertThat(switchSize.width()).isGreaterThan(120.0);

        LayoutEngine.MeasuredSize wrappedCheckbox = measurer.measureLeaf(
                new LayoutEngine.LayoutNode(
                        new KairoId(21, "cb"),
                        "Checkbox",
                        LayoutEngine.Axis.VERTICAL,
                        new ComputedStyle(Map.of("font-size", "13px")),
                        Map.of("label", "Aceito os termos e politicas de uso da plataforma"),
                        List.of()
                ),
                LayoutConstraints.fixed(180, 200)
        );
        assertThat(wrappedCheckbox.width()).isLessThanOrEqualTo(180.0);
        assertThat(wrappedCheckbox.height()).isGreaterThan(30.0);
        renderer.destroy();
    }
}
