package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;

import java.util.ArrayList;
import java.util.List;

/**
 * Group 1 — custom watch numbers (feature 29).
 *
 * Numbers the user pastes in the console to watch. They are NOT the
 * user's rented slots: a code arriving for one is only toasted and
 * saved to OTP history with service "Watch" (see the MainActivity
 * pollPublicFeed integration spec). Stored as a JSON array in
 * SharedPreferences "taker_tools_num", key "watch_numbers".
 */
public final class WatchStore {

    private static final String PREFS = "taker_tools_num";
    private static final String KEY = "watch_numbers";

    private WatchStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Add a number to the watch list. Digits only; duplicates ignored. */
    public static void add(Context ctx, String number) {
        if (ctx == null || number == null) return;
        String n = digitsOnly(number);
        if (n.length() == 0) return;
        List<String> list = list(ctx);
        if (list.contains(n)) return;
        list.add(n);
        save(ctx, list);
    }

    public static void remove(Context ctx, String number) {
        if (ctx == null || number == null) return;
        String n = digitsOnly(number);
        List<String> list = list(ctx);
        if (!list.remove(n)) return;
        save(ctx, list);
    }

    public static List<String> list(Context ctx) {
        List<String> out = new ArrayList<String>();
        if (ctx == null) return out;
        String raw = prefs(ctx).getString(KEY, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                String n = arr.optString(i, "");
                if (n.length() > 0 && !out.contains(n)) out.add(n);
            }
        } catch (Exception ignored) {
            // Corrupt JSON: treat as empty rather than crashing.
        }
        return out;
    }

    private static void save(Context ctx, List<String> list) {
        JSONArray arr = new JSONArray();
        for (String n : list) arr.put(n);
        prefs(ctx).edit().putString(KEY, arr.toString()).apply();
    }

    private static String digitsOnly(String s) {
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') out.append(c);
        }
        return out.toString();
    }
}
