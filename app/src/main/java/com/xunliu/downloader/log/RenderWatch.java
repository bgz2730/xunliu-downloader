package com.xunliu.downloader.log;

import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.FrameMetrics;
import android.view.Window;

import org.json.JSONObject;

/**
 * 渲染线程 / GPU 侧的耗时（2.16.0，日志第二步的第三块）。
 *
 * 为什么要它：`jank.window` 只告诉你「这一帧慢了」，但慢在**主线程**（布局/绑定）还是**GPU**
 * （过度绘制、大图、模糊），修法完全相反。`FrameMetrics` 是系统给的逐帧拆解（API 24+），
 * 不需要任何第三方库，也不占主线程：
 *
 *   DRAW           主线程把这一帧录进 DisplayList 花了多久
 *   LAYOUT_MEASURE 测量 + 布局
 *   SYNC_DELAY     vsync 到真正开始干活之间的等待（排队）
 *   INPUT_HANDLING 处理触摸事件花了多久
 *   GPU_DURATION   GPU 真正把这一帧画出来（API 31+）
 *   TOTAL_DURATION 这一帧从 vsync 到画完
 *
 * 每 5 秒汇总一条 `render.thread`；触摸到的第一帧额外记一条 `input.latency`（down_to_draw）。
 * 全部走 Logx 的异步队列，回调里只做 long 累加。
 */
public final class RenderWatch {

    /**
     * 汇总窗口（毫秒）。2.16.5：5 秒 → 10 秒。
     * render.thread 是「形态汇总」不是告警，5 秒一条在 120Hz 上等于每分钟 12 条全绿；
     * 拉到 10 秒后同一小时少一半噪声，帧数也翻倍（1000+ 帧），avg/max 更稳。
     * 单帧异常的告警不在这里：那是 PerfWatch 的 frame.stall / jank.window 负责。
     */
    private static final long WINDOW_MS = 10000;
    /** input.latency 的采样门槛：按下到画出超过这个值（毫秒）一律记一条。 */
    private static final long INPUT_SAMPLE_MS = 16;
    /** 正常的（≤ INPUT_SAMPLE_MS）每这么多次只留一条样本。 */
    private static final int INPUT_SAMPLE_EVERY = 20;
    /** 正常触摸的累计计数（只在跳过时自增，用来凑够 INPUT_SAMPLE_EVERY）。 */
    private static int inputFastN = 0;
    private static final int MIN_FRAMES = 20;

    private static boolean installed = false;
    private static long winStart = 0;
    private static int n = 0;             // 窗口内**唯一帧**数（已按 vsync 去重）
    private static int dup = 0;           // 被去重掉的重复回调数（同一帧被回调多次）
    // 单位统一用微秒累加：draw 一帧常常 <1ms，用毫秒整数累加会被截成 0（2.16.1 修的就是这个）
    private static long sumDrawUs = 0;
    private static long sumMainUs = 0;
    private static long sumGpuUs = 0;
    private static int nGpu = 0;
    private static long maxTotalUs = 0;
    private static long maxMainUs = 0;    // 最慢那一帧的主线程耗时（判 who 用）
    private static long maxGpuUs = 0;     // 最慢那一帧的 GPU 耗时
    private static long lastVsync = -1;   // 上一帧的 INTENDED_VSYNC（去重用）
    private static long lastDownAt = 0;   // 最近一次 ACTION_DOWN 的时刻（算 down_to_draw）
    /**
     * 前台毫秒累计（2.16.7）：fps 的分母必须是「真正在前台的时间」。
     * 0652 日志里 span 32s/50s/39s 的窗口报出 18.1/17.1/29.6fps —— 那是切后台期间没有帧回调、
     * 但 span 还在走造成的假低帧率，看着像「卡成 PPT」，其实前台一秒就画完了。
     */
    private static long fgMs = 0;
    private static long fgAt = 0;         // 本次转前台那一刻（0 = 当前在后台）
    private static long lastDispatchMs = 0;

    private RenderWatch() {
    }

    /** 在 Activity.onCreate（setContentView 之后）调一次。 */
    public static void attach(Window w) {
        if (installed || w == null || Build.VERSION.SDK_INT < 24) return;
        installed = true;
        try {
            w.addOnFrameMetricsAvailableListener(new Window.OnFrameMetricsAvailableListener() {
                @Override
                public void onFrameMetricsAvailable(Window window, FrameMetrics m, int dropCount) {
                    try {
                        onFrame(m);
                    } catch (Throwable ignored) {
                    }
                }
            }, new Handler(Looper.getMainLooper()));
        } catch (Throwable ignored) {
        }
    }

