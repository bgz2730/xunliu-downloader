package com.xunliu.downloader.log;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;

import org.json.JSONObject;

import java.util.ArrayList;

/**
 * 「点下去 → 界面真的渲染出来」花了多久（ui.click 的 click_to_render_ms）。
 *
 * 为什么需要：2.10.0 的 ui.click 是**点的那一刻**就打，只能看到「点了几次」，
 * 看不到「这一次点完多久才响应」。压测时只能去翻 jank.window / frame.stall 反推，
 * 而那两个讲的是「这一帧卡了多久」，不是「这次点击等了多久」——两件事。
 *
 * 怎么量（主线程）：
 *   1. 点击发生时记下 t0，先挂到待收队列里（一次点击一条，不做任何去重）；
 *   2. 用 Choreographer 等两帧：第 1 帧是「点击那条消息跑完、界面开始布局」，
 *      第 2 帧是「这一帧已经画出来」，到这一刻才算渲染完成；
 *   3. 如果是打开了新页面，{@code App.onActivityResumed} 会调 {@link #onPageEnter(String)}，
 *      那条点击就地收尾（Activity 启动比数帧更准），render 标成 page.enter；
 *   4. 兜底：1.2 秒还没等到帧（比如界面根本没变、或进程被冻），照样落一条，render 标 timeout。
 *
 * 字段（都写进 ui.click 的 d，公共字段一个没动）：
 *   click_to_render_ms  点下去到首帧渲染完成的毫秒数
 *   frames              等了几帧才收到（2 = 正常；page.enter / timeout 时不写具体帧数）
 *   render              收尾方式：frame（数帧）/ page.enter（开了新页面）/ timeout（兜底）
 *   render_page         开了新页面时，落到哪个页面
 *
 * 线程：只能在主线程调用（Choreographer / Handler 都是主线程）。
 * 并发：压测连点时每条点击各算各的，不会互相覆盖（不做 300ms 去重 —— 那会把真实连点吞掉）。
 */
public final class ClickTrace {

    /** 最多同时挂这么多条待收点击；超了就把最老的按 timeout 收掉，避免无限堆积。 */
    private static final int MAX_PENDING = 16;
    /** 兜底时长：超过这么久还没等到帧，就按 timeout 收尾（不再等）。 */
    private static final long MAX_WAIT_MS = 1200;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static final ArrayList<Rec> PENDING = new ArrayList<>();
    private static Choreographer choreo;

    private ClickTrace() {
    }

    /** 一条待收的点击。 */
    private static final class Rec {
        long t0;              // 点击发生的时刻（uptimeMillis）
        long tFirst;          // 第 1 帧到达的时刻（0 = 一帧都没等到）
        String page;          // 在哪个页面点的
        String label;         // 点了什么（已脱敏）
        JSONObject d;         // 原始 d（page / label 等）
        int frames;           // 已经等到的帧数
        boolean closed;       // 是否已经收尾（防重复）
        String clickId;       // 链路 id（ClickChain 生成，串起 click.trace.* 三个阶段）
    }

