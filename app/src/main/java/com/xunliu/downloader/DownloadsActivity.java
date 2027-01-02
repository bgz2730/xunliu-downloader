package com.xunliu.downloader;

import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;

import java.io.File;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 下载任务页。
 * 这里刻意不用 RecyclerView：之前点通知栏进来偶发
 * 「Cannot call this method while RecyclerView is computing a layout」闪退，
 * 任务数量本来就不多，直接 ScrollView + 手动铺行，彻底避开那类崩溃。
 *
 * 2.30.217：照 ui-preview-d.html 整页重做 ——
 * 顶栏「圆底 ← + 19sp 标题 + 清空完成胶囊」、路径条、三枚带计数的筛选 pill、
 * 带环形百分比的任务卡（线程矩阵在里面）、已完成小区、底部悬浮迷你条 + 助手胶囊，
 * 空态换成 112dp 圆环 + 两枚引导按钮 + 三个能力 chip。
 */
public class DownloadsActivity extends AppCompatActivity implements DownloadEngine.Listener {

    /** 三个筛选维度：全部 / 下载中（含暂停、排队、失败）/ 已完成。 */
    private static final String F_ALL = "all";
    private static final String F_RUN = "run";
    private static final String F_DONE = "done";

    private DownloadEngine engine;
    private LinearLayout list;
    private LinearLayout filters;
    private View empty;
    private View clearDone;
    private boolean building = false;

