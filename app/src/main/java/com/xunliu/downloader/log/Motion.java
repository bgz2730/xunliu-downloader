package com.xunliu.downloader.log;

import android.view.Choreographer;
import android.view.MotionEvent;
import android.view.View;
import android.view.animation.Interpolator;
import android.view.animation.PathInterpolator;

import org.json.JSONObject;

/**
 * 统一的动效参数与两个基础动作（2.14.0 新增）。
 *
 * 为什么单独一个类：以前每个页面各写各的 animate()，时长 160/180/200/300 混着来，曲线基本是默认的
 * AccelerateDecelerate —— 结果就是「同一个 App 里，切 Tab 和开面板的手感完全不同」。这里把
 * Material 3 的曲线和时长收成 token 常量，谁要动画就来取，别再各写各的。
 *
 * 硬规则（这一版所有动画都遵守）：
 *   ① **只动 transform 和 alpha**（translation/scale/alpha），绝不改 width/height/margin/padding ——
 *      后三者每一帧都会触发 requestLayout，是掉帧的头号原因；
 *   ② 时长按毫秒给，不按帧数写死（60/90/120Hz 都按同一段时间播，帧数由系统决定）；
 *   ③ 全部走 ViewPropertyAnimator（内部在 RenderThread 做，不占主线程 inflate/布局）。
 *
 * 产出的事件：anim.end（一次动画播完：类型、耗时、实际帧数、掉帧数），配合 jank.window 验证流畅度。
 */
public final class Motion {

    // ---------------------------------------------------------------- token（Material 3）

    /** 标准曲线 Easing.standard：FastOutSlowIn，绝大多数变换用它。 */
    public static final Interpolator EASE_STANDARD = new PathInterpolator(0.4f, 0f, 0.2f, 1f);
    /** 减速曲线 Easing.decelerate：元素「进入」画面时用（上滑面板、新页面进来）。 */
    public static final Interpolator EASE_DECEL = new PathInterpolator(0f, 0f, 0.2f, 1f);
    /** 强调减速 Emphasized decelerate：大面板/整页进出（Sheet、页面转场）。 */
    public static final Interpolator EASE_EMPH_DECEL = new PathInterpolator(0.2f, 0f, 0f, 1f);
    /** 加速曲线 Easing.accelerate：元素「离开」画面时用。 */
    public static final Interpolator EASE_ACCEL = new PathInterpolator(0.4f, 0f, 1f, 1f);

    /** Tab 之间 Fade Through 总时长（Material 3：短转场 200~300ms）。 */
    public static final long D_TAB = 220;
    /** 按下反馈（缩放回弹）。 */
    public static final long D_PRESS = 100;
    /** Sheet / 页面进入。 */
    public static final long D_ENTER = 300;
    /** Sheet / 页面退出（比进入快一点，符合「退出手感要利落」）。 */
    public static final long D_EXIT = 220;
    /** 内容首次出现的淡入。 */
    public static final long D_FADE = 200;
    /** 按下时缩到多少（再小会显得「塌」）。 */
    public static final float PRESS_SCALE = 0.98f;

    private Motion() {
    }

    // ---------------------------------------------------------------- Fade Through

