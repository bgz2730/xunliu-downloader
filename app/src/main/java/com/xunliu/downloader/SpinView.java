package com.xunliu.downloader;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * 小转圈：下拉刷新、加载中这类「等一下」的位置用它。
 * 自绘而不是用 ProgressBar —— 一个 2dp 的弧线，颜色跟主题走，比系统那种粗灰色圈干净。
 */
public class SpinView extends View {

    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF box = new RectF();
    private float angle = 0f;
    private float sweep = 110f;
    private ValueAnimator anim;
    private int color = 0xFF4EA8FF;

    public SpinView(Context c) {
        super(c);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(Ui.dp(c, 2));
        arc.setStrokeCap(Paint.Cap.ROUND);
        arc.setColor(color);
    }

    public void setColor(int c) {
        color = c;
        arc.setColor(c);
        invalidate();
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
    public void setVisibility(int v) {
        super.setVisibility(v);
        if (v == VISIBLE) start();
        else stop();
    }

    public void start() {
        if (anim != null) return;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(1100);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float f = (float) a.getAnimatedValue();
                angle = f * 360f;
                // 弧长也呼吸一下，像真的在「使劲」
                sweep = 70f + 90f * (float) Math.abs(Math.sin(f * Math.PI));
                invalidate();
            }
        });
        anim.start();
    }

    public void stop() {
        if (anim != null) {
            anim.cancel();
            anim = null;
        }
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float pad = arc.getStrokeWidth() / 2f + 1f;
        box.set(pad, pad, getWidth() - pad, getHeight() - pad);
        canvas.drawArc(box, angle, sweep, false, arc);
    }
}
