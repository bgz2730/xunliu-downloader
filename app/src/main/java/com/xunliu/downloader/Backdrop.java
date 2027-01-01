package com.xunliu.downloader;

import android.animation.ValueAnimator;
import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.drawable.GradientDrawable;
import android.graphics.Shader;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.LinearInterpolator;
import android.widget.FrameLayout;

/**
 * 页面背景：会呼吸的「流动极光」。
 *
 * 之前是一张静态 drawable，切主题只能换颜色；这一版是自绘 + 轻动画：
 *  · 底色：主题的上/下基色竖直渐变；
 *  · 三团光斑：主题强调色 / 辅助色的径向渐变，按不同周期缓慢漂移（像液体在背景里流动）；
 *  · 一条斜向高光：每 12 秒从左扫到右，只扫一遍，不刺眼。
 *
 * 性能：光斑在初始化时画进 3 张小 Bitmap，之后每帧只有 4 次 drawBitmap，
 * 不做全屏模糊、不重建着色器；页面不可见时自动暂停，退到后台零开销。
 * 关掉「界面动效」后只画一张静态帧，不再重绘。
 */
public final class Backdrop {

    private Backdrop() {
    }

    /**
     * 2.30.163：最近一次装上的极光层（弱引用，页面销毁自动失效）。
     * 有它才能做「滚动时暂停背景动画」—— 原来 install 是纯静态、拿不到实例。
     */
    private static java.lang.ref.WeakReference<Aurora> LAST = new java.lang.ref.WeakReference<>(null);

    /**
     * 滚动时暂停背景极光动画，停手后恢复。
     *
     * <p>对应 GitApps 1.8 的 `zero glass while scrolling`。我们没有实时模糊的玻璃（那要靠
     * SPIR-V shader，抄不到），滚动时真正在烧的是背景那层 blob 动画：它每帧要重算 4~6 个
     * 径向渐变 + 整层 invalidate。列表快速滑动时这层动画完全看不出来（被手指带着走），
     * 关掉是纯赚的帧预算。
     *
     * <p>液态玻璃风格下本来就没有极光层（install 里提前 return），这里自然什么都不做。
     */
    public static void setScrolling(boolean scrolling) {
        Aurora a = LAST.get();
        if (a == null) return;
        try {
            if (scrolling) {
                a.stop();
            } else {
                a.start();
            }
        } catch (Throwable ignored) {
        }
    }

    public static void install(Activity a) {
        if (a == null) return;
        ViewGroup root = null;
        try {
            View v = a.findViewById(R.id.root);
            if (v instanceof ViewGroup) root = (ViewGroup) v;
        } catch (Throwable ignored) {
        }
        if (root == null) {
            View decor = a.findViewById(android.R.id.content);
            if (decor instanceof ViewGroup && ((ViewGroup) decor).getChildCount() > 0) {
                View first = ((ViewGroup) decor).getChildAt(0);
                if (first instanceof ViewGroup) root = (ViewGroup) first;
            }
        }
        if (root == null) return;
        if (root.findViewWithTag("xunliu-aurora") != null
                || root.findViewWithTag("xunliu-liquid") != null) return;

        // 撤掉 XML 里那层静态极光，避免两套底色叠在一起发灰
        for (int i = 0; i < Math.min(2, root.getChildCount()); i++) {
            View ch = root.getChildAt(i);
            if (ch != null && ch.getClass() == View.class
                    && ch.getLayoutParams() != null
                    && ch.getLayoutParams().height == ViewGroup.LayoutParams.MATCH_PARENT) {
                ch.setBackgroundColor(Color.TRANSPARENT);
            }
        }
        // 液态玻璃风格：不跑极光动画，铺一层静态浅灰渐变（照 GitApps 的底），
        // 卡片是实心白，层次靠留白和 1dp 描边撑，不需要背景再流动
        if (Ui.isLiquid(a)) {
            boolean dark = Prefs.dark(a);
            // 照 GitApps：几乎纯白的浅灰，不带蓝调，也不做三段渐变（三段会在导航附近看出色差）
            GradientDrawable lg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    dark ? new int[]{0xFF12151A, 0xFF15191F}
                            : new int[]{0xFFF7F8FA, 0xFFF3F5F8});
            View bg = new View(a);
            bg.setTag("xunliu-liquid");
            bg.setBackground(lg);
            root.addView(bg, 0, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            return;
        }

        Aurora aurora = new Aurora(a);
        LAST = new java.lang.ref.WeakReference<>(aurora);
        aurora.setTag("xunliu-aurora");
        root.addView(aurora, 0, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
    }

    /** 自绘极光层。 */
    public static final class Aurora extends View {

        private final Paint bgPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint blobPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Paint sweepPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        /** 2.30.368：高光斜扫的目标矩形，复用不每帧 new（这个 View 24 秒一轮、循环重绘）。 */
        private final android.graphics.RectF sweepDst = new android.graphics.RectF();
        private Bitmap[] blobs;
        private Bitmap sweep;
        private float phase = 0f;
        private ValueAnimator anim;
        private boolean built = false;

        Aurora(Context c) {
            super(c);
            setLayerType(LAYER_TYPE_HARDWARE, null);
            setClickable(false);
            setFocusable(false);
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            super.onSizeChanged(w, h, ow, oh);
            build(w, h);
        }

        private void build(int w, int h) {
            if (w <= 0 || h <= 0) return;
            Context c = getContext();
            int top = Theme.bgTop(c), bottom = Theme.bgBottom(c);
            bgPaint.setShader(new LinearGradient(0, 0, w * 0.25f, h,
                    new int[]{top, Theme.mix(top, bottom, 0.55f), bottom},
                    new float[]{0f, 0.55f, 1f}, Shader.TileMode.CLAMP));

            int[] colors = new int[]{Theme.accent(c), Theme.accent2(c), Theme.accentFrom(c)};
            int[] alphas = new int[]{52, 40, 34};
            blobs = new Bitmap[3];
            for (int i = 0; i < 3; i++) {
                int size = 256;
                Bitmap bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
                Canvas cc = new Canvas(bmp);
                Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
                int col = Theme.withAlpha(colors[i], alphas[i]);
                p.setShader(new RadialGradient(size / 2f, size / 2f, size / 2f,
                        new int[]{col, Theme.withAlpha(colors[i], 0)}, null, Shader.TileMode.CLAMP));
                cc.drawCircle(size / 2f, size / 2f, size / 2f, p);
                blobs[i] = bmp;
            }
            int sw = Math.max(64, w / 3);
            sweep = Bitmap.createBitmap(sw, 8, Bitmap.Config.ARGB_8888);
            Canvas sc = new Canvas(sweep);
            Paint sp = new Paint(Paint.ANTI_ALIAS_FLAG);
            sp.setShader(new LinearGradient(0, 0, sw, 0, new int[]{
                    Theme.withAlpha(Theme.accentFrom(c), 0),
                    Theme.withAlpha(Theme.accentFrom(c), 26),
                    Theme.withAlpha(Theme.accentFrom(c), 0)}, null, Shader.TileMode.CLAMP));
            sc.drawRect(0, 0, sw, 8, sp);
            built = true;
            invalidate();
        }

        private void start() {
            if (anim != null || !Anim.ON) return;
            anim = ValueAnimator.ofFloat(0f, 1f);
            anim.setDuration(24000);
            anim.setRepeatCount(ValueAnimator.INFINITE);
            anim.setInterpolator(new LinearInterpolator());
            anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(ValueAnimator a) {
                    phase = (float) a.getAnimatedValue();
                    invalidate();
                }
            });
            anim.start();
        }

