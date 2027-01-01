package com.xunliu.downloader;

import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.HttpURLConnection;
import java.net.Proxy;
import java.net.URL;
import java.net.URLEncoder;
import java.security.KeyFactory;
import java.security.MessageDigest;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.X509EncodedKeySpec;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.TreeMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 酷狗个人接口（2.30.379）：用自己账号的 Cookie（userid + token）走 gateway 安卓签名，
 * 拿个人资料、我的歌单、歌单歌曲；搜索/取源仍走 MediaClient 那条公开路，带上 Cookie。
 *
 * <p>签名：md5(盐 + 按 key 升序拼 "k=v" + 请求体 + 盐)，盐 OIlwieks28dk2k092lksi2UIkp（标准版 appid 1005 / clientver 20489）。
 * <p>个人资料 /v3/get_my_info 里的 p 是裸 RSA（无填充、左补零到 128 字节），公钥与官方客户端一致。
 */
public final class Kugou {

    private static final String SALT = "OIlwieks28dk2k092lksi2UIkp";
    private static final String APPID = "1005";
    private static final String CLIENTVER = "20489";
    private static final String UA = "Android712-AndroidPhone-11430-0-0-0-0-0-0-0";
    private static final String PUB_KEY =
            "MIGfMA0GCSqGSIb3DQEBAQUAA4GNADCBiQKBgQDIAG7QOELSYoIJvTFJhMpe1s/gbjDJX51HBNnEl5HXqTW6l"
                    + "Q7LC8jr9fWZTwusknp+sVGzwd40MwP6U5yDE27M/X1+UR4tvOGOqp94TJtQ1EPnWGWXngpeIW5GxoQGao1rmY"
                    + "WAu6oi1z9XkChrsUdC6DJE5E221wf/4WLFxwAtRQIDAQAB";

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile String USERID = "";
    private static volatile String TOKEN = "";
    private static volatile String DFID = "";
    private static volatile String MID = "";
    private static volatile String UUID = "";

    private Kugou() {
    }

    public static boolean logged() {
        return !USERID.isEmpty() && !TOKEN.isEmpty();
    }

    public static String userid() {
        return USERID;
    }

    /** 2.30.384：/v5/url 那层要拿设备三件套和 token 自己拼签名。 */
    public static String token() {
        return TOKEN;
    }

    public static String dfid() {
        return DFID;
    }

    public static String mid() {
        return MID;
    }

    public static String uuid() {
        return UUID;
    }

    /** 从 Prefs 读回来（App.onCreate 调一次）。 */
    public static void load(android.content.Context c) {
        setCookie(Prefs.kugouCookie(c));
    }

    /**
     * 吃一整串 Cookie（浏览器 F12 里复制的那串也行）。认：userid / t / token / dfid / mid / uuid。
     * mid / dfid / uuid 缺了就按 userid 生成一组固定的，别每次请求都变。
     */
    public static void setCookie(String raw) {
        String uid = "", tok = "", dfid = "", mid = "", uuid = "";
        if (raw != null) {
            for (String part : raw.split(";")) {
                String p = part.trim();
                int eq = p.indexOf('=');
                if (eq <= 0) continue;
                String k = p.substring(0, eq).trim().toLowerCase();
                String v = p.substring(eq + 1).trim();
                if (v.isEmpty()) continue;
                if ("userid".equals(k) || "user_id".equals(k)) uid = v;
                else if ("t".equals(k) || "token".equals(k)) tok = v;
                else if ("dfid".equals(k)) dfid = v;
                else if ("mid".equals(k) || "kg_mid".equals(k)) mid = v;
                else if ("uuid".equals(k)) uuid = v;
            }
        }
        String seed = md5("xunliu-kugou-" + uid);
        USERID = uid.replaceAll("[^0-9]", "");
        TOKEN = tok;
        DFID = dfid.isEmpty() ? seed.substring(0, 24) : dfid;
        MID = mid.isEmpty() ? seed : mid;
        UUID = uuid.isEmpty() ? seed : uuid;
    }

    /** 拼回给媒体接口用的 Cookie 头。 */
    public static String cookieHeader() {
        if (!logged()) return null;
        return "userid=" + USERID + "; token=" + TOKEN + "; dfid=" + DFID
                + "; mid=" + MID + "; uuid=" + UUID + "; kg_mid=" + MID;
    }

