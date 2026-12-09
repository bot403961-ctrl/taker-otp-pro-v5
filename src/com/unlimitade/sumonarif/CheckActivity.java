package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Intent;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.provider.MediaStore;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Check window (6.1.3, redesigned 6.1.4) — "فحص": the user enters one
 * phone number, or picks a .txt file with numbers (one per line), and
 * the app checks whether each number has accounts on WhatsApp,
 * Instagram and Facebook, showing YES/NO per service as each check
 * finishes, with honest progress (checking… / done / cannot check).
 *
 * 6.1.4 — THREE SEPARATE CHECKS, EACH ITS OWN METHOD + RESULT
 * (ordered 2026-12-10 ~00:17 CAT — separate, so it actually works):
 *  1. WhatsApp ALONE — checkWhatsApp(): lightweight background GET
 *     to wa.me/<number> (no WebView, no full page load, no JS).
 *  2. Facebook ALONE — checkFacebook(): lightweight background GET
 *     to facebook.com/login/identify/?email=<number>.
 *  3. Instagram ALONE — checkInstagram(): message-text detection
 *     (there is NO direct Instagram phone check): the number's range
 *     is looked up in the app's known Instagram-capable ranges
 *     (marked when a live message on that range mentions Instagram),
 *     and for a number the user holds, the official check-otp API is
 *     asked and the FULL message text inspected for "instagram".
 *     If neither signal exists the result is honestly UNKNOWN —
 *     never a guessed YES/NO.
 *  WhatsApp + Facebook run in parallel for one number; Instagram is
 *  a local lookup (+ one API call only for a held number). One number
 *  at a time, 1s gap before the next — human speed, never bulk/rapid
 *  probing. Only RESULTS show, plus small real progress; results
 *  stream in as each service finishes.
 *
 *  SPEED, MEASURED 2026-12-10 (live requests from this VM):
 *  wa.me GET ~1.4–2.6s (real +966577176040: 2.55s; likely-not
 *  15551234567: 1.82s; invalid 123: 1.42s); Facebook find-account
 *  GET ~2.0s (HTTP 400 error page). Per number ≈ max(WA, FB) +
 *  1s gap ≈ 3.5s — versus the old visible-WebView flow at ~8–12s
 *  typical, ~60s worst case. Phone speed varies with his network.
 *
 *  LIVE TEST 2026-12-10 (real pages, real numbers): wa.me returns
 *  the SAME page for a real WhatsApp number (+966577176040), a
 *  likely-not number (15551234567) and an invalid number (123) —
 *  HTTP 200, identical text ("Chat on WhatsApp with <number>"), no
 *  validity signal in text or HTML. Facebook find-account returns
 *  HTTP 400 "Sorry, something went wrong" (www + m) or a 302 login
 *  redirect. So YES is impossible from wa.me and Facebook markers
 *  never appear — UNKNOWN ("cannot verify") is the honest result,
 *  not a bug in the flow. The tool still runs, shows real progress,
 *  and returns a result for every number without hanging.
 *
 *  INVESTIGATION 2026-12-10 ~00:54 CAT (live requests from this
 *  VM) — what else could give a real YES/NO for free:
 *   - wa.me / api.whatsapp.com: identical page for every number.
 *   - Facebook identify www/mbasic/recover: HTTP 400 (identical
 *     3676B) or 302 login for every number.
 *   - Graph API: needs an access token.
 *   - instagram.com/<number>/: generic shell (phone numbers are
 *     not usernames).
 *   - Instagram password-reset: would SEND a code to a stranger —
 *     never used.
 *   - ProWebLook free form: behind reCAPTCHA; its API needs a key.
 *   - Mossmoon free checker: 3 checks/day, turns data centers
 *     away, web form only.
 *   - wtsp.dev: 5 free/day, then a USDC wallet per check.
 *   - 2Chat: paid (account + key + linked WhatsApp number) — his
 *     cost decision; never created here.
 *  The ONE remaining free avenue is Facebook SEARCH with HIS OWN
 *  logged-in session (m.facebook.com/search/people/?q=<number>,
 *  route confirmed to exist — it 302s to login when anonymous):
 *  a found profile is a real YES; not found is UNKNOWN, because
 *  lookup by phone is privacy-gated and absence proves nothing.
 *  Implemented below as checkFacebookSessionSearch() — strict
 *  markers only, UNVERIFIED on a real phone (markers could not
 *  be tested from the VM without his session cookies, which are
 *  never extracted from anywhere). It can only return YES or
 *  UNKNOWN — never NO, never a guessed verdict. His phone test
 *  decides whether it ever fires; if the markers are wrong it
 *  simply stays UNKNOWN, it cannot invent a YES.
 *
 * Export: "حفظ النتائج" saves the results into SEPARATE plain .txt
 * files per service — فيسبوك.txt, واتساب.txt, انستغرام.txt — one number
 * per line, in Downloads/TAKER Vault/. A number with accounts on several
 * services goes into each matching file. Even a single-number check is
 * saved. New numbers are APPENDED without duplicating numbers already
 * in the file. The confirmation dialog shows how many numbers went into
 * each file and the exact path.
 *
 * File reading: only the file the user picks (ACTION_GET_CONTENT), never
 * anything else on the device.
 */
