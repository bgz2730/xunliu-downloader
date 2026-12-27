package com.xunliu.downloader.log;

import android.content.Context;

/**
 * 崩溃自动捕获：装成默认 UncaughtExceptionHandler，写一条 cat=crash 的 JSON（含完整堆栈、
 * 内存、ABI、最近 40 条操作面包屑），同步落盘后交回上一个 handler，系统流程不受影响。
 *
 * 只在 Application 里装一次。原来 CrashGuard 仍在各页面装（写 crash-*.txt 给人看），
 * 两者是链式的：CrashGuard → CrashLog → 系统默认，都写，互不影响。
 */
public final class CrashLog implements Thread.UncaughtExceptionHandler {

    private final Thread.UncaughtExceptionHandler prev;
    private static volatile boolean installed = false;

    private CrashLog(Thread.UncaughtExceptionHandler prev) {
        this.prev = prev;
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
