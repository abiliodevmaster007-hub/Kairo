#import "../include/kairo_ios_bridge.h"

#import <Foundation/Foundation.h>
#if TARGET_OS_IOS
#import <CoreGraphics/CoreGraphics.h>
#import <CoreText/CoreText.h>
#import <Metal/Metal.h>
#import <QuartzCore/CAMetalLayer.h>
#import <UIKit/UIKit.h>
#endif

#include <atomic>
#include <cstring>
#include <mutex>
#include <string>
#include <unordered_map>
#include <vector>

#ifdef KAIRO_WITH_SKIA
#include "include/core/SkCanvas.h"
#include "include/core/SkColor.h"
#include "include/core/SkColorSpace.h"
#include "include/core/SkFont.h"
#include "include/core/SkPaint.h"
#include "include/core/SkRRect.h"
#include "include/core/SkSurface.h"
#include "include/gpu/GrDirectContext.h"
#include "include/gpu/mtl/GrMtlBackendContext.h"
#include "include/gpu/mtl/GrMtlTypes.h"
#endif

namespace {

struct KairoDecodedNode {
    int64_t id = 0;
    std::string component_type;
    double x = 0, y = 0, width = 0, height = 0;
    double scroll_x = 0, scroll_y = 0;
    uint32_t bg_argb = 0;
    uint32_t fg_argb = 0xFF111827;
    float radius = 0;
    float font_size = 15.0f;
    std::string text;
    std::vector<int64_t> children;
};

struct KairoSurfaceState {
    void* metal_layer = nullptr;
    int32_t width_px = 1;
    int32_t height_px = 1;
    float scale_factor = 2.0f;
    bool a11y_enabled = false;
    int64_t root_id = -1;
    std::vector<KairoDecodedNode> nodes;
    std::unordered_map<int64_t, size_t> index_by_id;
#if TARGET_OS_IOS
    id<MTLDevice> device = nil;
    id<MTLCommandQueue> queue = nil;
    id<CAMetalDrawable> active_drawable = nil;
#endif
#ifdef KAIRO_WITH_SKIA
    sk_sp<GrDirectContext> gr_context;
    sk_sp<SkSurface> active_surface;
#endif
};

std::mutex g_state_mutex;
std::atomic<int64_t> g_next_handle{1};
std::unordered_map<int64_t, KairoSurfaceState*> g_surfaces;
kairo_ios_host_callbacks g_callbacks{};
std::string g_clipboard_cache;

uint32_t read_u32_be(const uint8_t* p) {
    return (uint32_t(p[0]) << 24) | (uint32_t(p[1]) << 16) | (uint32_t(p[2]) << 8) | uint32_t(p[3]);
}

int32_t read_i32_be(const uint8_t* p) {
    return static_cast<int32_t>(read_u32_be(p));
}

int64_t read_i64_be(const uint8_t* p) {
    return (int64_t(read_u32_be(p)) << 32) | int64_t(read_u32_be(p + 4));
}

float read_f32_be(const uint8_t* p) {
    uint32_t bits = read_u32_be(p);
    float out = 0.0f;
    std::memcpy(&out, &bits, sizeof(float));
    return out;
}

double read_f64_be(const uint8_t* p) {
    uint64_t bits = static_cast<uint64_t>(read_i64_be(p));
    double out = 0.0;
    std::memcpy(&out, &bits, sizeof(double));
    return out;
}

bool read_bytes(const uint8_t* data, int32_t len, int32_t& pos, int32_t count) {
    return count >= 0 && pos >= 0 && (len - pos) >= count;
}

bool decode_scene(const uint8_t* data, int32_t len, KairoSurfaceState& state) {
    if (!data || len < 32) return false;
    int32_t pos = 0;
    uint32_t magic = read_u32_be(data + pos); pos += 4;
    if (magic != 0x4B494F53u) return false; // "KIOS"
    int32_t version = read_i32_be(data + pos); pos += 4;
    if (version != 1) return false;
    pos += 12; // width, height, scale (surface already sized by host)
    int64_t root_id = read_i64_be(data + pos); pos += 8;
    int32_t node_count = read_i32_be(data + pos); pos += 4;
    if (node_count < 0) return false;

    std::vector<KairoDecodedNode> decoded;
    decoded.reserve(static_cast<size_t>(node_count));
    std::unordered_map<int64_t, size_t> index_map;

    for (int32_t i = 0; i < node_count; i++) {
        KairoDecodedNode node;
        if (!read_bytes(data, len, pos, 12)) return false;
        node.id = read_i64_be(data + pos); pos += 8;
        int32_t type_len = read_i32_be(data + pos); pos += 4;
        if (!read_bytes(data, len, pos, type_len)) return false;
        node.component_type.assign(reinterpret_cast<const char*>(data + pos), static_cast<size_t>(type_len));
        pos += type_len;

        if (!read_bytes(data, len, pos, 48 + 16 + 4)) return false;
        node.x = read_f64_be(data + pos); pos += 8;
        node.y = read_f64_be(data + pos); pos += 8;
        node.width = read_f64_be(data + pos); pos += 8;
        node.height = read_f64_be(data + pos); pos += 8;
        node.scroll_x = read_f64_be(data + pos); pos += 8;
        node.scroll_y = read_f64_be(data + pos); pos += 8;
        node.bg_argb = read_u32_be(data + pos); pos += 4;
        node.fg_argb = read_u32_be(data + pos); pos += 4;
        node.radius = read_f32_be(data + pos); pos += 4;
        node.font_size = read_f32_be(data + pos); pos += 4;

        int32_t text_len = read_i32_be(data + pos); pos += 4;
        if (!read_bytes(data, len, pos, text_len)) return false;
        node.text.assign(reinterpret_cast<const char*>(data + pos), static_cast<size_t>(text_len));
        pos += text_len;

        if (!read_bytes(data, len, pos, 4)) return false;
        int32_t child_count = read_i32_be(data + pos); pos += 4;
        if (child_count < 0 || !read_bytes(data, len, pos, child_count * 8)) return false;
        node.children.reserve(static_cast<size_t>(child_count));
        for (int32_t c = 0; c < child_count; c++) {
            node.children.push_back(read_i64_be(data + pos));
            pos += 8;
        }
        index_map[node.id] = decoded.size();
        decoded.push_back(std::move(node));
    }

    state.root_id = root_id;
    state.nodes = std::move(decoded);
    state.index_by_id = std::move(index_map);
    return true;
}

#ifdef KAIRO_WITH_SKIA
void render_node_recursive(const KairoSurfaceState& state, int64_t node_id, SkCanvas* canvas) {
    auto it = state.index_by_id.find(node_id);
    if (it == state.index_by_id.end()) return;
    const KairoDecodedNode& n = state.nodes[it->second];

    SkRect rect = SkRect::MakeXYWH(
            static_cast<float>(n.x),
            static_cast<float>(n.y),
            static_cast<float>(n.width),
            static_cast<float>(n.height));

    canvas->save();
    if (((n.bg_argb >> 24) & 0xFF) > 0) {
        SkPaint bg_paint;
        bg_paint.setAntiAlias(true);
        bg_paint.setColor(static_cast<SkColor>(n.bg_argb));
        if (n.radius > 0.0f) {
            canvas->drawRRect(SkRRect::MakeRectXY(rect, n.radius, n.radius), bg_paint);
        } else {
            canvas->drawRect(rect, bg_paint);
        }
    }
    if (!n.text.empty()) {
        SkPaint text_paint;
        text_paint.setAntiAlias(true);
        text_paint.setColor(static_cast<SkColor>(n.fg_argb));
        SkFont font(nullptr, n.font_size > 0.0f ? n.font_size : 15.0f);
        canvas->drawSimpleText(
                n.text.c_str(),
                n.text.size(),
                SkTextEncoding::kUTF8,
                static_cast<float>(n.x + 8.0),
                static_cast<float>(n.y + n.font_size + 6.0),
                font,
                text_paint);
    }
    if (n.scroll_x != 0.0 || n.scroll_y != 0.0) {
        canvas->clipRect(rect);
        canvas->translate(static_cast<float>(-n.scroll_x), static_cast<float>(-n.scroll_y));
    }
    for (int64_t child_id : n.children) {
        render_node_recursive(state, child_id, canvas);
    }
    canvas->restore();
}
#endif

} // namespace

