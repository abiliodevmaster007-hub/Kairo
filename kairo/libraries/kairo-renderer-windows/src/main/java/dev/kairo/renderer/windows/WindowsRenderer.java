package dev.kairo.renderer.windows;

import dev.kairo.core.KairoId;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.renderer.api.RenderEngineStats;
import dev.kairo.renderer.api.RenderHandle;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.Renderer;
import dev.kairo.resources.ResourceManager;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * Windows native Direct2D/DirectWrite + Win32 implementation of Kairo's {@link Renderer}.
 * Keeps Win32/JNI details isolated behind {@link WindowsRenderEngine}.
 */
public final class WindowsRenderer implements Renderer {
    public static final class WindowsHandle implements RenderHandle {
        private final KairoId id;
        private final String componentType;

        WindowsHandle(KairoId id, String componentType) {
            this.id = id;
            this.componentType = componentType;
        }

        @Override
        public KairoId id() {
            return id;
        }

        @Override
        public String componentType() {
            return componentType;
        }
    }

    private final WindowsRenderEngine engine;

    public WindowsRenderer() {
        this((ResourceManager) null);
    }

    public WindowsRenderer(ResourceManager resourceManager) {
        this.engine = new WindowsRenderEngine(resourceManager);
    }

    public WindowsRenderEngine renderEngine() {
        return engine;
    }

    public boolean isNativeAccelerated() {
        return engine.isNativeAccelerated();
    }

    @Override
    public Capabilities capabilities() {
        return new Capabilities(
                true,
                false,
                true,
                engine.isNativeAccelerated() ? "kairo-windows+d2d-v1" : "kairo-windows-headless-v1"
        );
    }

    @Override
    public LayoutEngine.LeafMeasurer leafMeasurer() {
        return engine.leafMeasurer();
    }

    @Override
    public RenderHandle mountRoot(KairoId rootId, String componentType, Consumer<UIEvent> eventSink) {
        return engine.mountRoot(rootId, componentType, eventSink);
    }

    @Override
    public void apply(List<RenderPatch> patchBatch) {
        engine.applyBatch(patchBatch);
        engine.flushFrame();
    }

    @Override
    public void unmountRoot(KairoId rootId) {
        engine.unmountRoot();
    }

    @Override
    public Set<KairoId> mountedIds() {
        return engine.mountedIds();
    }

    @Override
    public RendererTreeSnapshot inspectTree() {
        return engine.inspectTree();
    }

    @Override
    public RenderEngineStats engineStats() {
        return engine.stats();
    }

    @Override
    public void flushFrame() {
        engine.flushFrame();
    }

    public void destroy() {
        engine.destroy();
    }
}
