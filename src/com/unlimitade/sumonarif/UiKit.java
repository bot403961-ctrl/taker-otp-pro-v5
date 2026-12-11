package com.unlimitade.sumonarif;

import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.drawable.Drawable;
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

    // 6.1.4 (~00:18 CAT) — NO RANDOM SIZES: one size per role, used
    // everywhere. Buttons/chips 10sp, section labels 11sp, screen
    // titles 14sp, body text 10sp. Button padding 6dp/4dp, button
    // icons 14dp (drawn and brand alike). Two deliberate exceptions
    // only: the big TOTP code display (18sp, the code he reads) and
    // the floating-window minimize/close title glyphs (18sp symbols,
    // equal siblings) — everything else on this scale.
    public static final int BTN_SP = 10;
    public static final int CHIP_SP = 10;
    public static final int SECTION_SP = 11;
    public static final int BODY_SP = 10;
    public static final int TITLE_SP = 14;
    public static final int BTN_PAD_H = 6;
    public static final int BTN_PAD_V = 4;
    public static final int ICON_DP = 14;

    /** 6.1.23 — medium icon size for the reorganized 2-column
     *  grids (FloatApps / EmailServices / Tools): real brand icons,
     *  bigger than the 14dp button glyphs, not big — his "حجم متوسط". */
    public static final int GRID_ICON_DP = 24;
    /** 6.1.23 — grid button height so every cell in a row is equal. */
    public static final int GRID_BTN_MIN_H_DP = 44;

    public static final int BLUE = 0xFF1A2448; // navy primary (launcher icon)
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

    /** Flat icon button background (6.1.4): NO card/fill behind an
     *  icon item — the icon is enough; cards just fill space for
     *  nothing. Transparent shape, ripple on press so it still
     *  reads as a button. */
    public static android.graphics.drawable.Drawable flatBg(Context ctx) {
        return pressableBg(ctx, 0);
    }

    /** Press feedback (6.1.3, real): a ripple over the pill shape so
     *  every button visibly answers a tap. The ripple only fires on
     *  a real press — nothing animates on its own. */
    public static android.graphics.drawable.Drawable pressableBg(
            Context ctx, int bg) {
        GradientDrawable shape = pillBg(ctx, bg);
        GradientDrawable mask = pillBg(ctx, 0xFFFFFFFF);
        int rippleColor = Theme.darkEnabled(ctx) ? 0x33FFFFFF : 0x22000000;
        return new android.graphics.drawable.RippleDrawable(
                android.content.res.ColorStateList.valueOf(rippleColor),
                shape, mask);
    }

    /** AlertDialog builder that follows the app theme (6.1.3): dark
     *  dialogs in dark mode, light dialogs in light mode. */
    public static android.app.AlertDialog.Builder dialogBuilder(
            Context ctx) {
        int style = Theme.darkEnabled(ctx)
                ? android.R.style.Theme_Material_Dialog
                : android.R.style.Theme_Material_Light_Dialog;
        return new android.app.AlertDialog.Builder(
                new android.view.ContextThemeWrapper(ctx, style));
    }

    /** Small compact button — the only button style in the app.
     *  6.1.0: small shape + small font everywhere (user order:
     *  "وشكل وخط صغير ليس كبير"). 6.1.4: 10sp, tight padding —
     *  ALL buttons in the app must be small, not big and not wide. */
    public static Button pillButton(Context ctx, String text, int bg, int fg) {
        Button b = new Button(ctx);
        b.setText(text);
        b.setTextSize(BTN_SP);
        b.setTextColor(fg);
        b.setBackground(pressableBg(ctx, bg));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(ctx, BTN_PAD_H), dp(ctx, BTN_PAD_V), dp(ctx, BTN_PAD_H), dp(ctx, BTN_PAD_V));
        return b;
    }

    /** Small drawn icon (see Icons) as a bounded drawable. */
    public static Drawable icon(Context ctx, String kind, int color,
                                int sizeDp) {
        return Icons.drawable(ctx, kind, color, sizeDp);
    }

    /** Real brand icon PNG (ic_float_facebook/whatsapp/instagram/gmail)
     *  as a bounded drawable, or null when not bundled. */
    public static Drawable brandIcon(Context ctx, String name, int sizeDp) {
        int res = ctx.getResources().getIdentifier(
                name, "drawable", ctx.getPackageName());
        if (res == 0) return null;
        Drawable d = ctx.getResources().getDrawable(res);
        int s = dp(ctx, sizeDp);
        d.setBounds(0, 0, s, s);
        return d;
    }

    /** Put a small drawn icon at the left of a button's label. */
    public static void setIcon(Button b, Context ctx, String kind,
                               int color) {
        setIcon(b, ctx, kind, color, ICON_DP);
    }

    public static void setIcon(Button b, Context ctx, String kind,
                               int color, int sizeDp) {
        // 6.1.22: a caller passing the theme INK means "default icon
        // color" — every such icon gets its own REAL color instead
        // of a monochrome glyph. Pure white (blue/selected buttons)
        // and explicit colors (e.g. red delete) pass through.
        // 6.1.24: also map the old float-window ink 0xFF111827, so a
        // hardcoded near-black ink can never silently produce a
        // monochrome icon again (that exact bug hid the float
        // tools-row colors until the emulator screenshot caught it).
        int c = color;
        if (color == INK || color == Theme.DARK_INK
                || color == 0xFF111827) {
            c = Icons.realColor(kind);
        }
        Drawable d = Icons.drawable(ctx, kind, c, sizeDp);
        b.setCompoundDrawables(d, null, null, null);
        b.setCompoundDrawablePadding(dp(ctx, 4));
    }

    /** Put a real brand icon at the left of a button's label. */
    public static void setBrandIcon(Button b, Context ctx, String name) {
        setBrandIcon(b, ctx, name, ICON_DP);
    }

    public static void setBrandIcon(Button b, Context ctx, String name,
                                    int sizeDp) {
        Drawable d = brandIcon(ctx, name, sizeDp);
        if (d != null) {
            b.setCompoundDrawables(d, null, null, null);
            b.setCompoundDrawablePadding(dp(ctx, 4));
        }
    }

    /** Pill button with a small drawn icon — the standard button
     *  everywhere now: no text-only buttons left in the app. */
    public static Button iconButton(Context ctx, String text, int bg,
                                    int fg, String kind, int iconColor) {
        Button b = pillButton(ctx, text, bg, fg);
        setIcon(b, ctx, kind, iconColor);
        return b;
    }

    /** Pill button with a real brand icon. */
    public static Button brandButton(Context ctx, String text, int bg,
                                     int fg, String brandName) {
        Button b = pillButton(ctx, text, bg, fg);
        setBrandIcon(b, ctx, brandName);
        return b;
    }

    /** 6.1.23 — brand button for the tidy 2-column grids: medium
     *  real brand icon + label, flat (no card), equal height. */
    public static Button gridBrandButton(Context ctx, String text,
                                         String brandName) {
        Button b = pillButton(ctx, text, 0, Theme.ink(ctx));
        setBrandIcon(b, ctx, brandName, GRID_ICON_DP);
        b.setMinHeight(dp(ctx, GRID_BTN_MIN_H_DP));
        return b;
    }

    /** 6.1.23 — grid button with a drawn (non-brand) icon at medium size. */
    public static Button gridIconButton(Context ctx, String text,
                                        String kind, int iconColor) {
        Button b = pillButton(ctx, text, 0, Theme.ink(ctx));
        setIcon(b, ctx, kind, iconColor, GRID_ICON_DP);
        b.setMinHeight(dp(ctx, GRID_BTN_MIN_H_DP));
        return b;
    }

    /** 6.1.23 — section title with generous top padding, so the
     *  floating Facebook bubble can never cover it. */
    public static TextView sectionTitle(Context ctx, String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(SECTION_SP);
        t.setTextColor(Theme.ink(ctx));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, dp(ctx, 20), 0, dp(ctx, 6));
        return t;
    }

    /** 6.1.23 — a row inside a 2-column grid: 8dp gap above the row. */
    public static LinearLayout gridRow(Context ctx) {
        LinearLayout r = row(ctx);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = dp(ctx, 8);
        r.setLayoutParams(lp);
        return r;
    }

    public static TextView title(Context ctx, String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(TITLE_SP);
        t.setTextColor(Theme.ink(ctx));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    public static TextView label(Context ctx, String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(11);
        t.setTextColor(Theme.gray(ctx));
        return t;
    }

    public static TextView body(Context ctx, String text) {
        TextView t = new TextView(ctx);
        t.setText(text);
        t.setTextSize(BODY_SP);
        t.setTextColor(Theme.ink(ctx));
        return t;
    }

    /** Root layout for a tool screen: vertical, theme bg, 16/8 padding. */
    public static LinearLayout screen(Context ctx) {
        LinearLayout root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Theme.bg(ctx));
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

    /** 6.1.4: a button that must NOT stretch full-width — small,
     *  wrap-content, centered. Use for every standalone action button
     *  (Back, Save, Refresh, ...): no big wide buttons anywhere. */
    public static void smallCenter(View v, Context ctx) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.gravity = android.view.Gravity.CENTER_HORIZONTAL;
        lp.setMargins(0, dp(ctx, 6), 0, 0);
        v.setLayoutParams(lp);
    }

    public static void toast(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_SHORT).show();
    }

    public static void toastLong(Context ctx, String msg) {
        Toast.makeText(ctx, msg, Toast.LENGTH_LONG).show();
    }

    public static void copyText(Context ctx, String text, String doneMsg) {
        if (text == null || text.length() == 0) {
            toast(ctx, Lang.t("Nothing to copy"));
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
            toast(ctx, Lang.t("Copy failed"));
        }
    }
}
