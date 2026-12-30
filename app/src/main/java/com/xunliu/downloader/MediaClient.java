package com.xunliu.downloader;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 站外媒体搜索（2.30.33）：音乐走网易云，视频走 B 站。
 *
 * <p>为什么是这两家：国内直连可用、不用代理、都有公开的搜索接口，不需要 App 里塞第三方 key。
 * 视频播放不自己解流，交给 {@link WebActivity} 打开官方播放页 —— B 站的播放授权在 WebView 里
 * 走 H5，自己解直链既违规也天天失效。
 *
 * <p>音乐播放走 {@link MediaBar}：先把这个跳转地址（song/media/outer/url）跟到最终 cdn 直链，
 * 再喂给 MediaPlayer。没版权的歌这里会拿不到直链，直接报「这首没版权」。
 */
public final class MediaClient {

    public static final int MUSIC = 1;
    public static final int VIDEO = 2;

    /** 一条搜索结果。字段名跟 UI 对齐：标题 / 副标题 / 封面 / 右上角小字。 */
    public static class Item {
        public int kind;
        public String id;
        public String title = "";
        public String sub = "";
        public String cover = "";
        public String extra = "";
    }

    public interface Cb {
        void onResult(List<Item> data, String error);
    }

    /** 直链回调（音乐用）。 */
    public interface UrlCb {
        void onUrl(String url, String error);
    }

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static final String UA = "Mozilla/5.0 (Linux; Android 13; 23117RK66C) "
            + "AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36";

    private MediaClient() {
    }

    // ---------------------------------------------------------------- 音乐

