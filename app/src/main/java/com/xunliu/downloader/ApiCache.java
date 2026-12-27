package com.xunliu.downloader;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 接口层的小缓存 + 限流闸门。
 *
 * 为什么需要它：GitHub 匿名接口只有 60 次/小时（同一个出口 IP 共享），
 * 而软件里首页推荐、搜索、作者页、关注检查会反复问同一批地址；
 * 每问一次都算一次额度，一多就必然「接口限流」。
 *
 * 这里做三件事：
 *  · 同样的 URL 在 TTL 内只真正请求一次（其余直接回缓存）；
 *  · 被限流之后先拦一段时间（限流期内直接回旧缓存，没有缓存就明确告诉你几分钟后恢复），
 *    而不是继续硬打把额度耗到底；
 *  · 限流期满自动放开，不需要重启软件。
 */
final class ApiCache {

    /** 条数上限（原 240）。光有条数不够：一条搜索 JSON 就可能 100KB+，所以再加总字节预算。 */
    private static final int MAX = 160;
    /** 总字节预算：6MB（原文都是 JSON 字符串，UTF-16 堆占按字符算，≈12MB 上限，这里留余量）。 */
    private static final long MAX_BYTES = 6 * 1024 * 1024L;
    /** 单条太大就不进缓存（进了一进一出就把预算挤干净），但仍然照常返回给调用方。 */
    private static final int MAX_BODY = 192 * 1024;

    private static final class Rec {
        String body;
        long at;
        long ttl;
    }

    private static final Map<String, Rec> MAP =
            new LinkedHashMap<String, Rec>(64, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(java.util.Map.Entry<String, Rec> eldest) {
                    return size() > MAX;
                }
            };

    private static long totalBytes = 0;
    private static long limitedUntil = 0;
    private static String limitedReason = "";

    private ApiCache() {
    }

    /** 不同接口给不同 TTL：搜索这类变化慢的给长一点，发布信息给 3 分钟。 */
    static long ttlOf(String url) {
        if (url == null) return 60 * 1000L;
        String u = url.toLowerCase(java.util.Locale.US);
        if (u.contains("/search/")) return 10 * 60 * 1000L;
        if (u.contains("/releases")) return 3 * 60 * 1000L;
        if (u.contains("/events")) return 2 * 60 * 1000L;
        if (u.contains("/users/")) return 30 * 60 * 1000L;
        if (u.contains("/repos/")) return 5 * 60 * 1000L;
        return 5 * 60 * 1000L;
    }

    static synchronized String get(String key) {
        Rec e = MAP.get(key);
        if (e == null) return null;
        if (System.currentTimeMillis() - e.at > e.ttl) return null;
        return e.body;
    }

    /** 过期也认（限流 / 断网时用来兜底，比直接报错好）。 */
    static synchronized String getStale(String key) {
        Rec e = MAP.get(key);
        if (e == null) return null;
        if (System.currentTimeMillis() - e.at > 6 * 60 * 60 * 1000L) return null;
        return e.body;
    }

    /** 同一类接口里随便哪条旧数据（比如上一轮的推荐、上一次的搜索），断流时拿来顶着用。 */
    static synchronized String any(String prefix) {
        long best = 0;
        String body = null;
        for (Map.Entry<String, Rec> en : MAP.entrySet()) {
            if (!en.getKey().startsWith(prefix)) continue;
            if (en.getValue().at > best) {
                best = en.getValue().at;
                body = en.getValue().body;
            }
        }
        if (body != null && System.currentTimeMillis() - best > 24 * 60 * 60 * 1000L) return null;
        return body;
    }

    static synchronized void put(String key, String body) {
        if (key == null || body == null || body.trim().isEmpty()) return;
        if (body.length() > MAX_BODY) return;   // 超大 JSON 不缓存，避免把预算吃光
        Rec old = MAP.remove(key);
        if (old != null) totalBytes -= bytesOf(old.body);
        Rec e = new Rec();
        e.body = body;
        e.at = System.currentTimeMillis();
        e.ttl = ttlOf(key);
        MAP.put(key, e);
        totalBytes += bytesOf(body);
        evictUntilFit();
    }

    private static long bytesOf(String s) {
        return s == null ? 0 : (long) s.length() * 2L;   // Java 字符串按 UTF-16 估
    }

    /** 超预算就从最久未用的开始丢（LinkedHashMap 是访问序）。 */
    private static void evictUntilFit() {
        java.util.Iterator<Map.Entry<String, Rec>> it = MAP.entrySet().iterator();
        while (totalBytes > MAX_BYTES && it.hasNext()) {
            Map.Entry<String, Rec> en = it.next();
            totalBytes -= bytesOf(en.getValue().body);
            it.remove();
        }
    }

    /** 当前缓存占用字节（内存与存储详情用）。 */
    static synchronized long bytes() {
        return totalBytes;
    }

    static synchronized int count() {
        return MAP.size();
    }

    /** 主动缩水：丢掉最久未用的，直到 ≤ bytes。返回释放的字节。 */
    static synchronized long trim(long keepBytes) {
        long before = totalBytes;
        java.util.Iterator<Map.Entry<String, Rec>> it = MAP.entrySet().iterator();
        while (totalBytes > Math.max(0, keepBytes) && it.hasNext()) {
            Map.Entry<String, Rec> en = it.next();
            totalBytes -= bytesOf(en.getValue().body);
            it.remove();
        }
        return Math.max(0, before - totalBytes);
    }

    /** 全清（手动「回收列表内存」用）。 */
    static synchronized void clear() {
        MAP.clear();
        totalBytes = 0;
    }

    static synchronized void limit(String reason, long ms) {
        long until = System.currentTimeMillis() + Math.max(30 * 1000L, ms);
        if (until > limitedUntil) {
            limitedUntil = until;
            limitedReason = reason == null ? "" : reason;
        }
    }

    static synchronized boolean limited() {
        return System.currentTimeMillis() < limitedUntil;
    }

    /** 还剩多少秒解封（给提示文案用）。 */
    static synchronized int leftSeconds() {
        long left = limitedUntil - System.currentTimeMillis();
        return left <= 0 ? 0 : (int) (left / 1000);
    }

    static synchronized String reason() {
        return limitedReason == null ? "" : limitedReason;
    }

    static synchronized void clearLimit() {
        limitedUntil = 0;
        limitedReason = "";
    }

    static synchronized int size() {
        return MAP.size();
    }
}
