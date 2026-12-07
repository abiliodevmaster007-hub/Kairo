package dev.kairo.renderer.android;

import android.graphics.Typeface;
import android.graphics.drawable.ClipDrawable;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;
import android.os.Build;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.ProgressBar;
import android.widget.TextView;
import dev.kairo.style.ComputedStyle;

import java.lang.reflect.Method;
import java.util.Locale;

/**
 * Applies KairoSceneEncoder snapshots onto Android Views using GradientDrawable surfaces,
 * opacity, visibility, clipping, and typography without leaking Android types upstream.
 */
public final class KairoStyleApplier {
    private static final int TEXT_ALIGNMENT_GRAVITY = 1;
    private static final int TEXT_ALIGNMENT_CENTER = 4;
    private static final Method SET_TEXT_ALIGNMENT_METHOD;
    private static final Method SET_CLIP_TO_OUTLINE_METHOD;

    static {
        Method textAlignMethod = null;
        if (Build.VERSION.SDK_INT >= 17) {
            try {
                textAlignMethod = View.class.getMethod("setTextAlignment", int.class);
            } catch (Throwable ignored) {
                textAlignMethod = null;
            }
        }
        SET_TEXT_ALIGNMENT_METHOD = textAlignMethod;

        Method clipOutlineMethod = null;
        if (Build.VERSION.SDK_INT >= 21) {
            try {
                clipOutlineMethod = View.class.getMethod("setClipToOutline", boolean.class);
            } catch (Throwable ignored) {
                clipOutlineMethod = null;
            }
        }
        SET_CLIP_TO_OUTLINE_METHOD = clipOutlineMethod;
    }

    private KairoStyleApplier() {}

