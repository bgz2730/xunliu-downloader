package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import java.util.Locale;

/**
 * 2.30.224：热门仓库的筛选抽屉（照稿屏 3 重做）。
 *
 * <p>原来三枚胶囊各自弹一个系统单选列表（{@code MainActivity.pick}），
 * 选个语言要开一个满屏白框、滚 15 行。稿把三件事收进同一块底部面板：
 * 时间 / 交流语言用三列宫格，编程语言用竖列表，行尾挂等宽 slug，选完一次应用。
 * 数据与口径完全沿用原来那三组（{@code trendSince / trendLang / trendSpoken}）。
 */
final class FilterSheet {

    static final String[] SINCE = {"今天", "本周", "本月"};
    static final String[] SINCE_SLUG = {"daily", "weekly", "monthly"};
    static final String[] SPOKEN = {"全部", "中文", "English", "日本語", "한국어"};
    static final String[] SPOKEN_SLUG = {"", "zh", "en", "ja", "ko"};
    static final String[] LANGS = {"全部", "Java", "Kotlin", "Python", "TypeScript",
            "JavaScript", "C", "C++", "C#", "Go", "Rust", "Swift", "Dart", "PHP", "Ruby"};

    private FilterSheet() {
    }

    interface Callback {
        /**
         * @param since   daily / weekly / monthly
         * @param lang    语言 slug（空 = 全部）
         * @param spoken  交流语言 slug（空 = 全部）
         */
        void onApply(String since, String lang, String spoken);
    }

