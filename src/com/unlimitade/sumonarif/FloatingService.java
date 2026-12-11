package com.unlimitade.sumonarif;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Intent;
import android.content.pm.ServiceInfo;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.WindowManager;
import android.widget.Toast;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Foreground service that owns all floating windows and keeps them alive
 * with a small control notification ("Close All" action).
 * One service, many windows: each OPEN_URL intent adds another window.
 */
public class FloatingService extends Service implements FloatWindow.Listener {

    public static final String ACTION_OPEN_URL =
            "com.unlimitade.sumonarif.OPEN_URL";
    public static final String ACTION_CLOSE_ALL =
            "com.unlimitade.sumonarif.CLOSE_ALL";
    public static final String ACTION_CLOSE_WINDOW =
            "com.unlimitade.sumonarif.CLOSE_WINDOW";
    public static final String EXTRA_URL = "url";
    public static final String EXTRA_TITLE = "title";
    public static final String EXTRA_ID = "id";

    private static final int NOTIF_ID = 2001;
    private static final String CHANNEL_ID = "taker_otp_v5_float";

    private WindowManager windowManager;
    private final Map<Integer, FloatWindow> windows = new LinkedHashMap<Integer, FloatWindow>();
    private int nextId = 1;

    @Override
    public void onCreate() {
        super.onCreate();
        // 6.1.22: AUTOMATIC proxy — apply his saved proxy before
        // any floating WebView is created in this process.
        ProxyPrefs.applyToWebView(this);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        startForegroundWithNotification();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent == null) return START_STICKY;
        String action = intent.getAction();
        if (ACTION_OPEN_URL.equals(action)) {
            String url = intent.getStringExtra(EXTRA_URL);
            String title = intent.getStringExtra(EXTRA_TITLE);
            if (url != null && !url.isEmpty()) {
                if (title == null || title.isEmpty()) title = url;
                // Reopen the same service's window where he stopped
                // instead of stacking a duplicate on top of it.
                for (FloatWindow w : windows.values()) {
                    if (title.equals(w.getTitle())) {
                        w.restore();
                        return START_STICKY;
                    }
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M
                        && !Settings.canDrawOverlays(this)) {
                    // No overlay permission: say so instead of failing
                    // silently (the 5.1 bug: windows never appeared and
                    // nothing explained why).
                    Toast.makeText(this,
                            Lang.t("Floating windows need the “Display over other apps” permission — ")
                            + Lang.t("enable it in the app settings"),
                            Toast.LENGTH_LONG).show();
                    return START_STICKY;
                }
                int id = nextId++;
                FloatWindow w = new FloatWindow(
                        this, windowManager, id, title, url, this);
                windows.put(id, w);
                w.show();
                if (!w.isShown()) {
                    windows.remove(id);
                    Toast.makeText(this,
                            Lang.t("Could not open the floating window — try again"),
                            Toast.LENGTH_LONG).show();
                }
            }
        } else if (ACTION_CLOSE_ALL.equals(action)) {
            closeAll();
        } else if (ACTION_CLOSE_WINDOW.equals(action)) {
            int id = intent.getIntExtra(EXTRA_ID, -1);
            FloatWindow w = windows.get(id);
            if (w != null) w.close();
        }
        return START_STICKY;
    }

    @Override
    public void onDestroy() {
        closeAll();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }

    @Override
    public void onClosed(FloatWindow w) {
        windows.remove(w.getId());
        if (windows.isEmpty()) stopSelf();
    }

    private void closeAll() {
        for (FloatWindow w : windows.values()) {
            try { w.close(); } catch (Exception ignored) {}
        }
        windows.clear();
        stopSelf();
    }

    private void startForegroundWithNotification() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    CHANNEL_ID, Lang.t("Floating windows"),
                    NotificationManager.IMPORTANCE_LOW);
            ch.setDescription(Lang.t("Shown while floating windows are running."));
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

        Intent closeAllIntent = new Intent(this, FloatingService.class);
        closeAllIntent.setAction(ACTION_CLOSE_ALL);
        PendingIntent closePi = PendingIntent.getService(
                this, 1, closeAllIntent, piFlags);

        Notification.Builder b;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            b = new Notification.Builder(this, CHANNEL_ID);
        } else {
            b = new Notification.Builder(this);
        }
        Notification notif = b
                .setContentTitle(Lang.t("TAKER OTP Pro is running"))
                .setContentText(Lang.t("Floating windows are open — tap to return to the app"))
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pi)
                .addAction(0, Lang.t("Close All"), closePi)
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
