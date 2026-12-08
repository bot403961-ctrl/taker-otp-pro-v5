package com.unlimitade.sumonarif;

import android.util.Base64;

/**
 * Holds the takersms.eu.cc API key in obfuscated form only.
 *
 * The build script replaces __TAKER_API_KEY_OBF__ with the value of env var
 * TAKER_API_KEY_OBF (XOR mask 'TAKER-OTP-PRO-3.0' cycling + Base64 — same
 * scheme as the 4.x builds) and FAILS LOUDLY if the env var is empty.
 * The plaintext key is NEVER written to any file and NEVER printed.
 * The source tree always keeps the placeholder, never a real value.
 */
public final class KeyVault {

    static final String EMBEDDED_KEY_OBFUSCATED = "__TAKER_API_KEY_OBF__";

    private static final byte[] MASK = "TAKER-OTP-PRO-3.0".getBytes();

    private KeyVault() {}

    /** Deobfuscate the embedded key. Returns "" if no key was embedded. */
    public static String key() {
        try {
            if (EMBEDDED_KEY_OBFUSCATED == null
                    || EMBEDDED_KEY_OBFUSCATED.length() == 0
                    || EMBEDDED_KEY_OBFUSCATED.startsWith("__TAKER")) {
                return "";
            }
            byte[] data = Base64.decode(EMBEDDED_KEY_OBFUSCATED, Base64.DEFAULT);
            byte[] out = new byte[data.length];
            for (int i = 0; i < data.length; i++) {
                out[i] = (byte) (data[i] ^ MASK[i % MASK.length]);
            }
            return new String(out, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    public static boolean hasKey() {
        return key().length() > 0;
    }
}
