package com.unlimitade.sumonarif;

import android.content.ContentResolver;
import android.content.ContentUris;
import android.content.ContentValues;
import android.content.Context;
import android.database.Cursor;
import android.net.Uri;
import android.os.Environment;
import android.provider.MediaStore;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;

/**
 * 6.1.23 (6): Facebook sessions saved as FILES in Downloads.
 * The app already auto-saves sessions internally (SharedPreferences
 * "cookie_Facebook <uid>"); this ALSO writes one file per account
 * in the phone's Downloads/TAKER Vault/ folder, so when his data
 * bundle runs out he can log in with them via Facebook free mode
 * (zero-rated). Files stay on his phone only — never uploaded or
 * sent anywhere. A file holds the UID + display name + cookies
 * (never a password — a session has no password in it at all).
 * Format (plain text, one value per line):
 *   TAKER Vault session
 *   uid:&lt;uid&gt;
 *   name:&lt;display name&gt;
 *   cookies:&lt;cookie header&gt;
 * One file per account: exporting again for the same UID deletes
 * the older file first (it may carry an older display name).
 */
public final class SessionFile {

    private SessionFile() {}

    /** File name for one account: display name + UID, safe chars only. */
    public static String fileName(String displayName, String uid) {
        String safe = displayName == null ? "" : displayName;
        safe = safe.replaceAll("[^\\p{L}\\p{N} _.-]", "_").trim();
        if (safe.length() > 40) safe = safe.substring(0, 40).trim();
        if (safe.length() == 0) safe = "Facebook";
        String u = uid == null ? "" : uid.replaceAll("[^0-9]", "");
        return "TAKER-Vault-Facebook-" + safe + "-" + u + ".txt";
    }

