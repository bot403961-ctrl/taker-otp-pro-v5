package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Group 1 — OTP history store (features 5 and 39).
 *
 * Local record of past numbers + codes + service + time, kept in
 * SharedPreferences "taker_tools_num" under key "otp_history" as a
 * JSON array string, newest first, capped at 100 entries (oldest
 * dropped). A repeat record of the same number + same code is ignored
 * so the public-feed poll (which re-reads the last 50 OTPs every
 * tick) can never fill the list with duplicates.
 *
 * Fixed API — Group 4's leaderboard reads this store.
 */
public final class OtpHistoryStore {

    private static final String PREFS = "taker_tools_num";
    private static final String KEY = "otp_history";
    private static final int MAX_ENTRIES = 100;

    public static class Entry {
        public String number;
        public String code;
        public String service;
        public long timeMs;

        public Entry() {
            number = "";
            code = "";
            service = "";
            timeMs = 0;
        }

        public Entry(String number, String code, String service,
                long timeMs) {
            this.number = number == null ? "" : number;
            this.code = code == null ? "" : code;
            this.service = service == null ? "" : service;
            this.timeMs = timeMs;
        }
    }

    private OtpHistoryStore() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Record one arrived code. Newest first; same number + same code
     *  is recorded only once. */
    public static void record(Context ctx, String number, String code,
            String service) {
        if (ctx == null || number == null || code == null) return;
        if (number.length() == 0 || code.length() == 0) return;
        List<Entry> list = list(ctx);
        for (Entry e : list) {
            if (e.number.equals(number) && e.code.equals(code)) return;
        }
        list.add(0, new Entry(number, code, service,
                System.currentTimeMillis()));
        while (list.size() > MAX_ENTRIES) {
            list.remove(list.size() - 1);
        }
        save(ctx, list);
    }

    /** Newest first. Never null. */
    public static List<Entry> list(Context ctx) {
        List<Entry> out = new ArrayList<Entry>();
        if (ctx == null) return out;
        String raw = prefs(ctx).getString(KEY, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                out.add(new Entry(
                        o.optString("number", ""),
                        o.optString("code", ""),
                        o.optString("service", ""),
                        o.optLong("timeMs", 0)));
            }
        } catch (Exception ignored) {
            // Corrupt JSON: treat as empty rather than crashing.
        }
        return out;
    }

    public static void clear(Context ctx) {
        if (ctx == null) return;
        prefs(ctx).edit().remove(KEY).apply();
    }

    private static void save(Context ctx, List<Entry> list) {
        JSONArray arr = new JSONArray();
        for (Entry e : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("number", e.number);
                o.put("code", e.code);
                o.put("service", e.service);
                o.put("timeMs", e.timeMs);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply();
    }
}