    /**
     * 记一次点击：先挂起，等首帧画出来再落 ui.click。
     *
     * @param page  当前页面名
     * @param label 点了什么（已脱敏）
     * @param d     原始字段（会被原样带进 ui.click 的 d）
     */
    public static void start(String page, String label, JSONObject d) {
        final Rec r = new Rec();
        r.t0 = SystemClock.uptimeMillis();
        r.page = page == null ? "" : page;
        r.label = label == null ? "" : label;
        r.d = d == null ? new JSONObject() : d;
        // 同时开一条「点击链路」：click.trace.start → stage → end，和 ui.click 并列记录
        r.clickId = ClickChain.begin(r.page, r.label);
        synchronized (PENDING) {
            if (PENDING.size() >= MAX_PENDING) {
                // 堆太多了：把最老的那条按 timeout 收掉（先收再放，避免递归）
                Rec old = PENDING.remove(0);
                emit(old, "timeout", 0, null);
            }
            PENDING.add(r);
        }
        nextFrame(r);
        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                close(r, "timeout", 0, null);
            }
        }, MAX_WAIT_MS);
    }

    /** 等下一帧；收到后帧数 +1，第 2 帧就算「这一帧已经画出来了」。 */
    private static void nextFrame(final Rec r) {
        try {
            if (choreo == null) choreo = Choreographer.getInstance();
            choreo.postFrameCallback(new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    if (r.tFirst == 0) {
                        r.tFirst = SystemClock.uptimeMillis();   // 第 1 帧到达（= 界面开始重绘）
                        ClickChain.stage("first_frame");
                    }
                    r.frames++;
                    if (r.frames >= 2) ClickChain.stage("draw");
                    if (r.frames >= 2) {
                        close(r, "frame", r.frames, null);
                    } else {
                        nextFrame(r);
                    }
                }
            });
        } catch (Throwable t) {
            close(r, "timeout", r.frames, null);
        }
    }

    /**
     * 新页面起来了：把还没收尾的点击就地收掉（Activity 启动比数帧更准）。
     *
     * 只收「最近这一条」：连点之后开页面，最早那几条该按各自的帧正常收，
     * 不该因为新页面起来就一起被拉到同一个时间点。
     *
     * @param page 落到哪个页面
     */
    public static void onPageEnter(String page) {
        Rec last = null;
        synchronized (PENDING) {
            if (!PENDING.isEmpty()) last = PENDING.get(PENDING.size() - 1);
        }
        if (last != null) close(last, "page.enter", last.frames, page);
        // window.visible：页面真的可见了（这条点击的终点），并顺手收掉 click.trace 链路
        ClickChain.onPageVisible(page, last == null ? 0 : last.frames);
    }

    /** 收尾：从待收队列里摘掉并落一条 ui.click（同一条只落一次）。 */
    private static void close(Rec r, String how, int frames, String renderPage) {
        if (r == null) return;
        synchronized (PENDING) {
            if (r.closed) return;
            r.closed = true;
            PENDING.remove(r);
        }
        emit(r, how, frames, renderPage);
    }

    private static void emit(Rec r, String how, int frames, String renderPage) {
        try {
            long cost = Math.max(0, SystemClock.uptimeMillis() - r.t0);
            JSONObject d = r.d;
            d.put("page", r.page);                    // 在哪个页面点的
            d.put("label", r.label);                  // 点了什么
            d.put("click_to_render_ms", cost);        // 点下去到首帧渲染完成（毫秒）
            // 把这一段再拆两半：点下去到「界面开始重绘」/ 重绘到「这一帧画完」。
            // 70ms 这种毛刺一看就知道该往哪查：first_ms 大 = 主线程忙（输入/布局/数据绑定），
            // draw_ms 大 = 绘制本身重（GPU/过度绘制）。缺字段 = 没等到帧（page.enter / timeout）。
            if (r.tFirst > 0) {
                long first = Math.max(0, r.tFirst - r.t0);
                d.put("first_ms", first);             // 点到第 1 帧（毫秒）
                d.put("draw_ms", Math.max(0, cost - first));  // 第 1 帧到画完（毫秒）
            }
            d.put("render", how);                     // frame / page.enter / timeout
            // 2.30.151：ui.click 自己带慢标记 —— 以前只有 click.trace.end 里有 slow，
            // 而 2.30.150 起快点击不再写 click.trace.*，结果「商店 37ms」这条 ui.click
            // 在日志里看不出它是慢的（要人去比 2×budget 才知道）。判定和链路完全同一把尺：
            // slow = click_to_render_ms > 2 × 一帧预算（120Hz 上就是 >16ms）。
            long budget = DisplayWatch.budgetMs();
            long slowLine = budget * 2;
            d.put("budget_ms", budget);               // 一帧预算（1000/refresh_hz）
            d.put("slow_ms", slowLine);               // 慢点击门槛 = 2 × 预算
            d.put("slow", cost > slowLine);           // 超门槛就是慢（商店 37ms → true）
            if ("frame".equals(how)) d.put("frames", frames);   // 等了几帧（正常是 2）
            if (renderPage != null && !renderPage.isEmpty()) {
                d.put("render_page", renderPage);     // 开了新页面时落到哪个页面
            }
            if (r.clickId != null) d.put("clickId", r.clickId);   // 串起 click.trace.* 用
            // 把这一份数交给链路（click.trace.end 直接用它，不再自己按打点时刻另算一遍）：
            // 以前链路里 draw_ms 是「按下 → 画完」的累计值，和这里的「首帧 → 画完」不是一回事，
            // 于是出现 total 10 / first 7 / draw 9 这种 7+9≠10 的自相矛盾。
            long firstMs = -1;
            long drawMs = -1;
            if (r.tFirst > 0) {
                firstMs = Math.max(0, r.tFirst - r.t0);
                drawMs = Math.max(0, cost - firstMs);
            }
            ClickChain.frames(cost, firstMs, drawMs);
            // 慢点击升 WARN、msg 直接标出来，扫日志一眼能看到，不用逐条比门槛
            String msg = "点 " + r.label + " · " + cost + "ms"
                    + (cost > slowLine ? "（慢 >" + slowLine + "ms）" : "");
            if (cost > slowLine) Logx.eventWarn(Logx.UX, LogEvents.UI_CLICK, msg, d);
            else Logx.event(Logx.UX, LogEvents.UI_CLICK, msg, d);
            // 链路收尾：开了新页面时由 onPageEnter 收（那时的终点更准），这里只收数帧/超时的
            if (!"page.enter".equals(how)) ClickChain.finish(how);
        } catch (Throwable ignored) {
        }
    }
}
