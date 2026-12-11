package com.unlimitade.sumonarif;

import android.Manifest;
import android.accounts.Account;
import android.accounts.AccountManager;
import android.app.Activity;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Method;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Get Code All Gmail (6.1.4, user order 2026-12-10 ~00:41 CAT):
 * ONE place that checks ALL his own Gmail accounts at once for
 * verification codes (Facebook, Google and others) and shows the
 * code + which account it came from, with Copy — instead of opening
 * each account separately.
 *
 * HOW IT WORKS (real, standard Android — no passwords anywhere):
 *   1. The Google accounts already signed in on THIS phone are
 *      listed with AccountManager (needs the GET_ACCOUNTS runtime
 *      permission — he grants it once; nothing is typed).
 *   2. For each account, an OAuth token for the read-only Gmail
 *      scope is asked from Google Play Services
 *      (GoogleAuthUtil.getToken, scope
 *      "oauth2:https://www.googleapis.com/auth/gmail.readonly").
 *      He signs in / approves each account HIMSELF: the first time
 *      per account, Play Services shows Google's own approval
 *      screen (UserRecoverableAuthException) — the app only launches
 *      it and waits. No password is ever asked for or stored by
 *      this app.
 *   3. With the token, the Gmail REST API lists the last 7 days of
 *      inbox mail (max 20 per account) and each message's snippet +
 *      From/Subject are scanned for a verification code.
 *   4. The token is cleared (GoogleAuthUtil.clearToken) right after
 *      the account is done and the reference is dropped — tokens
 *      are never stored, never logged, never sent anywhere except
 *      to gmail.googleapis.com as the Authorization header.
 *
 * The Play Services client library is NOT bundled (this build has
 * no Gradle and must stay small): GoogleAuthUtil is called through
 * reflection against the Play Services APK already on the device.
 * If Play Services is missing, the screen says so plainly instead
 * of pretending.
 *
 * HONEST LIMITS:
 *   - Only accounts signed in on this phone are listed. An account
 *     he has not signed in to on the phone cannot be checked until
 *     he signs in to Google on the phone himself.
 *   - The first check per account NEEDS his approval tap (Google's
 *     consent screen). Until he approves, that account honestly
 *     reports "Needs your approval".
 *   - Codes are found by pattern (a code word + 4–8 digits, or a
 *     bare 6-digit code from a known sender). A code worded in a
 *     way the pattern does not know is missed — the screen says
 *     "no codes found", never invents one.
 *   - Codes are only SHOWN for him to copy. They are NEVER entered
 *     into any login anywhere by this app — he enters them himself.
 *
 * NOT VERIFIED END-TO-END: this flow needs real Google accounts
 * signed in on a real phone plus his approval tap per account, and
 * neither exists in the emulator/CI. It compiles and the UI states
 * are real, but only his phone test proves the fetch works.
 */
public class GmailCodesActivity extends Activity {

    private static final int REQ_ACCOUNTS = 201;
    private static final int REQ_APPROVAL = 202;
    private static final String SCOPE =
            "oauth2:https://www.googleapis.com/auth/gmail.readonly";
    private static final String GMAIL_BASE =
            "https://gmail.googleapis.com/gmail/v1/users/me";
    private static final int MAX_MESSAGES = 20;

    /** A code word + 4–8 digits, e.g. "Your verification code is
     *  123456" / "رمز التحقق: 123456". */
    private static final Pattern CODE_RE = Pattern.compile(
            "(?i)\\b(?:verification\\s*code|security\\s*code|"
            + "confirmation\\s*code|your\\s*code|code|OTP|"
            + "رمز\\s*التحقق|كود|رمز)[^0-9]{0,60}?\\b(\\d{4,8})\\b");
    /** Bare 6-digit code, only trusted from a known sender. */
    private static final Pattern BARE6_RE =
            Pattern.compile("\\b(\\d{6})\\b");
    private static final String[] KNOWN_SENDERS = {
            "facebookmail.com", "facebook.com", "google.com",
            "instagram.com", "meta.com", "accountprotection"};

    private static class AccountRow {
        Account account;
        TextView status;
        Intent approval;
        LinearLayout rowView;
    }

