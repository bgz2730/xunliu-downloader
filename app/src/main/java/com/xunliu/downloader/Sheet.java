package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;

/**
 * 统一把弹窗做成「底部浮起的玻璃面板」：
 * 顶部一根小把手 + 圆角玻璃卡 + 弹性上滑动画 + 左右留白。
 * 所有 sheet / dialog 都走这里，保证视觉一致。
 */
public final class Sheet {

    private Sheet() {
    }

    public static void style(Dialog d, Activity a, int cardId) {
        Window w = d.getWindow();
        if (w == null) return;
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setWindowAnimations(R.style.SheetAnim);
        WindowManager.LayoutParams p = w.getAttributes();
        p.dimAmount = 0.42f;
        p.gravity = Gravity.BOTTOM;
        int margin = Ui.dp(a, 14);
        int scrW = a.getResources().getDisplayMetrics().widthPixels;
        // 2.30.59 适配：窄屏照旧贴边（屏宽 - 2×14dp）；宽屏/平板封顶 560dp 并居中，
        // 否则底部面板会被拉成一条横贯全屏的长条，正文行宽也变得没法读。
        int maxW = Ui.dp(a, 560);
        p.width = Math.min(scrW - margin * 2, maxW);
        // 高度封顶：屏幕 84%，内容多的时候靠内部 ScrollView 滚，不会顶出屏幕外
        int maxH = (int) (Ui.usableHeight(a) * 0.84f);
        p.height = WindowManager.LayoutParams.WRAP_CONTENT;
        p.y = Ui.dp(a, 18);
        w.setAttributes(p);
        d.setCanceledOnTouchOutside(true);

        View card = d.findViewById(cardId);
        if (card == null) return;
        card.setBackground(Ui.sheetBg(a, Ui.R_CARD));
        Ui.clipRound(card, 28f);
        addGrabber(a, card);
        View scroll = d.findViewById(R.id.settingsScroll);
        if (scroll != null) {
            // 圆角画在「滚动容器」上、卡面留透明：否则滚动时圆角会被卡片的直角切掉，
            // 看起来就像从圆角变成了一块方板
            scroll.setBackground(Ui.sheetBg(a, Ui.R_CARD));
            Ui.clipRound(scroll, 28f);
            card.setBackground(null);
            Ui.clipRound(scroll, 28f);
            scroll.setPadding(0, 0, 0, 0);
            card.setPadding(card.getPaddingLeft(), Ui.dp(a, 18),
                    card.getPaddingRight(), Ui.dp(a, 18) + (int) (a.getResources()
                            .getDisplayMetrics().density * 0));
            card.setClipToOutline(true);
            scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        }
        limitHeight(d, maxH);
        dragToDismiss(d, card);
    }

