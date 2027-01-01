package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;
import org.json.JSONTokener;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 英文内容翻中文：详情页描述 / 更新说明 / README 都用这一条链。
 *
 * <p>引擎链与参数移植自 GitApps v1.6.3（lhjyxy99，GPL-3.0）的 translate.dart，
 * 按 Java 重写。目标语是中文，所以**国内能直连的排前面**：
 * <ol>
 *   <li>必应国内版 cn.bing.com（会话参数缓存 10 分钟，只 POST 翻译，900 字一段）</li>
 *   <li>有道 fanyi.youdao.com 免钥匙端点（800 字一段）</li>
 *   <li>Google translate_a/single（gtx，国内多半不通，留作海外/代理网络下的备胎）</li>
 *   <li>MyMemory（最后兜底，450 字一段）</li>
 * </ol>
 * 两条硬规矩（与 GitApps 一致）：
 * <ul>
 *   <li>**凭据形态的文本一律不外发**：看起来像 token / key / 私钥 / 密码的整段直接放弃；</li>
 *   <li>某个引擎刚失败过就冷却几分钟，别让「翻不动」的文本每次重试都把四家挨个超时一遍。</li>
 * </ul>
 * 翻过的按原文哈希缓存在 xunliu_tr，第二次秒开。
 */
public final class Tr {

    public interface Cb {
        /** translated=true 表示这一批已经是中文译文。 */
        void onLines(List<String> lines, boolean translated);
    }

    /** 单段翻译回调用。 */
    public interface One {
        /** zh 为空表示没翻成（调用方保持原文）。 */
        void onText(String zh, String engine);
    }

