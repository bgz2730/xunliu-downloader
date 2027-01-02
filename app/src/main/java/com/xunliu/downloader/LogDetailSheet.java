package com.xunliu.downloader;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import com.xunliu.downloader.log.LogExplain;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/**
 * 日志详情弹层：贴着屏幕底部拉起来的大圆角面板，顶上是页面露出的一条。
 *
 * 里面按稿子分四块：摘要卡（级别 / 类别 / 事件 / 时间 / 页面 / 线程 / traceId）、
 * 帧间隔分布（只有 frame.histogram 这类事件才有）、说明卡、字段明细（每个字段一句中文）。
 * 底下固定「复制本条」+「知道了」。
 *
 * 全部只读本机已经落盘的那一行 JSON，不写盘、不上传。
 */
final class LogDetailSheet {

    private static final int P_INFO = 0xFF5B45D6;
    private static final int P_INFO_BG = 0xFFEDE9FF;
    private static final int P_PERF = 0xFF1D6FD8;
    private static final int P_PERF_BG = 0xFFE7F2FF;
    private static final int P_WARN = 0xFFB96B06;
    private static final int P_WARN_BG = 0xFFFFF2D8;
    private static final int P_ERR = 0xFFD63349;
    private static final int P_ERR_BG = 0xFFFFECEE;

    private LogDetailSheet() {
    }

    static void show(final Activity a, final String line) {
        final boolean dark = Ui.isDark(a);
        final android.app.Dialog d = new SheetDialog(a);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);

        JSONObject o = null;
        try {
            o = new JSONObject(line);
        } catch (Throwable ignored) {
        }

        LinearLayout root = new LinearLayout(a);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(dark ? 0xE60D0B14 : 0xB30F0B1A);

        // 顶上露出页面的一条（58dp + 状态栏）
        View topGap = new View(a);
        root.addView(topGap, new LinearLayout.LayoutParams(-1, Ui.dp(a, 58) + barH(a)));

