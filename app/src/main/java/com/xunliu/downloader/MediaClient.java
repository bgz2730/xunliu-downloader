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
        /** 歌手（酷狗 singername / 网易云 artists）。换同曲免费源时要拿它校验，不能换个别人唱的上。 */
        public String singer = "";
    }

    public interface Cb {
        void onResult(List<Item> data, String error);
    }

    /** 直链回调（音乐用）。 */
    public interface UrlCb {
        void onUrl(String url, String error);
    }

    /** 带备注的直链回调：{@code note} 非空说明这条不是原始录音（换成了同曲免费版本）。 */
    public interface UrlCb2 {
        void onUrl(String url, String error, String note);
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
    /**
     * 搜歌（2.30.392 起只对接网易云）。
     *
     * <p>以前是酷狗主链 + 酷我 / 网易云兜底，三个库混着给结果，同一个歌名在不同库里
     * 挂着不同的人唱，点下去就串成别人的声音。现在只问一家，卡上写谁就是谁。
     */
    public static void searchMusic(final String kw, final Cb cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                List<Item> out = new ArrayList<>();
                String err;
                try {
                    err = searchNetEase(kw, out);
                } catch (Throwable t) {
                    err = "音乐搜索失败：" + shortErr(t);
                }
                post(out.isEmpty() ? new ArrayList<Item>() : out,
                        out.isEmpty() ? (err == null ? "没搜到歌" : err) : null, cb);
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
            List<Integer> score = new ArrayList<>();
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
                it.singer = singer;
                String album = s.optString("album_name", "");
                it.sub = singer + (album.isEmpty() ? "" : " · " + album);
                long sec = s.optLong("duration", 0);
                String len = sec > 0 ? (sec / 60) + ":" + pad(sec % 60) : "";
                // pay_type：0 / 1 免费，3 版权受限（会员曲）
                boolean vip = s.optInt("pay_type", 0) == 3;
                // isoriginal=1 才是原唱版本；酷狗搜歌名会把翻唱、现场、DJ 版混在前面
                boolean orig = s.optInt("isoriginal", 0) == 1;
                String file = s.optString("filename", "");
                boolean dirty = isDirty(file.isEmpty() ? name : file);
                // 2.30.386：原唱 + 干净 + 会员 三层打分。以前纯按接口原序，搜「晴天」第一页
                // 能全是 Live / 女声版 / DJ 版，点下去还播成别人的声音
                int sc = (dirty ? 0 : 100) + (orig ? 10 : 0) + (vip ? 1 : 0);
                String tag = (vip ? "VIP · " : "") + (orig ? "原唱 · " : "") + (dirty ? "现场/改编 · " : "");
                it.extra = tag + len;
                it.cover = "";
                out.add(it);
                score.add(sc);
            }
            // 2.30.385：没登账号时免费曲先出来；2.30.384：有会员就保持原序
            // 2.30.386：不管登没登，先按打分稳定排序 —— 原唱干净版一定在前
            for (int i = 1; i < out.size(); i++) {
                int j = i;
                while (j > 0 && score.get(j) > score.get(j - 1)) {
                    int ts = score.get(j); score.set(j, score.get(j - 1)); score.set(j - 1, ts);
                    Item ti = out.get(j); out.set(j, out.get(j - 1)); out.set(j - 1, ti);
                    j--;
                }
            }
            if (!Kugou.logged()) {
                List<Item> free = new ArrayList<>();
                List<Item> vip = new ArrayList<>();
                for (Item x : out) {
                    if (x.extra != null && x.extra.startsWith("VIP")) vip.add(x);
                    else free.add(x);
                }
                free.addAll(vip);
                return free;
            }
            return out;
        } catch (Throwable ignored) {
            // 解析炸了就当没结果，交给上层回落
        }
        return out;
    }

    /** 歌名/文件名里的脏标：现场、翻唱、DJ、伴奏这些都不是用户点的那首原唱。 */
    private static boolean isDirty(String s) {
        if (s == null || s.isEmpty()) return false;
        String t = s.toLowerCase();
        String[] bad = {"live", "现场", "演唱会", "dj", "伴奏", "纯音乐", "钢琴", "翻唱",
                "女声", "男声", "童声", "合唱", "儿歌", "remix", "cover", "片段", "铃声",
                "加速", "慢速", "八音盒", "口琴", "吉他", "beat", "串烧", "改编", "自制"};
        for (String b : bad) {
            if (t.contains(b)) return true;
        }
        return false;
    }

    /** 去掉歌名尾巴上的括号补充（含全角） —— 匹配同曲时用。 */
    private static String cleanName(String s) {
        if (s == null) return "";
        String t = s.replaceAll("[（(【\\[].*?[)）】\\]]", " ");
        t = t.replaceAll("\\s+", "").trim();
        return t.isEmpty() ? s.trim() : t;
    }

    /** 歌手名拆开比对（合唱用「、」「/」「&」隔开）。 */
    private static boolean sameSinger(String a, String b) {
        if (a == null || b == null) return false;
        String na = a.replaceAll("\\s+", "");
        String nb = b.replaceAll("\\s+", "");
        if (na.isEmpty() || nb.isEmpty()) return false;
        if (na.equals(nb) || na.contains(nb) || nb.contains(na)) return true;
        String[] pa = na.split("[、,，/&+和]");
        String[] pb = nb.split("[、,，/&+和]");
        for (String x : pa) {
            if (x.length() < 2) continue;
            for (String y : pb) {
                if (y.length() >= 2 && (x.contains(y) || y.contains(x))) return true;
            }
        }
        return false;
    }

    /**
     * 网易云搜索（2.30.392 起是唯一搜索源）。
     *
     * <p>带登录 Cookie 问，返回的字段口径跟网页版一致：
     * {@code result.songs[].id / name / artists / album / duration / fee}。
     * {@code fee=1/4} 是会员曲，卡上标 VIP，登录 + 会员才放得动整首。
     */
    private static String searchNetEase(String kw, List<Item> data) {
        try {
            String body = Netease.searchBody(kw, 30);
            if (body == null || body.trim().isEmpty()) return "网易云没回内容，检查网络";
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
                if (ar != null && ar.length() > 0) {
                    it.singer = ar.optJSONObject(0).optString("name", "");
                    it.sub = it.singer;
                }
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
     * <p>2.30.383：小G 搜出来的歌点「播放」没反应，根因是酷狗 {@code getSongInfo} 对会员曲
     * （{@code pay_type=3}）固定回 {@code status:0} + 空 url —— 那个接口不认账号，会员身份救不了它。
     * 现在取源分三层，能出一条就播：
     * <ol>
     *   <li>{@code getSongInfo.php?cmd=playInfo}（先带个人 Cookie，失败裸奔一次）；</li>
     *   <li>老 tracker {@code trackercdn.kugou.com/i/v2/?key=md5(hash+"kgcloudv2")…}，回 {@code url} 数组；</li>
     *   <li>还不行就「换同曲免费版」：按歌名再搜一次，挑 {@code pay_type!=3} 的 hash 逐个试，
     *       会员曲播不了就自动落到同一首的免费版本上。</li>
     * </ol>
     *
     * <p>纯数字 id 是网易云的老卡片（升级前搜出来的），走原来的 outer/url 路径，别让历史卡片点不动。
     */
    public static void songUrl(final String id, final UrlCb cb) {
        songUrlEx(id, null, null, new UrlCb2() {
            @Override
            public void onUrl(String url, String error, String note) {
                cb.onUrl(url, error);
            }
        });
    }

    /** 带歌名的取源：{@code title} 用来在同曲免费版本里找替代源，传 null 就只用原 hash。 */
    public static void songUrlEx(final String id, final String title, final UrlCb cb) {
        songUrlEx(id, title, null, new UrlCb2() {
            @Override
            public void onUrl(String url, String error, String note) {
                cb.onUrl(url, error);
            }
        });
    }

    /**
     * 带歌手的三参取源。
     *
     * <p>2.30.386：加了 {@code singer} 与 {@code note}。替代源必须同歌手同歌名 —— 以前只按歌名
     * 兜底，点「周杰伦 - 晴天」能播出别人唱的「晴天」，界面还写着周杰伦，等于糊弄人。
     * 找不到合规替代就老实报「会员曲没直链」，不放别人的版本。
     */
    public static void songUrlEx(final String id, final String title, final String singer, final UrlCb2 cb) {
        // 2.30.387：整条取源链最多 9 秒。以前 playInfo 8s + tracker 8s + v5 8s 串着等，真机上
        // 点「播放」按钮就卡在「取源…」一动不动，用户看到的就是「点击后无反应」
        final String[] box = new String[]{null, null, ""};
        final java.util.concurrent.atomic.AtomicBoolean fired =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable emit = new Runnable() {
            @Override
            public void run() {
                if (!fired.compareAndSet(false, true)) return;
                String u = box[0];
                String e = box[1];
                String n = box[2];
                if (u == null && e == null) e = "取源超时：服务端 9 秒没回，换个源或点「酷狗」";
                final String u2 = u, e2 = e, n2 = n == null ? "" : n;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onUrl(u2, e2, n2);
                    }
                });
            }
        };
        MAIN.postDelayed(emit, 9000);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                String url = null;
                String err = null;
                String note = "";
                try {
                    // 2.30.390：先看手机上有没有这首（酷狗会员下载过的歌就躺在这儿），
                    // 有就直接本地播整首 —— 这才叫真用上他的会员，不用跟服务端买面子
                    if (title != null && singer != null && !title.trim().isEmpty()) {
                        String local = localFind(title, singer);
                        if (local != null) {
                            url = local;
                            note = "（本机文件）";
                        }
                    }
                    if (url != null) {
                        // 本地命中，直接跳过网络
                    } else if (id != null && id.matches("\\d+")) {
                        // 2.30.392：只对接网易云。数字 id 是网易云的歌，直接按 id 取流
                        // （登录后 enhance/player/url 才会给会员音质；游客多半只拿到 45 秒提示音）
                        url = Netease.songUrl(id, "320000");
                        if (url == null) err = "网易云没给直链，换一首或重新登录一次";
                        else if (!Netease.active()) note = "（没登录 · 只有试听）";
                        else if (!"user".equals(Netease.source())) note = "（内置号）";
                    } else if (title != null && !title.trim().isEmpty()
                            && singer != null && !singer.trim().isEmpty()) {
                        // 老卡片 / 别的源进来的歌：按歌名+歌手在网易云里认同一首
                        String[] nf = neteaseFind(title, singer);
                        if (nf != null) {
                            url = nf[0];
                            note = nf[1];
                        } else {
                            err = "网易云没这首的原唱（可能没版权），换个源或换一首";
                        }
                    } else {
                        err = "这张卡没有歌名，取不到源";
                    }
                } catch (Throwable t) {
                    err = "取播放地址失败：" + shortErr(t);
                }
                box[0] = url;
                box[1] = err;
                box[2] = note;
                emit.run();
            }
        });
    }

    private static String kgPlayInfo(String hash) {
        if (hash == null || hash.isEmpty()) return null;
        String u = "https://m.kugou.com/app/i/getSongInfo.php?cmd=playInfo&hash=" + enc(hash);
        String ck = Kugou.cookieHeader();
        for (int i = 0; i < (ck == null ? 1 : 2); i++) {
            try {
                JSONObject o = new JSONObject(http(u, "https://m.kugou.com/", i == 0 ? ck : null));
                String got = o.optString("url", "");
                if (ok(got)) return got;
            } catch (Throwable ignored) {
            }
        }
        return null;
    }

    /** 第二层：老 tracker，回 {@code url} 数组。 */
    private static String kgTracker(String hash) {
        if (hash == null || hash.isEmpty()) return null;
        try {
            String h = hash.toLowerCase();
            String u = "https://trackercdn.kugou.com/i/v2/?key=" + md5(h + "kgcloudv2")
                    + "&hash=" + enc(h) + "&br=hq&appid=1005&pid=2&cmd=25&behavior=play";
            JSONObject o = new JSONObject(http(u, "https://m.kugou.com/", null));
            if (o.optInt("status", 0) != 1) return null;
            String one = o.optString("url", "");
            if (ok(one)) return one;
            JSONArray arr = o.optJSONArray("url");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    String x = arr.optString(i, "");
                    if (ok(x)) return x;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 2.30.384：会员那层 —— gateway {@code /v5/url}（x-router: trackercdn.kugou.com）。
     *
     * <p>这条路认账号：params 里带 {@code userid/token}，签名是安卓那套
     * {@code md5(盐 + 排序参数 + 空体 + 盐)}，另外要 {@code key=md5(hash+57ae12eb6890223e355ccfcb74edf70d+appid+mid+userid)}。
     * 酷狗对这条接口有风控（本机拿到的是 {@code errcode 20028 本次请求需要验证}），
     * 真机带真账号时能不能过没验过，所以它排在 tracker 后面当第二选择，过不了不影响免费曲。
     */
    private static String kgV5Url(String hash) {
        if (hash == null || hash.isEmpty() || !Kugou.logged()) return null;
        try {
            String h = hash.toLowerCase();
            String mid = Kugou.mid();
            String uid = Kugou.userid();
            String ct = String.valueOf(System.currentTimeMillis() / 1000);
            java.util.TreeMap<String, String> p = new java.util.TreeMap<>();
            p.put("album_id", "0");
            p.put("area_code", "1");
            p.put("hash", h);
            p.put("ssa_flag", "is_fromtrack");
            p.put("version", "11430");
            p.put("page_id", "151369488");
            p.put("quality", "128");
            p.put("album_audio_id", "0");
            p.put("behavior", "play");
            p.put("pid", "2");
            p.put("cmd", "26");
            p.put("pidversion", "3001");
            p.put("IsFreePart", "0");
            p.put("ppage_id", "463467626,350369493,788954147");
            p.put("cdnBackup", "1");
            p.put("module", "");
            p.put("clientver", "11430");
            p.put("dfid", Kugou.dfid());
            p.put("mid", mid);
            p.put("uuid", Kugou.uuid());
            p.put("appid", "1005");
            p.put("clienttime", ct);
            p.put("userid", uid);
            p.put("token", Kugou.token());
            p.put("key", md5(h + "57ae12eb6890223e355ccfcb74edf70d" + "1005" + mid + uid));
            StringBuilder sb = new StringBuilder();
            for (String k : p.keySet()) sb.append(k).append('=').append(p.get(k));
            p.put("signature", md5("OIlwieks28dk2k092lksi2UIkp" + sb + "OIlwieks28dk2k092lksi2UIkp"));
            StringBuilder q = new StringBuilder();
            for (String k : p.keySet()) {
                if (q.length() > 0) q.append('&');
                q.append(enc(k)).append('=').append(enc(p.get(k)));
            }
            String u = "https://gateway.kugou.com/v5/url?" + q;
            String body = http(u, "https://m.kugou.com/", Kugou.cookieHeader(), 3500, 3500);
            JSONObject o = new JSONObject(body);
            String one = o.optString("url", "");
            if (ok(one)) return one;
            JSONArray arr = o.optJSONArray("url");
            if (arr != null) {
                for (int i = 0; i < arr.length(); i++) {
                    String x = arr.optString(i, "");
                    if (ok(x)) return x;
                }
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 网易云找同一首、同一个人唱的整曲。
     *
     * <p>酷狗会员曲那三层全被包名校验挡死，酷我只给 11 秒试听；网易云老外链接口
     * {@code /song/media/outer/url} 反而直接给整首 mp3（实测 4.2MB / 4.8MB 都是 200 + audio/mpeg），
     * 所以酷狗走不通就落这里。
     */
    private static String[] neteaseFind(String title, String singer) {
        if (title == null || singer == null) return null;
        if (title.trim().isEmpty() || singer.trim().isEmpty()) return null;
        String want = cleanName(title);
        String who = singer.replaceAll("\\s+", "");
        try {
            String kw = singer.trim() + " " + title.trim();
            String u = "https://music.163.com/api/search/get?s=" + enc(kw)
                    + "&type=1&limit=30&offset=0";
            String body = http(u, "https://music.163.com/", null);
            JSONObject o = new JSONObject(body);
            JSONObject r = o.optJSONObject("result");
            JSONArray arr = r == null ? null : r.optJSONArray("songs");
            if (arr == null) return null;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject x = arr.optJSONObject(i);
                if (x == null) continue;
                String name = x.optString("name", "");
                if (name.isEmpty() || isDirty(name)) continue;
                if (!cleanName(name).equals(want)) continue;
                JSONArray arts = x.optJSONArray("artists");
                boolean same = false;
                StringBuilder all = new StringBuilder();
                if (arts != null) {
                    for (int j = 0; j < arts.length(); j++) {
                        JSONObject a = arts.optJSONObject(j);
                        if (a == null) continue;
                        String an = a.optString("name", "");
                        if (all.length() > 0) all.append("/");
                        all.append(an);
                        if (exactSinger(an, who)) same = true;
                    }
                }
                if (!same && !exactSinger(all.toString(), who)) continue;
                String id = x.optString("id", "");
                long dur = x.optLong("duration", 0);
                if (id.isEmpty()) continue;
                String url = follow("https://music.163.com/song/media/outer/url?id=" + id + ".mp3",
                        "https://music.163.com/", 4);
                if (url == null || url.isEmpty() || url.contains("/404")) continue;
                long len = audioLen(url);
                // 实测踩过：版权受限的曲（fee=1，如薛之谦《绅士》、林俊杰《江南》）服务端
                // 不报错，而是塞一段固定 721,023 字节 / 45.03 秒的提示音，帧头照样是 ID3，
                // 不看长度就当整曲播了 —— 这里用「时长×128kbps 估算」卡死它
                if (len > 0 && len < 1024 * 1024) continue;
                if (len > 0 && dur > 0) {
                    long need = dur * 128 / 8;                            // 整曲大致字节数
                    if (len < need * 6 / 10 || len > need * 16 / 10) continue;
                }
                return new String[]{url, "（网易云）"};
            }
        } catch (Throwable ignored) {
        }
        return null;
    }

    /**
     * 本机音频库里找「同一首、同一个人唱」的文件。
     *
     * <p>这是真正能用上酷狗会员的那条路：会员在酷狗里下载过的歌，文件落在手机上，
     * MediaStore 收得到，直接本地播整首，不需要再跟服务端要直链。
     */
    private static String localFind(String title, String singer) {
        android.content.Context c = App.CTX;
        if (c == null || title == null || title.trim().isEmpty()) return null;
        try {
            boolean okPerm = false;
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                okPerm = c.checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
            }
            if (!okPerm) {
                okPerm = c.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
            }
            if (!okPerm) return null;
            String want = cleanName(title);
            String who = singer == null ? "" : singer.replaceAll("\\s+", "");
            android.database.Cursor cur = c.getContentResolver().query(
                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    new String[]{
                            android.provider.MediaStore.Audio.Media.DATA,
                            android.provider.MediaStore.Audio.Media.TITLE,
                            android.provider.MediaStore.Audio.Media.ARTIST,
                            android.provider.MediaStore.Audio.Media.DURATION},
                    android.provider.MediaStore.Audio.Media.TITLE + " LIKE ?",
                    new String[]{"%" + title.trim() + "%"}, null);
            if (cur == null) return null;
            String hit = null;
            while (cur.moveToNext()) {
                String path = cur.getString(0);
                String name = cur.getString(1);
                String art = cur.getString(2);
                long ms = cur.getLong(3);
                if (path == null || path.isEmpty() || ms < 60000) continue;
                if (!cleanName(name).equals(want)) continue;
                if (!who.isEmpty() && art != null && !exactSinger(art, who)) continue;
                if (new java.io.File(path).length() < 800 * 1024) continue;   // 太小多半是铃声/片段
                hit = path;
                break;
            }
            cur.close();
            if (hit == null) return null;
            return android.net.Uri.fromFile(new java.io.File(hit)).toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * 2.30.411：手机里随便找一首能播的歌（≥60 秒）。
     *
     * <p>在线取源全空时用它兜住「打开就有声音」，顺带分层：本地响、在线不响 = 取源问题；
     * 本地也不响 = 播放器/音轨问题。
     */
    public static String anyLocalAudio() {
        android.content.Context c = App.CTX;
        if (c == null) return null;
        try {
            boolean okPerm = false;
            if (android.os.Build.VERSION.SDK_INT >= 33) {
                okPerm = c.checkSelfPermission(android.Manifest.permission.READ_MEDIA_AUDIO)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
            }
            if (!okPerm) {
                okPerm = c.checkSelfPermission(android.Manifest.permission.READ_EXTERNAL_STORAGE)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED;
            }
            if (!okPerm) return null;
            android.database.Cursor cur = c.getContentResolver().query(
                    android.provider.MediaStore.Audio.Media.EXTERNAL_CONTENT_URI,
                    new String[]{android.provider.MediaStore.Audio.Media.DATA,
                            android.provider.MediaStore.Audio.Media.DURATION},
                    android.provider.MediaStore.Audio.Media.IS_MUSIC + "!=0",
                    null, "RANDOM()");
            if (cur == null) return null;
            String hit = null;
            while (cur.moveToNext()) {
                String path = cur.getString(0);
                long ms = cur.getLong(1);
                if (path == null || path.isEmpty() || ms < 60000) continue;
                if (!new java.io.File(path).exists()) continue;
                if (new java.io.File(path).length() < 800 * 1024) continue;
                hit = path;
                break;
            }
            cur.close();
            if (hit == null) return null;
            return android.net.Uri.fromFile(new java.io.File(hit)).toString();
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 读音频库要权限，点播放时顺手要一次（不给也不崩，只是走网络取源）。 */
    public static void ensureAudioPerm(android.app.Activity act) {
        if (act == null) return;
        try {
            String p = android.os.Build.VERSION.SDK_INT >= 33
                    ? android.Manifest.permission.READ_MEDIA_AUDIO
                    : android.Manifest.permission.READ_EXTERNAL_STORAGE;
            if (act.checkSelfPermission(p) == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
            act.requestPermissions(new String[]{p}, 0x9A01);
        } catch (Throwable ignored) {
        }
    }

    /** 探一个直链的总字节数（Range 0-0 读 Content-Range）。小于 600KB 基本就是试听片段。 */
    private static long audioLen(String url) {
        try {
            HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Range", "bytes=0-0");
            c.setConnectTimeout(5000);
            c.setReadTimeout(5000);
            c.getResponseCode();
            String cr = c.getHeaderField("Content-Range");
            c.disconnect();
            if (cr != null && cr.contains("/")) {
                return Long.parseLong(cr.substring(cr.indexOf('/') + 1).trim());
            }
        } catch (Throwable ignored) {
        }
        return -1;
    }

    /** 酷我返回的是单引号 JSON，转成标准双引号再喂 JSONObject。 */
    private static String kuwoFix(String t) {
        if (t == null) return "";
        String q = t.replace("&nbsp;", " ");
        q = q.replaceAll("([{,])\\s*'([^']*)'\\s*:", "$1\"$2\":");
        q = q.replaceAll(":\\s*'([^']*)'", ":\"$1\"");
        return q;
    }

    /**
     * 去酷我找「同一首、同一个人唱」的原版，拿它的 mp3 直链。
     *
     * <p>{@code show_copyright_off=1} 这个参数很关键：不带它，搜「七里香」返回的全是伴奏、
     * DJ 版、钢琴版、cover，原版被版权过滤掉；带上它原版就在结果里。
     */
    private static String[] kuwoFind(String title, String singer) {
        // 两轮关键词：先只用歌名（覆盖更广），再用「歌手 歌名」（更准）。谁先命中用谁
        String[] part = null;
        String[] kws = new String[]{title.trim(), (singer + " " + title).trim()};
        String want = cleanName(title);
        String who = singer.replaceAll("\\s+", "");
        for (String kw : kws) {
            try {
                String u = "https://search.kuwo.cn/r.s?client=kt&all=" + enc(kw)
                        + "&pn=0&rn=30&uid=0&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1"
                        + "&newver=1&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1";
                String body = kuwoFix(http(u, "https://www.kuwo.cn/", null));
                JSONObject o = new JSONObject(body);
                JSONArray arr = o.optJSONArray("abslist");
                if (arr == null) continue;
                for (int i = 0; i < arr.length(); i++) {
                    JSONObject x = arr.optJSONObject(i);
                    if (x == null) continue;
                    String rid = x.optString("MUSICRID", "");
                    String name = x.optString("SONGNAME", "").replace("&nbsp;", " ");
                    String art = x.optString("ARTIST", "").replace("&nbsp;", " ").replace("\\u0026", "&");
                    if (rid.isEmpty() || name.isEmpty()) continue;
                    if (isDirty(name)) continue;
                    if (!cleanName(name).equals(want)) continue;
                    // 必须本人：ARTIST 拆开后有一个跟目标歌手完全一致才算，不做包含匹配
                    if (!exactSinger(art, who)) continue;
                    String url = kuwoUrl(rid);
                    if (url != null) {
                        // 会员/版权曲酷我只给试听片段（实测《七里香》只有 181,521 字节 ≈ 11 秒），
                        // 整曲才留下；试听先记着，万一没有整曲就明说「试听」再放
                        long len = audioLen(url);
                        if (len < 0 || len >= 600 * 1024) return new String[]{url, "（酷我原唱）"};
                        if (part == null || part.length == 0) part = new String[]{url, "（酷我试听 11 秒）"};
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        return (part != null && part.length > 0) ? part : null;
    }

    /** 严格歌手相等（合唱按分隔符拆，逐个比对，不用 contains）。 */
    private static boolean exactSinger(String a, String who) {
        if (a == null || who == null || who.isEmpty()) return false;
        String na = a.replaceAll("\\s+", "");
        if (na.equals(who)) return true;
        for (String part : na.split("[、,，/&+和;；]")) {
            if (part.replaceAll("\\s+", "").equals(who)) return true;
        }
        return false;
    }

    /** 酷我 rid（{@code MUSIC_123}）→ mp3 直链。 */
    private static String kuwoUrl(String rid) {
        try {
            String u = "https://antiserver.kuwo.cn/anti.s?type=convert_url&format=mp3&response=url&rid=" + enc(rid);
            String t = http(u, "https://www.kuwo.cn/", null).trim();
            if (ok(t)) return t;
        } catch (Throwable ignored) {
        }
        return null;
    }

    /** 酷我搜索，当酷狗空结果时的第二源（比网易云全，原唱也齐）。 */
    private static List<Item> kuwoSearch(String kw) {
        List<Item> out = new ArrayList<>();
        try {
            String u = "https://search.kuwo.cn/r.s?client=kt&all=" + enc(kw)
                    + "&pn=0&rn=30&uid=0&ver=kwplayer_ar_9.2.2.1&vipver=1&show_copyright_off=1"
                    + "&newver=1&ft=music&cluster=0&strategy=2012&encoding=utf8&rformat=json&vermerge=1&mobi=1";
            String body = kuwoFix(http(u, "https://www.kuwo.cn/", null));
            JSONObject o = new JSONObject(body);
            JSONArray arr = o.optJSONArray("abslist");
            if (arr == null) return out;
            List<Integer> score = new ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                JSONObject x = arr.optJSONObject(i);
                if (x == null) continue;
                String rid = x.optString("MUSICRID", "");
                String name = x.optString("SONGNAME", "").replace("&nbsp;", " ");
                String art = x.optString("ARTIST", "").replace("&nbsp;", " ").replace("\\u0026", "&");
                if (rid.isEmpty() || name.isEmpty()) continue;
                Item it = new Item();
                it.kind = MUSIC;
                it.id = rid;
                it.title = name;
                it.singer = art;
                it.sub = art;
                it.cover = "";
                long sec = x.optLong("DURATION", 0);
                boolean dirty = isDirty(name);
                it.extra = (dirty ? "现场/改编 · " : "") + (sec > 0 ? (sec / 60) + ":" + pad(sec % 60) : "");
                out.add(it);
                score.add(dirty ? 0 : 100);
            }
            for (int i = 1; i < out.size(); i++) {
                int j = i;
                while (j > 0 && score.get(j) > score.get(j - 1)) {
                    int ts = score.get(j); score.set(j, score.get(j - 1)); score.set(j - 1, ts);
                    Item ti = out.get(j); out.set(j, out.get(j - 1)); out.set(j - 1, ti);
                    j--;
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /**
     * 最后一层：按「歌名 + 歌手」找同一首的免费录音。
     *
     * <p>2.30.386 改了规矩：以前只按歌名搜，搜「晴天」会把「蓝心羽 - 晴天」「晴天 (DJ版)」当成
     * 替代源播出去 —— 用户点的是周杰伦，耳朵里是别人，属于欺骗。现在必须歌手对得上、歌名去括号后
     * 完全一致、且候选没有 live/dj/伴奏/翻唱 这些脏标，才允许拿来当替代源。
     */
    private static List<String> kgAltHashes(String title, String singer, String skip) {
        List<String> out = new ArrayList<>();
        try {
            String kw = cleanName(title);
            if (kw.isEmpty()) return out;
            String u = "https://mobilecdn.kugou.com/api/v3/search/song?format=json&keyword="
                    + enc(kw) + "&page=1&pagesize=30&showtype=1";
            JSONObject o = new JSONObject(http(u, "https://m.kugou.com/", null));
            JSONObject data = o.optJSONObject("data");
            JSONArray arr = data == null ? null : data.optJSONArray("info");
            if (arr == null) return out;
            String want = cleanName(title);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject x = arr.optJSONObject(i);
                if (x == null) continue;
                if (x.optInt("pay_type", 0) == 3) continue;
                String h = x.optString("hash", "").toLowerCase();
                if (h.isEmpty() || h.equals(skip) || out.contains(h)) continue;
                String fn = x.optString("filename", "");
                String sn = x.optString("songname", "");
                String sg = x.optString("singername", "");
                if (isDirty(fn.isEmpty() ? sn : fn)) continue;
                if (!cleanName(sn).equals(want)) continue;
                if (!sameSinger(sg, singer)) continue;
                out.add(h);
                if (out.size() >= 4) break;
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    private static boolean ok(String url) {
        return url != null && !url.trim().isEmpty()
                && (url.startsWith("http://") || url.startsWith("https://"));
    }

    private static String md5(String s) {
        try {
            byte[] d = java.security.MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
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
        return http(url, referer, cookie, 8000, 12000);
    }

    private static String http(String url, String referer, String cookie, int ct, int rt) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(ct);
        c.setReadTimeout(rt);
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
