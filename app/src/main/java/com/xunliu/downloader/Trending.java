package com.xunliu.downloader;

import android.os.Handler;
import android.os.Looper;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 「热门仓库」：跟 GitHub 手机版首页 Popular 是同一份东西——github.com/trending 今日榜。
 * 那个页面没有官方接口，所以这里直接抓 HTML 再解析；解析失败才退回搜索接口按星标取。
 */
public final class Trending {

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 跟手机版「探索 → 热门」同一个数据源：github.com/trending 的筛选参数。 */
    private static String url(String since, String language, String spoken) {
        StringBuilder sb = new StringBuilder("https://github.com/trending");
        if (language != null && !language.isEmpty()) {
            sb.append('/').append(language.replace(" ", "%20"));
        }
        sb.append("?since=").append(since == null || since.isEmpty() ? "daily" : since);
        if (spoken != null && !spoken.isEmpty()) sb.append("&spoken_language_code=").append(spoken);
        return sb.toString();
    }

    /** 2.30.49：热门榜内存缓存（8 分钟）。进页面先把缓存秒上屏，再静默联网同步，避免每次干等 12 秒。 */
    private static final java.util.Map<String, Object[]> CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long CACHE_TTL = 8 * 60 * 1000L;
    /** 最近一次真正取到官方榜的时间（毫秒），给界面显示「更新时间」。 */
    public static long lastSync = 0;

    private Trending() {
    }

    /** 空结果的黑名单：某个筛选组合刚查空，5 分钟内不再重复打接口。 */
    private static final java.util.Map<String, Long> EMPTY = new java.util.concurrent.ConcurrentHashMap<>();
    private static final long EMPTY_TTL = 5 * 60 * 1000L;

    /** 有新鲜缓存就返回（调用方负责上屏），过期返回 null。 */
    public static List<Repo> peek(String since, String language, String spoken) {
        String k = url(since, language, spoken);
        Object[] v = CACHE.get(k);
        if (v == null) return null;
        long t = (Long) v[0];
        if (System.currentTimeMillis() - t > CACHE_TTL) return null;
        @SuppressWarnings("unchecked")
        List<Repo> list = (List<Repo>) v[1];
        return list;
    }

    private static void remember(String page, List<Repo> list) {
        if (list == null || list.isEmpty()) return;
        CACHE.put(page, new Object[]{System.currentTimeMillis(), new ArrayList<>(list)});
        lastSync = System.currentTimeMillis();
    }

    public static void hot(final GithubClient.Callback<List<Repo>> cb) {
        hot(null, "daily", "", "", cb);
    }

