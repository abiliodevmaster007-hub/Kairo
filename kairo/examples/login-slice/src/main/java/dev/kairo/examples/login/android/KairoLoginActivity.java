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
import dev.kairo.components.input.InputComponents;
import dev.kairo.css.CssStylesheet;
import dev.kairo.css.KairoCssParser;
import dev.kairo.examples.login.LoginScreenModel;
import dev.kairo.layout.LayoutConstraints;
import dev.kairo.renderer.android.AndroidRenderer;
import dev.kairo.runtime.KairoRuntime;
import dev.kairo.xml.KairoXmlParser;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;

/**
 * Thin Android Activity host proving the Stage 2 (A.1) vertical slice on an Android device.
 * All UI logic, state, styles and layout run in neutral Java modules; only rendering uses AndroidRenderer.
 */
public final class KairoLoginActivity extends Activity {
    private KairoRuntime runtime;
    private AndroidRenderer renderer;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        try {
            ComponentRegistry registry = new ComponentRegistry();
            BasicComponents.registerAll(registry);
            InputComponents.registerAll(registry);

            renderer = new AndroidRenderer(this);
            ViewGroup rootHost = renderer.rootContainerView();
            rootHost.setBackgroundColor(0xFF09090B);

            runtime = new KairoRuntime(registry, renderer);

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
            LayoutConstraints viewport = LayoutConstraints.fixed(width, height);

            runtime.mount(parsed.root(), stylesheet, new LoginScreenModel(), viewport);

            FrameLayout insetHost = new FrameLayout(this);
            insetHost.setFitsSystemWindows(true);
            insetHost.setBackgroundColor(0xFF09090B);
            insetHost.addView(rootHost, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.MATCH_PARENT
            ));
            setContentView(insetHost);
        } catch (Throwable ex) {
            showStartupErrorScreen(ex);
        }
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
        if (runtime != null) {
            runtime.destroy();
            runtime = null;
        }
        if (renderer != null) {
            renderer.destroy();
            renderer = null;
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
