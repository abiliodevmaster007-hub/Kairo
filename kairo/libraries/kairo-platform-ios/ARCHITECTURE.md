# `kairo-platform-ios` — iOS 16+ Host Architecture

- **Responsibility:** Connects Kairo's neutral runtime to iOS 16+ (`iPhone` & `iPad`) `UIWindowScene` hosts via GraalVM Native Image / Gluon Substrate and `kairo-renderer-ios`.
- **Scene Isolation (Phase A):** Each `UIWindowScene` owns an isolated `KairoRuntimeEnvironment` wired to a GCD main-queue `IosMainScheduler` (`UiScheduler` + `FutureState.Scheduler`), preventing cross-talk in iPad multi-window / Stage Manager sessions.
- **Capability Ownership (Phase B):** Registers native iOS services (`clipboard`, `haptics`, `local-assets`, `share`, `deep-links`, `traits`, `window`, and debug-only `dev-bridge`) strictly under `Origin.PLATFORM` so extensions cannot overwrite or unregister OS bridges.
- **AOT Compliance (Phase C):** Installs `StaticModelMetadataRegistry` and activates extensions via `StaticExtensionRegistry` without dynamic JAR loading, custom `ClassLoader`s, or runtime reflection.
- **Debug Live Reload:** `IosDevBridgeCapability` connects to `kairo ios-dev` over WebSocket (`DevBridgeProtocol`) to stream XML, `.kcss`, i18n, and asset overlays in debug builds only.
