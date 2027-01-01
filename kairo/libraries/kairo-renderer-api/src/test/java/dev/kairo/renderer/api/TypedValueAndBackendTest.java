package dev.kairo.renderer.api;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

final class TypedValueAndBackendTest {

    @Test
    void wrapsAndCoercesTypedValuesCorrectly() {
        TypedValue sVal = TypedValue.of("hello");
        assertThat(sVal.type()).isEqualTo(TypedValue.Type.STRING);
        assertThat(sVal.asString()).isEqualTo("hello");

        TypedValue iVal = TypedValue.of(42);
        assertThat(iVal.type()).isEqualTo(TypedValue.Type.INT);
        assertThat(iVal.asString()).isEqualTo("42");

        TypedValue colorVal = new TypedValue.ColorValue("#2563EB");
        assertThat(colorVal.type()).isEqualTo(TypedValue.Type.COLOR);
        assertThat(colorVal.asString()).isEqualTo("#2563EB");

        TypedValue resVal = new TypedValue.ResourceValue("icons/home.svg");
        assertThat(resVal.type()).isEqualTo(TypedValue.Type.RESOURCE);
        assertThat(resVal.asString()).isEqualTo("icons/home.svg");
    }

    @Test
    void verifiesMockRenderBackendContract() {
        RenderBackend mockBackend = new RenderBackend() {
            private boolean initialized = false;

            @Override
            public String backendName() {
                return "skia-mock";
            }

            @Override
            public void initializeSurface(Object nativeWindowHandle, int width, int height) {
                initialized = true;
            }

            @Override
            public void resizeSurface(int width, int height) {}

            @Override
            public void beginFrame() {}

            @Override
            public void applyPatches(List<RenderPatch> patches) {}

            @Override
            public void endFrame() {}

            @Override
            public void setAccessibilityEnabled(boolean enabled) {}

            @Override
            public void dispose() {
                initialized = false;
            }
        };

        assertThat(mockBackend.backendName()).isEqualTo("skia-mock");
        mockBackend.initializeSurface(new Object(), 800, 600);
        mockBackend.beginFrame();
        mockBackend.applyPatches(List.of());
        mockBackend.endFrame();
        mockBackend.dispose();
    }

    @Test
    void supportsTypedRenderPatchAsPermittedRenderPatchSubtype() {
        dev.kairo.core.KairoId nodeId = dev.kairo.core.KairoId.next("btn");
        RenderPatch create = new TypedRenderPatch.CreateTypedNode(
                nodeId,
                "Button",
                java.util.Map.of("elevation", TypedValue.of(4)),
                dev.kairo.style.ComputedStyle.empty()
        );
        RenderPatch update = new TypedRenderPatch.UpdateTypedProp(
                nodeId,
                "background",
                new TypedValue.ColorValue("#1E293B")
        );

        assertThat(create).isInstanceOf(TypedRenderPatch.class);
        assertThat(update).isInstanceOf(TypedRenderPatch.class);
    }
}
