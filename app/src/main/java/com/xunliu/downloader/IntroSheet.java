package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.30.224：首页「软件介绍」弹窗（照稿重做）。
 *
 * <p>以前那条「软件介绍 / 查看」点开的是公告正文（{@code MainActivity.showNotice}），
 * 一条公告一屏字。稿把它拆成两件事：这条是**软件能干什么**的固定介绍，三条一行，
 * 每条一句说清楚；公告轮播仍然留在首页那条里滚动，副行只写一句同步状态。
 */
final class IntroSheet {

    private IntroSheet() {
    }

    /** 三条介绍：图标 / 加粗小标题 / 正文。 */
    private static final String[][] ITEMS = {
            {"🔍", "找开源与版本跟踪：", "搜 GitHub / Gitee 开源项目，直接看版本、更新说明并一键下载安装；关注仓库有新版会通知，已装应用也能扫描比对版本。"},
            {"🤖", "内置 DeepSeek AI：", "支持站内找资源、站外查资料、看图，并读取手机非隐私信息辅助推荐。"},
            {"⚡", "多线程下载：", "下载走多线程加速，线程明细与进度在下载任务页逐条展开，速度按实际下载算。"}
    };

    /**
     * @param subLine 副行文案，例：「公告同步 5 分钟前 · Git.App」
     */
    static void show(final Activity a, final String subLine) {
        if (a == null || a.isFinishing()) return;
        final boolean dark = Ui.isDark(a);
        final int inkMain = dark ? 0xFFF2EFFA : 0xFF1B1630;
        final int inkBody = dark ? 0xFFE3DCF6 : 0xFF3D3658;   // 2.30.241：正文提亮一档

        final Dialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        // 2.30.241：整卡改成「外层 ScrollView 当卡片、内容 LinearLayout 包在里面」。
        // 238 那版把窗口高度给死（usableHeight - 56dp），内容只有三条时中间留一大片空白；
        // 237 之前又是 WRAP_CONTENT 硬挂，文一长就被裁。现在先量一遍内容高，窗口高 = min(内容, 屏高-56dp)，
        // 字少就贴着内容、字多就滚，两种病一起断。
        final android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(a, SheetKit.R));
        bg.setColor(dark ? 0xFF1D2229 : 0xFFFFFFFF);
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0x22FFFFFF : 0xFFECE6FF);

        android.widget.ScrollView outer = new android.widget.ScrollView(a);
        outer.setBackground(bg);
        outer.setClipToPadding(false);
        outer.setVerticalScrollBarEnabled(false);
        outer.setFillViewport(false);
        outer.setOverScrollMode(View.OVER_SCROLL_IF_CONTENT_SCROLLS);

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(a, 18), Ui.dp(a, 12), Ui.dp(a, 18), Ui.dp(a, 18));
        outer.addView(card, new android.widget.FrameLayout.LayoutParams(-1, -2));

        View handle = new View(a);
        android.graphics.drawable.GradientDrawable hg = new android.graphics.drawable.GradientDrawable();
        hg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        hg.setCornerRadius(Ui.dp(a, 99));
        hg.setColor(dark ? 0xFF3A3352 : 0xFFDDD5F5);
        handle.setBackground(hg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Ui.dp(a, 12);
        card.addView(handle, hlp);

        // 标题行：● 软件介绍 ············· ✕
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(head, new LinearLayout.LayoutParams(-1, -2));

        TextView title = new TextView(a);
        android.text.SpannableString ts = new android.text.SpannableString("● 软件介绍");
        ts.setSpan(new android.text.style.ForegroundColorSpan(0xFF7C5CFF), 0, 1,
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        title.setText(ts);
        title.setTextSize(17f);
        title.setIncludeFontPadding(false);
        title.setTextColor(inkMain);
        title.getPaint().setFakeBoldText(true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView x = new TextView(a);
        x.setText("✕");
        x.setTextSize(13f);
        x.setGravity(Gravity.CENTER);
        x.setIncludeFontPadding(false);
        x.setTextColor(dark ? 0xFFC9C2DC : 0xFF6E6590);
        x.setBackground(Ui.solid(a, 99f, dark ? 0xFF2B2540 : 0xFFF4F1FF));
        head.addView(x, new LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28)));
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        TextView sub = new TextView(a);
        sub.setText(subLine == null ? "公告同步 · Git.App" : subLine);
        sub.setTextSize(11.5f);
        sub.setIncludeFontPadding(false);
        sub.setTextColor(dark ? 0xFF9A93AE : 0xFF817996);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.dp(a, 4);
        slp.bottomMargin = Ui.dp(a, 8);
        card.addView(sub, slp);

        // 三张说明卡：直接挂在内容容器里，行数不设限、高度全 WRAP。
        for (String[] it : ITEMS) {
            card.addView(introItem(a, dark, inkMain, inkBody, it[0], it[1], it[2]));
        }

        TextView ok = new TextView(a);
        ok.setText("知道了");
        ok.setTextSize(14.5f);
        ok.setGravity(Gravity.CENTER);
        ok.setIncludeFontPadding(false);
        ok.setTextColor(0xFFFFFFFF);
        ok.getPaint().setFakeBoldText(true);
        ok.setBackground(Ui.gradient(a, 14f, Theme.accentFrom(a), Theme.accentTo(a)));
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, Ui.dp(a, 44));
        olp.topMargin = Ui.dp(a, 12);
        card.addView(ok, olp);
        Anim.press(ok, 0.98f);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        d.setContentView(outer);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.58f;
            lp.gravity = Gravity.BOTTOM;
            int m = Ui.dp(a, 12);
            int wpx = a.getResources().getDisplayMetrics().widthPixels - m * 2;
            lp.width = wpx;
            // 2.30.241：先按目标宽度量一遍内容，窗口高 = min(内容高, 屏可用高 - 56dp)。
            // 字少卡就短（不再有那一大片空白），字多就顶到上限、内部滚动，一个字都不裁。
            // 2.30.242：窗口高度交回 WRAP_CONTENT。系统本来就会把 Dialog 限在屏幕内，
            // 外面的 ScrollView 在超屏时自己滚。手动量高度那版量出来的数和实际排版不一致
            // （条目被量成一行高、绘制却折成三四行），越修越偏，索性不再自己算。
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.y = Ui.dp(a, 24);
            w.setAttributes(lp);
            w.setWindowAnimations(R.style.SheetAnim);
        }
        d.setCanceledOnTouchOutside(true);
        Ui.showSafe(d);
    }

    /**
     * 一条介绍：30dp 圆角紫图标块 + 「加粗小标题 + 正文」拼成一段。
     *
     * <p>2.30.242：行容器从「水平 LinearLayout + 文字 weight=1 宽 0」换成 FrameLayout：
     * 图标绝对放左上，正文 {@code match_parent} 宽 + {@code wrap_content} 高。
     * 原来那套 weight 在高度 wrap 的父级里会被量成「一行高度」，实际绘制却按真实宽度折成三四行，
     * 超出来的部分被行卡片自己裁掉 —— 真机截图就是每条最后一行只剩上半截。
     * FrameLayout 里正文宽度是确定的 EXACTLY，行数和高度的计算与绘制用的是同一个宽度，不会再错位。
     */
    private static View introItem(Activity a, boolean dark, int inkMain, int inkBody,
                                  String ico, String bold, String body) {
        android.widget.FrameLayout row = new android.widget.FrameLayout(a);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(a, 13));
        g.setColor(dark ? 0xFF221E30 : 0xFFFAF9FF);
        g.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0xFF322C46 : 0xFFEEE9FC);
        row.setBackground(g);
        int padH = Ui.dp(a, 10);
        int padV = Ui.dp(a, 9);
        row.setPadding(padH, padV, padH, padV);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 8);
        row.setLayoutParams(lp);

        TextView ic = new TextView(a);
        ic.setText(ico);
        ic.setTextSize(14f);
        ic.setGravity(Gravity.CENTER);
        ic.setIncludeFontPadding(false);
        ic.setBackground(Ui.solid(a, 9f, dark ? 0xFF2E2746 : 0xFFEFEAFF));
        android.widget.FrameLayout.LayoutParams ilp =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30));
        row.addView(ic, ilp);

        TextView txt = new TextView(a);
        android.text.SpannableString ss = new android.text.SpannableString(bold + body);
        ss.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                0, bold.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ss.setSpan(new android.text.style.ForegroundColorSpan(inkMain),
                0, bold.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        txt.setText(ss);
        txt.setTextSize(13f);
        txt.setTextColor(inkBody);
        txt.setSingleLine(false);
        txt.setMaxLines(Integer.MAX_VALUE);
        txt.setIncludeFontPadding(true);
        txt.setLineSpacing(Ui.dp(a, 2.5f), 1f);
        txt.setBreakStrategy(android.text.Layout.BREAK_STRATEGY_SIMPLE);
        txt.setHyphenationFrequency(android.text.Layout.HYPHENATION_FREQUENCY_NONE);
        android.widget.FrameLayout.LayoutParams tlp = new android.widget.FrameLayout.LayoutParams(
                -1, -2);
        tlp.leftMargin = Ui.dp(a, 40);   // 30dp 图标 + 10dp 间隔
        tlp.topMargin = Ui.dp(a, 2);
        row.addView(txt, tlp);
        return row;
    }
}
