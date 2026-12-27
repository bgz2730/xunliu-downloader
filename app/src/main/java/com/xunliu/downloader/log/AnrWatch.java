package com.xunliu.downloader.log;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import com.xunliu.downloader.App;

import org.json.JSONObject;

/**
 * 真 ANR 抓取：主线程连续 5 秒没处理完一条消息，就抓一次主线程堆栈并记一条 crash.anr（ERROR）。
 *
 * 为什么要单独一套（PerfWatch 里已经有 anr.suspect 了）：
 *   PerfWatch 只有在设置里打开「卡顿监测」时才安装，而 ANR 是「用户看到界面死了」的严重问题，
 *   必须默认就抓。这套只做一件事：往主线程扔一个每秒一次的「心跳」，看门狗线程发现心跳停了，
 *   就说明主线程真的被某段代码占住了。
 *
 * 为什么不会误报「空闲」：
 *   主线程空闲时消息队列是空的（停在 nativePollOnce），心跳会立刻被处理 —— 心跳停了只可能是
 *   正在执行某条消息。即便抓到的栈里还是含 nativePollOnce（极端时序），也直接丢掉不记。
 *
 * 线程：心跳在主线程（每次只改一个 long，纳秒级）；判定在独立的 anr-watchdog 线程。
 */
public final class AnrWatch {

    /** 心跳间隔（毫秒）：主线程每秒自报一次「我还活着」。 */
    private static final long PING_MS = 1000;
    /** 超过这么久没心跳 = 真 ANR（Android 对输入事件的标准是 5 秒）。 */
    private static final long ANR_MS = 5000;
    /** 两次 ANR 日志至少隔这么久，避免卡死期间刷屏。 */
    private static final long LOG_GAP_MS = 15000;
    /** 看门狗检查间隔（毫秒）。 */
    private static final long CHECK_MS = 500;
    /** 心跳 + 运行标记的落盘节拍（毫秒）。 */
    private static final long BEAT_MS = 5000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile long lastPing = 0;
    private static volatile long lastAnrLog = 0;
    private static volatile boolean installed = false;

    private AnrWatch() {
    }

    /** App.onCreate 里调用一次。线程：主线程。 */
    public static void install() {
        if (installed) return;
        installed = true;
        lastPing = SystemClock.uptimeMillis();

        // 心跳：每秒把自己「活着的时刻」写进 lastPing，然后 1 秒后再来一次
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                lastPing = SystemClock.uptimeMillis();
                MAIN.postDelayed(this, PING_MS);
            }
        });

        // 看门狗：每 500ms 看一次心跳是否停了
        Thread t = new Thread(new Runnable() {
            @Override
            public void run() {
                long lastBeat = 0;
                while (true) {
                    try {
                        Thread.sleep(CHECK_MS);
                    } catch (InterruptedException e) {
                        return;
                    }
                    try {
                        check();
                        // 顺手给 last_run 打心跳：进程万一被杀，下次启动能算出死在哪一刻
                        long now = SystemClock.uptimeMillis();
                        if (now - lastBeat >= BEAT_MS) {
                            lastBeat = now;
                            LastRun.beat();
                        }
                    } catch (Throwable ignored) {
                    }
                }
            }
        }, "anr-watchdog");
        t.setDaemon(true);
        t.setPriority(Thread.MIN_PRIORITY);
        t.start();
    }

    /** 主线程当前堆栈（只允许看门狗线程调用）。 */
    private static void check() {
        if (!App.isForeground()) return;      // 后台被系统冻结会造假 ANR，直接不判定
        long now = SystemClock.uptimeMillis();
        long idle = now - lastPing;
        if (idle < ANR_MS) return;
        if (now - lastAnrLog < LOG_GAP_MS) return;
        lastAnrLog = now;

        String stack = mainStack(50);
        if (stack.isEmpty() || stack.contains("nativePollOnce")) return;  // 空闲态，不算 ANR

        try {
            JSONObject d = new JSONObject();
            d.put("stuck_ms", idle);                       // 主线程卡了多少毫秒
            d.put("page", Logx.pageNow());                 // 卡住时在哪个页面
            d.put("main", stack);                          // 主线程堆栈（栈顶就是罪魁祸首）
            d.put("stack_from", "anr-watchdog");           // 栈是谁抓的（便于和 PerfWatch 区分）
            d.put("trim", MemWatch.trim());                // 当时的内存紧张等级
            d.put("avail_mb", MemWatch.availMB());         // 可用内存（MB）
            d.put("fg", App.isForeground());               // 是否前台（前台才判定）
            Logx.eventError(Logx.CRASH, LogEvents.CRASH_ANR,
                    "主线程 " + (idle / 1000) + " 秒没响应（ANR）· " + Logx.pageNow(), d);
        } catch (Throwable ignored) {
        }
        LastRun.beat();                                    // 让标记里的页面/内存保持最新
    }

    private static String mainStack(int n) {
        try {
            StackTraceElement[] st = Looper.getMainLooper().getThread().getStackTrace();
            StringBuilder sb = new StringBuilder();
            int c = 0;
            for (StackTraceElement e : st) {
                String s = e.toString();
                if (s.startsWith("java.lang.Thread.getStackTrace")) continue;
                sb.append("at ").append(s).append('\n');
                if (++c >= n) break;
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }
}
