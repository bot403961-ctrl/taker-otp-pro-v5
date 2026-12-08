package com.unlimitade.sumonarif;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.CompoundButton;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * TAKER OTP Pro 5.0 — clean from-scratch build.
 *
 * Organized like DGD/XWD: a LIVE number card with pending->arrived OTP
 * status, Tab 1/2/3 parallel sessions, a manual Facebook signup tab,
 * working temp-mail, live traffic and live code history.
 *
 * LIVE-DATA RULES (the fix for "وهمي"): every number/code shown comes from
 * a fresh API response. While fetching, show "جاري التحميل...". On failure
 * show a clear error and show NOTHING stale. No dead buttons, no fill-in
 * fields for numbers, no fake data. No auto account-creation bot, no
 * auto-fill/click, no auto OTP entry — display/copy only, user fills the
 * Facebook form himself.
 */
public class MainActivity extends Activity {

    private static final String PREFS = "taker_otp_v5";
    private static final String[] SERVICES = {"facebook", "whatsapp"};
    private static final String[] SERVICE_AR =
            {"فيسبوك", "واتساب"};

    /** One live session slot (a tab, like XWD Tab 1/2/3). */
    private static class Slot {
        String number = "";
        String numberId = "";
        String country = "";
        String operator = "";
        String otp = "";
        String status = "";
        boolean hasNumber() { return number.length() > 0; }
    }

    private final ExecutorService bg = Executors.newSingleThreadExecutor();
    private final Handler uiHandler = new Handler();
    private final ApiClient api = new ApiClient();
    private SharedPreferences prefs;

    private final Slot[] slots = new Slot[]{new Slot(), new Slot(), new Slot()};
    private int activeSlot = 0;
    private int chosenService = 0; // index into SERVICES
    private String strongestPrefix = "";
    private String strongestRange = "";
    private boolean autoPoll = true;
    private boolean pollScheduled = false;

    // GuerrillaMail (only provider with a keyless public API)
    private String gmEmail = "";
    private String gmSid = "";

    // TOTP
    private String totpSecret = "";
    private boolean totpTicking = false;

    // UI refs
    private TextView statusView;
    private TextView serviceView;
    private TextView numberView;
    private TextView otpView;
    private TextView[] slotViews = new TextView[3];
    private LinearLayout trafficBox;
    private LinearLayout historyBox;
    private LinearLayout mailBox;
    private TextView mailAddrView;
    private TextView totpCodeView;
    private TextView totpLeftView;
    private TextView proxyStateView;

    // Top-nav panels (DGD/XWD style: one dense working screen per area,
    // not one long stacked list that looks like a toy).
    private LinearLayout[] panels = new LinearLayout[4];
    private Button[] navBtns = new Button[4];

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        prefs = getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        loadProxyPrefs();

