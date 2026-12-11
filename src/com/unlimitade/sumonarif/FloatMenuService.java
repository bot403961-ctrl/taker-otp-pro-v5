package com.unlimitade.sumonarif;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ServiceInfo;
import android.graphics.PixelFormat;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.util.DisplayMetrics;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;

/**
 * (38) Floating action menu + (42) floating copy/paste chip.
 *
 * A small 48dp "•••" bubble (same size as the 6.0.2 minimize bubble,
 * plain label — no fake brand icon) that floats over other apps.
 * Tapping it opens a small menu:
 *   Get Mail     -> TempMailActivity
 *   Get Password -> copies the Agent's signup password (no window)
 *   Get 2FA      -> TotpActivity
 *   Get Old Code -> OtpHistoryActivity
 * plus (42) the latest arrived code, read from Group 1's
 * OtpHistoryStore (OtpHistoryStore.list(ctx), newest entry by time),
 * with a one-tap Copy button.
 *
 * Paste is clipboard-based ONLY: the menu copies the code, the user
 * pastes it manually wherever he needs it. There is no automatic
 * paste into another app — Android does not allow a service to type
 * into other apps' fields.
 *
 * Overlay pattern follows FloatingService/FloatWindow: a foreground
 * service (SYSTEM_ALERT_WINDOW, TYPE_APPLICATION_OVERLAY) with a
 * small control notification. The bubble position is saved in
 * SharedPreferences "taker_tools_mail" (keys fm_bx / fm_by).
 */
public class FloatMenuService extends Service {

    public static final String ACTION_SHOW =
            "com.unlimitade.sumonarif.FLOAT_MENU_SHOW";
    public static final String ACTION_HIDE =
            "com.unlimitade.sumonarif.FLOAT_MENU_HIDE";

    private static final int NOTIF_ID = 2002;
    private static final String CHANNEL_ID = "taker_otp_v5_float_menu";
    private static final String PREFS = "taker_tools_mail";

    private WindowManager windowManager;
    private View bubble;
    private WindowManager.LayoutParams bubbleParams;
    private boolean bubbleShown = false;
    private View menu;
    private WindowManager.LayoutParams menuParams;
    private boolean menuShown = false;
    private TextView latestCodeView;
    private Button copyLatestBtn;

    private int screenW;
    private int screenH;

