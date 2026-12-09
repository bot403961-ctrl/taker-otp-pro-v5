package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.ComponentName;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Tools hub. Sections (Numbers / Facebook & Web / Mail / Settings)
 * with small buttons launching each feature activity by its FIXED
 * class name. Targets live in other build groups, so they are launched
 * by class-name string (no compile-time dependency): a missing target
 * shows a plain "Not available in this build" toast instead of
 * crashing — and per the user's test-first order, a button whose
 * target never lands stays out of the build.
 * This is the screen MainActivity's new "Tools" button opens.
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
        root.addView(sectionLabel(Lang.get(this, "numbers_section")));
        addRow(root,
                btn(Lang.get(this, "console"), "ConsoleActivity", "console"),
                btn(Lang.get(this, "otp_history"), "OtpHistoryActivity", "clock"));
        addRow(root, btn(Lang.t("Automation Agent"), "AutomationActivity", "robot"), null);
        addRow(root, btn(Lang.get(this, "check_numbers"), "CheckActivity", "search"), null);

        root.addView(sectionLabel(Lang.get(this, "facebook_web_section")));
        addRow(root,
                btn(Lang.get(this, "fb_tools"), "FbToolsActivity", "brand:ic_float_facebook"),
                btn(Lang.get(this, "totp"), "TotpActivity", "key"));
        addRow(root,
                btn(Lang.get(this, "signup_presets"), "SignupPresetsActivity", "list"),
                btn(Lang.get(this, "old_accounts"), "AkunlamaActivity", "user"));
        addRow(root,
                btn(Lang.get(this, "wa_tools"), "WhatsAppActivity", "brand:ic_float_whatsapp"),
                null);

        root.addView(sectionLabel(Lang.get(this, "mail_section")));
        addRow(root,
                btn(Lang.get(this, "temp_mail"), "TempMailActivity", "mail"),
                null);

        root.addView(sectionLabel(Lang.get(this, "settings_section")));
        addRow(root,
                btn(Lang.get(this, "settings"), "SettingsActivity", "gear"),
                btn(Lang.get(this, "profile"), "ProfileActivity", "user"));

        root.addView(sectionLabel(Lang.get(this, "float_menu")));
        Button startBtn = UiKit.iconButton(this,
                Lang.get(this, "float_start"), UiKit.BLUE, 0xFFFFFFFF,
                "play", 0xFFFFFFFF);
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startFloatMenu();
            }
        });
        Button stopBtn = UiKit.iconButton(this,
                Lang.get(this, "float_stop"), Theme.chipOff(this),
                Theme.ink(this), "stop", Theme.ink(this));
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopFloatMenu();
            }
        });
        addRow(root, startBtn, stopBtn);

        Button backBtn = UiKit.iconButton(this,
                Lang.get(this, "back"), Theme.chipOff(this),
                Theme.ink(this), "back", Theme.ink(this));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, UiKit.dp(this, 12), 0, 0);
        backBtn.setLayoutParams(lp);
        root.addView(backBtn);
    }

    /** Theme-aware title (UiKit.title hard-codes the light INK). */
    private TextView titleView(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(15);
        t.setTextColor(Theme.ink(this));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    private TextView sectionLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12);
        t.setTextColor(Theme.ink(this));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, UiKit.dp(this, 12), 0, UiKit.dp(this, 4));
        return t;
    }

    /** 6.1.0: small compact centered row — wrap-content buttons,
     *  never two half-page pills. */
    private void addRow(LinearLayout root, View a, View b) {
        LinearLayout row = UiKit.row(this);
        row.setGravity(Gravity.CENTER_HORIZONTAL);
        row.setPadding(0, 0, 0, UiKit.dp(this, 6));
        if (a != null) addCompact(row, a);
        if (b != null) addCompact(row, b);
        root.addView(row);
    }

    private void addCompact(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, UiKit.dp(this, 4), 0);
        v.setLayoutParams(lp);
        row.addView(v);
    }

    /** iconKind is a drawn kind ("console", "mail", ...) or
     *  "brand:<drawable>" for a real brand icon. */
    private Button btn(String label, final String className, String iconKind) {
        Button b;
        if (iconKind != null && iconKind.startsWith("brand:")) {
            b = UiKit.brandButton(this, label, 0xFFFFFFFF,
                    Theme.ink(this), iconKind.substring(6));
        } else {
            b = UiKit.iconButton(this, label, 0xFFFFFFFF,
                    Theme.ink(this), iconKind, Theme.ink(this));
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
