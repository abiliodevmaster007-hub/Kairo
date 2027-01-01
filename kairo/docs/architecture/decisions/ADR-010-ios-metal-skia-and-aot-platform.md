# ADR-010: iOS 16+ Platform Host, Metal/Skia RenderBackend, and AOT Strategy

- **Status:** Accepted
- **Date:** 2027-01-01
- **Context:** Kairo already targets Android, Web, and Windows from a neutral Java 17 core enhanced by Phases A–D (`KairoRuntimeEnvironment`, `CapabilityRegistry` ownership + `ExtensionTrustPolicy`, `ModelMetadataProvider`, `TypedRenderPatch`, and `RenderBackend`). Extending Kairo to iOS 16+ (iPhone and iPad) must obey Apple's strict no-JIT / W^X execution policy while preserving native IME, accessibility, and cross-platform visual parity.

## Decision

1. **Java 17 AOT via GraalVM Native Image & Gluon Substrate**: Compile Kairo core, apps, and extensions ahead-of-time for `ios-arm64` and `ios-arm64-simulator`, wrapped into `KairoIos.xcframework` alongside a thin C/Objective-C++/Swift host bridge.
2. **Metal/Skia `RenderBackend` with Native UIKit Overlays**: Implement `RenderBackend` (`MetalSkiaBackend`) and `Renderer` (`IosSkiaRenderer`) on Skia over Metal (`CAMetalLayer`) with CoreText shaping, `TypedRenderPatch` zero-parse fast paths, and `O(P)` atomic rollback (`IosBatchUndoJournal`). Keep text input (`UITextInput` / `UITextField` IME, AutoFill, dictation, paste menus) and VoiceOver (`UIAccessibilityElement`) natively backed by UIKit.
3. **Static AOT Extensions & Reflection-Free Metadata**: Add `StaticExtensionRegistry` (`ExtensionManager.discoverStatic(...)`) and `StaticModelMetadataRegistry` (`ModelMetadataProvider`) to eliminate dynamic JAR/`ExtensionClassLoader` loading and runtime reflection on iOS while keeping SemVer checks, dependency sorting, `ScopedKairoContext`, and `ExtensionTrustPolicy` enforcement intact.
4. **Scene-Scoped Isolation & `Origin.PLATFORM` Ownership**: Each `UIWindowScene` gets its own `KairoRuntimeEnvironment` and GCD `IosMainScheduler` (enabling iPad Split View / Stage Manager multi-window sessions). Native capabilities (`clipboard`, `haptics`, `share`, `deep-links`, `traits`, `local-assets`, `window`, debug `dev-bridge`) register under `Origin.PLATFORM`.
5. **Hybrid Live Reload (`kairo ios-dev`)**: Debug builds stream XML/KCSS/asset overlays over RFC-6455 WebSocket (`DevBridgeProtocol`) into `OverlayResourceLoader` without violating iOS W^X rules; release builds disable the dev bridge entirely.

## Consequences

- **Positive:** Pixel-consistent hardware-accelerated rendering, native 60/120 Hz ProMotion pacing, full VoiceOver/IME ergonomics, smaller AOT binaries, and Linux-CI headless testability matching the Windows renderer pattern.
- **Trade-Off:** Native Metal/Skia compilation, Gluon Substrate linking, and `.xcframework` packaging require a macOS host with Xcode (iOS 16+ SDK).
