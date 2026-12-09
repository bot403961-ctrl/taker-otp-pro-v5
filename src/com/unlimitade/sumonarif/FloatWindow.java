package com.unlimitade.sumonarif;

import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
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

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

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
    public static final String TEMPMAIL_LIST_URL = "taker://tempmail";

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
    private boolean showingList = false;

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
        INK = dark ? Theme.DARK_INK : 0xFF111827;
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
        if ("TikTok".equals(title)) return "تيك توك";
        return null;
    }

    /** Real brand icon for the minimize bubble — never a letter. */
    private static String bubbleIconName(String title) {
        if ("Facebook".equals(title)) return "ic_float_facebook";
        if ("WhatsApp".equals(title)) return "ic_float_whatsapp";
        if ("Instagram".equals(title)) return "ic_float_instagram";
        if ("Gmail".equals(title)) return "ic_float_gmail";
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
            e.putInt(key + "_x", params.x);
            e.putInt(key + "_y", params.y);
            e.putInt(key + "_w", params.width);
            e.putInt(key + "_h", params.height);
        }
        if (bubbleParams != null) {
            e.putInt(key + "_bx", bubbleParams.x);
            e.putInt(key + "_by", bubbleParams.y);
        }
        String cur = null;
        if (showingList) {
            // The list page is local, not a URL — reopening must
            // show the list again, never a data: URL.
            cur = TEMPMAIL_LIST_URL;
        } else if (webView != null && webView.getUrl() != null) {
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
        titleView.setTextSize(15);
        titleView.setTypeface(Typeface.DEFAULT_BOLD);
        titleView.setSingleLine(true);
        LinearLayout.LayoutParams titleLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        titleView.setLayoutParams(titleLp);
        header.addView(titleView);

        // Temp Mail window: a small "Sites" button back to the
        // services list, so he is never stuck on one site.
        if ("Temp Mail".equals(title)) {
            Button sitesBtn = new Button(ctx);
            sitesBtn.setText(Lang.t("Sites"));
            sitesBtn.setTextSize(12);
            sitesBtn.setTextColor(MUTED);
            sitesBtn.setBackgroundColor(0x00000000);
            sitesBtn.setMinWidth(0);
            sitesBtn.setMinimumWidth(0);
            sitesBtn.setCompoundDrawables(
                    Icons.drawable(ctx, "list", MUTED, 12),
                    null, null, null);
            sitesBtn.setCompoundDrawablePadding(dp(4));
            sitesBtn.setPadding(dp(6), 0, dp(6), 0);
            sitesBtn.setLayoutParams(new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, dp(44)));
            sitesBtn.setOnClickListener(new View.OnClickListener() {
                @Override public void onClick(View v) { showSiteList(); }
            });
            header.addView(sitesBtn);
        }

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

        header.setOnTouchListener(new View.OnTouchListener() {
            private int startX, startY;
            private float startTouchX, startTouchY;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getAction()) {
                    case MotionEvent.ACTION_DOWN:
                        startX = params.x;
                        startY = params.y;
                        startTouchX = e.getRawX();
                        startTouchY = e.getRawY();
                        return true;
                    case MotionEvent.ACTION_MOVE:
                        params.x = startX + (int) (e.getRawX() - startTouchX);
                        params.y = startY + (int) (e.getRawY() - startTouchY);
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
        root.addView(header);

        // ---- Tools toolbar (6.1.1): small real buttons for what this
        // service needs, inside the window itself. Swipeable when the
        // window is narrow. Facebook: cookies / UID / device / desktop
        // / TOTP. Gmail, Instagram, TikTok, WhatsApp: reload + desktop
        // mode. Temp Mail: reload. ----
        // ---- Tools toolbar (6.1.1): small real buttons for what this
        // service needs, inside the window itself. Wrapping grid (2 per
        // row) — never a scroll strip cut off at the window edge.
        // Facebook: cookies / UID / device / desktop / TOTP. Gmail,
        // Instagram, TikTok, WhatsApp: reload + desktop mode.
        // Temp Mail: reload. ----
        // 6.1.3: WhatsApp Web shows its link/QR page only to a
        // desktop browser — a mobile UA gets the "download the app"
        // page instead. So WhatsApp starts in desktop mode (the user
        // can still switch it off with the Desktop Mode button).
        desktopOn = prefs().getBoolean(key + "_desktop",
                "WhatsApp".equals(title));
        java.util.ArrayList<Button> toolBtns =
                new java.util.ArrayList<Button>();
        if ("Facebook".equals(title)) {
            toolBtns.add(toolBtn(Lang.t("Save Cookies"), "cookie",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { saveFbCookies(); }
                    }));
            toolBtns.add(toolBtn(Lang.t("Read Cookies"), "eye",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { readFbCookies(); }
                    }));
            toolBtns.add(toolBtn(Lang.t("Copy UID"), "link",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { copyFbUid(); }
                    }));
            toolBtns.add(toolBtn(Lang.t("Copy Device Info"), "info",
                    new View.OnClickListener() {
                        @Override public void onClick(View v) { copyDeviceInfo(); }
                    }));
            desktopBtn = toolBtn(Lang.t("Desktop Mode"), "globe",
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
            desktopBtn = toolBtn(Lang.t("Desktop Mode"), "globe",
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
        LinearLayout toolsGrid = new LinearLayout(ctx);
        toolsGrid.setOrientation(LinearLayout.VERTICAL);
        toolsGrid.setBackgroundColor(HEADER_BG);
        toolsGrid.setPadding(dp(8), dp(3), dp(8), dp(3));
        for (int i = 0; i < toolBtns.size(); i += 2) {
            LinearLayout tr = new LinearLayout(ctx);
            tr.setOrientation(LinearLayout.HORIZONTAL);
            tr.setGravity(Gravity.CENTER_VERTICAL);
            tr.setPadding(0, 0, 0, dp(3));
            for (int j = i; j < Math.min(i + 2, toolBtns.size()); j++) {
                Button tb = toolBtns.get(j);
                LinearLayout.LayoutParams tlp =
                        new LinearLayout.LayoutParams(
                                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
                tlp.setMargins(0, 0, dp(4), 0);
                tb.setLayoutParams(tlp);
                tr.addView(tb);
            }
            toolsGrid.addView(tr);
        }
        root.addView(toolsGrid);

        // ---- Loading indicator: visible while the page loads, so the
        // window is never a silent white box. ----
        loadingView = new TextView(ctx);
        loadingView.setText(Lang.t("Loading..."));
        loadingView.setTextColor(MUTED);
        loadingView.setTextSize(13);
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
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(false);
        s.setMediaPlaybackRequiresUserGesture(false);
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, String u) {
                view.loadUrl(u);
                return true;
            }

            @Override
            public void onPageStarted(WebView view, String u, Bitmap favicon) {
                super.onPageStarted(view, u, favicon);
                scrollRestored = false;
                // The list page is local (data:/about:blank) — any
                // other URL is a real site opened from the list.
                showingList = (u == null || u.startsWith("data:")
                        || "about:blank".equals(u)
                        || TEMPMAIL_LIST_URL.equals(u));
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
            }

            // API < 23: main-frame errors only.
            @Override
            public void onReceivedError(WebView view, int errorCode,
                                        String description, String failingUrl) {
                showError();
            }

            // API >= 23: only the main frame matters; sub-resource
            // errors must not blank the page.
            @Override
            public void onReceivedError(WebView view,
                                        WebResourceRequest request,
                                        WebResourceError error) {
                if (request != null && request.isForMainFrame()) {
                    showError();
                }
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
        retryBtn.setTextSize(15);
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

        // ---- Resize handle (bottom-right corner) ----
        TextView resize = new TextView(ctx);
        resize.setText("\u25E2");
        resize.setTextColor(FAINT);
        resize.setTextSize(14);
        resize.setGravity(Gravity.END | Gravity.BOTTOM);
        resize.setBackgroundColor(WHITE);
        resize.setPadding(0, 0, dp(6), dp(2));
        resize.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(24)));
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

    /** One small compact tool button for the in-window toolbar. */
    private Button toolBtn(String label, String iconKind,
                           View.OnClickListener onClick) {
        Button b = UiKit.pillButton(ctx, label, Theme.chipOff(ctx), INK);
        UiKit.setIcon(b, ctx, iconKind, INK, 12);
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
        if (showingList) showSiteList();
        else webView.reload();
    }

    private void toggleDesktop() {
        desktopOn = !desktopOn;
        prefs().edit().putBoolean(key + "_desktop", desktopOn).apply();
        if (webView != null) {
            webView.getSettings().setUserAgentString(
                    desktopOn ? DESKTOP_UA : defaultUa);
            webView.reload();
        }
        paintDesktopBtn();
    }

    private void paintDesktopBtn() {
        if (desktopBtn == null) return;
        desktopBtn.setText(desktopOn ? Lang.t("Desktop Mode: ON") : Lang.t("Desktop Mode: OFF"));
        desktopBtn.setBackground(desktopOn
                ? UiKit.pillBg(ctx, UiKit.BLUE)
                : UiKit.pillBg(ctx, Theme.chipOff(ctx)));
        desktopBtn.setTextColor(desktopOn ? 0xFFFFFFFF : INK);
        UiKit.setIcon(desktopBtn, ctx, "globe",
                desktopOn ? 0xFFFFFFFF : INK, 12);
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

    /** Save this window's Facebook cookies under an auto name
     *  (same store as Facebook Tools, so the set shows up there). */
    private void saveFbCookies() {
        String c = fbCookies();
        if (c.length() == 0) {
            UiKit.toastLong(ctx, Lang.t("No Facebook cookies — log in to Facebook first"));
            return;
        }
        String name = "Facebook " + new SimpleDateFormat(
                "yyyy-MM-dd HH:mm", Locale.US).format(new Date());
        ctx.getSharedPreferences(TOOLS_PREFS, Context.MODE_PRIVATE)
                .edit().putString("cookie_" + name, c).apply();
        UiKit.toast(ctx, Lang.t("Cookie set saved: ") + name);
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

    private void copyDeviceInfo() {
        String info = Lang.t("Model: ") + Build.MODEL
                + "\n" + Lang.t("Manufacturer: ") + Build.MANUFACTURER
                + "\n" + Lang.t("Android: ") + Build.VERSION.RELEASE
                + Lang.t(" (SDK ") + Build.VERSION.SDK_INT + ")"
                + "\n" + Lang.t("Device: ") + Build.DEVICE
                + "\n" + Lang.t("Brand: ") + Build.BRAND;
        UiKit.copyText(ctx, info, Lang.t("Device info copied"));
    }

    /** Anti-ban tools window (6.1.3): proxy + live IP + ban warning. */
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

    /** First load: the mail-services list for the Temp Mail window,
     *  the real URL for every other window. */
    private void loadStart() {
        if (TEMPMAIL_LIST_URL.equals(startUrl)) {
            showSiteList();
        } else {
            webView.loadUrl(startUrl);
        }
    }

    /** Compact list of the temp-mail services (feature 36): tap one
     *  to open that real site in this same window and read its codes. */
    private void showSiteList() {
        showingList = true;
        webView.loadDataWithBaseURL(null, buildTempMailListHtml(),
                "text/html", "UTF-8", null);
    }

    private static String buildTempMailListHtml() {
        StringBuilder h = new StringBuilder();
        h.append("<html><head><meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">");
        h.append("<style>body{margin:0;font-family:sans-serif;background:#fff;color:#111827;}");
        h.append("h1{font-size:13px;margin:0;padding:10px 12px 4px;color:#6B7280;}");
        h.append("a{display:block;padding:9px 12px;border-bottom:1px solid #E5E7EB;color:#2563EB;text-decoration:none;font-size:14px;}");
        h.append("a span.dot{display:inline-block;width:7px;height:7px;border-radius:50%;background:#2563EB;margin-right:8px;}");
        h.append("p{font-size:11px;color:#6B7280;padding:8px 12px;}</style></head><body>");
        h.append("<h1>").append(Lang.t("Temp Mail — pick a site")).append("</h1>");
        for (int i = 0; i < TempMailActivity.SITES.length; i++) {
            String name = TempMailActivity.SITES[i][0];
            String url = TempMailActivity.SITES[i][1];
            h.append("<a href=\"").append(url).append("\"><span class=\"dot\"></span>")
                    .append(escapeHtml(name)).append("</a>");
        }
        h.append("<p>").append(Lang.t("Tap a site to open it in this window and read its codes. "))
                .append(Lang.t("Use the Sites button above to come back to this list."))
                .append("</p>");
        h.append("</body></html>");
        return h.toString();
    }

    private static String escapeHtml(String s) {
        if (s == null) return "";
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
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
