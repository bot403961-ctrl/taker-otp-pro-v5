package com.unlimitade.sumonarif;

import android.app.Activity;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Group 1 — OTP history (features 5 and 39).
 *
 * Lists past numbers + codes + service + time from OtpHistoryStore
 * (filled by MainActivity.onOtpArrived and by watch-list matches),
 * newest first. Each entry has Copy buttons; tapping the entry itself
 * copies its code again (feature 39 — Get Old Code). Clear All wipes
 * the local history.
 */
public class OtpHistoryActivity extends Activity {

    private LinearLayout listBox;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout root = UiKit.screen(this);
        root.addView(UiKit.title(this, Lang.t("OTP History")));

        Button clearBtn = UiKit.iconButton(this, Lang.t("Clear All"),
                UiKit.RED_BG, UiKit.RED, "trash", UiKit.RED);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, UiKit.dp(this, 6), 0, UiKit.dp(this, 8));
        clearBtn.setLayoutParams(clp);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                OtpHistoryStore.clear(OtpHistoryActivity.this);
                render();
                UiKit.toast(OtpHistoryActivity.this, Lang.t("History cleared"));
            }
        });
        root.addView(clearBtn);

        ScrollView scroll = new ScrollView(this);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                0, 1f);
        scroll.setLayoutParams(slp);
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(listBox);
        root.addView(scroll);

        setContentView(root);
        render();
    }

    @Override
    protected void onResume() {
        super.onResume();
        render();
    }

    private void render() {
        listBox.removeAllViews();
        List<OtpHistoryStore.Entry> entries =
                OtpHistoryStore.list(this);
        if (entries.isEmpty()) {
            TextView t = UiKit.label(this,
                    Lang.t("No saved codes yet — codes arrive here when a "
                    + "number gets one"));
            listBox.addView(t);
            return;
        }
        for (final OtpHistoryStore.Entry e : entries) {
            LinearLayout card = new LinearLayout(this);
            card.setOrientation(LinearLayout.VERTICAL);
            card.setBackground(UiKit.cardBg(this));
            card.setPadding(UiKit.dp(this, 12), UiKit.dp(this, 10),
                    UiKit.dp(this, 12), UiKit.dp(this, 10));
            LinearLayout.LayoutParams cp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.MATCH_PARENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            cp.setMargins(0, 0, 0, UiKit.dp(this, 8));
            card.setLayoutParams(cp);

            TextView numView = UiKit.body(this, "+" + e.number
                    + (e.service.length() > 0 ? "  —  " + e.service : ""));
            numView.setTypeface(null, android.graphics.Typeface.BOLD);
            card.addView(numView);

            TextView codeView = new TextView(this);
            codeView.setText(Lang.t("Code: ") + e.code);
            codeView.setTextSize(14);
            codeView.setTextColor(UiKit.BLUE_DARK);
            codeView.setTypeface(null, android.graphics.Typeface.BOLD);
            card.addView(codeView);

            TextView timeView = UiKit.label(this, formatTime(e.timeMs));
            card.addView(timeView);

            LinearLayout actions = UiKit.row(this);
            actions.setPadding(0, UiKit.dp(this, 6), 0, 0);
            Button copyCodeBtn = UiKit.iconButton(this, Lang.t("Copy Code"),
                    UiKit.CHIP_OFF, UiKit.INK, "copy", UiKit.INK);
            copyCodeBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    UiKit.copyText(OtpHistoryActivity.this, e.code,
                            Lang.tf("Code copied: %s", e.code));
                }
            });
            Button copyNumBtn = UiKit.iconButton(this, Lang.t("Copy Number"),
                    UiKit.CHIP_OFF, UiKit.INK, "copy", UiKit.INK);
            copyNumBtn.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    UiKit.copyText(OtpHistoryActivity.this, "+" + e.number,
                            Lang.t("Number copied"));
                }
            });
            UiKit.addWeighted(actions, copyCodeBtn, this);
            UiKit.addWeighted(actions, copyNumBtn, this);
            card.addView(actions);

            // (39) Get Old Code: tap the entry to copy its code again.
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    UiKit.copyText(OtpHistoryActivity.this, e.code,
                            Lang.tf("Code copied: %s", e.code));
                }
            });
            listBox.addView(card);
        }
    }

    private static String formatTime(long timeMs) {
        if (timeMs <= 0) return "";
        try {
            return new SimpleDateFormat("dd MMM yyyy HH:mm", Locale.US)
                    .format(new Date(timeMs));
        } catch (Exception ignored) {
            return "";
        }
    }
}
