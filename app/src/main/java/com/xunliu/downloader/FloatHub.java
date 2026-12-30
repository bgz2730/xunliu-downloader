package com.xunliu.downloader;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.TextView;

/**
 * 全局悬浮球（2.30.54）：AI 与下载各一颗，挂在每个页面的窗口最外层，可自由拖动。
 *
 * <p>为什么不是系统悬浮窗：{@code SYSTEM_ALERT_WINDOW} 要在设置里单独授权、每台机器弹一次权限页，
 * 为一个 App 内的快捷入口不值得。这里的球挂在 decorView 上，属于本进程自己的窗口 ——
 * 只要软件在前台，任何页面都看得见，不需要任何权限。
 *
 * <p>摆位：每颗球自带一份「左上角坐标」存 SharedPreferences（按屏幕宽高的比例存，
 * 换分辨率、转屏都能落回同一个相对位置）。拖动跟手、松手贴边，点一下才触发功能
 * （位移超过 6dp 就当拖动，不触发点击 —— 否则每次拖完都会误开一次面板）。
 */
public final class FloatHub {

    private static final String PREF = "float_hub";
    private static final int SIDE = 52;          // dp
    private static final int TOUCH_SLOP = 6;     // dp

    private FloatHub() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static float ratio(Activity a, String key, float def) {
        return sp(a).getFloat(key, def);
    }

    private static void save(Activity a, String key, float r) {
        sp(a).edit().putFloat(key, Math.max(0f, Math.min(1f, r))).apply();
    }

    /**
     * 挂两颗球。同一个 Activity 只挂一次（用 tag 判重，onResume 会被反复调到）。
     */
    public static void attach(final Activity act) {
        if (act == null || act.isFinishing()) return;
        if (!(act.getWindow().getDecorView() instanceof ViewGroup)) return;
        final ViewGroup decor = (ViewGroup) act.getWindow().getDecorView();
        final int side = Ui.dp(act, SIDE);

        // AI 球：净化模式开着就不挂（净化里明确要求收敛入口）
        if (!Prefs.purify(act) && decor.findViewWithTag("floatAi") == null) {
            TextView t = new TextView(act);
            t.setTag("floatAi");
            t.setText("AI");
            t.setTextSize(14f);
            t.setTextColor(0xFFFFFFFF);
            t.getPaint().setFakeBoldText(true);
            t.setGravity(Gravity.CENTER);
            t.setBackground(Ui.gradient(act, 999f, 0xFF5B93F8, 0xFF3B7BF6));
            t.setElevation(Ui.dp(act, 8));
            decor.addView(t, ballLp(act, decor, "ai", 0.90f, 152f, side));
            drag(act, decor, t, "ai", side, new Runnable() {
                @Override
                public void run() {
                    try {
                        AiSheet.open(act);
                    } catch (Throwable ignored) {
                    }
                }
            });
        }

        // 下载球：白玻璃 + 下载图标，角标显示正在下载的条数
        if (decor.findViewWithTag("floatDl") == null) {
            final FrameLayout box = new FrameLayout(act);
            box.setTag("floatDl");
            GradientDrawable bg = new GradientDrawable();
            bg.setCornerRadius(Ui.dp(act, 999));
            bg.setColor(Ui.glassFill(act));
            bg.setStroke(Math.max(1, Ui.dp(act, 1)), Ui.glassLine(act));
            box.setBackground(bg);
            box.setElevation(Ui.dp(act, 6));
            ImageView ic = new ImageView(act);
            ic.setImageResource(R.drawable.ic_download);
            ic.setColorFilter(Ui.isDark(act) ? 0xFF8FC0FF : Ui.col(act, R.color.ink_brand));
            FrameLayout.LayoutParams ilp = new FrameLayout.LayoutParams(
                    Ui.dp(act, 22), Ui.dp(act, 22));
            ilp.gravity = Gravity.CENTER;
            box.addView(ic, ilp);
            decor.addView(box, ballLp(act, decor, "dl", 0.90f, 220f, side));
            drag(act, decor, box, "dl", side, new Runnable() {
                @Override
                public void run() {
                    // 点一次就直接进下载任务页，不用再走快捷入口
                    act.startActivity(new Intent(act, DownloadsActivity.class));
                }
            });
        }
    }

