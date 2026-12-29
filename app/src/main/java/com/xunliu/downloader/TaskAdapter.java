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
        root.setBackground(Ui.glass(ctx, 22f));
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
        fill(ctx, name, meta, badge, iconBox, bar, status, action, delete, pct, t);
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
            fill(ctx, (TextView) v.findViewById(R.id.name),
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

    private static void fill(Context ctx, TextView name, TextView meta, TextView badge, View iconBox,
                             ChunkBar bar, TextView status, TextView action, TextView delete,
                             TextView pct, Task t) {
        name.setText(t.name == null ? "" : t.name);
        String sizeText = t.size > 0 ? Fmt.size(t.size) : "未知大小";
        String m = Fmt.host(t.url != null ? t.url : t.sourceUrl) + " · " + sizeText;
        if (t.ranged && t.chunkDone != null && t.chunkDone.length > 1) {
            m += " · " + t.chunkDone.length + " 线程";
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
        iconBox.setBackground(Ui.gradient(ctx, 16f, from, to));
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
            pct.setBackground(Ui.chip(ctx, 12f));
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
        action.setBackground(Ui.subtle(ctx, 14f));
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

        h.card.setBackground(Ui.glass(ctx, 22f));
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
        h.iconBox.setBackground(Ui.gradient(ctx, 16f, from, to));

        boolean unk2 = t.sizeUnknown();
        h.bar.setFlow(unk2 && t.status == Task.RUNNING);
        float p = t.size > 0 ? (float) t.done / t.size : 0f;
        h.bar.setProgress(p);
        h.bar.setFailed(t.status == Task.ERROR);

        if (h.pct != null) {
            h.pct.setBackground(Ui.chip(ctx, 12f));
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

        h.action.setBackground(Ui.subtle(ctx, 14f));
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
