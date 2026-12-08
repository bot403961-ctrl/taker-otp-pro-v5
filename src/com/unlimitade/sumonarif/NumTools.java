package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * Group 1 static helpers for TAKER OTP Pro 6.1.0.
 *
 * Small SharedPreferences reads/writes used by the MainActivity
 * integration specs, so those insertions stay one-liners. All state
 * lives in the single prefs file "taker_tools_num". Nothing here
 * touches slots, the network, or any MainActivity-private logic.
 */
public final class NumTools {

    public static final String PREFS = "taker_tools_num";

    private static final String KEY_CONSOLE_PREFIX = "console_prefix";
    private static final String KEY_AUTO_NUM = "auto_num";

    private NumTools() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** (21) Auto Num opt-in. OFF by default — the user must turn it on. */
    public static boolean autoNumOn(Context ctx) {
        if (ctx == null) return false;
        return prefs(ctx).getBoolean(KEY_AUTO_NUM, false);
    }

    public static void setAutoNum(Context ctx, boolean on) {
        if (ctx == null) return;
        prefs(ctx).edit().putBoolean(KEY_AUTO_NUM, on).apply();
    }

    /** (28/29) Range prefix picked in the console (tap a range or type
     *  one in). Empty means "no console choice — use chip / strongest". */
    public static String consolePrefix(Context ctx) {
        if (ctx == null) return "";
        String p = prefs(ctx).getString(KEY_CONSOLE_PREFIX, "");
        return p == null ? "" : p;
    }

    public static void setConsolePrefix(Context ctx, String prefix) {
        if (ctx == null) return;
        if (prefix == null) prefix = "";
        prefs(ctx).edit().putString(KEY_CONSOLE_PREFIX, prefix).apply();
    }

    /** (32) Per-tab saved name / password, keyed by slot index. */
    public static String getSlotName(Context ctx, int slot) {
        if (ctx == null) return "";
        String v = prefs(ctx).getString("slot_name_" + slot, "");
        return v == null ? "" : v;
    }

    public static void setSlotName(Context ctx, int slot, String name) {
        if (ctx == null) return;
        if (name == null) name = "";
        prefs(ctx).edit().putString("slot_name_" + slot, name).apply();
    }

    public static String getSlotPass(Context ctx, int slot) {
        if (ctx == null) return "";
        String v = prefs(ctx).getString("slot_pass_" + slot, "");
        return v == null ? "" : v;
    }

    public static void setSlotPass(Context ctx, int slot, String pass) {
        if (ctx == null) return;
        if (pass == null) pass = "";
        prefs(ctx).edit().putString("slot_pass_" + slot, pass).apply();
    }
}
