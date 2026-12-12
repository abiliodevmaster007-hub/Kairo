package dev.kairo.platform.windows;

import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.form.FormController;
import dev.kairo.components.input.InputComponents;
import dev.kairo.components.list.KairoListDiff;
import dev.kairo.components.navigation.NavigationComponents;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.navigation.Router;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.runtime.dev.KairoDevBridgeServer;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;
import java.util.function.Consumer;

/**
 * Standardized Windows desktop application launcher for declarative Kairo apps.
 * Loads {@code routes.xml}, XML screens/fragments, and {@code app.kcss} stylesheets
 * from a project/bundle directory or classpath, renders through Direct2D/DirectWrite
 * via Win32 HWND, and optionally watches files for live hot-reload.
 */
public final class KairoWindowsApplication {
    public record WindowOptions(
            String title,
            int widthDip,
            int heightDip,
            Path projectDir,
            boolean watch,
            boolean headlessOffscreen,
            boolean createNativeWindow,
            String appId
    ) {
        public static WindowOptions forDirectory(Path projectDir) {
            return new WindowOptions(
                    "Kairo Windows",
                    1080,
                    720,
                    projectDir,
                    true,
                    false,
                    true,
                    "kairo-app"
            );
        }
    }

    public static final class RunningApp implements AutoCloseable {
        private final WindowsPlatformHost.MountedHost host;
        private final String routesPath;
        private final String stylesheetPath;

        RunningApp(WindowsPlatformHost.MountedHost host, String routesPath, String stylesheetPath) {
            this.host = host;
            this.routesPath = routesPath;
            this.stylesheetPath = stylesheetPath;
        }

        public WindowsPlatformHost.MountedHost host() {
            return host;
        }

        public KairoRuntime runtime() {
            return host.runtime();
        }

        public String routesPath() {
            return routesPath;
        }

        public String stylesheetPath() {
            return stylesheetPath;
        }

        public boolean pollFrame() {
            host.scheduler().drainPending();
            host.renderer().flushFrame();
            return host.renderer().renderEngine().pollEvents();
        }

        public int runEventLoop() {
            host.renderer().flushFrame();
            return host.renderer().renderEngine().runEventLoop();
        }

        @Override
        public void close() {
            host.destroy();
        }
    }

    private KairoWindowsApplication() {}

    public static void main(String[] args) throws IOException {
        WindowOptions options = parseArgs(args);
        try (RunningApp app = launch(options)) {
            if (app.host().renderer().isNativeAccelerated()) {
                app.runEventLoop();
            } else {
                System.err.println("[KairoWindows] Native DLL (kairo_render_win.dll) not loaded; "
                        + "mounted routes headlessly (" + app.routesPath() + ").");
            }
        }
    }

    public static WindowOptions parseArgs(String[] args) {
        String title = "Kairo Windows";
        int width = 1080;
        int height = 720;
        Path dir = Paths.get(".").toAbsolutePath().normalize();
        boolean watch = true;
        boolean headless = false;
        String appId = "kairo-app";

        if (args != null) {
            for (int i = 0; i < args.length; i++) {
                String arg = args[i];
                if ("--no-watch".equals(arg)) {
                    watch = false;
                } else if ("--watch".equals(arg)) {
                    watch = true;
                } else if ("--headless".equals(arg)) {
                    headless = true;
                } else if (i + 1 < args.length) {
                    String val = args[i + 1];
                    switch (arg) {
                        case "--dir" -> { dir = Paths.get(val).toAbsolutePath().normalize(); i++; }
                        case "--title" -> { title = val; i++; }
                        case "--width" -> { width = Integer.parseInt(val); i++; }
                        case "--height" -> { height = Integer.parseInt(val); i++; }
                        case "--app-id" -> { appId = val; i++; }
                        default -> {}
                    }
                }
            }
        }
        return new WindowOptions(title, width, height, dir, watch, headless, true, appId);
    }

