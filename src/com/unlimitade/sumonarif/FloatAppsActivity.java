package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.Intent;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.WebView;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * Floating apps — its OWN window (6.1.22, his order: organized and
 * tidy, no randomness). Only the app floats live here, in a fixed
 * order: Facebook, WhatsApp, Instagram, Telegram, TikTok, Menu.
 * No email services here — those have their own window
 * (EmailServicesActivity). No numbers here — those live only in
 * the Facebook tab. Icons sit directly on the flat buttons, real
 * brand PNGs where they exist, drawn icons in their real colors —
 * no cards. 6.1.23: uniform 2-column grid, medium real brand
 * icons, equal-size buttons, aligned rows, no empty gaps.
 * 6.1.23 (8): Clear Cache — cache ONLY, never cookies or saved
 * sessions, so it can never log him out of Facebook.
 */
public class FloatAppsActivity extends Activity {

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = UiKit.screen(this);
        root.setBackgroundColor(Theme.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        root.addView(titleView(Lang.t("Floating Apps")));
        LinearLayout backRow = UiKit.row(this);
        backRow.addView(backBtn());
        root.addView(backRow);

        LinearLayout r1 = UiKit.gridRow(this);
        UiKit.addWeighted(r1, floatBtn("Facebook",
                "https://m.facebook.com", "float_facebook"), this);
        UiKit.addWeighted(r1, floatBtn("WhatsApp",
                "https://web.whatsapp.com", "float_whatsapp"), this);
        root.addView(r1);
        LinearLayout r2 = UiKit.gridRow(this);
        UiKit.addWeighted(r2, floatBtn("Instagram",
                "https://www.instagram.com", "float_instagram"), this);
        UiKit.addWeighted(r2, floatBtn("Telegram",
                "https://web.telegram.org/a/", "float_telegram"), this);
        root.addView(r2);
        LinearLayout r3 = UiKit.gridRow(this);
        UiKit.addWeighted(r3, floatBtn("TikTok",
                "https://www.tiktok.com/", "float_tiktok"), this);
        UiKit.addWeighted(r3, menuBtn(), this);
        root.addView(r3);

        // 6.1.23 (8): Clear Cache — cache ONLY, centered below the grid.
        LinearLayout cacheRow = UiKit.gridRow(this);
        cacheRow.setGravity(Gravity.CENTER_HORIZONTAL);
        Button cacheBtn = UiKit.gridIconButton(this,
                Lang.t("Clear Cache"), "broom", Theme.ink(this));
        cacheBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearFloatCache();
            }
        });
        cacheRow.addView(cacheBtn);
        root.addView(cacheRow);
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

    private Button menuBtn() {
        Button b = UiKit.gridIconButton(this, Lang.t("Menu"),
                "menu", Theme.ink(this));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (android.os.Build.VERSION.SDK_INT
                        >= android.os.Build.VERSION_CODES.M
                        && !android.provider.Settings.canDrawOverlays(
                                FloatAppsActivity.this)) {
                    UiKit.toastLong(FloatAppsActivity.this,
                            Lang.t("Floating menu needs the “Display over other apps” permission — ")
                            + Lang.t("tap “Grant Permission” first"));
                    grantOverlay();
                    return;
                }
                Intent i = new Intent(FloatAppsActivity.this,
                        FloatMenuService.class);
                i.setAction(FloatMenuService.ACTION_SHOW);
                if (android.os.Build.VERSION.SDK_INT
                        >= android.os.Build.VERSION_CODES.O) {
                    startForegroundService(i);
                } else {
                    startService(i);
                }
            }
        });
        return b;
    }

    private Button floatBtn(String title, final String url, String desc) {
        Button b = UiKit.gridBrandButton(this, Lang.t(title), "ic_" + desc);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openFloat(title, url);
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

    /** 6.1.23 (8): cache ONLY. WebView.clearCache(true) clears the
     *  shared WebView HTTP cache (disk + memory); it never touches
     *  CookieManager or saved sessions, so Facebook stays logged in. */
    private void clearFloatCache() {
        try {
            WebView w = new WebView(this);
            w.clearCache(true);
            w.destroy();
            UiKit.toast(this, Lang.t("Cache cleared"));
        } catch (Exception e) {
            UiKit.toast(this, Lang.t("Could not clear the cache"));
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
