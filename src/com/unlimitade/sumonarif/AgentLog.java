package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Group 5 — Automation Agent activity log.
 *
 * Real entries only: every entry is written at the moment the thing
 * actually happened (code arrived, code forwarded, number offered or
 * taken, summary sent, temp-mail code pulled, 2FA code copied,
 * floating window opened, rule switched). Nothing is written
 * speculatively and nothing is ever invented for display.
 *
 * Kept in the agent's own prefs file "taker_agent" under key
 * "agent_log" as a JSON array string, newest first, capped at 50
 * entries (oldest dropped). An entry is {timeMs, text}.
 */
public final class AgentLog {

    private static final String PREFS = "taker_agent";
    private static final String KEY = "agent_log";
    private static final int MAX_ENTRIES = 50;

    public static class Entry {
        public long timeMs;
        public String text;

        public Entry() {
            timeMs = 0;
            text = "";
        }

        public Entry(long timeMs, String text) {
            this.timeMs = timeMs;
            this.text = text == null ? "" : text;
        }
    }

    private AgentLog() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Append one real event. Newest first; empty text is ignored. */
    public static void append(Context ctx, String text) {
        if (ctx == null || text == null) return;
        if (text.length() == 0) return;
        List<Entry> list = list(ctx);
        list.add(0, new Entry(System.currentTimeMillis(), text));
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
                        o.optLong("timeMs", 0),
                        o.optString("text", "")));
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
                o.put("timeMs", e.timeMs);
                o.put("text", e.text);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs(ctx).edit().putString(KEY, arr.toString()).apply();
    }
}