        ScrollView scroll = new ScrollView(this);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setLayoutDirection(View.LAYOUT_DIRECTION_RTL);
        root.setPadding(dp(14), dp(14), dp(14), dp(14));
        root.setBackgroundColor(0xFFF5F7FA);
        scroll.addView(root, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT,
                ScrollView.LayoutParams.WRAP_CONTENT));
        setContentView(scroll);

        TextView title = new TextView(this);
        title.setText("TAKER OTP Pro 5.1");
        title.setTextSize(24);
        title.setTextColor(0xFF111827);
        title.setGravity(Gravity.CENTER);
        root.addView(title);

        TextView sub = new TextView(this);
        sub.setText("أرقام حقيقية • أكواد لحظة وصولها • بدون وهم");
        sub.setTextSize(13);
        sub.setTextColor(0xFF4B5563);
        sub.setGravity(Gravity.CENTER);
        sub.setPadding(0, dp(4), 0, dp(10));
        root.addView(sub);

        statusView = new TextView(this);
        statusView.setTextSize(13);
        statusView.setTextColor(0xFF1F2937);
        statusView.setBackgroundColor(0xFFE0E7FF);
        statusView.setPadding(dp(12), dp(10), dp(12), dp(10));
        statusView.setText("جاهز — اختر الخدمة ثم اضغط «جيب رقم»");
        root.addView(statusView);

        // ---------- Top nav: 4 panels, one visible at a time ----------
        LinearLayout navRow = new LinearLayout(this);
        navRow.setOrientation(LinearLayout.HORIZONTAL);
        final String[] navLabels = {"الأرقام", "الإيميلات", "الحركة", "الأدوات"};
        for (int i = 0; i < 4; i++) {
            final int idx = i;
            Button nb = new Button(this);
            nb.setText(navLabels[i]);
            nb.setTextSize(15);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    0, dp(48), 1f);
            nlp.setMargins(dp(3), 0, dp(3), 0);
            nb.setLayoutParams(nlp);
            nb.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showPanel(idx);
                }
            });
            navBtns[i] = nb;
            navRow.addView(nb);
        }
        root.addView(navRow);
        for (int i = 0; i < 4; i++) {
            LinearLayout pl = new LinearLayout(this);
            pl.setOrientation(LinearLayout.VERTICAL);
            panels[i] = pl;
        }

        // ---------- Service picker ----------
        panels[0].addView(makeSection("الخدمة"));
        LinearLayout svcRow = new LinearLayout(this);
        svcRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < SERVICES.length; i++) {
            final int idx = i;
            Button b = makeSmallButton(SERVICE_AR[i]);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    chosenService = idx;
                    pickStrongestRange();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            b.setLayoutParams(lp);
            svcRow.addView(b);
        }
        panels[0].addView(svcRow);
        serviceView = new TextView(this);
        serviceView.setTextSize(13);
        serviceView.setTextColor(0xFF4B5563);
        serviceView.setPadding(0, dp(6), 0, 0);
        serviceView.setText("الخدمة: فيسبوك — جاري معرفة أقوى نطاق...");
        panels[0].addView(serviceView);

        // ---------- Live number card ----------
        panels[0].addView(makeSection("الرقم الحي"));
        numberView = new TextView(this);
        numberView.setTextSize(18);
        numberView.setTextColor(0xFF111827);
        numberView.setBackgroundColor(0xFFFFFFFF);
        numberView.setPadding(dp(12), dp(12), dp(12), dp(12));
        numberView.setText("لا يوجد رقم بعد");
        panels[0].addView(numberView);
        otpView = new TextView(this);
        otpView.setTextSize(20);
        otpView.setTextColor(0xFF1D4ED8);
        otpView.setBackgroundColor(0xFFEFF6FF);
        otpView.setPadding(dp(12), dp(12), dp(12), dp(12));
        otpView.setText("الكود: —");
        panels[0].addView(otpView);

        LinearLayout numRow1 = new LinearLayout(this);
        numRow1.setOrientation(LinearLayout.HORIZONTAL);
        addRowButton(numRow1, "جيب رقم", new View.OnClickListener() {
            @Override public void onClick(View v) { getNumber(); }
        });
        addRowButton(numRow1, "تحقق من الكود", new View.OnClickListener() {
            @Override public void onClick(View v) { checkOtp(false); }
        });
        panels[0].addView(numRow1);
        LinearLayout numRow2 = new LinearLayout(this);
        numRow2.setOrientation(LinearLayout.HORIZONTAL);
        addRowButton(numRow2, "نسخ الرقم", new View.OnClickListener() {
            @Override public void onClick(View v) { copySlotNumber(); }
        });
        addRowButton(numRow2, "نسخ الكود", new View.OnClickListener() {
            @Override public void onClick(View v) { copySlotOtp(); }
        });
        addRowButton(numRow2, "احذف الرقم", new View.OnClickListener() {
            @Override public void onClick(View v) { deleteNumber(); }
        });
        panels[0].addView(numRow2);

        CheckBox autoBox = new CheckBox(this);
        autoBox.setText("تحقق تلقائي من الكود كل 30 ثانية");
        autoBox.setChecked(true);
        autoBox.setOnCheckedChangeListener(
                new CompoundButton.OnCheckedChangeListener() {
            @Override
            public void onCheckedChanged(CompoundButton b, boolean c) {
                autoPoll = c;
                if (c) schedulePoll();
            }
        });
        panels[0].addView(autoBox);

        // ---------- Tabs ----------
        panels[0].addView(makeSection("التبويبات"));
        LinearLayout tabRow = new LinearLayout(this);
        tabRow.setOrientation(LinearLayout.HORIZONTAL);
        for (int i = 0; i < 3; i++) {
            final int idx = i;
            final TextView tv = new TextView(this);
            tv.setText("تبويب " + (i + 1) + "\nفارغ");
            tv.setTextSize(13);
            tv.setGravity(Gravity.CENTER);
            tv.setPadding(dp(6), dp(10), dp(6), dp(10));
            tv.setBackgroundColor(0xFFE5E7EB);
            tv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    activeSlot = idx;
                    renderSlots();
                }
            });
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
            lp.setMargins(dp(3), 0, dp(3), 0);
            tv.setLayoutParams(lp);
            slotViews[i] = tv;
            tabRow.addView(tv);
        }
        panels[0].addView(tabRow);

        // ---------- Facebook ----------
        panels[0].addView(makeSection("فيسبوك (تعبئة يدوية)"));
        Button fbReg = makeButton("إنشاء حساب فيسبوك جديد");
        fbReg.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWeb("https://m.facebook.com/reg", "إنشاء حساب فيسبوك");
            }
        });
        panels[0].addView(fbReg);
        Button fbOpen = makeButton("فتح فيسبوك");
        fbOpen.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openWeb("https://m.facebook.com", "فيسبوك");
            }
        });
        panels[0].addView(fbOpen);
        TextView fbNote = new TextView(this);
        fbNote.setText("تملأ البيانات بنفسك داخل الصفحة — التطبيق يعرض الكود هنا لحظة وصوله فقط.");
        fbNote.setTextSize(12);
        fbNote.setTextColor(0xFF6B7280);
        fbNote.setPadding(0, dp(4), 0, 0);
        panels[0].addView(fbNote);

        // ---------- Emails ----------
        panels[1].addView(makeSection("الإيميلات المؤقتة"));
        mailAddrView = new TextView(this);
        mailAddrView.setTextSize(15);
        mailAddrView.setTextColor(0xFF111827);
        mailAddrView.setBackgroundColor(0xFFFFFFFF);
        mailAddrView.setPadding(dp(12), dp(10), dp(12), dp(10));
        mailAddrView.setText("لا يوجد إيميل بعد");
        panels[1].addView(mailAddrView);
        LinearLayout mailRow = new LinearLayout(this);
        mailRow.setOrientation(LinearLayout.HORIZONTAL);
        addRowButton(mailRow, "توليد إيميل", new View.OnClickListener() {
            @Override public void onClick(View v) { gmGenerate(); }
        });
        addRowButton(mailRow, "تحديث البريد", new View.OnClickListener() {
            @Override public void onClick(View v) { gmCheck(); }
        });
        addRowButton(mailRow, "نسخ الإيميل", new View.OnClickListener() {
            @Override public void onClick(View v) { copyText(gmEmail, "تم نسخ الإيميل"); }
        });
        panels[1].addView(mailRow);
        mailBox = new LinearLayout(this);
        mailBox.setOrientation(LinearLayout.VERTICAL);
        panels[1].addView(mailBox);
        panels[1].addView(makeSmallSection("مواقع إيميل أخرى (تفتح داخل التطبيق):"));
        addProviderButtons(panels[1]);

        // ---------- Live traffic ----------
        panels[2].addView(makeSection("الحركة الحية"));
        Button trafBtn = makeButton("تحديث الحركة");
        trafBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshTraffic(); }
        });
        panels[2].addView(trafBtn);
        trafficBox = new LinearLayout(this);
        trafficBox.setOrientation(LinearLayout.VERTICAL);
        panels[2].addView(trafficBox);

        // ---------- Code history (live only) ----------
        panels[2].addView(makeSection("سجل الأكواد (حي فقط)"));
        Button histBtn = makeButton("تحديث السجل");
        histBtn.setOnClickListener(new View.OnClickListener() {
            @Override public void onClick(View v) { refreshHistory(); }
        });
        panels[2].addView(histBtn);
        historyBox = new LinearLayout(this);
        historyBox.setOrientation(LinearLayout.VERTICAL);
        panels[2].addView(historyBox);

        // ---------- Floating windows ----------
        panels[3].addView(makeSection("النوافذ العائمة"));
        Button overlayBtn = makeButton("منح إذن العرض فوق التطبيقات");
        overlayBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(i);
            }
        });
        panels[3].addView(overlayBtn);
        LinearLayout flRow1 = new LinearLayout(this);
        flRow1.setOrientation(LinearLayout.HORIZONTAL);
        addRowButton(flRow1, "فيسبوك لايت", floatClick("https://m.facebook.com", "فيسبوك لايت"));
        addRowButton(flRow1, "انستغرام", floatClick("https://www.instagram.com", "انستغرام"));
        panels[3].addView(flRow1);
        LinearLayout flRow2 = new LinearLayout(this);
        flRow2.setOrientation(LinearLayout.HORIZONTAL);
        addRowButton(flRow2, "جيميل", floatClick("https://mail.google.com", "جيميل"));
        addRowButton(flRow2, "تيك توك", floatClick("https://m.tiktok.com", "تيك توك"));
        panels[3].addView(flRow2);
        Button floatClose = makeButton("إغلاق كل النوافذ العائمة");
        floatClose.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(MainActivity.this, FloatingService.class);
                i.setAction(FloatingService.ACTION_CLOSE_ALL);
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    startForegroundService(i);
                } else {
                    startService(i);
                }
            }
        });
        panels[3].addView(floatClose);

        // ---------- Tools ----------
        panels[3].addView(makeSection("أدوات"));
        panels[3].addView(makeSmallSection("البروكسي (اختياري):"));
        final EditText proxyField = new EditText(this);
        proxyField.setHint("host:port أو user:pass@host:port");
        proxyField.setTextSize(14);
        proxyField.setSingleLine(true);
        proxyField.setBackgroundColor(0xFFFFFFFF);
        proxyField.setPadding(dp(12), dp(10), dp(12), dp(10));
        proxyField.setText(prefs.getString("proxy_raw", ""));
        panels[3].addView(proxyField);
        proxyStateView = new TextView(this);
        proxyStateView.setTextSize(13);
        proxyStateView.setTextColor(0xFF4B5563);
        proxyStateView.setPadding(0, dp(4), 0, 0);
        proxyStateView.setText(proxyStateText());
        panels[3].addView(proxyStateView);
        LinearLayout pxRow = new LinearLayout(this);
        pxRow.setOrientation(LinearLayout.HORIZONTAL);
        addRowButton(pxRow, "حفظ البروكسي", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveProxy(proxyField.getText().toString().trim());
            }
        });
        addRowButton(pxRow, "إيقاف البروكسي", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                saveProxy("");
                proxyField.setText("");
            }
        });
        addRowButton(pxRow, "عرض IP الحالي", new View.OnClickListener() {
            @Override public void onClick(View v) { showMyIp(); }
        });
        panels[3].addView(pxRow);

        panels[3].addView(makeSmallSection("مولد 2FA (TOTP):"));
        final EditText totpField = new EditText(this);
        totpField.setHint("أدخل السر (Base32)");
        totpField.setTextSize(14);
        totpField.setSingleLine(true);
        totpField.setBackgroundColor(0xFFFFFFFF);
        totpField.setPadding(dp(12), dp(10), dp(12), dp(10));
        panels[3].addView(totpField);
        totpCodeView = new TextView(this);
        totpCodeView.setTextSize(22);
        totpCodeView.setTextColor(0xFF1D4ED8);
        totpCodeView.setGravity(Gravity.CENTER);
        totpCodeView.setText("------");
        panels[3].addView(totpCodeView);
        totpLeftView = new TextView(this);
        totpLeftView.setTextSize(12);
        totpLeftView.setTextColor(0xFF6B7280);
        totpLeftView.setGravity(Gravity.CENTER);
        panels[3].addView(totpLeftView);
        Button totpBtn = makeButton("توليد كود 2FA");
        totpBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                totpSecret = totpField.getText().toString().trim();
                if (totpSecret.length() < 8) {
                    toast("أدخل سراً صحيحاً");
                    return;
                }
                startTotpTicker();
            }
        });
        panels[3].addView(totpBtn);

        TextView about = new TextView(this);
        about.setText("TAKER OTP Pro 5.1 — بناء نظيف من الصفر. الأرقام من takersms.eu.cc، "
                + "والأكواد تظهر لحظة وصولها فقط. عند أي عطل، يُحفظ تقرير في "
                + "Download/TAKER-OTP-crash.txt");
        about.setTextSize(12);
        about.setTextColor(0xFF9CA3AF);
        about.setGravity(Gravity.CENTER);
        about.setPadding(0, dp(16), 0, 0);
        panels[3].addView(about);

        root.addView(panels[0]);
        root.addView(panels[1]);
        root.addView(panels[2]);
        root.addView(panels[3]);
        showPanel(0);

        renderSlots();
        restoreLiveNumbers();
        pickStrongestRange();
    }

    @Override
    protected void onDestroy() {
        pollScheduled = false;
        totpTicking = false;
        bg.shutdownNow();
        super.onDestroy();
    }

    private void showPanel(final int idx) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 4; i++) {
                    panels[i].setVisibility(i == idx ? View.VISIBLE : View.GONE);
                    navBtns[i].setBackgroundColor(
                            i == idx ? 0xFF1D4ED8 : 0xFFE5E7EB);
                    navBtns[i].setTextColor(
                            i == idx ? 0xFFFFFFFF : 0xFF111827);
                }
            }
        });
    }

    // ---------- UI helpers ----------

    private TextView makeSection(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(17);
        t.setTextColor(0xFF111827);
        t.setPadding(0, dp(18), 0, dp(8));
        return t;
    }

    private TextView makeSmallSection(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(14);
        t.setTextColor(0xFF374151);
        t.setPadding(0, dp(10), 0, dp(4));
        return t;
    }

    private Button makeButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(16);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(52));
        lp.topMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private Button makeSmallButton(String text) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(15);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(48));
        lp.topMargin = dp(6);
        b.setLayoutParams(lp);
        return b;
    }

    private void addRowButton(LinearLayout row, String text,
                              View.OnClickListener l) {
        Button b = new Button(this);
        b.setText(text);
        b.setTextSize(14);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                0, dp(48), 1f);
        lp.setMargins(dp(3), dp(6), dp(3), 0);
        b.setLayoutParams(lp);
        b.setOnClickListener(l);
        row.addView(b);
    }

    private View.OnClickListener floatClick(final String url, final String title) {
        return new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openFloat(url, title);
            }
        };
    }

    private void openFloat(String url, String title) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                && !Settings.canDrawOverlays(this)) {
            toast("منح إذن العرض فوق التطبيقات أولاً");
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(i);
            return;
        }
        Intent i = new Intent(this, FloatingService.class);
        i.setAction(FloatingService.ACTION_OPEN_URL);
        i.putExtra(FloatingService.EXTRA_URL, url);
        i.putExtra(FloatingService.EXTRA_TITLE, title);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(i);
        } else {
            startService(i);
        }
    }

    private void openWeb(String url, String title) {
        Intent i = new Intent(this, WebViewActivity.class);
        i.putExtra(WebViewActivity.EXTRA_URL, url);
        i.putExtra(WebViewActivity.EXTRA_TITLE, title);
        startActivity(i);
    }

    private void toast(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                Toast.makeText(MainActivity.this, msg, Toast.LENGTH_SHORT).show();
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

    private void copyText(final String text, final String doneMsg) {
        if (text == null || text.length() == 0) {
            toast("لا يوجد شيء لنسخه");
            return;
        }
        ClipboardManager cm = (ClipboardManager)
                getSystemService(Context.CLIPBOARD_SERVICE);
        cm.setPrimaryClip(ClipData.newPlainText("taker", text));
        toast(doneMsg);
    }

    private static String fmtTime(long ms) {
        if (ms < 100000000000L) ms *= 1000L; // seconds -> ms
        return new SimpleDateFormat("HH:mm:ss", Locale.US).format(new Date(ms));
    }

    // ---------- Live number slots ----------

    private void renderSlots() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                for (int i = 0; i < 3; i++) {
                    Slot s = slots[i];
                    String label = "تبويب " + (i + 1) + "\n"
                            + (s.hasNumber() ? s.number
                                    : "فارغ");
                    slotViews[i].setText(label);
                    slotViews[i].setBackgroundColor(i == activeSlot
                            ? 0xFFBFDBFE : 0xFFE5E7EB);
                }
                Slot s = slots[activeSlot];
                if (s.hasNumber()) {
                    numberView.setText("+" + s.number + "\n"
                            + s.country
                            + (s.operator.length() > 0
                                    ? " • " + s.operator : "")
                            + "\n" + s.status);
                    otpView.setText("الكود: "
                            + (s.otp.length() > 0 ? s.otp : "— بانتظار الوصول..."));
                } else {
                    numberView.setText("لا يوجد رقم بعد");
                    otpView.setText("الكود: —");
                }
            }
        });
    }

    /** On start, restore slots from the LIVE /api/numbers/list — never
     *  from a saved cache, so nothing stale is ever shown as current. */
    private void restoreLiveNumbers() {
        if (!KeyVault.hasKey()) {
            setStatus("لا يوجد مفتاح API مضمّن — الأرقام غير متاحة");
            return;
        }
        setStatus("جاري تحميل أرقامك الحية...");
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
                            s.country = "";
                            s.operator = "";
                            s.otp = "";
                            s.status = "بانتظار الكود...";
                        }
                    }
                    if (n > 0) {
                        setStatus("تم تحميل " + n + " رقم حي من حسابك");
                    } else {
                        setStatus("لا توجد أرقام مخصصة لك حالياً");
                    }
                    renderSlots();
                } catch (Exception e) {
                    setStatus("تعذر الوصول للخادم — تحقق من النت وحاول مجدداً");
                }
            }
        });
    }

    /** Pick the strongest range for the chosen service from LIVE data:
     *  /api/services (ranges) + /api/console/logs (recent hits). The range
     *  with the most recent hits wins; otherwise the first listed range. */
    private void pickStrongestRange() {
        final String svc = SERVICES[chosenService];
        setStatus("جاري معرفة أقوى نطاق لـ " + SERVICE_AR[chosenService] + "...");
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
                        setService("لا توجد نطاقات لـ "
                                + SERVICE_AR[chosenService]
                                + " حالياً — جرّب خدمة أخرى");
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
                    final String msg = "الخدمة: " + SERVICE_AR[chosenService]
                            + " — أقوى نطاق الآن: " + strongestRange
                            + (hits[best] > 0 ? " (" + hits[best] + " رسالة حديثة)" : "");
                    setService(msg);
                    setStatus("جاهز — اضغط «جيب رقم»");
                } catch (Exception e) {
                    setService("تعذر الوصول للخادم — تحقق من النت");
                }
            }
        });
    }

    private void setService(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                serviceView.setText(msg);
            }
        });
    }

    private static String stripX(String range) {
        while (range.endsWith("X") || range.endsWith("x")) {
            range = range.substring(0, range.length() - 1);
        }
        return range;
    }

    private void getNumber() {
        if (!KeyVault.hasKey()) {
            toast("لا يوجد مفتاح API مضمّن — لا يمكن جلب رقم");
            return;
        }
        if (strongestPrefix.length() == 0) {
            toast("انتظر معرفة أقوى نطاق أولاً");
            pickStrongestRange();
            return;
        }
        final Slot slot = slots[activeSlot];
        if (slot.hasNumber() && slot.otp.length() == 0) {
            toast("لديك رقم بانتظار الكود في هذا التبويب");
            return;
        }
        setStatus("جاري جلب رقم " + SERVICE_AR[chosenService] + "...");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = "{\"prefix\":\"" + strongestPrefix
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
                    slot.status = "بانتظار الكود...";
                    setStatus("تم جلب الرقم — بانتظار الكود");
                    renderSlots();
                    schedulePoll();
                } catch (Exception e) {
                    setStatus("تعذر الوصول للخادم — تحقق من النت وحاول مجدداً");
                }
            }
        });
    }

    /** Check OTP for the active slot. silent=true means auto-poll tick. */
    private void checkOtp(final boolean silent) {
        final Slot slot = slots[activeSlot];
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
                        slot.otp = code;
                        slot.status = "وصل الكود ✓";
                        setStatus("وصل الكود للرقم +" + slot.number);
                        renderSlots();
                    } else if (!silent) {
                        setStatus("لم يصل كود بعد — الرقم بانتظار");
                    }
                } catch (Exception e) {
                    if (!silent) {
                        setStatus("تعذر الوصول للخادم — تحقق من النت");
                    }
                }
            }
        });
    }

    /** Digits-only fallback: pull a 4-8 digit code out of a message text. */
    private static String extractDigits(String msg) {
        if (msg == null) return "";
        StringBuilder digits = new StringBuilder();
        StringBuilder best = new StringBuilder();
        for (int i = 0; i < msg.length(); i++) {
            char c = msg.charAt(i);
            if (c >= '0' && c <= '9') {
                digits.append(c);
            } else {
                if (digits.length() >= 4 && digits.length() <= 8
                        && digits.length() > best.length()) {
                    best = new StringBuilder(digits.toString());
                }
                digits.setLength(0);
            }
        }
        if (digits.length() >= 4 && digits.length() <= 8
                && digits.length() > best.length()) {
            best = digits;
        }
        return best.toString();
    }

    private void schedulePoll() {
        if (!autoPoll || pollScheduled) return;
        pollScheduled = true;
        uiHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                pollScheduled = false;
                if (!autoPoll) return;
                Slot s = slots[activeSlot];
                if (s.hasNumber() && s.otp.length() == 0) {
                    checkOtp(true);
                    schedulePoll();
                }
            }
        }, 30000);
    }

    private void copySlotNumber() {
        copyText(slots[activeSlot].number, "تم نسخ الرقم");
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
        setStatus("جاري حذف الرقم...");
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
                        setStatus("تم حذف الرقم");
                        renderSlots();
                    } else {
                        setStatus("تعذر حذف الرقم (خطأ " + r.code + ")");
                    }
                } catch (Exception e) {
                    setStatus("تعذر الوصول للخادم — تحقق من النت");
                }
            }
        });
    }

    // ---------- Temp-mail ----------

    /** GuerrillaMail — the only provider with a keyless public API.
     *  The other 13 providers open in the in-app browser (real site,
     *  real inbox) — never a fake API that does not exist. */
    private void gmGenerate() {
        setStatus("جاري توليد إيميل...");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result r = api.publicGet(
                            "https://api.guerrillamail.com/ajax.php"
                            + "?f=get_email_address&lang=en");
                    if (r.code != 200) {
                        setStatus("تعذر توليد إيميل (خطأ " + r.code + ")");
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    gmEmail = j.optString("email_addr", "");
                    gmSid = j.optString("sid_token", "");
                    if (gmEmail.length() == 0) {
                        setStatus("تعذر توليد إيميل — حاول مجدداً");
                        return;
                    }
                    final String shown = gmEmail;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            mailAddrView.setText(shown);
                            mailBox.removeAllViews();
                        }
                    });
                    setStatus("تم توليد الإيميل");
                } catch (Exception e) {
                    setStatus("تعذر الوصول لخادم الإيميل — تحقق من النت");
                }
            }
        });
    }

    private void gmCheck() {
        if (gmSid.length() == 0) {
            toast("ولّد إيميلاً أولاً");
            return;
        }
        setStatus("جاري تحديث البريد...");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result r = api.publicGet(
                            "https://api.guerrillamail.com/ajax.php"
                            + "?f=check_email&seq=0&sid_token=" + gmSid);
                    if (r.code != 200) {
                        setStatus("تعذر تحديث البريد (خطأ " + r.code + ")");
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    final JSONArray list = j.optJSONArray("list");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            mailBox.removeAllViews();
                            if (list == null || list.length() == 0) {
                                TextView t = new TextView(MainActivity.this);
                                t.setText("لا توجد رسائل بعد — آخر تحديث: "
                                        + fmtTime(System.currentTimeMillis()));
                                t.setTextSize(13);
                                t.setTextColor(0xFF6B7280);
                                mailBox.addView(t);
                                return;
                            }
                            for (int i = 0; i < list.length(); i++) {
                                JSONObject o = list.optJSONObject(i);
                                if (o == null) continue;
                                final String id = o.optString("mail_id", "");
                                final String from = o.optString("mail_from", "");
                                final String subj = o.optString("mail_subject", "");
                                Button b = makeSmallButton(from + " — " + subj);
                                b.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        gmFetch(id);
                                    }
                                });
                                mailBox.addView(b);
                            }
                        }
                    });
                    setStatus("تم تحديث البريد");
                } catch (Exception e) {
                    setStatus("تعذر الوصول لخادم الإيميل — تحقق من النت");
                }
            }
        });
    }

    private void gmFetch(final String mailId) {
        setStatus("جاري فتح الرسالة...");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result r = api.publicGet(
                            "https://api.guerrillamail.com/ajax.php"
                            + "?f=fetch_email&email_id=" + mailId
                            + "&sid_token=" + gmSid);
                    if (r.code != 200) {
                        setStatus("تعذر فتح الرسالة (خطأ " + r.code + ")");
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    final String body = j.optString("mail_body", "");
                    final String subj = j.optString("mail_subject", "");
                    final String code = extractDigits(stripHtml(body));
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            mailBox.removeAllViews();
                            TextView t = new TextView(MainActivity.this);
                            t.setText(subj + "\n\n" + stripHtml(body));
                            t.setTextSize(14);
                            t.setTextColor(0xFF111827);
                            t.setBackgroundColor(0xFFFFFFFF);
                            t.setPadding(dp(12), dp(10), dp(12), dp(10));
                            mailBox.addView(t);
                            if (code.length() > 0) {
                                Button b = makeSmallButton("نسخ الكود: " + code);
                                b.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        copyText(code, "تم نسخ الكود");
                                    }
                                });
                                mailBox.addView(b);
                            }
                        }
                    });
                    setStatus("تم فتح الرسالة");
                } catch (Exception e) {
                    setStatus("تعذر فتح الرسالة — تحقق من النت");
                }
            }
        });
    }

    private static String stripHtml(String s) {
        if (s == null) return "";
        return s.replaceAll("<[^>]*>", " ")
                .replace("&nbsp;", " ").replace("&amp;", "&")
                .replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").trim();
    }

    /** The 14 verified temp-mail providers (+ RingBeta). GuerrillaMail is
     *  wired by API above; the rest open their real site in-app. */
    private static final String[][] MAIL_PROVIDERS = {
            {"Yopmail", "https://yopmail.com"},
            {"Fviainboxes", "https://fviainboxes.com"},
            {"Mail.CX", "https://mail.cx"},
            {"SmailPro", "https://smailpro.com"},
            {"Mailinator", "https://mailinator.com"},
            {"Emailondeck", "https://emailondeck.com"},
            {"Tempail", "https://tempail.com"},
            {"Mohmal", "https://mohmal.com"},
            {"MinuteInbox", "https://minuteinbox.com"},
            {"MailDrop", "https://maildrop.cc"},
            {"FakeMailGenerator", "https://fakemailgenerator.com"},
            {"Emailnator", "https://emailnator.com"},
            {"Temp-Mail.io", "https://temp-mail.io"},
            {"RingBeta (بريد مجاني)", "https://ringbeta.com/temp-mail"},
    };

    private void addProviderButtons(LinearLayout root) {
        LinearLayout row = null;
        for (int i = 0; i < MAIL_PROVIDERS.length; i++) {
            if (i % 2 == 0) {
                row = new LinearLayout(this);
                row.setOrientation(LinearLayout.HORIZONTAL);
                root.addView(row);
            }
            final String name = MAIL_PROVIDERS[i][0];
            final String url = MAIL_PROVIDERS[i][1];
            Button b = new Button(this);
            b.setText(name);
            b.setTextSize(14);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    0, dp(48), 1f);
            lp.setMargins(dp(3), dp(6), dp(3), 0);
            b.setLayoutParams(lp);
            b.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openWeb(url, name);
                }
            });
            row.addView(b);
        }
    }

    // ---------- Live traffic & code history (keyless, live only) ----------

    private void refreshTraffic() {
        setStatus("جاري تحديث الحركة الحية...");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result r = api.takerGet("/api/console/logs", false);
                    if (r.code != 200) {
                        setStatus("تعذر تحميل الحركة (خطأ " + r.code + ")");
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    final JSONArray logs = j.optJSONArray("logs");
                    final String stamp = fmtTime(System.currentTimeMillis());
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            trafficBox.removeAllViews();
                            TextView h = new TextView(MainActivity.this);
                            h.setText("آخر تحديث: " + stamp + " (آخر 15 دقيقة)");
                            h.setTextSize(12);
                            h.setTextColor(0xFF6B7280);
                            trafficBox.addView(h);
                            if (logs == null || logs.length() == 0) {
                                TextView t = new TextView(MainActivity.this);
                                t.setText("لا توجد حركة حديثة");
                                t.setTextSize(13);
                                t.setTextColor(0xFF6B7280);
                                trafficBox.addView(t);
                                return;
                            }
                            int n = Math.min(logs.length(), 15);
                            for (int i = 0; i < n; i++) {
                                JSONObject o = logs.optJSONObject(i);
                                if (o == null) continue;
                                TextView t = new TextView(MainActivity.this);
                                t.setText(fmtTime(o.optLong("time", 0)) + "  "
                                        + o.optString("sid", "?") + "  "
                                        + o.optString("range", ""));
                                t.setTextSize(13);
                                t.setTextColor(0xFF111827);
                                t.setBackgroundColor(0xFFFFFFFF);
                                t.setPadding(dp(10), dp(8), dp(10), dp(8));
                                trafficBox.addView(t);
                            }
                        }
                    });
                    setStatus("تم تحديث الحركة");
                } catch (Exception e) {
                    setStatus("تعذر الوصول للخادم — تحقق من النت");
                }
            }
        });
    }

    private void refreshHistory() {
        setStatus("جاري تحديث السجل الحي...");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result r = api.takerGet("/api/otps/all", false);
                    if (r.code != 200) {
                        setStatus("تعذر تحميل السجل (خطأ " + r.code + ")");
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    final JSONArray otps = j.optJSONArray("otps");
                    final String stamp = fmtTime(System.currentTimeMillis());
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            historyBox.removeAllViews();
                            TextView h = new TextView(MainActivity.this);
                            h.setText("آخر تحديث: " + stamp
                                    + " — بيانات حية فقط، لا شيء محفوظ");
                            h.setTextSize(12);
                            h.setTextColor(0xFF6B7280);
                            historyBox.addView(h);
                            if (otps == null || otps.length() == 0) {
                                TextView t = new TextView(MainActivity.this);
                                t.setText("لا توجد أكواد بعد");
                                t.setTextSize(13);
                                t.setTextColor(0xFF6B7280);
                                historyBox.addView(t);
                                return;
                            }
                            int n = Math.min(otps.length(), 20);
                            for (int i = 0; i < n; i++) {
                                JSONObject o = otps.optJSONObject(i);
                                if (o == null) continue;
                                final String num = o.optString("number", "");
                                final String code = o.optString("code", "");
                                TextView t = new TextView(MainActivity.this);
                                t.setText(fmtTime(o.optLong("time", 0)) + "  +"
                                        + num + "  —  " + code);
                                t.setTextSize(13);
                                t.setTextColor(0xFF111827);
                                t.setBackgroundColor(0xFFFFFFFF);
                                t.setPadding(dp(10), dp(8), dp(10), dp(8));
                                t.setOnClickListener(new View.OnClickListener() {
                                    @Override
                                    public void onClick(View v) {
                                        copyText(code, "تم نسخ الكود");
                                    }
                                });
                                historyBox.addView(t);
                            }
                        }
                    });
                    setStatus("تم تحديث السجل");
                } catch (Exception e) {
                    setStatus("تعذر الوصول للخادم — تحقق من النت");
                }
            }
        });
    }

    // ---------- Tools: proxy, IP, TOTP ----------

    private void loadProxyPrefs() {
        String host = prefs.getString("proxy_host", "");
        int port = prefs.getInt("proxy_port", 0);
        String user = prefs.getString("proxy_user", "");
        String pass = prefs.getString("proxy_pass", "");
        api.setProxy(host, port, user, pass);
    }

    private String proxyStateText() {
        if (api.hasProxy()) return "البروكسي: مفعّل";
        return "البروكسي: متوقف";
    }

    /** Accepts "host:port" or "user:pass@host:port". Empty string = off. */
    private void saveProxy(String raw) {
        String host = "";
        int port = 0;
        String user = "";
        String pass = "";
        if (raw.length() > 0) {
            String rest = raw;
            int at = raw.lastIndexOf('@');
            if (at >= 0) {
                String cred = raw.substring(0, at);
                rest = raw.substring(at + 1);
                int colon = cred.indexOf(':');
                if (colon >= 0) {
                    user = cred.substring(0, colon);
                    pass = cred.substring(colon + 1);
                } else {
                    user = cred;
                }
            }
            int colon = rest.lastIndexOf(':');
            if (colon > 0) {
                host = rest.substring(0, colon);
                try {
                    port = Integer.parseInt(rest.substring(colon + 1));
                } catch (NumberFormatException e) {
                    port = 0;
                }
            }
        }
        if (raw.length() > 0 && (host.length() == 0 || port <= 0)) {
            toast("صيغة البروكسي غير صحيحة — مثال: 1.2.3.4:8080");
            return;
        }
        SharedPreferences.Editor ed = prefs.edit();
        ed.putString("proxy_raw", raw);
        ed.putString("proxy_host", host);
        ed.putInt("proxy_port", port);
        ed.putString("proxy_user", user);
        ed.putString("proxy_pass", pass);
        ed.apply();
        api.setProxy(host, port, user, pass);
        proxyStateView.setText(proxyStateText());
        toast(raw.length() > 0 ? "تم حفظ البروكسي" : "تم إيقاف البروكسي");
    }

    private void showMyIp() {
        setStatus("جاري معرفة IP الحالي...");
        bg.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient.Result r = api.publicGet("https://api.ipify.org?format=json");
                    if (r.code != 200) {
                        setStatus("تعذر معرفة IP (خطأ " + r.code + ")");
                        return;
                    }
                    JSONObject j = new JSONObject(r.body);
                    final String ip = j.optString("ip", "");
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            proxyStateView.setText("IP الحالي: " + ip
                                    + " — " + proxyStateText());
                        }
                    });
                    setStatus("تم عرض IP الحالي");
                } catch (Exception e) {
                    setStatus("تعذر معرفة IP — تحقق من النت");
                }
            }
        });
    }

    private void startTotpTicker() {
        if (!totpTicking) {
            totpTicking = true;
            uiHandler.post(totpTick);
        } else {
            updateTotp();
        }
    }

    private final Runnable totpTick = new Runnable() {
        @Override
        public void run() {
            if (!totpTicking) return;
            updateTotp();
            uiHandler.postDelayed(this, 1000);
        }
    };

    private void updateTotp() {
        if (totpSecret.length() == 0) return;
        long now = System.currentTimeMillis();
        String code = Totp.code(totpSecret, now);
        if (code.length() == 0) {
            totpCodeView.setText("سر غير صحيح");
            totpLeftView.setText("");
            return;
        }
        totpCodeView.setText(code);
        totpLeftView.setText("ينتهي خلال " + Totp.secondsLeft(now) + " ثانية");
    }
}
