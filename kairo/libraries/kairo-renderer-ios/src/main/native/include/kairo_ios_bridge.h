#ifndef KAIRO_IOS_BRIDGE_H
#define KAIRO_IOS_BRIDGE_H

#include <stdbool.h>
#include <stdint.h>

#ifdef __cplusplus
extern "C" {
#endif

/**
 * Callback hooks implemented by the Swift UIKit host (KairoMetalHostView) to mirror
 * transparent UITextInput IME overlays and VoiceOver UIAccessibilityElement trees.
 */
typedef void (*kairo_ios_a11y_sync_fn)(int64_t surface_handle, const char* json_snapshot);
typedef void (*kairo_ios_a11y_toggle_fn)(int64_t surface_handle, bool enabled);
typedef void (*kairo_ios_text_overlay_fn)(
        int64_t surface_handle,
        bool active,
        double x,
        double y,
        double width,
        double height,
        const char* text,
        int32_t selection_start,
        int32_t selection_end,
        const char* keyboard_type,
        bool secure,
        bool multiline);

typedef struct kairo_ios_host_callbacks {
    kairo_ios_a11y_sync_fn on_a11y_sync;
    kairo_ios_a11y_toggle_fn on_a11y_toggle;
    kairo_ios_text_overlay_fn on_text_overlay;
} kairo_ios_host_callbacks;

void kairo_ios_register_host_callbacks(const kairo_ios_host_callbacks* callbacks);

/* Surface & Metal/Skia frame lifecycle */
int64_t kairo_ios_create_surface(void* metal_layer_handle, int32_t width_px, int32_t height_px, float scale_factor);
void kairo_ios_resize_surface(int64_t surface_handle, int32_t width_px, int32_t height_px, float scale_factor);
void kairo_ios_begin_frame(int64_t surface_handle);
void kairo_ios_commit_scene(int64_t surface_handle, const uint8_t* data, int32_t byte_length);
void kairo_ios_end_frame(int64_t surface_handle);
void kairo_ios_release_caches(int64_t surface_handle);
void kairo_ios_dispose_surface(int64_t surface_handle);

/* CoreText glyph shaping & leaf measurement */
bool kairo_ios_measure_text(
        const char* utf8_text,
        const char* font_family,
        float font_size_px,
        int32_t font_weight,
        float max_width_px,
        double* out_width,
        double* out_height);

/* Native UIKit overlay synchronization */
void kairo_ios_set_accessibility_enabled(int64_t surface_handle, bool enabled);
void kairo_ios_sync_accessibility_tree(int64_t surface_handle, const char* json_snapshot);
void kairo_ios_sync_text_input(
        int64_t surface_handle,
        bool active,
        double x,
        double y,
        double width,
        double height,
        const char* text,
        int32_t selection_start,
        int32_t selection_end,
        const char* keyboard_type,
        bool secure,
        bool multiline);

/* OS service helpers */
void kairo_ios_set_clipboard_text(const char* utf8_text);
const char* kairo_ios_get_clipboard_text(void);
void kairo_ios_trigger_haptic(const char* style);
void kairo_ios_open_url(const char* url);
void kairo_ios_present_share_sheet(const char* text, const char* subject);

#ifdef __cplusplus
}
#endif

#endif /* KAIRO_IOS_BRIDGE_H */
