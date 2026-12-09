package com.unlimitade.sumonarif;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.webkit.CookieManager;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * (18) Facebook token generation (6.1.4, user order 2026-12-10
 * ~00:40 CAT): generates a Facebook access token from HIS OWN
 * logged-in Facebook session inside the app and shows it for him to
 * copy.
 *
 * HOW IT WORKS (real, no fake token): a logged-in Facebook page
 * embeds the session's access token ("EAA…") in its HTML. This
 * fetches the Facebook homepage with HIS OWN session cookies (the
 * same cookies the in-app WebView and the floating window already
 * hold — c_user/xs), on a background thread, and reads the longest
 * EAA… token out of the page. www.facebook.com is tried first,
 * m.facebook.com second. If the page carries no token, it says so
 * plainly — a token is never invented.
 *
 * SAFETY — the token is his own, for his own account:
 *   - NEVER sent anywhere: the only network call is the GET to
 *     facebook.com itself, with his own cookies (the same request
 *     the WebView makes when he opens Facebook).
 *   - NEVER stored: the token lives only in memory in the calling
 *     Activity (FbToolsActivity clears it in onPause). No prefs,
 *     no file, no log line ever holds it.
 *   - NEVER used to act on his account: this class only READS the
 *     token out of the page. No Graph API call, no post, no like,
 *     nothing — unless he explicitly instructs otherwise.
 *   - The UI must show the warning with it: the token is like a
 *     password — anyone who has it can act as his account, never
 *     share it.
 *
 * Result is posted back on the main thread: onResult(token, null)
 * on success; onResult(null, error) on failure, where error is one
 * of "not_logged_in" (no Facebook session cookies), "not_found"
 * (the page carried no token) or "failed: <cause>".
 */
public final class FbToken {

    public interface Result {
        void onResult(String tokenOrNull, String errorOrNull);
    }

    private static final Pattern TOKEN_RE =
            Pattern.compile("EAA[A-Za-z0-9]{20,}");
    private static final int MIN_TOKEN_LEN = 40;
    private static final int MAX_READ_CHARS = 2 * 1024 * 1024;
    private static final int TIMEOUT_MS = 15000;
    private static final String UA = "Mozilla/5.0 (X11; Linux x86_64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0.0.0 Safari/537.36";

    private FbToken() {}

    /** Fetch the token from his own session. Main-thread callback. */
    public static void generate(final Context ctx, final Result cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                String token = null;
                String error = null;
                try {
                    if (!hasFbSession(ctx)) {
                        error = "not_logged_in";
                    } else {
                        token = fetchFrom("https://www.facebook.com/", ctx);
                        if (token == null) {
                            token = fetchFrom("https://m.facebook.com/", ctx);
                        }
                        if (token == null) error = "not_found";
                    }
                } catch (Exception e) {
                    error = "failed: " + e.getClass().getSimpleName();
                }
                final String t = token;
                final String e = error;
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResult(t, e);
                    }
                });
            }
        }).start();
    }

    /** True when his Facebook session cookies are present (logged in). */
    private static boolean hasFbSession(Context ctx) {
        try {
            CookieManager cm = CookieManager.getInstance();
            String c = cm.getCookie("https://www.facebook.com");
            if (c == null) c = cm.getCookie("https://m.facebook.com");
            return c != null && c.contains("c_user=");
        } catch (Exception e) {
            return false;
        }
    }

    /** GET the page with his session cookies, return the longest EAA
     *  token found in the HTML (or null). One host only. */
    private static String fetchFrom(String urlStr, Context ctx)
            throws Exception {
        HttpURLConnection c = null;
        try {
            URL url = new URL(urlStr);
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept-Language", "en-US,en;q=0.9");
            CookieManager cm = CookieManager.getInstance();
            String cookies = cm.getCookie(urlStr);
            if (cookies != null && cookies.length() > 0) {
                c.setRequestProperty("Cookie", cookies);
            }
            if (c.getResponseCode() != 200) return null;
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(c.getInputStream(), "UTF-8"));
            StringBuilder sb = new StringBuilder();
            char[] buf = new char[8192];
            int n;
            while ((n = r.read(buf)) > 0
                    && sb.length() < MAX_READ_CHARS) {
                sb.append(buf, 0, n);
            }
            r.close();
            return longestToken(sb.toString());
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /** The longest EAA… match (real user tokens are ~200 chars);
     *  short fragments are not a token. Null when nothing qualifies. */
    private static String longestToken(String html) {
        Matcher m = TOKEN_RE.matcher(html);
        String best = null;
        while (m.find()) {
            String t = m.group();
            if (t.length() >= MIN_TOKEN_LEN
                    && (best == null || t.length() > best.length())) {
                best = t;
            }
        }
        return best;
    }
}