public class CheckActivity extends Activity {

    private static final String TAG = "TAKER_CHECK";
    private static final int REQ_PICK_FILE = 101;
    private static final int MAX_NUMBERS = 100;
    private static final int GREEN = 0xFF16A34A;
    private static final int RED = 0xFFB91C1C;

    private EditText input;
    private Button checkBtn;
    private Button pickBtn;
    private Button saveBtn;
    private TextView statusView;
    private LinearLayout resultsView;


    private volatile boolean running = false;
    private final List<Row> rows = new ArrayList<Row>();
    private final Map<String, Set<String>> yesByService =
            new LinkedHashMap<String, Set<String>>();

    private static class Row {
        String number;
        TextView wa;
        TextView ig;
        TextView fb;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = UiKit.screen(this);
        root.setBackgroundColor(Theme.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        root.addView(UiKit.title(this, Lang.get(this, "check_numbers")));
        root.addView(UiKit.label(this, Lang.get(this, "check_intro")));

        input = new EditText(this);
        input.setHint(Lang.get(this, "check_number_hint"));
        input.setInputType(InputType.TYPE_CLASS_PHONE);
        input.setTextColor(Theme.ink(this));
        input.setHintTextColor(Theme.gray(this));
        input.setTextSize(10);
        input.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                UiKit.dp(this, 10), UiKit.dp(this, 8));
        root.addView(input);

