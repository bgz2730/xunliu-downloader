package com.xunliu.downloader;

import android.app.Activity;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.animation.OvershootInterpolator;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 全局提示条：替掉系统 Toast，改成底部一颗小米柔光玻璃胶囊。
 * 文字浮在磨砂玻璃上，比 Toast 的黑色方块更贴这套 UI，也不会挡住底部导航。
 */
public final class Tip {

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static Weak current;
    private static Runnable dismiss;

    private static final class Weak {
        FrameLayout host;
        LinearLayout pill;
        TextView text;
        Activity act;
    }

    private Tip() {
    }

    public static void show(android.content.Context ctx, CharSequence msg) {
        show(ctx, msg, false);
    }

    public static void show(final android.content.Context ctx, final CharSequence msg, final boolean longTime) {
        final Activity a = ctx instanceof Activity ? (Activity) ctx : App.current();
        if (a == null || a.isFinishing()) return;
        H.post(new Runnable() {
            @Override
            public void run() {
                try {
                    attach(a, msg, longTime);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static void attach(Activity a, CharSequence msg, boolean longTime) {
        if (current == null || current.act != a || current.host == null
                || current.host.getParent() == null) {
            current = build(a);
        }
        if (current == null || current.pill == null) return;
        current.text.setText(msg);
        if (current.host.getVisibility() != View.VISIBLE) {
            current.host.setVisibility(View.VISIBLE);
            current.pill.setAlpha(0f);
            current.pill.setTranslationY(Ui.dp(a, 18));
            current.pill.animate().alpha(1f).translationY(0f)
                    .setInterpolator(new OvershootInterpolator(0.6f))
                    .setDuration(220).start();
        } else {
            Anim.bounce(current.pill);
        }
        if (dismiss != null) H.removeCallbacks(dismiss);
        dismiss = new Runnable() {
            @Override
            public void run() {
                if (current == null || current.pill == null) return;
                current.pill.animate().alpha(0f).translationY(Ui.dp(current.act, 14))
                        .setDuration(200)
                        .withEndAction(new Runnable() {
                            @Override
                            public void run() {
                                if (current != null && current.host != null) {
                                    current.host.setVisibility(View.GONE);
                                }
                            }
                        }).start();
            }
        };
        H.postDelayed(dismiss, longTime ? 2800 : 1700);
    }

    private static Weak build(Activity a) {
        try {
            if (!(a.getWindow().getDecorView() instanceof ViewGroup)) return null;
            ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
            Weak w = new Weak();
            w.act = a;
            w.host = new FrameLayout(a);
            w.host.setClipChildren(false);
            w.host.setLayoutParams(new FrameLayout.LayoutParams(
                    FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
            w.host.setVisibility(View.GONE);

            w.pill = new LinearLayout(a);
            w.pill.setOrientation(LinearLayout.HORIZONTAL);
            w.pill.setGravity(Gravity.CENTER_VERTICAL);
            w.pill.setPadding(Ui.dp(a, 16), Ui.dp(a, 10), Ui.dp(a, 16), Ui.dp(a, 10));
            GradientDrawable bg = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    Ui.isDark(a) ? new int[]{0xF024272D, 0xEE191B20}
                            : new int[]{0xFAFFFFFF, 0xF0F7FAFF});
            bg.setCornerRadius(Ui.dp(a, 18));
            bg.setStroke(Ui.dp(a, 1), Ui.isDark(a) ? 0x33FFFFFF : 0xE6FFFFFF);
            w.pill.setBackground(bg);
            w.pill.setElevation(Ui.dp(a, 10));
            FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT,
                    Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL);
            lp.bottomMargin = Ui.dp(a, 150);
            lp.leftMargin = lp.rightMargin = Ui.dp(a, 20);
            w.pill.setLayoutParams(lp);

            w.text = new TextView(a);
            w.text.setTextSize(12f);
            w.text.setTextColor(Ui.isDark(a) ? 0xFFF2F4F8 : 0xFF2B3038);
            w.text.setMaxLines(3);
            w.text.setLineSpacing(Ui.dp(a, 2), 1f);
            w.pill.addView(w.text);

            w.host.addView(w.pill);
            decor.addView(w.host);
            return w;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 页面销毁时清掉引用，避免抱着一棵没用的 View 树。 */
    public static void release(Activity a) {
        if (current != null && current.act == a) {
            if (dismiss != null) H.removeCallbacks(dismiss);
            current = null;
        }
    }

    @SuppressWarnings("unused")
    private static int alpha(int color, int a) {
        return (color & 0x00FFFFFF) | (a << 24);
    }
}
