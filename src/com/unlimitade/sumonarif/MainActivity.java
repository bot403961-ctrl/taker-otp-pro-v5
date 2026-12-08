package com.unlimitade.sumonarif;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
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
 * TAKER OTP Pro 6.0.1 — modern single-flow app.
 *
 * ONE workflow, top to bottom, exactly like the originals work:
 *   service + range chip → "جيب رقم يدوي" → ONE live card
 *   (number + country + operator + status + OTP inline)
 *   → OTP arrives (poll from launch, all slots, public-feed fallback)
 *   → notification + auto-copy → paste it in the Facebook WebView.
 * Counters read the same live activity; tabs are the same slots.
 *
 * Nothing here is a standalone panel. Anything that could not connect
 * into this flow was removed: temp-mail links, TOTP, proxy, traffic
 * and history panels, the 4-tab bar, the separate "الكود" box.
 * Every button does a real API or local action — no website links.
 */
public class MainActivity extends Activity {

    private static final String[] SERVICES = {"facebook", "whatsapp"};
    private static final String[] SERVICE_AR = {"فيسبوك", "واتساب"};
    private static final String FB_SIGNUP_URL = "https://m.facebook.com/reg";
    private static final long POLL_TICK_MS = 8000;
    private static final String OTP_CHANNEL_ID = "taker_otp_arrival";

    private static final int BLUE = 0xFF2563EB;
    private static final int BLUE_DARK = 0xFF1D4ED8;
    private static final int INK = 0xFF0F172A;
    private static final int GRAY = 0xFF64748B;
    private static final int LINE = 0xFFE2E8F0;
    private static final int BG = 0xFFF8FAFC;
    private static final int CHIP_OFF = 0xFFE2E8F0;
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

    // Live data.
    private int totalOtpArrived = 0;
    private int recentMsgCount = 0;
    private String[] liveRanges = new String[0];
    private int[] liveHits = new int[0];
    private String strongestRange = "";
    private String strongestPrefix = "";
    private String selectedChipPrefix = "";
    private int chosenService = 0;

    // Views.
    private TextView statusView;
    private TextView serviceLine;
    private LinearLayout chipsRow;
    private Button[] chipBtns = new Button[0];
    private Button[] serviceBtns = new Button[2];
    private TextView cardNumberView;
    private TextView cardMetaView;
    private TextView cardStatusView;
    private TextView cardOtpView;
    private Button copyNumBtn;
    private Button copyOtpBtn;
    private Button checkNowBtn;
    private Button delNumBtn;
    private TextView countersView;
    private LinearLayout tabsRow;
    private WebView webView;
    private TextView overlayStateView;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(buildMainLayout());
        api = new ApiClient();
        restoreLiveNumbers();
        pickStrongestRange();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshOverlayState();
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

        // Header: title + status line (status carries the live info).
        TextView title = new TextView(this);
        title.setText("TAKER OTP Pro 6.0.1");
        title.setTextSize(18);
        title.setTextColor(INK);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        root.addView(title);

        statusView = new TextView(this);
        statusView.setText("جارٍ التحميل");
        statusView.setTextSize(12);
        statusView.setTextColor(GRAY);
        statusView.setPadding(0, dp(2), 0, dp(6));
        root.addView(statusView);

