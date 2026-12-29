package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayDeque;
import java.util.Collections;
import java.util.HashSet;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 仓库的「星标 / 下载量 / 最新版本」三件套补齐（2.26.0）。
 *
 * 为什么要有它：搜索接口只回星标，不回下载量；最新版本要单独问 releases。
 * 以前下载量只给首屏前 8 条补、最新版只给前 6 条补，于是「大部分卡片只有一个名字」——
 * 用户看到的就是「星数/下载数/版本号大部分都看不到」。
 *
 * 现在的规矩：
 *  · 每次绑定一行都登记一次（去重表 + 12 小时缓存兜住，重复行不会重复发请求）；
 *  · 单线程串行、每条间隔 260ms，并发上限 2 —— 不把接口配额一次打空；
 *  · 星标只为「搜索没给」的仓库补（GET /repos/{full}）；下载量 + 最新版用
 *    GET /repos/{full}/releases?per_page=8 一次拿全（tag 取第一个非草稿版本，下载量按资产累加）；
 *  · 走的是既定通道（GithubClient.api：官方 + 反代 + 备用接口竞速、5 分钟缓存、限流保护）；
 *  · 拿到就落盘（TTL 12 小时），拿不到保持未知 —— 不显示比显示假数字好。
 */
final class RepoStats {

    private static final String FILE = "xunliu_repostat";
    private static final long TTL = 12 * 3600 * 1000L;
    private static final int PAGES = 8;           // 只看最近 8 个版本，足够算「累计下限」
    private static final int MAX_CONCURRENT = 2;
    private static final long GAP_MS = 260;
    /** 一次会话最多补多少条：50 行一屏全登记会把匿名配额（60 次/小时/IP）打空，
     *  超过就先停在缓存里，等下一次进页面接着补。 */
    private static final int MAX_SESSION = 40;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<Repo> QUEUE = new ArrayDeque<>();
    private static final Set<String> SEEN = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static int inflight = 0;
    private static boolean pumping = false;

    private RepoStats() {
    }

    // ---------------------------------------------------------------- 读缓存

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static int num(Context c, String key) {
        try {
            String v = sp(c).getString(key, "");
            if (TextUtils.isEmpty(v)) return -1;
            int bar = v.indexOf('|');
            if (bar <= 0) return -1;
            long ts = Long.parseLong(v.substring(bar + 1));
            if (System.currentTimeMillis() - ts > TTL) return -1;
            return Integer.parseInt(v.substring(0, bar));
        } catch (Throwable t) {
            return -1;
        }
    }

    private static String str(Context c, String key) {
        try {
            String v = sp(c).getString(key, "");
            if (TextUtils.isEmpty(v)) return "";
            int bar = v.indexOf('|');
            if (bar <= 0) return "";
            long ts = Long.parseLong(v.substring(bar + 1));
            if (System.currentTimeMillis() - ts > TTL) return "";
            return v.substring(0, bar);
        } catch (Throwable t) {
            return "";
        }
    }

    static int stars(Context c, String full) {
        if (c == null || TextUtils.isEmpty(full)) return -1;
        return num(c, "s_" + full);
    }

    static int downloads(Context c, String full) {
        if (c == null || TextUtils.isEmpty(full)) return -1;
        return num(c, "d_" + full);
    }

    static String tag(Context c, String full) {
        if (c == null || TextUtils.isEmpty(full)) return "";
        return str(c, "t_" + full);
    }

    // ---------------------------------------------------------------- 补齐队列

    /** 登记一条仓库；三样都已知且没过期就什么都不做。done 在主线程回调（通常是「重绑这一行」）。 */
    static void ensure(final Context c, final Repo r, final Runnable done) {
        if (c == null || r == null || TextUtils.isEmpty(r.fullName) || r.isGitee()) return;
        final String full = r.fullName;
        boolean enough = (r.stars > 0 || stars(c, full) > 0)
                && (r.downloads >= 0 || downloads(c, full) >= 0 || DlStat.get(c, full) >= 0)
                && (!TextUtils.isEmpty(RepoVer.tag(c, full)) || !TextUtils.isEmpty(tag(c, full)));
        if (enough) return;
        if (SEEN.size() >= MAX_SESSION) return;                  // 配额保护：一次会话最多补 40 条
        if (!SEEN.add(full.toLowerCase(java.util.Locale.US))) return;
        Repo copy = new Repo();
        copy.fullName = r.fullName;
        copy.name = r.name;
        copy.owner = r.owner;
        copy.stars = r.stars;
        copy.downloads = r.downloads;
        QUEUE.addLast(copy);
        if (done != null) {
            // 把它和这一行绑在一起：回来时统一刷一次（避免每行一个 Runnable 排一堆）
            PENDING.put(full, done);
        }
        pump(c.getApplicationContext());
    }

