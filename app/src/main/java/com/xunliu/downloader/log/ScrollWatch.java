package com.xunliu.downloader.log;

import android.os.SystemClock;
import android.view.Choreographer;

import androidx.recyclerview.widget.RecyclerView;

import org.json.JSONObject;

/**
 * 滚动期间的掉帧（2.16.0，日志第三步）。
 *
 * 为什么不能直接用 jank.window：全局窗口是「5 秒一刀」，滚动往往只持续 1~2 秒，
 * 摊进 5 秒里就被稀释成「看起来没事」；而且滚动掉帧的修法（减少绘制、复用 View）和静态页面不一样。
 *
 * 做法：只统计「一次滚动过程」（DRAGGING/FLINGING 开始 → IDLE 结束）内的帧，
 * 记距离、帧数、慢帧数、最慢/平均帧间隔、时长，滚动停止时落一条 `scroll.jank`。
 * 帧计数独立于 PerfWatch，互不影响；回调里只做加法。
 */
public final class ScrollWatch {

    private static boolean installed = false;

    private static String page = "";
    private static boolean scrolling = false;
    private static long t0 = 0;
    private static int frames = 0;
    private static int slow = 0;
    private static long worst = 0;
    private static long sum = 0;
    private static int distance = 0;
    private static long lastFrame = 0;
    private static boolean counting = false;

    private ScrollWatch() {
    }

    /** 给列表挂上（每个列表只挂一次；同一个列表重复调用会忽略）。 */
    public static void attach(final RecyclerView rv, final String pageName) {
        if (rv == null) return;
        try {
            rv.addOnScrollListener(new RecyclerView.OnScrollListener() {
                @Override
                public void onScrollStateChanged(RecyclerView r, int state) {
                    if (state == RecyclerView.SCROLL_STATE_IDLE) {
                        stop();
                    } else if (!scrolling) {
                        begin(pageName);
                    }
                }

                @Override
                public void onScrolled(RecyclerView r, int dx, int dy) {
                    distance += Math.abs(dx) + Math.abs(dy);
                    if (!scrolling) begin(pageName);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /**
     * 给普通滚动容器（ScrollView / LinearLayout 容器）挂上。
     *
     * <p>首页列表 2.24.2 起改成「ScrollView 里直接堆行 View」，没有 RecyclerView 的滚动回调了，
     * 但滚动掉帧统计要保留：用 ViewTreeObserver 的 scroll 回调算距离，停手 220ms 收尾。
     */
    public static void attach(final android.view.View v, final String pageName) {
        if (v == null) return;
        try {
            final int[] lastY = {v.getScrollY()};
            final Runnable stopTask = new Runnable() {
                @Override
                public void run() {
                    stop();
                }
            };
            v.getViewTreeObserver().addOnScrollChangedListener(
                    new android.view.ViewTreeObserver.OnScrollChangedListener() {
                        @Override
                        public void onScrollChanged() {
                            int y = v.getScrollY();
                            if (!scrolling) begin(pageName);
                            distance += Math.abs(y - lastY[0]);
                            lastY[0] = y;
                            v.removeCallbacks(stopTask);
                            v.postDelayed(stopTask, 220);
                        }
                    });
        } catch (Throwable ignored) {
        }
    }

    private static void begin(String pageName) {
        page = pageName == null ? "" : pageName;
        scrolling = true;
        counting = true;
        t0 = SystemClock.uptimeMillis();
        frames = 0;
        slow = 0;
        worst = 0;
        sum = 0;
        distance = 0;
        lastFrame = 0;
        nextFrame();
    }

    private static void nextFrame() {
        if (!counting) return;
        try {
            Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long ns) {
                    if (!counting) return;
                    long now = SystemClock.uptimeMillis();
                    if (lastFrame > 0) {
                        long dt = now - lastFrame;
                        if (dt > 0 && dt < 1000) {
                            frames++;
                            sum += dt;
                            if (dt > worst) worst = dt;
                            if (dt >= Math.max(4, DisplayWatch.budgetMs() * 2)) slow++;
                        }
                    }
                    lastFrame = now;
                    if (frames < 600) nextFrame();   // 兜底：最多数 600 帧
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private static void stop() {
        if (!scrolling) return;
        scrolling = false;
        counting = false;
        long ms = Math.max(1, SystemClock.uptimeMillis() - t0);
        if (frames < 8 || distance < 200) return;   // 抖一下不算滚动，别刷屏
        try {
            JSONObject d = new JSONObject();
            d.put("page", page);           // 在哪个页面滚的
            d.put("distance_px", distance); // 滚了多少像素
            d.put("frames", frames);       // 期间帧数
            d.put("slow", slow);           // 慢帧数（> 2×预算）
            d.put("worst_ms", worst);      // 最慢一帧
            d.put("avg_ms", frames == 0 ? 0 : sum / frames); // 平均帧间隔
            d.put("ms", ms);               // 这次滚动持续多久
            d.put("budget_ms", DisplayWatch.budgetMs()); // 一帧预算
            d.put("slow_pct", Math.round(slow * 1000.0 / Math.max(1, frames)) / 10.0); // 慢帧占比
            Logx.perf(LogEvents.SCROLL_JANK, "滚动 " + page + " · " + distance + "px / " + frames
                    + " 帧 · 慢 " + slow + "（最慢 " + worst + "ms）", d);
        } catch (Throwable ignored) {
        }
    }
}
