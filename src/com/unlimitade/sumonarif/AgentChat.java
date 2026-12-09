package com.unlimitade.sumonarif;

import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Group 5 — Agent chat command engine.
 *
 * On-device keyword matching only (normalized contains, Arabic +
 * English), no AI server, no network beyond the app's own APIs.
 * Every command maps to a real wired function. Two execution classes:
 *
 * (A) Direct actions — executed right here in the chat and answered
 *     here: open screens, copy latest code, forward to Telegram, open
 *     the floating window, pull temp-mail code, copy current TOTP,
 *     strongest range, today's summary, live status, help.
 *
 * (B) MainActivity actions — get / delete / change number, clear tabs
 *     touch MainActivity's in-memory slots, so this class cannot do
 *     them directly. It writes the command string to prefs taker_agent
 *     key "agent_pending_command", replies that it is happening, and
 *     the caller finishes to the main screen; MainActivity.onResume
 *     reads the key, clears it, runs the real method, and appends the
 *     outcome to AgentLog. The reply NEVER says "done" — only that
 *     the work started and the main screen opened.
 *
 * Replies are in the language of the command (Arabic characters in
 * the input → Arabic reply, else English). Unknown commands get an
 * honest "I can't do that yet" + the command list — never a fake
 * reply, never a pretended action. Every executed command + its
 * outcome is logged to AgentLog.
 *
 * The chat itself is a normal in-app screen inside AutomationActivity
 * (the Agent tab) — never a floating window, never launched through
 * FloatingService. Only the "open facebook window" command opens a
 * FloatingService window, for the real Facebook site.
 *
 * 6.1.2 — restriction-free direct orders: anything the user orders
 * in this chat that the app can do runs AT ONCE — no confirmation
 * dialog, no "are you sure", no rule-toggle check. The Rules
 * switches govern AUTOMATIC background actions only (forward on
 * arrival, auto-take, daily summary). Hard limits that NEVER run:
 * auto-create accounts, auto-fill / auto-click any login or signup,
 * bulk account creation, auto-enter an OTP code into a login, and
 * fingerprint spoofing / OTP-monitor hooks.
 *
 * Dedicated to this app only: it runs on-device, serves TAKER Vault
 * functions only (numbers, codes, Facebook tools, TOTP, temp mail,
 * history, settings), and talks to nothing outside the app — no AI
 * server, no other app, no other service. Its only network is the
 * app’s own: the takersms numbers API, temp-mail code pull, and
 * Telegram forwarding with the bot token the user saved himself.
 */
public final class AgentChat {

    private static final String PKG = "com.unlimitade.sumonarif";
    private static final String CHAT_KEY = "chat_log";
    private static final int MAX_CHAT = 50;
    private static final String FLOAT_ACTION =
            "com.unlimitade.sumonarif.OPEN_URL";
    private static final String FLOAT_EXTRA_TITLE = "title";
    private static final String FLOAT_EXTRA_URL = "url";

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** Reply callback. openMainScreen=true means the caller should
     *  finish to the main screen (class B handoff). */
    public interface ReplyListener {
        void onReply(String text, boolean openMainScreen);
    }

    public static class Msg {
        public String who; // "user" or "agent"
        public String text;
        public long timeMs;

        public Msg() {
            who = "";
            text = "";
            timeMs = 0;
        }

        public Msg(String who, String text, long timeMs) {
            this.who = who == null ? "" : who;
            this.text = text == null ? "" : text;
            this.timeMs = timeMs;
        }
    }

    private AgentChat() {}

    // ---------- Chat log persistence (prefs taker_agent) ----------

