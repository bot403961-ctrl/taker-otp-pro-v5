package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * (9) Dark theme helper. Light values are exactly the ones MainActivity
 * uses today; dark values are a real dark palette (slate). Toggling
 * calls recreate() on the current Activity so the new palette applies.
 * Prefs live in "taker_tools_settings" (pref "dark_theme").
 */
public final class Theme {

    public static final String PREFS = "taker_tools_settings";
    private static final String KEY_DARK = "dark_theme";

    public static final int LIGHT_BG = 0xFFF8FAFC;
    public static final int LIGHT_INK = 0xFF0F172A;
    public static final int LIGHT_GRAY = 0xFF64748B;
    public static final int LIGHT_LINE = 0xFFE2E8F0;
    public static final int LIGHT_CHIP_OFF = 0xFFE2E8F0;
    public static final int LIGHT_CARD = 0xFFFFFFFF;

    public static final int DARK_BG = 0xFF0F172A;
    public static final int DARK_INK = 0xFFF1F5F9;
    public static final int DARK_GRAY = 0xFF94A3B8;
    public static final int DARK_LINE = 0xFF1E293B;
    public static final int DARK_CHIP_OFF = 0xFF1E293B;
    public static final int DARK_CARD = 0xFF1E293B;

    private Theme() {}

    public static boolean darkEnabled(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        return p.getBoolean(KEY_DARK, false);
    }

    public static void setDark(Context ctx, boolean dark) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putBoolean(KEY_DARK, dark).apply();
    }

    public static int bg(Context ctx) {
        return darkEnabled(ctx) ? DARK_BG : LIGHT_BG;
    }

    public static int ink(Context ctx) {
        return darkEnabled(ctx) ? DARK_INK : LIGHT_INK;
    }

    public static int gray(Context ctx) {
        return darkEnabled(ctx) ? DARK_GRAY : LIGHT_GRAY;
    }

    public static int line(Context ctx) {
        return darkEnabled(ctx) ? DARK_LINE : LIGHT_LINE;
    }

    public static int chipOff(Context ctx) {
        return darkEnabled(ctx) ? DARK_CHIP_OFF : LIGHT_CHIP_OFF;
    }

    public static int card(Context ctx) {
        return darkEnabled(ctx) ? DARK_CARD : LIGHT_CARD;
    }
}