        LinearLayout btnRow = UiKit.row(this);
        btnRow.setGravity(Gravity.CENTER_HORIZONTAL);
        checkBtn = UiKit.pillButton(this, Lang.get(this, "check_start"),
                UiKit.BLUE, 0xFFFFFFFF);
        UiKit.setIcon(checkBtn, this, "search", 0xFFFFFFFF);
        checkBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkSingle();
            }
        });
        pickBtn = UiKit.pillButton(this, Lang.get(this, "check_pick_file"),
                Theme.chipOff(this), Theme.ink(this));
        UiKit.setIcon(pickBtn, this, "doc", Theme.ink(this));
        pickBtn.setBackground(UiKit.flatBg(this));
        pickBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickFile();
            }
        });
        btnRow.addView(checkBtn);
        btnRow.addView(pickBtn);
        root.addView(btnRow);
        root.addView(UiKit.label(this, Lang.get(this, "check_file_hint")));

        statusView = UiKit.body(this, Lang.get(this, "check_ready"));
        root.addView(statusView);

        resultsView = new LinearLayout(this);
        resultsView.setOrientation(LinearLayout.VERTICAL);
        root.addView(resultsView);

        saveBtn = UiKit.pillButton(this, Lang.get(this, "check_save"),
                UiKit.BLUE, 0xFFFFFFFF);
        UiKit.setIcon(saveBtn, this, "save", 0xFFFFFFFF);
        saveBtn.setEnabled(false);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveResults();
            }
        });
        LinearLayout saveRow = UiKit.row(this);
        saveRow.setGravity(Gravity.CENTER_HORIZONTAL);
        saveRow.addView(saveBtn);
        root.addView(saveRow);

        Button backBtn = UiKit.iconButton(this, Lang.get(this, "back"),
                Theme.chipOff(this), Theme.ink(this), "back", Theme.ink(this));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        UiKit.smallCenter(backBtn, this);
        root.addView(backBtn);
    }

    // ---------- single number ----------

    private void checkSingle() {
        String n = AccountCheck.normalize(input.getText().toString());
        if (n.length() == 0) {
            UiKit.toast(this, Lang.get(this, "check_invalid"));
            return;
        }
        List<String> one = new ArrayList<String>();
        one.add(n);
        runChecks(one);
    }

    // ---------- .txt file ----------

    private void pickFile() {
        Intent i = new Intent(Intent.ACTION_GET_CONTENT);
        i.setType("text/*");
        i.addCategory(Intent.CATEGORY_OPENABLE);
        try {
            startActivityForResult(
                    Intent.createChooser(i, Lang.get(this, "check_pick_file")),
                    REQ_PICK_FILE);
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "check_pick_failed"));
        }
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
            Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode != REQ_PICK_FILE || resultCode != RESULT_OK
                || data == null || data.getData() == null) {
            return;
        }
        List<String> numbers = readNumbersFile(data.getData());
        if (numbers.isEmpty()) {
            UiKit.toast(this, Lang.get(this, "check_empty_file"));
            return;
        }
        UiKit.toast(this, String.format(
                Lang.get(this, "check_loaded"), numbers.size()));
        runChecks(numbers);
    }

    /** Reads the user-picked .txt file: one number per line, deduped,
     *  capped at MAX_NUMBERS. */
    private List<String> readNumbersFile(Uri uri) {
        LinkedHashSet<String> out = new LinkedHashSet<String>();
        try {
            InputStream in = getContentResolver().openInputStream(uri);
            if (in == null) return new ArrayList<String>();
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(in, "UTF-8"));
            String line;
            while ((line = r.readLine()) != null
                    && out.size() < MAX_NUMBERS) {
                String n = AccountCheck.normalize(line);
                if (n.length() > 0) out.add(n);
            }
            r.close();
        } catch (Exception e) {
            Log.w(TAG, "read file failed", e);
        }
        return new ArrayList<String>(out);
    }

    // ---------- checks (background thread, UI updates posted) ----------

    private void runChecks(final List<String> numbers) {
        if (running) return;
        running = true;
        checkBtn.setEnabled(false);
        pickBtn.setEnabled(false);
        saveBtn.setEnabled(false);
        resultsView.removeAllViews();
        rows.clear();
        yesByService.clear();
        yesByService.put("whatsapp", new LinkedHashSet<String>());
        yesByService.put("instagram", new LinkedHashSet<String>());
        yesByService.put("facebook", new LinkedHashSet<String>());
        setStatus(String.format(Lang.get(this, "check_progress"),
                0, numbers.size()));
        new Thread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < numbers.size(); i++) {
                    final String number = numbers.get(i);
                    final int idx = i;
                    // Build the row on the UI thread, wait for it so the
                    // status cells exist before the checks post updates.
                    final Row row = new Row();
                    row.number = number;
                    rows.add(row);
                    final CountDownLatch latch = new CountDownLatch(1);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            resultsView.addView(buildRow(row));
                            setStatus(String.format(
                                    Lang.get(CheckActivity.this,
                                            "check_progress"),
                                    idx + 1, numbers.size()));
                            latch.countDown();
                        }
                    });
                    try {
                        latch.await();
                    } catch (InterruptedException ignored) {
                    }
                    // 6.1.4 (~00:17 CAT): THREE SEPARATE checks, each
                    // its own method + its own result. WhatsApp and
                    // Facebook run in parallel for this one number;
                    // Instagram is message-text detection (local
                    // lookup + one API call only for a held number).
                    // Each result streams into its own cell as it
                    // finishes — nothing waits for the others.
                    final String num = number;
                    final Row rrow = row;
                    final int[] waRes = new int[]{AccountCheck.UNKNOWN};
                    final int[] fbRes = new int[]{AccountCheck.UNKNOWN};
                    final CountDownLatch siteDone = new CountDownLatch(2);
                    setStatus(Lang.get(CheckActivity.this, "check_wa")
                            + " +" + num);
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            waRes[0] = checkWhatsApp(num);
                            setRowState(rrow, "whatsapp", waRes[0]);
                            setStatus(Lang.get(CheckActivity.this,
                                    "check_fb") + " +" + num);
                            siteDone.countDown();
                        }
                    }).start();
                    new Thread(new Runnable() {
                        @Override
                        public void run() {
                            fbRes[0] = checkFacebook(num);
                            setRowState(rrow, "facebook", fbRes[0]);
                            siteDone.countDown();
                        }
                    }).start();
                    setStatus(Lang.get(CheckActivity.this, "check_ig")
                            + " +" + num);
                    int ig = checkInstagram(num);
                    setRowState(row, "instagram", ig);
                    if (ig == AccountCheck.YES) {
                        yesByService.get("instagram").add(number);
                    }
                    try {
                        siteDone.await(30, TimeUnit.SECONDS);
                    } catch (InterruptedException ignored) {
                    }
                    if (waRes[0] == AccountCheck.YES) {
                        yesByService.get("whatsapp").add(number);
                    }
                    if (fbRes[0] == AccountCheck.YES) {
                        yesByService.get("facebook").add(number);
                    }
                    // Human speed: a real pause before the next
                    // number — never bulk/rapid probing.
                    try {
                        Thread.sleep(1000);
                    } catch (InterruptedException ignored) {
                    }
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        running = false;
                        checkBtn.setEnabled(true);
                        pickBtn.setEnabled(true);
                        saveBtn.setEnabled(true);
                        setStatus(Lang.get(CheckActivity.this,
                                "check_done"));
                    }
                });
            }
        }).start();
    }

    // ---------- 6.1.4: check on the site itself ----------

    // ---------- 6.1.4 (~00:17 CAT): three SEPARATE checks ----------

    /** 1. WhatsApp ALONE — one lightweight background GET to the real
     *  wa.me page. No WebView, no full page load, no JavaScript.
     *  Returns YES / NO only when the site itself shows a real marker
     *  — anything else is UNKNOWN, never guessed.
     *
     *  LIVE TEST 2026-12-10: wa.me returns the SAME page for a real
     *  WhatsApp number (+966577176040), a likely-not number
     *  (15551234567) and an invalid number (123) — HTTP 200, identical
     *  text, no validity signal. So there is currently NO positive
     *  WhatsApp marker: "Chat on WhatsApp with …" appears for invalid
     *  numbers too and must NOT be read as YES. A live demo at ~00:15
     *  CAT was reported as proving wa.me works — the distinguishing
     *  marker it showed was not recorded, so until that marker is
     *  named, this stays honest UNKNOWN instead of a false YES. */
    private int checkWhatsApp(String digits) {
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

    /** 2. Facebook ALONE — one lightweight background GET to the real
     *  find-account page, then (only when that says UNKNOWN) a
     *  search with HIS OWN logged-in Facebook session (see
     *  checkFacebookSessionSearch). Same rules: real marker or
     *  UNKNOWN. */
    private int checkFacebook(String digits) {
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
            // HTTP 400 error page / 302 login redirect, or no
            // marker: the anonymous page blocks — try his own
            // session search instead.
            return checkFacebookSessionSearch(digits);
        } catch (Exception e) {
            return AccountCheck.UNKNOWN;
        }
    }

    /** Facebook search with HIS OWN logged-in session — the one
     *  remaining free avenue for a real Facebook YES (see the class
     *  comment, investigation 2026-12-10 ~00:54 CAT). The app's
     *  WebView already holds his session cookies (the same cookies
     *  FbToken uses); this GETs m.facebook.com/search/people/
     *  ?q=<number> with them — the same request his own browser
     *  makes when he searches Facebook by phone.
     *
     *  UNVERIFIED: the markers below could NOT be tested from the
     *  VM (no session there, and his cookies are never extracted).
     *  The rules are strict on purpose: YES only when a profile
     *  link is present AND no no-result / suggestion / login /
     *  checkpoint text is present. Anything else — including a
     *  "not found" page — is UNKNOWN, because Facebook lookup by
     *  phone is privacy-gated: not found does NOT mean no account.
     *  So this can only ever return YES or UNKNOWN — never NO,
     *  never a guessed verdict. His phone test decides whether it
     *  ever fires; if the markers are wrong it simply stays
     *  UNKNOWN, it cannot invent a YES. */
    private int checkFacebookSessionSearch(String digits) {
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
            // Guards: anything that means "not a clean results
            // page" is UNKNOWN — a suggestion list must never be
            // read as a found profile.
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
            // YES only on a real profile link in the raw HTML:
            // a numeric profile id, or a search-result link.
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

    /** 3. Instagram ALONE — message-text detection. There is NO direct
     *  Instagram phone check, so this never pretends to ask Instagram
     *  about the number. Two real signals, in order:
     *   (a) RANGE signal (instant, local): the number belongs to a
     *       range the app already knows receives Instagram codes —
     *       ranges are marked when a live message on that range
     *       mentions Instagram (MainActivity.markInstagramRange).
     *       YES here means "Instagram codes have been seen arriving
     *       on this range", the only real Instagram signal there is.
     *   (b) LIVE signal (only for a number the user HOLDS — proven by
     *       an entry in his OTP history): the official check-otp API
     *       is asked and the FULL message text inspected for
     *       "instagram". Only his own numbers, never anyone else's.
     *  Nothing found → UNKNOWN, with the honest meaning "no direct
     *  Instagram check exists and no Instagram message was seen on
     *  this number". */
    private int checkInstagram(String digits) {
        // (a) Range signal — local prefs "taker_ig_ranges" / "ig".
        try {
            java.util.Set<String> ig = getSharedPreferences(
                    "taker_ig_ranges", MODE_PRIVATE)
                    .getStringSet("ig", null);
            if (ig != null) {
                for (String prefix : ig) {
                    if (prefix != null && prefix.length() > 0
                            && digits.startsWith(prefix)) {
                        return AccountCheck.YES;
                    }
                }
            }
        } catch (Exception ignored) {
        }
        // (b) Live signal — only for a number he holds.
        if (!KeyVault.hasKey()) return AccountCheck.UNKNOWN;
        boolean held = false;
        try {
            for (OtpHistoryStore.Entry e : OtpHistoryStore.list(this)) {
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

    /** Strip HTML tags + common entities to plain text for classify().
     *  The page body is large (~200 KB); a regex strip is enough —
     *  classify() only looks for short marker phrases. */
    private String stripTags(String html) {
        if (html == null) return "";
        String t = html.replaceAll("(?s)<script.*?</script>", " ")
                .replaceAll("(?s)<style.*?</style>", " ")
                .replaceAll("<[^>]+>", " ");
        t = t.replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&nbsp;", " ");
        return t.replaceAll("\\s+", " ").trim();
    }

    /** YES/NO only from markers the site itself shows. A CAPTCHA /
     *  checkpoint page, an empty page, or no marker at all is
     *  UNKNOWN — never guessed.
     *
     *  LIVE TEST 2026-12-10: wa.me shows the SAME page for every
     *  number (real WhatsApp +966577176040, likely-not 15551234567,
     *  invalid 123 — all HTTP 200, identical text), so there is NO
     *  positive WhatsApp marker to add: "Chat on WhatsApp with …"
     *  appears for invalid numbers too, and adding it as YES would
     *  be a false YES. Facebook find-account answers HTTP 400 /
     *  302, so its markers never appear either. UNKNOWN is honest. */
    private int classify(String service, String low) {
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
        // Facebook find-account page.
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

    private View buildRow(Row row) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                UiKit.dp(this, 10), UiKit.dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, UiKit.dp(this, 6));
        card.setLayoutParams(lp);

        TextView num = new TextView(this);
        num.setText("+" + row.number);
        num.setTextSize(11);
        num.setTextColor(Theme.ink(this));
        num.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(num);

        LinearLayout cells = UiKit.row(this);
        row.wa = cell(cells, "WhatsApp");
        row.ig = cell(cells, "Instagram");
        row.fb = cell(cells, "Facebook");
        card.addView(cells);
        return card;
    }

    private TextView cell(LinearLayout row, String service) {
        TextView tv = new TextView(this);
        tv.setText(service + ": " + Lang.get(this, "check_checking"));
        tv.setTextSize(11);
        tv.setTextColor(Theme.gray(this));
        UiKit.addWeighted(row, tv, this);
        return tv;
    }

    private void setRowState(final Row row, final String service,
            final int state) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                TextView tv = "whatsapp".equals(service) ? row.wa
                        : "instagram".equals(service) ? row.ig : row.fb;
                if (tv == null) return;
                String svc = "whatsapp".equals(service) ? "WhatsApp"
                        : "instagram".equals(service) ? "Instagram"
                        : "Facebook";
                tv.setText(svc + ": " + stateText(state));
                tv.setTextColor(stateColor(state));
            }
        });
    }

    private String stateText(int state) {
        switch (state) {
            case AccountCheck.YES:
                return "\u2713 " + Lang.get(this, "check_has_account");
            case AccountCheck.NO:
                return "\u2717 " + Lang.get(this, "check_no_account");
            case AccountCheck.CHECKING:
                return Lang.get(this, "check_checking");
            default:
                return Lang.get(this, "check_cannot");
        }
    }

    private int stateColor(int state) {
        switch (state) {
            case AccountCheck.YES:
                return GREEN;
            case AccountCheck.NO:
                return RED;
            default:
                return Theme.gray(this);
        }
    }

    private void setStatus(final String s) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (statusView != null) statusView.setText(s);
            }
        });
    }

    // ---------- export: one .txt per service ----------

    private void saveResults() {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final StringBuilder msg = new StringBuilder();
                int total = 0;
                String[] services = {"facebook", "whatsapp", "instagram"};
                String[] files = {"\u0641\u064a\u0633\u0628\u0648\u0643.txt",
                        "\u0648\u0627\u062a\u0633\u0627\u0628\u0628.txt",
                        "\u0627\u0646\u0633\u062a\u063a\u0631\u0627\u0645.txt"};
                String[] names = {"Facebook", "WhatsApp", "Instagram"};
                for (int i = 0; i < services.length; i++) {
                    Set<String> set = yesByService.get(services[i]);
                    if (set == null || set.isEmpty()) continue;
                    String path = exportService(files[i], set);
                    if (path != null) {
                        total += set.size();
                        msg.append(String.format(
                                Lang.get(CheckActivity.this,
                                        "check_saved_line"),
                                names[i], set.size(), path)).append("\n");
                    }
                }
                final String body = total == 0
                        ? Lang.get(CheckActivity.this, "check_no_results")
                        : msg.toString().trim();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        UiKit.dialogBuilder(CheckActivity.this)
                                .setTitle(Lang.get(CheckActivity.this,
                                        "check_saved_title"))
                                .setMessage(body)
                                .setPositiveButton(
                                        Lang.get(CheckActivity.this, "ok"),
                                        null)
                                .show();
                    }
                });
            }
        }).start();
    }

    /** Appends the numbers to Downloads/TAKER Vault/<fileName>, without
     *  duplicating numbers already in the file. Returns the display
     *  path, or null on failure. MediaStore on API 29+, the app's own
     *  Downloads folder below that. */
    private String exportService(String fileName, Set<String> numbers) {
        try {
            if (Build.VERSION.SDK_INT >= 29) {
                return exportMediaStore(fileName, numbers);
            }
            return exportExternalDir(fileName, numbers);
        } catch (Exception e) {
            Log.w(TAG, "export failed " + fileName, e);
            return null;
        }
    }

    private String exportMediaStore(String fileName, Set<String> numbers)
            throws Exception {
        ContentResolver cr = getContentResolver();
        Uri uri = findDownload(cr, fileName);
        LinkedHashSet<String> merged = new LinkedHashSet<String>();
        if (uri != null) {
            InputStream in = cr.openInputStream(uri);
            if (in != null) {
                BufferedReader r = new BufferedReader(
                        new InputStreamReader(in, "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) {
                    line = line.trim();
                    if (!line.isEmpty()) merged.add(line);
                }
                r.close();
            }
        }
        merged.addAll(numbers);
        StringBuilder sb = new StringBuilder();
        for (String n : merged) sb.append(n).append("\n");
        if (uri == null) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            cv.put(MediaStore.Downloads.RELATIVE_PATH,
                    "Download/TAKER Vault/");
            uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return null;
        }
        OutputStream out = cr.openOutputStream(uri, "wt");
        if (out == null) return null;
        out.write(sb.toString().getBytes("UTF-8"));
        out.close();
        return "Download/TAKER Vault/" + fileName;
    }

    private Uri findDownload(ContentResolver cr, String fileName) {
        try {
            Cursor c = cr.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Downloads._ID},
                    MediaStore.Downloads.DISPLAY_NAME + "=? AND "
                            + MediaStore.Downloads.RELATIVE_PATH + "=?",
                    new String[]{fileName, "Download/TAKER Vault/"},
                    null);
            if (c == null) return null;
            Uri uri = null;
            if (c.moveToFirst()) {
                uri = ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        c.getLong(0));
            }
            c.close();
            return uri;
        } catch (Exception e) {
            return null;
        }
    }

    private String exportExternalDir(String fileName, Set<String> numbers)
            throws Exception {
        File dir = new File(
                getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS),
                "TAKER Vault");
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, fileName);
        LinkedHashSet<String> merged = new LinkedHashSet<String>();
        if (f.exists()) {
            BufferedReader r = new BufferedReader(new InputStreamReader(
                    new FileInputStream(f), "UTF-8"));
            String line;
            while ((line = r.readLine()) != null) {
                line = line.trim();
                if (!line.isEmpty()) merged.add(line);
            }
            r.close();
        }
        merged.addAll(numbers);
        StringBuilder sb = new StringBuilder();
        for (String n : merged) sb.append(n).append("\n");
        FileOutputStream out = new FileOutputStream(f, false);
        out.write(sb.toString().getBytes("UTF-8"));
        out.close();
        return "Android/data/com.unlimitade.sumonarif/files/Download/"
                + "TAKER Vault/" + fileName;
    }
}