    /** Chronological (oldest first), newest at the bottom. Capped at 50. */
    public static List<Msg> loadChat(Context ctx) {
        List<Msg> out = new ArrayList<Msg>();
        if (ctx == null) return out;
        String raw = ctx.getSharedPreferences(AgentPrefs.PREFS,
                Context.MODE_PRIVATE).getString(CHAT_KEY, "");
        if (raw == null || raw.length() == 0) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                out.add(new Msg(o.optString("who", ""),
                        o.optString("text", ""), o.optLong("timeMs", 0)));
            }
        } catch (Exception ignored) {
            // Corrupt JSON: treat as empty rather than crashing.
        }
        return out;
    }

    public static void saveMessage(Context ctx, String who, String text) {
        if (ctx == null || text == null || text.length() == 0) return;
        List<Msg> list = loadChat(ctx);
        list.add(new Msg(who, text, System.currentTimeMillis()));
        while (list.size() > MAX_CHAT) list.remove(0);
        JSONArray arr = new JSONArray();
        for (Msg m : list) {
            try {
                JSONObject o = new JSONObject();
                o.put("who", m.who);
                o.put("text", m.text);
                o.put("timeMs", m.timeMs);
                arr.put(o);
            } catch (Exception ignored) {}
        }
        ctx.getSharedPreferences(AgentPrefs.PREFS, Context.MODE_PRIVATE)
                .edit().putString(CHAT_KEY, arr.toString()).apply();
    }

    public static void clearChat(Context ctx) {
        if (ctx == null) return;
        ctx.getSharedPreferences(AgentPrefs.PREFS, Context.MODE_PRIVATE)
                .edit().remove(CHAT_KEY).apply();
    }

    // ---------- Language + normalization ----------

    /** True when the text contains any Arabic letter. */
    public static boolean isArabic(String s) {
        if (s == null) return false;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= 0x0600 && c <= 0x06FF) return true;
        }
        return false;
    }

    private static String norm(String s) {
        if (s == null) return "";
        String t = s.trim().toLowerCase(Locale.US);
        StringBuilder out = new StringBuilder();
        boolean lastSpace = false;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == ' ' || c == '\t' || c == '\n' || c == '\r') {
                if (!lastSpace) out.append(' ');
                lastSpace = true;
            } else {
                out.append(c);
                lastSpace = false;
            }
        }
        return out.toString();
    }

    private static boolean has(String n, String... keys) {
        for (int i = 0; i < keys.length; i++) {
            if (n.contains(keys[i])) return true;
        }
        return false;
    }

    // ---------- Entry point ----------

    public static void handle(final Context ctx, final String input,
            final ReplyListener listener) {
        if (ctx == null || listener == null) return;
        final String raw = input == null ? "" : input.trim();
        if (raw.length() == 0) {
            reply(listener, isArabic(raw) ? "اكتب أمرًا — أو اكتب مساعدة"
                    : "Type a command — or type help", false);
            return;
        }
        final boolean ar = isArabic(raw);
        final String n = norm(raw);

        // Help — list what the agent can do.
        if (has(n, "help", "مساعدة", "مساعده", "what can you do",
                "بتقدر تعمل شنو")) {
            reply(listener, ar ? helpAr() : helpEn(), false);
            AgentLog.append(ctx, Lang.t("Chat: help asked"));
            return;
        }

        // (A) Facebook Tools screen — checked BEFORE "open facebook
        // window": "open facebook tools" contains "open facebook".
        if (has(n, "open facebook tools", "facebook tools",
                "افتح أدوات فيسبوك", "أدوات فيسبوك")) {
            launch(ctx, "FbToolsActivity");
            reply(listener, ar ? "سأفتح أدوات فيسبوك."
                    : "Opening Facebook Tools.", false);
            AgentLog.append(ctx, Lang.t("Chat: opened Facebook Tools"));
            return;
        }

        // (A) Open Facebook floating window — checked BEFORE get-number,
        // because both mention Facebook.
        if (has(n, "open facebook", "facebook window", "افتح نافذة فيسبوك",
                "افتح فيسبوك", "نافذة فيسبوك")) {
            openFloatWindow(ctx, ar, listener);
            return;
        }

        // (A) Other service floating windows — the same real sites
        // as the Floating Windows grid, opened at once, no confirmation.
        if (has(n, "open whatsapp", "whatsapp window",
                "افتح نافذة واتساب", "افتح واتساب", "نافذة واتساب")) {
            openFloatWindowFor(ctx, ar, listener, "WhatsApp",
                    "https://web.whatsapp.com", "واتساب");
            return;
        }
        if (has(n, "open instagram", "instagram window",
                "افتح نافذة انستغرام", "افتح انستغرام", "نافذة انستغرام")) {
            openFloatWindowFor(ctx, ar, listener, "Instagram",
                    "https://www.instagram.com", "انستغرام");
            return;
        }
        if (has(n, "open gmail", "gmail window",
                "افتح نافذة جيميل", "افتح جيميل", "نافذة جيميل")) {
            openFloatWindowFor(ctx, ar, listener, "Gmail",
                    "https://mail.google.com/mail/mu/mp/11/", "جيميل");
            return;
        }
        if (has(n, "open tiktok", "tiktok window",
                "افتح نافذة تيك توك", "افتح تيك توك", "نافذة تيك توك")) {
            openFloatWindowFor(ctx, ar, listener, "TikTok",
                    "https://m.tiktok.com", "تيك توك");
            return;
        }
        if (has(n, "open temp mail window", "temp mail window",
                "افتح نافذة البريد المؤقت", "نافذة البريد المؤقت")) {
            openFloatWindowFor(ctx, ar, listener, "Temp Mail",
                    "taker://tempmail", "البريد المؤقت");
            return;
        }

        // (B) Get number — MainActivity slots, via pending handoff.
        if (has(n, "جيب لي رقم", "جيب رقم", "get number", "new number",
                "give me a number", "عايز رقم")) {
            String svc = "";
            if (has(n, "فيسبوك", "facebook")) svc = "facebook";
            else if (has(n, "واتساب", "whatsapp")) svc = "whatsapp";
            String cmd = "get_number" + (svc.length() > 0 ? ":" + svc : "");
            AgentPrefs.setPendingCommand(ctx, cmd);
            AgentLog.append(ctx, Lang.t("Chat: get number")
                    + (svc.length() > 0 ? " (" + svc + ")" : "")
                    + Lang.t(" — handed to main screen"));
            if (ar) {
                reply(listener, "facebook".equals(svc)
                        ? "حاضر، سأحضر لك رقم فيسبوك الآن — سأفتح الشاشة الرئيسية."
                        : "whatsapp".equals(svc)
                        ? "حاضر، سأحضر لك رقم واتساب الآن — سأفتح الشاشة الرئيسية."
                        : "حاضر، سأحضر لك رقمًا الآن — سأفتح الشاشة الرئيسية.",
                        true);
            } else {
                reply(listener, "facebook".equals(svc)
                        ? "Taking a Facebook number now — opening the main screen."
                        : "whatsapp".equals(svc)
                        ? "Taking a WhatsApp number now — opening the main screen."
                        : "Taking a number now — opening the main screen.",
                        true);
            }
            return;
        }

        // (B) Delete number.
        if (has(n, "احذف الرقم", "احذف رقم", "delete number",
                "remove number", "delete the number")) {
            AgentPrefs.setPendingCommand(ctx, "delete_number");
            AgentLog.append(ctx, Lang.t("Chat: delete number — handed to main screen"));
            reply(listener, ar
                    ? "حاضر، سأحذف الرقم الآن — سأفتح الشاشة الرئيسية."
                    : "Deleting the number now — opening the main screen.",
                    true);
            return;
        }

        // (B) Change number.
        if (has(n, "غيّر الرقم", "غير الرقم", "غيّر رقم", "change number",
                "change the number")) {
            AgentPrefs.setPendingCommand(ctx, "change_number");
            AgentLog.append(ctx, Lang.t("Chat: change number — handed to main screen"));
            reply(listener, ar
                    ? "حاضر، سأغيّر الرقم الآن — سأفتح الشاشة الرئيسية."
                    : "Changing the number now — opening the main screen.",
                    true);
            return;
        }

        // (B) Copy number — MainActivity slots, via pending handoff.
        if (has(n, "انسخ الرقم", "انسخ رقم", "copy number",
                "copy the number")) {
            AgentPrefs.setPendingCommand(ctx, "copy_number");
            AgentLog.append(ctx, Lang.t("Chat: copy number — handed to main screen"));
            reply(listener, ar
                    ? "حاضر، سأنسخ الرقم الآن — سأفتح الشاشة الرئيسية."
                    : "Copying the number now — opening the main screen.",
                    true);
            return;
        }

        // (B) Use range — MainActivity slots, via pending handoff.
        if (has(n, "use range", "use this range",
                "استخدام النطاق", "استخدم النطاق")) {
            String digits = digitsOf(n);
            if (digits.length() == 0) {
                reply(listener, ar
                        ? "أخبرني ببادئة النطاق — مثال: استخدم النطاق 38091."
                        : "Tell me the range prefix — for example: use range 38091.",
                        false);
                return;
            }
            AgentPrefs.setPendingCommand(ctx, "use_range:" + digits);
            AgentLog.append(ctx, Lang.t("Chat: use range — handed to main screen"));
            reply(listener, ar
                    ? "حاضر، سأستخدم النطاق " + digits + " — سأفتح الشاشة الرئيسية."
                    : "Using range " + digits + " now — opening the main screen.",
                    true);
            return;
        }

        // (B) Clear tabs.
        if (has(n, "امسح التبويبات", "امسح كل التبويبات", "clear tabs",
                "clear all tabs", "مسح التبويبات")) {
            AgentPrefs.setPendingCommand(ctx, "clear_tabs");
            AgentLog.append(ctx, Lang.t("Chat: clear tabs — handed to main screen"));
            reply(listener, ar
                    ? "حاضر، سأمسح كل التبويبات الآن — سأفتح الشاشة الرئيسية."
                    : "Clearing all tabs now — opening the main screen.",
                    true);
            return;
        }

        // (A) TOTP / Authenticator screen — checked BEFORE the 2FA-code
        // branch: "open totp" contains "totp".
        if (has(n, "open totp", "open authenticator",
                "افتح المصادق", "افتح شاشة 2fa", "authenticator")) {
            launch(ctx, "TotpActivity");
            reply(listener, ar ? "سأفتح شاشة المصادق."
                    : "Opening the Authenticator.", false);
            AgentLog.append(ctx, Lang.t("Chat: opened Authenticator"));
            return;
        }

        // (A) Temp-mail code — checked before copy-code (both say code).
        if (has(n, "جيب كود الإيميل", "كود الإيميل", "كود الايميل",
                "temp mail code", "temp-mail code", "email code")) {
            pullMailCode(ctx, ar, listener);
            return;
        }

        // (A) Temp Mail screen.
        if (has(n, "open temp mail", "افتح البريد المؤقت",
                "البريد المؤقت")) {
            launch(ctx, "TempMailActivity");
            reply(listener, ar ? "سأفتح البريد المؤقت."
                    : "Opening Temp Mail.", false);
            AgentLog.append(ctx, Lang.t("Chat: opened Temp Mail"));
            return;
        }

        // (A) Copy latest code.
        if (has(n, "انسخ الكود", "انسخ كود", "copy code", "copy otp",
                "copy the code")) {
            List<OtpHistoryStore.Entry> hist = OtpHistoryStore.list(ctx);
            if (hist.isEmpty()) {
                reply(listener, ar
                        ? "لم يصل كود بعد — لا يوجد كود وصل حتى الآن."
                        : "No code yet — no code has arrived.", false);
                AgentLog.append(ctx, Lang.t("Chat: copy code — no code yet"));
            } else {
                String code = hist.get(0).code;
                UiKit.copyText(ctx, code, null);
                reply(listener, ar ? "تم نسخ الكود: " + code
                        : "Copied: " + code, false);
                AgentLog.append(ctx, Lang.t("Chat: copied latest code ") + code);
            }
            return;
        }

        // (A) Check code — report the latest arrived code and whether
        // polling is still watching numbers. Reads history only.
        if (has(n, "check code", "did the code arrive",
                "has the code arrived", "هل وصل الكود",
                "تحقق من الكود", "وصل الكود")) {
            checkCode(ctx, ar, listener);
            return;
        }

        // (A) Forward latest code to Telegram.
        if (has(n, "حوّل الكود", "حول الكود", "forward to telegram",
                "send to telegram", "send code to telegram",
                "forward code")) {
            forwardCode(ctx, ar, listener);
            return;
        }

        // (A) TOTP.
        if (has(n, "جيب كود 2fa", "كود 2fa", "totp", "2fa code", "2fa")) {
            String[] first = firstTotp(ctx);
            if (first == null) {
                reply(listener, ar ? "لا يوجد سر 2FA محفوظ."
                        : "No 2FA secret saved.", false);
                AgentLog.append(ctx, Lang.t("Chat: 2FA code — no secret saved"));
            } else {
                String code = Totp.code(first[1],
                        System.currentTimeMillis());
                if (code.length() == 0) {
                    reply(listener, ar ? "السر المحفوظ لا ينتج كودًا — تحقق منه."
                            : "The saved secret does not make a code — check it.",
                            false);
                } else {
                    reply(listener, ar
                            ? "كود 2FA (" + first[0] + "): " + code
                            : "2FA code (" + first[0] + "): " + code, false);
                    AgentLog.append(ctx, Lang.t("Chat: 2FA code for ") + first[0]);
                }
            }
            return;
        }

        // (A) Strongest range.
        if (has(n, "أقوى نطاق", "اقوى نطاق", "strongest range",
                "best range")) {
            strongestRange(ctx, ar, listener);
            return;
        }

        // (A) Summary.
        if (has(n, "ملخص", "summary", "today")) {
            summary(ctx, ar, listener);
            return;
        }

        // (A) Status.
        if (has(n, "شنو شغال", "status", "الحالة")) {
            reply(listener, ar ? statusAr(ctx) : statusEn(ctx), false);
            AgentLog.append(ctx, Lang.t("Chat: status asked"));
            return;
        }

        // (A) Show history.
        if (has(n, "وريّني السجل", "وريني السجل", "show history",
                "history", "السجل")) {
            launch(ctx, "OtpHistoryActivity");
            reply(listener, ar ? "سأفتح السجل."
                    : "Opening your history.", false);
            AgentLog.append(ctx, Lang.t("Chat: opened history"));
            return;
        }

        // (A) Open console / settings / tools.
        if (has(n, "open console", "افتح الكونسول", "console", "open ranges", "ranges", "افتح النطاقات", "النطاقات")) {
            launch(ctx, "ConsoleActivity");
            reply(listener, ar ? "سأفتح وحدة التحكم."
                    : "Opening the console.", false);
            AgentLog.append(ctx, Lang.t("Chat: opened console"));
            return;
        }
        // (A) Open signup presets — checked BEFORE settings:
        // "افتح الإعدادات المسبقة" contains "افتح الإعدادات".
        if (has(n, "open presets", "open signup presets",
                "افتح الإعدادات المسبقة", "الإعدادات المسبقة")) {
            launch(ctx, "SignupPresetsActivity");
            reply(listener, ar ? "سأفتح الإعدادات المسبقة."
                    : "Opening Signup Presets.", false);
            AgentLog.append(ctx, Lang.t("Chat: opened Signup Presets"));
            return;
        }
        if (has(n, "open profile", "افتح الملف الشخصي",
                "الملف الشخصي")) {
            launch(ctx, "ProfileActivity");
            reply(listener, ar ? "سأفتح الملف الشخصي."
                    : "Opening your Profile.", false);
            AgentLog.append(ctx, Lang.t("Chat: opened Profile"));
            return;
        }
        if (has(n, "open old accounts", "افتح الحسابات القديمة",
                "الحسابات القديمة")) {
            launch(ctx, "AkunlamaActivity");
            reply(listener, ar ? "سأفتح الحسابات القديمة."
                    : "Opening Old Accounts.", false);
            AgentLog.append(ctx, Lang.t("Chat: opened Old Accounts"));
            return;
        }

        if (has(n, "open settings", "افتح الإعدادات", "settings")) {
            launch(ctx, "SettingsActivity");
            reply(listener, ar ? "سأفتح الإعدادات."
                    : "Opening Settings.", false);
            AgentLog.append(ctx, Lang.t("Chat: opened settings"));
            return;
        }
        if (has(n, "open check window", "check window", "check numbers",
                "افتح نافذة الفحص", "نافذة الفحص", "فحص الأرقام")) {
            launch(ctx, "CheckActivity");
            reply(listener, ar
                    ? "حاضر، فتحت نافذة الفحص."
                    : "Opening the Check window.", true);
            return;
        }

        if (has(n, "open whatsapp tools", "whatsapp tools",
                "افتح أدوات واتساب", "أدوات واتساب")) {
            launch(ctx, "WhatsAppActivity");
            reply(listener, ar
                    ? "حاضر، فتحت أدوات واتساب."
                    : "Opening WhatsApp Tools.", true);
            return;
        }

        if (has(n, "open tools", "افتح الأدوات", "tools")) {
            launch(ctx, "ToolsActivity");
            reply(listener, ar ? "سأفتح الأدوات."
                    : "Opening Tools.", false);
            AgentLog.append(ctx, Lang.t("Chat: opened tools"));
            return;
        }

        // Unknown — honest, with the command list. Never faked.
        reply(listener, ar ? unknownAr() : unknownEn(), false);
        AgentLog.append(ctx, Lang.t("Chat: unknown command — ") + "\"" + raw + "\"");
    }

    // ---------- (A) actions ----------

    private static void reply(final ReplyListener listener,
            final String text, final boolean openMain) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                listener.onReply(text, openMain);
            }
        });
    }

    /** Open a real floating window for one service — the same intent
     *  MainActivity.openFloat sends. The chat itself stays in-app.
     *  Direct orders run at once: no confirmation, no toggle check.
     *  Hard limits stay: this only OPENS the real site window — it
     *  never creates an account, never fills in or clicks a login,
     *  never enters a code anywhere. */
    private static void openFloatWindowFor(final Context ctx,
            final boolean ar, final ReplyListener listener,
            final String title, final String url, final String titleAr) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(ctx)) {
            reply(listener, ar
                    ? "النوافذ العائمة تحتاج إلى إذن «العرض فوق التطبيقات» — "
                    + "فعّله من إعدادات التطبيق أولًا."
                    : "Floating windows need the “Display over other apps” "
                    + "permission — enable it in the app settings first.",
                    false);
            return;
        }
        try {
            Intent i = new Intent();
            i.setComponent(new ComponentName(PKG, PKG + ".FloatingService"));
            i.setAction(FLOAT_ACTION);
            i.putExtra(FLOAT_EXTRA_TITLE, title);
            i.putExtra(FLOAT_EXTRA_URL, url);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                ctx.startForegroundService(i);
            } else {
                ctx.startService(i);
            }
            AgentPrefs.setLastFloatMs(ctx, System.currentTimeMillis());
            AgentLog.append(ctx, Lang.t("Chat: opened ") + title
                    + Lang.t(" floating window"));
            reply(listener, ar ? "تم فتح نافذة " + titleAr + "."
                    : title + " window opened.", false);
        } catch (Exception ex) {
            reply(listener, ar ? "تعذّر فتح النافذة — حاول مجددًا."
                    : "Could not open the floating window — try again.",
                    false);
        }
    }

    /** Facebook window — same call the main screen uses. */
    private static void openFloatWindow(final Context ctx, final boolean ar,
            final ReplyListener listener) {
        openFloatWindowFor(ctx, ar, listener, "Facebook",
                "https://m.facebook.com", "فيسبوك");
    }

    /** Temp-mail code via the shared MailCodeAgent helper. */
    private static void pullMailCode(final Context ctx, final boolean ar,
            final ReplyListener listener) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final String code = MailCodeAgent.pullLatestCode(ctx);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (code.length() > 0) {
                            UiKit.copyText(ctx, code, null);
                            AgentPrefs.setLastMailPullMs(ctx,
                                    System.currentTimeMillis());
                            AgentLog.append(ctx,
                                    Lang.t("Chat: temp-mail code ") + code
                                    + Lang.t(" pulled and copied"));
                            reply(listener, ar
                                    ? "كود البريد الإلكتروني: " + code + " (تم نسخه)"
                                    : "Temp-mail code: " + code + " (copied)",
                                    false);
                        } else {
                            AgentLog.append(ctx,
                                    Lang.t("Chat: temp-mail pull — no code found"));
                            reply(listener, ar
                                    ? "لا يوجد كود بعد في البريد المؤقت."
                                    : "No code in the temp-mail inbox yet.",
                                    false);
                        }
                    }
                });
            }
        }).start();
    }

    /** Check code: report the latest arrived code, or whether polling
     *  is still watching numbers. Reads history only — never enters
     *  a code anywhere. */
    private static void checkCode(final Context ctx, final boolean ar,
            final ReplyListener listener) {
        List<OtpHistoryStore.Entry> hist = OtpHistoryStore.list(ctx);
        int live = MainActivity.agentLiveNumbers();
        boolean polling = MainActivity.agentPollActive();
        if (!hist.isEmpty()) {
            OtpHistoryStore.Entry en = hist.get(0);
            AgentLog.append(ctx, Lang.t("Chat: checked code ") + en.code);
            reply(listener, ar
                    ? "آخر كود وصل: " + en.code + " للرقم +" + en.number
                            + " الساعة " + fmtTime(en.timeMs)
                    : "Latest code: " + en.code + " for +" + en.number
                            + " at " + fmtTime(en.timeMs),
                    false);
        } else if (polling) {
            AgentLog.append(ctx, Lang.t("Chat: checked code — still waiting"));
            reply(listener, ar
                    ? "لم يصل كود بعد — ما زلت أراقب " + live + " أرقام."
                    : "No code yet — still watching " + live + " number(s).",
                    false);
        } else {
            AgentLog.append(ctx, Lang.t("Chat: checked code — nothing watched"));
            reply(listener, ar
                    ? "لم يصل كود بعد — لا توجد أرقام قيد المراقبة."
                    : "No code yet — no numbers being watched.",
                    false);
        }
    }

    /** Forward the latest code to Telegram via the saved token/chatId. */
    private static void forwardCode(final Context ctx, final boolean ar,
            final ReplyListener listener) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<OtpHistoryStore.Entry> hist = OtpHistoryStore.list(ctx);
                if (hist.isEmpty()) {
                    reply(listener, ar ? "لا يوجد كود لتحويله بعد."
                            : "No code to forward yet.", false);
                    AgentLog.append(ctx, Lang.t("Chat: forward — no code yet"));
                    return;
                }
                final String code = hist.get(0).code;
                final String number = hist.get(0).number;
                String token = SettingsActivity.tgToken(ctx);
                String chat = SettingsActivity.tgChatId(ctx);
                if (token.length() == 0 || chat.length() == 0) {
                    reply(listener, ar
                            ? "الصق رمز البوت ومعرّف المحادثة في الإعدادات أولًا."
                            : "Paste your bot token and chat ID in Settings first.",
                            false);
                    AgentLog.append(ctx,
                            Lang.t("Chat: forward — no Telegram token saved"));
                    return;
                }
                boolean ok = TelegramForward.sendViaBot(token, chat,
                        Lang.tf("Code %s arrived for +%s", code, number));
                if (ok) {
                    AgentPrefs.setLastForwardMs(ctx,
                            System.currentTimeMillis());
                    AgentLog.append(ctx, Lang.t("Chat: forwarded code ") + code
                            + Lang.t(" to Telegram"));
                    reply(listener, ar
                            ? "تم تحويل الكود إلى تيليجرام: " + code
                            : "Forwarded to Telegram: " + code, false);
                } else {
                    AgentLog.append(ctx,
                            Lang.t("Chat: Telegram forward failed for code ") + code);
                    reply(listener, ar
                            ? "فشل الإرسال إلى تيليجرام — تحقق من الرمز ومعرّف المحادثة."
                            : "Telegram send failed — check the token and chat ID.",
                            false);
                }
            }
        }).start();
    }

    /** Strongest ranges, live from /api/services + /api/console/logs;
     *  falls back to the main screen's last-loaded strongest range. */
    private static void strongestRange(final Context ctx, final boolean ar,
            final ReplyListener listener) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                String fb = "";
                String fbHits = "";
                String wa = "";
                String waHits = "";
                try {
                    ApiClient api = new ApiClient();
                    ProxyPrefs.applyTo(api, ctx);
                    // One shared fetch (2 throttled calls) instead of
                    // one per service (4 calls, up to ~18s) — the old
                    // shape answered after the 10s check.
                    String[] both =
                            AutomationActivity.strongestRangesBoth(api);
                    if (both != null) {
                        fb = both[0];
                        fbHits = both[1];
                        wa = both[2];
                        waHits = both[3];
                    }
                } catch (Exception ignored) {
                    // Fall through to the saved snapshot below.
                }
                final String fFb = fb;
                final String fFbHits = fbHits;
                final String fWa = wa;
                final String fWaHits = waHits;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (fFb.length() == 0 && fWa.length() == 0) {
                            String saved =
                                    MainActivity.agentStrongestRange();
                            if (saved.length() > 0) {
                                AgentLog.append(ctx,
                                        Lang.t("Chat: strongest range (last loaded): ")
                                        + saved);
                                reply(listener, ar
                                        ? "أقوى نطاق (آخر تحميل): " + saved
                                        : "Strongest (last loaded): " + saved,
                                        false);
                            } else {
                                AgentLog.append(ctx,
                                        Lang.t("Chat: strongest range — could not load"));
                                reply(listener, ar
                                        ? "تعذّر جلب النطاقات الآن — "
                                        + "تحقق من الاتصال وحاول مجددًا."
                                        : "Could not load ranges right now — "
                                        + "check the connection and try again.",
                                        false);
                            }
                            return;
                        }
                        StringBuilder en = new StringBuilder("Strongest now: ");
                        StringBuilder arb = new StringBuilder("أقوى نطاق الآن: ");
                        boolean needComma = false;
                        if (fFb.length() > 0) {
                            en.append("Facebook ").append(fFb)
                                    .append(" (").append(fFbHits).append(" hits)");
                            arb.append("فيسبوك ").append(fFb)
                                    .append(" (").append(fFbHits).append(")");
                            needComma = true;
                        }
                        if (fWa.length() > 0) {
                            if (needComma) {
                                en.append(", ");
                                arb.append("، ");
                            }
                            en.append("WhatsApp ").append(fWa)
                                    .append(" (").append(fWaHits).append(" hits)");
                            arb.append("واتساب ").append(fWa)
                                    .append(" (").append(fWaHits).append(")");
                        }
                        AgentLog.append(ctx, Lang.t("Chat: strongest range — ")
                                + en.toString());
                        reply(listener, ar ? arb.toString() : en.toString(),
                                false);
                    }
                });
            }
        }).start();
    }

    /** Today's summary, answered in the chat (no notification). */
    private static void summary(final Context ctx, final boolean ar,
            final ReplyListener listener) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final int today = AutomationActivity.countTodayCodes(ctx);
                String fb = "";
                String wa = "";
                try {
                    ApiClient api = new ApiClient();
                    ProxyPrefs.applyTo(api, ctx);
                    // One shared fetch (2 throttled calls) instead of
                    // one per service (4 calls, up to ~18s).
                    String[] both =
                            AutomationActivity.strongestRangesBoth(api);
                    if (both != null) {
                        fb = both[0];
                        wa = both[2];
                    }
                } catch (Exception ignored) {
                    // Ranges unavailable — the count is still real.
                }
                final String fFb = fb;
                final String fWa = wa;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        StringBuilder en = new StringBuilder();
                        StringBuilder arb = new StringBuilder();
                        en.append("Today: ").append(today)
                                .append(today == 1 ? " code" : " codes");
                        arb.append("اليوم: ").append(today)
                                .append(today == 1 ? " كود" : " أكواد");
                        if (fFb.length() > 0 || fWa.length() > 0) {
                            en.append(". Strongest: ");
                            arb.append(". أقوى نطاق: ");
                            boolean needComma = false;
                            if (fFb.length() > 0) {
                                en.append("Facebook ").append(fFb);
                                arb.append("فيسبوك ").append(fFb);
                                needComma = true;
                            }
                            if (fWa.length() > 0) {
                                if (needComma) {
                                    en.append(", ");
                                    arb.append("، ");
                                }
                                en.append("WhatsApp ").append(fWa);
                                arb.append("واتساب ").append(fWa);
                            }
                        }
                        AgentLog.append(ctx, Lang.t("Chat: summary — ")
                                + en.toString());
                        reply(listener, ar ? arb.toString() : en.toString(),
                                false);
                    }
                });
            }
        }).start();
    }

    // ---------- Status text (same real sources as the Agent screen) ----------

    private static String statusEn(Context ctx) {
        int live = MainActivity.agentLiveNumbers();
        boolean polling = MainActivity.agentPollActive();
        StringBuilder sb = new StringBuilder();
        sb.append(polling
                ? Lang.tf("Poll: running every 8s — watching %d number(s)", live)
                : (live == 0 ? Lang.t("Poll: idle — no numbers")
                        : Lang.tf("Poll: idle — %d number(s), all have codes", live)));
        List<OtpHistoryStore.Entry> hist = OtpHistoryStore.list(ctx);
        if (hist.isEmpty()) {
            sb.append(Lang.t("\nLast code: none received yet"));
        } else {
            OtpHistoryStore.Entry e = hist.get(0);
            sb.append(Lang.tf("\nLast code: %s for +%s at %s", e.code,
                    e.number, fmtTime(e.timeMs)));
        }
        String range = MainActivity.agentStrongestRange();
        sb.append(Lang.t("\nStrongest range: "))
                .append(range.length() > 0 ? range : Lang.t("not loaded yet"));
        sb.append(Lang.tf("\nLive numbers: %d", live));
        return sb.toString();
    }

    private static String statusAr(Context ctx) {
        int live = MainActivity.agentLiveNumbers();
        boolean polling = MainActivity.agentPollActive();
        StringBuilder sb = new StringBuilder();
        sb.append(polling
                ? "الفحص: يعمل كل 8 ثوانٍ — يراقب " + live + " أرقام"
                : (live == 0 ? "الفحص: متوقف — لا توجد أرقام"
                        : "الفحص: متوقف — " + live + " أرقام، وصل الكود إلى كل منها"));
        List<OtpHistoryStore.Entry> hist = OtpHistoryStore.list(ctx);
        if (hist.isEmpty()) {
            sb.append("\nآخر كود: لم يصل كود بعد");
        } else {
            OtpHistoryStore.Entry e = hist.get(0);
            sb.append("\nآخر كود: ").append(e.code)
                    .append(" للرقم +").append(e.number)
                    .append(" الساعة ").append(fmtTime(e.timeMs));
        }
        String range = MainActivity.agentStrongestRange();
        sb.append("\nأقوى نطاق: ")
                .append(range.length() > 0 ? range : "لم يتم تحميله بعد");
        sb.append("\nالأرقام الحية: ").append(live);
        return sb.toString();
    }

    /** First saved 2FA secret, by label (deterministic): {label, secret}
     *  or null. Same store TotpActivity uses ("taker_tools_web",
     *  keys "totp_<label>"). */
    private static String[] firstTotp(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(
                "taker_tools_web", Context.MODE_PRIVATE);
        Map<String, ?> all = p.getAll();
        List<String> labels = new ArrayList<String>();
        for (String k : all.keySet()) {
            if (k != null && k.startsWith("totp_")) {
                labels.add(k.substring("totp_".length()));
            }
        }
        if (labels.isEmpty()) return null;
        Collections.sort(labels);
        String label = labels.get(0);
        Object v = all.get("totp_" + label);
        String secret = v == null ? "" : String.valueOf(v);
        if (secret.length() == 0) return null;
        return new String[]{label, secret};
    }

    /** Launch another tool screen by class name (ToolsActivity pattern):
     *  a missing target does nothing instead of crashing. */
    private static void launch(Context ctx, String className) {
        try {
            Class.forName(PKG + "." + className);
            Intent i = new Intent();
            i.setComponent(new ComponentName(PKG, PKG + "." + className));
            ctx.startActivity(i);
        } catch (Exception ignored) {}
    }

    // ---------- Reply texts ----------

    private static String helpEn() {
        return "I can do anything in this app, at once, no confirmation: "
                + "get number, copy number, delete number, change number, "
                + "clear tabs, copy code, check code, forward to Telegram, "
                + "open Facebook / WhatsApp / Instagram / Gmail / TikTok / Temp Mail "
                + "windows, open Facebook Tools, Authenticator, Temp Mail, Check, WhatsApp Tools, "
                + "profile, presets, old accounts, use range, "
                + "history, console, ranges, settings, tools, strongest "
                + "range, temp-mail code, 2FA code, summary, status. "
                + "Tell me in Arabic or English.";
    }

    private static String helpAr() {
        return "يمكنني تنفيذ أي شيء في هذا التطبيق فورًا دون تأكيد: "
                + "إحضار رقم، نسخ الرقم، حذف الرقم، تغيير الرقم، مسح "
                + "التبويبات، نسخ الكود، التحقق من الكود، تحويل الكود إلى "
                + "تيليجرام، فتح نوافذ فيسبوك وواتساب وانستغرام وجيميل وتيك توك "
                + "والبريد المؤقت والفحص وأدوات واتساب، فتح أدوات فيسبوك والمصادق والبريد "
                + "المؤقت، الملف الشخصي، الإعدادات المسبقة، الحسابات "
                + "القديمة، استخدام النطاق، عرض السجل ووحدة التحكم "
                + "والنطاقات والإعدادات "
                + "والأدوات، أقوى نطاق، كود البريد المؤقت، كود 2FA، "
                + "ملخص، الحالة. حدّثني بالعربية أو بالإنجليزية.";
    }

    private static String unknownEn() {
        return "I can't do that yet — try: get number, copy code, "
                + "check code, open Instagram window, open Facebook Tools, "
                + "show history, strongest range, summary, status, help.";
    }

    private static String unknownAr() {
        return "لا يمكنني فعل ذلك بعد — جرّب: احصل على رقم، انسخ الكود، "
                + "تحقق من الكود، افتح نافذة انستغرام، افتح أدوات فيسبوك، "
                + "اعرض السجل، أقوى نطاق، ملخص، الحالة، مساعدة.";
    }

    /** First run of 2+ ASCII digits in the normalized input, or "". */
    private static String digitsOf(String n) {
        String best = "";
        String cur = "";
        for (int i = 0; i < n.length(); i++) {
            char c = n.charAt(i);
            if (c >= '0' && c <= '9') {
                cur += c;
            } else {
                if (cur.length() >= 2) return cur;
                if (cur.length() > best.length()) best = cur;
                cur = "";
            }
        }
        if (cur.length() >= 2) return cur;
        return best.length() >= 2 ? best : "";
    }

    private static String fmtTime(long ms) {
        try {
            return new SimpleDateFormat("HH:mm", Locale.US)
                    .format(new Date(ms));
        } catch (Exception e) {
            return "";
        }
    }
}
