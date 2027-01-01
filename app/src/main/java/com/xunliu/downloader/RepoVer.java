package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 仓库 → 作者最新版本号（tag）的进程内小账本。
 *
 * 资源面板拉到 releases 之后顺手记一笔，列表（搜索页 / 作者页 / 商店）绑定的时候
 * 就能直接显示「本机 v1.2.1 · 可更新 v1.3.0」，不用每张卡片都去请求一次接口
 * ——那才是最容易被限流的做法。
 */
public final class RepoVer {

    private static final int MAX = 300;

    /** 作者没有上传任何可下载资源（release 404 或资产为空）的仓库 → 标记时间。 */
    private static final Map<String, Long> NO_AT = Collections.synchronizedMap(
            new LinkedHashMap<String, Long>());

    /**
     * 「无资源」结论落盘：以前只存在内存里，App 一重启就忘光，于是每次搜索都会把
     * NinebotDebug_iOS / NinebotAllInOne 这类仓库再问一遍（404 各 400ms 以上，
     * 8 个仓库并行也够把「等最慢那条」拉到 1 秒以上）。
     *
     * · 存 "owner/repo|标记时间" 这种字符串集合，读回来过期的直接丢；
     * · 72 小时过期：作者真发了新版本，最多三天后自动重问一次，不会永久误判；
     * · 用户主动点开仓库（RepoSheet）拿到 releases 时会 setNoRes(false) 立刻纠正。
     */
    private static final long NO_RES_TTL = 72 * 60 * 60 * 1000L;
    private static final int NO_RES_MAX = 500;
    private static final String SP_NAME = "repo_ver";
    private static final String KEY_NORES = "nores";
    private static SharedPreferences sp;

    private static final Map<String, String> MAP = Collections.synchronizedMap(
            new LinkedHashMap<String, String>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> eldest) {
                    return size() > MAX;
                }
            });

    private RepoVer() {
    }

    /** 启动时装一次：把落盘的「无资源」结论读回内存。重复调用无副作用。 */
    public static void attach(Context c) {
        if (sp != null || c == null) return;
        try {
            sp = c.getApplicationContext().getSharedPreferences(SP_NAME, Context.MODE_PRIVATE);
            load();
        } catch (Throwable ignored) {
        }
    }

    private static synchronized void load() {
        if (sp == null) return;
        Set<String> raw;
        try {
            raw = sp.getStringSet(KEY_NORES, null);
        } catch (Throwable e) {
            return;
        }
        if (raw == null || raw.isEmpty()) return;
        long now = System.currentTimeMillis();
        int dropped = 0;
        for (String one : raw) {
            if (one == null) continue;
            int bar = one.lastIndexOf('|');
            if (bar <= 0) continue;
            String full = one.substring(0, bar);
            long at;
            try {
                at = Long.parseLong(one.substring(bar + 1));
            } catch (Throwable e) {
                continue;
            }
            if (now - at > NO_RES_TTL) {
                dropped++;
                continue;
            }
            NO_AT.put(full.toLowerCase(java.util.Locale.US), at);
        }
        if (dropped > 0) save();
    }

    private static synchronized void save() {
        if (sp == null) return;
        Set<String> out = new HashSet<>();
        long now = System.currentTimeMillis();
        for (Map.Entry<String, Long> e : new ArrayList<>(NO_AT.entrySet())) {
            long at = e.getValue() == null ? now : e.getValue();
            if (now - at > NO_RES_TTL) continue;
            out.add(e.getKey() + "|" + at);
        }
        try {
            sp.edit().putStringSet(KEY_NORES, out).apply();
        } catch (Throwable ignored) {
        }
    }

    public static void set(String full, String tag) {
        if (TextUtils.isEmpty(full) || TextUtils.isEmpty(tag)) return;
        MAP.put(full.toLowerCase(java.util.Locale.US), tag);
    }

    /** 标记「这个仓库没有可下载的资源」（作者只写了代码，没传 release 文件）。 */
    public static void setNoRes(String full, boolean none) {
        if (TextUtils.isEmpty(full)) return;
        String k = full.toLowerCase(java.util.Locale.US);
        if (none) {
            NO_AT.put(k, System.currentTimeMillis());
            // 超过上限就丢最早的一批（LinkedHashMap 插入序），避免无限长
            if (NO_AT.size() > NO_RES_MAX) {
                List<String> keys = new ArrayList<>(NO_AT.keySet());
                for (int i = 0; i < keys.size() - NO_RES_MAX; i++) NO_AT.remove(keys.get(i));
            }
            save();
        } else {
            if (NO_AT.remove(k) != null) save();
        }
    }

    /** 已确认无资源的仓库数量（排查日志用）。 */
    public static int noResSize() {
        return NO_AT.size();
    }

    public static boolean noRes(String full) {
        if (TextUtils.isEmpty(full)) return false;
        String k = full.toLowerCase(java.util.Locale.US);
        Long at = NO_AT.get(k);
        if (at == null) {
            // 2.30.143：写的地方（RepoSheet）带平台前缀 github.com/o/r，读的地方（首页/作者主页的
            // StoreAdapter）只传 o/r —— 两边键对不上，标记永远读不到。这里两种都认。
            if (!k.startsWith("github.com/") && !k.startsWith("gitee.com/")) {
                at = NO_AT.get("github.com/" + k);
                if (at == null) at = NO_AT.get("gitee.com/" + k);
            }
        }
        if (at == null) return false;
        if (System.currentTimeMillis() - at > NO_RES_TTL) {   // 过期自动重新问
            NO_AT.remove(k);
            NO_AT.remove("github.com/" + k);
            NO_AT.remove("gitee.com/" + k);
            save();
            return false;
        }
        return true;
    }

    /** 最新 tag：先看缓存，再看关注记录（关注过的作者一定有 latestTag）。 */
    public static String tag(Context c, String full) {
        if (TextUtils.isEmpty(full)) return "";
        String hit = MAP.get(full.toLowerCase(java.util.Locale.US));
        if (!TextUtils.isEmpty(hit)) return hit;
        try {
            Follows.Item it = Follows.find(c, full);
            if (it != null && !TextUtils.isEmpty(it.latestTag)) return it.latestTag;
        } catch (Throwable ignored) {
        }
        return "";
    }

    public static int size() {
        return MAP.size();
    }
}
