package com.xunliu.downloader;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.GZIPInputStream;

import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * 2.30.182：授权页的本机加速代理。
 *
 * 为什么要有这一层：WebView 的 ProxyController 在不少 ROM 上是空实现（设了不生效，也不回调失败），
 * 而 github.com 的域名解析在部分网络下被污染成假 IP，于是「网页能显示但没样式」或者「整页打不开」。
 *
 * 这里的做法是把外网搬到本机来做：
 *   浏览器 → http://127.0.0.1:port/<path> → 本进程按域名映射表挑真 IP + 裸 TLS（SNI 还是原域名，
 *   证书还是 GitHub 的真证书）→ 拿原始响应 → 把 HTML 里的外链改回本机地址 → 回给浏览器。
 *
 * 关键点：127.0.0.1 走的是明文 HTTP，任何浏览器和 WebView 都不需要代理就能访问，
 * 所以这条路不依赖 ProxyController，也不受 DNS 污染影响。表单的 action 也会被改成本机地址，
 * 点 Continue / Authorize 的 POST 一样落回本机再转出去，凭据端到端到 GitHub，中间没有第三方。
 */
final class GhProxy extends Thread {

    /** 各子域走哪个真 IP。跟隧道共用同一套表，改一处两边都生效。 */
    private static final Map<String, String[]> HOST_IP = GhTunnel.HOST_IP;

    /** GitHub 认的桌面 UA：给完整页面，表单和按钮都在。 */
    private static final String UA = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36";

    private static volatile GhProxy inst;
    private static final Map<String, String> JAR = new ConcurrentHashMap<String, String>();

    private final ServerSocket ss;
    private volatile boolean alive = true;

    private GhProxy(ServerSocket ss) {
        this.ss = ss;
        setName("gh-proxy");
        setDaemon(true);
    }

    /** 起一个（或复用已有的），返回本机端口。 */
    /** 2.30.238：隧道优先占这几个固定端口 —— 页面 cookie 存在 127.0.0.1:端口 上，端口固定才留得住登录态。 */
    private static final int[] FIXED_PORTS = {53211, 53212, 53213};

    static synchronized int ensure() throws IOException {
        GhProxy p = inst;
        if (p != null && p.alive) return p.port();
        ServerSocket s = null;
        for (int port : FIXED_PORTS) {
            try {
                s = new ServerSocket(port, 40, InetAddress.getByName("127.0.0.1"));
                break;
            } catch (Throwable ignored) {
            }
        }
        if (s == null) s = new ServerSocket(0, 40, InetAddress.getByName("127.0.0.1"));
        p = new GhProxy(s);
        inst = p;
        p.start();
        return p.port();
    }

    static synchronized void shutdown() {
        GhProxy p = inst;
        inst = null;
        if (p != null) p.kill();
    }

    /** 把 WebView 里已有的 github.com 登录态搬进来，省得在本机页面上再登一次。 */
    static void seed(String cookieHeader) {
        if (cookieHeader == null || cookieHeader.isEmpty()) return;
        for (String p : cookieHeader.split(";")) {
            int eq = p.indexOf('=');
            if (eq <= 0) continue;
            String k = p.substring(0, eq).trim();
            String v = p.substring(eq + 1).trim();
            if (!k.isEmpty() && !v.isEmpty()) JAR.put(k, v);
        }
    }

    static String base(int port) {
        return "http://127.0.0.1:" + port;
    }

    int port() {
        return ss.getLocalPort();
    }

