package com.unlimitade.sumonarif;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONObject;

/**
 * Old-account code check (group 2, v6.1.0) — MANUAL ONLY.
 *
 * (19) Paste a number, tap Check: keyed POST /api/numbers/check-otp
 * via new ApiClient() — shows the code, or "No code yet".
 *
 * No account generation of any kind happens here: no number is
 * allocated, no account is created, nothing is submitted to any
 * signup form. It only reads the OTP status of a number the user
 * already holds.
 *
 * Emulator note: the check itself runs against the real server with
 * the built-in key, so "No code yet" (or the real code, if one is
 * waiting) is provable in the emulator. A live code arriving on
 * demand cannot be staged — it needs a real code sent to that number.
 */
public class AkunlamaActivity extends Activity {

    private EditText numberField;
    private TextView resultView;
    private TextView statusView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = UiKit.screen(this);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_LTR);
        scroll.addView(root);

        root.addView(UiKit.title(this, Lang.t("Old Account — Check Code")));

        statusView = UiKit.label(this,
                Lang.t("Paste a number you already hold — this only checks for its code"));
        statusView.setPadding(0, UiKit.dp(this, 4), 0, UiKit.dp(this, 8));
        root.addView(statusView);

        numberField = new EditText(this);
        numberField.setHint(Lang.t("Number, e.g. 38267966485"));
        numberField.setTextSize(12);
        root.addView(numberField);

        Button checkBtn = UiKit.iconButton(this, Lang.t("Check Code"),
                UiKit.BLUE, 0xFFFFFFFF, "search", 0xFFFFFFFF);
        checkBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkCode();
            }
        });
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, UiKit.dp(this, 8), 0, UiKit.dp(this, 8));
        checkBtn.setLayoutParams(clp);
        root.addView(checkBtn);

        resultView = new TextView(this);
        resultView.setText(Lang.t("Code: —"));
        resultView.setTextSize(14);
        resultView.setTextColor(UiKit.BLUE_DARK);
        resultView.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(resultView);

        setContentView(scroll);
    }

    private void checkCode() {
        final String number = digitsOnly(numberField.getText().toString());
        if (number.length() == 0) {
            UiKit.toast(this, Lang.t("Type a number first"));
            return;
        }
        if (!KeyVault.hasKey()) {
            setStatus(Lang.t("No API key built in — check unavailable"));
            return;
        }
        setStatus(Lang.t("Checking..."));
        resultView.setText(Lang.t("Code: —"));
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient api = new ApiClient();
                    String body = "{\"number\":\"" + number + "\"}";
                    ApiClient.Result r = api.takerPost(
                            "/api/numbers/check-otp", body, true);
                    if (r.code != 200) {
                        setStatus(Lang.tf("Check failed (error %d)", r.code));
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    String code = j.optString("code", "");
                    if (code.length() == 0) {
                        // Some responses carry the code inside "message".
                        code = extractDigits(j.optString("message", ""));
                    }
                    if (code.length() > 0) {
                        showCode(code);
                    } else {
                        setStatus(Lang.tf("No code yet for +%s", number));
                    }
                } catch (final Exception e) {
                    setStatus(Lang.t("Could not reach the server — ") + diag(e));
                }
            }
        }).start();
    }

    private void showCode(final String code) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                resultView.setText(Lang.t("Code: ") + code);
                setStatus(Lang.t("Code found — tap the code text to copy it"));
                resultView.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        UiKit.copyText(AkunlamaActivity.this, code, Lang.t("Code copied"));
                    }
                });
            }
        });
    }

    private void setStatus(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                statusView.setText(msg);
            }
        });
    }

    private static String digitsOnly(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') out.append(c);
        }
        return out.toString();
    }

    private static String extractDigits(String s) {
        if (s == null) return "";
        java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("\\d{4,8}").matcher(s);
        return m.find() ? m.group() : "";
    }

    /** Exact error, never a generic one. */
    private String diag(Exception e) {
        String m = e.getMessage();
        if (m == null || m.length() == 0) return e.getClass().getSimpleName();
        if (m.length() > 90) m = m.substring(0, 90);
        return e.getClass().getSimpleName() + ": " + m;
    }
}