    static void show(final Activity a, final String since, final String lang, final String spoken,
                     final Callback cb) {
        if (a == null || a.isFinishing()) return;
        final boolean dark = Ui.isDark(a);
        final int inkMain = dark ? 0xFFF2EFFA : 0xFF1B1630;
        final int inkSub = dark ? 0xFF9A93AE : 0xFF817996;
        final int cardBg = dark ? 0xFF221E30 : 0xFFFAF9FF;
        final int cardBgOn = dark ? 0xFF2C2444 : 0xFFEFEAFF;
        final int lineOff = dark ? 0xFF322C46 : 0xFFEAE4FA;
        final int lineOn = dark ? 0xFF7C5CFF : 0xFF7C5CFF;
        final int accent = 0xFF6C4DFF;

        // 当前值先落进可选状态，点「应用」才回给首页
        final String[] cur = {
                since == null || since.isEmpty() ? SINCE_SLUG[1] : since,
                lang == null ? "" : lang,
                spoken == null ? "" : spoken
        };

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

        // 标题行
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams headLp = new LinearLayout.LayoutParams(-1, -2);
        headLp.bottomMargin = Ui.dp(a, 10);
        card.addView(head, headLp);

        TextView title = new TextView(a);
        title.setText("筛选");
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

        // ---- 时间范围：3 列宫格
        card.addView(section(a, "时间范围", inkMain, inkSub));
        LinearLayout sinceRow = grid(a);
        for (int i = 0; i < SINCE.length; i++) {
            final String slug = SINCE_SLUG[i];
            final TextView chip = chipCell(a, dark, SINCE[i], slug.equals(cur[0]),
                    cardBg, cardBgOn, lineOff, lineOn, accent);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    cur[0] = slug;
                    refresh(a, (LinearLayout) v.getParent(), 0, cur[0], dark,
                            cardBg, cardBgOn, lineOff, lineOn, accent);
                }
            });
            sinceRow.addView(chip, cellLp(a, i, SINCE.length));
        }
        card.addView(sinceRow);

        // ---- 交流语言：3 列宫格（5 枚 → 两行）
        card.addView(section(a, "交流语言", inkMain, inkSub));
        LinearLayout sp1 = grid(a);
        LinearLayout sp2 = grid(a);
        for (int i = 0; i < SPOKEN.length; i++) {
            final String slug = SPOKEN_SLUG[i];
            final TextView chip = chipCell(a, dark, SPOKEN[i], slug.equals(cur[2]),
                    cardBg, cardBgOn, lineOff, lineOn, accent);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    cur[2] = slug;
                    LinearLayout host = (LinearLayout) v.getParent();
                    refreshSpoken(a, sp1, sp2, cur[2], dark, cardBg, cardBgOn,
                            lineOff, lineOn, accent, accent);
                }
            });
            (i < 3 ? sp1 : sp2).addView(chip, cellLp(a, i < 3 ? i : i - 3, 3));
        }
        card.addView(sp1);
        card.addView(sp2);

        // ---- 编程语言：竖列表，行尾等宽 slug
        card.addView(section(a, "编程语言", inkMain, inkSub));
        LinearLayout list = new LinearLayout(a);
        list.setOrientation(LinearLayout.VERTICAL);
        for (int i = 0; i < LANGS.length; i++) {
            final String slug = MainActivity.langSlug0(LANGS[i]);
            final boolean on = slug.equals(cur[1]);
            final LinearLayout row = langRow(a, dark, LANGS[i], slug, on,
                    cardBg, cardBgOn, lineOff, lineOn, accent, inkMain, inkSub);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    cur[1] = slug;
                    LinearLayout host = list;
                    for (int k = 0; k < host.getChildCount(); k++) {
                        View c = host.getChildAt(k);
                        if (!(c instanceof LinearLayout)) continue;
                        LinearLayout r = (LinearLayout) c;
                        TextView nm = (TextView) r.getChildAt(0);
                        TextView cd = (TextView) r.getChildAt(1);
                        boolean sel = MainActivity.langSlug0(String.valueOf(nm.getText()))
                                .equals(cur[1]);
                        paintLang(a, r, nm, cd, dark, sel, cardBg, cardBgOn,
                                lineOff, lineOn, accent, inkMain, inkSub);
                    }
                }
            });
            list.addView(row);
        }
        ScrollView sv = new ScrollView(a);
        sv.setVerticalScrollBarEnabled(false);
        sv.addView(list);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, Ui.dp(a, 236));
        card.addView(sv, slp);

        // ---- 底部两钮：重置 / 应用
        LinearLayout btns = new LinearLayout(a);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, Ui.dp(a, 44));
        blp.topMargin = Ui.dp(a, 12);
        card.addView(btns, blp);

        TextView reset = new TextView(a);
        reset.setText("重置");
        reset.setTextSize(14f);
        reset.setGravity(Gravity.CENTER);
        reset.setIncludeFontPadding(false);
        reset.setTextColor(dark ? 0xFFC9C2DC : 0xFF5D5578);
        android.graphics.drawable.GradientDrawable rb = new android.graphics.drawable.GradientDrawable();
        rb.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        rb.setCornerRadius(Ui.dp(a, 14));
        rb.setColor(dark ? 0xFF221E30 : 0xFFF6F4FC);
        rb.setStroke(Math.max(1, Ui.dp(a, 1)), dark ? 0xFF322C46 : 0xFFE6E0F7);
        reset.setBackground(rb);
        reset.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(0, -1, 1f);
        rlp.rightMargin = Ui.dp(a, 8);
        btns.addView(reset, rlp);
        Anim.press(reset, 0.98f);
        reset.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                if (cb != null) cb.onApply(SINCE_SLUG[1], "", "");
            }
        });

        TextView apply = new TextView(a);
        apply.setText("应用筛选");
        apply.setTextSize(14.5f);
        apply.setGravity(Gravity.CENTER);
        apply.setIncludeFontPadding(false);
        apply.setTextColor(0xFFFFFFFF);
        apply.getPaint().setFakeBoldText(true);
        apply.setBackground(Ui.gradient(a, 14f, Theme.accentFrom(a), Theme.accentTo(a)));
        btns.addView(apply, new LinearLayout.LayoutParams(0, -1, 1f));
        Anim.press(apply, 0.98f);
        apply.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                if (cb != null) cb.onApply(cur[0], cur[1], cur[2]);
            }
        });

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
            lp.y = Ui.dp(a, 24);
            w.setAttributes(lp);
            w.setWindowAnimations(R.style.SheetAnim);
        }
        d.setCanceledOnTouchOutside(true);
        Ui.showSafe(d);
    }

    // ---------------- 小件 ----------------

    private static View section(Activity a, String text, int inkMain, int inkSub) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setIncludeFontPadding(false);
        t.setTextColor(inkSub);
        t.getPaint().setFakeBoldText(true);
        t.setLetterSpacing(0.08f);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Ui.dp(a, 8);
        lp.bottomMargin = Ui.dp(a, 6);
        t.setLayoutParams(lp);
        return t;
    }

    private static LinearLayout grid(Activity a) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 2);
        r.setLayoutParams(lp);
        return r;
    }

    private static LinearLayout.LayoutParams cellLp(Activity a, int index, int count) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(a, 40), 1f);
        lp.rightMargin = Ui.dp(a, index == count - 1 ? 0 : 8);
        return lp;
    }

    private static TextView chipCell(Activity a, boolean dark, String text, boolean on,
                                     int off, int onBg, int lineOff, int lineOn, int accent) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(13f);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setSingleLine(true);
        t.getPaint().setFakeBoldText(true);
        paintChip(t, dark, on, off, onBg, lineOff, lineOn, accent);
        return t;
    }

    private static void paintChip(TextView t, boolean dark, boolean on,
                                  int off, int onBg, int lineOff, int lineOn, int accent) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(t.getContext(), 12));
        g.setColor(on ? onBg : off);
        g.setStroke(Math.max(1, Ui.dp(t.getContext(), 1)), on ? lineOn : lineOff);
        t.setBackground(g);
        t.setTextColor(on ? (dark ? 0xFFBFAEFF : accent) : (dark ? 0xFFCBC4DE : 0xFF4D4568));
    }

    private static void refresh(Activity a, LinearLayout row, int idx, String cur,
                                boolean dark, int off, int onBg, int lineOff, int lineOn,
                                int accent) {
        if (row == null) return;
        for (int k = 0; k < row.getChildCount(); k++) {
            View c = row.getChildAt(k);
            if (!(c instanceof TextView)) continue;
            String text = String.valueOf(((TextView) c).getText());
            int at = -1;
            for (int i = 0; i < SINCE.length; i++) if (SINCE[i].equals(text)) at = i;
            boolean on = at >= 0 && SINCE_SLUG[at].equals(cur);
            paintChip((TextView) c, dark, on, off, onBg, lineOff, lineOn, accent);
        }
    }

    private static void refreshSpoken(Activity a, LinearLayout r1, LinearLayout r2, String cur,
                                      boolean dark, int off, int onBg, int lineOff, int lineOn,
                                      int accent, int unusedAccent) {
        for (LinearLayout row : new LinearLayout[]{r1, r2}) {
            if (row == null) continue;
            for (int k = 0; k < row.getChildCount(); k++) {
                View c = row.getChildAt(k);
                if (!(c instanceof TextView)) continue;
                String text = String.valueOf(((TextView) c).getText());
                int at = -1;
                for (int i = 0; i < SPOKEN.length; i++) if (SPOKEN[i].equals(text)) at = i;
                boolean on = at >= 0 && SPOKEN_SLUG[at].equals(cur);
                paintChip((TextView) c, dark, on, off, onBg, lineOff, lineOn, accent);
            }
        }
    }

    private static LinearLayout langRow(Activity a, boolean dark, String name, String code,
                                       boolean on, int off, int onBg, int lineOff, int lineOn,
                                       int accent, int inkMain, int inkSub) {
        LinearLayout row = new LinearLayout(a);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(a, 6);
        row.setLayoutParams(lp);
        Anim.press(row, 0.99f);

        TextView nm = new TextView(a);
        nm.setText(name);
        nm.setTextSize(13.5f);
        nm.setIncludeFontPadding(false);
        nm.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
        row.addView(nm, nlp);

        TextView cd = new TextView(a);
        cd.setText(code);
        cd.setTextSize(12f);
        cd.setIncludeFontPadding(false);
        cd.setTypeface(android.graphics.Typeface.MONOSPACE);
        row.addView(cd, new LinearLayout.LayoutParams(-2, -2));

        paintLang(a, row, nm, cd, dark, on, off, onBg, lineOff, lineOn, accent, inkMain, inkSub);
        return row;
    }

    private static void paintLang(Activity a, LinearLayout row, TextView nm, TextView cd,
                                  boolean dark, boolean on, int off, int onBg, int lineOff,
                                  int lineOn, int accent, int inkMain, int inkSub) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(a, 12));
        g.setColor(on ? onBg : off);
        g.setStroke(Math.max(1, Ui.dp(a, 1)), on ? lineOn : lineOff);
        row.setBackground(g);
        nm.setTextColor(on ? (dark ? 0xFFBFAEFF : accent) : (dark ? 0xFFE8E3F4 : inkMain));
        cd.setTextColor(on ? (dark ? 0xFF9C8BE0 : 0xFF9A8EC4) : inkSub);
    }
}
