package com.xunliu.downloader;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.net.URLEncoder;

/**
 * 网易云音乐唯一的对接层（2.30.392）。
 *
 * <p>整个搜歌到出声只走这一家：搜索 {@code /api/search/get}、取流
 * {@code /api/song/enhance/player/url}、兜底 {@code /song/media/outer/url}。
 * 所有请求都带 {@code MUSIC_U} 登录态 —— 不带它，版权曲只给 45 秒假音（实测 721,023 字节）；
 * 带上账号，服务端按你的会员等级给整首。
 *
 * <p>Cookie 从内置 WebView 登录后抓，入口在设置页「网易云音乐账号」。
 */
public final class Netease {

    public static final String REF = "https://music.163.com/";

    private static final String UA = "Mozilla/5.0 (Linux; Android 13; 23117RK66C) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    /** 用户自己登的（设置页登录 / 手动填）。 */
    private static String COOKIE = "";
    /** 打包内置的会员账号（assets/ne_builtin_cookie.txt）。 */
    private static String BUILTIN = "";
    /** 账号池远端拉下来的（多号轮换，换 Cookie 不用发版）。一行一个号。 */
    private static java.util.List<String> POOLS = new java.util.ArrayList<>();
    private static final java.util.concurrent.atomic.AtomicInteger TURN =
            new java.util.concurrent.atomic.AtomicInteger(0);
    private static String NICK = "";
    private static int VIP = 0;

    private Netease() {
    }

    // ------------------------------------------------------------ 账号

    public static void load(Context c) {
        try {
            COOKIE = Prefs.neeCookie(c);
            NICK = Prefs.neeNick(c);
            POOLS = splitPool(Prefs.neePoolCookie(c));
            BUILTIN = readAsset(c, "ne_builtin_cookie.txt");
        } catch (Throwable ignored) {
        }
    }

