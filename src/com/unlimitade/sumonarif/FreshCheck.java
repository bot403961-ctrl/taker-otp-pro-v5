package com.unlimitade.sumonarif;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Fresh/used number check (6.1.4, user order 2026-12-10 ~00:42 CAT):
 * when a number is gotten, the app AUTOMATICALLY checks whether it
 * is fresh (never used — no accounts linked) or used (accounts
 * already linked), using the SAME three separate checks CheckActivity
 * already runs (WhatsApp via wa.me, Facebook via its find-account
 * page, Instagram via message-text detection). The result shows on
 * the number card: fresh / used / cannot verify.
 *
 * The site-check code here mirrors CheckActivity.checkWhatsApp /
 * checkFacebook / classify on purpose: CheckActivity stays untouched
 * (it is already verified), and this class is the one MainActivity
 * calls. If the markers ever change, update BOTH places.
 *
 * VERDICT RULES — never a guessed verdict:
 *   - any service says YES (an account exists) → USED.
 *   - ALL THREE services say NO (no account) → FRESH.
 *   - anything else → UNKNOWN ("cannot verify").
 *
 * HONEST LIMIT (verified live 2026-12-10 ~00:25 CAT): wa.me shows
 * the SAME page for a real WhatsApp number, a likely-not number and
 * an invalid number — no validity signal at all — so WhatsApp can
 * only ever return UNKNOWN here. Facebook find-account answers HTTP
 * 400 / 302, so it almost always returns UNKNOWN too — EXCEPT the
 * session search added 2026-12-10 ~00:54 CAT (see
 * checkFacebookSessionSearch): with HIS OWN logged-in Facebook
 * session, a found profile in m.facebook.com search is a real YES.
 * That path is UNVERIFIED on a real phone (markers could not be
 * tested without his session cookies, which are never extracted)
 * and can only return YES or UNKNOWN, never NO. Instagram has NO
 * direct phone check. That means the honest result for most numbers
 * is "cannot verify" — and that is what shows. FRESH is only ever
 * shown when every service definitively says NO; USED only when a
 * service definitively says YES. Nothing is faked.
 *
 * Instagram, precisely: only the LIVE signal counts here (a message
 * the user already received on THIS number mentions Instagram —
 * that number was used for Instagram). The RANGE signal (Instagram
 * codes seen arriving on this number's range) is deliberately NOT
 * used: a range property is not a verdict about this one number.
 *
 * Runs on background threads; the callback is posted to the main
 * thread. One check per gotten number, ~3.5s worst case; no
 * auto-copy, no toast — only the card label changes.
 */
public final class FreshCheck {

    public static final int FRESH = 0;
    public static final int USED = 1;
    public static final int UNKNOWN = 2;

    public interface Callback {
        void onResult(int verdict);
    }

    private FreshCheck() {}

    /** Check one number. Callback runs on the main thread. */
    public static void check(final Context ctx, final String digits,
                             final Callback cb) {
        final Handler main = new Handler(Looper.getMainLooper());
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int[] wa = new int[]{AccountCheck.UNKNOWN};
                final int[] fb = new int[]{AccountCheck.UNKNOWN};
                final CountDownLatch done = new CountDownLatch(2);
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        wa[0] = checkWhatsApp(digits);
                        done.countDown();
                    }
                }).start();
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        fb[0] = checkFacebook(digits);
                        done.countDown();
                    }
                }).start();
                int ig = checkInstagramLive(ctx, digits);
                try {
                    done.await(30, TimeUnit.SECONDS);
                } catch (InterruptedException ignored) {
                }
                final int verdict;
                if (wa[0] == AccountCheck.YES
                        || fb[0] == AccountCheck.YES
                        || ig == AccountCheck.YES) {
                    verdict = USED;
                } else if (wa[0] == AccountCheck.NO
                        && fb[0] == AccountCheck.NO
                        && ig == AccountCheck.NO) {
                    verdict = FRESH;
                } else {
                    verdict = UNKNOWN;
                }
                main.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResult(verdict);
                    }
                });
            }
        }).start();
    }

    /** WhatsApp alone — one background GET to wa.me. YES/NO only
     *  from a real marker; anything else is UNKNOWN. Live test
     *  2026-12-10: wa.me shows the same page for every number, so
     *  this returns UNKNOWN in practice — never a false YES. */
    private static int checkWhatsApp(String digits) {
        try {
            ApiClient.Result r = new ApiClient()
                    .publicGet("https://wa.me/" + digits);
            if (r.code >= 400 || r.body == null) {
                return AccountCheck.UNKNOWN;
            }
            return classify("whatsapp",
                    stripTags(r.body).toLowerCase(java.util.Locale.US));
        } catch (Exception e) {
            return AccountCheck.UNKNOWN;
        }
    }

    /** Facebook alone — one background GET to the find-account page,
     *  then (only when that says UNKNOWN) a search with HIS OWN
     *  logged-in Facebook session (see
     *  checkFacebookSessionSearch). HTTP 400 / 302 (blocked) is
     *  UNKNOWN, never guessed. */
    private static int checkFacebook(String digits) {
        try {
            ApiClient.Result r = new ApiClient().publicGet(
                    "https://www.facebook.com/login/identify/?email="
                    + digits);
            if (r.code < 400 && r.body != null) {
                int res = classify("facebook",
                        stripTags(r.body)
                                .toLowerCase(java.util.Locale.US));
                if (res != AccountCheck.UNKNOWN) return res;
            }
            return checkFacebookSessionSearch(digits);
        } catch (Exception e) {
            return AccountCheck.UNKNOWN;
        }
    }

    /** Facebook search with HIS OWN logged-in session — mirror of
     *  CheckActivity.checkFacebookSessionSearch (same rules, same
     *  markers; update BOTH places if they ever change). UNVERIFIED
     *  on a real phone; can only return YES or UNKNOWN, never NO:
     *  YES only when a profile link is present AND no no-result /
     *  suggestion / login / checkpoint text is present. Anything
     *  else is UNKNOWN — lookup by phone is privacy-gated, so not
     *  found does NOT mean no account. */
    private static int checkFacebookSessionSearch(String digits) {
        try {
            android.webkit.CookieManager cm =
                    android.webkit.CookieManager.getInstance();
            String cookies = null;
            try {
                cookies = cm.getCookie("https://m.facebook.com");
                if (cookies == null || !cookies.contains("c_user=")) {
                    cookies = cm.getCookie("https://www.facebook.com");
                }
            } catch (Exception ignored) {
            }
            if (cookies == null || !cookies.contains("c_user=")) {
                return AccountCheck.UNKNOWN; // not logged in
            }
            java.net.HttpURLConnection c = null;
            String html;
            try {
                java.net.URL url = new java.net.URL(
                        "https://m.facebook.com/search/people/?q="
                        + digits);
                c = (java.net.HttpURLConnection) url.openConnection();
                c.setConnectTimeout(15000);
                c.setReadTimeout(15000);
                c.setRequestMethod("GET");
                c.setRequestProperty("User-Agent",
                        "Mozilla/5.0 (Linux; Android 15; HONOR X5c Plus) "
                        + "AppleWebKit/537.36 (KHTML, like Gecko) "
                        + "Chrome/126.0.0.0 Mobile Safari/537.36");
                c.setRequestProperty("Accept-Language",
                        "en-US,en;q=0.9");
                c.setRequestProperty("Cookie", cookies);
                if (c.getResponseCode() != 200) {
                    return AccountCheck.UNKNOWN;
                }
                java.io.BufferedReader r = new java.io.BufferedReader(
                        new java.io.InputStreamReader(
                                c.getInputStream(), "UTF-8"));
                StringBuilder sb = new StringBuilder();
                char[] buf = new char[8192];
                int n;
                while ((n = r.read(buf)) > 0
                        && sb.length() < 1024 * 1024) {
                    sb.append(buf, 0, n);
                }
                r.close();
                html = sb.toString();
            } finally {
                if (c != null) c.disconnect();
            }
            if (html == null || html.length() == 0) {
                return AccountCheck.UNKNOWN;
            }
            String low = stripTags(html)
                    .toLowerCase(java.util.Locale.US);
            String[] guard = {"captcha", "checkpoint",
                    "confirm your identity", "verify your identity",
                    "verify it's you", "log into facebook",
                    "log in to continue", "create new account",
                    "people you may know", "suggested for you",
                    "suggested people", "no results",
                    "couldn't find", "didn't find",
                    "no people found", "no one found",
                    "أشخاص قد تعرفهم", "لا توجد نتائج",
                    "لم نعثر", "مقترحات"};
            for (String g : guard) {
                if (low.contains(g)) return AccountCheck.UNKNOWN;
            }
            String rawLow = html.toLowerCase(java.util.Locale.US);
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                    "profile\\.php\\?id=\\d{5,}")
                    .matcher(rawLow);
            if (m.find()) return AccountCheck.YES;
            if (rawLow.contains("fref=search")) {
                return AccountCheck.YES;
            }
            return AccountCheck.UNKNOWN;
        } catch (Exception e) {
            return AccountCheck.UNKNOWN;
        }
    }

    /** Instagram alone — LIVE signal only, and only for a number he
     *  HOLDS (proven by an entry in his OTP history): the official
     *  check-otp API is asked and the FULL message text inspected
     *  for "instagram". A message mentioning Instagram on this
     *  number means it was used for Instagram → YES. No message /
     *  no mention → UNKNOWN (never NO from absence alone, and the
     *  range signal is NOT used — see the class comment). */
    private static int checkInstagramLive(Context ctx, String digits) {
        if (ctx == null || !KeyVault.hasKey()) {
            return AccountCheck.UNKNOWN;
        }
        boolean held = false;
        try {
            for (OtpHistoryStore.Entry e : OtpHistoryStore.list(ctx)) {
                if (digits.equals(e.number)) {
                    held = true;
                    break;
                }
            }
        } catch (Exception ignored) {
        }
        if (!held) return AccountCheck.UNKNOWN;
        try {
            String body = "{\"number\":\"" + digits + "\"}";
            ApiClient.Result r = new ApiClient().takerPost(
                    "/api/numbers/check-otp", body, true);
            if (r.code != 200 || r.body == null) {
                return AccountCheck.UNKNOWN;
            }
            String message = new org.json.JSONObject(r.body)
                    .optString("message", "");
            if (message.toLowerCase(java.util.Locale.US)
                    .contains("instagram")) {
                return AccountCheck.YES;
            }
        } catch (Exception ignored) {
        }
        return AccountCheck.UNKNOWN;
    }

    private static String stripTags(String html) {
        if (html == null) return "";
        String t = html.replaceAll("(?s)<script.*?</script>", " ")
                .replaceAll("(?s)<style.*?</style>", " ")
                .replaceAll("<[^>]+>", " ");
        t = t.replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&nbsp;", " ");
        return t.replaceAll("\\s+", " ").trim();
    }

    /** YES/NO only from markers the site itself shows. CAPTCHA /
     *  checkpoint, an empty page, or no marker is UNKNOWN. */
    private static int classify(String service, String low) {
        if (low.contains("captcha")
                || low.contains("checkpoint")
                || low.contains("confirm your identity")
                || low.contains("verify your identity")
                || low.contains("verify it's you")) {
            return AccountCheck.UNKNOWN;
        }
        if ("whatsapp".equals(service)) {
            if (low.contains("isn't on whatsapp")
                    || low.contains("is not on whatsapp")
                    || low.contains("not on whatsapp")
                    || low.contains("phone number is invalid")
                    || low.contains("invalid phone number")
                    || low.contains("غير موجود على واتساب")) {
                return AccountCheck.NO;
            }
            return AccountCheck.UNKNOWN;
        }
        if (low.contains("is this your account")
                || low.contains("we found your account")
                || low.contains("we found 1 account")
                || low.contains("select your account")
                || low.contains("this is your account")) {
            return AccountCheck.YES;
        }
        if (low.contains("no search results")
                || low.contains("we couldn't find")
                || low.contains("couldn't find your account")
                || low.contains("didn't find")
                || low.contains("no results found")
                || low.contains("لا توجد نتائج")) {
            return AccountCheck.NO;
        }
        return AccountCheck.UNKNOWN;
    }
}
