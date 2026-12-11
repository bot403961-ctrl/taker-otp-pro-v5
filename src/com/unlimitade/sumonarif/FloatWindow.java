package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * One floating window: a WebView inside a system overlay window.
 *
 * Modern light design (white rounded window, light title bar) matching
 * the app's light UI. Draggable by the title bar, resizable by the
 * corner handle, minimizable to a small floating bubble (tap the bubble
 * to restore), closable.
 *
 * Saves where the user stopped: position, size, current URL and scroll
 * position are persisted in SharedPreferences (per service) and restored
 * exactly when the window is reopened — from the bubble or from the
 * service button. The WebView instance is kept alive across minimize,
 * so the page, scroll and login state survive even without a reload.
 *
 * Lives inside FloatingService; the service owns the WindowManager.
 */
public class FloatWindow {

    public interface Listener {
        void onClosed(FloatWindow w);
    }

    private static final int MIN_W_DP = 260;
    private static final int MIN_H_DP = 220;
    private static final int CORNER_DP = 16;
    private static final String PREFS = "taker_float_windows";

    /** Special start URL for the Temp Mail window: open the local
     *  list of the temp-mail services instead of a real site. */

    private static final String FB_URL = "https://m.facebook.com";
    /** Same store as FbToolsActivity — sets saved from a floating
     *  window appear in the Facebook Tools saved list, and back. */
    private static final String TOOLS_PREFS = "taker_tools_web";
    private static final String DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0.0.0 Safari/537.36";

    // 6.1.3: palette follows the app theme (dark/light), resolved
    // once when the window is built. CLOSE_RED / ACCENT are semantic
    // and stay the same in both modes.
    private final int WHITE;
    private final int HEADER_BG;
    private final int INK;
    private final int MUTED;
    private final int FAINT;
    private final int BORDER;
    private static final int CLOSE_RED = 0xFFB91C1C; // one danger red
    private static final int ACCENT = 0xFF1A2448; // navy primary

    private final Context ctx;
    private final WindowManager wm;
    private final Listener listener;
    private final int id;
    private final String title;
    private final String url;
    private final String key; // SharedPreferences key prefix for this service

    private LinearLayout root;
    private WebView webView;
    private TextView loadingView;
    private LinearLayout errorView;
    private WindowManager.LayoutParams params;
    private boolean added = false;

    private View bubble;
    private WindowManager.LayoutParams bubbleParams;
    private boolean bubbleShown = false;

    // Tools toolbar (6.1.1): per-service small buttons inside the window.
    private String defaultUa;
    private boolean desktopOn;
    private Button desktopBtn;
    // 6.1.17: double-tap maximize — the normal geometry is kept so
    // the window comes back to its saved size.
    private boolean maximized = false;
    private int normX, normY, normW, normH;
    // 6.1.17: renderer-crash recovery — at most one reload per 10s.
    private long lastRenderReloadMs = 0;

    // 6.1.4 auto-TOTP throttle: the code is copied at most once per
    // 30s step, so a reloaded challenge page never spams the clipboard.
    private long lastAutoTotpMs = 0;
    private String lastAutoTotpCode = "";

    // Fullscreen video support (e.g. YouTube): a separate fullscreen overlay.
    private View fullscreenView;
    private WindowManager.LayoutParams fullscreenParams;
    private WebChromeClient.CustomViewCallback fullscreenCallback;

    private int screenW;
    private int screenH;

    // Restored state (from SharedPreferences, or the passed URL).
    private String startUrl;
    private int savedScrollY;
    private boolean scrollRestored;
    private long lastScrollSaveMs;

    /** True while the Temp Mail list page (a local page, not a URL)
     *  is showing — saved as the sentinel, never as a data: URL. */

    public FloatWindow(Context ctx, WindowManager wm, int id,
                       String title, String url, Listener listener) {
        this.ctx = ctx;
        this.wm = wm;
        this.id = id;
        this.title = title;
        this.url = url;
        // 6.0.2: titles are English now, but 6.0.1 saved window state
        // under the Arabic title — keep the old key when the new one
        // has nothing saved, so the user does not lose where he stopped.
        String effKey = "w_" + title;
        String legacy = legacyTitle(title);
        if (legacy != null) {
            SharedPreferences p =
                    ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
            if (p.getString(effKey + "_url", null) == null
                    && p.getString("w_" + legacy + "_url", null) != null) {
                effKey = "w_" + legacy;
            }
        }
        this.key = effKey;
        this.listener = listener;
        boolean dark = Theme.darkEnabled(ctx);
        WHITE = dark ? Theme.DARK_CARD : 0xFFFFFFFF;
        HEADER_BG = dark ? Theme.DARK_BG : 0xFFF8FAFC;
        INK = dark ? Theme.DARK_INK : Theme.LIGHT_INK;
        // 6.1.24: LIGHT_INK (0xFF0F172A) == UiKit.INK — the old value
        // 0xFF111827 looked identical as text but did NOT match
        // UiKit.setIcon's INK check, so every float icon was drawn
        // in raw near-black instead of its real color.
        MUTED = dark ? Theme.DARK_GRAY : 0xFF6B7280;
        FAINT = dark ? 0xFF64748B : 0xFF9CA3AF;
        BORDER = dark ? Theme.DARK_LINE : 0xFFE5E7EB;
        DisplayMetrics dm = ctx.getResources().getDisplayMetrics();
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        loadSaved();
    }

    public int getId() { return id; }

    public String getTitle() { return title; }

    /** True once the window was actually added to the WindowManager. */
    public boolean isShown() { return added; }

    public boolean isBubbleShown() { return bubbleShown; }

    /** 6.0.1 saved window state under the Arabic service title. */
    private static String legacyTitle(String title) {
        if ("Facebook".equals(title)) return "فيسبوك";
        if ("WhatsApp".equals(title)) return "واتساب";
        if ("Instagram".equals(title)) return "إنستغرام";
        if ("Gmail".equals(title)) return "جيميل";
        return null;
    }

