package com.xunliu.downloader;

import android.content.Context;

/**
 * 公开接口的统一入口：有 token 就走官方直连（带 Authorization，额度 5000 次/小时），
 * 没 token 就走镜像竞速（匿名 60 次/小时）。这样「秒检查」在登录后真正跑得起来。
 */
public final class Gh {

    public interface Cb {
        void on(String body, String error);
    }

    private Gh() {
    }

    public static void get(final Context c, final String path, final Cb cb) {
        get(c, path, false, cb);
    }

    /**
     * 2.30.467：force=true 跳过「命中缓存直接回」这一步（照样写回缓存）。
     * 「我的 GitHub」页 5 分钟 TTL 内点刷新 / 新建或删除仓库后的 reload 以前都命中旧 JSON，
     * 列表和顶部数字根本不更新 —— 这些入口改走 force。
     */
    public static void get(final Context c, final String path, final boolean force, final Cb cb) {
        final Context app = c.getApplicationContext();
        // 带 token 的直连以前完全不走缓存，作者页/资源面板来回进就把 5000 次额度也打薄了；
        // 这里统一过一遍接口缓存，限流或断网时先拿上一次的数据顶上
        final String key = path.startsWith("http") ? path : ("https://api.github.com" + path);
        String hit = force ? null : ApiCache.get(key);
        if (hit != null) {
            cb.on(hit, null);
            return;
        }
        if (GithubApi.hasToken(app)) {
            GithubApi.raw(app, "GET", path, null, new GithubApi.Callback<String>() {
                @Override
                public void onResult(String body, String error) {
                    if (body != null && !body.trim().isEmpty()) {
                        ApiCache.put(key, body);
                        cb.on(body, null);
                    } else {
                        // token 失效 / 直连不通：退回镜像再试一次
                        GithubClient.api(path, new GithubClient.Callback<String>() {
                            @Override
                            public void onResult(String b, String e) {
                                if (b != null && !b.trim().isEmpty()) ApiCache.put(key, b);
                                if (b == null) {
                                    String stale = ApiCache.getStale(key);
                                    if (stale != null) {
                                        cb.on(stale, null);
                                        return;
                                    }
                                }
                                cb.on(b, e);
                            }
                        });
                    }
                }
            });
        } else {
            GithubClient.api(path, new GithubClient.Callback<String>() {
                @Override
                public void onResult(String b, String e) {
                    cb.on(b, e);
                }
            });
        }
    }

    public static boolean limited(String error) {
        if (error == null) return false;
        String e = error.toLowerCase(java.util.Locale.US);
        return e.contains("限流") || e.contains("rate limit") || e.contains("403");
    }
}
