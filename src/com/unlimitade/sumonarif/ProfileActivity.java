package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Bundle;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * (23) Local profile: display name + optional email, stored in
 * "taker_tools_profile", used as the identity on the local leaderboard.
 * (24) Local leaderboard: stats computed from Group 1's OtpHistoryStore
 * (record/list/clear). CLEARLY labeled "On this phone only — no server".
 * If the history is empty or the store is not in this build, shows
 * "No codes yet" — never invents leaderboard entries.
 * OtpHistoryStore is reached by reflection so this file compiles and
 * runs even before Group 1 lands; a missing store is reported plainly.
 */
public class ProfileActivity extends Activity {

    public static final String PROFILE_PREFS = "taker_tools_profile";
    private static final String KEY_NAME = "profile_name";
    private static final String KEY_EMAIL = "profile_email";

    private EditText nameField;
    private EditText emailField;
    private TextView statsView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = UiKit.screen(this);
        root.setBackgroundColor(Theme.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        root.addView(titleView(Lang.get(this, "profile")));

        SharedPreferences p = getSharedPreferences(
                PROFILE_PREFS, Context.MODE_PRIVATE);

        TextView nameLabel = UiKit.label(this,
                Lang.get(this, "display_name"));
        nameLabel.setTextColor(Theme.gray(this));
        root.addView(nameLabel);
        nameField = new EditText(this);
        nameField.setText(p.getString(KEY_NAME, ""));
        nameField.setTextColor(Theme.ink(this));
        root.addView(nameField);

        TextView emailLabel = UiKit.label(this,
                Lang.get(this, "email_optional"));
        emailLabel.setTextColor(Theme.gray(this));
        root.addView(emailLabel);
        emailField = new EditText(this);
        emailField.setText(p.getString(KEY_EMAIL, ""));
        emailField.setTextColor(Theme.ink(this));
        root.addView(emailField);

        Button saveBtn = UiKit.iconButton(this,
                Lang.get(this, "save"), UiKit.BLUE, 0xFFFFFFFF, "save", 0xFFFFFFFF);
        saveBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getSharedPreferences(PROFILE_PREFS, Context.MODE_PRIVATE)
                        .edit()
                        .putString(KEY_NAME, nameField.getText().toString().trim())
                        .putString(KEY_EMAIL, emailField.getText().toString().trim())
                        .apply();
                UiKit.toast(ProfileActivity.this,
                        Lang.get(ProfileActivity.this, "saved"));
                refreshStats();
            }
        });
        root.addView(saveBtn);

        TextView lbTitle = new TextView(this);
        lbTitle.setText(Lang.get(this, "leaderboard"));
        lbTitle.setTextSize(11);
        lbTitle.setTextColor(Theme.ink(this));
        lbTitle.setTypeface(null, android.graphics.Typeface.BOLD);
        lbTitle.setPadding(0, UiKit.dp(this, 16), 0, UiKit.dp(this, 4));
        root.addView(lbTitle);

        statsView = new TextView(this);
        statsView.setTextSize(10);
        statsView.setTextColor(Theme.ink(this));
        root.addView(statsView);

        Button clearBtn = UiKit.iconButton(this,
                Lang.get(this, "clear_history"), Theme.chipOff(this),
                Theme.ink(this), "trash", Theme.ink(this));
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearHistory();
            }
        });
        root.addView(clearBtn);

        Button backBtn = UiKit.iconButton(this,
                Lang.get(this, "back"), Theme.chipOff(this),
                Theme.ink(this), "back", Theme.ink(this));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        root.addView(backBtn);

        refreshStats();
    }

    /** Theme-aware title (UiKit.title hard-codes the light INK). */
    private TextView titleView(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(Theme.ink(this));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        return t;
    }

    /** Identity shown on the local leaderboard. */
    public static String displayName(Context ctx) {
        String n = ctx.getSharedPreferences(PROFILE_PREFS,
                Context.MODE_PRIVATE).getString(KEY_NAME, "").trim();
        return n.length() > 0 ? n : "TAKER";
    }

    private void refreshStats() {
        java.util.List<HistoryEntry> entries = loadHistory();
        if (entries == null) {
            statsView.setText(Lang.get(this, "history_unavailable"));
            return;
        }
        if (entries.isEmpty()) {
            statsView.setText(Lang.get(this, "no_codes_yet"));
            return;
        }
        int codes = entries.size();
        java.util.HashSet<String> numbers = new java.util.HashSet<String>();
        java.util.HashMap<String, Integer> rangeCount =
                new java.util.HashMap<String, Integer>();
        for (int i = 0; i < entries.size(); i++) {
            HistoryEntry e = entries.get(i);
            if (e.number != null && e.number.length() > 0) {
                numbers.add(e.number);
                String range = e.number.length() >= 5
                        ? e.number.substring(0, 5) + "XXX" : e.number;
                Integer c = rangeCount.get(range);
                rangeCount.put(range, c == null ? 1 : c + 1);
            }
        }
        String best = "—";
        int bestCount = 0;
        for (java.util.Map.Entry<String, Integer> en
                : rangeCount.entrySet()) {
            if (en.getValue() > bestCount) {
                bestCount = en.getValue();
                best = en.getKey();
            }
        }
        StringBuilder sb = new StringBuilder();
        sb.append(displayName(this)).append("\n");
        sb.append(Lang.get(this, "codes_received")).append(codes).append("\n");
        sb.append(Lang.get(this, "numbers_used")).append(numbers.size())
                .append("\n");
        sb.append(Lang.get(this, "best_range")).append(best);
        if (bestCount > 0) sb.append(" (").append(bestCount).append(")");
        statsView.setText(sb.toString());
    }

    private void clearHistory() {
        try {
            Class<?> store = Class.forName(
                    "com.unlimitade.sumonarif.OtpHistoryStore");
            java.lang.reflect.Method clear = store.getMethod(
                    "clear", Context.class);
            clear.invoke(null, this);
            UiKit.toast(this, Lang.get(this, "history_cleared"));
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "history_unavailable"));
        }
        refreshStats();
    }

    private static class HistoryEntry {
        String number = "";
        String code = "";
        String service = "";
        long timeMs = 0;
    }

    /**
     * Reads OtpHistoryStore.list(Context) by reflection.
     * Returns null when the store class is not in this build.
     */
    private java.util.List<HistoryEntry> loadHistory() {
        try {
            Class<?> store = Class.forName(
                    "com.unlimitade.sumonarif.OtpHistoryStore");
            java.lang.reflect.Method list = store.getMethod(
                    "list", Context.class);
            Object result = list.invoke(null, this);
            if (!(result instanceof java.util.List)) return null;
            java.util.List<?> raw = (java.util.List<?>) result;
            java.util.List<HistoryEntry> out =
                    new java.util.ArrayList<HistoryEntry>();
            for (int i = 0; i < raw.size(); i++) {
                Object e = raw.get(i);
                if (e == null) continue;
                HistoryEntry he = new HistoryEntry();
                he.number = readStringField(e, "number");
                he.code = readStringField(e, "code");
                he.service = readStringField(e, "service");
                he.timeMs = readLongField(e, "timeMs");
                out.add(he);
            }
            return out;
        } catch (Exception e) {
            return null;
        }
    }

    private static String readStringField(Object o, String name) {
        try {
            java.lang.reflect.Field f = o.getClass().getField(name);
            Object v = f.get(o);
            return v == null ? "" : String.valueOf(v);
        } catch (Exception e) {
            try {
                String getter = "get" + Character.toUpperCase(name.charAt(0))
                        + name.substring(1);
                java.lang.reflect.Method m = o.getClass().getMethod(getter);
                Object v = m.invoke(o);
                return v == null ? "" : String.valueOf(v);
            } catch (Exception ignored) {
                return "";
            }
        }
    }

    private static long readLongField(Object o, String name) {
        try {
            java.lang.reflect.Field f = o.getClass().getField(name);
            Object v = f.get(o);
            if (v instanceof Number) return ((Number) v).longValue();
            return 0;
        } catch (Exception e) {
            return 0;
        }
    }
}
