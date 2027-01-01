package com.xunliu.downloader;

import android.animation.ValueAnimator;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;
import android.view.animation.LinearInterpolator;

/**
 * 骨架屏：数据还没到的时候先铺几张「浅色卡片」，整体轻轻呼吸，告诉用户这儿马上会出现内容。
 *
 * <p>2.16.3 重写原因（重要，别退回去）：
 * 上一版是用一块 5% 透明度的深色（#0B1220）+ 一道 45° 线性渐变高光扫过去。
 * 结果在浅色冰蓝主题上出现「3 个深灰/黑色圆角块闪一下就消失」——两个原因叠在一起：
 * <br>1) 深色底本身就按深色（#0B1220）取色，只要 alpha 被别处抬高一次（setAlpha 后忘记还原，
 *       或者硬件层合成时 alpha 被乘成 1），整块就变成近黑的大色块；
 * <br>2) 那道高光是 {@link android.graphics.LinearGradient} + Shader，起点在控件外面（x &lt; 0），
 *      部分 GPU 驱动在「Shader 坐标越界 + CLAMP」时会把整块直接填成黑色。
 *
 * <p>现在的做法：只用纯色 + 每帧改 Paint 的 alpha 做呼吸，不用 Shader、不挂硬件层、
 * 颜色本身永远是浅色（浅色主题 #EEF4FA / 深色主题 #1B2027），所以无论怎样都不会画出深块。
 */
public class SkeletonView extends View {

    /** 卡片主体（浅色主题：冰蓝偏白；深色主题：深灰蓝）。 */
    private final Paint cardPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
    /** 2.30.316：骨架屏每帧循环画 6 块，RectF 提成字段复用，onDraw 里不再 new。 */
    private final RectF block = new RectF();
    /** 卡片内部的文字条 / 图标块，比主体再深一档，层次看得出来。 */
    private final Paint barPaint = new Paint(Paint.ANTI_ALIAS_FLAG);

    private ValueAnimator anim;
    private float breath = 0f;
    private int rows = 3;

    public SkeletonView(Context c) {
        super(c);
        init();
    }

    public SkeletonView(Context c, AttributeSet a) {
        super(c, a);
        init();
    }

    private void init() {
        boolean dark = Ui.isDark(getContext());
        // 一律浅色起手：浅色主题用冰蓝白，深色主题用深灰蓝，绝不用近黑色
        cardPaint.setColor(dark ? 0xFF1B2027 : 0xFFEAF2F8);
        cardPaint.setStyle(Paint.Style.FILL);
        barPaint.setColor(dark ? 0xFF242A33 : 0xFFDFEAF5);
        barPaint.setStyle(Paint.Style.FILL);
    }

    public void setRows(int n) {
        rows = Math.max(1, n);
        requestLayout();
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

    private void start() {
        if (anim != null) return;
        anim = ValueAnimator.ofFloat(0f, 1f);
        anim.setDuration(1600);
        anim.setRepeatCount(ValueAnimator.INFINITE);
        anim.setInterpolator(new LinearInterpolator());
        anim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                // 0→1 走一圈余弦：0.62 ~ 1.0 来回，看起来像「呼吸」而不是「闪光」
                breath = (float) (a.getAnimatedValue());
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
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        int h = Ui.dp(getContext(), 22) + rows * Ui.dp(getContext(), 104);
        setMeasuredDimension(w, h);
    }

    @Override
    protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        Context c = getContext();
        int pad = 0;
        int gap = Ui.dp(c, 11);
        int h = Ui.dp(c, 93);
        float rad = Ui.dp(c, 22);
        int w = getWidth() - pad * 2;

        // 呼吸：只改 alpha（0.62~1.0），颜色本身不变，所以画的永远是浅色块
        double phase = breath * Math.PI * 2;
        float k = (float) (0.62f + 0.38f * (0.5 - 0.5 * Math.cos(phase)));
        int alpha = Math.max(0, Math.min(255, Math.round(255 * k)));
        cardPaint.setAlpha(alpha);
        barPaint.setAlpha(alpha);

        final RectF r = block;
        int top = 0;
        for (int i = 0; i < rows; i++) {
            r.set(pad, top, pad + w, top + h);
            canvas.drawRoundRect(r, rad, rad, cardPaint);
            // 里面的文字条：标题 + 两行副文（比卡片主体深一档）
            float lx = pad + Ui.dp(c, 64);
            r.set(lx, top + Ui.dp(c, 20), lx + w * 0.44f, top + Ui.dp(c, 30));
            canvas.drawRoundRect(r, 6, 6, barPaint);
            r.set(lx, top + Ui.dp(c, 40), lx + w * 0.72f, top + Ui.dp(c, 48));
            canvas.drawRoundRect(r, 6, 6, barPaint);
            r.set(lx, top + Ui.dp(c, 58), lx + w * 0.55f, top + Ui.dp(c, 66));
            canvas.drawRoundRect(r, 6, 6, barPaint);
            // 左侧图标块
            r.set(pad + Ui.dp(c, 16), top + Ui.dp(c, 22),
                    pad + Ui.dp(c, 54), top + Ui.dp(c, 60));
            canvas.drawRoundRect(r, Ui.dp(c, 14), Ui.dp(c, 14), barPaint);
            top += h + gap;
        }
        // 还原本帧改过的 alpha，下一帧重新算（不还原也能跑，但留着是坏习惯）
        cardPaint.setAlpha(255);
        barPaint.setAlpha(255);
    }
}
