package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.text.Html;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;

/**
 * (36) Temp mail.
 *
 * GuerrillaMail works through its REAL keyless public API
 * (verified live from this VM on 2026-12-08: get_email_address,
 * check_email and fetch_email all return real data, and passing the
 * saved sid_token back restores the same address):
 *   https://api.guerrillamail.com/ajax.php
 *   f=get_email_address[&sid_token=...]  -> email_addr + sid_token
 *   f=check_email&seq=0&sid_token=...    -> list of inbox messages
 *   f=fetch_email&email_id=...&sid_token=... -> mail_body + subject
 * No key, no account, no sign-in. The address + sid_token are saved in
 * SharedPreferences "taker_tools_mail" so the same inbox survives
 * reopening the screen.
 *
 * The other 13 verified temp-mail sites + RingBeta are listed with
 * their real URLs; tapping one opens it in WebViewActivity for manual
 * use (the user uses the site himself; RingBeta: he signs in himself,
 * no token is embedded anywhere).
 *
 * (43) dongvanfb code fetcher is NOT in this file: the site was tested
 * from the VM and has no usable API (root is a bare "Welcome!" page,
 * every API-ish path 404s, no docs exist), so it was not built.
 */
public class TempMailActivity extends Activity {

    private static final String PREFS = "taker_tools_mail";
    private static final String KEY_SID = "gm_sid";
    private static final String KEY_ADDR = "gm_addr";
    private static final String GM_BASE =
            "https://api.guerrillamail.com/ajax.php";

    /** Other temp-mail sites — every URL verified HTTP 200 on 2026-12-08.
     *  Public: the Temp Mail floating window lists these same sites. */
    public static final String[][] SITES = {
            {"Yopmail", "https://yopmail.com"},
            {"Fviainboxes", "https://fviainboxes.com"},
            {"Mail.CX", "https://mail.cx"},
            {"SmailPro", "https://smailpro.com"},
            {"Mailinator", "https://www.mailinator.com"},
            {"Emailondeck", "https://www.emailondeck.com"},
            {"Tempail", "https://tempail.com"},
            {"Mohmal", "https://www.mohmal.com"},
            {"MinuteInbox", "https://minuteinbox.com"},
            {"MailDrop", "https://maildrop.cc"},
            {"FakeMailGenerator", "https://www.fakemailgenerator.com"},
            {"Emailnator", "https://www.emailnator.com"},
            {"Temp-Mail.io", "https://temp-mail.io"},
            {Lang.t("RingBeta (sign in yourself)"), "https://ringbeta.com"},
    };

    private TextView addrView;
    private TextView statusView;
    private LinearLayout inboxList;
    private LinearLayout msgCard;
    private TextView msgSubjectView;
    private TextView msgFromView;
    private TextView msgBodyView;
    private TextView msgCodeView;
    private Button copyCodeBtn;

    private String sidToken = "";
    private String address = "";
    private boolean busy = false;

    private static class MailItem {
        String id;
        String subject;
        String from;
        String date;
        String excerpt;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        loadSaved();
        if (address.length() > 0) {
            addrView.setText(address);
            refreshInbox();
        } else {
            generateAddress();
        }
    }

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = UiKit.screen(this);
        scroll.addView(root);

