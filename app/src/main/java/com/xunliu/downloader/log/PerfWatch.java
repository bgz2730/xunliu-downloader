package com.xunliu.downloader.log;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.util.Printer;
import android.view.Choreographer;

import org.json.JSONObject;

/**
 * 性能观测。三条互不依赖的证据链：
 *
 * ① 帧：主线程 Choreographer 只数「这一帧隔了多久」，**绝不在帧回调里抓堆栈**
 *    （在帧回调里抓到的永远是 Choreographer 自己，没有定位价值）。
 *    慢帧 ≥32ms 计数，单帧 ≥700ms 记 frame.stall，5 秒窗口汇总记 jank.window。
 *
 * ② 主线程消息：Looper.setMessageLogging 拿到每条消息的开始/结束时间，单条 ≥200ms 记 main.msg，
 *    带 Handler / 消息摘要（what=…），这样「主线程被哪条消息堵了」能直接看出来。
 *
 * ③ 看门狗线程（每 60ms 一轮）干两件事：
 *    · 盯消息：主线程这条消息跑了 ≥120ms 就抓栈（stack_from=watchdog）；
 *    · 盯帧（2.5.0 新增）：**不管有没有消息在跑**，只要 ≥260ms 没出新帧就抓一次主线程栈
 *      （stack_from=frame-gap）。这样「冻帧但没有任何 Handler 消息」也能留下现场 ——
 *      以前只看消息边界，切后台/进程被冻结时消息压根没在跑，于是 frame.stall 的 main 永远是空。
 *
 * 进程被系统冻结（切后台、被分享面板盖住、息屏）时消息时长会虚高到几十秒、帧间隔也会出现几秒的洞：
 * 前者标记 suspected_freeze 且只写 DEBUG，后者按「跨后台的间隔」单独计数（不进 jank 统计、不误报 frame.stall）。
 */
public final class PerfWatch {

    // 帧
    /**
     * 慢帧门槛（2.14.0：不再写死 32ms）。
     *
     * 32ms 只在 60Hz 上勉强算「两帧」；90Hz 的预算是 11.1ms（两帧 22ms），120Hz 是 8.3ms（两帧 16.7ms）。
     * 写死 32 的后果：高刷机器上「一帧 25ms」这种真掉两帧的情况记不到，低刷机器上又会把
     * 一次正常的 20ms 也算慢。现在统一按 slowMs() = 2 × budget_ms 动态算，budget 来自 DisplayWatch。
     */
    private static final int HIST_N = 5;                    // 直方图 5 个桶：<8 / 8-16 / 16-32 / 32-50 / >50
    /**
     * 毫秒桶的上界（闭区间）：h8 = ≤8ms、h8_16 = 9~16ms、h16_32 = 17~32ms、h32_50 = 33~50ms、h50 = >50ms。
     *
     * 2.16.1 修：原来是严格小于（dt < 8），而 dt 是整数毫秒 —— 120Hz 的正常帧间隔 8.33ms 截断成 8，
     * 永远不满足 <8，于是「120Hz 上 h8 恒为 0、全部堆进 h8_16」，看着像满屏掉帧。改成闭区间后
     * 8ms 落 h8，和预算倍数桶 r1（≤1×budget，budget=8）完全同界，两套桶不会再打架。
     */
    private static final int[] HIST_EDGE = {8, 16, 32, 50};
    private static final int SAMPLE_MAX = 2048;             // 每窗口最多记这么多帧样本（算 p95/p99 用）
    private static final int[] winSamples = new int[SAMPLE_MAX];
    private static int winSampleN = 0;
    private static final int[] winHist = new int[HIST_N];
    /** 本窗口里「真正在前台」的毫秒数 —— 算实际帧率的分母，不能用常量 5000（窗口可能跨后台）。 */
    private static long winFgMs = 0;
    /** 相对预算的 5 桶：≤1× / ≤2× / ≤3× / ≤6× / >6× budget，高刷屏靠这套才分得清「正常」和「掉一帧」。 */

    private static final long STALL_MS = 700;
    /** 汇总窗口（2.16.7）：5 秒 → 10 秒，和 render.thread 对齐，少一半噪声。 */
    private static final long WINDOW_MS = 10000;