        private void stop() {
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
        }

        @Override
        protected void onAttachedToWindow() {
            super.onAttachedToWindow();
            start();
        }

        @Override
        protected void onDetachedFromWindow() {
            stop();
            super.onDetachedFromWindow();
        }

        @Override
        protected void onVisibilityChanged(View changedView, int visibility) {
            super.onVisibilityChanged(changedView, visibility);
            if (visibility == VISIBLE) start();
            else stop();
        }

        @Override
        protected void onDraw(Canvas canvas) {
            if (!built) build(getWidth(), getHeight());
            int w = getWidth(), h = getHeight();
            canvas.drawRect(0, 0, w, h, bgPaint);
            if (blobs == null) return;

            // 三团光斑按不同频率、不同方向漂移
            float t = phase * (float) (Math.PI * 2);
            drawBlob(canvas, 0, w * (0.18f + 0.08f * (float) Math.sin(t)),
                    h * (0.10f + 0.05f * (float) Math.cos(t * 0.8)), w * 1.05f);
            drawBlob(canvas, 1, w * (0.86f + 0.07f * (float) Math.cos(t * 0.7)),
                    h * (0.30f + 0.08f * (float) Math.sin(t * 0.9)), w * 0.95f);
            drawBlob(canvas, 2, w * (0.45f + 0.12f * (float) Math.sin(t * 0.6 + 1.4f)),
                    h * (0.86f + 0.06f * (float) Math.cos(t * 0.75)), w * 1.1f);

            // 高光斜扫：每轮一次，位置随时间循环
            if (sweep != null) {
                float sx = -w * 0.4f + (w * 1.8f) * phase;
                sweepPaint.setAlpha((int) (120 * Math.sin(Math.PI * phase)));
                canvas.save();
                canvas.rotate(-18f, w / 2f, h / 2f);
                sweepDst.set(sx, -h * 0.1f, sx + sweep.getWidth(), h * 1.1f);
                canvas.drawBitmap(sweep, null, sweepDst, sweepPaint);
                canvas.restore();
            }
        }

        private void drawBlob(Canvas canvas, int index, float cx, float cy, float size) {
            Bitmap b = blobs[index];
            if (b == null) return;
            canvas.save();
            canvas.translate(cx - size / 2f, cy - size / 2f);
            canvas.scale(size / b.getWidth(), size / b.getWidth());
            canvas.drawBitmap(b, 0, 0, blobPaint);
            canvas.restore();
        }
    }
}
