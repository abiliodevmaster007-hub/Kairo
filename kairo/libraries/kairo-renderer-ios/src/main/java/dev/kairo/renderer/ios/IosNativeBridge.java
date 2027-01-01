package dev.kairo.renderer.ios;

import java.util.concurrent.atomic.AtomicReference;

/**
 * Low-level C ABI bridge boundary connecting Java 17 AOT ({@link MetalSkiaBackend})
 * to the native iOS 16+ Metal/Skia C++ engine, CoreText text shaper, UIKit IME overlay,
 * VoiceOver accessibility tree, and OS services (clipboard, haptics, share, deep links).
 *
 * <p>When running in pure-JVM headless environments (e.g., Linux CI tests), the default
 * no-op implementation keeps all Kairo layout, patch validation, rollback, and adapter logic
 * fully testable without UIKit or Metal linked.</p>
 */
public final class IosNativeBridge {
    public interface Driver {
        boolean isNativeAccelerated();

        long createSurface(Object metalLayerHandle, int widthPx, int heightPx, float scaleFactor);

        void resizeSurface(long surfaceHandle, int widthPx, int heightPx, float scaleFactor);

        void beginFrame(long surfaceHandle);

        void commitDrawCommands(long surfaceHandle, byte[] encodedSceneCommands);

        void endFrame(long surfaceHandle);

        void setAccessibilityEnabled(long surfaceHandle, boolean enabled);

        void syncAccessibilityTree(long surfaceHandle, String encodedJsonSnapshot);

        void syncTextInputOverlay(
                long surfaceHandle,
                boolean active,
                double x,
                double y,
                double width,
                double height,
                String text,
                int selectionStart,
                int selectionEnd,
                String keyboardType,
                boolean secure,
                boolean multiline
        );

        double[] measureTextCoreText(String text, String fontFamily, float fontSizePx, int fontWeight, float maxWidthPx);

        void scheduleNextFrame(long surfaceHandle);

        void releaseTransientCaches(long surfaceHandle);

        void disposeSurface(long surfaceHandle);

        void dispatchOnMainQueue(Runnable task);

        boolean isMainQueue();

        void setClipboardText(String text);

        String getClipboardText();

        void triggerHaptic(String style);

        void openUrl(String url);

        void presentShareSheet(String text, String subject);
    }

    private static final Driver HEADLESS_DRIVER = new Driver() {
        private volatile String clipboard = "";

        @Override public boolean isNativeAccelerated() { return false; }
        @Override public long createSurface(Object metalLayerHandle, int widthPx, int heightPx, float scaleFactor) { return 0L; }
        @Override public void resizeSurface(long surfaceHandle, int widthPx, int heightPx, float scaleFactor) {}
        @Override public void beginFrame(long surfaceHandle) {}
        @Override public void commitDrawCommands(long surfaceHandle, byte[] encodedSceneCommands) {}
        @Override public void endFrame(long surfaceHandle) {}
        @Override public void setAccessibilityEnabled(long surfaceHandle, boolean enabled) {}
        @Override public void syncAccessibilityTree(long surfaceHandle, String encodedJsonSnapshot) {}
        @Override public void syncTextInputOverlay(
                long surfaceHandle,
                boolean active,
                double x,
                double y,
                double width,
                double height,
                String text,
                int selectionStart,
                int selectionEnd,
                String keyboardType,
                boolean secure,
                boolean multiline) {}
        @Override public double[] measureTextCoreText(String text, String fontFamily, float fontSizePx, int fontWeight, float maxWidthPx) {
            return null;
        }
        @Override public void scheduleNextFrame(long surfaceHandle) {}
        @Override public void releaseTransientCaches(long surfaceHandle) {}
        @Override public void disposeSurface(long surfaceHandle) {}
        @Override public void dispatchOnMainQueue(Runnable task) {
            if (task != null) {
                task.run();
            }
        }
        @Override public boolean isMainQueue() { return true; }
        @Override public void setClipboardText(String text) { clipboard = text != null ? text : ""; }
        @Override public String getClipboardText() { return clipboard; }
        @Override public void triggerHaptic(String style) {}
        @Override public void openUrl(String url) {}
        @Override public void presentShareSheet(String text, String subject) {}
    };

    private static final AtomicReference<Driver> ACTIVE_DRIVER = new AtomicReference<>(HEADLESS_DRIVER);

    private IosNativeBridge() {}

    public static void installDriver(Driver driver) {
        ACTIVE_DRIVER.set(driver != null ? driver : HEADLESS_DRIVER);
    }

    public static void resetToHeadless() {
        ACTIVE_DRIVER.set(HEADLESS_DRIVER);
    }

    public static Driver driver() {
        return ACTIVE_DRIVER.get();
    }

    public static boolean isNativeAccelerated() {
        return ACTIVE_DRIVER.get().isNativeAccelerated();
    }
}
