package com.xunliu.downloader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.res.Configuration;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.os.Build;
import android.os.IBinder;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.WindowManager;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 2.30.192：下载进度也上岛。
 *
 * 跟授权码那条岛同一套骨架（前台服务 + TYPE_APPLICATION_OVERLAY），差别只有两处：
 *   1) 窗口高 48dp，多塞得下一条 3dp 的进度条；
 *   2) 点它不是复制，是跳进下载页。
 *
 * 内容由 DlPin 从主线程推过来（同进程，静态字段直传，不走 binder）。
 * 配色自己画，不碰 Ui 里依赖 Activity 主题的取色方法 —— Service 的 Theme 跟 Activity 不是一套。
 */
public class DlPinService extends Service {

    static final String CH = "xunliu_dl_pin";
    static final int ID_FS = 4209;

    /** DlPin 靠这两个字段判断：服务起没起来、窗口挂没挂上。 */
    static volatile DlPinService INSTANCE;
    static volatile boolean alive;
    static volatile String why;

    static final int TONE_RUN = 0;
    static final int TONE_WAIT = 1;
    static final int TONE_DONE = 2;
    static final int TONE_ERR = 3;

    private WindowManager wm;
    private View island;
    private TextView dotTv;
    private TextView nameTv;
    private TextView rightTv;
    private Bar bar;