    /**
     * 「全绿」快照的最小间隔（毫秒）：窗口里没有慢帧、没有冻结、最差帧也没到 33ms 时，
     * frame.histogram 不每条都落盘，最多 30 秒留一条，用来证明「这段时间确实没问题」。
     * 为什么要这样：5 秒一条的话，120Hz 机器静置一小时就是约 700 条全绿 —— 真正有用的行被埋掉。
     */
    private static final long GREEN_GAP_MS = 60000;

    /** 上次落「全绿」快照的时刻（uptime 毫秒）。 */
    private static long greenAt = 0;
    private static final long MAX_GAP_MS = 20000;      // 超过这个的帧间隔直接丢弃（息屏 / 时间倒流）

    /**
     * 「冻帧」的门槛（毫秒，2.16.5）。前台单帧间隔 ≥ 这个值算一帧冻帧，和 frame.stall 同一门槛。
     * 以前 frozen 字段装的是「被排除的跨后台间隔段数」，和「冻帧」完全是两件事，
     * 日志里 frozen:27 配 h50:0 看着就像「27 帧卡死却一帧都没记」，现在两者分开：
     * bg_gap_segments（跨后台段数，不计入分桶）/ frozen_frames（前台 ≥700ms 的帧数，计入 h50）。
     */
    private static final long FROZEN_FRAME_MS = 700;
    /** 跨后台的间隔里，前台部分不到这个数，就判定「整段都是后台造成的」。 */
    private static final long FG_MIN_MS = 300;
    // 主线程消息
    private static final long MSG_WARN_MS = 200;
    private static final long MSG_SAMPLE_MS = 120;
    private static final long FREEZE_MS = 8000;
    // 看门狗
    private static final long WATCH_INTERVAL_MS = 60;
    private static final long CAPTURE_GAP_MS = 120;
    private static final long MIN_LOG_GAP_MS = 3000;
    private static final long ANR_MIN_MS = 3000;
    /** 帧间隔超过这个值就开始抓栈：正常 60fps 是 16ms，260ms ≈ 掉了十几帧。 */
    private static final long GAP_CAPTURE_MS = 260;
    /** 两次「帧间隔抓栈」至少隔这么久，避免卡顿时把主线程抓爆。 */
    private static final long GAP_CAPTURE_EVERY_MS = 500;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static volatile boolean installed = false;

    // 帧状态
    private static long prevFrame = 0;
    private static long winStart = 0;
    private static int winFrames = 0;
    // private static int winSlow：2.30.150 删除。慢帧数统一由直方图后三桶相加，不再单独计数。
    private static int winBgGap = 0;           // 5 秒窗口里「跨后台」的间隔段数（不计入任何分桶）
    private static long winBgGapMs = 0;        // 这些跨后台间隔一共多少毫秒
    private static int winFrozenFrames = 0;    // 真正的前台冻帧数：单帧间隔 ≥ FROZEN_FRAME_MS（2.16.5）
    private static long winWorst = 0;
    private static volatile long lastFrameUp = 0;   // 最近一帧的时刻（uptime），给看门狗跨线程读
    private static volatile long lastStallLog = 0;
    private static volatile long lastJankLog = 0;

    // 主线程消息状态（Printer 写、看门狗读）
    private static volatile long msgStartUptime = 0;
    private static volatile String msgDesc = "";
    private static volatile long lastMsgSeenAt = 0;   // 最近一次「看到主线程在跑消息」的时刻

    // 看门狗状态
    private static volatile String slowStack = "";     // 消息超时时抓的栈
    private static volatile long slowStackAt = 0;
    private static volatile String gapStack = "";      // 帧间隔里抓的栈（不看消息边界）
    private static volatile long gapStackAt = 0;
    private static volatile long lastGapCapAt = 0;
    private static volatile long lastAnrLog = 0;
    private static volatile boolean foreground = true;

    // 前后台切换时刻（用来判断帧间隔里有多少时间落在后台）
    private static volatile long bgAt = 0;
    private static volatile long bgEndAt = 0;

    private PerfWatch() {
    }

