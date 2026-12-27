package com.xunliu.downloader;

import android.app.ActivityManager;
import android.content.Context;
import android.os.Debug;
import android.os.Process;

import com.xunliu.downloader.log.Logx;

import java.io.File;

/**
 * 内存与存储诊断：把「这个进程到底吃了多少、都吃在哪」一次算清楚，并提供对应的清理动作。
 *
 * 数据来源：
 *  · 进程 PSS / 系统可用内存：ActivityManager.MemoryInfo + Debug.MemoryInfo（无需权限）
 *  · Java 堆：Runtime；Native 堆：Debug.getNativeHeapAllocatedSize；Graphics：Debug.MemoryInfo 的 summary.graphics
 *  · 图片：ImageLoader 的 LRU（原图 + 圆头像）
 *  · 日志：Logx 的磁盘文件 + 内存环形缓冲
 *  · 临时文件：DownloadEngine 里「没下完」的任务文件；已完成只统计不删
 *  · SharedPreferences / tasks.json / 接口缓存 / 应用缓存目录
 *
 * 线程：{@link #snap} 里有文件遍历，**不要在主线程调**（内容页是后台线程算完 post 回来的）。
 */
public final class MemDiag {

    private MemDiag() {
    }

    public static final class Snap {
        public long totalMem;        // 系统总内存
        public long availMem;        // 系统可用内存
        public long pssKb;           // 本进程 PSS（KB）
        public long javaUsed;        // Java 堆已用
        public long javaMax;         // Java 堆上限
        public long nativeHeap;      // Native 分配
        public long graphics;        // Graphics（-1 = 系统没给）
        public int threads;          // 线程数

        public long imgBytes, imgRounded;
        public int imgCount, imgRoundedCount;

        public int logBuf;           // 内存环形缓冲条数
        public long logBytes;        // 日志文件总大小
        public int logFiles;

        public long tempBytes;       // 未完成任务占的文件（断点/半截）
        public int tempCount;
        public long doneBytes;       // 已完成任务对应文件合计（不会删）
        public int doneCount;

        public long spBytes;         // shared_prefs 目录
        public int spFiles;
        public long tasksJson;       // tasks.json
        public long apiBytes;        // 接口 JSON 缓存
        public int apiCount;
        public long cacheDir;        // getCacheDir()
    }

    /** 算一份快照。engine 可为 null（子页之外的调用）。线程：后台。 */
    public static Snap snap(Context c, DownloadEngine engine) {
        Snap s = new Snap();
        try {
            ActivityManager am = (ActivityManager) c.getSystemService(Context.ACTIVITY_SERVICE);
            ActivityManager.MemoryInfo mi = new ActivityManager.MemoryInfo();
            am.getMemoryInfo(mi);
            s.totalMem = mi.totalMem;
            s.availMem = mi.availMem;
            Debug.MemoryInfo[] pss = am.getProcessMemoryInfo(new int[]{Process.myPid()});
            if (pss != null && pss.length > 0) s.pssKb = pss[0].getTotalPss();
        } catch (Throwable ignored) {
        }
        try {
            Runtime r = Runtime.getRuntime();
            s.javaUsed = r.totalMemory() - r.freeMemory();
            s.javaMax = r.maxMemory();
        } catch (Throwable ignored) {
        }
        try {
            s.nativeHeap = Debug.getNativeHeapAllocatedSize();
            Debug.MemoryInfo dm = new Debug.MemoryInfo();
            Debug.getMemoryInfo(dm);
            String g = dm.getMemoryStat("summary.graphics");
            s.graphics = g == null ? -1 : Long.parseLong(g.trim()) * 1024L;
        } catch (Throwable ignored) {
            s.graphics = -1;
        }
        try {
            s.threads = Thread.getAllStackTraces().size();
        } catch (Throwable ignored) {
        }

        s.imgBytes = ImageLoader.cacheUsed();
        s.imgRounded = ImageLoader.roundedUsed();
        s.imgCount = ImageLoader.count();
        s.imgRoundedCount = ImageLoader.roundedCount();

        s.logBuf = Logx.breadCount();
        s.logBytes = Logx.size();
        s.logFiles = Logx.files().length;

        if (engine != null) {
            try {
                for (Task t : engine.getTasks()) {
                    if (t == null) continue;
                    if (t.status == Task.DONE) {
                        s.doneCount++;
                        s.doneBytes += Math.max(0, t.size);
                    } else {
                        long n = 0;
                        if (t.path != null && !t.path.isEmpty()) {
                            File f = new File(t.path);
                            if (f.exists()) n += f.length();
                            File p = new File(t.path + ".part");
                            if (p.exists()) n += p.length();
                        }
                        if (n > 0 || t.done > 0) s.tempCount++;
                        s.tempBytes += n;
                    }
                }
            } catch (Throwable ignored) {
            }
        }

        try {
            File[] sp = new File(c.getApplicationInfo().dataDir, "shared_prefs").listFiles();
            if (sp != null) {
                s.spFiles = sp.length;
                for (File f : sp) if (f.isFile()) s.spBytes += f.length();
            }
        } catch (Throwable ignored) {
        }
        try {
            File tj = new File(c.getFilesDir(), "tasks.json");
            if (tj.exists()) s.tasksJson = tj.length();
        } catch (Throwable ignored) {
        }
        s.apiBytes = ApiCache.bytes();
        s.apiCount = ApiCache.count();
        s.cacheDir = dirSize(c.getCacheDir());
        return s;
    }