void kairo_ios_register_host_callbacks(const kairo_ios_host_callbacks* callbacks) {
    if (callbacks) {
        g_callbacks = *callbacks;
    }
}

int64_t kairo_ios_create_surface(void* metal_layer_handle, int32_t width_px, int32_t height_px, float scale_factor) {
    auto* state = new KairoSurfaceState();
    state->metal_layer = metal_layer_handle;
    state->width_px = width_px > 0 ? width_px : 1;
    state->height_px = height_px > 0 ? height_px : 1;
    state->scale_factor = scale_factor > 0.0f ? scale_factor : 2.0f;

#if TARGET_OS_IOS
    state->device = MTLCreateSystemDefaultDevice();
    if (state->device != nil) {
        state->queue = [state->device newCommandQueue];
        if (metal_layer_handle != nullptr) {
            CAMetalLayer* layer = (__bridge CAMetalLayer*)metal_layer_handle;
            layer.device = state->device;
            layer.pixelFormat = MTLPixelFormatBGRA8Unorm;
            layer.framebufferOnly = NO;
            layer.drawableSize = CGSizeMake(state->width_px, state->height_px);
            layer.contentsScale = state->scale_factor;
        }
#ifdef KAIRO_WITH_SKIA
        GrMtlBackendContext mtl_ctx = {};
        mtl_ctx.fDevice.retain((__bridge void*)state->device);
        mtl_ctx.fQueue.retain((__bridge void*)state->queue);
        state->gr_context = GrDirectContext::MakeMetal(mtl_ctx);
#endif
    }
#endif

    int64_t handle = g_next_handle.fetch_add(1);
    std::lock_guard<std::mutex> lock(g_state_mutex);
    g_surfaces[handle] = state;
    return handle;
}

