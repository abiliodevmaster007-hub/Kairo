package dev.kairo.renderer.windows;

/**
 * JNI bridge to the C++17 Win32 + DXGI + Direct2D 1.1 + DirectWrite engine ({@code kairo_render_win.dll}).
 * Gracefully degrades to no-op / headless JVM mode when the native DLL is not present (e.g., Linux CI).
 */
public final class WindowsNativeEngine implements AutoCloseable {
    public interface NativeEventListener {
        void onResize(int widthDip, int heightDip, float dpiScale);
        void onMouseMove(float dipX, float dipY);
        void onMouseDown(float dipX, float dipY, int button);
        void onMouseUp(float dipX, float dipY, int button);
        void onMouseWheel(float dipX, float dipY, float deltaY);
        void onKeyDown(int vkCode, boolean shift, boolean ctrl);
        void onCharInput(char ch);
        void onUiSignal();
        void onCloseRequested();
    }

    private static final boolean LIBRARY_LOADED = loadNativeLibrary();

    private static boolean loadNativeLibrary() {
        String explicitPath = System.getProperty("kairo.windows.nativeLib");
        if (explicitPath == null || explicitPath.isBlank()) {
            explicitPath = System.getenv("KAIRO_WINDOWS_NATIVE_LIB");
        }
        if (explicitPath != null && !explicitPath.isBlank()) {
            try {
                System.load(explicitPath.trim());
                return true;
            } catch (UnsatisfiedLinkError | SecurityException ignored) {
                return false;
            }
        }
        try {
            System.loadLibrary("kairo_render_win");
            return true;
        } catch (UnsatisfiedLinkError | SecurityException ignored) {
            return false;
        }
    }

    private long nativeHandle;

    public WindowsNativeEngine() {
        this.nativeHandle = LIBRARY_LOADED ? nativeCreateEngine() : 0L;
    }

    public static boolean isNativeLibraryLoaded() {
        return LIBRARY_LOADED;
    }

    public boolean isActive() {
        return LIBRARY_LOADED && nativeHandle != 0L;
    }

    public boolean createWindow(
            String title,
            int widthDip,
            int heightDip,
            boolean headlessOffscreen,
            NativeEventListener listener) {
        if (!isActive()) {
            return false;
        }
        return nativeCreateWindow(
                nativeHandle,
                title != null ? title : "Kairo",
                Math.max(160, widthDip),
                Math.max(120, heightDip),
                headlessOffscreen,
                listener
        );
    }

    public boolean pollEvents() {
        return isActive() && nativePollEvents(nativeHandle);
    }

    public int runEventLoop() {
        return isActive() ? nativeRunEventLoop(nativeHandle) : 0;
    }

    public void postUiSignal() {
        if (isActive()) {
            nativePostUiSignal(nativeHandle);
        }
    }

    public void closeWindow() {
        if (isActive()) {
            nativeCloseWindow(nativeHandle);
        }
    }

    public void setWindowTitle(String title) {
        if (isActive() && title != null) {
            nativeSetWindowTitle(nativeHandle, title);
        }
    }

    public float dpiScale() {
        return isActive() ? Math.max(1.0f, nativeDpiScale(nativeHandle)) : 1.0f;
    }

    public void clear() {
        if (isActive()) {
            nativeClear(nativeHandle);
        }
    }

    public void setRoot(long rootId) {
        if (isActive()) {
            nativeSetRoot(nativeHandle, rootId);
        }
    }

    public void upsertNode(long id, WindowsSceneEncoder.EncodedVisualNode encoded) {
        if (!isActive() || encoded == null) {
            return;
        }
        nativeUpsertNode(
                nativeHandle,
                id,
                (float) encoded.bounds().x(),
                (float) encoded.bounds().y(),
                (float) encoded.bounds().width(),
                (float) encoded.bounds().height(),
                encoded.backgroundArgb(),
                encoded.borderArgb(),
                encoded.borderWidthPx(),
                encoded.cornerRadiusPx(),
                encoded.opacity(),
                encoded.visualFlags(),
                encoded.clipChildren(),
                encoded.visible(),
                encoded.textArgb(),
                encoded.fontSizePx(),
                encoded.bold(),
                encoded.fontFamily(),
                encoded.textAlign(),
                encoded.textContent(),
                encoded.padTopPx(),
                encoded.padRightPx(),
                encoded.padBottomPx(),
                encoded.padLeftPx(),
                encoded.progressFraction()
        );
    }