        // Toolbar: two real actions on the working surface. (No Facebook
        // button here — Facebook is already the service selector below.)
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setPadding(0, 0, 0, dp(8));
        Button accountBtn = makePillButton("حسابي", 0xFFFFFFFF, INK);
        accountBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showAccountSummary();
            }
        });
        Button clearBtn = makePillButton("مسح الويب", 0xFFFFFFFF, INK);
        clearBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                clearWebData();
            }
        });
        addWeighted(toolbar, accountBtn);
        addWeighted(toolbar, clearBtn);
        root.addView(toolbar);

        // Service segmented control.
        LinearLayout svcRow = new LinearLayout(this);
        svcRow.setOrientation(LinearLayout.HORIZONTAL);
        svcRow.setPadding(0, 0, 0, dp(6));
        for (int i = 0; i < 2; i++) {
            final int idx = i;
            Button b = makePillButton(SERVICE_AR[i], 0xFFFFFFFF, INK);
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
            addWeighted(svcRow, b);
        }
        root.addView(svcRow);
        paintServices();

        // Strongest-range line (live).
        serviceLine = new TextView(this);
        serviceLine.setText("جارٍ معرفة أقوى نطاق");
        serviceLine.setTextSize(12);
        serviceLine.setTextColor(GRAY);
        serviceLine.setPadding(0, 0, 0, dp(6));
        root.addView(serviceLine);

        // Range chips (filled from live /api/services) — two rows of
        // three, so every chip is fully visible and never cut at the edge.
        chipsRow = new LinearLayout(this);
        chipsRow.setOrientation(LinearLayout.VERTICAL);
        chipsRow.setPadding(0, 0, 0, dp(6));
        root.addView(chipsRow);

        // Manual get-number — the only way to take a number.
        Button getBtn = makePillButton("جيب رقم يدوي", BLUE, 0xFFFFFFFF);
        getBtn.setTextSize(16);
        getBtn.setPadding(0, dp(10), 0, dp(10));
        getBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                getNumberManual();
            }
        });
        root.addView(getBtn);

        // ONE live-number card: number + country + operator + status + OTP.
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(cardBg());
        card.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.setMargins(0, dp(8), 0, dp(4));
        card.setLayoutParams(clp);

        cardNumberView = new TextView(this);
        cardNumberView.setText("لا يوجد رقم بعد — اضغط «جيب رقم يدوي»");
        cardNumberView.setTextSize(20);
        cardNumberView.setTextColor(INK);
        cardNumberView.setTypeface(null, android.graphics.Typeface.BOLD);
        card.addView(cardNumberView);

        cardMetaView = new TextView(this);
        cardMetaView.setTextSize(13);
        cardMetaView.setTextColor(GRAY);
        card.addView(cardMetaView);

        cardStatusView = new TextView(this);
        cardStatusView.setText("الحالة: —");
        cardStatusView.setTextSize(13);
        cardStatusView.setTextColor(GRAY);
        card.addView(cardStatusView);

        cardOtpView = new TextView(this);
        cardOtpView.setText("OTP: —");
        cardOtpView.setTextSize(20);
        cardOtpView.setTextColor(BLUE_DARK);
        cardOtpView.setTypeface(null, android.graphics.Typeface.BOLD);
        cardOtpView.setPadding(0, dp(4), 0, dp(6));
        card.addView(cardOtpView);

        LinearLayout cardActions = new LinearLayout(this);
        cardActions.setOrientation(LinearLayout.HORIZONTAL);
        copyNumBtn = makePillButton("نسخ الرقم", CHIP_OFF, INK);
        copyNumBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copySlotNumber();
            }
        });
        copyOtpBtn = makePillButton("نسخ الكود", CHIP_OFF, INK);
        copyOtpBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copySlotOtp();
            }
        });
        checkNowBtn = makePillButton("تحقق الآن", CHIP_OFF, INK);
        checkNowBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                checkOtpSlot(slots[activeSlot], false);
            }
        });
        delNumBtn = makePillButton("احذف الرقم", 0xFFFEE2E2, 0xFFB91C1C);
        delNumBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                deleteNumber();
            }
        });
        addWeighted(cardActions, copyNumBtn);
        addWeighted(cardActions, copyOtpBtn);
        addWeighted(cardActions, checkNowBtn);
        addWeighted(cardActions, delNumBtn);
        card.addView(cardActions);
        root.addView(card);

        // Live counters — hidden until there is something real to count.
        // Total OTP shows only after a code actually arrived for HIS
        // numbers; the live-message count is platform traffic, labeled so.
        countersView = new TextView(this);
        countersView.setTextSize(13);
        countersView.setTextColor(GRAY);
        countersView.setGravity(Gravity.CENTER);
        countersView.setPadding(0, dp(2), 0, dp(4));
        countersView.setVisibility(View.GONE);
        root.addView(countersView);

        // Slot tabs — only slots that hold a number. No empty tabs.
        tabsRow = new LinearLayout(this);
        tabsRow.setOrientation(LinearLayout.HORIZONTAL);
        tabsRow.setPadding(0, 0, 0, dp(4));
        tabsRow.setVisibility(View.GONE);
        root.addView(tabsRow);

        // Floating windows — the real sites, actually floating. Placed
        // ABOVE the WebView so they can never be pushed off-screen.
        TextView floatLabel = new TextView(this);
        floatLabel.setText("نوافذ عائمة — اضغط لفتح الموقع في نافذة فوق التطبيقات");
        floatLabel.setTextSize(12);
        floatLabel.setTextColor(GRAY);
        floatLabel.setPadding(0, dp(6), 0, dp(4));
        root.addView(floatLabel);

        LinearLayout floatRow = new LinearLayout(this);
        floatRow.setOrientation(LinearLayout.HORIZONTAL);
        floatRow.setPadding(0, 0, 0, dp(4));
        String[] floatNames = {"فيسبوك", "إنستغرام", "جيميل", "تيك توك"};
        String[] floatUrls = {"https://m.facebook.com",
                "https://www.instagram.com",
                "https://mail.google.com/mail/mu/mp/11/",
                "https://m.tiktok.com"};
        String[] floatDescs = {"float_facebook", "float_instagram",
                "float_gmail", "float_tiktok"};
        for (int i = 0; i < 4; i++) {
            final String floatTitle = floatNames[i];
            final String url = floatUrls[i];
            Button b = makePillButton(floatTitle, 0xFFFFFFFF, INK);
            b.setContentDescription(floatDescs[i]);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openFloat(floatTitle, url);
                }
            });
            addWeighted(floatRow, b);
        }
        root.addView(floatRow);

        // Permission row — stacked vertically so the button can never be
        // cut at the screen edge.
        LinearLayout overlayRow = new LinearLayout(this);
        overlayRow.setOrientation(LinearLayout.VERTICAL);
        overlayRow.setPadding(0, 0, 0, dp(4));
        overlayStateView = new TextView(this);
        overlayStateView.setText("إذن النوافذ العائمة: جارٍ الفحص");
        overlayStateView.setTextSize(12);
        overlayStateView.setTextColor(GRAY);
        overlayStateView.setGravity(Gravity.CENTER);
        overlayStateView.setPadding(0, 0, 0, dp(4));
        Button grantBtn = makePillButton("منح الإذن", CHIP_OFF, INK);
        grantBtn.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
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

        // Facebook WebView — the main working surface, fills the rest.
        TextView webLabel = new TextView(this);
        webLabel.setText("التسجيل في فيسبوك — املأ البيانات بنفسك");
        webLabel.setTextSize(12);
        webLabel.setTextColor(GRAY);
        webLabel.setPadding(0, 0, 0, dp(4));
        root.addView(webLabel);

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
        ws.setUserAgentString("Mozilla/5.0 (Linux; Android 13; Pixel 6) "
                + "AppleWebKit/537.36 (KHTML, like Gecko) "
                + "Chrome/120.0 Mobile Safari/537.36");
        webView.setWebViewClient(new WebViewClient() {
            @Override
            public void onPageFinished(WebView view, String url) {
                setStatus("صفحة فيسبوك جاهزة — املأ البيانات بنفسك");
            }
        });
        webView.loadUrl(FB_SIGNUP_URL);
        root.addView(webView);

        return root;
    }

    private void addWeighted(LinearLayout row, View v) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        lp.setMargins(dp(3), 0, dp(3), 0);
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
        d.setColor(0xFFFFFFFF);
        d.setStroke(dp(1), LINE);
        return d;
    }

    private Button makePillButton(String text, int bg, int fg) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(13);
        b.setTextColor(fg);
        b.setBackground(pillBg(bg));
        b.setMinWidth(0);
        b.setMinimumWidth(0);
        b.setPadding(dp(10), dp(8), dp(10), dp(8));
        return b;
    }

    private void paintServices() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 2; i++) {
                    boolean sel = (i == chosenService);
                    serviceBtns[i].setBackground(sel
                            ? pillBg(BLUE) : pillBgStroke(0xFFFFFFFF, LINE));
                    serviceBtns[i].setTextColor(
                            sel ? 0xFFFFFFFF : INK);
                }
            }
        });
    }

    private void setStatus(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                statusView.setText(msg);
            }
        });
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
            toast("لا يوجد شيء لنسخه");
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
            toast("تعذر النسخ");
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

    /** Live account summary from the same live state as the card —
     *  numbers held, codes arrived, strongest range. No fake data. */
    private void showAccountSummary() {
        int held = 0;
        StringBuilder nums = new StringBuilder();
        for (int i = 0; i < 3; i++) {
            if (slots[i].hasNumber()) {
                held++;
                if (nums.length() > 0) nums.append("\n");
                nums.append("+").append(slots[i].number);
                if (slots[i].otp.length() > 0) {
                    nums.append(" — الكود: ").append(slots[i].otp);
                } else {
                    nums.append(" — بانتظار الكود");
                }
            }
        }
        String msg = "الخدمة: " + SERVICE_AR[chosenService]
                + "\nأقوى نطاق: "
                + (strongestRange.length() > 0 ? strongestRange : "—")
                + "\nأرقامك الآن: " + held
                + "\nأكواد وصلت: " + totalOtpArrived
                + (held > 0 ? "\n\n" + nums.toString() : "\nلا توجد أرقام بعد");
        new AlertDialog.Builder(this)
                .setTitle("حسابي — أرقام حية")
                .setMessage(msg)
                .setPositiveButton("حسناً", null)
                .show();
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
        webView.loadUrl(FB_SIGNUP_URL);
        toast("تم مسح بيانات الويب");
    }

    // ---------- Floating windows (must actually float) ----------

    private void openFloat(String title, String url) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(this)) {
            toastLong("النوافذ العائمة تحتاج إذن «العرض فوق التطبيقات» — "
                    + "اضغط «منح الإذن» أولاً");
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
        toastLong("سيتم فتح إعدادات «العرض فوق التطبيقات» — فعّل الخيار "
                + "للتطبيق ثم ارجع هنا");
        Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                Uri.parse("package:" + getPackageName()));
        startActivity(i);
    }

    private void refreshOverlayState() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (overlayStateView == null) return;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    if (Settings.canDrawOverlays(MainActivity.this)) {
                        overlayStateView.setText(
                                "إذن النوافذ العائمة: ممنوح ✓");
                    } else {
                        overlayStateView.setText(
                                "إذن النوافذ العائمة: غير ممنوح");
                    }
                } else {
                    overlayStateView.setText("غير مطلوب في هذا الإصدار");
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
                    Button b = makePillButton(
                            "تبويب " + (i + 1)
                                    + (slots[i].otp.length() > 0 ? " ✓" : ""),
                            i == activeSlot ? BLUE : CHIP_OFF,
                            i == activeSlot ? 0xFFFFFFFF : INK);
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            activeSlot = idx;
                            renderSlots();
                        }
                    });
                    addWeighted(tabsRow, b);
                }
                tabsRow.setVisibility(filled > 0 ? View.VISIBLE : View.GONE);

                Slot s = slots[activeSlot];
                if (s.hasNumber()) {
                    cardNumberView.setText("+" + s.number);
                    if (s.country.length() > 0 || s.operator.length() > 0) {
                        cardMetaView.setText("الدولة: " + s.country
                                + (s.operator.length() > 0
                                        ? "  |  الشبكة: " + s.operator : ""));
                    } else {
                        String p = s.number.length() >= 5
                                ? s.number.substring(0, 5) + "XXX" : s.number;
                        cardMetaView.setText("النطاق: " + p);
                    }
                    cardStatusView.setText("الحالة: " + s.status);
                    cardStatusView.setTextColor(
                            s.otp.length() > 0 ? GREEN : GRAY);
                    cardOtpView.setText("OTP: "
                            + (s.otp.length() > 0 ? s.otp : "—"));
                    cardOtpView.setTextColor(
                            s.otp.length() > 0 ? GREEN : BLUE_DARK);
                } else {
                    cardNumberView.setText("لا يوجد رقم بعد — اضغط «جيب رقم يدوي»");
                    cardMetaView.setText("");
                    cardStatusView.setText("الحالة: —");
                    cardStatusView.setTextColor(GRAY);
                    cardOtpView.setText("OTP: —");
                    cardOtpView.setTextColor(BLUE_DARK);
                }
                // No dead buttons: a card action is enabled only when its
                // target exists (number present, code arrived).
                boolean hasNum = s.hasNumber();
                boolean hasOtp = hasNum && s.otp.length() > 0;
                copyNumBtn.setEnabled(hasNum);
                copyNumBtn.setAlpha(hasNum ? 1f : 0.4f);
                copyOtpBtn.setEnabled(hasOtp);
                copyOtpBtn.setAlpha(hasOtp ? 1f : 0.4f);
                checkNowBtn.setEnabled(hasNum);
                checkNowBtn.setAlpha(hasNum ? 1f : 0.4f);
                delNumBtn.setEnabled(hasNum);
                delNumBtn.setAlpha(hasNum ? 1f : 0.4f);
            }
        });
    }

    private void updateCounters() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                // Nothing real to count yet — hide the row entirely instead
                // of showing a decorative zero.
                if (totalOtpArrived == 0 && recentMsgCount == 0) {
                    countersView.setVisibility(View.GONE);
                    return;
                }
                countersView.setVisibility(View.VISIBLE);
                StringBuilder sb = new StringBuilder();
                if (totalOtpArrived > 0) {
                    sb.append("أكواد وصلت لك: ").append(totalOtpArrived);
                }
                if (recentMsgCount > 0) {
                    if (sb.length() > 0) sb.append("   |   ");
                    sb.append("رسائل المنصة الحية: ").append(recentMsgCount);
                }
                countersView.setText(sb.toString());
            }
        });
    }

    /** Build range chips from the live /api/services ranges, best first.
     *  Tapping a chip selects that range for "جيب رقم يدوي". */
    private void buildChips() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                chipsRow.removeAllViews();
                if (liveRanges.length == 0) {
                    TextView t = new TextView(MainActivity.this);
                    t.setText("لا توجد نطاقات لهذه الخدمة حالياً");
                    t.setTextSize(13);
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
                // Two rows of three, equal widths — every chip fully
                // visible, never cut at the screen edge.
                LinearLayout rowA = new LinearLayout(MainActivity.this);
                rowA.setOrientation(LinearLayout.HORIZONTAL);
                rowA.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
                rowA.setPadding(0, 0, 0, dp(4));
                LinearLayout rowB = new LinearLayout(MainActivity.this);
                rowB.setOrientation(LinearLayout.HORIZONTAL);
                rowB.setLayoutParams(new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT,
                        LinearLayout.LayoutParams.WRAP_CONTENT));
                chipsRow.addView(rowA);
                chipsRow.addView(rowB);
                for (int k = 0; k < n; k++) {
                    final int ri = order[k];
                    final String range = liveRanges[ri];
                    final String prefix = stripX(range);
                    chipPrefixes[k] = prefix;
                    Button b = makePillButton(range + (liveHits[ri] > 0
                            ? " (" + liveHits[ri] + ")" : ""),
                            CHIP_OFF, INK);
                    b.setTextSize(12);
                    final int kk = k;
                    b.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            selectedChipPrefix = chipPrefixes[kk];
                            paintChips();
                            setStatus("النطاق المختار: " + range);
                        }
                    });
                    chipBtns[k] = b;
                    addWeighted(k < 3 ? rowA : rowB, b);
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
            setStatus("لا يوجد مفتاح API مضمّن — الأرقام غير متاحة");
            return;
        }
        setStatus("جاري تحميل أرقامك الحية");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result r = api.takerGet("/api/numbers/list", true);
                    if (r.code != 200) {
                        setStatus("تعذر تحميل الأرقام (خطأ " + r.code + ")");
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
                            s.status = "بانتظار الكود";
                        }
                    }
                    if (n > 0) {
                        setStatus("تم تحميل " + n + " رقم حي من حسابك");
                    } else {
                        setStatus("لا توجد أرقام مخصصة لك حالياً");
                    }
                    renderSlots();
                    schedulePoll();
                } catch (Exception e) {
                    setStatus("تعذر الوصول للخادم — " + diag(e));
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
                        setService("تعذر تحميل الخدمات (خطأ " + rs.code + ")");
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
                        setService("لا توجد نطاقات لـ "
                                + SERVICE_AR[chosenService]
                                + " حالياً — جرّب خدمة أخرى");
                        buildChips();
                        return;
                    }
                    // Count recent live hits per range prefix.
                    int[] hits = new int[ranges.length()];
                    int total = 0;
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
                                            total++;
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
                    String[] lr = new String[ranges.length()];
                    for (int k = 0; k < ranges.length(); k++) {
                        lr[k] = ranges.optString(k, "");
                    }
                    liveRanges = lr;
                    liveHits = hits;
                    recentMsgCount = total;
                    updateCounters();
                    final String msg = "الخدمة: " + SERVICE_AR[chosenService]
                            + " — أقوى نطاق الآن: " + strongestRange
                            + (hits[best] > 0 ? " (" + hits[best] + " رسالة حديثة)" : "");
                    setService(msg);
                    setStatus("جاهز — اختر نطاقاً ثم «جيب رقم يدوي»");
                    buildChips();
                } catch (Exception e) {
                    setService("تعذر الوصول للخادم — " + diag(e));
                }
            }
        });
    }

    private void setService(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                serviceLine.setText(msg);
            }
        });
    }

    /** Manual get-number (DGD "Ambil Nomor Manual"): uses the tapped
     *  range chip, else the strongest range. Fills the FIRST empty slot,
     *  so tabs only ever show numbers that exist. No plain "جيب رقم"
     *  button exists in the originals — and none exists here either. */
    private void getNumberManual() {
        if (!KeyVault.hasKey()) {
            toast("لا يوجد مفتاح API مضمّن — لا يمكن جلب رقم");
            return;
        }
        final String prefix = selectedChipPrefix.length() > 0
                ? selectedChipPrefix : strongestPrefix;
        if (prefix.length() == 0) {
            toast("انتظر معرفة أقوى نطاق أولاً");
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
            toast("لديك 3 أرقام — احذف رقماً أولاً");
            return;
        }
        final Slot slot = slots[empty];
        final int slotIdx = empty;
        setStatus("جاري جلب رقم " + SERVICE_AR[chosenService]);
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = "{\"prefix\":\"" + prefix
                            + "\",\"quantity\":1}";
                    ApiClient.Result r = api.takerPost(
                            "/api/numbers/generate", body, true);
                    if (r.code == 2946 || r.body.contains("Out of stock")) {
                        setStatus("لا توجد أرقام متاحة في هذا النطاق حالياً");
                        return;
                    }
                    if (r.code != 200) {
                        setStatus("تعذر جلب رقم (خطأ " + r.code + ")");
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    JSONArray arr = j.optJSONArray("numbers");
                    if (arr == null || arr.length() == 0) {
                        setStatus("الخادم لم يعطِ رقماً — حاول مجدداً");
                        return;
                    }
                    JSONObject o = arr.optJSONObject(0);
                    slot.number = o.optString("no_plus_number", "");
                    slot.country = o.optString("country", "");
                    slot.operator = o.optString("operator", "");
                    slot.numberId = "";
                    slot.otp = "";
                    slot.status = "بانتظار الكود";
                    activeSlot = slotIdx;
                    setStatus("تم جلب الرقم — بانتظار الكود");
                    renderSlots();
                    schedulePoll();
                } catch (Exception e) {
                    setStatus("تعذر الوصول للخادم — " + diag(e));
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
            if (!silent) toast("لا يوجد رقم في هذا التبويب");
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
                            setStatus("تعذر التحقق (خطأ " + r.code + ")");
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
                        setStatus("لم يصل كود بعد — الرقم بانتظار");
                    }
                } catch (Exception e) {
                    if (!silent) {
                        setStatus("تعذر الوصول للخادم — " + diag(e));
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
                slot.status = "وصل الكود ✓";
                activeSlot = slotIdx;
                totalOtpArrived++;
                renderSlots();
                updateCounters();
                copyText(code, "وصل الكود وتم نسخه: " + code);
                setStatus("وصل الكود للرقم +" + slot.number);
                notifyOtp(slot, code);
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
                        OTP_CHANNEL_ID, "وصول الأكواد",
                        NotificationManager.IMPORTANCE_HIGH);
                ch.setDescription("تنبيه عند وصول كود جديد.");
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
                    .setContentTitle("وصل الكود")
                    .setContentText(code + " — الرقم +" + slot.number)
                    .setSmallIcon(android.R.drawable.ic_dialog_info)
                    .setContentIntent(pi)
                    .addAction(0, "نسخ الكود", copyPi)
                    .setAutoCancel(true)
                    .build();
            nm.notify(3000 + Math.abs(slot.number.hashCode()) % 1000, n);
        } catch (Exception ignored) {}
    }

    private void copySlotNumber() {
        Slot s = slots[activeSlot];
        copyText(s.hasNumber() ? "+" + s.number : "", "تم نسخ الرقم");
    }

    private void copySlotOtp() {
        copyText(slots[activeSlot].otp, "تم نسخ الكود");
    }

    private void deleteNumber() {
        final Slot slot = slots[activeSlot];
        if (!slot.hasNumber()) {
            toast("لا يوجد رقم لحذفه");
            return;
        }
        setStatus("جاري حذف الرقم");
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
                        setStatus("تعذر العثور على الرقم في حسابك");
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
                        // Point the card at the first remaining number.
                        for (int i = 0; i < 3; i++) {
                            if (slots[i].hasNumber()) {
                                activeSlot = i;
                                break;
                            }
                        }
                        setStatus("تم حذف الرقم");
                        renderSlots();
                    } else {
                        setStatus("تعذر حذف الرقم (خطأ " + r.code + ")");
                    }
                } catch (Exception e) {
                    setStatus("تعذر الوصول للخادم — " + diag(e));
                }
            }
        });
    }
}