    private static final String FILE = "xunliu_tr";
    private static final ConcurrentHashMap<String, String> MEM = new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);

    /** 上次成功的引擎名（给界面标「必应翻译」这种小字用）。 */
    private static volatile String lastEngine = "";

    // 引擎冷却：id → 冷却到期的 uptime 毫秒
    private static final Map<String, Long> COOL = new ConcurrentHashMap<>();
    /**
     * 2.30.51：把微软 Edge 的免费翻译端点插到链首。
     * 它不需要 key、不需要先抓页面开会话（必应要 POST 主页拿 IG/IID/key），
     * 单次往返就出译文，实测比必应那套少两跳 —— 这就是「快一点的接口」。
     */
    private static final String[] CHAIN = {"edge", "bing", "youdao", "google", "mymemory"};

    private Tr() {
    }

    /** 是否已经是中文（含 ≥2 个汉字就当地道中文，避免把「iOS 支持」这种误判）。 */
    public static boolean isChinese(String s) {
        if (s == null) return true;
        int cjk = 0;
        for (int i = 0; i < s.length() && cjk < 2; i++) {
            char c = s.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) cjk++;
        }
        return cjk >= 2;
    }

    /** 一批行里非中文的比例够高才翻（避免中英混排被整段改掉）。 */
    public static boolean needTranslate(List<String> lines) {
        if (lines == null || lines.isEmpty()) return false;
        int en = 0;
        for (String l : lines) {
            if (!isChinese(l)) en++;
        }
        return en * 2 >= lines.size();
    }

    /**
     * 像不像凭据：这类文本一旦发到第三方翻译服务就等于泄露，所以一律不翻（保持原文）。
     * 判据与 GitApps 一致：常见令牌前缀/字段名，或一长串无空格的高熵字符。
     */
    public static boolean looksLikeCredential(String s) {
        if (s == null || s.isEmpty()) return false;
        String low = s.toLowerCase(Locale.US);
        String[] marks = {
                "ghp_", "gho_", "ghu_", "ghs_", "ghr_", "github_pat_",
                "access_token", "private_token", "refresh_token", "client_secret",
                "api_key", "apikey", "api-key", "secret_key", "secretkey",
                "password", "passwd", "-----begin", "authorization: bearer", "bearer ey"
        };
        for (String m : marks) if (low.contains(m)) return true;
        // 连续 40+ 个「字母数字+/=_」没有空格 → 大概率是哈希/密钥/Base64
        int run = 0;
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            boolean dense = (c >= 'a' && c <= 'z') || (c >= 'A' && c <= 'Z')
                    || (c >= '0' && c <= '9') || c == '+' || c == '/' || c == '_' || c == '=';
            if (dense) {
                if (++run >= 40) return true;
            } else {
                run = 0;
            }
        }
        return false;
    }

    /**
     * 翻一批行。会回调两次：先原文（translated=false，可立即上屏），
     * 拿到译文再回调一次（translated=true）。
     */
    public static void lines(final Context c, final List<String> lines, final Cb cb) {
        if (lines == null || lines.isEmpty() || cb == null) return;
        if (!needTranslate(lines)) return;
        final Context app = c.getApplicationContext();
        bind(app);

        // 命中缓存就直接给译文
        List<String> cached = new ArrayList<>();
        boolean allCached = true;
        for (String l : lines) {
            String t = get(app, l);
            if (t == null) allCached = false;
            cached.add(t == null ? l : t);
        }
        if (allCached) {
            cb.onLines(cached, true);
            return;
        }

        cb.onLines(lines, false);   // 先让用户看到原文
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                List<String> out = new ArrayList<>();
                boolean any = false;
                for (String l : lines) {
                    String t = get(app, l);
                    if (t == null) {
                        t = fetch(l);
                        if (t != null && !t.trim().isEmpty()) put(app, l, t);
                    }
                    if (t != null) any = true;
                    out.add(t == null ? l : t);
                }
                if (!any) return;
                final List<String> res = Collections.unmodifiableList(out);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onLines(res, true);
                    }
                });
            }
        });
    }

    /** 单段：查缓存 → 后台翻译 → 主线程回调。已经是中文就不翻，直接回空。 */
    public static void translateAsync(final Context c, final String text, final One cb) {
        if (cb == null) return;
        if (text == null || text.trim().isEmpty() || isChinese(text)) {
            cb.onText("", "");
            return;
        }
        final Context app = c.getApplicationContext();
        bind(app);
        final String hit = get(app, text);
        if (hit != null) {
            cb.onText(hit, "缓存");
            return;
        }
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                final String zh = fetch(text, true);
                if (zh != null && !zh.trim().isEmpty()) put(app, text, zh);
                final String engine = lastEngine;
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onText(zh == null ? "" : zh, engine);
                    }
                });
            }
        });
    }

    /** 单段翻译（同步，必须在后台线程调；失败返回 null）。批量列表用这个，AI 通道不参与。 */
    public static String fetch(String text) {
        return fetch(text, false);
    }

    /**
     * @param allowAi 允许走内置 AI。批量列表传 false —— AI 一条 2~5 秒，20 条卡片描述会拖到半分钟；
     *                单条（详情页的「翻译说明」「AI 总结」）传 true，质量明显好于机翻口。
     */
    public static String fetch(String text, boolean allowAi) {
        if (text == null || text.trim().isEmpty()) return null;
        if (looksLikeCredential(text)) return null;      // 凭据形态不外发
        long now = android.os.SystemClock.elapsedRealtime();
        // 2.30.171：顺序不再写死，交给 TrEngine——它按「用户置顶 → 成功率/耗时打分 → 国内优先」排，
        // 并且过滤掉设置里关掉的引擎。没有 Context（极少数入口）时退回出厂 CHAIN。
        String[] chain = APP != null ? TrEngine.order(APP, true) : CHAIN;
        for (String id : chain) {
            if (!allowAi && !TrEngine.batchable(id)) continue;
            Long until = COOL.get(id);
            if (until != null && until > now) continue;   // 冷却中，跳过
            long t0 = android.os.SystemClock.elapsedRealtime();
            String t = via(id, text);
            long cost = android.os.SystemClock.elapsedRealtime() - t0;
            boolean ok = t != null && !t.trim().isEmpty() && !t.trim().equalsIgnoreCase(text.trim());
            TrEngine.note(APP, id, cost, ok);
            if (ok) {
                COOL.remove(id);
                lastEngine = engineLabel(id);
                return t;
            }
            COOL.put(id, now + coolMs(id));
        }
        return null;
    }

    public static String lastEngine() {
        return lastEngine;
    }

    /** 2.30.171：fetch(String) 没有 Context，这里留一份应用 Context 给引擎池查开关与延迟表。 */
    private static volatile Context APP;

    public static void bind(Context c) {
        if (c != null && APP == null) APP = c.getApplicationContext();
    }

    public static Context app() {
        return APP;
    }

    private static String engineLabel(String id) {
        return TrEngine.name(id);
    }

    private static long coolMs(String id) {
        if ("edge".equals(id)) return 5 * 60 * 1000L;
        if ("google".equals(id)) return 20 * 60 * 1000L;  // 国内基本不通，别每次都等超时
        if ("gtx5".equals(id)) return 20 * 60 * 1000L;    // 同 gtx 系，国内大概率不通
        if ("mymemory".equals(id)) return 2 * 60 * 1000L;
        if ("simply".equals(id)) return 30 * 60 * 1000L;  // 公共实例挂起来能挂很久
        if ("ai".equals(id)) return 60 * 1000L;
        return 3 * 60 * 1000L;
    }

    private static String via(String id, String text) {
        if ("edge".equals(id)) return viaEdge(text);
        if ("bing".equals(id)) return viaBing(text);
        if ("youdao".equals(id)) return viaYoudao(text);
        if ("google".equals(id)) return viaGoogle(text);
        if ("gtx5".equals(id)) return viaGtx5(text);
        if ("simply".equals(id)) return viaSimply(text);
        if ("ai".equals(id)) return viaAi(text);
        return viaMyMemory(text);
    }

    // ------------------------------------------------------------ 微软 Edge（链首，最快）

    private static volatile String edgeTok = "";
    private static volatile long edgeTokAt = 0;

    /** 取 Edge 的临时 JWT：GET edge.microsoft.com/translate/auth，纯文本返回，8 分钟内复用。 */
    private static String edgeToken(boolean force) {
        if (!force && !edgeTok.isEmpty()
                && System.currentTimeMillis() - edgeTokAt < 8 * 60 * 1000L) return edgeTok;
        String t = httpGetFast("https://edge.microsoft.com/translate/auth", 4096);
        if (t == null) return null;
        t = t.trim();
        // 正常是一段 eyJ... 的 JWT；返回 HTML 说明被拦了
        if (t.isEmpty() || t.startsWith("<") || !t.contains(".")) return null;
        edgeTok = t;
        edgeTokAt = System.currentTimeMillis();
        return t;
    }

    private static String viaEdge(String text) {
        String tok = edgeToken(false);
        if (tok == null) return null;
        String out = edgeOnce(tok, text);
        if (out != null) return out;
        // token 过期会 401：换一次新 token 再试，别整段放弃
        String tok2 = edgeToken(true);
        return tok2 == null ? null : edgeOnce(tok2, text);
    }

    private static String edgeOnce(String tok, String text) {
        try {
            StringBuilder all = new StringBuilder();
            for (String chunk : split(text, 1500)) {
                String one = edgeChunk(tok, chunk);
                if (one == null) return null;
                all.append(one);
            }
            String out = all.toString().trim();
            return out.isEmpty() || out.equalsIgnoreCase(text.trim()) ? null : out;
        } catch (Exception e) {
            return null;
        }
    }

    private static String edgeChunk(String tok, String chunk) {
        try {
            String url = "https://api-edge.cognitive.microsofttranslator.com/translate"
                    + "?api-version=3.0&to=zh-Hans";
            String body = "[{\"Text\":" + JSONObject.quote(chunk) + "}]";
            String raw = httpPostJson(url, body, tok);
            if (raw == null) return null;
            JSONArray arr = new JSONArray(raw);
            if (arr.length() == 0) return null;
            JSONObject first = arr.optJSONObject(0);
            if (first == null) return null;
            JSONArray tr = first.optJSONArray("translations");
            if (tr == null || tr.length() == 0) return null;
            String t = tr.optJSONObject(0) == null ? null : tr.optJSONObject(0).optString("text");
            return t == null || t.trim().isEmpty() ? null : t;
        } catch (Exception e) {
            return null;
        }
    }

    /** 短超时 GET：auth 这类小请求卡 8 秒没意义。 */
    private static String httpGetFast(String url, int cap) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(4000);
            c.setReadTimeout(5000);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", UA);
            int code = c.getResponseCode();
            if (code >= 400) return null;
            return readCapped(c.getInputStream(), cap);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String httpPostJson(String url, String body, String bearer) {
        HttpURLConnection c = null;
        try {
            byte[] bytes = body.getBytes("UTF-8");
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(4000);
            c.setReadTimeout(7000);
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
            c.setRequestProperty("Authorization", "Bearer " + bearer);
            c.setFixedLengthStreamingMode(bytes.length);
            OutputStream os = c.getOutputStream();
            os.write(bytes);
            os.flush();
            os.close();
            int code = c.getResponseCode();
            if (code >= 400) return null;
            return readCapped(c.getInputStream(), 512 * 1024);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ------------------------------------------------------------ 必应（国内直连）

    /** 会话参数：IG / IID / key / token，10 分钟内复用；取不到就这次跳过必应。 */
    private static String bingIg, bingIid, bingKey, bingToken;
    private static long bingAt = 0;

    private static synchronized boolean bingSession() {
        if (bingToken != null && System.currentTimeMillis() - bingAt < 10 * 60 * 1000L) return true;
        String html = httpGet("https://cn.bing.com/translator", 2 * 1024 * 1024);
        if (html == null) return false;
        String ig = match(html, "IG:\"([^\"]+)\"");
        String iid = match(html, "data-iid=\"([^\"]+)\"");
        String[] helper = matchPair(html, "params_AbusePreventionHelper\\s*=\\s*\\[(\\d+),\"([^\"]+)\"");
        if (ig == null || helper == null) return false;
        bingIg = ig;
        bingIid = iid == null ? "translator.5028" : iid;
        bingKey = helper[0];
        bingToken = helper[1];
        bingAt = System.currentTimeMillis();
        return true;
    }

    private static String viaBing(String text) {
        if (!bingSession()) return null;
        StringBuilder all = new StringBuilder();
        for (String chunk : split(text, 900)) {
            String one = bingOnce(chunk);
            if (one == null) return null;     // 一段失败就整段放弃，不拼半句
            all.append(one).append('\n');
        }
        String out = all.toString().trim();
        return out.isEmpty() ? null : out;
    }

    private static String bingOnce(String chunk) {
        try {
            String url = "https://cn.bing.com/ttranslatev3?isVertical=1&IG=" + enc(bingIg)
                    + "&IID=" + enc(bingIid + ".1");
            String body = "fromLang=auto-detect&to=zh-Hans&text=" + enc(chunk)
                    + "&token=" + enc(bingToken) + "&key=" + enc(bingKey);
            String raw = httpPost(url, body);
            if (raw == null) return null;
            JSONArray arr = new JSONArray(raw);
            if (arr.length() == 0) return null;
            JSONObject first = arr.optJSONObject(0);
            if (first == null) return null;
            JSONArray tr = first.optJSONArray("translations");
            if (tr == null || tr.length() == 0) return null;
            JSONObject seg = tr.optJSONObject(0);
            if (seg == null) return null;
            String t = seg.optString("text");
            return t == null || t.trim().isEmpty() ? null : t;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ 有道（国内直连，免钥匙）

    private static String viaYoudao(String text) {
        StringBuilder all = new StringBuilder();
        for (String chunk : split(text, 800)) {
            String one = youdaoOnce(chunk);
            if (one == null) return null;
            all.append(one).append('\n');
        }
        String out = all.toString().trim();
        return out.isEmpty() ? null : out;
    }

    private static String youdaoOnce(String chunk) {
        try {
            String body = httpGet("https://fanyi.youdao.com/translate?doctype=json&type=AUTO&i="
                    + enc(chunk), 512 * 1024);
            if (body == null) return null;
            JSONObject o = new JSONObject(body);
            JSONArray rows = o.optJSONArray("translateResult");
            if (rows == null || rows.length() == 0) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < rows.length(); i++) {
                JSONArray segs = rows.optJSONArray(i);
                if (segs == null) continue;
                for (int k = 0; k < segs.length(); k++) {
                    JSONObject seg = segs.optJSONObject(k);
                    if (seg != null) sb.append(seg.optString("tgt"));
                }
            }
            String t = sb.toString().trim();
            // 没翻动也算失败（否则会把英文当译文缓存）
            return t.isEmpty() || t.equalsIgnoreCase(chunk.trim()) ? null : t;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ Google / MyMemory

    private static String viaGoogle(String text) {
        StringBuilder all = new StringBuilder();
        for (String chunk : split(text, 1500)) {
            try {
                String url = "https://translate.googleapis.com/translate_a/single"
                        + "?client=gtx&sl=auto&tl=zh-CN&dt=t&q=" + enc(chunk);
                String body = httpGet(url, 512 * 1024);
                if (body == null) return null;
                JSONArray arr = new JSONArray(body);
                JSONArray seg = arr.optJSONArray(0);
                if (seg == null) return null;
                for (int i = 0; i < seg.length(); i++) {
                    JSONArray one = seg.optJSONArray(i);
                    if (one != null && one.length() > 0) all.append(one.optString(0));
                }
            } catch (Exception e) {
                return null;
            }
        }
        String out = all.toString().trim();
        return out.isEmpty() ? null : out;
    }

    /**
     * 2.30.171（抄自 GitApps 1.8.0.1 的 {@code /translate_a/single} + {@code clients5} 双通道）：
     * gtx 的第二条免费入口。同一套参数、同一套返回格式，换 clients5.google.com 域，
     * 国内比 translate.googleapis.com 稍容易通，通的时候跟它一样快。
     */
    private static String viaGtx5(String text) {
        StringBuilder all = new StringBuilder();
        for (String chunk : split(text, 1500)) {
            try {
                String url = "https://clients5.google.com/translate_a/t?client=dict-chrome-ex"
                        + "&sl=auto&tl=zh-CN&q=" + enc(chunk);
                String body = httpGet(url, 512 * 1024);
                if (body == null) return null;
                Object o = new JSONTokener(body).nextValue();
                String one = digText(o);
                if (one == null) return null;
                all.append(one);
            } catch (Exception e) {
                return null;
            }
        }
        String out = all.toString().trim();
        return out.isEmpty() ? null : out;
    }

    /** clients5 的返回有时是 ["译文",...]，有时是 [[["译文",...]]]，逐层往下挖第一段文字。 */
    private static String digText(Object o) {
        try {
            if (o instanceof String) return (String) o;
            if (o instanceof JSONArray) {
                JSONArray a = (JSONArray) o;
                for (int i = 0; i < a.length(); i++) {
                    Object v = a.opt(i);
                    if (v instanceof String) {
                        String s = (String) v;
                        if (!s.trim().isEmpty()) return s;
                    }
                    if (v instanceof JSONArray) {
                        String s = digText(v);
                        if (s != null && !s.trim().isEmpty()) return s;
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 内置 AI 通道（2.30.172）：跟 App 自己的助手同一个服务商、同一个 key，
     * 只发一句「翻译成简体中文，只输出译文」的指令，拿回纯译文。
     *
     * <p>为什么加它：机翻口现在没一条稳的 —— edge 的 auth 接口 404、google 与 clients5 国内不通、
     * simplytranslate 上游报错、MyMemory 当日额度会用尽。而内置 AI 的服务商是能通的（登录/聊天都在用），
     * 质量也远好于机翻。代价是慢（2~5 秒一条），所以只在<b>单条</b>翻译时用它，
     * 批量列表走 {@link #fetch(String)} 那条不带 AI 的快链。
     */
    private static String viaAi(String text) {
        Context c = APP;
        if (c == null) return null;
        try {
            String base = AiClient.base(c);
            String key = AiClient.key(c);
            String model = AiClient.model(c);
            if (base == null || base.trim().isEmpty() || key == null || key.trim().isEmpty()) return null;
            base = base.trim();
            if (!base.endsWith("/")) base = base + "/";
            String url = base + "chat/completions";

            JSONArray msgs = new JSONArray();
            JSONObject sys = new JSONObject();
            sys.put("role", "system");
            sys.put("content", "你是翻译器。把用户给的文本译成简体中文，只输出译文本身："
                    + "不要解释、不要加引号、不要附原文、不要保留 Markdown 之外的多余格式。");
            msgs.put(sys);
            JSONObject usr = new JSONObject();
            usr.put("role", "user");
            usr.put("content", text);
            msgs.put(usr);

            JSONObject body = new JSONObject();
            body.put("model", model);
            body.put("messages", msgs);
            body.put("temperature", 0);
            body.put("max_tokens", 2000);

            String raw = httpPostJson(url, body.toString(), key);
            if (raw == null) return null;
            JSONObject o = new JSONObject(raw);
            JSONArray ch = o.optJSONArray("choices");
            if (ch == null || ch.length() == 0) return null;
            JSONObject m0 = ch.optJSONObject(0);
            if (m0 == null) return null;
            JSONObject msg = m0.optJSONObject("message");
            if (msg == null) return null;
            String t = msg.optString("content", "");
            t = t == null ? "" : t.trim();
            if (t.isEmpty() || t.equalsIgnoreCase(text.trim())) return null;
            return t;
        } catch (Throwable e) {
            return null;
        }
    }

    /** SimplyTranslate 公共实例（他 1.8 链里 {@code simplytranslate.pussthecat.org} 那条）。 */
    private static final String[] SIMPLY_HOSTS = {
            "https://simplytranslate.pussthecat.org"
    };

    private static String viaSimply(String text) {
        for (String host : SIMPLY_HOSTS) {
            try {
                String url = host + "/api/translate/?engine=google&from=auto&to=zh-Hans&text=" + enc(text);
                String body = httpGetFast(url, 128 * 1024);
                if (body == null) continue;
                JSONObject o = new JSONObject(body);
                String t = o.optString("result", "");
                if (t.trim().isEmpty() || t.trim().equalsIgnoreCase(text.trim())) continue;
                return t;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** mymemory 单次上限约 500 字符，长句按句子切开翻再拼回去。 */
    private static String viaMyMemory(String text) {
        StringBuilder all = new StringBuilder();
        for (String piece : split(text, 450)) {
            String t = myMemoryOne(piece);
            if (t == null) {
                if (all.length() == 0) return null;
                t = piece;
            }
            all.append(t);
        }
        return all.length() == 0 ? null : all.toString();
    }

    private static String myMemoryOne(String text) {
        try {
            String body = httpGet("https://api.mymemory.translated.net/get?q=" + enc(text)
                    + "&langpair=en|zh-CN", 256 * 1024);
            if (body == null) return null;
            JSONObject o = new JSONObject(body);
            JSONObject rd = o.optJSONObject("responseData");
            if (rd == null) return null;
            String t = rd.optString("translatedText");
            if (t == null || t.trim().isEmpty()) return null;
            String low = t.toLowerCase(Locale.US);
            // 2.30.171：MyMemory 当日额度用尽时会**把警告文案当译文返回**，原来只挡了 query length limit，
            // 结果「MYMEMORY WARNING: YOU USED ALL AVAILABLE FREE TRANSLATIONS FOR TODAY」被当成中文译文贴到卡片上。
            if (low.startsWith("query length limit") || low.contains("invalid") || low.contains("no query")
                    || low.contains("mymemory warning") || low.contains("all available free translations")
                    || low.contains("used all available")) {
                return null;
            }
            if (t.trim().equalsIgnoreCase(text.trim())) return null;
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ 工具

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s == null ? "" : s, "UTF-8");
        } catch (Exception e) {
            return "";
        }
    }

    private static String match(String s, String regex) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(s);
            return m.find() ? m.group(1) : null;
        } catch (Exception e) {
            return null;
        }
    }

    private static String[] matchPair(String s, String regex) {
        try {
            java.util.regex.Matcher m = java.util.regex.Pattern.compile(regex).matcher(s);
            if (!m.find()) return null;
            return new String[]{m.group(1), m.group(2)};
        } catch (Exception e) {
            return null;
        }
    }

    /** 按句号/分号/空格切到 limit 以内，尽量不切断句子。 */
    private static List<String> split(String text, int limit) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String rest = text.trim();
        while (rest.length() > limit) {
            int cut = -1;
            for (int i = limit; i > limit / 2; i--) {
                char c = rest.charAt(i);
                if (c == '.' || c == ';' || c == '!' || c == '?' || c == '\n') {
                    cut = i + 1;
                    break;
                }
            }
            if (cut < 0) {
                for (int i = limit; i > limit / 2; i--) {
                    if (rest.charAt(i) == ' ') {
                        cut = i + 1;
                        break;
                    }
                }
            }
            if (cut < 0) cut = limit;
            out.add(rest.substring(0, cut));
            rest = rest.substring(cut).trim();
        }
        if (!rest.isEmpty()) out.add(rest);
        return out;
    }

    private static final String UA = "Mozilla/5.0 (Linux; Android 13) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131 Mobile Safari/537.36";

    private static String httpGet(String url, int cap) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json,text/plain,*/*");
            int code = c.getResponseCode();
            if (code >= 400) return null;
            return readCapped(c.getInputStream(), cap);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String httpPost(String url, String body) {
        HttpURLConnection c = null;
        try {
            byte[] bytes = body.getBytes("UTF-8");
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("POST");
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setDoOutput(true);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Content-Type", "application/x-www-form-urlencoded");
            c.setRequestProperty("Accept", "application/json,text/plain,*/*");
            c.setRequestProperty("Referer", "https://cn.bing.com/translator");
            c.setFixedLengthStreamingMode(bytes.length);
            OutputStream os = c.getOutputStream();
            os.write(bytes);
            os.flush();
            os.close();
            int code = c.getResponseCode();
            if (code >= 400) return null;
            return readCapped(c.getInputStream(), 512 * 1024);
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    private static String readCapped(InputStream in, int cap) {
        try {
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                total += n;
                if (total >= cap) break;      // 上限保护：别把整页 HTML 读进内存
            }
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        }
    }

    // ------------------------------------------------------------ 缓存

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static String key(String text) {
        return "t" + Integer.toHexString(text.hashCode()) + "_" + text.length();
    }

    private static String get(Context c, String text) {
        String mem = MEM.get(text);
        if (mem != null) return mem;
        try {
            String v = sp(c).getString(key(text), null);
            if (v != null && !v.trim().isEmpty()) {
                MEM.put(text, v);
                return v;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static void put(Context c, String text, String zh) {
        MEM.put(text, zh);
        try {
            SharedPreferences.Editor e = sp(c).edit();
            if (sp(c).getAll().size() > 400) e.clear();   // 别让缓存无限长大
            e.putString(key(text), zh).apply();
        } catch (Exception ignored) {
        }
    }

    /** 引擎健康度快照（诊断用；没用到也无害）。 */
    public static Map<String, String> health() {
        Map<String, String> out = new LinkedHashMap<>();
        long now = android.os.SystemClock.elapsedRealtime();
        for (String id : TrEngine.ALL) {
            Long until = COOL.get(id);
            out.put(id, until != null && until > now ? "冷却中" : "可用");
        }
        return out;
    }
}