    public void setChildren(long parentId, long[] childIds) {
        if (isActive() && childIds != null) {
            nativeSetChildren(nativeHandle, parentId, childIds);
        }
    }

    public void setScrollOffset(long nodeId, float offsetX, float offsetY) {
        if (isActive()) {
            nativeSetScrollOffset(nativeHandle, nodeId, offsetX, offsetY);
        }
    }

    public void setFocusedNode(long nodeId, float caretX, float caretY, float caretHeight) {
        if (isActive()) {
            nativeSetFocusedNode(nativeHandle, nodeId, caretX, caretY, caretHeight);
        }
    }

    public void removeNode(long id) {
        if (isActive()) {
            nativeRemoveNode(nativeHandle, id);
        }
    }

    public long hitTest(float dipX, float dipY) {
        return isActive() ? nativeHitTest(nativeHandle, dipX, dipY) : -1L;
    }

    public float[] measureText(
            String text,
            String fontFamily,
            float fontSizePx,
            boolean bold,
            float maxWidth) {
        if (!isActive()) {
            return null;
        }
        return nativeMeasureText(
                nativeHandle,
                text != null ? text : "",
                fontFamily != null ? fontFamily : "Segoe UI",
                fontSizePx,
                bold,
                maxWidth
        );
    }

    public boolean renderFrame() {
        return isActive() && nativeRenderFrame(nativeHandle);
    }

    public byte[] snapshotBgra(int widthPx, int heightPx) {
        if (!isActive() || widthPx <= 0 || heightPx <= 0) {
            return new byte[0];
        }
        return nativeSnapshotBgra(nativeHandle, widthPx, heightPx);
    }

    public static boolean setClipboardText(String text) {
        return LIBRARY_LOADED && text != null && nativeSetClipboardText(text);
    }

    public static String getClipboardText() {
        return LIBRARY_LOADED ? nativeGetClipboardText() : null;
    }

    @Override
    public void close() {
        if (nativeHandle != 0L) {
            if (LIBRARY_LOADED) {
                nativeDestroyEngine(nativeHandle);
            }
            nativeHandle = 0L;
        }
    }

    private static native long nativeCreateEngine();
    private static native void nativeDestroyEngine(long handle);
    private static native boolean nativeCreateWindow(
            long handle,
            String title,
            int widthDip,
            int heightDip,
            boolean headlessOffscreen,
            NativeEventListener listener
    );
    private static native boolean nativePollEvents(long handle);
    private static native int nativeRunEventLoop(long handle);
    private static native void nativePostUiSignal(long handle);
    private static native void nativeCloseWindow(long handle);
    private static native void nativeSetWindowTitle(long handle, String title);
    private static native float nativeDpiScale(long handle);
    private static native void nativeClear(long handle);
    private static native void nativeSetRoot(long handle, long rootId);
    private static native void nativeUpsertNode(
            long handle,
            long id,
            float x,
            float y,
            float width,
            float height,
            int bgArgb,
            int borderArgb,
            float borderWidth,
            float cornerRadius,
            float opacity,
            int visualFlags,
            boolean clipChildren,
            boolean visible,
            int textArgb,
            float fontSizePx,
            boolean bold,
            String fontFamily,
            String textAlign,
            String textContent,
            float padTop,
            float padRight,
            float padBottom,
            float padLeft,
            float progressFraction
    );
    private static native void nativeSetChildren(long handle, long parentId, long[] childIds);
    private static native void nativeSetScrollOffset(long handle, long nodeId, float offsetX, float offsetY);
    private static native void nativeSetFocusedNode(long handle, long nodeId, float caretX, float caretY, float caretHeight);
    private static native void nativeRemoveNode(long handle, long id);
    private static native long nativeHitTest(long handle, float dipX, float dipY);
    private static native float[] nativeMeasureText(
            long handle,
            String text,
            String fontFamily,
            float fontSizePx,
            boolean bold,
            float maxWidth
    );
    private static native boolean nativeRenderFrame(long handle);
    private static native byte[] nativeSnapshotBgra(long handle, int widthPx, int heightPx);
    private static native boolean nativeSetClipboardText(String text);
    private static native String nativeGetClipboardText();
}
