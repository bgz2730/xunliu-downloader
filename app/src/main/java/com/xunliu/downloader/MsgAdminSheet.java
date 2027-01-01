package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.30.220：照稿做的「消息管理」底部弹层。
 *
 * 以前「已读 / 清空」是页头里两枚小字，挤在「检查」旁边，点错就清空。
 * 现在页头只留「检查」+「⋯」，两枚操作收进这里，各带一句说清楚后果的副行，
 * 清空那一行用红底红字单独标出来。
 */
final class MsgAdminSheet {

    private MsgAdminSheet() {
    }

    /**
     * @param unread    当前未读条数（副行里要写清楚清掉几条）
     * @param total     当前总条数
     * @param onReadAll 全部标为已读
     * @param onClear   清空消息
     */
    static void show(final Activity a, final int unread, final int total,
                     final Runnable onReadAll, final Runnable onClear) {
        if (a == null || a.isFinishing()) return;
        final Dialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        // 2.30.339：卡皮、圆角、宽高、把手全部交给 SheetDialog 的壳（Sheet.shell）——
        // 这里原先自己画一套 32dp 圆角白卡 + 自绘把手 + 自算窗口宽高（12dp 边、贴底 y=14），
        // 结果被壳盖掉不说，自绘的那根把手还会被当成小卡上的多余把手留一帧。
        card.setPadding(Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 16), Ui.dp(a, 16));

        // 标题行
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(head, new LinearLayout.LayoutParams(-1, -2));

        TextView title = new TextView(a);
        title.setText("消息管理");
        title.setTextSize(17f);
        title.setTextColor(0xFF1B1630);
        title.setIncludeFontPadding(false);
        title.getPaint().setFakeBoldText(true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView x = new TextView(a);
        x.setText("✕");
        x.setTextSize(13f);
        x.setGravity(Gravity.CENTER);
        x.setIncludeFontPadding(false);
        x.setTextColor(0xFF6E6590);
        GradientDrawable xb = new GradientDrawable();
        xb.setShape(GradientDrawable.OVAL);
        xb.setColor(0xFFF4F1FF);
        x.setBackground(xb);
        head.addView(x, new LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28)));
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        // 2.30.225：照稿补一行副行「共 N 条消息 · 本地记录管理」
        TextView sub = new TextView(a);
        sub.setText("共 " + total + " 条消息 · 本地记录管理");
        sub.setTextSize(11.5f);
        sub.setIncludeFontPadding(false);
        sub.setTextColor(0xFF817996);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.dp(a, 2);
        slp.bottomMargin = Ui.dp(a, 12);
        card.addView(sub, slp);

        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, Ui.dp(a, 10));
        card.addView(new View(a), gap);

        // 全部标为已读
        card.addView(actionRow(a, "✓", false, "全部标为已读",
                unread > 0 ? "清除 " + unread + " 条未读提示，消息记录都留着" : "现在没有未读，消息记录都留着",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        if (onReadAll != null) onReadAll.run();
                    }
                }, false));

        // 清空（危险）
        card.addView(actionRow(a, "🗑", true, "清空消息",
                total > 0 ? "删掉这 " + total + " 条记录，关注列表和已装记录不受影响" : "现在本来就没有消息",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        if (onClear != null) onClear.run();
                    }
                }, false));

        // 取消
        TextView cancel = new TextView(a);
        cancel.setText("取消");
        cancel.setTextSize(14f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setIncludeFontPadding(false);
        cancel.getPaint().setFakeBoldText(true);
        cancel.setTextColor(0xFF5D5578);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setShape(GradientDrawable.RECTANGLE);
        cbg.setCornerRadius(Ui.dp(a, 14));
        cbg.setColor(0xFFF6F4FC);
        cbg.setStroke(Math.max(1, Ui.dp(a, 1)), 0xFFE6E0F7);
        cancel.setBackground(cbg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, Ui.dp(a, 44));
        clp.topMargin = Ui.dp(a, 4);
        card.addView(cancel, clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        d.setContentView(card);
        Ui.showSafe(d);
    }

    /** 一行动作：38dp 色块图标 + 名称/副行。danger 时底与字走红。 */
    private static View actionRow(Activity a, String icon, boolean danger, String name, String desc,
                                  View.OnClickListener click, boolean unused) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(a, 16));
        bg.setColor(danger ? 0xFFFFF8F9 : 0xFFFAF9FF);
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), danger ? 0xFFFFE0E5 : 0xFFECE7FC);
        row.setBackground(bg);
        row.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 8);
        row.setLayoutParams(lp);
        Anim.press(row, 0.99f);

        TextView ic = new TextView(a);
        ic.setText(icon);
        ic.setTextSize(17f);
        ic.setGravity(Gravity.CENTER);
        ic.setIncludeFontPadding(false);
        ic.setTextColor(danger ? 0xFFE03E52 : 0xFF6C4DFF);
        GradientDrawable ib = new GradientDrawable();
        ib.setShape(GradientDrawable.RECTANGLE);
        ib.setCornerRadius(Ui.dp(a, 11));
        ib.setColor(danger ? 0xFFFFECEE : 0xFFEFEAFF);
        ic.setBackground(ib);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 36));
        ilp.rightMargin = Ui.dp(a, 12);
        row.addView(ic, ilp);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(box);

        TextView nm = new TextView(a);
        nm.setText(name);
        nm.setTextSize(14.5f);
        nm.setIncludeFontPadding(false);
        nm.getPaint().setFakeBoldText(true);
        nm.setTextColor(danger ? 0xFFD63349 : 0xFF1B1630);
        box.addView(nm);

        TextView ds = new TextView(a);
        ds.setText(desc);
        ds.setTextSize(11.5f);
        ds.setTextColor(0xFF7E7694);
        ds.setLineSpacing(Ui.dp(a, 2), 1.1f);
        ds.setPadding(0, Ui.dp(a, 2), 0, 0);
        box.addView(ds);

        // 2.30.225：照稿在行尾挂一枚 ›，说明这一行点进去还有动作
        TextView chev = new TextView(a);
        chev.setText("›");
        chev.setTextSize(16f);
        chev.setIncludeFontPadding(false);
        chev.setTextColor(0xFFA79EC2);
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(-2, -2);
        chlp.leftMargin = Ui.dp(a, 6);
        row.addView(chev, chlp);

        row.setOnClickListener(click);
        return row;
    }
}
