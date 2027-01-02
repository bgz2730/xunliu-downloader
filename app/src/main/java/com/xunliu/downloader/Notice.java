package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.util.Base64;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Locale;

/**
 * 2.30.60：无服务器公告。
 * 2.30.428：有自己主机了 —— 公告源优先走 https://gitapp.dada.im/notice.json（本站直连，不经过 GitHub）。
 *
 * 拉取四层兜底：
 *   1. gitapp.dada.im/notice.json       —— 本站直连（改公告 = 传一份 notice.json 到根目录）
 *   2. raw.githubusercontent.com        —— 本站挂了时退（仓库根目录 notice.json）
 *   3. api.github.com/contents（base64） —— raw 也被墙时退
 *   4. 本地缓存                         —— 断网也能显示未过期的公告
 *
 * 反过来的约束：raw 有约 5 分钟 CDN 缓存，所以每次请求带 ?t=毫秒 破缓存键；
 * 拉取频率压到 6 小时一次，不会因为轮询把评论次数打满（raw 本来也不吃配额）。
 *
 * 公告格式见 tools/notice.sh 生成的那份 json。
 */
public final class Notice {

    /** 公告源仓库根路径。改文件名要同步改 tools/notice.sh。 */
    private static final String REPO = "bgz2730/xunliu-downloader";
    private static final String FILE = "notice.json";
    /** 2.30.428：自己的主机＋域名，公告优先从这里取，不经过 GitHub。 */
    private static final String OWN_URL = "https://gitapp.dada.im/notice.json";

    private static final String PREF = "notice";
    private static final String K_CACHE = "cache";
    private static final String K_AT = "at";
    private static final String K_FETCH = "fetch_at";
    private static final String K_FETCH_OWN = "fetch_own_at";
    private static final String K_FETCH_API = "fetch_api_at";
    private static final String K_PREFIX_READ = "read_";

    /**
     * 2.30.61 修：原来这条是 6 小时，导致「先启动 App（那时还没公告）→ 再投放 → 再进 App
     * 却因为没到间隔不请求」= 投放了收不到。raw 不吃 API 配额、单次才 500 多字节，
     * 所以降到 5 分钟；api.github.com 那条继续压 6 小时，免得匿名 60 次/小时被打满。
     */
    private static final long FETCH_GAP = 5 * 60 * 1000L;
    /**
     * 2.30.430：本站通道（gitapp.dada.im/notice.json）单独一套冷却 —— 自己主机 0.4 秒一回、
     * 不吃任何配额，压到 20 秒；投放器改完公告，App 在前台最多 20 秒就换过来。
     * GitHub raw / api 那条还是走 FETCH_GAP / API_GAP，不跟着打。
     */
    private static final long OWN_GAP = 20 * 1000L;
    /**
     * 2.30.65：6 小时 → 25 分钟。投放器删掉一条公告后，raw 若刚好被墙就只能走 api 通道，
     * 6 小时的冷却会让「删了但 App 还挂着」持续半天。25 分钟 = 每小时最多 2~3 次，离 60 次/小时很远。
     */
    private static final long API_GAP = 25 * 60 * 1000L;

    public static final String LEVEL_INFO = "info";
    public static final String LEVEL_WARN = "warn";
    public static final String LEVEL_URGENT = "urgent";

    /** 一条公告。字段少，够广播用。 */
    public static final class Item {
        public String id = "";
        public String title = "";
        public String body = "";
        public String level = LEVEL_INFO;
        public boolean once = true;
        public long startAt = 0;          // 0 = 立即生效
        public long endAt = 0;            // 0 = 永久
        public int minVc = 0;
        public int maxVc = 0;
        public String actionLabel = "";
        public String actionUrl = "";
        public long updatedAt = 0;        // 用于「同 id 改了正文要重弹」

        public boolean urgent() {
            return LEVEL_URGENT.equals(level);
        }

        public boolean hasAction() {
            return actionUrl != null && actionUrl.length() > 0;
        }

