package com.xunliu.downloader;

import android.content.Context;

import java.io.File;
import java.io.FileOutputStream;
import java.io.PrintWriter;
import java.io.StringWriter;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * 兜底：崩溃时把堆栈写到
 * /sdcard/Android/data/com.xunliu.downloader/files/crash-时间.txt，
 * 方便在手机上直接看原因，再交给上一个 handler 走系统流程。
 */
public final class CrashGuard implements Thread.UncaughtExceptionHandler {

    private final Context app;
    private final Thread.UncaughtExceptionHandler prev;

    private CrashGuard(Context c, Thread.UncaughtExceptionHandler prev) {
        this.app = c;
        this.prev = prev;
    }

    public static void install(Context c) {
        Thread.UncaughtExceptionHandler prev = Thread.getDefaultUncaughtExceptionHandler();
        Thread.setDefaultUncaughtExceptionHandler(new CrashGuard(c.getApplicationContext(), prev));
    }

    @Override
    public void uncaughtException(Thread t, Throwable e) {
        try {
            File dir = app.getExternalFilesDir(null);
            if (dir == null) dir = app.getFilesDir();
            String name = "crash-"
                    + new SimpleDateFormat("MMdd-HHmmss", Locale.US).format(new Date()) + ".txt";
            FileOutputStream out = new FileOutputStream(new File(dir, name));
            StringWriter sw = new StringWriter();
            e.printStackTrace(new PrintWriter(sw));
            out.write(("app=迅流下载 thread=" + t.getName() + "\n" + sw.toString()).getBytes("UTF-8"));
            out.flush();
            out.close();
        } catch (Throwable ignored) {
        }
        if (prev != null) {
            prev.uncaughtException(t, e);
        }
    }
}