void kairo_ios_resize_surface(int64_t surface_handle, int32_t width_px, int32_t height_px, float scale_factor) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    auto it = g_surfaces.find(surface_handle);
    if (it == g_surfaces.end()) return;
    KairoSurfaceState* state = it->second;
    state->width_px = width_px > 0 ? width_px : 1;
    state->height_px = height_px > 0 ? height_px : 1;
    state->scale_factor = scale_factor > 0.0f ? scale_factor : state->scale_factor;
#if TARGET_OS_IOS
    if (state->metal_layer != nullptr) {
        CAMetalLayer* layer = (__bridge CAMetalLayer*)state->metal_layer;
        layer.drawableSize = CGSizeMake(state->width_px, state->height_px);
        layer.contentsScale = state->scale_factor;
    }
#endif
}

void kairo_ios_begin_frame(int64_t surface_handle) {
#if TARGET_OS_IOS
    std::lock_guard<std::mutex> lock(g_state_mutex);
    auto it = g_surfaces.find(surface_handle);
    if (it == g_surfaces.end()) return;
    KairoSurfaceState* state = it->second;
    if (state->metal_layer == nullptr) return;
    CAMetalLayer* layer = (__bridge CAMetalLayer*)state->metal_layer;
    state->active_drawable = [layer nextDrawable];
#ifdef KAIRO_WITH_SKIA
    if (state->gr_context && state->active_drawable != nil) {
        GrMtlTextureInfo fb_info;
        fb_info.fTexture.retain((__bridge void*)state->active_drawable.texture);
        GrBackendRenderTarget target(state->width_px, state->height_px, fb_info);
        state->active_surface = SkSurface::MakeFromBackendRenderTarget(
                state->gr_context.get(),
                target,
                kTopLeft_GrSurfaceOrigin,
                kBGRA_8888_SkColorType,
                SkColorSpace::MakeSRGB(),
                nullptr);
    }
#endif
#else
    (void)surface_handle;
#endif
}

void kairo_ios_commit_scene(int64_t surface_handle, const uint8_t* data, int32_t byte_length) {
    std::lock_guard<std::mutex> lock(g_state_mutex);
    auto it = g_surfaces.find(surface_handle);
    if (it == g_surfaces.end()) return;
    KairoSurfaceState* state = it->second;
    if (!decode_scene(data, byte_length, *state)) {
        return;
    }
#ifdef KAIRO_WITH_SKIA
    if (state->active_surface && state->root_id >= 0) {
        SkCanvas* canvas = state->active_surface->getCanvas();
        canvas->save();
        canvas->scale(state->scale_factor, state->scale_factor);
        canvas->clear(SK_ColorWHITE);
        render_node_recursive(*state, state->root_id, canvas);
        canvas->restore();
    }
#endif
}

