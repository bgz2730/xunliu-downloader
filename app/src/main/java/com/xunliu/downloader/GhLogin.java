package com.xunliu.downloader;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.URL;
import java.util.Collections;

import javax.net.ssl.HostnameVerifier;
import javax.net.ssl.HttpsURLConnection;
import javax.net.ssl.SNIHostName;
import javax.net.ssl.SSLParameters;
import javax.net.ssl.SSLPeerUnverifiedException;
import javax.net.ssl.SSLSession;
import javax.net.ssl.SSLSocket;
import javax.net.ssl.SSLSocketFactory;

/**
 * GitHub Device Flow（OAuth 2.0 device authorization grant）。
 *
 * 2.30.174：抄竞品 GitApps 的登录形态 —— 点一下就给授权码 + 二维码，不用先开网页再手工抠令牌。
 * 协议就两条，都是 POST：
 *   https://github.com/login/device/code        → device_code / user_code / verification_uri / interval
 *   https://github.com/login/oauth/access_token → authorization_pending / slow_down / access_token
 *
 * 2.30.175：手机端报 failed to connect to github.com/57.155.2 —— 那是 DNS 污染的假地址，
 * 不是封 443（真 IP 140.82.x.x 的 443 实测全通、证书对）。取码通道改成三跳：
 *   ① 域名直连 github.com（DNS 干净时最快）
 *   ② 内置真 IP + SNI=github.com，证书仍按 github.com 校验（破 DNS 污染，端到端 TLS 到 GitHub）
 *   ③ githubfast.com 整站镜像（走到这步说明 443 也封了，代价是登录凭据经它中转）
 * 授权页没法靠 ①② 打开（WebView 里给 IP 配不了 SNI），所以 verification_uri 改写到能开的域。
 */
public final class GhLogin {

    /** 竞品包里挖出来的那个 OAuth App 的 client_id —— device flow 不需要 secret，client_id 本身就是公开值。 */
    public static final String CLIENT_ID = "Ov23liX9XJlb6NNB208S";

    /** 只读公开仓库：够看别人仓库、够给自己的仓库提 Issue／发 Release，不给写代码权限。 */
    public static final String SCOPE = "public_repo";

    /** github.com 的真 IP（2026-12 实测四枚 443 全通、证书对）。 */
    private static final String[] IP_POOL = {
            "140.82.112.3", "140.82.113.3", "140.82.114.3", "20.205.243.166"
    };

    /** 整站镜像：能把 POST 提到 github.com 并回写 verification_uri，是最后一跳。 */
    public static final String MIRROR = "https://githubfast.com";

    private static final String PATH_CODE = "/login/device/code";
    private static final String PATH_TOKEN = "/login/oauth/access_token";

    /** 这次取码走的是哪一跳，弹层上如实显示。 */
    public static volatile String lastChannel = "";

    /**
     * 2.30.177：记住已经跑通的通道，之后的轮询别再从头三跳试一遍。
     * 手机端 ① 直连必然卡在 DNS 污染上（每次白等好几秒），不记忆的话 5 秒一轮根本轮不出结果 ——
     * 这就是「网页授权成功了，App 却一直转圈」的直接原因。
     * 值形如 "ip:140.82.112.3" / "https://github.com" / "https://githubfast.com"，空 = 还没探明。
     */
    private static volatile String goodBase = null;

    private GhLogin() {
    }

    public static final class Dev {
        public String deviceCode = "";
        public String userCode = "";
        public String verifyUri = "https://github.com/login/device";
        /** 带 user_code 的授权页（已改写成手机能打开的域）。 */
        public String verifyUriComplete = "";
        public int expiresIn = 900;
        public int interval = 5;
    }

    public static final class Poll {
        public String token;
        public String error = "";
        public boolean pending;
        public boolean slowDown;
        public boolean expired;
        public boolean denied;

        public boolean done() {
            return token != null && !token.isEmpty();
        }
    }

    public static Dev start() throws Exception {
        return start(SCOPE);
    }

    /** scope 可覆盖：补 workflow 权限时换 scope，不再跳网页重新抠令牌。 */
    public static Dev start(String scope) throws Exception {
        JSONObject body = new JSONObject();
        body.put("client_id", CLIENT_ID);
        body.put("scope", (scope == null || scope.trim().isEmpty()) ? SCOPE : scope.trim());
        JSONObject r = new JSONObject(post(PATH_CODE, body.toString()));

        Dev d = new Dev();
        d.deviceCode = r.getString("device_code");
        d.userCode = r.getString("user_code");
        // 2.30.433：授权页一律钉死官方 https://github.com/login/device。
        // 取码那一跳要是走了整站镜像（githubfast 等），它会把 verification_uri 改写成自己的域，
        // 系统浏览器打开就是那张死页「To prevent abuse, only git and CLI access are allowed」
        // （真机截图 githubfast.com/login/device?user_code=7281-328D）。码是 GitHub 发的，
        // 在哪都能在 github.com 上授权，域名不能听镜像的。
        d.verifyUri = "https://github.com/login/device";
        d.verifyUriComplete = d.verifyUri + "?user_code=" + d.userCode;
        d.expiresIn = r.optInt("expires_in", 900);
        d.interval = r.optInt("interval", 5);
        if (d.interval < 1) d.interval = 5;
        return d;
    }

