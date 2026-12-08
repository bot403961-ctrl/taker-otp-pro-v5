package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * (25) Proxy settings helper. Prefs in "taker_tools_settings":
 * proxy_enabled / proxy_host / proxy_port / proxy_user / proxy_pass.
 * applyTo() hands the values to ApiClient.setProxy (which already
 * exists); MainActivity calls it right after `api = new ApiClient()`.
 * Clearing = setProxy("", 0, "", "") so a disabled proxy never leaks
 * into later requests.
 */
public final class ProxyPrefs {

    public static final String PREFS = "taker_tools_settings";
    public static final String KEY_ENABLED = "proxy_enabled";
    public static final String KEY_HOST = "proxy_host";
    public static final String KEY_PORT = "proxy_port";
    public static final String KEY_USER = "proxy_user";
    public static final String KEY_PASS = "proxy_pass";

    private ProxyPrefs() {}

    public static boolean enabled(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        return p.getBoolean(KEY_ENABLED, false)
                && p.getString(KEY_HOST, "").trim().length() > 0
                && p.getInt(KEY_PORT, 0) > 0;
    }

    public static String host(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_HOST, "").trim();
    }

    public static int port(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getInt(KEY_PORT, 0);
    }

    public static String user(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_USER, "");
    }

    public static String pass(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_PASS, "");
    }

    /** Apply the saved proxy to an ApiClient, or clear it if disabled. */
    public static void applyTo(ApiClient api, Context ctx) {
        if (api == null) return;
        if (enabled(ctx)) {
            api.setProxy(host(ctx), port(ctx), user(ctx), pass(ctx));
        } else {
            api.setProxy("", 0, "", "");
        }
    }

    public static void save(Context ctx, boolean en, String h, int p,
                            String u, String pw) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, en)
                .putString(KEY_HOST, h == null ? "" : h.trim())
                .putInt(KEY_PORT, p)
                .putString(KEY_USER, u == null ? "" : u)
                .putString(KEY_PASS, pw == null ? "" : pw)
                .apply();
    }
}
