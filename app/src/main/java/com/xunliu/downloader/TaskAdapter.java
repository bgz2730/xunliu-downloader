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
        root.setBackground(Ui.glass(ctx, Ui.R_CARD));
        Ui.elev(root, 1);   // M3 level1：列表卡片（不写死 4f，走 token）
        TextView name = v.findViewById(R.id.name);
        TextView meta = v.findViewById(R.id.meta);
        TextView badge = v.findViewById(R.id.badge);
        View iconBox = v.findViewById(R.id.iconBox);
        ChunkBar bar = v.findViewById(R.id.bar);
        TextView status = v.findViewById(R.id.status);
        TextView action = v.findViewById(R.id.action);
        TextView delete = v.findViewById(R.id.delete);
        TextView pct = v.findViewById(R.id.pct);
        fill(ctx, root, name, meta, badge, iconBox, bar, status, action, delete, pct, t);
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
                    (TextView) v.findViewById(R.id.pct),
                    t);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 2.30.18：画「线程 N · 下载中 · 本块 x/y MB · 累计 z MB」明细，一条线程一行一条细进度条。
     * 只有分片下载且在跑的时候才画；单连接 / 已完成 / 已暂停一律收起（不占版面）。
     * 线程表本身每秒被改成 setText / setProgress，不重建 View：16 行每秒 inflate 一遍会掉帧。
     */
    private static void renderThreads(Context ctx, View root, Task t) {
        if (root == null) return;
        View head = root.findViewById(R.id.threadHead);
        android.widget.LinearLayout box = root.findViewById(R.id.threadBox);
        if (head == null || box == null) return;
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
        head.setVisibility(show ? View.VISIBLE : View.GONE);
        if (!show) {
            box.setVisibility(View.GONE);
            return;
        }
        Object tag = box.getTag();
        boolean userClosed = tag instanceof Boolean && (Boolean) tag;
        box.setVisibility(userClosed ? View.GONE : View.VISIBLE);
        TextView toggle = root.findViewById(R.id.threadToggle);
        if (toggle != null) toggle.setText(userClosed ? "展开线程" : "收起线程");
        TextView summary = root.findViewById(R.id.threadSummary);
        if (summary != null) {
            long block = vs.get(0).blockSize;
            summary.setText((t.ranged ? vs.size() + " 线程" : "单连接")
                    + " · 本块 "
                    + (block > 0 ? Fmt.size(block) : "—") + " · 谁空谁领下一块");
        }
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
            tv.setText(sb.toString());
            b.setProgress(vw.blockSize > 0 ? (float) vw.blockDone / vw.blockSize : 0f);
            b.setFailed(false);
            b.setFlow(false);
        }
    }

    /** 「104 KB / 2.2 MB」这种短写法（不写百分比，跟参考软件的「本块 x/y」同口径）。 */
    private static String pctText(long done, long size) {
        return Fmt.size(done) + " / " + Fmt.size(size);
    }

    private static int dp(Context c, int v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    private static void fill(Context ctx, View root, TextView name, TextView meta, TextView badge, View iconBox,
                             ChunkBar bar, TextView status, TextView action, TextView delete,
                             TextView pct, Task t) {
        renderThreads(ctx, root, t);
        name.setText(t.name == null ? "" : t.name);
        String sizeText = t.size > 0 ? Fmt.size(t.size) : "未知大小";
        String m = Fmt.host(t.url != null ? t.url : t.sourceUrl) + " · " + sizeText;
        if (t.ranged && t.chunkDone != null && t.chunkDone.length > 1) {
            m += " · " + t.chunkDone.length + " 块 · " + t.chunkDone.length + " 线程明细";
        } else if (t.status == Task.RUNNING) {
            m += " · 单连接";
            if (t.rangeWhy != null && !t.rangeWhy.trim().isEmpty()) m += "（" + t.rangeWhy + "）";
        }
        meta.setText(m);
        String ext = t.ext();
        badge.setText(ext);
        int from, to;
        if ("APK".equals(ext)) {
            from = 0xFF8CEBA1;
            to = 0xFF3BC96A;
        } else if ("ZIP".equals(ext)) {
            from = 0xFF8FD6FF;
            to = 0xFF3D9BEF;
        } else {
            from = 0xFFC3B0FF;
            to = 0xFF8365E6;
        }
        iconBox.setBackground(Ui.gradient(ctx, Ui.R_BTN, from, to));
        // 大小未知：没有百分比，进度条改成「流动」态（在跑，但量不出到哪了）
        boolean unk = t.sizeUnknown();
        bar.setFlow(unk && t.status == Task.RUNNING);
        float pr = t.size > 0 ? (float) t.done / t.size : 0f;
        bar.setProgress(pr);
        bar.setFailed(t.status == Task.ERROR);
        String st;
        int color = Ui.textSecondary(ctx);
        switch (t.status) {
            case Task.RUNNING:
                String sp = Fmt.speed(t.speed);
                if (unk) {
                    // 以前这里硬套 progress()==0 → 永远「0%」，看起来像卡住
                    st = (sp.isEmpty() ? "连接中…" : sp + " · ") + "已下 " + Fmt.size(t.done) + "（大小未知）";
                } else {
                    st = (sp.isEmpty() ? "连接中…" : sp + " · ") + t.progress() + "% · "
                            + Fmt.size(t.done) + " / " + sizeText;
                }
                color = Ui.textPrimary(ctx);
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
        status.setText(st);
        status.setTextColor(color);
        if (pct != null) {
            pct.setBackground(Ui.chip(ctx, Ui.R_BTN));
            if (t.status == Task.DONE) {
                pct.setText("100%");
                pct.setTextColor(ctx.getResources().getColor(R.color.success));
            } else if (t.status == Task.ERROR) {
                pct.setText("失败");
                pct.setTextColor(ctx.getResources().getColor(R.color.danger));
            } else if (unk) {
                pct.setText(t.status == Task.RUNNING ? "下载中" : "待续");
                pct.setTextColor(Ui.textSecondary(ctx));
            } else {
                pct.setText(t.progress() + "%");
                pct.setTextColor(t.status == Task.RUNNING ? Ui.textPrimary(ctx) : Ui.textTertiary(ctx));
            }
        }
        action.setBackground(Ui.subtle(ctx, Ui.R_BTN));
        String act;
        switch (t.status) {
            case Task.RUNNING:
                act = "暂停";
                break;
            case Task.DONE:
                act = "APK".equals(ext) ? "安装" : "打开";
                break;
            case Task.ERROR:
                act = "重试";
                break;
            default:
                act = "继续";
                break;
        }
        action.setText(act);
        delete.setText("删除");
    }

    @Override
    public void onBindViewHolder(VH h, int position) {
        final Task t = data.get(position);
        if (t == null) return;

        h.card.setBackground(Ui.glass(ctx, Ui.R_CARD));
        h.name.setText(t.name);

        String sizeText = t.size > 0 ? Fmt.size(t.size) : "未知大小";
        String meta = Fmt.host(t.url != null ? t.url : t.sourceUrl) + " · " + sizeText;
        if (t.ranged && t.chunkDone != null && t.chunkDone.length > 1) {
            meta += " · " + t.chunkDone.length + " 线程";
        }
        h.meta.setText(meta);

        String ext = t.ext();
        h.badge.setText(ext);
        int from;
        int to;
        if ("APK".equals(ext)) {
            from = 0xFF8CEBA1;
            to = 0xFF3BC96A;
        } else if ("ZIP".equals(ext)) {
            from = 0xFF8FD6FF;
            to = 0xFF3D9BEF;
        } else {
            from = 0xFFC3B0FF;
            to = 0xFF8365E6;
        }
        h.iconBox.setBackground(Ui.gradient(ctx, Ui.R_BTN, from, to));

        boolean unk2 = t.sizeUnknown();
        h.bar.setFlow(unk2 && t.status == Task.RUNNING);
        float p = t.size > 0 ? (float) t.done / t.size : 0f;
        h.bar.setProgress(p);
        h.bar.setFailed(t.status == Task.ERROR);

        if (h.pct != null) {
            h.pct.setBackground(Ui.chip(ctx, Ui.R_BTN));
            if (t.status == Task.DONE) {
                h.pct.setText("100%");
                h.pct.setTextColor(ctx.getResources().getColor(R.color.success));
            } else if (t.status == Task.ERROR) {
                h.pct.setText("失败");
                h.pct.setTextColor(ctx.getResources().getColor(R.color.danger));
            } else if (unk2) {
                h.pct.setText(t.status == Task.RUNNING ? "下载中" : "待续");
                h.pct.setTextColor(Ui.textSecondary(ctx));
            } else {
                h.pct.setText(t.progress() + "%");
                h.pct.setTextColor(t.status == Task.RUNNING ? Ui.textPrimary(ctx) : Ui.textTertiary(ctx));
            }
        }

        String status;
        int color = Ui.textSecondary(ctx);
        switch (t.status) {
            case Task.RUNNING:
                String sp = Fmt.speed(t.speed);
                if (unk2) {
                    status = (sp.isEmpty() ? "连接中…" : sp + " · ") + "已下 " + Fmt.size(t.done) + "（大小未知）";
                } else {
                    status = (sp.isEmpty() ? "连接中…" : sp + " · ") + t.progress() + "% · "
                            + Fmt.size(t.done) + " / " + sizeText;
                }
                color = Ui.textPrimary(ctx);
                break;
            case Task.PAUSED:
                status = unk2 ? "已暂停 · 已下 " + Fmt.size(t.done)
                        : "已暂停 · " + t.progress() + "% · " + Fmt.size(t.done);
                color = Ui.textTertiary(ctx);
                break;
            case Task.DONE:
                status = "✓ 已完成 · " + sizeText;
                color = ctx.getResources().getColor(R.color.done_green);
                break;
            case Task.ERROR:
                status = "✕ 失败 · " + clean(t.error);
                color = ctx.getResources().getColor(R.color.danger);
                break;
            case Task.QUEUED:
            default:
                status = t.progress() > 0 ? "排队中 · " + t.progress() + "%" : "排队中 · " + sizeText;
                color = Ui.textTertiary(ctx);
                break;
        }
        h.status.setText(status);
        h.status.setTextColor(color);

        h.action.setBackground(Ui.subtle(ctx, Ui.R_BTN));
        String act;
        switch (t.status) {
            case Task.RUNNING:
                act = "暂停";
                break;
            case Task.DONE:
                act = "APK".equals(ext) ? "安装" : "打开";
                break;
            case Task.ERROR:
                act = "重试";
                break;
            default:
                act = "继续";
                break;
        }
        h.action.setText(act);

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
        final TextView pct;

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
            pct = v.findViewById(R.id.pct);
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
