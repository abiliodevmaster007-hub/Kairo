package dev.kairo.platform.android;

import android.app.Activity;
import android.os.Bundle;
import android.util.DisplayMetrics;
import android.view.ViewGroup;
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
 * {@code assets/kairo/} without requiring per-app Android Activity boilerplate.
 */
public class KairoMainActivity extends Activity {
    private AndroidPlatformHost platformHost;
    private AndroidPlatformHost.MountedHost mountedHost;
    private FrameLayout insetHost;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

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

            insetHost = new FrameLayout(this);
            insetHost.setFitsSystemWindows(true);
            insetHost.setBackgroundColor(0xFF09090B);

            String routesXml = resolveFirstAvailableText(resources, routesAssetCandidates());
            if (routesXml == null) {
                throw new IllegalStateException("Missing declarative routes manifest in assets (expected kairo/routes.xml)");
            }

            String css = resolveFirstAvailableText(resources, stylesheetAssetCandidates());
            CssStylesheet stylesheet = css != null ? new KairoCssParser().parse(css) : CssStylesheet.empty();

            DisplayMetrics metrics = getResources().getDisplayMetrics();
            int width = metrics != null && metrics.widthPixels > 0 ? metrics.widthPixels : 1080;
            int height = metrics != null && metrics.heightPixels > 0 ? metrics.heightPixels : 1920;
            float density = metrics != null && metrics.density > 0.0f
                    ? Math.max(1.0f, Math.min(metrics.density, 3.0f))
                    : 1.0f;

            runtime.updateTheme(buildScaledSpacingTokens(density));

            LayoutConstraints viewport = LayoutConstraints.fixed(width, height);
            runtime.mountRoutes(routesXml, stylesheet, viewport);

            insetHost.addView(rootHost, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));
            setContentView(insetHost);
        } catch (Throwable ex) {
            showStartupErrorScreen(ex);
        }
    }

    protected void onConfigureRegistry(ComponentRegistry registry) {
        // Hook for apps with custom Java components
    }

    protected String[] routesAssetCandidates() {
        return new String[] { "kairo/routes.xml", "routes.xml" };
    }

    protected String[] stylesheetAssetCandidates() {
        return new String[] { "kairo/app.css", "app.css", "kairo/login.css", "login.css" };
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
        if (mountedHost != null) {
            mountedHost.destroy();
            mountedHost = null;
        }
        super.onDestroy();
    }

    private static String resolveFirstAvailableText(ResourceManager resources, String[] candidates) {
        if (resources == null || candidates == null) {
            return null;
        }
        for (int i = 0; i < candidates.length; i++) {
            String path = candidates[i];
            if (path == null || path.isBlank()) {
                continue;
            }
            Optional<String> found = resources.resolveText(path);
            if (found.isPresent()) {
                return found.get();
            }
        }
        return null;
    }

    private static Map<String, String> buildScaledSpacingTokens(float density) {
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("spacing.sm", pxToken(12, density));
        tokens.put("spacing.md", pxToken(16, density));
        tokens.put("spacing.lg", pxToken(24, density));
        tokens.put("radius.sm", pxToken(10, density));
        tokens.put("border.thin", Math.max(2, Math.round(density)) + "px");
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