    private static final java.util.Map<String, Runnable> PENDING = new ConcurrentHashMap<>();

    private static void pump(final Context app) {
        if (pumping) return;
        pumping = true;
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (inflight >= MAX_CONCURRENT) {
                    pumping = false;
                    return;
                }
                final Repo r = QUEUE.pollFirst();
                if (r == null) {
                    pumping = false;
                    return;
                }
                // 同一时刻最多 2 条；做完后隔 260ms 再放下一条（单线程串行 + 间隔）
                step(app, r, true);
            }
        }, GAP_MS);
    }

    /** step 1：星标（搜索没给才问）→ step 2：releases（tag + 下载量）→ 落盘 + 通知 UI。 */
    private static void step(final Context app, final Repo r, final boolean needStars) {
        inflight++;
        if (needStars && r.stars <= 0) {
            GithubClient.api("/repos/" + r.fullName, new GithubClient.Callback<String>() {
                @Override
                public void onResult(String body, String error) {
                    try {
                        if (!TextUtils.isEmpty(body)) {
                            JSONObject o = new JSONObject(body);
                            int st = o.optInt("stargazers_count");
                            if (st > 0) {
                                r.stars = st;
                                put(app, "s_" + r.fullName, st + "|" + System.currentTimeMillis());
                            }
                        }
                    } catch (Throwable ignored) {
                    }
                    step2(app, r);
                }
            });
        } else {
            step2(app, r);
        }
    }

    private static void step2(final Context app, final Repo r) {
        GithubClient.api("/repos/" + r.fullName + "/releases?per_page=" + PAGES,
                new GithubClient.Callback<String>() {
                    @Override
                    public void onResult(String body, String error) {
                        String latest = "";
                        int total = 0;
                        try {
                            if (!TextUtils.isEmpty(body) && body.trim().startsWith("[")) {
                                JSONArray arr = new JSONArray(body);
                                for (int i = 0; i < arr.length(); i++) {
                                    JSONObject rel = arr.optJSONObject(i);
                                    if (rel == null || rel.optBoolean("draft")) continue;
                                    String t = rel.optString("tag_name", "");
                                    if (latest.isEmpty() && !TextUtils.isEmpty(t) && !rel.optBoolean("prerelease")) {
                                        latest = t;
                                    }
                                    JSONArray assets = rel.optJSONArray("assets");
                                    if (assets == null) continue;
                                    for (int k = 0; k < assets.length(); k++) {
                                        JSONObject a = assets.optJSONObject(k);
                                        if (a == null) continue;
                                        total += Math.max(0, a.optInt("download_count"));
                                    }
                                }
                            }
                        } catch (Throwable ignored) {
                        }
                        long now = System.currentTimeMillis();
                        if (!TextUtils.isEmpty(latest)) {
                            put(app, "t_" + r.fullName, latest + "|" + now);
                            try {
                                RepoVer.set(r.host() + "/" + r.fullName, latest);
                            } catch (Throwable ignored) {
                            }
                        }
                        if (total > 0) {
                            put(app, "d_" + r.fullName, total + "|" + now);
                            try {
                                DlStat.put(app, r.fullName, total);
                            } catch (Throwable ignored) {
                            }
                            r.downloads = total;
                        }
                        finish(r);
                    }
                });
    }

    private static void put(Context app, String key, String value) {
        try {
            sp(app).edit().putString(key, value).apply();
        } catch (Throwable ignored) {
        }
    }

    private static void finish(Repo r) {
        inflight--;
        Runnable done = PENDING.remove(r.fullName);
        if (done != null) MAIN.post(done);
        pumping = false;
        // 队列还有就继续（保持串行 + 间隔）
        if (!QUEUE.isEmpty()) {
            final Context app = GithubApi.AppHolder.ctx();
            if (app != null) pump(app);
        }
    }

    /** 换一批 / 换页面时清掉去重表，让同一批仓库能重新补一次（缓存仍然生效，不会真发请求）。 */
    static void reset() {
        QUEUE.clear();
        SEEN.clear();
        PENDING.clear();
    }
}