    /** Real brand icon for the minimize bubble — never a letter. */
    private static String bubbleIconName(String title) {
        if ("Facebook".equals(title)) return "ic_float_facebook";
        if ("WhatsApp".equals(title)) return "ic_float_whatsapp";
        if ("Instagram".equals(title)) return "ic_float_instagram";
        if ("Gmail".equals(title)) return "ic_float_gmail";
        // 6.1.16: temp-mail sites are REAL floating windows again
        // (like Facebook/WhatsApp/Instagram), plus Telegram Web and
        // TikTok (his order 2026-12-10 ~09:28 CAT).
        if ("RingBeta".equals(title)) return "ic_float_ringbeta";
        if ("GuerrillaMail".equals(title)) return "ic_float_guerrillamail";
        if ("Yopmail".equals(title)) return "ic_float_yopmail";
        if ("MailDrop".equals(title)) return "ic_float_maildrop";
        if ("Telegram".equals(title)) return "ic_float_telegram";
        if ("TikTok".equals(title)) return "ic_float_tiktok";
        return null;
    }

    private int dp(int v) {
        return Math.round(v * ctx.getResources().getDisplayMetrics().density);
    }

    // ---- Persistence: saves where the user stopped ----

    private SharedPreferences prefs() {
        return ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
    }

    private void loadSaved() {
        SharedPreferences p = prefs();
        startUrl = p.getString(key + "_url", null);
        if (startUrl == null || startUrl.isEmpty()) startUrl = url;
        savedScrollY = p.getInt(key + "_scroll", 0);
        scrollRestored = false;
        lastScrollSaveMs = 0;
    }

    /** Persist position, size, current URL and scroll position. */
    private void saveState() {
        SharedPreferences.Editor e = prefs().edit();
        if (params != null) {
            if (maximized) {
                // 6.1.17: while maximized, keep saving the NORMAL
                // geometry — otherwise the full-screen size would
                // overwrite it and there would be nothing to come
                // back to.
                e.putInt(key + "_x", normX);
                e.putInt(key + "_y", normY);
                e.putInt(key + "_w", normW);
                e.putInt(key + "_h", normH);
            } else {
                e.putInt(key + "_x", params.x);
                e.putInt(key + "_y", params.y);
                e.putInt(key + "_w", params.width);
                e.putInt(key + "_h", params.height);
            }
        }
        if (bubbleParams != null) {
            e.putInt(key + "_bx", bubbleParams.x);
            e.putInt(key + "_by", bubbleParams.y);
        }
        String cur = null;
        if (webView != null && webView.getUrl() != null) {
            cur = webView.getUrl();
        }
        if (cur == null || cur.isEmpty()) cur = startUrl;
        if (cur != null && !cur.isEmpty()) e.putString(key + "_url", cur);
        if (webView != null) e.putInt(key + "_scroll", webView.getScrollY());
        e.putBoolean(key + "_min", bubbleShown);
        e.apply();
    }

    private int overlayType() {
        return (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    /** Build the window and add it to the WindowManager. */
    public void show() {
        if (added) return;

        // Re-adding an existing tree (after minimize): the SAME WebView
        // comes back, so its page, scroll and login state are untouched.
        if (root != null) {
            // params still holds the last geometry (drag/resize kept it
            // up to date), so just re-add with it.
            try {
                wm.addView(root, params);
                added = true;
            } catch (Exception e) {
                added = false;
            }
            return;
        }

        // Fresh build: restore saved geometry when it exists, otherwise
        // open at a moderate size (about half the screen), centered.
        SharedPreferences p = prefs();
        int defW = (int) (screenW * 0.62);
        int defH = (int) (screenH * 0.50);
        int w = p.getInt(key + "_w", defW);
        int h = p.getInt(key + "_h", defH);
        int x = p.getInt(key + "_x", (screenW - defW) / 2);
        int y = p.getInt(key + "_y", (screenH - defH) / 2);
        w = Math.max(dp(MIN_W_DP), Math.min(w, screenW));
        h = Math.max(dp(MIN_H_DP), Math.min(h, screenH));
        x = Math.max(0, Math.min(x, screenW - dp(120)));
        y = Math.max(0, Math.min(y, screenH - dp(120)));

        params = new WindowManager.LayoutParams(
                w, h, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        params.gravity = Gravity.TOP | Gravity.START;
        params.x = x;
        params.y = y;

        // 6.1.17: reopen maximized when it was left maximized — the
        // normal size stays saved in the prefs for the way back.
        maximized = p.getBoolean(key + "_max", false);
        if (maximized) {
            normX = x; normY = y; normW = w; normH = h;
            params.x = 0; params.y = 0;
            params.width = screenW; params.height = screenH;
        }

        // ---- Rounded white window (light modern look). ----
        root = new LinearLayout(ctx);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(WHITE);
        bg.setCornerRadius(dp(CORNER_DP));
        bg.setStroke(dp(1), BORDER);
        root.setBackground(bg);
        root.setClipToOutline(true);

        // ---- Header: light bar, dark title, small modern buttons.
        // Drag the window by it. ----
        LinearLayout header = new LinearLayout(ctx);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setBackgroundColor(HEADER_BG);
        header.setPadding(dp(12), 0, dp(4), 0);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(44)));

        TextView titleView = new TextView(ctx);
        titleView.setText(title);
        titleView.setTextColor(INK);
        titleView.setTextSize(14);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleView.setLayoutParams(titleLp);
        header.addView(titleView);

        Button minBtn = new Button(ctx);
        minBtn.setText("\u2212"); // minus = minimize
        minBtn.setTextSize(18);
        minBtn.setTextColor(MUTED);
        minBtn.setBackgroundColor(0x00000000);
        minBtn.setMinWidth(0);
        minBtn.setMinimumWidth(0);
        minBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        minBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { minimize(); }
        });
        header.addView(minBtn);

