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
        style(d, a, cardId, false);
    }

    /**
     * 2.30.210：flatEdge=true 时，面板自己的边从「强调色 0x38」换成「6% 黑 + 26dp 圆角」。
     *
     * <p>为什么只有仓库详情面板用：那屏里要放作者卡 + 一叠版本卡 + 每版几条资产行，
     * 子块本身已经靠浅灰底分层了，面板再画一根同色描边，一屏就变成七八个同款框，
     * 分不出谁是容器谁是内容。别的弹层（搜索、菜单、AI、登录）子块少，保持原边不变。
     */
    public static void style(Dialog d, Activity a, int cardId, boolean flatEdge) {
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
        // 2.30.211：26 -> 14。26dp 在 380dp 宽的面板上弧半径太大，四角看着是「圆角药丸」；
        // 14dp 才是「方体带小圆角」，跟里面 14/12 的块同一个尺码，边缘不再是两套弧。
        card.setBackground(flatEdge ? Ui.sheetFlat(a, 14f) : Ui.sheetBg(a, SheetKit.R));
        Ui.clipRound(card, flatEdge ? 14f : 28f);
        addGrabber(a, card);
        View scroll = d.findViewById(R.id.settingsScroll);
        if (scroll != null) {
            // 圆角画在「滚动容器」上、卡面留透明：否则滚动时圆角会被卡片的直角切掉，
            // 看起来就像从圆角变成了一块方板
            scroll.setBackground(Ui.sheetBg(a, SheetKit.R));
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
            if (s == null) s = findScroll(card, 0);   // 2.30.318：没有这个 id 的弹层也认
            if (s instanceof android.widget.ScrollView) return ((android.widget.ScrollView) s).getScrollY() <= 0;
            if (s instanceof android.widget.ListView) {
                return ((android.widget.ListView) s).getFirstVisiblePosition() <= 0
                        && ((android.widget.ListView) s).getChildAt(0) != null
                        && ((android.widget.ListView) s).getChildAt(0).getTop() >= 0;
            }
            if (s instanceof androidx.recyclerview.widget.RecyclerView) {
                return !((androidx.recyclerview.widget.RecyclerView) s).canScrollVertically(-1);
            }
            if (s == null) return true;
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** 在卡里找第一个能竖着滚的容器（滚动区、列表都算）。 */
    static View findScroll(View v, int depth) {
        if (v == null || depth > 6) return null;
        if (v instanceof android.widget.ScrollView
                || v instanceof android.widget.ListView
                || v instanceof androidx.recyclerview.widget.RecyclerView) {
            return v;
        }
        if (!(v instanceof ViewGroup)) return null;
        ViewGroup g = (ViewGroup) v;
        for (int i = 0; i < g.getChildCount(); i++) {
            View r = findScroll(g.getChildAt(i), depth + 1);
            if (r != null) return r;
        }
        return null;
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

    // ================= 2.30.282：穿透卡（搜索卡定的那把尺，全应用共用） =================
    // 你要求「这套数据后面都要用到」，所以别再各处拍数字 —— 只认这几个常量：
    //   · 宽 = min(屏宽 - 2×14dp, 560dp)，水平居中
    //   · 高 = 可用高 × 0.84，底贴屏幕物理底（窗口 FLAG_LAYOUT_NO_LIMITS，底距 0，没有底栏）
    //   · 上两角 28dp 圆弧 + clipToOutline，outline 下边推到高度之外 → 下两角永远是直角
    //   · 列表底部内距 = 手势条高 + 6dp，内容从卡底穿到屏幕最下沿
    public static final int PIERCE_SIDE_DP = 14;
    public static final int PIERCE_MAX_W_DP = 560;
    public static final float PIERCE_H_RATIO = 0.84f;
    public static final int PIERCE_TOP_R_DP = 28;
    public static final int PIERCE_BOTTOM_DP = 0;

    /** 卡宽：左右各 14dp，最宽 560dp。 */
    public static int pierceWidth(Activity a) {
        int scrW = a.getResources().getDisplayMetrics().widthPixels;
        return Math.min(scrW - Ui.dp(a, PIERCE_SIDE_DP) * 2, Ui.dp(a, PIERCE_MAX_W_DP));
    }

    /** 卡高：可用高的 84%（可用高已刨掉状态栏与导航栏，别拿物理屏高再减一次）。 */
    public static int pierceHeight(Activity a) {
        return Math.round(Ui.usableHeight(a) * PIERCE_H_RATIO);
    }

    /** 列表底部内距：手势条高 + 6dp，让最后一条资源能从卡底穿出去。 */
    public static int listBottom(Activity a) {
        return Ui.insetBottom(a) + Ui.dp(a, 6);
    }

    /** 卡皮：上两角 28dp 弧、下两角直角，并且把子内容一起裁 —— 不裁就被行背景顶成方角。 */
    public static void pierceCard(Activity a, final View card) {
        if (card == null) return;
        boolean dark = Ui.isDark(a);
        final int rr = Ui.dp(a, PIERCE_TOP_R_DP);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setColor(dark ? 0xFF14171C : 0xFFFFFFFF);
        g.setStroke(Math.max(1, Ui.dp(a, 1f)), dark ? 0x1AFFFFFF : 0x0F111827);
        g.setCornerRadii(new float[]{rr, rr, rr, rr, 0, 0, 0, 0});
        card.setBackground(g);
        card.setClipToOutline(true);
        card.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight() + rr, rr);
            }
        });
    }

    /** 卡顶那根 38×4 抓手，位置钉在卡内 9dp，跟着 pierceCard 一起出现。 */
    public static void addPierceGrabber(Activity a, View root) {
        if (!(root instanceof android.widget.FrameLayout)) return;
        android.widget.FrameLayout box = (android.widget.FrameLayout) root;
        if (box.getChildCount() > 0 && "grabber".equals(box.getChildAt(0).getTag())) return;
        View bar = new View(a);
        bar.setTag("grabber");
        int gh = Ui.dp(a, 4), gw = Ui.dp(a, 38);
        android.graphics.drawable.GradientDrawable gg =
                new android.graphics.drawable.GradientDrawable();
        gg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        gg.setCornerRadius(gh / 2f);
        gg.setColor(Ui.isDark(a) ? 0xFF4C405A : 0xFFDCD4F5);
        bar.setBackground(gg);
        android.widget.FrameLayout.LayoutParams glp =
                new android.widget.FrameLayout.LayoutParams(gw, gh);
        glp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        glp.topMargin = Ui.dp(a, 9);
        box.addView(bar, glp);
    }

    /** Dialog 版：搜索卡这类「贴底升起来」的弹层。窗口铺到物理屏底，卡底敞开。 */
    public static void pierce(Dialog d, Activity a, int cardId) {
        if (d == null) return;
        Window w = d.getWindow();
        if (w == null) return;
        boolean dark = Ui.isDark(a);
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setWindowAnimations(R.style.SheetAnim);
        WindowManager.LayoutParams p = w.getAttributes();
        p.dimAmount = dark ? 0.66f : 0.40f;
        p.width = pierceWidth(a);
        p.height = WindowManager.LayoutParams.MATCH_PARENT;
        p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        p.x = 0;
        p.y = 0;
        w.setAttributes(p);
        w.setFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);

        View card = d.findViewById(cardId);
        if (card == null) return;
        pierceCard(a, card);
        try {
            android.widget.FrameLayout.LayoutParams flp =
                    new android.widget.FrameLayout.LayoutParams(-1, pierceHeight(a));
            flp.gravity = Gravity.BOTTOM;
            flp.bottomMargin = Ui.dp(a, PIERCE_BOTTOM_DP);
            card.setLayoutParams(flp);
        } catch (Throwable t) {
            ViewGroup.LayoutParams lp = card.getLayoutParams();
            if (lp != null) {
                lp.width = -1;
                lp.height = pierceHeight(a);
                card.setLayoutParams(lp);
            }
        }
    }

    /**
     * 独立页面版：作者主页（AuthorActivity）这类整页卡片。
     * 窗口层用 decor 内距把卡位钉出来，卡底同样贴到屏幕物理底 —— 跟搜索卡同一张皮。
     */
    public static void pierceScreen(final Activity a, int rootId) {
        final View root = a.findViewById(rootId);
        if (root == null) return;
        final Window w = a.getWindow();
        if (w == null) return;
        boolean dark = Ui.isDark(a);
        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        // 2.30.289：窗口尺寸直接等于卡尺寸 —— 之前是「窗口铺满 + decor 内距让出卡位」，
        // 那套在 Activity 上不稳：decor 的内距会被系统 insets 和页面自己的 bars 处理反复改，
        // 卡顶一帧一个位置，抓手就跟卡对不上（就是你截图里那根飘在外面的条）。
        // 现在窗口宽 = 卡宽、窗口高 = 卡高、贴底，root 铺满窗口就是卡本身，不参与任何内距计算。
        WindowManager.LayoutParams p = w.getAttributes();
        p.dimAmount = dark ? 0.66f : 0.40f;
        p.width = pierceWidth(a);
        p.height = pierceHeight(a);
        p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
        p.x = 0;
        p.y = 0;
        w.setAttributes(p);
        w.setFlags(WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS);
        w.setLayout(pierceWidth(a), pierceHeight(a));
        try {
            w.getDecorView().setPadding(0, 0, 0, 0);
        } catch (Throwable ignored) {
        }

        pierceCard(a, root);
        addPierceGrabber(a, root);
    }


    // ================= 2.30.318：一种窗口弹窗（全应用唯一壳） =================
    // 41 个弹层原来各写一遍窗口代码，宽高/圆角/离底/把手/动画全不一样。这里只留一份：
    //   · 宽 min(屏宽 - 2×14dp, 560dp)，水平居中
    //   · 贴底浮起，离屏幕底 18dp（不是贴死，也不是居中飘着）
    //   · 四角同一弧 28dp + clipToOutline（子 View 一起被裁，行背景不会顶出方角）
    //   · 皮 = Ui.sheetBg(28)：渐变体 + 顶部微光 + 1px rim，浅色/深色各一份
    //   · 把手统一 40×4 圆角 2dp；高 = 内容自适应，超过可用高 84% 就把内部滚动区限高
    public static final int SHELL_SIDE_DP = 14;
    public static final int SHELL_MAX_W_DP = 560;
    public static final int SHELL_BOTTOM_DP = 18;
    public static final float SHELL_R_DP = 28f;
    public static final float SHELL_H_RATIO = 0.84f;
    /** 小窗（居中）的宽度与圆角。 */
    public static final int SHELL_SMALL_W_DP = 368;
    public static final float SHELL_SMALL_R_DP = 22f;

    /**
     * 2.30.319：弹窗分两型，全应用只有这两型，没有第三种。
     *
     * <p>小窗 —— 内容矮、没有列表（加载等待、确认、选项少的选择框）：<b>居中</b>、
     * 宽 min(屏宽 - 56dp, 368dp)、四角 22dp、无把手（居中卡不能下滑关，把手是贴底卡的语义）。
     * 之前「正在获取版本列表」那种一律贴底，一张小巧的等待卡被拉成全宽长条，
     * 顶上还杵一根把手 —— 就是用户说的「多余又另类」。
     *
     * <p>大窗 —— 有列表 / 滚动 / 段数多（设置面板、资源详情、菜单列）：贴底浮起、
     * 离底 18dp、宽 min(屏宽 - 28dp, 560dp)、上两角 28dp、带把手可下滑关。
     */
    public static void shell(Dialog d, Activity a, View card) {
        if (d == null || a == null || card == null) return;
        shell(d, a, card, isSmallCard(a, card));
    }

    /** 内容矮且没有可滚列表 → 小窗。判断只看形态，不做测量，避免第一帧跳动。 */
    public static boolean isSmallCard(Activity a, View card) {
        if (findScroll(card, 0) != null) return false;
        if (card instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) card;
            int n = 0;
            for (int i = 0; i < g.getChildCount(); i++) {
                if (g.getChildAt(i).getVisibility() != View.GONE) n++;
            }
            if (n > 7) return false;
            // 卡内有过高的固定高度块（比如预览图），也当大窗
        }
        return true;
    }

    public static void shell(Dialog d, Activity a, View card, boolean small) {
        if (d == null || a == null || card == null) return;
        Window w = d.getWindow();
        if (w == null) return;
        final boolean dark = Ui.isDark(a);
        int scrW = a.getResources().getDisplayMetrics().widthPixels;

        w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
        w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
        w.setWindowAnimations(R.style.SheetAnim);
        WindowManager.LayoutParams p = w.getAttributes();
        p.height = WindowManager.LayoutParams.WRAP_CONTENT;
        p.x = 0;
        if (small) {
            p.width = Math.min(scrW - Ui.dp(a, 56), Ui.dp(a, SHELL_SMALL_W_DP));
            p.gravity = Gravity.CENTER;
            p.y = 0;
            p.dimAmount = dark ? 0.62f : 0.38f;
        } else {
            p.width = Math.min(scrW - Ui.dp(a, SHELL_SIDE_DP) * 2, Ui.dp(a, SHELL_MAX_W_DP));
            p.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            p.y = Ui.dp(a, SHELL_BOTTOM_DP);
            p.dimAmount = dark ? 0.66f : 0.42f;
        }
        w.setAttributes(p);
        d.setCanceledOnTouchOutside(true);

        float r = small ? SHELL_SMALL_R_DP : SHELL_R_DP;
        card.setBackground(Ui.sheetBg(a, r));
        Ui.clipRound(card, r);
        if (small) {
            hideGrabber(a, card);      // 居中卡不要把手
        } else {
            shellGrabber(a, card);
            dragToDismiss(d, card);
        }
        shellLimit(a, card);
    }

    /** 小窗里如果还留着旧把手，直接收起来 —— 居中卡露出把手就是「另类」。 */
    private static void hideGrabber(Activity a, View card) {
        if (!(card instanceof ViewGroup)) return;
        ViewGroup box = (ViewGroup) card;
        for (int i = 0; i < Math.min(3, box.getChildCount()); i++) {
            View c = box.getChildAt(i);
            if ("grabber".equals(c.getTag())) {
                c.setVisibility(View.GONE);
                return;
            }
            if (c.getVisibility() == View.VISIBLE && c.getHeight() > 0
                    && c.getHeight() <= Ui.dp(a, 8) && c.getWidth() <= Ui.dp(a, 64)) {
                c.setTag("grabber");
                c.setVisibility(View.GONE);
                return;
            }
        }
    }

    /** 把手：卡里已经有一根（tag=grabber 或顶部那根细条）就把它改成本壳的尺寸，没有再添。 */
    private static void shellGrabber(final Activity a, final View card) {
        if (!(card instanceof ViewGroup)) return;
        ViewGroup box = (ViewGroup) card;
        View old = null;
        for (int i = 0; i < Math.min(3, box.getChildCount()); i++) {
            View c = box.getChildAt(i);
            if ("grabber".equals(c.getTag())) { old = c; break; }
            // 各弹层手写的旧把手：矮（<=8dp）且窄（<=64dp）的顶部细条
            if (c.getVisibility() == View.VISIBLE && c.getHeight() > 0
                    && c.getHeight() <= Ui.dp(a, 8) && c.getWidth() <= Ui.dp(a, 64)) {
                old = c;
                old.setTag("grabber");
                break;
            }
        }
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(a, 2f));
        g.setColor(Ui.isDark(a) ? 0xFF4C405A : 0xFFD6CDF0);
        int gw = Ui.dp(a, 40), gh = Ui.dp(a, 4);
        if (old != null) {
            old.setBackground(g);
            ViewGroup.LayoutParams lp = old.getLayoutParams();
            if (lp != null) {
                lp.width = gw;
                lp.height = gh;
                old.setLayoutParams(lp);
            }
            return;
        }
        View bar = new View(a);
        bar.setTag("grabber");
        bar.setBackground(g);
        if (box instanceof LinearLayout) {
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(gw, gh);
            lp.gravity = Gravity.CENTER_HORIZONTAL;
            lp.topMargin = Ui.dp(a, 10);
            lp.bottomMargin = Ui.dp(a, 6);
            ((LinearLayout) box).addView(bar, 0, lp);
        } else if (box instanceof android.widget.FrameLayout) {
            android.widget.FrameLayout.LayoutParams lp =
                    new android.widget.FrameLayout.LayoutParams(gw, gh);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            lp.topMargin = Ui.dp(a, 10);
            box.addView(bar, lp);
        }
    }

    /** 内容超过可用高 84% 时，只砍内部滚动区的高度，标题和底部按钮保持看得见。 */
    private static void shellLimit(final Activity a, final View card) {
        card.post(new Runnable() {
            @Override
            public void run() {
                int maxH = Math.round(Ui.usableHeight(a) * SHELL_H_RATIO);
                int h = card.getHeight();
                if (h <= 0 || h <= maxH) return;
                View sc = findScroll(card, 0);
                if (sc == null) return;
                ViewGroup.LayoutParams lp = sc.getLayoutParams();
                if (lp == null) return;
                int fix = Math.min(sc.getHeight() - Ui.dp(a, 96), sc.getHeight() - (h - maxH));
                if (fix <= 0) return;
                lp.height = Math.max(Ui.dp(a, 96), fix);
                sc.setLayoutParams(lp);
                sc.requestLayout();
            }
        });
    }
}
