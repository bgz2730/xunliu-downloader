package com.xunliu.downloader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.30.188：让授权码那条岛活到 App 外面去。
 *
 * 之前那条岛是 Dialog，依附 Activity —— 一按 home 回桌面、或者跳到第三方浏览器，
 * 岛跟着窗口一起没了，等你在浏览器里点同意的时候反而看不到码。
 *
 * 改成两件事：
 *   1) 窗口换成 TYPE_APPLICATION_OVERLAY（系统级，压在别的 App 上面）
 *   2) 外面套一层前台服务，App 退到后台也不被顺手杀掉
 *
 * 权限要 SYSTEM_ALERT_WINDOW，用户没给就由 GhPin 退回 Dialog 兜底，登录流程不受影响。
 */
public class GhPinService extends Service {

    private static final String CH = "xunliu_gh_pin";
    private static final int ID_FS = 4208;

    /** 窗口到底加没加上 —— GhPin 靠这两个字段决定要不要退回 Dialog。 */
    static volatile boolean alive;
    static volatile String why;

    private WindowManager wm;
    private View island;
    private TextView codeTv;
    private TextView leftTv;

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        foreground();
        wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
        build();
    }

    @Override
    public int onStartCommand(Intent it, int flags, int startId) {
        if (it != null) {
            String code = it.getStringExtra("code");
            int min = it.getIntExtra("minutes", 15);
            fill(code, min);
        }
        return START_NOT_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        layout();
    }

    private void foreground() {
        try {
            NotificationManager m = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && m != null) {
                NotificationChannel ch = new NotificationChannel(CH, "授权码常驻",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                ch.setSound(null, null);
                m.createNotificationChannel(ch);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CH) : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.ic_lock_lock)
                    .setContentTitle("授权码挂在屏幕顶部")
                    .setContentText("等你在网页上点同意")
                    .setOngoing(true)
                    .setShowWhen(false);
            startForeground(ID_FS, b.build());
        } catch (Throwable t) {
            // 2.30.419：以前这里把异常整个吞掉 —— 服务没进前台态，系统 5 秒后抛
            // ForegroundServiceDidNotStartInTimeException（主线程），表现就是「打开就闪退」。
            // 现在失败就自己收摊：用户丢的只是一层悬浮显示，App 不该为它陪葬。
            com.xunliu.downloader.log.Logx.eventWarn(
                    com.xunliu.downloader.log.Logx.CRASH, "fgs.fail",
                    t.getClass().getSimpleName() + ": " + t.getMessage(), null);
            try {
                stopSelf();
            } catch (Throwable ignored) {
            }
        }
    }

    private void build() {
        try {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setBackground(capsule());
            int pp = Ui.dp(this, 12);
            row.setPadding(pp, 0, pp, 0);

            TextView dot = new TextView(this);
            dot.setText("G");
            dot.setTextSize(11f);
            dot.setTypeface(Typeface.DEFAULT_BOLD);
            dot.setTextColor(0xFFFFFFFF);
            dot.setGravity(Gravity.CENTER);
            dot.setBackground(dotBg());
            row.addView(dot, new LinearLayout.LayoutParams(Ui.dp(this, 20), Ui.dp(this, 20)));

            codeTv = new TextView(this);
            codeTv.setTextSize(12.5f);
            codeTv.setTextColor(0xFFEDEDED);
            codeTv.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            clp.leftMargin = Ui.dp(this, 9);
            row.addView(codeTv, clp);

            leftTv = new TextView(this);
            leftTv.setTextSize(10f);
            leftTv.setTextColor(0xFF9AA3B2);
            row.addView(leftTv);

            island = row;
            row.setOnTouchListener(new View.OnTouchListener() {
                private float downRawX, downRawY;
                private int startX, startY;
                private boolean moved;

                @Override
                public boolean onTouch(View v, android.view.MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case android.view.MotionEvent.ACTION_DOWN:
                            downRawX = e.getRawX();
                            downRawY = e.getRawY();
                            startX = curX;
                            startY = curY;
                            moved = false;
                            return true;
                        case android.view.MotionEvent.ACTION_MOVE: {
                            float dx = e.getRawX() - downRawX;
                            float dy = e.getRawY() - downRawY;
                            int slop = android.view.ViewConfiguration.get(GhPinService.this)
                                    .getScaledTouchSlop();
                            if (!moved && Math.abs(dx) < slop && Math.abs(dy) < slop) return true;
                            moved = true;
                            try {
                                android.view.WindowManager.LayoutParams p = (android.view.WindowManager.LayoutParams)
                                        v.getLayoutParams();
                                int w = Ui.dp(GhPinService.this, 300);
                                int screenW = getResources().getDisplayMetrics().widthPixels;
                                int h = Ui.dp(GhPinService.this, 44);
                                int screenH = getResources().getDisplayMetrics().heightPixels;
                                p.x = clamp(startX + (int) dx, 0, Math.max(0, screenW - w));
                                p.y = clamp(startY + (int) dy, 0, Math.max(0, screenH - h));
                                curX = p.x;
                                curY = p.y;
                                wm.updateViewLayout(v, p);
                            } catch (Throwable ignored) {
                            }
                            return true;
                        }
                        case android.view.MotionEvent.ACTION_UP:
                            if (moved) {
                                keepX = curX;
                                keepY = curY;
                            } else {
                                copyCode();
                            }
                            return true;
                        case android.view.MotionEvent.ACTION_CANCEL:
                            if (moved) {
                                keepX = curX;
                                keepY = curY;
                            }
                            return true;
                    }
                    return false;
                }
            });
            wm.addView(row, params());
            alive = true;
            why = "";
        } catch (Throwable e) {
            alive = false;
            why = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            android.util.Log.w("GhPin", "overlay addView failed", e);
        }
    }

    /** 拖过之后停在哪，本进程内记住。没拖过就是状态栏下面正中。 */
    private static int keepX = -1;
    private static int keepY = -1;
    private int curX;
    private int curY;

    private WindowManager.LayoutParams params() {
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int w = Ui.dp(this, 300);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                w, Ui.dp(this, 44), type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        // 用 START 而不是 CENTER_HORIZONTAL：拖的时候 x 就是绝对坐标，加减好算
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = keepX >= 0 ? clamp(keepX, 0, Math.max(0, screenW - w))
                : Math.max(0, (screenW - w) / 2);
        p.y = keepY >= 0 ? clamp(keepY, 0, Math.max(0,
                getResources().getDisplayMetrics().heightPixels - Ui.dp(this, 44)))
                : GhLoginSheet.statusTop(this) + Ui.dp(this, 6);
        curX = p.x;
        curY = p.y;
        return p;
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** 转屏、换挖孔方向之后重新贴一次状态栏。 */
    private void layout() {
        try {
            if (wm != null && island != null) wm.updateViewLayout(island, params());
        } catch (Throwable ignored) {
        }
    }

    /** 自己画，不走 Ui.sheetBg —— Service 的 Theme 跟 Activity 不是一套，取属性容易空。 */
    private android.graphics.drawable.Drawable capsule() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(this, 22f));
        g.setColor(0xF214161A);
        g.setStroke(Ui.dp(this, 1f), 0x33FFFFFF);
        return g;
    }

    private android.graphics.drawable.Drawable dotBg() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(0xFFF0A15A);
        return g;
    }

    /** 没拖动就是点击 —— 复制码。 */
    private void copyCode() {
        try {
            String c = codeTv == null || codeTv.getText() == null
                    ? "" : codeTv.getText().toString().trim();
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && !c.isEmpty()) {
                cm.setPrimaryClip(android.content.ClipData.newPlainText("code", c));
                android.widget.Toast.makeText(this, "码已复制", android.widget.Toast.LENGTH_SHORT).show();
            }
        } catch (Throwable ignored) {
        }
    }

    private void fill(String code, int min) {
        try {
            if (codeTv != null) codeTv.setText(code == null ? "" : code);
            if (leftTv != null) leftTv.setText(" · " + Math.max(1, min) + " 分");
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onDestroy() {
        try {
            if (wm != null && island != null) wm.removeView(island);
        } catch (Throwable ignored) {
            try {
                if (wm != null && island != null) wm.removeViewImmediate(island);
            } catch (Throwable ignored2) {
            }
        }
        island = null;
        alive = false;
        super.onDestroy();
    }
}