    private String filter = F_ALL;
    private int cntAll = 0;
    private int cntRun = 0;
    private int cntDone = 0;
    /** 当前铺出来的「活任务行」指纹（id:状态），跟 sync() 比对用；一变就整页重建。 */
    private String rowSig = "";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        try {
            setup();
        } catch (Throwable t) {
            // 兜底：真出意外也只提示一句、退回上一页，绝不让整个应用被系统杀掉
            try {
                java.io.File dir = getExternalFilesDir(null);
                if (dir != null) {
                    java.io.File f = new java.io.File(dir, "downloads-page-error.txt");
                    java.io.FileWriter w = new java.io.FileWriter(f, true);
                    w.write("\n--- " + new java.util.Date() + "\n");
                    java.io.StringWriter sw = new java.io.StringWriter();
                    t.printStackTrace(new java.io.PrintWriter(sw));
                    w.write(sw.toString());
                    w.close();
                }
            } catch (Throwable ignored) {
            }
            Tip.show(this, "下载页打不开，已记录日志，请回上一页重试", true);
            finish();
        }
    }

    private void setup() {
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_downloads);
        Backdrop.install(this);
        Ui.bars(this, Prefs.dark(this));
        engine = DownloadEngine.get(this);

        final View bar = findViewById(R.id.bar);
        final View content = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(content,
                new androidx.core.view.OnApplyWindowInsetsListener() {
                    @Override
                    public androidx.core.view.WindowInsetsCompat onApplyWindowInsets(
                            View v, androidx.core.view.WindowInsetsCompat insets) {
                        androidx.core.graphics.Insets b = insets.getInsets(
                                androidx.core.view.WindowInsetsCompat.Type.systemBars()
                                        | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                        bar.setPadding(Ui.dp(DownloadsActivity.this, 16),
                                b.top + Ui.dp(DownloadsActivity.this, 2),
                                Ui.dp(DownloadsActivity.this, 16),
                                Ui.dp(DownloadsActivity.this, 8));
                        return insets;
                    }
                });
        ViewCompat.requestApplyInsets(content);

        list = findViewById(R.id.list);
        filters = findViewById(R.id.filters);
        empty = findViewById(R.id.empty);
        clearDone = findViewById(R.id.clearDone);

        // 路径条 2.30.460：原来写死「📁 Download/迅流下载/」，但右边「打开目录」实际开的是
        // OutDir.root（Android/data/<包>/files/Download/迅流输出/），写 A 开 B 对不上。
        // 现在按真实目录算显示：去掉 /storage/emulated/0/ 前缀，过长由 XML ellipsize=middle 截。
        TextView sumDir = (TextView) findViewById(R.id.sumDir);
        if (sumDir != null) {
            String shown = "Download/迅流输出/";
            try {
                String p = OutDir.root(this).getAbsolutePath();
                String pre = "/storage/emulated/0/";
                if (p.startsWith(pre)) p = p.substring(pre.length());
                if (!p.endsWith("/")) p += "/";
                shown = p;
            } catch (Throwable ignored) {
            }
            sumDir.setText("📁 " + shown);
        }
        View pathOpen = findViewById(R.id.pathOpen);
        if (pathOpen != null) {
            pathOpen.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openDir();
                }
            });
        }

        View go = findViewById(R.id.emptyGo);
        if (go != null) {
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();   // 回商店首页
                }
            });
        }
        View dir = findViewById(R.id.emptyDir);
        if (dir != null) {
            dir.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    openDir();
                }
            });
        }

        View back = findViewById(R.id.back);
        if (back != null) {
            back.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();
                }
            });
        }
        if (clearDone != null) {
            clearDone.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    // 2.30.460：没有已完成项时这颗钮只是半透明摆着，原来照样能点，
                    // 一点就把下载通知全清掉。这里加闸，没完成项直接不响应。
                    if (cntDone <= 0) return;
                    engine.clearFinished();
                    Notify.clear(DownloadsActivity.this);
                    rebuild();
                }
            });
        }
        paintChrome();
        rebuild();
        Anim.pageIn(this);
    }

    /** 静态壳子配色：路径条 / 空态圆环 / 圆底返回钮 / 悬浮条的底和边。 */
    private void paintChrome() {
        boolean dark = Prefs.dark(this);
        // 返回钮：稿里 32dp 白圆 + 1px 边
        View back = findViewById(R.id.back);
        if (back != null) {
            back.setBackground(round(99f, dark ? 0xFF23272F : 0xFFFFFFFF,
                    Ui.dp(this, 1f), dark ? 0x24FFFFFF : 0xFFE6DFF2));
            back.setPadding(Ui.dp(this, 7), Ui.dp(this, 7), Ui.dp(this, 7), Ui.dp(this, 7));
        }

        // 路径条
        View pathBar = sumDirParent();
        if (pathBar != null) {
            pathBar.setBackground(round(12f, dark ? 0xFF1D2229 : 0xFFFFFFFF,
                    Ui.dp(this, 1f), dark ? 0x1FFFFFFF : 0xFFEBE4F4));
        }

        // 空态：112dp 圆环 + 内层 56dp 浅紫方块
        View ring = findViewById(R.id.empty);
        if (ring != null && ring instanceof LinearLayout) {
            LinearLayout col = (LinearLayout) ring;
            View holder = col.getChildCount() > 0 ? col.getChildAt(0) : null;
            if (holder != null) {
                holder.setBackground(round(999f, dark ? 0xFF1D2229 : 0xFFFFFFFF,
                        Ui.dp(this, 1f), dark ? 0x1FFFFFFF : 0xFFEBE2F7));
                Ui.elev(holder, 2);
                if (holder instanceof android.view.ViewGroup
                        && ((android.view.ViewGroup) holder).getChildCount() > 0) {
                    View icoBox = ((android.view.ViewGroup) holder).getChildAt(0);
                    icoBox.setBackground(round(18f, dark ? 0xFF262B3A : 0xFFF1ECFC, 0, 0));
                    Ui.clipRound(icoBox, 18f);
                }
            }
        }

        // 空态主钮：稿里 40dp、13dp 圆角、渐变
        View emptyGo = findViewById(R.id.emptyGo);
        if (emptyGo != null) {
            emptyGo.setBackground(Ui.gradient(this, 13f,
                    Theme.accent(this), Theme.accentDeep(this)));
            Ui.elev(emptyGo, 2);
        }
        // 空态次钮：白底 1px 13dp
        View emptyDir = findViewById(R.id.emptyDir);
        if (emptyDir != null) {
            emptyDir.setBackground(round(13f, dark ? 0xFF23272F : 0xFFFFFFFF,
                    Ui.dp(this, 1f), dark ? 0x24FFFFFF : 0xFFE3DAF2));
        }
        // 三个能力 chip：白底 1px 99 圆
        View emptyBox = findViewById(R.id.empty);
        if (emptyBox instanceof LinearLayout) {
            LinearLayout col = (LinearLayout) emptyBox;
            View tips = col.getChildCount() > 0 ? col.getChildAt(col.getChildCount() - 1) : null;
            if (tips instanceof LinearLayout) {
                LinearLayout tipRow = (LinearLayout) tips;
                for (int i = 0; i < tipRow.getChildCount(); i++) {
                    View chip = tipRow.getChildAt(i);
                    chip.setBackground(round(99f, dark ? 0xFF23272F : 0xFFFFFFFF,
                            Ui.dp(this, 1f), dark ? 0x1FFFFFFF : 0xFFEBE3F6));
                }
            }
        }

    }

    /** 路径条那行（sumDir 的父容器）。找一次就够了。 */
    private View sumDirParent() {
        View v = findViewById(R.id.sumDir);
        return v == null ? null : (View) v.getParent();
    }

    private android.graphics.drawable.GradientDrawable round(float dp, int fill, int strokeW, int stroke) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(this, dp));
        g.setColor(fill);
        if (strokeW > 0 && stroke != 0) g.setStroke(strokeW, stroke);
        return g;
    }

    /** 打开下载目录：走 OutDir 那套「文件夹 URI → 文件管理器，不行退路径」的兜底。 */
    private void openDir() {
        File dir = OutDir.root(this);
        String fallback = OutDir.openFolder(this, dir);
        if (fallback != null) Tip.show(this, "文件管理器没接住，路径：" + fallback);
    }

    /** 三枚筛选 pill：全部 / 下载中 / 已完成，每枚右侧挂计数。 */
    private void buildFilters() {
        if (filters == null) return;
        filters.removeAllViews();
        String[] keys = {F_ALL, F_RUN, F_DONE};
        String[] labels = {"全部", "下载中", "已完成"};
        int[] nums = {cntAll, cntRun, cntDone};
        boolean dark = Prefs.dark(this);
        int accent = Theme.accent(this);
        int accentDeep = Theme.accentDeep(this);
        for (int i = 0; i < keys.length; i++) {
            final String key = keys[i];
            boolean on = key.equals(filter);
            LinearLayout pill = new LinearLayout(this);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setPadding(Ui.dp(this, 11), 0, Ui.dp(this, 11), 0);
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(this, 28));
            if (i > 0) plp.leftMargin = Ui.dp(this, 6);
            pill.setLayoutParams(plp);
            if (on) {
                pill.setBackground(Ui.gradient(this, 99f, accent, accentDeep));
                if (!dark) pill.setElevation(Ui.dp(this, 2f));
            } else {
                pill.setBackground(round(99f, dark ? 0xFF23272F : 0xFFFFFFFF,
                        Ui.dp(this, 1f), dark ? 0x24FFFFFF : 0xFFE6DFF2));
            }

            TextView lab = new TextView(this);
            lab.setText(labels[i]);
            lab.setTextSize(11f);
            lab.setSingleLine(true);
            lab.setIncludeFontPadding(false);
            lab.setTextColor(on ? 0xFFFFFFFF : (dark ? 0xFFB9B2C7 : 0xFF6E657F));
            if (on) lab.getPaint().setFakeBoldText(true);
            pill.addView(lab);

            TextView n = new TextView(this);
            n.setText(String.valueOf(nums[i]));
            n.setTextSize(10f);
            n.setSingleLine(true);
            n.setIncludeFontPadding(false);
            n.setGravity(Gravity.CENTER);
            n.getPaint().setFakeBoldText(true);
            n.setPadding(Ui.dp(this, 5), Ui.dp(this, 1), Ui.dp(this, 5), Ui.dp(this, 1));
            if (on) {
                n.setTextColor(0xFFFFFFFF);
                n.setBackground(Ui.solid(this, 99f, 0x38FFFFFF));
            } else {
                n.setTextColor(dark ? 0xFFC7BEF5 : 0xFF6654DB);
                n.setBackground(Ui.solid(this, 99f, dark ? 0xFF2F3442 : 0xFFF0EBFA));
            }
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            nlp.leftMargin = Ui.dp(this, 4);
            pill.addView(n, nlp);

            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (key.equals(filter)) return;
                    filter = key;
                    com.xunliu.downloader.log.Track.click("Downloads", "筛选 " + key);
                    rebuild();
                }
            });
            filters.addView(pill);
        }
    }

    private final TaskAdapter.Callback cb = new TaskAdapter.Callback() {
        @Override
        public void onAction(Task t) {
            switch (t.status) {
                case Task.RUNNING:
                    engine.pause(t);
                    break;
                case Task.DONE:
                    open(t);
                    break;
                default:
                    engine.resume(t);
                    break;
            }
            rebuild();
        }

        @Override
        public void onDelete(Task t) {
            engine.remove(t);
            rebuild();
        }

        @Override
        public void onLongPress(Task t) {
            if (t == null) return;
            try {
                // 2.30.369：长按菜单从系统 AlertDialog 换成统一玻璃小窗
                final boolean running = t.status == Task.RUNNING;
                MenuSheet.show(DownloadsActivity.this, t.name,
                        new String[]{running ? "暂停（进度保留，可续传）" : "继续下载（进度保留，可续传）",
                                "取消下载并删除文件"},
                        new MenuSheet.Pick() {
                            @Override
                            public void onPick(int which) {
                                if (which == 0) {
                                    // 2.30.460：原来不看状态一律 pause，暂停/失败/排队中的任务长按点第一项
                                    // 显示的是「暂停」且什么都不发生；现在在跑的才暂停，其余走续传。
                                    if (running) engine.pause(t);
                                    else engine.resume(t);
                                } else {
                                    // 取消：掐连接 + 摘任务 + 删半截文件
                                    engine.cancel(t, "user_longpress");
                                }
                                rebuild();
                            }
                        });
            } catch (Throwable ignored) {
            }
        }

        @Override
        public void onOpen(Task t) {
            if (t.status == Task.DONE) open(t);
            else if (t.status == Task.RUNNING) engine.pause(t);
            else engine.resume(t);
            rebuild();
        }
    };

    /** 任务 id → 行 View。有了它，进度刷新只改文字和进度环，不再整页重建。 */
    private final java.util.LinkedHashMap<String, View> rows = new java.util.LinkedHashMap<>();

    /** 当前筛选下这条任务该不该出现在「活任务」区。 */
    private boolean match(String f, Task t) {
        if (t == null) return false;
        if (F_ALL.equals(f)) return true;
        if (F_RUN.equals(f)) return t.status != Task.DONE;
        return t.status == Task.DONE;
    }

    /**
     * 重新铺行：先清空再逐个 inflate，任何时刻都不存在「排版中改数据」。
     * 只在「任务增删 / 状态迁移 / 换筛选」时走这里，进度刷新走 sync()。
     * 2.30.217：已完成的任务从主列挪到下面的「已完成」小区，用小卡显示。
     */
    private void rebuild() {
        try {
            rebuildInner();
        } catch (Throwable e) {
            try {
                com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                        "dl.page.rebuild", "下载页重建抛异常（已兜住）", e);
            } catch (Throwable ignored) {
            }
        } finally {
            building = false;   // 出错也要复位，否则整页再不刷新（以前会一直卡在「building」里）
        }
    }

    private void rebuildInner() {
        if (isFinishing() || list == null) return;
        building = true;
        list.removeAllViews();
        rows.clear();

        List<Task> all = new ArrayList<>(engine.getTasks());
        List<Task> live = new ArrayList<>();
        List<Task> done = new ArrayList<>();
        cntAll = all.size();
        cntDone = 0;
        cntRun = 0;
        for (Task t : all) {
            if (t != null && t.status == Task.DONE) {
                done.add(t);
                cntDone++;
            } else {
                live.add(t);
                cntRun++;
            }
        }

        LayoutInflater inf = LayoutInflater.from(this);
        int i = 0;
        StringBuilder sig = new StringBuilder();
        // 先铺还没完的任务（下载中 / 排队 / 暂停 / 失败）
        if (!F_DONE.equals(filter)) {
            for (Task t : live) {
                if (t == null) continue;
                View row = inf.inflate(R.layout.item_task, list, false);
                TaskAdapter.bindRow(this, row, t, cb);
                if (i < 8) Anim.riseIn(row, 35L * i);
                list.addView(row);
                rows.put(t.id, row);
                i++;
                sig.append(t.id).append(':').append(t.status).append(';');
            }
        }
        // 再铺已完成小区（稿里那块「已完成 + 保留在列表，可批量清空」）
        if (!F_RUN.equals(filter)) {
            if (!done.isEmpty()) {
                list.addView(sectionHead("已完成",
                        done.size() + " 项 · 保留在列表，可批量清空"));
                for (Task t : done) {
                    if (t == null) continue;
                    // 2.30.460：已完成行也记进 rowSig —— 原来只记活任务，
                    // 「已完成」筛选下 sig 恒为空，新完成 / 被清掉都不会触发刷新。
                    sig.append(t.id).append(':').append(t.status).append(';');
                    list.addView(doneRow(t));
                }
            }
        }
        rowSig = sig.toString();

        if (!all.isEmpty()) {
            if (F_RUN.equals(filter) && live.isEmpty()) {
                list.addView(hintRow("这一栏没有下载中的任务，切到「全部」看已完成的"));
            }
            if (F_DONE.equals(filter) && done.isEmpty()) {
                list.addView(hintRow("还没有完成的任务"));
            }
        }

        boolean none = all.isEmpty();
        if (empty != null) empty.setVisibility(none ? View.VISIBLE : View.GONE);
        if (list.getParent() instanceof View) {
            ((View) list.getParent()).setVisibility(none ? View.GONE : View.VISIBLE);
        }
        paintClearDone();
        buildFilters();
        building = false;
    }

    /** 「清空完成」钮：有完成项才亮（浅紫底紫字），没有就半透明摆着。 */
    private void paintClearDone() {
        if (clearDone == null) return;
        boolean dark = Prefs.dark(this);
        boolean on = cntDone > 0;
        TextView tv = (TextView) clearDone;
        tv.setText(on ? "清空完成 (" + cntDone + ")" : "清空完成");
        tv.setTextColor(on ? (dark ? 0xFFC5BAF3 : 0xFF5846CF)
                : (dark ? 0xFF8E879B : 0xFF6E6481));
        clearDone.setBackground(round(99f,
                on ? (dark ? 0xFF2A2740 : 0xFFF0EBFC) : (dark ? 0xFF23272F : 0xFFFFFFFF),
                Ui.dp(this, 1f),
                on ? (dark ? 0x33A594F0 : 0xFFD6CBF5) : (dark ? 0x24FFFFFF : 0xFFE5DEF1)));
        clearDone.setAlpha(on ? 1f : 0.5f);
        clearDone.setEnabled(on);
        clearDone.setClickable(on);
    }

    /** 已完成区的小行：34dp 浅绿 ✓ + 名称/副行 + 打开/安装胶囊。 */
    private View doneRow(final Task t) {
        boolean dark = Prefs.dark(this);
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(Ui.dp(this, 10), Ui.dp(this, 9), Ui.dp(this, 10), Ui.dp(this, 9));
        card.setBackground(round(14f, dark ? 0xFF1D2229 : 0xFFFFFFFF,
                Ui.dp(this, 1f), dark ? 0x1FFFFFFF : 0xFFECE5F5));
        Ui.elev(card, 1);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = Ui.dp(this, 9);
        card.setLayoutParams(clp);

        TextView ico = new TextView(this);
        ico.setText("✓");
        ico.setTextSize(15f);
        ico.setGravity(Gravity.CENTER);
        ico.setIncludeFontPadding(false);
        ico.setTextColor(dark ? 0xFF6BE0A2 : 0xFF1F9D58);
        ico.setBackground(Ui.solid(this, 10f, dark ? 0xFF1E3327 : 0xFFEAF7EF));
        card.addView(ico, new LinearLayout.LayoutParams(Ui.dp(this, 34), Ui.dp(this, 34)));

        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f);
        blp.leftMargin = Ui.dp(this, 9);
        card.addView(body, blp);

        TextView nm = new TextView(this);
        nm.setText(t.name == null ? "" : t.name);
        nm.setTextSize(12f);
        nm.setTextColor(Ui.textPrimary(this));
        nm.setSingleLine(true);
        nm.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nm.getPaint().setFakeBoldText(true);
        body.addView(nm);

        TextView sub = new TextView(this);
        String size = t.size > 0 ? Fmt.size(t.size) : "未知大小";
        sub.setText(size + " · 下载完成 · " + when(t));
        sub.setTextSize(10f);
        sub.setTextColor(Ui.textHint(this));
        sub.setSingleLine(true);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 2);
        body.addView(sub, slp);

        final TextView btn = new TextView(this);
        boolean apk = "APK".equals(t.ext());
        btn.setText(apk ? "安装" : "打开");
        btn.setTextSize(11f);
        btn.setGravity(Gravity.CENTER);
        btn.setIncludeFontPadding(false);
        btn.getPaint().setFakeBoldText(true);
        btn.setTextColor(dark ? 0xFFC5BAF3 : 0xFF5744CF);
        btn.setBackground(Ui.solid(this, 99f, dark ? 0xFF262B3A : 0xFFF0EBFC));
        btn.setPadding(Ui.dp(this, 10), Ui.dp(this, 5), Ui.dp(this, 10), Ui.dp(this, 5));
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.dp(this, 9);
        card.addView(btn, tlp);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(t);
            }
        });
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open(t);
            }
        });
        return card;
    }

    /** 完成时间：优先用文件落盘时间，取不到再退回任务创建时间。 */
    private String when(Task t) {
        long ms = 0;
        try {
            File f = new File(t.path);
            if (f.exists()) ms = f.lastModified();
        } catch (Throwable ignored) {
        }
        if (ms <= 0) ms = t.createdAt;
        if (ms <= 0) return "刚刚";
        try {
            return new SimpleDateFormat("MM-dd HH:mm", Locale.CHINA).format(new Date(ms));
        } catch (Throwable e) {
            return "刚刚";
        }
    }

    /** 已完成区的小标题行：左边「已完成」，右边那行灰字说明。 */
    private View sectionHead(String title, String note) {
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(this, 2), Ui.dp(this, 4), Ui.dp(this, 2), Ui.dp(this, 2));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.topMargin = Ui.dp(this, 2);
        lp.bottomMargin = Ui.dp(this, 4);
        head.setLayoutParams(lp);

        TextView tv = new TextView(this);
        tv.setText(title);
        tv.setTextSize(12f);
        tv.setTextColor(Ui.textPrimary(this));
        tv.getPaint().setFakeBoldText(true);
        head.addView(tv);

        View sp = new View(this);
        head.addView(sp, new LinearLayout.LayoutParams(0, 1, 1f));

        TextView nt = new TextView(this);
        nt.setText(note);
        nt.setTextSize(10f);
        nt.setTextColor(Ui.textHint(this));
        nt.setSingleLine(true);
        nt.setEllipsize(android.text.TextUtils.TruncateAt.END);
        head.addView(nt);
        return head;
    }

    private View hintRow(String text) {
        TextView tv = new TextView(this);
        tv.setText(text);
        tv.setTextSize(11.5f);
        tv.setGravity(Gravity.CENTER);
        tv.setTextColor(Ui.textHint(this));
        tv.setPadding(0, Ui.dp(this, 26), 0, Ui.dp(this, 26));
        return tv;
    }



    /**
     * 每秒两次的进度刷新：任务集合没变就地更新（只改文字/进度环/速度），
     * 集合变了（新增、删除、状态迁移、完成被清掉）才重建。
     */
    private void sync() {
        try {
            syncInner();
        } catch (Throwable e) {
            try {
                com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                        "dl.page.sync", "下载页刷新抛异常（已兜住）", e);
            } catch (Throwable ignored) {
            }
        }
    }

    private void syncInner() {
        if (isFinishing() || list == null) return;
        if (building) return;
        // 2.30.476：engine.getTasks() 本身就是 CopyOnWriteArrayList 快照，这里不再每 500ms 复制一份。
        List<Task> all = engine.getTasks();
        StringBuilder sig = new StringBuilder();
        for (Task t : all) {
            if (t == null) continue;
            if (!match(filter, t)) continue;
            // 2.30.460：已完成任务也纳入指纹（原来 skip 掉 DONE），否则「已完成」筛选下
            // 新完成的任务不重建、清空后的残留也不刷新；进度更新循环仍然跳过 DONE。
            sig.append(t.id).append(':').append(t.status).append(';');
        }
        if (!sig.toString().equals(rowSig)) {
            rebuild();
            return;
        }
        for (Task t : all) {
            if (t == null || t.status == Task.DONE) continue;
            View row = rows.get(t.id);
            if (row != null) TaskAdapter.update(this, row, t);
        }
    }

    private void open(Task t) {
        File f = new File(t.path);
        if (!f.exists()) {
            Tip.show(this, "文件不在了，重新下载一次");
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, mimeOf(t.name));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            Tip.show(this, "没有能打开这个文件的应用");
        }
    }

    private String mimeOf(String name) {
        String n = name == null ? "" : name.toLowerCase();
        if (n.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (n.endsWith(".zip")) return "application/zip";
        if (n.endsWith(".gz") || n.endsWith(".tar")) return "application/gzip";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        return "*/*";
    }

    /** 2.30.18：线程明细要「动起来」，靠引擎通知（2 秒一条）不够，页面自己 500ms 刷一次。 */
    private final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable tick = new Runnable() {
        @Override
        public void run() {
            try {
                sync();
            } catch (Throwable ignored) {
            }
            try {
                ui.postDelayed(this, 500);
            } catch (Throwable ignored) {
            }
        }
    };

    @Override
    protected void onResume() {
        super.onResume();
        // 2.30.476：引擎 ticker 每 500ms 已经回调 onChanged()，这里原来又自己挂了一条 500ms tick，
        // 两条叠在一起等于每 500ms 整页 sync 两遍（列表/字符串/绘制对象双份分配）。保留引擎回调这一条就够。
        ui.removeCallbacks(tick);
        if (engine != null) {
            engine.setListener(this);
            rebuild();
            // dl.state（INFO/WARN）：进下载页必打一条/每任务一条，把「现在什么状态、线程还在不在」记下来。
            engine.logTaskStates("downloads");
        }
    }

    @Override
    protected void onPause() {
        super.onPause();
        ui.removeCallbacks(tick);
        if (engine != null) engine.setListener(null);
    }

    @Override
    public void onChanged() {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                sync();
            }
        });
    }
}
