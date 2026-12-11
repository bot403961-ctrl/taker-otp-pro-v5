package com.unlimitade.sumonarif;

import android.util.Log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.Authenticator;
import java.net.HttpURLConnection;
import java.net.InetAddress;
import java.net.PasswordAuthentication;
import java.net.Proxy;
import java.net.Socket;
import java.net.URL;
import java.net.UnknownHostException;
import java.security.cert.Certificate;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;
import javax.net.ssl.SNIHostName;

/**
 * HTTP client for takersms.eu.cc (and keyless public hosts).
 *
 * - Browser-like User-Agent: the site's Cloudflare returns 403 for bare UAs.
 * - Auth: `mauthapi` header with the embedded key (keyed endpoints only).
 * - Rate limit: 10 req/min on takersms — throttle to one call per 6s.
 * - DNS: system DNS first. On UnknownHostException for takersms.eu.cc,
 *   fall back to DNS-over-HTTPS (dns.google), connect to the resolved IP
 *   with SNI=takersms.eu.cc and a HostnameVerifier that only accepts a
 *   certificate whose SAN contains takersms.eu.cc. The default TrustManager
 *   still validates the chain — TLS is NOT weakened.
 * - Optional HTTP proxy (host:port, optional user:pass) for the tools screen.
 *
 * All calls are synchronous — callers MUST run them off the UI thread.
 */
public class ApiClient {

    public static final String TAG = "TakerOtp5";
    public static final String BASE = "https://takersms.eu.cc";
    public static final String HOST = "takersms.eu.cc";
    private static final String UA =
            "Mozilla/5.0 (Linux; Android 15; HONOR X5c Plus) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) "
            + "Chrome/126.0.0.0 Mobile Safari/537.36";
    private static final int TIMEOUT_MS = 30000;
    /** takersms rate limit is 10/min: stay well inside it. */
    private static final long MIN_GAP_MS = 6000L;

    public interface Cb {
        void onResult(int code, String body);
        void onError(String msg);
    }

    public static class Result {
        public final int code;
        public final String body;
        public Result(int code, String body) {
            this.code = code;
            this.body = body;
        }
    }

    private long lastTakerCallMs = 0;
    private String proxyHost = "";
    private int proxyPort = 0;
    private String proxyUser = "";
    private String proxyPass = "";
    private String proxyType = "http";

    public synchronized void setProxy(String host, int port,
                                      String user, String pass) {
        setProxy(host, port, user, pass, "http");
    }

    public synchronized void setProxy(String host, int port,
                                      String user, String pass,
                                      String type) {
        proxyHost = host == null ? "" : host.trim();
        proxyPort = port;
        proxyUser = user == null ? "" : user;
        proxyPass = pass == null ? "" : pass;
        proxyType = "socks5".equals(type) ? "socks5" : "http";
        if (!proxyHost.isEmpty() && !proxyUser.isEmpty()) {
            final String u = proxyUser;
            final String p = proxyPass;
            Authenticator.setDefault(new Authenticator() {
                @Override
                protected PasswordAuthentication getPasswordAuthentication() {
                    return new PasswordAuthentication(u, p.toCharArray());
                }
            });
        }
    }

    public synchronized boolean hasProxy() {
        return proxyHost.length() > 0 && proxyPort > 0;
    }

    private Proxy proxy() {
        if (!hasProxy()) return Proxy.NO_PROXY;
        Proxy.Type t = "socks5".equals(proxyType)
                ? Proxy.Type.SOCKS : Proxy.Type.HTTP;
        return new Proxy(t,
                new java.net.InetSocketAddress(proxyHost, proxyPort));
    }

    /** Throttle takersms calls to one per MIN_GAP_MS. */
    private synchronized void throttleTaker() {
        long now = System.currentTimeMillis();
        long wait = MIN_GAP_MS - (now - lastTakerCallMs);
        if (wait > 0) {
            try { Thread.sleep(wait); } catch (InterruptedException ignored) {}
        }
        lastTakerCallMs = System.currentTimeMillis();
    }

    // ---- takersms endpoints (keyed unless noted public) ----

    public Result takerGet(String path, boolean needKey) throws Exception {
        throttleTaker();
        return request(BASE + path, "GET", null, needKey, true);
    }

    public Result takerPost(String path, String json, boolean needKey)
            throws Exception {
        throttleTaker();
        return request(BASE + path, "POST", json, needKey, true);
    }

    /** Keyless GET to any https host (GuerrillaMail, ipify, dns.google). */
    public Result publicGet(String url) throws Exception {
        return request(url, "GET", null, false, false);
    }

