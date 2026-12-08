package com.unlimitade.sumonarif;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Shared styling + helpers for the 6.1.0 tool screens.
 * Same look as MainActivity: small compact pill buttons, light palette.
 * Every new screen MUST use UiKit so the app stays one coherent design.
 */
public final class UiKit {

    public static final int BLUE = 0xFF2563EB;
    public static final int BLUE_DARK = 0xFF1D4ED8;
    public static final int INK = 0xFF0F172A;
    public static final int GRAY = 0xFF64748B;
    public static final int LINE = 0xFFE2E8F0;
    public static final int BG = 0xFFF8FAFC;
    public static final int CHIP_OFF = 0xFFE2E8F0;
    public static final int GREEN = 0xFF16A34A;
    public static final int RED_BG = 0xFFFEE2E2;
    public static final int RED = 0xFFB91C1C;

    private UiKit() {}

    public static int dp(Context ctx, int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    public static GradientDrawable pillBg(Context ctx, int bg) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(ctx, 20));
        d.setColor(bg);
        return d;
    }

    public static GradientDrawable cardBg(Context ctx) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(ctx, 16));
        d.setColor(0xFFFFFFFF);
        d.setStroke(dp(ctx, 1), LINE);
        return d;
    }

    /** Small compact button — the only button style in the app. */
    public static Button pillButton(Context ctx, String text, int bg, int fg) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setTextSize(12);
        b.setTextColor(fg);
        b.setBackground(pillBg(ctx, bg));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(ctx, 8), dp(ctx, 6), dp(ctx, 8), dp(ctx, 6));
        return b;
    }

    public static TextView title(Context ctx, String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(18);
        t.setTextColor(INK);
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    public static TextView label(Context ctx, String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(GRAY);
        return t;
    }

    public static TextView body(Context ctx, String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(13);
        t.setTextColor(INK);
        return t;
    }

    /** Root layout for a tool screen: vertical, light bg, 16/8 padding. */
    public static LinearLayout screen(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        root.setPadding(dp(ctx, 16), dp(ctx, 8), dp(ctx, 16), dp(ctx, 8));
        return root;
    }

    public static LinearLayout row(Context ctx) {
        LinearLayout r = new LinearLayout(ctx);
        r.setOrientation(LinearLayout.HORIZONTAL);
        return r;
    }

    public static void addWeighted(LinearLayout row, View v, Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(ctx, 3), 0, dp(ctx, 3), 0);
        v.setLayoutParams(lp);
        row.addView(v);
    }

    public static void toast(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
    }

    public static void toastLong(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
    }

    public static void copyText(Context ctx, String text, String doneMsg) {
        if (text == null || text.length() == 0) {
            toast(ctx, "Nothing to copy");
            return;
        }
        try {
            ClipboardManager cm = (ClipboardManager)
                    ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("taker-otp", text));
            }
            if (doneMsg != null) toast(ctx, doneMsg);
        } catch (Exception e) {
            toast(ctx, "Copy failed");
        }
    }
}