        Button closeBtn = new Button(ctx);
        closeBtn.setText("\u00D7");
        closeBtn.setTextSize(18);
        closeBtn.setTextColor(CLOSE_RED);
        closeBtn.setBackgroundColor(0x00000000);
        closeBtn.setMinWidth(0);
        closeBtn.setMinimumWidth(0);
        closeBtn.setLayoutParams(new LinearLayout.LayoutParams(dp(44), dp(44)));
        closeBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { close(); }
        });
        header.addView(closeBtn);

        header.setOnTouchListener(dragListener());
        root.addView(header);

        // ---- Tools toolbar (6.1.1, redesigned 6.1.4): small narrow
        // buttons in ONE horizontal row, each with a small real icon
        // beside its short name. Facebook has exactly 4: cookies
        // (read cookies), ID (copy UID), PC (desktop mode), TOTP.
        // No Save Cookies button — the session saves itself
        // automatically (see autoSaveFbCookies). No Device Info
        // button at all. Other services: reload + desktop (+ WhatsApp
        // tools). ----
        // 6.1.3: WhatsApp Web shows its link/QR page only to a
        // desktop browser — a mobile UA gets the "download the app"
        // page instead. So WhatsApp starts in desktop mode (the user
        // can still switch it off with the PC button).
        desktopOn = prefs().getBoolean(key + "_desktop",
                "WhatsApp".equals(title));
        java.util.ArrayList<Button> toolBtns =
                new java.util.ArrayList<Button>();
        // 6.1.4: BACKUP Fill button — EVERY floating window gets it.
        // Press it yourself and it fills your saved Signup Preset
        // into the open signup form (never OTP codes, never login
        // forms, never clicks submit). It never runs on its own.
        // 6.1.22: Fill is FIRST in the row so he sees it without
        // swiping — it was last and hidden off-screen, which is why
        // he thought the button was never made.
        toolBtns.add(toolBtn(Lang.t("Fill"), "edit",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        PresetFiller.fillOnUserPress(ctx, webView);
                    }
                }));
        // 6.1.23 (1): Back — in EVERY floating window, right after
        // Fill. Goes back in this window's WebView history, only
        // when there is somewhere to go back to (canGoBack). This
        // is the fix for getting stuck on Facebook's identity
        // checkpoint screen with no way back.
        toolBtns.add(toolBtn(Lang.t("Back"), "back",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        try {
                            if (webView != null && webView.canGoBack()) {
                                webView.goBack();
                            }
                        } catch (Exception ignored) {}
                    }
                }));
        if ("Facebook".equals(title)) {
            toolBtns.add(toolBtn("cookies", "cookie",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { readFbCookies(); }
                    }));
            toolBtns.add(toolBtn("ID", "link",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { copyFbUid(); }
                    }));
            desktopBtn = toolBtn("PC", "monitor",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { toggleDesktop(); }
                    });
            toolBtns.add(desktopBtn);
            toolBtns.add(toolBtn("TOTP", "key",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { openTotp(); }
                    }));
        } else if ("Temp Mail".equals(title)) {
            toolBtns.add(toolBtn(Lang.t("Reload"), "refresh",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { reloadWindow(); }
                    }));
        } else {
            toolBtns.add(toolBtn(Lang.t("Reload"), "refresh",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { reloadWindow(); }
                    }));
            desktopBtn = toolBtn("PC", "monitor",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { toggleDesktop(); }
                    });
            toolBtns.add(desktopBtn);
            // 6.1.3: anti-ban tools live in the WhatsApp window itself —
            // proxy on/off, live IP, ban warning (WhatsAppActivity).
            if ("WhatsApp".equals(title)) {
                toolBtns.add(toolBtn(Lang.get(ctx, "wa_tools"), "shield",
                        new View.OnClickListener() {
                            @Override public void onClick(View v) { openWaTools(); }
                        }));
            }
        }
        paintDesktopBtn();
        LinearLayout toolsRow = new LinearLayout(ctx);
        toolsRow.setOrientation(LinearLayout.HORIZONTAL);
        toolsRow.setGravity(Gravity.CENTER_HORIZONTAL);
        toolsRow.setBackgroundColor(HEADER_BG);
        toolsRow.setPadding(dp(8), dp(3), dp(8), dp(3));
        for (int i = 0; i < toolBtns.size(); i++) {
            toolsRow.addView(toolBtns.get(i));
        }
        // 6.1.17: the tools row drags the window too — the header is
        // crowded with buttons, so the gaps between the tool buttons
        // are a second place to grab it.
        // 6.1.23 FIX: the row is NOT a ScrollView, so the 6th button
        // (TOTP) was pushed off the right edge by the new Back button
        // and could never be reached — no swipe could reveal it.
        // The row now lives in a HorizontalScrollView (like the
        // in-app Facebook toolbar) so every button is reachable by
        // swiping. The drag-to-move listener stays on the HEADER
        // only: a drag listener on the row itself would fight the
        // ScrollView for the same horizontal gesture.
        android.widget.HorizontalScrollView toolsScroll =
                new android.widget.HorizontalScrollView(ctx);
        toolsScroll.setHorizontalScrollBarEnabled(false);
        toolsScroll.setFillViewport(true);
        toolsScroll.addView(toolsRow);
        root.addView(toolsScroll);

        // ---- Loading indicator: visible while the page loads, so the
        // window is never a silent white box. ----
        loadingView = new TextView(ctx);
        loadingView.setText(Lang.t("Loading..."));
        loadingView.setTextColor(MUTED);
        loadingView.setTextSize(10);
        loadingView.setGravity(Gravity.CENTER);
        loadingView.setBackgroundColor(WHITE);
        loadingView.setPadding(0, dp(4), 0, dp(4));
        loadingView.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(28)));
        root.addView(loadingView);

        // ---- WebView body ----
        webView = new WebView(ctx);
        WebSettings s = webView.getSettings();
        defaultUa = s.getUserAgentString();
        if (desktopOn) s.setUserAgentString(DESKTOP_UA);
        // 6.1.17: desktop mode renders the page at full desktop
        // width, zoomed out to fit (see toggleDesktop). Wide
        // viewport stays on in mobile mode too, like the in-app
        // Facebook tab — without it a desktop layout lays out
        // wrong and the page feels stuck.
        s.setUseWideViewPort(true);
        s.setLoadWithOverviewMode(true);
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        // 6.1.6: pinch-to-zoom + visible scrollbar — same fix as the
        // in-app Facebook tab: the page must shrink and scroll freely.
        s.setSupportZoom(true);
        s.setBuiltInZoomControls(true);
        s.setDisplayZoomControls(false);
        webView.setVerticalScrollBarEnabled(true);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String u) {
                return handleOverrideUrl(view, u);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView view,
                    WebResourceRequest request) {
                return request != null && handleOverrideUrl(view,
                        request.getUrl() == null
                        ? null : request.getUrl().toString());
            }

            // 6.1.17: desktop sites serve intent://, fb://, tg://,
            // mailto: links — a WebView cannot load those, and the
            // old code called loadUrl() on them anyway, which fired
            // ERR_UNKNOWN_URL_SCHEME and blanked the WHOLE page with
            // "Could not load the page". Only http/https stay in the
            // window; anything else opens in the app that handles it
            // (never crashes, never calls loadUrl on it).
            private boolean handleOverrideUrl(WebView view, String u) {
                if (u != null && (u.startsWith("http://")
                        || u.startsWith("https://"))) {
                    view.loadUrl(u);
                    return true;
                }
                if (u == null || u.length() == 0) return true;
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
                    i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    ctx.startActivity(i);
                } catch (Exception ignored) {
                    try {
                        UiKit.toast(ctx, Lang.t(
                                "Could not open — no app handles this link"));
                    } catch (Exception ignored2) {}
                }
                return true;
            }

            // 6.1.17: in-page navigation (SPA — e.g. Facebook
            // Settings) never fires onPageFinished, so re-apply the
            // scroll unclamp here too, or the page re-locks and a
            // swipe down does nothing.
            @Override
            public void doUpdateVisitedHistory(WebView view, String u,
                                               boolean isReload) {
                super.doUpdateVisitedHistory(view, u, isReload);
                unclampPageScroll();
            }

            @Override
            public void onPageStarted(WebView view, String u, Bitmap favicon) {
                super.onPageStarted(view, u, favicon);
                scrollRestored = false;
                if (loadingView != null) {
                    loadingView.setVisibility(View.VISIBLE);
                }
                if (errorView != null) {
                    errorView.setVisibility(View.GONE);
                }
                view.setVisibility(View.VISIBLE);
            }

            @Override
            public void onPageFinished(WebView view, String u) {
                super.onPageFinished(view, u);
                if (loadingView != null) {
                    loadingView.setVisibility(View.GONE);
                }
                // Return to where he stopped scrolling (same page only).
                if (!scrollRestored && savedScrollY > 0
                        && u != null && u.equals(startUrl)) {
                    scrollRestored = true;
                    final int sy = savedScrollY;
                    view.postDelayed(new Runnable() {
                        @Override public void run() {
                            try { webView.scrollTo(0, sy); } catch (Exception ignored) {}
                        }
                    }, 300);
                }
                saveState();
                // 6.1.4: Facebook only — the session saves itself
                // when a page finishes, and a 2FA challenge page
                // triggers the automatic TOTP copy (never typed in).
                if ("Facebook".equals(title) && u != null) {
                    autoSaveFbCookies();
                    autoTotpIfChallenge(u);
                    redirectDeadPageToLogin(view, u);
                }
                // 6.1.6: unclamp the page scroll (same fix as the
                // in-app Facebook tab) — some Facebook pages lock
                // scrolling with overflow:hidden, so a swipe does
                // nothing and the bottom of the page is unreachable.
                unclampPageScroll();
            }

            // API < 23: main-frame errors only.
            // 6.1.17: an unknown scheme (intent://, fb://, ...) must
            // never blank the page — the link is handled in
            // shouldOverrideUrlLoading instead.
            @Override
            public void onReceivedError(WebView view, int errorCode,
                                        String description, String failingUrl) {
                if (errorCode == WebViewClient.ERROR_UNSUPPORTED_SCHEME) return;
                showError();
            }

            // API >= 23: only the main frame matters; sub-resource
            // errors must not blank the page.
            @Override
            public void onReceivedError(WebView view,
                                        WebResourceRequest request,
                                        WebResourceError error) {
                if (error != null
                        && error.getErrorCode()
                                == WebViewClient.ERROR_UNSUPPORTED_SCHEME) return;
                if (request != null && request.isForMainFrame()) {
                    showError();
                }
            }

            // 6.1.17: the Chromium renderer sometimes dies on a 4 GB
            // phone (OOM) — without this the window goes dead white
            // ("the browser falls") and he has to close it. Recover
            // by reloading the page instead; the URL and login
            // survive (cookies are kept). At most once per 10s, so a
            // page that crashes on load cannot loop forever.
            @Override
            public boolean onRenderProcessGone(WebView view,
                    android.webkit.RenderProcessGoneDetail detail) {
                try {
                    long now = System.currentTimeMillis();
                    if (now - lastRenderReloadMs < 10000) return true;
                    lastRenderReloadMs = now;
                    view.reload();
                } catch (Exception ignored) {}
                return true;
            }
        });
        webView.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onShowCustomView(View view, CustomViewCallback cb) {
                showFullscreen(view, cb);
            }

            @Override
            public void onHideCustomView() {
                hideFullscreen();
            }
        });
        // Save scroll position as he scrolls (throttled), so reopening
        // returns to the same spot even if the app is killed.
        webView.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int sx, int sy, int ox, int oy) {
                long now = System.currentTimeMillis();
                if (now - lastScrollSaveMs > 2000) {
                    lastScrollSaveMs = now;
                    saveState();
                }
            }
        });
        // Overlay windows can leave WebView content blank on some
        // devices without a hardware layer.
        webView.setLayerType(View.LAYER_TYPE_HARDWARE, null);

        loadStart();
        root.addView(webView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        // ---- Error view: shown instead of the WebView when the page
        // fails to load. No auto-retry (it would burn mobile data);
        // the user taps to retry. ----
        errorView = new LinearLayout(ctx);
        errorView.setOrientation(LinearLayout.VERTICAL);
        errorView.setGravity(Gravity.CENTER);
        errorView.setBackgroundColor(WHITE);
        errorView.setVisibility(View.GONE);

        TextView errMsg = new TextView(ctx);
        errMsg.setText(Lang.t("Could not load the page.\nCheck your internet connection and try again."));
        errMsg.setTextColor(INK);
        errMsg.setTextSize(14);
        errMsg.setGravity(Gravity.CENTER);
        errMsg.setPadding(dp(16), 0, dp(16), dp(14));
        errorView.addView(errMsg);

        Button retryBtn = new Button(ctx);
        retryBtn.setText(Lang.t("Retry"));
        retryBtn.setTextSize(10);
        retryBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (errorView != null) {
                    errorView.setVisibility(View.GONE);
                }
                if (webView != null) {
                    webView.setVisibility(View.VISIBLE);
                    webView.reload();
                }
            }
        });
        errorView.addView(retryBtn);

        root.addView(errorView, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.MATCH_PARENT, 1f));

        // ---- Resize handle (bottom bar, 6.1.17: visible grip) ----
        // The whole bottom bar resizes the window — the centered grip
        // shows where to grab it (the old tiny corner mark was easy
        // to miss).
        TextView resize = new TextView(ctx);
        resize.setText("\u2014\u2014\u2014");
        resize.setTextColor(FAINT);
        resize.setTextSize(12);
        resize.setGravity(Gravity.CENTER);
        resize.setBackgroundColor(WHITE);
        resize.setPadding(0, 0, 0, dp(2));
        resize.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(28)));
        resize.setOnTouchListener(new View.OnTouchListener() {
            private int startW, startH;
            private float startTouchX, startTouchY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startW = params.width;
                        startH = params.height;
                        startTouchX = e.getRawX();
                        startTouchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int nw = startW + (int) (e.getRawX() - startTouchX);
                        int nh = startH + (int) (e.getRawY() - startTouchY);
                        params.width = Math.max(dp(MIN_W_DP),
                                Math.min(nw, screenW));
                        params.height = Math.max(dp(MIN_H_DP),
                                Math.min(nh, screenH));
                        safeUpdate(root, params);
                        return true;
                    case MotionEvent.ACTION_UP:
                        saveState();
                        return true;
                    default:
                        return false;
                }
            }
        });
        root.addView(resize);

        try {
            wm.addView(root, params);
            added = true;
        } catch (Exception e) {
            added = false;
        }
    }

    /** 6.1.6 — make the page scroll and pinch freely (same fix as
     *  MainActivity.unclampPageScroll): some Facebook pages lock
     *  the document scroll with overflow:hidden and fixed heights.
     *  6.1.17: the old version ran the fix twice after load — but
     *  desktop pages (React apps) re-render and re-lock the scroll
     *  afterwards, so a swipe down did nothing and the settings at
     *  the bottom stayed unreachable. Now a MutationObserver
     *  re-applies the fix (debounced) on every DOM change, so the
     *  page keeps scrolling freely. Never touches forms, never
     *  fills or clicks. */
    private void unclampPageScroll() {
        if (webView == null) return;
        final String js = "(function(){try{"
                + "function setSt(el,p,v){if(el.style[p]!==v)el.style[p]=v;}"
                + "function unclamp(){"
                + "var d=document.documentElement,b=document.body;"
                + "if(d){setSt(d,'height','auto');setSt(d,'overflow','visible');}"
                + "if(b){setSt(b,'height','auto');setSt(b,'overflow','visible');}"
                + "var els=document.querySelectorAll('div');"
                + "for(var i=0;i<els.length;i++){var el=els[i];"
                + "var cs=window.getComputedStyle(el);"
                + "if(el.scrollHeight>el.clientHeight+20"
                + "&&(cs.overflowY==='hidden'||cs.overflow==='hidden')){"
                + "setSt(el,'overflowY','visible');setSt(el,'maxHeight','none');}}"
                + "}"
                + "unclamp();"
                + "if(window.__takerUnclampObs)window.__takerUnclampObs.disconnect();"
                + "var t=null;"
                + "function sched(){if(t)return;"
                + "t=setTimeout(function(){t=null;unclamp();},400);}"
                + "window.__takerUnclampObs=new MutationObserver(function(){sched();});"
                + "window.__takerUnclampObs.observe(document.documentElement,"
                + "{childList:true,subtree:true,attributes:true,"
                + "attributeFilter:['style','class']});"
                + "}catch(e){}})();";
        webView.postDelayed(new Runnable() {
            @Override public void run() {
                try { webView.evaluateJavascript(js, null); } catch (Exception ignored) {}
            }
        }, 300);
    }

    /** One small narrow tool button for the in-window toolbar:
     *  small real icon beside the short name (6.1.4). */
    private Button toolBtn(String label, String iconKind,
                           View.OnClickListener onClick) {
        Button b = UiKit.pillButton(ctx, label, Theme.chipOff(ctx), INK);
        b.setBackground(UiKit.flatBg(ctx));
        b.setTextSize(10);
        b.setPadding(dp(6), dp(4), dp(6), dp(4));
        UiKit.setIcon(b, ctx, iconKind, INK, 11);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(4), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(onClick);
        return b;
    }

    private void reloadWindow() {
        if (webView == null) return;
        webView.reload();
    }

    /** 6.1.17 — one drag handler for the header AND the tools row
     *  (more places to grab = more flexibility). Drag moves the
     *  window; a quick double-tap on it toggles maximize (full
     *  screen) and back — the professional window behaviour he
     *  asked for. A real drag never counts as a tap. */
    private View.OnTouchListener dragListener() {
        return new View.OnTouchListener() {
            private int startX, startY;
            private float startTouchX, startTouchY;
            private boolean moved;
            private long lastTapMs;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x;
                        startY = params.y;
                        startTouchX = e.getRawX();
                        startTouchY = e.getRawY();
                        moved = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - startTouchX);
                        int dy = (int) (e.getRawY() - startTouchY);
                        if (Math.abs(dx) > dp(10)
                                || Math.abs(dy) > dp(10)) moved = true;
                        params.x = startX + dx;
                        params.y = startY + dy;
                        safeUpdate(root, params);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (!moved) {
                            long now = System.currentTimeMillis();
                            if (now - lastTapMs < 350) {
                                lastTapMs = 0;
                                toggleMaximize();
                            } else {
                                lastTapMs = now;
                            }
                        } else {
                            saveState();
                        }
                        return true;
                    default:
                        return false;
                }
            }
        };
    }

    /** 6.1.17: double-tap the header (or tools row) to go full
     *  screen, double-tap again to come back to the saved size. */
    private void toggleMaximize() {
        if (root == null) return;
        if (!maximized) {
            normX = params.x; normY = params.y;
            normW = params.width; normH = params.height;
            params.x = 0; params.y = 0;
            params.width = screenW; params.height = screenH;
            maximized = true;
        } else {
            params.x = normX; params.y = normY;
            params.width = normW; params.height = normH;
            maximized = false;
        }
        safeUpdate(root, params);
        prefs().edit().putBoolean(key + "_max", maximized).apply();
    }

    /** 6.1.18: after logout Facebook sometimes lands on the
     *  "content not available" page instead of the login page
     *  (the logout redirect keeps the old page URL, which needs a
     *  login to view). When the page shows that error AND there is
     *  no logged-in session, send him to the real login page
     *  instead of leaving a dead page. Only for Facebook, never
     *  while logged in (a deleted post shows the same text). */
    private void redirectDeadPageToLogin(final WebView view,
            final String url) {
        if (!"Facebook".equals(title) || view == null || url == null) return;
        String lu = url.toLowerCase(java.util.Locale.US);
        if (lu.contains("/login") || lu.contains("logout.php")) return;
        try {
            String ck = android.webkit.CookieManager.getInstance()
                    .getCookie(url);
            if (ck != null && ck.contains("c_user=")) return;
        } catch (Exception ignored) {}
        view.evaluateJavascript(
                "(function(){var t=(document.body&&document.body.innerText)||'';"
                + "return (t.indexOf('هذا المحتوى غير متوفر')>=0"
                + "||t.indexOf(\"This content isn't available\")>=0"
                + "||t.indexOf('This content is not available')>=0)"
                + "?1:0;})();",
                new android.webkit.ValueCallback<String>() {
                    @Override public void onReceiveValue(String v) {
                        try {
                            if (v != null && v.trim().equals("1")) {
                                view.loadUrl(desktopOn
                                        ? "https://www.facebook.com/login/"
                                        : "https://m.facebook.com/login/");
                            }
                        } catch (Exception ignored) {}
                    }
                });
    }

    private void toggleDesktop() {
        desktopOn = !desktopOn;
        prefs().edit().putBoolean(key + "_desktop", desktopOn).apply();
        if (webView != null) {
            WebSettings s = webView.getSettings();
            s.setUserAgentString(desktopOn ? DESKTOP_UA : defaultUa);
            // 6.1.17: a desktop page is wider than the window —
            // render it at full width and zoom out to fit, so it
            // scrolls freely instead of sticking. Wide viewport
            // stays on in mobile mode too (see the init above).
            s.setUseWideViewPort(true);
            s.setLoadWithOverviewMode(true);
            String cur = null;
            try { cur = webView.getUrl(); } catch (Exception ignored) {}
            if (cur == null || cur.length() == 0) cur = url;
            // 6.1.17: LOAD the desktop version — a bare reload()
            // re-requests the mobile URL with a desktop UA, and
            // Facebook/Gmail answer with an "invalid link" page.
            webView.loadUrl(desktopUrlFor(cur, desktopOn));
        }
        paintDesktopBtn();
    }

    /** 6.1.17: rewrite the known mobile hosts to their desktop form
     *  (and back) when desktop mode toggles. Other sites keep their
     *  current URL — only the UA changes for them. */
    private String desktopUrlFor(String u, boolean desktop) {
        if (u == null || u.length() == 0) return url;
        try {
            if (desktop) {
                if (u.contains("://m.facebook.com")) {
                    return u.replace("://m.facebook.com",
                            "://www.facebook.com");
                }
                if (u.contains("mail.google.com/mail/mu/mp/")) {
                    return "https://mail.google.com/mail/u/0/#inbox";
                }
                return u;
            } else {
                if (u.contains("://www.facebook.com")) {
                    return u.replace("://www.facebook.com",
                            "://m.facebook.com");
                }
                if (u.contains("mail.google.com/mail/u/")) {
                    return "https://mail.google.com/mail/mu/mp/11/";
                }
                return u;
            }
        } catch (Exception ignored) {
            return u;
        }
    }

    private void paintDesktopBtn() {
        if (desktopBtn == null) return;
        // 6.1.4: the label stays the short name "PC" — the state
        // shows only in the button colour (blue = on).
        desktopBtn.setText("PC");
        desktopBtn.setBackground(desktopOn
                ? UiKit.pillBg(ctx, UiKit.BLUE)
                : UiKit.pillBg(ctx, Theme.chipOff(ctx)));
        desktopBtn.setTextColor(desktopOn ? 0xFFFFFFFF : INK);
        UiKit.setIcon(desktopBtn, ctx, "monitor",
                desktopOn ? 0xFFFFFFFF : INK, 11);
    }

    /** Raw cookie header for m.facebook.com, or "" when not logged in. */
    private String fbCookies() {
        try {
            String c = CookieManager.getInstance().getCookie(FB_URL);
            return c == null ? "" : c;
        } catch (Exception e) {
            return "";
        }
    }

    /** 6.1.4: the Facebook session saves ITSELF — there is no Save
     *  button anymore. Whenever a Facebook page finishes loading and
     *  the user is logged in (c_user cookie present), the cookie set
     *  is stored under "Facebook <uid>" (same store as Facebook
     *  Tools, so it shows up there for restore). It is saved only
     *  when the cookies actually changed since the last auto-save,
     *  so the list never fills with duplicates. Silent — no toast
     *  on every page load. */
    private void autoSaveFbCookies() {
        String c = fbCookies();
        if (c.length() == 0) return;
        String uid = null;
        for (String part : c.split(";")) {
            String p = part.trim();
            if (p.startsWith("c_user=")) {
                uid = p.substring("c_user=".length()).trim();
                break;
            }
        }
        if (uid == null || uid.length() == 0) return; // not logged in
        SharedPreferences p = ctx.getSharedPreferences(
                TOOLS_PREFS, Context.MODE_PRIVATE);
        String last = p.getString("auto_cookie_last", "");
        boolean cookiesChanged = !c.equals(last);
        if (cookiesChanged) {
            p.edit().putString("cookie_Facebook " + uid, c)
                    .putString("auto_cookie_last", c).apply();
            // 6.1.23 (6): ALSO save the session as a file in
            // Downloads (one file per account) — silent, background.
            SessionFile.exportSessionAsync(ctx,
                    p.getString("name_Facebook " + uid, ""), uid, c);
        }
        // 6.1.17: save the account NAME with the session (his order
        // ~09:57 CAT) — capture it when the cookies changed, or when
        // no name is stored yet for this uid (backfill for sessions
        // saved before this feature, which only showed a bare number).
        String savedName = p.getString("name_Facebook " + uid, "");
        if (cookiesChanged || savedName.length() == 0) {
            captureFbAccountName(uid);
        }
    }

    /** 6.1.17: read the logged-in account's display name from the
     *  Facebook page (profile picture alt / profile link text) and
     *  store it under "name_Facebook <uid>", so Facebook Tools shows
     *  the NAME instead of a bare number. Runs on the UI thread;
     *  never blocks the cookie save — the cookies are stored first
     *  and the name follows when the page answers. */
    private void captureFbAccountName(final String uid) {
        if (webView == null) return;
        final String js = "(function(){try{"
                + "var name='';"
                + "var a=document.querySelector('a[href*=\"profile.php\"] img');"
                + "if(a&&a.alt)name=a.alt.trim();"
                + "if(!name){var as=document.querySelectorAll('a[href*=\"profile.php\"]');"
                + "for(var i=0;i<as.length;i++){var t=(as[i].textContent||'').trim();"
                + "if(t&&t.length<60){name=t;break;}}}"
                + "return name;}catch(e){return '';}})();";
        try {
            webView.evaluateJavascript(js,
                    new android.webkit.ValueCallback<String>() {
                @Override public void onReceiveValue(String value) {
                    String n = unquoteJs(value);
                    if (n == null) n = "";
                    n = n.trim();
                    if (n.length() == 0 || n.length() > 60) return;
                    try {
                        ctx.getSharedPreferences(TOOLS_PREFS,
                                Context.MODE_PRIVATE)
                                .edit().putString("name_Facebook " + uid, n)
                                .apply();
                        // 6.1.23 (6): re-export the session file now
                        // the account name is known, so the file name
                        // identifies the account (one file per UID).
                        SharedPreferences sp =
                                ctx.getSharedPreferences(TOOLS_PREFS,
                                        Context.MODE_PRIVATE);
                        String cc = sp.getString(
                                "cookie_Facebook " + uid, "");
                        if (cc.length() > 0) {
                            SessionFile.exportSessionAsync(ctx, n, uid, cc);
                        }
                    } catch (Exception ignored) {}
                }
            });
        } catch (Exception ignored) {}
    }

    /** Unquote a JS string as returned by evaluateJavascript (a
     *  JSON-encoded string, quotes included). */
    private String unquoteJs(String value) {
        if (value == null || "null".equals(value)) return "";
        if (value.length() >= 2 && value.startsWith("\"")
                && value.endsWith("\"")) {
            String s = value.substring(1, value.length() - 1);
            StringBuilder out = new StringBuilder();
            for (int i = 0; i < s.length(); i++) {
                char c = s.charAt(i);
                if (c == '\\' && i + 1 < s.length()) {
                    char n = s.charAt(++i);
                    if (n == 'n') out.append('\n');
                    else if (n == 'r') out.append('\r');
                    else if (n == 't') out.append('\t');
                    else if (n == 'u' && i + 4 < s.length()) {
                        try {
                            out.append((char) Integer.parseInt(
                                    s.substring(i + 1, i + 5), 16));
                            i += 4;
                        } catch (Exception ignored) {
                            out.append('u');
                        }
                    } else out.append(n);
                } else out.append(c);
            }
            return out.toString();
        }
        return value;
    }

    /** 6.1.4: when Facebook asks for a 2FA code (checkpoint / two
     *  factor page), generate the TOTP code from the saved secret
     *  and copy it to the clipboard automatically — he pastes it
     *  himself. The code is NEVER typed into the page: no JavaScript
     *  is ever injected into a login page. At most once per 30s step,
     *  and only when a secret is actually saved. */
    private void autoTotpIfChallenge(String url) {
        String low = url.toLowerCase(Locale.US);
        if (!low.contains("checkpoint")
                && !low.contains("two_factor")
                && !low.contains("twofactor")) {
            return;
        }
        String[] totp = savedTotpSecret();
        if (totp == null) {
            UiKit.toastLong(ctx, Lang.t(
                    "No saved 2FA secret — save one in Authenticator first"));
            return;
        }
        long now = System.currentTimeMillis();
        String code = Totp.code(totp[1], now);
        if (code.length() == 0) return;
        if (code.equals(lastAutoTotpCode)
                && now - lastAutoTotpMs < 30000) {
            return; // same step already copied
        }
        lastAutoTotpMs = now;
        lastAutoTotpCode = code;
        UiKit.copyText(ctx, code,
                Lang.t("TOTP code copied — paste it yourself"));
    }

    /** Saved 2FA secret, preferring one labelled Facebook (same
     *  store TotpActivity uses: "taker_tools_web", "totp_<label>"). */
    private String[] savedTotpSecret() {
        SharedPreferences p = ctx.getSharedPreferences(
                TOOLS_PREFS, Context.MODE_PRIVATE);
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
        for (String l : labels) {
            if (l.toLowerCase(Locale.US).contains("facebook")) {
                label = l;
                break;
            }
        }
        Object v = all.get("totp_" + label);
        String secret = v == null ? "" : String.valueOf(v);
        if (secret.length() == 0) return null;
        return new String[]{label, secret};
    }

    private void readFbCookies() {
        String c = fbCookies();
        if (c.length() == 0) {
            UiKit.toastLong(ctx, Lang.t("No Facebook cookies — log in to Facebook first"));
            return;
        }
        UiKit.copyText(ctx, c, Lang.tf("Cookies copied (%d chars)", c.length()));
    }

    /** Parse the c_user cookie value (= the Facebook user id). */
    private void copyFbUid() {
        String c = fbCookies();
        if (c.length() == 0) {
            UiKit.toastLong(ctx, Lang.t("Log in to Facebook first"));
            return;
        }
        for (String part : c.split(";")) {
            String p = part.trim();
            if (p.startsWith("c_user=")) {
                String uid = p.substring("c_user=".length()).trim();
                if (uid.length() > 0) {
                    UiKit.copyText(ctx, uid, Lang.t("UID copied: ") + uid);
                    return;
                }
            }
        }
        UiKit.toastLong(ctx, Lang.t("Log in to Facebook first"));
    }

    private void openWaTools() {
        try {
            Intent i = new Intent(ctx, WhatsAppActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            UiKit.toast(ctx, Lang.t("Could not open WhatsApp Tools"));
        }
    }

    private void openTotp() {
        try {
            Intent i = new Intent(ctx, TotpActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            ctx.startActivity(i);
        } catch (Exception e) {
            UiKit.toast(ctx, Lang.t("Could not open Authenticator"));
        }
    }

    /** First load: the real URL for this window. */
    private void loadStart() {
        webView.loadUrl(startUrl);
    }

    /** Park the bubble at the nearest screen edge (left or right).
     *  The bubble must never rest in the middle of the screen over the
     *  app's main controls. y is kept (clamped), x snaps to an edge. */
    private void snapBubbleToEdge() {
        if (bubbleParams == null) return;
        int size = dp(48);
        int cx = bubbleParams.x + size / 2;
        bubbleParams.x = (cx < screenW / 2) ? 0 : screenW - size;
        bubbleParams.y = Math.max(0, Math.min(bubbleParams.y, screenH - size));
    }

    /** Shrink to a small floating bubble; tap the bubble to restore. */
    public void minimize() {
        if (!added) return;
        saveState();
        removeWindow();
        if (bubbleShown) return;

        SharedPreferences p = prefs();
        int bx = p.getInt(key + "_bx", Math.max(0, params.x));
        int by = p.getInt(key + "_by", Math.max(0, params.y));

        // Small compact bubble (48dp): the service's REAL brand icon.
        bubbleParams = new WindowManager.LayoutParams(
                dp(48), dp(48), overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = Math.max(0, Math.min(bx, screenW - dp(48)));
        bubbleParams.y = Math.max(0, Math.min(by, screenH - dp(48)));
        // 6.1.0: park at the nearest screen edge on minimize - never
        // in the middle of the screen over the main buttons.
        snapBubbleToEdge();

        ImageView b = new ImageView(ctx);
        String iconName = bubbleIconName(title);
        int iconRes = 0;
        if (iconName != null) {
            iconRes = ctx.getResources().getIdentifier(
                    iconName, "drawable", ctx.getPackageName());
        }
        if (iconRes != 0) {
            b.setImageResource(iconRes);
        } else {
            // No brand PNG for this window (Temp Mail): white circle
            // with the drawn mail glyph — never a blank bubble.
            GradientDrawable bg = new GradientDrawable();
            bg.setShape(GradientDrawable.OVAL);
            bg.setColor(WHITE);
            bg.setStroke(dp(1), BORDER);
            b.setBackground(bg);
            b.setImageDrawable(Icons.drawable(ctx, "mail", ACCENT, 26));
        }
        b.setScaleType(ImageView.ScaleType.FIT_CENTER);

        final int[] down = new int[2];
        final float[] downTouch = new float[2];
        final boolean[] moved = new boolean[1];
        b.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        down[0] = bubbleParams.x;
                        down[1] = bubbleParams.y;
                        downTouch[0] = e.getRawX();
                        downTouch[1] = e.getRawY();
                        moved[0] = false;
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        int dx = (int) (e.getRawX() - downTouch[0]);
                        int dy = (int) (e.getRawY() - downTouch[1]);
                        if (Math.abs(dx) > dp(8) || Math.abs(dy) > dp(8)) {
                            moved[0] = true;
                        }
                        bubbleParams.x = down[0] + dx;
                        bubbleParams.y = down[1] + dy;
                        safeUpdate(bubble, bubbleParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        if (moved[0]) {
                            // Park at the nearest edge on release -
                            // the bubble never rests mid-screen.
                            snapBubbleToEdge();
                            safeUpdate(bubble, bubbleParams);
                        }
                        saveState();
                        if (!moved[0]) restore();
                        return true;
                    default:
                        return false;
                }
            }
        });

        bubble = b;
        try {
            wm.addView(bubble, bubbleParams);
            bubbleShown = true;
            saveState();
        } catch (Exception e) {
            bubbleShown = false;
        }
    }

    /** Restore the window from the bubble (same position, size and page). */
    public void restore() {
        removeBubble();
        show();
    }

    /** Close the window (and its bubble) for good. State is saved first,
     *  so reopening the service returns to where he stopped. */
    public void close() {
        saveState();
        removeBubble();
        hideFullscreen();
        removeWindow();
        if (webView != null) {
            try { webView.stopLoading(); } catch (Exception ignored) {}
            try { webView.destroy(); } catch (Exception ignored) {}
            webView = null;
        }
        root = null;
        if (listener != null) listener.onClosed(this);
    }

    /** Show the error view instead of the WebView after a load failure. */
    private void showError() {
        if (loadingView != null) {
            loadingView.setVisibility(View.GONE);
        }
        if (webView != null) {
            webView.setVisibility(View.GONE);
        }
        if (errorView != null) {
            errorView.setVisibility(View.VISIBLE);
        }
    }

    private void removeWindow() {
        if (added && root != null) {
            try { wm.removeView(root); } catch (Exception ignored) {}
            added = false;
        }
    }

    private void removeBubble() {
        if (bubbleShown && bubble != null) {
            try { wm.removeView(bubble); } catch (Exception ignored) {}
            bubbleShown = false;
            bubble = null;
        }
    }

    private void safeUpdate(View v, WindowManager.LayoutParams p) {
        try { wm.updateViewLayout(v, p); } catch (Exception ignored) {}
    }

    // ---- Fullscreen video (e.g. YouTube fullscreen button) ----
    private void showFullscreen(View view, WebChromeClient.CustomViewCallback cb) {
        if (fullscreenView != null) return;
        fullscreenParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.MATCH_PARENT,
                WindowManager.LayoutParams.MATCH_PARENT, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                PixelFormat.TRANSLUCENT);
        fullscreenParams.gravity = Gravity.TOP | Gravity.START;
        FrameLayout holder = new FrameLayout(ctx);
        holder.setBackgroundColor(0xFF000000);
        holder.addView(view, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT));
        fullscreenView = holder;
        fullscreenCallback = cb;
        try { wm.addView(holder, fullscreenParams); } catch (Exception e) {
            fullscreenView = null;
            fullscreenCallback = null;
        }
    }

    private void hideFullscreen() {
        if (fullscreenView != null) {
            try { wm.removeView(fullscreenView); } catch (Exception ignored) {}
            fullscreenView = null;
        }
        if (fullscreenCallback != null) {
            try { fullscreenCallback.onCustomViewHidden(); } catch (Exception ignored) {}
            fullscreenCallback = null;
        }
    }
}
