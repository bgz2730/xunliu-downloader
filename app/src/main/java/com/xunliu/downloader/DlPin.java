package com.xunliu.downloader;

import android.content.Context;
import android.content.Intent;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.provider.Settings;

import java.util.List;

/**
 * 2.30.192：下载进度岛的门面。2.30.193 修「删任务后岛卡死」。
 *
 * 谁在推内容：DownloadEngine.notifyChanged() 每次状态变了都会来敲一下；
 * 它敲得很勤（下载线程里几十一百毫秒一次），所以这里必须自己节流。
 *
 * 但节流不能吞事件 —— 删任务时 notifyChanged 只来一次，要是正好落在节流窗口里被丢掉，
 * 后面就再没有任何通知把岛收掉，于是它停在已删那条的进度上一直挂着。
 * 现在三把锁：
 *   ① 节流改成「限频但补尾帧」：被压下的那次一定延后补跑；
 *   ② 删除走 dropped()，即时收，不等下一帧；
 *   ③ 下载中每 5 秒自检一次，任务没了就收（连通知全丢也能自愈）。
 */
public final class DlPin {

    /** 视图最短刷新间隔。速度文本变得快，靠这个压住。 */
    private static final long MIN_PUSH = 500;
    /** 引擎通知的最小处理间隔。 */
    private static final long MIN_TICK = 150;
    /**
     * 起服务请求的冷却：只防同一帧里反复喊 start。
     * 不能用长退避（30 秒那种）—— 连着下第二个包时岛会一直不出来。
     */
    private static final long START_COOLDOWN = 2000;
    /** 下载中的自检周期。 */
    private static final long WATCH_MS = 5000;

    private static final Handler H = new Handler(Looper.getMainLooper());

    private static volatile long lastTick;
    /** 有被节流压下的一次，等 FLUSH 补跑。 */
    private static boolean pending;
    private static Context appRef;

    private static long lastPush;
    private static String lastKey = "";
    private static long lastStartAt;
    /** 上一帧还活着的任务数。-1 = 还没算过。 */
    private static int lastActive = -1;
    /** 收尾那一下已经亮过了，别反复亮。 */
    private static boolean tailShown;
    /** 岛上正显示的那条任务 id，删它的时候要立刻收。 */
    private static String shownId;
    /** 自检任务有没有在排队。 */
    private static boolean watchdogOn;

    private DlPin() {
    }

    /** 引擎每次状态变化都会调这个。任意线程都行。 */
    public static void sync(final Context c) {
        if (c == null) return;
        final Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        appRef = app;

        long n = System.currentTimeMillis();
        if (n - lastTick < MIN_TICK) {
            // 压下了也不能丢：这一次延后必须跑，否则「只来一次」的通知（删任务就是这样）永远不生效
            if (!pending) {
                pending = true;
                H.postDelayed(FLUSH, Math.max(1, MIN_TICK - (n - lastTick)));
            }
            return;
        }
        lastTick = n;
        runTick(app);
    }

    /** 补跑被节流压下的那一次。 */
    private static final Runnable FLUSH = new Runnable() {
        @Override
        public void run() {
            pending = false;
            Context c = appRef;
            if (c == null) return;
            lastTick = System.currentTimeMillis();
            runTick(c);
        }
    };

    private static void runTick(final Context c) {
        if (Looper.myLooper() == Looper.getMainLooper()) {
            tick(c);
        } else {
            H.post(new Runnable() {
                @Override
                public void run() {
                    tick(c);
                }
            });
        }
    }

    /** 不看节流，立刻算一帧。 */
    private static void forceTick(final Context c) {
        lastTick = System.currentTimeMillis();
        pending = false;
        runTick(c);
    }