    /** 前后台切换（2.16.7，App 的生命周期回调里调）：累计真正在前台的毫秒，fps 用它当分母。 */
    public static void setForeground(boolean fg) {
        long now = SystemClock.uptimeMillis();
        if (fg) {
            if (fgAt == 0) fgAt = now;
        } else {
            if (fgAt > 0) {
                fgMs += Math.max(0, now - fgAt);
                fgAt = 0;
            }
        }
    }

    /** 触摸按下时调（MainActivity.dispatchTouchEvent 里）：用来算「按下去到画出来」。 */
    public static void onTouchDown(long atMs) {
        lastDownAt = atMs;
    }

    /** dispatchTouchEvent 处理完一次事件后调：记录主线程处理触摸花了多久。 */
    public static void onDispatched(long ms) {
        lastDispatchMs = ms;
    }

    private static void onFrame(FrameMetrics m) {
        long drawUs = m.getMetric(FrameMetrics.DRAW_DURATION) / 1000L;
        long layoutUs = m.getMetric(FrameMetrics.LAYOUT_MEASURE_DURATION) / 1000L;
        long totalUs = m.getMetric(FrameMetrics.TOTAL_DURATION) / 1000L;
        long input = m.getMetric(FrameMetrics.INPUT_HANDLING_DURATION) / 1000000L;
        long gpuUs = Build.VERSION.SDK_INT >= 31 ? m.getMetric(FrameMetrics.GPU_DURATION) / 1000L : -1;

        // 同一帧可能被回调多次（部分 ROM 上窗口和它的子 Surface 各回调一次），
        // 不去重就会出现「120Hz 屏 5 秒 1200 帧」这种不可能的数（2.16.1 修）。
        // 判据用 INTENDED_VSYNC_TIMESTAMP：同一帧的这个值必然相同，且它是系统给的，不需要自己猜。
        long vsync = m.getMetric(FrameMetrics.INTENDED_VSYNC_TIMESTAMP);
        if (vsync != 0 && vsync == lastVsync) {
            dup++;
            return;
        }
        lastVsync = vsync;

        long draw = drawUs / 1000L;
        long total = totalUs / 1000L;

        // ① 触摸 → 这一帧画出来：只在「刚按过」的那一帧记，别的帧不掺进来
        if (lastDownAt > 0) {
            long downToDraw = Math.max(0, SystemClock.uptimeMillis() - lastDownAt);
            lastDownAt = 0;
            // 2.30.150 日志降密：>16ms 必记，正常的（≤16ms，一帧内就画完）每 N 次只留一条样本。
            // 以前每次触摸都一条，1231-0059 那份日志 598 条 input.latency，绝大多数是 3~12ms 的绿流水。
            // 采样计数放在这里自增，跳过的那几次不占 IO、也不进队列。
            boolean latencySlow = downToDraw > INPUT_SAMPLE_MS;
            boolean latencySample = false;
            if (!latencySlow) {
                // 正常的（≤16ms）：每 INPUT_SAMPLE_EVERY 次留一条，其余只计数、不落盘
                latencySample = (++inputFastN % INPUT_SAMPLE_EVERY) == 0;
            }
            if (!latencySlow && !latencySample) {
                lastDispatchMs = 0;      // 跳过的这一次：清掉暂存，下面 ② 的窗口累计照常
            } else try {
                JSONObject d = new JSONObject();
                d.put("down_to_draw_ms", downToDraw);      // 按下到这一帧画出来（毫秒）
                d.put("dispatch_ms", lastDispatchMs);      // 主线程处理这次触摸用了多久
                d.put("handler_ms", Math.max(0, downToDraw - lastDispatchMs)); // 剩下的排队/渲染等待
                d.put("input_ms", input);                  // 系统统计的输入处理耗时
                d.put("frame_ms", total);                  // 这一帧总时长
                d.put("refresh_hz", Math.round(DisplayWatch.hz() * 10) / 10.0); // 屏幕刷新率
                // 级别按阈值给（2.16.1 修）：以前一律 WARN，2ms/4ms 也报 WARN，56 条里全是噪声。
                // ≤16ms 是「一帧内完成」，正常；>16ms 已经在掉帧；>50ms 用户能明显感到「点了没反应」。
                int lvl = downToDraw > 50 ? Logx.ERROR : (downToDraw > INPUT_SAMPLE_MS ? Logx.WARN : Logx.INFO);
                d.put("sampled", latencySample ? 1 : 0);   // 1 = 这是每 N 次留的那条正常样本（不是慢的）
                Logx.perf(lvl, LogEvents.INPUT_LATENCY, "按下到画出 " + downToDraw + "ms（处理 "
                        + lastDispatchMs + "ms）", d);
            } catch (Throwable ignored) {
            }
            lastDispatchMs = 0;
        }

        // ② 窗口累计
        long now = SystemClock.uptimeMillis();
        if (winStart == 0) winStart = now;
        n++;
        sumDrawUs += drawUs;
        sumMainUs += layoutUs + drawUs;
        if (gpuUs >= 0) {
            sumGpuUs += gpuUs;
            nGpu++;
        }
        if (totalUs > maxTotalUs) {
            // 记住最慢那一帧的拆分：avg 说不清 48ms 是谁的，单帧拆分能
            maxTotalUs = totalUs;
            maxMainUs = layoutUs + drawUs;
            maxGpuUs = gpuUs;
        }

        long span = now - winStart;
        if (span < WINDOW_MS) return;
        int frames = n;
        int dupN = dup;
        // 平均一律用「微秒累加 / 帧数 / 1000」，保留一位小数：
        // 以前是「每帧毫秒整数相加再除」，draw 常年 0.6ms → 每帧都被截成 0 → 平均值恒为 0，
        // 于是出现 draw_ms:0 / main_ms:0 却 max_ms:48 的"自相矛盾"（其实是截断，不是没耗时）。
        double drawAvg = frames == 0 ? 0 : round1(sumDrawUs / 1000.0 / frames);
        double mainAvg = frames == 0 ? 0 : round1(sumMainUs / 1000.0 / frames);
        double gpuAvg = nGpu == 0 ? -1 : round1(sumGpuUs / 1000.0 / nGpu);
        long worst = maxTotalUs / 1000L;
        long worstMain = maxMainUs / 1000L;
        long worstGpu = maxGpuUs < 0 ? -1 : maxGpuUs / 1000L;
        // 前台毫秒（窗口内）：在窗口结算时把「当前这段前台时间」也结算进去
        long fgInWin = fgMs;
        if (fgAt > 0) fgInWin += Math.max(0, now - fgAt);
        // 跨后台的窗（span 远大于 WINDOW_MS）不做结论：帧数只代表前台那几秒
        boolean partial = span > WINDOW_MS * 3 / 2;
        // 2.30.151 fps 口径统一：一律 frames / span_ms（窗口真实跨度），不再按「前台毫秒」当分母。
        // 为什么改：1231-0108 里出现过 span 10006 / fg_ms 10116 / fps 111.3 —— 前台毫秒比窗口还长，
        // 分母一大一小就出来 111.3 这种「比 120Hz 低一点、但帧数又对不上」的数。同一个指标只有一个分母。
        long denom = span > 0 ? span : WINDOW_MS;
        double fps = denom <= 0 ? 0 : round1(frames * 1000.0 / denom);
        // 前台口径单独给一个名字，想看「真在前台那段有多顺」用它，别去猜 fps 是拿什么除的
        double fpsFg = fgInWin > 0 ? round1(frames * 1000.0 / fgInWin) : 0;
        fgMs = 0;
        if (fgAt > 0) fgAt = now;
        winStart = now;
        n = 0;
        dup = 0;
        sumDrawUs = 0;
        sumMainUs = 0;
        sumGpuUs = 0;
        nGpu = 0;
        maxTotalUs = 0;
        maxMainUs = 0;
        maxGpuUs = 0;
        if (frames < MIN_FRAMES) return;
        try {
            JSONObject d = new JSONObject();
            d.put("draw_ms", drawAvg);      // 主线程录制显示列表（平均，一位小数）
            d.put("main_ms", mainAvg);      // 主线程 布局+测量+录制（平均，一位小数）
            d.put("gpu_ms", gpuAvg);        // GPU 执行（平均，-1 = 这个系统不提供）
            // 2.30.151：删掉旧名 max_ms —— 它和 max_total_ms 是同一个值（1231-0108 里逐条都相等），
            // 两个名字并排只会让人怀疑「到底哪个才是总时长」。只留名字说得清的那个。
            d.put("max_total_ms", worst);   // 【最慢一帧】总时长（vsync → 这一帧呈现完成），毫秒
            d.put("max_main_ms", worstMain);      // 最慢那一帧里主线程（layout+measure+draw 录制）占多少
            d.put("max_gpu_ms", worstGpu);        // 最慢那一帧里 GPU 执行占多少（API<31 是 -1）
            // 余量 = 总时长 - 主线程 - GPU：这段既不是主线程在算、也不是 GPU 在画，
            // 而是「等 VSYNC / 等交换缓冲（dequeueBuffer / queueBuffer / present）」。
            // 以前只有 max_ms:12 配 max_main_ms:1 / max_gpu_ms:4，读者会以为「12 是主线程」或「数错了」——
            // 现在把余量单独给出来，12 = 1 + 4 + 7，一眼能对账。
            long waitMs = worst - worstMain - (worstGpu > 0 ? worstGpu : 0);
            // 2.30.151：这段余量的名字必须自解释 —— 它不是主线程在算，也不是 GPU 在画，
            // 是这一帧交出去以后等 VSYNC / 等交换缓冲（dequeue/queueBuffer/present）的时间。
            // 看到 max_wait_ms 大，别去查主线程栈，那是合成器/显示器节拍问题。
            d.put("max_wait_ms", Math.max(0, waitMs));   // 等 VSYNC/交换缓冲占比（非主线程阻塞）
            d.put("max_wait_note", "not_main_thread_block");
            d.put("frames", frames);        // 窗口内**唯一帧**数（已按 vsync 去重）
            // dup_skipped：被去重掉的重复回调次数。它等于 frames 不代表「一半是假的」——
            // 同一帧窗口和子 Surface 各回调一次，所以正常就是「唯一帧数 ≈ 重复数」；
            // 0 才说明这台 ROM 一帧只回调一次。需要看真实帧率请用 fps（= frames / span_ms）。
            // 2.30.151：删掉旧名 dup —— 和 dup_skipped 永远是同一个数，留两个纯属噪音。
            // dup_skipped 的准确含义：同一 vsync 上被系统重复回调的次数（窗口 + 子 Surface 各回调一次），
            // 这些回调被丢掉不计入 frames。它 ≈ frames 是这台 ROM 的正常行为（1 帧回调 2 次），
            // 不是「一半帧是假的」；要看真实帧率读 fps（= frames / span_ms）。
            d.put("dup_skipped", dupN);
            d.put("dup_note", "same_vsync_repeat_callbacks");
            d.put("span_ms", span);         // 窗口实际跨度（用来核对 frames 合不合理）
            d.put("fg_ms", fgInWin);        // 窗口内真正前台的毫秒（只作参考，不再当 fps 分母）
            d.put("fps", fps);              // frames / span_ms —— 唯一口径，直接和 refresh_hz 比
            d.put("fps_fg", fpsFg);         // 前台口径的帧率（frames / fg_ms），仅供对照
            d.put("fps_src", "span_ms");    // 明确 fps 的分母是什么
            // 2.16.7：跨后台的窗口会标 partial —— 这时 fps 只代表前台那几秒，别当成整窗结论
            if (partial) d.put("partial", 1);
            d.put("budget_ms", DisplayWatch.budgetMs());  // 一帧预算
            d.put("refresh_hz", Math.round(DisplayWatch.hz() * 10) / 10.0);
            // who：看**最慢那一帧**是谁的（看平均值会得出「主线程 0ms」这种没意义的结论）
            // 2.16.7：加 "wait" 一档 —— 0652 日志里出现过 who:gpu 而 GPU 只有 3ms、等 vsync 34ms 的条目，
            // 「等 VSYNC / 等交换缓冲」不是 GPU 在算，单独给一档才不会把人往 GPU 优化上带。
            long waitJudge = Math.max(0, worst - worstMain - (worstGpu > 0 ? worstGpu : 0));
            String who = "main";
            long top = worstMain;
            if (worstGpu > top) {
                who = "gpu";
                top = worstGpu;
            }
            if (waitJudge > top) who = "wait";
            d.put("who", who);
            Logx.perf(Logx.INFO, LogEvents.RENDER_THREAD,
                    "平均 主 " + mainAvg + "/绘制 " + drawAvg + "/GPU " + gpuAvg + "ms · 峰值 "
                            + worst + "ms 总（主 " + worstMain + " / GPU " + worstGpu
                            + " / 等vsync与交换 " + d.opt("max_wait_ms") + "，非主线程阻塞）· "
                            + fps + "fps · 同 vsync 重复回调跳过 " + dupN + " 次", d);
        } catch (Throwable ignored) {
        }
    }

    private static double round1(double v) {
        return Math.round(v * 10.0) / 10.0;
    }
}
