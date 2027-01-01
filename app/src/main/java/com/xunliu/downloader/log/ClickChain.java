package com.xunliu.downloader.log;

import android.os.SystemClock;

import org.json.JSONObject;

/**
 * 一次点击的完整链路（2.16.0）：按下 → 首帧 → 画完 → 窗口可见 → 动画结束。
 *
 * 为什么在 ClickTrace 之上再包一层：`ui.click` 只回答「这次点击到首帧花了多久」，
 * 但一次点击真正让用户感觉到的东西是**一串阶段**：按下 → 主线程处理 → 布局 → 首帧 → 画完 →
 * 窗口真正可见 → 转场动画结束。慢在其中任何一段，感受完全不同，修法也完全不同：
 *   - 首帧慢（first_frame 大）：主线程忙（数据、绑定、布局）。
 *   - 首帧到画完慢（draw 大）：绘制重（GPU / 过度绘制）。
 *   - 可见慢（window_visible 大）：窗口/Activity 启动、Surface 创建。
 *   - 动画长（anim_end 大）：转场或列表动画本身。
 *
 * 一条链只服务一次点击（同一时刻只有一条活跃链），全部阶段共享同一个 clickId，
 * 用 `click.trace.start` / `click.trace.stage` / `click.trace.end` 三个事件还原。
 *
 * 与老事件的关系：`ui.click` 照旧落盘（click_to_render_ms 不变），这里只是**并列**多记一条链路，
 * 公共字段不动，全部信息在 `d` 里。
 */
public final class ClickChain {

    /** 总耗时 ≥ 这个值就算「慢点击」，展开逐阶段日志（毫秒）。 */
    private static final long SLOW_CLICK_MS = 120;

    /** 任一阶段单独 ≥ 这个值也展开（总耗时可能被别的阶段稀释掉）。 */
    private static final long SLOW_STAGE_MS = 60;

    private static final Object LOCK = new Object();
    /** 当前活跃的那一条链（null = 没有点击在进行）。 */
    private static Chain cur;
    private static int seq = 0;

    private ClickChain() {
    }

    private static final class Chain {
        String id;              // c1 / c2 …（本次启动内自增）
        String page;
        String label;
        long t0;                // 按下时刻（uptimeMillis）
        long tFirst;            // 首帧
        long tDraw;             // 画完
        long tVisible;          // 窗口可见
        long tAnim;             // 动画结束
        long lastAt;            // 上一个阶段打点的时刻（算「这一阶段耗时」用）
        // 以下三个来自 ClickTrace 实际收尾时算出的数（和 ui.click 同一份），优先于本类自己打点的时刻。
        // 为什么必须以它为权威：ui.click 的 draw_ms 是「首帧 → 这一帧画完」（cost - first），
        // 而本类打点只能看到「按下 → 某个时刻」，两者口径不同，混用就会出现 7 + 9 ≠ 10 这种自相矛盾。
        long uiTotal = -1;      // ui.click 的 click_to_render_ms
        long uiFirst = -1;      // ui.click 的 first_ms
        long uiDraw = -1;       // ui.click 的 draw_ms
        String slowest;         // 最慢的一段
        long slowestMs;
        Motion.Tracer tracer;   // 页面转场计时器（数帧用，收尾时落 anim.end page）
        boolean closed;
        // 阶段缓冲（2.16.5）：正常不慢的点击不再逐阶段落盘，只留 ui.click + click.trace.end；
        // 慢点击（总耗时 ≥ SLOW_CLICK_MS，或任一阶段 ≥ SLOW_STAGE_MS）才把缓冲的几个阶段一起补出来。
        // 存的是 {cost, since}，和以前立即落盘时的字段一一对应，顺序不变（start → stage… → end）。
        final java.util.ArrayList<String> stgName = new java.util.ArrayList<>();
        final java.util.ArrayList<long[]> stgVal = new java.util.ArrayList<>();
    }

