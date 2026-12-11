package com.unlimitade.sumonarif;

import android.app.Activity;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * TAKER OTP Pro 6.1.0 — modern single-flow app.
 *
 * ONE workflow, top to bottom, exactly like the originals work:
 *   service + range chip → "Get Number" → ONE live card
 *   (number + country + operator + status + OTP inline)
 *   → OTP arrives (poll from launch, all slots, public-feed fallback)
 *   → notification + auto-copy → paste it in the Facebook WebView.
 * Counters read the same live activity; tabs are the same slots.
 *
 * 6.1.0: the tools that were cut in 6.0 are back as REAL tools, reached
 * from the "Tools" button (hub): temp-mail, TOTP, proxy, OTP history,
 * console, FB tools, presets, settings. Every button does a real API
 * or local action — no website links, no decorative panels.
 */
public class MainActivity extends Activity {

    private static final String[] SERVICES = {"facebook", "whatsapp"};
    private static final String[] SERVICE_NAMES = {"Facebook", "WhatsApp"};
    private static final String FB_SIGNUP_URL = "https://m.facebook.com/reg";
    private static final String FB_URL = "https://m.facebook.com";
    private static final String DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0.0.0 Safari/537.36";
    private static final String MOBILE_UA = "Mozilla/5.0 (Linux; Android 13; Pixel 6) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0 Mobile Safari/537.36";
    private static final int REQ_FILE_CHOOSER = 7101;
    private static final long POLL_TICK_MS = 8000;
    private static final String OTP_CHANNEL_ID = "taker_otp_arrival";

    private static final int BLUE = 0xFF1A2448; // navy primary (launcher icon)
    private static final int BLUE_DARK = 0xFF1D4ED8;
    // 6.1.0: theme-able — Theme sets these in onCreate (dark or light).
    private static int INK = 0xFF0F172A;
    private static int GRAY = 0xFF64748B;
    private static int LINE = 0xFFE2E8F0;
    private static int BG = 0xFFF8FAFC;
    private static int CHIP_OFF = 0xFFE2E8F0;
    private static final int GREEN = 0xFF16A34A;

    private ApiClient api;
    // 6.1.3 crash fix: never shut the executor down in onDestroy, and
    // re-create it lazily if it ever dies — a task submitted to a dead
    // executor threw RejectedExecutionException and killed the app
    // (emulator run 48265230262, MainActivity$46 = getNumber()).
    private ExecutorService bgExec;
    private ExecutorService bg() {
        if (bgExec == null || bgExec.isShutdown()) {
            bgExec = Executors.newSingleThreadExecutor();
        }
        return bgExec;
    }
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    // Live number slots (max 3). Tabs ARE these slots — no empty tabs.
    private static class Slot {
        String number = "";
        String numberId = "";
        String country = "";
        String operator = "";
        String status = "";
        String otp = "";
        /** 6.1.4: the service this number was taken for ("facebook"
         *  / "whatsapp") — the number belongs to that service's
         *  account creation, it is never just a random number. "" when
         *  unknown (e.g. restored from the live list). */
        String service = "";

        boolean hasNumber() { return number.length() > 0; }
    }

    private final Slot[] slots = new Slot[]{new Slot(), new Slot(), new Slot()};
    private int activeSlot = 0;

    // OTP monitoring state.
    private boolean autoPoll = true;
    private boolean pollScheduled = false;
    private boolean pollRunning = false;
    private int pollSlotIdx = 0;

    // Group 5 (Automation Agent) - live snapshot the agent screen
    // reads. Updated at the same points the main UI updates, so it
    // is never stale by more than one render.
    private static int agentLiveNumbers = 0;
    private static boolean agentPollActive = false;
    private static String agentStrongestRange = "";
    private static long agentSnapshotMs = 0;

    public static int agentLiveNumbers() { return agentLiveNumbers; }
    public static boolean agentPollActive() { return agentPollActive; }
    public static String agentStrongestRange() { return agentStrongestRange; }
    public static long agentSnapshotMs() { return agentSnapshotMs; }

    // Live data.
    private String[] liveRanges = new String[0];
    private int[] liveHits = new int[0];
    private String strongestRange = "";
    private String strongestPrefix = "";
    private String selectedChipPrefix = "";
    private int chosenService = 0;

    // Views. 6.1.23: the separate Numbers tab is GONE — the
    // Facebook tab is the only main view, and the numbers live
    // INSIDE it (chips + Get pill + info box). The old card, tabs,
    // service chooser, ranges row and Clear All fields are deleted.
    private LinearLayout facebookView;
    private Button[] tabBtns = new Button[0];
    private int currentTab = 0;
    private boolean returnToFacebook = false;
    /** 6.1.23: fresh/used status text + color for the strip line. */
    private String freshStatusText = "";
    private int freshStatusColor = 0;
    // 6.1.19: the live-number strip inside the Facebook tab.
    private LinearLayout fbNumberStrip;
    private TextView fbStripNumber;
    private TextView fbStripOtp;
    // 6.1.20: number chips row + full info lines in the Facebook tab.
    private android.widget.HorizontalScrollView fbChipsScroll;
    private LinearLayout fbChipsRow;
    // 6.1.24: live-ranges row inside the Facebook tab (DGD-style).
    private android.widget.HorizontalScrollView fbRangesScroll;
    private LinearLayout fbRangesRow;
    private TextView fbStripMeta;
    private TextView fbStripFresh;
    private Button getNumberBtn;
    // 6.1.23: Details + Change moved into the Facebook strip.
    private Button tabDetailsBtn;
    private Button changeNumBtn;
    private LinearLayout fbStripActions;
    private WebView webView;
    // 6.1.17: renderer-crash recovery — at most one reload per 10s.
    private long lastRenderReloadMs = 0;
    private Button mainDesktopBtn;
    private ValueCallback<Uri[]> fileChooserCallback;
    private TextView overlayStateView;
    private LinearLayout overlayRow;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 6.1.22: AUTOMATIC proxy — apply his saved proxy to every
        // WebView BEFORE the first one is created (see ProxyPrefs).
        ProxyPrefs.applyToWebView(this);
        // 6.1.0: apply the saved theme before building the layout.
        BG = Theme.bg(this);
        INK = Theme.ink(this);
        GRAY = Theme.gray(this);
        LINE = Theme.line(this);
        CHIP_OFF = Theme.chipOff(this);
        setContentView(buildMainLayout());
        api = new ApiClient();
        ProxyPrefs.applyTo(api, this);
        // 6.1.4: the Agent knows the chosen service from the start
        // (default Facebook) and the moment it changes.
        AgentPrefs.setChosenService(this, SERVICES[chosenService]);
        restoreLiveNumbers();
        pickStrongestRange();
        // Group 5: daily summary, once per day on launch (toggle-gated
        // inside - does nothing unless the user turned it on).
        AutomationActivity.maybeDailySummary(this);
        // 6.1.3: in-app updater — checks once per process on launch.
        Updater.checkOnLaunch(this,
                getIntent().getStringExtra("update_manifest_url"));
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 6.1.5: re-check for updates on resume (throttled to 30 min
        // inside) — the launch check runs once per process, so an app
        // left open would otherwise never notice a new release.
        Updater.checkOnResume(this);
        refreshOverlayState();
        loadPendingCustomUrl();
        String cp = NumTools.consolePrefix(this);
        if (cp.length() > 0) {
            // 6.1.23: no ranges row any more — the prefix is used
            // directly by Get Number (strongest range otherwise).
            selectedChipPrefix = cp;
            setStatus(Lang.tf("Range selected from console: %s", cp));
        }
        // Tools opens its activity; coming back
        // always lands on the Facebook tab.
        if (returnToFacebook) {
            returnToFacebook = false;
            showTab(0);
        }
    }

    private int countLiveSlots() {
        int n = 0;
        for (int i = 0; i < 3; i++) {
            if (slots[i].hasNumber()) n++;
        }
        return n;
    }

    private boolean slotHasNumber(String num) {
        for (int i = 0; i < 3; i++) {
            if (slots[i].hasNumber() && slots[i].number.equals(num)) {
                return true;
            }
        }
        return false;
    }

