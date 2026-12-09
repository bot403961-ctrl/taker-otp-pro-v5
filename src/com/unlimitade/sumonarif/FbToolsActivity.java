package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.webkit.CookieManager;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Map;

/**
 * Facebook tools (group 2, v6.1.0) — manual helpers only.
 *
 * (3) Save Cookies: read the m.facebook.com cookies from the shared
 *     CookieManager, save them under a typed name, list / restore / delete.
 * (4) Copy UID: parse the c_user cookie value and copy it.
 * (7) Site-variant switcher: Facebook / Signup / Basic / Instagram,
 *     stored as pref "fb_variant" — MainActivity loads it on start.
 * (8) Load URL manually: store pref "fb_custom_url" — MainActivity
 *     loads it once on next start (and clears it).
 * (12) Desktop mode: toggle pref "web_desktop_ua" — MainActivity
 *      applies a desktop UA string to its WebView when ON.
 * (13) Acc Center: stores fb_custom_url =
 *      https://accountscenter.facebook.com (same mechanism as 8).
 * (20) Copy Dev: copy device info (model / maker / Android / SDK).
 *
 * (18) Generate Token is NOT built here: there is no verified real
 * mechanism to extract a usable Facebook access token from the
 * logged-in WebView session (cookies hold c_user/xs/sb, no token),
 * and it cannot be proven in the emulator. See the build report.
 *
 * Nothing here auto-fills or auto-clicks anything in a WebView.
 * Everything is a manual copy / save / restore helper.
 */
public class FbToolsActivity extends Activity {

    private static final String PREFS = "taker_tools_web";
    private static final String FB_URL = "https://m.facebook.com";
    private static final String ACC_CENTER_URL =
            "https://accountscenter.facebook.com";

    private static final String[] VARIANT_NAMES = {
            Lang.t("Facebook"), Lang.t("Facebook Signup"), Lang.t("Facebook Basic"), Lang.t("Instagram")};
    private static final String[] VARIANT_URLS = {
            "https://m.facebook.com",
            "https://m.facebook.com/reg",
            "https://mbasic.facebook.com",
            "https://www.instagram.com"};

    private SharedPreferences prefs;
    private EditText nameField;
    private EditText urlField;
    private TextView statusView;
    private TextView cookieView;
    private LinearLayout savedList;
    private Button desktopBtn;
    private Button[] variantBtns = new Button[VARIANT_URLS.length];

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

        statusView = UiKit.label(this, "");
        statusView.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        root.addView(statusView);

        // ---------- Cookies (3): save / read + saved sets ----------
        LinearLayout cookiesCard = section(Lang.t("Cookies"));
        cookiesCard.addView(UiKit.label(this, Lang.t("Saved cookies")));
        cookieView = UiKit.body(this, Lang.t("No cookies read yet"));
        cookieView.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
        cookiesCard.addView(cookieView);

        nameField = new EditText(this);
        nameField.setHint(Lang.t("Cookie set name (e.g. account 1)"));
        nameField.setTextSize(12);
        cookiesCard.addView(nameField);