        TextView title = UiKit.title(this, Lang.t("Temp Mail"));
        root.addView(title);
        TextView sub = UiKit.label(this,
                Lang.t("GuerrillaMail inbox (real API, no sign-in). ")
                + Lang.t("Other sites below open in the browser — use them yourself."));
        sub.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 10));
        root.addView(sub);

        // ---- Current address card ----
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.cardBg(this));
        card.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10),
                UiKit.dp(this, 12), UiKit.dp(this, 10));
        addrView = UiKit.body(this, Lang.t("No address yet"));
        addrView.setTextSize(13);
        addrView.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(addrView);

        LinearLayout addrRow = UiKit.row(this);
        addrRow.setPadding(0, UiKit.dp(this, 8), 0, 0);
        Button genBtn = UiKit.pillButton(this, Lang.t("Generate Address"),
                UiKit.BLUE, 0xFFFFFFFF);
        UiKit.setIcon(genBtn, this, "plus", 0xFFFFFFFF, 12);
        genBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                generateAddress();
            }
        });
        Button copyAddrBtn = UiKit.pillButton(this, Lang.t("Copy Address"),
                UiKit.CHIP_OFF, UiKit.INK);
        UiKit.setIcon(copyAddrBtn, this, "copy", UiKit.INK, 12);
        copyAddrBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UiKit.copyText(TempMailActivity.this, address,
                        Lang.t("Address copied"));
            }
        });
        Button refreshBtn = UiKit.pillButton(this, Lang.t("Refresh Inbox"),
                UiKit.CHIP_OFF, UiKit.INK);
        UiKit.setIcon(refreshBtn, this, "refresh", UiKit.INK, 12);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshInbox();
            }
        });
        UiKit.addWeighted(addrRow, genBtn, this);
        UiKit.addWeighted(addrRow, copyAddrBtn, this);
        UiKit.addWeighted(addrRow, refreshBtn, this);
        card.addView(addrRow);
        root.addView(card);

        statusView = UiKit.label(this, "");
        statusView.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 4));
        root.addView(statusView);

        // ---- Inbox list ----
        TextView inboxTitle = UiKit.label(this, Lang.t("Inbox"));
        root.addView(inboxTitle);
        inboxList = new LinearLayout(this);
        inboxList.setOrientation(LinearLayout.VERTICAL);
        root.addView(inboxList);

        // ---- Open message card (hidden until a message is tapped) ----
        msgCard = new LinearLayout(this);
        msgCard.setOrientation(LinearLayout.VERTICAL);
        msgCard.setBackground(UiKit.cardBg(this));
        msgCard.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10),
                UiKit.dp(this, 12), UiKit.dp(this, 10));
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.setMargins(0, UiKit.dp(this, 10), 0, 0);
        msgCard.setLayoutParams(mlp);
        msgCard.setVisibility(View.GONE);
        msgSubjectView = UiKit.body(this, "");
        msgSubjectView.setTypeface(null, android.graphics.Typeface.BOLD);
        msgCard.addView(msgSubjectView);
        msgFromView = UiKit.label(this, "");
        msgCard.addView(msgFromView);
        msgBodyView = UiKit.body(this, "");
        msgBodyView.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 6));
        msgCard.addView(msgBodyView);
        LinearLayout codeRow = UiKit.row(this);
        msgCodeView = UiKit.body(this, "");
        msgCodeView.setTextSize(14);
        msgCodeView.setTextColor(UiKit.BLUE_DARK);
        msgCodeView.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        msgCodeView.setLayoutParams(clp);
        codeRow.addView(msgCodeView);
        copyCodeBtn = UiKit.pillButton(this, Lang.t("Copy Code"),
                UiKit.BLUE, 0xFFFFFFFF);
        UiKit.setIcon(copyCodeBtn, this, "copy", 0xFFFFFFFF, 12);
        copyCodeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UiKit.copyText(TempMailActivity.this,
                        (String) copyCodeBtn.getTag(), Lang.t("Code copied"));
            }
        });
        codeRow.addView(copyCodeBtn);
        msgCard.addView(codeRow);
        root.addView(msgCard);

        // ---- Other sites ----
        TextView sitesTitle = UiKit.label(this,
                Lang.t("Other temp-mail sites — tap to open in the browser"));
        sitesTitle.setPadding(0, UiKit.dp(this, 14), 0, UiKit.dp(this, 4));
        root.addView(sitesTitle);
        for (int i = 0; i < SITES.length; i++) {
            final String name = SITES[i][0];
            final String url = SITES[i][1];
            Button b = UiKit.pillButton(this, name,
                    UiKit.CHIP_OFF, UiKit.INK);
            UiKit.setIcon(b, this, "mail", UiKit.INK, 12);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Intent in = new Intent(TempMailActivity.this,
                            WebViewActivity.class);
                    in.putExtra(WebViewActivity.EXTRA_URL, url);
                    in.putExtra(WebViewActivity.EXTRA_TITLE, name);
                    startActivity(in);
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, UiKit.dp(this, 6));
            b.setLayoutParams(lp);
            root.addView(b);
        }

        return scroll;
    }

    // ---------- GuerrillaMail API (all off the UI thread) ----------

    private void loadSaved() {
        SharedPreferences p =
                getSharedPreferences(PREFS, MODE_PRIVATE);
        sidToken = p.getString(KEY_SID, "");
        address = p.getString(KEY_ADDR, "");
    }

    private void saveSession(String sid, String addr) {
        sidToken = sid == null ? "" : sid;
        address = addr == null ? "" : addr;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_SID, sidToken)
                .putString(KEY_ADDR, address)
                .apply();
    }

    private String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    /** New address (or restore the saved one via its sid_token). */
    private void generateAddress() {
        if (busy) return;
        busy = true;
        setStatus(Lang.t("Getting an address..."));
        final String restoreSid = sidToken;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = GM_BASE + "?f=get_email_address";
                    if (restoreSid.length() > 0) {
                        url += "&sid_token=" + enc(restoreSid);
                    }
                    ApiClient.Result r =
                            new ApiClient().publicGet(url);
                    if (r.code != 200) throw new Exception("HTTP " + r.code);
                    JSONObject j = new JSONObject(r.body);
                    String addr = j.optString("email_addr", "");
                    String sid = j.optString("sid_token", "");
                    if (addr.length() == 0 || sid.length() == 0) {
                        throw new Exception(Lang.t("empty reply from GuerrillaMail"));
                    }
                    final String fAddr = addr;
                    final String fSid = sid;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            saveSession(fSid, fAddr);
                            addrView.setText(fAddr);
                            setStatus(Lang.t("Address ready"));
                            refreshInbox();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            setStatus(Lang.t("Could not get an address: ") + diag(e));
                        }
                    });
                }
            }
        }).start();
    }

    private void refreshInbox() {
        if (busy) return;
        if (sidToken.length() == 0) {
            setStatus(Lang.t("No address yet — tap Generate Address"));
            return;
        }
        busy = true;
        setStatus(Lang.t("Checking inbox..."));
        final String sid = sidToken;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = GM_BASE + "?f=check_email&seq=0"
                            + "&sid_token=" + enc(sid);
                    ApiClient.Result r =
                            new ApiClient().publicGet(url);
                    if (r.code != 200) throw new Exception("HTTP " + r.code);
                    JSONObject j = new JSONObject(r.body);
                    JSONArray list = j.optJSONArray("list");
                    final List<MailItem> mails = new ArrayList<MailItem>();
                    if (list != null) {
                        for (int i = 0; i < list.length(); i++) {
                            JSONObject m = list.optJSONObject(i);
                            if (m == null) continue;
                            MailItem it = new MailItem();
                            it.id = String.valueOf(m.optInt("mail_id", 0));
                            it.subject = m.optString("mail_subject", "");
                            it.from = m.optString("mail_from", "");
                            it.date = m.optString("mail_date", "");
                            it.excerpt = m.optString("mail_excerpt", "");
                            mails.add(it);
                        }
                    }
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            showInbox(mails);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            setStatus(Lang.t("Inbox check failed: ") + diag(e));
                        }
                    });
                }
            }
        }).start();
    }

    private void showInbox(List<MailItem> mails) {
        inboxList.removeAllViews();
        msgCard.setVisibility(View.GONE);
        if (mails.isEmpty()) {
            setStatus(Lang.t("Inbox is empty — no messages yet"));
            return;
        }
        setStatus(Lang.tf(mails.size() == 1 ? "%d message" : "%d messages",
                mails.size()));
        for (int i = 0; i < mails.size(); i++) {
            final MailItem m = mails.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setBackground(UiKit.cardBg(this));
            row.setPadding(UiKit.dp(this, 10), UiKit.dp(this, 8),
                    UiKit.dp(this, 10), UiKit.dp(this, 8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, 0, UiKit.dp(this, 6));
            row.setLayoutParams(lp);
            TextView subj = UiKit.body(this,
                    m.subject.length() > 0 ? m.subject : Lang.t("(no subject)"));
            subj.setTypeface(null, android.graphics.Typeface.BOLD);
            row.addView(subj);
            TextView meta = UiKit.label(this,
                    (m.from.length() > 0 ? m.from : Lang.t("unknown"))
                    + (m.date.length() > 0 ? "  ·  " + m.date : ""));
            row.addView(meta);
            if (m.excerpt.length() > 0) {
                TextView ex = UiKit.body(this, stripHtml(m.excerpt));
                row.addView(ex);
            }
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    fetchMessage(m);
                }
            });
            inboxList.addView(row);
        }
    }

    private void fetchMessage(final MailItem m) {
        if (busy) return;
        busy = true;
        setStatus(Lang.t("Opening message..."));
        final String sid = sidToken;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = GM_BASE + "?f=fetch_email&email_id="
                            + enc(m.id) + "&sid_token=" + enc(sid);
                    ApiClient.Result r =
                            new ApiClient().publicGet(url);
                    if (r.code != 200) throw new Exception("HTTP " + r.code);
                    JSONObject j = new JSONObject(r.body);
                    final String body = stripHtml(
                            j.optString("mail_body", ""));
                    final String subj = j.optString("mail_subject",
                            m.subject);
                    final String from = j.optString("mail_from", m.from);
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            showMessage(subj, from, body);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            setStatus(Lang.t("Could not open message: ") + diag(e));
                        }
                    });
                }
            }
        }).start();
    }

    private void showMessage(String subject, String from, String body) {
        msgCard.setVisibility(View.VISIBLE);
        msgSubjectView.setText(subject);
        msgFromView.setText(from);
        msgBodyView.setText(body);
        String code = extractDigits(body);
        if (code.length() > 0) {
            msgCodeView.setText(Lang.t("Code: ") + code);
            copyCodeBtn.setTag(code);
            copyCodeBtn.setVisibility(View.VISIBLE);
        } else {
            msgCodeView.setText(Lang.t("No code in this message"));
            copyCodeBtn.setTag("");
            copyCodeBtn.setVisibility(View.GONE);
        }
        setStatus(Lang.t("Message opened"));
    }

    private void setStatus(String s) {
        statusView.setText(s);
    }

    /** Exact error, never a generic one — same rule as MainActivity. */
    private String diag(Exception e) {
        String m = e.getMessage();
        if (m == null || m.length() == 0) return e.getClass().getSimpleName();
        if (m.length() > 90) m = m.substring(0, 90);
        return e.getClass().getSimpleName() + ": " + m;
    }

    /** Same digit-extraction approach as MainActivity.extractDigits:
     *  a code is 4-8 digits; keep the first 4-8 digit run when the text
     *  mixes a code with a longer phone number. */
    private static String extractDigits(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') out.append(c);
        }
        String d = out.toString();
        if (d.length() > 8) {
            java.util.regex.Matcher m =
                    java.util.regex.Pattern.compile("\\d{4,8}").matcher(s);
            if (m.find()) return m.group();
        }
        return d;
    }

    /** GuerrillaMail bodies/excerpts arrive HTML-escaped and wrapped in
     *  tags — strip them so the user reads plain text. */
    private static String stripHtml(String s) {
        if (s == null) return "";
        try {
            String t = Html.fromHtml(s).toString();
            return t.trim();
        } catch (Exception e) {
            return s.replaceAll("<[^>]*>", "").trim();
        }
    }
}
