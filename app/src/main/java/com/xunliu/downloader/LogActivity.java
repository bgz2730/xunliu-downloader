package com.xunliu.downloader;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.WindowCompat;

import com.xunliu.downloader.log.LogExplain;
import com.xunliu.downloader.log.Logx;
import com.xunliu.downloader.log.Track;

import org.json.JSONObject;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 系统日志页：给作者（和愿意帮忙的用户）看的。
 *
 * 这里能看到：本机日志开关、详细记录开关、卡顿监测开关、占用空间、崩溃/卡顿/网络/操作计数、
 * 最近几十条日志（点开看完整 JSON），以及「生成诊断包」直接分享出来。
 * 所有日志都只在本机，写之前已经脱敏（手机号/邮箱/token/密码），没有任何自动上传。
 */
public class LogActivity extends AppCompatActivity {

    private LinearLayout listBox;
    private TextView statFiles, statSize, statDrop, metaVer, metaPage, pathText, sessionTxt;
    private TextView swCount, livePill;
    private Toggle swAll, swDetail, swJank;
    private ScrollView scrollView;
    /** 当前筛选：all / ux / perf / crash / net。 */
    private String filter = "all";
    /** 实时刷新开着还是被按暂停了（暂停只是停轮询，不丢日志）。 */
    private boolean live = true;
    /** 五个筛选胶囊，改选中态时按顺序重画。 */
    private final java.util.List<LinearLayout> filterPills = new java.util.ArrayList<>();
    private final java.util.List<TextView> filterLabels = new java.util.ArrayList<>();

