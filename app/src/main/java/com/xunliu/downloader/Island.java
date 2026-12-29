package com.xunliu.downloader;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 下载进度胶囊（灵动岛风格），固定在右下角、导航条上方。
 *  · 下载中：文件名 + 百分比 + 细进度条，点一下暂停 / 继续
 *  · 下完：变成「✓ 安装」，点一下直接进系统安装器
 *  · 任务被删掉 / 暂停后没有进行中的任务：自动收起，绝不残留卡住
 * 挂在当前页面的 DecorView 上（不申请悬浮窗权限）。
 */
public final class Island {

    public interface Tap {
        /** 下载中点按（暂停 / 继续），或完成态点按（安装）。 */
        void onTap(boolean done);
    }

    private final Activity act;
    private FrameLayout host;
    private LinearLayout pill;
    private TextView pctView;
    private TextView nameView;
    private TextView icView;
    private View barFill;
    private Runnable hideTask;
    private boolean showing = false;
    private boolean doneShown = false;
    private Tap tap;

    private Island(Activity a) {
        act = a;
    }

    public static Island attach(Activity a) {
        Island is = new Island(a);
        is.build();
        return is;
    }

    public void setTap(Tap t) {
        tap = t;
    }

    private void build() {
        if (!(act.getWindow().getDecorView() instanceof ViewGroup)) return;
        ViewGroup decor = (ViewGroup) act.getWindow().getDecorView();
        host = new FrameLayout(act);
        host.setClipChildren(false);
        host.setClipToPadding(false);
        host.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        pill = new LinearLayout(act);
        pill.setOrientation(LinearLayout.HORIZONTAL);
        pill.setGravity(Gravity.CENTER_VERTICAL);
        pill.setPadding(Ui.dp(act, 11), Ui.dp(act, 7), Ui.dp(act, 13), Ui.dp(act, 7));
        pill.setBackground(capsule());
        pill.setElevation(Ui.dp(act, 12));
        pill.setClickable(true);
        pill.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Anim.press(pill, 0.94f);
                if (tap != null) tap.onTap(doneShown);
            }
        });
        // 右下角：导航条上方一点，拇指够得着
        FrameLayout.LayoutParams plp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.BOTTOM | Gravity.END);
        plp.rightMargin = Ui.dp(act, 14);
        plp.bottomMargin = Ui.dp(act, 104);
        pill.setLayoutParams(plp);
        pill.setAlpha(0f);
        pill.setTranslationY(Ui.dp(act, 24));

        icView = new TextView(act);
        icView.setText("⬇");
        icView.setTextSize(11f);
        icView.setTextColor(0xFF6EE39B);
        icView.setPadding(0, 0, Ui.dp(act, 7), 0);
        pill.addView(icView);

        nameView = new TextView(act);
        nameView.setTextSize(10.5f);
        nameView.setTextColor(0xFFEDEDED);
        nameView.setSingleLine(true);
        nameView.setEllipsize(android.text.TextUtils.TruncateAt.END);
        nameView.setMaxWidth(Ui.dp(act, 92));
        pill.addView(nameView);

        pctView = new TextView(act);
        pctView.setTextSize(10.5f);
        pctView.setTextColor(Color.WHITE);
        pctView.getPaint().setFakeBoldText(true);
        pctView.setPadding(Ui.dp(act, 6), 0, 0, 0);
        pill.addView(pctView);

        // 细进度条
        FrameLayout bar = new FrameLayout(act);
        View barBg = new View(act);
        barBg.setBackground(rounded(0x38FFFFFF));
        bar.addView(barBg, new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, Ui.dp(act, 2.5f), Gravity.BOTTOM));
        barFill = new View(act);
        barFill.setBackground(rounded(0xFF6EE39B));
        bar.addView(barFill, new FrameLayout.LayoutParams(0, Ui.dp(act, 2.5f), Gravity.BOTTOM));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dp(act, 40), Ui.dp(act, 3));
        blp.leftMargin = Ui.dp(act, 7);
        pill.addView(bar, blp);

        host.addView(pill);
        decor.addView(host);
        host.setVisibility(View.GONE);
    }

    private GradientDrawable capsule() {
        GradientDrawable d = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{0xF5202228, 0xF214161A});
        d.setCornerRadius(Ui.dp(act, 18));
        d.setStroke(Ui.dp(act, 1), 0x26FFFFFF);
        return d;
    }

    private GradientDrawable rounded(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(color);
        d.setCornerRadius(Ui.dp(act, 99f));
        return d;
    }

    private void show() {
        if (host == null) return;
        host.setVisibility(View.VISIBLE);
        if (showing) return;
        showing = true;
        pill.animate().cancel();
        pill.animate().alpha(1f).translationY(0f)
                .setInterpolator(new OvershootInterpolator(0.8f))
                .setDuration(280).start();
    }

    /** 下载中：0..100。 */
    public void progress(int pct, String name) {
        if (pill == null) return;
        cancelHide();
        doneShown = false;
        icView.setText("⬇");
        icView.setTextColor(0xFF6EE39B);
        show();
        pct = Math.max(0, Math.min(100, pct));
        nameView.setText(name == null ? "" : name);
        pctView.setText(pct + "%");
        pctView.setTextColor(Color.WHITE);
        int w = Ui.dp(act, 40);
        ViewGroup.LayoutParams lp = barFill.getLayoutParams();
        lp.width = Math.max(Ui.dp(act, 1), w * pct / 100);
        barFill.setLayoutParams(lp);
        barFill.setBackground(rounded(0xFF6EE39B));
    }

    /**
     * 下载中但服务器没给总大小（Gitee 的 chunked 归档）：
     * 百分比位置换成「已下多少」，条子给半透明满格表示「在跑、但量不出到哪」。
     */
    public void progressUnknown(long done, String name) {
        if (pill == null) return;
        cancelHide();
        doneShown = false;
        icView.setText("⬇");
        icView.setTextColor(0xFF6EE39B);
        show();
        nameView.setText(name == null ? "" : name);
        pctView.setText(Fmt.size(done));
        pctView.setTextColor(Color.WHITE);
        int w = Ui.dp(act, 40);
        ViewGroup.LayoutParams lp = barFill.getLayoutParams();
        lp.width = w;
        barFill.setLayoutParams(lp);
        barFill.setBackground(rounded(0x806EE39B));
    }

    /** 暂停中：胶囊变灰，点一下继续。 */
    public void paused(int pct, String name) {
        if (pill == null) return;
        cancelHide();
        doneShown = false;
        icView.setText("⏸");
        icView.setTextColor(0xFFFFC978);
        show();
        nameView.setText(name == null ? "" : name);
        pctView.setText(pct + "%");
        pctView.setTextColor(0xFFFFC978);
        int w = Ui.dp(act, 40);
        ViewGroup.LayoutParams lp = barFill.getLayoutParams();
        lp.width = Math.max(Ui.dp(act, 1), w * Math.max(0, Math.min(100, pct)) / 100);
        barFill.setLayoutParams(lp);
        barFill.setBackground(rounded(0xFFFFC978));
    }

    /** 下载完成：变成「✓ 安装」，2.6 秒后自动收起。 */
    public void done(String name) {
        if (pill == null) return;
        if (doneShown) return;
        doneShown = true;
        show();
        icView.setText("✓");
        icView.setTextColor(0xFF6EE39B);
        nameView.setText(name == null ? "下载完成" : name);
        pctView.setText("安装");
        pctView.setTextColor(0xFF6EE39B);
        ViewGroup.LayoutParams lp = barFill.getLayoutParams();
        lp.width = Ui.dp(act, 40);
        barFill.setLayoutParams(lp);
        barFill.setBackground(rounded(0xFF6EE39B));
        Anim.bounce(pill);
        cancelHide();
        hideTask = new Runnable() {
            @Override
            public void run() {
                hide();
            }
        };
        pill.postDelayed(hideTask, 2600);
    }

    public void hide() {
        if (pill == null || !showing) return;
        showing = false;
        doneShown = false;
        cancelHide();
        pill.animate().cancel();
        pill.animate().alpha(0f).translationY(Ui.dp(act, 20)).setDuration(200)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (!showing && host != null) host.setVisibility(View.GONE);
                    }
                }).start();
    }

    public boolean isShowing() {
        return showing;
    }

    private void cancelHide() {
        if (hideTask != null && pill != null) {
            pill.removeCallbacks(hideTask);
            hideTask = null;
        }
    }

    public void release() {
        cancelHide();
        try {
            if (host != null && host.getParent() instanceof ViewGroup) {
                ((ViewGroup) host.getParent()).removeView(host);
            }
        } catch (Throwable ignored) {
        }
        host = null;
        pill = null;
    }
}