    /** 摘要行：「内存 182MB · 图片 12MB · 日志 3MB · 临时 25MB」。 */
    public static String brief(Snap s) {
        return "内存 " + mb(s.pssKb) + " · 图片 " + Fmt.size(s.imgBytes + s.imgRounded)
                + " · 日志 " + Fmt.size(s.logBytes)
                + " · 临时 " + Fmt.size(s.tempBytes);
    }

    public static String mb(long kb) {
        return (kb / 1024) + "MB";
    }

    public static long dirSize(File d) {
        if (d == null || !d.exists()) return 0;
        long n = 0;
        File[] fs = d.listFiles();
        if (fs == null) return 0;
        for (File f : fs) n += f.isDirectory() ? dirSize(f) : f.length();
        return n;
    }

    // ------------------------------------------------------------------ 清理动作

    /** 清两块图片缓存，返回释放字节。 */
    public static long clearImage() {
        long before = ImageLoader.totalUsed();
        ImageLoader.clearCache();
        return Math.max(0, before - ImageLoader.totalUsed());
    }

    /** 清日志内存缓冲 + 裁剪文件（保留最近 keepDays 天、最新文件最近 keepLines 行）。 */
    public static long clearLogs(int keepDays, int keepLines) {
        long before = Logx.size();
        Logx.clearBread();
        Logx.trimFiles(keepDays, keepLines);
        return Math.max(0, before - Logx.size());
    }

    /** 删未完成任务的断点文件（已完成保留），返回释放字节。 */
    public static long releaseTemp(DownloadEngine engine) {
        return engine == null ? 0 : engine.releaseTemp();
    }

    /** 清已完成记录（不删本地文件），返回清掉条数。 */
    public static int clearDone(DownloadEngine engine) {
        if (engine == null) return 0;
        int n = 0;
        try {
            for (Task t : engine.getTasks()) if (t != null && t.status == Task.DONE) n++;
        } catch (Throwable ignored) {
        }
        engine.clearFinished();
        return n;
    }

    /**
     * 回收列表内存：把接口 JSON 缓存压到 2MB、清图片缓存、丢未完成任务的列表态，再 gc 一次。
     * 只在用户手动点「立即回收」时调 System.gc()，不放进任何自动路径。
     */
    public static long reclaim() {
        long freed = ApiCache.trim(2 * 1024 * 1024L);
        freed += clearImage();
        Dl.clear();                 // 下载量统计（按需重算）
        System.gc();                // 只在手动回收时 GC 一次
        return freed;
    }
}
