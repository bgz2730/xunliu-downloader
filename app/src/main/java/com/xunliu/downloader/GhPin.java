package com.xunliu.downloader;

import android.app.Dialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Typeface;
import android.net.Uri;
import android.os.Build;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/**
 * 2.30.188：授权码那条岛，两种活法。
 *
 * 有悬浮窗权限 —— 走 {@link GhPinService}，TYPE_APPLICATION_OVERLAY 的系统级窗口，
 * 按 home 回桌面、跳去第三方浏览器点同意，岛都在顶部挂着。
 *
 * 没权限 —— 退回一个透明 Dialog，只在本 App 里可见，登录流程照走，不因为权限把事卡住。
 */
final class GhPin {

    private static Dialog dlg;
    private static TextView codeTv;
    private static TextView leftTv;
    private static String codeNow;
    private static boolean running;

    /** 本进程里只提示过一次去开权限，别每点一次登录就跳一次设置。 */
    private static boolean asked;

    private GhPin() {
    }

    static boolean canOverlay(Context c) {
        try {
            return Build.VERSION.SDK_INT < 23 || Settings.canDrawOverlays(c);
        } catch (Throwable e) {
            return false;
        }
    }

    /**
     * 码到手了。
     * @param act  兜底 Dialog 要用；传 null 就只能走服务
     */
    static void show(AppCompatActivity act, String code, int minutes) {
        codeNow = code;
        if (act != null && canOverlay(act.getApplicationContext())) {
            try {
                Intent i = new Intent(act.getApplicationContext(), GhPinService.class);
                i.putExtra("code", code);
                i.putExtra("minutes", minutes);
                // 弹层正开着，App 在前台，这时候起前台服务不受后台限制
                if (Build.VERSION.SDK_INT >= 26) act.startForegroundService(i);
                else act.startService(i);
                running = true;
                if (dlg != null && dlg.isShowing()) dlg.dismiss();
                // 700ms 后还不 alive，说明系统把 overlay 拒了 —— 退回 App 内弹窗，别让人以为没码
                final AppCompatActivity a = act;
                final String c = code;
                final int m = minutes;
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (GhPinService.alive) return;
                        // 2.30.368：这 700ms 里页面可能已经关了 —— 拿已销毁的页面建 Dialog 必崩（BadToken），
                        // 而且建出来没人关，静态 dlg 就一直把那个页面钉在内存里
                        if (a.isFinishing() || a.isDestroyed()) return;
                        String w = GhPinService.why;
                        dialogFallback(a, c, m);
                        if (w != null && !w.isEmpty()) Tip.show(a, "悬浮窗没起来：" + w);
                    }
                }, 700);
                return;
            } catch (Throwable ignored) {
            }
        }
        dialogFallback(act, code, minutes);
    }

    /** 没权限时的那条路：还是那个透明 Dialog，只能本 App 内看见。 */
    private static void dialogFallback(AppCompatActivity act, String code, int minutes) {
        if (act == null || act.isFinishing() || act.isDestroyed()) return;
        try {
            if (dlg != null && dlg.isShowing()) {
                fill(code, minutes);
                return;
            }
            final Dialog d = new Dialog(act, android.R.style.Theme_Translucent_NoTitleBar);
            dlg = d;
            d.setCanceledOnTouchOutside(false);

            LinearLayout row = new LinearLayout(act);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(Ui.sheetBg(act, 22f));
            int pp = Ui.dp(act, 12);
            row.setPadding(pp, 0, pp, 0);

            TextView dot = new TextView(act);
            dot.setText("G");
            dot.setTextSize(11f);
            dot.setTypeface(Typeface.DEFAULT_BOLD);
            dot.setTextColor(0xFFFFFFFF);
            dot.setGravity(Gravity.CENTER);
            dot.setBackground(Ui.pillPrimary(act));
            row.addView(dot, new LinearLayout.LayoutParams(Ui.dp(act, 20), Ui.dp(act, 20)));

            codeTv = new TextView(act);
            codeTv.setTextSize(12.5f);
            codeTv.setTextColor(Ui.textPrimary(act));
            codeTv.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            clp.leftMargin = Ui.dp(act, 9);
            row.addView(codeTv, clp);

            leftTv = new TextView(act);
            leftTv.setTextSize(10f);
            leftTv.setTextColor(Ui.textSecondary(act));
            row.addView(leftTv);

            int pad = Ui.dp(act, 4);
            LinearLayout wrap = new LinearLayout(act);
            wrap.setPadding(pad, pad, pad, pad);
            wrap.addView(row, new LinearLayout.LayoutParams(-1, Ui.dp(act, 44)));

            d.setContentView(wrap);
            Window w = d.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
                w.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                WindowManager.LayoutParams lp = w.getAttributes();
                lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
                lp.width = Ui.dp(act, 300);
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                lp.flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN;
                lp.dimAmount = 0f;
                lp.y = GhLoginSheet.statusTop(act.getWindow().getDecorView()) + Ui.dp(act, 6);
                w.setAttributes(lp);
            }

            fill(code, minutes);
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    copy(v.getContext(), codeNow);
                    Tip.show(v.getContext(), "码已复制");
                }
            });
            d.show();
        } catch (Throwable ignored) {
        }
    }

    /**
     * 没悬浮窗权限时提示一次，并直接打开那个设置页。
     * 不自动反复弹 —— 本进程只跳一次。
     */
    static void nudgeOverlay(AppCompatActivity act) {
        if (act == null || asked || canOverlay(act)) return;
        asked = true;
        try {
            Tip.show(act, "开个悬浮窗权限，就能把码挂到桌面上也能看见");
            Intent i = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + act.getPackageName()));
            act.startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    private static void fill(String code, int minutes) {
        try {
            if (codeTv != null) codeTv.setText(code);
            if (leftTv != null) leftTv.setText(" · " + Math.max(1, minutes) + " 分");
        } catch (Throwable ignored) {
        }
    }

    /**
     * 2.30.368 页面销毁时收尾：兜底 Dialog 是用那个 Activity 建的（dlg.getContext() == 该页），
     * 页面销毁了它还挂着，静态字段就把整页钉在内存里 —— 谁销毁谁关。
     */
    static void onActivityDestroyed(android.app.Activity a) {
        if (a == null || dlg == null) return;
        try {
            if (dlg.getContext() == a) {
                try {
                    dlg.dismiss();
                } catch (Throwable ignored) {
                }
                dlg = null;
                codeTv = null;
                leftTv = null;
            }
        } catch (Throwable ignored) {
        }
    }

    static void hide(Context c) {
        try {
            if (dlg != null) dlg.dismiss();
        } catch (Throwable ignored) {
        } finally {
            dlg = null;
            codeTv = null;
            leftTv = null;
        }
        if (running && c != null) {
            running = false;
            try {
                c.getApplicationContext().stopService(
                        new Intent(c.getApplicationContext(), GhPinService.class));
            } catch (Throwable ignored) {
            }
        }
    }

    private static void copy(Context c, String s) {
        try {
            ClipboardManager cm = (ClipboardManager) c.getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(ClipData.newPlainText("code", s));
        } catch (Throwable ignored) {
        }
    }
}