void kairo_ios_end_frame(int64_t surface_handle) {
#if TARGET_OS_IOS
    std::lock_guard<std::mutex> lock(g_state_mutex);
    auto it = g_surfaces.find(surface_handle);
    if (it == g_surfaces.end()) return;
    KairoSurfaceState* state = it->second;
#ifdef KAIRO_WITH_SKIA
    if (state->active_surface && state->gr_context) {
        state->active_surface->flushAndSubmit();
        state->active_surface.reset();
    }
#endif
    if (state->queue != nil && state->active_drawable != nil) {
        id<MTLCommandBuffer> cmd = [state->queue commandBuffer];
        [cmd presentDrawable:state->active_drawable];
        [cmd commit];
        state->active_drawable = nil;
    }
#else
    (void)surface_handle;
#endif
}

void kairo_ios_release_caches(int64_t surface_handle) {
#ifdef KAIRO_WITH_SKIA
    std::lock_guard<std::mutex> lock(g_state_mutex);
    auto it = g_surfaces.find(surface_handle);
    if (it != g_surfaces.end() && it->second->gr_context) {
        it->second->gr_context->freeGpuResources();
    }
#else
    (void)surface_handle;
#endif
}

void kairo_ios_dispose_surface(int64_t surface_handle) {
    KairoSurfaceState* doomed = nullptr;
    {
        std::lock_guard<std::mutex> lock(g_state_mutex);
        auto it = g_surfaces.find(surface_handle);
        if (it != g_surfaces.end()) {
            doomed = it->second;
            g_surfaces.erase(it);
        }
    }
    delete doomed;
}

bool kairo_ios_measure_text(
        const char* utf8_text,
        const char* font_family,
        float font_size_px,
        int32_t font_weight,
        float max_width_px,
        double* out_width,
        double* out_height) {
#if TARGET_OS_IOS
    if (!utf8_text || !out_width || !out_height) return false;
    NSString* text = [NSString stringWithUTF8String:utf8_text];
    if (text == nil || text.length == 0) {
        *out_width = 0.0;
        *out_height = font_size_px * 1.25;
        return true;
    }
    UIFontWeight weight = font_weight >= 700 ? UIFontWeightBold
            : font_weight >= 600 ? UIFontWeightSemibold
            : font_weight >= 500 ? UIFontWeightMedium
            : UIFontWeightRegular;
    UIFont* font = [UIFont systemFontOfSize:(font_size_px > 0 ? font_size_px : 15.0f) weight:weight];
    NSDictionary* attrs = @{ NSFontAttributeName: font };
    NSAttributedString* attr_str = [[NSAttributedString alloc] initWithString:text attributes:attrs];
    CTFramesetterRef setter = CTFramesetterCreateWithAttributedString((__bridge CFAttributedStringRef)attr_str);
    CGSize constraints = CGSizeMake(max_width_px > 0 ? max_width_px : 10000.0f, CGFLOAT_MAX);
    CGSize fit = CTFramesetterSuggestFrameSizeWithConstraints(setter, CFRangeMake(0, 0), NULL, constraints, NULL);
    CFRelease(setter);
    *out_width = ceil(fit.width);
    *out_height = ceil(fit.height);
    (void)font_family;
    return true;
#else
    (void)utf8_text; (void)font_family; (void)font_size_px; (void)font_weight; (void)max_width_px;
    (void)out_width; (void)out_height;
    return false;
#endif
}

void kairo_ios_set_accessibility_enabled(int64_t surface_handle, bool enabled) {
    {
        std::lock_guard<std::mutex> lock(g_state_mutex);
        auto it = g_surfaces.find(surface_handle);
        if (it != g_surfaces.end()) {
            it->second->a11y_enabled = enabled;
        }
    }
    if (g_callbacks.on_a11y_toggle) {
        g_callbacks.on_a11y_toggle(surface_handle, enabled);
    }
}

