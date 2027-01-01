package com.xunliu.downloader;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RectF;
import android.graphics.Shader;
import android.view.MotionEvent;
import android.view.View;

/**
 * 声纹刻度进度条（2.30.397）。
 *
 * <p>照用户给的「黑曜琥珀 · 声纹刻度微条」改的：24 根圆角刻度，已播的点亮，缓冲的淡一层，
 * 拖手处一颗琥珀液滴跟着走。颜色不写死琥珀 —— 全取 {@code Theme.accent*}，
 * 换主题色整条跟着变。
 *
 * <p>对外接口跟 SeekBar 对齐（{@code getMax/setMax/getProgress/setProgress/setSecondaryProgress}），
 * 这样 {@code MediaBar.syncProgress()} 那套不用动。
 */
public class WaveBar extends View {

    /** 拖动回调：{@code onScrub} 手指在划，{@code onCommit} 抬手落定。 */
    public interface OnSeek {
        void onScrub(int progress);

        void onCommit(int progress);
    }

    private static final int BARS = 24;
    /** 每根刻度的相对高度倍数，照着原稿的呼吸节奏排的。 */
    private static final float[] WAVE = {
            1.0f, 1.6f, 2.4f, 1.4f, 2.8f, 1.2f, 2.0f, 3.0f,
            1.5f, 2.2f, 1.1f, 2.6f, 1.7f, 2.9f, 1.3f, 2.1f,
            1.9f, 2.5f, 1.2f, 2.7f, 1.6f, 2.3f, 1.4f, 2.0f};

    private final Paint fill = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint dot = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint halo = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF r = new RectF();

    private int max = 1;
    private int progress;
    private int second;
    private int cFrom;
    private int cTo;
    private int cTrack;
    private int cBuf;
    private int cDotRing;
    private Shader litShader;
    private OnSeek cb;
    private boolean dragging;

    public WaveBar(Context c) {
        super(c);
        cFrom = Theme.accentFrom(c);
        cTo = Theme.accentTo(c);
        cTrack = Ui.withAlpha(Theme.accent(c), 0x22);
        cBuf = Ui.withAlpha(Theme.accent(c), 0x4A);
        cDotRing = Ui.withAlpha(Theme.accent(c), 0xB4);
        dot.setColor(Color.WHITE);
        halo.setColor(Ui.withAlpha(Theme.accent(c), 0x66));
        setClickable(true);
    }

    public void setOnSeek(OnSeek cb) {
        this.cb = cb;
    }

    public int getMax() {
        return max;
    }

    public void setMax(int m) {
        max = Math.max(1, m);
        if (progress > max) progress = max;
        invalidate();
    }

    public int getProgress() {
        return progress;
    }

    public void setProgress(int p) {
        progress = Math.max(0, Math.min(max, p));
        invalidate();
    }

    public void setSecondaryProgress(int p) {
        second = Math.max(0, Math.min(max, p));
        invalidate();
    }

    @Override
    protected void onMeasure(int w, int h) {
        int hh = Ui.dp(getContext(), 14);
        setMeasuredDimension(MeasureSpec.getSize(w), resolveSize(hh, h));
    }

    @Override
    protected void onDraw(Canvas cv) {
        int n = BARS;
        float gap = Ui.dp(getContext(), 2);
        float w = (getWidth() - gap * (n - 1)) / (float) n;
        if (w <= 0) return;
        float baseH = Ui.dp(getContext(), 3);
        float maxH = Ui.dp(getContext(), 10);
        float cy = getHeight() / 2f;
        float lit = max <= 0 ? 0 : (progress / (float) max) * n;
        float buf = max <= 0 ? 0 : (second / (float) max) * n;

        if (litShader == null) {
            litShader = new LinearGradient(0, cy + maxH / 2f, 0, cy - maxH / 2f,
                    cFrom, cTo, Shader.TileMode.CLAMP);
        }

        for (int i = 0; i < n; i++) {
            float left = i * (w + gap);
            boolean isLit = i < lit;
            boolean isBuf = i < buf;
            float k = WAVE[i % WAVE.length];
            float hgt = isLit ? Math.min(maxH, baseH * k) : baseH;
            fill.setShader(isLit ? litShader : null);
            fill.setColor(isLit ? Color.WHITE : (isBuf ? cBuf : cTrack));
            r.set(left, cy - hgt / 2f, left + w, cy + hgt / 2f);
            float rad = Math.min(w, hgt) / 2f;
            cv.drawRoundRect(r, rad, rad, fill);
        }
        fill.setShader(null);

        // 琥珀液滴：跟着已播位置走，拖的时候放大一圈
        float ratio = max <= 0 ? 0 : Math.max(0, Math.min(1, progress / (float) max));
        float dx = ratio * getWidth();
        float rr = Ui.dp(getContext(), dragging ? 4.6f : 3.4f);
        cv.drawCircle(dx, cy, rr * 2.1f, halo);
        cv.drawCircle(dx, cy, rr, dot);
        dot.setStyle(Paint.Style.STROKE);
        dot.setStrokeWidth(Ui.dp(getContext(), 1.6f));
        dot.setColor(cDotRing);
        cv.drawCircle(dx, cy, rr + Ui.dp(getContext(), 1.2f), dot);
        dot.setStyle(Paint.Style.FILL);
        dot.setColor(Color.WHITE);
    }

    @Override
    public boolean onTouchEvent(MotionEvent e) {
        switch (e.getActionMasked()) {
            case MotionEvent.ACTION_DOWN: {
                dragging = true;
                jumpTo(e.getX());
                return true;
            }
            case MotionEvent.ACTION_MOVE: {
                jumpTo(e.getX());
                return true;
            }
            case MotionEvent.ACTION_UP:
            case MotionEvent.ACTION_CANCEL: {
                dragging = false;
                invalidate();
                if (cb != null) cb.onCommit(progress);
                return true;
            }
        }
        return super.onTouchEvent(e);
    }

    private void jumpTo(float x) {
        float w = getWidth();
        if (w <= 0) return;
        float ratio = Math.max(0, Math.min(1, x / w));
        progress = Math.round(ratio * max);
        invalidate();
        if (cb != null) cb.onScrub(progress);
    }
}
