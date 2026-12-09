package com.unlimitade.sumonarif;

import android.app.Activity;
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
import java.util.Random;

/**
 * (36) Temp mail — PROFESSIONAL UNIFIED API INBOX (6.1.4 rewrite,
 * ordered 2026-12-09 ~23:11–23:14 CAT).
 *
 * API ONLY — no links, no WebView, no site buttons. Three providers
 * are wired, all keyless with a real public API:
 *  1. GuerrillaMail — api.guerrillamail.com/ajax.php
 *     get_email_address / check_email / fetch_email, sid_token
 *     restore. Address + sid saved in prefs "taker_tools_mail"
 *     under gm_sid / gm_addr — MailCodeAgent reads those SAME keys,
 *     so they must never be renamed. Verified live 2026-12-08.
 *  2. MailDrop — POST https://api.maildrop.cc/graphql, no auth.
 *     inbox(mailbox:"NAME") { id headerfrom subject date data html }.
 *     Verified live from this VM 2026-12-10: { ping } -> pong and a
 *     real inbox query -> []. PUBLIC inbox: anyone who knows the
 *     name can read it; max 10 messages; 24h expiry — said plainly
 *     in the UI. Server delete NOT wired (mutation shape unverified);
 *     delete here removes the saved copy only.
 *  3. Mailinator public domain — GET
 *     https://api.mailinator.com/api/v2/domains/public/inboxes/<name>
 *     (list) and .../messages/<id> (fetch). Verified live 2026-12-10
 *     keyless: HTTP 200, {"msgs":[],"domain":"public"}. Fetch is
 *     parsed defensively (best-effort) — the shape was not verified
 *     live. Public domain, no token.
 *
 * The other 4 providers the user approved ("خلي ديل") are shown as
 * HONEST STATUS ROWS — NOT wired, no fake buttons:
 *  Emailnator — keyless but unofficial (needs an XSRF cookie from the
 *    site; Cloudflare may 403; endpoint paths unverified).
 *  EmailOnDeck — needs a PRO account + token.
 *  Temp-Mail.io — needs a Premium API key.
 *  RingBeta — needs a token; its /action/mailbox/* endpoints are
 *    UNVERIFIED / likely do not exist; official docs only list
 *    POST /api/v1/mail/list for purchased mailboxes.
 *
 * INBOX: one unified SAVED list (local SharedPreferences, capped at
 * 100, newest first), merged across the 3 working providers. Each row
 * shows a provider badge + from + subject + time; tap to open the
 * body + extracted code + Copy Code. Delete removes the saved copy
 * (by him). Nothing is fetched through a link or a WebView.
 *
 * Flat layout, no cards (ordered 2026-12-09 ~00:00 CAT). Uniform
 * sizes (00:18 CAT): title 14sp, labels 11sp, body/buttons 10sp,
 * extracted code 14sp bold. Small buttons only, short labels.
 */
public class TempMailActivity extends Activity {

    private static final String PREFS = "taker_tools_mail";
    private static final String KEY_SID = "gm_sid";
    private static final String KEY_ADDR = "gm_addr";
    private static final String KEY_MD_NAME = "md_name";
    private static final String KEY_MI_NAME = "mi_name";
    private static final String KEY_SAVED = "saved_mail";
    private static final int MAX_SAVED = 100;

    private static final String GM_BASE =
            "https://api.guerrillamail.com/ajax.php";
    private static final String MD_GRAPHQL = "https://api.maildrop.cc/graphql";
    private static final String MI_BASE =
            "https://api.mailinator.com/api/v2/domains/public/inboxes";

    private TextView statusView;
    private TextView gmAddrView;
    private TextView mdAddrView;
    private TextView miAddrView;
    private LinearLayout savedList;
    private LinearLayout openView;
    private TextView openBadgeView;
    private TextView openSubjectView;
    private TextView openFromView;
    private TextView openBodyView;
    private TextView openCodeView;
    private Button openCopyBtn;
    private Button openDeleteBtn;

    private String gmSid = "";
    private String gmAddr = "";
    private String mdName = "";
    private String miName = "";
    private boolean busy = false;
    private SavedMail openMail;