    public static ComponentRegistry createDefaultRegistry() {
        ComponentRegistry registry = new ComponentRegistry();
        BasicComponents.registerAll(registry);
        InputComponents.registerAll(registry);
        FormController.registerAll(registry);
        KairoListDiff.registerAll(registry);
        Router.registerAll(registry);
        NavigationComponents.registerAll(registry);
        return registry;
    }

    public static RunningApp launch(WindowOptions options) throws IOException {
        return launch(options, null);
    }

    public static RunningApp launch(
            WindowOptions options,
            Consumer<ComponentRegistry> customRegistryHook) throws IOException {
        WindowOptions safe = options != null ? options : WindowOptions.forDirectory(Paths.get("."));
        ComponentRegistry registry = createDefaultRegistry();
        if (customRegistryHook != null) {
            customRegistryHook.accept(registry);
        }

        Path resourceRoot = resolveResourceRoot(safe.projectDir());
        WindowsPlatformHost.HostConfig hostConfig = new WindowsPlatformHost.HostConfig(
                safe.appId(),
                safe.title(),
                safe.widthDip(),
                safe.heightDip(),
                resourceRoot,
                null,
                safe.headlessOffscreen(),
                safe.createNativeWindow()
        );

        WindowsPlatformHost hostAdapter = new WindowsPlatformHost();
        WindowsPlatformHost.MountedHost host = hostAdapter.bootstrap(registry, hostConfig);
        try {
            ResourceManager resources = host.resourceManager();
            ResolvedTextAsset routesAsset = resolveFirstAvailable(
                    resources,
                    new String[] { "routes.xml", "kairo/routes.xml" }
            );
            if (routesAsset == null) {
                throw new IllegalStateException(
                        "Missing declarative routes manifest (expected routes.xml or kairo/routes.xml in "
                                + resourceRoot + ")"
                );
            }

            ResolvedTextAsset cssAsset = resolveFirstAvailable(
                    resources,
                    new String[] {
                            "app.kcss", "kairo/app.kcss",
                            "app.css", "kairo/app.css",
                            "login.css", "kairo/login.css"
                    }
            );
            CssStylesheet stylesheet = cssAsset != null
                    ? new KairoCssParser().parse(cssAsset.content())
                    : CssStylesheet.empty();
            if (cssAsset != null) {
                host.runtime().setBaseStylesheetPath(cssAsset.path());
            }

            var renderEngine = host.renderer().renderEngine();
            float dpiScale = renderEngine.dpiScale();
            int viewportW = renderEngine.actualClientWidthDip() > 0
                    ? renderEngine.actualClientWidthDip()
                    : safe.widthDip();
            int viewportH = renderEngine.actualClientHeightDip() > 0
                    ? renderEngine.actualClientHeightDip()
                    : safe.heightDip();
            host.runtime().updateTheme(WindowsPlatformHost.buildDesktopTokens(dpiScale));
            host.runtime().mountRoutes(
                    routesAsset.content(),
                    stylesheet,
                    LayoutConstraints.fixed(viewportW, viewportH)
            );
            host.renderer().flushFrame();

            if (safe.watch() && resourceRoot != null) {
                host.enableLiveWatch(resourceRoot);
            }

            return new RunningApp(host, routesAsset.path(), cssAsset != null ? cssAsset.path() : null);
        } catch (RuntimeException | IOException ex) {
            host.destroy();
            throw ex;
        }
    }

    private static Path resolveResourceRoot(Path projectDir) {
        if (projectDir == null) {
            return null;
        }
        Path normalized = projectDir.toAbsolutePath().normalize();
        Path watchRoot = KairoDevBridgeServer.resolveWatchRoot(normalized);
        if (Files.isDirectory(watchRoot)) {
            return watchRoot;
        }
        return normalized;
    }

    private record ResolvedTextAsset(String path, String content) {}

    private static ResolvedTextAsset resolveFirstAvailable(ResourceManager resources, String[] candidates) {
        for (int i = 0; i < candidates.length; i++) {
            String candidate = candidates[i];
            Optional<String> content = resources.resolveText(candidate);
            if (content.isPresent()) {
                return new ResolvedTextAsset(candidate, content.get());
            }
        }
        return null;
    }
}