    /** Keyless POST with a JSON body to any https host (MailDrop
     *  GraphQL). No key, no account. */
    public Result publicPost(String url, String json) throws Exception {
        return request(url, "POST", json, false, false);
    }

    /** POST with a JSON body + Bearer token (RingBeta free temp mail:
     *  /action/mailbox/create + /list + /detail. Verified live
     *  2026-12-10: no account, no API key — the mailbox token comes
     *  from create itself, valid 24h. NOT the developer API. */
    public Result publicPostBearer(String url, String json, String token)
            throws Exception {
        HttpURLConnection c = open(url, false);
        try {
            c.setRequestMethod("POST");
            c.setConnectTimeout(TIMEOUT_MS);
            c.setReadTimeout(TIMEOUT_MS);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json");
            if (token != null && token.length() > 0) {
                c.setRequestProperty("Authorization", "Bearer " + token);
            }
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            OutputStream os = c.getOutputStream();
            try {
                os.write(json.getBytes("UTF-8"));
            } finally {
                os.close();
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream()
                    : c.getInputStream();
            String body = "";
            if (in != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
                in.close();
                body = new String(bos.toByteArray(), "UTF-8");
            }
            return new Result(code, body);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private Result request(String urlStr, String method, String jsonBody,
                           boolean needKey, boolean takerHost)
            throws Exception {
        String key = needKey ? KeyVault.key() : "";
        if (needKey && key.length() == 0) {
            throw new Exception("no_api_key");
        }
        try {
            return execute(open(urlStr, takerHost),
                    method, jsonBody, key);
        } catch (UnknownHostException uhe) {
            if (!takerHost) throw uhe;
            // System DNS failed for takersms.eu.cc — DoH fallback.
            // NOTE: URL.openConnection() does NOT resolve DNS; the failure
            // surfaces at connect time (getResponseCode), so the retry must
            // wrap the execution, not just open(). (5.0 wired the catch
            // around open() only, so the fallback never fired.)
            Log.w(TAG, "system DNS failed, trying DoH for " + HOST);
            return execute(openViaDoh(urlStr),
                    method, jsonBody, key);
        }
    }

    /** Execute one request on an already-opened connection. */
    private Result execute(HttpURLConnection c, String method,
                           String jsonBody, String key) throws Exception {
        try {
            c.setRequestMethod(method);
            // 6.1.13: public (keyless) hosts are slow — MailDrop took
            // 18–60s per query from the VM. Keyed takersms calls stay
            // at 30s; keyless calls get 45s.
            int timeout = (key != null && key.length() > 0)
                    ? TIMEOUT_MS : 45000;
            c.setConnectTimeout(timeout);
            c.setReadTimeout(timeout);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json");
            if (key.length() > 0) c.setRequestProperty("mauthapi", key);
            if (jsonBody != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json");
                OutputStream os = c.getOutputStream();
                try {
                    os.write(jsonBody.getBytes("UTF-8"));
                } finally {
                    os.close();
                }
            }
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String body = "";
            if (in != null) {
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[4096];
                int n;
                while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
                in.close();
                body = new String(bos.toByteArray(), "UTF-8");
            }
            return new Result(code, body);
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private HttpURLConnection open(String urlStr, boolean takerHost)
            throws Exception {
        URL url = new URL(urlStr);
        HttpURLConnection c =
                (HttpURLConnection) url.openConnection(proxy());
        if (takerHost) {
            c.setRequestProperty("Host", HOST);
        }
        return c;
    }

    /** Resolve takersms.eu.cc via dns.google, connect to the raw IP with
     *  SNI=domain and SAN-checked hostname verification. */
    private HttpURLConnection openViaDoh(String urlStr) throws Exception {
        List<String> ips = dohResolve(HOST);
        if (ips.isEmpty()) {
            throw new UnknownHostException(Lang.t("DoH: no A record for ") + HOST);
        }
        Exception lastErr = null;
        URL orig = new URL(urlStr);
        String path = orig.getPath();
        if (orig.getQuery() != null) path += "?" + orig.getQuery();
        for (String ip : ips) {
            try {
                // Must be a valid IP literal; skip anything else.
                InetAddress.getByName(ip);
                URL ipUrl = new URL("https://" + ip + path);
                HttpsURLConnection c =
                        (HttpsURLConnection) ipUrl.openConnection(proxy());
                c.setSSLSocketFactory(new SniFactory());
                c.setHostnameVerifier(new DomainVerifier());
                c.setRequestProperty("Host", HOST);
                return c;
            } catch (Exception e) {
                lastErr = e;
            }
        }
        if (lastErr != null) throw lastErr;
        throw new UnknownHostException(Lang.t("DoH: all resolved IPs failed"));
    }

    /** Minimal DoH lookup. Tries dns.google first, then Cloudflare's
     *  1.1.1.1 by IP literal (needs no DNS at all to reach). Both return
     *  the same JSON shape (Answer array with type/data). */
    private List<String> dohResolve(String name) {
        List<String> out = dohQuery(
                "https://dns.google/resolve?name=" + dohEnc(name) + "&type=A");
        if (!out.isEmpty()) return out;
        return dohQuery(
                "https://1.1.1.1/dns-query?name=" + dohEnc(name) + "&type=A");
    }

    private String dohEnc(String name) {
        try {
            return java.net.URLEncoder.encode(name, "UTF-8");
        } catch (Exception e) {
            return name;
        }
    }

    private List<String> dohQuery(String urlStr) {
        List<String> out = new ArrayList<String>();
        HttpURLConnection c = null;
        try {
            URL u = new URL(urlStr);
            c = (HttpURLConnection) u.openConnection(proxy());
            c.setConnectTimeout(15000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/dns-json");
            int code = c.getResponseCode();
            if (code != 200) return out;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[2048];
            int n;
            while ((n = in.read(buf)) != -1) bos.write(buf, 0, n);
            in.close();
            JSONObject j = new JSONObject(new String(bos.toByteArray(), "UTF-8"));
            JSONArray ans = j.optJSONArray("Answer");
            if (ans == null) return out;
            for (int i = 0; i < ans.length(); i++) {
                JSONObject a = ans.optJSONObject(i);
                if (a != null && a.optInt("type", 0) == 1) {
                    String data = a.optString("data", "");
                    if (data.length() > 0) out.add(data);
                }
            }
        } catch (Exception ignored) {
            // DoH failure just means no fallback; caller reports the error.
        } finally {
            if (c != null) c.disconnect();
        }
        return out;
    }

    /** SSLSocketFactory that sets SNI to takersms.eu.cc on every socket. */
    private static class SniFactory extends SSLSocketFactory {
        private final SSLSocketFactory base =
                (SSLSocketFactory) SSLSocketFactory.getDefault();

        private Socket setSni(Socket s) {
            if (s instanceof SSLSocket) {
                SSLSocket ssl = (SSLSocket) s;
                try {
                    SSLParameters p = ssl.getSSLParameters();
                    p.setServerNames(Collections.<javax.net.ssl.SNIServerName>singletonList(
                            new SNIHostName(HOST)));
                    ssl.setSSLParameters(p);
                } catch (Exception ignored) {}
            }
            return s;
        }

        @Override public String[] getDefaultCipherSuites() {
            return base.getDefaultCipherSuites();
        }
        @Override public String[] getSupportedCipherSuites() {
            return base.getSupportedCipherSuites();
        }
        @Override public Socket createSocket(Socket s, String host, int port,
                boolean autoClose) throws java.io.IOException {
            return setSni(base.createSocket(s, host, port, autoClose));
        }
        @Override public Socket createSocket(String host, int port)
                throws java.io.IOException, UnknownHostException {
            return setSni(base.createSocket(host, port));
        }
        @Override public Socket createSocket(String host, int port,
                InetAddress localHost, int localPort)
                throws java.io.IOException, UnknownHostException {
            return setSni(base.createSocket(host, port, localHost, localPort));
        }
        @Override public Socket createSocket(InetAddress host, int port)
                throws java.io.IOException {
            return setSni(base.createSocket(host, port));
        }
        @Override public Socket createSocket(InetAddress address, int port,
                InetAddress localAddress, int localPort)
                throws java.io.IOException {
            return setSni(base.createSocket(address, port, localAddress, localPort));
        }
    }

    /** Accepts a cert ONLY if a SAN equals takersms.eu.cc. Chain trust
     *  is still enforced by the default TrustManager. */
    private static class DomainVerifier implements HostnameVerifier {
        @Override
        public boolean verify(String hostname, SSLSession session) {
            try {
                for (Certificate cert : session.getPeerCertificates()) {
                    if (!(cert instanceof X509Certificate)) continue;
                    X509Certificate x = (X509Certificate) cert;
                    java.util.Collection<List<?>> sans =
                            x.getSubjectAlternativeNames();
                    if (sans == null) continue;
                    for (List<?> san : sans) {
                        if (san != null && san.size() > 1
                                && HOST.equals(san.get(1))) {
                            return true;
                        }
                    }
                }
            } catch (Exception ignored) {}
            return false;
        }
    }
}
