package com.xunliu.downloader;

import android.content.Context;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 下载量统计：GitHub 没有「按下载量搜索」的接口，只能逐个仓库把 releases 里各资产的
 * download_count 加起来。这里按仓库缓存，一次最多统计 12 个，够排序用也不至于把额度打光。
 */
final class Dl {

    /** 仓库 → 下载量。有上限：逛几百个仓库也不会无限长（超了直接清空，反正能重算）。 */
    private static final Map<String, Integer> CACHE = new HashMap<>();
    private static final int CACHE_MAX = 500;
    private static final java.util.Set<String> BUSY = new java.util.HashSet<>();

    private Dl() {
    }

    interface Done {
        void onDone();
    }

    static synchronized void clear() {
        CACHE.clear();
    }

    static int of(String full) {
        Integer v = CACHE.get(full);
        return v == null ? -1 : v;
    }

    /** 2.30.163：现在有没有下载在跑（预加载要给它让路）。 */
    static synchronized boolean busy() {
        return !BUSY.isEmpty();
    }

    static boolean ready(List<Repo> items) {
        for (Repo r : items) {
            if (CACHE.containsKey(r.fullName)) continue;
            return false;
        }
        return true;
    }

    /** 并行最多 3 条，统计完回调（主线程）。 */
    static void fill(final Context ctx, final List<Repo> items, final int cap, final Done done) {
        final java.util.concurrent.atomic.AtomicInteger left =
                new java.util.concurrent.atomic.AtomicInteger(0);
        final java.util.concurrent.atomic.AtomicInteger idx =
                new java.util.concurrent.atomic.AtomicInteger(0);
        final int total = Math.min(items.size(), cap);
        for (int i = 0; i < total; i++) {
            if (CACHE.containsKey(items.get(i).fullName)) continue;
            left.incrementAndGet();
        }
        if (left.get() == 0) {
            if (done != null) done.onDone();
            return;
        }
        Runnable worker = new Runnable() {
            @Override
            public void run() {
                while (true) {
                    int i = idx.getAndIncrement();
                    if (i >= total) return;
                    final Repo r = items.get(i);
                    if (CACHE.containsKey(r.fullName)) continue;
                    if (!BUSY.add(r.fullName)) continue;
                    Gh.get(ctx, "https://api.github.com/repos/" + r.fullName
                            + "/releases?per_page=100", new Gh.Cb() {
                        @Override
                        public void on(String body, String error) {
                            int sum = 0;
                            try {
                                if (body != null) {
                                    JSONArray arr = new JSONArray(body);
                                    for (int k = 0; k < arr.length(); k++) {
                                        JSONObject rel = arr.optJSONObject(k);
                                        if (rel == null) continue;
                                        JSONArray as = rel.optJSONArray("assets");
                                        if (as == null) continue;
                                        for (int m = 0; m < as.length(); m++) {
                                            JSONObject a = as.optJSONObject(m);
                                            if (a != null) sum += a.optInt("download_count");
                                        }
                                    }
                                }
                            } catch (Exception ignored) {
                            }
                            if (CACHE.size() >= CACHE_MAX) CACHE.clear();
                            CACHE.put(r.fullName, sum);
                            r.downloads = sum;
                            BUSY.remove(r.fullName);
                            if (left.decrementAndGet() == 0 && done != null) done.onDone();
                        }
                    });
                }
            }
        };
        for (int i = 0; i < 3; i++) {
            new Thread(worker).start();
        }
    }
}
