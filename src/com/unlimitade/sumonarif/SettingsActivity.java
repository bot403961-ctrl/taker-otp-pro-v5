package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.net.TrafficStats;
import android.net.Uri;
import android.os.Bundle;
import android.os.Environment;
import android.os.Process;
import android.view.Gravity;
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
 * One settings screen.
 * (11) Data usage meter — TrafficStats for this UID, Refresh button.
 * (26) UA settings — Default / Random PC / Random Android (6.1.4: no
 * custom UA field), stored as web_ua_mode; applies to the MAIN WebView UA
 * only (resolveUa() below; MainActivity integration spec in the report).
 * ApiClient's UA stays FIXED — Cloudflare needs it.
 * (34) Version check — fetches version.json from the repo, compares
 * with the installed version via PackageManager.
 * (6) Telegram OTP forwarding settings — bot token + chat ID fields;
 * the send itself is TelegramForward.sendViaBot. CANNOT send until the
 * user pastes his TAKER SMS bot token once here (no token is in the build).
 * (15) Google Sheets ledger — LOCAL ledger (name/number/date in prefs)
 * + Export CSV to Downloads + Share + "Open Google Sheets" in the
 * in-app WebView for manual import. Direct Sheets API write needs
 * Google sign-in the app cannot do without an SDK.
 * (16)/(35)/(40) Join Channel, Telegram Bot —
 * ACTION_VIEW intents to his channel https://t.me/taker_sms and his bot
 * https://t.me/TAKER_SMS_BOT (Telegram app or browser handles them).
 * 6.1.23: the duplicate Events button is gone (it opened the same
 * channel as Join Channel); Telegram forward settings + links live
 * in ONE Telegram section; the proxy toggle shows the REAL state;
 * the ledger CSV exports to the public Downloads folder.
 */
public class SettingsActivity extends Activity {

    public static final String PREFS = "taker_tools_settings";
    private static final String KEY_UA_MODE = "web_ua_mode";
    private static final String KEY_UA_CUSTOM = "web_ua_custom";
    private static final String KEY_TG_TOKEN = "tg_forward_token";
    private static final String KEY_TG_CHAT = "tg_forward_chat";
    private static final String KEY_LEDGER = "ledger_json";
    private static final String VERSION_URL =
            Updater.MANIFEST_URL;
    public static final String CHANNEL_URL = "https://t.me/taker_sms";
    public static final String BOT_URL = "https://t.me/TAKER_SMS_BOT";
    public static final String SHEETS_URL = "https://sheets.google.com";

    public static final String DEFAULT_UA =
            "Mozilla/5.0 (Linux; Android 13; Pixel 6) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0 Mobile Safari/537.36";
    private static final String[] PC_UAS = {
        "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
        "Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) "
                + "AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/120.0.0.0 Safari/537.36",
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36",
    };
    private static final String[] ANDROID_UAS = {
        "Mozilla/5.0 (Linux; Android 13; Pixel 6) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 14; SM-S918B) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
        "Mozilla/5.0 (Linux; Android 12; Redmi Note 11) "
                + "AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/120.0 Mobile Safari/537.36",
    };

    private TextView dataView;
    private TextView versionView;
    private TextView proxyResultView;
    private String proxyType;
    private Button proxyHttpBtn;
    private Button proxySocksBtn;
    private TextView forwardResultView;
    private TextView ledgerView;
    private EditText proxyHostField;
    private EditText proxyPortField;
    private EditText proxyUserField;
    private EditText proxyPassField;
    private Button proxyToggleBtn;
    private LinearLayout proxyFieldsBox;
    private boolean proxySetupMode = false;
    private TextView uaModeView;
    private EditText tgTokenField;
    private EditText tgChatField;
    private EditText ledgerNameField;
    private EditText ledgerNumberField;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = UiKit.screen(this);
        root.setBackgroundColor(Theme.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        root.addView(titleView(Lang.get(this, "settings")));
        final SharedPreferences p = getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);