    private TextView statusView;
    private LinearLayout accountsView;
    private LinearLayout resultsView;
    private Button checkAllBtn;
    private final List<AccountRow> rows = new ArrayList<AccountRow>();
    private final Set<String> seen = new HashSet<String>();
    private int pendingApprovalIdx = -1;
    private volatile boolean checking = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = UiKit.screen(this);
        root.setBackgroundColor(Theme.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        root.addView(UiKit.title(this, Lang.get(this, "gmail_codes")));
        root.addView(UiKit.label(this, Lang.t("Checks all Google "
                + "accounts on this phone for recent verification codes. "
                + "Codes are only shown here for you to copy — never "
                + "entered anywhere.")));

        checkAllBtn = UiKit.iconButton(this, Lang.t("Check All"),
                UiKit.BLUE, 0xFFFFFFFF, "search", 0xFFFFFFFF);
        checkAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkAll();
            }
        });
        UiKit.smallCenter(checkAllBtn, this);
        root.addView(checkAllBtn);

        statusView = UiKit.body(this, "");
        root.addView(statusView);

        accountsView = new LinearLayout(this);
        accountsView.setOrientation(LinearLayout.VERTICAL);
        root.addView(accountsView);

        resultsView = new LinearLayout(this);
        resultsView.setOrientation(LinearLayout.VERTICAL);
        root.addView(resultsView);

        Button backBtn = UiKit.iconButton(this, Lang.get(this, "back"),
                Theme.chipOff(this), Theme.ink(this), "back",
                Theme.ink(this));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        UiKit.smallCenter(backBtn, this);
        root.addView(backBtn);

        ensureAccounts();
    }

    // ---------- accounts on this phone ----------

    private void ensureAccounts() {
        if (checkSelfPermission(Manifest.permission.GET_ACCOUNTS)
                == PackageManager.PERMISSION_GRANTED) {
            listAccounts();
        } else {
            requestPermissions(
                    new String[]{Manifest.permission.GET_ACCOUNTS},
                    REQ_ACCOUNTS);
        }
    }

    @Override
    public void onRequestPermissionsResult(int requestCode,
            String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions,
                grantResults);
        if (requestCode == REQ_ACCOUNTS
                && grantResults.length > 0
                && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
            listAccounts();
        } else if (requestCode == REQ_ACCOUNTS) {
            setStatus(Lang.t("Allow access to your Google accounts "
                    + "to check them"));
        }
    }

    private void listAccounts() {
        Account[] accounts;
        try {
            accounts = AccountManager.get(this)
                    .getAccountsByType("com.google");
        } catch (Exception e) {
            setStatus(Lang.t("Could not check: ")
                    + e.getClass().getSimpleName());
            return;
        }
        if (accounts == null || accounts.length == 0) {
            setStatus(Lang.t("No Google accounts on this phone — "
                    + "sign in to Google on your phone first"));
            return;
        }
        accountsView.removeAllViews();
        rows.clear();
        for (int i = 0; i < accounts.length; i++) {
            final int idx = i;
            final AccountRow row = new AccountRow();
            row.account = accounts[i];
            LinearLayout rv = UiKit.row(this);
            rv.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
            TextView email = UiKit.body(this, accounts[i].name);
            LinearLayout.LayoutParams lp =
                    new LinearLayout.LayoutParams(0,
                            LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            email.setLayoutParams(lp);
            rv.addView(email);
            row.status = UiKit.label(this, "");
            rv.addView(row.status);
            rv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (row.approval != null) {
                        pendingApprovalIdx = idx;
                        try {
                            startActivityForResult(row.approval,
                                    REQ_APPROVAL);
                        } catch (Exception e) {
                            setStatus(Lang.t("Could not check: ")
                                    + e.getClass().getSimpleName());
                        }
                    }
                }
            });
            row.rowView = rv;
            rows.add(row);
            accountsView.addView(rv);
        }
        setStatus(Lang.tf("Found %d account(s) — tap Check All",
                accounts.length));
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
            Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_APPROVAL && pendingApprovalIdx >= 0
                && pendingApprovalIdx < rows.size()) {
            final int idx = pendingApprovalIdx;
            pendingApprovalIdx = -1;
            rows.get(idx).approval = null;
            // He approved (or dismissed) Google's screen — retry
            // that one account; the result will say what happened.
            new Thread(new Runnable() {
                @Override
                public void run() {
                    checkAccount(idx);
                }
            }).start();
        }
    }

    // ---------- check all ----------

    private void checkAll() {
        if (checking) return;
        // 6.1.23: say so plainly instead of silently doing nothing
        // when no Google account is on the phone.
        if (rows.isEmpty()) {
            setStatus(Lang.t("No Google accounts on this phone — sign in to Google on your phone first"));
            return;
        }
        checking = true;
        checkAllBtn.setEnabled(false);
        resultsView.removeAllViews();
        seen.clear();
        setStatus(Lang.t("Checking accounts…"));
        new Thread(new Runnable() {
            @Override
            public void run() {
                int total = 0;
                for (int i = 0; i < rows.size(); i++) {
                    total += checkAccount(i);
                }
                final int found = total;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        checking = false;
                        checkAllBtn.setEnabled(true);
                        if (found == 0) {
                            setStatus(Lang.t("No verification codes "
                                    + "found in the last 7 days"));
                        } else {
                            setStatus(Lang.tf("Found %d code(s)",
                                    found));
                        }
                    }
                });
            }
        }).start();
    }

    /** Check one account. Returns the number of NEW codes found. */
    private int checkAccount(final int idx) {
        final AccountRow row = rows.get(idx);
        setRowStatus(idx, Lang.get(this, "check_checking"));
        String token = null;
        try {
            token = getToken(row.account);
            String listJson = gmailGet(token,
                    "/messages?maxResults=" + MAX_MESSAGES
                    + "&q=" + URLEncoder.encode("in:inbox newer:7d",
                            "UTF-8"));
            JSONArray msgs = new JSONObject(listJson)
                    .optJSONArray("messages");
            int found = 0;
            if (msgs != null) {
                for (int i = 0; i < msgs.length(); i++) {
                    String id = msgs.optJSONObject(i)
                            .optString("id", "");
                    if (id.length() == 0) continue;
                    String mj = gmailGet(token, "/messages/" + id
                            + "?format=metadata"
                            + "&metadataHeaders=From"
                            + "&metadataHeaders=Subject"
                            + "&metadataHeaders=Date");
                    JSONObject mo = new JSONObject(mj);
                    String snippet = mo.optString("snippet", "");
                    String from = "";
                    String subject = "";
                    JSONObject payload = mo.optJSONObject("payload");
                    if (payload != null) {
                        JSONArray hs = payload.optJSONArray("headers");
                        if (hs != null) {
                            for (int h = 0; h < hs.length(); h++) {
                                JSONObject hd = hs.optJSONObject(h);
                                if (hd == null) continue;
                                String n = hd.optString("name", "");
                                if ("From".equalsIgnoreCase(n)) {
                                    from = hd.optString("value", "");
                                } else if ("Subject".equalsIgnoreCase(n)) {
                                    subject = hd.optString("value", "");
                                }
                            }
                        }
                    }
                    String code = extractCode(subject, snippet, from);
                    if (code != null && addResult(
                            row.account.name, code, from, subject)) {
                        found++;
                    }
                }
            }
            final int f = found;
            if (f == 0) {
                setRowStatus(idx, Lang.t("No verification codes "
                        + "found in the last 7 days"));
            } else {
                setRowStatus(idx, Lang.tf("Found %d code(s)", f));
            }
            return f;
        } catch (Exception e) {
            Intent approval = approvalIntent(e);
            if (approval != null) {
                row.approval = approval;
                pendingApprovalIdx = idx;
                setRowStatus(idx, Lang.t("Needs your approval — "
                        + "tap to approve"));
            } else if (isPlayServicesMissing(e)) {
                setRowStatus(idx, Lang.t("Google Play Services is "
                        + "not available on this device"));
            } else {
                setRowStatus(idx, Lang.t("Could not check: ")
                        + e.getClass().getSimpleName());
            }
            return 0;
        } finally {
            // The token lives only for this one account's fetch.
            if (token != null) clearToken(token);
        }
    }

    // ---------- token via Play Services (reflection) ----------

    /** Ask Play Services for a read-only Gmail token for this
     *  on-device account. Throws UserRecoverableAuthException
     *  (wrapped in InvocationTargetException) when he must approve
     *  on Google's own screen first. No password is involved. */
    private String getToken(Account account) throws Exception {
        Class<?> gu = Class.forName(
                "com.google.android.gms.auth.GoogleAuthUtil");
        Method m = gu.getMethod("getToken", android.content.Context.class,
                Account.class, String.class);
        Object r = m.invoke(null, this, account, SCOPE);
        return r == null ? null : String.valueOf(r);
    }

    /** Invalidate the token right after use — never kept. */
    private void clearToken(String token) {
        try {
            Class<?> gu = Class.forName(
                    "com.google.android.gms.auth.GoogleAuthUtil");
            Method m = gu.getMethod("clearToken",
                    android.content.Context.class, String.class);
            m.invoke(null, this, token);
        } catch (Exception ignored) {
        }
    }

    /** The Google approval screen intent, when the failure is
     *  UserRecoverableAuthException; null otherwise. */
    private Intent approvalIntent(Exception e) {
        Throwable cause = e.getCause() != null ? e.getCause() : e;
        if (!"com.google.android.gms.auth.UserRecoverableAuthException"
                .equals(cause.getClass().getName())) {
            return null;
        }
        try {
            Method m = cause.getClass().getMethod("getIntent");
            Object r = m.invoke(cause);
            return r instanceof Intent ? (Intent) r : null;
        } catch (Exception ignored) {
            return null;
        }
    }

    private boolean isPlayServicesMissing(Exception e) {
        if (e instanceof ClassNotFoundException) return true;
        Throwable cause = e.getCause() != null ? e.getCause() : e;
        String n = cause.getClass().getName();
        return ("com.google.android.gms.auth"
                + ".GooglePlayServicesAvailabilityException").equals(n)
                || ("com.google.android.gms.common"
                + ".GooglePlayServicesNotAvailableException").equals(n);
    }

    // ---------- Gmail REST (token only ever goes here) ----------

    private String gmailGet(String token, String path) throws Exception {
        HttpURLConnection c = null;
        try {
            URL url = new URL(GMAIL_BASE + path);
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestMethod("GET");
            c.setRequestProperty("Authorization", "Bearer " + token);
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            InputStream in = code == 200
                    ? c.getInputStream() : c.getErrorStream();
            if (in == null) throw new Exception("http " + code);
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            if (code != 200) throw new Exception("http " + code);
            return sb.toString();
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ---------- code extraction ----------

    /** A verification code in subject/snippet, or null. Keyword
     *  pattern first; bare 6 digits only from a known sender. */
    private String extractCode(String subject, String snippet,
                               String from) {
        String text = (subject == null ? "" : subject) + "\n"
                + (snippet == null ? "" : snippet);
        Matcher m = CODE_RE.matcher(text);
        if (m.find()) return m.group(1);
        String lowFrom = from == null ? "" : from.toLowerCase(
                java.util.Locale.US);
        boolean known = false;
        for (int i = 0; i < KNOWN_SENDERS.length; i++) {
            if (lowFrom.contains(KNOWN_SENDERS[i])) {
                known = true;
                break;
            }
        }
        if (known) {
            Matcher b = BARE6_RE.matcher(
                    snippet == null ? "" : snippet);
            if (b.find()) return b.group(1);
        }
        return null;
    }

    /** Add one found code to the results (deduplicated). True if new. */
    private boolean addResult(final String account, final String code,
                              final String from, final String subject) {
        final String key = account + "|" + code;
        synchronized (seen) {
            if (!seen.add(key)) return false;
        }
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                LinearLayout row = UiKit.row(GmailCodesActivity.this);
                row.setPadding(0, UiKit.dp(GmailCodesActivity.this, 4),
                        0, UiKit.dp(GmailCodesActivity.this, 4));
                LinearLayout col = new LinearLayout(
                        GmailCodesActivity.this);
                col.setOrientation(LinearLayout.VERTICAL);
                LinearLayout.LayoutParams lp =
                        new LinearLayout.LayoutParams(0,
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                1f);
                col.setLayoutParams(lp);
                TextView codeTv = new TextView(GmailCodesActivity.this);
                codeTv.setText(code);
                codeTv.setTextSize(12);
                codeTv.setTextColor(Theme.ink(GmailCodesActivity.this));
                codeTv.setTypeface(null,
                        android.graphics.Typeface.BOLD);
                col.addView(codeTv);
                TextView meta = new TextView(GmailCodesActivity.this);
                String f = from == null ? "" : from;
                if (f.length() > 60) f = f.substring(0, 60) + "…";
                meta.setText(f + " • " + account);
                meta.setTextSize(10);
                meta.setTextColor(Theme.gray(GmailCodesActivity.this));
                col.addView(meta);
                if (subject != null && subject.length() > 0) {
                    TextView sub = new TextView(GmailCodesActivity.this);
                    String s = subject.length() > 60
                            ? subject.substring(0, 60) + "…" : subject;
                    sub.setText(s);
                    sub.setTextSize(10);
                    sub.setTextColor(
                            Theme.gray(GmailCodesActivity.this));
                    col.addView(sub);
                }
                row.addView(col);
                Button copyBtn = UiKit.iconButton(
                        GmailCodesActivity.this, Lang.t("Copy"),
                        Theme.chipOff(GmailCodesActivity.this),
                        Theme.ink(GmailCodesActivity.this),
                        "copy", Theme.ink(GmailCodesActivity.this));
                copyBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        UiKit.copyText(GmailCodesActivity.this, code,
                                Lang.t("Copied"));
                    }
                });
                row.addView(copyBtn);
                resultsView.addView(row);
            }
        });
        return true;
    }

    // ---------- small UI helpers ----------

    private void setStatus(final String s) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (statusView != null) statusView.setText(s);
            }
        });
    }

    private void setRowStatus(final int idx, final String s) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (idx >= 0 && idx < rows.size()
                        && rows.get(idx).status != null) {
                    rows.get(idx).status.setText(s);
                }
            }
        });
    }
}