    public static Poll poll(Dev d) throws Exception {
        JSONObject body = new JSONObject();
        body.put("client_id", CLIENT_ID);
        body.put("device_code", d.deviceCode);
        body.put("grant_type", "urn:ietf:params:oauth:grant-type:device_code");
        JSONObject r = new JSONObject(post(PATH_TOKEN, body.toString()));

        Poll p = new Poll();
        String token = r.optString("access_token", "");
        if (token != null && !token.isEmpty()) {
            p.token = token;
            return p;
        }
        String err = r.optString("error", "");
        p.error = err;
        p.pending = "authorization_pending".equals(err);
        p.slowDown = "slow_down".equals(err);
        p.expired = "expired_token".equals(err);
        p.denied = "access_denied".equals(err);
        return p;
    }

    /**
     * 2.30.176：授权页回到官方域，不再改写成镜像 —— 因为授权页的 WebView 现在有自己的本地隧道
     * （{@link GhTunnel}：CONNECT 到真 IP，TLS 由浏览器自己做，SNI 天然是 github.com）。
     * 镜像 githubfast.com 的 /login/device 实测直接 403「only git and CLI access are allowed」，那条路是死的。
     */
    private static String openable(String uri) {
        // 2.30.433：只认官方域，任何镜像域（githubfast / kkgithub / bgithub …）一概换回 github.com。
        if (uri == null || uri.isEmpty()) return "https://github.com/login/device";
        String low = uri.toLowerCase(java.util.Locale.US);
        if (low.startsWith("https://github.com/")) return uri;
        int q = uri.indexOf('?');
        String query = q >= 0 ? uri.substring(q) : "";
        return "https://github.com/login/device" + query;
    }

    // ---------------- 三跳传输 ----------------

    /** 每个通道的历史成绩：{成功次数, 累计耗时 ms, 失败次数}。用来给下一轮排先后。 */
    private static final java.util.Map<String, long[]> SCORE =
            new java.util.concurrent.ConcurrentHashMap<String, long[]>();

    private static void scored(String name, boolean ok, long ms) {
        if (name == null) return;
        long[] v = SCORE.get(name);
        if (v == null) {
            v = new long[3];
            SCORE.put(name, v);
        }
        synchronized (v) {
            if (ok) {
                v[0]++;
                v[1] += Math.max(1, ms);
            } else {
                v[2]++;
            }
        }
    }

    /** 分数越小越先跑：历史失败多、平均慢的往后排。 */
    private static long rank(String name) {
        long[] v = SCORE.get(name);
        if (v == null) return 1500;                       // 没跑过的排中间偏后，别让它抢在实测过的前面
        long ok, sum, fail;
        synchronized (v) {
            ok = v[0];
            sum = v[1];
            fail = v[2];
        }
        long avg = ok == 0 ? 8000 : sum / Math.max(1, ok);
        return avg + fail * 4000 - ok * 200;
    }

