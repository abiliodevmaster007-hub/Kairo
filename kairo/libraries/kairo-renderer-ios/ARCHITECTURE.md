# `kairo-renderer-ios` — iOS Metal/Skia Renderer Architecture

- **Responsibility:** iOS 16+ (iPhone & iPad) implementation of both `Renderer` (`IosSkiaRenderer`) and v2 `RenderBackend` (`MetalSkiaBackend`) backed by Skia over Metal (`CAMetalLayer`) + CoreText glyph shaping via the C/Objective-C++/Swift bridge in `src/main/native/`.
- **Atomic Patching & Fast Path:** Pre-validates `RenderPatch` and `TypedRenderPatch` batches (`IosPatchValidator`), applies mutations atomically with `O(P)` rollback (`IosBatchUndoJournal`), and preserves `TypedValue` types without string re-parsing.
- **Native UIKit Overlays:** Synchronizes transparent `UITextInput` IME/AutoFill/selection state (`IosTextInputAdapter`) and the VoiceOver `UIAccessibilityElement` tree (`IosAccessibilityAdapter`) without coupling core or components to UIKit.
- **Headless CI Safety:** Cleanly degrades to pure-JVM execution with proportional text measurement when no native Metal/Skia library is linked (e.g., Linux CI tests).
- **Dependencies:** `kairo-renderer-api`, `kairo-state`, `kairo-components-input`, `kairo-resources`.
- **Boundary:** Only rendering module authorized to bridge to Metal, Skia, CoreText, and UIKit IME/VoiceOver overlays.
