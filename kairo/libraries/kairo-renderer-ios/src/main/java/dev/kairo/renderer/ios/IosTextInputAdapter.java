package dev.kairo.renderer.ios;

import dev.kairo.core.KairoId;
import dev.kairo.events.CommonEvents;
import dev.kairo.events.UIEvent;
import dev.kairo.layout.LayoutBounds;

import java.util.Objects;
import java.util.function.Consumer;

/**
 * Coordinates Kairo text input nodes with iOS's transparent native {@code UITextInput} overlay.
 * Keeps keyboard types, AutoFill, dictation, IME composition, spellcheck, loupe, and copy/paste
 * menus completely native while Metal/Skia renders the themed input chrome.
 */
public final class IosTextInputAdapter {
    public record TextInputState(
            boolean active,
            KairoId nodeId,
            LayoutBounds bounds,
            String text,
            int selectionStart,
            int selectionEnd,
            int markedRangeStart,
            int markedRangeLength,
            String keyboardType,
            boolean secure,
            boolean multiline
    ) {
        public static final TextInputState INACTIVE = new TextInputState(
                false, null, LayoutBounds.ZERO, "", 0, 0, -1, 0, "default", false, false
        );
    }

    private TextInputState state = TextInputState.INACTIVE;

    public TextInputState currentState() {
        return state;
    }

    public void focus(
            long surfaceHandle,
            KairoId nodeId,
            LayoutBounds bounds,
            String text,
            String keyboardType,
            boolean secure,
            boolean multiline) {
        String safeText = text != null ? text : "";
        int len = safeText.length();
        state = new TextInputState(
                true,
                nodeId,
                bounds != null ? bounds : LayoutBounds.ZERO,
                safeText,
                len,
                len,
                -1,
                0,
                keyboardType != null && !keyboardType.trim().isEmpty() ? keyboardType.trim() : "default",
                secure,
                multiline
        );
        pushToNative(surfaceHandle);
    }

    public void updateBoundsAndText(long surfaceHandle, KairoId nodeId, LayoutBounds bounds, String text) {
        if (!state.active() || !Objects.equals(state.nodeId(), nodeId)) {
            return;
        }
        String safeText = text != null ? text : state.text();
        int maxLen = safeText.length();
        int nextStart = Math.max(0, Math.min(state.selectionStart(), maxLen));
        int nextEnd = Math.max(nextStart, Math.min(state.selectionEnd(), maxLen));
        state = new TextInputState(
                true,
                state.nodeId(),
                bounds != null ? bounds : state.bounds(),
                safeText,
                nextStart,
                nextEnd,
                state.markedRangeStart(),
                state.markedRangeLength(),
                state.keyboardType(),
                state.secure(),
                state.multiline()
        );
        pushToNative(surfaceHandle);
    }

    public void blur(long surfaceHandle) {
        if (!state.active()) {
            return;
        }
        state = TextInputState.INACTIVE;
        pushToNative(surfaceHandle);
    }

    public void handleNativeTextChanged(
            String nextText,
            int selectionStart,
            int selectionEnd,
            int markedRangeStart,
            int markedRangeLength,
            Consumer<UIEvent> eventSink) {
        if (!state.active() || state.nodeId() == null) {
            return;
        }
        String safeText = nextText != null ? nextText : "";
        int maxLen = safeText.length();
        int clampedStart = Math.max(0, Math.min(selectionStart, maxLen));
        int clampedEnd = Math.max(clampedStart, Math.min(selectionEnd, maxLen));
        state = new TextInputState(
                true,
                state.nodeId(),
                state.bounds(),
                safeText,
                clampedStart,
                clampedEnd,
                markedRangeStart,
                markedRangeLength,
                state.keyboardType(),
                state.secure(),
                state.multiline()
        );
        if (eventSink != null) {
            eventSink.accept(new CommonEvents.InputEvent(state.nodeId(), safeText, clampedStart, clampedEnd));
        }
    }

    public void handleNativeSubmit(Consumer<UIEvent> eventSink) {
        if (state.active() && state.nodeId() != null && eventSink != null) {
            eventSink.accept(new CommonEvents.SubmitEvent(state.nodeId()));
        }
    }

    private void pushToNative(long surfaceHandle) {
        LayoutBounds b = state.bounds();
        IosNativeBridge.driver().syncTextInputOverlay(
                surfaceHandle,
                state.active(),
                b.x(),
                b.y(),
                b.width(),
                b.height(),
                state.text(),
                state.selectionStart(),
                state.selectionEnd(),
                state.keyboardType(),
                state.secure(),
                state.multiline()
        );
    }
}
