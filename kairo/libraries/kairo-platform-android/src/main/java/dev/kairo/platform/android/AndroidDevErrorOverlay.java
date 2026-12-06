package dev.kairo.platform.android;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import dev.kairo.runtime.dev.DevBridgeProtocol;
import dev.kairo.runtime.dev.KairoDevBridgeSession;

import java.util.List;

/**
 * Debug-only collapsible Android HUD surfacing XML/KCSS hot-reload diagnostics without
 * replacing or mutating the active Kairo screen below.
 */
public final class AndroidDevErrorOverlay extends FrameLayout implements KairoDevBridgeSession.DiagnosticObserver {
    private static final int COLOR_SURFACE = 0xF2141418;
    private static final int COLOR_BORDER = 0xFF3F3F46;
    private static final int COLOR_DANGER = 0xFFEF4444;
    private static final int COLOR_TEXT_PRIMARY = 0xFFF4F4F5;
    private static final int COLOR_TEXT_MUTED = 0xFFA1A1AA;
    private static final int COLOR_BUTTON_BG = 0xFF27272A;

    private final float density;
    private final LinearLayout card;
    private final TextView summaryLabel;
    private final TextView toggleButton;
    private final TextView dismissButton;
    private final ScrollView detailsScroll;
    private final TextView detailsText;

    private boolean expanded;
    private boolean dismissedForCurrentError;
    private DevBridgeProtocol.ReloadResultMessage currentFailure;

    public AndroidDevErrorOverlay(Context context) {
        super(context);
        DisplayMetrics metrics = context.getResources() != null ? context.getResources().getDisplayMetrics() : null;
        this.density = metrics != null && metrics.density > 0.0f ? metrics.density : 2.0f;

        setVisibility(View.GONE);
        setPadding(dp(10), dp(10), dp(10), dp(4));

        card = new LinearLayout(context);
        card.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable cardBg = new GradientDrawable();
        cardBg.setShape(GradientDrawable.RECTANGLE);
        cardBg.setColor(COLOR_SURFACE);
        cardBg.setCornerRadius(dp(8));
        cardBg.setStroke(Math.max(1, dp(1)), COLOR_BORDER);
        card.setBackground(cardBg);

        View topAccent = new View(context);
        topAccent.setBackgroundColor(COLOR_DANGER);
        card.addView(topAccent, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                Math.max(2, dp(3))
        ));

        LinearLayout headerRow = new LinearLayout(context);
        headerRow.setOrientation(LinearLayout.HORIZONTAL);
        headerRow.setGravity(Gravity.CENTER_VERTICAL);
        headerRow.setPadding(dp(10), dp(8), dp(8), dp(8));

