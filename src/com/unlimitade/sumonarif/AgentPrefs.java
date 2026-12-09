package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;

/**
 * Group 5 — Automation Agent toggles + last-action stamps.
 *
 * All state lives in the agent's own prefs file "taker_agent" — never
 * in another tool's file, so the agent can never corrupt a tool's
 * settings. Nothing here touches the network or any slot.
 *
 * Defaults (user-approved):
 *   arrival forward .... ON  — copy + notify already happen on every
 *                             arrival; this toggle gates the Telegram
 *                             forward (and, together with historyOn,
 *                             the history save — see onOtpArrived spec).
 *   offer next ......... ON  — offer the next number from the
 *                             strongest range when a code arrives.
 *   auto-take .......... OFF — opt-in only: delete the used number
 *                             and take a new one when a code arrives.
 *   daily summary ...... OFF — once per day on launch.
 *   history ............ ON  — save every arrived code to history.
 */
public final class AgentPrefs {

    public static final String PREFS = "taker_agent";

    private static final String KEY_ARRIVAL = "agent_arrival_forward";
    private static final String KEY_OFFER = "agent_offer_next";
    private static final String KEY_AUTO_TAKE = "agent_auto_take";
    private static final String KEY_DAILY = "agent_daily_summary";
    private static final String KEY_HISTORY = "agent_history";
    private static final String KEY_LAST_SUMMARY_DATE =
            "agent_last_summary_date";
    private static final String KEY_LAST_FORWARD_MS = "agent_last_forward_ms";
    private static final String KEY_LAST_MAIL_PULL_MS =
            "agent_last_mail_pull_ms";
    private static final String KEY_LAST_TOTP_COPY_MS =
            "agent_last_totp_copy_ms";
    private static final String KEY_LAST_FLOAT_MS = "agent_last_float_ms";
    /** 6.1.4: the service the user picked in the Numbers screen
     *  ("facebook" or "whatsapp"). The Agent reads this the moment
     *  the user picks — it always knows which service is chosen. */
    private static final String KEY_CHOSEN_SERVICE = "agent_chosen_service";
    /** 6.1.4: numbers bound to the service they were taken for —
     *  JSON array of {number, service, timeMs}, newest first, max 50.
     *  A number is bound the moment it is gotten, so it is never
     *  "just a random number": it belongs to the Facebook (or
     *  WhatsApp) account the user creates with it. */
    private static final String KEY_NUMBER_BINDINGS = "agent_number_bindings";
    private static final int MAX_BINDINGS = 50;

    private AgentPrefs() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** Rule 1 — forward arrived codes to Telegram. Default ON. */
    public static boolean arrivalOn(Context ctx) {
        if (ctx == null) return true;
        return prefs(ctx).getBoolean(KEY_ARRIVAL, true);
    }

    public static void setArrivalOn(Context ctx, boolean on) {
        if (ctx == null) return;
        prefs(ctx).edit().putBoolean(KEY_ARRIVAL, on).apply();
    }

    /** Rule 2a — offer the next number when one is used up. Default ON. */
    public static boolean offerNextOn(Context ctx) {
        if (ctx == null) return true;
        return prefs(ctx).getBoolean(KEY_OFFER, true);
    }

    public static void setOfferNextOn(Context ctx, boolean on) {
        if (ctx == null) return;
        prefs(ctx).edit().putBoolean(KEY_OFFER, on).apply();
    }

    /** Rule 2b — auto-take the next number on code arrival.
     *  Opt-in only. Default OFF. */
    public static boolean autoTakeOn(Context ctx) {
        if (ctx == null) return false;
        return prefs(ctx).getBoolean(KEY_AUTO_TAKE, false);
    }

    public static void setAutoTakeOn(Context ctx, boolean on) {
        if (ctx == null) return;
        prefs(ctx).edit().putBoolean(KEY_AUTO_TAKE, on).apply();
    }

    /** Rule 3 — daily summary notification. Default OFF. */
    public static boolean dailySummaryOn(Context ctx) {
        if (ctx == null) return false;
        return prefs(ctx).getBoolean(KEY_DAILY, false);
    }

    public static void setDailySummaryOn(Context ctx, boolean on) {
        if (ctx == null) return;
        prefs(ctx).edit().putBoolean(KEY_DAILY, on).apply();
    }

    /** Rule 4 — save every arrived code to history. Default ON. */
    public static boolean historyOn(Context ctx) {
        if (ctx == null) return true;
        return prefs(ctx).getBoolean(KEY_HISTORY, true);
    }

    public static void setHistoryOn(Context ctx, boolean on) {
        if (ctx == null) return;
        prefs(ctx).edit().putBoolean(KEY_HISTORY, on).apply();
    }

    /** Date (yyyy-MM-dd) the last daily summary was sent, "" if none. */
    public static String lastSummaryDate(Context ctx) {
        if (ctx == null) return "";
        String d = prefs(ctx).getString(KEY_LAST_SUMMARY_DATE, "");
        return d == null ? "" : d;
    }

