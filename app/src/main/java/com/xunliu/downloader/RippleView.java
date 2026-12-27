package com.xunliu.downloader;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.view.View;
import android.view.animation.DecelerateInterpolator;

/**
 * 点击波纹：点哪里，一圈颜色就从哪里扩散开。
 * 不用系统 ripple，是因为它必须做成 drawable 背景，会让卡片自带的玻璃底纹失效。
 */
public class RippleView extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private float cx = 0f;
    private float cy = 0f;
    private float maxR = 0f;
    private float progress = 0f;
    private ValueAnimator anim;

    public RippleView(Context c, int color) {
        super(c);
        paint.setColor(color);
        paint.setStyle(Paint.Style.FILL);
        setWillNotDraw(false);
    }

    public void at(float x, float y) {
        cx = x;
        cy = y;
    }

    public void go(final Runnable end) {
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(460);
        anim.setInterpolator(new DecelerateInterpolator(1.8f));
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                progress = (float) a.getAnimatedValue();
                invalidate();
            }
        });
        anim.addListener(new android.animation.AnimatorListenerAdapter() {
            @Override
            public void onAnimationEnd(android.animation.Animator a) {
                if (end != null) end.run();
            }
        });
        anim.start();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        maxR = (float) Math.sqrt(w * w + h * h) * 0.62f;
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        if (maxR <= 0) return;
        paint.setAlpha((int) (Math.max(0f, 1f - progress) * 90));
        canvas.drawCircle(cx, cy, maxR * progress, paint);
    }
}
