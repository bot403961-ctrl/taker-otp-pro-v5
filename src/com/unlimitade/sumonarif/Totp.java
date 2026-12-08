package com.unlimitade.sumonarif;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;

/** RFC 6238 TOTP (6 digits, 30s step, HMAC-SHA1) + Base32 decode. */
public final class Totp {

    private Totp() {}

    private static final String B32 = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567";

    public static byte[] base32Decode(String s) {
        s = s.trim().replace(" ", "").replace("-", "").toUpperCase();
        StringBuilder bits = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            int v = B32.indexOf(s.charAt(i));
            if (v < 0) continue;
            for (int b = 4; b >= 0; b--) {
                bits.append(((v >> b) & 1) == 1 ? '1' : '0');
            }
        }
        int n = bits.length() / 8;
        byte[] out = new byte[n];
        for (int i = 0; i < n; i++) {
            int v = 0;
            for (int b = 0; b < 8; b++) {
                v = (v << 1) | (bits.charAt(i * 8 + b) == '1' ? 1 : 0);
            }
            out[i] = (byte) v;
        }
        return out;
    }

    /** 6-digit code for the given secret at the given time (ms). */
    public static String code(String base32Secret, long timeMs) {
        try {
            byte[] key = base32Decode(base32Secret);
            long counter = (timeMs / 1000L) / 30L;
            byte[] msg = new byte[8];
            for (int i = 7; i >= 0; i--) {
                msg[i] = (byte) (counter & 0xffL);
                counter >>= 8;
            }
            Mac mac = Mac.getInstance("HmacSHA1");
            mac.init(new SecretKeySpec(key, "HmacSHA1"));
            byte[] h = mac.doFinal(msg);
            int off = h[h.length - 1] & 0x0f;
            int v = ((h[off] & 0x7f) << 24)
                    | ((h[off + 1] & 0xff) << 16)
                    | ((h[off + 2] & 0xff) << 8)
                    | (h[off + 3] & 0xff);
            int c = v % 1000000;
            String s = Integer.toString(c);
            while (s.length() < 6) s = "0" + s;
            return s;
        } catch (Exception e) {
            return "";
        }
    }

    /** Seconds remaining in the current 30s step. */
    public static int secondsLeft(long timeMs) {
        return 30 - (int) ((timeMs / 1000L) % 30L);
    }
}
