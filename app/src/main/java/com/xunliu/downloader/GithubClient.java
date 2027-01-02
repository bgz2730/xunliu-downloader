package com.xunliu.downloader;

import android.os.Handler;
import android.os.Looper;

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
 * 只做了商店需要的那两个 GitHub 公开接口：
 * 1) 搜索仓库  /search/repositories
 * 2) 取最新发布的文件  /repos/{owner}/{repo}/releases/latest
 * 所有网络请求都在后台线程，结果回主线程。
 */
public final class GithubClient {

    public interface Callback<T> {
        void onResult(T data, String error);
    }

    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private GithubClient() {
    }

    public static void search(final String keyword, final Callback<List<Repo>> cb) {
        search(keyword, "", cb);
    }

    /**
     * 搜索仓库（带 flowId 版本）。
     *
     * 为什么多一个 flowId：这条请求跑在 POOL 线程里，ThreadLocal 的 flow 绑定带不过来，
     * 所以由调用方（SearchSheet）显式把 flowId 传进来，net.start / net.done 就能和
     * flow.search.start / flow.search.end 串在同一条链上。
     *
     * @param keyword 搜索词（写日志时会脱敏）
     * @param flowId  这次搜索的 flowId；不需要串线时传空串
     */
    public static void search(final String keyword, final String flowId,
                              final Callback<List<Repo>> cb) {
        searchPage(keyword, 1, flowId, cb);
    }