    /**
     * 验账号：返回一条 Item（title=酷狗账号 userid，sub=歌单数 / 昵称）。
     *
     * <p>2.30.382：原来打的是 {@code /v3/get_my_info}，那个端点现在稳定回 {@code 20006}（跟签名无关，
     * 换了秒级 clienttime、补了 dfid/mid/kg-* 头、换了 Content-Type 都一样），所以改成打
     * {@code /v7/get_all_list} —— 它是「我的歌单」那条真在用的接口：签名过了会回 1 并带列表，
     * 签名挂了回 20006、token 不对回 20017。验账号就靠它，顺手把歌单数报出来。
     */
    public static void me(final MediaClient.Cb cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                List<MediaClient.Item> out = new ArrayList<>();
                String err = null;
                if (!logged()) {
                    err = "还没填酷狗 Cookie（设置 → 酷狗音乐账号）";
                } else {
                    try {
                        JSONObject body = new JSONObject();
                        body.put("userid", Long.parseLong(USERID));
                        body.put("token", TOKEN);
                        body.put("total_ver", 979);
                        body.put("type", 2);
                        body.put("page", 1);
                        body.put("pagesize", 50);
                        TreeMap<String, String> ps = new TreeMap<>();
                        ps.put("plat", "1");
                        ps.put("userid", USERID);
                        ps.put("token", TOKEN);
                        String resp = call("/v7/get_all_list", "cloudlist.service.kugou.com", ps, body.toString());
                        JSONObject o = new JSONObject(resp);
                        int code = o.optInt("error_code", 0);
                        int st = o.optInt("status", 0);
                        JSONObject data = o.optJSONObject("data");
                        if (st != 1 && code != 0 && code != 20017) {
                            err = "酷狗账号没认出来（" + (code != 0 ? code : st) + "）";
                        } else if (code == 20017) {
                            err = "token 过期了（20017），重新扫一次码";
                        } else {
                            JSONArray arr = data == null ? null : data.optJSONArray("info");
                            if (arr == null && data != null) arr = data.optJSONArray("lists");
                            int n = arr == null ? 0 : arr.length();
                            long total = data == null ? n : data.optLong("total_ver", n);
                            String nick = "";
                            if (arr != null && arr.length() > 0) {
                                JSONObject f = arr.optJSONObject(0);
                                if (f != null) nick = first(f, "nickname", "username", "create_user_name");
                            }
                            MediaClient.Item it = new MediaClient.Item();
                            it.kind = MediaClient.MUSIC;
                            it.id = "kg:me";
                            it.title = nick.isEmpty() ? ("酷狗账号 " + USERID) : nick;
                            it.sub = "userid " + USERID + " · 歌单 " + n + " 个"
                                    + (total > n ? "（total_ver " + total + "）" : "") + " · 已登录";
                            out.add(it);
                        }
                    } catch (Throwable t) {
                        err = "酷狗个人接口失败：" + shortErr(t);
                    }
                }
                post(out, err, cb);
            }
        });
    }

    /** 我的歌单：/v7/get_all_list。返回的 Item.id 形如 "pl:<global_collection_id>"。 */
    public static void playlists(final MediaClient.Cb cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                List<MediaClient.Item> out = new ArrayList<>();
                String err = null;
                if (!logged()) {
                    err = "还没填酷狗 Cookie（设置 → 酷狗音乐账号）";
                } else {
                    try {
                        JSONObject body = new JSONObject();
                        body.put("userid", Long.parseLong(USERID));
                        body.put("token", TOKEN);
                        body.put("total_ver", 979);
                        body.put("type", 2);
                        body.put("page", 1);
                        body.put("pagesize", 50);
                        TreeMap<String, String> ps = new TreeMap<>();
                        ps.put("plat", "1");
                        ps.put("userid", USERID);
                        ps.put("token", TOKEN);
                        String resp = call("/v7/get_all_list", "cloudlist.service.kugou.com", ps, body.toString());
                        JSONObject o = new JSONObject(resp);
                        JSONObject data = o.optJSONObject("data");
                        JSONArray arr = data == null ? null : data.optJSONArray("info");
                        if (arr == null && data != null) arr = data.optJSONArray("lists");
                        int code = o.optInt("error_code", o.optInt("status", 0));
                        if (arr == null || arr.length() == 0) {
                            err = "拿到 0 个歌单（" + code + "）";
                        } else {
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject s = arr.optJSONObject(i);
                                if (s == null) continue;
                                String gid = first(s, "global_collection_id", "global_collect_id", "gid", "collection_id");
                                String name = first(s, "listname", "list_name", "name", "specialname");
                                if (gid.isEmpty() || name.isEmpty()) continue;
                                MediaClient.Item it = new MediaClient.Item();
                                it.kind = MediaClient.MUSIC;
                                it.id = "pl:" + gid;
                                it.title = name;
                                int cnt = s.optInt("songcount", s.optInt("song_count", s.optInt("count", 0)));
                                String who = first(s, "nickname", "username", "create_user_name");
                                it.sub = (who.isEmpty() ? "我的歌单" : who) + (cnt > 0 ? " · " + cnt + " 首" : "");
                                it.extra = cnt > 0 ? cnt + " 首" : "";
                                String pic = first(s, "pic", "imgurl", "cover", "sizable_cover");
                                if (!pic.isEmpty()) {
                                    pic = pic.replace("{size}", "240");
                                    if (pic.startsWith("http://")) pic = "https://" + pic.substring(7);
                                }
                                it.cover = pic;
                                out.add(it);
                            }
                            if (out.isEmpty()) err = "歌单列表里没解析到歌单";
                        }
                    } catch (Throwable t) {
                        err = "拿歌单失败：" + shortErr(t);
                    }
                }
                post(out, err, cb);
            }
        });
    }

    /** 歌单里的歌：/pubsongs/v2/get_other_list_file_nofilt。Item.id 就是 hash，能直接喂 MediaClient.songUrl。 */
    public static void playlistSongs(final String gid, final MediaClient.Cb cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                List<MediaClient.Item> out = new ArrayList<>();
                String err = null;
                if (!logged()) {
                    err = "还没填酷狗 Cookie（设置 → 酷狗音乐账号）";
                } else {
                    try {
                        TreeMap<String, String> ps = new TreeMap<>();
                        ps.put("area_code", "1");
                        ps.put("begin_idx", "0");
                        ps.put("plat", "1");
                        ps.put("type", "1");
                        ps.put("mode", "1");
                        ps.put("personal_switch", "1");
                        ps.put("extend_fields", "abtags,hot_cmt,popularization");
                        ps.put("pagesize", "100");
                        ps.put("global_collection_id", gid);
                        String resp = call("/pubsongs/v2/get_other_list_file_nofilt", null, ps, "");
                        JSONObject o = new JSONObject(resp);
                        JSONObject data = o.optJSONObject("data");
                        JSONArray arr = null;
                        if (data != null) {
                            arr = data.optJSONArray("info");
                            if (arr == null) arr = data.optJSONArray("songs");
                            if (arr == null) {
                                JSONObject wrap = data.optJSONObject("songs");
                                if (wrap != null) arr = wrap.optJSONArray("list");
                            }
                        }
                        if (arr == null || arr.length() == 0) {
                            err = "歌单里没拿到歌（" + o.optInt("error_code", 0) + "）";
                        } else {
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject s = arr.optJSONObject(i);
                                if (s == null) continue;
                                String hash = first(s, "hash", "FileHash");
                                if (hash.isEmpty()) continue;
                                MediaClient.Item it = new MediaClient.Item();
                                it.kind = MediaClient.MUSIC;
                                it.id = hash;
                                String fn = first(s, "filename", "FileName", "songname");
                                String song = first(s, "songname", "SongName", "audio_name");
                                String singer = first(s, "singername", "SingerName", "author_name");
                                if (song.isEmpty() && fn.contains(" - ")) {
                                    int cut = fn.indexOf(" - ");
                                    singer = fn.substring(0, cut);
                                    song = fn.substring(cut + 3);
                                }
                                if (song.isEmpty()) song = fn;
                                if (song.isEmpty()) continue;
                                it.title = song;
                                String album = first(s, "album_name", "AlbumName");
                                it.sub = singer + (album.isEmpty() ? "" : " · " + album);
                                long dur = s.optLong("duration", s.optLong("Duration", 0));
                                if (dur > 10000) dur = dur / 1000;
                                String len = dur > 0 ? (dur / 60) + ":" + (dur % 60 < 10 ? "0" : "") + (dur % 60) : "";
                                int pay = s.optInt("pay_type", s.optInt("PayType", 0));
                                it.extra = (pay == 3 ? "VIP · " : "") + len;
                                it.cover = "";
                                out.add(it);
                            }
                            if (out.isEmpty()) err = "歌单里没解析到歌";
                        }
                    } catch (Throwable t) {
                        err = "拿歌单歌曲失败：" + shortErr(t);
                    }
                }
                post(out, err, cb);
            }
        });
    }

    // ---------------------------------------------------------------- 内部

    /** 走 gateway：自动补默认参数、算 signature、POST 带 JSON 体。 */
    private static String call(String path, String router, TreeMap<String, String> params, String body) throws Exception {
        // clienttime 必须是秒：跑毫秒网关直接判签（error_code 20006）
        long sec = System.currentTimeMillis() / 1000;
        TreeMap<String, String> p = new TreeMap<>();
        if (params != null) p.putAll(params);
        p.put("dfid", DFID);
        p.put("mid", MID);
        p.put("uuid", UUID);
        p.put("appid", APPID);
        p.put("clientver", CLIENTVER);
        p.put("clienttime", String.valueOf(sec));
        StringBuilder sb = new StringBuilder();
        for (String k : p.keySet()) sb.append(k).append('=').append(p.get(k));
        String data = body == null ? "" : body;
        p.put("signature", md5(SALT + sb + data + SALT));

        StringBuilder q = new StringBuilder();
        for (String k : p.keySet()) {
            if (q.length() > 0) q.append('&');
            q.append(enc(k)).append('=').append(enc(p.get(k)));
        }
        String url = "https://gateway.kugou.com" + path + "?" + q;
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(Proxy.NO_PROXY);
        c.setConnectTimeout(8000);
        c.setReadTimeout(12000);
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        c.setRequestProperty("dfid", DFID);
        c.setRequestProperty("mid", MID);
        c.setRequestProperty("clienttime", String.valueOf(sec));
        c.setRequestProperty("kg-rc", "1");
        c.setRequestProperty("kg-thash", "5d816a0");
        c.setRequestProperty("kg-rec", "1");
        c.setRequestProperty("kg-rf", "B9EDA08A64250DEFFBCADDEE00F8F25F");
        if (router != null) c.setRequestProperty("x-router", router);
        String ck = cookieHeader();
        if (ck != null) c.setRequestProperty("Cookie", ck);
        if (!data.isEmpty()) {
            c.setRequestMethod("POST");
            c.setDoOutput(true);
            c.setRequestProperty("Content-Type", "application/json");
            byte[] b = data.getBytes("UTF-8");
            c.setFixedLengthStreamingMode(b.length);
            OutputStream os = c.getOutputStream();
            os.write(b);
            os.flush();
            os.close();
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String resp = in == null ? "" : read(in);
        c.disconnect();
        if (code >= 400) throw new Exception("HTTP " + code);
        return resp;
    }

    /** 裸 RSA：公钥加密，输入左补零到 128 字节，输出 hex。 */
    private static String rsaRaw(String plain) throws Exception {
        byte[] der = Base64.getDecoder().decode(PUB_KEY);
        RSAPublicKey key = (RSAPublicKey) KeyFactory.getInstance("RSA")
                .generatePublic(new X509EncodedKeySpec(der));
        byte[] msg = plain.getBytes("UTF-8");
        byte[] block = new byte[128];
        if (msg.length > 128) throw new Exception("RSA 输入过长");
        System.arraycopy(msg, 0, block, 128 - msg.length, msg.length);
        BigInteger m = new BigInteger(1, block);
        BigInteger out = m.modPow(key.getPublicExponent(), key.getModulus());
        String hex = out.toString(16);
        while (hex.length() < 256) hex = "0" + hex;
        return hex;
    }

    private static void post(final List<MediaClient.Item> d, final String err, final MediaClient.Cb cb) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                cb.onResult(d, err);
            }
        });
    }

    private static String first(JSONObject o, String... keys) {
        for (String k : keys) {
            String v = o.optString(k, "");
            if (v != null && !v.isEmpty() && !"null".equals(v)) return v;
        }
        return "";
    }

    private static String md5(String s) {
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(s.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format("%02x", b & 0xff));
            return sb.toString();
        } catch (Throwable t) {
            return Long.toHexString(s.hashCode());
        }
    }

    private static String enc(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8");
        } catch (Throwable t) {
            return s;
        }
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] b = new byte[8192];
        int n;
        while ((n = in.read(b)) > 0 && bo.size() < 800 * 1024) bo.write(b, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    private static String shortErr(Throwable t) {
        String m = t.getMessage();
        if (m == null) return t.getClass().getSimpleName();
        return m.length() > 60 ? m.substring(0, 60) : m;
    }
}