void kairo_ios_sync_accessibility_tree(int64_t surface_handle, const char* json_snapshot) {
    if (g_callbacks.on_a11y_sync && json_snapshot) {
        g_callbacks.on_a11y_sync(surface_handle, json_snapshot);
    }
}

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
        bool multiline) {
    if (g_callbacks.on_text_overlay) {
        g_callbacks.on_text_overlay(
                surface_handle, active, x, y, width, height,
                text ? text : "", selection_start, selection_end,
                keyboard_type ? keyboard_type : "default", secure, multiline);
    }
}

void kairo_ios_set_clipboard_text(const char* utf8_text) {
    g_clipboard_cache = utf8_text ? utf8_text : "";
#if TARGET_OS_IOS
    dispatch_async(dispatch_get_main_queue(), ^{
        [UIPasteboard generalPasteboard].string = [NSString stringWithUTF8String:g_clipboard_cache.c_str()];
    });
#endif
}

const char* kairo_ios_get_clipboard_text(void) {
#if TARGET_OS_IOS
    NSString* str = [UIPasteboard generalPasteboard].string;
    if (str != nil) {
        g_clipboard_cache = str.UTF8String;
    }
#endif
    return g_clipboard_cache.c_str();
}

void kairo_ios_trigger_haptic(const char* style) {
#if TARGET_OS_IOS
    NSString* s = style ? [NSString stringWithUTF8String:style] : @"medium";
    dispatch_async(dispatch_get_main_queue(), ^{
        if ([s isEqualToString:@"selection"]) {
            UISelectionFeedbackGenerator* gen = [[UISelectionFeedbackGenerator alloc] init];
            [gen selectionChanged];
        } else if ([s isEqualToString:@"success"] || [s isEqualToString:@"warning"] || [s isEqualToString:@"error"]) {
            UINotificationFeedbackGenerator* gen = [[UINotificationFeedbackGenerator alloc] init];
            UINotificationFeedbackType t = [s isEqualToString:@"error"] ? UINotificationFeedbackTypeError
                    : [s isEqualToString:@"warning"] ? UINotificationFeedbackTypeWarning
                    : UINotificationFeedbackTypeSuccess;
            [gen notificationOccurred:t];
        } else {
            UIImpactFeedbackStyle impact = [s isEqualToString:@"light"] ? UIImpactFeedbackStyleLight
                    : [s isEqualToString:@"heavy"] ? UIImpactFeedbackStyleHeavy
                    : UIImpactFeedbackStyleMedium;
            UIImpactFeedbackGenerator* gen = [[UIImpactFeedbackGenerator alloc] initWithStyle:impact];
            [gen impactOccurred];
        }
    });
#else
    (void)style;
#endif
}

void kairo_ios_open_url(const char* url) {
#if TARGET_OS_IOS
    if (!url) return;
    NSURL* ns_url = [NSURL URLWithString:[NSString stringWithUTF8String:url]];
    if (ns_url != nil) {
        dispatch_async(dispatch_get_main_queue(), ^{
            [[UIApplication sharedApplication] openURL:ns_url options:@{} completionHandler:nil];
        });
    }
#else
    (void)url;
#endif
}

void kairo_ios_present_share_sheet(const char* text, const char* subject) {
#if TARGET_OS_IOS
    NSString* share_text = text ? [NSString stringWithUTF8String:text] : @"";
    NSString* share_subject = subject ? [NSString stringWithUTF8String:subject] : @"";
    dispatch_async(dispatch_get_main_queue(), ^{
        UIWindowScene* scene = nil;
        for (UIScene* candidate in [UIApplication sharedApplication].connectedScenes) {
            if ([candidate isKindOfClass:[UIWindowScene class]] && candidate.activationState == UISceneActivationStateForegroundActive) {
                scene = (UIWindowScene*)candidate;
                break;
            }
        }
        UIViewController* root = scene.keyWindow.rootViewController;
        if (root == nil) return;
        UIActivityViewController* vc = [[UIActivityViewController alloc] initWithActivityItems:@[share_text] applicationActivities:nil];
        if (share_subject.length > 0) {
            [vc setValue:share_subject forKey:@"subject"];
        }
        vc.popoverPresentationController.sourceView = root.view;
        [root presentViewController:vc animated:YES completion:nil];
    });
#else
    (void)text; (void)subject;
#endif
}
