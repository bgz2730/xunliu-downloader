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

        if (progress <= 0f) return;
        float fw = Math.max(hh, ww * progress);
        int from = failed ? 0xFFFFA79A : colorFrom;
        int to = failed ? 0xFFE5483F : colorTo;
        fillPaint.setShader(new LinearGradient(0, 0, fw, 0, from, to, Shader.TileMode.CLAMP));
        rect.set(0, 0, fw, hh);
        canvas.drawRoundRect(rect, r, r, fillPaint);
        fillPaint.setShader(null);
    }
}
