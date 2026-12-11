package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Map;

/**
 * Facebook tools (group 2, v6.1.0) — 6.1.4 dedup: ONE place per
 * function, small buttons only, the rest automatic.
 *
 * KEPT here: the saved cookie-sets list (sessions save THEMSELVES
 * automatically — this screen only restores / deletes them),
 * Accounts Center, and the site-variant switcher (Facebook / Signup
 * / Basic / Instagram, pref "fb_variant" — MainActivity loads it).
 *
 * REMOVED (duplicates / no benefit): Save Cookies (auto-save), Read
 * Cookies, Copy UID, Copy Device Info, Desktop Mode, manual URL
 * input, TOTP entry (TOTP lives in the tab / floating window /
 * Authenticator only) — each lives in exactly one place now.
 *
 * (18) Generate Token — BUILT in 6.1.4 (user order 2026-12-10
 * ~00:40 CAT): the button below fetches the Facebook homepage with
 * HIS OWN session cookies (FbToken) and reads the session's access
 * token ("EAA…") out of the page HTML. The token is shown masked,
 * with Copy, and a warning that it is like a password. It is never
 * stored (in-memory only, cleared in onPause), never sent anywhere,
 * and never used to act on his account.
 *
 * Nothing here auto-fills or auto-clicks anything in a WebView.
 */
public class FbToolsActivity extends Activity {

    private static final String PREFS = "taker_tools_web";
    private static final String FB_URL = "https://m.facebook.com";
    /** 6.1.23 (6): restore a session from a file in Downloads. */
    private static final int REQ_RESTORE_FILE = 101;
    private static final String ACC_CENTER_URL =
            "https://accountscenter.facebook.com";

    private static final String[] VARIANT_NAMES = {
            Lang.t("Facebook"), Lang.t("Signup"), Lang.t("Basic"), Lang.t("Instagram")};
    private static final String[] VARIANT_URLS = {
            "https://m.facebook.com",
            "https://m.facebook.com/reg",
            "https://mbasic.facebook.com",
            "https://www.instagram.com"};

