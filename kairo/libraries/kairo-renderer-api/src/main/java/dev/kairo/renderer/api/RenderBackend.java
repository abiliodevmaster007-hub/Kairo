package dev.kairo.renderer.api;

import dev.kairo.layout.LayoutBounds;

import java.util.List;

/**
 * Low-level graphics backend surface contract for v2 hardware-accelerated rendering
 * (Skia, Metal, Vulkan, Direct3D, or Software Canvas).
 *
 * <p>Separates graphic surface management, resource caching, and accessibility trees
 * from the layout engine and {@link Renderer} coordination contract.</p>
 */
public interface RenderBackend {
    String backendName();

    void initializeSurface(Object nativeWindowHandle, int width, int height);

    void resizeSurface(int width, int height);

    void beginFrame();

    void applyPatches(List<RenderPatch> patches);

    void endFrame();

    void setAccessibilityEnabled(boolean enabled);

    void dispose();
}
