package dev.kairo.examples.login.android;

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
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.examples.login.LoginScreenModel;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.platform.android.AndroidPlatformHost;
import dev.kairo.renderer.android.AndroidRenderer;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.xml.KairoXmlParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Thin Android Activity host proving Kairo's 19-component catalog & auth flow on a real Android device.
 * All UI logic, state, styles and layout run in neutral Java modules; only OS hosting and rendering touch Android.
 */
public final class KairoLoginActivity extends Activity {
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

            AndroidPlatformHost platformHost = new AndroidPlatformHost();
            mountedHost = platformHost.bootstrap(this, registry);
            AndroidRenderer renderer = mountedHost.renderer();
            KairoRuntime runtime = mountedHost.runtime();

            ViewGroup rootHost = renderer.rootContainerView();
            rootHost.setBackgroundColor(0xFF09090B);

            insetHost = new FrameLayout(this);
            insetHost.setFitsSystemWindows(true);
            insetHost.setBackgroundColor(0xFF09090B);

            String xml = readAsset("kairo/login.xml");
            String css = readAsset("kairo/login.css");

            var parsed = new KairoXmlParser().parse("login.xml", xml);
            if (parsed.diagnostics().hasErrors()) {
                throw new IllegalStateException("Login XML errors: " + parsed.diagnostics().all());
            }
            CssStylesheet stylesheet = new KairoCssParser().parse(css);

            DisplayMetrics metrics = getResources().getDisplayMetrics();
            int width = metrics != null && metrics.widthPixels > 0 ? metrics.widthPixels : 1080;
            int height = metrics != null && metrics.heightPixels > 0 ? metrics.heightPixels : 1920;
            float density = metrics != null && metrics.density > 0.0f
                    ? Math.max(1.0f, Math.min(metrics.density, 3.0f))
                    : 1.0f;

            runtime.updateTheme(buildScaledSpacingTokens(density));
            runtime.setTheme("dark");

            LoginScreenModel model = new LoginScreenModel(themeName -> {
                runtime.setTheme(themeName);
                int bg = "light".equalsIgnoreCase(themeName) ? 0xFFF4F4F5 : 0xFF09090B;
                rootHost.setBackgroundColor(bg);
                if (insetHost != null) {
                    insetHost.setBackgroundColor(bg);
                }
            });

            LayoutConstraints viewport = LayoutConstraints.fixed(width, height);
            runtime.mount(parsed.root(), stylesheet, model, viewport);

            insetHost.addView(rootHost, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));
            setContentView(insetHost);
        } catch (Throwable ex) {
            showStartupErrorScreen(ex);
        }
    }

    private static Map<String, String> buildScaledSpacingTokens(float density) {
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("spacing.xs", pxToken(6, density));
        tokens.put("spacing.sm", pxToken(10, density));
        tokens.put("spacing.md", pxToken(16, density));
        tokens.put("spacing.lg", pxToken(20, density));
        tokens.put("radius.sm", pxToken(8, density));
        tokens.put("radius.md", pxToken(14, density));
        tokens.put("radius.lg", pxToken(18, density));
        tokens.put("size.avatar", pxToken(64, density));
        tokens.put("size.logo", pxToken(52, density));
        tokens.put("size.dot", pxToken(12, density));
        tokens.put("size.progress", pxToken(10, density));
        tokens.put("size.divider", Math.max(2, Math.round(density)) + "px");
        tokens.put("size.textArea", pxToken(96, density));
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

    @Override
    protected void onDestroy() {
        if (mountedHost != null) {
            mountedHost.destroy();
            mountedHost = null;
        }
        super.onDestroy();
    }

    private String readAsset(String path) {
        try (InputStream in = getAssets().open(path);
             ByteArrayOutputStream out = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[4096];
            int read;
            while ((read = in.read(buffer)) != -1) {
                out.write(buffer, 0, read);
            }
            return new String(out.toByteArray(), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            throw new IllegalStateException("Missing asset: " + path, ex);
        }
    }
}