    private void kill() {
        alive = false;
        try {
            ss.close();
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void run() {
        while (alive) {
            Socket c;
            try {
                c = ss.accept();
            } catch (Throwable e) {
                return;
            }
            final Socket client = c;
            Thread w = new Thread(new Runnable() {
                @Override
                public void run() {
                    handle(client);
                }
            }, "gh-proxy-req");
            w.setDaemon(true);
            w.start();
        }
    }

    private void handle(Socket client) {
        try {
            client.setSoTimeout(20000);
            InputStream in = client.getInputStream();
            OutputStream out = client.getOutputStream();

            String reqLine = readLine(in);
            if (reqLine == null || reqLine.isEmpty()) {
                client.close();
                return;
            }
            String[] parts = reqLine.split(" ");
            if (parts.length < 2) {
                client.close();
                return;
            }
            String method = parts[0].toUpperCase(Locale.US);
            String target = parts[1];

            Map<String, String> hdr = new LinkedHashMap<String, String>();
            String line;
            while ((line = readLine(in)) != null && !line.isEmpty()) {
                int i = line.indexOf(':');
                if (i > 0) hdr.put(line.substring(0, i).trim().toLowerCase(Locale.US),
                        line.substring(i + 1).trim());
            }

            byte[] body = new byte[0];
            String cl = hdr.get("content-length");
            if (cl != null) {
                try {
                    int n = Integer.parseInt(cl.trim());
                    if (n > 0 && n < 4 * 1024 * 1024) {
                        body = new byte[n];
                        int got = 0;
                        while (got < n) {
                            int r = in.read(body, got, n - got);
                            if (r < 0) break;
                            got += r;
                        }
                        if (got < n) {
                            byte[] t = new byte[got];
                            System.arraycopy(body, 0, t, 0, got);
                            body = t;
                        }
                    }
                } catch (Throwable ignored) {
                }
            }

            // 目标分派：带前缀的是静态资源域，其余都当 github.com
            String host = "github.com";
            String path = target;
            if (target.startsWith("/__ga/")) {
                host = "github.githubassets.com";
                path = target.substring(5);
            } else if (target.startsWith("/__av/")) {
                host = "avatars.githubusercontent.com";
                path = target.substring(5);
            } else if (target.startsWith("/__raw/")) {
                host = "raw.githubusercontent.com";
                path = target.substring(6);
            }
            if (path.isEmpty()) path = "/";
            if (!path.startsWith("http")) {
                // 有些客户端会把绝对 URL 塞进请求行
            } else {
                int k = path.indexOf('/', 8);
                path = k > 0 ? path.substring(k) : "/";
            }

            Reply r;
            try {
                // 跟着 3xx 走完：GitHub 未登录时会把 /login/device 302 到登录页，
                // 登录完再靠 return_to 回到授权页，这些跳转都在本机内部完成，浏览器只看最终结果。
                String ch = host;
                String cp = path;
                String cm = method;
                byte[] cb = body;
                int hops = 0;
                while (true) {
                    r = upstream(ch, cm, cp, hdr, cb);
                    if (r.status < 300 || r.status >= 400 || hops >= 6) break;
                    String loc = r.hdr.get("__loc");
                    if (loc == null || loc.isEmpty()) break;
                    hops++;
                    String nh = ch;
                    String np = loc;
                    if (loc.startsWith("http")) {
                        int k = loc.indexOf('/', 8);
                        String auth = loc.substring(8, k < 0 ? loc.length() : k).toLowerCase(Locale.US);
                        np = k < 0 ? "/" : loc.substring(k);
                        if (auth.contains("githubassets.com")) nh = "github.githubassets.com";
                        else if (auth.contains("avatars.githubusercontent.com")) nh = "avatars.githubusercontent.com";
                        else if (auth.contains("raw.githubusercontent.com")) nh = "raw.githubusercontent.com";
                        else nh = "github.com";
                    }
                    ch = nh;
                    cp = np;
                    cm = "GET";
                    cb = new byte[0];
                }
            } catch (Throwable e) {
                String msg = "本机加速没连上 GitHub：" + e.getClass().getSimpleName()
                        + (e.getMessage() == null ? "" : " " + e.getMessage());
                byte[] b = ("<!doctype html><meta charset=utf-8>"
                        + "<body style=\"background:#0d1117;color:#e6edf3;font:16px/1.7 "
                        + "-apple-system,sans-serif;padding:24px\"><h3>页面没加速成</h3><p>")
                        .getBytes("UTF-8");
                byte[] tail = ("</p><p style=\"color:#8b949e\">换个网络再点一次「在这台手机上继续」，"
                        + "或者把码拿到别的设备上填。</p></body>").getBytes("UTF-8");
                send(out, 502, "text/html; charset=utf-8", cat(b, msg.getBytes("UTF-8"), tail));
                client.close();
                return;
            }

            String ctype = r.type == null ? "application/octet-stream" : r.type;
            boolean html = ctype.toLowerCase(Locale.US).contains("text/html");
            boolean css = ctype.toLowerCase(Locale.US).contains("text/css");
            byte[] outBody = r.body;
            if ((html || css) && outBody.length > 0) {
                String s = new String(outBody, "UTF-8");
                s = rewrite(s, port());
                outBody = s.getBytes("UTF-8");
            }
            send(out, r.status, ctype, outBody);
            client.close();
        } catch (Throwable ignored) {
            try {
                client.close();
            } catch (Throwable ignored2) {
            }
        }
    }

    /** 把 HTML/CSS 里的外链换成本机地址，站内跳转和表单提交都落在本机。 */
    private static String rewrite(String s, int port) {
        String b = base(port);
        s = s.replace("https://github.githubassets.com/", b + "/__ga/");
        s = s.replace("https://github.githubassets.com", b + "/__ga");
        s = s.replace("https://avatars.githubusercontent.com/", b + "/__av/");
        s = s.replace("https://avatars.githubusercontent.com", b + "/__av");
        s = s.replace("https://raw.githubusercontent.com/", b + "/__raw/");
        s = s.replace("https://github.com", b);
        s = s.replace("http://github.com", b);
        return s;
    }

    private static final class Reply {
        int status;
        String type;
        byte[] body = new byte[0];
        Map<String, String> hdr = new LinkedHashMap<String, String>();
    }

    /** 挑真 IP、裸 TLS、发原始请求、读完整响应。 */
    private Reply upstream(String host, String method, String path, Map<String, String> hdr, byte[] body)
            throws IOException {
        String key = host.toLowerCase(Locale.US);
        String[] ips = HOST_IP.get(key);
        if (ips == null || ips.length == 0) throw new IOException("没有 " + host + " 的地址");
        // 2.30.375：全部候选 IP 并发赛跑（fastDial），先 TLS 握上的赢；最多再跑一轮。
        // 以前是 best-IP 串行 dial，一次连不上就逐个再等 5 秒 —— 四个 IP 全被墙时人要干等 20 秒，
        // 然后才看到一张「页面没加速成」。现在最坏 ~11 秒，一般 5 秒内就有结果。
        java.util.List<String> order = new java.util.ArrayList<String>(ips.length);
        String memo = BEST_IP.get(key);
        if (memo != null) order.add(memo);
        for (String x : ips) if (!order.contains(x)) order.add(x);
        String[] list = order.toArray(new String[order.size()]);

        IOException last = null;
        for (int attempt = 0; attempt < 2; attempt++) {
            SSLSocket s = null;
            try {
                long t0 = System.currentTimeMillis();
                s = fastDial(host, list);
                long spent = System.currentTimeMillis() - t0;
                if (spent > 2500) BEST_IP.remove(key);   // 明显偏慢的（超过 2.5 秒才连上）先不记
                StringBuilder q = new StringBuilder();
                q.append(method).append(' ').append(path).append(" HTTP/1.1\r\n");
                q.append("Host: ").append(host).append("\r\n");
                q.append("User-Agent: ").append(UA).append("\r\n");
                q.append("Accept: text/html,application/xhtml+xml,application/xml;q=0.9,"
                        + "image/avif,image/webp,*/*;q=0.8\r\n");
                q.append("Accept-Language: en-US,en;q=0.9\r\n");
                q.append("Accept-Encoding: identity\r\n");
                q.append("Upgrade-Insecure-Requests: 1\r\n");
                // 2.30.372：补上真 Chrome 一定会带的客户端提示头和 Sec-Fetch-*。
                // 以前只带 UA + Accept 这几样，GitHub 的 /login/device 风控把它当脚本，回一页
                // 「To prevent abuse, only git and CLI access are allowed」；UA 里写的 Chrome/120
                // 还得跟 sec-ch-ua 里报的版本一致（跟上方 UA 常量同一条版本号）。
                q.append("sec-ch-ua: \"Chromium\";v=\"120\", \"Google Chrome\";v=\"120\", \"Not-A.Brand\";v=\"99\"\r\n");
                q.append("sec-ch-ua-mobile: ?0\r\n");
                q.append("sec-ch-ua-platform: \"Windows\"\r\n");
                q.append("Sec-Fetch-Dest: document\r\n");
                q.append("Sec-Fetch-Mode: navigate\r\n");
                q.append("Sec-Fetch-User: ?1\r\n");
                String cookie = cookieFor(host);
                if (cookie != null && !cookie.isEmpty()) q.append("Cookie: ").append(cookie).append("\r\n");
                String ct = hdr.get("content-type");
                if (ct != null) q.append("Content-Type: ").append(ct).append("\r\n");
                String referer = hdr.get("referer");
                if (referer != null) q.append("Referer: ").append(referer).append("\r\n");
                boolean internal = path != null && (path.startsWith("/login") || path.startsWith("/sessions")
                        || path.startsWith("/__"));
                q.append("Sec-Fetch-Site: ").append(internal ? "same-origin" : "none").append("\r\n");
                if (referer == null && internal) q.append("Referer: https://github.com/\r\n");
                if (body.length > 0) q.append("Content-Length: ").append(body.length).append("\r\n");
                q.append("Connection: close\r\n\r\n");
                OutputStream o = s.getOutputStream();
                o.write(q.toString().getBytes("UTF-8"));
                if (body.length > 0) o.write(body);
                o.flush();
                Reply r = read(in(s));
                if (r != null) return r;
                throw new IOException("空响应");
            } catch (IOException e) {
                last = e;
                BEST_IP.remove(key);
            } catch (Throwable e) {
                last = new IOException(e.getClass().getSimpleName());
            } finally {
                closeQuiet(s);
            }
        }
        throw last == null ? new IOException("连不上 " + host) : last;
    }

    /** host → 上次连得最快、且不慢于 2.5 秒的那个 IP。换网/换 IP 后自动被清掉重选。 */
    private static final Map<String, String> BEST_IP = new java.util.concurrent.ConcurrentHashMap<String, String>();

    /**
     * 2.30.190：并发赛跑挑 IP。
     *
     * 原来是串行：一个域名 5 个 IP，每个 5 秒超时，最坏二十多秒才轮到能连的那个 —— 授权页就是这么卡的。
     * 现在几个同时连，第一个 TLS 握手成功的赢，其余直接关掉。
     */
    private static SSLSocket fastDial(String host, String[] ips) throws IOException {
        final SSLSocket[] win = {null};
        final Object lock = new Object();
        final int[] done = {0};
        final String key = host.toLowerCase(Locale.US);
        Thread[] ts = new Thread[ips.length];
        for (int i = 0; i < ips.length; i++) {
            final String ip = ips[i];
            Thread t = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        SSLSocket s = dial(ip, host);
                        synchronized (lock) {
                            if (win[0] == null) {
                                win[0] = s;
                                BEST_IP.put(key, ip);
                            } else {
                                closeQuiet(s);
                            }
                            done[0]++;
                            lock.notifyAll();
                        }
                    } catch (Throwable e) {
                        synchronized (lock) {
                            done[0]++;
                            lock.notifyAll();
                        }
                    }
                }
            });
            t.setDaemon(true);
            t.setName("gp-dial-" + i);
            t.start();
            ts[i] = t;
        }
        long end = System.currentTimeMillis() + 5500;
        synchronized (lock) {
            while (win[0] == null && done[0] < ips.length) {
                long left = end - System.currentTimeMillis();
                if (left <= 0) break;
                try {
                    lock.wait(Math.min(left, 120));
                } catch (InterruptedException e) {
                    break;
                }
            }
        }
        for (Thread t : ts) if (t != null && t.isAlive()) t.interrupt();
        if (win[0] == null) throw new IOException("连不上 " + host + "（" + ips.length + " 个地址都超时）");
        return win[0];
    }

    private static SSLSocket dial(String ip, String sni) throws IOException {
        SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket s = (SSLSocket) f.createSocket();
        SSLParameters p = s.getSSLParameters();
        try {
            p.setServerNames(Collections.singletonList(new SNIHostName(sni)));
        } catch (Throwable ignored) {
        }
        s.setSSLParameters(p);
        s.connect(new InetSocketAddress(ip, 443), 5000);
        s.setSoTimeout(15000);
        s.startHandshake();
        SSLSession ss = s.getSession();
        if (!HttpsURLConnection.getDefaultHostnameVerifier().verify(sni, ss)) {
            throw new SSLPeerUnverifiedException("证书不是 " + sni + " 的");
        }
        return s;
    }

    private static InputStream in(SSLSocket s) throws IOException {
        return s.getInputStream();
    }

    private static Reply read(InputStream in) throws IOException {
        String head = readLine(in);
        if (head == null) return null;
        Reply r = new Reply();
        try {
            String[] p = head.split(" ");
            if (p.length > 1) r.status = Integer.parseInt(p[1].trim());
        } catch (Throwable ignored) {
        }
        int len = -1;
        boolean chunked = false;
        boolean gzip = false;
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            int i = line.indexOf(':');
            if (i <= 0) continue;
            String k = line.substring(0, i).trim().toLowerCase(Locale.US);
            String v = line.substring(i + 1).trim();
            r.hdr.put(k, v);
            if (k.equals("content-length")) {
                try {
                    len = Integer.parseInt(v);
                } catch (Throwable ignored) {
                }
            } else if (k.equals("transfer-encoding") && v.toLowerCase(Locale.US).contains("chunked")) {
                chunked = true;
            } else if (k.equals("content-encoding") && v.toLowerCase(Locale.US).contains("gzip")) {
                gzip = true;
            } else if (k.equals("content-type")) {
                r.type = v;
            } else if (k.equals("location")) {
                r.hdr.put("__loc", v);
            } else if (k.equals("set-cookie")) {
                eat(v);
            }
        }
        byte[] data;
        if (chunked) {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            while (true) {
                String sz = readLine(in);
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
                    int x = in.read(b, got, n - got);
                    if (x < 0) break;
                    got += x;
                }
                bo.write(b, 0, got);
                readLine(in);
            }
            data = bo.toByteArray();
        } else if (len >= 0) {
            data = new byte[len];
            int got = 0;
            while (got < len) {
                int x = in.read(data, got, len - got);
                if (x < 0) break;
                got += x;
            }
            if (got < len) {
                byte[] t = new byte[got];
                System.arraycopy(data, 0, t, 0, got);
                data = t;
            }
        } else {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int x;
            while ((x = in.read(buf)) > 0) bo.write(buf, 0, x);
            data = bo.toByteArray();
        }
        if (gzip && data.length > 0) {
            try {
                GZIPInputStream gz = new GZIPInputStream(new java.io.ByteArrayInputStream(data));
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int x;
                while ((x = gz.read(buf)) > 0) bo.write(buf, 0, x);
                data = bo.toByteArray();
                r.hdr.remove("content-encoding");
            } catch (Throwable ignored) {
            }
        }
        r.body = data;
        return r;
    }

    private static void send(OutputStream out, int status, String type, byte[] body) throws IOException {
        byte[] head = ("HTTP/1.1 " + status + " " + reason(status) + "\r\n"
                + "Content-Type: " + type + "\r\n"
                + "Content-Length: " + body.length + "\r\n"
                + "Cache-Control: no-store\r\n"
                + "Connection: close\r\n\r\n").getBytes("UTF-8");
        out.write(head);
        out.write(body);
        out.flush();
    }

    private static String reason(int s) {
        if (s == 200) return "OK";
        if (s == 301) return "Moved Permanently";
        if (s == 302) return "Found";
        if (s == 303) return "See Other";
        if (s == 304) return "Not Modified";
        if (s == 307) return "Temporary Redirect";
        if (s == 400) return "Bad Request";
        if (s == 401) return "Unauthorized";
        if (s == 403) return "Forbidden";
        if (s == 404) return "Not Found";
        if (s == 502) return "Bad Gateway";
        return "OK";
    }

    /** 收 Set-Cookie 的 name=value，属性不要。 */
    private static void eat(String setCookie) {
        if (setCookie == null) return;
        int semi = setCookie.indexOf(';');
        String pair = semi > 0 ? setCookie.substring(0, semi) : setCookie;
        int eq = pair.indexOf('=');
        if (eq <= 0) return;
        String name = pair.substring(0, eq).trim();
        String val = pair.substring(eq + 1).trim();
        if (name.isEmpty()) return;
        if (val.isEmpty() || val.equals("deleted")) JAR.remove(name);
        else JAR.put(name, val);
    }

    private static String cookieFor(String host) {
        if (JAR.isEmpty()) return "";
        StringBuilder b = new StringBuilder();
        for (Map.Entry<String, String> e : JAR.entrySet()) {
            if (b.length() > 0) b.append("; ");
            b.append(e.getKey()).append('=').append(e.getValue());
        }
        return b.toString();
    }

    private static byte[] cat(byte[] a, byte[] b, byte[] c) {
        byte[] r = new byte[a.length + b.length + c.length];
        System.arraycopy(a, 0, r, 0, a.length);
        System.arraycopy(b, 0, r, a.length, b.length);
        System.arraycopy(c, 0, r, a.length + b.length, c.length);
        return r;
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.append((char) c);
            if (b.length() > 8192) break;
        }
        if (c < 0 && b.length() == 0) return null;
        return b.toString();
    }

    private static void closeQuiet(Socket s) {
        if (s == null) return;
        try {
            s.close();
        } catch (Throwable ignored) {
        }
    }
}