    /**
     * @param since     daily / weekly / monthly（今天 / 本周 / 本月）
     * @param language  编程语言，如 java、kotlin；空 = 全部
     * @param spoken    交流语言，如 zh、en；空 = 全部
     */
    public static void hot(final android.content.Context ctx, final String since,
                           final String language, final String spoken,
                           final GithubClient.Callback<List<Repo>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                List<Repo> list = null;
                String err = null;
                final String page = url(since, language, spoken);
                // 刚查空过的组合直接返回，别把同一个空查询连打十几次（日志里就是这样刷屏的）
                Long bad = EMPTY.get(page);
                if (bad != null) {
                    if (System.currentTimeMillis() - bad < EMPTY_TTL) {
                        ok(cb, null, "这组筛选暂时没有新仓库，换一组试试");
                        return;
                    }
                    EMPTY.remove(page);
                }
                try {
                    list = parse(fetch(page, ctx));
                } catch (Exception e) {
                    err = e.getMessage();
                }
                if (list == null || list.isEmpty()) {
                    final String e2 = err;
                    // 兜底：官方搜索接口（手机版同样走 api.github.com），按语言 + 近期活跃筛
                    java.util.Calendar cal = java.util.Calendar.getInstance();
                    // 2.30.57：daily 从「后退 1 天」改成 3 天。只留昨天的话，
                    // 「pushed:>昨天 stars:>20」经常是 0 条（日志里连发 10 多次全是 0 条），
                    // 榜单就永远空着，用户看到的就是「加载不出来」。
                    cal.add(java.util.Calendar.DAY_OF_YEAR,
                            "weekly".equals(since) ? -7 : ("monthly".equals(since) ? -30 : -3));
                    String day = String.format(java.util.Locale.US, "%04d-%02d-%02d",
                            cal.get(java.util.Calendar.YEAR), cal.get(java.util.Calendar.MONTH) + 1,
                            cal.get(java.util.Calendar.DAY_OF_MONTH));
                    String q = "pushed:>" + day + " stars:>20";
                    if (language != null && !language.isEmpty()) q += " language:" + language;
                    GithubClient.search(q, new GithubClient.Callback<List<Repo>>() {
                        @Override
                        public void onResult(List<Repo> data, String error) {
                            if (data != null && !data.isEmpty()) {
                                remember(page, data);
                                ok(cb, data, null);
                            } else {
                                EMPTY.put(page, System.currentTimeMillis());
                                ok(cb, null, e2 == null ? error : e2);
                            }
                        }
                    });
                    return;
                }
                remember(page, list);
                ok(cb, list, null);
            }
        });
    }

    /** 依次试直达 + 三条镜像，谁先给 200 用谁。 */
    private static String fetch(String page, android.content.Context ctx) throws Exception {
        String last = "取不到 trending 页面";
        List<String> urls = new ArrayList<>(Mirrors.candidates(ctx, page, true));
        for (String u : urls) {
            HttpURLConnection c = null;
            try {
                c = (HttpURLConnection) new URL(u).openConnection();
                c.setConnectTimeout(7000);
                c.setReadTimeout(12000);
                c.setUseCaches(false);
                c.setInstanceFollowRedirects(true);
                c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 "
                        + "(KHTML, like Gecko) Chrome/120 Mobile Safari/537.36");
                c.setRequestProperty("Accept", "text/html");
                int code = c.getResponseCode();
                if (code != 200) {
                    last = "HTTP " + code;
                    continue;
                }
                InputStream in = c.getInputStream();
                ByteArrayOutputStream bos = new ByteArrayOutputStream();
                byte[] buf = new byte[8192];
                int r, total = 0;
                while ((r = in.read(buf)) > 0) {
                    bos.write(buf, 0, r);
                    total += r;
                    if (total > 3 * 1024 * 1024) break;      // 页面撑死几百 KB，防跑飞
                }
                in.close();
                String html = new String(bos.toByteArray(), "UTF-8");
                if (html.contains("Box-row")) {
                    if (ctx != null && u.startsWith("http") && !u.equals(page)) {
                        Mirrors.markGood(ctx, u);      // 记住这条最快线路，下次直接走
                    }
                    return html;
                }
                last = "页面结构不认识";
            } catch (Exception e) {
                last = e.getMessage();
            } finally {
                if (c != null) c.disconnect();
            }
        }
        throw new Exception(last);
    }

    /**
     * 解析 trending 的 HTML。结构（2024 之后）：每个仓库一个 <article class="Box-row">，
     * 里面 <h2><a href="/owner/repo">，紧跟 <p> 描述、语言、总星标与「stars today」。
     */
    private static List<Repo> parse(String html) {
        List<Repo> out = new ArrayList<>();
        Pattern art = Pattern.compile("<article[^>]*class=\"[^\"]*Box-row[^\"]*\"[^>]*>");
        Matcher m = art.matcher(html);
        List<Integer> starts = new ArrayList<>();
        while (m.find()) starts.add(m.start());
        for (int i = 0; i < starts.size(); i++) {
            int from = starts.get(i);
            int to = i + 1 < starts.size() ? starts.get(i + 1) : Math.min(html.length(), from + 4000);
            String block = html.substring(from, to);

            Matcher repoM = Pattern.compile("<h2[^>]*>\\s*<a[^>]*href=\"/([^\"/]+/[^\"/]+)\"")
                    .matcher(block);
            if (!repoM.find()) continue;
            Repo r = new Repo();
            r.fullName = repoM.group(1).trim();
            r.name = r.fullName.contains("/") ? r.fullName.substring(r.fullName.indexOf('/') + 1) : r.fullName;
            r.owner = r.fullName.contains("/") ? r.fullName.substring(0, r.fullName.indexOf('/')) : "";
            r.avatarUrl = "https://github.com/" + r.owner + ".png?size=128";

            Matcher descM = Pattern.compile("<p[^>]*class=\"[^\"]*col-9[^\"]*\"[^>]*>\\s*([^<]*)")
                    .matcher(block);
            if (descM.find()) r.desc = unescape(descM.group(1).trim());
            if (r.desc.isEmpty()) {
                Matcher d2 = Pattern.compile("<p[^>]*>\\s*([^<]{8,})").matcher(block);
                if (d2.find()) r.desc = unescape(d2.group(1).trim());
            }

            Matcher langM = Pattern.compile("itemprop=\"programmingLanguage\"[^>]*>\\s*([^<]+)").matcher(block);
            if (langM.find()) r.topics = langM.group(1).trim();

            Matcher starM = Pattern.compile("href=\"/[^\"]+/stargazers\"[^>]*>\\s*([\\d,\\.k]+)").matcher(block);
            if (starM.find()) r.stars = num(starM.group(1));

            Matcher todayM = Pattern.compile("([\\d,]+)\\s*stars?\\s*today").matcher(block);
            if (todayM.find()) r.todayStars = num(todayM.group(1));

            r.category = Classifier.detect(r);
            if (!r.fullName.isEmpty()) out.add(r);
        }
        return out;
    }

    private static String unescape(String t) {
        return t.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'");
    }

    private static int num(String s) {
        try {
            String t = s.replace(",", "").trim().toLowerCase();
            if (t.endsWith("k")) return (int) (Float.parseFloat(t.substring(0, t.length() - 1)) * 1000);
            if (t.endsWith("m")) return (int) (Float.parseFloat(t.substring(0, t.length() - 1)) * 1000000);
            return (int) Double.parseDouble(t);
        } catch (Exception e) {
            return 0;
        }
    }

    private static <T> void ok(final GithubClient.Callback<T> cb, final T data, final String err) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                cb.onResult(data, err);
            }
        });
    }
}
