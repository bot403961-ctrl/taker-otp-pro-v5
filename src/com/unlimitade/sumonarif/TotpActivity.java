package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Map;

/**
 * TOTP generator (group 2, v6.1.0) — UI wired to the existing Totp.java
 * (complete RFC 6238, not rewritten here).
 *
 * (27) Paste a Base32 secret, see the live 6-digit code with a
 *      seconds-left countdown (refreshes every second), Copy button.
 * (14) Save 2FA: save named secrets (label + secret), list them, tap
 *      one to load it into the generator, delete one. Buttons open the
 *      Facebook 2FA settings pages in the main WebView via the shared
 *      "fb_custom_url" pref (MainActivity loads it once on next start).
 *
 * The secret never leaves the phone: it is stored only in the local
 * SharedPreferences file "taker_tools_web".
 */
public class TotpActivity extends Activity {

    private static final String PREFS = "taker_tools_web";
    private static final String FB_2FA_URL =
            "https://www.facebook.com/settings/security";
    private static final String FB_2FA_MOBILE_URL =
            "https://m.facebook.com/settings/security";

    private SharedPreferences prefs;
    private EditText secretField;
    private EditText labelField;
    private EditText saveSecretField;
    private TextView codeView;
    private TextView countdownView;
    private TextView statusView;
    private LinearLayout savedList;