    private SharedPreferences prefs;
    private TextView statusView;
    private LinearLayout savedList;
    private Button[] variantBtns = new Button[VARIANT_URLS.length];
    /** The fetched token — memory only, never stored (see onPause). */
    private String liveToken = null;
    private TextView tokenResultView;
    private Button tokenCopyBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = UiKit.screen(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        scroll.addView(root);

        TextView title = UiKit.title(this, Lang.t("Facebook Tools"));
        root.addView(title);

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

        statusView = UiKit.label(this, "");
        statusView.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        root.addView(statusView);

        // ---------- Saved cookie sets (auto-saved sessions) ----------
        // Sessions save themselves when he logs in (MainActivity +
        // floating window). This screen only restores / deletes them.
        LinearLayout cookiesCard = section(Lang.t("Cookies"));
        savedList = new LinearLayout(this);
        savedList.setOrientation(LinearLayout.VERTICAL);
        cookiesCard.addView(savedList);
        root.addView(cookiesCard);

        // 6.1.23 (6): restore a session from a file in Downloads —
        // sessions are auto-saved as files (one per account) so he
        // can log in with them via Facebook free mode when his
        // bundle runs out. Files stay on his phone only.
        Button restoreFileBtn = UiKit.iconButton(this,
                Lang.t("Restore from file"), 0, UiKit.INK,
                "download", UiKit.INK);
        restoreFileBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickSessionFile();
            }
        });
        UiKit.smallCenter(restoreFileBtn, this);
        root.addView(restoreFileBtn);
        TextView filesNote = UiKit.label(this,
                Lang.t("Session files are saved in Downloads / TAKER Vault"));
        filesNote.setPadding(0, UiKit.dp(this, 4), 0, 0);
        root.addView(filesNote);

        // ---------- Account ----------
        LinearLayout accountCard = section(Lang.t("Account"));
        Button accBtn = UiKit.iconButton(this, Lang.t("Accounts"),
                0, UiKit.INK, "user", UiKit.INK);
        accBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.edit().putString("fb_custom_url", ACC_CENTER_URL).apply();
                setStatus(Lang.t("Accounts Center will load on next start"));
            }
        });
        UiKit.smallCenter(accBtn, this);
        accountCard.addView(accBtn);
        root.addView(accountCard);

        // ---------- Browser (7) (8) (12) ----------
        LinearLayout browserCard = section(Lang.t("Browser"));
        browserCard.addView(UiKit.label(this, Lang.t("Facebook site variant")));
        LinearLayout varRowA = UiKit.row(this);
        varRowA.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
        LinearLayout varRowB = UiKit.row(this);
        varRowB.setPadding(0, 0, 0, UiKit.dp(this, 8));
        for (int i = 0; i < VARIANT_URLS.length; i++) {
            final int idx = i;
            String brand = i == 3 ? "ic_float_instagram" : "ic_float_facebook";
            Button b = UiKit.brandButton(this, VARIANT_NAMES[i],
                    UiKit.CHIP_OFF, UiKit.INK, brand);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    setVariant(idx);
                }
            });
            variantBtns[i] = b;
            UiKit.addWeighted(i < 2 ? varRowA : varRowB, b, this);
        }
        browserCard.addView(varRowA);
        browserCard.addView(varRowB);
        paintVariants();

        root.addView(browserCard);

        // ---------- Token (18) ----------
        // Generates an access token from HIS OWN logged-in session.
        // The token is shown masked, with Copy — and the warning
        // that it is like a password. It is never stored anywhere.
        LinearLayout tokenCard = section(Lang.t("Token"));
        tokenCard.addView(UiKit.label(this, Lang.t("Token is like a "
                + "password — anyone who has it can act as your "
                + "account. Never share it with anyone.")));
        Button tokenBtn = UiKit.iconButton(this, Lang.t("Token"),
                0, UiKit.INK, "key", UiKit.INK);
        tokenBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                generateToken();
            }
        });
        UiKit.smallCenter(tokenBtn, this);
        tokenCard.addView(tokenBtn);
        tokenResultView = UiKit.body(this, "");
        tokenResultView.setPadding(0, UiKit.dp(this, 6), 0, 0);
        tokenCard.addView(tokenResultView);
        tokenCopyBtn = UiKit.iconButton(this, Lang.t("Copy"),
                0, UiKit.INK, "copy", UiKit.INK);
        tokenCopyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (liveToken != null) {
                    UiKit.copyText(FbToolsActivity.this, liveToken,
                            Lang.t("Copied"));
                }
            }
        });
        UiKit.smallCenter(tokenCopyBtn, this);
        tokenCopyBtn.setVisibility(View.GONE);
        tokenCard.addView(tokenCopyBtn);
        root.addView(tokenCard);

        setContentView(scroll);
        refreshSavedList();
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode,
            Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_RESTORE_FILE && resultCode == RESULT_OK
                && data != null && data.getData() != null) {
            restoreFromFile(data.getData());
        }
    }

    /** 6.1.23 (6): pick a session file (Downloads / TAKER Vault). */
    private void pickSessionFile() {
        Intent i = new Intent(Intent.ACTION_OPEN_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType("text/plain");
        try {
            startActivityForResult(
                    Intent.createChooser(i, Lang.t("Restore from file")),
                    REQ_RESTORE_FILE);
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "cannot_open"));
        }
    }

    /** 6.1.23 (6): restore a session from its file — parse uid +
     *  cookies, save them as the auto-saved session (same store),
     *  then apply them so the Facebook page can use them. */
    private void restoreFromFile(Uri uri) {
        SessionFile.Session s = SessionFile.parse(this, uri);
        if (s == null) {
            setStatus(Lang.t("Invalid session file"));
            return;
        }
        String name = "Facebook " + s.uid;
        prefs.edit().putString("cookie_" + name, s.cookies)
                .putString("name_" + name,
                        s.name.length() > 0 ? s.name : name).apply();
        restoreCookies(name);
        refreshSavedList();
    }

    @Override
    protected void onPause() {
        // The token never survives leaving this screen: memory only.
        liveToken = null;
        if (tokenResultView != null) tokenResultView.setText("");
        if (tokenCopyBtn != null) {
            tokenCopyBtn.setVisibility(View.GONE);
        }
        super.onPause();
    }

    /** Fetch the token from his own session (FbToken) and show it
     *  masked, with Copy. Nothing is stored, nothing is sent. */
    private void generateToken() {
        setStatus(Lang.t("Getting token…"));
        tokenResultView.setText("");
        tokenCopyBtn.setVisibility(View.GONE);
        liveToken = null;
        FbToken.generate(this, new FbToken.Result() {
            @Override
            public void onResult(String token, String error) {
                if (token != null) {
                    liveToken = token;
                    tokenResultView.setText(maskToken(token));
                    tokenCopyBtn.setVisibility(View.VISIBLE);
                    setStatus(Lang.t("Token ready — tap Copy to copy it"));
                } else if ("not_logged_in".equals(error)) {
                    setStatus(Lang.t("Log in to Facebook first"));
                } else if ("not_found".equals(error)) {
                    setStatus(Lang.t("No token found in this session — "
                            + "the page did not include one. Log in to "
                            + "Facebook and try again."));
                } else {
                    setStatus(Lang.t("Could not get the token: ") + error);
                }
            }
        });
    }

    /** First 10 + last 6 chars only — the full token is never shown
     *  on screen (Copy gives it to him when he asks). */
    private String maskToken(String token) {
        if (token == null || token.length() <= 20) return "…";
        return token.substring(0, 10) + "…"
                + token.substring(token.length() - 6);
    }

    /** One flat labeled group — no card around it (6.1.4): the
     *  heading is the section, nothing fills space for nothing. */
    private LinearLayout section(String heading) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10),
                UiKit.dp(this, 12), UiKit.dp(this, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, UiKit.dp(this, 10));
        card.setLayoutParams(lp);
        TextView h = UiKit.title(this, heading);
        h.setPadding(0, 0, 0, UiKit.dp(this, 6));
        card.addView(h);
        return card;
    }

    private void setStatus(String msg) {
        statusView.setText(msg);
    }

    private void refreshSavedList() {
        savedList.removeAllViews();
        Map<String, ?> all = prefs.getAll();
        boolean any = false;
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (!e.getKey().startsWith("cookie_")) continue;
            any = true;
            final String name = e.getKey().substring("cookie_".length());
            // 6.1.17: show the saved account NAME (not the bare uid) —
            // the name is stored under "name_<suffix>" at auto-save
            // time; old sessions without a name still show the uid.
            String display = prefs.getString("name_" + name, "");
            if (display.length() == 0) display = name;
            LinearLayout row = UiKit.row(this);
            row.setPadding(0, UiKit.dp(this, 2), 0, UiKit.dp(this, 2));
            TextView t = UiKit.body(this, display);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            t.setLayoutParams(tlp);
            row.addView(t);
            Button restoreBtn = UiKit.iconButton(this, Lang.t("Restore"),
                    0, UiKit.INK, "refresh", UiKit.INK);
            restoreBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    restoreCookies(name);
                }
            });
            Button delBtn = UiKit.iconButton(this, Lang.t("Delete"),
                    UiKit.RED_BG, UiKit.RED, "trash", UiKit.RED);
            delBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.edit().remove("cookie_" + name)
                            .remove("name_" + name).apply();
                    setStatus(Lang.tf("Deleted cookie set: %s", name));
                    refreshSavedList();
                }
            });
            row.addView(restoreBtn);
            row.addView(delBtn);
            savedList.addView(row);
        }
        if (!any) {
            TextView t = UiKit.label(this, Lang.t("No saved cookie sets yet"));
            savedList.addView(t);
        }
    }

    private void restoreCookies(String name) {
        String c = prefs.getString("cookie_" + name, "");
        if (c.length() == 0) {
            UiKit.toast(this, Lang.t("That cookie set is empty"));
            return;
        }
        try {
            CookieManager cm = CookieManager.getInstance();
            // getCookie() returns "a=b; c=d" — restore one cookie at a time.
            String[] parts = c.split("; ");
            for (int i = 0; i < parts.length; i++) {
                if (parts[i].length() > 0) cm.setCookie(FB_URL, parts[i]);
            }
            cm.flush();
            setStatus(Lang.tf("Cookies restored: %s — reload the Facebook page to use them", name));
        } catch (Exception e) {
            setStatus(Lang.t("Restore failed: ") + e.getClass().getSimpleName());
        }
    }

    private void setVariant(int idx) {
        prefs.edit()
                .putString("fb_variant", VARIANT_URLS[idx])
                .remove("fb_custom_url")
                .apply();
        paintVariants();
        setStatus(Lang.tf("%s will load on next start", VARIANT_NAMES[idx]));
    }

    private void paintVariants() {
        String cur = prefs.getString("fb_variant", VARIANT_URLS[1]);
        for (int i = 0; i < VARIANT_URLS.length; i++) {
            boolean sel = VARIANT_URLS[i].equals(cur);
            variantBtns[i].setBackground(sel
                    ? UiKit.pillBg(this, UiKit.BLUE)
                    : UiKit.flatBg(this));
            variantBtns[i].setTextColor(sel ? 0xFFFFFFFF : UiKit.INK);
        }
    }

}
