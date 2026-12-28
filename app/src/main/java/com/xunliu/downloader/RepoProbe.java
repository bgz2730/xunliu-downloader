package com.xunliu.downloader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.TextUtils;

import com.xunliu.downloader.log.Logx;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 批量「补问作者最新发布」的收口器。
 *
 * 以前是一口气给 6 个仓库各发一次 release 请求，谁先回来谁就 notifyDataSetChanged() 一次：
 * 一次搜索 5 个 404 就是 5 次整表刷新 + 5 次 404 二次请求，主线程直接被打出 1.6 秒的卡顿。
 *
 * 现在的规矩：
 * · 并发上限 4（GithubClient 自己的线程池也是 3，别互相抢）；
 * · 每个仓库只问一次，确认无资源（404）也视为**正常结果**，不再重复问；
 * · 结果先记账，120ms 内的所有结果合并成**一次** onBatch()，UI 只刷一遍；
 * · **一轮补问总时长上限 1.5 秒**：到点就用已有结果收工，剩下的不再发出去，
 *   绝不因为某一个仓库慢（日志里 1167ms / 790ms 那种）把「搜索结果」按住不放；
 * · 全部在主线程回调（GithubClient 的 ok() 已经 post 到主线程），不在回调里做重活。
 */
public final class RepoProbe {

    private static final int MAX_CONCURRENT = 4;
    private static final long FLUSH_MS = 120;
    /**
     * 一轮补问的总时长上限。搜索接口本身回来之后，标签只是「锦上添花」，
     * 到点还没问到的仓库就不等了 —— 等它不如让用户先看到结果、先点进去。
     * 2.20.1 从 1.5s 放宽到 2.5s：日志里 probe.expire 到点时 done 1/2、inflight 1，
     * 说明是卡在最后一个请求上被硬截断，而不是仓库真的没资源；多给 1 秒通常就补齐了。
     */
    private static final long TOTAL_MS = 2500;

    /** UI 侧只需要一句 notifyDataSetChanged()。 */
    public interface Batch {
        void onBatch();
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayDeque<Repo> QUEUE = new ArrayDeque<>();
    private static final Set<String> SEEN = new HashSet<>();
    private static int inflight = 0;
    private static boolean dirty = false;
    private static boolean flushScheduled = false;
    private static Batch batch;
    private static Context appCtx;
    /** 本轮补问属于哪一次操作（搜索 / 打开作者页）；空串表示不串线。 */
    private static String flowId = "";
    /** 本轮收工后要通知谁（搜索流程要等补问收工才能打 flow.search.end）。 */
    private static Runnable onFinish;

    // ── 本轮统计（只为了日志能自己说明白，不影响业务） ──
    private static int gen = 0;          // 轮次号：上一轮的迟到回调不许改本轮的统计
    private static long roundStart = 0;
    private static long deadline = 0;
    private static boolean expired = false;
    private static boolean finished = false;
    private static int total = 0;        // 本轮计划补问几个
    private static int done = 0;         // 已经回来的
    private static int hit = 0;          // 问到了 tag
    private static int none = 0;         // 确认无资源
    private static int dropped = 0;      // 到点还没发出去的
    private static int skippedCached = 0; // 因为「已知无资源」直接跳过的

    private RepoProbe() {
    }

    /**
     * @param limit 本次最多问几个（搜索结果只补前几条，别把额度打空）
     */
    public static void run(Context ctx, List<Repo> repos, int limit, Batch b) {
        run(ctx, repos, limit, b, "", null);
    }

