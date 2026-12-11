package com.unlimitade.sumonarif;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.DialogInterface;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.ApplicationInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.util.Log;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;

/**
 * In-app updater (6.1.3).
 *
 * How it works, honestly:
 *  - On launch (once per process) and from Settings, the app fetches a
 *    small JSON manifest from GitHub Pages. The manifest names the
 *    latest version and the changes of that update, in Arabic (فصحى)
 *    and English.
 *  - When a newer version exists the app shows it IMMEDIATELY in a
 *    dialog that names the changes — no silent update, no vague
 *    "new version available".
 *  - The update downloads ONLY a small binary patch (TKUP1 format:
 *    COPY/DATA ops against the installed APK), never the full APK.
 *    The patch is verified (SHA-256) and applied to the installed
 *    APK bytes; the rebuilt APK is verified again (SHA-256 from the
 *    manifest) BEFORE anything is installed. If any check fails the
 *    app says so plainly and installs nothing — no fake "updated".
 *  - Install goes through the system PackageInstaller, so the user
 *    always sees the real install screen and confirms. If the
 *    "install unknown apps" permission is missing, the app explains
 *    and opens the exact settings page.
 *
 * The patch is generated at publish time by tools/make_patch.py
 * (old signed APK -> new signed APK); the manifest is published by
 * tools/publish_update.py after the release APK is signed.
 *
 * 6.1.22 fix — "I tap Download and it vanishes, nothing happens":
 * the download ran silently in the background with only a 2-second
 * toast: on a slow connection the 30-second read timeout killed the
 * 199 KB patch mid-download and the failure showed only as a short
 * toast he never saw. Now the download shows a real progress dialog
 * (KB downloaded / total, with Cancel), uses the same browser
 * User-Agent as ApiClient and patient timeouts (30s connect / 60s
 * read), and ANY failure opens a dialog naming the reason with a
 * Retry button — never a vanishing toast again.
 */
public final class Updater {

    private static final String TAG = "TAKER_UPDATER";

    /** Production manifest, served by GitHub Pages (repo branch 6.1.0 /docs). */
    public static final String MANIFEST_URL =
            "https://bot403961-ctrl.github.io/taker-otp-pro-v5/version.json";

    private static final String PREFS = "taker_updater";
    private static final String KEY_DISMISSED = "dismissed_for_version";
    /** Last successful manifest fetch, for the throttled resume check. */
    private static final String KEY_LAST_CHECK = "last_check_ms";
    /** Newest version any check has seen (shown in Settings without tapping). */
    private static final String KEY_KNOWN_CODE = "known_update_code";
    private static final String KEY_KNOWN_NAME = "known_update_name";
    /** Resume re-check at most this often (30 min). */
    private static final long RESUME_CHECK_INTERVAL_MS = 30L * 60L * 1000L;

    /** Launch check runs once per process (recreate() must not re-show). */
    private static boolean sCheckedThisProcess = false;

    /** 6.1.22: same browser User-Agent as ApiClient (the manifest
     *  fetch that works) — the patch download used to send none. */
    private static final String UA =
            "Mozilla/5.0 (Linux; Android 15; HONOR X5c Plus) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/126.0.0.0 Mobile Safari/537.36";

    /** 6.1.22: set by the progress dialog's Cancel button; the
     *  download loop checks it and aborts cleanly. */
    private static volatile boolean sCancelDownload = false;

    private Updater() {}

    /** Launch check. urlOverride is a CI test hook (intent extra) — null in production. */
    public static void checkOnLaunch(final Activity activity, final String urlOverride) {
        if (sCheckedThisProcess) return;
        sCheckedThisProcess = true;
        check(activity, urlOverride, null, false);
    }

    /** Settings check: shows the result in the status view when there is no update.
     * Manual: always shows the dialog again even if the user tapped "Later"
     * before — dismissal only stops the AUTOMATIC pop-up, it must never
     * trap the user out of updating (6.1.5). */
    public static void checkNow(final Activity activity, final TextView statusView) {
        check(activity, null, statusView, true);
    }