    /** One saved message, merged across providers. */
    private static class SavedMail {
        String provider; // GM / MD / MI
        String id;
        String from;
        String subject;
        String date;
        String body;
        long timeMs;
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildUi());
        loadSaved();
        if (gmAddr.length() == 0) {
            generateGmAddress();
        } else {
            gmAddrView.setText(gmAddr);
        }
        if (mdName.length() == 0) mdName = newName();
        if (miName.length() == 0) miName = newName();
        saveNames();
        mdAddrView.setText(mdName + "@maildrop.cc");
        miAddrView.setText(miName + "@mailinator.com");
        showSaved();
        refreshAll();
    }

    // ---------- UI (flat, no cards, uniform sizes) ----------

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = UiKit.screen(this);
        scroll.addView(root);

        root.addView(UiKit.title(this, Lang.t("Temp Mail")));
        TextView sub = UiKit.label(this, Lang.t(
                "One inbox for the providers with a real API. "
                + "Messages are saved here; delete the ones you do not want."));
        sub.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        root.addView(sub);

        // ---- Addresses (auto-generated, never empty fields) ----
        root.addView(UiKit.label(this, Lang.t("Addresses")));
        gmAddrView = addAddressRow(root, "GuerrillaMail",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        UiKit.copyText(TempMailActivity.this, gmAddr,
                                Lang.t("Address copied"));
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        generateGmAddress();
                    }
                });
        mdAddrView = addAddressRow(root, "MailDrop",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        UiKit.copyText(TempMailActivity.this,
                                mdName + "@maildrop.cc",
                                Lang.t("Address copied"));
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        mdName = newName();
                        saveNames();
                        mdAddrView.setText(mdName + "@maildrop.cc");
                        refreshAll();
                    }
                });
        miAddrView = addAddressRow(root, "Mailinator",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        UiKit.copyText(TempMailActivity.this,
                                miName + "@mailinator.com",
                                Lang.t("Address copied"));
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        miName = newName();
                        saveNames();
                        miAddrView.setText(miName + "@mailinator.com");
                        refreshAll();
                    }
                });
        TextView mdNote = UiKit.label(this, Lang.t(
                "MailDrop inbox is PUBLIC — anyone with the name can read "
                + "it. Max 10 messages, deleted after 24 hours."));
        mdNote.setPadding(0, UiKit.dp(this, 2), 0, UiKit.dp(this, 6));
        root.addView(mdNote);

        Button refreshBtn = UiKit.pillButton(this, Lang.t("Refresh"),
                UiKit.BLUE, 0xFFFFFFFF);
        UiKit.setIcon(refreshBtn, this, "refresh", 0xFFFFFFFF);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshAll();
            }
        });
        UiKit.smallCenter(refreshBtn, this);
        root.addView(refreshBtn);

        statusView = UiKit.label(this, "");
        statusView.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 4));
        root.addView(statusView);

        // ---- Unified saved inbox ----
        root.addView(UiKit.label(this, Lang.t("Saved inbox")));
        savedList = new LinearLayout(this);
        savedList.setOrientation(LinearLayout.VERTICAL);
        root.addView(savedList);

        // ---- Open message (hidden until a message is tapped) ----
        openView = new LinearLayout(this);
        openView.setOrientation(LinearLayout.VERTICAL);
        openView.setVisibility(View.GONE);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        olp.setMargins(0, UiKit.dp(this, 10), 0, 0);
        openView.setLayoutParams(olp);
        openBadgeView = UiKit.label(this, "");
        openView.addView(openBadgeView);
        openSubjectView = UiKit.body(this, "");
        openSubjectView.setTypeface(null, android.graphics.Typeface.BOLD);
        openView.addView(openSubjectView);
        openFromView = UiKit.label(this, "");
        openView.addView(openFromView);
        openBodyView = UiKit.body(this, "");
        openBodyView.setPadding(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 6));
        openView.addView(openBodyView);
        LinearLayout codeRow = UiKit.row(this);
        openCodeView = UiKit.body(this, "");
        openCodeView.setTextSize(14);
        openCodeView.setTextColor(UiKit.BLUE_DARK);
        openCodeView.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        openCodeView.setLayoutParams(clp);
        codeRow.addView(openCodeView);
        openCopyBtn = UiKit.pillButton(this, Lang.t("Copy Code"),
                UiKit.BLUE, 0xFFFFFFFF);
        UiKit.setIcon(openCopyBtn, this, "copy", 0xFFFFFFFF);
        openCopyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UiKit.copyText(TempMailActivity.this,
                        (String) openCopyBtn.getTag(), Lang.t("Code copied"));
            }
        });
        codeRow.addView(openCopyBtn);
        openView.addView(codeRow);
        openDeleteBtn = UiKit.pillButton(this, Lang.t("Delete"),
                UiKit.RED_BG, 0xFFB91C1C);
        UiKit.setIcon(openDeleteBtn, this, "trash", 0xFFB91C1C);
        openDeleteBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (openMail != null) deleteSaved(openMail);
            }
        });
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        dlp.setMargins(0, UiKit.dp(this, 6), 0, 0);
        openDeleteBtn.setLayoutParams(dlp);
        openView.addView(openDeleteBtn);
        root.addView(openView);

        // ---- Honest status rows for the providers that need a token ----
        TextView otherTitle = UiKit.label(this,
                Lang.t("Not connected — needs a token or a paid account"));
        otherTitle.setPadding(0, UiKit.dp(this, 14), 0, UiKit.dp(this, 4));
        root.addView(otherTitle);
        addStatusRow(root, "Emailnator",
                Lang.t("Unofficial — needs a cookie from its site and is "
                        + "often blocked. Not connected."));
        addStatusRow(root, "EmailOnDeck",
                Lang.t("Needs a PRO account and token. Not connected."));
        addStatusRow(root, "Temp-Mail.io",
                Lang.t("Needs a Premium API key. Not connected."));
        addStatusRow(root, "RingBeta",
                Lang.t("Needs a token; no verified free-mailbox API. "
                        + "Not connected."));

        return scroll;
    }

    /** One provider address row: name + address + small Copy / New. */
    private TextView addAddressRow(LinearLayout root, String name,
            View.OnClickListener onCopy, View.OnClickListener onNew) {
        TextView nameView = UiKit.label(this, name);
        nameView.setPadding(0, UiKit.dp(this, 6), 0, 0);
        root.addView(nameView);
        LinearLayout row = UiKit.row(this);
        TextView addr = UiKit.body(this, Lang.t("Getting an address..."));
        addr.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        addr.setLayoutParams(alp);
        row.addView(addr);
        Button copyBtn = UiKit.pillButton(this, Lang.t("Copy"),
                UiKit.CHIP_OFF, UiKit.INK);
        UiKit.setIcon(copyBtn, this, "copy", UiKit.INK);
        copyBtn.setOnClickListener(onCopy);
        row.addView(copyBtn);
        Button newBtn = UiKit.pillButton(this, Lang.t("New"),
                UiKit.CHIP_OFF, UiKit.INK);
        UiKit.setIcon(newBtn, this, "refresh", UiKit.INK);
        newBtn.setOnClickListener(onNew);
        row.addView(newBtn);
        root.addView(row);
        return addr;
    }

    /** One honest status row: name + what it needs. No button — it
     *  does not work, so nothing pretends it does. */
    private void addStatusRow(LinearLayout root, String name, String note) {
        TextView n = UiKit.body(this, name);
        n.setTypeface(null, android.graphics.Typeface.BOLD);
        n.setPadding(0, UiKit.dp(this, 6), 0, 0);
        root.addView(n);
        TextView t = UiKit.label(this, note);
        root.addView(t);
    }

    // ---------- Saved store (local, capped, newest first) ----------

    private void loadSaved() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        gmSid = p.getString(KEY_SID, "");
        gmAddr = p.getString(KEY_ADDR, "");
        mdName = p.getString(KEY_MD_NAME, "");
        miName = p.getString(KEY_MI_NAME, "");
    }

    private void saveNames() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_MD_NAME, mdName)
                .putString(KEY_MI_NAME, miName)
                .apply();
    }

    private void saveGmSession(String sid, String addr) {
        gmSid = sid == null ? "" : sid;
        gmAddr = addr == null ? "" : addr;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_SID, gmSid)
                .putString(KEY_ADDR, gmAddr)
                .apply();
    }

    private List<SavedMail> loadSavedList() {
        List<SavedMail> out = new ArrayList<SavedMail>();
        String raw = getSharedPreferences(PREFS, MODE_PRIVATE)
                .getString(KEY_SAVED, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                SavedMail m = new SavedMail();
                m.provider = o.optString("provider", "");
                m.id = o.optString("id", "");
                m.from = o.optString("from", "");
                m.subject = o.optString("subject", "");
                m.date = o.optString("date", "");
                m.body = o.optString("body", "");
                m.timeMs = o.optLong("timeMs", 0);
                out.add(m);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    private void storeSavedList(List<SavedMail> list) {
        while (list.size() > MAX_SAVED) list.remove(list.size() - 1);
        JSONArray arr = new JSONArray();
        for (SavedMail m : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("provider", m.provider);
                o.put("id", m.id);
                o.put("from", m.from);
                o.put("subject", m.subject);
                o.put("date", m.date);
                o.put("body", m.body);
                o.put("timeMs", m.timeMs);
                arr.put(o);
            } catch (Exception ignored) {
            }
        }
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_SAVED, arr.toString()).apply();
    }

    /** Merge fresh messages into the saved list (dedupe by provider +
     *  id), newest first. */
    private void mergeSaved(List<SavedMail> fresh) {
        if (fresh.isEmpty()) return;
        List<SavedMail> all = loadSavedList();
        for (SavedMail m : fresh) {
            boolean seen = false;
            for (SavedMail e : all) {
                if (e.provider.equals(m.provider) && e.id.equals(m.id)) {
                    seen = true;
                    break;
                }
            }
            if (!seen) all.add(0, m);
        }
        // Newest first by fetch time.
        for (int i = 0; i < all.size(); i++) {
            for (int j = i + 1; j < all.size(); j++) {
                if (all.get(j).timeMs > all.get(i).timeMs) {
                    SavedMail t = all.get(i);
                    all.set(i, all.get(j));
                    all.set(j, t);
                }
            }
        }
        storeSavedList(all);
    }

    private void deleteSaved(SavedMail m) {
        List<SavedMail> all = loadSavedList();
        List<SavedMail> kept = new ArrayList<SavedMail>();
        for (SavedMail e : all) {
            if (e.provider.equals(m.provider) && e.id.equals(m.id)) continue;
            kept.add(e);
        }
        storeSavedList(kept);
        openMail = null;
        openView.setVisibility(View.GONE);
        showSaved();
        setStatus(Lang.t("Deleted"));
    }

    private static String newName() {
        Random r = new Random();
        StringBuilder sb = new StringBuilder("taker");
        for (int i = 0; i < 6; i++) sb.append(r.nextInt(10));
        return sb.toString();
    }

    private String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    // ---------- GuerrillaMail (kept exactly: same API, same keys) ----------

    private void generateGmAddress() {
        if (busy) return;
        busy = true;
        setStatus(Lang.t("Getting an address..."));
        final String restoreSid = gmSid;
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = GM_BASE + "?f=get_email_address";
                    if (restoreSid.length() > 0) {
                        url += "&sid_token=" + enc(restoreSid);
                    }
                    ApiClient.Result r = new ApiClient().publicGet(url);
                    if (r.code != 200) throw new Exception("HTTP " + r.code);
                    JSONObject j = new JSONObject(r.body);
                    String addr = j.optString("email_addr", "");
                    String sid = j.optString("sid_token", "");
                    if (addr.length() == 0 || sid.length() == 0) {
                        throw new Exception("empty reply");
                    }
                    final String fAddr = addr;
                    final String fSid = sid;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            saveGmSession(fSid, fAddr);
                            gmAddrView.setText(fAddr);
                            setStatus(Lang.t("Address ready"));
                            refreshAll();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            setStatus(Lang.t("Could not get an address: ")
                                    + diag(e));
                        }
                    });
                }
            }
        }).start();
    }

    // ---------- Refresh all three providers (one background thread) ----------

    private void refreshAll() {
        if (busy) return;
        busy = true;
        setStatus(Lang.t("Checking inboxes..."));
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<SavedMail> fresh = new ArrayList<SavedMail>();
                final StringBuilder errs = new StringBuilder();
                // GuerrillaMail
                try {
                    if (gmSid.length() > 0) {
                        ApiClient.Result r = new ApiClient().publicGet(
                                GM_BASE + "?f=check_email&seq=0"
                                + "&sid_token=" + enc(gmSid));
                        if (r.code == 200) {
                            JSONArray list = new JSONObject(r.body)
                                    .optJSONArray("list");
                            if (list != null) {
                                for (int i = 0; i < list.length(); i++) {
                                    JSONObject m = list.optJSONObject(i);
                                    if (m == null) continue;
                                    SavedMail it = new SavedMail();
                                    it.provider = "GM";
                                    it.id = String.valueOf(
                                            m.optInt("mail_id", 0));
                                    it.subject = m.optString(
                                            "mail_subject", "");
                                    it.from = m.optString("mail_from", "");
                                    it.date = m.optString("mail_date", "");
                                    it.body = "";
                                    it.timeMs = System.currentTimeMillis();
                                    fresh.add(it);
                                }
                            }
                        } else {
                            errs.append("GuerrillaMail HTTP ")
                                    .append(r.code).append("; ");
                        }
                    }
                } catch (Exception e) {
                    errs.append("GuerrillaMail ").append(diag(e)).append("; ");
                }
                // MailDrop (GraphQL, keyless)
                try {
                    JSONObject q = new JSONObject();
                    q.put("query",
                            "{ inbox(mailbox:\\\"" + mdName + "\\\") "
                            + "{ id headerfrom subject date data html } }");
                    ApiClient.Result r = new ApiClient()
                            .publicPost(MD_GRAPHQL, q.toString());
                    if (r.code == 200) {
                        JSONObject data = new JSONObject(r.body)
                                .optJSONObject("data");
                        JSONArray inbox = data == null ? null
                                : data.optJSONArray("inbox");
                        if (inbox != null) {
                            for (int i = 0; i < inbox.length(); i++) {
                                JSONObject m = inbox.optJSONObject(i);
                                if (m == null) continue;
                                SavedMail it = new SavedMail();
                                it.provider = "MD";
                                it.id = m.optString("id", "");
                                it.subject = m.optString("subject", "");
                                it.from = m.optString("headerfrom", "");
                                it.date = m.optString("date", "");
                                String dataText = m.optString("data", "");
                                it.body = dataText.length() > 0 ? dataText
                                        : stripHtml(m.optString("html", ""));
                                it.timeMs = System.currentTimeMillis();
                                fresh.add(it);
                            }
                        }
                    } else {
                        errs.append("MailDrop HTTP ").append(r.code)
                                .append("; ");
                    }
                } catch (Exception e) {
                    errs.append("MailDrop ").append(diag(e)).append("; ");
                }
                // Mailinator public domain (list; fetch on open)
                try {
                    ApiClient.Result r = new ApiClient().publicGet(
                            MI_BASE + "/" + enc(miName));
                    if (r.code == 200) {
                        JSONArray msgs = new JSONObject(r.body)
                                .optJSONArray("msgs");
                        if (msgs != null) {
                            for (int i = 0; i < msgs.length(); i++) {
                                JSONObject m = msgs.optJSONObject(i);
                                if (m == null) continue;
                                SavedMail it = new SavedMail();
                                it.provider = "MI";
                                it.id = m.optString("id", "");
                                it.subject = m.optString("subject", "");
                                it.from = m.optString("from", "");
                                long t = m.optLong("time", 0);
                                it.date = t > 0
                                        ? new java.util.Date(t).toString() : "";
                                it.body = "";
                                it.timeMs = System.currentTimeMillis();
                                fresh.add(it);
                            }
                        }
                    } else {
                        errs.append("Mailinator HTTP ").append(r.code)
                                .append("; ");
                    }
                } catch (Exception e) {
                    errs.append("Mailinator ").append(diag(e)).append("; ");
                }
                final String errText = errs.toString();
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        mergeSaved(fresh);
                        showSaved();
                        if (errText.length() > 0) {
                            setStatus(Lang.t("Some inboxes failed: ")
                                    + errText);
                        } else if (fresh.isEmpty()) {
                            setStatus(Lang.t("No new messages"));
                        } else {
                            setStatus(Lang.tf("%d new message(s)",
                                    fresh.size()));
                        }
                    }
                });
            }
        }).start();
    }

    // ---------- Saved inbox UI ----------

    private void showSaved() {
        savedList.removeAllViews();
        openView.setVisibility(View.GONE);
        List<SavedMail> all = loadSavedList();
        if (all.isEmpty()) {
            TextView empty = UiKit.label(this,
                    Lang.t("No saved messages yet — refresh to check"));
            savedList.addView(empty);
            return;
        }
        for (int i = 0; i < all.size(); i++) {
            final SavedMail m = all.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 6),
                    UiKit.dp(this, 2), UiKit.dp(this, 6));
            TextView subj = UiKit.body(this,
                    "[" + m.provider + "] "
                    + (m.subject.length() > 0 ? m.subject
                            : Lang.t("(no subject)")));
            subj.setTypeface(null, android.graphics.Typeface.BOLD);
            row.addView(subj);
            TextView meta = UiKit.label(this,
                    (m.from.length() > 0 ? m.from : Lang.t("unknown"))
                    + (m.date.length() > 0 ? "  ·  " + m.date : ""));
            row.addView(meta);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSaved(m);
                }
            });
            savedList.addView(row);
        }
    }

    private void openSaved(final SavedMail m) {
        openMail = m;
        if (m.body.length() > 0) {
            showOpen(m);
            return;
        }
        // Body not saved yet — fetch it from the provider.
        if (busy) return;
        busy = true;
        setStatus(Lang.t("Opening message..."));
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = fetchBody(m);
                    final String fBody = body;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            if (fBody != null) {
                                m.body = fBody;
                                updateSavedBody(m);
                            }
                            showOpen(m);
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            busy = false;
                            setStatus(Lang.t("Could not open message: ")
                                    + diag(e));
                            showOpen(m);
                        }
                    });
                }
            }
        }).start();
    }

    /** Fetch a full body on demand. GuerrillaMail: fetch_email.
     *  Mailinator: message fetch, parsed defensively (shape was not
     *  verified live — best-effort). MailDrop bodies arrive with the
     *  list, so this is not used for MD. */
    private String fetchBody(SavedMail m) throws Exception {
        if ("GM".equals(m.provider)) {
            ApiClient.Result r = new ApiClient().publicGet(
                    GM_BASE + "?f=fetch_email&email_id=" + enc(m.id)
                    + "&sid_token=" + enc(gmSid));
            if (r.code != 200) throw new Exception("HTTP " + r.code);
            JSONObject j = new JSONObject(r.body);
            return stripHtml(j.optString("mail_body", ""));
        }
        if ("MI".equals(m.provider)) {
            ApiClient.Result r = new ApiClient().publicGet(
                    MI_BASE + "/" + enc(miName) + "/messages/"
                    + enc(m.id));
            if (r.code != 200) throw new Exception("HTTP " + r.code);
            JSONObject j = new JSONObject(r.body);
            JSONObject data = j.optJSONObject("data");
            if (data != null) {
                JSONArray parts = data.optJSONArray("parts");
                if (parts != null && parts.length() > 0) {
                    String b = parts.optJSONObject(0).optString("body", "");
                    if (b.length() > 0) return stripHtml(b);
                }
                String b = data.optString("body", "");
                if (b.length() > 0) return stripHtml(b);
            }
            String b = j.optString("body", "");
            if (b.length() > 0) return stripHtml(b);
            return j.optString("text", "");
        }
        return "";
    }

    private void updateSavedBody(SavedMail m) {
        List<SavedMail> all = loadSavedList();
        for (SavedMail e : all) {
            if (e.provider.equals(m.provider) && e.id.equals(m.id)) {
                e.body = m.body;
                break;
            }
        }
        storeSavedList(all);
    }

    private void showOpen(SavedMail m) {
        openView.setVisibility(View.VISIBLE);
        openBadgeView.setText("[" + m.provider + "]");
        openSubjectView.setText(
                m.subject.length() > 0 ? m.subject : Lang.t("(no subject)"));
        openFromView.setText(m.from);
        openBodyView.setText(m.body.length() > 0 ? m.body
                : Lang.t("(empty message)"));
        String code = extractDigits(m.body);
        if (code.length() > 0) {
            openCodeView.setText(Lang.t("Code: ") + code);
            openCopyBtn.setTag(code);
            openCopyBtn.setVisibility(View.VISIBLE);
        } else {
            openCodeView.setText(Lang.t("No code in this message"));
            openCopyBtn.setTag("");
            openCopyBtn.setVisibility(View.GONE);
        }
        setStatus(Lang.t("Message opened"));
    }

    private void setStatus(final String s) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (statusView != null) statusView.setText(s);
            }
        });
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

    /** Bodies/excerpts arrive HTML-escaped and wrapped in tags — strip
     *  them so the user reads plain text. */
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