    /** 读打包内置的 Cookie 文件；带 # 的行是注释，空文件就是没内置。 */
    private static String readAsset(Context c, String name) {
        if (c == null) return "";
        java.io.InputStream in = null;
        try {
            in = c.getAssets().open(name);
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            byte[] buf = new byte[4096];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            StringBuilder sb = new StringBuilder();
            for (String line : new String(bo.toByteArray(), "UTF-8").split("\\r?\\n")) {
                String t = line.trim();
                if (t.isEmpty() || t.startsWith("#")) continue;
                if (sb.length() > 0) sb.append("; ");
                sb.append(t);
            }
            return sb.toString();
        } catch (Throwable ignored) {
            return "";
        } finally {
            if (in != null) {
                try {
                    in.close();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static void setCookie(Context c, String cookie) {
        COOKIE = cookie == null ? "" : cookie.trim();
        try {
            Prefs.setNeeCookie(c, COOKIE);
        } catch (Throwable ignored) {
        }
    }

    /** 用户自己登的 Cookie（验证账号、判断「已连接」只看这个）。 */
    public static String userCookie() {
        return COOKIE;
    }

    /**
     * 真正发请求带的 Cookie。
     *
     * <p>优先级：你自己登的 > 账号池拉下来的 > APK 里内置的。
     * 都为空才算游客 —— 游客对版权曲只拿到 45 秒提示音。
     */
    public static String cookie() {
        String pool = pickPool();
        if (!pool.isEmpty()) return pool;
        if (BUILTIN.contains("MUSIC_U=")) return BUILTIN;
        if (COOKIE.contains("MUSIC_U=")) return COOKIE;
        return "";
    }

    /** 池子里按次序轮一个号 —— 全国用户分散到多个号上，单号并发才扛得住。 */
    private static String pickPool() {
        int n = POOLS.size();
        if (n == 0) return "";
        for (int i = 0; i < n; i++) {
            int idx = Math.abs(TURN.getAndIncrement() % n);
            String c = POOLS.get(idx);
            if (c != null && c.contains("MUSIC_U=")) return c;
        }
        return "";
    }

    /** 列表 → 存盘文本（一行一个）。 */
    private static String joinPool(java.util.List<String> list) {
        StringBuilder sb = new StringBuilder();
        for (String c : list) {
            if (sb.length() > 0) sb.append("\n");
            sb.append(c);
        }
        return sb.toString();
    }

    /** 池子里的号数量。 */
    public static int poolCount() {
        return POOLS.size();
    }

    /** 一行一个号的文本 → 列表（跳过注释与空行）。 */
    private static java.util.List<String> splitPool(String raw) {
        java.util.List<String> out = new java.util.ArrayList<>();
        if (raw == null || raw.trim().isEmpty()) return out;
        for (String line : raw.split("\n")) {
            String t = line.trim();
            if (t.isEmpty() || t.startsWith("#")) continue;
            if (!t.contains("MUSIC_U=")) continue;
            out.add(t);
        }
        return out;
    }

    /** 有没有能用的登录态（自己的 / 池 / 内置，任一）。 */
    public static boolean active() {
        return cookie().contains("MUSIC_U=");
    }

    /** 当前这条是谁的号：user / pool / builtin / none。 */
    public static String source() {
        if (!POOLS.isEmpty()) return "pool";
        if (BUILTIN.contains("MUSIC_U=")) return "builtin";
        if (COOKIE.contains("MUSIC_U=")) return "user";
        return "none";
    }

    public static boolean hasBuiltin() {
        return BUILTIN.contains("MUSIC_U=") || !POOLS.isEmpty() || COOKIE.contains("MUSIC_U=");
    }

    /**
     * 从账号池地址拉一份 Cookie 下来缓存。
     *
     * <p>池子里放的就是你会员号的 Cookie 文本（可带 # 注释）。好处是换号、Cookie 过期时
     * 只要改池子里的文件，不用重新发 APK；坏处是这台机器每次启动多一次请求。
     */
    public static void refreshPool(final Context c) {
        refreshPool(c, null);
    }

    /**
     * 2.30.468：刷新池子支持完成回调（主线程）——设置页「立即刷新池子」刷新完要就地回写
     * 「池子里 N 个号 / 只剩内置号」，不再等到退出重进设置才变。
     */
    public static void refreshPool(final Context c, final Runnable done) {
        final String url = Prefs.neePoolUrl(c);
        if (url == null || url.trim().isEmpty()) {
            postPoolDone(done);
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = get(url.trim());
                    if (body != null) {
                        java.util.List<String> list = splitPool(body);
                        if (!list.isEmpty()) {
                            POOLS = list;
                            Prefs.setNeePoolCookie(c, joinPool(list));
                        }
                    }
                } catch (Throwable ignored) {
                }
                postPoolDone(done);
            }
        }, "ne-pool").start();
    }

    private static void postPoolDone(final Runnable done) {
        if (done == null) return;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
    }

    /** 2.30.468：清空账号池地址时同步清掉内存里的号，不然「只剩内置号」只是嘴上说，还在用旧池。 */
    public static void clearPool() {
        POOLS = new java.util.ArrayList<>();
    }

    public static String nick() {
        return NICK;
    }

    public static int vip() {
        return VIP;
    }

    /** 有 MUSIC_U 才算登录（网易云的登录态票据，游客没有）。 */
    public static boolean logged() {
        return COOKIE.contains("MUSIC_U=");
    }

    /** 打账号接口确认登录态还有效，顺手把昵称/会员等级带回来。 */
    public interface MeCb {
        void onMe(boolean ok, String nick, int vipType, String error);
    }

    public static void me(final Context c, final MeCb cb) {
        // 验账号只用用户自己的号，不能拿内置号去验，不然会把你的昵称当成用户自己的
        new Thread(new Runnable() {
            @Override
            public void run() {
                String error = null;
                boolean ok = false;
                String nick = "";
                int vip = 0;
                try {
                    String body = getAuth("https://music.163.com/api/nuser/account/get", userCookie());
                    JSONObject o = new JSONObject(body == null ? "{}" : body);
                    JSONObject acc = o.optJSONObject("account");
                    JSONObject prof = o.optJSONObject("profile");
                    if (acc == null && prof == null) {
                        error = "登录态失效，重新登录一次";
                    } else {
                        ok = true;
                        nick = prof == null ? "" : prof.optString("nickname", "");
                        vip = prof == null ? 0 : prof.optInt("vipType", 0);
                        NICK = nick;
                        VIP = vip;
                        try {
                            if (c != null) Prefs.setNeeNick(c, nick);
                        } catch (Throwable ignored) {
                        }
                    }
                } catch (Throwable t) {
                    error = "查账号失败：" + t.getClass().getSimpleName();
                }
                final String fErr = error;
                final boolean fOk = ok;
                final String fNick = nick;
                final int fVip = vip;
                if (cb != null) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                        @Override
                        public void run() {
                            cb.onMe(fOk, fNick, fVip, fErr);
                        }
                    });
                }
            }
        }, "ne-me").start();
    }

    // ------------------------------------------------------------ 搜索

    /** 搜索原始 JSON（给 MediaClient.searchNetEase 解析用，保持字段口径一致）。 */
    public static String searchBody(String keyword, int limit) {
        String kw = keyword == null ? "" : keyword.trim();
        if (kw.isEmpty()) return null;
        try {
            String u = "https://music.163.com/api/search/get?s=" + URLEncoder.encode(kw, "UTF-8")
                    + "&type=1&limit=" + limit + "&offset=0";
            return get(u);
        } catch (Throwable ignored) {
            return null;
        }
    }

    // ------------------------------------------------------------ 取流

    /** 从 Cookie 里抠 __csrf（enhance 接口必须带，缺了服务端直接空响应）。 */
    public static String csrf() {
        String ck = cookie();
        int i = ck.indexOf("__csrf=");
        if (i < 0) return "";
        int j = ck.indexOf(';', i);
        String v = ck.substring(i + 7, j < 0 ? ck.length() : j).trim();
        return v;
    }

    /**
     * 取一首的播放地址。
     *
     * <p><b>主路</b>：{@code /api/song/enhance/player/url?ids=[id]&br=320000&csrf_token=<__csrf>}。
     * 本机实测（带真账号 Cookie）：薛之谦《绅士》id 32192436 回 {@code br:320001, size:11642297,
     * level:exhigh, code:200}，下下来 ffprobe 291.03 秒、320kbps —— 整曲，正是会员那条。
     * 之前测空响应是因为没带 Cookie，服务端直接断连，不是接口废。
     *
     * <p><b>兜底</b>：老 {@code /song/media/outer/url}。它不看账号，版权曲一律只给 45 / 60 秒，
     * 长度校验在调用方挡住。
     */
    public static String songUrl(String id, String br) {
        // 池子里有多个号时，一个号取不到就换下一个再试一次（号过期 / 被限流都能兜）
        int tries = POOLS.isEmpty() ? 1 : 2;
        String url = null;
        for (int i = 0; i < tries; i++) {
            url = trySongUrl(id, br);
            if (url != null) break;
            if (POOLS.size() > 1) TURN.incrementAndGet();
        }
        return url;
    }

    private static String trySongUrl(String id, String br) {
        if (id == null || id.trim().isEmpty()) return null;
        String sid = id.trim();
        String cs = csrf();
        try {
            String u = REF + "api/song/enhance/player/url?ids=%5B" + sid + "%5D&br="
                    + (br == null ? "320000" : br) + "&csrf_token=" + cs;
            String body = get(u);
            if (body != null && body.contains("\"url\"")) {
                JSONObject o = new JSONObject(body);
                JSONArray arr = o.optJSONArray("data");
                if (arr != null && arr.length() > 0) {
                    JSONObject d = arr.optJSONObject(0);
                    if (d != null) {
                        String url = d.optString("url", "");
                        long size = d.optLong("size", 0);
                        if (url != null && url.startsWith("http") && !url.contains("/404") && size > 0) {
                            return url;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        // 兜底：老接口（只给试听，长度闸在 MediaClient 里拦）
        try {
            String loc = get(REF + "song/media/outer/url?id=" + sid + ".mp3");
            int hop = 0;
            while (loc != null && loc.startsWith("http") && !loc.contains(".mp3")
                    && !loc.contains("music.126.net") && hop < 4) {
                loc = get(loc);
                hop++;
            }
            if (loc != null && loc.contains("/404")) return null;
            if (loc != null && loc.startsWith("http")) return loc;
        } catch (Throwable ignored) {
        }
        return null;
    }

    // ------------------------------------------------------------ 网络

    private static String get(String url) {
        return getAuth(url, cookie());
    }

    /** 指定 Cookie 的 GET（验账号时要用「用户自己的号」，不能串到内置号）。 */
    /**
     * 2.30.404：内置号只开三扇门 —— 搜歌、取流、验号。
     *
     * <p>歌单 / 最近播放 / 每日推荐 / 收藏 / 云端这些接口一律不出请求。内置号是开发者自己的
     * 公用号，谁都不该顺着 App 把它当自己的号翻歌单，所以这里按 URL 白名单硬拦，
     * 以后就算有人顺手加一句 playlist 请求也拿不到数据。
     */
    private static final String[] ALLOW = {
            "https://music.163.com/api/search/get",
            "https://music.163.com/api/song/enhance/player/url",
            "https://music.163.com/api/nuser/account/get",
            "https://music.163.com/song/media/outer/url"
    };

    private static boolean allowed(String url) {
        if (url == null) return false;
        for (int i = 0; i < ALLOW.length; i++) {
            if (url.startsWith(ALLOW[i])) return true;
        }
        // 302 跳到 CDN 的真实音频地址（m701 / m801.music.126.net），只放音乐域
        return (url.startsWith("https://") || url.startsWith("http://"))
                && url.contains("music.126.net/");
    }

    private static String getAuth(String url, String ck) {
        if (!allowed(url)) return null;
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
            c.setRequestMethod("GET");
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Referer", REF);
            c.setRequestProperty("Accept", "*/*");
            if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(false);
            int code = c.getResponseCode();
            if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
                String loc = c.getHeaderField("Location");
                if (loc != null && loc.startsWith("http")) return loc;
            }
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            if (in == null) return null;
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            int total = 0;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                total += n;
                if (total > 512 * 1024) break;      // 搜索/账号 JSON 不可能这么大，防呆
            }
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable ignored) {
            return null;
        } finally {
            if (c != null) {
                try {
                    c.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
    }
}
