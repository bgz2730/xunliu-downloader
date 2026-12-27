package com.xunliu.downloader.log;

import android.app.ActivityManager;
import android.content.ComponentCallbacks2;
import android.content.Context;
import android.content.res.Configuration;

import org.json.JSONObject;

/**
 * 内存压力观测：系统在「快没内存了」时会回调 onTrimMemory / onLowMemory，
 * 这是**进程被杀之前最后一次能说话的机会**，所以必须在里面留证据。
 *
 * 谁会调：系统主动调（App 里 registerComponentCallbacks 注册一次，进程生命周期内一直有效）。
 * 线程：回调都在主线程，但里面只做两次系统查询 + 一次日志入队（异步写盘），不会卡界面。
 * 脱敏：这里的字段全是数字，不涉及隐私。
 *
 * 三个静态查询方法（trim / availMB / lowMemory）同时给 env.snapshot 和 last_run 标记用。
 */
public final class MemWatch implements ComponentCallbacks2 {

    private static volatile int trim = -1;       // 最近一次 onTrimMemory 的等级（-1 表示还没回调过）
    private static volatile boolean low = false; // 是否回调过 onLowMemory
    private static volatile boolean installed = false;

    /** 内存压力回调（App 里挂上：清图片缓存 / 压缩接口 JSON 缓存）。实现方不要做重活。 */
    public interface Pressure {
        void onTrim(int level);

        void onLow();
    }

    private static volatile Pressure pressure;

    public static void setPressure(Pressure p) {
        pressure = p;
    }

    private MemWatch() {
    }

    /** App.onCreate 里调用一次。线程：主线程。 */
    private static final android.os.Handler H = new android.os.Handler(android.os.Looper.getMainLooper());
    private static int tick = 0;

