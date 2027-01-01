package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 下载前的「怎么下」小面板：
 * 1) 软件内下载（多线程 + 镜像加速 + 断点续传）
 * 2) 交给系统浏览器下载（有些网盘/需要登录的链接只能靠浏览器）
 * 3) 复制直链，自己丢给别的下载器
 * <p>
 * 每次都问一遍，不做记忆：用户点「下载」时的场景差别很大（有的要会员登录，有的要丢给 IDM），
 * 记住反而让人找不到改回来的入口。
 */
class DownloadChoice {

    interface Pick {
        void inApp();
    }

    static void ask(final Activity act, final String title, final String url, final long size, final Pick pick) {
        // 2.30.421：这个方法是挂在「下载」按钮 onClick 上的。以前它自己一抛异常
        // （SheetDialog 建窗 / 壳布局 / 窗口参数）就直接闪退；现在兜住，并且
        // 面板弹不出来就跳过选择，直接按「软件内下载」继续，别让用户点了没反应。
        try {
            askInner(act, title, url, size, pick);
        } catch (Throwable t) {
            try {
                com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH, "dl.choice.guard",
                        "下载方式面板打不开（已兜住，直接走软件内下载）", t);
            } catch (Throwable ignored) {
            }
            try {
                if (pick != null) pick.inApp();
            } catch (Throwable ignored) {
            }
        }
    }

    private static void askInner(final Activity act, final String title, final String url,
                                 final long size, final Pick pick) {
        if (act == null || act.isFinishing()) return;
        if (TextUtils.isEmpty(url)) return;

        final Dialog d = new SheetDialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        int p = Ui.dp(act, 16);
        box.setPadding(p, Ui.dp(act, 14), p, Ui.dp(act, 10));
        box.setBackground(Ui.cardSolid(act, Ui.R_CARD));

        TextView head = new TextView(act);
        head.setText("选择下载方式");
        head.setTextSize(15f);
        head.setTextColor(Ui.textPrimary(act));
        head.getPaint().setFakeBoldText(true);
        box.addView(head);

        TextView name = new TextView(act);
        String sub = title == null ? "" : title;
        if (size > 0) sub = sub + " · " + Fmt.size(size);
        name.setText(sub);
        name.setTextSize(11f);
        name.setTextColor(Ui.textTertiary(act));
        name.setPadding(0, Ui.dp(act, 3), 0, Ui.dp(act, 10));
        box.addView(name);

        box.addView(row(act, "软件内下载", "多线程 + 镜像加速，可断点续传", 0xFF3B7BF6, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    d.dismiss();
                } catch (Throwable ignored) {
                }
                if (pick == null) return;
                // 2.30.421：inApp 里是 addTask + 跳下载页，整段挂在点击回调上，兜住唯一出口
                try {
                    pick.inApp();
                } catch (Throwable t) {
                    try {
                        com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH, "dl.choice.inapp",
                                "软件内下载入口抛异常（已兜住）", t);
                    } catch (Throwable ignored) {
                    }
                }
            }
        }));
        box.addView(row(act, "用浏览器下载", "跳到系统浏览器 / 其他下载器", 0xFF35C86E, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissQuiet(d);
                openBrowser(act, url);
            }
        }));
        box.addView(row(act, "复制下载链接", "丢给 IDM、ADM 或电脑上下", 0xFF8A7CF0, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissQuiet(d);
                copy(act, url);
            }
        }));

        TextView cancel = new TextView(act);
        cancel.setText("取消");
        cancel.setTextSize(12f);
        cancel.setTextColor(Ui.textTertiary(act));
        cancel.setGravity(Gravity.CENTER);
        cancel.setPadding(0, Ui.dp(act, 10), 0, Ui.dp(act, 4));
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                dismissQuiet(d);
            }
        });
        box.addView(cancel);

        d.setContentView(box);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.setLayout(WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.WRAP_CONTENT);
            w.setGravity(Gravity.BOTTOM);
            w.setDimAmount(0.35f);
        }
        Ui.showSafe(d);
    }

    /** 关窗不许抛：窗已经没了（快速连点 / 页面被收）时 Dialog.dismiss 可能抛 IllegalArgumentException。 */
    private static void dismissQuiet(Dialog d) {
        try {
            if (d != null) d.dismiss();
        } catch (Throwable ignored) {
        }
    }

    private static View row(Activity act, String title, String desc, int c, View.OnClickListener l) {
        LinearLayout v = new LinearLayout(act);
        v.setOrientation(LinearLayout.VERTICAL);
        v.setBackground(Ui.subtle(act, Ui.R_BTN));
        int p = Ui.dp(act, 12);
        v.setPadding(p, Ui.dp(act, 10), p, Ui.dp(act, 10));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.bottomMargin = Ui.dp(act, 8);
        v.setLayoutParams(lp);

        TextView t = new TextView(act);
        t.setText(title);
        t.setTextSize(13f);
        t.setTextColor(c);
        t.getPaint().setFakeBoldText(true);
        v.addView(t);

        TextView s = new TextView(act);
        s.setText(desc);
        // 2.30.166：版本选择行的说明接自动翻译（Release 摘要常是英文）
        if (!TextUtils.isEmpty(desc)) AutoTr.into(act, s, desc);
        s.setTextSize(10f);
        s.setTextColor(Ui.textTertiary(act));
        s.setPadding(0, Ui.dp(act, 2), 0, 0);
        v.addView(s);

        v.setOnClickListener(l);
        Anim.press(v, 0.97f);
        return v;
    }

    static void openBrowser(Activity act, String url) {
        try {
            Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            act.startActivity(i);
        } catch (Throwable e) {
            // 没有浏览器（或系统把 VIEW 拦了）就退回复制链接，别让用户点了没反应
            copy(act, url);
            Tip.show(act, "没找到浏览器，链接已复制");
        }
    }

    static void copy(Activity act, String url) {
        try {
            ClipboardManager cm = (ClipboardManager) act.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("download", url));
            Tip.show(act, "下载链接已复制");
        } catch (Throwable ignored) {
        }
    }
}