    /** 一帧的预算（毫秒）：1000 / 屏幕刷新率。120Hz ≈ 8ms，60Hz ≈ 17ms。 */
    private static long budgetMs() {
        return DisplayWatch.budgetMs();
    }

    /** 慢帧门槛：2 × 预算（60Hz 约 33ms，120Hz 约 17ms）——「掉了两帧以上」才算慢。 */
    private static long slowMs() {
        return Math.max(4, budgetMs() * 2);
    }

    /** 冻帧门槛：约 40 倍预算（60Hz ≈ 667ms，120Hz ≈ 500ms），低到 500 兜底。 */
    private static long stallMs() {
        return Math.max(500, budgetMs() * 40);
    }

    /** 现在在前台吗（fps.drop 归因用：后台系统本来就不出帧）。 */
    static boolean isForeground() {
        return foreground;
    }

    public static void install(final Context c) {
        if (installed) return;
        installed = true;

        // ① 帧：只量时间，不抓栈
        try {
            Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long ns) {
                    try {
                        sample(ns / 1000000L);
                    } catch (Throwable ignored) {
                    }
                    Choreographer.getInstance().postFrameCallback(this);
                }
            });
        } catch (Throwable ignored) {
        }

        // ② 主线程消息耗时：Looper 官方钩子
        try {
            Looper.getMainLooper().setMessageLogging(new Printer() {
                @Override
                public void println(String x) {
                    try {
                        onLooperLine(x);
                    } catch (Throwable ignored) {
                    }
                }
            });
        } catch (Throwable ignored) {
        }

        // ③ 看门狗：消息超时抓栈 + 帧间隔抓栈
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                while (true) {
                    try {
                        Thread.sleep(WATCH_INTERVAL_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                    try {
                        tick();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "perf-watchdog");
        t.setDaemon(true);
        t.setPriority(Thread.NORM_PRIORITY - 1);
        t.start();
    }

    /** App 生命周期里同步前台状态：退到后台就不再判定任何「主线程无响应」。 */
    public static void setForeground(boolean on) {
        long now = SystemClock.uptimeMillis();
        if (!on) {
            bgAt = now;                 // 从这一秒起算「在后台」
            bgEndAt = 0;
            slowStack = "";
            gapStack = "";
            gapStackAt = 0;
        } else {
            if (bgAt > 0) bgEndAt = now; // 回到前台：后台区间收尾
            gapStack = "";               // 上一段后台里的栈不能拿来解释前台卡顿
            gapStackAt = 0;
        }
        foreground = on;
    }

    /** 业务里包一段耗时：long t = PerfWatch.start(); ... PerfWatch.stop("search", t); */
    public static long start() {
        return SystemClock.uptimeMillis();
    }

    public static void stop(String name, long startUptime) {
        long ms = SystemClock.uptimeMillis() - startUptime;
        if (ms < 300) return;
        try {
            JSONObject d = new JSONObject();
            d.put("ms", ms);
            d.put("ui_caller", Looper.myLooper() == Looper.getMainLooper());
            // 只说明这段代码耗时多少（很多时候是等网络），不代表卡了 UI —— 所以是 INFO，不是 WARN。
            // 2.16.4：以前走 perf() 的默认级别（WARN），一次网络等待就冒一条黄，把真告警淹了。
            Logx.perf(Logx.INFO, "task." + name, name + " 耗时 " + ms + "ms", d);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ ② 消息耗时

    private static void onLooperLine(String line) {
        if (line == null || line.isEmpty()) return;
        if (line.startsWith(">>>>>")) {
            msgStartUptime = SystemClock.uptimeMillis();
            int i = line.indexOf("Dispatching to ");
            msgDesc = i >= 0 ? cut(line.substring(i + 15), 120) : "";
            return;
        }
        if (!line.startsWith("<<<<<")) return;

        long started = msgStartUptime;
        if (started <= 0) return;
        long now = SystemClock.uptimeMillis();
        msgStartUptime = 0;
        long dur = now - started;

        if (dur < MSG_WARN_MS) {
            if (now - slowStackAt > 1000) slowStack = "";
            return;
        }

        String stack = slowStack;
        boolean fresh = !stack.isEmpty() && slowStackAt >= started;
        long bg = bgOverlap(started, now);
        try {
            JSONObject d = new JSONObject();
            d.put("ms", dur);
            d.put("hint", msgDesc);
            d.put("main", fresh ? stack : "");
            d.put("stack_from", fresh ? "watchdog" : "none");
            if (bg > 0) d.put("bg_ms", bg);      // 这条消息里有多少毫秒落在后台
            if (dur >= FREEZE_MS) {
                d.put("suspected_freeze", true);
                if (!foreground) {
                    // 后台被系统冻结：这个「耗时」是假的，只写 DEBUG，免得当成卡顿
                    Logx.d(Logx.PERF, "main.suspend",
                            "主线程单条消息 " + dur + "ms（后台被冻结，不是卡顿）", d);
                    slowStack = "";
                    return;
                }
                // 2.5.0：前台也出现 ≥8 秒的就不是冻结了，必须落盘，以前这里被静默降级成 DEBUG 丢掉了
                d.put("why", "前台单条消息 ≥8 秒：不是系统冻结，是真卡死");
            }
            Logx.perf(LogEvents.MAIN_MSG, "主线程单条消息 " + dur + "ms", d);
        } catch (Throwable ignored) {
        }
        slowStack = "";
    }

    // ------------------------------------------------------------------ ③ 看门狗

    private static void tick() {
        boolean fg = foreground;
        if (!fg) {
            slowStack = "";
            return;
        }
        long now = SystemClock.uptimeMillis();

        // ① 先盯帧：多久没出新帧？这一路**不看消息边界**，冻帧但没消息也能抓到栈
        watchGap(now);

        long started = msgStartUptime;
        if (started <= 0) {
            // 主线程现在没有消息在跑：不按「消息」抓栈，但清掉过期的
            if (now - slowStackAt > 2000) slowStack = "";
            return;
        }
        lastMsgSeenAt = now;      // 记一笔「这一刻主线程在跑消息」，frame.stall 用它判断卡顿在哪
        long busy = now - started;

        if (busy >= MSG_SAMPLE_MS && now - slowStackAt >= CAPTURE_GAP_MS) {
            String s = mainStack(40);
            if (!s.isEmpty()) {
                slowStack = s;
                slowStackAt = now;
            }
        }

        if (busy >= ANR_MIN_MS && busy < FREEZE_MS && now - lastAnrLog > 15000) {
            String stack = slowStack;
            if (stack.isEmpty() || stack.contains("nativePollOnce")) return;
            lastAnrLog = now;
            try {
                JSONObject d = new JSONObject();
                d.put("stuck_ms", busy);
                d.put("hint", msgDesc);
                d.put("main", stack);
                d.put("stack_from", "watchdog");
                Logx.perf("anr.suspect", "主线程 " + busy + "ms 没有处理完一条消息", d);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 帧间隔取证（2.5.0 新增）。
     *
     * 为什么要单独一路：frame.stall 是在**帧回调里**发现的，那一刻主线程正在跑 Choreographer，
     * 当场抓栈只有 Choreographer 自己。所以由看门狗在「间隔还没结束」时候抓 ——
     * 它看到的才是真正把这一帧拖住的那个栈（哪怕是 Looper 空闲 / native 阻塞，也说明「主线程根本没在跑」）。
     *
     * 线程：perf-watchdog（只在这里抓主线程栈）。
     */
    private static void watchGap(long now) {
        long last = lastFrameUp;
        if (last <= 0) return;
        long gap = now - last;
        if (gap < GAP_CAPTURE_MS) return;                 // 帧还正常，别抓
        if (now - lastGapCapAt < GAP_CAPTURE_EVERY_MS) return;
        String s = mainStack(32);
        if (s.isEmpty()) return;
        gapStack = s;
        gapStackAt = now;
        lastGapCapAt = now;
    }

    // ------------------------------------------------------------------ ① 帧

    private static void sample(long nowMs) {
        long startAt = prevFrame;      // 这一帧开始的时间
        prevFrame = nowMs;
        lastFrameUp = nowMs;
        if (startAt <= 0) {
            winStart = nowMs;
            return;
        }
        long dt = nowMs - startAt;
        if (dt <= 0 || dt > MAX_GAP_MS) return;   // 被冻结太久 / 息屏，不算卡顿

        // 这一帧间隔里有多少毫秒落在后台（切后台期间系统不出帧、进程还可能被冻结）
        long bg = bgOverlap(startAt, nowMs);
        boolean crossedBg = bg > 0 && dt - bg < FG_MIN_MS;

        if (crossedBg) {
            // 跨后台的间隔：不是前台渲染卡顿。单独计数（jank.window 里能看到），不进慢帧统计
            winBgGap++;
            winBgGapMs += dt;    // 记一下被排除的时间总量，方便和 bg_gap_segments 对账
        } else {
            winFrames++;
            if (dt >= FROZEN_FRAME_MS) winFrozenFrames++;   // 前台单帧 ≥700ms = 冻帧（和 frame.stall 同门槛）
            if (dt > winWorst) winWorst = dt;
            winFgMs += dt - bg;                         // 这一帧间隔里的前台部分
            // 分布样本（算 p95/p99），和直方图分桶互不影响
            if (winSampleN < SAMPLE_MAX) winSamples[winSampleN++] = (int) dt;
            // 毫秒桶：左开右闭（(0,8] / (8,16] / (16,32] / (32,50] / (50,+∞)），
            // 和上面的倍数桶用同一个 dt、同一套边界。
            // 2.30.150 修：原来是「b == 最后 || dt <= EDGE[b]」的纯闭区间，dt 恰好等于 8/16/32/50 时
            // 会先命中上界那一桶，比如 dt=16 进 h8_16，可 slow 的判据是 dt >= 16 也算 —— 结果
            // h16_32 + h32_50 + h50 永远比 slow 少几个（差的就是那些刚好 16ms 的帧）。
            // 现在改成左开右闭，边界帧只有一个归属，slow 直接由三桶相加得出，两边不可能再对不上。
            for (int b = 0; b < HIST_N; b++) {
                long lo = b == 0 ? 0 : HIST_EDGE[b - 1];
                if (b == HIST_N - 1 || (dt > lo && dt <= HIST_EDGE[b])) {
                    winHist[b]++;
                    break;
                }
            }
        }

        if (!crossedBg && dt >= stallMs() && nowMs - lastStallLog > MIN_LOG_GAP_MS) {
            lastStallLog = nowMs;
            try {
                // 优先用看门狗在间隔里抓的栈（不依赖消息边界），其次才是消息超时栈
                String stack = "";
                String from = "none";
                if (!gapStack.isEmpty() && gapStackAt >= startAt) {
                    stack = gapStack;
                    from = "frame-gap";
                } else if (!slowStack.isEmpty() && slowStackAt >= startAt) {
                    stack = slowStack;
                    from = "watchdog";
                }
                // 这个间隔里主线程到底有没有在跑 Handler 消息？决定去 main.msg 找还是别处找
                boolean msgInGap = lastMsgSeenAt >= startAt;
                JSONObject d = new JSONObject();
                d.put("frame_ms", dt);                       // 这一帧隔了多久（毫秒）
                d.put("fg_ms", dt - bg);                     // 其中落在前台的时间（毫秒）—— 真正该由渲染负责的部分
                d.put("fg", foreground ? 1 : 0);             // 1 = 卡的时候在前台
                d.put("bg_ms", bg);                          // 这一帧间隔里有多少毫秒在后台
                d.put("msg_in_gap", msgInGap ? 1 : 0);       // 1 = 间隔里主线程在跑消息（去 main.msg 看）
                d.put("main", stack);
                d.put("stack_from", from);                   // frame-gap 帧间隔抓的 / watchdog 消息抓的 / none
                if (stack.isEmpty()) {
                    d.put("note", msgInGap ? "看门狗没来得及抓栈，看同时段 main.msg"
                            : "间隔里没有 Handler 消息，main.msg 不会有对应记录");
                    d.put("why", msgInGap
                            ? "主线程在跑消息，但看门狗两次采样之间就结束了（栈被更晚的采样覆盖）"
                            : "主线程这段时间没跑任何 Handler 消息：不是被消息堵住，"
                            + "要么在 native / 等锁，要么进程被系统冻结");
                }
                Logx.perf(LogEvents.FRAME_STALL, "单帧 " + dt + "ms", d);
            } catch (Throwable ignored) {
            }
        }

        if (nowMs - winStart >= WINDOW_MS) {
            int frames = winFrames;
            int bgGap = winBgGap;
            long bgGapMs = winBgGapMs;
            int frozenFrames = winFrozenFrames;
            long worst = winWorst;
            int sampleN = winSampleN;
            long fgMs = winFgMs;
            long span = nowMs - winStart;
            final int[] hist = new int[HIST_N];
            System.arraycopy(winHist, 0, hist, 0, HIST_N);
            // 2.30.150：慢帧数一律由直方图的后三桶相加，不再用独立的 winSlow 计数器。
            // 以前两个口径并存（winSlow 是 dt >= 2×budget，桶是闭区间），边界帧一重叠就永远对不上账
            // （日志里 h16_32(8) + h32_50(8) + h50(1) = 17，slow 却写 20）。现在只有一份数据、一个来源。
            int slow = hist[2] + hist[3] + hist[4];
            // 窗口被后台/息屏拉长了（切出去 10 秒再回来，第一帧才发现该结算）：
            // 这种窗口里的帧只代表「切后台之前那几秒」，不能当成完整 5 秒的性能结论。
            boolean partial = span > WINDOW_MS * 3 / 2;
            winFgMs = 0;
            winStart = nowMs;
            winFrames = 0;
            winBgGap = 0;
            winBgGapMs = 0;
            winFrozenFrames = 0;
            winWorst = 0;
            winSampleN = 0;
            for (int i = 0; i < HIST_N; i++) winHist[i] = 0;
            if (frames < 20) return;

            // 分位数：把本窗口的帧间隔拷一份排序（最多 2048 个 int，主线程排序约几十微秒，可忽略）
            long p95 = pct(sampleN, 0.95);
            long p99 = pct(sampleN, 0.99);
            long budget = budgetMs();
            // 慢帧门槛固定为直方图 h16_32 的下界（> HIST_EDGE[1] = 16ms），和 slow 的三桶同源。
            long slowLine = HIST_EDGE[1];

            // ① frame.histogram：分布形状（走 Logx 异步队列，不占帧）。
            // 2.16.4 起**有门槛**：只有窗口里真的出现慢帧（slow>0）、跨后台间隔（bg_gap_segments>0）、
            // 冻帧（frozen_frames>0）、
            // 或者最差帧 ≥33ms、或者窗口是残缺窗（跨后台）才落盘；全绿的窗口每 30 秒留一条快照。
            // 以前是每 5 秒无条件一条，静置一小时能刷出 700 条 slow:0 的全绿日志。
            // 2.16.7：门槛再收紧 —— 只看「真的异常」。
            // 为什么：120Hz 上「慢帧」= 超过 16ms，正常操作每 5 秒总有 5~10 帧（0.9%~1.8%），
            // slow>0 几乎恒成立，等于门槛不存在（0652 日志 4 分钟落了 25 条 histogram）。
            // 现在要求：慢帧 ≥2% 且 ≥4 帧，或最差帧 ≥50ms（卡死级），或真有冻帧，或窗口跨后台。
            boolean interesting = frozenFrames > 0 || worst >= 50 || partial
                    || (slow >= 4 && slow * 100L >= frames * 2L);
            // 只决定「这条 histogram 落不落盘」，不影响下面的 fps.drop / jank.window 判定
            final boolean logHist = interesting || (nowMs - greenAt >= GREEN_GAP_MS);
            if (logHist && !interesting) greenAt = nowMs;
            try {
                JSONObject h = new JSONObject();
                h.put("frames", frames);                       // 窗口内前台帧数
                h.put("h8", hist[0]);                          // ≤8ms（120Hz 上的正常帧）
                h.put("h8_16", hist[1]);                       // 9~16ms（60Hz 正常帧 / 120Hz 掉 1 帧）
                h.put("h16_32", hist[2]);                      // 17~32ms（120Hz 掉 2-3 帧）
                h.put("h32_50", hist[3]);                      // 33~50ms（严重）
                h.put("h50", hist[4]);                         // >50ms（卡死级）
                h.put("refresh_hz", Math.round(DisplayWatch.hz() * 10) / 10f);  // 这块屏当前刷新率
                h.put("budget_ms", budget);                    // 一帧预算
                h.put("slow_ms", slowLine);                    // 慢帧门槛（毫秒，= 16；和 h16_32 的下界同一个数）
                // 预算倍数桶：同一个 dt、闭区间 —— r1 = ≤1×budget、r2 = 1~2×、r3 = 2~3×、r4 = 3~6×、r5 = >6×。
                // budget 是整数毫秒时 r1 恒等于 h8（同一份数据、同一套边界），两套桶不会再互相矛盾。
                // 2.16.1：删掉 r1..r5（预算倍数桶）。
                // 为什么删：倍数桶的区间是 (2×,3×] = 17~24ms，而毫秒桶 h16_32 是 17~32ms —— 边界不同却
                // 长得像同一件事，日志里就出现「r3:2 但 h16_32:3」这种看着矛盾的数。留一套就够：
                // 毫秒桶描述形状，slow 描述「有几帧超了门槛」，两者由同一份 dt 一次判完，可对账。
                h.put("slow", slow);                           // 慢帧数（恒 == h16_32 + h32_50 + h50，2.30.150）
                h.put("fg_ms", fgMs);                          // 窗口内真正在前台的毫秒
                h.put("span_ms", span);                        // 窗口总跨度（跨后台时会远大于 5000）
                if (partial) h.put("partial", 1);              // 1 = 这个窗口跨了后台/息屏，结论只看形状别当整窗
                // 2.16.5：原来叫 frozen / frozen_ms，含义是「跨后台被排除的间隔段数」，
                // 和「冻帧」这个词天然冲突（frozen:27 + h50:0 像是「27 帧卡死却一帧没记」）。
                // 2.30.150：那对旧别名正式删掉，只剩下面两组，名字、含义、阈值一一对应：
                //   bg_gap_segments / bg_gap_ms  —— 跨后台的间隔（**不计入任何分桶**，是切到后台了）
                //   frozen_frames / frozen_ms_min —— 真的冻帧：前台单帧 ≥ frozen_ms_min，计入 h50
                if (bgGap > 0) {
                    h.put("bg_gap_segments", bgGap);            // 跨后台间隔段数（已从帧统计里剔除）
                    h.put("bg_gap_ms", bgGapMs);                // 这些段合计多少毫秒
                }
                if (frozenFrames > 0) {
                    h.put("frozen_frames", frozenFrames);       // 前台 ≥700ms 的帧数（已计入 h50）
                    h.put("frozen_ms_min", FROZEN_FRAME_MS);    // 冻帧阈值，毫秒 —— 光看数不知道门槛会误读
                }
                if (logHist)
                Logx.perf(Logx.INFO, LogEvents.FRAME_HISTOGRAM,
                        // msg 只写「毫秒区间」，单位写死在数字旁边：
                        // 以前写「≤1×」不带数值，120Hz 上配 h8=0 看会以为两套桶对不上。
                        "帧分布（预算 " + budget + "ms）≤8ms:" + hist[0] + " ≤16ms:" + hist[1]
                                + " ≤32ms:" + hist[2] + " ≤50ms:" + hist[3] + " >50ms:" + hist[4]
                                + " · 慢 " + slow + " 帧(>" + slowLine + "ms)"
                                + (frozenFrames > 0 ? " · 冻帧(≥" + FROZEN_FRAME_MS + "ms) " + frozenFrames : "")
                                + (bgGap > 0 ? " · 另排除 " + bgGap + " 段跨后台间隔(" + bgGapMs + "ms)" : "")
                                + (partial ? "（跨后台残缺窗）" : ""), h);
            } catch (Throwable ignored) {
            }

            // ② fps.drop：整体帧率塌了（往往是系统限帧/省电/热降频，不是单帧代码慢）
            // 残缺窗口（跨后台）不判：那时分母是「前台毫秒」不是 5000，判出来一定是假掉帧
            if (!partial) {
                try {
                    DisplayWatch.fpsDrop(frames, fgMs, span, worst);
                } catch (Throwable ignored) {
                }
            }

            double ratio = slow * 1.0 / frames;
            if (partial) return;                       // 残缺窗口不判 jank.window（直方图已经足够看形状）
            if (ratio < 0.2 && worst < 200) return;
            if (nowMs - lastJankLog < MIN_LOG_GAP_MS) return;
            lastJankLog = nowMs;
            try {
                JSONObject d = new JSONObject();
                d.put("frames", frames);                     // 前台帧数
                d.put("slow", slow);                         // 超过动态门槛（2×预算）的帧数
                d.put("ratio", Math.round(ratio * 100));     // slow 占比（百分比整数，老字段）
                d.put("slow_pct", Math.round(ratio * 1000) / 10f);  // 同上但保留一位小数（percent）
                d.put("worst_ms", worst);                    // 只算前台帧，后台冻出来的洞不会污染这一项
                d.put("avg_ms", Math.round(WINDOW_MS * 1.0 / Math.max(1, frames)));  // 平均帧间隔（按窗口时长算）
                d.put("refresh_hz", Math.round(DisplayWatch.hz() * 10) / 10f);  // 判定依据：屏幕刷新率
                d.put("budget_ms", budget);                  // 一帧预算 = 1000/refresh_hz
                d.put("slow_ms", slowLine);                  // 慢帧门槛（毫秒，= h16_32 的下界 16）
                d.put("p95_ms", p95);                        // 95% 的帧都在这个时长以内
                d.put("p99_ms", p99);                        // 99% 的帧都在这个时长以内（看长尾）
                d.put("samples", sampleN);                   // 分位数用了多少帧样本
                // 2.30.150：see frame.histogram —— 跨后台段数与冻帧数分开，旧名 frozen/frozen_ms 已删
                if (bgGap > 0) {
                    d.put("bg_gap_segments", bgGap);         // 这 5 秒里有几段跨后台间隔（已从帧统计剔除）
                    d.put("bg_gap_ms", bgGapMs);             // 这些段合计多少毫秒
                }
                if (frozenFrames > 0) {
                    d.put("frozen_frames", frozenFrames);    // 前台 ≥700ms 的帧数（已计入 h50）
                    d.put("frozen_ms_min", FROZEN_FRAME_MS); // 冻帧阈值
                }
                Logx.perf(LogEvents.JANK_WINDOW, (WINDOW_MS / 1000) + " 秒内 " + frames + " 帧（" + d.opt("refresh_hz") + "Hz，预算 "
                        + budget + "ms），" + slow + " 帧超 " + slowLine + "ms，最慢 " + worst
                        + "ms，p95 " + p95 + "ms", d);
            } catch (Throwable ignored) {
            }
        }
    }

    // ------------------------------------------------------------------ 工具

    /** 第 p 分位（p = 0.95 / 0.99）；样本太少就返回最慢那一帧。 */
    private static long pct(int n, double p) {
        if (n <= 0) return 0;
        int[] copy = new int[n];
        System.arraycopy(winSamples, 0, copy, 0, n);
        java.util.Arrays.sort(copy);
        int idx = (int) Math.min(n - 1, Math.max(0, Math.ceil(p * n) - 1));
        return copy[idx];
    }

    /** 这一帧间隔 [from, to] 里有多少毫秒落在「后台区间」。 */
    private static long bgOverlap(long from, long to) {
        long s = bgAt;
        if (s <= 0) return 0;
        long e = bgEndAt > 0 ? bgEndAt : to;
        long a = Math.max(from, s);
        long b = Math.min(to, e);
        return b > a ? b - a : 0;
    }

    /** 主线程当前堆栈（只允许看门狗线程调用）。 */
    private static String mainStack(int n) {
        try {
            StackTraceElement[] st = Looper.getMainLooper().getThread().getStackTrace();
            StringBuilder sb = new StringBuilder();
            int c = 0;
            for (StackTraceElement e : st) {
                String s = e.toString();
                if (s.startsWith("java.lang.Thread.getStackTrace")) continue;
                sb.append("at ").append(s).append('\n');
                if (++c >= n) break;
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    private static String cut(String s, int max) {
        if (s == null) return "";
        s = s.trim();
        return s.length() <= max ? s : s.substring(0, max);
    }
}