    public static void install(Context c) {
        if (installed || c == null) return;
        installed = true;
        try {
            c.getApplicationContext().registerComponentCallbacks(new MemWatch());
        } catch (Throwable ignored) {
        }
        // 周期采样（2.16.0）：60 秒一条 mem.sample，每 5 分钟附带一条 log.health。
        // 队列积压、文件暴涨这类「日志自己把内存/IO 拖垮」的问题，只有周期看才看得出来。
        try {
            H.postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        sample();
                        if (++tick % 5 == 0) Logx.health();
                    } catch (Throwable ignored) {
                    }
                    H.postDelayed(this, 60000);
                }
            }, 60000);
        } catch (Throwable ignored) {
        }
    }

    /** 一条内存/GC 采样：Java 堆、Native 堆、GC 次数、系统可用内存、最近一次 trim 等级。 */
    private static void sample() {
        try {
            Runtime r = Runtime.getRuntime();
            long usedKb = (r.totalMemory() - r.freeMemory()) / 1024;
            long totalKb = r.totalMemory() / 1024;
            long maxKb = r.maxMemory() / 1024;
            long nativeKb = -1;
            try {
                nativeKb = android.os.Debug.getNativeHeapAllocatedSize() / 1024;
            } catch (Throwable ignored) {
            }
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("java_kb", usedKb);          // Java 堆已用（KB）
            d.put("java_total_kb", totalKb);   // Java 堆当前总量（KB）
            d.put("java_max_kb", maxKb);       // Java 堆上限（KB）
            d.put("native_kb", nativeKb);      // Native 堆已分配（KB，-1 = 读不到）
            d.put("avail_mb", availMB());      // 系统可用内存（MB）
            d.put("low", lowMemory());         // 是否被系统回调过低内存
            d.put("trim", trim());             // 最近一次 onTrimMemory 等级（-1 = 没回调过）
            d.put("pss_mb", pssMB());          // 进程实际占用的物理内存（MB）
            Logx.perf(Logx.INFO, LogEvents.MEM_SAMPLE, "Java " + (usedKb / 1024) + "MB / Native "
                    + (nativeKb < 0 ? "?" : (nativeKb / 1024) + "MB") + " / 系统可用 " + availMB() + "MB", d);
        } catch (Throwable ignored) {
        }
    }

    /** 最近一次内存紧张等级（给日志字段用）。-1 表示没被回调过。 */
    public static int trim() {
        return trim;
    }

    /** 是否处于低内存状态。 */
    public static boolean lowMemory() {
        return low;
    }

    /** 进程实际占用的物理内存（MB）：PSS，比 Java 堆更能反映「这个 App 到底吃多少」。 */
    public static long pssMB() {
        try {
            Context c = app();
            if (c == null) return -1;
            android.app.ActivityManager am =
                    (android.app.ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return -1;
            android.os.Debug.MemoryInfo[] mi =
                    am.getProcessMemoryInfo(new int[]{android.os.Process.myPid()});
            if (mi == null || mi.length == 0) return -1;
            return mi[0].getTotalPss() / 1024;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 可用内存（MB）：用系统 ActivityManager.MemoryInfo，比 Runtime 更接近真实剩余。 */
    public static long availMB() {
        try {
            Context c = app();
            if (c == null) return -1;
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return -1;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi.availMem / 1024 / 1024;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 系统总内存（MB）。 */
    public static long totalMB() {
        try {
            Context c = app();
            if (c == null) return -1;
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return -1;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi.totalMem / 1024 / 1024;
        } catch (Throwable t) {
            return -1;
        }
    }

    /** 系统是否自己认为「内存低」（lowMemory 标记，被杀前的直接信号）。 */
    public static boolean systemLow() {
        try {
            Context c = app();
            if (c == null) return false;
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            if (am == null) return false;
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            return mi.lowMemory;
        } catch (Throwable t) {
            return false;
        }
    }

    // ------------------------------------------------------------------ 系统回调

    @Override
    public void onTrimMemory(int level) {
        trim = level;
        try {
            Pressure p = pressure;
            if (p != null) p.onTrim(level);
        } catch (Throwable ignored) {
        }
        try {
            JSONObject d = new JSONObject();
            d.put("level", level);                       // 系统给的等级数字
            d.put("level_cn", levelCn(level));           // 等级的中文含义
            d.put("avail_mb", availMB());                // 可用内存（MB）
            d.put("total_mb", totalMB());                // 系统总内存（MB）
            d.put("system_low", systemLow());            // 系统是否已判定内存低
            d.put("page", Logx.pageNow());               // 当时在哪个页面
            d.put("trim", trim);                         // 与 last_run 标记对齐：最近一次等级
            // 临界等级（进程随时会被杀）升到 WARN，其余 INFO
            boolean critical = level >= TRIM_MEMORY_COMPLETE || level == TRIM_MEMORY_RUNNING_CRITICAL;
            if (critical) {
                Logx.eventWarn(Logx.PERF, LogEvents.MEM_TRIM,
                        "内存紧张（" + levelCn(level) + "）· 可用 " + availMB() + "MB", d);
            } else {
                Logx.event(Logx.PERF, LogEvents.MEM_TRIM,
                        "内存回调（" + levelCn(level) + "）· 可用 " + availMB() + "MB", d);
            }
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onLowMemory() {
        low = true;
        try {
            Pressure p = pressure;
            if (p != null) p.onLow();
        } catch (Throwable ignored) {
        }
        try {
            JSONObject d = new JSONObject();
            d.put("avail_mb", availMB());                // 可用内存（MB）
            d.put("total_mb", totalMB());                // 系统总内存（MB）
            d.put("trim", trim);                         // 最近一次 trim 等级
            d.put("page", Logx.pageNow());               // 当时页面
            Runtime r = Runtime.getRuntime();
            d.put("heap_used_mb", (r.totalMemory() - r.freeMemory()) / 1024 / 1024); // 本进程堆已用（MB）
            d.put("heap_max_mb", r.maxMemory() / 1024 / 1024);                       // 本进程堆上限（MB）
            Logx.eventWarn(Logx.PERF, LogEvents.MEM_LOW,
                    "系统低内存 · 可用 " + availMB() + "MB", d);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        // 屏幕旋转 / 语言切换等：这一版先不处理（属于 lifecycle 那一批），留空实现避免编译报错
    }

    // ------------------------------------------------------------------ 内部

    /** 拿 Application Context：Logx 里已经存了一份，直接借用，省得再传。 */
    private static Context app() {
        return Logx.appContext();
    }

    /** trim 等级的中文含义（官方文档里的定义，翻成大白话）。 */
    private static String levelCn(int level) {
        switch (level) {
            case TRIM_MEMORY_RUNNING_MODERATE:
                return "40 前台可用内存偏低 · 系统开始回收后台";
            case TRIM_MEMORY_RUNNING_LOW:
                return "60 前台内存很低 · 再涨就可能被杀";
            case TRIM_MEMORY_RUNNING_CRITICAL:
                return "80 前台内存极低 · 系统已在杀后台进程";
            case TRIM_MEMORY_UI_HIDDEN:
                return "20 界面已不可见（切后台）";
            case TRIM_MEMORY_BACKGROUND:
                return "40 进入后台 LRU 列表";
            case TRIM_MEMORY_MODERATE:
                return "60 在后台 LRU 中靠后 · 随时可能被回收";
            case TRIM_MEMORY_COMPLETE:
                return "80 后台最末尾 · 下一个就杀我";
            default:
                return "未知等级 " + level;
        }
    }
}
