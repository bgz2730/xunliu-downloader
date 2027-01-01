package com.xunliu.downloader;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Proxy;
import java.net.URL;
import java.security.cert.Certificate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * 2.30.381：酷狗登录用的网路底座 —— 先正常按域名连，DNS 挂了就自己走 DoH 解 IP、钉 IP 连。
 *
 * <p>起因：真机上第一次取码成功，之后轮询报
 * {@code Unable to resolve host "login-user.kugou.com": No address associated with hostname}。
 * 这不是接口问题，是系统解析当天抽风（也可能是负缓存把一次失败记住 10 秒）。
 * 所以这里三件事一起做：
 * <ol>
 *   <li>关掉负缓存：{@code networkaddress.cache.negative.ttl=0}，失败不记住；</li>
 *   <li>正常连失败 → 走 DoH（{@code https://223.5.5.5/resolve}，IP 字面量，不需要域名解析）拿 A 记录；</li>
 *   <li>拿到 IP 后钉 IP 连：SNI 照报真域名、证书按真域名验，DNS 骗不过 TLS。</li>
 * </ol>
 */
final class KgNet {

    private static final String UA = "Mozilla/5.0 (Linux; Android 13; 23117RK66C) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";
    private static final String[] DOH = {
            "https://223.5.5.5/resolve",      // 阿里 DoH（JSON）
            "https://119.29.29.29/resolve",   // DNSPod DoH（JSON）
            "https://223.6.6.6/resolve"       // 阿里备用
    };
    private static final Map<String, String[]> IP_CACHE = Collections.synchronizedMap(new HashMap<String, String[]>());
    private static final Map<String, Long> IP_TTL = Collections.synchronizedMap(new HashMap<String, Long>());
    private static final long IP_KEEP = 300_000L;

    private KgNet() {
    }

    /** 关掉 DNS 负缓存，进程起来调一次就够。 */
    static void init() {
        try {
            java.security.Security.setProperty("networkaddress.cache.negative.ttl", "0");
        } catch (Throwable ignored) {
        }
        try {
            System.setProperty("networkaddress.cache.negative.ttl", "0");
        } catch (Throwable ignored) {
        }
    }

    /** GET：域名直连优先，解析失败自动 DoH + 钉 IP。 */
    static String get(String url, Map<String, String> headers) throws IOException {
        IOException first;
        try {
            return plain(url, headers);
        } catch (IOException e) {
            first = e;
        }
        String host;
        try {
            host = new URL(url).getHost();
        } catch (Throwable t) {
            throw first;
        }
        String[] ips = ips(host);
        IOException last = first;
        for (String ip : ips) {
            try {
                return pinned(url, ip, headers);
            } catch (IOException e2) {
                last = e2;
            }
        }
        throw last;
    }

    // ------------------------------------------------------------------ 直连

    private static String plain(String url, Map<String, String> headers) throws IOException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
            c.setInstanceFollowRedirects(true);
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json, text/plain, */*");
            if (headers != null) for (String k : headers.keySet()) c.setRequestProperty(k, headers.get(k));
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String body = in == null ? "" : read(in);
            if (code >= 400) throw new IOException("HTTP " + code);
            if (body.trim().isEmpty()) throw new IOException("空响应 HTTP " + code);
            return body;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ------------------------------------------------------------------ DoH

    /** DoH 解 A 记录，结果缓存 5 分钟。到这一步已经不用系统的 DNS 了。 */
    private static String[] ips(String host) {
        synchronized (IP_CACHE) {
            Long t = IP_TTL.get(host);
            String[] old = IP_CACHE.get(host);
            if (old != null && t != null && System.currentTimeMillis() - t < IP_KEEP) return old;
        }
        List<String> out = new ArrayList<>();
        for (String base : DOH) {
            try {
                String body = plain(base + "?name=" + host + "&type=1", null);
                JSONObject o = new JSONObject(body);
                JSONArray ans = o.optJSONArray("Answer");
                if (ans == null) continue;
                for (int i = 0; i < ans.length(); i++) {
                    JSONObject a = ans.optJSONObject(i);
                    if (a == null || a.optInt("type", 0) != 1) continue;
                    String ip = a.optString("data", "").trim();
                    if (ip.isEmpty() || ip.contains(":")) continue;
                    if (!out.contains(ip)) out.add(ip);
                }
                if (!out.isEmpty()) break;
            } catch (Throwable ignored) {
            }
        }
        String[] arr = out.toArray(new String[0]);
        if (arr.length > 0) {
            IP_CACHE.put(host, arr);
            IP_TTL.put(host, System.currentTimeMillis());
        }
        return arr;
    }

    // ------------------------------------------------------------------ 钉 IP

    /** 连 IP、SNI 报真域名、证书按真域名验，再按 HTTP/1.1 自己收响应。 */
    private static String pinned(String url, String ip, Map<String, String> headers) throws IOException {
        URL u = new URL(url);
        String host = u.getHost();
        String path = u.getFile();
        if (path == null || path.isEmpty()) path = "/";
        SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket s = (SSLSocket) f.createSocket();
        try {
            SSLParameters p = s.getSSLParameters();
            try {
                p.setServerNames(Collections.singletonList(new SNIHostName(host)));
            } catch (Throwable ignored) {
            }
            s.setSSLParameters(p);
            s.connect(new InetSocketAddress(ip, 443), 6000);
            s.setSoTimeout(12000);
            s.startHandshake();

            SSLSession ss = s.getSession();
            if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(host, ss)) {
                throw new IOException("证书不是 " + host + " 的");
            }

            StringBuilder req = new StringBuilder();
            req.append("GET ").append(path).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(host).append("\r\n");
            req.append("User-Agent: ").append(UA).append("\r\n");
            req.append("Accept: application/json, text/plain, */*\r\n");
            if (headers != null) {
                for (String k : headers.keySet()) req.append(k).append(": ").append(headers.get(k)).append("\r\n");
            }
            req.append("Connection: close\r\n\r\n");
            OutputStream o = s.getOutputStream();
            o.write(req.toString().getBytes("UTF-8"));
            o.flush();
            return readHttp(s.getInputStream());
        } finally {
            try {
                s.close();
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------------ HTTP 解析

    private static String readHttp(InputStream in) throws IOException {
        String head = line(in);
        if (head == null) throw new IOException("握手后没有响应");
        int status = 0;
        try {
            String[] parts = head.split(" ");
            if (parts.length > 1) status = Integer.parseInt(parts[1].trim());
        } catch (Throwable ignored) {
        }
        int len = -1;
        boolean chunked = false;
        String l;
        while ((l = line(in)) != null && !l.isEmpty()) {
            String low = l.toLowerCase();
            if (low.startsWith("content-length:")) {
                try {
                    len = Integer.parseInt(l.substring(15).trim());
                } catch (Throwable ignored) {
                }
            } else if (low.startsWith("transfer-encoding:") && low.contains("chunked")) {
                chunked = true;
            }
        }
        byte[] data;
        if (chunked) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            while (true) {
                String sz = line(in);
                if (sz == null) break;
                int n;
                try {
                    n = Integer.parseInt(sz.trim(), 16);
                } catch (Throwable e) {
                    break;
                }
                if (n <= 0) break;
                byte[] b = new byte[n];
                int got = 0;
                while (got < n) {
                    int r = in.read(b, got, n - got);
                    if (r < 0) break;
                    got += r;
                }
                out.write(b, 0, got);
                line(in);
            }
            data = out.toByteArray();
        } else if (len >= 0) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int got = 0;
            while (got < len) {
                int r = in.read(b, 0, Math.min(4096, len - got));
                if (r < 0) break;
                out.write(b, 0, r);
                got += r;
            }
            data = out.toByteArray();
        } else {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            byte[] b = new byte[4096];
            int n;
            while ((n = in.read(b)) > 0) out.write(b, 0, n);
            data = out.toByteArray();
        }
        if (status >= 400) throw new IOException("HTTP " + status);
        String text = new String(data, "UTF-8");
        if (text.trim().isEmpty()) throw new IOException("空响应 HTTP " + status);
        return text;
    }

    private static String line(InputStream in) throws IOException {
        StringBuilder sb = new StringBuilder();
        int c;
        while ((c = in.read()) != -1) {
            if (c == '\n') break;
            if (c != '\r') sb.append((char) c);
            if (sb.length() > 8192) break;
        }
        if (c == -1 && sb.length() == 0) return null;
        return sb.toString();
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0 && bo.size() < 1024 * 1024) bo.write(b, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }
}
