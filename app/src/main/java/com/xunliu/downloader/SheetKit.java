package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.30.243：「我的 GitHub」里所有弹层统一走这一套「方体悬浮卡」。
 *
 * <p>以前每个弹层各写一份窗口代码：新建仓库贴底满宽、切换账号是 300dp 小窗、
 * 令牌管理又是另一套 26dp 大圆弧 —— 同一个页面里三种形状。现在统一：
 * <ul>
 *   <li>卡片 16dp 圆角方体（不是 26~28 的大圆弧，也不是胶囊）；</li>
 *   <li>左右各 12dp、离底 14dp 的悬浮留白，不贴屏幕边；</li>
 *   <li>窗口透明、贴底、宽度满屏，留白全在内容层；</li>
 *   <li>36×4 抓手 + 17sp 标题 + 28dp 圆 ✕ + 12sp 副行，四件固定。</li>
 * </ul>
 */
final class SheetKit {

    /** 方体圆角：所有 GitHub 弹层共用这一个值。 */
    static final float R = 16f;

    private SheetKit() {
    }

    static android.graphics.drawable.GradientDrawable flat(Activity a, float r, int fill,
                                                           int strokeW, int stroke) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(a, r));
        g.setColor(fill);
        if (strokeW > 0 && stroke != 0) g.setStroke(strokeW, stroke);
        return g;
    }

    /**
     * 造一张方体卡：抓手 + 标题 + ✕ + 副行，返回可继续往里 addView 的内容容器。
     * 调用方最后必须交给 {@link #show(Activity, Dialog, View)}。
     */
    static LinearLayout box(Activity a, final Dialog d, String title, String sub) {
        boolean dark = Ui.isDark(a);
        LinearLayout sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        // 2.30.469：窗口卡面/描边/把手取主题配色，切配色后 GitHub 弹层跟着换
        android.graphics.drawable.GradientDrawable sbg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{Theme.winTop(a), Theme.winBottom(a)});
        sbg.setCornerRadius(Ui.dp(a, R));
        sbg.setStroke(Math.max(1, Ui.dp(a, 1)), Theme.winStroke(a));
        sheet.setBackground(sbg);
        Ui.elev(sheet, 3);
        int ph = Ui.dp(a, 16);
        sheet.setPadding(ph, Ui.dp(a, 10), ph, Ui.dp(a, 16));
        sheet.setLayoutParams(new LinearLayout.LayoutParams(-1, -2));

        android.graphics.drawable.GradientDrawable hg =
                new android.graphics.drawable.GradientDrawable();
        hg.setColor(Theme.winHandle(a));
        hg.setCornerRadius(Ui.dp(a, 2));
        View handle = new View(a);
        handle.setBackground(hg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Ui.dp(a, 12);
        sheet.addView(handle, hlp);

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        sheet.addView(head, new LinearLayout.LayoutParams(-1, -2));

        TextView t = new TextView(a);
        t.setText(title);
        t.setTextSize(17f);
        t.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1B1630);
        t.getPaint().setFakeBoldText(true);
        t.setLetterSpacing(-0.02f);
        t.setSingleLine(true);
        head.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView x = new TextView(a);
        x.setText("✕");
        x.setTextSize(13f);
        x.setGravity(Gravity.CENTER);
        x.setSingleLine(true);
        x.setIncludeFontPadding(false);
        x.getPaint().setFakeBoldText(true);
        x.setTextColor(dark ? 0xFFB4ABBF : 0xFF6E6590);
        x.setBackground(flat(a, 99f, Theme.winField(a), 0, 0));
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        head.addView(x, new LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28)));

        if (!TextUtils.isEmpty(sub)) {
            TextView s2 = new TextView(a);
            s2.setText(sub);
            s2.setTextSize(12f);
            s2.setTextColor(dark ? 0xFF9A93AC : 0xFF7D7594);
            s2.setLineSpacing(Ui.dp(a, 2), 1.4f);
            s2.setPadding(0, Ui.dp(a, 6), 0, Ui.dp(a, 12));
            sheet.addView(s2, new LinearLayout.LayoutParams(-1, -2));
        } else {
            View gap = new View(a);
            gap.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(a, 10)));
            sheet.addView(gap);
        }
        return sheet;
    }

    /** 一行动作卡：36dp 圆角图标块 + 名称 + 副行 + ›。tone：0 紫 / 1 蓝 / 2 红。 */
    static LinearLayout row(Activity a, String icon, String name, String desc, int tone,
                            boolean danger, View.OnClickListener l) {
        boolean dark = Ui.isDark(a);
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setBackground(flat(a, 14f,
                danger ? (dark ? 0xFF2A1D22 : 0xFFFFF8F9) : (dark ? 0xFF23272F : 0xFFFAF9FF),
                Math.max(1, Ui.dp(a, 1)),
                danger ? (dark ? 0x33E03E52 : 0xFFFFE0E5) : (dark ? 0x22FFFFFF : 0xFFECE7FC)));
        row.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = Ui.dp(a, 8);
        row.setLayoutParams(rlp);
        Anim.press(row, 0.985f);

        int ibg;
        int ic;
        if (tone == 1) {
            ibg = dark ? 0xFF1B2A3D : 0xFFE7F2FF;
            ic = dark ? 0xFF7FB8FF : 0xFF256CD6;
        } else if (tone == 2) {
            ibg = dark ? 0xFF3A2229 : 0xFFFFECEE;
            ic = dark ? 0xFFFF8A98 : 0xFFE03E52;
        } else {
            ibg = Ui.withAlpha(Theme.accent(a), dark ? 0x33 : 0x1F);
            ic = dark ? Theme.mix(Theme.accent(a), 0xFFFFFFFF, 0.35f) : Theme.accentDeep(a);
        }
        TextView ic1 = new TextView(a);
        ic1.setText(icon);
        ic1.setTextSize(16f);
        ic1.setGravity(Gravity.CENTER);
        ic1.setIncludeFontPadding(false);
        ic1.getPaint().setFakeBoldText(true);
        ic1.setTextColor(ic);
        ic1.setBackground(flat(a, 11f, ibg, 0, 0));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 36));
        ilp.rightMargin = Ui.dp(a, 12);
        row.addView(ic1, ilp);

        LinearLayout tx = new LinearLayout(a);
        tx.setOrientation(LinearLayout.VERTICAL);
        row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView nm = new TextView(a);
        nm.setText(name);
        nm.setTextSize(14.5f);
        nm.setSingleLine(true);
        nm.getPaint().setFakeBoldText(true);
        nm.setTextColor(danger ? (dark ? 0xFFFF8A98 : 0xFFD63349)
                : (dark ? 0xFFEDEAF6 : 0xFF1B1630));
        tx.addView(nm, new LinearLayout.LayoutParams(-1, -2));

        TextView ds = new TextView(a);
        ds.setText(desc);
        ds.setTextSize(11.5f);
        ds.setTextColor(dark ? 0xFF9A93AC : 0xFF7E7694);
        ds.setSingleLine(true);
        ds.setEllipsize(TextUtils.TruncateAt.END);
        ds.setPadding(0, Ui.dp(a, 2), 0, 0);
        tx.addView(ds, new LinearLayout.LayoutParams(-1, -2));

        TextView ch = new TextView(a);
        ch.setText("›");
        ch.setTextSize(16f);
        ch.setGravity(Gravity.CENTER);
        ch.setIncludeFontPadding(false);
        ch.getPaint().setFakeBoldText(true);
        ch.setTextColor(dark ? 0xFF6E6590 : 0xFFA79EC2);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = Ui.dp(a, 8);
        row.addView(ch, clp);

        row.setOnClickListener(l);
        return row;
    }

    /** 底部按钮：primary = 渐变实心，否则浅底描边。高度 44dp。 */
    static TextView pill(Activity a, String text, boolean primary, View.OnClickListener l) {
        boolean dark = Ui.isDark(a);
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextSize(primary ? 14.5f : 14f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        b.getPaint().setFakeBoldText(true);
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.setBackground(Ui.gradient(a, 14f, Theme.accentFrom(a), Theme.accentTo(a)));
            Ui.elev(b, 2);
        } else {
            b.setTextColor(dark ? Theme.mix(0xFFB4ABBF, Theme.accent(a), 0.25f)
                    : Theme.mix(0xFF5F577C, Theme.accent(a), 0.25f));
            b.setBackground(flat(a, 14f, Theme.winField(a),
                    Math.max(1, Ui.dp(a, 1)), Theme.winFieldLine(a)));
        }
        b.setOnClickListener(l);
        return b;
    }

    /** 挂到贴底透明窗上：左右 12dp、底 14dp 留白在这一层给；先摘父，杜绝 child already has a parent。 */
    static void show(Activity a, final Dialog d, View content) {
        LinearLayout host = new LinearLayout(d.getContext());
        host.setOrientation(LinearLayout.VERTICAL);
        host.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), Ui.dp(a, 14));
        if (content.getParent() instanceof ViewGroup) {
            ((ViewGroup) content.getParent()).removeView(content);
        }
        host.addView(content, new LinearLayout.LayoutParams(-1, -2));
        d.setContentView(host);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(-1, -2);
            d.getWindow().setGravity(Gravity.BOTTOM);
        }
        Ui.showSafe(d);
    }
}
