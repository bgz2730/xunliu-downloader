package com.xunliu.downloader.log;

import org.json.JSONObject;

import java.util.concurrent.atomic.AtomicInteger;

/**
 * 给日志「串线」用的小工具：traceId（本次 App 运行唯一）+ flowId（一次操作唯一）。
 *
 * 为什么要它：用户说「下载老是失败」，但日志里散着几十条记录，看不出哪几条属于同一次操作。
 * 有了 id，在日志里搜一个 id 就能把「点下载 → 探测 → 换线路 → 完成 / 失败」全串起来。
 *
 * 两个层次，语义固定、互不混用：
 *   1) traceId（根会话）：本次 App 运行一个（如 9f3ac1），**永远不变**，所有日志的 d.traceId 都是它；
 *   2) flowId（一次操作）：一次搜索 / 一次打开面板 / 一次下载各一个（如 9f3ac1-7），
 *      只写进 d.flowId。flow 内的日志（含 dl.*）都带同一个 flowId，flow 外的日志没有 flowId 字段。
 *
 * 打点顺序（必须遵守）：
 *      flow.start  →  flow 内的业务日志  →  flow.end
 *   即：先 begin() + attach()，再打 flow.xxx.start，然后才是 search.run / dl.pick 这些业务日志，
 *   最后 end()。这样按 flowId 一搜，第一条一定是 start、最后一条一定是 end。
 *
 * 线程说明：纯内存计数 + ThreadLocal，任何线程都能调；不写日志、不碰 IO、不会阻塞。
 */
public final class Trace {

    /** 本次 App 运行的短 id（6 位十六进制）。重启一次换一个。 */
    private static final String SESSION = newId();

    /** 递增序号，用来给同一次运行里的不同操作编号。 */
    private static final AtomicInteger SEQ = new AtomicInteger(0);

    /** 当前线程「正在做哪次操作」。没进 flow 时是 null。 */
    private static final ThreadLocal<String> NOW = new ThreadLocal<>();

    private Trace() {
    }

    /** 本次运行的 traceId，例如 "9f3ac1"。 */
    public static String session() {
        return SESSION;
    }

    /**
     * 根会话 id —— 给 {@link Logx#write} 自动往 d.traceId 里塞用。
     * 规则：**永远是本次运行的 SESSION，不随 flow 改变**（以前会临时变成 flowId，导致同一个
     * 字段有两种含义，排查时看不出来是哪一次操作，所以改成固定值）。
     */
    public static String get() {
        return SESSION;
    }

    /**
     * 当前线程所属的 flowId（不在任何 flow 里返回空串）。
     * 给 {@link Logx#write} 自动往 d.flowId 里塞用；业务代码一般不用直接调。
     */
    public static String flow() {
        String id = NOW.get();
        return id == null ? "" : id;
    }

    /** 生成一个全新的 flowId，例如 "9f3ac1-7"。 */
    public static String newFlowId() {
        return SESSION + "-" + SEQ.incrementAndGet();
    }

    private static String newId() {
        long v = System.nanoTime() ^ android.os.Process.myPid();
        String s = Long.toHexString(v);
        return s.length() > 6 ? s.substring(s.length() - 6) : s;
    }

    /**
     * 一次「完整操作」的把手。
     *
     * 用法（搜索为例，主线程）：
     * <pre>
     * Trace.Flow flow = Trace.begin("搜索 " + q);        // 自动把 flowId 绑到当前线程
     * ...                                               // 这里面的日志 d.traceId 都是这个 flowId
     * flow.end(LogEvents.FLOW_SEARCH_END, true, null, null);   // 成功，写一条结束日志
     * </pre>
     *
     * 线程：begin / end 可以在不同线程调（比如下载在后台线程结束）；
     *       end() 只会真正写一次日志，重复调用自动忽略。
     */
    public static final class Flow {

        /** 这一次操作的 id，同一个 flow 的所有日志都用它。 */
        public final String id;
        /** 这条 flow 的名字（写成日志说明文字），例如「搜索 投屏」。 */
        public final String name;
        /** 开始时刻（uptime 毫秒），用来算耗时，不受用户改系统时间影响。 */
        private final long t0 = android.os.SystemClock.uptimeMillis();
        /** 开始本 flow 的线程 id，结束时只在这个线程恢复原来的 traceId。 */
        private final long threadId = Thread.currentThread().getId();
        /** 是否已经结束，防止重复写 end 日志。 */
        private boolean closed = false;