        summaryLabel = new TextView(context);
        summaryLabel.setTextColor(COLOR_TEXT_PRIMARY);
        summaryLabel.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12.5f);
        summaryLabel.setTypeface(Typeface.MONOSPACE, Typeface.BOLD);
        summaryLabel.setSingleLine(true);
        summaryLabel.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams summaryParams = new LinearLayout.LayoutParams(
                0,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                1.0f
        );
        summaryParams.rightMargin = dp(8);
        headerRow.addView(summaryLabel, summaryParams);

        toggleButton = createActionLabel(context, "Details");
        toggleButton.setOnClickListener(v -> toggleExpanded());
        LinearLayout.LayoutParams toggleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        );
        toggleParams.rightMargin = dp(6);
        headerRow.addView(toggleButton, toggleParams);

        dismissButton = createActionLabel(context, "Dismiss");
        dismissButton.setOnClickListener(v -> dismissOverlay());
        headerRow.addView(dismissButton, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        headerRow.setOnClickListener(v -> toggleExpanded());
        card.addView(headerRow, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        detailsScroll = new ScrollView(context);
        detailsScroll.setVisibility(View.GONE);
        detailsScroll.setPadding(dp(10), 0, dp(10), dp(10));

        detailsText = new TextView(context);
        detailsText.setTextColor(COLOR_TEXT_MUTED);
        detailsText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        detailsText.setTypeface(Typeface.MONOSPACE);
        detailsScroll.addView(detailsText, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));

        card.addView(detailsScroll, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                dp(220)
        ));

        addView(card, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
        ));
    }

    @Override
    public void onReloadApplied(String targetPath) {
        clearError();
    }

    @Override
    public void onReloadFailed(DevBridgeProtocol.ReloadResultMessage failure) {
        showFailure(failure);
    }

    public void showFailure(DevBridgeProtocol.ReloadResultMessage failure) {
        if (failure == null) {
            return;
        }
        this.currentFailure = failure;
        this.dismissedForCurrentError = false;
        updateViews();
    }

    public void clearError() {
        this.currentFailure = null;
        this.expanded = false;
        this.dismissedForCurrentError = false;
        updateViews();
    }

    public void toggleExpanded() {
        if (currentFailure == null) {
            return;
        }
        this.expanded = !this.expanded;
        updateViews();
    }

    public void dismissOverlay() {
        this.dismissedForCurrentError = true;
        this.expanded = false;
        updateViews();
    }

    public boolean isShowingError() {
        return getVisibility() == View.VISIBLE && currentFailure != null;
    }

    public boolean isExpanded() {
        return expanded;
    }

    private void updateViews() {
        if (currentFailure == null || dismissedForCurrentError) {
            detailsScroll.setVisibility(View.GONE);
            setVisibility(View.GONE);
            return;
        }

        String summary = buildSummary(currentFailure);
        summaryLabel.setText(summary);
        detailsText.setText(buildDetails(currentFailure));
        toggleButton.setText(expanded ? "Collapse" : "Details");
        detailsScroll.setVisibility(expanded ? View.VISIBLE : View.GONE);
        setVisibility(View.VISIBLE);
    }

    private static String buildSummary(DevBridgeProtocol.ReloadResultMessage failure) {
        String target = failure.targetPath() != null && !failure.targetPath().trim().isEmpty()
                ? failure.targetPath()
                : "<unknown>";
        List<DevBridgeProtocol.DiagnosticEntry> diags = failure.diagnostics();
        if (diags != null && !diags.isEmpty()) {
            DevBridgeProtocol.DiagnosticEntry first = diags.get(0);
            String loc = first.line() > 0 ? (":" + first.line()) : "";
            String code = first.code() != null && !first.code().trim().isEmpty() ? first.code() : "ERR";
            return code + " • " + target + loc;
        }
        return "ERR • " + target;
    }

    private static String buildDetails(DevBridgeProtocol.ReloadResultMessage failure) {
        StringBuilder sb = new StringBuilder();
        if (failure.errorMessage() != null && !failure.errorMessage().trim().isEmpty()) {
            sb.append(failure.errorMessage().trim());
        }
        List<DevBridgeProtocol.DiagnosticEntry> diags = failure.diagnostics();
        if (diags != null && !diags.isEmpty()) {
            for (DevBridgeProtocol.DiagnosticEntry d : diags) {
                if (sb.length() > 0) {
                    sb.append("\n\n");
                }
                sb.append('[').append(d.code() != null ? d.code() : "ERR").append("] ");
                if (d.fileName() != null && !d.fileName().trim().isEmpty()) {
                    sb.append(d.fileName());
                    if (d.line() > 0) {
                        sb.append(':').append(d.line());
                        if (d.column() > 0) {
                            sb.append(':').append(d.column());
                        }
                    }
                    sb.append(" — ");
                }
                sb.append(d.message() != null ? d.message() : "");
            }
        }
        return sb.toString();
    }

    private TextView createActionLabel(Context context, String text) {
        TextView btn = new TextView(context);
        btn.setText(text);
        btn.setTextColor(COLOR_TEXT_PRIMARY);
        btn.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11.5f);
        btn.setTypeface(Typeface.DEFAULT_BOLD);
        btn.setPadding(dp(8), dp(4), dp(8), dp(4));
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(COLOR_BUTTON_BG);
        bg.setCornerRadius(dp(5));
        bg.setStroke(1, COLOR_BORDER);
        btn.setBackground(bg);
        return btn;
    }

    private int dp(int value) {
        return Math.max(1, Math.round(value * density));
    }
}
