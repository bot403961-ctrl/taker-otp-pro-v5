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
 * Tools hub. Sections (Numbers / Web / Settings) with small
 * buttons launching each feature activity by its FIXED class name.
 * 6.1.19: every Facebook tool moved INTO the Facebook tab itself —
 * nothing Facebook lives here any more (the old Facebook buttons
 * were duplicates of the Facebook tab's toolbar). 6.1.22: the Mail
 * section is gone too — email lives only in its own window
 * (EmailServicesActivity); nothing is duplicated here.
 * Targets live in other build groups, so they are launched by
 * class-name string (no compile-time dependency): a missing target
 * shows a plain "Not available in this build" toast instead of
 * crashing — and per the user's test-first order, a button whose
 * target never lands stays out of the build.
 * This is the screen MainActivity's new "Tools" button opens.
 * 6.1.23: uniform 2-column grid, medium real icons, equal-size
 * buttons, aligned rows — singletons fill their row full-width,
 * never a ragged half row. No cards anywhere.
 */
public class ToolsActivity extends Activity {

    private static final String PKG = "com.unlimitade.sumonarif";
    private static final String FLOAT_MENU_SERVICE =
            "com.unlimitade.sumonarif.FloatMenuService";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = UiKit.screen(this);
        root.setBackgroundColor(Theme.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        root.addView(titleView(Lang.get(this, "tools")));

        root.addView(UiKit.sectionTitle(this, Lang.get(this, "numbers_section")));
        LinearLayout r1 = UiKit.gridRow(this);
        UiKit.addWeighted(r1, btn(Lang.get(this, "console"), "ConsoleActivity", "console"), this);
        UiKit.addWeighted(r1, btn(Lang.get(this, "otp_history"), "OtpHistoryActivity", "clock"), this);
        root.addView(r1);
        // 6.1.9: the Automation Agent row is gone too — the Agent works
        // automatically in the background with no button and no
        // settings inside the app UI.
        LinearLayout r2 = UiKit.gridRow(this);
        UiKit.addWeighted(r2, btn(Lang.get(this, "check_numbers"), "CheckActivity", "search"), this);
        root.addView(r2);

        root.addView(UiKit.sectionTitle(this, Lang.get(this, "web_section")));
        LinearLayout r3 = UiKit.gridRow(this);
        UiKit.addWeighted(r3, btn(Lang.get(this, "wa_tools"), "WhatsAppActivity", "brand:ic_float_whatsapp"), this);
        root.addView(r3);

        root.addView(UiKit.sectionTitle(this, Lang.get(this, "settings_section")));
        LinearLayout r4 = UiKit.gridRow(this);
        UiKit.addWeighted(r4, btn(Lang.get(this, "settings"), "SettingsActivity", "gear"), this);
        UiKit.addWeighted(r4, btn(Lang.get(this, "profile"), "ProfileActivity", "user"), this);
        root.addView(r4);

        // 6.1.22: organized and tidy, no randomness — three separate
        // windows: Facebook alone (the main tab), floating apps alone
        // (FloatAppsActivity), email services alone
        // (EmailServicesActivity). Tools only links to the two new
        // windows; nothing is mixed here.
        root.addView(UiKit.sectionTitle(this, Lang.t("Floating Windows")));
        LinearLayout r5 = UiKit.gridRow(this);
        UiKit.addWeighted(r5, btn(Lang.t("Floating Apps"), "FloatAppsActivity", "grid"), this);
        UiKit.addWeighted(r5, btn(Lang.t("Email Services"), "EmailServicesActivity", "mail"), this);
        root.addView(r5);

        root.addView(UiKit.sectionTitle(this, Lang.get(this, "float_menu")));
        Button startBtn = UiKit.gridIconButton(this,
                Lang.get(this, "float_start"), "play", 0xFFFFFFFF);
        startBtn.setBackground(UiKit.pressableBg(this, UiKit.BLUE));
        startBtn.setTextColor(0xFFFFFFFF);
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startFloatMenu();
            }
        });
        Button stopBtn = UiKit.gridIconButton(this,
                Lang.get(this, "float_stop"), "stop", Theme.ink(this));
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopFloatMenu();
            }
        });
        LinearLayout r6 = UiKit.gridRow(this);
        UiKit.addWeighted(r6, startBtn, this);
        UiKit.addWeighted(r6, stopBtn, this);
        root.addView(r6);

        Button backBtn = UiKit.iconButton(this,
                Lang.get(this, "back"), Theme.chipOff(this),
                Theme.ink(this), "back", Theme.ink(this));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        UiKit.smallCenter(backBtn, this);
        root.addView(backBtn);
    }

    /** Theme-aware title (UiKit.title hard-codes the light INK). */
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

    /** iconKind is a drawn kind ("console", "mail", ...) or
     *  "brand:<drawable>" for a real brand icon. Grid style:
     *  medium icon, equal height, flat (no card). */
    private Button btn(String label, final String className, String iconKind) {
        Button b;
        if (iconKind != null && iconKind.startsWith("brand:")) {
            b = UiKit.gridBrandButton(this, label, iconKind.substring(6));
        } else {
            b = UiKit.gridIconButton(this, label, iconKind, Theme.ink(this));
        }
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                launchActivity(className);
            }
        });
        return b;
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

    private void startFloatMenu() {
        try {
            Class.forName(FLOAT_MENU_SERVICE);
            Intent i = new Intent();
            i.setComponent(new ComponentName(PKG, FLOAT_MENU_SERVICE));
            startService(i);
            UiKit.toast(this, Lang.get(this, "float_started"));
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "float_unavailable"));
        }
    }

    private void stopFloatMenu() {
        try {
            Class.forName(FLOAT_MENU_SERVICE);
            Intent i = new Intent();
            i.setComponent(new ComponentName(PKG, FLOAT_MENU_SERVICE));
            stopService(i);
            UiKit.toast(this, Lang.get(this, "float_stopped"));
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "float_unavailable"));
        }
    }
}