    @Override
    public void onCreate() {
        super.onCreate();
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        DisplayMetrics dm = getResources().getDisplayMetrics();
        screenW = dm.widthPixels;
        screenH = dm.heightPixels;
        startForegroundWithNotification();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_STICKY;
        String action = intent.getAction();
        if (ACTION_SHOW.equals(action)) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                    && !Settings.canDrawOverlays(this)) {
                Toast.makeText(this,
                        Lang.t("The floating menu needs the “Display over other apps” ")
                        + Lang.t("permission — enable it in the app settings"),
                        Toast.LENGTH_LONG).show();
                stopSelf();
                return START_NOT_STICKY;
            }
            showBubble();
        } else if (ACTION_HIDE.equals(action)) {
            hideAll();
            stopSelf();
            return START_NOT_STICKY;
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        hideAll();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private int overlayType() {
        return (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
    }

    // ---------- Bubble ----------

    private void showBubble() {
        if (bubbleShown) return;

        SharedPreferences p =
                getSharedPreferences(PREFS, MODE_PRIVATE);
        int bx = p.getInt("fm_bx", screenW - dp(64));
        int by = p.getInt("fm_by", screenH / 3);

        bubbleParams = new WindowManager.LayoutParams(
                dp(48), dp(48), overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        bubbleParams.gravity = Gravity.TOP | Gravity.START;
        bubbleParams.x = Math.max(0, Math.min(bx, screenW - dp(48)));
        bubbleParams.y = Math.max(0, Math.min(by, screenH - dp(48)));

        TextView b = new TextView(this);
        b.setText("•••");
        b.setTextSize(14);
        b.setTextColor(0xFFFFFFFF);
        b.setGravity(Gravity.CENTER);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.OVAL);
        bg.setColor(UiKit.BLUE);
        b.setBackground(bg);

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
                        bubbleParams.x = Math.max(0, Math.min(
                                down[0] + dx, screenW - dp(48)));
                        bubbleParams.y = Math.max(0, Math.min(
                                down[1] + dy, screenH - dp(48)));
                        safeUpdate(bubble, bubbleParams);
                        return true;
                    case MotionEvent.ACTION_UP:
                        saveBubblePos();
                        if (!moved[0]) toggleMenu();
                        return true;
                    default:
                        return false;
                }
            }
        });

        bubble = b;
        try {
            windowManager.addView(bubble, bubbleParams);
            bubbleShown = true;
        } catch (Exception e) {
            bubbleShown = false;
            Toast.makeText(this, Lang.t("Could not show the floating menu"),
                    Toast.LENGTH_LONG).show();
        }
    }

    private void saveBubblePos() {
        if (bubbleParams == null) return;
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                .putInt("fm_bx", bubbleParams.x)
                .putInt("fm_by", bubbleParams.y)
                .apply();
    }

    // ---------- Menu ----------

    private void toggleMenu() {
        if (menuShown) {
            hideMenu();
        } else {
            showMenu();
        }
    }

    private void showMenu() {
        if (menuShown) return;
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setColor(Theme.card(this));
        bg.setCornerRadius(dp(16));
        bg.setStroke(dp(1), Theme.line(this));
        root.setBackground(bg);
        root.setPadding(dp(12), dp(10), dp(12), dp(10));

        TextView title = UiKit.title(this, Lang.t("Quick Menu"));
        title.setTextSize(11);
        root.addView(title);

        // (42) Latest arrived code, with one-tap Copy.
        LinearLayout codeRow = UiKit.row(this);
        codeRow.setPadding(0, dp(8), 0, dp(4));
        TextView codeLabel = UiKit.label(this, Lang.t("Latest code:"));
        codeRow.addView(codeLabel);
        latestCodeView = UiKit.body(this, "—");
        latestCodeView.setTextSize(14);
        latestCodeView.setTextColor(UiKit.BLUE_DARK);
        latestCodeView.setTypeface(null, android.graphics.Typeface.BOLD);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        clp.setMargins(dp(6), 0, dp(6), 0);
        latestCodeView.setLayoutParams(clp);
        codeRow.addView(latestCodeView);
        copyLatestBtn = UiKit.iconButton(this, Lang.t("Copy"),
                UiKit.BLUE, 0xFFFFFFFF, "copy", 0xFFFFFFFF);
        copyLatestBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                UiKit.copyText(FloatMenuService.this,
                        (String) copyLatestBtn.getTag(), Lang.t("Code copied"));
            }
        });
        codeRow.addView(copyLatestBtn);
        root.addView(codeRow);
        TextView pasteNote = UiKit.label(this,
                Lang.t("Paste is manual: copy the code, then paste it yourself ")
                + Lang.t("in the app that needs it."));
        pasteNote.setPadding(0, 0, 0, dp(6));
        root.addView(pasteNote);
        refreshLatestCode();

        addMenuButton(root, Lang.t("Get Mail"), "mail", TempMailActivity.class);
        // 6.1.22: no Presets window any more — preparing signup data
        // is the AGENT's job. "Get Password" copies the Agent's
        // password straight away (preparing one first when none
        // exists yet). Nothing opens, nothing to fill by hand.
        Button getPassBtn = UiKit.iconButton(this, Lang.t("Get Password"), 0,
                Theme.ink(this), "key", Theme.ink(this));
        getPassBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                AgentPreset.ensurePreset(FloatMenuService.this, null);
                String pw = AgentPreset.savedPassword(FloatMenuService.this);
                if (pw.length() == 0) {
                    UiKit.toast(FloatMenuService.this,
                            Lang.t("Could not prepare signup data — try again"));
                    return;
                }
                UiKit.copyText(FloatMenuService.this, pw,
                        Lang.t("Password copied"));
            }
        });
        root.addView(fullWidth(getPassBtn));
        addMenuButton(root, Lang.t("Get 2FA"), "key", TotpActivity.class);
        // 6.1.22: "Get Code" is gone — it opened the same history as
        // "Get Old Code", and the latest code already sits above
        // with its own copy button. One button per thing, no duplicates.
        addMenuButton(root, Lang.t("Get Old Code"), "history", OtpHistoryActivity.class);

        Button closeMenuBtn = UiKit.iconButton(this, Lang.t("Close"),
                Theme.chipOff(this), Theme.ink(this), "close", Theme.ink(this));
        closeMenuBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideMenu();
            }
        });
        root.addView(fullWidth(closeMenuBtn));
        Button hideBtn = UiKit.iconButton(this, Lang.t("Hide"),
                0xFFFEE2E2, 0xFFB91C1C, "eye", 0xFFB91C1C);
        hideBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                hideAll();
                stopSelf();
            }
        });
        root.addView(fullWidth(hideBtn));

        int w = Math.min(dp(280), screenW - dp(32));
        menuParams = new WindowManager.LayoutParams(
                w, WindowManager.LayoutParams.WRAP_CONTENT, overlayType(),
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT);
        menuParams.gravity = Gravity.TOP | Gravity.START;
        int mx = bubbleParams != null ? bubbleParams.x : dp(16);
        int my = bubbleParams != null ? bubbleParams.y + dp(56) : dp(100);
        menuParams.x = Math.max(dp(8), Math.min(mx, screenW - w - dp(8)));
        menuParams.y = Math.max(dp(8),
                Math.min(my, screenH - dp(200)));

        menu = root;
        try {
            windowManager.addView(menu, menuParams);
            menuShown = true;
        } catch (Exception e) {
            menuShown = false;
            menu = null;
        }
    }

    private void addMenuButton(LinearLayout root, String label, String kind,
                               final Class<?> target) {
        Button b = UiKit.iconButton(this, label, 0, Theme.ink(this),
                kind, Theme.ink(this));
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openActivity(target);
            }
        });
        root.addView(fullWidth(b));
    }

    private Button fullWidth(Button b) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.setMargins(0, 0, 0, dp(6));
        b.setLayoutParams(lp);
        return b;
    }

    private void openActivity(Class<?> target) {
        hideMenu();
        try {
            Intent i = new Intent(this, target);
            i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Toast.makeText(this, Lang.t("Could not open that screen"),
                    Toast.LENGTH_SHORT).show();
        }
    }

    /** Newest entry wins by time, so the order Group 1 returns the
     *  list in does not matter. */
    private void refreshLatestCode() {
        String code = "";
        try {
            List<OtpHistoryStore.Entry> list = OtpHistoryStore.list(this);
            long bestTime = Long.MIN_VALUE;
            if (list != null) {
                for (OtpHistoryStore.Entry e : list) {
                    if (e != null && e.code != null
                            && e.code.length() > 0
                            && e.timeMs >= bestTime) {
                        bestTime = e.timeMs;
                        code = e.code;
                    }
                }
            }
        } catch (Exception ignored) {
            // No history yet (or store not ready): show "—", never crash.
            code = "";
        }
        if (latestCodeView != null) {
            latestCodeView.setText(code.length() > 0 ? code : "—");
        }
        if (copyLatestBtn != null) {
            copyLatestBtn.setTag(code);
            copyLatestBtn.setVisibility(
                    code.length() > 0 ? View.VISIBLE : View.GONE);
        }
    }

    private void hideMenu() {
        if (menuShown && menu != null) {
            try { windowManager.removeView(menu); } catch (Exception ignored) {}
            menuShown = false;
            menu = null;
        }
    }

    private void hideAll() {
        hideMenu();
        if (bubbleShown && bubble != null) {
            try { windowManager.removeView(bubble); } catch (Exception ignored) {}
            bubbleShown = false;
            bubble = null;
        }
    }

    private void safeUpdate(View v, WindowManager.LayoutParams p) {
        try { windowManager.updateViewLayout(v, p); } catch (Exception ignored) {}
    }

    // ---------- Foreground notification (same pattern as FloatingService) ----------

    private void startForegroundWithNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, Lang.t("Floating menu"),
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription(Lang.t("Shown while the floating quick menu is running."));
            NotificationManager nm =
                    (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
            if (nm != null) nm.createNotificationChannel(ch);
        }

        Intent openApp = new Intent(this, MainActivity.class);
        openApp.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK
                | Intent.FLAG_ACTIVITY_REORDER_TO_FRONT);
        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }
        PendingIntent pi = PendingIntent.getActivity(this, 0, openApp, piFlags);

        Intent hideIntent = new Intent(this, FloatMenuService.class);
        hideIntent.setAction(ACTION_HIDE);
        PendingIntent hidePi = PendingIntent.getService(
                this, 1, hideIntent, piFlags);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        Notification notif = b
                .setContentTitle(Lang.t("TAKER OTP Pro is running"))
                .setContentText(Lang.t("Floating quick menu is open — tap to return to the app"))
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pi)
                .addAction(0, Lang.t("Hide"), hidePi)
                .setOngoing(true)
                .build();

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIF_ID, notif,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIF_ID, notif);
        }
    }
}