        LinearLayout sheet = new LinearLayout(a);
        sheet.setOrientation(LinearLayout.VERTICAL);
        // 2.30.469：日志详情大圆角卡跟主题配色走
        GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Theme.winTop(a), Theme.winBottom(a)});
        bg.setCornerRadii(new float[]{
                Ui.dp(a, 28), Ui.dp(a, 28), Ui.dp(a, 28), Ui.dp(a, 28), 0, 0, 0, 0});
        bg.setStroke(Math.max(1, Ui.dp(a, 1)), Theme.winStroke(a));
        sheet.setBackground(bg);
        sheet.setClipToOutline(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -1);
        slp.leftMargin = Ui.dp(a, 10);
        slp.rightMargin = Ui.dp(a, 10);
        root.addView(sheet, slp);

        // 拖柄
        GradientDrawable hg = new GradientDrawable();
        hg.setColor(Theme.winHandle(a));
        hg.setCornerRadius(Ui.dp(a, 2));
        View handle = new View(a);
        handle.setBackground(hg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(a, 38), Ui.dp(a, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.topMargin = Ui.dp(a, 10);
        hlp.bottomMargin = Ui.dp(a, 4);
        sheet.addView(handle, hlp);

        // ---------------- header：标题 + 复制 JSON + ✕
        LinearLayout header = new LinearLayout(a);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(a, 18), Ui.dp(a, 4), Ui.dp(a, 18), Ui.dp(a, 12));
        sheet.addView(header);

        TextView title = new TextView(a);
        title.setText("日志详情");
        title.setTextSize(18f);
        title.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1B1630);
        title.getPaint().setFakeBoldText(true);
        title.setLetterSpacing(-0.02f);
        title.setSingleLine(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        header.addView(title);

        TextView copyJson = new TextView(a);
        copyJson.setText("⧉ 复制 JSON");
        copyJson.setTextSize(12f);
        copyJson.setGravity(Gravity.CENTER);
        copyJson.setSingleLine(true);
        copyJson.setIncludeFontPadding(false);
        copyJson.getPaint().setFakeBoldText(true);
        copyJson.setTextColor(dark ? 0xFFC5BAF3 : 0xFF6C4DFF);
        copyJson.setBackground(circle(a, 10f, dark ? 0xFF2A2740 : 0xFFF1ECFF,
                Math.max(1, Ui.dp(a, 1)), dark ? 0x33A594F0 : 0xFFDDD3FF));
        copyJson.setPadding(Ui.dp(a, 10), 0, Ui.dp(a, 10), 0);
        copyJson.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copy(a, pretty(line), "格式化 JSON 已复制");
            }
        });
        LinearLayout.LayoutParams cjlp = new LinearLayout.LayoutParams(-2, Ui.dp(a, 30));
        cjlp.rightMargin = Ui.dp(a, 8);
        header.addView(copyJson, cjlp);

        TextView x = new TextView(a);
        x.setText("✕");
        x.setTextSize(14f);
        x.setGravity(Gravity.CENTER);
        x.setSingleLine(true);
        x.setIncludeFontPadding(false);
        x.getPaint().setFakeBoldText(true);
        x.setTextColor(dark ? 0xFFB4ABBF : 0xFF6E6590);
        x.setBackground(circle(a, 99f, dark ? 0xFF262B3A : 0xFFF4F1FF, 0, 0));
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        header.addView(x, new LinearLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30)));

        View hline = new View(a);
        hline.setBackgroundColor(dark ? 0x14FFFFFF : 0xFFF2EFFA);
        sheet.addView(hline, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(a, 1))));

        // ---------------- body
        ScrollView sv = new ScrollView(a);
        sv.setClipToPadding(false);
        sv.setVerticalScrollBarEnabled(false);
        sv.setLayoutParams(new LinearLayout.LayoutParams(-1, 0, 1f));
        sheet.addView(sv);

        LinearLayout body = new LinearLayout(a);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 16));
        sv.addView(body, new ScrollView.LayoutParams(-1, -2));

        JSONObject dd = o == null ? null : o.optJSONObject("d");
        String lvl = o == null ? "" : o.optString("lvl");
        String cat = o == null ? "" : o.optString("cat");
        String ev = o == null ? "" : o.optString("ev");
        String msg = o == null ? "" : o.optString("msg");

        body.addView(summary(a, o, dd, lvl, cat, ev, dark));

        boolean hist = "frame.histogram".equals(ev) || (dd != null && dd.has("h8_16") && dd.has("frames"));
        if (hist) body.addView(viz(a, dd, dark));

        if (!TextUtils.isEmpty(msg)) body.addView(desc(a, msg, dark));

        if (dd != null && dd.length() > 0) body.addView(fields(a, dd, dark));

        // ---------------- footer
        View fline = new View(a);
        fline.setBackgroundColor(dark ? 0x14FFFFFF : 0xFFF2EFFA);
        sheet.addView(fline, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(a, 1))));

        LinearLayout footer = new LinearLayout(a);
        footer.setOrientation(LinearLayout.HORIZONTAL);
        footer.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 18));
        sheet.addView(footer);

        TextView copyOne = new TextView(a);
        copyOne.setText("复制本条");
        copyOne.setTextSize(13.5f);
        copyOne.setGravity(Gravity.CENTER);
        copyOne.setSingleLine(true);
        copyOne.setIncludeFontPadding(false);
        copyOne.getPaint().setFakeBoldText(true);
        copyOne.setTextColor(dark ? 0xFFC5BAF3 : 0xFF6C4DFF);
        copyOne.setBackground(circle(a, 14f, dark ? 0xFF262B3A : 0xFFF4F1FF,
                Math.max(1, Ui.dp(a, 1)), dark ? 0x33A594F0 : 0xFFDDD3FF));
        copyOne.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copy(a, line, "这一条已复制（原始一行，直接粘贴就行）");
            }
        });
        LinearLayout.LayoutParams c1lp = new LinearLayout.LayoutParams(Ui.dp(a, 120), Ui.dp(a, 44));
        footer.addView(copyOne, c1lp);

        View gap = new View(a);
        gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a, 10), 1));
        footer.addView(gap);

        TextView ok = new TextView(a);
        ok.setText("知道了");
        ok.setTextSize(14.5f);
        ok.setGravity(Gravity.CENTER);
        ok.setSingleLine(true);
        ok.setIncludeFontPadding(false);
        ok.getPaint().setFakeBoldText(true);
        ok.setTextColor(Color.WHITE);
        ok.setBackground(Ui.gradient(a, 14f, Theme.accent(a), Theme.accentDeep(a)));
        Ui.elev(ok, 2);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        footer.addView(ok, new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1f));

        d.setContentView(root);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(-1, -1);
            d.getWindow().setGravity(Gravity.BOTTOM);
        }
        Ui.showSafe(d);
    }

    // ------------------------------------------------------------------ 摘要卡

    private static View summary(Activity a, JSONObject o, JSONObject d, String lvl, String cat,
                                String ev, boolean dark) {
        LinearLayout c = box(a, 16f, dark ? 0xFF23272F : 0xFFFAF9FF,
                Math.max(1, Ui.dp(a, 1)), dark ? 0x22FFFFFF : 0xFFECE7FC);
        c.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));

        // 级别 + 类别 + 事件
        LinearLayout badge = new LinearLayout(a);
        badge.setOrientation(LinearLayout.HORIZONTAL);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setPadding(0, 0, 0, Ui.dp(a, 8));
        c.addView(badge);

        int lc, lbg;
        if ("ERROR".equals(lvl)) {
            lc = P_ERR;
            lbg = P_ERR_BG;
        } else if ("WARN".equals(lvl)) {
            lc = P_WARN;
            lbg = P_WARN_BG;
        } else {
            lc = P_INFO;
            lbg = P_INFO_BG;
        }
        String lvlCn = LogExplain.levelCn(lvl);
        TextView lp = pill(a, (TextUtils.isEmpty(lvl) ? "—" : lvl)
                + (TextUtils.isEmpty(lvlCn) ? "" : " · " + lvlCn), lc, lbg, 0, 0);
        badge.addView(lp);

        String catCn = LogExplain.catCn(cat);
        TextView cp = pill(a, (TextUtils.isEmpty(catCn) ? "其他" : catCn)
                + (TextUtils.isEmpty(cat) ? "" : " " + cat.toUpperCase()),
                P_PERF, P_PERF_BG, Ui.dp(a, 6), 0);
        badge.addView(cp);

        TextView ec = new TextView(a);
        ec.setText(TextUtils.isEmpty(ev) ? "—" : ev);
        ec.setTextSize(14f);
        ec.setTypeface(android.graphics.Typeface.MONOSPACE);
        ec.setSingleLine(true);
        ec.setEllipsize(TextUtils.TruncateAt.END);
        ec.getPaint().setFakeBoldText(true);
        ec.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1B1630);
        ec.setBackground(circle(a, 7f, dark ? 0xFF2A2740 : 0xFFEFEAFF, 0, 0));
        ec.setPadding(Ui.dp(a, 7), Ui.dp(a, 2), Ui.dp(a, 7), Ui.dp(a, 2));
        LinearLayout.LayoutParams eclp = new LinearLayout.LayoutParams(-2, -2);
        eclp.leftMargin = Ui.dp(a, 6);
        badge.addView(ec, eclp);

        // 时间
        TextView tm = new TextView(a);
        tm.setText(time(o == null ? "" : o.optString("t")));
        tm.setTextSize(12f);
        tm.setTypeface(android.graphics.Typeface.MONOSPACE);
        tm.getPaint().setFakeBoldText(true);
        tm.setTextColor(dark ? 0xFFB4ABBF : 0xFF5F577C);
        c.addView(tm);

        // 页面 / 线程 两格
        String pg = d == null ? "" : (o != null && !o.optString("pg").isEmpty()
                ? o.optString("pg") : d.optString("pg"));
        if (TextUtils.isEmpty(pg) && o != null) pg = o.optString("pg");
        String th = o == null ? "" : o.optString("th");

        LinearLayout grid = new LinearLayout(a);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, -2);
        glp.topMargin = Ui.dp(a, 9);
        c.addView(grid, glp);
        grid.addView(metaCell(a, "页面", TextUtils.isEmpty(pg) ? "后台事件" : pg, "", dark),
                new LinearLayout.LayoutParams(0, -2, 1f));
        View g2 = new View(a);
        g2.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(a, 7), 1));
        grid.addView(g2);
        grid.addView(metaCell(a, "线程", TextUtils.isEmpty(th) ? "—" : th,
                        "main".equals(th) ? "· 主线程" : (TextUtils.isEmpty(th) ? "" : "· 后台"),
                        dark),
                new LinearLayout.LayoutParams(0, -2, 1f));

        // traceId 行
        String trace = d == null ? "" : d.optString("traceId");
        if (TextUtils.isEmpty(trace) && o != null) trace = o.optString("traceId");
        if (!TextUtils.isEmpty(trace)) {
            LinearLayout tr = new LinearLayout(a);
            tr.setOrientation(LinearLayout.HORIZONTAL);
            tr.setGravity(Gravity.CENTER_VERTICAL);
            tr.setBackground(boxBg(a, 11f, dark ? 0xFF23272F : 0xFFFFFFFF,
                    Math.max(1, Ui.dp(a, 1)), dark ? 0x22FFFFFF : 0xFFEBE5FA));
            tr.setPadding(Ui.dp(a, 10), Ui.dp(a, 7), Ui.dp(a, 10), Ui.dp(a, 7));
            LinearLayout.LayoutParams trlp = new LinearLayout.LayoutParams(-1, -2);
            trlp.topMargin = Ui.dp(a, 8);
            c.addView(tr, trlp);

            TextView tk = new TextView(a);
            tk.setText("traceId ");
            tk.setTextSize(11f);
            tk.setTextColor(dark ? 0xFF9A93AC : 0xFF8A82A3);
            tr.addView(tk);

            TextView tv = new TextView(a);
            tv.setText(trace);
            tv.setTextSize(12.5f);
            tv.setTypeface(android.graphics.Typeface.MONOSPACE);
            tv.getPaint().setFakeBoldText(true);
            tv.setTextColor(dark ? 0xFFEDEAF6 : 0xFF352D52);
            tv.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.MIDDLE);
            tr.addView(tv);

            TextView tc = new TextView(a);
            tc.setText("复制");
            tc.setTextSize(11f);
            tc.getPaint().setFakeBoldText(true);
            tc.setTextColor(dark ? 0xFFC5BAF3 : 0xFF6C4DFF);
            tc.setPadding(Ui.dp(a, 6), 0, 0, 0);
            tc.setOnClickListener(new CopyOn(a, trace, "traceId 已复制"));
            tr.addView(tc);
        }
        return c;
    }

    /** 摘要里的一小格：键 + 值 + 后缀小字。 */
    private static View metaCell(Activity a, String k, String v, String suffix, boolean dark) {
        LinearLayout c = box(a, 11f, dark ? 0xFF23272F : 0xFFFFFFFF,
                Math.max(1, Ui.dp(a, 1)), dark ? 0x22FFFFFF : 0xFFEBE5FA);
        c.setPadding(Ui.dp(a, 9), Ui.dp(a, 7), Ui.dp(a, 9), Ui.dp(a, 7));

        TextView kk = new TextView(a);
        kk.setText(k);
        kk.setTextSize(10.5f);
        kk.setTextColor(dark ? 0xFF9A93AC : 0xFF8A82A3);
        c.addView(kk);

        LinearLayout vv = new LinearLayout(a);
        vv.setOrientation(LinearLayout.HORIZONTAL);
        vv.setGravity(Gravity.CENTER_VERTICAL);
        vv.setPadding(0, Ui.dp(a, 2), 0, 0);
        c.addView(vv);

        TextView val = new TextView(a);
        val.setText(v);
        val.setTextSize(12.5f);
        val.getPaint().setFakeBoldText(true);
        val.setSingleLine(true);
        val.setEllipsize(TextUtils.TruncateAt.END);
        val.setTextColor(dark ? 0xFFEDEAF6 : 0xFF2B2445);
        vv.addView(val);

        if (!TextUtils.isEmpty(suffix)) {
            TextView s = new TextView(a);
            s.setText(" " + suffix);
            s.setTextSize(11f);
            s.setTextColor(dark ? 0xFF9A93AC : 0xFF7E7694);
            s.setSingleLine(true);
            vv.addView(s);
        }
        return c;
    }

    // ------------------------------------------------------------------ 帧间隔分布

    private static View viz(Activity a, JSONObject d, boolean dark) {
        LinearLayout c = box(a, 16f, dark ? 0xFF23272F : 0xFFFFFFFF,
                Math.max(1, Ui.dp(a, 1)), dark ? 0x22FFFFFF : 0xFFECE7FB);
        c.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));
        Ui.elev(c, 1);

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, 0, Ui.dp(a, 9));
        c.addView(head);

        TextView t = new TextView(a);
        t.setText("帧间隔分布（帧间隔直方图）");
        t.setTextSize(13.5f);
        t.getPaint().setFakeBoldText(true);
        t.setTextColor(dark ? 0xFFEDEAF6 : 0xFF2B2445);
        t.setSingleLine(true);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(t);

        int slow = d == null ? 0 : d.optInt("slow");
        if (slow > 0) {
            TextView sp = new TextView(a);
            sp.setText("慢 " + slow + " 帧 (>16ms)");
            sp.setTextSize(11f);
            sp.setSingleLine(true);
            sp.setIncludeFontPadding(false);
            sp.getPaint().setFakeBoldText(true);
            sp.setGravity(Gravity.CENTER);
            sp.setTextColor(dark ? 0xFFE8C97A : 0xFFB96B06);
            sp.setBackground(circle(a, 99f, dark ? 0xFF3A3320 : 0xFFFFF2D8,
                    Math.max(1, Ui.dp(a, 1)), dark ? 0x33E8C97A : 0xFFFFE0AE));
            sp.setPadding(Ui.dp(a, 8), Ui.dp(a, 3), Ui.dp(a, 8), Ui.dp(a, 3));
            head.addView(sp);
        }

        // 五个桶（≤8 / ≤16 / ≤32 / ≤50 / >50）
        String[] keys = {"h8", "h8_16", "h16_32", "h32_50", "h50"};
        String[] labels = {"≤8ms", "≤16ms", "≤32ms", "≤50ms", ">50ms"};
        LinearLayout grid = new LinearLayout(a);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        grid.setPadding(0, 0, 0, Ui.dp(a, 10));
        c.addView(grid);
        for (int i = 0; i < keys.length; i++) {
            int v = d == null ? 0 : d.optInt(keys[i]);
            boolean warn = i == 2 && v > 0;
            boolean danger = i >= 3 && v > 0;
            LinearLayout b = box(a, 11f,
                    danger ? (dark ? 0xFF2E2226 : 0xFFFFF4F5)
                            : warn ? (dark ? 0xFF332C1C : 0xFFFFF9EC)
                            : (dark ? 0xFF1C2A22 : 0xFFF3FBF6),
                    Math.max(1, Ui.dp(a, 1)),
                    danger ? (dark ? 0x33E03E52 : 0xFFFFD7DC)
                            : warn ? (dark ? 0x33E8C97A : 0xFFFFE7BE)
                            : (dark ? 0x336BE0A2 : 0xFFD5F0E0));
            b.setPadding(Ui.dp(a, 4), Ui.dp(a, 7), Ui.dp(a, 4), Ui.dp(a, 7));
            b.setGravity(Gravity.CENTER);

            TextView lb = new TextView(a);
            lb.setText(labels[i]);
            lb.setTextSize(10f);
            lb.setTypeface(android.graphics.Typeface.MONOSPACE);
            lb.getPaint().setFakeBoldText(true);
            lb.setGravity(Gravity.CENTER);
            lb.setTextColor(dark ? 0xFF9A93AC : 0xFF6A6282);
            lb.setSingleLine(true);
            b.addView(lb);

            TextView bv = new TextView(a);
            bv.setText(String.valueOf(v));
            bv.setTextSize(14f);
            bv.getPaint().setFakeBoldText(true);
            bv.setGravity(Gravity.CENTER);
            bv.setSingleLine(true);
            bv.setTextColor(danger ? (dark ? 0xFFFF8A98 : 0xFFD63349)
                    : warn ? (dark ? 0xFFE8C97A : 0xFFB96B06)
                    : (dark ? 0xFFEDEAF6 : 0xFF1B1630));
            b.addView(bv);

            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) blp.leftMargin = Ui.dp(a, 6);
            grid.addView(b, blp);
        }

        // 参数小条
        LinearLayout strip = new LinearLayout(a);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        c.addView(strip);
        int frames = d == null ? 0 : d.optInt("frames");
        int hz = d == null ? 0 : d.optInt("refresh_hz");
        int budget = d == null ? 0 : d.optInt("budget_ms");
        int slowMs = d == null ? 0 : d.optInt("slow_ms");
        int fg = d == null ? 0 : d.optInt("fg_ms");
        ArrayList<String[]> ps = new ArrayList<>();
        if (frames > 0) ps.add(new String[]{"总帧数", String.valueOf(frames)});
        if (hz > 0) ps.add(new String[]{"刷新率", hz + "Hz"});
        if (budget > 0) ps.add(new String[]{"预算", budget + "ms"});
        if (slowMs > 0) ps.add(new String[]{"慢帧门槛", slowMs + "ms"});
        if (fg > 0) ps.add(new String[]{"前台", fg + "ms"});
        for (int i = 0; i < ps.size(); i++) {
            TextView chip = new TextView(a);
            chip.setText(ps.get(i)[0] + " ");
            chip.setTextSize(11f);
            chip.getPaint().setFakeBoldText(true);
            chip.setSingleLine(true);
            chip.setIncludeFontPadding(false);
            chip.setTextColor(dark ? 0xFFB4ABBF : 0xFF5F577C);
            chip.setBackground(circle(a, 8f, dark ? 0xFF262B3A : 0xFFF5F3FB,
                    Math.max(1, Ui.dp(a, 1)), dark ? 0x22FFFFFF : 0xFFE6E0F7));
            chip.setPadding(Ui.dp(a, 8), Ui.dp(a, 3), Ui.dp(a, 8), Ui.dp(a, 3));

            android.text.SpannableString ss = new android.text.SpannableString(
                    ps.get(i)[0] + " " + ps.get(i)[1]);
            ss.setSpan(new android.text.style.ForegroundColorSpan(
                            dark ? 0xFFC5BAF3 : 0xFF6C4DFF),
                    ps.get(i)[0].length() + 1, ss.length(),
                    android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            chip.setText(ss);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) clp.leftMargin = Ui.dp(a, 6);
            strip.addView(chip, clp);
        }
        return c;
    }

    // ------------------------------------------------------------------ 说明卡

    private static View desc(Activity a, String msg, boolean dark) {
        TextView t = new TextView(a);
        t.setTextSize(12.5f);
        t.setLineSpacing(Ui.dp(a, 2), 1.5f);
        t.setTextColor(dark ? 0xFFB4ABBF : 0xFF4E466B);
        t.setBackground(boxBg(a, 14f, dark ? 0xFF23272F : 0xFFF7F5FF,
                Math.max(1, Ui.dp(a, 1)), dark ? 0x22FFFFFF : 0xFFE6DFFA));
        t.setPadding(Ui.dp(a, 12), Ui.dp(a, 10), Ui.dp(a, 12), Ui.dp(a, 10));

        android.text.SpannableString ss = new android.text.SpannableString("说明：" + msg);
        ss.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                0, 3, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        ss.setSpan(new android.text.style.ForegroundColorSpan(dark ? 0xFFEDEAF6 : 0xFF2B2445),
                0, 3, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        t.setText(ss);
        return t;
    }

    // ------------------------------------------------------------------ 字段明细

    private static View fields(Activity a, JSONObject d, boolean dark) {
        LinearLayout c = box(a, 16f, dark ? 0xFF23272F : 0xFFFFFFFF,
                Math.max(1, Ui.dp(a, 1)), dark ? 0x22FFFFFF : 0xFFECE7FB);
        c.setPadding(Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12), Ui.dp(a, 12));

        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, 0, 0, Ui.dp(a, 8));
        c.addView(head);

        TextView t = new TextView(a);
        t.setText("字段明细");
        t.setTextSize(13.5f);
        t.getPaint().setFakeBoldText(true);
        t.setTextColor(dark ? 0xFFEDEAF6 : 0xFF2B2445);
        t.setSingleLine(true);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(t);

        TextView cnt = new TextView(a);
        cnt.setText(d.length() + " 个字段");
        cnt.setTextSize(11f);
        cnt.setTextColor(dark ? 0xFF9A93AC : 0xFF8A82A3);
        cnt.setSingleLine(true);
        head.addView(cnt);

        Iterator<String> it = d.keys();
        while (it.hasNext()) {
            String k = it.next();
            String v = String.valueOf(d.opt(k));
            boolean alert = isSlowKey(k) && !isZero(v);
            c.addView(fieldRow(a, k, v, LogExplain.keyCn(k), alert, dark));
        }
        return c;
    }

    private static boolean isSlowKey(String k) {
        return "h16_32".equals(k) || "h32_50".equals(k) || "h50".equals(k)
                || "slow".equals(k) || "jank".equals(k) || "drop".equals(k);
    }

    private static boolean isZero(String v) {
        if (v == null) return true;
        String s = v.trim();
        return "0".equals(s) || "0.0".equals(s) || "false".equals(s) || s.isEmpty();
    }

    private static View fieldRow(Activity a, String k, String v, String mean,
                                 boolean alert, boolean dark) {
        LinearLayout r = new LinearLayout(a);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.TOP);
        r.setBackground(boxBg(a, 10f,
                alert ? (dark ? 0xFF332C1C : 0xFFFFF9EC) : (dark ? 0xFF1F242C : 0xFFFAF9FF),
                Math.max(1, Ui.dp(a, 1)),
                alert ? (dark ? 0x33E8C97A : 0xFFFFE7BE) : (dark ? 0x14FFFFFF : 0xFFF0ECFA)));
        r.setPadding(Ui.dp(a, 8), Ui.dp(a, 7), Ui.dp(a, 8), Ui.dp(a, 7));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = Ui.dp(a, 7);
        r.setLayoutParams(rlp);

        TextView key = new TextView(a);
        key.setText(k);
        key.setTextSize(11.5f);
        key.setTypeface(android.graphics.Typeface.MONOSPACE);
        key.getPaint().setFakeBoldText(true);
        key.setGravity(Gravity.CENTER);
        key.setSingleLine(true);
        key.setTextColor(alert ? (dark ? 0xFFE8C97A : 0xFFA25B08) : (dark ? 0xFFC5BAF3 : 0xFF6C4DFF));
        key.setBackground(circle(a, 6f, alert ? (dark ? 0xFF3A3320 : 0xFFFFE8C2)
                : (dark ? 0xFF2A2740 : 0xFFEFEAFF), 0, 0));
        key.setPadding(Ui.dp(a, 6), Ui.dp(a, 2), Ui.dp(a, 6), Ui.dp(a, 2));
        LinearLayout.LayoutParams klp = new LinearLayout.LayoutParams(-2, -2);
        klp.rightMargin = Ui.dp(a, 8);
        r.addView(key, klp);

        TextView val = new TextView(a);
        val.setText(v);
        val.setTextSize(13f);
        val.getPaint().setFakeBoldText(true);
        val.setSingleLine(true);
        val.setTextColor(alert ? (dark ? 0xFFE8C97A : 0xFFB96B06) : (dark ? 0xFFEDEAF6 : 0xFF1B1630));
        LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
        vlp.rightMargin = Ui.dp(a, 8);
        r.addView(val, vlp);

        TextView ds = new TextView(a);
        ds.setText(TextUtils.isEmpty(mean) ? "—" : mean);
        ds.setTextSize(11.5f);
        ds.setLineSpacing(Ui.dp(a, 1), 1.4f);
        ds.setTextColor(dark ? 0xFF9A93AC : 0xFF766E8D);
        ds.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(ds);
        return r;
    }

    // ------------------------------------------------------------------ 小工具

    private static LinearLayout box(Activity a, float radius, int color, int strokeW, int strokeColor) {
        LinearLayout v = new LinearLayout(a);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackground(boxBg(a, radius, color, strokeW, strokeColor));
        return v;
    }

    /** 只出圆角底，给「本身是别的容器但只想换背景」的 View 用。 */
    private static GradientDrawable boxBg(Activity a, float radius, int color,
                                          int strokeW, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(Ui.dp(a, radius));
        if (strokeW > 0) g.setStroke(strokeW, strokeColor);
        return g;
    }

    private static GradientDrawable circle(Activity a, float radius, int color,
                                           int strokeW, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radius >= 90 ? 999 : Ui.dp(a, radius));
        if (strokeW > 0) g.setStroke(strokeW, strokeColor);
        return g;
    }

    private static TextView pill(Activity a, String text, int color, int bg,
                                 int leftMargin, int rightMargin) {
        TextView t = new TextView(a);
        t.setText(text);
        t.setTextSize(10.5f);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.getPaint().setFakeBoldText(true);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(color);
        t.setBackground(circle(a, 99f, bg, 0, 0));
        t.setPadding(Ui.dp(a, 8), Ui.dp(a, 3), Ui.dp(a, 8), Ui.dp(a, 3));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = leftMargin;
        lp.rightMargin = rightMargin;
        t.setLayoutParams(lp);
        return t;
    }

    private static int barH(Activity a) {
        int id = a.getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? a.getResources().getDimensionPixelSize(id) : Ui.dp(a, 24);
    }

    private static String time(String iso) {
        if (TextUtils.isEmpty(iso)) return "—";
        String s = iso.replace('T', ' ').replace("Z", "");
        if (s.length() > 23) s = s.substring(0, 23);
        // 磁盘里是 UTC，这里 +8 换中国时间
        try {
            java.text.SimpleDateFormat in = new java.text.SimpleDateFormat(
                    "yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.US);
            in.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            java.util.Date dt = in.parse(s);
            if (dt != null) {
                java.text.SimpleDateFormat out = new java.text.SimpleDateFormat(
                        "yyyy-MM-dd HH:mm:ss.SSS", java.util.Locale.US);
                out.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Shanghai"));
                return out.format(dt);
            }
        } catch (Throwable ignored) {
        }
        return s;
    }

    private static String pretty(String line) {
        try {
            return new JSONObject(line).toString(2);
        } catch (Throwable t) {
            return line;
        }
    }

    private static void copy(Activity a, String text, String tip) {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) a.getSystemService(Activity.CLIPBOARD_SERVICE);
            cm.setPrimaryClip(android.content.ClipData.newPlainText("xunliu-log", text));
            Tip.show(a, tip);
        } catch (Throwable t) {
            Tip.show(a, "复制失败：" + t.getClass().getSimpleName(), true);
        }
    }

    /** 点了就复制一句话的小监听，省一个匿名类。 */
    private static final class CopyOn implements View.OnClickListener {
        private final Activity a;
        private final String text;
        private final String tip;

        CopyOn(Activity a, String text, String tip) {
            this.a = a;
            this.text = text;
            this.tip = tip;
        }

        @Override
        public void onClick(View v) {
            copy(a, text, tip);
        }
    }

}