    /** Export in the background (MediaStore I/O must never run on
     *  the UI thread) — silent, like the internal auto-save. */
    public static void exportSessionAsync(final Context ctx,
            final String displayName, final String uid,
            final String cookies) {
        if (ctx == null) return;
        if (uid == null || uid.length() == 0) return;
        if (cookies == null || cookies.length() == 0) return;
        final Context appCtx = ctx.getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    deleteOldForUid(appCtx, uid);
                    exportSession(appCtx, displayName, uid, cookies);
                } catch (Exception ignored) {}
            }
        }).start();
    }

    /** Write (or overwrite) the session file. Returns the path
     *  shown to the user, or null when it could not be written. */
    public static String exportSession(Context ctx, String displayName,
            String uid, String cookies) {
        if (uid == null || uid.length() == 0) return null;
        if (cookies == null || cookies.length() == 0) return null;
        String name = fileName(displayName, uid);
        StringBuilder sb = new StringBuilder();
        sb.append("TAKER Vault session\n");
        sb.append("uid:").append(uid).append("\n");
        sb.append("name:").append(displayName == null ? ""
                : displayName.replace("\n", " ").replace("\r", "")).append("\n");
        sb.append("cookies:").append(cookies.replace("\n", " ")
                .replace("\r", "")).append("\n");
        try {
            return exportMediaStore(ctx, name, sb.toString());
        } catch (Exception e) {
            try {
                return exportExternalDir(ctx, name, sb.toString());
            } catch (Exception ignored) {
                return null;
            }
        }
    }

    private static String exportMediaStore(Context ctx, String fileName,
            String content) throws Exception {
        ContentResolver cr = ctx.getContentResolver();
        Uri uri = findDownload(cr, fileName);
        if (uri == null) {
            ContentValues cv = new ContentValues();
            cv.put(MediaStore.Downloads.DISPLAY_NAME, fileName);
            cv.put(MediaStore.Downloads.MIME_TYPE, "text/plain");
            cv.put(MediaStore.Downloads.RELATIVE_PATH,
                    "Download/TAKER Vault/");
            uri = cr.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, cv);
            if (uri == null) return null;
        }
        OutputStream out = cr.openOutputStream(uri, "wt");
        if (out == null) return null;
        out.write(content.getBytes("UTF-8"));
        out.close();
        return "Download/TAKER Vault/" + fileName;
    }

    private static Uri findDownload(ContentResolver cr, String fileName) {
        try {
            Cursor c = cr.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Downloads._ID},
                    MediaStore.Downloads.DISPLAY_NAME + "=? AND "
                            + MediaStore.Downloads.RELATIVE_PATH + "=?",
                    new String[]{fileName, "Download/TAKER Vault/"},
                    null);
            if (c == null) return null;
            Uri uri = null;
            if (c.moveToFirst()) {
                uri = ContentUris.withAppendedId(
                        MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                        c.getLong(0));
            }
            c.close();
            return uri;
        } catch (Exception e) {
            return null;
        }
    }

    private static String exportExternalDir(Context ctx, String fileName,
            String content) throws Exception {
        File dir = new File(ctx.getExternalFilesDir(
                Environment.DIRECTORY_DOWNLOADS), "TAKER Vault");
        if (!dir.exists()) dir.mkdirs();
        File f = new File(dir, fileName);
        FileOutputStream out = new FileOutputStream(f, false);
        out.write(content.getBytes("UTF-8"));
        out.close();
        return "Android/data/com.unlimitade.sumonarif/files/Download/"
                + "TAKER Vault/" + fileName;
    }

    /** Delete any older session file for this UID (same account
     *  saved under an older display name) — one file per account. */
    private static void deleteOldForUid(Context ctx, String uid) {
        try {
            ContentResolver cr = ctx.getContentResolver();
            Cursor c = cr.query(
                    MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                    new String[]{MediaStore.Downloads._ID},
                    MediaStore.Downloads.DISPLAY_NAME + " LIKE ?",
                    new String[]{"TAKER-Vault-Facebook-%-" + uid + ".txt"},
                    null);
            if (c != null) {
                while (c.moveToNext()) {
                    Uri u = ContentUris.withAppendedId(
                            MediaStore.Downloads.EXTERNAL_CONTENT_URI,
                            c.getLong(0));
                    try {
                        cr.delete(u, null, null);
                    } catch (Exception ignored) {}
                }
                c.close();
            }
        } catch (Exception ignored) {}
        try {
            File dir = new File(ctx.getExternalFilesDir(
                    Environment.DIRECTORY_DOWNLOADS), "TAKER Vault");
            if (dir.exists()) {
                File[] fs = dir.listFiles();
                if (fs != null) {
                    for (File f : fs) {
                        String n = f.getName();
                        if (n.startsWith("TAKER-Vault-Facebook-")
                                && n.endsWith("-" + uid + ".txt")) {
                            f.delete();
                        }
                    }
                }
            }
        } catch (Exception ignored) {}
    }

    /** A parsed session file: uid + cookies (+ display name). */
    public static final class Session {
        public String uid = "";
        public String name = "";
        public String cookies = "";
    }

    /** Read a session file from its content URI. Returns null when
     *  the file is not a TAKER Vault session file. */
    public static Session parse(Context ctx, Uri uri) {
        if (ctx == null || uri == null) return null;
        try {
            ContentResolver cr = ctx.getContentResolver();
            InputStream in = cr.openInputStream(uri);
            if (in == null) return null;
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(in, "UTF-8"));
            Session s = new Session();
            boolean headerOk = false;
            String line;
            while ((line = r.readLine()) != null) {
                if (line.startsWith("TAKER Vault session")) {
                    headerOk = true;
                    continue;
                }
                if (line.startsWith("uid:")) {
                    s.uid = line.substring(4).trim();
                } else if (line.startsWith("name:")) {
                    s.name = line.substring(5).trim();
                } else if (line.startsWith("cookies:")) {
                    s.cookies = line.substring(8).trim();
                }
            }
            r.close();
            if (!headerOk || s.uid.length() == 0
                    || s.cookies.length() == 0) return null;
            return s;
        } catch (Exception e) {
            return null;
        }
    }
}