    public static void apply(View view, ComputedStyle style, KairoSceneEncoder.EncodedVisualNode encoded) {
        if (view == null || encoded == null) return;

        view.setVisibility(encoded.visible() ? View.VISIBLE : View.GONE);
        view.setAlpha(encoded.opacity());
        view.setEnabled((encoded.visualFlags() & KairoSceneEncoder.FLAG_DISABLED) == 0);

        if (view instanceof ViewGroup vg) {
            vg.setClipChildren(encoded.clipChildren());
            vg.setClipToPadding(encoded.clipChildren());
        }

        boolean hasBg = KairoColorParser.hasVisibleAlpha(encoded.backgroundArgb());
        boolean hasBorder = encoded.borderWidthPx() > 0.0f && KairoColorParser.hasVisibleAlpha(encoded.borderArgb());
        if (view instanceof ProgressBar pb) {
            applyProgressBarStyle(pb, encoded, hasBg);
        } else if (hasBg || hasBorder || encoded.cornerRadiusPx() > 0.0f) {
            GradientDrawable drawable = new GradientDrawable();
            drawable.setShape(GradientDrawable.RECTANGLE);
            drawable.setColor(hasBg ? encoded.backgroundArgb() : 0x00000000);
            if (encoded.cornerRadiusPx() > 0.0f) {
                drawable.setCornerRadius(encoded.cornerRadiusPx());
            }
            if (hasBorder) {
                drawable.setStroke(Math.max(1, Math.round(encoded.borderWidthPx())), encoded.borderArgb());
            }
            view.setBackground(drawable);
        } else if (style != null) {
            view.setBackground(null);
        }

        if (encoded.cornerRadiusPx() > 0.0f && (view instanceof ImageView || encoded.clipChildren())) {
            setClipToOutlineCompat(view, true);
        } else {
            setClipToOutlineCompat(view, false);
        }

        if (style != null && !(view instanceof ViewGroup)) {
            ComputedStyle.EdgeInsets pad = style.getInsets("padding");
            view.setPadding(
                    Math.max(0, (int) Math.round(pad.left())),
                    Math.max(0, (int) Math.round(pad.top())),
                    Math.max(0, (int) Math.round(pad.right())),
                    Math.max(0, (int) Math.round(pad.bottom()))
            );
        }

        if (view instanceof TextView tv) {
            if (tv.getLayoutParams() == null) {
                tv.setLayoutParams(new ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.WRAP_CONTENT,
                        ViewGroup.LayoutParams.WRAP_CONTENT
                ));
            }
            if (encoded.fontSizePx() > 0.0f) {
                tv.setTextSize(encoded.fontSizePx());
            }
            tv.setTextColor(encoded.textArgb());
            if (view instanceof EditText et) {
                int hintArgb = (0x9E << 24) | (encoded.textArgb() & 0x00FFFFFF);
                et.setHintTextColor(hintArgb);
            }
            tv.setTypeface(encoded.bold() ? Typeface.DEFAULT_BOLD : Typeface.DEFAULT);

            if (encoded.textAlign() != null) {
                int verticalGravity = (view instanceof android.widget.Button) ? Gravity.CENTER_VERTICAL : Gravity.TOP;
                switch (encoded.textAlign().toLowerCase(Locale.ROOT)) {
                    case "center" -> {
                        setTextAlignmentCompat(tv, TEXT_ALIGNMENT_CENTER);
                        tv.setGravity(view instanceof android.widget.Button ? Gravity.CENTER : Gravity.CENTER_HORIZONTAL);
                    }
                    case "right", "end" -> {
                        setTextAlignmentCompat(tv, TEXT_ALIGNMENT_GRAVITY);
                        tv.setGravity(verticalGravity | Gravity.RIGHT);
                    }
                    default -> {
                        setTextAlignmentCompat(tv, TEXT_ALIGNMENT_GRAVITY);
                        tv.setGravity(verticalGravity | Gravity.LEFT);
                    }
                }
            } else if (view instanceof android.widget.Button) {
                setTextAlignmentCompat(tv, TEXT_ALIGNMENT_CENTER);
                tv.setGravity(Gravity.CENTER);
            } else {
                setTextAlignmentCompat(tv, TEXT_ALIGNMENT_GRAVITY);
            }

            if (style != null) {
                int maxLines = (int) style.getDouble("max-lines", -1);
                if (maxLines > 0) {
                    tv.setMaxLines(maxLines);
                    tv.setEllipsize(TextUtils.TruncateAt.END);
                }
            }
        }
    }

    private static void setTextAlignmentCompat(View view, int alignment) {
        if (SET_TEXT_ALIGNMENT_METHOD != null) {
            try {
                SET_TEXT_ALIGNMENT_METHOD.invoke(view, alignment);
            } catch (Throwable ignored) {}
        }
    }

    private static void setClipToOutlineCompat(View view, boolean clip) {
        if (SET_CLIP_TO_OUTLINE_METHOD != null) {
            try {
                SET_CLIP_TO_OUTLINE_METHOD.invoke(view, clip);
            } catch (Throwable ignored) {}
        }
    }

    private static void applyProgressBarStyle(
            ProgressBar pb,
            KairoSceneEncoder.EncodedVisualNode encoded,
            boolean hasBg) {
        if (pb.isIndeterminate()) {
            return;
        }
        float radius = encoded.cornerRadiusPx() > 0.0f ? encoded.cornerRadiusPx() : 999.0f;
        int trackColor = hasBg ? encoded.backgroundArgb() : 0xFF27272A;
        int fillColor = KairoColorParser.hasVisibleAlpha(encoded.textArgb())
                ? encoded.textArgb()
                : 0xFF4F46E5;

        GradientDrawable track = new GradientDrawable();
        track.setShape(GradientDrawable.RECTANGLE);
        track.setColor(trackColor);
        track.setCornerRadius(radius);

        GradientDrawable fill = new GradientDrawable();
        fill.setShape(GradientDrawable.RECTANGLE);
        fill.setColor(fillColor);
        fill.setCornerRadius(radius);

        ClipDrawable progressClip = new ClipDrawable(fill, Gravity.LEFT, ClipDrawable.HORIZONTAL);
        int max = Math.max(1, pb.getMax());
        int currentProgress = pb.getProgress();
        int level = (int) Math.round(10000.0 * Math.max(0, Math.min(max, currentProgress)) / max);
        progressClip.setLevel(level);

        LayerDrawable layers = new LayerDrawable(new Drawable[]{ track, progressClip });
        layers.setId(0, android.R.id.background);
        layers.setId(1, android.R.id.progress);

        pb.setProgressDrawable(layers);
        pb.setProgress(0);
        pb.setProgress(currentProgress);
    }
}