    public static void setLastSummaryDate(Context ctx, String date) {
        if (ctx == null) return;
        prefs(ctx).edit().putString(KEY_LAST_SUMMARY_DATE,
                date == null ? "" : date).apply();
    }

    public static long lastForwardMs(Context ctx) {
        if (ctx == null) return 0;
        return prefs(ctx).getLong(KEY_LAST_FORWARD_MS, 0);
    }

    public static void setLastForwardMs(Context ctx, long ms) {
        if (ctx == null) return;
        prefs(ctx).edit().putLong(KEY_LAST_FORWARD_MS, ms).apply();
    }

    public static long lastMailPullMs(Context ctx) {
        if (ctx == null) return 0;
        return prefs(ctx).getLong(KEY_LAST_MAIL_PULL_MS, 0);
    }

    public static void setLastMailPullMs(Context ctx, long ms) {
        if (ctx == null) return;
        prefs(ctx).edit().putLong(KEY_LAST_MAIL_PULL_MS, ms).apply();
    }

    public static long lastTotpCopyMs(Context ctx) {
        if (ctx == null) return 0;
        return prefs(ctx).getLong(KEY_LAST_TOTP_COPY_MS, 0);
    }

    public static void setLastTotpCopyMs(Context ctx, long ms) {
        if (ctx == null) return;
        prefs(ctx).edit().putLong(KEY_LAST_TOTP_COPY_MS, ms).apply();
    }

    public static long lastFloatMs(Context ctx) {
        if (ctx == null) return 0;
        return prefs(ctx).getLong(KEY_LAST_FLOAT_MS, 0);
    }

    public static void setLastFloatMs(Context ctx, long ms) {
        if (ctx == null) return;
        prefs(ctx).edit().putLong(KEY_LAST_FLOAT_MS, ms).apply();
    }

    /** 6.1.4 — the service the user picked in the Numbers screen.
     *  "facebook" by default (the first service). Only the two real
     *  services are accepted; anything else is ignored. */
    public static String getChosenService(Context ctx) {
        if (ctx == null) return "facebook";
        String s = prefs(ctx).getString(KEY_CHOSEN_SERVICE, "facebook");
        if ("whatsapp".equals(s)) return "whatsapp";
        return "facebook";
    }

    public static void setChosenService(Context ctx, String service) {
        if (ctx == null) return;
        if (!"facebook".equals(service) && !"whatsapp".equals(service)) return;
        prefs(ctx).edit().putString(KEY_CHOSEN_SERVICE, service).apply();
    }

    /** One number bound to the service it was taken for. */
    public static class Binding {
        public String number;
        public String service;
        public long timeMs;

        public Binding(String number, String service, long timeMs) {
            this.number = number == null ? "" : number;
            this.service = service == null ? "" : service;
            this.timeMs = timeMs;
        }
    }

    /** Bind a number to a service the moment it is gotten. A number
     *  already bound is re-bound (newest first) — one entry per
     *  number, never duplicates. */
    public static void bindNumber(Context ctx, String number, String service) {
        if (ctx == null || number == null || service == null) return;
        if (number.length() == 0) return;
        if (!"facebook".equals(service) && !"whatsapp".equals(service)) return;
        List<Binding> list = bindings(ctx);
        List<Binding> out = new ArrayList<Binding>();
        out.add(new Binding(number, service, System.currentTimeMillis()));
        for (Binding b : list) {
            if (!b.number.equals(number)) out.add(b);
        }
        while (out.size() > MAX_BINDINGS) out.remove(out.size() - 1);
        saveBindings(ctx, out);
    }

    /** The service a number was taken for, or "" when unbound. */
    public static String bindingFor(Context ctx, String number) {
        if (ctx == null || number == null) return "";
        for (Binding b : bindings(ctx)) {
            if (b.number.equals(number)) return b.service;
        }
        return "";
    }

    /** All bindings, newest first. Never null. */
    public static List<Binding> bindings(Context ctx) {
        List<Binding> out = new ArrayList<Binding>();
        if (ctx == null) return out;
        String raw = prefs(ctx).getString(KEY_NUMBER_BINDINGS, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                out.add(new Binding(
                        o.optString("number", ""),
                        o.optString("service", ""),
                        o.optLong("timeMs", 0)));
            }
        } catch (Exception ignored) {
            // Corrupt JSON: treat as empty rather than crashing.
        }
        return out;
    }

    private static void saveBindings(Context ctx, List<Binding> list) {
        JSONArray arr = new JSONArray();
        for (Binding b : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("number", b.number);
                o.put("service", b.service);
                o.put("timeMs", b.timeMs);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        prefs(ctx).edit().putString(KEY_NUMBER_BINDINGS, arr.toString()).apply();
    }
}