    @Override
    public IBinder onBind(Intent i) {
        return null;
    }

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            INSTANCE = this;
            // 2.30.420：以前前台没起来（foreground 内部 catch 后 stopSelf）这里还接着 build()，
            // 服务将死却先挂了一层悬浮窗，下次 push 又推给一个正在销毁的窗口。
            // 现在前台起不来就直接收摊，后面什么都不挂。
            if (!foreground(null, null, -1)) {
                stopSelf();
                return;
            }
            wm = (WindowManager) getSystemService(Context.WINDOW_SERVICE);
            build();
        } catch (Throwable e) {
            alive = false;
            why = e.getClass().getSimpleName();
            try {
                stopSelf();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 2.30.420：Android 15+ 前台服务超时回调（dataSync 类型 6 小时）。
     * 编译用的是 compileSdk 33，没有 @Override 也不冲突：系统 35+ 会按签名回调进来。
     * 默认实现会抛异常把 App 带走，这里自己收：撤岛 + 停服务，下载本身不受影响。
     */
    public void onTimeout(int startId) {
        try {
            com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.CRASH,
                    "fgs.timeout", "下载进度前台服务超时，自动收起", null);
        } catch (Throwable ignored) {
        }
        try {
            DlPin.hide();
        } catch (Throwable ignored) {
        }
        try {
            stopSelf(startId);
        } catch (Throwable ignored) {
        }
    }

    public void onTimeout(int startId, int fgsType) {
        onTimeout(startId);
    }

    @Override
    public int onStartCommand(Intent it, int flags, int startId) {
        return START_NOT_STICKY;
    }

    @Override
    public void onConfigurationChanged(Configuration c) {
        super.onConfigurationChanged(c);
        layout();
    }

    /** @return true = startForeground 成功；false = 没起来（已记录）。 */
    private boolean foreground(String title, String sub, int pct) {
        try {
            NotificationManager m = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (Build.VERSION.SDK_INT >= 26 && m != null) {
                NotificationChannel ch = new NotificationChannel(CH, "下载进度常驻",
                        NotificationManager.IMPORTANCE_LOW);
                ch.setShowBadge(false);
                ch.setSound(null, null);
                m.createNotificationChannel(ch);
            }
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CH) : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(title == null ? "下载挂在屏幕顶上" : title)
                    .setContentText(sub == null ? "进度在这条岛上看" : sub)
                    .setOngoing(true)
                    .setShowWhen(false);
            if (pct >= 0) b.setProgress(100, pct, pct == 100);
            startForeground(ID_FS, b.build());
            return true;
        } catch (Throwable t) {
            // 2.30.419：以前这里把异常整个吞掉 —— 服务没进前台态，系统 5 秒后抛
            // ForegroundServiceDidNotStartInTimeException（主线程），表现就是「打开就闪退」。
            // 现在失败就自己收摊：用户丢的只是一层悬浮显示，App 不该为它陪葬。
            try {
                com.xunliu.downloader.log.Logx.eventWarn(
                        com.xunliu.downloader.log.Logx.CRASH, "fgs.fail",
                        t.getClass().getSimpleName() + ": " + t.getMessage(), null);
            } catch (Throwable ignored) {
            }
            return false;
        }
    }

    /** 更新前台通知（服务已经 startForeground 过，这里只用 notify 刷同一条）。 */
    private void syncNotify(String title, String sub, int pct) {
        try {
            NotificationManager m = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            if (m == null) return;
            Notification.Builder b = Build.VERSION.SDK_INT >= 26
                    ? new Notification.Builder(this, CH) : new Notification.Builder(this);
            b.setSmallIcon(android.R.drawable.stat_sys_download)
                    .setContentTitle(title == null ? "下载" : title)
                    .setContentText(sub == null ? "" : sub)
                    .setOngoing(true)
                    .setShowWhen(false);
            if (pct >= 0) b.setProgress(100, pct, false);
            m.notify(ID_FS, b.build());
        } catch (Throwable ignored) {
        }
    }

    private void build() {
        try {
            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            col.setBackground(capsule());
            col.setPadding(Ui.dp(this, 12), Ui.dp(this, 10),
                    Ui.dp(this, 12), Ui.dp(this, 9));

            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);

            dotTv = new TextView(this);
            dotTv.setText("");
            dotTv.setBackground(dotBg(0xFFF0A15A));
            row.addView(dotTv, new LinearLayout.LayoutParams(Ui.dp(this, 8), Ui.dp(this, 8)));

            nameTv = new TextView(this);
            nameTv.setTextSize(11.5f);
            nameTv.setTextColor(0xFFEDEDED);
            nameTv.setSingleLine(true);
            nameTv.setEllipsize(android.text.TextUtils.TruncateAt.END);
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(0, -2, 1f);
            nlp.leftMargin = Ui.dp(this, 8);
            row.addView(nameTv, nlp);

            rightTv = new TextView(this);
            rightTv.setTextSize(10.5f);
            rightTv.setTextColor(0xFFF0A15A);
            rightTv.setTypeface(Typeface.create(Typeface.MONOSPACE, Typeface.BOLD));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-2, -2);
            rlp.leftMargin = Ui.dp(this, 8);
            row.addView(rightTv, rlp);

            col.addView(row, new LinearLayout.LayoutParams(-1, Ui.dp(this, 18)));

            bar = new Bar(this);
            LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, Ui.dp(this, 3));
            blp.topMargin = Ui.dp(this, 6);
            col.addView(bar, blp);

            island = col;
            col.setOnTouchListener(new View.OnTouchListener() {
                private float downRawX, downRawY;
                private int startX, startY;
                private boolean moved;

                @Override
                public boolean onTouch(View v, MotionEvent e) {
                    switch (e.getActionMasked()) {
                        case MotionEvent.ACTION_DOWN:
                            downRawX = e.getRawX();
                            downRawY = e.getRawY();
                            startX = curX;
                            startY = curY;
                            moved = false;
                            return true;
                        case MotionEvent.ACTION_MOVE: {
                            float dx = e.getRawX() - downRawX;
                            float dy = e.getRawY() - downRawY;
                            int slop = ViewConfiguration.get(DlPinService.this).getScaledTouchSlop();
                            if (!moved && Math.abs(dx) < slop && Math.abs(dy) < slop) return true;
                            moved = true;
                            try {
                                WindowManager.LayoutParams p =
                                        (WindowManager.LayoutParams) v.getLayoutParams();
                                int w = Ui.dp(DlPinService.this, 300);
                                int h = Ui.dp(DlPinService.this, 48);
                                int sw = getResources().getDisplayMetrics().widthPixels;
                                int sh = getResources().getDisplayMetrics().heightPixels;
                                p.x = clamp(startX + (int) dx, 0, Math.max(0, sw - w));
                                p.y = clamp(startY + (int) dy, 0, Math.max(0, sh - h));
                                curX = p.x;
                                curY = p.y;
                                wm.updateViewLayout(v, p);
                            } catch (Throwable ignored) {
                            }
                            return true;
                        }
                        case MotionEvent.ACTION_UP:
                            if (moved) {
                                keepX = curX;
                                keepY = curY;
                            } else {
                                openList();
                            }
                            return true;
                        case MotionEvent.ACTION_CANCEL:
                            if (moved) {
                                keepX = curX;
                                keepY = curY;
                            }
                            return true;
                    }
                    return false;
                }
            });
            wm.addView(col, params());
            alive = true;
            why = "";
        } catch (Throwable e) {
            alive = false;
            why = e.getClass().getSimpleName() + (e.getMessage() == null ? "" : ": " + e.getMessage());
            android.util.Log.w("DlPin", "overlay addView failed", e);
        }
    }

    /** 拖过之后停在哪，本进程内记住。没拖过就是状态栏下面正中（有码岛就让开一档）。 */
    private static int keepX = -1;
    private static int keepY = -1;
    private int curX;
    private int curY;

    private WindowManager.LayoutParams params() {
        int type = Build.VERSION.SDK_INT >= 26
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        int w = Ui.dp(this, 300);
        int h = Ui.dp(this, 48);
        int sw = getResources().getDisplayMetrics().widthPixels;
        int sh = getResources().getDisplayMetrics().heightPixels;
        WindowManager.LayoutParams p = new WindowManager.LayoutParams(
                w, h, type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        p.gravity = Gravity.TOP | Gravity.START;
        p.x = keepX >= 0 ? clamp(keepX, 0, Math.max(0, sw - w))
                : Math.max(0, (sw - w) / 2);
        int top = GhLoginSheet.statusTop(this) + Ui.dp(this, 6);
        // 授权码那条岛也在这一带 —— 两条同时挂的时候往下让一档，别叠成一坨
        if (GhPinService.alive && keepY < 0) top += Ui.dp(this, 52);
        // 系统岛（小米焦点通知 / AOSP 16 实时动态）已经在顶上显示了，自绘这条再让一档，
        // 别跟系统那条压在一起；它只是个兜底，露一半也够看
        if (DlFocus.active && keepY < 0) top += Ui.dp(this, 50);
        p.y = keepY >= 0 ? clamp(keepY, 0, Math.max(0, sh - h)) : top;
        curX = p.x;
        curY = p.y;
        return p;
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    private void layout() {
        try {
            if (wm != null && island != null) wm.updateViewLayout(island, params());
        } catch (Throwable ignored) {
        }
    }

    /** 系统岛出现/消失时重新贴一次位置。 */
    static void relayout() {
        DlPinService s = INSTANCE;
        if (s != null) s.layout();
    }

    /** 自己画，不走 Ui.sheetBg —— Service 的 Theme 跟 Activity 不是一套。 */
    private android.graphics.drawable.Drawable capsule() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(this, 18f));
        g.setColor(0xF214161A);
        g.setStroke(Ui.dp(this, 1f), 0x33FFFFFF);
        return g;
    }

    private android.graphics.drawable.Drawable dotBg(int color) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(color);
        return g;
    }

    /** 点岛跳下载页。后台启动 Activity 在部分 ROM 上会被拦，拦了就算了，岛本身还在。 */
    private void openList() {
        try {
            Intent i = new Intent(this, DownloadsActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Throwable ignored) {
        }
    }

    /** DlPin 调进来刷内容。必须在主线程。 */
    static void push(String title, String right, float frac, int tone) {
        DlPinService s = INSTANCE;
        if (s == null) return;
        s.apply(title, right, frac, tone);
    }

    private void apply(String title, String right, float frac, int tone) {
        try {
            int col = tone == TONE_DONE ? 0xFF4CC98A
                    : tone == TONE_ERR ? 0xFFE5645A
                    : tone == TONE_WAIT ? 0xFF8A93A0 : 0xFFF0A15A;
            if (dotTv != null) dotTv.setBackground(dotBg(col));
            if (nameTv != null) nameTv.setText(title == null ? "" : title);
            if (rightTv != null) {
                rightTv.setText(right == null ? "" : right);
                rightTv.setTextColor(col);
            }
            if (bar != null) bar.setFrac(frac, col);
            int pct = frac <= 0 ? 0 : (int) Math.min(100, frac * 100);
            syncNotify(title, right, pct);
        } catch (Throwable ignored) {
        }
    }

    /** 3dp 的进度条：底 + 填充两笔画完，简单到不可能取不到颜色。 */
    static final class Bar extends View {
        private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
        private float frac;
        private int color = 0xFFF0A15A;

        Bar(Context c) {
            super(c);
        }

        void setFrac(float f, int col) {
            frac = f < 0 ? 0 : (f > 1 ? 1 : f);
            color = col;
            invalidate();
        }

        @Override
        protected void onDraw(Canvas c) {
            int w = getWidth();
            int h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            p.setColor(0xFF2A2F36);
            c.drawRoundRect(0, 0, w, h, r, r, p);
            if (frac > 0) {
                p.setColor(color);
                c.drawRoundRect(0, 0, Math.max(h, w * frac), h, r, r, p);
            }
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
        if (INSTANCE == this) INSTANCE = null;
        super.onDestroy();
    }
}