        /** 拼给弹窗用：标题 + 空行 + 正文（正文里的 \n 原样保留）。 */
        public String plain() {
            return title + "\n\n" + body;
        }
    }

    private Notice() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    // ============================ 拉取 ============================

    /**
     * 后台拉一次公告。raw 通道 5 分钟一次，api 备用 6 小时一次；
     * 成功写缓存，失败继续用缓存那份。after 在主线程回调（真拉了才回，没到间隔就不回）。
     */
    public static void refresh(final Context c, final Runnable after) {
        refreshInternal(c, after, false);
    }

    /** 忽略冷却立刻拉一次：用户点「检查更新」或公告条长按时用，也方便投放后马上验证。 */
    public static void refreshNow(final Context c, final Runnable after) {
        refreshInternal(c, after, true);
    }

    private static void refreshInternal(final Context c, final Runnable after, final boolean force) {
        final long now = System.currentTimeMillis();
        final long ownAt = sp(c).getLong(K_FETCH_OWN, 0);
        final long ghAt = sp(c).getLong(K_FETCH, 0);
        final boolean ownDue = force || now - ownAt >= OWN_GAP;
        final boolean ghDue = force || now - ghAt >= FETCH_GAP;
        if (!ownDue && !ghDue) {
            // 两道都还在冷却：直接不回调，界面用缓存那份（调用方自己已经画过一次）
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                String raw = null;
                String err = null;
                // 2.30.428：先走自己的主机（本站）；2.30.430：本站单独 20 秒冷却
                if (ownDue) {
                    try {
                        raw = fetchOwn(now);
                    } catch (Exception e) {
                        err = e.toString();
                    }
                    long t = System.currentTimeMillis();
                    sp(c).edit().putLong(K_FETCH_OWN, t).apply();
                    if (raw != null) sp(c).edit().putLong(K_FETCH, t).apply();   // 本站成了，GitHub 的冷却也顺延
                }
                if (raw == null && ghDue) {
                    // 本站挂了才退 GitHub raw / api，这条仍按 5 分钟 / 25 分钟节流
                    try {
                        raw = fetchRaw(now);
                    } catch (Exception e) {
                        if (err == null) err = e.toString();
                    }
                    if (raw == null) {
                        long apiAt = sp(c).getLong(K_FETCH_API, 0);
                        if (force || System.currentTimeMillis() - apiAt > API_GAP) {
                            try {
                                raw = fetchApi();
                            } catch (Exception e) {
                                if (err == null) err = e.toString();
                            }
                            sp(c).edit().putLong(K_FETCH_API, System.currentTimeMillis()).apply();
                        }
                    }
                    sp(c).edit().putLong(K_FETCH, System.currentTimeMillis()).apply();
                }
                long done = System.currentTimeMillis();
                if (raw != null) {
                    // 只存「是合法 JSON」的响应，避免把 404 页面塞进缓存
                    try {
                        // 2.30.65：以线上为准。投放器删掉的公告，这里连它的「已读」标记一起清掉，
                        // 免得之后同 id 的公告重新投放时莫名被当成「看过一次就不再出现」。
                        new JSONObject(raw);
                        android.content.SharedPreferences.Editor ed = sp(c).edit()
                                .putString(K_CACHE, raw)
                                .putLong(K_AT, done)
                                .putLong(K_FETCH, done);
                        java.util.Set<String> live = idsOf(raw);
                        java.util.Map<String, ?> all = sp(c).getAll();
                        for (String k : all.keySet()) {
                            if (k != null && k.startsWith(K_PREFIX_READ) && !live.contains(k.substring(K_PREFIX_READ.length()))) {
                                ed.remove(k);
                            }
                        }
                        ed.apply();
                    } catch (Exception e) {
                        sp(c).edit().putLong(K_FETCH, done).apply();
                    }
                } else if (ghDue) {
                    // 失败也推进一步，别在断网时每次进首页都重试一遍
                    sp(c).edit().putLong(K_FETCH, done).apply();
                }
                mainPost(after);
            }
        }).start();
    }

    private static void mainPost(final Runnable r) {
        if (r == null) return;
        new android.os.Handler(android.os.Looper.getMainLooper()).post(r);
    }

    /** 2.30.428：本站公告源 https://gitapp.dada.im/notice.json，带 ?t= 破缓存。 */
    private static String fetchOwn(long now) throws Exception {
        String url = OWN_URL + "?t=" + now;
        HttpURLConnection cn = (HttpURLConnection) new URL(url).openConnection();
        cn.setConnectTimeout(6000);
        cn.setReadTimeout(8000);
        cn.setRequestProperty("User-Agent", "Git.App/" + AppConfig.VERSION_NAME);
        cn.setRequestProperty("Accept", "application/json");
        try {
            int code = cn.getResponseCode();
            if (code != 200) return null;
            return read(cn.getInputStream());
        } finally {
            cn.disconnect();
        }
    }

    private static String fetchRaw(long now) throws Exception {
        String url = "https://raw.githubusercontent.com/" + REPO + "/main/" + FILE
                + "?t=" + now;
        HttpURLConnection cn = (HttpURLConnection) new URL(url).openConnection();
        cn.setConnectTimeout(6000);
        cn.setReadTimeout(8000);
        // GitHub 对空 UA 直接 403
        cn.setRequestProperty("User-Agent", "Git.App/" + AppConfig.VERSION_NAME);
        cn.setRequestProperty("Accept", "application/json");
        try {
            int code = cn.getResponseCode();
            if (code != 200) return null;
            return read(cn.getInputStream());
        } finally {
            cn.disconnect();
        }
    }

    /** raw 挂了时的退路：contents 接口返回 base64，解出来就是同一份文件。 */
    private static String fetchApi() throws Exception {
        String url = "https://api.github.com/repos/" + REPO + "/contents/" + FILE;
        HttpURLConnection cn = (HttpURLConnection) new URL(url).openConnection();
        cn.setConnectTimeout(6000);
        cn.setReadTimeout(8000);
        cn.setRequestProperty("User-Agent", "Git.App/" + AppConfig.VERSION_NAME);
        cn.setRequestProperty("Accept", "application/vnd.github+json");
        try {
            int code = cn.getResponseCode();
            if (code != 200) return null;
            JSONObject o = new JSONObject(read(cn.getInputStream()));
            String b64 = o.optString("content", "").replaceAll("\\s", "");
            if (b64.isEmpty()) return null;
            return new String(Base64.decode(b64, Base64.DEFAULT), "UTF-8");
        } finally {
            cn.disconnect();
        }
    }

    private static String read(InputStream in) throws Exception {
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        return new String(bo.toByteArray(), "UTF-8");
    }

    /** 线上这份 json 里还活着的 id 集合。 */
    private static java.util.Set<String> idsOf(String raw) {
        java.util.Set<String> out = new java.util.HashSet<String>();
        try {
            org.json.JSONArray arr = new org.json.JSONObject(raw).optJSONArray("items");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                String id = o.optString("id", "");
                if (!id.isEmpty()) out.add(id);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    // ============================ 取用 ============================

    /**
     * 2.30.63：把此刻该显示的全部公告列出来（首页横幅轮播用）。
     * 过滤口径和旧 pick 一致：时间窗、版本区间都得过，once 的且点过「知道了」的跳过，
     * urgent 不按已读过滤。
     * 排序：urgent 全排在最前，同级别里更新时间新的在前。
     */
    public static java.util.List<Item> pickAll(Context c) {
        java.util.List<Item> out = new java.util.ArrayList<Item>();
        String raw = sp(c).getString(K_CACHE, null);
        if (raw == null || raw.isEmpty()) return out;
        final long now = System.currentTimeMillis();
        final int vc = AppConfig.VERSION_CODE;
        try {
            JSONObject root = new JSONObject(raw);
            org.json.JSONArray arr = root.optJSONArray("items");
            if (arr == null) return out;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Item it = parse(o);
                if (it.id.isEmpty() || it.title.isEmpty()) continue;
                if (it.startAt > 0 && now < it.startAt) continue;
                if (it.endAt > 0 && now > it.endAt) continue;
                if (it.minVc > 0 && vc < it.minVc) continue;
                if (it.maxVc > 0 && vc > it.maxVc) continue;
                if (it.once && !it.urgent() && read(c, it)) continue;
                out.add(it);
            }
        } catch (Exception e) {
            return out;
        }
        java.util.Collections.sort(out, new java.util.Comparator<Item>() {
            @Override
            public int compare(Item a, Item b) {
                if (a.urgent() != b.urgent()) return a.urgent() ? -1 : 1;
                if (a.updatedAt == b.updatedAt) return 0;
                return a.updatedAt > b.updatedAt ? -1 : 1;
            }
        });
        return out;
    }

    /** 从缓存里挑出「此刻该显示的那一条」（优先级最高的）。没有就返回 null。 */
    public static Item pick(Context c) {
        java.util.List<Item> l = pickAll(c);
        return l.isEmpty() ? null : l.get(0);
    }

    private static Item parse(JSONObject o) {
        Item it = new Item();
        it.id = o.optString("id", "");
        it.title = o.optString("title", "");
        it.body = o.optString("body", "");
        it.level = normLevel(o.optString("level", LEVEL_INFO));
        it.once = o.optBoolean("once", true);
        it.startAt = ms(o.optString("startAt", ""));
        it.endAt = ms(o.optString("endAt", ""));
        it.minVc = o.optInt("minVc", 0);
        it.maxVc = o.optInt("maxVc", 0);
        it.updatedAt = o.optLong("updatedAt", 0);
        JSONObject act = o.optJSONObject("action");
        if (act != null) {
            it.actionLabel = act.optString("label", "");
            it.actionUrl = act.optString("url", "");
        }
        return it;
    }

    private static String normLevel(String s) {
        String low = s == null ? "" : s.toLowerCase(Locale.US);
        if (low.contains("urgent") || low.contains("紧急") || low.contains("停服")) return LEVEL_URGENT;
        if (low.contains("warn") || low.contains("warning") || low.contains("警告")) return LEVEL_WARN;
        return LEVEL_INFO;
    }

    /** ISO 时间、yyyy-MM-dd、yyyy-MM-dd HH:mm 都认；解析不了返回 0（= 不限制）。 */
    private static long ms(String s) {
        if (s == null || s.trim().isEmpty()) return 0;
        String t = s.trim().replace('T', ' ').replaceAll("Z$", "");
        // 长 pattern 在前：先试秒级，再试分钟级，最后只到日
        String[] pats = {"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd",
                "yyyy/MM/dd HH:mm:ss", "yyyy/MM/dd HH:mm", "yyyy/MM/dd"};
        for (String p : pats) {
            if (t.length() > p.length()) continue;
            try {
                java.text.SimpleDateFormat f = new java.text.SimpleDateFormat(p, Locale.US);
                f.setLenient(false);
                java.util.Date d = f.parse(t);
                if (d != null) return d.getTime();
            } catch (Exception ignored) {
            }
        }
        return 0;
    }

    /** 这条是否已被点过「知道了」。urgent 不按已读过滤，但这个查询对外可用。 */
    public static boolean read(Context c, Item it) {
        return sp(c).getBoolean(K_PREFIX_READ + it.id, false);
    }

    /** 标已读：按 id 记，一条公告一个键，不会互相覆盖。 */
    public static void markRead(Context c, Item it) {
        if (c == null || it == null || it.id.isEmpty()) return;
        sp(c).edit().putBoolean(K_PREFIX_READ + it.id, true).apply();
    }

    /** 缓存里最近一次成功拉取的时间（毫秒），0 = 从没成功过。给设置页/关于页显示用。 */
    public static long lastAt(Context c) {
        return sp(c).getLong(K_AT, 0);
    }
}
