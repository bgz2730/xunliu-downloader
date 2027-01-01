package com.xunliu.downloader;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.AttributeSet;
import android.view.View;

/**
 * 2.30.217：下载任务卡右上角的百分比圆环（照下载任务稿做的）。
 * 46dp 外圈按进度画弧、内圈一块白底托住百分比数字。
 * 用 drawArc 一次画到位，不叠两层 View，500ms 刷一次也不掉帧。
 */
public class RingPct extends View {

    private final Paint arc = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint inner = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint label = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF oval = new RectF();

    private float prog = 0f;
    private String text = "0%";
    private int ringColor = 0xFF34B86C;
    private int trackColor = 0xFFEFEAF8;
    private int innerColor = 0xFFFFFFFF;
    private int textColor = 0xFF24202D;
    private final float stroke;
    private final float inset;

    public RingPct(Context c) {
        this(c, null);
    }

    public RingPct(Context c, AttributeSet a) {
        super(c, a);
        stroke = Ui.dp(c, 4.5f);
        inset = Ui.dp(c, 1.2f);
        arc.setStyle(Paint.Style.STROKE);
        arc.setStrokeWidth(stroke);
        arc.setStrokeCap(Paint.Cap.ROUND);
        track.setStyle(Paint.Style.STROKE);
        track.setStrokeWidth(stroke);
        inner.setStyle(Paint.Style.FILL);
        label.setTextAlign(Paint.Align.CENTER);
        label.setFakeBoldText(true);
        label.setTextSize(Ui.dp(c, 11f));
        boolean dark = Ui.isDark(c);
        trackColor = dark ? 0xFF2A2F38 : 0xFFEFEAF8;
        innerColor = dark ? 0xFF1D2229 : 0xFFFFFFFF;
        textColor = dark ? 0xFFEDEBF3 : 0xFF24202D;
    }

    /**
     * @param p     0~1 的进度；小于 0 或 NaN 一律当 0
     * @param text  环里那行字（"42%" / "失败" / "下载中"）
     * @param color 环的颜色（下载中绿 / 完成绿 / 失败红 / 暂停灰）
     */
    public void setRing(float p, String text, int color) {
        float np = (p <= 0f || Float.isNaN(p)) ? 0f : Math.min(1f, p);
        boolean changed = Math.abs(np - prog) > 0.002f
                || (text == null ? this.text == null : !text.equals(this.text))
                || color != ringColor;
        prog = np;
        this.text = text == null ? "" : text;
        ringColor = color;
        if (changed) invalidate();
    }

    @Override
    protected void onDraw(Canvas cv) {
        int w = getWidth();
        int h = getHeight();
        if (w <= 0 || h <= 0) return;
        float cx = w / 2f;
        float cy = h / 2f;
        float r = Math.min(w, h) / 2f - stroke / 2f;
        if (r <= 0) return;

        track.setColor(trackColor);
        arc.setColor(ringColor);
        oval.set(cx - r, cy - r, cx + r, cy + r);
        cv.drawOval(oval, track);
        if (prog > 0.004f) {
            cv.drawArc(oval, -90f, Math.min(360f, prog * 360f), false, arc);
        }
        inner.setColor(innerColor);
        float ir = r - stroke - inset;
        if (ir > 0) cv.drawCircle(cx, cy, ir, inner);

        label.setColor(textColor);
        Paint.FontMetrics fm = label.getFontMetrics();
        cv.drawText(text, cx, cy - (fm.ascent + fm.descent) / 2f, label);
    }
}
