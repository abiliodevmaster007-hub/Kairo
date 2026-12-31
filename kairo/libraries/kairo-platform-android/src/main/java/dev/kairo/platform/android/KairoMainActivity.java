package dev.kairo.platform.android;

import android.app.Activity;
import android.content.Intent;
import android.os.Build;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.FrameLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import dev.kairo.components.api.ComponentRegistry;
import dev.kairo.components.basic.BasicComponents;
import dev.kairo.components.form.FormController;
import dev.kairo.components.input.InputComponents;
import dev.kairo.components.list.KairoListDiff;
import dev.kairo.components.navigation.NavigationComponents;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.lifecycle.Disposable;
import dev.kairo.navigation.Router;
import dev.kairo.renderer.android.AndroidRenderer;
import dev.kairo.resources.ResourceManager;
import dev.kairo.runtime.KairoRuntime;

import java.io.PrintWriter;
import java.io.StringWriter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Standardized Android Activity host for declarative Kairo applications.
 * Loads routes, XML views/fragments, CSS stylesheets, and assets directly from
 * {@code assets/kairo/} without requiring per-app Android Activity boilerplate,
 * and enables debug-only live hot reload over adb reverse when launched by Kairo CLI.
 */
public class KairoMainActivity extends Activity {
    private record ResolvedTextAsset(String path, String content) {}

    private AndroidPlatformHost platformHost;
    private AndroidPlatformHost.MountedHost mountedHost;
    private FrameLayout insetHost;
    private AndroidDevErrorOverlay devErrorOverlay;
    private Disposable themeFrameSubscription;
    private String lastAppliedTheme;
    private int lastViewportW = -1;
    private int lastViewportH = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        requestWindowFeature(Window.FEATURE_NO_TITLE);
        configureSystemBars(0xFF09090B, 0xFF101014, false);

        try {
            ComponentRegistry registry = new ComponentRegistry();
            BasicComponents.registerAll(registry);
            InputComponents.registerAll(registry);
            FormController.registerAll(registry);
            KairoListDiff.registerAll(registry);
            Router.registerAll(registry);
            NavigationComponents.registerAll(registry);
            onConfigureRegistry(registry);

            platformHost = new AndroidPlatformHost();
            mountedHost = platformHost.bootstrap(this, registry);
            AndroidRenderer renderer = mountedHost.renderer();
            KairoRuntime runtime = mountedHost.runtime();
            ResourceManager resources = mountedHost.resourceManager();

            ViewGroup rootHost = renderer.rootContainerView();
            rootHost.setBackgroundColor(0xFF09090B);
            rootHost.addOnLayoutChangeListener((v, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) -> {
                int actualW = right - left;
                int actualH = bottom - top;
                if (actualW > 0 && actualH > 0 && (actualW != lastViewportW || actualH != lastViewportH)) {
                    lastViewportW = actualW;
                    lastViewportH = actualH;
                    v.post(() -> {
                        if (mountedHost != null) {
                            mountedHost.runtime().updateViewport(LayoutConstraints.fixed(actualW, actualH));
                        }
                    });
                }
            });

            insetHost = new FrameLayout(this);
            insetHost.setFitsSystemWindows(true);
            insetHost.setBackgroundColor(0xFF09090B);

            String routesXml = resolveFirstAvailableText(resources, routesAssetCandidates());
            if (routesXml == null) {
                throw new IllegalStateException("Missing declarative routes manifest in assets (expected kairo/routes.xml)");
            }

            ResolvedTextAsset cssAsset = resolveFirstAvailableAsset(resources, stylesheetAssetCandidates());
            CssStylesheet stylesheet = cssAsset != null
                    ? new KairoCssParser().parse(cssAsset.content())
                    : CssStylesheet.empty();
            if (cssAsset != null) {
                runtime.setBaseStylesheetPath(cssAsset.path());
            }

            DisplayMetrics metrics = getResources().getDisplayMetrics();
            int width = metrics != null && metrics.widthPixels > 0 ? metrics.widthPixels : 1080;
            int height = metrics != null && metrics.heightPixels > 0 ? metrics.heightPixels : 1920;
            float density = metrics != null && metrics.density > 0.0f
                    ? Math.max(1.0f, Math.min(metrics.density, 3.0f))
                    : 1.0f;

            runtime.updateTheme(buildScaledSpacingTokens(density));

            lastViewportW = width;
            lastViewportH = height;
            LayoutConstraints viewport = LayoutConstraints.fixed(width, height);
            themeFrameSubscription = runtime.addFrameListener(() -> applyHostTheme(runtime.activeTheme(), rootHost));
            runtime.mountRoutes(routesXml, stylesheet, viewport);
            applyHostTheme(runtime.activeTheme(), rootHost);

            insetHost.addView(rootHost, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));