        // ---- Theme + language ----
        root.addView(section(Lang.get(this, "theme")));
        final Button themeBtn = UiKit.iconButton(this,
                Theme.darkEnabled(this)
                        ? Lang.get(this, "theme_on")
                        : Lang.get(this, "theme_off"),
                0, Theme.ink(this), "theme", Theme.ink(this));
        themeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Theme.setDark(SettingsActivity.this,
                        !Theme.darkEnabled(SettingsActivity.this));
                recreate();
            }
        });
        UiKit.smallCenter(themeBtn, this);
        root.addView(themeBtn);

        root.addView(section(Lang.get(this, "language")));
        LinearLayout langRow = UiKit.row(this);
        Button enBtn = UiKit.iconButton(this, Lang.t("English"),
                "en".equals(Lang.pref(this)) ? UiKit.BLUE : 0,
                "en".equals(Lang.pref(this)) ? 0xFFFFFFFF : Theme.ink(this),
                "globe",
                "en".equals(Lang.pref(this)) ? 0xFFFFFFFF : Theme.ink(this));
        enBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Lang.setLang(SettingsActivity.this, "en");
                recreate();
            }
        });
        Button arBtn = UiKit.iconButton(this, "العربية",
                "ar".equals(Lang.pref(this)) ? UiKit.BLUE : 0,
                "ar".equals(Lang.pref(this)) ? 0xFFFFFFFF : Theme.ink(this),
                "globe",
                "ar".equals(Lang.pref(this)) ? 0xFFFFFFFF : Theme.ink(this));
        arBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Lang.setLang(SettingsActivity.this, "ar");
                recreate();
            }
        });
        Button deviceBtn = UiKit.iconButton(this, Lang.get(this, "language_device"),
                "auto".equals(Lang.pref(this)) ? UiKit.BLUE : 0,
                "auto".equals(Lang.pref(this)) ? 0xFFFFFFFF : Theme.ink(this),
                "globe",
                "auto".equals(Lang.pref(this)) ? 0xFFFFFFFF : Theme.ink(this));
        deviceBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Lang.setLang(SettingsActivity.this, "auto");
                recreate();
            }
        });
        UiKit.addWeighted(langRow, enBtn, this);
        UiKit.addWeighted(langRow, arBtn, this);
        UiKit.addWeighted(langRow, deviceBtn, this);
        root.addView(langRow);

        // ---- (11) Data usage ----
        root.addView(section(Lang.get(this, "data_usage")));
        dataView = new TextView(this);
        dataView.setTextSize(10);
        dataView.setTextColor(Theme.ink(this));
        root.addView(dataView);
        Button dataRefresh = UiKit.iconButton(this,
                Lang.get(this, "refresh"), 0, Theme.ink(this), "refresh", Theme.ink(this));
        dataRefresh.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                refreshDataUsage();
            }
        });
        UiKit.smallCenter(dataRefresh, this);
        root.addView(dataRefresh);
        refreshDataUsage();

        // ---- (25) Proxy ----
        // 6.1.4: the address/port/user/pass fields live in ONE box that
        // shows only when a proxy is enabled, or for one-time setup when
        // he turns it on — never empty fields on screen for nothing.
        root.addView(section(Lang.get(this, "proxy")));
        proxyFieldsBox = new LinearLayout(this);
        proxyFieldsBox.setOrientation(LinearLayout.VERTICAL);
        proxyType = ProxyPrefs.type(this);
        LinearLayout proxyTypeRow = UiKit.row(this);
        proxyTypeRow.setGravity(Gravity.CENTER_HORIZONTAL);
        proxyHttpBtn = UiKit.pillButton(this, "HTTP",
                ProxyPrefs.TYPE_HTTP.equals(proxyType)
                        ? UiKit.BLUE : Theme.chipOff(this),
                ProxyPrefs.TYPE_HTTP.equals(proxyType)
                        ? 0xFFFFFFFF : Theme.ink(this));
        proxyHttpBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                proxyType = ProxyPrefs.TYPE_HTTP;
                ProxyPrefs.saveType(SettingsActivity.this, proxyType);
                paintProxyType();
            }
        });
        proxySocksBtn = UiKit.pillButton(this, "SOCKS5",
                ProxyPrefs.TYPE_SOCKS5.equals(proxyType)
                        ? UiKit.BLUE : Theme.chipOff(this),
                ProxyPrefs.TYPE_SOCKS5.equals(proxyType)
                        ? 0xFFFFFFFF : Theme.ink(this));
        proxySocksBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                proxyType = ProxyPrefs.TYPE_SOCKS5;
                ProxyPrefs.saveType(SettingsActivity.this, proxyType);
                paintProxyType();
            }
        });
        proxyTypeRow.addView(proxyHttpBtn);
        proxyTypeRow.addView(proxySocksBtn);
        proxyFieldsBox.addView(proxyTypeRow);
        paintProxyType();
        proxyFieldsBox.addView(UiKit.label(this, Lang.get(this, "proxy_type_hint")));
        proxyHostField = field(p.getString(ProxyPrefs.KEY_HOST, ""));
        proxyHostField.setHint(Lang.get(this, "proxy_host"));
        proxyFieldsBox.addView(proxyHostField);
        proxyPortField = field(p.getInt(ProxyPrefs.KEY_PORT, 0) == 0
                ? "" : String.valueOf(p.getInt(ProxyPrefs.KEY_PORT, 0)));
        proxyPortField.setHint(Lang.get(this, "proxy_port"));
        proxyFieldsBox.addView(proxyPortField);
        proxyUserField = field(p.getString(ProxyPrefs.KEY_USER, ""));
        proxyUserField.setHint(Lang.get(this, "proxy_user"));
        proxyFieldsBox.addView(proxyUserField);
        proxyPassField = field(p.getString(ProxyPrefs.KEY_PASS, ""));
        proxyPassField.setHint(Lang.get(this, "proxy_pass"));
        proxyFieldsBox.addView(proxyPassField);
        root.addView(proxyFieldsBox);
        refreshProxyFields();
        proxyToggleBtn = UiKit.iconButton(this,
                ProxyPrefs.enabled(this)
                        ? Lang.get(this, "proxy_enabled")
                        : Lang.get(this, "proxy_disabled"),
                0, Theme.ink(this), "power", Theme.ink(this));
        proxyToggleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveProxy(!ProxyPrefs.enabled(SettingsActivity.this));
            }
        });
        UiKit.smallCenter(proxyToggleBtn, this);
        root.addView(proxyToggleBtn);
        Button proxySave = UiKit.iconButton(this,
                Lang.get(this, "save"), UiKit.BLUE, 0xFFFFFFFF, "save", 0xFFFFFFFF);
        proxySave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveProxy(ProxyPrefs.enabled(SettingsActivity.this));
                UiKit.toast(SettingsActivity.this,
                        Lang.get(SettingsActivity.this, "saved"));
            }
        });
        UiKit.smallCenter(proxySave, this);
        root.addView(proxySave);
        Button proxyTest = UiKit.iconButton(this,
                Lang.get(this, "test"), 0, Theme.ink(this), "check", Theme.ink(this));
        proxyTest.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testProxy();
            }
        });
        UiKit.smallCenter(proxyTest, this);
        root.addView(proxyTest);
        proxyResultView = new TextView(this);
        proxyResultView.setTextSize(10);
        proxyResultView.setTextColor(Theme.ink(this));
        root.addView(proxyResultView);

        // ---- (26) UA settings ----
        root.addView(section(Lang.get(this, "user_agent")));
        uaModeView = new TextView(this);
        uaModeView.setTextSize(10);
        uaModeView.setTextColor(Theme.ink(this));
        root.addView(uaModeView);
        refreshUaModeLabel();
        // 6.1.4: no custom UA field and no custom mode button — three
        // fixed choices only; old saved custom values still fall back
        // safely in resolveUa().
        LinearLayout uaRow = UiKit.row(this);
        UiKit.addWeighted(uaRow, uaBtn(Lang.get(this, "ua_default"), "default"), this);
        UiKit.addWeighted(uaRow, uaBtn(Lang.get(this, "ua_random_pc"), "random_pc"), this);
        UiKit.addWeighted(uaRow, uaBtn(Lang.get(this, "ua_random_android"), "random_android"), this);
        root.addView(uaRow);
        // 6.1.23: say plainly where this setting applies — the
        // floating windows have their own desktop toggle.
        root.addView(UiKit.label(this,
                Lang.t("Applies to the main Facebook window only")));

        // ---- (34) Version check ----
        root.addView(section(Lang.get(this, "version_check")));
        versionView = new TextView(this);
        versionView.setTextSize(10);
        versionView.setTextColor(Theme.ink(this));
        root.addView(versionView);
        // 6.1.5: show the update message below the button automatically,
        // from the newest version any check has seen — no tap needed.
        Updater.showKnownUpdate(this, versionView);
        Button versionBtn = UiKit.iconButton(this,
                Lang.get(this, "version_check"), 0, Theme.ink(this), "refresh", Theme.ink(this));
        versionBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkVersion();
            }
        });
        UiKit.smallCenter(versionBtn, this);
        root.addView(versionBtn);

        // ---- (6) Telegram forwarding ----
        // 6.1.23: ONE Telegram section — forward settings + channel
        // and bot links together (they were split across two sections).
        root.addView(section(Lang.t("Telegram")));
        tgTokenField = field(p.getString(KEY_TG_TOKEN, ""));
        tgTokenField.setHint(Lang.get(this, "bot_token"));
        root.addView(tgTokenField);
        tgChatField = field(p.getString(KEY_TG_CHAT, ""));
        tgChatField.setHint(Lang.get(this, "chat_id"));
        root.addView(tgChatField);
        Button tgSave = UiKit.iconButton(this,
                Lang.get(this, "save"), UiKit.BLUE, 0xFFFFFFFF, "save", 0xFFFFFFFF);
        tgSave.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                p.edit()
                        .putString(KEY_TG_TOKEN,
                                tgTokenField.getText().toString().trim())
                        .putString(KEY_TG_CHAT,
                                tgChatField.getText().toString().trim())
                        .apply();
                UiKit.toast(SettingsActivity.this,
                        Lang.get(SettingsActivity.this, "forward_saved"));
            }
        });
        UiKit.smallCenter(tgSave, this);
        root.addView(tgSave);
        Button tgTest = UiKit.iconButton(this,
                Lang.get(this, "test"), 0, Theme.ink(this), "check", Theme.ink(this));
        tgTest.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                testForward();
            }
        });
        UiKit.smallCenter(tgTest, this);
        root.addView(tgTest);
        forwardResultView = new TextView(this);
        forwardResultView.setTextSize(10);
        forwardResultView.setTextColor(Theme.ink(this));
        root.addView(forwardResultView);

        // 6.1.23: channel + bot links live in this same Telegram
        // section (they were a second Telegram section below).
        // The duplicate Events button is gone — it opened the same
        // channel as Join Channel.
        Button channelBtn = UiKit.iconButton(this,
                Lang.get(this, "telegram_channel"), 0, Theme.ink(this), "bell", Theme.ink(this));
        channelBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openExternal(CHANNEL_URL);
            }
        });
        UiKit.smallCenter(channelBtn, this);
        root.addView(channelBtn);
        Button botBtn = UiKit.iconButton(this,
                Lang.get(this, "telegram_bot"), UiKit.BLUE, 0xFFFFFFFF, "robot", 0xFFFFFFFF);
        botBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openExternal(BOT_URL);
            }
        });
        UiKit.smallCenter(botBtn, this);
        root.addView(botBtn);

        // ---- (15) Ledger ----
        root.addView(section(Lang.get(this, "ledger")));
        ledgerNameField = field("");
        ledgerNameField.setHint(Lang.get(this, "ledger_name"));
        root.addView(ledgerNameField);
        ledgerNumberField = field("");
        ledgerNumberField.setHint(Lang.get(this, "ledger_number"));
        root.addView(ledgerNumberField);
        Button ledgerAdd = UiKit.iconButton(this,
                Lang.get(this, "ledger_add"), UiKit.BLUE, 0xFFFFFFFF, "plus", 0xFFFFFFFF);
        ledgerAdd.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                addLedgerEntry();
            }
        });
        UiKit.smallCenter(ledgerAdd, this);
        root.addView(ledgerAdd);
        ledgerView = new TextView(this);
        ledgerView.setTextSize(10);
        ledgerView.setTextColor(Theme.ink(this));
        root.addView(ledgerView);
        refreshLedgerView();
        LinearLayout ledgerRow = UiKit.row(this);
        Button exportBtn = UiKit.iconButton(this,
                Lang.get(this, "export_csv"), 0, Theme.ink(this), "download", Theme.ink(this));
        exportBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                exportLedger();
            }
        });
        Button shareBtn = UiKit.iconButton(this,
                Lang.get(this, "share"), 0, Theme.ink(this), "send", Theme.ink(this));
        shareBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                shareLedger();
            }
        });
        UiKit.addWeighted(ledgerRow, exportBtn, this);
        UiKit.addWeighted(ledgerRow, shareBtn, this);
        root.addView(ledgerRow);
        Button sheetsBtn = UiKit.iconButton(this,
                Lang.get(this, "open_sheets"), 0, Theme.ink(this), "sheet", Theme.ink(this));
        sheetsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openInWebView(SHEETS_URL, Lang.t("Google Sheets"));
            }
        });
        UiKit.smallCenter(sheetsBtn, this);
        root.addView(sheetsBtn);

        Button backBtn = UiKit.iconButton(this,
                Lang.get(this, "back"), 0, Theme.ink(this), "back", Theme.ink(this));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        UiKit.smallCenter(backBtn, this);
        root.addView(backBtn);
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

    private TextView section(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11);
        t.setTextColor(Theme.ink(this));
        t.setTypeface(null, android.graphics.Typeface.BOLD);
        t.setPadding(0, UiKit.dp(this, 16), 0, UiKit.dp(this, 4));
        return t;
    }

    private EditText field(String value) {
        EditText e = new EditText(this);
        e.setText(value);
        e.setTextColor(Theme.ink(this));
        e.setTextSize(11);
        return e;
    }

    private Button uaBtn(String label, final String mode) {
        Button b = UiKit.iconButton(this, label, 0,
                Theme.ink(this), "globe", Theme.ink(this));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                        .edit().putString(KEY_UA_MODE, mode).apply();
                refreshUaModeLabel();
                UiKit.toast(SettingsActivity.this,
                        Lang.get(SettingsActivity.this, "saved"));
            }
        });
        return b;
    }

    private void refreshUaModeLabel() {
        String mode = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_UA_MODE, "default");
        String label;
        if ("random_pc".equals(mode)) {
            label = Lang.get(this, "ua_random_pc");
        } else if ("random_android".equals(mode)) {
            label = Lang.get(this, "ua_random_android");
        } else {
            label = Lang.get(this, "ua_default");
        }
        uaModeView.setText(Lang.get(this, "user_agent") + ": " + label);
    }

    /** The UA the MAIN WebView should use, from the saved setting. */
    public static String resolveUa(Context ctx) {
        SharedPreferences p = ctx.getSharedPreferences(
                PREFS, Context.MODE_PRIVATE);
        String mode = p.getString(KEY_UA_MODE, "default");
        if ("random_pc".equals(mode)) {
            return PC_UAS[(int) (Math.random() * PC_UAS.length)];
        }
        if ("random_android".equals(mode)) {
            return ANDROID_UAS[(int) (Math.random() * ANDROID_UAS.length)];
        }
        if ("custom".equals(mode)) {
            String custom = p.getString(KEY_UA_CUSTOM, "").trim();
            if (custom.length() > 0) return custom;
        }
        return DEFAULT_UA;
    }

    public static String tgToken(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_TG_TOKEN, "").trim();
    }

    public static String tgChatId(Context ctx) {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .getString(KEY_TG_CHAT, "").trim();
    }

    // ---- (11) Data usage ----
    private void refreshDataUsage() {
        long rx = TrafficStats.getUidRxBytes(Process.myUid());
        long tx = TrafficStats.getUidTxBytes(Process.myUid());
        String rxS = rx < 0 ? "—" : fmtMb(rx);
        String txS = tx < 0 ? "—" : fmtMb(tx);
        dataView.setText(Lang.get(this, "received") + " " + rxS + "\n"
                + Lang.get(this, "sent") + " " + txS);
    }

    private static String fmtMb(long bytes) {
        double mb = bytes / (1024.0 * 1024.0);
        return String.format(Locale.US, "%.2f MB", mb);
    }

    // ---- (25) Proxy ----
    /** Repaint the HTTP/SOCKS5 pills for the current proxyType. */
    private void paintProxyType() {
        boolean http = ProxyPrefs.TYPE_HTTP.equals(proxyType);
        proxyHttpBtn.setBackground(http
                ? UiKit.pillBg(this, UiKit.BLUE) : UiKit.flatBg(this));
        proxyHttpBtn.setTextColor(http ? 0xFFFFFFFF : Theme.ink(this));
        proxySocksBtn.setBackground(http
                ? UiKit.flatBg(this) : UiKit.pillBg(this, UiKit.BLUE));
        proxySocksBtn.setTextColor(http ? Theme.ink(this) : 0xFFFFFFFF);
    }

    private void saveProxy(boolean en) {
        int port = 0;
        try {
            port = Integer.parseInt(proxyPortField.getText().toString().trim());
        } catch (Exception ignored) {}
        ProxyPrefs.save(this, en,
                proxyHostField.getText().toString(),
                port,
                proxyUserField.getText().toString(),
                proxyPassField.getText().toString(),
                proxyType);
        // 6.1.22: AUTOMATIC proxy — apply it at once, so windows
        // opened after this use it without an app restart.
        ProxyPrefs.applyToWebView(this);
        // 6.1.23: the toggle shows the REAL state — enabled() is only
        // true when a host AND a port are saved, so "ON" with an
        // empty address no longer lies about the proxy being off.
        proxyToggleBtn.setText(ProxyPrefs.enabled(this)
                ? Lang.get(this, "proxy_enabled")
                : Lang.get(this, "proxy_disabled"));
        // One-time setup: turning it on with no address saved shows
        // the fields; turning it off hides them again.
        if (!en) {
            proxySetupMode = false;
        } else if (proxyHostField.getText().toString().trim().length() == 0) {
            proxySetupMode = true;
        }
        refreshProxyFields();
    }

    /** The proxy fields show only when a proxy is enabled, or while
     *  he is setting one up for the first time — never empty fields. */
    private void refreshProxyFields() {
        if (proxyFieldsBox == null) return;
        proxyFieldsBox.setVisibility(
                (ProxyPrefs.enabled(this) || proxySetupMode)
                        ? View.VISIBLE : View.GONE);
    }

    /** Real test: one publicGet to ipify THROUGH the proxy in the fields. */
    private void testProxy() {
        final String host = proxyHostField.getText().toString().trim();
        final int port;
        try {
            port = Integer.parseInt(proxyPortField.getText().toString().trim());
        } catch (Exception e) {
            proxyResultView.setText(Lang.get(this, "proxy_failed")
                    + Lang.t("bad port"));
            return;
        }
        final String user = proxyUserField.getText().toString();
        final String pass = proxyPassField.getText().toString();
        proxyResultView.setText(Lang.get(this, "checking"));
        new Thread(new Runnable() {
            @Override
            public void run() {
                String msg;
                try {
                    ApiClient api = new ApiClient();
                    api.setProxy(host, port, user, pass,
                            SettingsActivity.this.proxyType);
                    ApiClient.Result r =
                            api.publicGet("https://api.ipify.org");
                    if (r.code == 200 && r.body.trim().length() > 0) {
                        msg = Lang.get(SettingsActivity.this, "proxy_works")
                                + r.body.trim();
                    } else {
                        msg = Lang.get(SettingsActivity.this, "proxy_failed")
                                + "HTTP " + r.code;
                    }
                } catch (Exception e) {
                    String m = e.getMessage();
                    msg = Lang.get(SettingsActivity.this, "proxy_failed")
                            + (m == null ? e.getClass().getSimpleName() : m);
                }
                final String out = msg;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        proxyResultView.setText(out);
                    }
                });
            }
        }).start();
    }

    // ---- (34) Version check (6.1.3) ----
    // Same check as the launch check, via Updater: if a newer version
    // exists it shows the update dialog (with the changes); otherwise
    // the result line below says so.
    private void checkVersion() {
        versionView.setText(Lang.get(this, "checking"));
        Updater.checkNow(this, versionView);
    }

    // ---- (6) Telegram forwarding test ----
    private void testForward() {
        final String token = tgTokenField.getText().toString().trim();
        final String chat = tgChatField.getText().toString().trim();
        if (token.length() == 0 || chat.length() == 0) {
            forwardResultView.setText(Lang.get(this, "forward_no_token"));
            return;
        }
        forwardResultView.setText(Lang.get(this, "checking"));
        new Thread(new Runnable() {
            @Override
            public void run() {
                final boolean ok = TelegramForward.sendViaBot(token, chat,
                        Lang.t("TAKER OTP Pro test message — forwarding works."));
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        forwardResultView.setText(ok
                                ? Lang.get(SettingsActivity.this,
                                        "forward_test_ok")
                                : Lang.get(SettingsActivity.this,
                                        "forward_test_fail"));
                    }
                });
            }
        }).start();
    }

    // ---- (15) Ledger ----
    private JSONArray loadLedger() {
        try {
            String s = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .getString(KEY_LEDGER, "[]");
            return new JSONArray(s);
        } catch (Exception e) {
            return new JSONArray();
        }
    }

    private void addLedgerEntry() {
        String name = ledgerNameField.getText().toString().trim();
        String number = ledgerNumberField.getText().toString().trim();
        if (name.length() == 0 || number.length() == 0) {
            UiKit.toast(this, Lang.get(this, "ledger_name") + " + "
                    + Lang.get(this, "ledger_number"));
            return;
        }
        try {
            JSONArray arr = loadLedger();
            JSONObject o = new JSONObject();
            o.put("name", name);
            o.put("number", number);
            o.put("date", new SimpleDateFormat("yyyy-MM-dd", Locale.US)
                    .format(new Date()));
            arr.put(o);
            getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                    .edit().putString(KEY_LEDGER, arr.toString()).apply();
            ledgerNameField.setText("");
            ledgerNumberField.setText("");
            refreshLedgerView();
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "export_failed") + e.getMessage());
        }
    }

    private void refreshLedgerView() {
        JSONArray arr = loadLedger();
        if (arr.length() == 0) {
            ledgerView.setText(Lang.get(this, "ledger_empty"));
            return;
        }
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            sb.append(o.optString("name", "")).append(" — ")
                    .append(o.optString("number", "")).append(" — ")
                    .append(o.optString("date", "")).append("\n");
        }
        ledgerView.setText(sb.toString());
    }

    private String ledgerCsv() {
        JSONArray arr = loadLedger();
        StringBuilder sb = new StringBuilder();
        sb.append("name,number,date\n");
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            sb.append(csvCell(o.optString("name", ""))).append(",")
                    .append(csvCell(o.optString("number", ""))).append(",")
                    .append(csvCell(o.optString("date", ""))).append("\n");
        }
        return sb.toString();
    }

    private static String csvCell(String s) {
        if (s.contains(",") || s.contains("\"") || s.contains("\n")) {
            return "\"" + s.replace("\"", "\"\"") + "\"";
        }
        return s;
    }

    private void exportLedger() {
        try {
            String path = exportLedgerMediaStore();
            if (path == null) path = exportLedgerExternalDir();
            if (path == null) throw new Exception(Lang.t("no Downloads dir"));
            UiKit.toast(this, Lang.get(this, "exported_to") + path);
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "export_failed") + e.getMessage());
        }
    }

    /** 6.1.23: the CSV goes to the PUBLIC Downloads folder (so he
     *  can actually find it) — the old app-private path was
     *  invisible on Android 11+. Same pattern as CheckActivity. */
    private String exportLedgerMediaStore() {
        try {
            android.content.ContentResolver cr = getContentResolver();
            android.net.Uri uri = null;
            android.database.Cursor c = cr.query(
                    android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{android.provider.MediaStore.Downloads._ID},
                    android.provider.MediaStore.Downloads.DISPLAY_NAME + "=? AND "
                            + android.provider.MediaStore.Downloads.RELATIVE_PATH + "=?",
                    new String[]{"taker_ledger.csv", "Download/TAKER Vault/"},
                    null);
            if (c != null) {
                if (c.moveToFirst()) {
                    uri = android.content.ContentUris.withAppendedId(
                            android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            c.getLong(0));
                }
                c.close();
            }
            if (uri == null) {
                android.content.ContentValues cv =
                        new android.content.ContentValues();
                cv.put(android.provider.MediaStore.Downloads.DISPLAY_NAME,
                        "taker_ledger.csv");
                cv.put(android.provider.MediaStore.Downloads.MIME_TYPE,
                        "text/csv");
                cv.put(android.provider.MediaStore.Downloads.RELATIVE_PATH,
                        "Download/TAKER Vault/");
                uri = cr.insert(
                        android.provider.MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        cv);
                if (uri == null) return null;
            }
            java.io.OutputStream out = cr.openOutputStream(uri, "wt");
            if (out == null) return null;
            out.write(ledgerCsv().getBytes("UTF-8"));
            out.close();
            return "Download/TAKER Vault/taker_ledger.csv";
        } catch (Exception e) {
            return null;
        }
    }

    private String exportLedgerExternalDir() {
        try {
            File dir = getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
            if (dir == null) return null;
            if (!dir.exists()) dir.mkdirs();
            File f = new File(dir, "taker_ledger.csv");
            FileOutputStream os = new FileOutputStream(f);
            try {
                os.write(ledgerCsv().getBytes("UTF-8"));
            } finally {
                os.close();
            }
            return f.getAbsolutePath();
        } catch (Exception e) {
            return null;
        }
    }

    private void shareLedger() {
        Intent i = new Intent(Intent.ACTION_SEND);
        i.setType("text/plain");
        i.putExtra(Intent.EXTRA_TEXT, ledgerCsv());
        i.putExtra(Intent.EXTRA_SUBJECT, Lang.t("TAKER OTP Pro ledger"));
        try {
            startActivity(Intent.createChooser(i,
                    Lang.get(this, "share")));
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "cannot_open"));
        }
    }

    private void openInWebView(String url, String title) {
        Intent i = new Intent(this, WebViewActivity.class);
        i.putExtra(WebViewActivity.EXTRA_URL, url);
        i.putExtra(WebViewActivity.EXTRA_TITLE, title);
        startActivity(i);
    }

    private void openExternal(String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(i);
        } catch (Exception e) {
            UiKit.toast(this, Lang.get(this, "cannot_open"));
        }
    }
}
