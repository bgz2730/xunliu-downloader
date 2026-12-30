package com.xunliu.downloader;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * 2.30.67：横向「不确定进度条」——一条淡轨道 + 一截来回扫的亮块。
 *
 * 用在「正在取版本列表…」这类不知道总时长的等待里：
 * 单靠转圈只看得出「在动」，加一条来回扫的横条能明确表达「在跑、还没完」。
 * 不画百分比，因为这类请求根本给不出真实进度，画了就是假进度。
 */
public class SpinBar extends View {

    private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
    private ValueAnimator anim;
    private float t;                     // 0..1 扫动位置
    private int trackColor;
    private int headColor;
    private float segRatio = 0.38f;      // 亮块占整条的比例

    public SpinBar(Context c) {
        this(c, null);
    }

    public SpinBar(Context c, AttributeSet a) {
        super(c, a);
        trackColor = Ui.withAlpha(Ui.col(c, R.color.accent), 0x2E);
        headColor = Ui.col(c, R.color.accent);
        setLayerType(LAYER_TYPE_SOFTWARE, null);
    }

    public void setColors(int track, int head) {
        this.trackColor = track;
        this.headColor = head;
        invalidate();
    }

    @Override
    protected void onDraw(Canvas cv) {
        float w = getWidth();
        float h = getHeight();
        if (w <= 0 || h <= 0) return;
        float r = h / 2f;
        paint.setColor(trackColor);
        cv.drawRoundRect(0, 0, w, h, r, r, paint);

        float seg = w * segRatio;
        float x = -seg + (w + seg) * t;
        float l = Math.max(0f, x);
        float rt = Math.min(w, x + seg);
        if (rt > l) {
            paint.setColor(headColor);
            cv.drawRoundRect(l, 0, rt, h, r, r, paint);
        }
    }

    private void start() {
        if (anim != null && anim.isRunning()) return;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(1200);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator an) {
                Object v = an.getAnimatedValue();
                t = v == null ? 0f : (Float) v;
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
        if (visibility == VISIBLE && isAttachedToWindow()) start();
        else stop();
    }
}