    /**
     * Fade Through：旧内容淡出并轻微缩小，新内容淡入并从 0.98 放大回 1。
     *
     * 为什么是「淡 + 微缩」而不是「平移」：Material 3 里同一层级、没有父子关系的两个视图之间切换，
     * 用 Fade Through（先出后进），平移会暗示「空间上的前后关系」，切 Tab 不该有这种暗示。
     * 时间分配按规范 35% / 65%：先让旧的走，再让新的来，中间有极短的交叠空隙。
     *
     * @param out        要隐藏的视图（null = 只是把 in 显示出来）
     * @param in         要显示的视图
     * @param durationMs 总时长（毫秒）
     * @param type       动画类型（写进 anim.end：tab / sheet / page）
     */
    public static void fadeThrough(final View out, final View in, long durationMs, String type) {
        final Tracer t = begin(type);
        // 有没有真的启动动画：2.14.0 的 bug 是「收面板」那条既立刻 end(t) 又在动画结束时 end(t)，
        // 结果日志里全是 `anim.end ms:1 · 0/1 帧（掉 1）` 的假动画，把真动画的那条挤掉了。
        boolean[] started = {false};
        // 只有「出」的时候（收起面板）就整段给它，别砍成 35%；有一进一出才按 35/65 分
        long outMs = (in == null) ? Math.max(1, durationMs) : Math.max(1, (long) (durationMs * 0.35f));
        long inMs = Math.max(1, durationMs - outMs);
        // alpha + 微缩的动画如果让每一帧都重绘整块内容（玻璃卡、圆角、阴影一层套一层），
        // 120Hz 上每帧预算只有 8.3ms，日志里「tab · 330ms · 27/40 帧（掉 13）」就是掉在这。
        // 动画这几百毫秒挂硬件层，让 RenderThread 只做纹理合成；动画一结束立刻拆掉释放显存。
        hardLayer(out, true);
        hardLayer(in, true);
        if (out != null && out != in && out.getVisibility() == View.VISIBLE) {
            started[0] = true;
            out.animate().cancel();
            out.animate().alpha(0f).scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                    .setDuration(outMs).setInterpolator(EASE_STANDARD)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            out.setVisibility(View.GONE);
                            // 复位：下次再显示时不能带着 0.98 的缩放（否则越切越小）
                            out.setScaleX(1f);
                            out.setScaleY(1f);
                            hardLayer(out, false);
                            if (in == null) end(t);   // 只有出场（收起面板）：到这里就算动画结束
                        }
                    }).start();
        }
        if (in != null) {
            started[0] = true;
            in.animate().cancel();
            in.setVisibility(View.VISIBLE);
            in.setAlpha(0f);
            in.setScaleX(PRESS_SCALE);
            in.setScaleY(PRESS_SCALE);
            in.animate().alpha(1f).scaleX(1f).scaleY(1f)
                    .setDuration(inMs).setStartDelay(outMs).setInterpolator(EASE_STANDARD)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            hardLayer(in, false);
                            end(t);
                        }
                    }).start();
        } else if (!started[0]) {
            // 什么都没启动（比如收一个已经不在的视图）：不要留一条 0 帧的假动画
            hardLayer(in, false);
            end(t);
        }
    }

    /** 只把视图淡出（不记 anim.end）—— 首页内容在面板起来时退场用，和面板那一条动画合成一次「切换」。 */
    public static void hideQuiet(final View v, long durationMs) {
        if (v == null || v.getVisibility() != View.VISIBLE) return;
        v.animate().cancel();
        v.animate().alpha(0f).scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                .setDuration(durationMs).setInterpolator(EASE_STANDARD)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        v.setVisibility(View.INVISIBLE);
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                    }
                }).start();
    }

    /** 只把视图淡入（不记 anim.end），配对 {@link #hideQuiet}。 */
    public static void showQuiet(View v, long durationMs) {
        if (v == null) return;
        v.animate().cancel();
        v.setVisibility(View.VISIBLE);
        v.setAlpha(0f);
        v.setScaleX(PRESS_SCALE);
        v.setScaleY(PRESS_SCALE);
        v.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(durationMs).setInterpolator(EASE_STANDARD).start();
    }

    // ---------------------------------------------------------------- 按压缩放

    /**
     * 给一个列表项 / 卡片加「按下缩一点、松开回弹」的反馈（100ms）。
     *
     * 注意三点：
     *   ① 返回 false —— 触摸事件继续交给视图自己处理，原有的 Ripple、点击、长按、滑动都不受影响；
     *   ② 只改 scale，不改 margin/padding（那会触发 requestLayout，列表滚动时必掉帧）；
     *   ③ ACTION_CANCEL 也要复位（手指滑走、被父容器抢走事件时不会卡在 0.98）。
     *
     * @param v 目标视图（通常是 itemView / card）
     */
    public static void press(final View v) {
        if (v == null) return;
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        view.animate().cancel();
                        view.animate().scaleX(PRESS_SCALE).scaleY(PRESS_SCALE)
                                .setDuration(D_PRESS).setInterpolator(EASE_STANDARD).start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().cancel();
                        view.animate().scaleX(1f).scaleY(1f)
                                .setDuration(D_PRESS).setInterpolator(EASE_STANDARD).start();
                        break;
                    default:
                        break;
                }
                return false;   // 不消费事件：Ripple / click / 滑动照常
            }
        });
    }

    // ---------------------------------------------------------------- anim.end 打点

    /**
     * 一次动画的计时器：start 时记时刻并开始数帧，end 时算「本该有几帧 / 实际有几帧 / 掉了几帧」。
     *
     * 为什么要数帧而不是只记耗时：耗时说明「动画播了 220ms」，但用户感觉卡不卡取决于这 220ms 里
     * 真的画出了几帧。120Hz 上 220ms 应该有 26 帧，只画出 10 帧就是明显掉帧。
     */
    public static final class Tracer {
        long t0;            // 开始时刻（uptime 毫秒）
        int frames;         // 期间实际出了几帧
        boolean done;       // 是否已收尾（防重复打点）
        String type;        // tab / sheet / page
    }

    /** 页面转场用到的 4 个 anim 资源（用资源名查 id，避免 Motion 直接依赖 R 的常量表）。 */
    private static int resId(android.app.Activity a, String name) {
        try {
            return a.getResources().getIdentifier(name, "anim", a.getPackageName());
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 延迟拿 Choreographer：这个类可能在非主线程被首次加载，静态初始化里拿会抛「没有 Looper」。 */
    private static Choreographer frame() {
        return Choreographer.getInstance();
    }

    /** 开始计时（在触发动画的同一帧调用）。 */
    public static Tracer begin(String type) {
        Tracer t = new Tracer();
        t.type = type == null ? "" : type;
        t.t0 = android.os.SystemClock.uptimeMillis();
        count(t);
        return t;
    }

    private static void count(final Tracer t) {
        try {
            frame().postFrameCallback(new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long frameTimeNanos) {
                    if (t.done) return;
                    t.frames++;
                    if (t.frames < 240) count(t);   // 兜底：最多数 240 帧，避免忘记 end 时一直挂着
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** 放弃计时（不落日志）—— 比如这次点击没有发生页面跳转。 */
    public static void cancel(Tracer t) {
        if (t != null) t.done = true;
    }

    /**
     * 页面转场：Shared Axis X —— 旧页 translationX 0→-25% + alpha 1→0（300ms），
     * 新页 translationX 25%→0 + alpha 0→1（300ms），曲线 FastOutSlowIn。
     *
     * 为什么用 Shared Axis X：页面之间有明确的「前进」方向，平移正好表达层级推进；
     * Tab 那种同层级切换才用 Fade Through（这两种不能混）。
     *
     * 只在 transform 上做，不动尺寸/边距；对 60/90/120Hz 都按同一段时间播。
     */
    public static void pageIn(android.app.Activity a) {
        override(a, "page_in", "page_out");
    }

    /** 页面返回：反向 Shared Axis X（250ms，比进入略快）。 */
    public static void pageBack(android.app.Activity a) {
        override(a, "page_back_in", "page_back_out");
    }

    private static void override(android.app.Activity a, String enter, String exit) {
        if (a == null) return;
        try {
            int in = resId(a, enter);
            int out = resId(a, exit);
            if (in != 0 && out != 0) a.overridePendingTransition(in, out);
        } catch (Throwable ignored) {
        }
    }

    /** 结束计时并落一条 anim.end（同一次动画只落一条）。 */
    public static void end(Tracer t) {
        if (t == null || t.done) return;
        t.done = true;
        try {
            long ms = Math.max(1, android.os.SystemClock.uptimeMillis() - t.t0);
            long budget = DisplayWatch.budgetMs();
            // 该有几帧要按**真实帧周期**算（1000/hz = 8.33ms），不能按 budget_ms（整数 8ms）算。
            // 2.16.1 修：120Hz 上 230ms 动画真实能出 27 帧（230/8.33=27.6），但按 8ms 算出来是 29，
            // 于是每次都"掉 2 帧"——这是取整误差，不是真的掉帧。现在按周期算：expect = round(ms / 8.33) = 28。
            double period = DisplayWatch.hz() > 0 ? 1000.0 / DisplayWatch.hz() : 16.6667;
            int expect = (int) Math.max(1, Math.round(ms / period));             // 按当前刷新率本该有几帧
            int dropped = Math.max(0, expect - t.frames);                        // 掉了多少帧
            JSONObject d = new JSONObject();
            d.put("anim", t.type);                        // tab / sheet / page
            d.put("ms", ms);                              // 实际播了多久
            d.put("frames", t.frames);                    // 期间实际画出的帧数
            d.put("expect_frames", expect);               // 按刷新率本该有多少帧
            d.put("dropped_frames", dropped);             // 掉了多少帧（0 = 全程满帧）
            d.put("budget_ms", budget);                   // 一帧预算（整数毫秒，判慢帧门槛用）
            d.put("period_ms", Math.round(period * 10.0) / 10.0);           // 真实帧周期（120Hz = 8.3ms，算 expect_frames 用）
            d.put("refresh_hz", Math.round(DisplayWatch.hz() * 10) / 10.0);  // 屏幕刷新率
            // 级别按**掉帧率**判（2.16.7）：以前是「掉 ≥2 帧 或 掉帧率 >5%」就 WARN —— 120Hz 上
            // 230ms 的 Tab 动画本该 28 帧，正常抖动会出 24–26 帧（掉 2–4，7%~14%），
            // 于是每次切 Tab 都刷一条 WARN（0652 那份日志 36 条 anim.end 里 16 条 WARN，全是这种）。
            // 现在只有「掉帧率 ≥15%」或「掉 ≥6 帧」才 WARN（27/38=29%、24/40=40% 这类才是真的卡），
            // 其余一律 INFO 照样落盘 —— 数据不丢，只是不再报警。
            boolean bad = dropped >= 6 || (expect > 0 && dropped * 100L >= expect * 15L);
            Logx.perf(bad ? Logx.WARN : Logx.INFO, LogEvents.ANIM_END,
                    "动画 " + t.type + " · " + ms + "ms · " + t.frames
                            + "/" + expect + " 帧" + (dropped > 0 ? "（掉 " + dropped + "）" : ""), d);
            // 挂到当前点击链路上：页面转场到这里就算「这次点击的终点」
            ClickChain.onAnimEnd(t.type, ms, dropped);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 动画期间的硬件层开关。
     *
     * 只为 alpha/scale 动画省重绘：有硬件层时每帧只是把已有纹理做透明度与缩放合成，
     * 不用整块重新 measure/draw（玻璃卡 + 阴影就是这个 App 里最贵的一帧）。
     * 代价是一块全屏纹理（1080×2400 约 10MB），所以动画一结束必须立刻拆掉。
     */
    private static void hardLayer(View v, boolean on) {
        if (v == null) return;
        try {
            if (on) {
                if (v.getWidth() > 0 && v.getHeight() > 0
                        && v.getLayerType() != View.LAYER_TYPE_HARDWARE) {
                    v.setLayerType(View.LAYER_TYPE_HARDWARE, null);
                }
            } else if (v.getLayerType() != View.LAYER_TYPE_NONE) {
                v.setLayerType(View.LAYER_TYPE_NONE, null);
            }
        } catch (Throwable ignored) {
        }
    }
}
