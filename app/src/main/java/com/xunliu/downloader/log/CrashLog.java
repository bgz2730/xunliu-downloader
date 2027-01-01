package com.xunliu.downloader.log;

import android.content.Context;

/**
 * 崩溃自动捕获：装成默认 UncaughtExceptionHandler，写一条 cat=crash 的 JSON（含完整堆栈、
 * 内存、ABI、最近 40 条操作面包屑），同步落盘后交回上一个 handler，系统流程不受影响。
 *
 * 2.19.6 起只保留这一条链路（Application 装一次 → 系统默认），不再往外部目录写 crash-*.txt，
 * 也不再在设置里提供「闪退日志」入口。
 */
public final class CrashLog implements Thread.UncaughtExceptionHandler {

    private final Thread.UncaughtExceptionHandler prev;
    private static volatile boolean installed = false;

    private CrashLog(Thread.UncaughtExceptionHandler prev) {
        this.prev = prev;
    }

    /** 启动期崩溃（进程存活 < 5s）自动重新拉起主界面一次，别把「闪退」甩给用户。 */
    private static void selfHeal() {
        Context c = com.xunliu.downloader.App.CTX;
        if (c == null) return;
        long alive = android.os.SystemClock.uptimeMillis()
                - android.os.Process.getStartUptimeMillis();     // 本进程活了多久（ms）
        if (alive >= 5000L) return;                               // 不是启动期崩的，不插手
        android.content.Intent i = new android.content.Intent();
        i.setClassName(c.getPackageName(), c.getPackageName() + ".GreetActivity");
        i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK
                | android.content.Intent.FLAG_ACTIVITY_CLEAR_TASK);
        android.app.PendingIntent pi = android.app.PendingIntent.getActivity(
                c, 419, i, android.app.PendingIntent.FLAG_UPDATE_CURRENT
                        | android.app.PendingIntent.FLAG_IMMUTABLE);
        android.app.AlarmManager am =
                (android.app.AlarmManager) c.getSystemService(Context.ALARM_SERVICE);
        if (am == null) return;
        am.set(android.app.AlarmManager.RTC, System.currentTimeMillis() + 700L, pi);
    }

    /** 侧写文件：files/crash-last.txt，机型 / 系统 / 版本 / 线程 / 堆栈。 */
    private static void dumpSide(Thread t, Throwable e) {
        Context c = com.xunliu.downloader.App.CTX;
        if (c == null) return;
        StringBuilder sb = new StringBuilder();
        sb.append("time: ").append(new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss",
                java.util.Locale.US).format(new java.util.Date())).append('\n');
        sb.append("device: ").append(android.os.Build.MANUFACTURER).append(' ').append(android.os.Build.MODEL)
                .append('\n');
        sb.append("version: Android ").append(android.os.Build.VERSION.RELEASE)
                .append(" (API ").append(android.os.Build.VERSION.SDK_INT).append(')').append('\n');
        sb.append("rom: ").append(android.os.Build.DISPLAY == null ? "" : android.os.Build.DISPLAY)
                .append(" / ").append(android.os.Build.FINGERPRINT).append('\n');
        sb.append("app: ").append(com.xunliu.downloader.AppConfig.VERSION_NAME)
                .append(" (").append(com.xunliu.downloader.AppConfig.VERSION_CODE).append(')').append('\n');
        sb.append("thread: ").append(t == null ? "" : t.getName()).append('\n');
        sb.append("page: ").append(Logx.pageNow()).append('\n');
        sb.append("\n").append(android.util.Log.getStackTraceString(e)).append('\n');
        java.io.FileOutputStream out = null;
        try {
            out = new java.io.FileOutputStream(new java.io.File(c.getFilesDir(), "crash-last.txt"));
            out.write(sb.toString().getBytes("UTF-8"));
            out.flush();
            out.getFD().sync();
        } catch (Throwable ignored) {
        } finally {
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /** 连崩计数：崩一次 +1，连续两次就把安全模式打开（下次启动省掉花哨的东西先让界面能进）。 */
    private static void streakUp() {
        Context c = com.xunliu.downloader.App.CTX;
        if (c == null) return;
        android.content.SharedPreferences sp =
                c.getSharedPreferences("crash_guard", Context.MODE_PRIVATE);
        int n = sp.getInt("streak", 0) + 1;
        sp.edit().putInt("streak", n).putLong("at", System.currentTimeMillis()).commit();
        if (n >= 2) {
            c.getSharedPreferences("xunliu_prefs", Context.MODE_PRIVATE)
                    .edit().putBoolean("safe_mode", true).commit();
        }
    }

    /** 跑够一段时间没崩 → 连崩计数清零（由 App 在启动 20 秒后调用）。 */
    public static void streakReset() {
        Context c = com.xunliu.downloader.App.CTX;
        if (c == null) return;
        c.getSharedPreferences("crash_guard", Context.MODE_PRIVATE)
                .edit().putInt("streak", 0).apply();
    }

    /** 上次崩溃的原文（设置页「复制堆栈」用），没有就返回 null。 */
    public static String lastCrash(Context c) {
        if (c == null) return null;
        try {
            java.io.File f = new java.io.File(c.getFilesDir(), "crash-last.txt");
            if (!f.exists() || f.length() <= 0) return null;
            java.io.FileInputStream in = new java.io.FileInputStream(f);
            byte[] b = new byte[(int) f.length()];
            int off = 0;
            while (off < b.length) {
                int r = in.read(b, off, b.length - off);
                if (r <= 0) break;
                off += r;
            }
            in.close();
            return new String(b, 0, off, "UTF-8");
        } catch (Throwable t) {
            return null;
        }
    }

    public static void install(Context c) {
        if (installed) return;
        installed = true;
        // 先看上次是不是异常结束（native crash / 被杀）：这一步必须在装 handler 之前，
        // 否则本次崩溃和上次的死亡会混在一起。
        LastRun.begin(c);
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new CrashLog(prev));
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        try {
            Logx.crash(t, e);
        } catch (Throwable ignored) {
        }
        // 2.30.419：另写一份独立文件，进程马上要死，这份必须同步落盘。
        // 用户只要把这段贴过来/点「复制堆栈」，定位就不用猜了。
        try {
            dumpSide(t, e);
        } catch (Throwable ignored) {
        }
        try {
            streakUp();
        } catch (Throwable ignored) {
        }
        // 2.30.419：启动期自愈。进程活着不到 5 秒就崩 —— 用户体感就是「一点开就闪退」，
        // 这时用系统闹钟把界面重新拉一次（闹钟不依赖本进程，进程死了照样响）。
        // 连崩两次会打开安全模式，第二次重进时动效/宠物/开屏都省掉，基本就能进去了。
        try {
            selfHeal();
        } catch (Throwable ignored) {
        }
        try {
            // 标记「这次崩溃已经记过了」，下次启动就不会再重复报 crash.prev
            LastRun.markCrash();
        } catch (Throwable ignored) {
        }
        if (prev != null) {
            prev.uncaughtException(t, e);
        }
    }
}
