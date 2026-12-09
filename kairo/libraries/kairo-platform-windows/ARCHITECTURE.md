# kairo-platform-windows — Windows Desktop Host Architecture

`kairo-platform-windows` bridges Kairo's platform-neutral runtime and declarative UI model to Windows 10/11 desktop hosts:

- **Win32UiScheduler**: Dispatches `FutureState` and `State` mutations onto the Win32 UI message loop thread (`WM_APP + 1`) when a native HWND is active, with deterministic headless execution fallback in pure-JVM tests.
- **WindowsResourceLoader**: Resolves declarative XML, `.kcss`, i18n, and binary assets from the application bundle directory and classpath, wrapped with `OverlayResourceLoader` for live hot-reload.
- **WindowsPlatformHost**: Registers desktop capabilities (`clipboard`, `local-assets`, `window`) and durable `FileOfflineActionStore` persistence under `%LOCALAPPDATA%`.
- **KairoWindowsApplication**: Zero-boilerplate launcher wiring component registries, `routes.xml`, `app.kcss`, DPI scaling tokens, and optional live `XmlDirectoryWatcher` hot-reload.
