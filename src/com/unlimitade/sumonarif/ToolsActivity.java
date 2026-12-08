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
                btn(Lang.get(this, "console"), "ConsoleActivity"),
                btn(Lang.get(this, "otp_history"), "OtpHistoryActivity"));
        addRow(root, btn("Automation Agent", "AutomationActivity"), null);

        root.addView(sectionLabel(Lang.get(this, "facebook_web_section")));
        addRow(root,
                btn(Lang.get(this, "fb_tools"), "FbToolsActivity"),
                btn(Lang.get(this, "totp"), "TotpActivity"));
        addRow(root,
                btn(Lang.get(this, "signup_presets"), "SignupPresetsActivity"),
                btn(Lang.get(this, "old_accounts"), "AkunlamaActivity"));

        root.addView(sectionLabel(Lang.get(this, "mail_section")));
        addRow(root,
                btn(Lang.get(this, "temp_mail"), "TempMailActivity"),
                null);

        root.addView(sectionLabel(Lang.get(this, "settings_section")));
        addRow(root,
                btn(Lang.get(this, "settings"), "SettingsActivity"),
                btn(Lang.get(this, "profile"), "ProfileActivity"));

        root.addView(sectionLabel(Lang.get(this, "float_menu")));
        Button startBtn = UiKit.pillButton(this,
                Lang.get(this, "float_start"), UiKit.BLUE, 0xFFFFFFFF);
        startBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startFloatMenu();
            }
        });
        Button stopBtn = UiKit.pillButton(this,
                Lang.get(this, "float_stop"), Theme.chipOff(this),
                Theme.ink(this));
        stopBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                stopFloatMenu();
            }
        });
        addRow(root, startBtn, stopBtn);

        Button backBtn = UiKit.pillButton(this,
                Lang.get(this, "back"), Theme.chipOff(this),
                Theme.ink(this));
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
        t.setTextSize(18);
        t.setTextColor(Theme.ink(this));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    private TextView sectionLabel(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(Theme.ink(this));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, UiKit.dp(this, 12), 0, UiKit.dp(this, 4));
        return t;
    }

    private void addRow(LinearLayout root, View a, View b) {
        LinearLayout row = UiKit.row(this);
        row.setPadding(0, 0, 0, UiKit.dp(this, 6));
        if (a != null) UiKit.addWeighted(row, a, this);
        if (b != null) UiKit.addWeighted(row, b, this);
        root.addView(row);
    }

    private Button btn(String label, final String className) {
        Button b = UiKit.pillButton(this, label, 0xFFFFFFFF,
                Theme.ink(this));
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
