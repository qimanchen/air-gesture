package local.airgesture;

import android.content.Context;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.widget.Button;
import android.widget.TextView;

/**
 * Centralized visual styling for the code-built UI. Everything is generated with
 * GradientDrawable so no third-party UI library or extra drawable resources are
 * needed; the APK keeps its single-ABI size and the look stays consistent across
 * the control screen and the app picker.
 */
public final class Ui {
    public static final int PRIMARY = 0xFF2563EB;
    public static final int PRIMARY_DARK = 0xFF1D4ED8;
    public static final int PRIMARY_SOFT = 0xFFE0EBFF;
    public static final int DANGER = 0xFFDC2626;
    public static final int DANGER_SOFT = 0xFFFDE2E2;
    public static final int SUCCESS = 0xFF16A34A;
    public static final int SUCCESS_SOFT = 0xFFDCF5E3;
    public static final int TEXT_MAIN = 0xFF1F2937;
    public static final int TEXT_SUB = 0xFF6B7280;
    public static final int PAGE_BG = 0xFFF4F5F7;
    public static final int CARD_BG = 0xFFFFFFFF;
    public static final int DIVIDER = 0xFFE5E7EB;

    private static final float RADIUS_CARD = 16f;
    private static final float RADIUS_BUTTON = 12f;
    private static final float RADIUS_CHIP = 8f;

    private Ui() {
    }

    public static int dp(Context c, float value) {
        return Math.round(value * c.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable rounded(Context c, int color, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setColor(color);
        d.setCornerRadius(dp(c, radiusDp));
        return d;
    }

    public static GradientDrawable roundedStroke(Context c, int fill, int strokeColor,
                                                 float strokeDp, float radiusDp) {
        GradientDrawable d = rounded(c, fill, radiusDp);
        d.setStroke(dp(c, strokeDp), strokeColor);
        return d;
    }

    public static GradientDrawable card(Context c) {
        return rounded(c, CARD_BG, RADIUS_CARD);
    }

    public static GradientDrawable chip(Context c, int fill) {
        return rounded(c, fill, RADIUS_CHIP);
    }

    public static TextView title(Context c, String text, float sp) {
        TextView v = new TextView(c);
        v.setText(text);
        v.setTextSize(sp);
        v.setTextColor(TEXT_MAIN);
        v.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        return v;
    }

    public static TextView body(Context c, String text, float sp, int color) {
        TextView v = new TextView(c);
        v.setText(text);
        v.setTextSize(sp);
        v.setTextColor(color);
        return v;
    }

    /** Filled primary action button (blue). */
    public static Button primaryButton(Context c, String text) {
        Button b = baseButton(c, text);
        b.setTextColor(0xFFFFFFFF);
        b.setBackground(rounded(c, PRIMARY, RADIUS_BUTTON));
        return b;
    }

    /** Filled stop/destructive button (red). */
    public static Button dangerButton(Context c, String text) {
        Button b = baseButton(c, text);
        b.setTextColor(0xFFFFFFFF);
        b.setBackground(rounded(c, DANGER, RADIUS_BUTTON));
        return b;
    }

    /** Secondary button: white fill, blue outline and label. */
    public static Button outlineButton(Context c, String text) {
        Button b = baseButton(c, text);
        b.setTextColor(PRIMARY);
        b.setBackground(roundedStroke(c, CARD_BG, PRIMARY, 1f, RADIUS_BUTTON));
        return b;
    }

    /** Small pill button, e.g. per-row remove. */
    public static Button pillButton(Context c, String text, int fill, int textColor) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(12f);
        b.setTextColor(textColor);
        b.setMinHeight(0);
        b.setMinimumHeight(0);
        b.setPadding(dp(c, 14), dp(c, 7), dp(c, 14), dp(c, 7));
        b.setBackground(rounded(c, fill, RADIUS_CHIP));
        return b;
    }

    private static Button baseButton(Context c, String text) {
        Button b = new Button(c);
        b.setText(text);
        b.setAllCaps(false);
        b.setTextSize(15f);
        b.setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL));
        b.setStateListAnimator(null); // flat, no platform shadow mismatch with custom bg
        b.setPadding(dp(c, 16), dp(c, 12), dp(c, 16), dp(c, 12));
        return b;
    }
}
