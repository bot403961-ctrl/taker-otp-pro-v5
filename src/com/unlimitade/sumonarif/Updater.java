package com.unlimitade.sumonarif;

import android.app.Activity;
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
 */
public final class Updater {

    private static final String TAG = "TAKER_UPDATER";

    /** Production manifest, served by GitHub Pages (repo branch 6.1.0 /docs). */
    public static final String MANIFEST_URL =
            "https://bot403961-ctrl.github.io/taker-otp-pro-v5/version.json";

    private static final String PREFS = "taker_updater";
    private static final String KEY_DISMISSED = "dismissed_for_version";

    /** Launch check runs once per process (recreate() must not re-show). */
    private static boolean sCheckedThisProcess = false;

    private Updater() {}

    /** Launch check. urlOverride is a CI test hook (intent extra) — null in production. */
    public static void checkOnLaunch(final Activity activity, final String urlOverride) {
        if (sCheckedThisProcess) return;
        sCheckedThisProcess = true;
        check(activity, urlOverride, null);
    }

    /** Settings check: shows the result in the status view when there is no update. */
    public static void checkNow(final Activity activity, final TextView statusView) {
        check(activity, null, statusView);
    }

    private static void check(final Activity activity, final String urlOverride,
                              final TextView statusView) {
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
                    if (m.versionCode <= localCode) {
                        Log.i(TAG, "UPDATE_NONE latest=" + info.versionName);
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
                    SharedPreferences p = activity.getSharedPreferences(
                            PREFS, Context.MODE_PRIVATE);
                    if (p.getInt(KEY_DISMISSED, -1) == m.versionCode) {
                        Log.i(TAG, "UPDATE_DISMISSED_SKIP " + m.versionCode);
                        return;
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
                if (m.patchSize > 0 && m.apkSize > 0) {
                    msg.append("\n").append(String.format(
                            Lang.get(activity, "update_patch_size"),
                            formatKb(m.patchSize), formatKb(m.apkSize)));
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
                                        if (m.patchUrl == null
                                                || m.patchUrl.length() == 0) {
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

    /** Download the patch, verify it, apply it, verify the rebuilt APK, install. */
    private static void downloadAndApply(final Activity activity, final Manifest m) {
        UiKit.toast(activity, Lang.get(activity, "update_downloading"));
        Log.i(TAG, "UPDATE_DOWNLOAD_START " + m.patchUrl);
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    File patchFile = new File(activity.getCacheDir(), "update.patch");
                    downloadFile(m.patchUrl, patchFile);
                    Log.i(TAG, "UPDATE_PATCH_DOWNLOADED bytes=" + patchFile.length());
                    if (m.patchSize > 0 && patchFile.length() != m.patchSize) {
                        throw new Exception("patch size mismatch: got "
                                + patchFile.length() + " expected " + m.patchSize);
                    }
                    if (m.patchSha256 != null && m.patchSha256.length() > 0) {
                        String got = sha256(patchFile);
                        if (!m.patchSha256.equalsIgnoreCase(got)) {
                            throw new Exception("patch SHA-256 mismatch");
                        }
                        Log.i(TAG, "UPDATE_PATCH_SHA_OK");
                    }
                    // 6.1.3 fix: Toast needs the main thread — calling
                    // it here (background thread) threw
                    // "Can't toast on a thread that has not called
                    // Looper.prepare()" and killed the whole update
                    // (emulator run 48268595731, UPDATE_FAILED).
                    final Activity uiActivity = activity;
                    activity.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            UiKit.toast(uiActivity, Lang.get(uiActivity,
                                    "update_applying"));
                        }
                    });
                    ApplicationInfo appInfo = activity.getApplicationInfo();
                    File oldApk = new File(appInfo.sourceDir);
                    if (m.patchBaseSha256 != null && m.patchBaseSha256.length() > 0) {
                        String baseSha = sha256(oldApk);
                        if (!m.patchBaseSha256.equalsIgnoreCase(baseSha)) {
                            Log.i(TAG, "UPDATE_PATCH_BASE_MISMATCH installed="
                                    + baseSha);
                            failUpdate(activity, Lang.get(activity,
                                    "update_patch_mismatch"));
                            return;
                        }
                    }
                    File newApk = new File(activity.getCacheDir(), "update.apk");
                    Log.i(TAG, "UPDATE_APPLY_START");
                    applyPatch(oldApk, patchFile, newApk);
                    Log.i(TAG, "UPDATE_APPLIED bytes=" + newApk.length());
                    if (m.apkSha256 != null && m.apkSha256.length() > 0) {
                        String got = sha256(newApk);
                        if (!m.apkSha256.equalsIgnoreCase(got)) {
                            Log.i(TAG, "UPDATE_APK_SHA_MISMATCH got=" + got);
                            throw new Exception("rebuilt APK SHA-256 mismatch");
                        }
                        Log.i(TAG, "UPDATE_APK_SHA_OK " + got);
                    }
                    installApk(activity, newApk);
                } catch (Exception e) {
                    String msg = e.getMessage();
                    Log.i(TAG, "UPDATE_FAILED " + msg);
                    failUpdate(activity, Lang.get(activity, "update_failed")
                            + (msg == null ? e.getClass().getSimpleName() : msg));
                }
            }
        }).start();
    }

    private static void failUpdate(final Activity activity, final String msg) {
        activity.runOnUiThread(new Runnable() {
            @Override
            public void run() {
                if (!activity.isFinishing()) {
                    UiKit.toastLong(activity, msg);
                }
            }
        });
    }

    private static void downloadFile(String urlStr, File out) throws Exception {
        HttpURLConnection c = null;
        InputStream in = null;
        OutputStream o = null;
        try {
            URL url = new URL(urlStr);
            c = (HttpURLConnection) url.openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(30000);
            c.setInstanceFollowRedirects(true);
            int code = c.getResponseCode();
            if (code != 200) throw new Exception("HTTP " + code);
            in = new BufferedInputStream(c.getInputStream());
            o = new BufferedOutputStream(new FileOutputStream(out));
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) >= 0) o.write(buf, 0, n);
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
}
