package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

/**
 * WhatsApp tools window (6.1.3) — "أدوات واتساب": the anti-ban tools for
 * the WhatsApp flows, in the window itself.
 *
 * - Ban-risk warning, plain and first: numbers registered outside the
 *   official WhatsApp app can be banned by WhatsApp.
 * - HONEST registration note: this app CANNOT register a WhatsApp
 *   account. The registration protocol is closed; the canonical library
 *   (Baileys) removed registration, and the remaining unofficial clients
 *   are refused by WhatsApp's anti-abuse attestation or get banned.
 *   The number must be registered in the official WhatsApp app first.
 *   This window does NOT fake a registration form.
 * - Current outgoing IP, fetched LIVE from https://api.ipify.org through
 *   the configured proxy when one is set (so the shown IP is the proxy's
 *   exit IP), or directly when no proxy is set. A Refresh button re-checks
 *   it. When no proxy is set the window says plainly that the real IP is
 *   being used and the ban risk is higher.
 * - Proxy on/off + Proxy settings (the user's OWN proxy from Settings;
 *   the app never fetches or bundles free proxies). The Check window's
 *   flows and this IP check route through the configured proxy.
 * - Real tools: Check numbers (فحص) and the WhatsApp Web floating
 *   window (link an existing account — user logs in himself).
 *
 * No fingerprint spoofing, no bulk/auto creation — proxy + IP visibility
 * + manual steps + honest warnings only.
 */
public class WhatsAppActivity extends Activity {

    private static final int RED = 0xFFB91C1C;

    private TextView ipView;
    private TextView proxyStateView;
    private Button proxyToggleBtn;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        LinearLayout root = UiKit.screen(this);
        root.setBackgroundColor(Theme.bg(this));
        ScrollView sv = new ScrollView(this);
        sv.addView(root);
        setContentView(sv);

        root.addView(UiKit.title(this, Lang.get(this, "wa_tools")));

        // ---- Ban warning + honest registration note ----
        TextView warn = UiKit.body(this, Lang.get(this, "wa_ban_warning"));
        warn.setTextColor(RED);
        warn.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(warn);
        root.addView(UiKit.body(this, Lang.get(this, "wa_no_register")));

