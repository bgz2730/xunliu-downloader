package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.Context;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.30.224：商店「排序方式」底部抽屉（照稿的重做版）。
 *
 * <p>原来是 {@link SortPop} 那种贴着锚点弹出的系统小菜单，四行纯文字、没有解释。
 * 稿把排序做成一整块底部面板：标题 + ✕ + 四行「名字 / 一句怎么排」，当前那行打勾。
 * 选项与 {@link Discover#SORTS} 一一对应，选中回调原样回给首页。
 */
final class SortSheet {

    /** 四行副标题，顺序与 {@link Discover#SORTS} 一致。 */
    private static final String[] DESC = {
            "综合星标、下载与近期活跃度",
            "近期增长最快的开源项目",
            "按最近更新 / 发布时间倒序",
            "按总 Star 数排序"
    };

    private SortSheet() {
    }

    interface Callback {
        void onPick(String mode);
    }

    static void show(final Activity a, final String currentMode, final Callback cb) {
        if (a == null || a.isFinishing()) return;
        final boolean dark = Ui.isDark(a);
        final int inkMain = dark ? 0xFFF2EFFA : 0xFF1B1630;
        final int inkSub = dark ? 0xFF9A93AE : 0xFF817996;
        final int accent = 0xFF6C4DFF;

        final Dialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(a, SheetKit.R));
        bg.setColor(dark ? 0xFF1D2229 : 0xFFFFFFFF);
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0x22FFFFFF : 0xFFECE6FF);
        card.setBackground(bg);
        card.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 16));

        card.addView(handle(a));

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.bottomMargin = Ui.dp(a, 10);
        card.addView(head, hlp);

        TextView title = new TextView(a);
        title.setText("排序方式");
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

        final String cur = (currentMode == null || currentMode.isEmpty())
                ? Discover.SORT_MIX : currentMode;
        for (int i = 0; i < Discover.SORTS.length; i++) {
            final String mode = Discover.SORTS[i];
            final boolean on = mode.equals(cur);
            card.addView(option(a, dark, inkMain, inkSub, accent,
                    Discover.SORT_NAMES[i], DESC[i], on, new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            d.dismiss();
                            if (cb != null) cb.onPick(mode);
                        }
                    }));
        }

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawableResource(android.R.color.transparent);
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.58f;
            lp.gravity = Gravity.BOTTOM;
            int m = Ui.dp(a, 12);
            lp.width = a.getResources().getDisplayMetrics().widthPixels - m * 2;
            lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.y = Ui.dp(a, 14);
            w.setAttributes(lp);
            w.setWindowAnimations(R.style.SheetAnim);
        }
        d.setCanceledOnTouchOutside(true);
        Ui.showSafe(d);
    }

    /** 36×4 的拖柄。 */
    private static View handle(Context c) {
        View v = new View(c);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(c, 99));
        g.setColor(Ui.isDark(c) ? 0xFF3A3352 : 0xFFDDD5F5);
        v.setBackground(g);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(Ui.dp(c, 36), Ui.dp(c, 4));
        lp.gravity = Gravity.CENTER_HORIZONTAL;
        lp.bottomMargin = Ui.dp(c, 12);
        v.setLayoutParams(lp);
        return v;
    }

    /** 一行选项：左「名字 14.5 / 说明 11.5」，当前项右侧一枚紫勾。 */
    private static View option(Context c, boolean dark, int inkMain, int inkSub, int accent,
                               String name, String desc, boolean on, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(c, 14));
        g.setColor(on ? (dark ? 0xFF2C2444 : 0xFFF1ECFF) : (dark ? 0xFF221E30 : 0xFFFAF9FF));
        g.setStroke(Math.max(1, Ui.dp(c, 1)),
                on ? (dark ? 0xFF5A48A0 : 0xFFCBBDFF) : (dark ? 0xFF322C46 : 0xFFEEE9FC));
        row.setBackground(g);
        row.setPadding(Ui.dp(c, 12), Ui.dp(c, 11), Ui.dp(c, 12), Ui.dp(c, 11));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(c, 7);
        row.setLayoutParams(lp);
        Anim.press(row, 0.99f);

        LinearLayout box = new LinearLayout(c);
        box.setOrientation(LinearLayout.VERTICAL);
        row.addView(box, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView nm = new TextView(c);
        nm.setText(name);
        nm.setTextSize(14.5f);
        nm.setIncludeFontPadding(false);
        nm.setTextColor(on ? (dark ? 0xFFBFAEFF : 0xFF5B36E8) : inkMain);
        nm.getPaint().setFakeBoldText(true);
        box.addView(nm);

        TextView ds = new TextView(c);
        ds.setText(desc);
        ds.setTextSize(11.5f);
        ds.setIncludeFontPadding(false);
        ds.setTextColor(inkSub);
        ds.setPadding(0, Ui.dp(c, 3), 0, 0);
        box.addView(ds);

        if (on) {
            TextView ok = new TextView(c);
            ok.setText("✓");
            ok.setTextSize(16f);
            ok.setIncludeFontPadding(false);
            ok.setTextColor(accent);
            ok.getPaint().setFakeBoldText(true);
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-2, -2);
            olp.leftMargin = Ui.dp(c, 8);
            row.addView(ok, olp);
        }
        row.setOnClickListener(click);
        return row;
    }
}
