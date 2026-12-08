package com.unlimitade.sumonarif;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.OutputStream;
import java.net.URL;

import javax.net.ssl.HttpsURLConnection;

/**
 * (6) Telegram forwarding engine. POSTs a message to a bot the USER
 * owns: https://api.telegram.org/bot<token>/sendMessage with
 * {"chat_id": ..., "text": ...}. 15s timeouts. Returns true only on
 * HTTP 200 with "ok":true in the body.
 * No token is baked in anywhere — the user pastes his TAKER SMS bot
 * token once in SettingsActivity; until then forwarding cannot send.
 */
public final class TelegramForward {

    private TelegramForward() {}

    private static String jsonEscape(String s) {
        if (s == null) return "";
        StringBuilder out = new StringBuilder();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (c == '"') out.append("\\\"");
            else if (c == '\\') out.append("\\\\");
            else if (c == '\n') out.append("\\n");
            else if (c == '\r') out.append("\\r");
            else if (c == '\t') out.append("\\t");
            else if (c < 0x20) out.append(String.format("\\u%04x", (int) c));
            else out.append(c);
        }
        return out.toString();
    }

    public static boolean sendViaBot(String token, String chatId, String text) {
        if (token == null || token.trim().length() == 0) return false;
        if (chatId == null || chatId.trim().length() == 0) return false;
        if (text == null) text = "";
        HttpsURLConnection c = null;
        try {
            URL url = new URL("https://api.telegram.org/bot"
                    + token.trim() + "/sendMessage");
            c = (HttpsURLConnection) url.openConnection();
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            String body = "{\"chat_id\":\"" + jsonEscape(chatId.trim())
                    + "\",\"text\":\"" + jsonEscape(text) + "\"}";
            byte[] bytes = body.getBytes("UTF-8");
            c.setRequestProperty("Content-Length",
                    Integer.toString(bytes.length));
            OutputStream os = c.getOutputStream();
            try {
                os.write(bytes);
            } finally {
                os.close();
            }
            int code = c.getResponseCode();
            if (code != 200) return false;
            InputStream in = c.getInputStream();
            BufferedReader r = new BufferedReader(
                    new InputStreamReader(in, "UTF-8"));
            StringBuilder sb = new StringBuilder();
            String line;
            while ((line = r.readLine()) != null) sb.append(line);
            r.close();
            return sb.toString().contains("\"ok\":true");
        } catch (Exception e) {
            return false;
        } finally {
            if (c != null) c.disconnect();
        }
    }
}
