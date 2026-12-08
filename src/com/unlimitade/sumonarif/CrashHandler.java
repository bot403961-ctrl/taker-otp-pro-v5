package com.unlimitade.sumonarif;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;

/**
 * Writes any uncaught stack trace to /sdcard/Download/TAKER-OTP-crash.txt
 * so the user can send it back for diagnosis. Write failure is silently
 * ignored (no storage permission / scoped storage) — it must never crash
 * the crash path itself.
 */
public class CrashHandler implements Thread.UncaughtExceptionHandler {

    private static final String CRASH_FILE =
            "/sdcard/Download/TAKER-OTP-crash.txt";

    private final Thread.UncaughtExceptionHandler def;

    private CrashHandler(Thread.UncaughtExceptionHandler def) {
        this.def = def;
    }

    public static void install() {
        Thread.UncaughtExceptionHandler cur =
                Thread.getDefaultUncaughtExceptionHandler();
        if (!(cur instanceof CrashHandler)) {
            Thread.setDefaultUncaughtExceptionHandler(new CrashHandler(cur));
        }
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        try {
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            String text = "TAKER OTP Pro 6.1.0 crash\nthread: " + t.getName()
                    + "\ntime: " + System.currentTimeMillis()
                    + "\n" + sw.toString();
            File f = new File(CRASH_FILE);
            File parent = f.getParentFile();
            if (parent != null) parent.mkdirs();
            FileOutputStream out = new FileOutputStream(f, false);
            try {
                out.write(text.getBytes("UTF-8"));
            } finally {
                out.close();
            }
        } catch (Exception ignored) {
            // Diagnostic must never throw.
        }
        if (def != null) {
            def.uncaughtException(t, e);
        }
    }
}