    /** 点击按下：开一条链，并落 `click.trace.start`。返回 clickId（给调用方串动画用）。 */
    public static String begin(String page, String label) {
        Chain c = new Chain();
        c.id = "c" + (++seq);
        c.page = page == null ? "" : page;
        c.label = label == null ? "" : label;
        c.t0 = SystemClock.uptimeMillis();
        c.lastAt = c.t0;
        // 页面转场的计时器：这次点击如果最后跳了页，onPageVisible 会把它落成 anim.end(page)。
        // 没跳页就 cancel（不落日志），也不会白占。
        try {
            c.tracer = Motion.begin("page");
        } catch (Throwable ignored) {
        }
        Chain old;
        synchronized (LOCK) {
            old = cur;
            cur = c;
        }
        if (old != null && !old.closed) {
            // 上一条还没收尾就来了新点击（连点压测）：按 superseded 收掉，不让它一直挂着
            try {
                Motion.cancel(old.tracer);
            } catch (Throwable ignored) {
            }
            end(old, "superseded");
        }
        // 2.30.150 日志降密：这里不再当场落 click.trace.start。
        // 以前每次点击都 start + end 一对（1231-0059 那份日志 306 次点击 = 306 + 305 条，
        // 加上 ui.click 305 条，一次点击三条日志，全是绿的 3~20ms 流水账）。
        // 现在 start 只在「这次点击被判定为慢」时由 end() 补发（batched=1），
        // 快点击攒进 click.summary 汇总，一条顶 N 次。ui.click 照旧每次一条（主指标不变）。
        return c.id;
    }

    /** 给当前活跃链打一个阶段点（没有活跃链就忽略，不会凭空造事件）。 */
    public static void stage(String name) {
        Chain c;
        synchronized (LOCK) {
            c = cur;
        }
        if (c == null || c.closed) return;
        mark(c, name);
    }

    private static void mark(Chain c, String name) {
        long now = SystemClock.uptimeMillis();
        long since = Math.max(0, now - c.t0);            // 按下 → 这一刻（累计）
        long cost = Math.max(0, now - c.lastAt);         // 上一阶段 → 这一刻（本阶段耗时）
        c.lastAt = now;
        if ("first_frame".equals(name) && c.tFirst == 0) c.tFirst = now;
        if ("draw".equals(name) && c.tDraw == 0) c.tDraw = now;
        if ("window_visible".equals(name) && c.tVisible == 0) c.tVisible = now;
        if ("anim_end".equals(name) && c.tAnim == 0) c.tAnim = now;
        // 「最慢的一段」按阶段耗时评，不按累计值 —— 否则永远是最后一个阶段最慢，没有意义
        if (cost > c.slowestMs) {
            c.slowestMs = cost;
            c.slowest = name;
        }
        // 2.16.5：不再立即落盘，先缓冲。正常点击（<120ms 且每段 <60ms）只在收尾时留
        // ui.click + click.trace.end 两条，阶段明细不再刷屏；慢点击由 end() 统一补发。
        synchronized (LOCK) {
            c.stgName.add(name == null ? "" : name);
            c.stgVal.add(new long[]{cost, since});
        }
    }

    /**
     * 把缓冲的阶段补发出来（只在「慢点击」时调用）。
     *
     * <p>调用时机：{@link #end} 里、写 click.trace.end **之前**，所以日志顺序仍是
     * start → stage… → end，和 2.16.4 的立即落盘版本完全一致（读日志的方式不用改）。
     */
    private static void flushStages(Chain c) {
        try {
            for (int i = 0; i < c.stgName.size(); i++) {
                String name = c.stgName.get(i);
                long[] v = c.stgVal.get(i);
                JSONObject d = new JSONObject();
                d.put("clickId", c.id);              // 同一条链
                d.put("stage", name);                // 阶段名：inflate / data / first_frame / draw / window_visible / anim_end
                d.put("ms", v[0]);                   // 本阶段耗时（上一阶段 → 这一刻）
                d.put("since_click_ms", v[1]);       // 按下 → 这一刻（累计，方便和 end 的 total_ms 对表）
                d.put("batched", 1);                 // 1 = 这条是收尾时补发的（不是实时打的）
                Logx.event(Logx.UX, LogEvents.CLICK_TRACE_STAGE,
                        "阶段 " + name + " · " + v[0] + "ms（累计 " + v[1] + "ms）", d);
            }
            c.stgName.clear();
            c.stgVal.clear();
        } catch (Throwable ignored) {
        }
    }

