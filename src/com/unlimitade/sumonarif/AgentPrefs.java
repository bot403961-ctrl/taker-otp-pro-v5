package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;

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
    /** Pending MainActivity command handed off from the Agent chat. */
    private static final String KEY_PENDING_COMMAND = "agent_pending_command";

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

    /** Pending MainActivity command handed off from the Agent chat
     *  ("get_number", "get_number:facebook", "delete_number",
     *  "change_number", "clear_tabs"). "" means none. MainActivity's
     *  onResume reads it, clears it, then runs the real method. */
    public static String getPendingCommand(Context ctx) {
        if (ctx == null) return "";
        String c = prefs(ctx).getString(KEY_PENDING_COMMAND, "");
        return c == null ? "" : c;
    }

    public static void setPendingCommand(Context ctx, String cmd) {
        if (ctx == null) return;
        prefs(ctx).edit().putString(KEY_PENDING_COMMAND,
                cmd == null ? "" : cmd).apply();
    }

    public static void clearPendingCommand(Context ctx) {
        if (ctx == null) return;
        prefs(ctx).edit().remove(KEY_PENDING_COMMAND).apply();
    }
}
