package com.unlimitade.sumonarif;

import android.content.BroadcastReceiver;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/**
 * Copies an arrived OTP from the notification action.
 * Manifest-registered, not exported — only our own notifications
 * can trigger it.
 */
public class CopyReceiver extends BroadcastReceiver {

    public static final String ACTION_COPY_OTP =
            "com.unlimitade.sumonarif.COPY_OTP";
    public static final String EXTRA_CODE = "code";

    @Override
    public void onReceive(Context ctx, Intent intent) {
        if (intent == null) return;
        String code = intent.getStringExtra(EXTRA_CODE);
        if (code == null || code.length() == 0) return;
        try {
            ClipboardManager cm = (ClipboardManager)
                    ctx.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) {
                cm.setPrimaryClip(ClipData.newPlainText("taker-otp", code));
            }
            Toast.makeText(ctx, Lang.t("Code copied"), Toast.LENGTH_SHORT).show();
        } catch (Exception ignored) {}
    }
}
