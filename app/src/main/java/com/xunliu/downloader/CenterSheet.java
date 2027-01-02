package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.animation.OvershootInterpolator;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.30.444：全应用统一的「居中大圆角白卡」弹窗外壳。
 *
 * <p>跟切换账号 / 新建仓库 / 文件管理 / 令牌管理同款：
 * 居中 324dp（窄屏 = 屏宽 - 24dp）、24dp 圆角、白→#F9FBFF 渐变底、1dp 白描边、elev 10、
 * padding 12/16/14、顶部 36×4 #DBE3EF 把手 + 16sp 粗体标题 + 11sp #64748B 副行 + 26dp 圆形 ✕；
 * locked=true 自己钉 Gravity.CENTER、压暗 0.42、attach 后 160ms 0.94→1 轻弹；深色同步配。
 * 设置页里所有「点开某选项」弹出来的窗（选择器、输入、确认、列表、长文本、子页）都走这一套。
 */
final class CenterSheet {

    static final int CARD_W_DP = 324;

    private CenterSheet() {
    }

    /** 造一张标准空卡（含把手 + 标题行 + ✕），调用方往返回的 LinearLayout 里继续 addView 内容。 */
    static LinearLayout card(final Activity a, final Dialog d, String title, String sub) {
        boolean dark = Ui.isDark(a);
        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 14));

        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                dark ? new int[]{0xFF1D2229, 0xFF171C24} : new int[]{0xFFFFFFFF, 0xFFF9FBFF});
        bg.setCornerRadius(Ui.dp(a, 24));
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0x26FFFFFF : 0xEBFFFFFF);
        card.setBackground(bg);
        card.setClipToOutline(true);
        Ui.elev(card, 10);

        // 顶部把手 36×4 #DBE3EF
        View handle = new View(a);
        GradientDrawable hb = new GradientDrawable();
        hb.setShape(GradientDrawable.RECTANGLE);
        hb.setCornerRadius(Ui.dp(a, 99));
        hb.setColor(dark ? 0xFF2E3846 : 0xFFDBE3EF);
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(a, 36), Ui.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Ui.dp(a, 12);
        card.addView(handle, hlp);

        if ((title != null && !title.isEmpty()) || (sub != null && !sub.isEmpty())) {
            LinearLayout hr = new LinearLayout(a);
            hr.setOrientation(LinearLayout.HORIZONTAL);
            hr.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(-1, -2);
            hrlp.bottomMargin = Ui.dp(a, 10);
            card.addView(hr, hrlp);

            LinearLayout tb = new LinearLayout(a);
            tb.setOrientation(LinearLayout.VERTICAL);
            hr.addView(tb, new LinearLayout.LayoutParams(0, -2, 1f));

            if (title != null && !title.isEmpty()) {
                TextView tt = new TextView(a);
                tt.setText(title);
                tt.setTextSize(16f);
                tt.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
                tt.getPaint().setFakeBoldText(true);
                tt.setIncludeFontPadding(false);
                tb.addView(tt);
            }
            if (sub != null && !sub.isEmpty()) {
                TextView st = new TextView(a);
                st.setText(sub);
                st.setTextSize(11f);
                st.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
                st.setLineSpacing(Ui.dp(a, 2), 1.08f);
                st.setPadding(0, Ui.dp(a, 4), 0, 0);
                tb.addView(st);
            }

            if (d != null) {
                TextView close = new TextView(a);
                close.setText("✕");
                close.setTextSize(12f);
                close.setGravity(Gravity.CENTER);
                close.setIncludeFontPadding(false);
                close.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
                GradientDrawable cbg = new GradientDrawable();
                cbg.setShape(GradientDrawable.OVAL);
                cbg.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
                close.setBackground(cbg);
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(a, 26), Ui.dp(a, 26));
                clp.leftMargin = Ui.dp(a, 8);
                Anim.press(close, 0.94f);
                close.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                    }
                });
                hr.addView(close, clp);
            }
        }
        return card;
    }

    /** 标准主按钮 40dp 圆角 13 #3B82F6→#2563EB 渐变白字。 */
    static TextView primaryBtn(Activity a, String text) {
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextSize(13.5f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        b.getPaint().setFakeBoldText(true);
        b.setTextColor(Color.WHITE);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{0xFF3B82F6, 0xFF2563EB});
        g.setCornerRadius(Ui.dp(a, 13));
        b.setBackground(g);
        Ui.elev(b, 4);
        Anim.press(b, 0.98f);
        return b;
    }

    /** 标准次按钮 40dp 圆角 13 #F1F5F9/#475569。 */
    static TextView ghostBtn(Activity a, String text) {
        boolean dark = Ui.isDark(a);
        TextView b = new TextView(a);
        b.setText(text);
        b.setTextSize(13.5f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        b.getPaint().setFakeBoldText(true);
        b.setTextColor(dark ? 0xFFA8B3C4 : 0xFF475569);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(a, 13));
        g.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
        b.setBackground(g);
        Anim.press(b, 0.98f);
        return b;
    }

    /** 标准输入框：圆角 12、#F8FAFC/#DBE4F0，聚焦白底 + #3B82F6 2dp 边。 */
    static android.widget.EditText input(final Activity a, String hint, String value, boolean multiline) {
        final boolean dark = Ui.isDark(a);
        final android.widget.EditText e = new android.widget.EditText(a);
        e.setHint(hint == null ? "" : hint);
        e.setText(value == null ? "" : value);
        e.setTextSize(13f);
        e.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        e.setHintTextColor(dark ? 0xFF6E7A8A : 0xFF94A3B8);
        e.setPadding(Ui.dp(a, 12), Ui.dp(a, 9), Ui.dp(a, 12), Ui.dp(a, 9));
        e.setMinHeight(Ui.dp(a, multiline ? 96 : 38));
        e.setBackground(editBg(a, dark, false));
        e.setOnFocusChangeListener(new View.OnFocusChangeListener() {
            @Override
            public void onFocusChange(View v, boolean has) {
                e.setBackground(editBg(a, dark, has));
            }
        });
        if (multiline) {
            e.setInputType(android.text.InputType.TYPE_CLASS_TEXT
                    | android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE);
            e.setMinLines(5);
            e.setGravity(Gravity.TOP | Gravity.START);
        } else {
            e.setSingleLine(true);
        }
        return e;
    }

    private static GradientDrawable editBg(Activity a, boolean dark, boolean focused) {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(a, 12));
        g.setColor(focused ? (dark ? 0xFF1B2027 : 0xFFFFFFFF)
                : (dark ? 0xFF20252E : 0xFFF8FAFC));
        g.setStroke(Math.max(1, Ui.dp(a, focused ? 2 : 1)),
                focused ? 0xFF3B82F6 : (dark ? 0xFF2E3846 : 0xFFDBE4F0));
        return g;
    }

    /** 列表选项行：15dp 圆角 #F8FAFC/#EAF0F8，选中 #EAF3FF + #3B82F6 边。 */
    static LinearLayout optionRow(Activity a, String label, String desc, boolean selected) {
        boolean dark = Ui.isDark(a);
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(a, 15));
        if (selected) {
            g.setColor(dark ? 0xFF1E3252 : 0xFFEAF3FF);
            g.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0xFF3B82F6 : 0xFFBFD8FF);
        } else {
            g.setColor(dark ? 0xFF20252E : 0xFFF8FAFC);
            g.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0xFF2E3846 : 0xFFEAF0F8);
        }
        row.setBackground(g);
        row.setPadding(Ui.dp(a, 12), Ui.dp(a, 11), Ui.dp(a, 12), Ui.dp(a, 11));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = Ui.dp(a, 8);
        row.setLayoutParams(rlp);

        LinearLayout tx = new LinearLayout(a);
        tx.setOrientation(LinearLayout.VERTICAL);
        row.addView(tx, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView nm = new TextView(a);
        nm.setText(label == null ? "" : label);
        nm.setTextSize(13.5f);
        nm.setTextColor(selected ? (dark ? 0xFF93C5FD : 0xFF1D4ED8)
                : (dark ? 0xFFF1F5F9 : 0xFF0F172A));
        nm.getPaint().setFakeBoldText(selected);
        tx.addView(nm);

        if (desc != null && !desc.isEmpty()) {
            TextView ds = new TextView(a);
            ds.setText(desc);
            ds.setTextSize(10.5f);
            ds.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
            ds.setPadding(0, Ui.dp(a, 2), 0, 0);
            tx.addView(ds);
        }

        TextView ch = new TextView(a);
        ch.setText(selected ? "✓" : "›");
        ch.setTextSize(selected ? 14f : 16f);
        ch.setGravity(Gravity.CENTER);
        ch.setIncludeFontPadding(false);
        ch.getPaint().setFakeBoldText(true);
        ch.setTextColor(selected ? (dark ? 0xFF93C5FD : 0xFF2563EB)
                : (dark ? 0xFF6E7A8A : 0xFF94A3B8));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = Ui.dp(a, 8);
        row.addView(ch, clp);
        Anim.press(row, 0.98f);
        return row;
    }

    /** 配置窗口为居中大圆角白卡（必须在 show 之前调用）。fixedHeight>0 时固定高（子页/大列表），否则 WRAP_CONTENT。 */
    static void prepare(final Activity a, final Dialog d, final View card, int fixedHeight) {
        if (d instanceof SheetDialog) ((SheetDialog) d).locked = true;
        d.setCanceledOnTouchOutside(true);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.42f;
            lp.gravity = Gravity.CENTER;
            lp.width = Math.min(Ui.dp(a, CARD_W_DP),
                    a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 24));
            lp.height = fixedHeight > 0 ? fixedHeight : WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        if (card != null) {
            card.addOnAttachStateChangeListener(new View.OnAttachStateChangeListener() {
                boolean done;

                @Override
                public void onViewAttachedToWindow(View v) {
                    if (done) return;
                    done = true;
                    v.setAlpha(0f);
                    v.setScaleX(0.94f);
                    v.setScaleY(0.94f);
                    v.animate().alpha(1f).scaleX(1f).scaleY(1f)
                            .setDuration(160)
                            .setInterpolator(new OvershootInterpolator(1.2f))
                            .start();
                }

                @Override
                public void onViewDetachedFromWindow(View v) {
                }
            });
        }
    }

    /**
     * 2.30.455：把已经搭好内容的弹窗统一改成「居中大圆角白卡」—— 外壳锁死、卡面换成标准 24dp 白渐变 + 白描边 + elev 10，
     * 窗口宽度 324dp、Gravity.CENTER、压暗 0.42。内容视图原样保留，只换皮与定位。
     */
    static void adoptWhite(final Activity a, final Dialog d, final View card, int fixedHeight) {
        if (d instanceof SheetDialog) ((SheetDialog) d).locked = true;
        if (card != null) {
            boolean dark = Ui.isDark(a);
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    dark ? new int[]{0xFF1D2229, 0xFF171C24} : new int[]{0xFFFFFFFF, 0xFFF9FBFF});
            bg.setCornerRadius(Ui.dp(a, 24));
            bg.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0x26FFFFFF : 0xEBFFFFFF);
            card.setBackground(bg);
            card.setClipToOutline(true);
            Ui.elev(card, 10);
        }
        prepare(a, d, card, fixedHeight);
    }

    /** prepare + show（自带 showSafe）。 */
    static void show(Activity a, Dialog d, View card) {
        prepare(a, d, card, 0);
        Ui.showSafe(d);
    }

    /** 内容异步变高/变矮后，把窗口高度再设一次 WRAP_CONTENT 并重排（否则 Dialog 停在第一次 show 的高度会裁掉底部）。 */
    static void reapply(final Activity a, final Dialog d) {
        if (d == null || d.getWindow() == null) return;
        Window w = d.getWindow();
        WindowManager.LayoutParams lp = w.getAttributes();
        lp.gravity = Gravity.CENTER;
        lp.width = Math.min(Ui.dp(a, CARD_W_DP),
                a.getResources().getDisplayMetrics().widthPixels - Ui.dp(a, 24));
        lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
        w.setAttributes(lp);
        w.getDecorView().requestLayout();
    }
}