    /**
     * 带 flowId 和「收工通知」的版本。
     *
     * @param flowId   这一轮补问属于哪次操作（搜索 / 作者页）；传空串就不串线
     * @param finished 本轮结束（正常收工 / 超时收工 / 一个都不用问）时回调一次，主线程；
     *                 搜索流程用它把 flow.search.end 放到补问之后
     */
    public static void run(Context ctx, List<Repo> repos, int limit, Batch b,
                           String flowId, Runnable onDone) {
        if (ctx == null || repos == null || repos.isEmpty()) {
            if (onDone != null) onDone.run();
            return;
        }
        RepoProbe.flowId = flowId == null ? "" : flowId;
        onFinish = onDone;
        appCtx = ctx.getApplicationContext();
        RepoVer.attach(appCtx);          // 落盘的「无资源」结论要先回内存，下面才好跳过
        batch = b;
        gen++;
        final int myGen = gen;
        roundStart = SystemClock.uptimeMillis();
        deadline = roundStart + TOTAL_MS;
        expired = false;
        finished = false;
        total = done = hit = none = dropped = skippedCached = 0;

        int n = 0;
        for (Repo r : repos) {
            if (n >= limit) break;
            if (r == null || TextUtils.isEmpty(r.fullName)) continue;
            if (!TextUtils.isEmpty(RepoVer.tag(ctx, r.fullName))) continue;   // 已经知道最新版
            if (RepoVer.noRes(r.fullName)) {                                  // 已经确认没资源：不发请求
                skippedCached++;
                continue;
            }
            if (!SEEN.add(r.fullName.toLowerCase(java.util.Locale.US))) continue;
            QUEUE.addLast(r);
            n++;
        }
        total = n;
        MAIN.removeCallbacks(EXPIRE);
        if (n == 0) {
            // 降为 DEBUG：搜索 66ms 也要为这条日志多占一次主线程 IO，不值得。
            // 默认不写盘；排查「为什么没补问版本」时打开「详细记录 + debug 包」才看得到。
            Logx.d(Logx.NET, "probe.skip", "本轮无需补问 · 已知无资源跳过 " + skippedCached
                    + " · 无资源缓存 " + RepoVer.noResSize() + " 条"
                    + " · 已问过（去重表）" + SEEN.size() + " 条");
            notifyFinished();     // 一个都不用问也要通知：搜索流程不能一直等着 end
            return;
        }
        try {
            org.json.JSONObject pd = new org.json.JSONObject();
            pd.put("n", n);                                  // 本轮要问几个
            pd.put("skip_cached", skippedCached);            // 因为「已知无资源」直接跳过几个
            pd.put("concurrent", MAX_CONCURRENT);            // 并发上限
            pd.put("total_ms", TOTAL_MS);                    // 总超时（毫秒）
            if (!RepoProbe.flowId.isEmpty()) pd.put("flowId", RepoProbe.flowId);  // 属于哪次操作
            Logx.event(Logx.NET, "probe.start", "补问 " + n + " 个 · 并发 " + MAX_CONCURRENT
                    + " · 总超时 " + TOTAL_MS + "ms · 已知无资源跳过 " + skippedCached, pd);
        } catch (Throwable ignored) {
        }
        MAIN.postDelayed(EXPIRE, TOTAL_MS);
        pump();
    }

    /** 新一轮搜索时清掉去重表（避免越搜越不干活）。 */
    public static void reset() {
        // 上一轮如果还没收工（用户连搜两次），先把它的「收工通知」补发一次：
        // 否则那次搜索的 flow.search.end 会一直等不到，日志里就少一条收尾
        notifyFinished();
        QUEUE.clear();
        SEEN.clear();
        dirty = false;
        expired = false;
        MAIN.removeCallbacks(EXPIRE);
    }

    /**
     * 到点收工：清空还没发出去的队列，把已经拿到的结果刷给 UI。
     * 已经发出去的请求不强行 cancel（cancel 也省不了流量，回来照样记进 RepoVer，
     * 只是这一轮不再等它）；重点是 UI 不会因为某条慢请求继续干等。
     */
    private static final Runnable EXPIRE = new Runnable() {
        @Override
        public void run() {
            // 已经正常收工（probe.done 打过了）就什么都不做：
            // v2.3.0 日志里 probe.done 之后 1 秒又冒出一条 probe.expire（done=2/2 hit=2），
            // 就是因为正常收工时没把超时计时器撤掉，到点它照样跑了一遍。
            if (finished || expired) return;
            expired = true;
            finished = true;
            dropped = QUEUE.size();
            QUEUE.clear();
            try {
                org.json.JSONObject ed = new org.json.JSONObject();
                ed.put("done", done);                        // 已经回来几个
                ed.put("total", total);                      // 计划问几个
                ed.put("hit", hit);                          // 问到 tag 几个
                ed.put("nores", none);                       // 确认无资源几个
                ed.put("dropped", dropped);                  // 到点还没发出去几个
                ed.put("inflight", inflight);                // 到点还有几个在等
                ed.put("ms", SystemClock.uptimeMillis() - roundStart);   // 本轮耗时（毫秒）
                if (!RepoProbe.flowId.isEmpty()) ed.put("flowId", RepoProbe.flowId);
                Logx.event(Logx.NET, "probe.expire", "到 " + TOTAL_MS + "ms 收工 · done=" + done
                        + "/" + total + " · hit=" + hit + " · nores=" + none + " · 未发出=" + dropped
                        + " · inflight=" + inflight + " · 耗时 " + (SystemClock.uptimeMillis() - roundStart) + "ms", ed);
            } catch (Throwable ignored) {
            }
            if (dirty) scheduleFlush();
            notifyFinished();
        }
    };

