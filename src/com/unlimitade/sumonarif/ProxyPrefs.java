package com.unlimitade.sumonarif;

import android.content.Context;
import java.net.Authenticator;
import java.net.InetSocketAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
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
    public static final String KEY_TYPE = "proxy_type";
    public static final String TYPE_HTTP = "http";
    public static final String TYPE_SOCKS5 = "socks5";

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

    /** "http" (default) or "socks5" — the user supplies his own
     *  proxy; the app never fetches or bundles free proxies. */
    public static String type(Context ctx) {
        String t = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_TYPE, TYPE_HTTP);
        return TYPE_SOCKS5.equals(t) ? TYPE_SOCKS5 : TYPE_HTTP;
    }

    public static String pass(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_PASS, "");
    }

    /** Apply the saved proxy to an ApiClient, or clear it if disabled. */
    public static void applyTo(ApiClient api, Context ctx) {
        if (api == null) return;
        if (enabled(ctx)) {
            api.setProxy(host(ctx), port(ctx), user(ctx), pass(ctx),
                    type(ctx));
        } else {
            api.setProxy("", 0, "", "");
        }
    }

    /** 6.1.22 — AUTOMATIC proxy: once he saves his own proxy in
     *  Settings, every WebView (Facebook tab, floating windows)
     *  uses it too — no manual step per window, no re-typing.
     *  HTTP only: WebView cannot use SOCKS5 through system
     *  properties, so a SOCKS5 proxy stays API-only. MUST be called
     *  BEFORE the first WebView is created in the process
     *  (MainActivity.onCreate first lines, FloatingService.onCreate)
     *  — a WebView created before this keeps the old route until
     *  the app restarts. Clearing removes the properties. */
    public static void applyToWebView(Context ctx) {
        if (enabled(ctx) && TYPE_HTTP.equals(type(ctx))) {
            System.setProperty("http.proxyHost", host(ctx));
            System.setProperty("http.proxyPort", String.valueOf(port(ctx)));
            System.setProperty("https.proxyHost", host(ctx));
            System.setProperty("https.proxyPort", String.valueOf(port(ctx)));
            if (user(ctx).length() > 0) {
                final String u = user(ctx);
                final String pw = pass(ctx);
                Authenticator.setDefault(new Authenticator() {
                    @Override
                    protected PasswordAuthentication getPasswordAuthentication() {
                        return new PasswordAuthentication(u, pw.toCharArray());
                    }
                });
            }
        } else {
            System.clearProperty("http.proxyHost");
            System.clearProperty("http.proxyPort");
            System.clearProperty("https.proxyHost");
            System.clearProperty("https.proxyPort");
        }
    }

    /** The configured Proxy (HTTP or SOCKS5) for raw connections
     *  (AccountCheck, the IP check) — Proxy.NO_PROXY when disabled.
     *  Sets the Authenticator when a username/password is saved, which
     *  the JVM also uses for SOCKS5 auth. */
    public static Proxy proxy(Context ctx) {
        if (!enabled(ctx)) return Proxy.NO_PROXY;
        String u = user(ctx);
        if (u.length() > 0) {
            final String fu = u;
            final String fp = pass(ctx);
            Authenticator.setDefault(new Authenticator() {
                @Override
                protected PasswordAuthentication
                        getPasswordAuthentication() {
                    return new PasswordAuthentication(
                            fu, fp.toCharArray());
                }
            });
        }
        Proxy.Type t = TYPE_SOCKS5.equals(type(ctx))
                ? Proxy.Type.SOCKS : Proxy.Type.HTTP;
        return new Proxy(t, new InetSocketAddress(host(ctx), port(ctx)));
    }

    public static void save(Context ctx, boolean en, String h, int p,
                            String u, String pw) {
        save(ctx, en, h, p, u, pw, TYPE_HTTP);
    }

    public static void save(Context ctx, boolean en, String h, int p,
                            String u, String pw, String type) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putBoolean(KEY_ENABLED, en)
                .putString(KEY_HOST, h == null ? "" : h.trim())
                .putInt(KEY_PORT, p)
                .putString(KEY_USER, u == null ? "" : u)
                .putString(KEY_PASS, pw == null ? "" : pw)
                .putString(KEY_TYPE,
                        TYPE_SOCKS5.equals(type) ? TYPE_SOCKS5 : TYPE_HTTP)
                .apply();
    }

    /** 6.1.23: save ONLY the proxy type (HTTP/SOCKS5) — the pill
     *  choice must survive leaving Settings without pressing Save. */
    public static void saveType(Context ctx, String type) {
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                .putString(KEY_TYPE,
                        TYPE_SOCKS5.equals(type) ? TYPE_SOCKS5 : TYPE_HTTP)
                .apply();
    }
}