    /** 这台机器上所有能摸到 github.com 的官方通道，按成绩排好。 */
    private static java.util.List<String> channels() {
        java.util.List<String> l = new java.util.ArrayList<String>();
        for (String ip : IP_POOL) l.add("ip:" + ip);
        l.add("https://github.com");
        l.add(MIRROR);
        java.util.Collections.sort(l, new java.util.Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                long ra = rank(a), rb = rank(b);
                return ra < rb ? -1 : (ra > rb ? 1 : 0);
            }
        });
        // 上次跑通的那条提到最前面，省得每次都要赛一轮
        final String good = goodBase;
        if (good != null) {
            java.util.Collections.sort(l, new java.util.Comparator<String>() {
                @Override
                public int compare(String a, String b) {
                    if (a.equals(good)) return -1;
                    if (b.equals(good)) return 1;
                    return 0;
                }
            });
        }
        return l;
    }

    /**
     * 2.30.190：改成并发赛跑。
     *
     * 原来串行：IP 池 4 条 × 4 秒超时 + 域名 + 镜像 ≈ 最坏二十多秒，界面就一直转。
     * 现在几条同时开，总耗时约等于最快的那个；赢的那条记进 goodBase，下一轮直接用它，
     * 它挂了就自动重新赛一轮换线。这就是「官方线路自动切换」。
     */
    private static String post(final String path, String body) throws IOException {
        final byte[] buf = body.getBytes("UTF-8");

        // ⓪ 上次跑通的先单独试一把：它好就不用赛，最省
        String good = goodBase;
        if (good != null) {
            long t0 = System.currentTimeMillis();
            try {
                String s = via(good, path, buf);
                lastChannel = label(good);
                scored(good, true, System.currentTimeMillis() - t0);
                return s;
            } catch (Throwable e) {
                goodBase = null;
                scored(good, false, 0);
            }
        }

        // ① 并发赛跑，谁先回谁说话
        final java.util.List<String> cands = channels();
        Racer.Winner w = Racer.race(cands, new Racer.TryIt() {
            @Override
            public String go(String cand) throws Exception {
                return via(cand, path, buf);
            }
        }, 7000);

        if (w != null) {
            goodBase = w.name;
            lastChannel = label(w.name) + (w.tried > 1 ? "（" + cands.size() + " 条里最快）" : "");
            scored(w.name, true, w.ms);
            // 没抢到的那些记一笔"慢"，下一轮排后面
            for (String c : cands) {
                if (!c.equals(w.name)) scored(c, false, 0);
            }
            return w.body;
        }

        // ② 全挂：报一次，让上层去说人话
        for (String c : cands) scored(c, false, 0);
        throw new IOException("所有官方通道都没通");
    }

    private static String via(String base, String path, byte[] buf) throws IOException {
        if (base.startsWith("ip:")) {
            return rawTls(base.substring(3), 443, "github.com", path, buf);
        }
        return http(base + path, buf);
    }

    private static String label(String base) {
        if (base.startsWith("ip:")) return "IP 直连 " + base.substring(3);
        if (base.contains("githubfast")) return "镜像 githubfast.com";
        return "直连 github.com";
    }

    private static String http(String url, byte[] body) throws IOException {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(6000);
            c.setReadTimeout(12000);
            c.setDoOutput(true);
            c.setRequestProperty("Accept", "application/json");
            c.setRequestProperty("Content-Type", "application/json");
            c.setRequestProperty("User-Agent", "Git.App");
            c.getOutputStream().write(body);
            c.getOutputStream().flush();
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = in == null ? "" : read(in);
            if (text.trim().isEmpty()) throw new IOException("空响应 HTTP " + code);
            return text;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    /**
     * 连 IP、SNI 报 github.com、证书用默认信任链验完，再拿 HostnameVerifier 按 github.com 校主机名。
     * 意义：DNS 可以骗，TLS 骗不过 —— 证书是 GitHub 的真证书，就只有 GitHub 能解这段流量。
     */
    private static String rawTls(String host, int port, String sni, String path, byte[] body)
            throws IOException {
        SSLSocketFactory f = (SSLSocketFactory) SSLSocketFactory.getDefault();
        SSLSocket s = (SSLSocket) f.createSocket();
        try {
            SSLParameters p = s.getSSLParameters();
            try {
                p.setServerNames(Collections.singletonList(new SNIHostName(sni)));
            } catch (Throwable ignored) {
            }
            s.setSSLParameters(p);
            s.connect(new InetSocketAddress(host, port), 6000);
            s.setSoTimeout(12000);
            s.startHandshake();

            SSLSession ss = s.getSession();
            HostnameVerifier hv = HttpsURLConnection.getDefaultHostnameVerifier();
            if (!hv.verify(sni, ss)) {
                throw new SSLPeerUnverifiedException("证书不是 " + sni + " 的");
            }

            StringBuilder req = new StringBuilder();
            req.append("POST ").append(path).append(" HTTP/1.1\r\n");
            req.append("Host: ").append(sni).append("\r\n");
            req.append("User-Agent: Git.App\r\n");
            req.append("Accept: application/json\r\n");
            req.append("Content-Type: application/json\r\n");
            req.append("Content-Length: ").append(body.length).append("\r\n");
            req.append("Connection: close\r\n\r\n");
            OutputStream o = s.getOutputStream();
            o.write(req.toString().getBytes("UTF-8"));
            o.write(body);
            o.flush();
            return readHttp(s.getInputStream());
        } finally {
            try {
                s.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 只解得动 GitHub 这两个端点会用的两种编码：chunked 和 content-length。 */
    private static String readHttp(InputStream in) throws IOException {
        String head = readLine(in);
        if (head == null) throw new IOException("握手后没有响应");
        int status = 0;
        try {
            String[] parts = head.split(" ");
            if (parts.length > 1) status = Integer.parseInt(parts[1].trim());
        } catch (Throwable ignored) {
        }
        int len = -1;
        boolean chunked = false;
        String line;
        while ((line = readLine(in)) != null && !line.isEmpty()) {
            String l = line.toLowerCase();
            if (l.startsWith("content-length:")) {
                try {
                    len = Integer.parseInt(line.substring(15).trim());
                } catch (Throwable ignored) {
                }
            } else if (l.startsWith("transfer-encoding:") && l.contains("chunked")) {
                chunked = true;
            }
        }
        byte[] data;
        if (chunked) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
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
                    int r = in.read(b, got, n - got);
                    if (r < 0) break;
                    got += r;
                }
                out.write(b, 0, got);
                readLine(in);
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
        String text = new String(data, "UTF-8");
        if (text.trim().isEmpty()) throw new IOException("空响应 HTTP " + status);
        return text;
    }

    private static String readLine(InputStream in) throws IOException {
        StringBuilder b = new StringBuilder();
        int c;
        while ((c = in.read()) >= 0) {
            if (c == '\n') break;
            if (c != '\r') b.append((char) c);
        }
        if (c < 0 && b.length() == 0) return null;
        return b.toString();
    }

    private static String read(InputStream in) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        in.close();
        return new String(out.toByteArray(), "UTF-8");
    }
}