    private final Handler tickHandler = new Handler(Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            refreshCode();
            tickHandler.postDelayed(this, 1000);
        }
    };

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, MODE_PRIVATE);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = UiKit.screen(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        scroll.addView(root);

        root.addView(UiKit.title(this, Lang.t("2FA Codes (TOTP)")));

        statusView = UiKit.label(this, "");
        statusView.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        root.addView(statusView);

        // ---------- (27) Generator ----------
        root.addView(UiKit.label(this, Lang.t("Base32 secret")));
        secretField = new EditText(this);
        secretField.setHint(Lang.t("Paste your 2FA secret here"));
        secretField.setTextSize(12);
        root.addView(secretField);

        codeView = new TextView(this);
        codeView.setText("— — —  — — —");
        codeView.setTextSize(18);
        codeView.setTextColor(UiKit.BLUE_DARK);
        codeView.setTypeface(null, android.graphics.Typeface.BOLD);
        codeView.setPadding(0, UiKit.dp(this, 8), 0, 0);
        root.addView(codeView);

        countdownView = UiKit.label(this, Lang.t("Paste a secret to start"));
        countdownView.setPadding(0, 0, 0, UiKit.dp(this, 4));
        root.addView(countdownView);

        Button copyBtn = UiKit.iconButton(this, Lang.t("Copy Code"),
                UiKit.BLUE, 0xFFFFFFFF, "copy", 0xFFFFFFFF);
        copyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String code = codeView.getText().toString().trim();
                if (code.length() == 6) {
                    UiKit.copyText(TotpActivity.this, code, Lang.t("Code copied"));
                } else {
                    UiKit.toast(TotpActivity.this, Lang.t("No code yet — paste a secret first"));
                }
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        copyBtn.setLayoutParams(clp);
        root.addView(copyBtn);

        // ---------- (14) Save 2FA ----------
        root.addView(UiKit.label(this, Lang.t("Save a 2FA secret")));
        labelField = new EditText(this);
        labelField.setHint(Lang.t("Label (e.g. Facebook 1)"));
        labelField.setTextSize(12);
        root.addView(labelField);
        saveSecretField = new EditText(this);
        saveSecretField.setHint(Lang.t("Base32 secret"));
        saveSecretField.setTextSize(12);
        root.addView(saveSecretField);
        Button saveBtn = UiKit.iconButton(this, Lang.t("Save 2FA Secret"),
                UiKit.CHIP_OFF, UiKit.INK, "save", UiKit.INK);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveSecret();
            }
        });
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.setMargins(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        saveBtn.setLayoutParams(slp);
        root.addView(saveBtn);

        savedList = new LinearLayout(this);
        savedList.setOrientation(LinearLayout.VERTICAL);
        root.addView(savedList);

        // ---------- Facebook 2FA settings pages ----------
        root.addView(UiKit.label(this, Lang.t("Facebook 2FA settings")));
        Button fb2faBtn = UiKit.brandButton(this, Lang.t("Open 2FA Settings (facebook.com)"),
                UiKit.CHIP_OFF, UiKit.INK, "ic_float_facebook");
        fb2faBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openInMainWebView(FB_2FA_URL);
            }
        });
        Button fb2faMobBtn = UiKit.brandButton(this, Lang.t("Open 2FA Settings (m.facebook.com)"),
                UiKit.CHIP_OFF, UiKit.INK, "ic_float_facebook");
        fb2faMobBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openInMainWebView(FB_2FA_MOBILE_URL);
            }
        });
        LinearLayout.LayoutParams f1 = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        f1.setMargins(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 4));
        fb2faBtn.setLayoutParams(f1);
        fb2faMobBtn.setLayoutParams(f1);
        root.addView(fb2faBtn);
        root.addView(fb2faMobBtn);

        setContentView(scroll);
        refreshSavedList();
        tickHandler.post(ticker);
    }

    @Override
    protected void onDestroy() {
        tickHandler.removeCallbacks(ticker);
        super.onDestroy();
    }

    /** One tick: recompute the code for the current secret, every second. */
    private void refreshCode() {
        String secret = secretField.getText().toString().trim();
        if (secret.length() == 0) {
            codeView.setText("— — —  — — —");
            countdownView.setText(Lang.t("Paste a secret to start"));
            return;
        }
        long now = System.currentTimeMillis();
        String code = Totp.code(secret, now);
        if (code.length() == 0) {
            codeView.setText(Lang.t("Invalid secret"));
            countdownView.setText(Lang.t("Check the secret — Base32 letters A-Z and digits 2-7"));
            return;
        }
        codeView.setText(code.substring(0, 3) + " " + code.substring(3));
        countdownView.setText(Lang.tf("New code in %ds", Totp.secondsLeft(now)));
    }

    private void saveSecret() {
        String label = labelField.getText().toString().trim();
        String secret = saveSecretField.getText().toString().trim();
        if (label.length() == 0) {
            UiKit.toast(this, Lang.t("Type a label first"));
            return;
        }
        if (secret.length() == 0) {
            UiKit.toast(this, Lang.t("Type the secret first"));
            return;
        }
        if (Totp.code(secret, System.currentTimeMillis()).length() == 0) {
            UiKit.toastLong(this, Lang.t("That secret does not make a code — check it and try again"));
            return;
        }
        prefs.edit().putString("totp_" + label, secret).apply();
        labelField.setText("");
        saveSecretField.setText("");
        setStatus(Lang.tf("Saved 2FA secret: %s", label));
        refreshSavedList();
    }

    private void refreshSavedList() {
        savedList.removeAllViews();
        Map<String, ?> all = prefs.getAll();
        boolean any = false;
        for (Map.Entry<String, ?> e : all.entrySet()) {
            if (!e.getKey().startsWith("totp_")) continue;
            any = true;
            final String label = e.getKey().substring("totp_".length());
            final String secret = String.valueOf(e.getValue());
            LinearLayout row = UiKit.row(this);
            row.setPadding(0, UiKit.dp(this, 2), 0, UiKit.dp(this, 2));
            TextView t = UiKit.body(this, label);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            t.setLayoutParams(tlp);
            row.addView(t);
            Button loadBtn = UiKit.iconButton(this, Lang.t("Load"),
                    UiKit.CHIP_OFF, UiKit.INK, "download", UiKit.INK);
            loadBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    secretField.setText(secret);
                    refreshCode();
                    setStatus(Lang.tf("Loaded: %s", label));
                }
            });
            Button delBtn = UiKit.iconButton(this, Lang.t("Delete"),
                    UiKit.RED_BG, UiKit.RED, "trash", UiKit.RED);
            delBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    prefs.edit().remove("totp_" + label).apply();
                    setStatus(Lang.tf("Deleted: %s", label));
                    refreshSavedList();
                }
            });
            row.addView(loadBtn);
            row.addView(delBtn);
            savedList.addView(row);
        }
        if (!any) {
            savedList.addView(UiKit.label(this, Lang.t("No saved 2FA secrets yet")));
        }
    }

    private void openInMainWebView(String url) {
        prefs.edit().putString("fb_custom_url", url).apply();
        UiKit.toastLong(this, Lang.t("Will open in the main Facebook view when you go back"));
    }

    private void setStatus(String msg) {
        statusView.setText(msg);
    }
}
