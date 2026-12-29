package com.xunliu.downloader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Collections;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 仓库「累计下载量」的懒加载。
 *
 * 为什么要单独一个类：GitHub 的搜索接口不返回下载量，参考软件（GitApps）是自建后端索引里带的，
 * 我们没服务器，只能按需问一次 /repos/{full}/releases，把近 20 个版本的资产 download_count 加起来
 * 当作「真实下限」（和参考软件的口径一致：不拿缺失冒充 0）。
 *
 * 三条纪律：
 *  · 只为首屏那几条补，不是每行都发请求（匿名配额 60 次/小时，一屏十几行就废了）；
 *  · 单线程串行 + 结果落盘缓存 12 小时，同一条仓库不会反复问；
 *  · 拿不到就保持 -1，卡片上直接不显示这枚标签 —— 不显示比显示假数据好。
 */
final class DlStat {

    private static final String FILE = "xunliu_dlstat";
    private static final long TTL = 12 * 3600 * 1000L;
    private static final int PAGES = 20;

    private static final ExecutorService Q = Executors.newSingleThreadExecutor();
    private static final Set<String> BUSY = Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private DlStat() {
    }

    /** 已缓存且没过期就返回总下载量，否则 -1。 */
    static int get(Context c, String full) {
        if (c == null || full == null || full.isEmpty()) return -1;
        try {
            String v = c.getApplicationContext()
                    .getSharedPreferences(FILE, Context.MODE_PRIVATE)
                    .getString("d_" + full, "");
            if (v == null || v.isEmpty()) return -1;
            int bar = v.indexOf('|');
            if (bar <= 0) return -1;
            long ts = Long.parseLong(v.substring(bar + 1));
            if (System.currentTimeMillis() - ts > TTL) return -1;
            int n = Integer.parseInt(v.substring(0, bar));
            return n > 0 ? n : -1;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** 外部（{@link RepoStats}）拿到总数后写回同一份缓存，两个类不各存一套。 */
    static void put(Context c, String full, int total) {
        if (c == null || full == null || full.isEmpty() || total <= 0) return;
        try {
            c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE)
                    .edit().putString("d_" + full, total + "|" + System.currentTimeMillis()).apply();
        } catch (Throwable ignored) {
        }
    }

    /**
     * 后台补一条仓库的下载量，回来后把结果写进缓存；成功的话在主线程回调 done（一般是「重绑这一行」）。
     * 同一个仓库并发调用只会真正发一次请求。
     */
    static void fetch(final Context c, final String full, final Runnable done) {
        if (c == null || full == null || full.isEmpty()) return;
        if (get(c, full) >= 0) return;
        if (!BUSY.add(full)) return;
        final Context app = c.getApplicationContext();
        Q.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    GithubClient.api("/repos/" + full + "/releases?per_page=" + PAGES,
                            new GithubClient.Callback<String>() {
                                @Override
                                public void onResult(String body, String error) {
                                    BUSY.remove(full);
                                    int total = sum(body);
                                    if (total <= 0) return;
                                    try {
                                        app.getSharedPreferences(FILE, Context.MODE_PRIVATE)
                                                .edit()
                                                .putString("d_" + full, total + "|" + System.currentTimeMillis())
                                                .apply();
                                    } catch (Throwable ignored) {
                                    }
                                    if (done != null) MAIN.post(done);
                                }
                            });
                } catch (Throwable e) {
                    BUSY.remove(full);
                }
            }
        });
    }

    /** 汇总近 N 个版本的资产下载量；没有任何可下载资产就返回 0。 */
    private static int sum(String body) {
        if (body == null || body.isEmpty()) return 0;
        try {
            JSONArray arr = new JSONArray(body);
            int total = 0;
            for (int i = 0; i < arr.length(); i++) {
                JSONObject rel = arr.optJSONObject(i);
                if (rel == null) continue;
                JSONArray assets = rel.optJSONArray("assets");
                if (assets == null) continue;
                for (int k = 0; k < assets.length(); k++) {
                    JSONObject a = assets.optJSONObject(k);
                    if (a == null) continue;
                    total += Math.max(0, a.optInt("download_count"));
                }
            }
            return total;
        } catch (Throwable ignored) {
            return 0;
        }
    }
}
