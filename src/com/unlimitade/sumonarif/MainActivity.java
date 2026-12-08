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
 *   service + range chip → "Get Number Manually" → ONE live card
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
    private static final String ACC_CENTER_URL =
            "https://accountscenter.facebook.com";
    private static final String[] VARIANT_NAMES = {
            "Facebook", "Facebook Signup", "Facebook Basic", "Instagram"};
    private static final String[] VARIANT_URLS = {
            "https://m.facebook.com",
            "https://m.facebook.com/reg",
            "https://mbasic.facebook.com",
            "https://www.instagram.com"};
    private static final String DESKTOP_UA = "Mozilla/5.0 (X11; Linux x86_64) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0.0.0 Safari/537.36";
    private static final String MOBILE_UA = "Mozilla/5.0 (Linux; Android 13; Pixel 6) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/120.0 Mobile Safari/537.36";
    private static final int REQ_FILE_CHOOSER = 7101;
    private static final long POLL_TICK_MS = 8000;
    private static final String OTP_CHANNEL_ID = "taker_otp_arrival";

    private static final int BLUE = 0xFF2563EB;
    private static final int BLUE_DARK = 0xFF1D4ED8;
    // 6.1.0: theme-able — Theme sets these in onCreate (dark or light).
    private static int INK = 0xFF0F172A;
    private static int GRAY = 0xFF64748B;
    private static int LINE = 0xFFE2E8F0;
    private static int BG = 0xFFF8FAFC;
    private static int CHIP_OFF = 0xFFE2E8F0;
    private static final int GREEN = 0xFF16A34A;

    private ApiClient api;
    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler uiHandler = new Handler(Looper.getMainLooper());

    // Live number slots (max 3). Tabs ARE these slots — no empty tabs.
    private static class Slot {
        String number = "";
        String numberId = "";
        String country = "";
        String operator = "";
        String status = "";
        String otp = "";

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

    // Views.
    private LinearLayout chipsRow;
    private Button[] chipBtns = new Button[0];
    private Button[] serviceBtns = new Button[2];
    private TextView cardNumberView;
    private TextView cardMetaView;
    private TextView cardOtpView;
    private LinearLayout tabsRow;
    private Button clearAllBtn;
    private Button tabDetailsBtn;
    private Button changeNumBtn;
    private WebView webView;
    private Button mainDesktopBtn;
    private ValueCallback<Uri[]> fileChooserCallback;
    private TextView overlayStateView;
    private LinearLayout overlayRow;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        // 6.1.0: apply the saved theme before building the layout.
        BG = Theme.bg(this);
        INK = Theme.ink(this);
        GRAY = Theme.gray(this);
        LINE = Theme.line(this);
        CHIP_OFF = Theme.chipOff(this);
        setContentView(buildMainLayout());
        api = new ApiClient();
        ProxyPrefs.applyTo(api, this);
        restoreLiveNumbers();
        pickStrongestRange();
        // Group 5: daily summary, once per day on launch (toggle-gated
        // inside - does nothing unless the user turned it on).
        AutomationActivity.maybeDailySummary(this);
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshOverlayState();
        loadPendingCustomUrl();
        // Group 5: Agent chat handoff - a command the user gave the
        // agent in the Agent tab. Read it, clear it first (so it can
        // never run twice), then run the real method.
        String pending = AgentPrefs.getPendingCommand(this);
        if (pending.length() > 0) {
            AgentPrefs.clearPendingCommand(this);
            runAgentCommand(pending);
        }
        String cp = NumTools.consolePrefix(this);
        if (cp.length() > 0) {
            selectedChipPrefix = cp;
            paintChips();
            setStatus("Range selected from console: " + cp);
        }
    }

    /** Group 5: run one command handed off from the Agent chat.
     *  The chat already told the user the work started; the outcome
     *  is verified against the REAL slot state after the async work
     *  should have finished, and logged to AgentLog. Nothing here
     *  claims "done" before the real method ran. */
    private void runAgentCommand(String cmd) {
        if ("get_number".equals(cmd) || cmd.startsWith("get_number:")) {
            final int before = countLiveSlots();
            String svc = "";
            if (cmd.startsWith("get_number:")) {
                svc = cmd.substring("get_number:".length());
            }
            if ("facebook".equals(svc) || "whatsapp".equals(svc)) {
                chosenService = "facebook".equals(svc) ? 0 : 1;
                selectedChipPrefix = "";
                paintServices();
                pickStrongestRange();
                AgentLog.append(this,
                        "Agent chat: taking a "
                        + ("facebook".equals(svc) ? "Facebook" : "WhatsApp")
                        + " number - waiting for the strongest range");
                uiHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        getNumberManual();
                    }
                }, 12000);
                uiHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        verifyAgentNumber(before);
                    }
                }, 27000);
            } else {
                AgentLog.append(this, "Agent chat: taking a new number");
                getNumberManual();
                uiHandler.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        verifyAgentNumber(before);
                    }
                }, 22000);
            }
        } else if ("delete_number".equals(cmd)) {
            int filled = firstFilledSlot();
            if (filled < 0) {
                AgentLog.append(this, "Agent chat: no number to delete");
                toast("No number to delete");
                return;
            }
            activeSlot = filled;
            final String num = slots[filled].number;
            AgentLog.append(this, "Agent chat: deleting +" + num);
            deleteNumber();
            uiHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (slotHasNumber(num)) {
                        AgentLog.append(MainActivity.this,
                                "Agent chat: could not delete +" + num
                                + " - see the status line");
                    } else {
                        AgentLog.append(MainActivity.this,
                                "Agent chat: number +" + num + " deleted");
                    }
                }
            }, 18000);
        } else if ("change_number".equals(cmd)) {
            int filled = firstFilledSlot();
            if (filled < 0) {
                AgentLog.append(this, "Agent chat: no number to change");
                toast("No number to change");
                return;
            }
            activeSlot = filled;
            final String num = slots[filled].number;
            AgentLog.append(this, "Agent chat: changing number +" + num);
            changeTabNumber();
            uiHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (slotHasNumber(num)) {
                        AgentLog.append(MainActivity.this,
                                "Agent chat: could not change +" + num
                                + " - see the status line");
                    } else {
                        AgentLog.append(MainActivity.this,
                                "Agent chat: number changed (old +" + num
                                + " gone)");
                    }
                }
            }, 40000);
        } else if ("clear_tabs".equals(cmd)) {
            AgentLog.append(this, "Agent chat: clearing all tabs");
            clearAllTabs();
            uiHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (countLiveSlots() == 0) {
                        AgentLog.append(MainActivity.this,
                                "Agent chat: all tabs cleared");
                    } else {
                        AgentLog.append(MainActivity.this,
                                "Agent chat: could not clear all tabs - "
                                + "see the status line");
                    }
                }
            }, 35000);
        } else {
            AgentLog.append(this,
                    "Agent chat: unknown command ignored: " + cmd);
        }
    }

    /** Delayed outcome check for a get-number command: a new number
     *  is really there only if the live slot count grew. */
    private void verifyAgentNumber(int before) {
        if (countLiveSlots() > before) {
            AgentLog.append(this, "Agent chat: new number received");
        } else {
            AgentLog.append(this,
                    "Agent chat: could not get a number - "
                    + "see the status line");
        }
    }

    private int firstFilledSlot() {
        for (int i = 0; i < 3; i++) {
            if (slots[i].hasNumber()) return i;
        }
        return -1;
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
        bg.shutdownNow();
        super.onDestroy();
    }

    // ---------- Modern single-flow layout ----------

    private View buildMainLayout() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG);
        int pad = dp(16);
        root.setPadding(pad, dp(8), pad, dp(8));

        // 6.1.0: no title, no permanent status line - he knows what app
        // he is in, and status is a transient toast only (see setStatus).
        // Toolbar: one small real action (clear the WebView's cookies +
        // cache to start a fresh signup), right-aligned. (No Facebook
        // button here — Facebook is already the service selector below.)
        // 6.1.0: scrollable toolbar - six small buttons with icons
        // must never push each other off a narrow screen.
        android.widget.HorizontalScrollView toolScroll =
                new android.widget.HorizontalScrollView(this);
        toolScroll.setHorizontalScrollBarEnabled(false);
        toolScroll.setFillViewport(true);
        toolScroll.setPadding(0, 0, 0, dp(8));
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.END);
        toolbar.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        Button toolsBtn = makePillButton("Tools", Theme.card(this), INK);
        UiKit.setIcon(toolsBtn, this, "grid", INK, 12);
        toolsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ToolsActivity.class));
            }
        });
        toolbar.addView(toolsBtn);
        Button consoleBtn = makePillButton("Ranges", Theme.card(this), INK);
        UiKit.setIcon(consoleBtn, this, "signal", INK, 12);
        consoleBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, ConsoleActivity.class));
            }
        });
        toolbar.addView(consoleBtn);
        Button historyBtn = makePillButton("History", Theme.card(this), INK);
        UiKit.setIcon(historyBtn, this, "clock", INK, 12);
        historyBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, OtpHistoryActivity.class));
            }
        });
        toolbar.addView(historyBtn);
        Button tempMailBtn = makePillButton("Temp Mail", Theme.card(this), INK);
        UiKit.setIcon(tempMailBtn, this, "mail", INK, 12);
        tempMailBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this, TempMailActivity.class));
            }
        });
        toolbar.addView(tempMailBtn);
        Button menuBtn = makePillButton("•••", Theme.card(this), INK);
        UiKit.setIcon(menuBtn, this, "menu", INK, 12);
        menuBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                        && !Settings.canDrawOverlays(MainActivity.this)) {
                    toastLong("Floating menu needs the “Display over other apps” permission — "
                            + "tap “Grant Permission” first");
                    grantOverlay();
                    return;
                }
                Intent i = new Intent(MainActivity.this, FloatMenuService.class);
                i.setAction(FloatMenuService.ACTION_SHOW);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(i);
                } else {
                    startService(i);
                }
            }
        });
        toolbar.addView(menuBtn);
        Button clearBtn = makePillButton(Lang.get(this, "clear_web"), Theme.card(this), INK);
        UiKit.setIcon(clearBtn, this, "broom", INK, 12);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearWebData();
            }
        });
        toolbar.addView(clearBtn);
        toolScroll.addView(toolbar);
        root.addView(toolScroll);

        // Service segmented control - compact centered pair, not
        // two half-page bars.
        LinearLayout svcRow = new LinearLayout(this);
        svcRow.setOrientation(LinearLayout.HORIZONTAL);
        svcRow.setGravity(Gravity.CENTER_HORIZONTAL);
        svcRow.setPadding(0, 0, 0, dp(6));
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            Button b = makePillButton(SERVICE_NAMES[i], Theme.card(this), INK);
            // 6.1.0: real brand icon on the service button itself.
            UiKit.setBrandIcon(b, this,
                    i == 0 ? "ic_float_facebook" : "ic_float_whatsapp", 16);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (chosenService != idx) {
                        chosenService = idx;
                        selectedChipPrefix = "";
                        paintServices();
                        pickStrongestRange();
                    }
                }
            });
            serviceBtns[i] = b;
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT,
                    LinearLayout.LayoutParams.WRAP_CONTENT);
            slp.setMargins(0, 0, dp(4), 0);
            b.setLayoutParams(slp);
            svcRow.addView(b);
        }
        root.addView(svcRow);
        paintServices();

        // 6.1.0: no "Service: ... Strongest range" line - the selected
        // service button and the highlighted first chip already show it.
        // Range chips - ONE compact horizontally-swipeable strip
        // (single row, swipe left/right for all ranges), not a grid
        // filling the page. chipsRow is the single strip inside it.
        android.widget.HorizontalScrollView chipsScroll =
                new android.widget.HorizontalScrollView(this);
        chipsScroll.setHorizontalScrollBarEnabled(false);
        chipsScroll.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        chipsScroll.setPadding(0, 0, 0, dp(6));
        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.HORIZONTAL);
        chipsRow.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        chipsScroll.addView(chipsRow);
        root.addView(chipsScroll);

        // Manual range input: type a range prefix (digits) and use it
        // for "Get Number Manually" instead of a chip.
        LinearLayout rangeRow = new LinearLayout(this);
        rangeRow.setOrientation(LinearLayout.HORIZONTAL);
        rangeRow.setPadding(0, 0, 0, dp(6));
        final android.widget.EditText rangeInput =
                new android.widget.EditText(this);
        rangeInput.setHint("Range prefix, e.g. 38267");
        rangeInput.setTextSize(12);
        rangeInput.setInputType(
                android.text.InputType.TYPE_CLASS_NUMBER);
        rangeInput.setSingleLine(true);
        LinearLayout.LayoutParams rip = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        rangeInput.setLayoutParams(rip);
        rangeRow.addView(rangeInput);
        Button rangeBtn = makePillButton("Use Range", CHIP_OFF, INK);
        UiKit.setIcon(rangeBtn, this, "signal", INK, 12);
        rangeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String p = rangeInput.getText().toString().trim();
                if (p.length() == 0) {
                    toast("Type a range prefix first");
                    return;
                }
                selectedChipPrefix = p;
                paintChips();
                setStatus("Selected range: " + p);
            }
        });
        rangeRow.addView(rangeBtn);
        root.addView(rangeRow);
        // Manual get-number - compact, centered, wrap-content:
        // NOT a giant full-width bar.
        Button getBtn = makePillButton(Lang.get(this, "get_number"), BLUE, 0xFFFFFFFF);
        getBtn.setTextSize(11);
        getBtn.setPadding(dp(10), dp(5), dp(10), dp(5));
        UiKit.setIcon(getBtn, this, "phone", 0xFFFFFFFF, 14);
        getBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getNumberManual();
            }
        });
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        getBtn.setLayoutParams(glp);
        root.addView(getBtn);

        // ONE live-number card - COMPACT: one line for number + OTP,
        // one short detail line, small buttons. Minimal height.
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg());
        card.setPadding(dp(8), dp(6), dp(8), dp(6));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, dp(8), 0, dp(4));
        card.setLayoutParams(clp);

        // Top row: number (left, smaller) + OTP inline (right, small).
        LinearLayout topRow = new LinearLayout(this);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        cardNumberView = new TextView(this);
        cardNumberView.setText(Lang.get(this, "no_number_yet"));
        cardNumberView.setTextSize(13);
        cardNumberView.setTextColor(INK);
        cardNumberView.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        cardNumberView.setLayoutParams(nlp);
        topRow.addView(cardNumberView);

        cardOtpView = new TextView(this);
        cardOtpView.setText("OTP: —");
        cardOtpView.setTextSize(12);
        cardOtpView.setTextColor(BLUE_DARK);
        cardOtpView.setTypeface(null, android.graphics.Typeface.BOLD);
        topRow.addView(cardOtpView);
        card.addView(topRow);

        // ONE short detail line: country • operator • status.
        cardMetaView = new TextView(this);
        cardMetaView.setTextSize(11);
        cardMetaView.setTextColor(GRAY);
        cardMetaView.setPadding(0, dp(2), 0, dp(4));
        card.addView(cardMetaView);

        // 6.1.1: COPY NUMBER / COPY CODE / DELETE NUMBER are gone for
        // good — the number and the code copy themselves when they
        // arrive, and a new request replaces the number. Only TAB
        // DETAILS and CHANGE NUMBER remain on the card.
        LinearLayout cardActions2 = new LinearLayout(this);
        cardActions2.setOrientation(LinearLayout.HORIZONTAL);
        cardActions2.setGravity(Gravity.CENTER_HORIZONTAL);
        tabDetailsBtn = makePillButton("Tab Details", CHIP_OFF, INK);
        UiKit.setIcon(tabDetailsBtn, this, "list", INK, 12);
        tabDetailsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                editTabDetails();
            }
        });
        changeNumBtn = makePillButton("Change Number", CHIP_OFF, INK);
        UiKit.setIcon(changeNumBtn, this, "swap", INK, 12);
        changeNumBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                changeTabNumber();
            }
        });
        addCompact(cardActions2, tabDetailsBtn);
        addCompact(cardActions2, changeNumBtn);
        card.addView(cardActions2);
        root.addView(card);


        // Slot tabs — only slots that hold a number. No empty tabs.
        tabsRow = new LinearLayout(this);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        tabsRow.setGravity(Gravity.CENTER_HORIZONTAL);
        tabsRow.setPadding(0, 0, 0, dp(4));
        tabsRow.setVisibility(View.GONE);
        root.addView(tabsRow);
        // Clear all tabs: delete every slot number, same delete API
        // flow as deleteNumber(). Only visible when a tab exists.
        clearAllBtn = makePillButton("Clear All Tabs", 0xFFFEE2E2, 0xFFB91C1C);
        UiKit.setIcon(clearAllBtn, this, "close", 0xFFB91C1C, 12);
        clearAllBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearAllTabs();
            }
        });
        clearAllBtn.setVisibility(View.GONE);
        // 6.1.0: compact centered pill like every other button —
        // it used to stretch full-width (996px on a 1080px screen).
        LinearLayout.LayoutParams calp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        calp.gravity = Gravity.CENTER_HORIZONTAL;
        clearAllBtn.setLayoutParams(calp);
        root.addView(clearAllBtn);

        // Floating windows — the real sites, actually floating. Placed
        // ABOVE the WebView so they can never be pushed off-screen.
        // 6.1.0: no label line - the site buttons are self-explanatory.
        // One swipeable strip (like the ranges): five compact buttons
        // with their real icons - the fifth is the Temp Mail window
        // (taker://tempmail opens the mail-services list window).
        android.widget.HorizontalScrollView floatScroll =
                new android.widget.HorizontalScrollView(this);
        floatScroll.setHorizontalScrollBarEnabled(false);
        floatScroll.setFillViewport(true);
        floatScroll.setPadding(0, 0, 0, dp(4));
        LinearLayout floatRow = new LinearLayout(this);
        floatRow.setOrientation(LinearLayout.HORIZONTAL);
        floatRow.setGravity(Gravity.CENTER_HORIZONTAL);
        floatRow.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT));
        String[] floatNames = {"Facebook", "Instagram", "Gmail", "TikTok",
                "Temp Mail"};
        String[] floatUrls = {"https://m.facebook.com",
                "https://www.instagram.com",
                "https://mail.google.com/mail/mu/mp/11/",
                "https://m.tiktok.com",
                "taker://tempmail"};
        String[] floatDescs = {"float_facebook", "float_instagram",
                "float_gmail", "float_tiktok", "float_mail"};
        for (int i = 0; i < 5; i++) {
            final String floatTitle = floatNames[i];
            final String url = floatUrls[i];
            Button b = makePillButton(floatTitle, Theme.card(this), INK);
            b.setContentDescription(floatDescs[i]);
            if (i < 4) {
                UiKit.setBrandIcon(b, this, "ic_" + floatDescs[i], 16);
            } else {
                UiKit.setIcon(b, this, "mail", INK, 14);
            }
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openFloat(floatTitle, url);
                }
            });
            addCompact(floatRow, b);
        }
        floatScroll.addView(floatRow);
        root.addView(floatScroll);

        // Permission row — stacked vertically so the button can never be
        // cut at the screen edge. Hidden entirely once permission is
        // granted (6.0.2 audit): it only announced a background state.
        overlayRow = new LinearLayout(this);
        overlayRow.setOrientation(LinearLayout.VERTICAL);
        overlayRow.setGravity(Gravity.CENTER_HORIZONTAL);
        overlayRow.setPadding(0, 0, 0, dp(4));
        overlayStateView = new TextView(this);
        overlayStateView.setText("Floating window permission: checking");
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
        root.addView(overlayRow);

        // Facebook window (in-app) — the main working surface, with its
        // tools attached in the header: TOOLS opens the organized
        // Facebook Tools screen (Cookies / Account / Browser /
        // Authenticator). The floating Facebook window stays as well
        // (its own button in the floating row above) — the user wants
        // BOTH the in-app window and the floating window.
        LinearLayout webHeader = new LinearLayout(this);
        webHeader.setOrientation(LinearLayout.HORIZONTAL);
        webHeader.setGravity(Gravity.CENTER_VERTICAL);
        webHeader.setPadding(0, 0, 0, dp(4));
        TextView webLabel = new TextView(this);
        webLabel.setText("Facebook");
        webLabel.setTextSize(13);
        webLabel.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        webLabel.setTextColor(INK);
        Drawable fbBrand = UiKit.brandIcon(this, "ic_float_facebook", 16);
        if (fbBrand != null) {
            webLabel.setCompoundDrawables(fbBrand, null, null, null);
            webLabel.setCompoundDrawablePadding(dp(4));
        }
        LinearLayout.LayoutParams webLabelLp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        webLabel.setLayoutParams(webLabelLp);
        Button fbToolsBtn = makePillButton("FB Tools", Theme.card(this), INK);
        UiKit.setIcon(fbToolsBtn, this, "gear", INK, 12);
        fbToolsBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                startActivity(new Intent(MainActivity.this,
                        FbToolsActivity.class));
            }
        });
        webHeader.addView(webLabel);
        webHeader.addView(fbToolsBtn);
        root.addView(webHeader);

        // ---- In-app Facebook window tools (6.1.1): EVERYTHING Facebook
        // needs, as small buttons inside the window itself — the same
        // tools as Facebook Tools, acting on this WebView right now
        // (cookies / UID / device / site variant / Accounts Center /
        // desktop mode / TOTP / presets). The full organized screen
        // (Load URL field, saved cookie sets) stays one tap away on
        // FB Tools in the header above. The numbers provider (service,
        // ranges, Get Number Manually, live card, tabs) is the top of
        // this same screen — one window, everything Facebook needs. ----
        android.widget.HorizontalScrollView fbToolsScroll =
                new android.widget.HorizontalScrollView(this);
        fbToolsScroll.setHorizontalScrollBarEnabled(false);
        fbToolsScroll.setPadding(0, 0, 0, dp(4));
        LinearLayout fbToolsBar = new LinearLayout(this);
        fbToolsBar.setOrientation(LinearLayout.HORIZONTAL);
        fbToolsBar.setGravity(Gravity.CENTER_VERTICAL);
        addCompact(fbToolsBar, fbToolBtn("Save Cookies", "cookie",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { saveMainFbCookies(); }
                }));
        addCompact(fbToolsBar, fbToolBtn("Read Cookies", "eye",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { readMainFbCookies(); }
                }));
        addCompact(fbToolsBar, fbToolBtn("Copy UID", "link",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { copyMainFbUid(); }
                }));
        addCompact(fbToolsBar, fbToolBtn("Copy Device Info", "info",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { copyMainDeviceInfo(); }
                }));
        addCompact(fbToolsBar, fbToolBtn("Site", "refresh",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { cycleVariant(); }
                }));
        addCompact(fbToolsBar, fbToolBtn("Acc Center", "user",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { openMainAccCenter(); }
                }));
        mainDesktopBtn = fbToolBtn("Desktop Mode", "globe",
                new View.OnClickListener() {
                    @Override public void onClick(View v) { toggleMainDesktop(); }
                });
        addCompact(fbToolsBar, mainDesktopBtn);
        addCompact(fbToolsBar, fbToolBtn("TOTP", "key",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(MainActivity.this,
                                TotpActivity.class));
                    }
                }));
        addCompact(fbToolsBar, fbToolBtn("Presets", "list",
                new View.OnClickListener() {
                    @Override public void onClick(View v) {
                        startActivity(new Intent(MainActivity.this,
                                SignupPresetsActivity.class));
                    }
                }));
        paintMainDesktopBtn();
        fbToolsScroll.addView(fbToolsBar);
        root.addView(fbToolsScroll);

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
        ws.setUserAgentString(webToolsPrefs().getBoolean("web_desktop_ua", false)
                ? DESKTOP_UA : SettingsActivity.resolveUa(this));
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                setStatus("Facebook page ready — fill in the details yourself");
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
                        Intent.createChooser(i, "Choose a photo"), REQ_FILE_CHOOSER);
                return true;
            }
        });
        loadStartUrl();
        // WebView navigation: Home reloads the start URL/variant,
        // Back goes back in the WebView history when possible.
        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        navRow.setGravity(Gravity.CENTER_HORIZONTAL);
        navRow.setPadding(0, dp(4), 0, dp(4));
        Button homeBtn = makePillButton("Home", Theme.card(this), INK);
        UiKit.setIcon(homeBtn, this, "home", INK, 12);
        homeBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                loadStartUrl();
            }
        });
        Button backBtn = makePillButton("Back", Theme.card(this), INK);
        UiKit.setIcon(backBtn, this, "back", INK, 12);
        backBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (webView.canGoBack()) webView.goBack();
            }
        });
        addCompact(navRow, homeBtn);
        addCompact(navRow, backBtn);
        root.addView(navRow);
        root.addView(webView);

        return root;
    }

    private SharedPreferences webToolsPrefs() {
        return getSharedPreferences("taker_tools_web", MODE_PRIVATE);
    }

    /** One small compact tool button for the in-app Facebook window. */
    private Button fbToolBtn(String label, String iconKind,
                             View.OnClickListener onClick) {
        Button b = makePillButton(label, Theme.card(this), INK);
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
    private void saveMainFbCookies() {
        String c = mainFbCookies();
        if (c.length() == 0) {
            toastLong("No Facebook cookies — log in to Facebook first");
            return;
        }
        String name = "Facebook " + new java.text.SimpleDateFormat(
                "yyyy-MM-dd HH:mm", java.util.Locale.US)
                .format(new java.util.Date());
        webToolsPrefs().edit().putString("cookie_" + name, c).apply();
        toast("Cookie set saved: " + name);
    }

    private void readMainFbCookies() {
        String c = mainFbCookies();
        if (c.length() == 0) {
            toastLong("No Facebook cookies — log in to Facebook first");
            return;
        }
        copyText(c, "Cookies copied (" + c.length() + " chars)");
    }

    /** Parse the c_user cookie value (= the Facebook user id). */
    private void copyMainFbUid() {
        String c = mainFbCookies();
        if (c.length() == 0) {
            toastLong("Log in to Facebook first");
            return;
        }
        for (String part : c.split(";")) {
            String p = part.trim();
            if (p.startsWith("c_user=")) {
                String uid = p.substring("c_user=".length()).trim();
                if (uid.length() > 0) {
                    copyText(uid, "UID copied: " + uid);
                    return;
                }
            }
        }
        toastLong("Log in to Facebook first");
    }

    private void copyMainDeviceInfo() {
        String info = "Model: " + android.os.Build.MODEL
                + "\nManufacturer: " + android.os.Build.MANUFACTURER
                + "\nAndroid: " + android.os.Build.VERSION.RELEASE
                + " (SDK " + android.os.Build.VERSION.SDK_INT + ")"
                + "\nDevice: " + android.os.Build.DEVICE
                + "\nBrand: " + android.os.Build.BRAND;
        copyText(info, "Device info copied");
    }

    /** Cycle the Facebook site variant and load it right now. */
    private void cycleVariant() {
        String cur = webToolsPrefs().getString("fb_variant", FB_SIGNUP_URL);
        int idx = 0;
        for (int i = 0; i < VARIANT_URLS.length; i++) {
            if (VARIANT_URLS[i].equals(cur)) { idx = i; break; }
        }
        idx = (idx + 1) % VARIANT_URLS.length;
        webToolsPrefs().edit()
                .putString("fb_variant", VARIANT_URLS[idx])
                .remove("fb_custom_url").apply();
        toast(VARIANT_NAMES[idx] + " — loading now");
        loadStartUrl();
    }

    private void openMainAccCenter() {
        webToolsPrefs().edit()
                .putString("fb_custom_url", ACC_CENTER_URL).apply();
        toast("Accounts Center — loading now");
        loadStartUrl();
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
        mainDesktopBtn.setText(on ? "Desktop Mode: ON" : "Desktop Mode: OFF");
        mainDesktopBtn.setBackground(on
                ? pillBg(BLUE) : pillBg(Theme.card(this)));
        mainDesktopBtn.setTextColor(on ? 0xFFFFFFFF : INK);
        UiKit.setIcon(mainDesktopBtn, this, "globe",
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

    private GradientDrawable cardBg() {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.RECTANGLE);
        d.setCornerRadius(dp(16));
        d.setColor(Theme.card(this));
        d.setStroke(dp(1), LINE);
        return d;
    }

    // 6.0.2: small compact buttons — same size everywhere, no oversized
    // pills dominating the screen. 6.1.0: smaller still (11sp).
    private Button makePillButton(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(11);
        b.setTextColor(fg);
        b.setBackground(pillBg(bg));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(6), dp(4), dp(6), dp(4));
        return b;
    }

    private void paintServices() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 2; i++) {
                    boolean sel = (i == chosenService);
                    serviceBtns[i].setBackground(sel
                            ? pillBg(BLUE) : pillBgStroke(Theme.card(MainActivity.this), LINE));
                    serviceBtns[i].setTextColor(
                            sel ? 0xFFFFFFFF : INK);
                }
            }
        });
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
            toast("Nothing to copy");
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
            toast("Copy failed");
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

    private static String extractDigits(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c >= '0' && c <= '9') out.append(c);
        }
        String d = out.toString();
        // A code is 4-8 digits; a phone number is longer. Keep the first
        // 4-8 digit run when the text mixes both.
        if (d.length() > 8) {
            java.util.regex.Matcher m =
                    java.util.regex.Pattern.compile("\\d{4,8}").matcher(s);
            if (m.find()) return m.group();
        }
        return d;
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
        toast("Web data cleared");
    }

    // ---------- Floating windows (must actually float) ----------

    private void openFloat(String title, String url) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(this)) {
            toastLong("Floating windows need the “Display over other apps” permission — "
                    + "tap “Grant Permission” first");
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
        toastLong("Opening the “Display over other apps” settings — enable it "
                + "for the app, then come back here");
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
                                "Floating window permission: not granted");
                    }
                } else {
                    overlayRow.setVisibility(View.GONE);
                }
            }
        });
    }

    // ---------- Live number slots + ONE compact card ----------

    private void renderSlots() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // Tabs ARE the slots that hold a number — no empty tabs.
                tabsRow.removeAllViews();
                int filled = 0;
                for (int i = 0; i < 3; i++) {
                    if (!slots[i].hasNumber()) continue;
                    filled++;
                    final int idx = i;
                    // 6.1.0: the tab says WHICH number it holds (last 4
                    // digits), not a bare "Tab 1" - he can tell the
                    // numbers apart at a glance.
                    String num = slots[i].number;
                    String last4 = num.length() >= 4
                            ? num.substring(num.length() - 4) : num;
                    Button b = makePillButton(
                            "…" + last4
                                    + (slots[i].otp.length() > 0 ? " ✓" : ""),
                            i == activeSlot ? BLUE : CHIP_OFF,
                            i == activeSlot ? 0xFFFFFFFF : INK);
                    // 6.1.0: small compact tabs - 11sp, tight padding,
                    // wrap-content in one tight strip, never full-width.
                    b.setTextSize(11);
                    b.setPadding(dp(6), dp(3), dp(6), dp(3));
                    UiKit.setIcon(b, MainActivity.this, "hash",
                            i == activeSlot ? 0xFFFFFFFF : INK, 12);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            activeSlot = idx;
                            renderSlots();
                        }
                    });
                    addCompact(tabsRow, b);
                }
                // Group 5: the Agent tab is ALWAYS visible, even with no
                // numbers - it is how the user opens the agent. Slot tab
                // buttons still only appear for slots holding a number.
                Button agentBtn = makePillButton("Agent", CHIP_OFF, INK);
                agentBtn.setTextSize(11);
                agentBtn.setPadding(dp(6), dp(3), dp(6), dp(3));
                UiKit.setIcon(agentBtn, MainActivity.this, "robot", INK, 12);
                agentBtn.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        startActivity(new Intent(MainActivity.this,
                                AutomationActivity.class));
                    }
                });
                addCompact(tabsRow, agentBtn);
                // Group 5: snapshot for the Automation Agent screen.
                agentLiveNumbers = filled;
                agentPollActive = autoPoll && hasPendingSlot();
                agentSnapshotMs = System.currentTimeMillis();
                tabsRow.setVisibility(View.VISIBLE);
                if (clearAllBtn != null) {
                    clearAllBtn.setVisibility(filled > 0 ? View.VISIBLE : View.GONE);
                }

                Slot s = slots[activeSlot];
                if (s.hasNumber()) {
                    cardNumberView.setText("+" + s.number);
                    // ONE short detail line: country • operator • status.
                    String meta = "";
                    if (s.country.length() > 0 || s.operator.length() > 0) {
                        meta = s.country
                                + (s.operator.length() > 0
                                        ? " • " + s.operator : "");
                    } else {
                        String p = s.number.length() >= 5
                                ? s.number.substring(0, 5) + "XXX" : s.number;
                        meta = "Range: " + p;
                    }
                    String tabName = NumTools.getSlotName(MainActivity.this, activeSlot);
                    if (tabName.length() > 0) meta += " • " + tabName;
                    if (s.status.length() > 0) meta += " • " + s.status;
                    cardMetaView.setText(meta);
                    cardMetaView.setTextColor(
                            s.otp.length() > 0 ? GREEN : GRAY);
                    cardOtpView.setText("OTP: "
                            + (s.otp.length() > 0 ? s.otp : "—"));
                    cardOtpView.setTextColor(
                            s.otp.length() > 0 ? GREEN : BLUE_DARK);
                } else {
                    cardNumberView.setText(Lang.get(MainActivity.this, "no_number_yet"));
                    cardMetaView.setText("");
                    cardOtpView.setText("OTP: —");
                    cardOtpView.setTextColor(BLUE_DARK);
                }
                // 6.1.1: COPY NUMBER / COPY CODE / DELETE NUMBER no
                // longer exist — the number and code copy themselves.
                // TAB DETAILS and CHANGE NUMBER stay, enabled only
                // when a number is present (as in 6.1.0).
                boolean hasNum = s.hasNumber();
                tabDetailsBtn.setEnabled(hasNum);
                tabDetailsBtn.setAlpha(hasNum ? 1f : 0.4f);
                changeNumBtn.setEnabled(hasNum);
                changeNumBtn.setAlpha(hasNum ? 1f : 0.4f);
            }
        });
    }

    /** Build range chips from the live /api/services ranges, best first.
     *  Tapping a chip selects that range for "Get Number Manually". */
    private void buildChips() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                chipsRow.removeAllViews();
                if (liveRanges.length == 0) {
                    TextView t = new TextView(MainActivity.this);
                    t.setText("No ranges for this service right now");
                    t.setTextSize(12);
                    t.setTextColor(GRAY);
                    chipsRow.addView(t);
                    return;
                }
                // Order ranges by recent hits, best first.
                Integer[] order = new Integer[liveRanges.length];
                for (int i = 0; i < order.length; i++) order[i] = i;
                for (int i = 0; i < order.length; i++) {
                    for (int j = i + 1; j < order.length; j++) {
                        if (liveHits[order[j]] > liveHits[order[i]]) {
                            int tmp = order[i]; order[i] = order[j]; order[j] = tmp;
                        }
                    }
                }
                int n = Math.min(order.length, 6);
                chipBtns = new Button[n];
                final String[] chipPrefixes = new String[n];
                // ONE compact swipeable strip: all chips in a single
                // row inside the HorizontalScrollView - swipe left/right
                // to see them all, nothing fills the page.
                for (int k = 0; k < n; k++) {
                    final int ri = order[k];
                    final String range = liveRanges[ri];
                    final String prefix = stripX(range);
                    chipPrefixes[k] = prefix;
                    Button b = makePillButton(range, CHIP_OFF, INK);
                    b.setTextSize(11);
                    b.setPadding(dp(6), dp(3), dp(6), dp(3));
                    UiKit.setIcon(b, MainActivity.this, "signal", INK, 12);
                    LinearLayout.LayoutParams clp =
                            new LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT);
                    clp.setMargins(0, 0, dp(4), 0);
                    b.setLayoutParams(clp);
                    final int kk = k;
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            selectedChipPrefix = chipPrefixes[kk];
                            paintChips();
                            setStatus("Selected range: " + range);
                        }
                    });
                    chipBtns[k] = b;
                    chipsRow.addView(b);
                }
                if (selectedChipPrefix.length() == 0
                        && strongestPrefix.length() > 0) {
                    selectedChipPrefix = strongestPrefix;
                }
                paintChips();
            }
        });
    }

    private void paintChips() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                for (int k = 0; k < chipBtns.length; k++) {
                    String label = chipBtns[k].getText().toString();
                    String range = label.split(" ")[0];
                    boolean sel = stripX(range).equals(selectedChipPrefix);
                    chipBtns[k].setBackground(sel
                            ? pillBg(BLUE) : pillBg(CHIP_OFF));
                    chipBtns[k].setTextColor(
                            sel ? 0xFFFFFFFF : INK);
                    // 6.1.0: icon follows the selected state so it
                    // stays visible on blue and on grey alike.
                    UiKit.setIcon(chipBtns[k], MainActivity.this, "signal",
                            sel ? 0xFFFFFFFF : INK, 12);
                }
            }
        });
    }

    /** On start, restore slots from the LIVE /api/numbers/list — never
     *  from a saved cache, so nothing stale is ever shown as current.
     *  THE 5.1 FIX: monitoring starts HERE, at the end of a successful
     *  restore, so the numbers the user sees are polled from the
     *  moment they appear. */
    private void restoreLiveNumbers() {
        if (!KeyVault.hasKey()) {
            setStatus("No API key built in — numbers unavailable");
            return;
        }
        setStatus("Loading your live numbers");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result r = api.takerGet("/api/numbers/list", true);
                    if (r.code != 200) {
                        setStatus("Could not load numbers (error " + r.code + ")");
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
                        setStatus("Loaded " + n + " live numbers from your account");
                    } else {
                        setStatus("No numbers assigned to you right now");
                    }
                    if (n == 0 && NumTools.autoNumOn(MainActivity.this)) {
                        if (selectedChipPrefix.length() > 0
                                || strongestPrefix.length() > 0
                                || NumTools.consolePrefix(MainActivity.this).length() > 0) {
                            getNumberManual();
                        } else {
                            setStatus("Auto Num is on — waiting for the strongest range");
                        }
                    }
                    renderSlots();
                    // 6.1.1: a restored number copies itself too.
                    if (slots[activeSlot].hasNumber()) {
                        copyText("+" + slots[activeSlot].number,
                                "Number copied to clipboard");
                        // CI proof (logcat): the restore auto-copy ran
                        // with this exact number. dumpsys clipboard
                        // prints nothing on the emulator image, so the
                        // run verifies this marker instead.
                        Log.d("TakerOtpAutoCopy", "AUTO-COPY-NUMBER +"
                                + slots[activeSlot].number);
                    }
                    schedulePoll();
                } catch (Exception e) {
                    setStatus("Could not reach the server — " + diag(e));
                }
            }
        });
    }

    /** Pick the strongest range for the chosen service from LIVE data:
     *  /api/services (ranges) + /api/console/logs (recent hits). The range
     *  with the most recent hits wins; otherwise the first listed range. */
    private void pickStrongestRange() {
        final String svc = SERVICES[chosenService];
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result rs = api.takerGet("/api/services", false);
                    if (rs.code != 200) {
                        setStatus("Could not load services (error " + rs.code + ")");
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
                        setStatus("No ranges for "
                                + SERVICE_NAMES[chosenService]
                                + " right now — try another service");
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
                    setStatus("Could not reach the server — " + diag(e));
                }
            }
        });
    }

    /** Manual get-number (DGD "Ambil Nomor Manual"): uses the tapped
     *  range chip, else the strongest range. Fills the FIRST empty slot,
     *  so tabs only ever show numbers that exist. No plain "Get Number"
     *  button exists in the originals — and none exists here either. */
    private void getNumberManual() {
        if (!KeyVault.hasKey()) {
            toast("No API key built in — cannot get a number");
            return;
        }
        final String consolePrefix = NumTools.consolePrefix(this);
        final String prefix = consolePrefix.length() > 0
                ? consolePrefix
                : (selectedChipPrefix.length() > 0
                        ? selectedChipPrefix : strongestPrefix);
        if (prefix.length() == 0) {
            toast("Wait for the strongest range first");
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
            toast("Replacing your current number with a new one");
            changeTabNumber();
            return;
        }
        final Slot slot = slots[empty];
        final int slotIdx = empty;
        setStatus("Getting a number for " + SERVICE_NAMES[chosenService]);
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = "{\"prefix\":\"" + prefix
                            + "\",\"quantity\":1}";
                    ApiClient.Result r = api.takerPost(
                            "/api/numbers/generate", body, true);
                    if (r.code == 2946 || r.body.contains("Out of stock")) {
                        setStatus("No numbers available in this range right now");
                        return;
                    }
                    if (r.code != 200) {
                        setStatus("Could not get a number (error " + r.code + ")");
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    JSONArray arr = j.optJSONArray("numbers");
                    if (arr == null || arr.length() == 0) {
                        setStatus("The server gave no number — try again");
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
                    NumTools.setConsolePrefix(MainActivity.this, "");
                    setStatus("Number received — waiting for code");
                    renderSlots();
                    // 6.1.1: the number copies itself — no button needed.
                    copyText("+" + slot.number, "Number copied to clipboard");
                    Log.d("TakerOtpAutoCopy", "AUTO-COPY-NUMBER +"
                            + slot.number);
                    schedulePoll();
                } catch (Exception e) {
                    setStatus("Could not reach the server — " + diag(e));
                }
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
            bg.execute(pollRound);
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
                String code = o.optString("code", "");
                if (code.length() == 0) {
                    code = extractDigits(o.optString("message", ""));
                }
                if (code.length() == 0) continue;
                for (int s = 0; s < 3; s++) {
                    Slot slot = slots[s];
                    if (slot.hasNumber() && slot.otp.length() == 0
                            && slot.number.equals(num)) {
                        onOtpArrived(slot, s, code);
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
                            "Watched +" + num + " got code " + code);
                    toast("Watched number +" + num + " got code " + code);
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
            if (!silent) toast("No number in this tab");
            return;
        }
        if (slot.otp.length() > 0) return; // already arrived
        if (!KeyVault.hasKey()) return;
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = "{\"number\":\"" + slot.number + "\"}";
                    ApiClient.Result r = api.takerPost(
                            "/api/numbers/check-otp", body, true);
                    if (r.code != 200) {
                        if (!silent) {
                            setStatus("Could not check (error " + r.code + ")");
                        }
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    String code = j.optString("code", "");
                    if (code.length() == 0) {
                        // Some responses carry the code inside "message".
                        code = extractDigits(j.optString("message", ""));
                    }
                    if (code.length() > 0) {
                        int idx = 0;
                        for (int s = 0; s < 3; s++) {
                            if (slots[s] == slot) idx = s;
                        }
                        onOtpArrived(slot, idx, code);
                    } else if (!silent) {
                        setStatus("No code yet — number still waiting");
                    }
                } catch (Exception e) {
                    if (!silent) {
                        setStatus("Could not reach the server — " + diag(e));
                    }
                }
            }
        });
    }

    /** A code landed in a slot: show it in the card (switch to that
     *  slot), copy it, notify, count it, and stop polling that slot. */
    private void onOtpArrived(final Slot slot, final int slotIdx,
            final String code) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (slot.otp.length() > 0) return; // already handled
                slot.otp = code;
                // Group 5: history save is gated by BOTH the arrival
                // toggle (rule 1) and the history toggle (rule 4).
                if (AgentPrefs.historyOn(MainActivity.this)
                        && AgentPrefs.arrivalOn(MainActivity.this)) {
                    OtpHistoryStore.record(MainActivity.this, slot.number,
                            code, SERVICE_NAMES[chosenService]);
                }
                AgentLog.append(MainActivity.this,
                        "Code " + code + " arrived for +" + slot.number);
                slot.status = "Code arrived ✓";
                activeSlot = slotIdx;
                renderSlots();
                copyText(code, "Code arrived and copied: " + code);
                Log.d("TakerOtpAutoCopy", "AUTO-COPY-CODE " + code);
                setStatus("Code arrived for number +" + slot.number);
                notifyOtp(slot, code);
                // Group 5: the number did its job. Offer the next one
                // from the strongest range - or take it automatically
                // (opt-in only, and only because a code arrived).
                if (AgentPrefs.autoTakeOn(MainActivity.this)) {
                    AgentLog.append(MainActivity.this,
                            "Auto-take: code arrived for +" + slot.number
                            + " - taking a new number in 15s");
                    changeTabNumber();
                } else if (AgentPrefs.offerNextOn(MainActivity.this)) {
                    AgentLog.append(MainActivity.this,
                            "Offered next number from strongest range for +"
                            + slot.number);
                    toast("Next number ready from strongest range - "
                            + "tap Get Number Manually");
                }
                // Group 5: forward is gated by the arrival toggle (rule 1).
                if (AgentPrefs.arrivalOn(MainActivity.this)) {
                    bg.execute(new Runnable() {
                        @Override
                        public void run() {
                            String token = SettingsActivity.tgToken(MainActivity.this);
                            String chat = SettingsActivity.tgChatId(MainActivity.this);
                            if (token.length() > 0 && chat.length() > 0) {
                                boolean ok = TelegramForward.sendViaBot(token, chat,
                                        "Code " + code + " arrived for +" + slot.number);
                                if (ok) {
                                    AgentPrefs.setLastForwardMs(MainActivity.this,
                                            System.currentTimeMillis());
                                    AgentLog.append(MainActivity.this,
                                            "Code " + code + " forwarded to Telegram");
                                } else {
                                    AgentLog.append(MainActivity.this,
                                            "Telegram forward failed for code " + code);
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
                        OTP_CHANNEL_ID, "Code arrivals",
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("Alert when a new code arrives.");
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
                    .setContentTitle("Code arrived")
                    .setContentText(code + " — Number +" + slot.number)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentIntent(pi)
                    .addAction(0, "Copy Code", copyPi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(3000 + Math.abs(slot.number.hashCode()) % 1000, n);
        } catch (Exception ignored) {}
    }

    /** Delete every slot number, one by one, using the same delete
     *  API flow as deleteNumber() (resolve id, POST /api/numbers/delete). */
    private void clearAllTabs() {
        bg.execute(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 3; i++) {
                    final Slot slot = slots[i];
                    if (!slot.hasNumber()) continue;
                    try {
                        String id = slot.numberId;
                        if (id.length() == 0) {
                            ApiClient.Result rl = api.takerGet("/api/numbers/list", true);
                            if (rl.code == 200) {
                                JSONObject j = new JSONObject(rl.body);
                                JSONArray arr = j.optJSONArray("numbers");
                                if (arr != null) {
                                    for (int k = 0; k < arr.length(); k++) {
                                        JSONObject o = arr.optJSONObject(k);
                                        if (o != null && slot.number.equals(o.optString("number", ""))) {
                                            id = String.valueOf(o.optInt("id", 0));
                                            break;
                                        }
                                    }
                                }
                            }
                        }
                        if (id.length() == 0 || "0".equals(id)) continue;
                        ApiClient.Result r = api.takerPost("/api/numbers/delete",
                                "{\"number_id\":" + id + "}", true);
                        if (r.code == 200) {
                            slot.number = "";
                            slot.numberId = "";
                            slot.country = "";
                            slot.operator = "";
                            slot.otp = "";
                            slot.status = "";
                        }
                    } catch (Exception ignored) {}
                }
                activeSlot = 0;
                for (int i = 0; i < 3; i++) {
                    if (slots[i].hasNumber()) { activeSlot = i; break; }
                }
                setStatus("All tabs cleared");
                renderSlots();
            }
        });
    }

    /** Edit the active tab's saved name + password (local only, kept
     *  in prefs per slot index). Plain framework dialog, no new libs. */
    private void editTabDetails() {
        final Slot s = slots[activeSlot];
        if (!s.hasNumber()) {
            toast("No number in this tab yet");
            return;
        }
        LinearLayout form = new LinearLayout(this);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(dp(16), dp(8), dp(16), dp(8));
        final android.widget.EditText nameIn = new android.widget.EditText(this);
        nameIn.setHint("Name for this tab");
        nameIn.setText(NumTools.getSlotName(this, activeSlot));
        nameIn.setSingleLine(true);
        final android.widget.EditText passIn = new android.widget.EditText(this);
        passIn.setHint("Password for this tab");
        passIn.setText(NumTools.getSlotPass(this, activeSlot));
        passIn.setSingleLine(true);
        passIn.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                | android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD);
        form.addView(nameIn);
        form.addView(passIn);
        new android.app.AlertDialog.Builder(this)
                .setTitle("Tab Details — Tab " + (activeSlot + 1))
                .setView(form)
                .setPositiveButton("Save", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        NumTools.setSlotName(MainActivity.this, activeSlot,
                                nameIn.getText().toString().trim());
                        NumTools.setSlotPass(MainActivity.this, activeSlot,
                                passIn.getText().toString().trim());
                        renderSlots();
                        toast("Tab details saved");
                    }
                })
                .setNegativeButton("Cancel", null)
                .show();
    }

    /** Change number = delete this tab's number, then take a new one. */
    private void changeTabNumber() {
        final Slot s = slots[activeSlot];
        if (!s.hasNumber()) {
            toast("No number in this tab yet");
            return;
        }
        setStatus("Changing number — deleting the old one first");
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
            toast("No number to delete");
            return;
        }
        setStatus("Deleting number");
        bg.execute(new Runnable() {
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
                        setStatus("Could not find the number in your account");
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
                        setStatus("Number deleted");
                        renderSlots();
                    } else {
                        setStatus("Could not delete the number (error " + r.code + ")");
                    }
                } catch (Exception e) {
                    setStatus("Could not reach the server — " + diag(e));
                }
            }
        });
    }
}
