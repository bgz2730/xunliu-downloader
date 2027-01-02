package com.xunliu.downloader;

import android.app.Activity;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.30.437：消息页右上角「⋯」弹出的操作弹窗，照「消息操作弹窗预览」稿重做。
 *
 * 居中 304dp 白卡 24dp 圆角（padding 12/16/16），顶上一根 34×4 浅灰把手；
 * 标题栏：30dp 浅蓝图标框（对话气泡）+「消息 / 快捷管理操作」+ 右侧 28dp 圆形 ✕；
 * 两行动作卡（15dp 圆角 #F8FAFC 底 + #EAF0F8 描边、34dp 色块图标、标题 14sp 粗体 + 11sp 副行 + ›）：
 * 「全部标为已读」蓝 / 「清空消息列表」红（#BE123C 字 / #FFF1F2 底）；
 * 底部整宽 40dp 圆角 13 的「关闭」（#F1F5F9 #475569）。
 * 窗口自己管（locked=true）：居中、压暗 0.44，不开实时背景模糊（HyperOS 上会拖慢弹出/收起）。
 */
final class MsgAdminSheet {

    private MsgAdminSheet() {
    }

    /**
     * @param unread    当前未读条数（保留参数：老调用方传着，设计稿副行是固定文案）
     * @param total     当前总条数
     * @param onReadAll 全部标为已读
     * @param onClear   清空消息
     */
    static void show(final Activity a, final int unread, final int total,
                     final Runnable onReadAll, final Runnable onClear) {
        if (a == null || a.isFinishing()) return;
        final boolean dark = Ui.isDark(a);
        final SheetDialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.locked = true;                    // 壳不接管：自己定居中/宽度/圆角
        d.setCanceledOnTouchOutside(true);

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        int px = Ui.dp(a, 16);
        card.setPadding(px, Ui.dp(a, 12), px, Ui.dp(a, 16));
        // 2.30.469：大圆角窗口卡面跟主题配色走
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Theme.winTop(a), Theme.winBottom(a)});
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(a, 24));
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), Theme.winStroke(a));
        card.setBackground(bg);
        card.setClipToOutline(true);
        Ui.elev(card, 8);

        // ---- 顶部小横条：34×4 #DBE4F0 ----
        View handle = new View(a);
        GradientDrawable hb = new GradientDrawable();
        hb.setShape(GradientDrawable.RECTANGLE);
        hb.setCornerRadius(Ui.dp(a, 99));
        hb.setColor(Theme.winHandle(a));
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(a, 34), Ui.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Ui.dp(a, 10);
        card.addView(handle, hlp);

        // ---- 标题栏：图标框 + 消息/快捷管理操作 + 圆形 ✕ ----
        LinearLayout header = new LinearLayout(a);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hdLp = new LinearLayout.LayoutParams(-1, -2);
        hdLp.bottomMargin = Ui.dp(a, 12);
        card.addView(header, hdLp);

        android.widget.FrameLayout tIcon = new android.widget.FrameLayout(a);
        GradientDrawable tbg = new GradientDrawable();
        tbg.setShape(GradientDrawable.RECTANGLE);
        tbg.setCornerRadius(Ui.dp(a, 10));
        tbg.setColor(dark ? 0xFF1E3252 : 0xFFEAF2FF);
        tIcon.setBackground(tbg);
        header.addView(tIcon, new LinearLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30)));

        Glyph tGlyph = new Glyph(a, Glyph.CHAT, dark ? 0xFF93C5FD : 0xFF2563EB);
        android.widget.FrameLayout.LayoutParams tgLp =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 16), Ui.dp(a, 16));
        tgLp.gravity = Gravity.CENTER;
        tIcon.addView(tGlyph, tgLp);

        LinearLayout tBox = new LinearLayout(a);
        tBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = Ui.dp(a, 9);
        header.addView(tBox, tlp);

        TextView title = new TextView(a);
        title.setText("消息");
        title.setTextSize(16f);
        title.setIncludeFontPadding(false);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        tBox.addView(title);

        TextView subtitle = new TextView(a);
        subtitle.setText("快捷管理操作");
        subtitle.setTextSize(11f);
        subtitle.setIncludeFontPadding(false);
        subtitle.setTextColor(dark ? 0xFF8C99AA : 0xFF94A3B8);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
        slp.topMargin = Ui.dp(a, 2);
        tBox.addView(subtitle, slp);

        TextView x = new TextView(a);
        x.setText("✕");
        x.setTextSize(13f);
        x.setGravity(Gravity.CENTER);
        x.setIncludeFontPadding(false);
        x.getPaint().setFakeBoldText(true);
        x.setTextColor(dark ? 0xFFA8B3C4 : 0xFF64748B);
        GradientDrawable xb = new GradientDrawable();
        xb.setShape(GradientDrawable.OVAL);
        xb.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
        x.setBackground(xb);
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        header.addView(x, new LinearLayout.LayoutParams(Ui.dp(a, 28), Ui.dp(a, 28)));

        // ---- 两行动作卡，间距 8dp ----
        // 全部标为已读（蓝）
        card.addView(actionRow(a, dark, Glyph.CHECK, false,
                "全部标为已读", "清除所有未读红点提示",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        if (onReadAll != null) onReadAll.run();
                    }
                }));

        // 清空消息列表（红 / danger）
        LinearLayout.LayoutParams gap = new LinearLayout.LayoutParams(-1, -2);
        gap.topMargin = Ui.dp(a, 8);
        card.addView(actionRow(a, dark, Glyph.TRASH, true,
                "清空消息列表", "删除后不可恢复，请谨慎操作",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        if (onClear != null) onClear.run();
                    }
                }), gap);

        // ---- 底部整宽「关闭」40dp 圆角 13 ----
        TextView close = new TextView(a);
        close.setText("关闭");
        close.setTextSize(14f);
        close.setGravity(Gravity.CENTER);
        close.setIncludeFontPadding(false);
        close.getPaint().setFakeBoldText(true);
        close.setTextColor(dark ? 0xFFA8B3C4 : 0xFF475569);
        GradientDrawable cbg = new GradientDrawable();
        cbg.setShape(GradientDrawable.RECTANGLE);
        cbg.setCornerRadius(Ui.dp(a, 13));
        cbg.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
        close.setBackground(cbg);
        Anim.press(close, 0.98f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, Ui.dp(a, 40));
        clp.topMargin = Ui.dp(a, 12);
        card.addView(close, clp);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        // 入场轻弹：0.94 → 1，160ms
        card.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(160)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                .start();

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.44f;
            lp.gravity = Gravity.CENTER;
            lp.width = Math.min(Ui.dp(a, 304),
                    a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 28));
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        Ui.showSafe(d);
    }

    /** 一行动作卡：15dp 圆角 #F8FAFC 底 + 1dp #EAF0F8 描边，34dp 色块图标 + 标题/副行 + ›。 */
    private static View actionRow(Activity a, boolean dark, int glyph, boolean danger,
                                  String name, String desc, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable bg = new GradientDrawable();
        bg.setShape(GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(a, 15));
        bg.setColor(dark ? (danger ? 0xFF2A1D22 : 0xFF20252E) : (danger ? 0xFFFFFFFF : 0xFFF8FAFC));
        bg.setStroke(Math.max(1, Ui.dp(a, 1)),
                dark ? (danger ? 0x33FB7185 : 0x1FFFFFFF) : (danger ? 0xFFFFF1F2 : 0xFFEAF0F8));
        row.setBackground(bg);
        row.setPadding(Ui.dp(a, 12), Ui.dp(a, 11), Ui.dp(a, 12), Ui.dp(a, 11));
        Anim.press(row, 0.98f);

        android.widget.FrameLayout icBox = new android.widget.FrameLayout(a);
        GradientDrawable ib = new GradientDrawable();
        ib.setShape(GradientDrawable.RECTANGLE);
        ib.setCornerRadius(Ui.dp(a, 11));
        ib.setColor(dark
                ? (danger ? 0xFF3A2028 : 0xFF1E3252)
                : (danger ? 0xFFFFF1F2 : 0xFFE8F1FF));
        icBox.setBackground(ib);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(a, 34), Ui.dp(a, 34));
        ilp.rightMargin = Ui.dp(a, 11);
        row.addView(icBox, ilp);

        Glyph g = new Glyph(a, glyph, dark
                ? (danger ? 0xFFFB7185 : 0xFF93C5FD)
                : (danger ? 0xFFE11D48 : 0xFF2563EB));
        android.widget.FrameLayout.LayoutParams glp =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(a, 17), Ui.dp(a, 17));
        glp.gravity = Gravity.CENTER;
        icBox.addView(g, glp);

        LinearLayout box = new LinearLayout(a);
        box.setOrientation(LinearLayout.VERTICAL);
        row.addView(box, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView nm = new TextView(a);
        nm.setText(name);
        nm.setTextSize(14f);
        nm.setIncludeFontPadding(false);
        nm.getPaint().setFakeBoldText(true);
        nm.setTextColor(dark
                ? (danger ? 0xFFFDA4AF : 0xFFF1F5F9)
                : (danger ? 0xFFBE123C : 0xFF1E293B));
        box.addView(nm);

        TextView ds = new TextView(a);
        ds.setText(desc);
        ds.setTextSize(11f);
        ds.setIncludeFontPadding(false);
        ds.setTextColor(dark
                ? (danger ? 0xFFB77B87 : 0xFF8C99AA)
                : (danger ? 0xFFFB7185 : 0xFF94A3B8));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
        dlp.topMargin = Ui.dp(a, 2);
        box.addView(ds, dlp);

        TextView chev = new TextView(a);
        chev.setText("›");
        chev.setTextSize(16f);
        chev.setIncludeFontPadding(false);
        chev.getPaint().setFakeBoldText(true);
        chev.setTextColor(dark ? 0xFF4B5563 : 0xFFCBD5E1);
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(-2, -2);
        chlp.leftMargin = Ui.dp(a, 6);
        row.addView(chev, chlp);

        row.setOnClickListener(click);
        return row;
    }

    /**
     * 24 单位视口描边图标（对应稿里的内联 SVG，stroke 2、圆头圆角）：
     * CHAT = 对话气泡；CHECK = 双勾；TRASH = 垃圾桶。
     */
    static final class Glyph extends View {
        static final int CHAT = 1;
        static final int CHECK = 2;
        static final int TRASH = 3;

        private final int kind;
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();

        Glyph(Activity a, int kind, int color) {
            super(a);
            this.kind = kind;
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeCap(Paint.Cap.ROUND);
            p.setStrokeJoin(Paint.Join.ROUND);
            p.setColor(color);
        }

        @Override
        protected void onDraw(Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float s = Math.min(w, h) / 24f;
            p.setStrokeWidth(2f * s);
            cv.save();
            cv.scale(s, s);
            path.reset();
            if (kind == CHAT) {
                // M21 15a2 2 0 0 1-2 2H7l-4 4V5a2 2 0 0 1 2-2h14a2 2 0 0 1 2 2z
                path.moveTo(21f, 15f);
                path.lineTo(19f, 17f);
                path.lineTo(7f, 17f);
                path.lineTo(3f, 21f);
                path.lineTo(3f, 5f);
                path.quadTo(3f, 3f, 5f, 3f);
                path.lineTo(19f, 3f);
                path.quadTo(21f, 3f, 21f, 5f);
                path.close();
                cv.drawPath(path, p);
            } else if (kind == CHECK) {
                // M18 6 7 17l-5-5  +  m22 10-7.5 7.5L13 16
                path.moveTo(18f, 6f);
                path.lineTo(7f, 17f);
                path.lineTo(2f, 12f);
                cv.drawPath(path, p);
                path.reset();
                path.moveTo(22f, 10f);
                path.lineTo(14.5f, 17.5f);
                path.lineTo(13f, 16f);
                cv.drawPath(path, p);
            } else if (kind == TRASH) {
                // M3 6h18 / M8 6V4h8v2 / M19 6l-1 14H6L5 6 / M10 11v6 / M14 11v6
                path.moveTo(3f, 6f);
                path.lineTo(21f, 6f);
                cv.drawPath(path, p);
                path.reset();
                path.moveTo(8f, 6f);
                path.lineTo(8f, 4f);
                path.lineTo(16f, 4f);
                path.lineTo(16f, 6f);
                cv.drawPath(path, p);
                path.reset();
                path.moveTo(19f, 6f);
                path.lineTo(18f, 20f);
                path.lineTo(6f, 20f);
                path.lineTo(5f, 6f);
                cv.drawPath(path, p);
                path.reset();
                path.moveTo(10f, 11f);
                path.lineTo(10f, 17f);
                cv.drawPath(path, p);
                path.reset();
                path.moveTo(14f, 11f);
                path.lineTo(14f, 17f);
                cv.drawPath(path, p);
            }
            cv.restore();
        }
    }
}