    private static void tick(Context c) {
        try {
            List<Task> ts = DownloadEngine.get(c).getTasks();
            Task run = null;
            int queued = 0;
            int done = 0;
            int err = 0;
            for (Task t : ts) {
                if (t.status == Task.RUNNING) {
                    if (run == null) run = t;
                } else if (t.status == Task.QUEUED) {
                    queued++;
                } else if (t.status == Task.DONE) {
                    done++;
                } else if (t.status == Task.ERROR) {
                    err++;
                }
            }

            long now = System.currentTimeMillis();
            int active = (run != null ? 1 : 0) + queued;

            if (run != null) {
                tailShown = false;
                shownId = run.id;
                int pct = run.progress();
                String right;
                float frac;
                if (run.sizeUnknown()) {
                    right = Fmt.size(run.done);
                    frac = 0f;
                } else {
                    right = pct + "%";
                    if (run.speed > 0) right += " " + Fmt.speed(run.speed);
                    frac = pct / 100f;
                }
                push(c, run.name, right, frac, 0, now);
                // 顺手推一条给小米官方超级岛（有白名单才真上岛，没有就一声不响）
                DlFocus.push(c, run.name, pct, run.speed, run.sizeUnknown(), run.done, run.size);
            } else if (queued > 0) {
                tailShown = false;
                push(c, "排队 " + queued + " 条", "等待", 0f, 1, now);
            } else if (lastActive > 0) {
                // 边沿：刚才还有活儿，现在没了
                if (done == 0 && err == 0) {
                    // 一个成品都没有也没失败 —— 就是用户自己把任务删了，直接收，别留个「0 条」的尾巴
                    hide();
                } else if (!tailShown) {
                    tailShown = true;
                    String title = err > 0 ? ("有 " + err + " 条没下成") : ("下载完了 · " + done + " 条");
                    String right = err > 0 ? "看记录" : "100%";
                    push(c, title, right, err > 0 ? 0f : 1f, err > 0 ? 3 : 2, now);
                    long stay = err > 0 ? 5000 : 3000;
                    H.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            hide();
                        }
                    }, stay);
                }
            }

            lastActive = active;
            if (run != null) armWatch(c);
        } catch (Throwable ignored) {
        }
    }

    /** 下载中就挂个自检：5 秒后回头看任务还在不在，全丢了没人通知也能自己收。 */
    private static void armWatch(Context c) {
        // 2.30.366（体检项）：原来直接存传进来的 Context —— 从 Activity 调进来就是一份
        // 静态持有 Activity 的引用，页面销毁后这玩意还在，属于典型泄漏。统一转成 Application。
        appRef = c == null ? null
                : (c.getApplicationContext() == null ? c : c.getApplicationContext());
        if (watchdogOn) return;
        watchdogOn = true;
        H.postDelayed(WATCH, WATCH_MS);
    }

    private static final Runnable WATCH = new Runnable() {
        @Override
        public void run() {
            watchdogOn = false;
            Context c = appRef;
            if (c == null) return;
            // 直接算一帧：走 tick，run 还在它自己会重新挂上自检；不在了就走收尾/收岛
            tick(c);
        }
    };

    /**
     * 删任务时由 DownloadEngine.cancel() 直接喊一声。
     * 删的正是岛上那条 → 立刻收，不等通知、不等 5 秒自检；
     * 删的是别的（排队的）→ 立刻重算一帧，让内容换成剩下那条。
     */
    public static void dropped(final Context c, final Task t) {
        if (c == null) return;
        final Context app = c.getApplicationContext() == null ? c : c.getApplicationContext();
        Runnable r = new Runnable() {
            @Override
            public void run() {
                String id = t == null ? null : t.id;
                if (shownId == null || shownId.equals(id)) {
                    hide();
                } else {
                    forceTick(app);
                }
            }
        };
        if (Looper.myLooper() == Looper.getMainLooper()) {
            r.run();
        } else {
            H.post(r);
        }
    }

    private static void push(Context c, String title, String right, float frac, int tone, long now) {
        String key = title + "|" + right + "|" + tone;
        boolean same = key.equals(lastKey);
        if (same && now - lastPush < MIN_PUSH) return;

        if (DlPinService.INSTANCE == null) {
            if (now - lastStartAt < START_COOLDOWN) return;
            lastStartAt = now;
            if (!start(c)) return;
        }
        // 推成功了才记账：起服务失败时要是先记了 key，重启成功后第一次内容会被当成重复吞掉
        lastKey = key;
        lastPush = now;
        DlPinService.push(title, right, frac, tone);
    }

    /** 没给悬浮窗权限就不折腾，下载本身照旧。 */
    private static boolean start(Context c) {
        try {
            if (!Settings.canDrawOverlays(c)) return false;
            Intent i = new Intent(c, DlPinService.class);
            if (Build.VERSION.SDK_INT >= 26) c.startForegroundService(i);
            else c.startService(i);
            return true;
        } catch (Throwable t) {
            return false;
        }
    }

    /** 收岛：让服务自己退，省得再要一个 Context。 */
    public static void hide() {
        // 官方岛也要按规矩收：发一条 cancel:true，光撤通知不干净
        try {
            DlFocus.end(appRef);
        } catch (Throwable ignored) {
        }
        DlPinService s = DlPinService.INSTANCE;
        if (s != null) {
            try {
                s.stopSelf();
            } catch (Throwable ignored) {
            }
        }
        // stopSelf 要等一会儿才 onDestroy，这期间要是有新下载来 push，
        // INSTANCE 还指着将死的那个服务，内容会打进一个没人看的窗口 —— 先摘掉
        DlPinService.INSTANCE = null;
        DlPinService.alive = false;
        lastKey = "";
        lastActive = -1;
        tailShown = false;
        lastStartAt = 0;
        shownId = null;
        pending = false;
    }

    /** 用户手动关（比如以后再挂设置开关）。 */
    public static void off(Context c) {
        try {
            if (c != null) c.stopService(new Intent(c, DlPinService.class));
        } catch (Throwable ignored) {
        }
        DlPinService.INSTANCE = null;
        DlPinService.alive = false;
        lastKey = "";
        lastActive = -1;
        tailShown = false;
        lastStartAt = 0;
        shownId = null;
        pending = false;
        watchdogOn = false;
        H.removeCallbacks(WATCH);
    }
}