        private Flow(String name) {
            this.id = newFlowId();
            this.name = name == null ? "" : name;
            // 注意：begin() 只生成 id，**不绑定线程**。
            // 因为 flow 往往在主线程 begin、在下载线程 end，隐式绑定会漏到主线程的下一条无关日志上
            // （v2.1.0 日志里 search.run 挂着上一个下载 flow 的 id 就是这么来的）。
            // 需要「这一段里的日志都带 flowId」时，显式调 attach()（Flow 包里也提供了同名方法）。
        }

        /** 把本 flow 绑到当前线程：之后同一线程的日志自动带 d.flowId。 */
        public void attach() {
            NOW.set(id);
        }

        /** 已经跑了多少毫秒（耗时，毫秒）。 */
        public long ms() {
            return android.os.SystemClock.uptimeMillis() - t0;
        }

        /**
         * 结束这次操作并写一条日志。
         *
         * @param event  结束事件名，用 {@link LogEvents} 里的常量（如 FLOW_SEARCH_END）
         * @param ok     这次操作是否成功（true 成功 / false 失败）
         * @param extra  额外字段，可以为 null；flowId、耗时、结果会自动补上
         * @param reason 失败原因（已脱敏的短句），成功时传 null
         */
        public void end(String event, boolean ok, JSONObject extra, String reason) {
            finish(event, ok ? "ok" : "fail", extra, reason);
        }

        /**
         * 结束这次操作，但**结果不是失败**（预期内的正常分支，例如「这个仓库作者本来就没发 Release」）。
         *
         * 和 {@link #end} 的区别只有两处：result 用调用方给的词（如 no_release）、级别固定 INFO。
         * 为什么要它：2.8.0 里「没有 Release」走 end(..., false, ...) 被打成 WARN，
         * 于是只要点开一个没发版的仓库，日志里就多一条 WARN —— 报警被预期分支稀释，真出问题时反而看不出来。
         *
         * @param event  结束事件名，用 {@link LogEvents} 里的常量
         * @param result 结果词（小写下划线），如 "no_release"
         * @param extra  额外字段，可以为 null
         * @param reason 中文说明（给人看），如「无 Release」
         */
        public void endExpected(String event, String result, JSONObject extra, String reason) {
            finish(event, result == null || result.trim().isEmpty() ? "ok" : result, extra, reason);
        }

        /** 收尾的具体实现：end / endExpected 共用，保证「只写一次、字段齐全」。 */
        private void finish(String event, String result, JSONObject extra, String reason) {
            if (closed) return;      // 已经写过结束日志，别重复
            closed = true;
            JSONObject d = extra == null ? new JSONObject() : extra;
            boolean ok = "ok".equals(result);
            try {
                d.put("flowId", id);                     // 这次操作的唯一编号
                d.put("flowName", name);                 // 操作名，给人看的
                d.put("costMs", ms());                   // 耗时，毫秒
                d.put("result", result);                 // 结果：ok / fail / no_release …
                if (reason != null && !reason.trim().isEmpty()) {
                    d.put("reason", reason);             // 结束说明（失败原因 / 预期分支的备注）
                }
            } catch (Throwable ignored) {
            }
            // 先把线程上的 flowId 解绑，避免后续无关日志还挂在这个 flow 上
            if (id.equals(NOW.get())) NOW.remove();
            String msg = (ok ? "完成 " : "fail".equals(result) ? "失败 " : "结束 ") + name + " · " + ms() + "ms";
            if ("fail".equals(result)) {
                Logx.eventWarn(Logx.UX, event, msg + (reason == null ? "" : " · " + reason), d);
            } else {
                Logx.event(Logx.UX, event, msg + (reason == null ? "" : " · " + reason), d);
            }
        }
    }

    /**
     * 开一次 flow（只生成 id，不绑定线程；要绑定请接着调 {@code flow.attach()} 或 {@link #attach(String)}）。
     *
     * @param name 这次操作叫什么，写进日志给人看，例如「搜索 投屏」「打开 androidx/core」
     */
    public static Flow begin(String name) {
        return new Flow(name);
    }

    /**
     * 把某个 flowId 绑到当前线程：之后本线程的日志自动带 d.flowId。
     * 主要用于下载线程（一次任务一条线程，从头绑到尾最省事）。
     *
     * @param id 要绑定的 flowId；传空串等于解绑
     */
    public static void attach(String id) {
        if (id == null || id.isEmpty()) {
            NOW.remove();
        } else {
            NOW.set(id);
        }
    }

    /** 清掉当前线程的 flowId（下载线程收尾时一定要调，线程池会复用这个线程）。 */
    public static void clear() {
        NOW.remove();
    }
}