            if (AndroidPlatformHost.isDebugBuild(this)) {
                devErrorOverlay = new AndroidDevErrorOverlay(this);
                insetHost.addView(devErrorOverlay, new FrameLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        Gravity.TOP
                ));
                mountedHost.attachDevBridge(getIntent(), devErrorOverlay);
            }

            setContentView(insetHost);
        } catch (Throwable ex) {
            showStartupErrorScreen(ex);
        }
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        if (mountedHost != null && AndroidPlatformHost.isDebugBuild(this)) {
            mountedHost.attachDevBridge(intent, devErrorOverlay);
        }
    }

    protected void onConfigureRegistry(ComponentRegistry registry) {
        // Hook for apps with custom Java components
    }

    protected String[] routesAssetCandidates() {
        return new String[] { "kairo/routes.xml", "routes.xml" };
    }

    protected String[] stylesheetAssetCandidates() {
        return new String[] {
                "kairo/app.kcss", "app.kcss",
                "kairo/app.css", "app.css",
                "kairo/login.css", "login.css"
        };
    }

    protected final KairoRuntime kairoRuntime() {
        return mountedHost != null ? mountedHost.runtime() : null;
    }

    @Override
    @SuppressWarnings("deprecation")
    public void onBackPressed() {
        if (platformHost != null && mountedHost != null
                && platformHost.onSystemBackPressed(mountedHost.runtime().navigation())) {
            return;
        }
        super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        if (themeFrameSubscription != null) {
            themeFrameSubscription.dispose();
            themeFrameSubscription = null;
        }
        if (mountedHost != null) {
            mountedHost.destroy();
            mountedHost = null;
        }
        devErrorOverlay = null;
        lastAppliedTheme = null;
        super.onDestroy();
    }

    private void applyHostTheme(String themeName, ViewGroup rootHost) {
        String normalized = "light".equalsIgnoreCase(themeName) ? "light" : "dark";
        if (normalized.equals(lastAppliedTheme)) {
            return;
        }
        lastAppliedTheme = normalized;
        boolean isLight = "light".equals(normalized);
        int bgColor = isLight ? 0xFFF8FAFC : 0xFF09090B;
        int navColor = isLight ? 0xFFFFFFFF : 0xFF101014;
        if (rootHost != null) {
            rootHost.setBackgroundColor(bgColor);
        }
        if (insetHost != null) {
            insetHost.setBackgroundColor(bgColor);
        }
        configureSystemBars(bgColor, navColor, isLight);
    }

    private void configureSystemBars(int statusBarColor, int navBarColor, boolean lightIcons) {
        if (Build.VERSION.SDK_INT < 21) {
            return;
        }
        Window window = getWindow();
        if (window == null) {
            return;
        }
        try {
            Window.class.getMethod("setStatusBarColor", int.class).invoke(window, statusBarColor);
            Window.class.getMethod("setNavigationBarColor", int.class).invoke(window, navBarColor);
        } catch (Throwable ignored) {
            // Optional API 21+ window tinting
        }
        try {
            android.view.View decor = window.getDecorView();
            if (decor != null) {
                int flags = decor.getSystemUiVisibility();
                if (Build.VERSION.SDK_INT >= 23) {
                    flags = lightIcons ? (flags | 0x00002000) : (flags & ~0x00002000);
                }
                if (Build.VERSION.SDK_INT >= 26) {
                    flags = lightIcons ? (flags | 0x00000010) : (flags & ~0x00000010);
                }
                decor.setSystemUiVisibility(flags);
            }
        } catch (Throwable ignored) {
            // Optional API 23+/26+ system bar icon appearance
        }
    }

    private static String resolveFirstAvailableText(ResourceManager resources, String[] candidates) {
        ResolvedTextAsset asset = resolveFirstAvailableAsset(resources, candidates);
        return asset != null ? asset.content() : null;
    }

    private static ResolvedTextAsset resolveFirstAvailableAsset(ResourceManager resources, String[] candidates) {
        if (resources == null || candidates == null) {
            return null;
        }
        for (int i = 0; i < candidates.length; i++) {
            String path = candidates[i];
            if (path == null || path.trim().isEmpty()) {
                continue;
            }
            Optional<String> found = resources.resolveText(path);
            if (found.isPresent()) {
                return new ResolvedTextAsset(path, found.get());
            }
        }
        return null;
    }

    private static Map<String, String> buildScaledSpacingTokens(float density) {
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("spacing.xxs", pxToken(4, density));
        tokens.put("spacing.xs", pxToken(6, density));
        tokens.put("spacing.sm", pxToken(10, density));
        tokens.put("spacing.md", pxToken(14, density));
        tokens.put("spacing.lg", pxToken(20, density));
        tokens.put("radius.xs", pxToken(6, density));
        tokens.put("radius.sm", pxToken(10, density));
        tokens.put("radius.md", pxToken(14, density));
        tokens.put("radius.lg", pxToken(16, density));
        tokens.put("border.thin", Math.max(2, Math.round(density)) + "px");
        tokens.put("drawer.width", pxToken(264, density));
        tokens.put("fab.size", pxToken(46, density));
        tokens.put("fab.offsetBottom", pxToken(72, density));
        tokens.put("logo.size", pxToken(28, density));
        tokens.put("login.maxW", pxToken(420, density));
        tokens.put("login.topOffset", pxToken(48, density));
        tokens.put("avatar.sm", pxToken(30, density));
        tokens.put("avatar.md", pxToken(38, density));
        tokens.put("avatar.lg", pxToken(48, density));
        tokens.put("progress.height", pxToken(5, density));
        tokens.put("topbar.padV", pxToken(10, density));
        tokens.put("navbar.padV", pxToken(8, density));
        tokens.put("btn.padV", pxToken(10, density));
        tokens.put("btn.padH", pxToken(14, density));
        tokens.put("btn.smPadV", pxToken(6, density));
        tokens.put("btn.smPadH", pxToken(10, density));
        tokens.put("input.padV", pxToken(10, density));
        tokens.put("input.padH", pxToken(12, density));
        tokens.put("textarea.minH", pxToken(76, density));
        return tokens;
    }

    private static String pxToken(int dp, float density) {
        return Math.round(dp * density) + "px";
    }

    private void showStartupErrorScreen(Throwable ex) {
        StringWriter sw = new StringWriter();
        ex.printStackTrace(new PrintWriter(sw));
        TextView tv = new TextView(this);
        tv.setText("Kairo startup failure:\n\n" + sw);
        tv.setTextColor(0xFFFCA5A5);
        tv.setBackgroundColor(0xFF18181B);
        tv.setPadding(36, 96, 36, 36);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xFF18181B);
        scroll.addView(tv);
        setContentView(scroll);
    }
}