        LinearLayout row1 = UiKit.row(this);
        row1.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        Button saveBtn = UiKit.iconButton(this, Lang.t("Save Cookies"),
                UiKit.BLUE, 0xFFFFFFFF, "cookie", 0xFFFFFFFF);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveCookies();
            }
        });
        Button readBtn = UiKit.iconButton(this, Lang.t("Read Cookies"),
                UiKit.CHIP_OFF, UiKit.INK, "eye", UiKit.INK);
        readBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                readCookies();
            }
        });
        UiKit.addWeighted(row1, saveBtn, this);
        UiKit.addWeighted(row1, readBtn, this);
        cookiesCard.addView(row1);

        savedList = new LinearLayout(this);
        savedList.setOrientation(LinearLayout.VERTICAL);
        cookiesCard.addView(savedList);
        root.addView(cookiesCard);

        // ---------- Account (4) (20) (13) (14) ----------
        LinearLayout accountCard = section(Lang.t("Account"));
        LinearLayout row2 = UiKit.row(this);
        row2.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        Button uidBtn = UiKit.iconButton(this, Lang.t("Copy UID"),
                UiKit.CHIP_OFF, UiKit.INK, "link", UiKit.INK);
        uidBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyUid();
            }
        });
        Button devBtn = UiKit.iconButton(this, Lang.t("Copy Device Info"),
                UiKit.CHIP_OFF, UiKit.INK, "info", UiKit.INK);
        devBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyDeviceInfo();
            }
        });
        UiKit.addWeighted(row2, uidBtn, this);
        UiKit.addWeighted(row2, devBtn, this);
        accountCard.addView(row2);

        Button accBtn = UiKit.iconButton(this, Lang.t("Accounts Center"),
                UiKit.CHIP_OFF, UiKit.INK, "user", UiKit.INK);
        accBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                prefs.edit().putString("fb_custom_url", ACC_CENTER_URL).apply();
                setStatus(Lang.t("Accounts Center will load on next start"));
            }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.setMargins(0, UiKit.dp(this, 8), 0, 0);
        accBtn.setLayoutParams(alp);
        accountCard.addView(accBtn);

        // (14) Save 2FA lives in the Authenticator screen (TotpActivity)
        // — this button opens it from the Account group.
        Button save2faBtn = UiKit.iconButton(this, Lang.t("Save 2FA"),
                UiKit.CHIP_OFF, UiKit.INK, "key", UiKit.INK);
        save2faBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(FbToolsActivity.this,
                        TotpActivity.class));
            }
        });
        LinearLayout.LayoutParams s2lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        s2lp.setMargins(0, UiKit.dp(this, 8), 0, 0);
        save2faBtn.setLayoutParams(s2lp);
        accountCard.addView(save2faBtn);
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

        browserCard.addView(UiKit.label(this, Lang.t("Load URL manually")));
        urlField = new EditText(this);
        urlField.setHint("https://...");
        urlField.setTextSize(12);
        browserCard.addView(urlField);
        Button saveUrlBtn = UiKit.iconButton(this, Lang.t("Save URL — loads on next start"),
                UiKit.BLUE, 0xFFFFFFFF, "save", 0xFFFFFFFF);
        saveUrlBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveCustomUrl();
            }
        });
        LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        ulp.setMargins(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        saveUrlBtn.setLayoutParams(ulp);
        browserCard.addView(saveUrlBtn);

        desktopBtn = UiKit.iconButton(this, Lang.t("Desktop Mode: OFF"),
                UiKit.CHIP_OFF, UiKit.INK, "globe", UiKit.INK);
        desktopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleDesktop();
            }
        });
        browserCard.addView(desktopBtn);
        paintDesktop();
        root.addView(browserCard);

        // ---------- Authenticator (27): its own section, full-width
        // blue button so it is clearly visible, not buried. ----------
        LinearLayout authCard = section(Lang.t("Authenticator"));
        authCard.addView(UiKit.label(this,
                Lang.t("Generate 2FA codes from your saved secrets")));
        Button totpBtn = UiKit.iconButton(this, Lang.t("Open Authenticator (TOTP)"),
                UiKit.BLUE, 0xFFFFFFFF, "key", 0xFFFFFFFF);
        totpBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(FbToolsActivity.this,
                        TotpActivity.class));
            }
        });
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.setMargins(0, UiKit.dp(this, 4), 0, 0);
        totpBtn.setLayoutParams(tlp);
        authCard.addView(totpBtn);
        root.addView(authCard);

        setContentView(scroll);
        refreshSavedList();
    }

    /** One labeled group in its own card — the screen reads as four
     *  clear sections instead of one long mixed list (6.1.1). */
    private LinearLayout section(String heading) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(UiKit.cardBg(this));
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

    /** Raw cookie header for m.facebook.com, or "" when not logged in. */
    private String fbCookies() {
        try {
            String c = CookieManager.getInstance().getCookie(FB_URL);
            return c == null ? "" : c;
        } catch (Exception e) {
            return "";
        }
    }

    private void readCookies() {
        String c = fbCookies();
        if (c.length() == 0) {
            cookieView.setText(Lang.t("No Facebook cookies — log in to Facebook first"));
            setStatus(Lang.t("No cookies found"));
            return;
        }
        cookieView.setText(c);
        setStatus(Lang.tf("Cookies read (%d chars)", c.length()));
    }

    private void saveCookies() {
        String name = nameField.getText().toString().trim();
        if (name.length() == 0) {
            UiKit.toast(this, Lang.t("Type a name for this cookie set first"));
            return;
        }
        String c = fbCookies();
        if (c.length() == 0) {
            UiKit.toastLong(this, Lang.t("No Facebook cookies to save — log in to Facebook first"));
            return;
        }
        prefs.edit().putString("cookie_" + name, c).apply();
        nameField.setText("");
        setStatus(Lang.tf("Cookie set saved: %s", name));
        refreshSavedList();
    }

    private void refreshSavedList() {
        savedList.removeAllViews();
        Map<String, ?> all = prefs.getAll();
        boolean any = false;
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (!e.getKey().startsWith("cookie_")) continue;
            any = true;
            final String name = e.getKey().substring("cookie_".length());
            LinearLayout row = UiKit.row(this);
            row.setPadding(0, UiKit.dp(this, 2), 0, UiKit.dp(this, 2));
            TextView t = UiKit.body(this, name);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            t.setLayoutParams(tlp);
            row.addView(t);
            Button restoreBtn = UiKit.iconButton(this, Lang.t("Restore"),
                    UiKit.CHIP_OFF, UiKit.INK, "refresh", UiKit.INK);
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
                    prefs.edit().remove("cookie_" + name).apply();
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

    /** (4) Parse the c_user cookie value (= the Facebook user id). */
    private void copyUid() {
        String c = fbCookies();
        if (c.length() == 0) {
            UiKit.toastLong(this, Lang.t("Log in to Facebook first"));
            return;
        }
        String[] parts = c.split(";");
        for (int i = 0; i < parts.length; i++) {
            String p = parts[i].trim();
            if (p.startsWith("c_user=")) {
                String uid = p.substring("c_user=".length()).trim();
                if (uid.length() > 0) {
                    UiKit.copyText(this, uid, Lang.tf("UID copied: %s", uid));
                    return;
                }
            }
        }
        UiKit.toastLong(this, Lang.t("Log in to Facebook first"));
    }

    /** (20) Device info, plain text, copied to clipboard. */
    private void copyDeviceInfo() {
        String info = Lang.t("Model: ") + Build.MODEL
                + Lang.t("\nManufacturer: ") + Build.MANUFACTURER
                + Lang.t("\nAndroid: ") + Build.VERSION.RELEASE
                + " (SDK " + Build.VERSION.SDK_INT + ")"
                + Lang.t("\nDevice: ") + Build.DEVICE
                + Lang.t("\nBrand: ") + Build.BRAND;
        UiKit.copyText(this, info, Lang.t("Device info copied"));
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
                    : UiKit.pillBg(this, UiKit.CHIP_OFF));
            variantBtns[i].setTextColor(sel ? 0xFFFFFFFF : UiKit.INK);
        }
    }

    private void saveCustomUrl() {
        String u = urlField.getText().toString().trim();
        if (u.length() == 0) {
            UiKit.toast(this, Lang.t("Type a URL first"));
            return;
        }
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            u = "https://" + u;
        }
        prefs.edit().putString("fb_custom_url", u).apply();
        setStatus(Lang.t("Saved — will load once on next start: ") + u);
    }

    private void toggleDesktop() {
        boolean on = !prefs.getBoolean("web_desktop_ua", false);
        prefs.edit().putBoolean("web_desktop_ua", on).apply();
        paintDesktop();
        setStatus(on ? Lang.t("Desktop mode ON — applies on next start")
                : Lang.t("Desktop mode OFF — mobile view on next start"));
    }

    private void paintDesktop() {
        boolean on = prefs.getBoolean("web_desktop_ua", false);
        desktopBtn.setText(on ? Lang.t("Desktop Mode: ON") : Lang.t("Desktop Mode: OFF"));
        desktopBtn.setBackground(on
                ? UiKit.pillBg(this, UiKit.BLUE)
                : UiKit.pillBg(this, UiKit.CHIP_OFF));
        desktopBtn.setTextColor(on ? 0xFFFFFFFF : UiKit.INK);
        UiKit.setIcon(desktopBtn, this, "globe",
                on ? 0xFFFFFFFF : UiKit.INK);
    }
}
