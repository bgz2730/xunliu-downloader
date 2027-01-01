package com.xunliu.downloader;

import android.content.Context;
import android.util.AttributeSet;
import android.view.View;
import android.view.ViewGroup;

/**
 * 2.30.303：能换行的一行胶囊容器。
 *
 * 存在的原因：资源详情卡那一排指标（★ 623 · ↓ 25 · 其他 · 本机已装 v2.3.3 · 🌐 翻译说明）
 * 原来装在横向 LinearLayout 里，横向 LinearLayout 不会换行 —— 放不下的最后一个子 View
 * 会被压成 0 宽，于是「🌐 翻译说明」变成一个字一行竖着排，把整行撑到三百多像素高，
 * 订阅更新按钮下面那一大片空白就是它撑出来的。
 *
 * 这里按容器宽度分行：放得下就并排，放不下就整颗落到下一行，胶囊宽度永远不被压缩。
 */
public class WrapRow extends ViewGroup {

    private final int gap;

    public WrapRow(Context c, int gapPx) {
        super(c);
        this.gap = Math.max(0, gapPx);
    }

    public WrapRow(Context c, AttributeSet a) {
        super(c, a);
        this.gap = 0;
    }

    @Override
    protected LayoutParams generateDefaultLayoutParams() {
        return new MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
    }

    @Override
    public LayoutParams generateLayoutParams(AttributeSet attrs) {
        return new MarginLayoutParams(getContext(), attrs);
    }

    @Override
    protected LayoutParams generateLayoutParams(LayoutParams p) {
        return new MarginLayoutParams(p);
    }

    @Override
    protected boolean checkLayoutParams(LayoutParams p) {
        return p instanceof MarginLayoutParams;
    }

    @Override
    protected void onMeasure(int wSpec, int hSpec) {
        int w = MeasureSpec.getSize(wSpec);
        if (w <= 0 || MeasureSpec.getMode(wSpec) == MeasureSpec.UNSPECIFIED) {
            super.onMeasure(wSpec, hSpec);
            return;
        }
        int maxW = Math.max(0, w - getPaddingLeft() - getPaddingRight());
        int x = 0, lineH = 0, totalH = 0;
        int n = getChildCount();
        for (int i = 0; i < n; i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == GONE) continue;
            MarginLayoutParams lp = (MarginLayoutParams) ch.getLayoutParams();
            ch.measure(MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST),
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED));
            int cw = ch.getMeasuredWidth() + lp.leftMargin + lp.rightMargin + gap;
            int chh = ch.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
            if (x > 0 && x + cw > maxW) {
                totalH += lineH;
                x = 0;
                lineH = 0;
            }
            x += cw;
            lineH = Math.max(lineH, chh);
        }
        totalH += lineH + getPaddingTop() + getPaddingBottom();
        setMeasuredDimension(w, totalH);
    }

    @Override
    protected void onLayout(boolean changed, int l, int t, int r, int b) {
        int maxW = Math.max(0, getWidth() - getPaddingLeft() - getPaddingRight());
        int x = 0, y = getPaddingTop(), lineH = 0;
        int n = getChildCount();
        for (int i = 0; i < n; i++) {
            View ch = getChildAt(i);
            if (ch.getVisibility() == GONE) continue;
            MarginLayoutParams lp = (MarginLayoutParams) ch.getLayoutParams();
            int cw = ch.getMeasuredWidth() + lp.leftMargin + lp.rightMargin + gap;
            int chh = ch.getMeasuredHeight() + lp.topMargin + lp.bottomMargin;
            if (x > 0 && x + cw > maxW) {
                y += lineH;
                x = 0;
                lineH = 0;
            }
            int cx = getPaddingLeft() + x + lp.leftMargin;
            int cy = y + lp.topMargin;
            ch.layout(cx, cy, cx + ch.getMeasuredWidth(), cy + ch.getMeasuredHeight());
            x += cw;
            lineH = Math.max(lineH, chh);
        }
    }
}
