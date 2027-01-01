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
    // 2.30.52：把 GitHub 回的额度快照存下来，提示里就能报「已用 X/Y」而不是只写死 60/5000
    private static int quotaLimit = 0;
    private static int quotaLeft = 0;
    private static long quotaAt = 0;
    /** 2.30.344：额度重置时刻（X-RateLimit-Reset 转毫秒）。 */
    private static long quotaResetAt = 0;
    /** 2.30.345：这份快照是谁的（令牌指纹 / anon）—— 换号或退出后旧数字不能顶着显示。 */
    private static String quotaOwner = "";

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

    /**
     * 2.30.342：GitHub 接口的缓存键按「当前令牌指纹」分桶。
     * 以前只按 URL 存 —— 换账号之后 /user、/user/repos 直接命中上一个账号的响应，
     * 页面上就顶着陌生人头像、陌生人资料和别人的仓库（点开头像进作者页却是本人）。
     */
    /** 2.30.345：当前身份指纹 —— 有令牌取令牌 hash，没令牌是 anon。 */
    private static String authTag() {
        String tk = "";
        try {
            android.content.Context c = GithubApi.AppHolder.ctx();
            if (c != null) tk = GithubApi.token(c);
        } catch (Throwable ignored) {
        }
        if (tk == null) tk = "";
        tk = tk.trim();
        return tk.isEmpty() ? "anon" : Integer.toHexString(tk.hashCode());
    }

    private static String scoped(String key) {
        if (key == null || !key.startsWith("https://api.github.com/")) return key;
        String tag = authTag();
        if ("anon".equals(tag)) return key;
        return key + "#t" + tag;
    }

    static synchronized String get(String key) {
        key = scoped(key);
        Rec e = MAP.get(key);
        if (e == null) return null;
        if (System.currentTimeMillis() - e.at > e.ttl) return null;
        return e.body;
    }

    /** 过期也认（限流 / 断网时用来兜底，比直接报错好）。 */
    static synchronized String getStale(String key) {
        key = scoped(key);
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
        key = scoped(key);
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

    /** 2.30.342：按前缀丢条目（换账号 / 退出登录时清掉「我的」那几条，别把上个账号的 /user 留给下一位）。 */
    static synchronized void dropByPrefix(String prefix) {
        if (prefix == null || prefix.isEmpty()) return;
        java.util.Iterator<Map.Entry<String, Rec>> it = MAP.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Rec> en = it.next();
            if (en.getKey().startsWith(prefix)) {
                totalBytes -= bytesOf(en.getValue().body);
                it.remove();
            }
        }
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

    /** 每次请求回来记一次额度（X-RateLimit-Limit / X-RateLimit-Remaining）。 */
    static synchronized void quota(int limit, int left) {
        quota(limit, left, 0L);
    }

    /** 2.30.344：多记一个重置时刻（X-RateLimit-Reset，毫秒）。 */
    static synchronized void quota(int limit, int left, long resetAtMs) {
        if (limit <= 0) return;
        // 2.30.346：本机没令牌时口径只能是匿名 60，来了个上千的上限说明是别人身份的回包，丢掉
        if ("anon".equals(authTag()) && limit > 100) return;
        quotaLimit = limit;
        quotaLeft = Math.max(0, left);
        quotaAt = System.currentTimeMillis();
        if (resetAtMs > 0) quotaResetAt = resetAtMs;
        quotaOwner = authTag();
    }

    /** 2.30.344：最近一次额度快照 {limit, left, resetAt(ms), at(ms)}；没抓过 limit=0。 */
    static synchronized long[] quotaSnap() {
        // 2.30.345：快照不是当前这个身份的（换号 / 退出登录）就当没有 ——
        // 否则未登录页会先闪一下登录时那串 4,998，再跳回 0/60。
        if (!authTag().equals(quotaOwner)) return new long[]{0, 0, 0, 0};
        return new long[]{quotaLimit, quotaLeft, quotaResetAt, quotaAt};
    }

    /** 有没有令牌额度（最近一次请求带令牌时 GitHub 给的上限是 5000，匿名是 60）。 */
    static synchronized boolean hasTokenQuota() {
        return quotaLimit >= 1000;
    }

    /** 「已用 1234/5000」这种一行；没拿到过快照就回空串。 */
    static synchronized String usage() {
        if (quotaLimit <= 0 || System.currentTimeMillis() - quotaAt > 30 * 60 * 1000L) return "";
        return "已用 " + (quotaLimit - quotaLeft) + "/" + quotaLimit;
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

    /**
     * 2.30.50：限流统一文案。以前各页面各写一句（「等 1 分钟再搜」「网络限流，点换一批重试」），
     * 用户根本不知道还剩多久、也不知道加 Token 就能解决。现在只有这一份口径。
     */
    static String hint() {
        int left = leftSeconds();
        String used = usage();
        boolean tk = hasTokenQuota() || tiedToken();
        if (left <= 0) return "GitHub 接口限流已恢复，可以再试";
        int min = Math.max(1, (left + 59) / 60);
        if (tk) {
            // 已绑定令牌还报限流：那是令牌自己的 5000 次打完了，不能再劝他「去填令牌」
            return "GitHub 接口限流 · 约 " + min + " 分钟后自动恢复"
                    + "（令牌额度 " + (used.isEmpty() ? "5000 次/小时" : used) + "，已用尽；换一个令牌可立刻恢复）";
        }
        return "GitHub 接口限流 · 约 " + min + " 分钟后自动恢复"
                + "（匿名每小时 60 次" + (used.isEmpty() ? "" : "，" + used) + "；到「我的 GitHub」绑定令牌可提到 5000 次/小时）";
    }

    /** 本机有没有绑令牌（给文案判口径用，不引入网络依赖）。 */
    private static boolean tiedToken() {
        try {
            android.content.Context c = GithubApi.AppHolder.ctx();
            return c != null && GithubApi.hasToken(c);
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 一行短版（塞进标题下面那一行 hint 用）。 */
    static String shortHint() {
        int left = leftSeconds();
        if (left <= 0) return "限流已恢复";
        int min = Math.max(1, (left + 59) / 60);
        return "接口限流 · 约 " + min + " 分钟后恢复" + (tiedToken() ? " · 换令牌" : " · 绑令牌可解");
    }

    static synchronized void clearLimit() {
        limitedUntil = 0;
        limitedReason = "";
    }

    static synchronized int size() {
        return MAP.size();
    }
}
