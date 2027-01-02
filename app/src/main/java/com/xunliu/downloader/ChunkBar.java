package com.xunliu.downloader;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;

/** 圆角下载进度条。 */
public class ChunkBar extends View {

    private final Paint trackPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint fillPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF rect = new RectF();
    // 2.30.316：流动光带是 1100ms 无限循环，每帧都 new 一个 LinearGradient。渐变只跟
    // 「带宽 + 起止色」有关，位置用 canvas.translate 平移就行 —— 缓存住只在三者变了才重建。
    private Shader bandShader;
    private float bandW = -1f;
    private int bandFrom = 0, bandTo = 0;
    // 2.30.476：正常进度分支以前每帧 new LinearGradient；按 宽度+起止色 缓存，进度动画期间不再分配。
    private Shader fillShader;
    private float fillW = -1f;
    private int fillFrom = 0, fillTo = 0;
    private float progress = 0f;
    private int colorFrom = 0xFFA8F7C6;
    private int colorTo = 0xFF35CE6E;
    private boolean failed = false;

    public ChunkBar(Context c) {
        super(c);
    }

    public ChunkBar(Context c, AttributeSet a) {
        super(c, a);
    }

    private android.animation.ValueAnimator anim;

    /**
     * 进度条平滑：直接跳数会让条子「一顿一顿」，这里用 240ms 追上去。
     * 下载线程每 500ms 报一次数，中间的位移由动画补，眼睛看到的是连续增长。
     */
    public void setProgress(float p) {
        p = Math.max(0f, Math.min(1f, p));
        if (Math.abs(p - progress) <= 0.0015f) return;
        if (anim != null) anim.cancel();
        anim = android.animation.ValueAnimator.ofFloat(progress, p);
        anim.setDuration(240);
        anim.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
        anim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(android.animation.ValueAnimator a) {
                progress = (float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.start();
    }

    private boolean flow = false;
    private float flowPos = 0f;
    private android.animation.ValueAnimator flowAnim;

    /**
     * 大小未知（Gitee 的 chunked 归档）时用「流动」态：没有总长就没有百分比，
     * 画一块来回扫的光带表示「在跑」。切回已知大小时记得 setFlow(false)。
     */
    public void setFlow(boolean f) {
        if (flow == f) return;
        flow = f;
        if (f) {
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
            progress = 0f;
            if (flowAnim != null) flowAnim.cancel();
            flowAnim = android.animation.ValueAnimator.ofFloat(0f, 1f);
            flowAnim.setDuration(1100);
            flowAnim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            flowAnim.setInterpolator(new android.view.animation.LinearInterpolator());
            flowAnim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(android.animation.ValueAnimator a) {
                    flowPos = (float) a.getAnimatedValue();
                    invalidate();
                }
            });
            flowAnim.start();
        } else {
            if (flowAnim != null) {
                flowAnim.cancel();
                flowAnim = null;
            }
            flowPos = 0f;
        }
        invalidate();
    }

    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (flowAnim != null) {
            flowAnim.cancel();
            flowAnim = null;
        }
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
    }

    public void setFailed(boolean f) {
        if (failed != f) {
            failed = f;
            invalidate();
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        float hh = getHeight();
        if (hh <= 0) return;
        float r = hh / 2f;
        float ww = getWidth();

        trackPaint.setShader(null);
        trackPaint.setColor(Ui.isDark(getContext()) ? 0x33FFFFFF : 0x1A000000);
        rect.set(0, 0, ww, hh);
        canvas.drawRoundRect(rect, r, r, trackPaint);

        if (flow) {
            // 一块 34% 宽的亮带从左边扫到右边（-34% → 100%），首尾各留一点余量
            float bw = ww * 0.34f;
            int from = failed ? 0xFFFFA79A : colorFrom;
            int to = failed ? 0xFFE5483F : colorTo;
            boolean rebuild = bandShader == null || bandW != bw || from != bandFrom || to != bandTo;
            float x = (ww + bw) * flowPos - bw;
            if (rebuild) {
                bandShader = new LinearGradient(0, 0, bw, 0, from, to, Shader.TileMode.CLAMP);
                bandW = bw;
                bandFrom = from;
                bandTo = to;
            }
            float l = Math.max(0f, x), r2 = Math.min(ww, x + bw);
            if (r2 > l) {
                canvas.save();
                canvas.translate(l, 0);
                rect.set(0, 0, r2 - l, hh);
                fillPaint.setShader(bandShader);
                canvas.drawRoundRect(rect, r, r, fillPaint);
                fillPaint.setShader(null);
                canvas.restore();
            }
            return;
        }
        if (progress <= 0f) return;
        float fw = Math.max(hh, ww * progress);
        int from = failed ? 0xFFFFA79A : colorFrom;
        int to = failed ? 0xFFE5483F : colorTo;
        if (fillShader == null || fillW != fw || fillFrom != from || fillTo != to) {
            fillShader = new LinearGradient(0, 0, fw, 0, from, to, Shader.TileMode.CLAMP);
            fillW = fw;
            fillFrom = from;
            fillTo = to;
        }
        fillPaint.setShader(fillShader);
        rect.set(0, 0, fw, hh);
        canvas.drawRoundRect(rect, r, r, fillPaint);
        fillPaint.setShader(null);
    }
}
