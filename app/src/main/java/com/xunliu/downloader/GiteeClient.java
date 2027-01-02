package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Gitee 资源：搜索 + 版本列表。
 * <p>
 * 两个和 GitHub 不一样的地方，先说清楚：
 * <ul>
 *   <li><b>搜索必须带令牌</b>。Gitee 的 {@code /api/v5/search/repositories} 匿名调用只回一个空数组
 *       （HTTP 200 + []，看起来像"没结果"，其实是被限了），所以 App 里必须先填一个私人令牌。
 *       令牌只需要 projects 读权限，用户在 gitee.com → 设置 → 私人令牌 自助生成，免费。</li>
 *   <li><b>releases 可以匿名读</b>，但很多仓库只打 tag 不发 release，所以空的时候退化到 tags，
 *       把 tag 当成版本，附一个源码 zip 链接（Gitee 的 archive 地址）。</li>
 * </ul>
 * 结果里每一条都带 {@code source = Repo.GE}，跟 GitHub 的结果在 UI 上永远分开。
 */
public final class GiteeClient {

    private static final String API = "https://gitee.com/api/v5";
    private static final String SP = "xl_gitee";
    private static final String KEY_TOKEN = "token";

    /**
     * 内置令牌：发布出去就在包里，用户首次使用不用再绑定。
     * 它只用来下 zipball（Gitee 的源码归档要凭证）和兜底 v5；搜索走的是公开接口，用不上它。
     * 用户自己在设置里填了的话优先用用户的。
     */
    static final String DEFAULT_TOKEN = "be8ed4b70b9bb60d0ef5c8f229f4c691";
    private static final String UA = "XunliuDownloader/2.23.0 (Android)";

    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);

    /** 所有回调都从后台线程来，必须回到主线程再交给 UI —— 否则就是那条 view hierarchy 报错。 */
    private static final android.os.Handler MAIN =
            new android.os.Handler(android.os.Looper.getMainLooper());

    static <T> void deliver(final GithubClient.Callback<T> cb, final T data, final String error) {
        if (cb == null) return;
        Runnable r = new Runnable() {
            @Override
            public void run() {
                cb.onResult(data, error);
            }
        };
        if (android.os.Looper.myLooper() == android.os.Looper.getMainLooper()) {
            r.run();
        } else {
            MAIN.post(r);
        }
    }

    private GiteeClient() {
    }

    // ------------------------------------------------------------------ 令牌

    private static SharedPreferences sp(Context c) {
        if (c == null) return null;
        return c.getApplicationContext().getSharedPreferences(SP, Context.MODE_PRIVATE);
    }

    public static String token(Context c) {
        try {
            SharedPreferences p = sp(c);
            if (p == null) return "";
            String t = p.getString(KEY_TOKEN, "");
            if (t != null && t.trim().length() >= 8) return t.trim();
            return DEFAULT_TOKEN;
        } catch (Throwable t) {
            return "";
        }
    }

    public static boolean hasToken(Context c) {
        return token(c).length() >= 8;
    }

    /** 用户自己填过令牌没有（false = 用的内置那个）。 */
    public static boolean hasOwnToken(Context c) {
        try {
            SharedPreferences p = sp(c);
            if (p == null) return false;
            String t = p.getString(KEY_TOKEN, "");
            return t != null && t.trim().length() >= 8;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void saveToken(Context c, String t) {
        SharedPreferences p = sp(c);
        if (p == null) return;
        p.edit().putString(KEY_TOKEN, t == null ? "" : t.trim()).apply();
    }

    public static void clearToken(Context c) {
        SharedPreferences p = sp(c);
        if (p != null) p.edit().remove(KEY_TOKEN).apply();
    }

    // ------------------------------------------------------------------ 搜索

    /**
     * Gitee 官方搜索前端（so.gitee.com）用的公开检索接口。
     * <p>
     * 为什么要走这个而不是 {@code /api/v5/search/repositories}：v5 那个搜索接口对匿名和普通私人令牌
     * 一律只回一个空数组（HTTP 200 + []，看着像"没结果"），拿它做搜索等于永远搜不到东西。
     * so.gitee.com 这个是 Gitee 自己在用的搜索，公开、免令牌、支持 from/size 分页，实测关键词
     * dshgo 有 40 条命中、vue 有 200+。
     */
    private static final String SEARCH_URL =
            "https://so.gitee.com/v1/search/widget/wong1slagnlmzwvsu5ya";

    public static void search(final String keyword, final String flowId,
                              final GithubClient.Callback<List<Repo>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                final String q = keyword == null ? "" : keyword.trim();
                if (q.isEmpty()) {
                    deliver(cb, new ArrayList<Repo>(), null);
                    return;
                }
                try {
                    String url = SEARCH_URL + "?q="
                            + URLEncoder.encode(q, "UTF-8").replace("+", "%20")
                            + "&from=0&size=60";
                    List<Repo> list = parseHits(get(url));
                    // 连一条都没有、而用户配了令牌：再拿 v5 搜一次（私有仓库只有 v5 看得到）
                    if (list.isEmpty() && hasToken(GithubApi.AppHolder.ctx())) {
                        try {
                            list = v5Search(q);
                        } catch (Throwable ignored) {
                        }
                    }
                    sortHits(list, q);
                    com.xunliu.downloader.log.Logx.i(com.xunliu.downloader.log.Logx.NET,
                            "gitee.search", "Gitee 搜索 " + q + " → " + list.size() + " 条");
                    deliver(cb, list, null);
                } catch (Throwable t) {
                    deliver(cb, null, "Gitee 搜索失败：" + t.getMessage());
                }
            }
        });
    }

    /** so.gitee.com 的返回：hits.hits[].fields，每个字段都是数组。 */
    private static List<Repo> parseHits(String body) throws Exception {
        List<Repo> list = new ArrayList<>();
        JSONObject root = new JSONObject(body);
        JSONObject hits = root.optJSONObject("hits");
        JSONArray arr = hits == null ? null : hits.optJSONArray("hits");
        if (arr == null) return list;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject h = arr.optJSONObject(i);
            if (h == null) continue;
            JSONObject f = h.optJSONObject("fields");
            if (f == null) continue;
            String page = one(f, "url");
            if (TextUtils.isEmpty(page)) continue;
            String full = page.startsWith("https://gitee.com/")
                    ? page.substring("https://gitee.com/".length()) : page;
            if (full.endsWith("/")) full = full.substring(0, full.length() - 1);
            int cut = full.indexOf('/');
            if (cut <= 0 || cut + 1 >= full.length()) continue;
            Repo r = new Repo();
            r.source = Repo.GE;
            r.fullName = full;
            r.owner = full.substring(0, cut);
            r.name = one(f, "path");
            if (TextUtils.isEmpty(r.name)) r.name = full.substring(cut + 1);
            r.desc = one(f, "description");
            r.stars = (int) num(f, "count.star");
            r.forks = (int) num(f, "count.fork");
            r.avatarUrl = "https://gitee.com/" + r.owner + ".png?size=128";
            // 语言列表塞进 topics：商店卡的 AI 分类与作者页关键词匹配都吃这个字段
            r.topics = join(f.optJSONArray("langs"));
            r.relScore = h.optDouble("_score", 0);
            r.category = Classifier.detect(r);
            list.add(r);
        }
        return list;
    }

    /** v5 搜索（只在 so.gitee.com 一条都没搜到、且有令牌时兜底，私有仓库靠它）。 */
    private static List<Repo> v5Search(String q) throws Exception {
        String tk = token(GithubApi.AppHolder.ctx());
        String url = API + "/search/repositories?q=" + URLEncoder.encode(q, "UTF-8")
                + "&per_page=50&page=1&access_token=" + URLEncoder.encode(tk, "UTF-8");
        JSONArray items = new JSONArray(get(url));
        List<Repo> list = new ArrayList<>();
        for (int i = 0; i < items.length(); i++) {
            JSONObject it = items.optJSONObject(i);
            if (it == null) continue;
            Repo r = new Repo();
            r.source = Repo.GE;
            r.fullName = Js.str(it, "full_name");
            r.name = Js.str(it, "name");
            JSONObject owner = it.optJSONObject("owner");
            r.owner = owner == null ? "" : Js.str(owner, "login");
            r.avatarUrl = owner == null ? "" : Js.str(owner, "avatar_url");
            r.desc = Js.str(it, "description");
            r.stars = it.optInt("stargazers_count");
            r.forks = it.optInt("forks_count");
            r.topics = "";
            r.category = Classifier.detect(r);
            if (!TextUtils.isEmpty(r.fullName)) list.add(r);
        }
        return list;
    }

    /**
     * 结果精排：先按「名字/描述有多像这个关键词」，同档再按检索接口自带的相关度分，最后看星标。
     * <p>
     * 两个口径上的处理，都是为了「搜得更精确」：
     * <ul>
     *   <li>关键词去分隔符再比一次：搜 {@code dshgo} 也要命中 {@code dsh-go}、{@code DSH_go}，
     *       这类项目命名习惯用连字符/下划线，纯 substring 会漏。</li>
     *   <li>多个词（空格分开）要求**全部命中**（名字、全名、描述任一字段里都行），
     *       接口本身是模糊 OR，不筛的话「只沾一个词」的大仓库会把结果顶满；
     *       但筛完如果一条都不剩，就退回未筛的结果，别让用户看到空列表。</li>
     * </ul>
     */
    private static void sortHits(List<Repo> list, String kw) {
        final String k = kw == null ? "" : kw.trim().toLowerCase(Locale.US);
        if (!k.isEmpty()) {
            String[] words = k.split("\\s+");
            if (words.length > 1) {
                List<Repo> keep = new ArrayList<>();
                for (Repo r : list) {
                    boolean all = true;
                    for (String w : words) {
                        if (w.isEmpty()) continue;
                        if (!like(r, w)) {
                            all = false;
                            break;
                        }
                    }
                    if (all) keep.add(r);
                }
                if (!keep.isEmpty()) {
                    list.clear();
                    list.addAll(keep);
                }
            }
        }
        Collections.sort(list, new Comparator<Repo>() {
            @Override
            public int compare(Repo a, Repo b) {
                int sa = hit(a, k), sb = hit(b, k);
                if (sa != sb) return sb - sa;
                if (a.relScore != b.relScore) return a.relScore > b.relScore ? -1 : 1;
                return b.stars - a.stars;
            }
        });
    }

    /** 去分隔符：dsh-go / DSH_go / dsh.go 都归一成 dshgo，空格保留当分词边界。 */
    private static String squash(String s) {
        if (s == null) return "";
        String t = s.toLowerCase(Locale.US);
        StringBuilder sb = new StringBuilder(t.length());
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '-' || c == '_' || c == '.' || c == '/' || c == ' ' || c == '\t') continue;
            sb.append(c);
        }
        return sb.toString();
    }

    /** 关键词是否出现在名字 / 全名 / 描述里（原样或去分隔符后）。 */
    private static boolean like(Repo r, String w) {
        String ww = w.toLowerCase(Locale.US);
        String sw = squash(ww);
        String[] hay = {r.name, r.fullName, r.desc, r.topics};
        for (String h : hay) {
            if (h == null || h.isEmpty()) continue;
            String lh = h.toLowerCase(Locale.US);
            if (lh.contains(ww)) return true;
            if (sw.length() > 0 && squash(lh).contains(sw)) return true;
        }
        return false;
    }

    private static int hit(Repo r, String k) {
        if (k.length() == 0) return 0;
        String name = r.name == null ? "" : r.name.toLowerCase(Locale.US);
        String sn = squash(name), sk = squash(k);
        if (name.equals(k) || (sk.length() > 0 && sn.equals(sk))) return 4;
        if (name.startsWith(k) || (sk.length() > 0 && sn.startsWith(sk))) return 3;
        if (like(r, k)) return 2;
        return 0;
    }

    // ------------------------------------------------------------------ 作者

    /** Gitee 用户资料（匿名可读）。 */
    public static void user(final String login, final GithubClient.Callback<Owner> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject o = new JSONObject(get(API + "/users/"
                            + URLEncoder.encode(login, "UTF-8") + tokenQuery()));
                    Owner w = new Owner();
                    w.login = Js.str(o, "login");
                    w.name = Js.str(o, "name");
                    w.avatarUrl = Js.str(o, "avatar_url");
                    w.bio = Js.str(o, "bio");
                    w.blog = Js.str(o, "blog");
                    w.followers = o.optInt("followers");
                    w.following = o.optInt("following");
                    w.repos = o.optInt("public_repos");
                    String created = Js.str(o, "created_at");
                    w.created = created.length() >= 10 ? created.substring(0, 10) : created;
                    deliver(cb, w, null);
                } catch (Throwable t) {
                    String m = String.valueOf(t.getMessage());
                    deliver(cb, null, m.contains("404") ? "Gitee 上没有这位作者" : "取作者资料失败：" + m);
                }
            }
        });
    }

    /** 某位作者在 Gitee 的公开仓库（最多 3 页 / 150 个，按最近更新排）。 */
    public static void userRepos(final String login, final GithubClient.Callback<List<Repo>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                List<Repo> out = new ArrayList<>();
                try {
                    for (int page = 1; page <= 3; page++) {
                        String body = get(API + "/users/" + URLEncoder.encode(login, "UTF-8")
                                + "/repos?per_page=50&page=" + page + "&sort=updated"
                                + (hasToken(GithubApi.AppHolder.ctx())
                                ? ("&access_token=" + URLEncoder.encode(token(GithubApi.AppHolder.ctx()), "UTF-8"))
                                : ""));
                        JSONArray arr = new JSONArray(body);
                        if (arr.length() == 0) break;
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject it = arr.optJSONObject(i);
                            if (it == null) continue;
                            Repo r = new Repo();
                            r.source = Repo.GE;
                            r.fullName = Js.str(it, "full_name");
                            r.name = Js.str(it, "name");
                            JSONObject owner = it.optJSONObject("owner");
                            r.owner = owner == null ? "" : Js.str(owner, "login");
                            r.avatarUrl = "https://gitee.com/" + r.owner + ".png?size=128";
                            r.desc = Js.str(it, "description");
                            r.stars = it.optInt("stargazers_count");
                            r.forks = it.optInt("forks_count");
                            String lang = Js.str(it, "language");
                            r.topics = lang;
                            r.lang = lang;   // 2.30.462：作者页卡片统计行读 r.lang，原来只塞进 topics 没填语言
                            r.category = Classifier.detect(r);
                            if (!TextUtils.isEmpty(r.fullName)) out.add(r);
                        }
                        if (arr.length() < 50) break;
                    }
                    deliver(cb, out, null);
                } catch (Throwable t) {
                    deliver(cb, null, "取 Gitee 仓库失败：" + t.getMessage());
                }
            }
        });
    }

    private static String tokenQuery() {
        String tk = token(GithubApi.AppHolder.ctx());
        return tk.length() >= 8 ? ("?access_token=" + tk) : "";
    }

    private static String one(JSONObject fields, String key) {
        JSONArray a = fields.optJSONArray(key);
        if (a == null || a.length() == 0) return "";
        String v = a.optString(0);
        return v == null ? "" : v.trim();
    }

    private static long num(JSONObject fields, String key) {
        JSONArray a = fields.optJSONArray(key);
        if (a == null || a.length() == 0) return 0;
        return a.optLong(0);
    }

    private static String join(JSONArray a) {
        if (a == null) return "";
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < a.length(); i++) {
            String v = a.optString(i);
            if (v == null || v.isEmpty()) continue;
            if (sb.length() > 0) sb.append(", ");
            sb.append(v);
        }
        return sb.toString();
    }

    // ------------------------------------------------------------------ 版本列表

    public static void releases(final Repo repo, final GithubClient.Callback<List<Release>> cb) {
        final Context app = GithubApi.AppHolder.ctx();
        final String tk = token(app);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                String base = API + "/repos/" + repo.fullName;
                String auth = tk.length() >= 8 ? ("?access_token=" + tk) : ("");
                // 1) 先读正式发行版
                try {
                    String body = get(base + "/releases?per_page=20&page=1"
                            + (auth.length() > 0 ? ("&" + auth.substring(1)) : ""));
                    List<Release> list = parseReleases(body, repo);
                    if (!list.isEmpty()) {
                        deliver(cb, list, null);
                        return;
                    }
                } catch (Throwable ignored) {
                    // releases 不可用（有些仓库没开、或需要权限）：接着试 tags
                }
                // 2) 没有发行版 → 用 tag 当版本，附源码 zip
                try {
                    String body = get(base + "/tags?per_page=20&page=1"
                            + (auth.length() > 0 ? ("&" + auth.substring(1)) : ""));
                    List<Release> list = parseTags(body, repo);
                    deliver(cb, list, null);
                } catch (Throwable t) {
                    String m = String.valueOf(t.getMessage());
                    if (m.contains("404")) {
                        deliver(cb, new ArrayList<Release>(), null);   // 仓库没内容，按「无资源」处理
                    } else {
                        deliver(cb, null, "Gitee 取版本失败：" + m);
                    }
                }
            }
        });
    }

    private static List<Release> parseReleases(String body, Repo repo) throws Exception {
        List<Release> list = new ArrayList<>();
        JSONArray arr = new JSONArray(body);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            Release r = new Release();
            r.tag = Js.str(o, "tag_name");
            r.name = Js.str(o, "name");
            if (TextUtils.isEmpty(r.name)) r.name = r.tag;
            r.body = Js.str(o, "body");
            String created = Js.str(o, "created_at");
            r.date = created.length() >= 10 ? created.substring(0, 10) : created;
            JSONArray as = o.optJSONArray("assets");
            if (as != null) {
                for (int k = 0; k < as.length(); k++) {
                    JSONObject ao = as.optJSONObject(k);
                    if (ao == null) continue;
                    Asset a = new Asset();
                    a.name = Js.str(ao, "name");
                    a.url = Js.str(ao, "browser_download_url");
                    a.tag = r.tag;
                    a.size = ao.optLong("size");
                    a.downloads = ao.optLong("download_count");
                    if (TextUtils.isEmpty(a.name)) a.name = lastPart(a.url);
                    if (!TextUtils.isEmpty(a.url)) r.assets.add(a);
                }
            }
            // Gitee 会为每个发行版自动挂 archive/refs/tags 的源码包，但匿名点下去只会拿到
            // 一张「请登录」的网页（实测 46KB text/html），所以先把这类过滤掉；
            // 过滤完还没有真附件，就给一条「去网页」的源码入口，让人自己登进去下。
            for (int k = r.assets.size() - 1; k >= 0; k--) {
                String u = r.assets.get(k).url;
                if (u != null && (u.contains("/archive/") || u.contains("/repository/archive/"))) {
                    r.assets.remove(k);
                }
            }
            if (r.assets.isEmpty() && !TextUtils.isEmpty(r.tag)) {
                r.assets.add(zipAsset(repo, r.tag));
            }
            if (!TextUtils.isEmpty(r.tag)) list.add(r);
        }
        return list;
    }

    private static List<Release> parseTags(String body, Repo repo) throws Exception {
        List<Release> list = new ArrayList<>();
        JSONArray arr = new JSONArray(body);
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            String tag = Js.str(o, "name");
            if (TextUtils.isEmpty(tag)) tag = Js.str(o, "tag_name");
            if (TextUtils.isEmpty(tag)) continue;
            Release r = new Release();
            r.tag = tag;
            r.name = tag;
            r.body = "";
            JSONObject commit = o.optJSONObject("commit");
            String date = commit == null ? "" : Js.str(commit, "date");
            r.date = date.length() >= 10 ? date.substring(0, 10) : date;
            r.assets.add(zipAsset(repo, tag));
            list.add(r);
        }
        return list;
    }

    /**
     * 源码 zip：走 v5 的 zipball 接口。
     * <p>
     * 踩过的两个坑：网页那种 {@code /repository/archive/x.zip} 匿名打过去只回一张「请登录」的 HTML
     * （46KB text/html，下下来是坏文件）；而 {@code /api/v5/repos/{o}/{r}/zipball?access_token=&ref=tag}
     * 实测回的是真 zip（application/zip，几 MB），所以源码包现在和其它资产一样点了直接下。
     * 不带 ref 只能拿默认分支，所以这里一定把 tag 带上。
     */
    private static Asset zipAsset(Repo repo, String tag) {
        Asset a = new Asset();
        a.name = (repo.name == null ? "source" : repo.name) + "-" + tag + ".zip";
        a.url = "https://gitee.com/api/v5/repos/" + repo.fullName + "/zipball?access_token="
                + token(GithubApi.AppHolder.ctx()) + "&ref=" + encode(tag);
        a.tag = tag;
        a.generatedSource = true;
        return a;
    }

    private static String encode(String v) {
        try {
            return URLEncoder.encode(v == null ? "" : v, "UTF-8");
        } catch (Throwable t) {
            return "";
        }
    }

    private static String lastPart(String url) {
        if (TextUtils.isEmpty(url)) return "";
        int i = url.lastIndexOf('/');
        return i >= 0 && i + 1 < url.length() ? url.substring(i + 1) : url;
    }

    // ------------------------------------------------------------------ HTTP

    private static String get(String url) throws Exception {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setRequestMethod("GET");
            c.setConnectTimeout(12000);
            c.setReadTimeout(15000);
            c.setRequestProperty("User-Agent", UA);
            c.setRequestProperty("Accept", "application/json");
            int code = c.getResponseCode();
            if (code < 200 || code >= 300) {
                in = c.getErrorStream();
                String msg = read(in);
                throw new RuntimeException(code + " " + (msg == null ? "" : msg));
            }
            in = c.getInputStream();
            return read(in);
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
            if (c != null) c.disconnect();
        }
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) out.write(buf, 0, n);
        return new String(out.toByteArray(), "UTF-8");
    }
}