    /**
     * 手势下滑关闭（2.16.0）：手指在面板顶部往下拖，面板跟手；松手时若
     * 「拖过面板高度的 30%」或「速度 > 1000px/s」就关闭，否则弹回。
     *
     * 为什么只认「顶部起始的向下拖」：面板内部通常是 ScrollView，随便接管触摸会把滚动吃掉。
     * 这里只接管满足「起点在顶部 88dp 内 + 竖向位移明显大于横向 + 内部滚动已在顶部」的手势，
     * 其余一律返回 false 交还给内容。
     *
     * 拖拽过程中只改 translationY（transform）和窗口 dimAmount，不触发布局。
     */
    public static void dragToDismiss(final Dialog d, final View card) {
        if (d == null || card == null) return;
        final android.view.Window w = d.getWindow();
        if (w == null) return;
        // 2.30.117：高度用「真实可用高度」，横屏 / 分屏下不会把面板当成竖屏那么高
        final android.app.Activity act = (card.getContext() instanceof android.app.Activity)
                ? (android.app.Activity) card.getContext() : null;
        final int screenH = act != null ? Ui.usableHeight(act)
                : card.getResources().getDisplayMetrics().heightPixels;
        final float density = card.getResources().getDisplayMetrics().density;
        card.setOnTouchListener(new View.OnTouchListener() {
            float downY, downX, lastY, lastT;
            boolean drag;
            int dimTick;

            @Override
            public boolean onTouch(View v, android.view.MotionEvent e) {
                switch (e.getActionMasked()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        downY = e.getRawY();
                        downX = e.getRawX();
                        lastY = downY;
                        lastT = android.os.SystemClock.uptimeMillis();
                        drag = false;
                        dimTick = 0;
                        return false;      // 不抢：原来的点击/滚动照常
                    case android.view.MotionEvent.ACTION_MOVE: {
                        float dy = e.getRawY() - downY;
                        float dx = e.getRawX() - downX;
                        if (!drag) {
                            if (downY > card.getTop() + 88 * density) return false;  // 只认顶部区域
                            if (innerScrollAtTop(d, v)) {
                                if (dy < 12 * density) return false;                  // 还没拖出方向
                                if (dy < Math.abs(dx) * 1.5f) return false;           // 横向手势，交给内容
                                drag = true;                                          // 从这一刻起接管
                                v.getParent().requestDisallowInterceptTouchEvent(true);
                            } else {
                                return false;    // 列表没在顶部：这是滚动，不是拖面板
                            }
                        }
                        float t = Math.max(0f, dy);
                        card.setTranslationY(t);
                        if (++dimTick % 3 == 0) {       // 每 3 次移动才改一次遮罩，别在拖动里频繁 setAttributes
                            try {
                                android.view.WindowManager.LayoutParams p = w.getAttributes();
                                p.dimAmount = 0.42f * Math.max(0f, 1f - t / (screenH * 0.6f));
                                w.setAttributes(p);
                            } catch (Throwable ignored) {
                            }
                        }
                        return true;
                    }
                    case android.view.MotionEvent.ACTION_UP:
                    case android.view.MotionEvent.ACTION_CANCEL: {
                        if (!drag) return false;
                        drag = false;
                        long now = android.os.SystemClock.uptimeMillis();
                        float dy = Math.max(0f, e.getRawY() - downY);
                        float v2 = (e.getRawY() - lastY) / Math.max(1f, now - lastT) * 1000f;  // px/s
                        float h = Math.max(1, card.getHeight());
                        if (dy > h * 0.3f || v2 > 1000f) {
                            // 确认关闭：先播完「滑下去」，再真的 dismiss（避免窗口动画从 0 重新开始造成跳一下）
                            card.animate().translationY(h).setDuration(180)
                                    .setInterpolator(com.xunliu.downloader.log.Motion.EASE_EMPH_DECEL)
                                    .withEndAction(new Runnable() {
                                        @Override
                                        public void run() {
                                            try {
                                                w.setWindowAnimations(0);   // 关掉默认退出动画，不然会闪一下
                                            } catch (Throwable ignored) {
                                            }
                                            d.dismiss();
                                            card.setTranslationY(0);        // 复位：面板对象可能被复用
                                        }
                                    }).start();
                        } else {
                            card.animate().translationY(0).setDuration(220)
                                    .setInterpolator(com.xunliu.downloader.log.Motion.EASE_STANDARD).start();
                            try {
                                android.view.WindowManager.LayoutParams p = w.getAttributes();
                                p.dimAmount = 0.42f;
                                w.setAttributes(p);
                            } catch (Throwable ignored) {
                            }
                        }
                        return true;
                    }
                }
                return false;
            }
        });
    }

    /** 面板内部的滚动容器是否已经在顶部（判断「这是滚动还是拖面板」）。 */
    private static boolean innerScrollAtTop(Dialog d, View card) {
        try {
            View s = d.findViewById(R.id.settingsScroll);
            if (s instanceof android.widget.ScrollView) return ((android.widget.ScrollView) s).getScrollY() <= 0;
            if (s == null) return true;
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** 弹窗高度不超过 maxH：内容矮就保持矮，内容高才封顶并让里面滚。 */
    public static void limitHeight(final Dialog d, final int maxH) {
        final View scroll = d.findViewById(R.id.settingsScroll);
        if (scroll == null) return;
        scroll.setVerticalScrollBarEnabled(false);
        scroll.post(new Runnable() {
            @Override
            public void run() {
                View card = d.findViewById(R.id.card);
                if (card == null || !(card instanceof android.view.ViewGroup)) return;
                android.view.ViewGroup box = (android.view.ViewGroup) card;
                int want = box.getPaddingTop() + box.getPaddingBottom();
                for (int i = 0; i < box.getChildCount(); i++) {
                    View c = box.getChildAt(i);
                    want += c.getHeight();
                    if (c.getLayoutParams() instanceof android.view.ViewGroup.MarginLayoutParams) {
                        want += ((android.view.ViewGroup.MarginLayoutParams) c.getLayoutParams()).topMargin;
                    }
                }
                ViewGroup.LayoutParams lp = scroll.getLayoutParams();
                if (lp != null && want > maxH) {
                    lp.height = maxH;
                    scroll.setLayoutParams(lp);
                    scroll.requestLayout();
                }
            }
        });
    }

    /** 卡片顶部的小把手，提示「可以往下拖/点外面关掉」。 */
    private static void addGrabber(Activity a, View card) {
        if (!(card instanceof LinearLayout)) return;
        LinearLayout box = (LinearLayout) card;
        if (box.getChildCount() > 0 && "grabber".equals(box.getChildAt(0).getTag())) return;
        View bar = new View(a);
        bar.setTag("grabber");
        bar.setBackground(Ui.solid(a, 3f, Ui.withAlpha(Ui.textHint(a), 120)));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 4));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = Ui.dp(a, 14);
        box.addView(bar, 0, lp);
    }
}