    /**
     * 用 ui.click 那份数字校准链路（ClickTrace.emit 里调，必须先于 finish）。
     *
     * 统一口径后：total_ms 就是 ui.click 的 click_to_render_ms，
     * draw_ms 就是 ui.click 的 draw_ms，且恒有 total_ms = first_frame_ms + draw_ms。
     *
     * @param totalMs 按下 → 这一帧画完（= ui.click 的 click_to_render_ms）
     * @param firstMs 按下 → 第 1 帧（没等到帧给 -1）
     * @param drawMs  第 1 帧 → 画完（没等到帧给 -1）
     */
    public static void frames(long totalMs, long firstMs, long drawMs) {
        Chain c;
        synchronized (LOCK) {
            c = cur;
        }
        if (c == null || c.closed) return;
        if (totalMs >= 0) c.uiTotal = totalMs;
        c.uiFirst = firstMs;
        c.uiDraw = drawMs;
    }

    /** 新页面显示出来了：打 window_visible 阶段并收尾（页面跳转这一类的终点）。 */
    public static void onPageVisible(String page, int frames) {
        Chain c;
        synchronized (LOCK) {
            c = cur;
        }
        if (c == null || c.closed) return;
        mark(c, "window_visible");
        // 页面转场到这里结束：落一条 anim.end（anim:page / ms / frames / dropped_frames）
        try {
            Motion.end(c.tracer);
        } catch (Throwable ignored) {
        }
        try {
            JSONObject d = new JSONObject();
            d.put("clickId", c.id);                                  // 同一条链
            d.put("page", page == null ? "" : page);                 // 落到哪个页面
            d.put("from_click_ms", Math.max(0, SystemClock.uptimeMillis() - c.t0)); // 从点击到页面可见
            d.put("frames", frames);                                 // 期间等到的帧数
            Logx.event(Logx.UX, LogEvents.WINDOW_VISIBLE,
                    "窗口可见 " + page + " · " + d.opt("from_click_ms") + "ms", d);
        } catch (Throwable ignored) {
        }
        end(c, "page");
    }

    /** 动画结束（Tab / Sheet / 页面）：记 anim_end 阶段，并把动画耗时挂到这次点击上。 */
    public static void onAnimEnd(String type, long animMs, int dropped) {
        Chain c;
        synchronized (LOCK) {
            c = cur;
        }
        if (c == null || c.closed) return;
        mark(c, "anim_end");
        // 页面转场也在这里收尾；Tab/Sheet 动画不收尾（用户可能还要继续操作）
        if ("page".equals(type)) end(c, "anim");
    }

    /** 主动收尾（ClickTrace 收尾时调，保证 click.trace.end 一定会落）。 */
    public static void finish(String how) {
        Chain c;
        synchronized (LOCK) {
            c = cur;
        }
        if (c == null) return;
        try {
            Motion.cancel(c.tracer);   // 没跳页：取消转场计时，不留假 anim.end
        } catch (Throwable ignored) {
        }
        end(c, how);
    }

