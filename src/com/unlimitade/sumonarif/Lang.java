package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.SharedPreferences;

/**
 * (10) Language selector. Pref "app_lang" in "taker_tools_settings",
 * "en" (default) or "ar". get(ctx, key) returns the label in the
 * chosen language; unknown keys fall back to the key itself so a
 * missing translation never shows a blank label.
 * Main-screen labels are fully mapped here; MainActivity switches
 * them via the integration spec (see coordinator report).
 */
public final class Lang {

    public static final String PREFS = "taker_tools_settings";
    private static final String KEY_LANG = "app_lang";

    private Lang() {}

    public static String lang(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        String l = p.getString(KEY_LANG, "en");
        return "ar".equals(l) ? "ar" : "en";
    }

    public static void setLang(Context ctx, String lang) {
        if (!"ar".equals(lang)) lang = "en";
        ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putString(KEY_LANG, lang).apply();
    }

    public static boolean isArabic(Context ctx) {
        return "ar".equals(lang(ctx));
    }

    // key, English, Arabic
    private static final String[][] STRINGS = {
        {"app_title", "TAKER OTP Pro 6.1.0", "TAKER OTP Pro 6.1.0"},
        {"status_loading", "Loading", "جارٍ التحميل"},
        {"status_ready", "Ready — pick a range then “Get Number Manually”",
                "جاهز — اختر نطاقاً ثم “جيب رقم يدوي”"},
        {"get_number", "Get Number Manually", "جيب رقم يدوي"},
        {"copy_number", "Copy Number", "نسخ الرقم"},
        {"copy_code", "Copy Code", "نسخ الكود"},
        {"delete_number", "Delete Number", "حذف الرقم"},
        {"grant_permission", "Grant Permission", "منح الإذن"},
        {"clear_web", "Clear Web", "مسح الويب"},
        {"tools", "Tools", "الأدوات"},
        {"tab", "Tab", "تبويب"},
        {"waiting_code", "Waiting for code", "بانتظار الكود"},
        {"no_number_yet", "No number yet — tap “Get Number Manually”",
                "لا يوجد رقم بعد — اضغط “جيب رقم يدوي”"},
        {"settings", "Settings", "الإعدادات"},
        {"profile", "Profile", "الملف الشخصي"},
        {"back", "Back", "رجوع"},
        {"save", "Save", "حفظ"},
        {"saved", "Saved", "تم الحفظ"},
        {"refresh", "Refresh", "تحديث"},
        {"test", "Test", "اختبار"},
        {"language", "Language", "اللغة"},
        {"theme", "Dark theme", "الوضع الداكن"},
        {"theme_on", "Dark theme: ON", "الوضع الداكن: يعمل"},
        {"theme_off", "Dark theme: OFF", "الوضع الداكن: متوقف"},
        {"data_usage", "Data usage (this app)", "استهلاك البيانات (هذا التطبيق)"},
        {"received", "Received", "المستلم"},
        {"sent", "Sent", "المرسل"},
        {"proxy", "Proxy", "البروكسي"},
        {"proxy_host", "Proxy host", "عنوان البروكسي"},
        {"proxy_port", "Proxy port", "منفذ البروكسي"},
        {"proxy_user", "Proxy username (optional)", "اسم مستخدم البروكسي (اختياري)"},
        {"proxy_pass", "Proxy password (optional)", "كلمة مرور البروكسي (اختيارية)"},
        {"proxy_enabled", "Proxy: ON", "البروكسي: يعمل"},
        {"proxy_disabled", "Proxy: OFF", "البروكسي: متوقف"},
        {"proxy_works", "Proxy works — your IP through it: ",
                "البروكسي يعمل — عنوانك عبره: "},
        {"proxy_failed", "Proxy failed: ", "فشل البروكسي: "},
        {"user_agent", "Browser identity (User-Agent)", "هوية المتصفح"},
        {"ua_default", "Default", "الافتراضي"},
        {"ua_random_pc", "Random PC", "حاسوب عشوائي"},
        {"ua_random_android", "Random Android", "أندرويد عشوائي"},
        {"ua_custom", "Custom UA", "مخصص"},
        {"ua_custom_hint", "Paste a custom User-Agent here",
                "الصق User-Agent مخصصاً هنا"},
        {"version_check", "Check for updates", "التحقق من التحديثات"},
        {"checking", "Checking…", "جارٍ التحقق…"},
        {"latest_version", "You have the latest version",
                "لديك أحدث إصدار"},
        {"new_version", "New version available: ", "إصدار جديد متوفر: "},
        {"version_failed", "Could not check for updates: ",
                "تعذر التحقق من التحديثات: "},
        {"telegram_forward", "Telegram code forwarding",
                "إعادة توجيه الأكواد إلى تيليجرام"},
        {"bot_token", "Bot token", "توكن البوت"},
        {"chat_id", "Chat ID", "معرّف المحادثة"},
        {"forward_saved", "Saved — codes will be forwarded when they arrive",
                "تم الحفظ — سيتم إرسال الأكواد عند وصولها"},
        {"forward_test_ok", "Test message sent to Telegram",
                "تم إرسال رسالة الاختبار إلى تيليجرام"},
        {"forward_test_fail", "Telegram send failed — check the token and chat ID",
                "فشل الإرسال إلى تيليجرام — تحقق من التوكن ومعرّف المحادثة"},
        {"forward_no_token", "Paste your bot token and chat ID first",
                "الصق توكن البوت ومعرّف المحادثة أولاً"},
        {"ledger", "Saved accounts ledger", "سجل الحسابات المحفوظة"},
        {"ledger_name", "Account name", "اسم الحساب"},
        {"ledger_number", "Number", "الرقم"},
        {"ledger_add", "Add to ledger", "إضافة إلى السجل"},
        {"ledger_empty", "No saved accounts yet", "لا توجد حسابات محفوظة بعد"},
        {"export_csv", "Export CSV", "تصدير CSV"},
        {"share", "Share", "مشاركة"},
        {"open_sheets", "Open Google Sheets", "فتح Google Sheets"},
        {"exported_to", "Exported to: ", "تم التصدير إلى: "},
        {"export_failed", "Export failed: ", "فشل التصدير: "},
        {"telegram_channel", "Join Channel", "الانضمام للقناة"},
        {"telegram_events", "Events & Announcements", "الأحداث والإعلانات"},
        {"telegram_bot", "Open Telegram Bot", "فتح بوت تيليجرام"},
        {"cannot_open", "Could not open — no app handles this link",
                "تعذر الفتح — لا يوجد تطبيق يفتح هذا الرابط"},
        {"display_name", "Display name", "الاسم المعروض"},
        {"email_optional", "Email (optional)", "البريد الإلكتروني (اختياري)"},
        {"leaderboard", "Leaderboard — on this phone only, no server",
                "المتصدرون — على هذا الهاتف فقط، لا يوجد خادم"},
        {"codes_received", "Codes received: ", "الأكواد المستلمة: "},
        {"numbers_used", "Numbers used: ", "الأرقام المستخدمة: "},
        {"best_range", "Best range: ", "أفضل نطاق: "},
        {"no_codes_yet", "No codes yet", "لا توجد أكواد بعد"},
        {"clear_history", "Clear history", "مسح السجل"},
        {"history_cleared", "History cleared", "تم مسح السجل"},
        {"history_unavailable", "History not available yet",
                "السجل غير متوفر بعد"},
        {"numbers_section", "Numbers", "الأرقام"},
        {"facebook_web_section", "Facebook & Web", "فيسبوك والويب"},
        {"mail_section", "Mail", "البريد"},
        {"settings_section", "Settings", "الإعدادات"},
        {"float_menu", "Floating menu", "القائمة العائمة"},
        {"float_start", "Start floating menu", "تشغيل القائمة العائمة"},
        {"float_stop", "Stop floating menu", "إيقاف القائمة العائمة"},
        {"float_started", "Floating menu started", "تم تشغيل القائمة العائمة"},
        {"float_stopped", "Floating menu stopped", "تم إيقاف القائمة العائمة"},
        {"float_unavailable", "Floating menu is not available in this build",
                "القائمة العائمة غير متوفرة في هذا الإصدار"},
        {"not_available", "Not available in this build",
                "غير متوفر في هذا الإصدار"},
        {"otp_history", "OTP History", "سجل الأكواد"},
        {"console", "Console", "وحدة التحكم"},
        {"fb_tools", "Facebook Tools", "أدوات فيسبوك"},
        {"totp", "Authenticator (TOTP)", "المصادق (TOTP)"},
        {"signup_presets", "Signup Presets", "إعدادات التسجيل المسبقة"},
        {"old_accounts", "Old Accounts", "الحسابات القديمة"},
        {"temp_mail", "Temp Mail", "البريد المؤقت"},
    };

    public static String get(Context ctx, String key) {
        boolean ar = isArabic(ctx);
        for (int i = 0; i < STRINGS.length; i++) {
            if (STRINGS[i][0].equals(key)) {
                return ar ? STRINGS[i][2] : STRINGS[i][1];
            }
        }
        return key;
    }
}
