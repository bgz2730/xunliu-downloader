package com.xunliu.downloader;

import android.animation.Animator;
import android.animation.AnimatorListenerAdapter;
import android.animation.ObjectAnimator;
import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.Interpolator;
import android.view.animation.OvershootInterpolator;

import java.util.WeakHashMap;

/**
 * 全局动效小工具：所有「进场、按下、跳转、数字滚动、呼吸点」都从这里走，
 * 保证每个页面的手感一致（260ms 左右、减速曲线、按下去有回弹）。
 *
 * 设计原则：只在真机上跑得动的轻动画，不做全屏模糊、不做每秒重建 View 的动画。
 */
public final class Anim {

    /** 设置里「界面动效」的总开关：关掉之后所有动画直接跳过，一帧都不多花。 */
    public static volatile boolean ON = true;

    private static boolean off() {
        return !ON;
    }

    public static final int FAST = 160;
    public static final int MID = 260;
    public static final int SLOW = 420;

    private static final Interpolator DECEL = new DecelerateInterpolator(1.6f);
    /** 2.30.54：过冲从 2.4 降到 1.5 —— 原来按钮回弹会越过原位再回来，看着像抖了一下。 */
    private static final Interpolator SPRING = new OvershootInterpolator(1.5f);
    /** 松手回弹统一 200ms：以前的 260/280 拖得偏慢，快速连点会叠出「黏手感」。 */
    private static final long BACK = 200;

    private Anim() {
    }

    /** 页面内容进场：一层层往上浮 + 淡入，越靠下延迟越久，形成「刷出来」的感觉。 */
    public static void pageIn(Activity a) {
        if (off()) return;
        if (a == null) return;
        View root = a.findViewById(android.R.id.content);
        if (!(root instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) root;
        if (g.getChildCount() == 0) return;
        final View first = g.getChildAt(0);
        pageIn(first, 60);
        // 整页兜底：万一某个子 View 的进场动画没跑完，700ms 后把整块内容强制显形
        if (first != null) {
            first.postDelayed(new Runnable() {
                @Override
                public void run() {
                    resetAlpha(first);
                }
            }, 700);
        }
    }

    /** 递归把「被进场动画置成透明」的容器拉回可见（只处理整体透明的容器，不动已经显形的子项）。 */
    private static void resetAlpha(View v) {
        if (v == null) return;
        try {
            if (v.getAlpha() < 1f) {
                v.animate().cancel();
                v.setAlpha(1f);
                v.setTranslationY(0f);
                v.setScaleX(1f);
                v.setScaleY(1f);
            }
            if (v instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) resetAlpha(g.getChildAt(i));
            }
        } catch (Throwable ignored) {
        }
    }

    /** 对某个容器里的直接子 View 做错峰进场（最多 8 个，再多就看不出节奏了）。 */
    public static void pageIn(View container, long stagger) {
        if (off()) return;
        if (!(container instanceof ViewGroup)) {
            fadeUp(container, 0);
            return;
        }
        ViewGroup g = (ViewGroup) container;
        int n = Math.min(g.getChildCount(), 8);
        for (int i = 0; i < n; i++) {
            fadeUp(g.getChildAt(i), i * stagger);
        }
    }

