package com.xunliu.downloader;

import android.content.Intent;
import android.graphics.Typeface;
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
    private TextView statText;
    private TextView swAll, swDetail, swJank;
    private ScrollView scrollView;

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
        if (!Auth.gate(this)) return;
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        Logx.init(this);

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
        box.setPadding(Ui.dp(this, 18), Ui.dp(this, 14), Ui.dp(this, 18), Ui.dp(this, 40));
        scroll.addView(box, new ScrollView.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        // 顶栏
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26);
        back.setGravity(Gravity.CENTER);
        back.setTextColor(Ui.textPrimary(this));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));
        TextView title = new TextView(this);
        title.setText("系统日志");
        title.setTextSize(19);
        title.setTypeface(null, Typeface.BOLD);
        title.setTextColor(Ui.textPrimary(this));
        LinearLayout.LayoutParams tp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        tp.leftMargin = Ui.dp(this, 8);
        bar.addView(title, tp);
        box.addView(bar);

        TextView sub = new TextView(this);
        sub.setText("崩溃 / 卡顿 / 操作 / 网络 四类，JSON Lines 结构化，只存本机、写入前已脱敏");
        sub.setTextSize(11);
        sub.setTextColor(Ui.textTertiary(this));
        sub.setPadding(Ui.dp(this, 2), Ui.dp(this, 6), 0, Ui.dp(this, 12));
        box.addView(sub);

        // 开关卡
        LinearLayout sw = card();
        sw.addView(label("记录开关"));
        swAll = switchRow(sw, "日志总开关");
        swDetail = switchRow(sw, "详细记录（把操作步骤也落盘，复现卡顿时再开）");
        swJank = switchRow(sw, "卡顿监测（帧耗时 / 疑似 ANR，开销很小）");
        paintSwitches();
        box.addView(sw);

        // 统计 + 操作
        LinearLayout st = card();
        st.addView(label("本机占用与最近事件"));
        statText = new TextView(this);
        statText.setTextSize(12);
        statText.setTextColor(Ui.textSecondary(this));
        statText.setLineSpacing(Ui.dp(this, 3), 1f);
        st.addView(statText);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setPadding(0, Ui.dp(this, 12), 0, 0);
        btns.addView(btn("生成诊断包", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // ui.click（INFO）：用户点了「生成诊断包」——这条很关键，作者收到的 zip 一定对得上这次点击
                Track.click("LogActivity", "生成诊断包");
                shareReport();
            }
        }), weight());
        btns.addView(btn("复制最近记录", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyRecent();
            }
        }), weight());
        btns.addView(btn("清空", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Logx.clear();
                refresh();
                Tip.show(LogActivity.this, "已清空本机日志", true);
            }
        }), weight());
        st.addView(btns);
        box.addView(st);

        // 日志列表
        LinearLayout ls = card();
        ls.addView(label("最近记录 · 中国时间（新的在最上面，每秒自动刷新；点一条看完整 JSON）"));
        listBox = new LinearLayout(this);
        listBox.setOrientation(LinearLayout.VERTICAL);
        ls.addView(listBox);
        box.addView(ls);

        TextView note = new TextView(this);
        note.setText("脱敏规则：手机号 138****1234、邮箱 w***@x.com、token / 密码 / cookie 整值替换为 <redacted>；"
                + "URL 只记域名和路径，不记 query。日志不会自动上传，只有你点「生成诊断包」并分享，作者才拿得到。");
        note.setTextSize(10.5f);
        note.setTextColor(Ui.textTertiary(this));
        note.setLineSpacing(Ui.dp(this, 2), 1f);
        note.setPadding(Ui.dp(this, 4), Ui.dp(this, 14), Ui.dp(this, 4), 0);
        box.addView(note);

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

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(this);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(Ui.glass(this, 22f));
        c.setPadding(Ui.dp(this, 16), Ui.dp(this, 14), Ui.dp(this, 16), Ui.dp(this, 16));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        p.bottomMargin = Ui.dp(this, 12);
        c.setLayoutParams(p);
        return c;
    }

    private TextView label(String s) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(11);
        t.setTypeface(null, Typeface.BOLD);
        t.setTextColor(Ui.textTertiary(this));
        t.setPadding(0, 0, 0, Ui.dp(this, 8));
        return t;
    }

    private TextView switchRow(LinearLayout parent, final String name) {
        final TextView t = new TextView(this);
        t.setTextSize(13);
        t.setPadding(0, Ui.dp(this, 9), 0, Ui.dp(this, 9));
        parent.addView(t);
        t.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // ui.click（INFO）：设置页里的开关被点了（文案里带开关名，已脱敏）
                Track.click("LogActivity", name);
                if (name.startsWith("日志总开关")) {
                    boolean on = !Logx.enabled();
                    Logx.setEnabled(on);
                    Tip.show(LogActivity.this, on ? "日志已开启" : "日志已关闭（一条都不写）");
                } else if (name.startsWith("详细记录")) {
                    boolean on = !Logx.detail();
                    Logx.setDetail(on);
                    Tip.show(LogActivity.this, on ? "已开启详细记录：操作步骤也会落盘" : "已关闭详细记录：只留 WARN / ERROR");
                } else {
                    boolean on = !Prefs.jankWatch(LogActivity.this);
                    Prefs.setJankWatch(LogActivity.this, on);
                    Tip.show(LogActivity.this, on ? "已开启卡顿监测（下次启动生效）" : "已关闭卡顿监测");
                }
                paintSwitches();
            }
        });
        return t;
    }

    private void paintSwitches() {
        paint(swAll, "日志总开关", Logx.enabled());
        paint(swDetail, "详细记录", Logx.detail());
        paint(swJank, "卡顿监测", Prefs.jankWatch(this));
    }

    private void paint(TextView t, String name, boolean on) {
        if (t == null) return;
        t.setText(name + " · " + (on ? "已开启" : "已关闭") + "（点一下" + (on ? "关闭" : "开启") + "）");
        t.setTextColor(on ? Ui.col(this, R.color.accent) : Ui.textSecondary(this));
    }

    private TextView btn(String s, boolean primary, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(12);
        t.setGravity(Gravity.CENTER);
        t.setPadding(0, Ui.dp(this, 11), 0, Ui.dp(this, 11));
        t.setTextColor(primary ? 0xFFFFFFFF : Ui.textSecondary(this));
        t.setBackground(primary ? Ui.gradient(this, 12f, 0xFF5B93F8, 0xFF3B7BF6) : Ui.subtle(this, 12f));
        t.setOnClickListener(l);
        return t;
    }

    private LinearLayout.LayoutParams weight() {
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        p.rightMargin = Ui.dp(this, 6);
        return p;
    }

    // ------------------------------------------------------------------ 数据

    private void refresh() {
        JSONObject s = Logx.stats();
        long kb = s.optLong("bytes") / 1024;
        statText.setText("版本 v" + AppConfig.VERSION_NAME + "（" + AppConfig.VERSION_CODE + "）· 会话 "
                + s.optString("session") + "\n"
                + "日志文件 " + s.optInt("files") + " 个 · 占用 " + kb + " KB · 丢弃 "
                + s.optLong("dropped") + " 条（队列满时）\n"
                + "当前页面 " + s.optString("page") + "\n"
                + "目录 " + s.optString("dir"));

        List<String> lines = Logx.recent(40);
        if (painted && lines.equals(shown)) return;   // 一条新记录都没有：不碰任何 View
        boolean atTop = scrollView == null || scrollView.getScrollY() <= Ui.dp(this, 4);
        java.util.Set<String> before = new java.util.HashSet<>(shown);
        shown.clear();
        shown.addAll(lines);
        painted = true;
        if (scrollView != null && !atTop) {
            // 用户正翻着旧记录：重画后把位置还原，不要把人拽走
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
            empty.setText("还没有日志。正常使用一会儿，崩溃 / 卡顿 / 网络失败会自动记进来。");
            empty.setTextSize(12);
            empty.setTextColor(Ui.textTertiary(this));
            empty.setPadding(0, Ui.dp(this, 8), 0, Ui.dp(this, 4));
            listBox.addView(empty);
            return;
        }
        for (final String line : lines) {
            View v = row(line);
            listBox.addView(v);
            // 只给「这次新出现的」前几条播一下从上方滑入 + 淡入，旧的安安静静待着
            if (animCount < 3 && !before.contains(line)) {
                v.setAlpha(0f);
                v.setTranslationY(-Ui.dp(this, 10));
                v.animate().alpha(1f).translationY(0f).setDuration(200)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator()).start();
                animCount++;
            }
        }
    }

    private View row(final String line) {
        String t = "";
        String lvl = "";
        String cat = "";
        String ev = "";
        String msg = "";
        try {
            JSONObject o = new JSONObject(line);
            String iso = o.optString("t");
            t = cst(iso);
            lvl = o.optString("lvl");
            cat = o.optString("cat");
            ev = o.optString("ev");
            msg = o.optString("msg");
        } catch (Throwable ignored) {
        }
        LinearLayout r = new LinearLayout(this);
        r.setOrientation(LinearLayout.VERTICAL);
        r.setPadding(Ui.dp(this, 10), Ui.dp(this, 8), Ui.dp(this, 10), Ui.dp(this, 8));
        r.setBackground(Ui.subtle(this, 12f));
        LinearLayout.LayoutParams rp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        rp.bottomMargin = Ui.dp(this, 6);
        r.setLayoutParams(rp);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView tag = new TextView(this);
        tag.setText(catCn(cat) + " · " + lvl);
        tag.setTextSize(10);
        tag.setPadding(Ui.dp(this, 6), Ui.dp(this, 2), Ui.dp(this, 6), Ui.dp(this, 2));
        tag.setTextColor(colorOf(lvl, cat));
        tag.setBackground(Ui.chip(this, 9f));
        head.addView(tag);
        TextView tm = new TextView(this);
        // 事件名后面跟一句中文，小白也能一眼看出这条日志是干什么的
        String cn = LogExplain.brief(line);
        tm.setText(cn.isEmpty() ? (t + " · " + ev) : (t + " · " + ev + " · " + cn));
        tm.setTextSize(10);
        tm.setTextColor(Ui.textTertiary(this));
        tm.setPadding(Ui.dp(this, 8), 0, 0, 0);
        head.addView(tm);
        r.addView(head);

        TextView m = new TextView(this);
        m.setText(msg);
        m.setTextSize(12);
        m.setTextColor(Ui.textSecondary(this));
        m.setPadding(0, Ui.dp(this, 4), 0, 0);
        m.setMaxLines(3);
        m.setEllipsize(TextUtils.TruncateAt.END);
        r.addView(m);

        r.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 详情页：先给人话说明（是什么事、每个字段什么意思），下面再放原始 JSON 供抠细节
                String cn = LogExplain.explain(line);
                MenuSheet.text(LogActivity.this, "日志详情",
                        (cn.isEmpty() ? "" : cn + "\n\n—— 原始 JSON ——\n") + pretty(line));
            }
        });
        return r;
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