    private static void pump() {
        while (inflight < MAX_CONCURRENT && !QUEUE.isEmpty() && !expired) {
            final Repo r = QUEUE.pollFirst();
            final int myGen = gen;
            inflight++;
            GithubClient.release(r, new GithubClient.Callback<Release>() {
                @Override
                public void onResult(Release rel, String error) {
                    inflight--;
                    boolean cur = myGen == gen;
                    if (cur) done++;
                    try {
                        int k = apply(r, rel, error);
                        if (cur) {
                            if (k > 0) hit++;
                            else if (k < 0) none++;
                        }
                    } catch (Throwable ignored) {
                    }
                    if (cur && dirty) scheduleFlush();
                    pump();
                    if (cur) maybeFinish();
                }
            });
        }
    }

    /** 全部回来（或者已经到点）时记一条收工日志，这样「补问到底花了多久」一眼能看出来。 */
    private static void maybeFinish() {
        if (finished) return;
        if (inflight > 0) return;
        if (!expired && !QUEUE.isEmpty()) return;
        finished = true;
        // 收工先把超时计时器撤掉：不撤的话 1.5 秒后 EXPIRE 还会再报一次 probe.expire，
        // 同一轮补问出现两条「收工」日志（数字还一模一样），排查时容易误以为跑了两轮。
        MAIN.removeCallbacks(EXPIRE);
        try {
            org.json.JSONObject dd = new org.json.JSONObject();
            dd.put("done", done);                            // 收回几个
            dd.put("total", total);                          // 计划问几个
            dd.put("hit", hit);                              // 问到 tag 几个
            dd.put("nores", none);                           // 确认无资源几个
            dd.put("dropped", dropped);                      // 没发出去几个
            dd.put("ms", SystemClock.uptimeMillis() - roundStart);   // 本轮耗时（毫秒）
            if (!RepoProbe.flowId.isEmpty()) dd.put("flowId", RepoProbe.flowId);
            Logx.event(Logx.NET, "probe.done", "补问收工 · done=" + done + "/" + total
                    + " · hit=" + hit + " · nores=" + none + " · 未发出=" + dropped
                    + " · 耗时 " + (SystemClock.uptimeMillis() - roundStart) + "ms", dd);
        } catch (Throwable ignored) {
        }
        notifyFinished();
    }

    /** 通知「本轮真的收工了」，只通知一次（probe.done 和 probe.expire 谁先到谁负责）。 */
    private static void notifyFinished() {
        Runnable r = onFinish;
        onFinish = null;
        if (r != null) {
            try {
                r.run();
            } catch (Throwable ignored) {
            }
        }
    }

    /** @return 1 = 问到 tag，-1 = 确认无资源，0 = 没结论（超时 / 其他错误，下次再问） */
    private static int apply(Repo r, Release rel, String error) {
        if (rel == null || TextUtils.isEmpty(rel.tag)) {
            // 404 / 空资产 = 作者没发过可下载的文件，属于正常结果：记下来（还会落盘），以后不再问
            if (isNoRes(error)) {
                RepoVer.setNoRes(r.fullName, true);
                Logx.d(Logx.NET, "probe.nores", r.fullName + " 无资源 · 已缓存，后续搜索跳过");
                dirty = true;
                return -1;
            }
            return 0;
        }
        if (rel.assets == null || rel.assets.isEmpty()) {
            RepoVer.setNoRes(r.fullName, true);
            dirty = true;
            return -1;
        }
        RepoVer.setNoRes(r.fullName, false);
        RepoVer.set(r.fullName, rel.tag);
        dirty = true;
        return 1;
    }

    /** 只有「确实没有发布」才算无资源；超时 / 限流 / DNS 失败一律不能缓存，否则会误判到 72 小时后。 */
    private static boolean isNoRes(String error) {
        if (error == null) return false;
        String e = error.toLowerCase(java.util.Locale.US);
        return e.contains("没有可下载") || e.contains("404") || e.contains("not found")
                || e.contains("no releases");
    }

    private static void scheduleFlush() {
        if (!dirty || flushScheduled) return;
        flushScheduled = true;
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                flushScheduled = false;
                if (!dirty) return;
                dirty = false;
                if (batch != null) {
                    try {
                        batch.onBatch();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, FLUSH_MS);
    }
}