    /**
     * 球的位置参数：拖过就用存下来的相对坐标，没拖过就按「距屏幕底多少 dp」摆。
     *
     * <p>2.30.55：默认位从「按比例 0.72」改成「距底固定 dp」。比例是按整个屏幕高算的，
     * 换台机器或加了状态栏高度，球就飘到内容中间去压住「换一批」和卡片 —— 截图里那颗
     * 下载球正好压在列表右上角。按底部锚定，无论多高的屏都停在标签栏上方一列。
     */
    private static FrameLayout.LayoutParams ballLp(final Activity act, final ViewGroup decor,
                                                   String key, float defX, float defBottomDp, int side) {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(side, side);
        lp.gravity = Gravity.TOP | Gravity.START;
        int w = decor.getWidth();
        int h = decor.getHeight();
        if (w <= 0 || h <= 0) {
            w = act.getResources().getDisplayMetrics().widthPixels;
            h = act.getResources().getDisplayMetrics().heightPixels;
        }
        float rx = ratio(act, key + "_x", defX);
        lp.leftMargin = clamp((int) (rx * (w - side)), 0, Math.max(0, w - side));
        if (sp(act).contains(key + "_y")) {
            lp.topMargin = clamp((int) (ratio(act, key + "_y", 0.8f) * (h - side)),
                    0, Math.max(0, h - side));
        } else {
            lp.topMargin = clamp(h - side - Ui.dp(act, (int) defBottomDp),
                    0, Math.max(0, h - side));
        }
        return lp;
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /**
     * 拖动 + 点击：跟手移动、松手吸附左右边、位置落盘。
     * 位移小于 TOUCH_SLOP 才算点击，否则每次拖完都会误开一次面板。
     */
    private static void drag(final Activity act, final ViewGroup decor, final View v,
                             final String key, final int side, final Runnable click) {
        v.setOnTouchListener(new View.OnTouchListener() {
            float downRawX, downRawY;
            int startL, startT;
            boolean moved;

            @Override
            public boolean onTouch(View view, MotionEvent e) {
                FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) view.getLayoutParams();
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downRawX = e.getRawX();
                        downRawY = e.getRawY();
                        startL = lp.leftMargin;
                        startT = lp.topMargin;
                        moved = false;
                        view.setElevation(Ui.dp(act, 12));
                        return true;
                    case MotionEvent.ACTION_MOVE: {
                        int dx = (int) (e.getRawX() - downRawX);
                        int dy = (int) (e.getRawY() - downRawY);
                        if (Math.abs(dx) > Ui.dp(act, TOUCH_SLOP)
                                || Math.abs(dy) > Ui.dp(act, TOUCH_SLOP)) moved = true;
                        if (moved) {
                            lp.leftMargin = clamp(startL + dx, 0, Math.max(0, decor.getWidth() - side));
                            lp.topMargin = clamp(startT + dy, 0, Math.max(0, decor.getHeight() - side));
                            view.setLayoutParams(lp);
                        }
                        return true;
                    }
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL: {
                        view.setElevation(Ui.dp(act, 8));
                        if (!moved) {
                            click.run();
                            return true;
                        }
                        // 吸附：靠近哪边就贴哪边，别停在屏幕正中间挡内容
                        int w = decor.getWidth();
                        int half = w / 2;
                        int l = lp.leftMargin + side / 2 < half ? Ui.dp(act, 6)
                                : Math.max(0, w - side - Ui.dp(act, 6));
                        lp.leftMargin = l;
                        view.setLayoutParams(lp);
                        Anim.snap(view);
                        save(act, key + "_x", w <= side ? 0f : (float) l / (w - side));
                        save(act, key + "_y", decor.getHeight() <= side ? 0f
                                : (float) lp.topMargin / (decor.getHeight() - side));
                        return true;
                    }
                }
                return false;
            }
        });
    }
}