    @Override
    protected void onActivityResult(int requestCode, int resultCode, Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == REQ_FILE_CHOOSER && fileChooserCallback != null) {
            Uri[] result = null;
            if (resultCode == RESULT_OK && data != null && data.getData() != null) {
                result = new Uri[]{data.getData()};
            }
            fileChooserCallback.onReceiveValue(result);
            fileChooserCallback = null;
        }
    }

    @Override
    protected void onDestroy() {
        // No shutdown here: the process dies with the app, and shutting
        // the executor down rejected later tasks from this instance
        // (RejectedExecutionException crash, see bg() above).
        super.onDestroy();
    }

    // ---------- Facebook layout (6.1.23): the Facebook tab is the
    // ONLY main view — the numbers live INSIDE it (chips + Get pill
    // + info box above the page). The separate Numbers tab is gone.

    private View buildMainLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        int pad = dp(16);
        root.setPadding(pad, dp(8), pad, dp(8));

        // 6.1.23: Facebook IS the launch view — no Numbers view to
        // hide behind it (that was the 6.1.22 cold-launch bug: the
        // numbers view showed while the bar highlighted Facebook).
        LinearLayout content = new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        facebookView = buildFacebookTab();
        content.addView(facebookView);
        root.addView(content);

        root.addView(buildTabBar());
        return root;
    }

    /** Tab 2 — Facebook ONLY: the in-app Facebook WebView with ALL its
     *  tools (header + FB Tools, cookies / UID / device / site variant /
     *  Accounts Center / desktop mode / TOTP / presets, Clear Web,
     *  Home / Back). Moved out of the old single scroll into its own tab. */
    private LinearLayout buildFacebookTab() {
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        // Facebook window (in-app) — the main working surface. The
        // floating Facebook window stays as well (its own button in
        // the Floating Windows grid on the Numbers tab) — the user
        // wants BOTH the in-app window and the floating window.
        // 6.1.4: the WebView is BIG — it takes most of the screen.
        // ALL buttons live in ONE horizontal swipeable row of small
        // buttons (same style as the ranges row and the floating
        // window): FB Tools, Read Cookies, Copy UID, Desktop Mode,
        // TOTP, Home, Back, Clear Web. No second row, no wide grid.
        // Everything else is automatic or lives in ONE place only:
        // the session saves itself (no Save Cookies button anywhere),
        // Copy Device Info is gone everywhere, Site variants and
        // Accounts Center live only in FB Tools. 6.1.19: old
        // accounts and signup presets moved INTO this window from
        // Tools — every Facebook tool is here now, and the live
        // Facebook number + code show in the strip above the page.
        android.widget.HorizontalScrollView toolsScroll =
                new android.widget.HorizontalScrollView(this);
        toolsScroll.setHorizontalScrollBarEnabled(false);
        LinearLayout toolsRow = new LinearLayout(this);
        toolsRow.setOrientation(LinearLayout.HORIZONTAL);
        toolsRow.setPadding(0, 0, 0, dp(4));
        toolsScroll.addView(toolsRow);
        col.addView(toolsScroll);
        // 6.1.4: BACKUP Fill button — press it yourself and it fills
        // your saved Signup Preset into the open signup form (never
        // OTP codes, never login forms, never clicks submit).
        // 6.1.22: Fill is FIRST in the row so he sees it without
        // swiping — it was 6th and hidden off-screen, which is why
        // he thought the button was never made.
        addSwipeCell(toolsRow, fbToolBtn(Lang.t("Fill"), "edit",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        PresetFiller.fillOnUserPress(
                                MainActivity.this, webView);
                    }
                }));
        addSwipeCell(toolsRow, fbToolBtn(Lang.t("Tools"), "gear",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(MainActivity.this,
                                FbToolsActivity.class));
                    }
                }));
        addSwipeCell(toolsRow, fbToolBtn(Lang.t("cookies"), "cookie",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { readMainFbCookies(); }
                }));
        addSwipeCell(toolsRow, fbToolBtn(Lang.t("ID"), "link",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { copyMainFbUid(); }
                }));
        mainDesktopBtn = fbToolBtn(Lang.t("PC"), "monitor",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { toggleMainDesktop(); }
                });
        addSwipeCell(toolsRow, mainDesktopBtn);
        addSwipeCell(toolsRow, fbToolBtn("TOTP", "key",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(MainActivity.this,
                                TotpActivity.class));
                    }
                }));
        // 6.1.19: ALL Facebook tools live in THIS window — old
        // accounts (saved sessions) and signup presets moved here
        // from Tools, so nothing Facebook is scattered elsewhere.
        addSwipeCell(toolsRow, fbToolBtn(Lang.get(this, "old_accounts"), "user",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(MainActivity.this,
                                AkunlamaActivity.class));
                    }
                }));
        addSwipeCell(toolsRow, fbToolBtn(Lang.t("Home"), "home",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { loadStartUrl(); }
                }));
        addSwipeCell(toolsRow, fbToolBtn(Lang.t("Back"), "back",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        if (webView != null && webView.canGoBack()) webView.goBack();
                    }
                }));
        addSwipeCell(toolsRow, fbToolBtn(Lang.get(this, "clear_web"), "broom",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { clearWebData(); }
                }));
        paintMainDesktopBtn();

        // 6.1.23: the floating-window permission row moved here
        // from the deleted Numbers tab — it only shows while the
        // permission is NOT granted (refreshOverlayState hides it).
        overlayRow = new LinearLayout(this);
        overlayRow.setOrientation(LinearLayout.VERTICAL);
        overlayRow.setGravity(Gravity.CENTER_HORIZONTAL);
        overlayRow.setPadding(0, 0, 0, dp(4));
        overlayStateView = new TextView(this);
        overlayStateView.setText(Lang.t("Floating window permission: checking"));
        overlayStateView.setTextSize(11);
        overlayStateView.setTextColor(GRAY);
        overlayStateView.setGravity(Gravity.CENTER);
        overlayStateView.setPadding(0, 0, 0, dp(4));
        Button grantBtn = makePillButton(Lang.get(this, "grant_permission"), CHIP_OFF, INK);
        UiKit.setIcon(grantBtn, this, "shield", INK, 12);
        grantBtn.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        grantBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                grantOverlay();
            }
        });
        overlayRow.addView(overlayStateView);
        overlayRow.addView(grantBtn);
        col.addView(overlayRow);

        // 6.1.20: the Facebook window works like DGDcreateFB — the
        // numbers live in THIS screen, above the page: small chips
        // for the numbers taken, a small Get Number button, and the
        // full number info (number • code • country • operator •
        // status). But the look stays TAKER Vault's own professional
        // style — small compact pills, navy, flat rows, no cards —
        // never DGD's old big-button look.
        fbChipsScroll = new android.widget.HorizontalScrollView(this);
        fbChipsScroll.setHorizontalScrollBarEnabled(false);
        fbChipsRow = new LinearLayout(this);
        fbChipsRow.setOrientation(LinearLayout.HORIZONTAL);
        fbChipsRow.setPadding(0, 0, 0, dp(4));
        fbChipsScroll.addView(fbChipsRow);
        fbChipsScroll.setVisibility(View.GONE);
        col.addView(fbChipsScroll);

        // 6.1.24: live ranges INSIDE the Facebook screen (DGD-style)
        // — one horizontal swipeable row of small chips directly
        // below the taken-number chips and above the Get Number pill.
        // No label, no separate window: each chip is one live range
        // (prefix + XXX) with its country flag; tap selects it.
        fbRangesScroll = new android.widget.HorizontalScrollView(this);
        fbRangesScroll.setHorizontalScrollBarEnabled(false);
        fbRangesRow = new LinearLayout(this);
        fbRangesRow.setOrientation(LinearLayout.HORIZONTAL);
        fbRangesRow.setPadding(0, 0, 0, dp(4));
        fbRangesScroll.addView(fbRangesRow);
        fbRangesScroll.setVisibility(View.GONE);
        col.addView(fbRangesScroll);

        LinearLayout fbGetRow = new LinearLayout(this);
        fbGetRow.setOrientation(LinearLayout.HORIZONTAL);
        fbGetRow.setGravity(Gravity.CENTER_HORIZONTAL);
        fbGetRow.setPadding(0, 0, 0, dp(4));
        Button fbGetBtn = makePillButton(Lang.get(this, "get_number"),
                BLUE, 0xFFFFFFFF);
        // 6.1.23: this IS the Get Number button now — the loading
        // state (setGetLoading) drives it, not the deleted tab's.
        getNumberBtn = fbGetBtn;
        fbGetBtn.setTextSize(10);
        fbGetBtn.setPadding(dp(6), dp(4), dp(6), dp(4));
        UiKit.setIcon(fbGetBtn, this, "phone", 0xFFFFFFFF, 12);
        fbGetBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                // This window takes Facebook numbers — switch the
                // service to Facebook first, then the normal flow.
                if (chosenService != 0) {
                    chosenService = 0;
                    selectedChipPrefix = "";
                    AgentPrefs.setChosenService(MainActivity.this,
                            SERVICES[0]);
                    pickStrongestRange();
                }
                getNumberManual();
            }
        });
        fbGetRow.addView(fbGetBtn);
        col.addView(fbGetRow);

        // The live number info — a flat DGD-style info box (plain
        // background, no icon, no shadow, never a card): labeled
        // lines — Number / Country | Operator | Status / OTP — plus
        // the fresh/used line when known. Hidden when no number
        // exists (no empty fields). Tap the number to copy it, tap
        // the code to copy it.
        fbNumberStrip = new LinearLayout(this);
        fbNumberStrip.setOrientation(LinearLayout.VERTICAL);
        fbNumberStrip.setBackgroundColor(Theme.chipOff(this));
        fbNumberStrip.setPadding(dp(8), dp(6), dp(8), dp(6));
        fbNumberStrip.setVisibility(View.GONE);
        fbStripNumber = new TextView(this);
        fbStripNumber.setTextSize(11);
        fbStripNumber.setTextColor(INK);
        fbStripNumber.setTypeface(null, android.graphics.Typeface.BOLD);
        fbStripNumber.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Slot s = fbStripSlot();
                if (s != null && s.hasNumber()) {
                    copyText("+" + s.number,
                            Lang.t("Number copied: ") + "+" + s.number);
                }
            }
        });
        fbNumberStrip.addView(fbStripNumber);
        fbStripMeta = new TextView(this);
        fbStripMeta.setTextSize(11);
        fbStripMeta.setTextColor(GRAY);
        fbStripMeta.setPadding(0, dp(2), 0, 0);
        fbNumberStrip.addView(fbStripMeta);
        fbStripOtp = new TextView(this);
        fbStripOtp.setTextSize(11);
        fbStripOtp.setTextColor(BLUE_DARK);
        fbStripOtp.setTypeface(null, android.graphics.Typeface.BOLD);
        fbStripOtp.setPadding(0, dp(2), 0, 0);
        fbStripOtp.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                Slot s = fbStripSlot();
                if (s != null && s.otp.length() > 0) {
                    copyText(s.otp, Lang.t("Code copied: ") + s.otp);
                }
            }
        });
        fbNumberStrip.addView(fbStripOtp);
        fbStripFresh = new TextView(this);
        fbStripFresh.setTextSize(10);
        fbStripFresh.setTextColor(GRAY);
        fbStripFresh.setVisibility(View.GONE);
        fbNumberStrip.addView(fbStripFresh);
        // 6.1.23: Details + Change moved here from the deleted
        // Numbers card — the only two actions on a number.
        fbStripActions = new LinearLayout(this);
        fbStripActions.setOrientation(LinearLayout.HORIZONTAL);
        fbStripActions.setGravity(Gravity.CENTER_HORIZONTAL);
        fbStripActions.setPadding(0, dp(4), 0, 0);
        tabDetailsBtn = makePillButton(Lang.t("Details"), CHIP_OFF, INK);
        UiKit.setIcon(tabDetailsBtn, this, "list", INK, 12);
        tabDetailsBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                editTabDetails();
            }
        });
        changeNumBtn = makePillButton(Lang.t("Change"), CHIP_OFF, INK);
        UiKit.setIcon(changeNumBtn, this, "swap", INK, 12);
        changeNumBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) {
                changeTabNumber();
            }
        });
        addCompact(fbStripActions, tabDetailsBtn);
        addCompact(fbStripActions, changeNumBtn);
        fbNumberStrip.addView(fbStripActions);
        col.addView(fbNumberStrip);

        webView = new WebView(this);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f);
        webView.setLayoutParams(wlp);
        webView.setMinimumHeight(dp(180));
        WebSettings ws = webView.getSettings();
        ws.setJavaScriptEnabled(true);
        ws.setDomStorageEnabled(true);
        ws.setUseWideViewPort(true);
        ws.setLoadWithOverviewMode(true);
        // 6.1.6: pinch-to-zoom — he tried to pinch the page smaller
        // and nothing happened: built-in zoom was never enabled on
        // this WebView (WebViewActivity already had it). Zoom buttons
        // stay hidden; only the pinch gesture is on.
        ws.setSupportZoom(true);
        ws.setBuiltInZoomControls(true);
        ws.setDisplayZoomControls(false);
        webView.setVerticalScrollBarEnabled(true);
        ws.setUserAgentString(webToolsPrefs().getBoolean("web_desktop_ua", false)
                ? DESKTOP_UA : SettingsActivity.resolveUa(this));
        webView.setWebViewClient(new WebViewClient() {
            // 6.1.17: same scheme guard as the floating windows —
            // intent://, fb://, tg://, mailto: links must open in
            // the app that handles them, never loadUrl() into this
            // WebView (that blanked the tab with an error page).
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

            private boolean handleOverrideUrl(WebView view, String u) {
                if (u != null && (u.startsWith("http://")
                        || u.startsWith("https://"))) {
                    view.loadUrl(u);
                    return true;
                }
                if (u == null || u.length() == 0) return true;
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(u));
                    startActivity(i);
                } catch (Exception ignored) {
                    try {
                        UiKit.toast(MainActivity.this, Lang.t(
                                "Could not open — no app handles this link"));
                    } catch (Exception ignored2) {}
                }
                return true;
            }

            // 6.1.17: Facebook is an SPA — in-page navigation never
            // fires onPageFinished, so re-apply the scroll unclamp
            // here too, or the page re-locks and swiping does nothing.
            @Override
            public void doUpdateVisitedHistory(WebView view, String u,
                                               boolean isReload) {
                super.doUpdateVisitedHistory(view, u, isReload);
                unclampPageScroll(view);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                setStatus(Lang.t("Facebook page ready — fill in the details yourself"));
                // 6.1.4: the session saves itself here too — the same
                // auto-save as the floating window (same store, same
                // dedup), so a login in this tab is saved without any
                // Save button.
                autoSaveMainFbCookies();
                // 6.1.6: unclamp the page scroll (see below).
                unclampPageScroll(view);
                // 6.1.18: after logout Facebook can land on the
                // "content not available" page instead of login.
                redirectDeadPageToLogin(view, url);
            }

            // 6.1.17: the Chromium renderer sometimes dies on a 4 GB
            // phone (OOM) — recover by reloading instead of leaving
            // a dead white tab ("the browser falls"). At most once
            // per 10s, so a page that crashes on load cannot loop.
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
            public boolean onShowFileChooser(WebView view,
                    ValueCallback<Uri[]> filePathCallback,
                    WebChromeClient.FileChooserParams params) {
                if (fileChooserCallback != null) {
                    fileChooserCallback.onReceiveValue(null);
                }
                fileChooserCallback = filePathCallback;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT);
                i.addCategory(Intent.CATEGORY_OPENABLE);
                i.setType("image/*");
                startActivityForResult(
                        Intent.createChooser(i, Lang.t("Choose a photo")), REQ_FILE_CHOOSER);
                return true;
            }
        });
        loadStartUrl();
        col.addView(webView);

        return col;
    }

    /** 6.1.6 — make the Facebook page scroll and pinch freely.
     *  Some Facebook pages (checkpoints / interstitials) lock the
     *  document scroll with overflow:hidden and fixed heights, so a
     *  swipe does nothing and the bottom of the page (its buttons)
     *  is unreachable — exactly what he reported. This unclamps the
     *  page: document + body overflow visible, height auto, and any
     *  div that hides more content than it shows is opened up.
     *  Runs twice (0.3s and 1.5s after load) because Facebook
     *  re-renders after the first paint. It never touches forms,
     *  never fills anything, never clicks anything. */
    /** 6.1.18: same dead-page-after-logout fix as the floating
     *  window — when the page shows "content not available" and
     *  there is no logged-in session, go to the real login page. */
    private void redirectDeadPageToLogin(final WebView view,
            final String url) {
        if (view == null || url == null) return;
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
                                boolean desk = webToolsPrefs().getBoolean(
                                        "web_desktop_ua", false);
                                view.loadUrl(desk
                                        ? "https://www.facebook.com/login/"
                                        : "https://m.facebook.com/login/");
                            }
                        } catch (Exception ignored) {}
                    }
                });
    }

    private void unclampPageScroll(final WebView w) {
        if (w == null) return;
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
        w.postDelayed(new Runnable() {
            @Override public void run() {
                try { w.evaluateJavascript(js, null); } catch (Exception ignored) {}
            }
        }, 300);
    }

    /** Bottom tab bar, always visible on the Facebook tab.
     *  6.1.22: TWO tabs only — Facebook (the whole app lives there
     *  now: numbers + Facebook in one screen) and Tools. The old
     *  Numbers tab is gone: its numbers live only in the Facebook
     *  tab, and its floating-windows grid moved to Tools. */
    private View buildTabBar() {
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(0, dp(8), 0, 0);
        // 6.1.9: NO Agent tab — he still saw it and wants it gone. The
        // Agent keeps working automatically in the background (code
        // watching, auto-copy, daily summary) with no button and no
        // settings inside the app UI.
        String[] labels = {"Facebook", "Tools"};
        tabBtns = new Button[2];
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            Button b = makePillButton(Lang.t(labels[i]), Theme.card(this), INK);
            if (i == 0) {
                UiKit.setBrandIcon(b, this, "ic_float_facebook", 16);
            } else {
                UiKit.setIcon(b, this, "grid", INK, 12);
            }
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showTab(idx);
                }
            });
            tabBtns[i] = b;
            addGridCell(bar, b);
        }
        paintTabBar();
        return bar;
    }

    private void paintTabBar() {
        if (tabBtns == null) return;
        for (int i = 0; i < tabBtns.length; i++) {
            boolean sel = (i == currentTab);
            tabBtns[i].setBackground(sel
                    ? pillBg(BLUE) : UiKit.flatBg(this));
            tabBtns[i].setTextColor(sel ? 0xFFFFFFFF : INK);
            // The Facebook tab keeps its real brand icon (a PNG, not
            // tintable); the drawn Tools icon follows the selected
            // state (white on blue, real color on light).
            if (i == 1) {
                UiKit.setIcon(tabBtns[i], this, "grid",
                        sel ? 0xFFFFFFFF : INK, 12);
            }
        }
    }

    /** Tab 0 is the Facebook tab (the only main view); Tab 1 opens
     *  Tools and returns to Facebook (onResume). 6.1.9: no Agent
     *  tab — the Agent runs automatically in the background with no
     *  UI at all. 6.1.22: no Numbers tab — the numbers live only in
     *  the Facebook tab. */
    private void showTab(int tab) {
        if (tab == 1) {
            returnToFacebook = true;
            startActivity(new Intent(this, ToolsActivity.class));
            return;
        }
        currentTab = 0;
        // 6.1.23: no Numbers view any more — Facebook is the only view.
        if (facebookView != null) {
            facebookView.setVisibility(View.VISIBLE);
        }
        paintTabBar();
        // 6.1.3: the switch itself fades in (real — the view changed).
        if (facebookView != null) {
            facebookView.setAlpha(0f);
            facebookView.animate().alpha(1f).setDuration(180).start();
        }
    }

    private void addGridCell(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(0, 0, dp(4), 0);
        v.setLayoutParams(lp);
        row.addView(v);
    }

    /** One small button in a horizontal swipeable row (6.1.4 Facebook
     *  tab tools — same style as the ranges row): wrap-content with a
     *  small right gap, never stretched. */
    private void addSwipeCell(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(4), 0);
        v.setLayoutParams(lp);
        row.addView(v);
    }

    private SharedPreferences webToolsPrefs() {
        return getSharedPreferences("taker_tools_web", MODE_PRIVATE);
    }

    /** One small compact tool button for the in-app Facebook window. */
    private Button fbToolBtn(String label, String iconKind,
                             View.OnClickListener onClick) {
        Button b = makePillButton(label, Theme.card(this), INK);
        b.setBackground(UiKit.flatBg(this));
        UiKit.setIcon(b, this, iconKind, INK, 12);
        b.setOnClickListener(onClick);
        return b;
    }

    /** Raw cookie header for m.facebook.com, or "" when not logged in. */
    private String mainFbCookies() {
        try {
            String c = CookieManager.getInstance().getCookie(FB_URL);
            return c == null ? "" : c;
        } catch (Exception e) {
            return "";
        }
    }

    /** Save this window's Facebook cookies under an auto name
     *  (same store as Facebook Tools, so the set shows up there). */
    /** 6.1.4: the Facebook session saves ITSELF (in-app tab) — same
     *  rule as the floating window: when logged in (c_user present)
     *  and the cookies changed since the last auto-save, store the
     *  set under "Facebook <uid>" in the shared tools store. Silent. */
    private void autoSaveMainFbCookies() {
        String c = mainFbCookies();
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
        SharedPreferences p = webToolsPrefs();
        String last = p.getString("auto_cookie_last", "");
        boolean cookiesChanged = !c.equals(last);
        if (cookiesChanged) {
            p.edit().putString("cookie_Facebook " + uid, c)
                    .putString("auto_cookie_last", c).apply();
            // 6.1.23 (6): ALSO save the session as a file in
            // Downloads (one file per account) — silent, background.
            SessionFile.exportSessionAsync(this,
                    p.getString("name_Facebook " + uid, ""), uid, c);
        }
        // 6.1.17: save the account NAME with the session (his order
        // ~09:57 CAT) — same rule as the floating window: capture it
        // when the cookies changed, or when no name is stored yet.
        String savedName = p.getString("name_Facebook " + uid, "");
        if (cookiesChanged || savedName.length() == 0) {
            captureMainFbAccountName(uid);
        }
    }

    /** 6.1.17: read the logged-in account's display name from the
     *  in-app Facebook page and store it under
     *  "name_Facebook <uid>" (see FloatWindow.captureFbAccountName). */
    private void captureMainFbAccountName(final String uid) {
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
                    String n = unquoteMainJs(value);
                    if (n == null) n = "";
                    n = n.trim();
                    if (n.length() == 0 || n.length() > 60) return;
                    try {
                        webToolsPrefs().edit()
                                .putString("name_Facebook " + uid, n).apply();
                        // 6.1.23 (6): re-export the session file now
                        // the account name is known, so the file name
                        // identifies the account (one file per UID).
                        String cc = webToolsPrefs().getString(
                                "cookie_Facebook " + uid, "");
                        if (cc.length() > 0) {
                            SessionFile.exportSessionAsync(
                                    MainActivity.this, n, uid, cc);
                        }
                    } catch (Exception ignored) {}
                }
            });
        } catch (Exception ignored) {}
    }

    /** Unquote a JS string as returned by evaluateJavascript. */
    private String unquoteMainJs(String value) {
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

    private void readMainFbCookies() {
        String c = mainFbCookies();
        if (c.length() == 0) {
            toastLong(Lang.t("No Facebook cookies — log in to Facebook first"));
            return;
        }
        copyText(c, Lang.tf("Cookies copied (%d chars)", c.length()));
    }

    /** Parse the c_user cookie value (= the Facebook user id). */
    private void copyMainFbUid() {
        String c = mainFbCookies();
        if (c.length() == 0) {
            toastLong(Lang.t("Log in to Facebook first"));
            return;
        }
        for (String part : c.split(";")) {
            String p = part.trim();
            if (p.startsWith("c_user=")) {
                String uid = p.substring("c_user=".length()).trim();
                if (uid.length() > 0) {
                    copyText(uid, Lang.t("UID copied: ") + uid);
                    return;
                }
            }
        }
        toastLong(Lang.t("Log in to Facebook first"));
    }

    private void toggleMainDesktop() {
        boolean on = !webToolsPrefs().getBoolean("web_desktop_ua", false);
        webToolsPrefs().edit().putBoolean("web_desktop_ua", on).apply();
        if (webView != null) {
            webView.getSettings().setUserAgentString(on
                    ? DESKTOP_UA : SettingsActivity.resolveUa(this));
            webView.reload();
        }
        paintMainDesktopBtn();
    }

    private void paintMainDesktopBtn() {
        if (mainDesktopBtn == null) return;
        boolean on = webToolsPrefs().getBoolean("web_desktop_ua", false);
        mainDesktopBtn.setText(on ? Lang.t("PC: ON") : Lang.t("PC: OFF"));
        mainDesktopBtn.setBackground(on
                ? pillBg(BLUE) : UiKit.flatBg(this));
        mainDesktopBtn.setTextColor(on ? 0xFFFFFFFF : INK);
        UiKit.setIcon(mainDesktopBtn, this, "monitor",
                on ? 0xFFFFFFFF : INK, 12);
    }

    /** Start URL: a one-shot custom URL first (consumed on use), else
     *  the saved site variant, else the Facebook signup page. */
    private void loadStartUrl() {
        SharedPreferences p = webToolsPrefs();
        String custom = p.getString("fb_custom_url", "");
        if (custom.length() > 0) {
            p.edit().remove("fb_custom_url").apply();
            webView.loadUrl(custom);
            return;
        }
        String variant = p.getString("fb_variant", FB_SIGNUP_URL);
        webView.loadUrl(variant.length() > 0 ? variant : FB_SIGNUP_URL);
    }

    /** A tools screen stored a URL while this activity was behind it:
     *  load it once when coming back. */
    private void loadPendingCustomUrl() {
        if (webView == null) return;
        if (webToolsPrefs().getString("fb_custom_url", "").length() > 0) {
            loadStartUrl();
        }
    }

    private void addWeighted(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
        v.setLayoutParams(lp);
        row.addView(v);
    }

    /** Compact wrap-content button in a centered row (card actions):
     *  small pills that never stretch across the page. */
    private void addCompact(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, dp(4), 0);
        v.setLayoutParams(lp);
        row.addView(v);
    }

    // ---------- Modern styling + shared helpers ----------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private GradientDrawable pillBg(int bg) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(20));
        d.setColor(bg);
        return d;
    }

    private GradientDrawable pillBgStroke(int bg, int stroke) {
        GradientDrawable d = pillBg(bg);
        d.setStroke(dp(1), stroke);
        return d;
    }

    // 6.0.2: small compact buttons — same size everywhere, no oversized
    // pills dominating the screen. 6.1.0: smaller still. 6.1.4: 10sp.
    private Button makePillButton(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(10);
        b.setTextColor(fg);
        b.setBackground(pillBg(bg));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(6), dp(4), dp(6), dp(4));
        return b;
    }

    // 6.1.0: status is a transient toast only - never a permanent
    // text line. Loading/error states show when they happen, then go.
    private void setStatus(final String msg) {
        toast(msg);
    }

    private void toast(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, msg,
                        Toast.LENGTH_SHORT).show();
            }
        });
    }

    private void toastLong(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, msg,
                        Toast.LENGTH_LONG).show();
            }
        });
    }

    private void copyText(String text, String doneMsg) {
        if (text == null || text.length() == 0) {
            toast(Lang.t("Nothing to copy"));
            return;
        }
        try {
            ClipboardManager cm = (ClipboardManager)
                    getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("taker-otp", text));
            }
            if (doneMsg != null) toast(doneMsg);
        } catch (Exception e) {
            toast(Lang.t("Copy failed"));
        }
    }

    /** Exact error, never a generic one — the user must see the real reason. */
    private String diag(Exception e) {
        String m = e.getMessage();
        if (m == null || m.length() == 0) return e.getClass().getSimpleName();
        if (m.length() > 90) m = m.substring(0, 90);
        return e.getClass().getSimpleName() + ": " + m;
    }

    private static String stripX(String range) {
        return range.replace("X", "").replace("x", "");
    }

    /** Extract the verification code from INSIDE a message text
     *  (6.1.3): the code is the first run of 4-8 consecutive digits —
     *  other numbers in the text (minutes, dates) are separate runs
     *  and must never be glued onto it. A code split as "123 456" is
     *  joined. Returns "" when the text holds no code — the caller
     *  must say so plainly, never guess a code. */
    private static String extractDigits(String s) {
        if (s == null) return "";
        java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("\\d{4,8}").matcher(s);
        if (m.find()) return m.group();
        java.util.regex.Matcher m2 =
                java.util.regex.Pattern.compile("\\d{3}[ -]\\d{3}").matcher(s);
        if (m2.find()) return m2.group().replaceAll("[ -]", "");
        return "";
    }

    /** The server's "code" field, accepted only when it is actually
     *  4-8 digits and nothing else — never a phone number or a guess. */
    private static String digitsOnly(String s) {
        if (s == null) return "";
        String t = s.trim();
        return t.matches("\\d{4,8}") ? t : "";
    }

    /** Clear the Facebook WebView's cookies + cache (local action). */
    private void clearWebData() {
        try {
            CookieManager.getInstance().removeAllCookies(null);
            CookieManager.getInstance().flush();
        } catch (Exception ignored) {}
        try {
            webView.clearCache(true);
            webView.clearHistory();
        } catch (Exception ignored) {}
        loadStartUrl();
        toast(Lang.t("Web data cleared"));
    }

    // ---------- Floating windows (must actually float) ----------

    private void openFloat(String title, String url) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(this)) {
            toastLong(Lang.t("Floating windows need the “Display over other apps” permission — ")
                    + Lang.t("tap “Grant Permission” first"));
            grantOverlay();
            return;
        }
        Intent i = new Intent(this, FloatingService.class);
        i.setAction(FloatingService.ACTION_OPEN_URL);
        i.putExtra(FloatingService.EXTRA_TITLE, title);
        i.putExtra(FloatingService.EXTRA_URL, url);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
    }

    private void grantOverlay() {
        toastLong(Lang.t("Opening the “Display over other apps” settings — enable it ")
                + Lang.t("for the app, then come back here"));
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivity(i);
    }

    private void refreshOverlayState() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (overlayStateView == null || overlayRow == null) return;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    if (Settings.canDrawOverlays(MainActivity.this)) {
                        // Granted: nothing to do here — hide the row.
                        overlayRow.setVisibility(View.GONE);
                    } else {
                        overlayRow.setVisibility(View.VISIBLE);
                        overlayStateView.setText(
                                Lang.t("Floating window permission: not granted"));
                    }
                } else {
                    overlayRow.setVisibility(View.GONE);
                }
            }
        });
    }

    // ---------- Live number slots + ONE compact card ----------

    /** 6.1.19: the slot the Facebook-tab strip shows — the number
     *  bound to Facebook first; otherwise the active slot when it
     *  holds a number; -1 when no number exists anywhere. */
    private int fbStripSlotIdx() {
        for (int i = 0; i < slots.length; i++) {
            if (slots[i].hasNumber()
                    && "facebook".equals(slots[i].service)) return i;
        }
        if (activeSlot >= 0 && activeSlot < slots.length
                && slots[activeSlot].hasNumber()) return activeSlot;
        return -1;
    }

    private Slot fbStripSlot() {
        int idx = fbStripSlotIdx();
        return idx < 0 ? null : slots[idx];
    }

    /** 6.1.19/6.1.20: refresh the Facebook-tab number area from the
     *  same slots the Numbers card reads. Called from renderSlots(),
     *  so it stays live when a code arrives. Chips first (one small
     *  pill per number taken — tap to switch), then the full info
     *  lines for the shown number. */
    private void updateFbNumberStrip() {
        if (fbNumberStrip == null) return;
        if (fbChipsRow != null) {
            fbChipsRow.removeAllViews();
            int filled = 0;
            for (int i = 0; i < slots.length; i++) {
                if (!slots[i].hasNumber()) continue;
                filled++;
                final int idx = i;
                String num = slots[i].number;
                // DGD-style chip: the START of the number + XXXX,
                // so the number is recognizable at a glance.
                String head6 = num.length() >= 6
                        ? num.substring(0, 6) : num;
                Button b = makePillButton(
                        head6 + "XXXX"
                                + (slots[i].otp.length() > 0 ? " ✓" : ""),
                        i == activeSlot ? BLUE : CHIP_OFF,
                        i == activeSlot ? 0xFFFFFFFF : INK);
                b.setTextSize(10);
                b.setPadding(dp(6), dp(4), dp(6), dp(4));
                UiKit.setIcon(b, MainActivity.this, "hash",
                        i == activeSlot ? 0xFFFFFFFF : INK, 12);
                b.setOnClickListener(new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        activeSlot = idx;
                        renderSlots();
                    }
                });
                addCompact(fbChipsRow, b);
            }
            if (fbChipsScroll != null) {
                fbChipsScroll.setVisibility(
                        filled > 0 ? View.VISIBLE : View.GONE);
            }
        }
        int idx = fbStripSlotIdx();
        if (idx < 0) {
            fbNumberStrip.setVisibility(View.GONE);
            return;
        }
        Slot s = slots[idx];
        fbNumberStrip.setVisibility(View.VISIBLE);
        // DGD-style labeled lines: Number / Country | Operator |
        // Status / OTP.
        fbStripNumber.setText(Lang.t("Number: ") + "+" + s.number);
        String line2;
        if (s.country.length() > 0 || s.operator.length() > 0) {
            line2 = Lang.t("Country: ") + s.country
                    + (s.operator.length() > 0
                            ? " | " + Lang.t("Operator: ") + s.operator
                            : "");
        } else {
            String p = s.number.length() >= 5
                    ? s.number.substring(0, 5) + "XXX" : s.number;
            line2 = Lang.t("Range: ") + p;
        }
        line2 += " | " + Lang.t("Status: ")
                + (s.status.length() > 0 ? s.status : "—");
        fbStripMeta.setText(line2);
        fbStripMeta.setTextColor(GRAY);
        if (s.otp.length() > 0) {
            fbStripOtp.setText(Lang.t("OTP: ") + s.otp);
            fbStripOtp.setTextColor(GREEN);
        } else {
            fbStripOtp.setText(Lang.t("OTP: ") + "—");
            fbStripOtp.setTextColor(BLUE_DARK);
        }
        // 6.1.23: fresh/used line — the status text set by
        // runFreshCheck; shown only when the strip shows the
        // active slot, hidden otherwise (no empty fields).
        if (fbStripFresh != null) {
            if (idx == activeSlot && freshStatusText.length() > 0) {
                fbStripFresh.setText(freshStatusText);
                fbStripFresh.setTextColor(freshStatusColor);
                fbStripFresh.setVisibility(View.VISIBLE);
            } else {
                fbStripFresh.setVisibility(View.GONE);
            }
        }
    }

    private void renderSlots() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // 6.1.23: the Numbers card and live-tabs section are
                // gone — the Facebook strip IS the slots UI now.
                // Group 5: snapshot for the Automation Agent screen.
                int filled = countLiveSlots();
                agentLiveNumbers = filled;
                agentPollActive = autoPoll && hasPendingSlot();
                agentSnapshotMs = System.currentTimeMillis();
                // 6.1.1: COPY NUMBER / COPY CODE / DELETE NUMBER no
                // longer exist — the number and code copy themselves.
                // TAB DETAILS and CHANGE NUMBER stay, enabled only
                // when a number is present (as in 6.1.0).
                Slot s = slots[activeSlot];
                boolean hasNum = s.hasNumber();
                if (tabDetailsBtn != null) {
                    tabDetailsBtn.setEnabled(hasNum);
                    tabDetailsBtn.setAlpha(hasNum ? 1f : 0.4f);
                }
                if (changeNumBtn != null) {
                    changeNumBtn.setEnabled(hasNum);
                    changeNumBtn.setAlpha(hasNum ? 1f : 0.4f);
                }
                // 6.1.19: keep the Facebook-tab number strip in sync
                // with the same slots (it updates live on code arrival).
                updateFbNumberStrip();
            }
        });
    }

    /** 6.1.24: the live-ranges row lives INSIDE the Facebook tab
     *  (DGD-style) — one swipeable row of small chips below the
     *  taken-number chips. The strongest range becomes the selected
     *  one when nothing is chosen yet. Called whenever the live
     *  ranges reload. */
    private void buildChips() {
        if (selectedChipPrefix.length() == 0
                && strongestPrefix.length() > 0) {
            selectedChipPrefix = strongestPrefix;
        }
        renderRangesRow();
    }

    /** 6.1.24: render the live-ranges row — one small chip per live
     *  range (prefix + XXX, country flag first), selected chip
     *  highlighted; tap selects that range for Get Number. Hidden
     *  when no ranges are loaded (no empty fields). Runs on the UI
     *  thread: buildChips() is called from background threads. */
    private void renderRangesRow() {
        runOnUiThread(new Runnable() {
            @Override public void run() {
                if (fbRangesRow == null || fbRangesScroll == null) return;
                fbRangesRow.removeAllViews();
                if (liveRanges == null || liveRanges.length == 0) {
                    fbRangesScroll.setVisibility(View.GONE);
                    return;
                }
                for (int i = 0; i < liveRanges.length; i++) {
                    final String range = liveRanges[i];
                    final String prefix = stripX(range);
                    if (prefix.length() == 0) continue;
                    String label = range;
                    if (label.indexOf('X') < 0
                            && label.indexOf('x') < 0) {
                        label = label + "XXXX";
                    }
                    String flag = Flags.flagForPrefix(prefix);
                    if (flag.length() > 0) label = flag + " " + label;
                    boolean sel = prefix.equals(selectedChipPrefix);
                    Button b = makePillButton(label,
                            sel ? BLUE : CHIP_OFF,
                            sel ? 0xFFFFFFFF : INK);
                    b.setTextSize(10);
                    b.setPadding(dp(6), dp(4), dp(6), dp(4));
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override public void onClick(View v) {
                            selectedChipPrefix = prefix;
                            renderRangesRow();
                        }
                    });
                    addCompact(fbRangesRow, b);
                }
                fbRangesScroll.setVisibility(
                        fbRangesRow.getChildCount() > 0
                                ? View.VISIBLE : View.GONE);
            }
        });
    }

    /** 6.1.4: the app KNOWS Instagram ranges from the shape of the
     *  messages — when a message's text is an Instagram code, the
     *  range it arrived on is marked Instagram-capable (Facebook
     *  numbers receive Instagram codes; both are Meta; there is no
     *  separate Instagram service). Marks survive restarts. */
    private static final String IG_PREFS = "taker_ig_ranges";

    private static boolean messageMentionsInstagram(String msg) {
        return msg != null
                && msg.toLowerCase(java.util.Locale.US).contains("instagram");
    }

    private boolean isInstagramRange(String prefix) {
        java.util.Set<String> s = getSharedPreferences(IG_PREFS, MODE_PRIVATE)
                .getStringSet("ig", null);
        return s != null && s.contains(prefix);
    }

    /** Mark the live range a number belongs to as Instagram-capable:
     *  longest matching live-range prefix wins. Rebuilds the chips
     *  so the new "IG" tag shows at once. */
    private void markInstagramRange(String number) {
        if (number == null || number.length() == 0) return;
        String best = "";
        for (int i = 0; i < liveRanges.length; i++) {
            String p = stripX(liveRanges[i]);
            if (p.length() > 0 && number.startsWith(p)
                    && p.length() > best.length()) {
                best = p;
            }
        }
        if (best.length() == 0) return;
        SharedPreferences p = getSharedPreferences(IG_PREFS, MODE_PRIVATE);
        java.util.Set<String> s = p.getStringSet("ig", null);
        java.util.Set<String> n = s == null
                ? new java.util.HashSet<String>()
                : new java.util.HashSet<String>(s);
        if (n.add(best)) {
            p.edit().putStringSet("ig", n).apply();
            buildChips();
        }
    }

    /** On start, restore slots from the LIVE /api/numbers/list — never
     *  from a saved cache, so nothing stale is ever shown as current.
     *  THE 5.1 FIX: monitoring starts HERE, at the end of a successful
     *  restore, so the numbers the user sees are polled from the
     *  moment they appear. */
    private void restoreLiveNumbers() {
        if (!KeyVault.hasKey()) {
            setStatus(Lang.t("No API key built in — numbers unavailable"));
            return;
        }
        setStatus(Lang.t("Loading your live numbers"));
        bg().execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result r = api.takerGet("/api/numbers/list", true);
                    if (r.code != 200) {
                        setStatus(Lang.tf("Could not load numbers (error %d)", r.code));
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    JSONArray arr = j.optJSONArray("numbers");
                    int n = 0;
                    if (arr != null) {
                        for (int i = 0; i < arr.length() && n < 3; i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            Slot s = slots[n++];
                            s.number = o.optString("number", "");
                            s.numberId = String.valueOf(o.optInt("id", 0));
                            s.country = o.optString("country", "");
                            s.operator = o.optString("operator", "");
                            s.otp = "";
                            s.status = Lang.get(MainActivity.this, "waiting_code");
                        }
                    }
                    if (n > 0) {
                        setStatus(Lang.tf("Loaded %d live numbers from your account", n));
                    } else {
                        setStatus(Lang.t("No numbers assigned to you right now"));
                    }
                    // 6.1.4: one auto-take rule (Agent screen).
                    if (n == 0 && AgentPrefs.autoTakeOn(MainActivity.this)) {
                        if (selectedChipPrefix.length() > 0
                                || strongestPrefix.length() > 0
                                || NumTools.consolePrefix(MainActivity.this).length() > 0) {
                            getNumberManual();
                        } else {
                            setStatus(Lang.t("Auto-take is on — waiting for the strongest range"));
                        }
                    }
                    renderSlots();
                    // 6.1.1: a restored number copies itself too.
                    if (slots[activeSlot].hasNumber()) {
                        copyText("+" + slots[activeSlot].number,
                                Lang.t("Number copied to clipboard"));
                        // CI proof (logcat): the restore auto-copy ran
                        // with this exact number. dumpsys clipboard
                        // prints nothing on the emulator image, so the
                        // run verifies this marker instead.
                        Log.d("TakerOtpAutoCopy", "AUTO-COPY-NUMBER +"
                                + slots[activeSlot].number);
                        // 6.1.4: fresh/used check for the restored
                        // number too — same honest result on the card.
                        runFreshCheck(slots[activeSlot].number);
                    }
                    schedulePoll();
                } catch (Exception e) {
                    setStatus(Lang.tf("Could not reach the server — %s", diag(e)));
                }
            }
        });
    }

    /** Pick the strongest range for the chosen service from LIVE data:
     *  /api/services (ranges) + /api/console/logs (recent hits). The range
     *  with the most recent hits wins; otherwise the first listed range. */
    private void pickStrongestRange() {
        final String svc = SERVICES[chosenService];
        bg().execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result rs = api.takerGet("/api/services", false);
                    if (rs.code != 200) {
                        setStatus(Lang.tf("Could not load services (error %d)", rs.code));
                        return;
                    }
                    JSONObject j = new JSONObject(rs.body);
                    // Live keys are case-variant ("FACEBOOK", "WhatsApp")
                    // and some services have no entry at all — match
                    // case-insensitively, and never pretend a range exists.
                    JSONArray ranges = null;
                    java.util.Iterator<String> kit = j.keys();
                    while (kit.hasNext()) {
                        String k = kit.next();
                        if (svc.equalsIgnoreCase(k)) {
                            ranges = j.optJSONArray(k);
                            break;
                        }
                    }
                    if (ranges == null || ranges.length() == 0) {
                        strongestPrefix = "";
                        strongestRange = "";
                        selectedChipPrefix = "";
                        liveRanges = new String[0];
                        liveHits = new int[0];
                        setStatus(Lang.tf("No ranges for %s right now — try another service",
                                SERVICE_NAMES[chosenService]));
                        buildChips();
                        return;
                    }
                    // Count recent live hits per range prefix.
                    int[] hits = new int[ranges.length()];
                    try {
                        ApiClient.Result rl = api.takerGet("/api/console/logs", false);
                        if (rl.code == 200) {
                            JSONObject lj = new JSONObject(rl.body);
                            JSONArray logs = lj.optJSONArray("logs");
                            if (logs != null) {
                                for (int i = 0; i < logs.length(); i++) {
                                    JSONObject o = logs.optJSONObject(i);
                                    if (o == null) continue;
                                    if (!svc.equalsIgnoreCase(o.optString("sid", ""))) continue;
                                    String rg = o.optString("range", "");
                                    for (int k = 0; k < ranges.length(); k++) {
                                        String prefix = stripX(ranges.optString(k, ""));
                                        if (prefix.length() > 0 && rg.startsWith(prefix)) {
                                            hits[k]++;
                                        }
                                    }
                                }
                            }
                        }
                    } catch (Exception ignored) {}
                    int best = 0;
                    for (int k = 1; k < ranges.length(); k++) {
                        if (hits[k] > hits[best]) best = k;
                    }
                    strongestRange = ranges.optString(best, "");
                    strongestPrefix = stripX(strongestRange);
                    agentStrongestRange = strongestRange;
                    String[] lr = new String[ranges.length()];
                    for (int k = 0; k < ranges.length(); k++) {
                        lr[k] = ranges.optString(k, "");
                    }
                    liveRanges = lr;
                    liveHits = hits;
                    buildChips();
                } catch (Exception e) {
                    setStatus(Lang.tf("Could not reach the server — %s", diag(e)));
                }
            }
        });
    }

    /** Manual get-number (DGD "Ambil Nomor Manual"): uses the tapped
     *  range chip, else the strongest range. Fills the FIRST empty slot,
     *  so tabs only ever show numbers that exist. No plain "Get Number"
     *  button exists in the originals — and none exists here either. */
    /** Real loading state for Get Number (6.1.3): the button shows
     *  "Getting number…" and is disabled ONLY while the request is
     *  actually in flight — never a fake spinner. */
    private void setGetLoading(final boolean loading) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (getNumberBtn == null) return;
                getNumberBtn.setEnabled(!loading);
                getNumberBtn.setText(loading
                        ? Lang.get(MainActivity.this, "getting_number")
                        : Lang.get(MainActivity.this, "get_number"));
            }
        });
    }

    private void getNumberManual() {
        if (!KeyVault.hasKey()) {
            toast(Lang.t("No API key built in — cannot get a number"));
            return;
        }
        final String consolePrefix = NumTools.consolePrefix(this);
        final String prefix = consolePrefix.length() > 0
                ? consolePrefix
                : (selectedChipPrefix.length() > 0
                        ? selectedChipPrefix : strongestPrefix);
        if (prefix.length() == 0) {
            toast(Lang.t("Wait for the strongest range first"));
            pickStrongestRange();
            return;
        }
        int empty = -1;
        for (int i = 0; i < 3; i++) {
            if (!slots[i].hasNumber()) {
                empty = i;
                break;
            }
        }
        if (empty < 0) {
            // 6.1.1: there is no delete button anymore — a new request
            // replaces the current number (delete the active one, then
            // take a new one), so getting a number never dead-ends.
            toast(Lang.t("Replacing your current number with a new one"));
            changeTabNumber();
            return;
        }
        final Slot slot = slots[empty];
        final int slotIdx = empty;
        setStatus(Lang.tf("Getting a number for %s", SERVICE_NAMES[chosenService]));
        setGetLoading(true);
        bg().execute(new Runnable() {
            @Override
            public void run() {
                try {
                    try {
                    String body = "{\"prefix\":\"" + prefix
                            + "\",\"quantity\":1}";
                    ApiClient.Result r = api.takerPost(
                            "/api/numbers/generate", body, true);
                    if (r.body.contains("Out of stock")) {
                        setStatus(Lang.t("No numbers available in this range right now"));
                        return;
                    }
                    if (r.code != 200) {
                        setStatus(Lang.tf("Could not get a number (error %d)", r.code));
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    JSONArray arr = j.optJSONArray("numbers");
                    if (arr == null || arr.length() == 0) {
                        setStatus(Lang.t("The server gave no number — try again"));
                        return;
                    }
                    JSONObject o = arr.optJSONObject(0);
                    slot.number = o.optString("no_plus_number", "");
                    slot.country = o.optString("country", "");
                    slot.operator = o.optString("operator", "");
                    slot.numberId = "";
                    slot.otp = "";
                    slot.status = Lang.get(MainActivity.this, "waiting_code");
                    activeSlot = slotIdx;
                    // 6.1.4: the number is BOUND to the service it was
                    // taken for — it belongs to the Facebook (or
                    // WhatsApp) account he creates with it, never just
                    // a random number. The Agent knows immediately.
                    slot.service = SERVICES[chosenService];
                    AgentPrefs.bindNumber(MainActivity.this, slot.number,
                            SERVICES[chosenService]);
                    // 6.1.22: preparing the signup data is the AGENT's
                    // job — no Presets window any more. The Agent
                    // prepares a fresh preset for THIS number's
                    // country at once, so Fill is ready when he
                    // opens the signup form.
                    AgentPreset.prepareForCountry(MainActivity.this,
                            slot.country);
                    AgentLog.append(MainActivity.this,
                            Lang.t("Number +") + slot.number + " "
                            + Lang.t("bound to ")
                            + SERVICE_NAMES[chosenService]
                            + Lang.t(" — for the account you create"));
                    NumTools.setConsolePrefix(MainActivity.this, "");
                    setStatus(Lang.t("Number received — waiting for code"));
                    renderSlots();
                    // 6.1.4: fresh/used check — automatic when a
                    // number is gotten. Silent except for the small
                    // status line on the card.
                    runFreshCheck(slot.number);
                    // 6.1.1: the number copies itself — no button needed.
                    copyText("+" + slot.number, Lang.t("Number copied to clipboard"));
                    Log.d("TakerOtpAutoCopy", "AUTO-COPY-NUMBER +"
                            + slot.number);
                    schedulePoll();
                } catch (Exception e) {
                    setStatus(Lang.tf("Could not reach the server — %s", diag(e)));
                }
                } finally {
                    setGetLoading(false);
                }
            }
        });
    }

    /** 6.1.4: fresh/used check — runs AUTOMATICALLY when a number
     *  is gotten (and for a number restored at startup). Silent
     *  except for the small status line on the card. The result is
     *  honest: fresh / used / cannot verify — never guessed. A stale
     *  result (for a number that is no longer the active one) is
     *  dropped. Safe to call from a background thread. */
    private void runFreshCheck(final String number) {
        if (number == null || number.length() == 0) return;
        freshStatusText = Lang.tf("Fresh/Used: %s",
                Lang.get(MainActivity.this, "check_checking"));
        freshStatusColor = GRAY;
        FreshCheck.check(this, number, new FreshCheck.Callback() {
            @Override
            public void onResult(int verdict) {
                if (activeSlot < 0 || activeSlot >= slots.length) return;
                if (!number.equals(slots[activeSlot].number)) return;
                String word;
                int color;
                if (verdict == FreshCheck.USED) {
                    word = Lang.t("Used");
                    color = 0xFFB91C1C;
                } else if (verdict == FreshCheck.FRESH) {
                    word = Lang.t("Fresh");
                    color = 0xFF16A34A;
                } else {
                    word = Lang.get(MainActivity.this, "check_cannot");
                    color = GRAY;
                }
                freshStatusText = Lang.tf("Fresh/Used: %s", word);
                freshStatusColor = color;
                runOnUiThread(new Runnable() {
                    @Override public void run() { updateFbNumberStrip(); }
                });
            }
        });
    }

    // ---------- OTP monitoring: starts at launch, polls ALL slots ----------

    private boolean hasPendingSlot() {
        for (int i = 0; i < 3; i++) {
            if (slots[i].hasNumber() && slots[i].otp.length() == 0) return true;
        }
        return false;
    }

    private void schedulePoll() {
        if (!autoPoll || pollScheduled) return;
        pollScheduled = true;
        uiHandler.postDelayed(pollTick, POLL_TICK_MS);
    }

    private final Runnable pollTick = new Runnable() {
        @Override
        public void run() {
            pollScheduled = false;
            if (!autoPoll) return;
            if (!hasPendingSlot()) return; // nothing to watch — stop
            schedulePoll(); // keep the timer going
            if (pollRunning) return;
            pollRunning = true;
            bg().execute(pollRound);
        }
    };

    private final Runnable pollRound = new Runnable() {
        @Override
        public void run() {
            try {
                pollPublicFeed();
                pollOneKeyedSlot();
            } finally {
                uiHandler.post(new Runnable() {
                    @Override
                    public void run() {
                        pollRunning = false;
                    }
                });
            }
        }
    };

    /** Primary arrival path (XWD style): the PUBLIC live OTP feed,
     *  matched against our own slot numbers. Keyless, so it works
     *  even if the keyed check-otp endpoint misbehaves. */
    private void pollPublicFeed() {
        try {
            ApiClient.Result r = api.takerGet("/api/otps/all", false);
            if (r.code != 200) return;
            JSONObject j = new JSONObject(r.body);
            JSONArray otps = j.optJSONArray("otps");
            if (otps == null) return;
            for (int i = 0; i < otps.length(); i++) {
                JSONObject o = otps.optJSONObject(i);
                if (o == null) continue;
                String num = o.optString("number", "");
                if (num.length() == 0) continue;
                // 6.1.3: inspect the FULL message text to find the
                // code — never trust arrival metadata alone. The
                // server's "code" field is used only when the entry
                // carries no message text at all.
                String message = o.optString("message", "");
                // 6.1.4: learn Instagram ranges from the message text.
                if (messageMentionsInstagram(message)) {
                    markInstagramRange(num);
                }
                String code = extractDigits(message);
                boolean fromMessageText = code.length() > 0;
                if (code.length() == 0 && message.length() == 0) {
                    code = digitsOnly(o.optString("code", ""));
                }
                if (code.length() == 0) continue;
                for (int s = 0; s < 3; s++) {
                    Slot slot = slots[s];
                    if (slot.hasNumber() && slot.otp.length() == 0
                            && slot.number.equals(num)) {
                        android.util.Log.d("TAKER_OTP",
                                (fromMessageText ? "CODE_FROM_MESSAGE_TEXT "
                                        : "CODE_FROM_CODE_FIELD ")
                                        + code + " for +" + num);
                        onOtpArrived(slot, s, code, fromMessageText);
                    }
                }
                // Watch list: numbers the user pasted to watch — not our
                // slots, so no onOtpArrived; just toast + save to history.
                boolean seen = false;
                for (OtpHistoryStore.Entry e
                        : OtpHistoryStore.list(MainActivity.this)) {
                    if (e.number.equals(num) && e.code.equals(code)) {
                        seen = true;
                        break;
                    }
                }
                if (!seen && WatchStore.list(MainActivity.this).contains(num)) {
                    OtpHistoryStore.record(MainActivity.this, num, code, "Watch");
                    AgentLog.append(MainActivity.this,
                            Lang.tf("Watched +%s got code %s", num, code));
                    toast(Lang.tf("Watched number +%s got code %s", num, code));
                }
            }
        } catch (Exception ignored) {
            // Silent: the next tick retries.
        }
    }

    /** Keyed check, ONE slot per round (round-robin) — stays inside
     *  the 10 req/min limit together with the 6 s throttle. */
    private void pollOneKeyedSlot() {
        if (!KeyVault.hasKey()) return;
        for (int k = 0; k < 3; k++) {
            int idx = (pollSlotIdx + k) % 3;
            Slot slot = slots[idx];
            if (slot.hasNumber() && slot.otp.length() == 0) {
                pollSlotIdx = (idx + 1) % 3;
                checkOtpSlot(slot, true);
                return;
            }
        }
    }

    /** Check OTP for one slot. silent=true means auto-poll tick. */
    private void checkOtpSlot(final Slot slot, final boolean silent) {
        if (!slot.hasNumber()) {
            if (!silent) toast(Lang.t("No number in this tab"));
            return;
        }
        if (slot.otp.length() > 0) return; // already arrived
        if (!KeyVault.hasKey()) return;
        bg().execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = "{\"number\":\"" + slot.number + "\"}";
                    ApiClient.Result r = api.takerPost(
                            "/api/numbers/check-otp", body, true);
                    if (r.code != 200) {
                        if (!silent) {
                            setStatus(Lang.tf("Could not check (error %d)", r.code));
                        }
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    // 6.1.3: inspect the FULL message text to find the
                    // code — a message arriving is not a code arriving.
                    // The "code" field is used only when the response
                    // carries no message text at all.
                    String message = j.optString("message", "");
                    // 6.1.4: learn Instagram ranges from the message text.
                    if (messageMentionsInstagram(message)) {
                        markInstagramRange(slot.number);
                    }
                    String code = extractDigits(message);
                    boolean fromMessageText = code.length() > 0;
                    if (code.length() == 0 && message.length() == 0) {
                        code = digitsOnly(j.optString("code", ""));
                    }
                    if (code.length() > 0) {
                        int idx = 0;
                        for (int s = 0; s < 3; s++) {
                            if (slots[s] == slot) idx = s;
                        }
                        android.util.Log.d("TAKER_OTP",
                                (fromMessageText ? "CODE_FROM_MESSAGE_TEXT "
                                        : "CODE_FROM_CODE_FIELD ")
                                        + code + " for +" + slot.number);
                        onOtpArrived(slot, idx, code, fromMessageText);
                    } else if (!silent) {
                        if (message.length() > 0) {
                            setStatus(Lang.t("Message arrived but it has no code"));
                        } else {
                            setStatus(Lang.t("No code yet — number still waiting"));
                        }
                    }
                } catch (Exception e) {
                    if (!silent) {
                        setStatus(Lang.tf("Could not reach the server — %s", diag(e)));
                    }
                }
            }
        });
    }

    /** A code landed in a slot: show it in the card (switch to that
     *  slot), copy it, notify, count it, and stop polling that slot. */
    private void onOtpArrived(final Slot slot, final int slotIdx,
            final String code, final boolean fromMessageText) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (slot.otp.length() > 0) return; // already handled
                slot.otp = code;
                // Group 5: history save is gated by BOTH the arrival
                // toggle (rule 1) and the history toggle (rule 4).
                // 6.1.4: the service is the one the number is BOUND
                // to — not whatever service happens to be chosen
                // when the code arrives.
                if (AgentPrefs.historyOn(MainActivity.this)
                        && AgentPrefs.arrivalOn(MainActivity.this)) {
                    String svc = slot.service.length() > 0
                            ? ("facebook".equals(slot.service)
                                    ? "Facebook" : "WhatsApp")
                            : SERVICE_NAMES[chosenService];
                    OtpHistoryStore.record(MainActivity.this, slot.number,
                            code, svc);
                }
                AgentLog.append(MainActivity.this,
                        Lang.tf("Code %s arrived for +%s", code, slot.number)
                                + (fromMessageText
                                        ? " — " + Lang.t("from message text") : ""));
                slot.status = Lang.t("Code arrived ✓");
                activeSlot = slotIdx;
                renderSlots();
                // 6.1.3: the strip pulses once — real, a code
                // actually arrived (never decorative motion).
                if (fbNumberStrip != null) {
                    fbNumberStrip.animate().scaleX(1.03f).scaleY(1.03f)
                            .setDuration(140)
                            .withEndAction(new Runnable() {
                                @Override
                                public void run() {
                                    fbNumberStrip.animate().scaleX(1f).scaleY(1f)
                                            .setDuration(160).start();
                                }
                            }).start();
                }
                copyText(code, Lang.tf("Code arrived and copied: %s", code));
                Log.d("TakerOtpAutoCopy", "AUTO-COPY-CODE " + code);
                setStatus(Lang.tf("Code arrived for number +%s", slot.number));
                notifyOtp(slot, code);
                // Group 5: the number did its job. Offer the next one
                // from the strongest range - or take it automatically
                // (opt-in only, and only because a code arrived).
                if (AgentPrefs.autoTakeOn(MainActivity.this)) {
                    AgentLog.append(MainActivity.this,
                            Lang.tf("Auto-take: code arrived for +%s - taking a new number in 15s", slot.number));
                    changeTabNumber();
                } else if (AgentPrefs.offerNextOn(MainActivity.this)) {
                    AgentLog.append(MainActivity.this,
                            Lang.tf("Offered next number from strongest range for +%s", slot.number));
                    toast(Lang.t("Next number ready from strongest range - ")
                            + Lang.t("tap Get Number"));
                }
                // Group 5: forward is gated by the arrival toggle (rule 1).
                if (AgentPrefs.arrivalOn(MainActivity.this)) {
                    bg().execute(new Runnable() {
                        @Override
                        public void run() {
                            String token = SettingsActivity.tgToken(MainActivity.this);
                            String chat = SettingsActivity.tgChatId(MainActivity.this);
                            if (token.length() > 0 && chat.length() > 0) {
                                boolean ok = TelegramForward.sendViaBot(token, chat,
                                        Lang.tf("Code %s arrived for +%s", code, slot.number));
                                if (ok) {
                                    AgentPrefs.setLastForwardMs(MainActivity.this,
                                            System.currentTimeMillis());
                                    AgentLog.append(MainActivity.this,
                                            Lang.tf("Code %s forwarded to Telegram", code));
                                } else {
                                    AgentLog.append(MainActivity.this,
                                            Lang.tf("Telegram forward failed for code %s", code));
                                }
                            }
                        }
                    });
                }
            }
        });
    }

    /** Push the arrival to the user like the originals do: a
     *  notification with a copy action. Best-effort on API 33+ (no
     *  runtime permission is requested; without it the notification
     *  is silently dropped — auto-copy still delivers). */
    private void notifyOtp(Slot slot, String code) {
        try {
            NotificationManager nm = (NotificationManager)
                    getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        OTP_CHANNEL_ID, Lang.t("Code arrivals"),
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription(Lang.t("Alert when a new code arrives."));
                nm.createNotificationChannel(ch);
            }
            Intent openApp = new Intent(this, MainActivity.class);
            openApp.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                    | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent pi = PendingIntent.getActivity(
                    this, 0, openApp, flags);
            Intent copy = new Intent(CopyReceiver.ACTION_COPY_OTP);
            copy.putExtra(CopyReceiver.EXTRA_CODE, code);
            PendingIntent copyPi = PendingIntent.getBroadcast(
                    this, slot.number.hashCode(), copy, flags);
            Notification.Builder b;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                b = new Notification.Builder(this, OTP_CHANNEL_ID);
            } else {
                b = new Notification.Builder(this);
            }
            Notification n = b
                    .setContentTitle(Lang.t("Code arrived"))
                    .setContentText(Lang.tf("%s — Number +%s", code, slot.number))
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentIntent(pi)
                    .addAction(0, Lang.t("Copy Code"), copyPi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(3000 + Math.abs(slot.number.hashCode()) % 1000, n);
        } catch (Exception ignored) {}
    }

    /** Delete every slot number, one by one, using the same delete
     *  API flow as deleteNumber() (resolve id, POST /api/numbers/delete). */
    /** Edit the active tab's saved name + password (local only, kept
     *  in prefs per slot index). Plain framework dialog, no new libs. */
    private void editTabDetails() {
        final Slot s = slots[activeSlot];
        if (!s.hasNumber()) {
            toast(Lang.t("No number in this tab yet"));
            return;
        }
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), dp(8), dp(16), dp(8));
        final android.widget.EditText nameIn = new android.widget.EditText(this);
        nameIn.setHint(Lang.t("Name for this tab"));
        nameIn.setText(NumTools.getSlotName(this, activeSlot));
        nameIn.setSingleLine(true);
        final android.widget.EditText passIn = new android.widget.EditText(this);
        passIn.setHint(Lang.t("Password for this tab"));
        passIn.setText(NumTools.getSlotPass(this, activeSlot));
        passIn.setSingleLine(true);
        passIn.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(nameIn);
        form.addView(passIn);
        UiKit.dialogBuilder(this)
                .setTitle(Lang.tf("Tab Details — Tab %d", activeSlot + 1))
                .setView(form)
                .setPositiveButton(Lang.t("Save"), new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        NumTools.setSlotName(MainActivity.this, activeSlot,
                                nameIn.getText().toString().trim());
                        NumTools.setSlotPass(MainActivity.this, activeSlot,
                                passIn.getText().toString().trim());
                        renderSlots();
                        toast(Lang.t("Tab details saved"));
                    }
                })
                .setNegativeButton(Lang.t("Cancel"), null)
                .show();
    }

    /** Change number = delete this tab's number, then take a new one. */
    private void changeTabNumber() {
        final Slot s = slots[activeSlot];
        if (!s.hasNumber()) {
            toast(Lang.t("No number in this tab yet"));
            return;
        }
        setStatus(Lang.t("Changing number — deleting the old one first"));
        deleteNumber();
        // deleteNumber() runs in the background (list + delete calls,
        // ~6 s throttle each); take the new number after a delay so
        // the delete reaches the server first.
        uiHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                getNumberManual();
            }
        }, 15000);
    }

    private void deleteNumber() {
        final Slot slot = slots[activeSlot];
        if (!slot.hasNumber()) {
            toast(Lang.t("No number to delete"));
            return;
        }
        setStatus(Lang.t("Deleting number"));
        bg().execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String id = slot.numberId;
                    if (id.length() == 0) {
                        // Resolve the id from the live list.
                        ApiClient.Result rl = api.takerGet("/api/numbers/list", true);
                        if (rl.code == 200) {
                            JSONObject j = new JSONObject(rl.body);
                            JSONArray arr = j.optJSONArray("numbers");
                            if (arr != null) {
                                for (int i = 0; i < arr.length(); i++) {
                                    JSONObject o = arr.optJSONObject(i);
                                    if (o != null && slot.number.equals(
                                            o.optString("number", ""))) {
                                        id = String.valueOf(o.optInt("id", 0));
                                        break;
                                    }
                                }
                            }
                        }
                    }
                    if (id.length() == 0 || "0".equals(id)) {
                        setStatus(Lang.t("Could not find the number in your account"));
                        return;
                    }
                    String body = "{\"number_id\":" + id + "}";
                    ApiClient.Result r = api.takerPost(
                            "/api/numbers/delete", body, true);
                    if (r.code == 200) {
                        slot.number = "";
                        slot.numberId = "";
                        slot.country = "";
                        slot.operator = "";
                        slot.otp = "";
                        slot.status = "";
                        NumTools.setSlotName(MainActivity.this, activeSlot, "");
                        NumTools.setSlotPass(MainActivity.this, activeSlot, "");
                        // Point the card at the first remaining number.
                        for (int i = 0; i < 3; i++) {
                            if (slots[i].hasNumber()) {
                                activeSlot = i;
                                break;
                            }
                        }
                        setStatus(Lang.t("Number deleted"));
                        renderSlots();
                    } else {
                        setStatus(Lang.tf("Could not delete the number (error %d)", r.code));
                    }
                } catch (Exception e) {
                    setStatus(Lang.tf("Could not reach the server — %s", diag(e)));
                }
            }
        });
    }
}