    /** Resume check (6.1.5): the launch check runs once per process, so an
     * app left open never notices an update published later. Re-check on
     * resume, at most once every 30 minutes. Shows the dialog itself
     * when an update is found (unless dismissed for that version). */
    public static void checkOnResume(final Activity activity) {
        SharedPreferences p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        long last = p.getLong(KEY_LAST_CHECK, 0);
        if (System.currentTimeMillis() - last < RESUME_CHECK_INTERVAL_MS) return;
        check(activity, null, null, false);
    }

    /** Settings (6.1.5): show the update message below the check button
     * automatically, from the newest version any check has seen — no
     * tapping needed. Does nothing when there is no known update. */
    public static void showKnownUpdate(final Activity activity, final TextView statusView) {
        SharedPreferences p = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        final int knownCode = p.getInt(KEY_KNOWN_CODE, 0);
        final String knownName = p.getString(KEY_KNOWN_NAME, "");
        if (knownCode <= 0 || knownName.length() == 0) return;
        try {
            PackageInfo info = activity.getPackageManager()
                    .getPackageInfo(activity.getPackageName(), 0);
            if (knownCode <= info.versionCode) return;
        } catch (Exception ignored) {
            return;
        }
        final String msg = String.format(
                Lang.get(activity, "update_available"), knownName);
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                statusView.setText(msg);
            }
        });
    }

    private static void check(final Activity activity, final String urlOverride,
                              final TextView statusView, final boolean manual) {
        final String url = (urlOverride != null && urlOverride.length() > 0)
                ? urlOverride : MANIFEST_URL;
        Log.i(TAG, "UPDATE_CHECK_START " + url);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    ApiClient api = new ApiClient();
                    ApiClient.Result r = api.publicGet(url);
                    if (r.code != 200) {
                        fail(activity, statusView, "HTTP " + r.code);
                        return;
                    }
                    final Manifest m = Manifest.parse(r.body);
                    PackageInfo info = activity.getPackageManager()
                            .getPackageInfo(activity.getPackageName(), 0);
                    final int localCode = info.versionCode;
                    Log.i(TAG, "UPDATE_CHECK_DONE remote=" + m.versionName
                            + " (" + m.versionCode + ") local=" + localCode);
                    SharedPreferences p = activity.getSharedPreferences(
                            PREFS, Context.MODE_PRIVATE);
                    // 6.1.5: remember when we last checked, and the newest
                    // version seen, so the resume check can throttle and
                    // Settings can show the message without tapping.
                    p.edit().putLong(KEY_LAST_CHECK,
                            System.currentTimeMillis()).apply();
                    if (m.versionCode <= localCode) {
                        Log.i(TAG, "UPDATE_NONE latest=" + info.versionName);
                        p.edit().remove(KEY_KNOWN_CODE)
                                .remove(KEY_KNOWN_NAME).apply();
                        if (statusView != null) {
                            final String msg = Lang.get(activity, "latest_version")
                                    + " (" + info.versionName + ")";
                            activity.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    statusView.setText(msg);
                                }
                            });
                        }
                        return;
                    }
                    p.edit().putInt(KEY_KNOWN_CODE, m.versionCode)
                            .putString(KEY_KNOWN_NAME, m.versionName).apply();
                    if (!manual && p.getInt(KEY_DISMISSED, -1) == m.versionCode) {
                        Log.i(TAG, "UPDATE_DISMISSED_SKIP " + m.versionCode);
                        if (statusView != null) {
                            // Still say so in the line below the button.
                            final String msg = String.format(
                                    Lang.get(activity, "update_available"),
                                    m.versionName);
                            activity.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    statusView.setText(msg);
                                }
                            });
                        }
                        return;
                    }
                    // 6.1.5 fix: the Settings status line stayed on
                    // "Checking…" when an update was found, because only
                    // the dialog signalled it. Say so in the line too.
                    if (statusView != null) {
                        final String msg = String.format(
                                Lang.get(activity, "update_available"),
                                m.versionName);
                        activity.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                statusView.setText(msg);
                            }
                        });
                    }
                    showUpdateDialog(activity, m);
                } catch (Exception e) {
                    String msg = e.getMessage();
                    fail(activity, statusView,
                            msg == null ? e.getClass().getSimpleName() : msg);
                }
            }
        }).start();
    }

    private static void fail(final Activity activity, final TextView statusView,
                             final String reason) {
        Log.i(TAG, "UPDATE_CHECK_FAILED " + reason);
        if (statusView == null) return;
        final String msg = Lang.get(activity, "version_failed") + reason;
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                statusView.setText(msg);
            }
        });
    }

    /** The immediate notice: names the update's changes in the UI language. */
    private static void showUpdateDialog(final Activity activity, final Manifest m) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing()) return;
                boolean ar = Lang.isArabic(activity);
                ArrayList<String> changes = ar ? m.changesAr : m.changesEn;
                if (changes.isEmpty()) {
                    changes = ar ? m.changesEn : m.changesAr;
                }
                StringBuilder msg = new StringBuilder();
                msg.append(Lang.get(activity, "update_changes")).append("\n");
                for (String c : changes) {
                    msg.append("• ").append(c).append("\n");
                }
                // 6.1.7: show the size of the patch built for THIS
                // install when one exists, else the full app size.
                Patch myPatch = resolvePatch(m, installedSha(activity));
                if (myPatch != null && myPatch.patchSize > 0 && m.apkSize > 0) {
                    msg.append("\n").append(String.format(
                            Lang.get(activity, "update_patch_size"),
                            formatKb(myPatch.patchSize), formatKb(m.apkSize)));
                } else if (m.apkSize > 0) {
                    msg.append("\n").append(String.format(
                            Lang.get(activity, "update_full_size"),
                            formatKb(m.apkSize)));
                }
                Log.i(TAG, "UPDATE_NOTICE_SHOWN version=" + m.versionName
                        + " changes=" + changes.size());
                UiKit.dialogBuilder(activity)
                        .setTitle(Lang.get(activity, "update_title")
                                + " " + m.versionName)
                        .setMessage(msg.toString())
                        .setPositiveButton(Lang.get(activity, "update_download"),
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int which) {
                                        // 6.1.7: Download works when a
                                        // patch matches this install OR
                                        // the full APK is available.
                                        boolean hasPatch = resolvePatch(m,
                                                installedSha(activity)) != null;
                                        boolean hasFull = m.apkUrl != null
                                                && m.apkUrl.length() > 0;
                                        if (!hasPatch && !hasFull) {
                                            UiKit.toast(activity, Lang.get(activity,
                                                    "update_no_patch"));
                                            Log.i(TAG, "UPDATE_NO_PATCH_URL");
                                            return;
                                        }
                                        downloadAndApply(activity, m);
                                    }
                                })
                        .setNegativeButton(Lang.get(activity, "update_later"),
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int which) {
                                        dismissFor(activity, m.versionCode);
                                    }
                                })
                        .setOnCancelListener(new DialogInterface.OnCancelListener() {
                            @Override
                            public void onCancel(DialogInterface d) {
                                dismissFor(activity, m.versionCode);
                            }
                        })
                        .show();
            }
        });
    }

    private static void dismissFor(Activity activity, int versionCode) {
        activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
                .edit().putInt(KEY_DISMISSED, versionCode).apply();
    }

    private static String formatKb(long bytes) {
        if (bytes < 1024) return bytes + " B";
        return (bytes / 1024) + " KB";
    }

    /** 6.1.22 — the visible download: a real progress dialog with
     *  KB downloaded / total and a Cancel button, so the user SEES
     *  the update moving instead of the notice vanishing. The
     *  dialog is built on the UI thread before the background
     *  download starts; the thread only updates it. */
    private static final class Progress {
        AlertDialog dialog;
        ProgressBar bar;
        TextView text;
    }

    private static void downloadAndApply(final Activity activity, final Manifest m) {
        final ApplicationInfo appInfo = activity.getApplicationInfo();
        final File oldApk = new File(appInfo.sourceDir);
        final String installedSha;
        try {
            installedSha = sha256(oldApk);
        } catch (Exception e) {
            showUpdateFailed(activity, m,
                    e.getMessage() == null
                            ? e.getClass().getSimpleName() : e.getMessage());
            return;
        }
        final Patch patch = resolvePatch(m, installedSha);
        final boolean hasFull = m.apkUrl != null && m.apkUrl.length() > 0;
        if (patch == null && !hasFull) {
            showUpdateFailed(activity, m,
                    Lang.get(activity, "update_no_patch"));
            Log.i(TAG, "UPDATE_NO_PATCH_OR_APK");
            return;
        }
        // Show the progress dialog NOW, on the UI thread, before the
        // background download starts.
        sCancelDownload = false;
        final Progress prog = new Progress();
        LinearLayout layout = new LinearLayout(activity);
        layout.setOrientation(LinearLayout.VERTICAL);
        int pad = (int) (16 * activity.getResources()
                .getDisplayMetrics().density);
        layout.setPadding(pad, pad, pad, pad);
        prog.text = new TextView(activity);
        prog.text.setText(Lang.get(activity, patch != null
                ? "update_downloading" : "update_downloading_full"));
        prog.text.setTextSize(14);
        layout.addView(prog.text);
        prog.bar = new ProgressBar(activity, null,
                android.R.attr.progressBarStyleHorizontal);
        prog.bar.setMax(100);
        prog.bar.setIndeterminate(true);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT,
                LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = pad / 2;
        prog.bar.setLayoutParams(lp);
        layout.addView(prog.bar);
        prog.dialog = UiKit.dialogBuilder(activity)
                .setTitle(Lang.get(activity, "update_downloading_title"))
                .setView(layout)
                .setNegativeButton(Lang.get(activity, "update_cancel"),
                        new DialogInterface.OnClickListener() {
                            @Override
                            public void onClick(DialogInterface d, int which) {
                                sCancelDownload = true;
                            }
                        })
                .setCancelable(false)
                .show();
        if (patch != null) {
            Log.i(TAG, "UPDATE_DOWNLOAD_START patch base=" + installedSha);
        } else {
            Log.i(TAG, "UPDATE_DOWNLOAD_START full apk (no matching patch)");
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File newApk = new File(activity.getCacheDir(), "update.apk");
                    if (patch != null) {
                        File patchFile = new File(activity.getCacheDir(), "update.patch");
                        downloadFile(patch.patchUrl, patchFile, activity, prog);
                        Log.i(TAG, "UPDATE_PATCH_DOWNLOADED bytes=" + patchFile.length());
                        if (patch.patchSize > 0 && patchFile.length() != patch.patchSize) {
                            throw new Exception("patch size mismatch: got "
                                    + patchFile.length() + " expected " + patch.patchSize);
                        }
                        if (patch.patchSha256 != null && patch.patchSha256.length() > 0) {
                            String got = sha256(patchFile);
                            if (!patch.patchSha256.equalsIgnoreCase(got)) {
                                throw new Exception("patch SHA-256 mismatch");
                            }
                            Log.i(TAG, "UPDATE_PATCH_SHA_OK");
                        }
                        setProgressStatus(activity, prog,
                                Lang.get(activity, "update_applying_title"),
                                Lang.get(activity, "update_applying"));
                        Log.i(TAG, "UPDATE_APPLY_START");
                        applyPatch(oldApk, patchFile, newApk);
                        Log.i(TAG, "UPDATE_APPLIED bytes=" + newApk.length());
                    } else {
                        downloadFile(m.apkUrl, newApk, activity, prog);
                        Log.i(TAG, "UPDATE_FULL_APK_DOWNLOADED bytes=" + newApk.length());
                        if (m.apkSize > 0 && newApk.length() != m.apkSize) {
                            throw new Exception("full APK size mismatch: got "
                                    + newApk.length() + " expected " + m.apkSize);
                        }
                    }
                    if (m.apkSha256 != null && m.apkSha256.length() > 0) {
                        String got = sha256(newApk);
                        if (!m.apkSha256.equalsIgnoreCase(got)) {
                            Log.i(TAG, "UPDATE_APK_SHA_MISMATCH got=" + got);
                            throw new Exception("rebuilt APK SHA-256 mismatch");
                        }
                        Log.i(TAG, "UPDATE_APK_SHA_OK " + got);
                    }
                    dismissProgress(activity, prog);
                    installApk(activity, newApk);
                } catch (Exception e) {
                    dismissProgress(activity, prog);
                    String msg = e.getMessage();
                    Log.i(TAG, "UPDATE_FAILED " + msg);
                    showUpdateFailed(activity, m, msg == null
                            ? e.getClass().getSimpleName() : msg);
                }
            }
        }).start();
    }

    private static void setProgress(final Activity activity, final Progress p,
                                    final long done, final long total) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (p.bar == null || p.text == null) return;
                if (total > 0) {
                    p.bar.setIndeterminate(false);
                    p.bar.setProgress((int) (done * 100 / total));
                    p.text.setText(formatKb(done) + " / " + formatKb(total));
                } else {
                    p.bar.setIndeterminate(true);
                    p.text.setText(formatKb(done));
                }
            }
        });
    }

    private static void setProgressStatus(final Activity activity, final Progress p,
                                          final String title, final String status) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (p.dialog != null) p.dialog.setTitle(title);
                if (p.text != null) p.text.setText(status);
                if (p.bar != null) p.bar.setIndeterminate(true);
            }
        });
    }

    private static void dismissProgress(final Activity activity, final Progress p) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (p.dialog != null && p.dialog.isShowing()) p.dialog.dismiss();
            }
        });
    }

    /** 6.1.22: a failed update says WHY, in a dialog with Retry —
     *  never a toast that vanishes before he reads it. */
    private static void showUpdateFailed(final Activity activity, final Manifest m,
                                         final String reason) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (activity.isFinishing()) return;
                UiKit.dialogBuilder(activity)
                        .setTitle(Lang.get(activity, "update_failed_title"))
                        .setMessage(Lang.get(activity, "update_failed") + reason)
                        .setPositiveButton(Lang.get(activity, "update_retry"),
                                new DialogInterface.OnClickListener() {
                                    @Override
                                    public void onClick(DialogInterface d, int which) {
                                        downloadAndApply(activity, m);
                                    }
                                })
                        .setNegativeButton(Lang.get(activity, "update_later"), null)
                        .show();
            }
        });
    }

    private static void downloadFile(String urlStr, File out,
                                     final Activity activity, final Progress prog)
            throws Exception {
        HttpURLConnection c = null;
        InputStream in = null;
        OutputStream o = null;
        try {
            URL url = new URL(urlStr);
            c = (HttpURLConnection) url.openConnection();
            // 6.1.22: same browser User-Agent as ApiClient (the manifest
            // fetch that works) and patient timeouts — his connection
            // is slow; 15s/30s killed the patch download mid-way.
            c.setRequestProperty("User-Agent", UA);
            c.setConnectTimeout(30000);
            c.setReadTimeout(60000);
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            long total = c.getContentLength();
            in = new BufferedInputStream(c.getInputStream());
            o = new BufferedOutputStream(new FileOutputStream(out));
            byte[] buf = new byte[8192];
            int n;
            long done = 0;
            long lastReport = 0;
            while ((n = in.read(buf)) >= 0) {
                if (sCancelDownload) throw new Exception("cancelled");
                o.write(buf, 0, n);
                done += n;
                // Report every ~32 KB — enough to see it move, not
                // enough to spam the UI thread.
                if (done - lastReport >= 32768 || done == total) {
                    lastReport = done;
                    setProgress(activity, prog, done, total);
                }
            }
            setProgress(activity, prog, done, total);
        } finally {
            try { if (o != null) o.close(); } catch (Exception ignored) {}
            try { if (in != null) in.close(); } catch (Exception ignored) {}
            if (c != null) c.disconnect();
        }
    }

    /** Install through the system PackageInstaller (user sees the real install screen). */
    private static void installApk(final Activity activity, final File apk) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    PackageManager pm = activity.getPackageManager();
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                            && !pm.canRequestPackageInstalls()) {
                        Log.i(TAG, "UPDATE_INSTALL_PERMISSION_NEEDED");
                        UiKit.dialogBuilder(activity)
                                .setTitle(Lang.get(activity, "update_title"))
                                .setMessage(Lang.get(activity,
                                        "update_install_permission"))
                                .setPositiveButton(Lang.get(activity,
                                        "update_open_settings"),
                                        new DialogInterface.OnClickListener() {
                                            @Override
                                            public void onClick(
                                                    DialogInterface d, int which) {
                                                Intent i = new Intent(
                                                        Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                                        Uri.parse("package:"
                                                                + activity.getPackageName()));
                                                activity.startActivity(i);
                                            }
                                        })
                                .setNegativeButton(
                                        Lang.get(activity, "update_later"), null)
                                .show();
                        return;
                    }
                    PackageInstaller installer = pm.getPackageInstaller();
                    PackageInstaller.SessionParams params =
                            new PackageInstaller.SessionParams(
                                    PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                    int sessionId = installer.createSession(params);
                    PackageInstaller.Session session =
                            installer.openSession(sessionId);
                    OutputStream out = null;
                    InputStream in = null;
                    try {
                        out = session.openWrite("update", 0, apk.length());
                        in = new BufferedInputStream(new FileInputStream(apk));
                        byte[] buf = new byte[8192];
                        int n;
                        while ((n = in.read(buf)) >= 0) out.write(buf, 0, n);
                        session.fsync(out);
                    } finally {
                        try { if (out != null) out.close(); } catch (Exception ignored) {}
                        try { if (in != null) in.close(); } catch (Exception ignored) {}
                    }
                    Intent status = new Intent(activity, MainActivity.class);
                    status.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    int flags = android.app.PendingIntent.FLAG_UPDATE_CURRENT;
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                        flags |= android.app.PendingIntent.FLAG_IMMUTABLE;
                    }
                    android.app.PendingIntent pi =
                            android.app.PendingIntent.getActivity(
                                    activity, sessionId, status, flags);
                    session.commit(pi.getIntentSender());
                    session.close();
                    Log.i(TAG, "UPDATE_INSTALL_SESSION_COMMITTED");
                    UiKit.toastLong(activity,
                            Lang.get(activity, "update_ready"));
                } catch (Exception e) {
                    String msg = e.getMessage();
                    Log.i(TAG, "UPDATE_INSTALL_FAILED " + msg);
                    UiKit.toastLong(activity, Lang.get(activity, "update_failed")
                            + (msg == null ? e.getClass().getSimpleName() : msg));
                }
            }
        });
    }

    // ---------- TKUP1 patch format ----------
    // Header: "TKUP1" (5 bytes) + newSize u64 BE + oldSha256 (32) + newSha256 (32).
    // Ops: 0x00 COPY: oldOffset u64 BE + length u32 BE.
    //      0x01 DATA: length u32 BE + bytes.
    // The applier verifies the old APK hash and the rebuilt APK hash.

    static void applyPatch(File oldFile, File patchFile, File outFile)
            throws Exception {
        RandomAccessFile oldRaf = null;
        InputStream patchIn = null;
        OutputStream out = null;
        try {
            byte[] magic = new byte[5];
            patchIn = new BufferedInputStream(new FileInputStream(patchFile));
            if (patchIn.read(magic) != 5 || !"TKUP1".equals(new String(magic, "UTF-8"))) {
                throw new Exception("bad patch magic");
            }
            long newSize = readU64(patchIn);
            byte[] oldSha = readBytes(patchIn, 32);
            byte[] newSha = readBytes(patchIn, 32);
            String actualOldSha = sha256(oldFile);
            if (!toHex(oldSha).equalsIgnoreCase(actualOldSha)) {
                throw new Exception("patch base hash mismatch");
            }
            oldRaf = new RandomAccessFile(oldFile, "r");
            out = new BufferedOutputStream(new FileOutputStream(outFile));
            byte[] buf = new byte[8192];
            long written = 0;
            while (written < newSize) {
                int type = patchIn.read();
                if (type < 0) throw new Exception("patch truncated");
                if (type == 0x00) {
                    long off = readU64(patchIn);
                    long len = readU32(patchIn);
                    oldRaf.seek(off);
                    long left = len;
                    while (left > 0) {
                        int n = oldRaf.read(buf, 0, (int) Math.min(buf.length, left));
                        if (n < 0) throw new Exception("patch COPY out of range");
                        out.write(buf, 0, n);
                        left -= n;
                        written += n;
                    }
                } else if (type == 0x01) {
                    long len = readU32(patchIn);
                    long left = len;
                    while (left > 0) {
                        int n = patchIn.read(buf, 0, (int) Math.min(buf.length, left));
                        if (n < 0) throw new Exception("patch truncated in DATA");
                        out.write(buf, 0, n);
                        left -= n;
                        written += n;
                    }
                } else {
                    throw new Exception("bad patch op: " + type);
                }
            }
            out.flush();
            String actualNewSha = sha256(outFile);
            if (!toHex(newSha).equalsIgnoreCase(actualNewSha)) {
                throw new Exception("rebuilt APK hash mismatch");
            }
        } finally {
            try { if (out != null) out.close(); } catch (Exception ignored) {}
            try { if (oldRaf != null) oldRaf.close(); } catch (Exception ignored) {}
            try { if (patchIn != null) patchIn.close(); } catch (Exception ignored) {}
        }
    }

    private static long readU64(InputStream in) throws Exception {
        long v = 0;
        for (int i = 0; i < 8; i++) {
            int b = in.read();
            if (b < 0) throw new Exception("patch truncated in header");
            v = (v << 8) | b;
        }
        return v;
    }

    private static long readU32(InputStream in) throws Exception {
        long v = 0;
        for (int i = 0; i < 4; i++) {
            int b = in.read();
            if (b < 0) throw new Exception("patch truncated in header");
            v = (v << 8) | b;
        }
        return v;
    }

    private static byte[] readBytes(InputStream in, int n) throws Exception {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new Exception("patch truncated in header");
            off += r;
        }
        return b;
    }

    static String sha256(File f) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        InputStream in = null;
        try {
            in = new BufferedInputStream(new FileInputStream(f));
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) md.update(buf, 0, n);
        } finally {
            if (in != null) try { in.close(); } catch (Exception ignored) {}
        }
        return toHex(md.digest());
    }

    private static String toHex(byte[] b) {
        StringBuilder s = new StringBuilder();
        for (byte v : b) {
            s.append(Character.forDigit((v >> 4) & 0xF, 16));
            s.append(Character.forDigit(v & 0xF, 16));
        }
        return s.toString();
    }

    /** 6.1.7: pick the patch built for THIS installed APK, by its
     *  SHA-256. The manifest can carry one patch per installed
     *  version (plus the old single-patch fields); the app chooses
     *  its own patch BEFORE downloading anything, so a patch for
     *  the wrong version is never downloaded and the
     *  "patch does not match" dead end cannot happen again. */
    static Patch resolvePatch(Manifest m, String installedSha) {
        if (installedSha == null || installedSha.length() == 0) return null;
        for (Patch p : m.patches) {
            if (p.baseSha256 != null
                    && p.baseSha256.equalsIgnoreCase(installedSha)) {
                return p;
            }
        }
        if (m.patchUrl != null && m.patchUrl.length() > 0
                && m.patchBaseSha256 != null && m.patchBaseSha256.length() > 0
                && m.patchBaseSha256.equalsIgnoreCase(installedSha)) {
            Patch p = new Patch();
            p.baseSha256 = m.patchBaseSha256;
            p.patchUrl = m.patchUrl;
            p.patchSha256 = m.patchSha256;
            p.patchSize = m.patchSize;
            return p;
        }
        return null;
    }

    /** SHA-256 of the APK actually installed on this phone. */
    private static String installedSha(Activity activity) {
        try {
            return sha256(new File(activity.getApplicationInfo().sourceDir));
        } catch (Exception e) {
            return "";
        }
    }

    /** Parsed update manifest. Unknown fields are ignored. */
    static final class Manifest {
        String versionName = "";
        int versionCode = 0;
        ArrayList<String> changesEn = new ArrayList<String>();
        ArrayList<String> changesAr = new ArrayList<String>();
        String patchUrl = "";
        String patchSha256 = "";
        long patchSize = 0;
        String patchBaseSha256 = "";
        String apkSha256 = "";
        long apkSize = 0;
        // 6.1.7: full APK URL + one patch per installed version.
        String apkUrl = "";
        ArrayList<Patch> patches = new ArrayList<Patch>();

        static Manifest parse(String body) throws Exception {
            JSONObject j = new JSONObject(body);
            Manifest m = new Manifest();
            m.versionName = j.optString("versionName", "");
            m.versionCode = j.optInt("versionCode", 0);
            m.changesEn = readList(j.optJSONArray("changes_en"));
            m.changesAr = readList(j.optJSONArray("changes_ar"));
            m.patchUrl = j.optString("patchUrl", "");
            m.patchSha256 = j.optString("patchSha256", "");
            m.patchSize = j.optLong("patchSize", 0);
            m.patchBaseSha256 = j.optString("patchBaseSha256", "");
            m.apkSha256 = j.optString("apkSha256", "");
            m.apkSize = j.optLong("apkSize", 0);
            m.apkUrl = j.optString("apkUrl", "");
            JSONArray pa = j.optJSONArray("patches");
            if (pa != null) {
                for (int i = 0; i < pa.length(); i++) {
                    JSONObject po = pa.optJSONObject(i);
                    if (po == null) continue;
                    Patch p = new Patch();
                    p.baseSha256 = po.optString("baseSha256", "");
                    p.patchUrl = po.optString("patchUrl", "");
                    p.patchSha256 = po.optString("patchSha256", "");
                    p.patchSize = po.optLong("patchSize", 0);
                    if (p.patchUrl.length() > 0) m.patches.add(p);
                }
            }
            return m;
        }

        private static ArrayList<String> readList(JSONArray a) {
            ArrayList<String> out = new ArrayList<String>();
            if (a == null) return out;
            for (int i = 0; i < a.length(); i++) {
                String s = a.optString(i, "");
                if (s.length() > 0) out.add(s);
            }
            return out;
        }
    }

    /** One small patch, built for one specific installed version. */
    static final class Patch {
        String baseSha256 = "";
        String patchUrl = "";
        String patchSha256 = "";
        long patchSize = 0;
    }
}