    /** 2.30.452：带页码的仓库搜索，分类页「换一批」翻到下一页，不再反复看同一批 50 条。 */
    public static void searchPage(final String keyword, final int page, final String flowId,
                                  final Callback<List<Repo>> cb) {
        // 提交时刻：用来算「在线程池里排队等了多久」。2007ms 那次要能分清是排队还是网络慢
        final long submitAt = android.os.SystemClock.uptimeMillis();
        final int queuedAtSubmit = queueSize();
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                long tApi = android.os.SystemClock.uptimeMillis();
                long waitMs = tApi - submitAt;          // 排队等待（毫秒）
                logNetStart("search", keyword, waitMs, queuedAtSubmit, flowId);
                String encKw = "";
                try {
                    encKw = URLEncoder.encode(keyword, "UTF-8");
                } catch (Exception ignored) {
                }
                final String url = "https://api.github.com/search/repositories?q="
                        + encKw + "&per_page=50" + (page > 1 ? "&page=" + page : "");
                try {
                    // 2.26.0：照参考软件（GitApps）的做法——直接交给 GitHub 的 best match（不带 sort、
                    // 也不追加 in: 限定）。加了 in: 限定以后它的相关度模型被削掉一半，长尾好仓库会直接不返回；
                    // 精确不精确交给下面 rankForSearch 在本地重排（那边才是「搜 gitapps 第一个就是 gitapps」的关键）。
                    String body = get(url);
                    long netMs = android.os.SystemClock.uptimeMillis() - tApi;   // 真正请求耗时（毫秒）
                    JSONObject o = new JSONObject(body);
                    JSONArray items = o.optJSONArray("items");
                    List<Repo> list = new ArrayList<>();
                    if (items != null) {
                        for (int i = 0; i < items.length(); i++) {
                            JSONObject it = items.optJSONObject(i);
                            if (it == null) continue;
                            Repo r = new Repo();
                            r.fullName = Js.str(it, "full_name");
                            r.name = Js.str(it, "name");
                            JSONObject owner = it.optJSONObject("owner");
                            r.owner = owner == null ? "" : Js.str(owner, "login");
                            r.avatarUrl = owner == null ? "" : Js.str(owner, "avatar_url");
                            if (r.avatarUrl.isEmpty() && !r.owner.isEmpty()) {
                                r.avatarUrl = "https://avatars.githubusercontent.com/" + r.owner + "?s=96";
                            }
                            r.desc = Js.str(it, "description");
                            r.stars = it.optInt("stargazers_count");
                            r.forks = it.optInt("forks_count");
                            r.lang = Js.str(it, "language");
                            JSONArray tp = it.optJSONArray("topics");
                            StringBuilder sb = new StringBuilder();
                            if (tp != null) {
                                for (int k = 0; k < tp.length(); k++) sb.append(tp.optString(k)).append(' ');
                            }
                            r.topics = sb.toString();
                            r.category = Classifier.detect(r);
                            if (!r.fullName.isEmpty()) list.add(r);
                        }
                    }
                    list = rankForSearch(list, keyword);   // 本地重排：名字命中 > 描述命中，常看的靠前
                    logNetDone("search", keyword, waitMs, netMs, body == null ? 0 : body.length(),
                            list.size(), 200, null, flowId);
                    ok(cb, list, null);
                } catch (Exception e) {
                    long netMs = android.os.SystemClock.uptimeMillis() - tApi;
                    int hc = (e instanceof com.xunliu.downloader.log.HttpError)
                            ? ((com.xunliu.downloader.log.HttpError) e).httpCode : 0;
                    logNetDone("search", keyword, waitMs, netMs, 0, 0, hc,
                            e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage(), flowId);
                    // 2.30.370：兜底只认「同一个关键词」的旧响应。
                    // 原来用的是 ApiCache.any("…/search/repositories?q=")，前缀匹配任意关键词 ——
                    // 搜 A 失败（限流 / 断网）时会把上一次搜 B 的缓存当成 A 的结果交出去，
                    // 标题写着 A、列表全是 B，跟 discover() 早先修过的「推荐只剩 3 条」是同一种病。
                    String old = null;
                    try {
                        old = ApiCache.getStale(url);
                    } catch (Throwable ignored) {
                    }
                    if (old != null) {
                        try {
                            ok(cb, parseRepoList(old), null);
                            return;
                        } catch (Exception ignored) {
                        }
                    }
                    ok(cb, null, message(e));
                }
            }
        });
    }

    /** 线程池里还有多少个请求在排队（用来判断「慢」是不是被别的请求挤住了）。 */
    private static int queueSize() {
        try {
            return ((java.util.concurrent.ThreadPoolExecutor) POOL).getQueue().size();
        } catch (Throwable t) {
            return -1;
        }
    }

    /**
     * 记一条 net.start（INFO，永远落盘）。
     *
     * 以前成功的请求只在 {@link #fetch} 里记 DEBUG 的 net.ok，正式包不落盘 ——
     * 于是「搜索 2007ms」那两秒在日志里是一片空白，看不出是在排队、卡 DNS 还是传数据。
     *
     * @param api     接口名，如 "search"
     * @param kw      关键词（写盘前自动脱敏）
     * @param waitMs  在线程池里排队等了多久（毫秒）
     * @param queued  提交时线程池排队的请求数（-1 = 取不到）
     * @param flowId  所属操作的编号；空串表示不串线
     */
    private static void logNetStart(String api, String kw, long waitMs, int queued, String flowId) {
        try {
            JSONObject d = new JSONObject();
            d.put("api", api);            // 接口名
            d.put("kw", kw);              // 关键词（脱敏）
            d.put("wait_ms", waitMs);     // 排队等了多久（毫秒）
            d.put("queued", queued);       // 提交时线程池排队数
            d.put("threads", ((java.util.concurrent.ThreadPoolExecutor) POOL).getPoolSize()); // 线程池当前线程数
            if (flowId != null && !flowId.isEmpty()) d.put("flowId", flowId);   // 所属搜索流程
            com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                    com.xunliu.downloader.log.LogEvents.NET_START,
                    "请求 " + api + " · 排队 " + waitMs + "ms", d);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 记一条 net.done（成功 INFO / 失败 WARN，永远落盘）。
     *
     * @param api     接口名
     * @param kw      关键词（脱敏）
     * @param waitMs  排队等待（毫秒）
     * @param netMs   真正请求耗时（毫秒）
     * @param bytes   响应字节数
     * @param count   解析出的条数（搜索结果条数）
     * @param httpCode 真实 HTTP 状态码（0 = 没拿到响应）
     * @param err     失败原文，成功传 null
     * @param flowId  所属操作编号
     */
    private static void logNetDone(String api, String kw, long waitMs, long netMs,
                                   int bytes, int count, int httpCode, String err, String flowId) {
        try {
            JSONObject d = new JSONObject();
            d.put("api", api);            // 接口名
            d.put("kw", kw);              // 关键词（脱敏）
            d.put("wait_ms", waitMs);     // 排队等待（毫秒）
            d.put("ms", netMs);           // 请求耗时（毫秒）
            d.put("bytes", bytes);        // 响应字节数
            d.put("count", count);        // 解析出的条数
            d.put("httpCode", httpCode);  // 真实状态码，0 = 没拿到响应
            if (err != null) d.put("err", err);
            if (flowId != null && !flowId.isEmpty()) d.put("flowId", flowId);
            if (err == null) {
                com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.NET_DONE,
                        "返回 " + api + " · " + netMs + "ms · " + count + " 条", d);
            } else {
                com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.NET_DONE,
                        "失败 " + api + " · " + netMs + "ms · " + err, d);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 首页随机推荐：任意搜索词 + 随机页码，取一批新资源（不限总量）。
     *
     * <p>2.16.3 修「推荐长期只有 3 条」：失败兜底以前是
     * {@code ApiCache.any("…/search/repositories?q=")} —— 前缀匹配「同一类接口里最新的一条」，
     * 于是可能取到用户上一次窄搜索（比如搜「九号调试」只出 3 个）的响应，推荐位就长期只有 3 条，
     * 而且和当前关键词毫无关系。现在兜底只认「同一个关键词」的旧响应（不同页也算），
     * 实在没有就照实报错，让界面保留上一批卡片，而不是换成一批不相干的 3 条。
     */
    public static void discover(final String query, final int page, final Callback<List<Repo>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                String enc;
                try {
                    enc = URLEncoder.encode(query == null ? "" : query, "UTF-8");
                } catch (Exception e) {
                    enc = "";
                }
                final String url = "https://api.github.com/search/repositories?q=" + enc
                        + "&sort=stars&order=desc&per_page=100&page=" + page;
                try {
                    ok(cb, parseRepoList(get(url)), null);
                } catch (Exception e) {
                    // 兜底：同一个关键词（任意页）的旧响应
                    String old = ApiCache.getStale(url);
                    if (old == null) {
                        int cut = url.indexOf("&page=");
                        old = ApiCache.any(cut > 0 ? url.substring(0, cut) : url);
                    }
                    if (old != null) {
                        try {
                            ok(cb, parseRepoList(old), null);
                            return;
                        } catch (Exception ignored) {
                        }
                    }
                    ok(cb, null, message(e));
                }
            }
        });
    }

    /**
     * 发现取数（可按排序参数走）：{@code sort} 取 stars / updated。
     *
     * <p>和 {@link #discover(String, int, Callback)} 同一个接口，只是把 sort 交出来，
     * 好让「发现」页能拉「最近还有提交的」这一榜（原方法的 sort=stars 写死）。
     */
    public static void discoverSorted(final String query, final String sort, final int page,
                                      final Callback<List<Repo>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                String enc;
                try {
                    enc = URLEncoder.encode(query == null ? "" : query, "UTF-8");
                } catch (Exception e) {
                    enc = "";
                }
                String s = sort == null || sort.isEmpty() ? "stars" : sort;
                final String url = "https://api.github.com/search/repositories?q=" + enc
                        + "&sort=" + s + "&order=desc&per_page=50&page=" + Math.max(1, page);
                try {
                    ok(cb, parseRepoList(get(url)), null);
                } catch (Exception e) {
                    String old = ApiCache.getStale(url);
                    if (old != null) {
                        try {
                            ok(cb, parseRepoList(old), null);
                            return;
                        } catch (Exception ignored) {
                        }
                    }
                    ok(cb, null, message(e));
                }
            }
        });
    }

    public static void release(final Repo repo, final Callback<Release> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    // 直接问「最近一次发布」，不再先打 /releases/latest：
                    // 没有正式发布的仓库（只有预发布、或者压根没发过）latest 必回 404，
                    // 日志里那一片 net.fail 404「没找到仓库或发布」就是它，而且还要多打一次请求。
                    // releases?per_page=1 两种情况都能拿到/判空，一次请求说清楚。
                    Release rel = null;
                    String body = get("https://api.github.com/repos/" + repo.fullName
                            + "/releases?per_page=1");
                    JSONArray arr = new JSONArray(body);
                    if (arr.length() > 0) rel = parse(arr.getJSONObject(0));
                    if (rel == null || rel.isEmpty()) {
                        throw new Exception("这个仓库没有可下载的安装包");
                    }
                    ok(cb, rel, null);
                } catch (Exception e) {
                    ok(cb, null, message(e));
                }
            }
        });
    }

    /** 通用公开接口 GET（走镜像竞速，无需 token）：path 以 / 开头。 */
    public static void api(final String path, final Callback<String> cb) {
        final String url = path.startsWith("http") ? path : "https://api.github.com" + path;
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = get(url);
                    ok(cb, body, null);
                } catch (Exception e) {
                    ok(cb, null, message(e));
                }
            }
        });
    }

    /**
     * 全部历史版本（含预发布）：**有多少拉多少**。
     *
     * 以前只问 {@code per_page=30}：作者发了 40 个版本，第 31 个之后永远看不到；
     * 现在按页拉（每页 50、最多 10 页 = 500 个版本），按 tag 去重。
     * 没有可下载资产的版本（isEmpty）仍然跳过 —— 那种版本点开是空的。
     */
    public static void releases(final Repo repo, final Callback<List<Release>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    // 第一页先同步取：绝大多数仓库只有一页版本（≤50 个），
                    // 这一页回来就能出面板，不用等后面那几页。
                    String body = get(releasesUrl(repo, 1));
                    JSONArray first = new JSONArray(body);
                    final List<Release> out = new ArrayList<>();
                    final java.util.Set<String> seen = new java.util.HashSet<>();
                    mergeReleases(first, out, seen);
                    if (first.length() < RELEASE_PAGE) {   // 不满一页 = 就这一页
                        ok(cb, out, null);
                        return;
                    }

                    // 还有后续页：2..10 页**并发**取，总耗时≈最慢那一页，不再一页一页串。
                    // 以前 10 页串行，每页 200–400ms，日志里打开面板 2.1s / 4.1s 就是这么堆出来的。
                    final int pages = RELEASE_MAX_PAGES - 1;
                    final JSONArray[] slot = new JSONArray[pages];
                    final java.util.concurrent.CountDownLatch latch =
                            new java.util.concurrent.CountDownLatch(pages);
                    java.util.concurrent.ExecutorService pool =
                            java.util.concurrent.Executors.newFixedThreadPool(
                                    Math.min(3, pages), new java.util.concurrent.ThreadFactory() {
                                        @Override
                                        public Thread newThread(Runnable r) {
                                            Thread t = new Thread(r, "releases-page");
                                            t.setDaemon(true);
                                            return t;
                                        }
                                    });
                    for (int i = 0; i < pages; i++) {
                        final int page = i + 2;
                        pool.execute(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    JSONArray arr = new JSONArray(get(releasesUrl(repo, page)));
                                    if (arr.length() == 0) {
                                        // 空页：这一页之后不用再问（后面的页号也只会是空）
                                        slot[page - 2] = null;
                                    } else {
                                        slot[page - 2] = arr;
                                    }
                                } catch (Throwable ignored) {
                                    slot[page - 2] = null;   // 单页失败不影响已经拿到的版本
                                } finally {
                                    latch.countDown();
                                }
                            }
                        });
                    }
                    latch.await(12, java.util.concurrent.TimeUnit.SECONDS);
                    pool.shutdown();
                    // 按页序合并，保证版本顺序跟接口一致
                    for (int i = 0; i < pages; i++) {
                        JSONArray arr = slot[i];
                        if (arr == null) continue;
                        mergeReleases(arr, out, seen);
                        if (arr.length() < RELEASE_PAGE) break;   // 不满一页 = 到底了
                    }
                    ok(cb, out, null);
                } catch (Exception e) {
                    ok(cb, null, message(e));
                }
            }
        });
    }

    private static String releasesUrl(Repo repo, int page) {
        return "https://api.github.com/repos/" + repo.fullName
                + "/releases?per_page=" + RELEASE_PAGE + "&page=" + page;
    }

    /** 一页 JSON 拆成 Release 并去重（同 tag 只留一条）。 */
    private static void mergeReleases(JSONArray arr, List<Release> out, java.util.Set<String> seen) {
        if (arr == null) return;
        for (int i = 0; i < arr.length(); i++) {
            Release r = parse(arr.optJSONObject(i));
            if (r == null || r.isEmpty()) continue;
            String key = r.tag == null || r.tag.isEmpty() ? r.name : r.tag;
            if (!seen.add(key.toLowerCase(java.util.Locale.US))) continue;
            out.add(r);
        }
    }

    /** 版本列表每页条数 / 最多翻几页（防止失控翻页打爆额度）。 */
    private static final int RELEASE_PAGE = 50;
    // 页数上限 10 → 4：9 个后续页在 3 线程池里要排 3 波，一波≈一个 RTT，日志里打开面板
    // networkMs 3041/3871/5095 就是这么叠出来的。4 页（最多 200 个版本）一波就能取完。
    private static final int RELEASE_MAX_PAGES = 4;

    /** 作者主页：/users/{login}。 */
    public static void user(final String login, final Callback<Owner> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    Owner o = parseOwner(new JSONObject(
                            get("https://api.github.com/users/" + login)));
                    ok(cb, o, null);
                } catch (Exception e) {
                    ok(cb, null, message(e));
                }
            }
        });
    }

    /** 每页条数：50 条一页的 JSON 大约 130KB，还在 ApiCache 的 192KB 单条上限内，能吃到缓存。 */
    private static final int REPO_PAGE = 50;
    /** 最多翻 20 页（1000 个仓库）；正常人主页远到不了，纯粹是防止失控翻页打爆额度。 */
    private static final int REPO_MAX_PAGES = 20;

    /**
     * 作者名下的仓库：**有多少拉多少**。
     *
     * 以前这里是 {@code per_page=30} 且 {@code if (fork) continue} —— 两个坑叠在一起：
     *  · 超过 30 个的直接看不到（GitHub 一页最多就 30 条，不翻页就永远只有第一页）；
     *  · 作者主页里有一大半是 fork（改主题、魔改、抄来的库都算 fork），被 continue 掉之后
     *    列表只剩几个原创仓库，用户看到的就是「TA 明明有 10 个仓库，软件永远只显示 3 个」。
     *
     * 现在：按页拉（每页 50、最多 20 页），fork 也收进列表并打上标记（StoreAdapter 会显示「Fork」），
     * 按 full_name 去重，最后按星数降序。
     */
    public static void userRepos(final String login, final Callback<List<Repo>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<Repo> out = new ArrayList<>();
                    java.util.Set<String> seen = new java.util.HashSet<>();
                    for (int page = 1; page <= REPO_MAX_PAGES; page++) {
                        String body = get("https://api.github.com/users/" + login
                                + "/repos?sort=pushed&per_page=" + REPO_PAGE + "&page=" + page);
                        JSONArray arr = new JSONArray(body);
                        if (arr.length() == 0) break;
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject it = arr.optJSONObject(i);
                            if (it == null) continue;
                            Repo r = new Repo();
                            r.fullName = Js.str(it, "full_name");
                            if (r.fullName.isEmpty()) continue;
                            if (!seen.add(r.fullName.toLowerCase(java.util.Locale.US))) continue;
                            r.name = Js.str(it, "name");
                            r.owner = login;
                            r.desc = Js.str(it, "description");
                            r.stars = it.optInt("stargazers_count");
                            r.forks = it.optInt("forks_count");
                            r.fork = it.optBoolean("fork");
                            // 2.30.462：作者页列表按「名字/描述/标签」搜，原来没把 language/topics 带回来，标签搜不到、
                            // 卡片统计行也缺语言；顺手把 push/create 时间也带上，跟搜索接口的字段口径一致。
                            r.lang = Js.str(it, "language");
                            r.pushedAt = epochSec(Js.str(it, "pushed_at"));
                            r.createdAt = epochSec(Js.str(it, "created_at"));
                            JSONArray tp = it.optJSONArray("topics");
                            if (tp != null) {
                                StringBuilder tsb = new StringBuilder();
                                for (int k = 0; k < tp.length(); k++) tsb.append(tp.optString(k)).append(' ');
                                r.topics = tsb.toString();
                            }
                            r.avatarUrl = "https://github.com/" + login + ".png?size=128";
                            out.add(r);
                        }
                        // 没满一页说明已经到底了，别再白问一次
                        if (arr.length() < REPO_PAGE) break;
                    }
                    Collections.sort(out, new Comparator<Repo>() {
                        @Override
                        public int compare(Repo a, Repo b) {
                            return b.stars - a.stars;
                        }
                    });
                    ok(cb, out, null);
                } catch (Exception e) {
                    ok(cb, null, message(e));
                }
            }
        });
    }

    /** 关注者 / 正在关注名单：/users/{login}/followers 或 /following。 */
    public static void connections(final String login, final boolean followers,
                                   final Callback<List<Owner>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = get("https://api.github.com/users/" + login
                            + (followers ? "/followers" : "/following") + "?per_page=100");
                    JSONArray arr = new JSONArray(body);
                    List<Owner> out = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject it = arr.optJSONObject(i);
                        if (it == null) continue;
                        Owner o = new Owner();
                        o.login = Js.str(it, "login");
                        o.avatarUrl = Js.str(it, "avatar_url");
                        if (o.avatarUrl.isEmpty() && !o.login.isEmpty()) {
                            o.avatarUrl = "https://github.com/" + o.login + ".png?size=128";
                        }
                        if (!o.login.isEmpty()) out.add(o);
                    }
                    ok(cb, out, null);
                } catch (Exception e) {
                    ok(cb, null, message(e));
                }
            }
        });
    }

    /**
     * 搜索结果重排：GitHub 的 best-match 把「几十万星、只在 README 里提过一嘴关键词」的仓库排前面，
     * 用户搜 dsh 想找的是名字/描述里真有 dsh 的。这里按信号打分：
     *  · 仓库名完全等于关键词  +120
     *  · 仓库名以关键词开头    +90
     *  · 仓库名包含关键词      +70
     *  · 描述包含              +35
     *  · topics 包含           +20
     *  · 作者名包含            +10
     *  · 本机看过这个资源      +25（你的习惯比通用热度更有用）
     *  · 星数 log10            +0~7（只做微调，不让大仓库压掉精确命中）
     * 多个关键词按空格分开：必须全部命中，否则这条直接丢掉（两词以上的噪声太大，宁可少给也不给错）。
     */
    /**
     * 本地重排：整段算法照 GitApps 的 fuzzyScore（见 {@link SearchRank}）。
     * 以前这里会在多词查询时把「没有每个词都命中」的结果直接丢掉 —— 那正是「搜出来比别的软件少、
     * 匹配度还低」的原因。现在改成只重排、不丢结果，同分保持后端原序。
     */
    private static List<Repo> rankForSearch(List<Repo> in, String keyword) {
        try {
            return SearchRank.rank(keyword, in);
        } catch (Throwable t) {
            return in;
        }
    }

    /** "2024-05-01T10:00:00Z" → epoch 秒；解析不了给 0，不猜。 */
    static long epochSec(String iso) {
        if (iso == null || iso.isEmpty()) return 0;
        try {
            java.text.SimpleDateFormat f = new java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'",
                    java.util.Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            java.util.Date d = f.parse(iso.length() > 20 ? iso.substring(0, 20) : iso);
            return d == null ? 0 : d.getTime() / 1000L;
        } catch (Throwable e) {
            return 0;
        }
    }

    private static List<Repo> parseRepoList(String body) throws Exception {
        JSONObject root = new JSONObject(body);
        JSONArray arr = root.optJSONArray("items");
        List<Repo> out = new ArrayList<>();
        if (arr == null) return out;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject it = arr.optJSONObject(i);
            if (it == null) continue;
            if (it.optBoolean("fork")) continue;
            Repo r = new Repo();
            r.fullName = Js.str(it, "full_name");
            r.name = Js.str(it, "name");
            String owner = it.optJSONObject("owner") == null ? ""
                    : it.optJSONObject("owner").optString("login");
            r.owner = owner;
            r.desc = Js.str(it, "description");
            r.stars = it.optInt("stargazers_count");
            r.forks = it.optInt("forks_count");
            // 2.30.49：排序要能真按「最近更新 / 最新创建」排，就必须把时间戳带回来
            r.pushedAt = epochSec(Js.str(it, "pushed_at"));
            r.createdAt = epochSec(Js.str(it, "created_at"));
            JSONArray tp = it.optJSONArray("topics");
            StringBuilder sb = new StringBuilder();
            if (tp != null) {
                for (int k = 0; k < tp.length(); k++) sb.append(tp.optString(k)).append(' ');
            }
            r.topics = sb.toString();
            r.avatarUrl = owner.isEmpty() ? "" : ("https://github.com/" + owner + ".png?size=128");
            r.category = Classifier.detect(r);
            if (!r.fullName.isEmpty()) out.add(r);
        }
        return out;
    }

    private static Owner parseOwner(JSONObject o) {
        Owner w = new Owner();
        if (o == null) return w;
        w.login = Js.str(o, "login");
        w.name = Js.str(o, "name");
        w.avatarUrl = Js.str(o, "avatar_url");
        if (w.avatarUrl.isEmpty() && !w.login.isEmpty()) {
            w.avatarUrl = "https://github.com/" + w.login + ".png?size=200";
        }
        w.bio = Js.str(o, "bio");
        w.location = Js.str(o, "location");
        w.blog = Js.str(o, "blog");
        w.followers = o.optInt("followers");
        w.following = o.optInt("following");
        w.repos = o.optInt("public_repos");
        w.created = o.optString("created_at");
        return w;
    }

    private static Release parse(JSONObject o) {
        Release r = new Release();
        if (o == null) return r;
        r.tag = o.optString("tag_name");
        r.name = Js.str(o, "name");
        r.body = o.optString("body");
        r.date = o.optString("published_at");

        JSONArray arr = o.optJSONArray("assets");
        if (arr == null) return r;
        for (int i = 0; i < arr.length(); i++) {
            JSONObject a = arr.optJSONObject(i);
            if (a == null) continue;
            String name = Js.str(a, "name");
            String url = a.optString("browser_download_url");
            if (name.isEmpty() || url.isEmpty()) continue;
            Asset as = new Asset();
            as.name = name;
            as.url = url;
            as.tag = r.tag;
            as.size = a.optLong("size");
            as.downloads = a.optLong("download_count");
            as.isApk = name.toLowerCase(Locale.US).endsWith(".apk");
            // 2.30.163：Release 的 digest 字段（"sha256:<64hex>"），只认 sha256；
            // 别的算法（将来可能加 sha512）不认，宁可退回「只比大小」也不要误判。
            try {
                String dg = a.optString("digest", "");
                if (dg.startsWith("sha256:")) {
                    String hex = dg.substring(7).trim().toLowerCase(Locale.US);
                    if (hex.length() == 64) as.sha256 = hex;
                }
            } catch (Throwable ignored) {
            }
            r.assets.add(as);
        }
        Collections.sort(r.assets, new Comparator<Asset>() {
            @Override
            public int compare(Asset a, Asset b) {
                if (a.isApk != b.isApk) return a.isApk ? -1 : 1;
                return a.name.compareToIgnoreCase(b.name);
            }
        });
        return r;
    }

    private static final java.util.concurrent.ExecutorService RACE =
            java.util.concurrent.Executors.newCachedThreadPool();

    /** 接口备用入口：api.github.com 在国内经常要等十几秒，镜像域名有时反而更快。 */
    private static final String[] API_HOSTS = {
            "https://api.github.com"
    };

    /**
     * 2.26.0：接口也走反代（照 GitApps 的做法——它的镜像清单明确支持「匿名 API 搜索」）。
     * 形式是「前缀 + 完整 api 地址」，例如 https://gh-proxy.org/https://api.github.com/search/...
     * 好处有两个：① 国内直连 api.github.com 常年 2–4 秒，反代常常几百毫秒；
     * ② 匿名配额是「按出口 IP」算的，几个反代各有一份，60 次/小时不再那么快打光。
     * 红线不变：带 Token 的请求永远只发官方（fetch() 里对 Authorization 有守卫），
     * 反代只拿公开匿名的 JSON；返回不是 { / [ 开头的一律按失败处理，不会把 HTML 当数据。
     */
    private static final String[] API_MIRRORS = {
            "https://edgeone.gh-proxy.org/",
            "https://gh-proxy.org/",
            "https://hk.gh-proxy.org/",
            "https://ghproxy.net/",
            "https://gh-proxy.com/",
            "https://ghfast.top/"
    };

    /**
     * 备用接口拉黑表（本类自己维护）。
     *
     * 之前借用 Mirrors.markBad：它只认「文件镜像前缀」（gh-proxy 那一类）和 HOST 表里的域名，
     * api.kkgithub.com 不在其中 → prefixOf 返回空 → 直接 return，等于根本没拉黑，
     * 2.20.4 日志里那 29 条 TLSV1_ALERT_UNRECOGNIZED_NAME 就是这么反复白连出来的。
     * 现在这里按 host 自己记：第一次坏 5 分钟，连着坏翻倍，最长 2 小时。
     */
    private static final java.util.concurrent.ConcurrentHashMap<String, long[]> API_BAD =
            new java.util.concurrent.ConcurrentHashMap<>();

    /**
     * 2.30.82：官方直连的匿名额度（每小时 60 次，按出口 IP）单独一条闸。
     * 打光只停官方这条线，不再调用 ApiCache.limit() 把整个 App 一起锁死 ——
     * 镜像/反代各有独立出口 IP 的配额，不登录也能继续取数据。
     */
    private static volatile long OFFICIAL_PAUSED_UNTIL = 0;

    private static volatile long TOKEN_DEAD_AT = 0;

    /** 重绑令牌后调用：把「令牌失效」的 10 分钟冷却立刻清掉。 */
    public static void clearTokenDead() {
        TOKEN_DEAD_AT = 0;
    }

    private static void markTokenDead() {
        TOKEN_DEAD_AT = System.currentTimeMillis();
    }

    private static boolean tokenDead() {
        return System.currentTimeMillis() - TOKEN_DEAD_AT < 10 * 60 * 1000L;
    }

    private static void pauseOfficial(long ms) {
        long until = System.currentTimeMillis() + Math.max(60 * 1000L, ms);
        if (until > OFFICIAL_PAUSED_UNTIL) OFFICIAL_PAUSED_UNTIL = until;
    }

    private static boolean officialPaused() {
        return System.currentTimeMillis() < OFFICIAL_PAUSED_UNTIL;
    }

    /**
     * 从一条线路里取「带协议的域名」（"https://hk.gh-proxy.org/https://api.github.com/x" → "https://hk.gh-proxy.org"）。
     * 注意和下面已有的 {@code hostOf(String)} 区分：那个用 URL 解析、返回裸域名，是给令牌守卫用的；
     * 这个保留协议前缀，因为 API_BAD 的键历来就是带协议的形态，不能混。
     */
    private static String apiHostOf(String line) {
        if (line == null) return "";
        int slash = line.indexOf('/', "https://".length());
        return slash > 0 ? line.substring(0, slash) : line;
    }

    /**
     * 2.30.148：这里原来直接把传入值当 key 查 —— 但 markApiBad 存的是「host」，
     * 而调用点传进来的是「完整线路」（https://hk.gh-proxy.org/https://api.github.com/...），
     * 查键写键不一致，等于**永远命中不了**，坏线路一次都拉不黑。
     * 后果在日志里能直接数出来：14:49~15:0x 那段 hk.gh-proxy.org 失败 57 次、
     * edgeone.gh-proxy.org 失败 49 次，每次 read timeout 白等 12 秒。
     * 现在两边都先过 hostOf() 归一。
     */
    private static boolean apiBad(String line) {
        String host = apiHostOf(line);
        if (host.isEmpty()) return false;
        long[] v = API_BAD.get(host);
        if (v == null) return false;
        return System.currentTimeMillis() < v[0];
    }

    private static void markApiBad(String line) {
        String host = apiHostOf(line);
        if (host.isEmpty()) return;
        long[] v = API_BAD.get(host);
        int strikes = v == null ? 0 : (int) v[1];
        long ttl = Math.min(2 * 60 * 60 * 1000L, 5 * 60 * 1000L * (1L << Math.min(5, strikes)));
        API_BAD.put(host, new long[]{System.currentTimeMillis() + ttl, strikes + 1});
    }

    /**
     * 国内专用线路：直连 + 备用接口 + 文件镜像一起发车，谁先返回合法 JSON 就用谁，其余结果丢弃。
     * 注意：接口地址（api.github.com）不再塞进 release 中转前缀，
     * 那些前缀只代理文件，拿接口只会返回 HTML / 404，这也是以前「开了加速更慢」的原因。
     */
    /** 同一个接口正在被别的线程拉的时候，后来的等它的结果，不要重复烧额度。 */
    private static final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.CountDownLatch>
            FLIGHT = new java.util.concurrent.ConcurrentHashMap<>();

    private static String get(String url) throws Exception {
        String hit = ApiCache.get(url);
        if (hit != null) return hit;

        java.util.concurrent.CountDownLatch mine = new java.util.concurrent.CountDownLatch(1);
        java.util.concurrent.CountDownLatch prev = FLIGHT.putIfAbsent(url, mine);
        if (prev != null) {
            // 作者页 / 资源面板 / 关注页常常在同一秒问同一个接口，等一等就能直接吃缓存
            try {
                prev.await(13, java.util.concurrent.TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
            String again = ApiCache.get(url);
            if (again != null) return again;
        }
        try {
            return get0(url);
        } finally {
            if (prev == null) {
                FLIGHT.remove(url);
                mine.countDown();
            }
        }
    }

    private static String get0(String url) throws Exception {
        // ① 有新鲜缓存就直接用：同一批接口一天被问几百次是「限流」的头号原因
        String cached = ApiCache.get(url);
        if (cached != null) return cached;

        String tk = "";
        try {
            android.content.Context c = GithubApi.AppHolder.ctx();
            if (c != null && GithubApi.hasToken(c)) tk = GithubApi.token(c);
        } catch (Throwable ignored) {
        }
        // 令牌刚被判失效：这 10 分钟里先按匿名走，别每次请求都白撞一次 401
        if (tokenDead()) tk = "";

        // ② 还处在限流期：能拿旧缓存就先顶住，别继续把额度打空
        //    2.30.52：绑了令牌就不吃匿名这道闸 —— 以前匿名叫限流之后，用户填好令牌照样一路被拦，
        //    表现就是「登录了我的 GitHub，额度还是不生效、还是提示限流」。带令牌直接放行去问官方。
        // 2.30.82：官方线暂停（或曾经全线限流）时，只跳过官方直连，镜像照走。
        // 以前这里直接 throw，导致「匿名 60 次用完 = 整个软件锁死，哪怕镜像还活着」。
        boolean officialOff = ApiCache.limited() || officialPaused();
        if (officialOff) {
            String stale = ApiCache.getStale(url);
            if (stale != null) return stale;
        }

        List<String> lines = new ArrayList<>();
        if (url.startsWith("https://api.github.com/")) {
            if (!officialOff) lines.add(url);
            // 备用接口照样一起发车 —— 以前「有 token 就只走官方」是怕白烧额度，
            // 但日志里 flow.open.repo.end 的 networkMs 全是 2000–3800ms：国内直连 api.github.com
            // 本身就慢，省下的额度换来的是每次点开都要等三秒。现在官方（带 token）和备用接口
            // （不带 token，只取公开数据）竞速，谁先回合法 JSON 用谁；
            // token 依旧只在 fetchRaw 里发给 api.github.com，不会落到第三方。
            android.content.Context ctx = null;
            try {
                ctx = GithubApi.AppHolder.ctx();
            } catch (Throwable ignored) {
            }
            for (String host : API_HOSTS) {
                if (url.startsWith(host)) continue;
                // 备用接口被判定坏掉（证书/SNI 出错、连续超时）就不再拿它发车，
                // 日志里 api.kkgithub.com 那 54 条 TLSV1_ALERT_UNRECOGNIZED_NAME 就是白连。
                if (apiBad(host) || (ctx != null && Mirrors.isBad(ctx, host))) continue;
                lines.add(host + url.substring("https://api.github.com".length()));
            }
            // 反代接口：前缀 + 完整地址（只加 3 条，别让一次竞速开出七八个连接）
            int added = 0;
            // 官方线停着的时候把镜像并发放到 5 条：多一条线多一份独立的匿名配额
            int mirrorCap = officialOff ? 5 : 3;
            for (String m : API_MIRRORS) {
                if (added >= mirrorCap || lines.size() >= 6) break;
                String line = m + url;
                if (apiBad(line) || (ctx != null && Mirrors.isBad(ctx, line))) continue;
                if (lines.contains(line)) continue;
                lines.add(line);
                added++;
            }
        } else {
            for (String m : Mirrors.candidates(url, true)) {
                if (!lines.contains(m)) lines.add(m);
                if (lines.size() >= 5) break;
            }
        }

        if (lines.isEmpty()) {
            throw new Exception(ApiCache.hint());
        }

        if (lines.size() == 1) {
            String body = fetch(lines.get(0), tk);
            String t = body == null ? "" : body.trim();
            if (t.startsWith("{") || t.startsWith("[")) {
                ApiCache.put(url, body);
                return body;
            }
            return fallback(url, new Exception("线路返回了非接口内容"));
        }

        final java.util.concurrent.atomic.AtomicReference<String> win =
                new java.util.concurrent.atomic.AtomicReference<>();
        final java.util.concurrent.atomic.AtomicReference<Exception> lastErr =
                new java.util.concurrent.atomic.AtomicReference<>();
        final java.util.concurrent.CountDownLatch latch = new java.util.concurrent.CountDownLatch(1);

        final String token = tk;
        for (final String line : lines) {
            RACE.execute(new Runnable() {
                @Override
                public void run() {
                    if (win.get() != null) return;
                    try {
                        String body = fetch(line, token);
                        String t = body == null ? "" : body.trim();
                        if (t.startsWith("{") || t.startsWith("[")) {
                            if (win.compareAndSet(null, body)) latch.countDown();
                        } else {
                            lastErr.compareAndSet(null, new Exception("线路返回了非接口内容"));
                        }
                    } catch (Exception e) {
                        lastErr.compareAndSet(null, e);
                        markBadLine(line, e);
                    }
                }
            });
        }
        try {
            latch.await(12, java.util.concurrent.TimeUnit.SECONDS);
        } catch (InterruptedException ignored) {
        }
        String body = win.get();
        if (body != null) {
            ApiCache.put(url, body);
            return body;
        }
        Exception e = lastErr.get();
        return fallback(url, e == null ? new Exception("网络不太行，稍后再试") : e);
    }

    /** 线路失败超过阈值就记进「坏线路」表：下次不再白连（SSL/证书/超时算，404 不算）。 */
    private static void markBadLine(String line, Exception e) {
        if (line == null || e == null) return;
        String m = e.getMessage() == null ? "" : e.getMessage();
        boolean broken = m.contains("SSL") || m.contains("TLS") || m.contains("UNRECOGNIZED_NAME")
                || m.contains("Certificate") || e instanceof java.net.UnknownHostException
                || m.contains("timeout") || m.contains("timed out")
                // 镜像自己的 403/429（它那份匿名或令牌配额也打光了）：冷却一条线，换别的线路
                || m.contains("线路 403") || m.contains("线路 429");
        if (!broken) return;
        markApiBad(line);
        try {
            android.content.Context ctx = GithubApi.AppHolder.ctx();
            if (ctx != null) Mirrors.markBad(ctx, line);
        } catch (Throwable ignored) {
        }
    }

    /** 失败日志去重：同一 URL + 同一错误 60 秒内只记一条（并发重试/竞速会把同一条刷几十遍）。 */
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> FAIL_LOGGED =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final long FAIL_LOG_WINDOW = 60 * 1000L;

    private static boolean shouldLogFail(String url, String msg) {
        // key 里不要带「网络失败 581ms」这种耗时：每次都不一样，去重等于没做
        String tail = msg == null ? "" : msg.length() > 40 ? msg.substring(0, 40) : msg;
        String k = url + "|" + tail;
        long now = System.currentTimeMillis();
        Long at = FAIL_LOGGED.get(k);
        if (at != null && now - at < FAIL_LOG_WINDOW) return false;
        FAIL_LOGGED.put(k, now);
        if (FAIL_LOGGED.size() > 400) FAIL_LOGGED.clear();
        return true;
    }

    /**
     * 失败收口：能拿旧缓存就静默顶上（用户看到的是上一次的数据，而不是一个红字报错），
     * 拿不到再把错误抛出去。
     */
    private static String fallback(String url, Exception e) throws Exception {
        String m = e.getMessage() == null ? "" : e.getMessage();
        if (m.contains("限流") || m.contains("rate limit") || m.contains("403")) {
            ApiCache.limit("GitHub 接口限流", 5 * 60 * 1000L);
            String stale = ApiCache.getStale(url);
            if (stale != null) return stale;
            throw new Exception(ApiCache.hint());
        }
        String stale = ApiCache.getStale(url);
        if (stale != null) return stale;
        throw e;
    }

    /** 真正发一次请求：带 token、带 UA，403 限流按 X-RateLimit-Reset 算解封时间。 */
    private static String fetch(String url) throws Exception {
        return fetch(url, "");
    }

    private static String fetch(String url, String token) throws Exception {
        long t0 = System.currentTimeMillis();
        try {
            String body;
            try {
                body = fetchRaw(url, token);
            } catch (com.xunliu.downloader.log.HttpError he) {
                // 2.30.83：令牌失效不该让搜索直接死。先匿名重发一次，成功就照常返回，
                // 界面看不到「请重新登录」；官方匿名也打光了才交给竞速里的镜像线路。
                if (he.httpCode == 401 && token != null && !token.trim().isEmpty()) {
                    com.xunliu.downloader.log.Logx.net(url, 0, 401, "令牌 401，改匿名重发", 401);
                    body = fetchRaw(url, "");
                } else {
                    throw he;
                }
            }
            com.xunliu.downloader.log.Logx.net(url, System.currentTimeMillis() - t0, 200, null);
            return body;
        } catch (Exception e) {
            String m = e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
            // 真实状态码：404 / 403 / 429 / 5xx 才有值，DNS 失败、超时这种是 0（表示没拿到响应）
            int hc = (e instanceof com.xunliu.downloader.log.HttpError)
                    ? ((com.xunliu.downloader.log.HttpError) e).httpCode : 0;
            if (shouldLogFail(url, m)) {
                com.xunliu.downloader.log.Logx.net(url, System.currentTimeMillis() - t0, 0, m, hc);
            }
            throw e;
        }
    }

    /** 真正发请求的那一层（不记日志，避免重试线路时把日志写重）。 */
    private static String fetchRaw(String url, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        // 自更新的「查最新 Release」单列一组短超时（2.16.9）：这条请求失败是静默的，
        // 卡 20 秒没有意义；6s/8s 内拿不到就当这次没查成，30 分钟后再试。
        // 2.30.148：反代接口线（前缀 + https://api.github.com/...）也是小 JSON，
        // 不值得等 12 秒。日志里 90% 的 timeout 都是 12000~15000ms 撞在反代上，
        // 每条白等 12 秒，关注页一次检查十几个仓库就拖到一分钟开外。给它们 6 秒。
        boolean quick = url.contains("/releases/latest") || url.contains("/https://api.github.com");
        c.setConnectTimeout(quick ? 6000 : 8000);
        c.setReadTimeout(quick ? 8000 : 12000);
        c.setInstanceFollowRedirects(true);
        c.setUseCaches(false);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "XunLiu-Android/" + AppConfig.VERSION_NAME);
        // token 只发给官方 api.github.com，绝不发给第三方镜像。
        // 2.30.83 修：反代的 URL 是「前缀 + https://api.github.com/...」，原来用 contains 判断也会命中，
        // 令牌就这么被发给了 gh-proxy —— 既是泄露，也会让反代拿着失效令牌回 401，全线一起 401，
        // 面板就显示成「Token 失效了，请重新登录」。现在按 host 严格比对。
        boolean officialHost = "api.github.com".equals(hostOf(url));
        if (token != null && !token.trim().isEmpty() && officialHost) {
            c.setRequestProperty("Authorization", "Bearer " + token.trim());
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String body = read(in);
        long resetAt = 0;
        int qLimit = 0;
        int qLeft = -1;
        try {
            String reset = c.getHeaderField("X-RateLimit-Reset");
            if (reset != null && !reset.trim().isEmpty()) resetAt = Long.parseLong(reset.trim()) * 1000L;
            // 2.30.52：额度快照（匿名 60 / 令牌 5000），提示里要报真实用量
            String lim = c.getHeaderField("X-RateLimit-Limit");
            String rem = c.getHeaderField("X-RateLimit-Remaining");
            if (lim != null && !lim.trim().isEmpty()) qLimit = Integer.parseInt(lim.trim());
            if (rem != null && !rem.trim().isEmpty()) qLeft = Integer.parseInt(rem.trim());
        } catch (Throwable ignored) {
        }
        c.disconnect();
        // 2.30.346：额度只认官方 api.github.com 回来的头。
        // 镜像 / 反代线路是拿它自己的令牌去转发的，回的 X-RateLimit-Limit 是 5000，
        // 以前这里不分线路照记 —— 未登录时也会闪出「1,986 / 5,000」「已用 3014」这种别人的额度。
        if (qLimit > 0 && officialHost) ApiCache.quota(qLimit, qLeft < 0 ? 0 : qLeft, resetAt);
        boolean official = url.contains("api.github.com/");
        String lowBody = body == null ? "" : body.toLowerCase(Locale.US);
        boolean rateLimited = code == 403 || code == 429;
        if (rateLimited && official && (lowBody.contains("rate limit") || resetAt > 0)) {
            long ms = 5 * 60 * 1000L;
            if (resetAt > 0) {
                long wait = resetAt - System.currentTimeMillis() + 5000L;
                if (wait > 0) ms = Math.min(60 * 60 * 1000L, wait);
            }
            pauseOfficial(ms);
            throw new com.xunliu.downloader.log.HttpError(403, "官方额度用尽，改走镜像线路");
        }
        if (rateLimited) {
            // 镜像站自己的 403（它也被限流了 / 拒绝这个路径）：只算这条线路失败，换个线路继续
            throw new com.xunliu.downloader.log.HttpError(code,
                    "线路 " + (code == 429 ? "429" : "403") + "：" + hostOf(url));
        }
        if (code == 401) {
            if (officialHost) markTokenDead();
            throw new com.xunliu.downloader.log.HttpError(401, "令牌失效（官方 401）");
        }
        if (code == 404) throw new com.xunliu.downloader.log.HttpError(404, "没找到仓库或发布");
        if (code >= 400) {
            String m = "";
            try {
                m = new JSONObject(body).optString("message");
            } catch (Exception ignored) {
            }
            throw new com.xunliu.downloader.log.HttpError(code, m.isEmpty() ? ("HTTP " + code) : m);
        }
        return body == null ? "" : body;
    }

    private static String hostOf(String url) {
        try {
            return new URL(url).getHost();
        } catch (Throwable e) {
            return "未知线路";
        }
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        try {
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
        } finally {
            in.close();
        }
        return new String(bos.toByteArray(), "UTF-8");
    }

    private static String message(Exception e) {
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) return "网络不太行，稍后再试";
        return m;
    }

    private static <T> void ok(final Callback<T> cb, final T data, final String error) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                cb.onResult(data, error);
            }
        });
    }
}
