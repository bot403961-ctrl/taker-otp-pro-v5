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
 * API ONLY — no links, no WebView, no site buttons. Four providers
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
 *  3. RingBeta — POST https://ringbeta.com/action/mailbox/create
 *     (no auth at all) -> {email, token, expire}; list + detail
 *     with Bearer <mailbox token>. Verified live from this VM
 *     2026-12-10: create returned a real nancyviaene24@hotmail.com
 *     + token + 24h expiry, list returned {"messages":[],"count":0}.
 *     NOT the developer API (that one is purchased mailboxes only).
 *     Address + token + expiry saved in prefs rb_addr / rb_token /
 *     rb_expire; regenerated automatically when expired.
 *
 * The other 3 providers the user approved ("خلي ديل") need a
 * token/cookie/paid key and are NOT on this screen: Emailnator
 * (unofficial, needs an XSRF cookie; Cloudflare may 403),
 * EmailOnDeck (PRO account + token), Temp-Mail.io (Premium key).
 * They stay in his 14-site list, but this screen is an inbox
 * screen, not a list of statuses.
 *
 * INBOX (6.1.10, fixed 6.1.12, hardened 6.1.13): ONE provider at a
 * time, exactly like the temp-mail websites he showed: small
 * provider chips with each provider's REAL brand icon (6.1.13),
 * ONE auto-generated address + Copy + New, a live auto-refresh
 * countdown, and the LIVE inbox for THAT address below it — newest
 * first, tap to open the body + extracted code + Copy Code,
 * "No messages yet" when empty. Messages are still saved locally
 * (SharedPreferences, capped at 100) so the inbox survives
 * rotation; delete removes the saved copy (by him). A provider
 * that fails to answer shows ONE small line under ITS inbox only —
 * never a wall of errors. 6.1.13 error fixes: MailDrop retries once
 * (its server is slow, 18–60s/query, and sometimes answers 400
 * under load) and keyless calls get a 45s timeout; MailDrop is
 * fetched through a hidden real-Chromium WebView because its
 * Cloudflare 400s HttpURLConnection while a real browser gets 200
 * (verified from the VM 2026-12-10) — plain HTTP stays the
 * fallback. 6.1.14: address generation has its OWN flag
 * (genBusy) — before, it shared `busy` with the inbox refresh,
 * and since 6.1.13 a refresh can hold `busy` for 10s+ (hidden
 * WebView) while the 30s countdown keeps firing, so pressing NEW
 * on RingBeta / GuerrillaMail silently did nothing while MailDrop
 * (local rename, no flag) still renewed. NEW now always
 * works; if a refresh is running, the new address's inbox is
 * fetched right after it (refreshPending). 6.1.15: modern smart
 * window — header row (NOT a card) with the provider's real icon
 * + name, a small glowing LIVE lamp (green + pulsing while the
 * provider answers, red + still on error) and the message count;
 * rows are clean with dividers, press ripple, NEW badge + bold
 * subject for just-arrived messages, a chevron, and a slide-in
 * animation. 6.1.15 also had a dialog-activity "float" mode —
 * REMOVED in 6.1.16: he said it was NOT a real floating window
 * like Facebook/WhatsApp/Instagram (it never floated over other
 * apps). The REAL floats are back in MainActivity's row (6.1.16):
 * the temp-mail sites + Telegram Web + TikTok as true FloatWindow
 * overlays, like Facebook's.
 * The 3 not-connected providers (Emailnator / EmailOnDeck /
 * Temp-Mail.io) are NOT on this screen: it is an inbox screen,
 * not a list. Nothing is fetched through a link — the hidden
 * WebView is used only for the MailDrop fetch. 6.1.23:
 * Mailinator is REMOVED entirely (his order — Cloudflare-blocked
 * in the float and 403 in-app since 6.1.13).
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
    private static final String KEY_RB_ADDR = "rb_addr";
    private static final String KEY_RB_TOKEN = "rb_token";
    private static final String KEY_RB_EXPIRE = "rb_expire";
    private static final String KEY_PROVIDER = "provider";
    private static final String KEY_SAVED = "saved_mail";
    private static final int MAX_SAVED = 100;

    private static final String GM_BASE =
            "https://api.guerrillamail.com/ajax.php";
    private static final String MD_GRAPHQL = "https://api.maildrop.cc/graphql";
    private static final String RB_BASE = "https://ringbeta.com/action/mailbox";

    private TextView statusView;
    private TextView countdownView;
    private TextView addrView;
    private TextView mdNoteView;
    private TextView inboxErrView;
    private LinearLayout providerChipsRow;
    private android.widget.HorizontalScrollView chipScrollView;
    private java.util.List<Button> providerChipBtns =
            new java.util.ArrayList<Button>();
    private android.webkit.WebView hiddenWebView;
    // 6.1.15: modern smart inbox header (NOT a card): the selected
    // provider's real icon + name, a small glowing LIVE lamp, and
    // the message count.
    private android.widget.ImageView inboxIconView;
    private TextView inboxNameView;
    private View liveDotView;
    private TextView liveLabelView;
    private TextView inboxCountView;
    private android.animation.ObjectAnimator livePulse;
    private java.util.HashSet<String> lastShownIds =
            new java.util.HashSet<String>();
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
    private String rbAddr = "";
    private String rbToken = "";
    private long rbExpire = 0;
    private String selProvider = "RB";
    private String gmErr = "";
    private String mdErr = "";
    private String rbErr = "";
    private int countdownSec = 30;
    private boolean busy = false;
    // 6.1.14: address generation has its OWN flag. Before, it shared
    // `busy` with the inbox refresh — and since 6.1.13 a refresh can
    // hold `busy` for 20s+ (hidden WebView) while the countdown
    // keeps firing, so pressing NEW on RingBeta/GuerrillaMail silently
    // did nothing. MailDrop renames locally (no flag), so
    // only RB/GM looked broken. NEW must always work.
    private boolean genBusy = false;
    // A new address was generated while a refresh ran — run once more
    // with the new address when the running refresh finishes.
    private boolean refreshPending = false;
    private SavedMail openMail;

    /** One saved message, merged across providers. */
    private static class SavedMail {
        String provider; // GM / MD / RB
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
        }
        // 6.1.7: any stored "taker..." name is replaced once with a fresh
        // random name — he never asked for his name in the address.
        if (mdName.length() == 0 || mdName.startsWith("taker")) mdName = newName();
        saveNames();
        // 6.1.8: RingBeta mailbox is generated by the backend itself
        // (a real address like nancyviaene24@hotmail.com) — regenerate
        // when missing or expired (24h).
        if (rbAddr.length() == 0
                || rbExpire * 1000L < System.currentTimeMillis()) {
            generateRbAddress();
        }
        showProvider();
        refreshAll();
    }

    @Override
    protected void onDestroy() {
        if (hiddenWebView != null) {
            try {
                hiddenWebView.stopLoading();
                hiddenWebView.destroy();
            } catch (Exception ignored) {
            }
            hiddenWebView = null;
        }
        super.onDestroy();
    }


    // ---------- UI (flat, no cards, uniform sizes) ----------

    private View buildUi() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout root = UiKit.screen(this);
        scroll.addView(root);

        root.addView(UiKit.title(this, Lang.t("Temp Mail")));
        // 6.1.23: explicit Back — the system back works too, but a
        // visible button means never hunting for the way back.
        Button backBtn = UiKit.iconButton(this, Lang.t("Back"), 0,
                UiKit.INK, "back", UiKit.INK);
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        root.addView(backBtn);
        TextView sub = UiKit.label(this, Lang.t(
                "One inbox for the providers with a real API. "
                + "Messages are saved here; delete the ones you do not want."));
        sub.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        root.addView(sub);

        // ---- 6.1.10: ONE provider at a time, exactly like the
        // temp-mail websites: small provider chips, ONE address
        // (auto-generated, never typed), Copy + New, countdown,
        // and the LIVE inbox for that address below. No stacked
        // addresses, no merged "saved" list, no error wall.
        chipScrollView = new android.widget.HorizontalScrollView(this);
        chipScrollView.setHorizontalScrollBarEnabled(false);
        providerChipsRow = new LinearLayout(this);
        providerChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        // Provider names are Latin — keep the row left-to-right so the
        // first chip (RingBeta) is never cut off at the screen edge.
        providerChipsRow.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        chipScrollView.addView(providerChipsRow);
        root.addView(chipScrollView);

        LinearLayout addrRow = UiKit.row(this);
        addrRow.setPadding(0, UiKit.dp(this, 8), 0, 0);
        addrView = UiKit.body(this, Lang.t("Getting an address..."));
        addrView.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        addrView.setLayoutParams(alp);
        addrRow.addView(addrView);
        Button copyBtn = UiKit.pillButton(this, Lang.t("Copy"),
                UiKit.CHIP_OFF, UiKit.INK);
        UiKit.setIcon(copyBtn, this, "copy", UiKit.INK);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UiKit.copyText(TempMailActivity.this, currentAddress(),
                        Lang.t("Address copied"));
            }
        });
        addrRow.addView(copyBtn);
        Button newBtn = UiKit.pillButton(this, Lang.t("New"),
                UiKit.CHIP_OFF, UiKit.INK);
        UiKit.setIcon(newBtn, this, "refresh", UiKit.INK);
        newBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                newAddress();
            }
        });
        addrRow.addView(newBtn);
        root.addView(addrRow);

        mdNoteView = UiKit.label(this, Lang.t(
                "MailDrop inbox is PUBLIC — anyone with the name can read "
                + "it. Max 10 messages, deleted after 24 hours."));
        mdNoteView.setPadding(0, UiKit.dp(this, 2), 0, UiKit.dp(this, 6));
        mdNoteView.setVisibility(View.GONE);
        root.addView(mdNoteView);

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

        // 6.1.8: live countdown like the temp-mail websites.
        countdownView = UiKit.label(this, "");
        countdownView.setPadding(0, UiKit.dp(this, 4), 0, 0);
        countdownView.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
        root.addView(countdownView);

        statusView = UiKit.label(this, "");
        statusView.setPadding(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 4));
        root.addView(statusView);

        // ---- Live inbox for the selected address ----
        // 6.1.15: modern smart header — real icon + name + a small
        // glowing LIVE lamp + count. NOT a card: a clean row, like
        // everything else in the app.
        LinearLayout inboxHeader = new LinearLayout(this);
        inboxHeader.setOrientation(LinearLayout.HORIZONTAL);
        inboxHeader.setGravity(android.view.Gravity.CENTER_VERTICAL);
        inboxHeader.setPadding(0, UiKit.dp(this, 10), 0, UiKit.dp(this, 4));
        inboxIconView = new android.widget.ImageView(this);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
                UiKit.dp(this, 18), UiKit.dp(this, 18));
        iconLp.setMargins(0, 0, UiKit.dp(this, 6), 0);
        inboxIconView.setLayoutParams(iconLp);
        inboxHeader.addView(inboxIconView);
        inboxNameView = UiKit.body(this, "");
        inboxNameView.setTypeface(null, android.graphics.Typeface.BOLD);
        inboxHeader.addView(inboxNameView);
        liveDotView = new View(this);
        android.graphics.drawable.GradientDrawable dot =
                new android.graphics.drawable.GradientDrawable();
        dot.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        dot.setColor(0xFF22C55E);
        liveDotView.setBackground(dot);
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(
                UiKit.dp(this, 10), UiKit.dp(this, 10));
        dotLp.setMargins(UiKit.dp(this, 10), 0, UiKit.dp(this, 4), 0);
        liveDotView.setLayoutParams(dotLp);
        inboxHeader.addView(liveDotView);
        liveLabelView = UiKit.label(this, Lang.t("live"));
        liveLabelView.setTextColor(0xFF22C55E);
        inboxHeader.addView(liveLabelView);
        inboxCountView = UiKit.label(this, "");
        inboxCountView.setPadding(UiKit.dp(this, 8), 0, 0, 0);
        inboxHeader.addView(inboxCountView);
        root.addView(inboxHeader);
        inboxErrView = UiKit.label(this, "");
        inboxErrView.setPadding(0, UiKit.dp(this, 2), 0, UiKit.dp(this, 2));
        inboxErrView.setVisibility(View.GONE);
        root.addView(inboxErrView);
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

        // 6.1.17: hidden real-browser WebView — MailDrop's API sits
        // behind Cloudflare and 400s HttpURLConnection while a real
        // browser gets 200. 1x1, invisible, never shown; used only
        // to fetch the MailDrop inbox JSON. Plain HTTP stays the
        // fallback when it returns nothing.
        try {
            hiddenWebView = new android.webkit.WebView(this);
            hiddenWebView.getSettings().setJavaScriptEnabled(true);
            hiddenWebView.getSettings().setDomStorageEnabled(true);
            hiddenWebView.setVisibility(View.INVISIBLE);
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                    UiKit.dp(this, 1), UiKit.dp(this, 1));
            hiddenWebView.setLayoutParams(wlp);
            root.addView(hiddenWebView);
        } catch (Exception ignored) {
            hiddenWebView = null;
        }

        return scroll;
    }

    /** Provider chips: RingBeta first (the site he showed), then the
     *  other working providers. Tapping one shows its address + its
     *  live inbox. The choice is remembered. */
    private void paintProviderChips() {
        providerChipsRow.removeAllViews();
        providerChipBtns.clear();
        String[] codes = {"RB", "GM", "MD"};
        String[] names = {"RingBeta", "GuerrillaMail", "MailDrop"};
        String[] icons = {"ic_float_ringbeta", "ic_float_guerrillamail",
                "ic_float_maildrop"};
        for (int i = 0; i < codes.length; i++) {
            final String code = codes[i];
            boolean sel = code.equals(selProvider);
            Button b = UiKit.pillButton(this, names[i],
                    sel ? UiKit.BLUE : UiKit.CHIP_OFF,
                    sel ? 0xFFFFFFFF : UiKit.INK);
            // 6.1.13: each provider chip carries its REAL brand icon.
            UiKit.setBrandIcon(b, this, icons[i], 14);
            // The app theme forces buttons to ALL CAPS — provider names
            // are proper nouns, keep their normal case.
            b.setAllCaps(false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.setMargins(0, 0, UiKit.dp(this, 4), 0);
            b.setLayoutParams(lp);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    selProvider = code;
                    saveProvider();
                    showProvider();
                }
            });
            providerChipBtns.add(b);
            providerChipsRow.addView(b);
        }
    }

    private int indexOfProvider(String provider) {
        String[] codes = {"RB", "GM", "MD"};
        for (int i = 0; i < codes.length; i++) {
            if (codes[i].equals(provider)) return i;
        }
        return 0;
    }

    private void showProvider() {
        paintProviderChips();
        // Scroll the selected chip fully into view.
        final int selIndex = indexOfProvider(selProvider);
        if (chipScrollView != null && selIndex >= 0
                && selIndex < providerChipBtns.size()) {
            final Button selBtn = providerChipBtns.get(selIndex);
            chipScrollView.post(new Runnable() {
                @Override
                public void run() {
                    chipScrollView.scrollTo(
                            Math.max(0, selBtn.getLeft() - UiKit.dp(
                                    TempMailActivity.this, 4)), 0);
                }
            });
        }
        String addr = currentAddress();
        addrView.setText(addr.length() > 0 ? addr
                : Lang.t("Getting an address..."));
        mdNoteView.setVisibility("MD".equals(selProvider)
                ? View.VISIBLE : View.GONE);
        showInbox();
    }

    private String currentAddress() {
        if ("GM".equals(selProvider)) return gmAddr;
        if ("MD".equals(selProvider)) return mdName + "@maildrop.cc";
        return rbAddr;
    }

    private void newAddress() {
        if ("GM".equals(selProvider)) {
            generateGmAddress();
            return;
        }
        if ("MD".equals(selProvider)) {
            mdName = newName();
            saveNames();
            clearProviderSaved("MD");
            showProvider();
            refreshAll();
            return;
        }
        clearProviderSaved("RB");
        generateRbAddress();
    }

    private void saveProvider() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_PROVIDER, selProvider).apply();
    }

    // ---------- Saved store (local, capped, newest first) ----------

    private void loadSaved() {
        SharedPreferences p = getSharedPreferences(PREFS, MODE_PRIVATE);
        gmSid = p.getString(KEY_SID, "");
        gmAddr = p.getString(KEY_ADDR, "");
        mdName = p.getString(KEY_MD_NAME, "");
        rbAddr = p.getString(KEY_RB_ADDR, "");
        rbToken = p.getString(KEY_RB_TOKEN, "");
        rbExpire = p.getLong(KEY_RB_EXPIRE, 0);
        selProvider = p.getString(KEY_PROVIDER, "RB");
        if (!"GM".equals(selProvider) && !"MD".equals(selProvider)
                && !"RB".equals(selProvider)) {
            selProvider = "RB";
        }
    }

    private void saveNames() {
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_MD_NAME, mdName)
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

    private void saveRbSession(String addr, String token, long expire) {
        rbAddr = addr == null ? "" : addr;
        rbToken = token == null ? "" : token;
        rbExpire = expire;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putString(KEY_RB_ADDR, rbAddr)
                .putString(KEY_RB_TOKEN, rbToken)
                .putLong(KEY_RB_EXPIRE, rbExpire)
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

    /** A new address gets a fresh empty inbox, like the temp-mail
     *  websites: drop this provider's saved messages (they belong to
     *  the old address). */
    private void clearProviderSaved(String provider) {
        List<SavedMail> all = loadSavedList();
        List<SavedMail> kept = new ArrayList<SavedMail>();
        for (SavedMail e : all) {
            if (e.provider.equals(provider)) continue;
            kept.add(e);
        }
        storeSavedList(kept);
        if (openMail != null && openMail.provider.equals(provider)) {
            openMail = null;
            openView.setVisibility(View.GONE);
        }
        showInbox();
    }

    // ---------- RingBeta (6.1.8: REAL, verified live 2026-12-10) ----------
    // Free temp mailbox: POST /action/mailbox/create with NO auth at
    // all returns a real address (e.g. nancyviaene24@hotmail.com) +
    // a mailbox token + 24h expiry. This is the site's own internal
    // API — NOT the developer API (purchased mailboxes only) and NOT
    // a mock: create + list were both tested live from this VM
    // before wiring. If create ever fails, the row says so honestly.

    private void generateRbAddress() {
        if (genBusy) return;
        genBusy = true;
        setStatus(Lang.t("Generating mailbox..."));
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject q = new JSONObject();
                    q.put("lang", "en");
                    q.put("email", "");
                    q.put("token", "");
                    ApiClient.Result r = new ApiClient().publicPostBearer(
                            RB_BASE + "/create", q.toString(), "");
                    if (r.code != 200) throw new Exception("HTTP " + r.code);
                    JSONObject j = new JSONObject(r.body);
                    if (!j.optBoolean("status", false)) {
                        throw new Exception(j.optString("msg", "failed"));
                    }
                    JSONObject d = j.optJSONObject("data");
                    if (d == null) throw new Exception("empty reply");
                    String addr = d.optString("email", "");
                    String tok = d.optString("token", "");
                    long exp = d.optLong("expire", 0);
                    if (addr.length() == 0 || tok.length() == 0) {
                        throw new Exception("empty reply");
                    }
                    final String fAddr = addr;
                    final String fTok = tok;
                    final long fExp = exp;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            genBusy = false;
                            saveRbSession(fAddr, fTok, fExp);
                            if ("RB".equals(selProvider)) addrView.setText(fAddr);
                            setStatus(Lang.t("Address ready"));
                            // A refresh may be running — ask for one more
                            // with the new address when it finishes.
                            refreshPending = true;
                            refreshAll();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            genBusy = false;
                            setStatus(Lang.t("Could not get an address: ")
                                    + diag(e));
                        }
                    });
                }
            }
        }).start();
    }

    // 6.1.8: live countdown like the temp-mail websites — ticks every
    // second, refreshes at 0, resets to 30. Only while this screen
    // is open.
    private final android.os.Handler inboxHandler = new android.os.Handler();
    private final Runnable inboxAutoRefresh = new Runnable() {
        @Override
        public void run() {
            countdownSec--;
            if (countdownSec <= 0) {
                countdownSec = 30;
                refreshAll();
            }
            if (countdownView != null) {
                countdownView.setText(
                        Lang.tf("Auto refreshing in %d s", countdownSec));
            }
            inboxHandler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        countdownSec = 30;
        if (countdownView != null) {
            countdownView.setText(
                    Lang.tf("Auto refreshing in %d s", countdownSec));
        }
        inboxHandler.postDelayed(inboxAutoRefresh, 1000);
        startLivePulse();
    }

    @Override
    protected void onPause() {
        stopLivePulse();
        inboxHandler.removeCallbacks(inboxAutoRefresh);
        super.onPause();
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
        showInbox();
        setStatus(Lang.t("Deleted"));
    }

    // 6.1.7: fully random names, like the temp-mail websites — 8 random
    // letters + 2 digits, NO "taker" prefix. He never types a name and
    // never wants his name in the address; the app generates it itself.
    private static String newName() {
        Random r = new Random();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) sb.append((char) ('a' + r.nextInt(26)));
        for (int i = 0; i < 2; i++) sb.append(r.nextInt(10));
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
        if (genBusy) return;
        genBusy = true;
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
                            genBusy = false;
                            saveGmSession(fSid, fAddr);
                            if ("GM".equals(selProvider)) addrView.setText(fAddr);
                            setStatus(Lang.t("Address ready"));
                            // A refresh may be running — ask for one more
                            // with the new address when it finishes.
                            refreshPending = true;
                            refreshAll();
                        }
                    });
                } catch (final Exception e) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            genBusy = false;
                            setStatus(Lang.t("Could not get an address: ")
                                    + diag(e));
                        }
                    });
                }
            }
        }).start();
    }

    // ---------- Refresh all three providers (one background thread) ----------

    private interface MdCallback {
        void onResult(List<SavedMail> messages);
    }

    /** Parse a MailDrop GraphQL inbox JSON body into SavedMail items
     *  (shared by the HTTP fetch and the WebView fetch, 6.1.17). */
    private void parseMdJson(String body, List<SavedMail> out) {
        try {
            JSONObject data = new JSONObject(body).optJSONObject("data");
            JSONArray inbox = data == null ? null
                    : data.optJSONArray("inbox");
            if (inbox == null) return;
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
                out.add(it);
            }
        } catch (Exception ignored) {
        }
    }

    /** Fetch the MailDrop inbox through the real Chromium WebView.
     *  6.1.17: MailDrop's API sits behind Cloudflare (verified
     *  2026-12-10: CF-RAY header) and answers HttpURLConnection
     *  with 400 while the identical request from a real browser
     *  gets 200 — the block is the TLS fingerprint, not the
     *  request. So the hidden WebView does a real-browser fetch()
     *  POST from a data page (base URL api.maildrop.cc, same
     *  origin) and hands the JSON back through document.title.
     *  Calls back with the parsed messages, or null when the
     *  WebView could not get them (the caller then falls back to
     *  plain HTTP). */
    private void fetchMdViaWebView(final MdCallback cb) {
        if (hiddenWebView == null) {
            cb.onResult(null);
            return;
        }
        // Mailbox names are app-generated [a-z0-9]; anything else is
        // refused rather than spliced into JavaScript.
        if (mdName == null || !mdName.matches("[a-z0-9]+")) {
            cb.onResult(null);
            return;
        }
        final android.os.Handler handler = new android.os.Handler();
        final boolean[] done = new boolean[]{false};
        final Runnable timeout = new Runnable() {
            @Override
            public void run() {
                if (done[0]) return;
                done[0] = true;
                cb.onResult(null);
            }
        };
        handler.postDelayed(timeout, 20000);
        final Runnable[] poll = new Runnable[1];
        poll[0] = new Runnable() {
            @Override
            public void run() {
                if (done[0]) return;
                try {
                    hiddenWebView.evaluateJavascript(
                            "(function(){return document.title;})()",
                            new android.webkit.ValueCallback<String>() {
                                @Override
                                public void onReceiveValue(String value) {
                                    if (done[0]) return;
                                    String title = unescapeJsString(value);
                                    if (title != null
                                            && title.startsWith("MDOK:")) {
                                        done[0] = true;
                                        handler.removeCallbacks(timeout);
                                        int sep = title.indexOf(':', 5);
                                        int status = 0;
                                        try {
                                            status = Integer.parseInt(
                                                    title.substring(5, sep));
                                        } catch (Exception ignored) {
                                        }
                                        String body = sep >= 0
                                                ? title.substring(sep + 1)
                                                : "";
                                        if (status == 200
                                                && body.length() > 0) {
                                            List<SavedMail> out =
                                                    new ArrayList<SavedMail>();
                                            parseMdJson(body, out);
                                            cb.onResult(out);
                                        } else {
                                            cb.onResult(null);
                                        }
                                    } else if (title != null
                                            && title.startsWith("MDERR:")) {
                                        done[0] = true;
                                        handler.removeCallbacks(timeout);
                                        cb.onResult(null);
                                    } else {
                                        handler.postDelayed(poll[0], 500);
                                    }
                                }
                            });
                } catch (Exception ignored) {
                    if (!done[0]) {
                        done[0] = true;
                        handler.removeCallbacks(timeout);
                        cb.onResult(null);
                    }
                }
            }
        };
        try {
            hiddenWebView.setWebViewClient(new android.webkit.WebViewClient() {
            });
            String page = "<html><body><script>"
                    + "fetch('https://api.maildrop.cc/graphql',"
                    + "{method:'POST',headers:{'Content-Type':'application/json',"
                    + "'Accept':'application/json'},"
                    + "body:JSON.stringify({query:'{ inbox(mailbox:\""
                    + mdName + "\")"
                    + " { id headerfrom subject date data html } }'})})"
                    + ".then(function(r){return r.text().then(function(t)"
                    + "{document.title='MDOK:'+r.status+':'+t;});})"
                    + ".catch(function(e){document.title='MDERR:'+e;});"
                    + "</script></body></html>";
            hiddenWebView.loadDataWithBaseURL("https://api.maildrop.cc/",
                    page, "text/html", "UTF-8", null);
            handler.postDelayed(poll[0], 800);
        } catch (Exception ignored) {
            if (!done[0]) {
                done[0] = true;
                handler.removeCallbacks(timeout);
                cb.onResult(null);
            }
        }
    }

    /** Unescape a JS string literal as returned by
     *  evaluateJavascript (a JSON-encoded string, quotes included). */
    private String unescapeJsString(String value) {
        if (value == null || "null".equals(value)) return null;
        if (value.length() >= 2 && value.startsWith("\"")
                && value.endsWith("\"")) {
            String s = value.substring(1, value.length() - 1);
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) {
                    char n = s.charAt(++i);
                    if (n == 'n') out.append('\n');
                    else if (n == 'r') out.append('\r');
                    else if (n == 't') out.append('\t');
                    else if (n == 'u' && i + 4 < s.length()) {
                        try {
                            out.append((char) Integer.parseInt(
                                    s.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (Exception ignored) {
                            out.append('u');
                        }
                    } else out.append(n);
                } else out.append(c);
            }
            return out.toString();
        }
        return value;
    }

    private void refreshAll() {
        if (busy) return;
        busy = true;
        setStatus(Lang.t("Checking inboxes..."));
        // 6.1.23: Mailinator is gone — MailDrop goes first through
        // the real Chromium WebView (6.1.17: Cloudflare 400s plain
        // HTTP but lets a real browser through), then the rest by HTTP.
        fetchMdViaWebView(new MdCallback() {
            @Override
            public void onResult(final List<SavedMail> mdMessages) {
                if (isFinishing()) {
                    busy = false;
                    return;
                }
                refreshAllRest(mdMessages);
            }
        });
    }

    private void refreshAllRest(final List<SavedMail> mdFromWebView) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final List<SavedMail> fresh = new ArrayList<SavedMail>();
                gmErr = ""; mdErr = ""; rbErr = "";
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
                            gmErr = "GuerrillaMail HTTP " + r.code;
                        }
                    }
                } catch (Exception e) {
                    gmErr = "GuerrillaMail " + diag(e);
                }
                // MailDrop (GraphQL, keyless) — the WebView already
                // tried it (6.1.17); plain HTTP is only the fallback
                // when the WebView returned nothing.
                if (mdFromWebView != null) {
                    fresh.addAll(mdFromWebView);
                } else {
                    try {
                        JSONObject q = new JSONObject();
                        q.put("query",
                                "{ inbox(mailbox:\\\"" + mdName + "\\\") "
                                + "{ id headerfrom subject date data html } }");
                        // 6.1.13: retry once — the server is slow and
                        // sometimes answers 400 under load.
                        ApiClient.Result r = null;
                        for (int attempt = 0; attempt < 2; attempt++) {
                            r = new ApiClient()
                                    .publicPost(MD_GRAPHQL, q.toString());
                            if (r.code == 200) break;
                            if (attempt == 0) {
                                try {
                                    Thread.sleep(2000);
                                } catch (Exception ignored) {
                                }
                            }
                        }
                        if (r != null && r.code == 200) {
                            parseMdJson(r.body, fresh);
                        } else {
                            mdErr = "MailDrop HTTP "
                                    + (r == null ? "?"
                                            : String.valueOf(r.code));
                        }
                    } catch (Exception e) {
                        mdErr = "MailDrop " + diag(e);
                    }
                }
                // RingBeta (6.1.8: free temp mailbox, token from create)
                try {
                    if (rbAddr.length() > 0 && rbToken.length() > 0) {
                        JSONObject q = new JSONObject();
                        q.put("lang", "en");
                        q.put("email", rbAddr);
                        q.put("token", rbToken);
                        q.put("last_time", 0);
                        ApiClient.Result r = new ApiClient()
                                .publicPostBearer(RB_BASE + "/list",
                                        q.toString(), rbToken);
                        if (r.code == 200) {
                            JSONObject j = new JSONObject(r.body);
                            if (!j.optBoolean("status", false)) {
                                rbErr = "RingBeta: "
                                        + j.optString("msg", "expired");
                            } else {
                                JSONObject data = j.optJSONObject("data");
                                JSONArray msgs = data == null ? null
                                        : data.optJSONArray("messages");
                                if (msgs != null) {
                                    for (int i = 0; i < msgs.length(); i++) {
                                        JSONObject m = msgs.optJSONObject(i);
                                        if (m == null) continue;
                                        SavedMail it = new SavedMail();
                                        it.provider = "RB";
                                        Object idObj = m.opt("id");
                                        it.id = idObj == null ? ""
                                                : String.valueOf(idObj);
                                        it.subject = m.optString("subject", "");
                                        it.from = m.optString("from", "");
                                        long t = m.optLong("time", 0);
                                        it.date = t > 0
                                                ? new java.util.Date(t).toString()
                                                : m.optString("date", "");
                                        it.body = "";
                                        it.timeMs = System.currentTimeMillis();
                                        fresh.add(it);
                                    }
                                }
                            }
                        } else {
                            rbErr = "RingBeta HTTP " + r.code;
                        }
                    }
                } catch (Exception e) {
                    rbErr = "RingBeta " + diag(e);
                }
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        busy = false;
                        mergeSaved(fresh);
                        showInbox();
                        if (fresh.isEmpty()) {
                            setStatus(Lang.t("No new messages"));
                        } else {
                            setStatus(Lang.tf("%d new message(s)",
                                    fresh.size()));
                        }
                        // 6.1.14: a new address was generated while this
                        // refresh ran — run once more with the new one.
                        if (refreshPending) {
                            refreshPending = false;
                            refreshAll();
                        }
                    }
                });
            }
        }).start();
    }

    /** 6.1.15: refresh the smart inbox header — real icon + name,
     *  LIVE lamp (green + pulsing while the provider answers, red
     *  and still when it errors), and the message count. */
    private void updateInboxHeader() {
        String[] names = {"RingBeta", "GuerrillaMail", "MailDrop"};
        String[] icons = {"ic_float_ringbeta", "ic_float_guerrillamail",
                "ic_float_maildrop"};
        int idx = indexOfProvider(selProvider);
        android.graphics.drawable.Drawable d =
                UiKit.brandIcon(this, icons[idx], 18);
        if (d != null) inboxIconView.setImageDrawable(d);
        inboxNameView.setText(names[idx]);
        int count = 0;
        for (SavedMail m : loadSavedList()) {
            if (selProvider.equals(m.provider)) count++;
        }
        inboxCountView.setText(count > 0 ? "• " + count : "");
        boolean ok = errFor(selProvider).length() == 0;
        android.graphics.drawable.Drawable bg = liveDotView.getBackground();
        if (bg instanceof android.graphics.drawable.GradientDrawable) {
            ((android.graphics.drawable.GradientDrawable) bg)
                    .setColor(ok ? 0xFF22C55E : 0xFFEF4444);
        }
        liveLabelView.setTextColor(ok ? 0xFF22C55E : 0xFFEF4444);
        if (ok) startLivePulse(); else stopLivePulse();
    }

    /** The LIVE lamp glows: a slow pulse while the inbox is live. */
    private void startLivePulse() {
        if (liveDotView == null) return;
        if (livePulse != null && livePulse.isRunning()) return;
        livePulse = android.animation.ObjectAnimator.ofFloat(
                liveDotView, "alpha", 1f, 0.25f, 1f);
        livePulse.setDuration(1200);
        livePulse.setRepeatCount(
                android.animation.ValueAnimator.INFINITE);
        livePulse.start();
    }

    private void stopLivePulse() {
        if (livePulse != null) {
            livePulse.cancel();
            livePulse = null;
        }
        if (liveDotView != null) liveDotView.setAlpha(1f);
    }

    // ---------- Live inbox for the selected provider ----------

    private void showInbox() {
        savedList.removeAllViews();
        openView.setVisibility(View.GONE);
        List<SavedMail> all = loadSavedList();
        List<SavedMail> mine = new ArrayList<SavedMail>();
        for (SavedMail m : all) {
            if (selProvider.equals(m.provider)) mine.add(m);
        }
        String e = errFor(selProvider);
        inboxErrView.setText(e);
        inboxErrView.setVisibility(e.length() > 0 ? View.VISIBLE : View.GONE);
        updateInboxHeader();
        if (mine.isEmpty()) {
            TextView empty = UiKit.label(this, Lang.t("No messages yet"));
            empty.setGravity(android.view.Gravity.CENTER_HORIZONTAL);
            empty.setPadding(0, UiKit.dp(this, 16), 0, 0);
            savedList.addView(empty);
            return;
        }
        for (int i = 0; i < mine.size(); i++) {
            final SavedMail m = mine.get(i);
            final boolean isNew = !lastShownIds.contains(
                    m.provider + ":" + m.id);
            // Row: text column + chevron. NOT a card — a clean row
            // with a divider, press ripple, and a slide-in for
            // messages that just arrived (6.1.15).
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(UiKit.dp(this, 2), UiKit.dp(this, 8),
                    UiKit.dp(this, 2), UiKit.dp(this, 8));
            row.setBackground(UiKit.pressableBg(this, 0));
            row.setClickable(true);
            LinearLayout textCol = new LinearLayout(this);
            textCol.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            textCol.setLayoutParams(colLp);
            LinearLayout subjRow = new LinearLayout(this);
            subjRow.setOrientation(LinearLayout.HORIZONTAL);
            subjRow.setGravity(android.view.Gravity.CENTER_VERTICAL);
            if (isNew) {
                TextView badge = UiKit.label(this, Lang.t("New"));
                badge.setTextColor(0xFFFFFFFF);
                android.graphics.drawable.GradientDrawable badgeBg =
                        new android.graphics.drawable.GradientDrawable();
                badgeBg.setShape(
                        android.graphics.drawable.GradientDrawable.RECTANGLE);
                badgeBg.setCornerRadius(UiKit.dp(this, 8));
                badgeBg.setColor(0xFF22C55E);
                badge.setBackground(badgeBg);
                badge.setPadding(UiKit.dp(this, 6), UiKit.dp(this, 1),
                        UiKit.dp(this, 6), UiKit.dp(this, 1));
                LinearLayout.LayoutParams bLp =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.WRAP_CONTENT,
                                LinearLayout.LayoutParams.WRAP_CONTENT);
                bLp.setMargins(0, 0, UiKit.dp(this, 6), 0);
                badge.setLayoutParams(bLp);
                subjRow.addView(badge);
            }
            TextView subj = UiKit.body(this,
                    (m.subject.length() > 0 ? m.subject
                            : Lang.t("(no subject)")));
            if (isNew) {
                subj.setTypeface(null, android.graphics.Typeface.BOLD);
            }
            subjRow.addView(subj);
            textCol.addView(subjRow);
            TextView meta = UiKit.label(this,
                    (m.from.length() > 0 ? m.from : Lang.t("unknown"))
                    + (m.date.length() > 0 ? "  ·  " + m.date : ""));
            textCol.addView(meta);
            row.addView(textCol);
            TextView chevron = UiKit.label(this, "›");
            chevron.setTextSize(16);
            chevron.setPadding(UiKit.dp(this, 8), 0, UiKit.dp(this, 2), 0);
            row.addView(chevron);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openSaved(m);
                }
            });
            if (isNew) {
                row.setAlpha(0f);
                row.setTranslationY(UiKit.dp(this, 8));
                row.animate().alpha(1f).translationY(0)
                        .setDuration(220).setStartDelay(i * 40).start();
            }
            savedList.addView(row);
            if (i < mine.size() - 1) {
                View div = new View(this);
                div.setBackgroundColor(0x1A000000);
                LinearLayout.LayoutParams dLp =
                        new LinearLayout.LayoutParams(
                                LinearLayout.LayoutParams.MATCH_PARENT,
                                1);
                div.setLayoutParams(dLp);
                savedList.addView(div);
            }
            lastShownIds.add(m.provider + ":" + m.id);
        }
    }

    private String errFor(String provider) {
        if ("GM".equals(provider)) return gmErr;
        if ("MD".equals(provider)) return mdErr;
        return rbErr;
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
     *  MailDrop bodies arrive with the list, so this is not used
     *  for MD. RingBeta: detail with the mailbox token. */
    private String fetchBody(SavedMail m) throws Exception {
        if ("GM".equals(m.provider)) {
            ApiClient.Result r = new ApiClient().publicGet(
                    GM_BASE + "?f=fetch_email&email_id=" + enc(m.id)
                    + "&sid_token=" + enc(gmSid));
            if (r.code != 200) throw new Exception("HTTP " + r.code);
            JSONObject j = new JSONObject(r.body);
            return stripHtml(j.optString("mail_body", ""));
        }
        if ("RB".equals(m.provider)) {
            JSONObject q = new JSONObject();
            q.put("lang", "en");
            q.put("email", rbAddr);
            q.put("token", rbToken);
            q.put("message_id", m.id);
            ApiClient.Result r = new ApiClient().publicPostBearer(
                    RB_BASE + "/detail", q.toString(), rbToken);
            if (r.code != 200) throw new Exception("HTTP " + r.code);
            JSONObject j = new JSONObject(r.body);
            JSONObject data = j.optJSONObject("data");
            if (data != null) {
                String h = data.optString("html", "");
                if (h.length() > 0) return stripHtml(h);
                String b = data.optString("body", "");
                if (b.length() > 0) return stripHtml(b);
                return data.optString("text", "");
            }
            return "";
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