    /** 每秒扫一眼日志文件：有新记录就插到最上面（带下滑淡入），没新记录就什么都不做。 */
    private final android.os.Handler tick = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            if (isFinishing() || isDestroyed()) return;
            refresh();
            tick.postDelayed(this, 1000);
        }
    };
    /** 已经画在屏幕上的那批（用来判断「有没有新记录」以及哪几条要播进场动画）。 */
    private final java.util.List<String> shown = new java.util.ArrayList<>();
    private boolean painted = false;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        Logx.init(this);
        final boolean dark = Ui.isDark(this);

        FrameLayout root = new FrameLayout(this);
        root.setId(R.id.root);
        setContentView(root);
        Backdrop.install(this);
        Anim.pageIn(this);
        Ui.bars(this, Prefs.dark(this));

        ScrollView scroll = new ScrollView(this);
        scrollView = scroll;
        scroll.setClipToPadding(false);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 14), Ui.dp(this, 88));
        scroll.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // ---------------- 页头：← 圆钮 + 标题 + 一行副标题
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Ui.dp(this, 2), 0, 0, Ui.dp(this, 10));
        box.addView(header);

        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(16);
        back.setGravity(Gravity.CENTER);
        back.getPaint().setFakeBoldText(true);
        back.setTextColor(dark ? 0xFFEDEAF6 : 0xFF2B2445);
        back.setBackground(round(12f, dark ? 0xFF262B3A : 0xFFFFFFFF,
                Math.max(1, Ui.dp(this, 1)), dark ? 0x22FFFFFF : 0xFFE8E2FA));
        Ui.elev(back, 1);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dp(this, 36), Ui.dp(this, 36));
        blp.rightMargin = Ui.dp(this, 10);
        header.addView(back, blp);

        LinearLayout htext = new LinearLayout(this);
        htext.setOrientation(LinearLayout.VERTICAL);
        htext.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        header.addView(htext);

        TextView title = new TextView(this);
        title.setText("系统日志");
        title.setTextSize(20f);
        title.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1A152E);
        title.getPaint().setFakeBoldText(true);
        title.setLetterSpacing(-0.02f);
        title.setSingleLine(true);
        htext.addView(title);

        TextView sub = new TextView(this);
        sub.setText("崩溃 / 卡顿 / 操作 / 网络四类 · JSON Lines 结构化 · 仅存本机、写入前脱敏");
        sub.setTextSize(11.5f);
        sub.setTextColor(dark ? 0xFF9A93AC : 0xFF7B7392);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        sub.setPadding(0, Ui.dp(this, 2), 0, 0);
        htext.addView(sub);

        // ---------------- 卡 1：记录开关
        LinearLayout sw = card();
        sw.addView(cardHead("记录开关", swCount = small()));
        swAll = switchRow(sw, "⏺", "日志总开关", "关闭后停止写入所有类别日志", dark);
        swDetail = switchRow(sw, "📋", "详细记录", "记录页面进出、点击与参数详情", dark);
        swJank = switchRow(sw, "📈", "卡顿监测", "采集帧耗时与慢交互阈值事件", dark);
        paintSwitches();
        box.addView(sw);

        // ---------------- 卡 2：本机占用与最近事件
        LinearLayout st = card();
        st.addView(cardHead("本机占用与最近事件", sessionTxt = small()));

        LinearLayout chips = new LinearLayout(this);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        chips.setPadding(0, 0, 0, Ui.dp(this, 10));
        st.addView(chips);
        statFiles = statChip(chips, "日志文件", 0);
        statSize = statChip(chips, "占用空间", 1);
        statDrop = statChip(chips, "丢弃（队列满）", 2);

        LinearLayout meta = new LinearLayout(this);
        meta.setOrientation(LinearLayout.VERTICAL);
        st.addView(meta);
        metaVer = metaLine(meta, "版本");
        metaPage = metaLine(meta, "当前页面");

        LinearLayout path = new LinearLayout(this);
        path.setOrientation(LinearLayout.HORIZONTAL);
        path.setGravity(Gravity.CENTER_VERTICAL);
        path.setBackground(round(11f, dark ? 0xFF23272F : 0xFFF6F4FC,
                Math.max(1, Ui.dp(this, 1)), dark ? 0x22FFFFFF : 0xFFE8E2F8));
        path.setPadding(Ui.dp(this, 10), Ui.dp(this, 7), Ui.dp(this, 10), Ui.dp(this, 7));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.topMargin = Ui.dp(this, 9);
        st.addView(path, plp);

        pathText = new TextView(this);
        pathText.setTextSize(11f);
        pathText.setTypeface(Typeface.MONOSPACE);
        pathText.setTextColor(dark ? 0xFFB4ABBF : 0xFF5B5375);
        pathText.setSingleLine(true);
        pathText.setEllipsize(TextUtils.TruncateAt.END);
        pathText.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        path.addView(pathText);

        TextView copyPath = new TextView(this);
        copyPath.setText("复制");
        copyPath.setTextSize(11f);
        copyPath.getPaint().setFakeBoldText(true);
        copyPath.setGravity(Gravity.CENTER);
        copyPath.setTextColor(dark ? 0xFFC5BAF3 : 0xFF6C4DFF);
        copyPath.setBackground(round(6f, dark ? 0xFF2A2740 : 0xFFEFEAFF, 0, 0));
        copyPath.setPadding(Ui.dp(this, 7), Ui.dp(this, 2), Ui.dp(this, 7), Ui.dp(this, 2));
        copyPath.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Object o = pathText.getTag();
                String dir = o == null ? "" : String.valueOf(o);
                if (TextUtils.isEmpty(dir)) return;
                android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                if (cm != null) {
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("xunliu-logdir", dir));
                    Tip.show(LogActivity.this, "日志目录已复制");
                }
            }
        });
        path.addView(copyPath);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, Ui.dp(this, 11), 0, 0);
        st.addView(btns);
        btns.addView(btn("生成诊断包", 0, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("LogActivity", "生成诊断包");
                shareReport();
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(this, 38), 1.25f));
        btns.addView(btn("复制最近记录", 1, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyRecent();
            }
        }), weightBtn(1f, 8));
        btns.addView(btn("清空", 2, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Logx.clear();
                painted = false;
                refresh();
                Tip.show(LogActivity.this, "已清空本机日志", true);
            }
        }), new LinearLayout.LayoutParams(Ui.dp(this, 62), Ui.dp(this, 38)));
        box.addView(st);

        // ---------------- 筛选条
        LinearLayout toolbar = new LinearLayout(this);
        toolbar.setOrientation(LinearLayout.HORIZONTAL);
        toolbar.setGravity(Gravity.CENTER_VERTICAL);
        toolbar.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 2));
        box.addView(toolbar);

        LinearLayout filters = new LinearLayout(this);
        filters.setOrientation(LinearLayout.HORIZONTAL);
        filters.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        toolbar.addView(filters);
        String[] fk = {"all", "ux", "perf", "crash", "net"};
        String[] fl = {"全部", "操作", "性能", "崩溃", "网络"};
        for (int i = 0; i < fk.length; i++) {
            final String key = fk[i];
            LinearLayout pillBox = new LinearLayout(this);
            pillBox.setOrientation(LinearLayout.HORIZONTAL);
            pillBox.setGravity(Gravity.CENTER);
            pillBox.setPadding(Ui.dp(this, 9), Ui.dp(this, 4), Ui.dp(this, 9), Ui.dp(this, 4));
            LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) flp.leftMargin = Ui.dp(this, 5);
            pillBox.setLayoutParams(flp);
            pillBox.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    filter = key;
                    paintFilters();
                    painted = false;
                    refresh();
                }
            });
            filters.addView(pillBox);
            filterPills.add(pillBox);

            TextView lab = new TextView(this);
            lab.setText(fl[i]);
            lab.setTextSize(11.5f);
            lab.getPaint().setFakeBoldText(true);
            lab.setSingleLine(true);
            lab.setIncludeFontPadding(false);
            pillBox.addView(lab);
            filterLabels.add(lab);
        }

        livePill = new TextView(this);
        livePill.setTextSize(11f);
        livePill.getPaint().setFakeBoldText(true);
        livePill.setSingleLine(true);
        livePill.setIncludeFontPadding(false);
        livePill.setGravity(Gravity.CENTER);
        livePill.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), Ui.dp(this, 8), Ui.dp(this, 4));
        livePill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                live = !live;
                paintLive();
                if (live) {
                    tick.removeCallbacks(ticker);
                    tick.postDelayed(ticker, 200);
                } else {
                    tick.removeCallbacks(ticker);
                }
            }
        });
        LinearLayout.LayoutParams lvlp2 = new LinearLayout.LayoutParams(-2, -2);
        lvlp2.leftMargin = Ui.dp(this, 6);
        toolbar.addView(livePill, lvlp2);
        paintFilters();
        paintLive();

        // ---------------- 日志列表
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        listBox.setPadding(0, Ui.dp(this, 4), 0, 0);
        box.addView(listBox);

        TextView note = new TextView(this);
        note.setText("脱敏规则：手机号 138****1234、邮箱 w***@x.com、token / 密码 / cookie 整值替换为 <redacted>；"
                + "URL 只记域名和路径，不记 query。日志不会自动上传，只有你点「生成诊断包」并分享，作者才拿得到。");
        note.setTextSize(10.5f);
        note.setTextColor(Ui.textTertiary(this));
        note.setLineSpacing(Ui.dp(this, 2), 1f);
        note.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4), 0);
        box.addView(note);

        // ---------------- 右下角小G悬浮球（42dp，不挡日志正文）
        FrameLayout fab = new FrameLayout(this);
        fab.setBackground(round(99f, dark ? 0xFF23272F : 0xFFFFFFFF,
                Math.max(1, Ui.dp(this, 2)), dark ? 0x33A594F0 : 0xFFE6DFFF));
        Ui.elev(fab, 4);
        TextView fico = new TextView(this);
        fico.setText("🎀");
        fico.setTextSize(19f);
        fico.setGravity(Gravity.CENTER);
        fab.addView(fico, new FrameLayout.LayoutParams(-1, -1));
        FrameLayout.LayoutParams flp2 = new FrameLayout.LayoutParams(Ui.dp(this, 42), Ui.dp(this, 42));
        flp2.gravity = Gravity.BOTTOM | Gravity.END;
        flp2.rightMargin = Ui.dp(this, 14);
        flp2.bottomMargin = Ui.dp(this, 18);
        root.addView(fab, flp2);
        fab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Tip.show(LogActivity.this, "小G：日志只在本机。要发作者，点「生成诊断包」");
            }
        });

        refresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refresh();
        tick.removeCallbacks(ticker);
        tick.postDelayed(ticker, 1000);
    }

    @Override
    protected void onPause() {
        tick.removeCallbacks(ticker);
        super.onPause();
    }

    // ------------------------------------------------------------------ 画 UI 的小工具

    /** 圆角底：稿里所有卡片/胶囊都从这一个入口出。 */
    private GradientDrawable round(float radiusDp, int color, int strokeW, int strokeColor) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(radiusDp >= 90 ? 999 : Ui.dp(this, radiusDp));
        if (strokeW > 0) g.setStroke(strokeW, strokeColor);
        return g;
    }

    private LinearLayout card() {
        boolean dark = Ui.isDark(this);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(18f, dark ? 0xFF1D2229 : 0xFFFFFFFF,
                Math.max(1, Ui.dp(this, 1)), dark ? 0x1FFFFFFF : 0xFFECE6FB));
        c.setPadding(Ui.dp(this, 13), Ui.dp(this, 13), Ui.dp(this, 13), Ui.dp(this, 13));
        Ui.elev(c, 1);
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-1, -2);
        p.bottomMargin = Ui.dp(this, 10);
        c.setLayoutParams(p);
        return c;
    }

    /** 卡标题行：左边 13sp 750 深灰紫，右边一颗 11sp 的浅灰小字（内容由调用方塞）。 */
    private LinearLayout cardHead(String title, TextView smallOut) {
        boolean dark = Ui.isDark(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, 0, 0, Ui.dp(this, 10));

        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(13f);
        t.getPaint().setFakeBoldText(true);
        t.setTextColor(dark ? 0xFFB4ABBF : 0xFF5D5578);
        t.setSingleLine(true);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(t);
        if (smallOut != null) row.addView(smallOut);
        return row;
    }

    private TextView small() {
        boolean dark = Ui.isDark(this);
        TextView t = new TextView(this);
        t.setTextSize(11f);
        t.getPaint().setFakeBoldText(false);
        t.setSingleLine(true);
        t.setTextColor(dark ? 0xFF8A82A3 : 0xFF938BB0);
        return t;
    }

    /** 三格统计：返回「值」那个 TextView（键自动挂在下面）。 */
    private TextView statChip(LinearLayout parent, String key, int idx) {
        boolean dark = Ui.isDark(this);
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(round(12f, dark ? 0xFF23272F : 0xFFFAF9FF,
                Math.max(1, Ui.dp(this, 1)), dark ? 0x1FFFFFFF : 0xFFEEE9FC));
        c.setPadding(Ui.dp(this, 9), Ui.dp(this, 8), Ui.dp(this, 9), Ui.dp(this, 8));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        if (idx > 0) lp.leftMargin = Ui.dp(this, 7);
        parent.addView(c, lp);

        TextView v = new TextView(this);
        v.setText("—");
        v.setTextSize(14.5f);
        v.getPaint().setFakeBoldText(true);
        v.setSingleLine(true);
        v.setTextColor(dark ? 0xFFEDEAF6 : 0xFF2B2445);
        c.addView(v);

        TextView k = new TextView(this);
        k.setText(key);
        k.setTextSize(10.5f);
        k.setTextColor(dark ? 0xFF9A93AC : 0xFF857D9C);
        k.setSingleLine(true);
        k.setEllipsize(TextUtils.TruncateAt.END);
        k.setPadding(0, Ui.dp(this, 1), 0, 0);
        c.addView(k);
        return v;
    }

    /** 两列 meta 的一行：左灰键、右深值（值返回出去好更新）。 */
    private TextView metaLine(LinearLayout parent, String key) {
        boolean dark = Ui.isDark(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 2), 0, Ui.dp(this, 3));
        parent.addView(row);

        TextView k = new TextView(this);
        k.setText(key);
        k.setTextSize(12f);
        k.setTextColor(dark ? 0xFF8A82A3 : 0xFF8E86A5);
        k.setSingleLine(true);
        row.addView(k);

        TextView v = new TextView(this);
        v.setText("—");
        v.setTextSize(12f);
        v.getPaint().setFakeBoldText(true);
        v.setTextColor(dark ? 0xFFEDEAF6 : 0xFF352D52);
        v.setSingleLine(true);
        v.setEllipsize(TextUtils.TruncateAt.END);
        v.setGravity(Gravity.END);
        v.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(v);
        return v;
    }

    /** 开关行：34dp 圆角图标块 + 名字 + 一句说明 + 44×25 自绘开关（整行可点）。 */
    private Toggle switchRow(LinearLayout parent, String icon, final String name, String desc,
                              boolean dark) {
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 8));

        TextView ico = new TextView(this);
        ico.setText(icon);
        ico.setTextSize(15f);
        ico.setGravity(Gravity.CENTER);
        ico.setIncludeFontPadding(false);
        ico.setTextColor(dark ? 0xFFC5BAF3 : 0xFF6C4DFF);
        ico.setBackground(round(10f, dark ? 0xFF2A2740 : 0xFFEFEAFF, 0, 0));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34));
        ilp.rightMargin = Ui.dp(this, 10);
        row.addView(ico, ilp);

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(body);

        TextView nm = new TextView(this);
        nm.setText(name);
        nm.setTextSize(14f);
        nm.getPaint().setFakeBoldText(true);
        nm.setSingleLine(true);
        nm.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1B1630);
        body.addView(nm);

        TextView ds = new TextView(this);
        ds.setText(desc);
        ds.setTextSize(11.5f);
        ds.setSingleLine(true);
        ds.setEllipsize(TextUtils.TruncateAt.END);
        ds.setTextColor(dark ? 0xFF9A93AC : 0xFF817996);
        ds.setPadding(0, Ui.dp(this, 1), 0, 0);
        body.addView(ds);

        final Toggle tg = new Toggle(this, dark);
        row.addView(tg, new LinearLayout.LayoutParams(Ui.dp(this, 44), Ui.dp(this, 25)));

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("LogActivity", name);
                if (name.startsWith("日志总开关")) {
                    boolean on = !Logx.enabled();
                    Logx.setEnabled(on);
                    Tip.show(LogActivity.this, on ? "日志已开启" : "日志已关闭（一条都不写）");
                } else if (name.startsWith("详细记录")) {
                    boolean on = !Logx.detail();
                    Logx.setDetail(on);
                    Tip.show(LogActivity.this, on ? "已开启详细记录：操作步骤也会落盘"
                            : "已关闭详细记录：只留 WARN / ERROR");
                } else {
                    boolean on = !Prefs.jankWatch(LogActivity.this);
                    Prefs.setJankWatch(LogActivity.this, on);
                    Tip.show(LogActivity.this, on ? "已开启卡顿监测（下次启动生效）" : "已关闭卡顿监测");
                }
                paintSwitches();
            }
        });
        parent.addView(row);
        return tg;
    }

    private void paintSwitches() {
        boolean dark = Ui.isDark(this);
        if (swAll != null) swAll.set(Logx.enabled(), dark);
        if (swDetail != null) swDetail.set(Logx.detail(), dark);
        if (swJank != null) swJank.set(Prefs.jankWatch(this), dark);
        int on = 0;
        if (Logx.enabled()) on++;
        if (Logx.detail()) on++;
        if (Prefs.jankWatch(this)) on++;
        if (swCount != null) swCount.setText(on + " 项已开启");
    }

    /** 0 = 紫渐变主钮，1 = 浅紫次钮，2 = 红字「清空」。 */
    private TextView btn(String s, int kind, View.OnClickListener l) {
        boolean dark = Ui.isDark(this);
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(kind == 2 ? 12.5f : 13f);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.getPaint().setFakeBoldText(true);
        if (kind == 0) {
            t.setTextColor(0xFFFFFFFF);
            t.setBackground(Ui.gradient(this, 12f, Theme.accent(this), Theme.accentDeep(this)));
            Ui.elev(t, 2);
        } else if (kind == 1) {
            t.setTextColor(dark ? 0xFFC5BAF3 : 0xFF6C4DFF);
            t.setBackground(round(12f, dark ? 0xFF262B3A : 0xFFF4F1FF,
                    Math.max(1, Ui.dp(this, 1)), dark ? 0x33A594F0 : 0xFFDDD3FF));
        } else {
            t.setTextColor(dark ? 0xFFFF8A98 : 0xFFD63349);
            t.setBackground(round(12f, dark ? 0xFF3A2229 : 0xFFFFF6F7,
                    Math.max(1, Ui.dp(this, 1)), dark ? 0x33E03E52 : 0xFFFFDCE1));
        }
        t.setOnClickListener(l);
        return t;
    }

    private LinearLayout.LayoutParams weightBtn(float w, int gapDp) {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, Ui.dp(this, 38), w);
        p.leftMargin = Ui.dp(this, gapDp);
        return p;
    }

    private void paintFilters() {
        boolean dark = Ui.isDark(this);
        String[] keys = {"all", "ux", "perf", "crash", "net"};
        for (int i = 0; i < filterPills.size() && i < keys.length; i++) {
            boolean on = keys[i].equals(filter);
            LinearLayout box = filterPills.get(i);
            TextView lab = filterLabels.get(i);
            lab.setTextColor(on ? 0xFFFFFFFF : (dark ? 0xFF9A93AC : 0xFF6E6590));
            lab.getPaint().setFakeBoldText(true);
            if (on) {
                box.setBackground(Ui.gradient(this, 99f, Theme.accent(this), Theme.accentDeep(this)));
            } else {
                box.setBackground(round(99f, dark ? 0xFF23272F : 0xFFFFFFFF,
                        Math.max(1, Ui.dp(this, 1)), dark ? 0x22FFFFFF : 0xFFE6E0F7));
            }
        }
    }

    private void paintLive() {
        boolean dark = Ui.isDark(this);
        if (livePill == null) return;
        if (live) {
            livePill.setText("● 实时刷新");
            livePill.setTextColor(dark ? 0xFF6BE0A2 : 0xFF16864A);
            livePill.setBackground(round(99f, dark ? 0xFF1E3327 : 0xFFE7F8EE,
                    Math.max(1, Ui.dp(this, 1)), dark ? 0x336BE0A2 : 0xFFCFF0DC));
        } else {
            livePill.setText("⏸ 已暂停");
            livePill.setTextColor(dark ? 0xFFB4ABBF : 0xFF6E6590);
            livePill.setBackground(round(99f, dark ? 0xFF262B3A : 0xFFF4F1FF,
                    Math.max(1, Ui.dp(this, 1)), dark ? 0x22FFFFFF : 0xFFE3DAF3));
        }
    }

    /** 44×25 自绘开关：开=主题色渐变 + 圆点在右，关=灰底 + 圆点在左。 */
    static final class Toggle extends FrameLayout {
        private final GradientDrawable track = new GradientDrawable();
        private final View knob;
        private boolean on;

        Toggle(Activity a, boolean dark) {
            super(a);
            track.setShape(GradientDrawable.OVAL);
            setBackground(track);

            knob = new View(a);
            GradientDrawable kd = new GradientDrawable();
            kd.setShape(GradientDrawable.OVAL);
            kd.setColor(0xFFFFFFFF);
            knob.setBackground(kd);
            FrameLayout.LayoutParams klp =
                    new FrameLayout.LayoutParams(Ui.dp(a, 19), Ui.dp(a, 19));
            klp.gravity = Gravity.CENTER_VERTICAL;
            klp.leftMargin = Ui.dp(a, 3);
            addView(knob, klp);
            set(false, dark);
        }

        boolean isOn() {
            return on;
        }

        void set(boolean on, boolean dark) {
            this.on = on;
            Activity a = (Activity) getContext();
            FrameLayout.LayoutParams klp = (FrameLayout.LayoutParams) knob.getLayoutParams();
            klp.leftMargin = Ui.dp(a, on ? 22 : 3);
            knob.setLayoutParams(klp);
            if (on) {
                track.setColor(Theme.accent(a));
                setElevation(Ui.dp(a, 2));
            } else {
                track.setColor(dark ? 0xFF3A3548 : 0xFFDCD5F0);
                setElevation(0);
            }
        }
    }

    // ------------------------------------------------------------------ 数据

    private void refresh() {
        JSONObject s = Logx.stats();
        long kb = s.optLong("bytes") / 1024;
        String page = s.optString("page");
        String dir = s.optString("dir");
        if (statFiles != null) statFiles.setText(s.optInt("files") + " 个");
        if (statSize != null) statSize.setText(kb + " KB");
        if (statDrop != null) statDrop.setText(s.optLong("dropped") + " 条");
        if (metaVer != null) metaVer.setText("v" + AppConfig.VERSION_NAME
                + " (" + AppConfig.VERSION_CODE + ")");
        if (metaPage != null) metaPage.setText(TextUtils.isEmpty(page) ? "—" : page);
        if (sessionTxt != null) sessionTxt.setText("会话 " + s.optString("session"));
        if (pathText != null) {
            pathText.setText(dir);
            pathText.setTag(dir);
        }

        List<String> lines = filtered(Logx.recent(40));
        if (painted && lines.equals(shown)) return;   // 一条新记录都没有：不碰任何 View
        boolean atTop = scrollView == null || scrollView.getScrollY() <= Ui.dp(this, 4);
        java.util.Set<String> before = new java.util.HashSet<>(shown);
        shown.clear();
        shown.addAll(lines);
        painted = true;
        if (scrollView != null && !atTop) {
            final int keep = scrollView.getScrollY();
            listBox.post(new Runnable() {
                @Override
                public void run() {
                    if (scrollView != null) scrollView.scrollTo(0, keep);
                }
            });
        }
        int animCount = 0;
        listBox.removeAllViews();
        if (lines.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("all".equals(filter)
                    ? "还没有日志。正常使用一会儿，崩溃 / 卡顿 / 网络失败会自动记进来。"
                    : "这个类别下暂时没有记录，切「全部」看别的。");
            empty.setTextSize(12);
            empty.setTextColor(Ui.textTertiary(this));
            empty.setPadding(Ui.dp(this, 4), Ui.dp(this, 12), Ui.dp(this, 4), Ui.dp(this, 4));
            listBox.addView(empty);
            return;
        }
        for (final String line : lines) {
            View v = row(line);
            listBox.addView(v);
            if (animCount < 3 && !before.contains(line)) {
                v.setAlpha(0f);
                v.setTranslationY(-Ui.dp(this, 10));
                v.animate().alpha(1f).translationY(0f).setDuration(200)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                animCount++;
            }
        }
    }

    /** 按当前筛选挑行：只解析 cat，不碰整行。 */
    private List<String> filtered(List<String> src) {
        if ("all".equals(filter)) return src;
        List<String> out = new java.util.ArrayList<>();
        for (String line : src) {
            try {
                String cat = new JSONObject(line).optString("cat");
                if (filter.equals(cat)) out.add(line);
            } catch (Throwable ignored) {
            }
        }
        return out;
    }

    /** 一条日志就一张紧凑卡：级别标 + 模块 + 事件 + 时间 / 一句说明 / 正文（延迟单独挂胶囊）。 */
    private View row(final String line) {
        boolean dark = Ui.isDark(this);
        String t = "";
        String lvl = "";
        String cat = "";
        String ev = "";
        String msg = "";
        try {
            JSONObject o = new JSONObject(line);
            t = hms(o.optString("t"));
            lvl = o.optString("lvl");
            cat = o.optString("cat");
            ev = o.optString("ev");
            msg = o.optString("msg");
        } catch (Throwable ignored) {
        }

        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(Ui.dp(this, 12), Ui.dp(this, 10), Ui.dp(this, 12), Ui.dp(this, 10));
        r.setBackground(round(15f, dark ? 0xFF1D2229 : 0xFFFFFFFF,
                Math.max(1, Ui.dp(this, 1)), dark ? 0x1FFFFFFF : 0xFFECE7FB));
        Ui.elev(r, 1);
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(-1, -2);
        rp.bottomMargin = Ui.dp(this, 8);
        r.setLayoutParams(rp);
        Anim.press(r, 0.99f);

        // 第一行：级别标 + 模块 + 事件名 + 时间（时间靠右）
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.setPadding(0, 0, 0, Ui.dp(this, 5));
        r.addView(top);

        boolean warn = "WARN".equals(lvl);
        boolean err = "ERROR".equals(lvl) || Logx.CRASH.equals(cat);
        TextView tag = new TextView(this);
        tag.setText(TextUtils.isEmpty(lvl) ? "LOG" : lvl);
        tag.setTextSize(10f);
        tag.setTypeface(Typeface.MONOSPACE);
        tag.setIncludeFontPadding(false);
        tag.getPaint().setFakeBoldText(true);
        tag.setGravity(Gravity.CENTER);
        tag.setLetterSpacing(0.02f);
        if (err) {
            tag.setTextColor(dark ? 0xFFFF8A98 : 0xFFD63349);
            tag.setBackground(round(6f, dark ? 0xFF3A2229 : 0xFFFFECEE, 0, 0));
        } else if (warn) {
            tag.setTextColor(dark ? 0xFFE8C97A : 0xFFB96B06);
            tag.setBackground(round(6f, dark ? 0xFF3A3320 : 0xFFFFF2D8, 0, 0));
        } else {
            tag.setTextColor(dark ? 0xFFC5BAF3 : 0xFF5B45D6);
            tag.setBackground(round(6f, dark ? 0xFF2A2740 : 0xFFEDE9FF, 0, 0));
        }
        tag.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
        LinearLayout.LayoutParams tlpp = new LinearLayout.LayoutParams(-2, -2);
        tlpp.rightMargin = Ui.dp(this, 6);
        top.addView(tag, tlpp);

        TextView mod = new TextView(this);
        mod.setText(catCn(cat));
        mod.setTextSize(12f);
        mod.getPaint().setFakeBoldText(true);
        mod.setSingleLine(true);
        mod.setTextColor(dark ? 0xFFEDEAF6 : 0xFF2B2445);
        top.addView(mod);

        TextView evt = new TextView(this);
        evt.setText(ev);
        evt.setTextSize(11.5f);
        evt.setTypeface(Typeface.MONOSPACE);
        evt.setSingleLine(true);
        evt.setEllipsize(TextUtils.TruncateAt.END);
        evt.setMaxWidth(Ui.dp(this, 120));
        evt.setTextColor(dark ? 0xFF9A93AC : 0xFF6E6685);
        LinearLayout.LayoutParams ep = new LinearLayout.LayoutParams(-2, -2);
        ep.leftMargin = Ui.dp(this, 6);
        top.addView(evt, ep);

        TextView tm = new TextView(this);
        tm.setText(t);
        tm.setTextSize(10.5f);
        tm.setTypeface(Typeface.MONOSPACE);
        tm.setSingleLine(true);
        tm.setGravity(Gravity.END);
        tm.setTextColor(dark ? 0xFF8A82A3 : 0xFF9E96B5);
        tm.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        top.addView(tm);

        // 第二行：一句人话说明（LogExplain.brief）
        String cn = LogExplain.brief(line);
        if (!TextUtils.isEmpty(cn)) {
            TextView ds = new TextView(this);
            ds.setText(cn);
            ds.setTextSize(11.5f);
            ds.setTextColor(dark ? 0xFF9A93AC : 0xFF857D9B);
            ds.setLineSpacing(Ui.dp(this, 1), 1.35f);
            ds.setMaxLines(2);
            ds.setEllipsize(TextUtils.TruncateAt.END);
            ds.setPadding(0, 0, 0, Ui.dp(this, 4));
            r.addView(ds);
        }

        // 第三行：正文，末尾的「xxms」拎出来做成延迟胶囊
        String[] split = splitLatency(msg);
        LinearLayout mainRow = new LinearLayout(this);
        mainRow.setOrientation(LinearLayout.HORIZONTAL);
        mainRow.setGravity(Gravity.TOP);
        r.addView(mainRow);

        TextView m = new TextView(this);
        m.setText(split[0]);
        boolean longMsg = split[0].length() > 60 || Logx.PERF.equals(cat);
        m.setTextSize(longMsg ? 12.5f : 13f);
        m.setTextColor(dark ? 0xFFD8D2E6 : 0xFF1F1935);
        if (!longMsg) m.getPaint().setFakeBoldText(true);
        m.setLineSpacing(Ui.dp(this, 2), 1.45f);
        m.setMaxLines(3);
        m.setEllipsize(TextUtils.TruncateAt.END);
        m.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        mainRow.addView(m);

        if (!split[1].isEmpty()) {
            double ms = 0;
            try {
                ms = Double.parseDouble(split[1]);
            } catch (Throwable ignored) {
            }
            boolean slow = ms > 16;
            TextView lat = new TextView(this);
            lat.setText(split[1] + "ms" + (slow ? " · 慢 >16ms" : ""));
            lat.setTextSize(11f);
            lat.setIncludeFontPadding(false);
            lat.setSingleLine(true);
            lat.getPaint().setFakeBoldText(true);
            lat.setGravity(Gravity.CENTER);
            if (slow) {
                lat.setTextColor(dark ? 0xFFE8C97A : 0xFFB96B06);
                lat.setBackground(round(6f, dark ? 0xFF3A3320 : 0xFFFFF2D8, 0, 0));
            } else {
                lat.setTextColor(dark ? 0xFFC5BAF3 : 0xFF6C4DFF);
                lat.setBackground(round(6f, dark ? 0xFF2A2740 : 0xFFEFEAFF, 0, 0));
            }
            lat.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
            LinearLayout.LayoutParams latp = new LinearLayout.LayoutParams(-2, -2);
            latp.leftMargin = Ui.dp(this, 5);
            mainRow.addView(lat, latp);
        }

        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                LogDetailSheet.show(LogActivity.this, line);
            }
        });
        return r;
    }

    /** 把正文里第一个「12ms / 23.5ms」拎出来，返回 [剩下的正文, 毫秒数或空]。 */
    private static String[] splitLatency(String msg) {
        if (TextUtils.isEmpty(msg)) return new String[]{"", ""};
        java.util.regex.Matcher mm = java.util.regex.Pattern
                .compile("(?<![\\d.])(\\d+(?:\\.\\d+)?)ms")
                .matcher(msg);
        if (!mm.find()) return new String[]{msg, ""};
        String num = mm.group(1);
        String rest = (msg.substring(0, mm.start()) + msg.substring(mm.end())).trim();
        rest = rest.replace("  ", " ").replace(" ·· ", " · ");
        if (rest.endsWith("·") || rest.endsWith(",")) rest = rest.substring(0, rest.length() - 1).trim();
        return new String[]{rest, num};
    }

    /** HH:mm:ss（列表只给时间，日期去详情里看）。 */
    private String hms(String iso) {
        String full = cst(iso);
        if (full == null) return "";
        int sp = full.indexOf(' ');
        return sp > 0 && full.length() > sp + 1 ? full.substring(sp + 1) : full;
    }

    private static final SimpleDateFormat UTC_IN =
            new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
    private static final SimpleDateFormat CST_OUT =
            new SimpleDateFormat("MM-dd HH:mm:ss", Locale.US);

    static {
        // 磁盘里存的是 UTC（字段兼容，不改格式），只在界面上换成中国时间显示
        UTC_IN.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
        CST_OUT.setTimeZone(java.util.TimeZone.getTimeZone("Asia/Shanghai"));
    }

    private String cst(String iso) {
        if (iso == null || iso.length() < 20) return iso == null ? "" : iso;
        try {
            Date d = UTC_IN.parse(iso);
            if (d != null) return CST_OUT.format(d);
        } catch (Throwable ignored) {
        }
        return iso.length() >= 19 ? iso.substring(11, 19) : iso;
    }

    private String catCn(String cat) {
        if (Logx.CRASH.equals(cat)) return "崩溃";
        if (Logx.PERF.equals(cat)) return "性能";
        if (Logx.NET.equals(cat)) return "网络";
        if (Logx.UX.equals(cat)) return "操作";
        return cat;
    }

    private int colorOf(String lvl, String cat) {
        if ("ERROR".equals(lvl) || Logx.CRASH.equals(cat)) return 0xFFE5484D;
        if ("WARN".equals(lvl)) return 0xFFE0A106;
        return Ui.textSecondary(this);
    }

    private String pretty(String line) {
        try {
            return new JSONObject(line).toString(2);
        } catch (Throwable t) {
            return line;
        }
    }

    private void copyRecent() {
        StringBuilder sb = new StringBuilder();
        for (String l : Logx.recent(20)) sb.append(l).append('\n');
        android.content.ClipboardManager cm =
                (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
        if (cm != null) {
            cm.setPrimaryClip(android.content.ClipData.newPlainText("xunliu-log", sb.toString()));
            Tip.show(this, "最近 20 条已复制，可直接粘贴发给作者");
        }
    }

    private void shareReport() {
        File zip = Logx.report(this);
        if (zip == null || !zip.exists()) {
            Tip.show(this, "生成诊断包失败，请稍后再试", true);
            return;
        }
        try {
            android.net.Uri uri = androidx.core.content.FileProvider.getUriForFile(
                    this, getPackageName() + ".fileprovider", zip);
            Intent i = new Intent(Intent.ACTION_SEND);
            i.setType("application/zip");
            i.putExtra(Intent.EXTRA_STREAM, uri);
            i.putExtra(Intent.EXTRA_SUBJECT, "迅流下载诊断包 " + AppConfig.VERSION_NAME);
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            startActivity(Intent.createChooser(i, "把诊断包发给作者"));
        } catch (Throwable t) {
            Tip.show(this, "分享失败：" + t.getClass().getSimpleName()
                    + "（文件在 " + zip.getAbsolutePath() + "）", true);
        }
    }
}
