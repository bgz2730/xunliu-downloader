package com.xunliu.downloader;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.TextView;

import androidx.recyclerview.widget.RecyclerView;

import java.util.List;

public class TaskAdapter extends RecyclerView.Adapter<TaskAdapter.VH> {

    public interface Callback {
        void onAction(Task t);

        void onDelete(Task t);

        void onOpen(Task t);

        /**
         * 长按任务行（2.16.0）：给「取消下载」一个不用先点进详情的入口。
         * 默认空实现，老调用方不用改也能编译。
         */
        default void onLongPress(Task t) {
        }
    }

    private final Context ctx;
    private final List<Task> data;
    private final Callback cb;

    public TaskAdapter(Context ctx, List<Task> data, Callback cb) {
        this.ctx = ctx;
        this.data = data;
        this.cb = cb;
    }

    @Override
    public VH onCreateViewHolder(ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_task, parent, false);
        return new VH(v);
    }

    /** 页面上手工铺行时也能复用同一套绑定逻辑（下载任务页已改为 ScrollView 布局）。 */
    public static void bindRow(Context ctx, View v, final Task t, final Callback cb) {
        View root = v;
        root.setBackground(cardBg(ctx));
        Ui.elev(root, 2);   // 照稿给一层很浅的投影，卡从底色上浮起来一点
        android.view.ViewGroup.LayoutParams clp = root.getLayoutParams();
        if (clp instanceof android.widget.LinearLayout.LayoutParams) {
            ((android.widget.LinearLayout.LayoutParams) clp).bottomMargin = dp(ctx, 10);
        }
        TextView name = v.findViewById(R.id.name);
        TextView meta = v.findViewById(R.id.meta);
        TextView badge = v.findViewById(R.id.badge);
        View iconBox = v.findViewById(R.id.iconBox);
        ChunkBar bar = v.findViewById(R.id.bar);
        TextView status = v.findViewById(R.id.status);
        TextView action = v.findViewById(R.id.action);
        TextView delete = v.findViewById(R.id.delete);
        RingPct pct = (RingPct) v.findViewById(R.id.pct);
        // 2.30.420：bindRow 是下载页 rebuild() 直接调的，fill 里任何一处抛异常以前直接闪退。
        // update() 早就兜住了，这里补上同样的兜底（行还在，只是字没刷上）。
        try {
            fill(ctx, root, name, meta, badge, iconBox, bar, status, action, delete, pct, t);
        } catch (Throwable e) {
            try {
                com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                        "dl.row.guard", "下载行绑定抛异常（已兜住）", e);
            } catch (Throwable ignored) {
            }
        }
        // 2.30.18：线程明细展开/收起（跟参考软件一样，默认展开、点一下收起）
        final View threadBox = v.findViewById(R.id.threadBox);
        TextView toggle = v.findViewById(R.id.threadToggle);
        if (toggle != null && threadBox != null) {
            toggle.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View x) {
                    boolean open = threadBox.getVisibility() == View.VISIBLE;
                    threadBox.setVisibility(open ? View.GONE : View.VISIBLE);
                    // 2.30.19：记下「用户手动收起了」，否则页面每 500ms 刷新一次又会替用户展开
                    threadBox.setTag(open ? Boolean.TRUE : Boolean.FALSE);
                    ((TextView) x).setText(open ? "展开线程" : "收起线程");
                }
            });
        }
        Anim.press(root, 0.985f);
        root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                cb.onOpen(t);
            }
        });
        // 长按 = 取消下载 / 删除任务（省得先进详情再找按钮）
        root.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View x) {
                cb.onLongPress(t);
                return true;
            }
        });
        action.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                cb.onAction(t);
            }
        });
        delete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View x) {
                cb.onDelete(t);
            }
        });
    }

    /** 只刷新进度/状态，不动监听、不重建 View：下载页每秒刷新的就是它。 */
    public static void update(Context ctx, View v, Task t) {
        if (v == null || t == null) return;
        try {
            fill(ctx, v, (TextView) v.findViewById(R.id.name),
                    (TextView) v.findViewById(R.id.meta),
                    (TextView) v.findViewById(R.id.badge),
                    v.findViewById(R.id.iconBox),
                    (ChunkBar) v.findViewById(R.id.bar),
                    (TextView) v.findViewById(R.id.status),
                    (TextView) v.findViewById(R.id.action),
                    (TextView) v.findViewById(R.id.delete),
                    (RingPct) v.findViewById(R.id.pct),
                    t);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 2.30.18：画「线程 N · 下载中 · 本块 x/y MB · 累计 z MB」明细，一条线程一行一条细进度条。
     * 只有分片下载且在跑的时候才画；单连接 / 已完成 / 已暂停一律收起（不占版面）。
     * 线程表本身每秒被改成 setText / setProgress，不重建 View：16 行每秒 inflate 一遍会掉帧。
     */
    private static void setTextIfChanged(TextView tv, CharSequence cs) {
        if (tv == null || cs == null) return;
        CharSequence old = tv.getText();
        if (old != null && old.toString().contentEquals(cs.toString())) return;
        tv.setText(cs);
    }

    private static void renderThreads(Context ctx, View root, Task t) {
        if (root == null) return;
        View panel = root.findViewById(R.id.threadPanel);
        View head = root.findViewById(R.id.threadHead);
        android.widget.LinearLayout box = root.findViewById(R.id.threadBox);
        if (head == null || box == null) return;
        if (panel != null) {
            // 2.30.476：线程面板底 500ms 重建一次 GradientDrawable，按 深浅 缓存到 view tag 上。
            String pk = "panel:" + Ui.isDark(root.getContext());
            if (!pk.equals(panel.getTag(R.id.threadPanel))) {
                panel.setBackground(panelBg(root.getContext()));
                panel.setTag(R.id.threadPanel, pk);
            }
        }
        java.util.List<DownloadEngine.ThreadView> vs = t.views;
        boolean running = t.status == Task.RUNNING;
        // 2.30.20：单连接（服务器不支持 Range / 排障开关）也要显示明细，否则用户看到的就是「没有」。
        // 这时合成一行「线程 1 · 单连接」，本块 = 整个文件，进度直接用总进度。
        boolean synth = running && (vs == null || vs.isEmpty());
        if (synth) {
            DownloadEngine.ThreadView one = new DownloadEngine.ThreadView();
            one.no = 1;
            one.state = t.ranged ? "准备中"
                    : (t.rangeWhy != null && !t.rangeWhy.trim().isEmpty() ? "单连接（" + t.rangeWhy + "）" : "单连接");
            one.blockDone = t.done;
            one.blockSize = t.size > 0 ? t.size : 0;
            one.total = t.done;
            java.util.List<DownloadEngine.ThreadView> l = new java.util.ArrayList<>(1);
            l.add(one);
            vs = l;
        }
        boolean show = running && vs != null && !vs.isEmpty();
        // 2.30.217：整块面板（浅紫底 + 矩阵 + 脚注）一起显示/隐藏，不再只藏那行头
        if (panel != null) panel.setVisibility(show ? View.VISIBLE : View.GONE);
        head.setVisibility(View.VISIBLE);
        if (!show) {
            box.setVisibility(View.GONE);
            return;
        }
        Object tag = box.getTag();
        boolean userClosed = tag instanceof Boolean && (Boolean) tag;
        box.setVisibility(userClosed ? View.GONE : View.VISIBLE);
        TextView toggle = root.findViewById(R.id.threadToggle);
        if (toggle != null) toggle.setText(userClosed ? "展开明细 ⌄" : "收起明细 ⌃");
        renderMini(root.getContext(), (android.widget.GridLayout) root.findViewById(R.id.mini), vs);
        TextView tc = root.findViewById(R.id.threadCount);
        if (tc != null) tc.setText(vs.size() + " 线程");
        TextView summary = root.findViewById(R.id.threadSummary);
        if (summary != null) {
            long block = vs.get(0).blockSize;
            if (t.ranged) {
                // 2.30.146：这里原来只写「16 线程」，那是开出来的 worker 条数（设置里的并发值），
                // 跟实际同时在拉的连接数不是一回事（日志 pool.state 的 conns 常在 1~8 跳）。
                // 用户拿这两个数一对就判定「线程数量不准」。现在三个数分开：在跑几路 / 共几路 / 实际几条连接。
                int live = 0;
                for (int i = 0; i < vs.size(); i++) {
                    if ("下载中".equals(vs.get(i).state)) live++;
                }
                int conns = 0;
                try {
                    conns = DownloadEngine.get(ctx.getApplicationContext()).connsOf(t);
                } catch (Throwable ignored) {
                }
                // 稿口径：「活跃 16/16 路 · 分块 4.7 MB · 自动接续」
                summary.setText("活跃 " + live + "/" + vs.size() + " 路"
                        + (conns > 0 ? " · 连接 " + conns : "")
                        + " · 分块 " + (block > 0 ? Fmt.size(block) : "—")
                        + " · 自动接续");
            } else {
                summary.setText("单连接 · 分块 " + (block > 0 ? Fmt.size(block) : "—"));
            }
        }
        // 用户手动收起后整块线程明细都 GONE，继续重建/刷隐藏行纯属白花；展开后的下一 tick 自动对齐。
        if (userClosed) return;
        // 行数变了（换了文件/线程数变了）才重建
        if (box.getChildCount() != vs.size()) {
            box.removeAllViews();
            for (int i = 0; i < vs.size(); i++) {
                android.widget.LinearLayout row = new android.widget.LinearLayout(ctx);
                row.setOrientation(android.widget.LinearLayout.VERTICAL);
                row.setPadding(0, dp(ctx, 4), 0, dp(ctx, 2));
                TextView tv = new TextView(ctx);
                tv.setTextSize(11f);
                tv.setSingleLine(true);
                tv.setEllipsize(android.text.TextUtils.TruncateAt.END);
                tv.setTextColor(Ui.textSoft(ctx));
                row.addView(tv, new android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));
                ChunkBar b = new ChunkBar(ctx);
                android.widget.LinearLayout.LayoutParams lp =
                        new android.widget.LinearLayout.LayoutParams(
                                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, dp(ctx, 3));
                lp.topMargin = dp(ctx, 3);
                row.addView(b, lp);
                box.addView(row, new android.widget.LinearLayout.LayoutParams(
                        android.widget.LinearLayout.LayoutParams.MATCH_PARENT,
                        android.widget.LinearLayout.LayoutParams.WRAP_CONTENT));
            }
        }
        for (int i = 0; i < vs.size() && i < box.getChildCount(); i++) {
            DownloadEngine.ThreadView vw = vs.get(i);
            android.widget.LinearLayout row = (android.widget.LinearLayout) box.getChildAt(i);
            TextView tv = (TextView) row.getChildAt(0);
            ChunkBar b = (ChunkBar) row.getChildAt(1);
            StringBuilder sb = new StringBuilder();
            sb.append("线程 ").append(vw.no).append(" · ").append(vw.state);
            if (vw.blockSize > 0) {
                sb.append(" · 本块 ").append(pctText(vw.blockDone, vw.blockSize));
            }
            if (vw.total > 0) sb.append(" · 累计 ").append(Fmt.size(vw.total));
            setTextIfChanged(tv, sb.toString());
            b.setProgress(vw.blockSize > 0 ? (float) vw.blockDone / vw.blockSize : 0f);
            b.setFailed(false);
            b.setFlow(false);
        }
    }

    /**
     * 2.30.217：稿里的 8 列迷你矩阵。每格是一路线程，格子里的绿柱高度 = 该线程当前分块的完成度。
     * 格子数变了才重建 View，平时只改柱高（每 500ms 一次，重建 16 个格子会掉帧）。
     */
    private static void renderMini(Context ctx, android.widget.GridLayout grid,
                                   java.util.List<DownloadEngine.ThreadView> vs) {
        if (grid == null || vs == null) return;
        int cellH = dp(ctx, 22);
        if (grid.getChildCount() != vs.size()) {
            grid.removeAllViews();
            for (int i = 0; i < vs.size(); i++) {
                android.widget.FrameLayout cell = new android.widget.FrameLayout(ctx);
                cell.setBackground(cellBg(ctx));
                View fill = new View(ctx);
                fill.setBackground(cellFill(ctx));
                android.widget.FrameLayout.LayoutParams fp = new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.MATCH_PARENT, dp(ctx, 2));
                fp.gravity = android.view.Gravity.BOTTOM;
                cell.addView(fill, fp);
                android.widget.GridLayout.LayoutParams gp = new android.widget.GridLayout.LayoutParams(
                        android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1f),
                        android.widget.GridLayout.spec(android.widget.GridLayout.UNDEFINED, 1, 1f));
                gp.width = 0;
                gp.height = cellH;
                gp.setMargins(dp(ctx, 2), dp(ctx, 2), dp(ctx, 2), dp(ctx, 2));
                grid.addView(cell, gp);
            }
        }
        for (int i = 0; i < vs.size() && i < grid.getChildCount(); i++) {
            android.widget.FrameLayout cell = (android.widget.FrameLayout) grid.getChildAt(i);
            if (cell == null || cell.getChildCount() == 0) continue;
            View fill = cell.getChildAt(0);
            DownloadEngine.ThreadView v = vs.get(i);
            float p = v != null && v.blockSize > 0 ? (float) v.blockDone / v.blockSize : 0f;
            if (p <= 0f) {
                if (fill.getVisibility() != View.INVISIBLE) fill.setVisibility(View.INVISIBLE);
                continue;
            }
            if (fill.getVisibility() != View.VISIBLE) fill.setVisibility(View.VISIBLE);
            int hh = Math.max(dp(ctx, 2), (int) (cellH * Math.min(1f, p)));
            android.widget.FrameLayout.LayoutParams lp =
                    (android.widget.FrameLayout.LayoutParams) fill.getLayoutParams();
            if (lp.height != hh) {
                lp.height = hh;
                lp.gravity = android.view.Gravity.BOTTOM;
                fill.setLayoutParams(lp);
            }
        }
    }

    /** 「104 KB / 2.2 MB」这种短写法（不写百分比，跟参考软件的「本块 x/y」同口径）。 */
    private static String pctText(long done, long size) {
        return Fmt.size(done) + " / " + Fmt.size(size);
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** 卡片外观：白底 + 1px 边 + 20dp 圆角（稿里 dl-card 的规格）。暗色换深底。 */
    static android.graphics.drawable.GradientDrawable cardBg(Context c) {
        boolean dark = Ui.isDark(c);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, 20));
        g.setColor(dark ? 0xFF1D2229 : 0xFFFFFFFF);
        g.setStroke(dp(c, 1), dark ? 0x1FFFFFFF : 0xFFEBE3F5);
        return g;
    }

    /** 暂停/继续主钮：浅紫底 + 1px 边 + 11dp 圆角。 */
    private static android.graphics.drawable.GradientDrawable actBg(Context c) {
        boolean dark = Ui.isDark(c);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, 11));
        g.setColor(dark ? 0xFF262B3A : 0xFFF1ECFC);
        g.setStroke(dp(c, 1), dark ? 0x33FFFFFF : 0xFFD8CDF5);
        return g;
    }

    /** 删除钮：浅红底 + 1px 边 + 11dp 圆角。 */
    private static android.graphics.drawable.GradientDrawable delBg(Context c) {
        boolean dark = Ui.isDark(c);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, 11));
        g.setColor(dark ? 0xFF2E2026 : 0xFFFFF2F4);
        g.setStroke(dp(c, 1), dark ? 0x33F07A93 : 0xFFF7CDD5);
        return g;
    }

    /** 线程面板：浅紫底 + 1px 边 + 13dp 圆角。 */
    private static android.graphics.drawable.GradientDrawable panelBg(Context c) {
        boolean dark = Ui.isDark(c);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, 13));
        g.setColor(dark ? 0xFF20242E : 0xFFF8F5FD);
        g.setStroke(dp(c, 1), dark ? 0x1FFFFFFF : 0xFFECE4F8);
        return g;
    }

    /** 迷你矩阵格子的底：浅紫方块。 */
    private static android.graphics.drawable.GradientDrawable cellBg(Context c) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, 6));
        g.setColor(Ui.isDark(c) ? 0xFF2B3040 : 0xFFE9E2F6);
        return g;
    }

    /** 迷你矩阵格子里那根绿柱：底深顶亮，跟稿里的渐变一致。 */
    private static android.graphics.drawable.GradientDrawable cellFill(Context c) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.BOTTOM_TOP,
                        new int[]{0xFF28B46A, 0xFF4FD48E});
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(c, 6));
        return g;
    }

    /**
     * 剩余时间：稿里指标行右侧那行「剩余约 2 分 05 秒」。
     * 算不出来（没速度 / 大小未知 / 不在跑）就返回空串，那一格自然不占宽。
     */
    private static String etaText(Task t) {
        if (t == null || t.status != Task.RUNNING || t.speed <= 0 || t.size <= 0) return "";
        long left = t.size - t.done;
        if (left <= 0) return "";
        long sec = left / Math.max(1L, t.speed);
        if (sec < 60) return "剩余约 " + sec + " 秒";
        if (sec < 3600) {
            return "剩余约 " + (sec / 60) + " 分 " + String.format("%02d", sec % 60) + " 秒";
        }
        return "剩余约 " + (sec / 3600) + " 小时 " + ((sec % 3600) / 60) + " 分";
    }

    /** 把「4.7 MB/s」那段染成稿里的深绿加粗，后面「已下 x / y」保持灰。 */
    private static CharSequence metricText(String speedPart, String rest, boolean live) {
        if (speedPart == null || speedPart.isEmpty()) return rest;
        String all = speedPart + rest;
        android.text.SpannableString ss = new android.text.SpannableString(all);
        if (live) {
            ss.setSpan(new android.text.style.ForegroundColorSpan(0xFF1F9D58),
                    0, speedPart.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            ss.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                    0, speedPart.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        }
        return ss;
    }

    private static void fill(Context ctx, View root, TextView name, TextView meta, TextView badge, View iconBox,
                             ChunkBar bar, TextView status, TextView action, TextView delete,
                             RingPct pct, Task t) {
        renderThreads(ctx, root, t);
        TextView eta = root.findViewById(R.id.eta);
        setTextIfChanged(name, t.name == null ? "" : t.name);
        String sizeText = t.size > 0 ? Fmt.size(t.size) : "未知大小";
        String m = Fmt.host(t.url != null ? t.url : t.sourceUrl) + " · " + sizeText;
        if (t.ranged && t.chunkDone != null && t.chunkDone.length > 1) {
            // 块数和线程数分开写：块数是分片数，线程数是真干活的 worker 条数，混着写会被判「线程数量不准」
            m += " · " + t.chunkDone.length + " 块";
            java.util.List<DownloadEngine.ThreadView> tv = t.views;
            if (tv != null && !tv.isEmpty()) m += " · " + tv.size() + " 路";
        } else if (t.status == Task.RUNNING) {
            m += " · 单连接";
            if (t.rangeWhy != null && !t.rangeWhy.trim().isEmpty()) m += "（" + t.rangeWhy + "）";
        }
        setTextIfChanged(meta, m);
        String ext = t.ext();
        setTextIfChanged(badge, ext);
        // 2.30.476：图标底渐变/操作钮/删除钮在 500ms 刷新里原来每次都重建 GradientDrawable；
        // 按 文件类型/深浅 记在 keyed tag 上，没变就不重设背景。
        String icKey = "ic:" + ext;
        if (!icKey.equals(iconBox.getTag(R.id.iconBox))) {
            int from, to;
            if ("APK".equals(ext)) {
                from = 0xFF37C978;
                to = 0xFF22AE63;
            } else if ("ZIP".equals(ext)) {
                from = 0xFF8FD6FF;
                to = 0xFF3D9BEF;
            } else {
                from = 0xFFC3B0FF;
                to = 0xFF8365E6;
            }
            iconBox.setBackground(Ui.gradient(ctx, 13f, from, to));
            iconBox.setTag(R.id.iconBox, icKey);
        }
        boolean unk = t.sizeUnknown();
        bar.setFlow(unk && t.status == Task.RUNNING);
        float pr = t.size > 0 ? (float) t.done / t.size : 0f;
        bar.setProgress(pr);
        bar.setFailed(t.status == Task.ERROR);

        // 指标行：左边速度 + 已下，右边剩余时间（稿里就是这一左一右）
        String sp = t.status == Task.RUNNING ? Fmt.speed(t.speed) : "";
        String st;
        String speedPart = "";
        int color = Ui.textSecondary(ctx);
        switch (t.status) {
            case Task.RUNNING:
                if (unk) {
                    speedPart = sp;
                    st = unk && !sp.isEmpty() ? " · 已下 " + Fmt.size(t.done) : "已下 " + Fmt.size(t.done) + "（大小未知）";
                } else {
                    speedPart = sp;
                    st = (sp.isEmpty() ? " · 已下 " : " · 已下 ") + Fmt.size(t.done) + " / " + sizeText;
                }
                color = Ui.textSoft(ctx);
                break;
            case Task.PAUSED:
                st = unk ? "已暂停 · 已下 " + Fmt.size(t.done)
                        : "已暂停 · " + t.progress() + "% · " + Fmt.size(t.done);
                color = Ui.textTertiary(ctx);
                break;
            case Task.DONE:
                st = "✓ 已完成 · " + sizeText;
                color = ctx.getResources().getColor(R.color.done_green);
                break;
            case Task.ERROR:
                st = "✕ 失败 · " + clean(t.error);
                color = ctx.getResources().getColor(R.color.danger);
                break;
            case Task.QUEUED:
            default:
                st = t.progress() > 0 ? "排队中 · " + t.progress() + "%" : "排队中 · " + sizeText;
                color = Ui.textTertiary(ctx);
                break;
        }
        if (Task.RUNNING == t.status) {
            status.setText(metricText(speedPart, st, true));
        } else {
            status.setText(st);
        }
        status.setTextColor(color);
        if (eta != null) setTextIfChanged(eta, etaText(t));

        if (pct != null) {
            String pt;
            int ring;
            float shown = pr;
            switch (t.status) {
                case Task.DONE:
                    pt = "100%";
                    ring = 0xFF34B86C;
                    shown = 1f;
                    break;
                case Task.ERROR:
                    pt = "失败";
                    ring = ctx.getResources().getColor(R.color.danger);
                    shown = pr;
                    break;
                case Task.PAUSED:
                    pt = unk ? "待续" : t.progress() + "%";
                    ring = 0xFFB7A8E8;
                    break;
                case Task.RUNNING:
                    pt = unk ? "下载中" : t.progress() + "%";
                    ring = 0xFF34B86C;
                    break;
                case Task.QUEUED:
                default:
                    pt = t.progress() > 0 ? t.progress() + "%" : "排队";
                    ring = 0xFFB7A8E8;
                    break;
            }
            pct.setRing(shown, pt, ring);
        }

        boolean darkTheme = Ui.isDark(ctx);
        String actKey = "act:" + darkTheme;
        if (!actKey.equals(action.getTag(R.id.action))) {
            action.setBackground(actBg(ctx));
            action.setTag(R.id.action, actKey);
        }
        action.setTextColor(darkTheme ? 0xFFC5BAF3 : 0xFF5744CF);
        String act;
        switch (t.status) {
            case Task.RUNNING:
                act = "暂停下载";
                break;
            case Task.DONE:
                act = "APK".equals(ext) ? "安装" : "打开";
                break;
            case Task.ERROR:
                act = "重试";
                break;
            default:
                act = "继续下载";
                break;
        }
        setTextIfChanged(action, act);
        String delKey = "del:" + darkTheme;
        if (!delKey.equals(delete.getTag(R.id.delete))) {
            delete.setBackground(delBg(ctx));
            delete.setTag(R.id.delete, delKey);
        }
        setTextIfChanged(delete, "删除");
    }

    @Override
    public void onBindViewHolder(VH h, int position) {
        final Task t = data.get(position);
        if (t == null) return;
        // 2.30.217：跟下载页手动铺行走同一个 fill，样式和数字不会两处跑偏
        h.card.setBackground(cardBg(ctx));
        fill(ctx, h.card, h.name, h.meta, h.badge, h.iconBox, h.bar,
                h.status, h.action, h.delete, h.pct, t);

        h.card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cb.onOpen(t);
            }
        });
        h.action.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cb.onAction(t);
            }
        });
        h.delete.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cb.onDelete(t);
            }
        });
    }

    @Override
    public int getItemCount() {
        return data == null ? 0 : data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final View card;
        final View iconBox;
        final TextView badge;
        final TextView name;
        final TextView meta;
        final ChunkBar bar;
        final TextView status;
        final TextView action;
        final TextView delete;
        final RingPct pct;

        VH(View v) {
            super(v);
            card = v;
            iconBox = v.findViewById(R.id.iconBox);
            badge = v.findViewById(R.id.badge);
            name = v.findViewById(R.id.name);
            meta = v.findViewById(R.id.meta);
            bar = v.findViewById(R.id.bar);
            status = v.findViewById(R.id.status);
            action = v.findViewById(R.id.action);
            delete = v.findViewById(R.id.delete);
            pct = (RingPct) v.findViewById(R.id.pct);
        }
    }

    /** 错误串里偶尔带着空来源（「失败 · : xxx」），这里把多余的分号和空白收掉。 */
    private static String clean(String e) {
        if (e == null) return "未知错误";
        String s = e.trim();
        while (s.startsWith(":") || s.startsWith("：") || s.startsWith("·")) {
            s = s.substring(1).trim();
        }
        return s.isEmpty() ? "未知错误" : s;
    }
}
