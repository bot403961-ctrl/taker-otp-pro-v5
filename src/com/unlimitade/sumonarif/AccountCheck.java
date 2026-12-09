package com.unlimitade.sumonarif;

import android.content.Context;
import java.io.InputStream;
import java.net.Proxy;
import java.net.HttpURLConnection;
import java.net.URL;

/**
 * Account-existence checks for the Check window (6.1.3).
 *
 * 6.1.4 NOTE: CheckActivity no longer calls the fetch methods below —
 * it checks on the SITE itself in a visible WebView (wa.me for
 * WhatsApp, the find-account page for Facebook). They are kept here
 * as documented reference for what the VM verification found, and for
 * normalize() + the YES/NO/UNKNOWN constants, which CheckActivity
 * still uses.
 *
 * HONESTY — verified from the VM on 2026-12-09, before this code was
 * written. Only REAL checks; a service that cannot be checked honestly
 * returns UNKNOWN and the UI says "لا يمكن التحقق" (Cannot check).
 * NEVER a guessed YES/NO.
 *
 * WhatsApp: https://api.whatsapp.com/send?phone=X returns BYTE-IDENTICAL
 * HTML for a known-registered number, a known-unregistered number and a
 * malformed number (desktop and mobile UA alike); the wa.me redirect is
 * identical too. There is NO server-side validity signal — validity is
 * only decided client-side after a logged-in WhatsApp Web session. So
 * this checker fetches the page and looks for a "not on WhatsApp" marker;
 * finding none it returns UNKNOWN (the fetch is real and proves the
 * number is well-formed and the service reachable, but it cannot decide
 * registration). If WhatsApp ever starts showing a real signal, the
 * markers below will pick it up.
 *
 * Facebook: /login/identify/ loads (200 with browser headers) but it is
 * a Comet/Bloks JS app — a plain form POST is rejected (400) and the
 * ?email=<number> GET parameter does NOT run a search (the page is the
 * same empty form for a registered and an unregistered number; the size
 * difference is only tokens/nonces). mbasic is deprecated (400). So this
 * checker fetches the page and looks for a real result marker; finding
 * none it returns UNKNOWN.
 *
 * Instagram: NO side-effect-free public lookup exists. The password-
 * reset flow SENDS a reset code (forbidden: never request codes for
 * accounts linked to recycled numbers) and a login probe with a wrong
 * password is an auth attempt against someone else's account (refused).
 * So Instagram always returns UNKNOWN — never faked.
 *
 * All checks are plain public-page GETs: no login, no password, no
 * code, no account access, no side effects.
 */
public final class AccountCheck {

    public static final int UNKNOWN = 0;   // cannot check honestly
    public static final int YES = 1;       // account exists
    public static final int NO = 2;        // no account
    public static final int CHECKING = 3;  // in progress (UI only)

    private static final int TIMEOUT_MS = 5000;

    private AccountCheck() {}

    /** Normalizes a raw number to digits-only (international, no '+').
     *  Returns "" when the number is too short to be real (< 7 digits). */
    public static String normalize(String raw) {
        if (raw == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < raw.length(); i++) {
            char c = raw.charAt(i);
            if (c >= '0' && c <= '9') sb.append(c);
        }
        String d = sb.toString();
        // A leading "00" is the international prefix — drop it.
        if (d.startsWith("00") && d.length() > 7) d = d.substring(2);
        return d.length() >= 7 ? d : "";
    }

    /** WhatsApp registration lookup — see the class comment.
     *  Runs through the user's configured proxy when one is set. */
    public static int checkWhatsApp(Context ctx, String digits) {
        String page = fetch(ctx,
                "https://api.whatsapp.com/send?phone=" + digits);
        if (page == null) return UNKNOWN;
        String low = page.toLowerCase();
        if (low.contains("isn't on whatsapp")
                || low.contains("is not on whatsapp")
                || low.contains("not on whatsapp")
                || low.contains("phone number is invalid")
                || low.contains("invalid phone number")
                || low.contains("غير موجود على واتساب")) {
            return NO;
        }
        return UNKNOWN;
    }

    /** Facebook account lookup — see the class comment.
     *  Runs through the user's configured proxy when one is set. */
    public static int checkFacebook(Context ctx, String digits) {
        String page = fetch(ctx,
                "https://www.facebook.com/login/identify/?email=" + digits);
        if (page == null) return UNKNOWN;
        String low = page.toLowerCase();
        if (low.contains("is this your account")
                || low.contains("select your account")
                || low.contains("we found your account")
                || low.contains("we found 1 account")
                || low.contains("this is your account")) {
            return YES;
        }
        if (low.contains("no search results")
                || low.contains("we couldn't find")
                || low.contains("couldn't find your account")
                || low.contains("didn't find")
                || low.contains("no results found")
                || low.contains("لا توجد نتائج")) {
            return NO;
        }
        return UNKNOWN;
    }

    /** Instagram — no side-effect-free public lookup exists. */
    public static int checkInstagram(String digits) {
        return UNKNOWN;
    }

    /** Plain GET of a public page, first ~200 KB, or null on any error.
     *  Uses the user's configured proxy (HTTP or SOCKS5) when set. */
    private static String fetch(Context ctx, String urlStr) {
        HttpURLConnection c = null;
        try {
            URL u = new URL(urlStr);
            Proxy px = ctx == null ? Proxy.NO_PROXY : ProxyPrefs.proxy(ctx);
            c = (HttpURLConnection) u.openConnection(px);
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent",
                    "Mozilla/5.0 (Linux; Android 13; Pixel 6) "
                    + "AppleWebKit/537.36 (KHTML, like Gecko) "
                    + "Chrome/120.0.0.0 Mobile Safari/537.36");
            c.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            c.connect();
            int code = c.getResponseCode();
            if (code < 200 || code >= 400) return null;
            InputStream in = c.getInputStream();
            byte[] buf = new byte[204800];
            int total = 0;
            int n;
            while (total < buf.length
                    && (n = in.read(buf, total, buf.length - total)) > 0) {
                total += n;
            }
            in.close();
            return new String(buf, 0, total, "UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