    /**
     * 搜歌：主源酷狗，拿不到才回落到网易云（2.30.73）。
     *
     * <p>酷狗走 mobilecdn 的 v3 搜索接口，免 key、免登录，返回 songname / singername / album_name /
     * duration(秒) / hash / pay_type。pay_type == 3 是版权受限（会员曲），这类照样列出来，
     * 但在 extra 前面标 VIP —— 用户点「播放」前就知道这首大概率取不到直链。
     *
     * <p>封面不做：酷狗搜索接口不给可用封面（{@code imge.kugou.com/stdmusic/240/<album_id>.jpg}
     * 对任何 album_id 都吐同一张占位图），宁可空着也不挂一张假封面。
     */
    public static void searchMusic(final String kw, final Cb cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                String err = null;
                String body = null;
                try {
                    String u = "http://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword="
                            + enc(kw) + "&page=1&pagesize=15&showtype=1";
                    body = http(u, "http://m.kugou.com/", null);
                } catch (Throwable t) {
                    err = "酷狗连接失败：" + shortErr(t);
                }
                List<Item> out = parseKugou(body);
                if (out.isEmpty()) {
                    // 酷狗空了（接口改版 / 超时）：退回网易云，至少别让用户看到空列表
                    List<Item> fallback = new ArrayList<>();
                    String fe = searchNetEase(kw, fallback);
                    if (!fallback.isEmpty()) {
                        post(fallback, null, cb);
                        return;
                    }
                    post(new ArrayList<Item>(), fe != null ? fe : (err != null ? err : "没搜到歌"), cb);
                    return;
                }
                post(out, null, cb);
            }
        });
    }

    /** 解析酷狗搜索体。字段抽出来单独放着，接口改字段名时只动这一处。 */
    private static List<Item> parseKugou(String body) {
        List<Item> out = new ArrayList<>();
        if (body == null || body.isEmpty()) return out;
        try {
            JSONObject o = new JSONObject(body);
            JSONObject data = o.optJSONObject("data");
            JSONArray arr = data == null ? null : data.optJSONArray("info");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject s = arr.optJSONObject(i);
                if (s == null) continue;
                String hash = s.optString("hash", "");
                String name = s.optString("songname", "");
                if (hash.isEmpty() || name.isEmpty()) continue;
                Item it = new Item();
                it.kind = MUSIC;
                it.id = hash;                       // 酷狗直链按 hash 取
                it.title = name;
                String singer = s.optString("singername", "");
                String album = s.optString("album_name", "");
                it.sub = singer + (album.isEmpty() ? "" : " · " + album);
                long sec = s.optLong("duration", 0);
                String len = sec > 0 ? (sec / 60) + ":" + pad(sec % 60) : "";
                // pay_type：0 / 1 免费，3 版权受限（会员曲）。这条路取不到直链的先标出来
                it.extra = (s.optInt("pay_type", 0) == 3 ? "VIP · " : "") + len;
                it.cover = "";
                out.add(it);
            }
        } catch (Throwable ignored) {
            // 解析炸了就当没结果，交给上层回落
        }
        return out;
    }

    /** 网易云兜底搜索（原来那套，保留着当第二源）。返回错误文案，成功时 data 里就有货。 */
    private static String searchNetEase(String kw, List<Item> data) {
        try {
            String u = "https://music.163.com/api/search/get/web?csrf_token=&s="
                    + enc(kw) + "&type=1&offset=0&limit=15";
            String body = http(u, "https://music.163.com/",
                    "appver=8.9.75; os=android; deviceId=xunliu");
            JSONObject o = new JSONObject(body);
            JSONObject res = o.optJSONObject("result");
            JSONArray arr = res == null ? null : res.optJSONArray("songs");
            if (arr == null) {
                int code = o.optInt("code", -1);
                return code == 405 ? "网易云要登录态了（405）" : "没搜到歌";
            }
            for (int i = 0; i < arr.length(); i++) {
                JSONObject s = arr.optJSONObject(i);
                if (s == null) continue;
                Item it = new Item();
                it.kind = MUSIC;
                it.id = String.valueOf(s.optLong("id", 0));
                it.title = s.optString("name", "");
                JSONArray ar = s.optJSONArray("artists");
                if (ar != null && ar.length() > 0) it.sub = ar.optJSONObject(0).optString("name", "");
                JSONObject al = s.optJSONObject("album");
                if (al != null) {
                    String an = al.optString("name", "");
                    if (!an.isEmpty()) it.sub = it.sub + " · " + an;
                }
                long ms = s.optLong("duration", 0);
                it.extra = ms > 0 ? (ms / 60000) + ":" + pad((ms / 1000) % 60) : "";
                int fee = s.optInt("fee", 0);
                if (fee == 1 || fee == 4) it.extra = "VIP · " + it.extra;
                it.cover = al == null ? "" : al.optString("picUrl", "");
                if (it.title.isEmpty() || it.id.equals("0")) continue;
                data.add(it);
            }
            return data.isEmpty() ? "没搜到歌" : null;
        } catch (Throwable t) {
            return "音乐搜索失败：" + shortErr(t);
        }
    }

    /**
     * 取一首歌的可播直链。
     *
     * <p>酷狗：{@code m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=<hash>} 直接回 url；
     * 版权受限（会员曲）这里 url 是空串，按「没版权」处理，不假装成功。
     * <p>纯数字 id 是网易云的老卡片（升级前搜出来的），走原来的 outer/url 路径，别让历史卡片点不动。
     */
    public static void songUrl(final String id, final UrlCb cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                String url = null;
                String err = null;
                try {
                    if (id != null && id.matches("\\d+")) {
                        String start = "https://music.163.com/song/media/outer/url?id=" + id + ".mp3";
                        url = follow(start, "https://music.163.com/", 6);
                        if (url == null || url.isEmpty() || url.contains("404")
                                || url.contains("music.163.com/song/media")) {
                            err = "这首要会员或没版权，换一首";
                            url = null;
                        }
                    } else {
                        String u = "http://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=" + enc(id);
                        String body = http(u, "http://m.kugou.com/", null);
                        JSONObject o = new JSONObject(body);
                        String got = o.optString("url", "");
                        if (got.isEmpty()) {
                            err = o.optInt("status", 0) != 0
                                    ? "酷狗取源失败（status " + o.optInt("status", 0) + "），换一首"
                                    : "这首要会员或没版权，换一首";
                        } else {
                            url = got;
                        }
                    }
                } catch (Throwable t) {
                    err = "取播放地址失败：" + shortErr(t);
                }
                final String u2 = url;
                final String e2 = err;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onUrl(u2, e2);
                    }
                });
            }
        });
    }

    // ---------------------------------------------------------------- 视频

    /**
     * B 站搜视频。
     *
     * <p>search/type 是未签名接口，偶尔 -412 风控；带了 buvid3 与 Referer 成功率明显高。
     * 真被拦了就老实说被拦了，不假装没结果。
     */
    public static void searchVideo(final String kw, final Cb cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                String err = null;
                List<Item> out = new ArrayList<>();
                try {
                    String u = "https://api.bilibili.com/x/web-interface/search/type?search_type=video&keyword="
                            + enc(kw) + "&page=1";
                    String body = http(u, "https://www.bilibili.com/",
                            "buvid3=" + buvid() + "infoc;");
                    JSONObject o = new JSONObject(body);
                    int code = o.optInt("code", 0);
                    JSONObject data = o.optJSONObject("data");
                    JSONArray arr = data == null ? null : data.optJSONArray("result");
                    if (code == -412) {
                        err = "B 站风控拦了（-412），换个词或过会儿再搜";
                    } else if (arr == null) {
                        err = code == 0 ? "没搜到视频" : "B 站返回 " + code;
                    } else {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject v = arr.optJSONObject(i);
                            if (v == null) continue;
                            String bv = v.optString("bvid", "");
                            if (bv.isEmpty()) continue;
                            Item it = new Item();
                            it.kind = VIDEO;
                            it.id = bv;
                            it.title = strip(v.optString("title", ""));
                            it.sub = v.optString("author", "");
                            String pic = v.optString("pic", "");
                            if (pic.startsWith("//")) pic = "https:" + pic;
                            it.cover = pic;
                            String dur = v.optString("duration", "");
                            int play = v.optInt("play", 0);
                            it.extra = (dur.isEmpty() ? "" : dur)
                                    + (play > 0 ? (dur.isEmpty() ? "" : " · ") + Fmt.count(play) + " 播放" : "");
                            out.add(it);
                        }
                        if (out.isEmpty()) err = "没搜到视频";
                    }
                } catch (Throwable t) {
                    err = "视频搜索失败：" + shortErr(t);
                }
                post(out, err, cb);
            }
        });
    }

    public static String videoPage(String bvid) {
        return "https://www.bilibili.com/video/" + bvid;
    }

    // ---------------------------------------------------------------- 内部

    private static void post(final List<Item> d, final String err, final Cb cb) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                cb.onResult(d, err);
            }
        });
    }

    private static String http(String url, String referer, String cookie) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        if (referer != null) c.setRequestProperty("Referer", referer);
        if (cookie != null) c.setRequestProperty("Cookie", cookie);
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String body = in == null ? "" : read(in);
        c.disconnect();
        if (code >= 400) throw new Exception("HTTP " + code);
        return body;
    }

    /** 手动跟 302，拿最终地址（MediaPlayer 跟不了带 Referer 的跳转）。 */
    private static String follow(String url, String referer, int hop) throws Exception {
        String cur = url;
        for (int i = 0; i < hop; i++) {
            HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection(Proxy.NO_PROXY);
            c.setInstanceFollowRedirects(false);
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setRequestProperty("User-Agent", UA);
            if (referer != null) c.setRequestProperty("Referer", referer);
            int code = c.getResponseCode();
            String loc = c.getHeaderField("Location");
            c.disconnect();
            if (code >= 300 && code < 400 && loc != null && !loc.isEmpty()) {
                cur = loc.startsWith("http") ? loc : new URL(new URL(cur), loc).toString();
                continue;
            }
            return code >= 400 ? null : cur;
        }
        return cur;
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0 && bo.size() < 800 * 1024) bo.write(b, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Throwable t) {
            return s;
        }
    }

    private static String pad(long n) {
        return n < 10 ? "0" + n : String.valueOf(n);
    }

    /** 去掉 B 站标题里的 <em class="keyword"> 高亮标签与常见实体。 */
    private static String strip(String s) {
        if (s == null) return "";
        String t = s.replaceAll("<[^>]+>", "");
        return t.replace("&amp;", "&").replace("&quot;", "\"")
                .replace("&#39;", "'").replace("&lt;", "<").replace("&gt;", ">");
    }

    private static String buvid() {
        // 不需要真随机强度，只要看起来像：B 站只校验格式
        String hex = Long.toHexString(System.currentTimeMillis());
        while (hex.length() < 32) hex = hex + "0";
        return hex.substring(0, 8) + "-" + hex.substring(8, 12) + "-"
                + hex.substring(12, 16) + "-" + hex.substring(16, 20)
                + "-" + hex.substring(0, 12);
    }

    private static String shortErr(Throwable t) {
        String m = t.getMessage();
        if (m == null) return t.getClass().getSimpleName();
        return m.length() > 60 ? m.substring(0, 60) : m;
    }
}
