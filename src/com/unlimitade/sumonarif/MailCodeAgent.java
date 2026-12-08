package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.Html;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;

/**
 * Group 5 — temp-mail code puller for the Automation Agent.
 *
 * Reuses the PROVEN GuerrillaMail API TempMailActivity already uses
 * (verified live 2026-12-08): the SAME prefs file "taker_tools_mail",
 * the SAME saved sid_token (gm_sid) + address (gm_addr), the SAME
 * endpoints (check_email, fetch_email). No second inbox, no second
 * session — the agent reads the inbox the user already has.
 *
 *   check_email&seq=0&sid_token=... -> list of inbox messages
 *   fetch_email&email_id=...&sid_token=... -> mail_body + subject
 *
 * Synchronous — callers MUST run it off the UI thread. The proxy the
 * user set in Settings applies (ProxyPrefs.applyTo, like every other
 * ApiClient the agent creates). Returns the latest code found in the
 * inbox, or "" when there is no session, no message, or no code in
 * the newest messages.
 *
 * List order: GuerrillaMail's check_email list is oldest-first, so
 * the newest message is LAST — the pull checks the last 3 messages,
 * newest first. If a phone test ever shows a stale code here, flip
 * the iteration to start from the first item instead.
 */
public final class MailCodeAgent {

    private static final String PREFS = "taker_tools_mail";
    private static final String KEY_SID = "gm_sid";
    private static final String KEY_ADDR = "gm_addr";
    private static final String GM_BASE =
            "https://api.guerrillamail.com/ajax.php";

    private MailCodeAgent() {}

    private static SharedPreferences prefs(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    /** True when a temp-mail session was saved (address + sid_token). */
    public static boolean hasSession(Context ctx) {
        if (ctx == null) return false;
        String sid = prefs(ctx).getString(KEY_SID, "");
        String addr = prefs(ctx).getString(KEY_ADDR, "");
        return sid != null && sid.length() > 0
                && addr != null && addr.length() > 0;
    }

    /** The saved temp-mail address, "" when none was saved. */
    public static String savedAddress(Context ctx) {
        if (ctx == null) return "";
        String addr = prefs(ctx).getString(KEY_ADDR, "");
        return addr == null ? "" : addr;
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Exception e) {
            return s;
        }
    }

    /** Pull the latest code from the saved inbox, or "".
     *  Checks the newest message first: its excerpt, then its full
     *  body + subject; falls back to the two messages before it. */
    public static String pullLatestCode(Context ctx) {
        if (ctx == null) return "";
        String sid = prefs(ctx).getString(KEY_SID, "");
        if (sid == null || sid.length() == 0) return "";
        try {
            ApiClient api = new ApiClient();
            ProxyPrefs.applyTo(api, ctx);
            ApiClient.Result r = api.publicGet(GM_BASE
                    + "?f=check_email&seq=0&sid_token=" + enc(sid));
            if (r.code != 200) return "";
            JSONObject j = new JSONObject(r.body);
            JSONArray list = j.optJSONArray("list");
            if (list == null || list.length() == 0) return "";
            int checked = 0;
            for (int i = list.length() - 1; i >= 0 && checked < 3; i--) {
                JSONObject m = list.optJSONObject(i);
                if (m == null) continue;
                checked++;
                String code = extractDigits(m.optString("mail_excerpt", ""));
                if (code.length() > 0) return code;
                String id = String.valueOf(m.optInt("mail_id", 0));
                if ("0".equals(id)) continue;
                ApiClient.Result fr = api.publicGet(GM_BASE
                        + "?f=fetch_email&email_id=" + enc(id)
                        + "&sid_token=" + enc(sid));
                if (fr.code != 200) continue;
                JSONObject fj = new JSONObject(fr.body);
                String body = stripHtml(fj.optString("mail_body", ""));
                code = extractDigits(body);
                if (code.length() > 0) return code;
                code = extractDigits(fj.optString("mail_subject", ""));
                if (code.length() > 0) return code;
            }
            return "";
        } catch (Exception ignored) {
            return "";
        }
    }

    /** Same digit-extraction as MainActivity/TempMailActivity: a code
     *  is 4-8 digits; keep the first 4-8 digit run when the text mixes
     *  a code with a longer phone number. */
    private static String extractDigits(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') out.append(c);
        }
        String d = out.toString();
        if (d.length() > 8) {
            java.util.regex.Matcher m =
                    java.util.regex.Pattern.compile("\\d{4,8}").matcher(s);
            if (m.find()) return m.group();
        }
        return d;
    }

    /** GuerrillaMail bodies/excerpts arrive HTML-escaped and wrapped
     *  in tags — strip them so codes are read from plain text. */
    private static String stripHtml(String s) {
        if (s == null) return "";
        try {
            return Html.fromHtml(s).toString().trim();
        } catch (Exception e) {
            return s.replaceAll("<[^>]*>", "").trim();
        }
    }
}
