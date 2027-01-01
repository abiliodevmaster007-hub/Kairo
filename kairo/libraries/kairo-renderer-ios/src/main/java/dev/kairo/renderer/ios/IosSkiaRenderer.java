package dev.kairo.renderer.ios;

import dev.kairo.core.KairoId;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutEngine;
import dev.kairo.renderer.api.RenderBackend;
import dev.kairo.renderer.api.RenderEngineStats;
import dev.kairo.renderer.api.RenderHandle;
import dev.kairo.renderer.api.RenderPatch;
import dev.kairo.renderer.api.Renderer;
import dev.kairo.resources.ResourceManager;

import java.util.List;
import java.util.Set;
import java.util.function.Consumer;

/**
 * iOS 16+ {@link Renderer} implementation coordinating Kairo's runtime with
 * {@link MetalSkiaBackend} (Skia over Metal + CoreText + native UIKit IME/VoiceOver overlays).
 */
public final class IosSkiaRenderer implements Renderer {
    public static final class IosHandle implements RenderHandle {
        private final KairoId id;
        private final String componentType;

        IosHandle(KairoId id, String componentType) {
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

    private final MetalSkiaBackend backend;

    public IosSkiaRenderer() {
        this((ResourceManager) null);
    }

    public IosSkiaRenderer(ResourceManager resourceManager) {
        this(new MetalSkiaBackend(resourceManager));
    }

    public IosSkiaRenderer(MetalSkiaBackend backend) {
        if (backend == null) {
            throw new IllegalArgumentException("backend cannot be null");
        }
        this.backend = backend;
    }

    public MetalSkiaBackend backend() {
        return backend;
    }

    public RenderBackend renderBackend() {
        return backend;
    }

    public boolean isNativeAccelerated() {
        return backend.isNativeAccelerated();
    }

    @Override
    public Capabilities capabilities() {
        return new Capabilities(
                true,  // supportsHover (iPad pointer/trackpad)
                false, // custom GPU scroll virtualization handled by Kairo
                true,  // GPU-accelerated route transitions
                backend.backendName()
        );
    }

    @Override
    public LayoutEngine.LeafMeasurer leafMeasurer() {
        return backend.leafMeasurer();
    }

    @Override
    public RenderHandle mountRoot(KairoId rootId, String componentType, Consumer<UIEvent> eventSink) {
        backend.mountRoot(rootId, componentType, eventSink);
        return new IosHandle(rootId, componentType);
    }

    @Override
    public void apply(List<RenderPatch> patchBatch) {
        backend.beginFrame();
        backend.applyPatches(patchBatch);
        backend.endFrame();
    }

    @Override
    public void unmountRoot(KairoId rootId) {
        backend.unmountRoot();
    }

    @Override
    public Set<KairoId> mountedIds() {
        return backend.mountedIds();
    }

    @Override
    public RendererTreeSnapshot inspectTree() {
        return backend.inspectTree();
    }

    @Override
    public RenderEngineStats engineStats() {
        return backend.stats();
    }

    @Override
    public void prepareTransition(String type, String direction, int durationMillis, boolean reversed) {
        backend.prepareTransition(type, direction, durationMillis, reversed);
    }

    @Override
    public void flushFrame() {
        backend.flushFrame();
    }

    public void destroy() {
        backend.dispose();
    }
}