    /**
     * 单个 View：透明 + 下移 14dp → 原位。
     *
     * 进场动画有个坑：它先把 alpha 置 0，再靠动画拉回 1。一旦动画被打断（切后台、
     * 窗口失焦、上层页面压过来时属性动画被 cancel，或者 View 还没 attach 就 start 了），
     * alpha 就永远停在 0 —— 整页看着就是「白屏」/「空页面」，而且点哪都没反应。
     * 「我的关注」偶发空白就是这个：进场动画被掐了。所以这里加两道保险：
     *  ① withEndAction 在动画结束/取消时把状态复位；
     *  ② 到点还没显形就强制显形。
     */
    public static void fadeUp(final View v, long delay) {
        if (off()) return;
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(Ui.dp(v.getContext(), 14));
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .setStartDelay(delay)
                .setDuration(MID)
                .setInterpolator(DECEL)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        v.setAlpha(1f);
                        v.setTranslationY(0f);
                    }
                })
                .start();
        forceVisible(v, delay + MID + 160);
    }

    /** 兜底：到点还透明就把这个 View 强制拉回可见（动画被系统打断时救场）。 */
    private static void forceVisible(final View v, long atMs) {
        if (v == null) return;
        try {
            v.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (v.getAlpha() < 1f) {
                        v.animate().cancel();
                        v.setAlpha(1f);
                        v.setTranslationY(0f);
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                    } else if (v.getTranslationY() != 0f) {
                        v.setTranslationY(0f);
                    }
                }
            }, atMs);
        } catch (Throwable ignored) {
        }
    }

    /** 列表项进场：从右下方轻轻推上来（比 fadeUp 更有方向感）。 */
    public static void riseIn(final View v, long delay) {
        if (off()) return;
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setTranslationY(Ui.dp(v.getContext(), 22));
        v.setScaleX(0.98f);
        v.setScaleY(0.98f);
        v.animate()
                .alpha(1f)
                .translationY(0f)
                .scaleX(1f)
                .scaleY(1f)
                .setStartDelay(delay)
                .setDuration(MID + 60)
                .setInterpolator(DECEL)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        v.setAlpha(1f);
                        v.setTranslationY(0f);
                        v.setScaleX(1f);
                        v.setScaleY(1f);
                    }
                })
                .start();
        forceVisible(v, delay + MID + 220);
    }

    /**
     * 按下去缩一点、松手弹回来。所有可点的卡片/按钮都挂这个，
     * 触感上是「实体按键」，也让用户明确知道点到了。
     */
    /**
     * 2.30.163：系统「动画时长缩放」被设成 0（无障碍 / 省电 / 开发者习惯）时，应用内动效也跟着关。
     *
     * <p>GitApps 1.8 的原文是 `The application layer intercepts the animation duration`。
     * 系统已经对所有窗口动画生效了，但自绘的 fadeUp / slideIn 走的是我们自己 ValueAnimator，
     * 系统管不着 —— 用户既然把动画关了，我们这边也该安静。
     */
    public static boolean systemAnimOff(Context c) {
        try {
            float f = android.provider.Settings.Global.getFloat(c.getContentResolver(),
                    android.provider.Settings.Global.ANIMATOR_DURATION_SCALE, 1f);
            return f <= 0.01f;
        } catch (Throwable t) {
            return false;
        }
    }

    public static void press(final View v) {
        if (off()) return;
        press(v, 0.97f);
    }

    public static void press(final View v, final float scale) {
        if (off()) return;
        if (v == null) return;
        final float[] down = {0f};
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        down[0] = System.currentTimeMillis();
                        view.animate().cancel();
                        view.animate().scaleX(scale).scaleY(scale)
                                .setDuration(90).setInterpolator(DECEL).start();
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.animate().cancel();
                        view.animate().scaleX(1f).scaleY(1f)
                                .setDuration(BACK).setInterpolator(SPRING).start();
                        break;
                    default:
                        break;
                }
                return false;   // 不拦截，点击事件照常给 OnClickListener
            }
        });
    }

    /** 2.30.54：悬浮球拖完松手贴边时的一下轻弹，落在边上不显得生硬。 */
    public static void snap(final View v) {
        if (off()) return;
        if (v == null) return;
        v.animate().cancel();
        v.setScaleX(1.06f);
        v.setScaleY(1.06f);
        v.animate().scaleX(1f).scaleY(1f).setDuration(160)
                .setInterpolator(new DecelerateInterpolator(1.8f)).start();
    }

    /** 导航图标点一下弹一下，给「切换了」的反馈。 */
    public static void bounce(final View v) {
        if (off()) return;
        if (v == null) return;
        v.animate().cancel();
        v.setScaleX(1f);
        v.setScaleY(1f);
        v.animate().scaleX(1.16f).scaleY(1.16f).setDuration(100)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        v.animate().scaleX(1f).scaleY(1f).setDuration(BACK)
                                .setInterpolator(SPRING).start();
                    }
                }).start();
    }

    /** 呼吸：未读红点、root 状态点这类「需要注意但不该抢眼」的元素。 */
    public static void pulse(final View v) {
        if (off()) return;
        if (v == null || v.getTag(R.id.tag_pulse) != null) return;
        v.setTag(R.id.tag_pulse, Boolean.TRUE);
        ObjectAnimator o = ObjectAnimator.ofFloat(v, "alpha", 1f, 0.35f, 1f);
        o.setDuration(1600);
        o.setRepeatCount(ValueAnimator.INFINITE);
        o.setInterpolator(new android.view.animation.LinearInterpolator());
        o.start();
    }

    /** 波纹：点哪扩散到哪，一个轻量的自绘圆（比 ripple drawable 更容易统一颜色）。 */
    public static void ripple(final ViewGroup parent, float x, float y, int color) {
        if (off()) return;
        if (parent == null) return;
        final RippleView r = new RippleView(parent.getContext(), color);
        r.at(x, y);
        ViewGroup.LayoutParams lp;
        if (parent instanceof android.widget.FrameLayout) {
            lp = new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT);
        } else {
            lp = new ViewGroup.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, parent.getHeight());
        }
        parent.addView(r, lp);
        r.go(new Runnable() {
            @Override
            public void run() {
                try {
                    parent.removeView(r);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    public static void countUp(final android.widget.TextView tv, final long to, String prefix,
                               String suffix, long dur) {
        if (tv == null) return;
        ValueAnimator a = ValueAnimator.ofFloat(0f, 1f);
        a.setDuration(dur);
        a.setInterpolator(DECEL);
        a.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator an) {
                float f = (float) an.getAnimatedValue();
                tv.setText(prefix + Math.round(to * f) + suffix);
            }
        });
        a.start();
    }

    /** 统一跳转：带上页面切换动效（老系统 / 关掉动画时自动忽略）。 */
    public static void go(Activity from, Intent intent) {
        if (off()) {
            from.startActivity(intent);
            from.overridePendingTransition(0, 0);
            return;
        }
        if (from == null || intent == null) return;
        from.startActivity(intent);
        try {
            from.overridePendingTransition(R.anim.page_in, R.anim.page_out);
        } catch (Throwable ignored) {
        }
    }

    /** 淡入淡出翻页：关注 / 消息这类「同级页面」用它，比左右滑更安静。 */
    public static void fade(Activity from, Intent intent) {
        if (from == null || intent == null) return;
        from.startActivity(intent);
        try {
            from.overridePendingTransition(R.anim.fade_in, R.anim.fade_out);
        } catch (Throwable ignored) {
        }
    }

    /** 统一退出：反向动效。 */
    public static void back(Activity a) {
        if (off()) {
            a.finish();
            a.overridePendingTransition(0, 0);
            return;
        }
        if (a == null) return;
        a.finish();
        try {
            a.overridePendingTransition(R.anim.page_back_in, R.anim.page_back_out);
        } catch (Throwable ignored) {
        }
    }

    /** 卡片轻浮起（用于「当前选中」）。 */
    public static void lift(View v) {
        if (off()) return;
        if (v == null) return;
        v.animate().translationZ(Ui.dp(v.getContext(), 8)).setDuration(MID)
                .setInterpolator(DECEL).start();
    }

    /** 一次性闪光扫过（更新完成、刷新成功时给条状元素用）。 */
    public static void sweep(final View v) {
        if (off()) return;
        if (v == null) return;
        v.setAlpha(0.35f);
        v.animate().alpha(1f).setDuration(SLOW).setInterpolator(DECEL).start();
    }

    /** View 的「已播放进场动画」标记，避免复用时反复播。 */
    private static final WeakHashMap<View, Boolean> PLAYED = new WeakHashMap<>();

    public static boolean played(View v) {
        return v != null && PLAYED.containsKey(v);
    }

    public static void markPlayed(View v) {
        if (v != null) PLAYED.put(v, Boolean.TRUE);
    }

    public static void clearPlayed(View v) {
        if (v != null) PLAYED.remove(v);
    }

    /** 淡出后移除自己（骨架屏退场用）。 */
    public static void fadeOutGone(final View v, long delay) {
        if (v == null) return;
        v.animate().alpha(0f).setStartDelay(delay).setDuration(FAST)
                .setListener(new AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(Animator animation) {
                        v.setVisibility(View.GONE);
                        v.setAlpha(1f);
                    }
                }).start();
    }

    /** 弹窗 / 卡片出场：小一号 + 透明 → 带一点过冲弹回原位。 */
    public static void popIn(View v) {
        if (off() || v == null) return;
        v.animate().cancel();
        v.setAlpha(0f);
        v.setScaleX(0.92f);
        v.setScaleY(0.92f);
        v.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(MID + 40).setInterpolator(SPRING).start();
    }

    /** 一条条刷出来的列表：给子 View 逐个错峰（最多 12 个）。 */
    public static void stagger(ViewGroup g, long step) {
        if (off() || g == null) return;
        int n = Math.min(g.getChildCount(), 12);
        for (int i = 0; i < n; i++) {
            View ch = g.getChildAt(i);
            if (ch == null) continue;
            ch.setAlpha(0f);
            ch.setTranslationY(Ui.dp(ch.getContext(), 16));
            ch.animate().alpha(1f).translationY(0f)
                    .setStartDelay(i * step).setDuration(MID).setInterpolator(DECEL).start();
        }
    }

    /** 呼吸版闪光：骨架屏 / 「正在读取」的占位块，轻轻明暗起伏，别用转圈。 */
    public static void shimmer(final View v) {
        if (off() || v == null) return;
        if (v.getTag(R.id.tag_pulse) != null) return;
        v.setTag(R.id.tag_pulse, Boolean.TRUE);
        ObjectAnimator o = ObjectAnimator.ofFloat(v, "alpha", 0.55f, 1f);
        o.setDuration(900);
        o.setRepeatMode(ValueAnimator.REVERSE);
        o.setRepeatCount(ValueAnimator.INFINITE);
        o.setInterpolator(new android.view.animation.AccelerateDecelerateInterpolator());
        o.start();
    }

    /** 停止 shimmer / pulse（元素被复用或数据到位时调用）。 */
    public static void calm(View v) {
        if (v == null) return;
        v.setTag(R.id.tag_pulse, null);
        v.animate().cancel();
        v.setAlpha(1f);
    }

    /** 载入图标转圈（只在真的等待时用）。 */
    public static void spin(final View v) {
        if (off() || v == null) return;
        ObjectAnimator o = ObjectAnimator.ofFloat(v, "rotation", 0f, 360f);
        o.setDuration(1100);
        o.setRepeatCount(ValueAnimator.INFINITE);
        o.setInterpolator(new android.view.animation.LinearInterpolator());
        o.start();
        v.setTag(R.id.tag_spin, o);
    }

    public static void stopSpin(View v) {
        if (v == null) return;
        Object tag = v.getTag(R.id.tag_spin);
        if (tag instanceof Animator) ((Animator) tag).cancel();
        v.setTag(R.id.tag_spin, null);
        v.setRotation(0f);
    }

    /** 从左 / 右滑入（论坛消息气泡用，自己发的在右、别人在左，方向感更强）。 */
    public static void slideIn(final View v, boolean fromRight, long delay) {
        if (off() || v == null) return;
        v.setAlpha(0f);
        v.setTranslationX(Ui.dp(v.getContext(), fromRight ? 26 : -26));
        v.animate().alpha(1f).translationX(0f).setStartDelay(delay)
                .setDuration(MID).setInterpolator(DECEL).start();
    }
}