        // ---- Current outgoing IP (live) ----
        root.addView(UiKit.label(this, Lang.get(this, "wa_current_ip")));
        ipView = UiKit.body(this, Lang.get(this, "checking"));
        root.addView(ipView);
        LinearLayout ipRow = UiKit.row(this);
        ipRow.setGravity(Gravity.CENTER_HORIZONTAL);
        Button refreshBtn = UiKit.pillButton(this,
                Lang.get(this, "refresh"), UiKit.BLUE, 0xFFFFFFFF);
        refreshBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                fetchIp();
            }
        });
        ipRow.addView(refreshBtn);
        root.addView(ipRow);

        // ---- Proxy: state + on/off + settings ----
        root.addView(UiKit.label(this, Lang.get(this, "proxy")));
        proxyStateView = UiKit.body(this, "");
        root.addView(proxyStateView);
        LinearLayout proxyRow = UiKit.row(this);
        proxyRow.setGravity(Gravity.CENTER_HORIZONTAL);
        proxyToggleBtn = UiKit.pillButton(this, "",
                Theme.chipOff(this), Theme.ink(this));
        proxyToggleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleProxy();
            }
        });
        Button proxySettingsBtn = UiKit.pillButton(this,
                Lang.get(this, "wa_proxy_settings"),
                Theme.chipOff(this), Theme.ink(this));
        proxySettingsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(WhatsAppActivity.this,
                        SettingsActivity.class));
            }
        });
        proxyRow.addView(proxyToggleBtn);
        proxyRow.addView(proxySettingsBtn);
        root.addView(proxyRow);
        refreshProxyState();

        // ---- Real tools ----
        root.addView(UiKit.label(this, Lang.get(this, "wa_tools_real")));
        LinearLayout toolsRow = UiKit.row(this);
        toolsRow.setGravity(Gravity.CENTER_HORIZONTAL);
        Button checkBtn = UiKit.pillButton(this,
                Lang.get(this, "check_numbers"), UiKit.BLUE, 0xFFFFFFFF);
        checkBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(WhatsAppActivity.this,
                        CheckActivity.class));
            }
        });
        Button webBtn = UiKit.pillButton(this,
                Lang.get(this, "wa_open_web"),
                Theme.chipOff(this), Theme.ink(this));
        webBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWhatsAppWeb();
            }
        });
        toolsRow.addView(checkBtn);
        toolsRow.addView(webBtn);
        root.addView(toolsRow);

        Button backBtn = UiKit.iconButton(this, Lang.get(this, "back"),
                Theme.chipOff(this), Theme.ink(this), "back", Theme.ink(this));
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, UiKit.dp(this, 12), 0, 0);
        backBtn.setLayoutParams(lp);
        root.addView(backBtn);

        fetchIp();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The user may have changed the proxy in Settings — re-read it.
        refreshProxyState();
        fetchIp();
    }

    /** Live IP via ipify, through the configured proxy when one is set
     *  (so the shown IP is the proxy's exit IP), else direct. */
    private void fetchIp() {
        ipView.setText(Lang.get(this, "checking"));
        final boolean viaProxy = ProxyPrefs.enabled(this);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String out;
                try {
                    ApiClient api = new ApiClient();
                    ProxyPrefs.applyTo(api, WhatsAppActivity.this);
                    ApiClient.Result r =
                            api.publicGet("https://api.ipify.org");
                    if (r.code == 200 && r.body.trim().length() > 0) {
                        out = r.body.trim()
                                + " — "
                                + Lang.get(WhatsAppActivity.this,
                                        viaProxy ? "wa_ip_via_proxy"
                                                : "wa_ip_direct");
                        if (!viaProxy) {
                            out += "\n" + Lang.get(WhatsAppActivity.this,
                                    "wa_ip_real_warning");
                        }
                    } else {
                        out = Lang.get(WhatsAppActivity.this, "ip_failed")
                                + "HTTP " + r.code;
                    }
                } catch (Exception e) {
                    String m = e.getMessage();
                    out = Lang.get(WhatsAppActivity.this, "ip_failed")
                            + (m == null ? e.getClass().getSimpleName() : m);
                }
                final String ip = out;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        ipView.setText(ip);
                    }
                });
            }
        }).start();
    }

    private void refreshProxyState() {
        boolean en = ProxyPrefs.enabled(this);
        String state;
        if (en) {
            state = ProxyPrefs.host(this) + ":" + ProxyPrefs.port(this)
                    + " (" + ProxyPrefs.type(this).toUpperCase() + ")";
        } else {
            state = Lang.get(this, "wa_no_proxy");
        }
        proxyStateView.setText(state);
        proxyToggleBtn.setText(en
                ? Lang.get(this, "proxy_enabled")
                : Lang.get(this, "proxy_disabled"));
    }

    private void toggleProxy() {
        boolean en = !ProxyPrefs.enabled(this);
        ProxyPrefs.save(this, en,
                ProxyPrefs.host(this), ProxyPrefs.port(this),
                ProxyPrefs.user(this), ProxyPrefs.pass(this),
                ProxyPrefs.type(this));
        refreshProxyState();
        fetchIp();
    }

    /** WhatsApp Web floating window (link an existing account — the user
     *  logs in / links the device himself). Same flow as MainActivity. */
    private void openWhatsAppWeb() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(this)) {
            UiKit.toast(this, Lang.get(this, "float_need_permission"));
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
            return;
        }
        Intent i = new Intent(this, FloatingService.class);
        i.setAction(FloatingService.ACTION_OPEN_URL);
        i.putExtra(FloatingService.EXTRA_TITLE, "WhatsApp");
        i.putExtra(FloatingService.EXTRA_URL, "https://web.whatsapp.com");
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
    }
}
