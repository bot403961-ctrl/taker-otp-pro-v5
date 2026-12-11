package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Email services — its OWN window (6.1.22, his order: organized
 * and tidy, no randomness). Only the email services live here, in
 * a fixed order: Gmail, Temp Mail (in-app), RingBeta,
 * GuerrillaMail, Yopmail, MailDrop, Gmail Codes. No other apps here
 * — those have their own window (FloatAppsActivity). No numbers
 * here — those live only in the Facebook tab. Icons sit directly
 * on the flat buttons, real brand PNGs where they exist, drawn
 * icons in their real colors — no cards. 6.1.23: uniform 2-column
 * grid, medium real brand icons, equal-size buttons, aligned rows,
 * no empty gaps; Mailinator REMOVED entirely (his order —
 * Cloudflare-blocked everywhere, in-app API 403 since 6.1.13).
 */
public class EmailServicesActivity extends Activity {

    private static final String PKG = "com.unlimitade.sumonarif";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = UiKit.screen(this);
        root.setBackgroundColor(Theme.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        root.addView(titleView(Lang.t("Email Services")));
        LinearLayout backRow = UiKit.row(this);
        backRow.addView(backBtn());
        root.addView(backRow);

        LinearLayout r1 = UiKit.gridRow(this);
        UiKit.addWeighted(r1, floatBtn("Gmail",
                "https://mail.google.com/mail/mu/mp/11/", "float_gmail"), this);
        UiKit.addWeighted(r1, floatBtn("Temp Mail",
                "taker://tempmail", "float_mail"), this);
        root.addView(r1);
        LinearLayout r2 = UiKit.gridRow(this);
        UiKit.addWeighted(r2, floatBtn("RingBeta",
                "https://ringbeta.com/temp-mail", "float_ringbeta"), this);
        UiKit.addWeighted(r2, floatBtn("GuerrillaMail",
                "https://www.guerrillamail.com/", "float_guerrillamail"), this);
        root.addView(r2);
        LinearLayout r3 = UiKit.gridRow(this);
        UiKit.addWeighted(r3, floatBtn("Yopmail",
                "https://yopmail.com/", "float_yopmail"), this);
        UiKit.addWeighted(r3, floatBtn("MailDrop",
                "https://maildrop.cc/", "float_maildrop"), this);
        root.addView(r3);
        // 6.1.22: Gmail Codes lives here too now (moved from Tools'
        // mail section — one home for email, no duplicates). It is
        // the seventh item, so it fills its own row full-width —
        // a full-width row, not a ragged half row.
        LinearLayout r4 = UiKit.gridRow(this);
        UiKit.addWeighted(r4, gmailCodesBtn(), this);
        root.addView(r4);
    }

    private Button gmailCodesBtn() {
        Button b = UiKit.gridIconButton(this,
                Lang.get(this, "gmail_codes"), "mail", Theme.ink(this));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchActivity("GmailCodesActivity");
            }
        });
        return b;
    }

    private Button backBtn() {
        Button b = UiKit.iconButton(this, Lang.t("Back"), 0,
                Theme.ink(this), "back", Theme.ink(this));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        return b;
    }

    /** Temp Mail opens the in-app TempMailActivity and uses the
     *  drawn mail glyph in its real red color (no brand PNG for it);
     *  the rest use their real brand PNGs. */
    private Button floatBtn(String title, final String url, String desc) {
        Button b;
        if ("taker://tempmail".equals(url)) {
            b = UiKit.gridIconButton(this, Lang.t(title),
                    "mail", Theme.ink(this));
        } else {
            b = UiKit.gridBrandButton(this, Lang.t(title), "ic_" + desc);
        }
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if ("taker://tempmail".equals(url)) {
                    launchActivity("TempMailActivity");
                } else {
                    openFloat(title, url);
                }
            }
        });
        return b;
    }

    private void openFloat(String title, String url) {
        if (android.os.Build.VERSION.SDK_INT
                >= android.os.Build.VERSION_CODES.M
                && !android.provider.Settings.canDrawOverlays(this)) {
            UiKit.toastLong(this,
                    Lang.t("Floating windows need the “Display over other apps” permission — ")
                    + Lang.t("tap “Grant Permission” first"));
            grantOverlay();
            return;
        }
        Intent i = new Intent(this, FloatingService.class);
        i.setAction(FloatingService.ACTION_OPEN_URL);
        i.putExtra(FloatingService.EXTRA_TITLE, title);
        i.putExtra(FloatingService.EXTRA_URL, url);
        if (android.os.Build.VERSION.SDK_INT
                >= android.os.Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
    }

    private void grantOverlay() {
        Intent i = new Intent(
                android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                android.net.Uri.parse("package:" + getPackageName()));
        startActivity(i);
    }

    private void launchActivity(String className) {
        try {
            Class.forName(PKG + "." + className);
            Intent i = new Intent();
            i.setComponent(new ComponentName(PKG, PKG + "." + className));
            startActivity(i);
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "not_available"));
        }
    }

    private TextView titleView(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(Theme.ink(this));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        // 6.1.23: top padding so the floating Facebook bubble can
        // never cover the title.
        t.setPadding(0, UiKit.dp(this, 20), 0, 0);
        return t;
    }
}