    private static void end(Chain c, String how) {
        if (c == null) return;
        synchronized (LOCK) {
            if (c.closed) return;
            c.closed = true;
            if (cur == c) cur = null;
        }
        try {
            long now = SystemClock.uptimeMillis();
            long total = c.uiTotal >= 0 ? c.uiTotal : Math.max(0, now - c.t0);
            // 口径统一（2.16.1）：
            //   total_ms      = 按下 → 这一帧画完（与 ui.click 的 click_to_render_ms 同一个数）
            //   first_frame_ms= 按下 → 第 1 帧（与 ui.click 的 first_ms 同一个数）
            //   draw_ms       = 第 1 帧 → 画完（与 ui.click 的 draw_ms 同一个数）
            //   恒等式：first_frame_ms + draw_ms == total_ms
            long first = c.uiFirst >= 0 ? c.uiFirst : (c.tFirst > 0 ? c.tFirst - c.t0 : -1);
            long draw;
            if (c.uiDraw >= 0) {
                draw = c.uiDraw;
            } else if (c.tDraw > 0 && c.tFirst > 0) {
                draw = Math.max(0, (c.tDraw - c.t0) - (c.tFirst - c.t0));   // 兜底也按「阶段耗时」算
            } else {
                draw = -1;
            }
            long budget = DisplayWatch.budgetMs();
            JSONObject d = new JSONObject();
            d.put("clickId", c.id);                                    // 同一条链
            d.put("page", c.page);                                     // 在哪个页面点的
            d.put("label", c.label);                                   // 点了什么
            d.put("total_ms", total);                                  // 按下 → 画完（= ui.click 的 click_to_render_ms）
            if (first >= 0) d.put("first_frame_ms", first);             // 按下 → 第 1 帧
            if (draw >= 0) d.put("draw_ms", draw);                      // 第 1 帧 → 画完
            d.put("draw_src", c.uiDraw >= 0 ? "ui.click" : "stage");    // draw_ms 来自哪（方便自查口径）
            if (c.tVisible > 0) d.put("visible_ms", c.tVisible - c.t0);  // 按下 → 窗口可见
            if (c.tAnim > 0) d.put("anim_ms", c.tAnim - c.t0);          // 按下 → 动画结束
            d.put("budget_ms", budget);                                 // 一帧预算（1000/refresh_hz）
            d.put("slow", total > budget * 2);                          // 超过 2 帧预算就算慢（和 jank.window 同一把尺）
            d.put("slowest_stage", c.slowest == null ? "" : c.slowest); // 最慢的阶段
            d.put("slowest_ms", c.slowestMs);                           // 最慢那段的耗时（阶段耗时，不是累计）
            d.put("exit", how);                                         // 收尾原因：frame / page / anim / superseded / timeout
            // 慢点击才展开阶段：总耗时超门槛，或任一阶段自己就超了（2.16.5）
            // 不慢的点击：阶段明细直接丢掉，只留 ui.click + click.trace.end 两条，
            // 想知道慢在哪看 end 里的 slowest_stage / slowest_ms 就够了。
            boolean slowClick = total >= SLOW_CLICK_MS || c.slowestMs >= SLOW_STAGE_MS;
            d.put("stages", c.stgName.size());                          // 缓冲了几个阶段（慢点击会全部补发）
            d.put("stages_logged", slowClick ? 1 : 0);                   // 1 = 这次展开了逐阶段日志
            if (!slowClick) {
                // 2.30.150 日志降密：快点击不再落 start / end / 阶段，直接攒进汇总。
                // 判定口径和上面一致（总耗时 <120ms 且每段 <60ms 才算「不慢」），慢点击一条都不会被吞。
                sumAdd(c, total, first, draw);
                return;
            }
            // 慢点击：补一条 start（标 batched=1，说明是收尾时补发的），再接阶段、接 end，
            // 顺序仍是 start → stage… → end，读日志的方式不用改。
            flushStart(c);
            flushStages(c);
            Logx.event(Logx.UX, LogEvents.CLICK_TRACE_END,
                    "点击链路 " + c.label + " · " + total + "ms"
                            + (first >= 0 && draw >= 0 ? "（首帧 " + first + " + 绘制 " + draw + "）" : "")
                            + " · 最慢 " + d.opt("slowest_stage") + " " + c.slowestMs + "ms"
                            + (total > budget * 2 ? " · 慢（>" + (budget * 2) + "ms）" : ""), d);
            sumFlushIfIdle(now);   // 慢点击插进来时，把攒着的快点击汇总先落一条，别让它等太久
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------ 快点击汇总（2.30.150）

    /** 攒够这么多次快点击就落一条 click.summary。 */
    private static final int SUM_EVERY = 10;
    /** 或者最多攒这么久也落一条（毫秒），免得低频使用时汇总一直不出现。 */
    private static final long SUM_GAP_MS = 60_000L;

    private static int sumN;           // 攒了几次
    private static long sumTotal;      // 累计 total_ms
    private static long sumMax;        // 最慢那次 total_ms
    private static long sumDraw;       // 累计 draw_ms（-1 的不计）
    private static int sumDrawN;
    private static long sumSince;      // 这一批第一次点击的时刻（uptimeMillis）
    private static String sumSlowest = "";   // 这批里最慢的阶段名
    private static long sumSlowestMs;

    private static void sumAdd(Chain c, long total, long first, long draw) {
        boolean full;
        synchronized (LOCK) {
            if (sumN == 0) sumSince = c.t0;
            sumN++;
            sumTotal += total;
            if (total > sumMax) sumMax = total;
            if (draw >= 0) {
                sumDraw += draw;
                sumDrawN++;
            }
            if (c.slowestMs > sumSlowestMs) {
                sumSlowestMs = c.slowestMs;
                sumSlowest = c.slowest == null ? "" : c.slowest;
            }
            full = sumN >= SUM_EVERY;
        }
        // 落盘放在锁外：Logx 虽然走异步队列，但没必要让写日志和点击数统计共用一个锁
        if (full) sumFlush(SystemClock.uptimeMillis());
    }

    private static void sumFlushIfIdle(long now) {
        boolean idle;
        synchronized (LOCK) {
            idle = sumN > 0 && now - sumSince >= SUM_GAP_MS;
        }
        if (idle) sumFlush(now);
    }

    /** 把攒着的快点击落成一条 click.summary（n=0 时什么也不做）。 */
    private static void sumFlush(long now) {
        final int n;
        final long total, max, draw, drawN, since;
        final String stage;
        final long stageMs;
        synchronized (LOCK) {
            if (sumN <= 0) return;
            n = sumN;
            total = sumTotal;
            max = sumMax;
            draw = sumDraw;
            drawN = sumDrawN;
            since = sumSince;
            stage = sumSlowest;
            stageMs = sumSlowestMs;
            sumN = 0;
            sumTotal = 0;
            sumMax = 0;
            sumDraw = 0;
            sumDrawN = 0;
            sumSlowest = "";
            sumSlowestMs = 0;
            sumSince = 0;
        }
        try {
            JSONObject d = new JSONObject();
            d.put("n", n);                                          // 合并了几次点击
            d.put("span_ms", Math.max(0, now - since));              // 这一批覆盖的时间范围
            d.put("avg_ms", n > 0 ? total / n : 0);                  // 平均 total_ms
            d.put("max_ms", max);                                    // 最慢那次
            if (drawN > 0) d.put("avg_draw_ms", draw / drawN);        // 平均绘制耗时
            d.put("slowest_stage", stage);                            // 这批里最慢的阶段名
            d.put("slowest_ms", stageMs);                             // 那个阶段的耗时
            d.put("note", "快点击合并汇总（单次 total<" + SLOW_CLICK_MS + "ms 且每段<"
                    + SLOW_STAGE_MS + "ms）；慢点击仍单独出 click.trace.start/end");
            Logx.event(Logx.UX, "click.summary",
                    "快点击 " + n + " 次合并 · 平均 " + d.opt("avg_ms") + "ms · 最慢 " + max + "ms", d);
        } catch (Throwable ignored) {
        }
    }

    /** 慢点击收尾时补发 click.trace.start（和 2.16.x 的字段完全一致，多一个 batched=1）。 */
    private static void flushStart(Chain c) {
        try {
            JSONObject d = new JSONObject();
            d.put("clickId", c.id);
            d.put("page", c.page);
            d.put("label", c.label);
            d.put("batched", 1);              // 1 = 收尾时补发的（不是按下那一刻实时打的）
            Logx.event(Logx.UX, LogEvents.CLICK_TRACE_START, "点击开始 " + c.label, d);
        } catch (Throwable ignored) {
        }
    }
}
