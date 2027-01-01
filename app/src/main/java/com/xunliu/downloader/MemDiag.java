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
        public int threads;          // 本进程线程总数（含系统线程）
        public int threadDl;         // 其中下载分片池（dl-chunk-*）
        public int threadTask;       // 其中下载任务池（dl-task-*）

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

        // ---------------- 存储（按目录算，回答「软件只有几兆，为什么系统说占了 1GB」）
        public long apkBytes;        // 安装包本体（应用大小里的那一项，通常几兆）
        public long filesDir;        // /data/data/<pkg>/files（日志、tasks.json、内部 Download）
        public long extBase;         // 外部 files 根（Download + 迅流输出）
        public long dlBytes;         // Download 目录里已下完的文件（APK / 源码 zip）
        public int dlCount;
        public long partBytes;       // Download 目录里的 .part（没下完的半截）
        public int partCount;
        public long srcBytes;        // 迅流输出/反编译源码（源码解包出来的东西）
        public int srcCount;
        public long webviewBytes;    // app_webview（内置浏览器 / 登录页的网页缓存）
        public long dbBytes;         // databases
        public long totalData;       // files + 外部 files + cache + webview + databases

        /** 数据总量是否真的算出来了（0 可能是真空，也可能是没权限，页面据此决定显示）。 */
        public boolean storageReady;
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
            // 2.30.146：以前直接报 Thread.getAllStackTraces().size() 当「线程数」，但这个数里混着
            // Finalizer / RenderThread / GC / binder 这些系统线程，用户看到的「47 个」跟下载页的
            // 「16 线程」对不上，就以为显示不准。这里按线程名分账，把下载相关的摘出来单列。
            int total = 0, dl = 0, task = 0;
            for (Thread th : Thread.getAllStackTraces().keySet()) {
                total++;
                String nm = th.getName();
                if (nm == null) continue;
                if (nm.startsWith("dl-chunk-")) dl++;
                else if (nm.startsWith("dl-task-")) task++;
            }
            s.threads = total;
            s.threadDl = dl;
            s.threadTask = task;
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

        // ---------------- 存储分账：把「数据到底占了哪些目录」逐项量出来
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager()
                    .getPackageInfo(c.getPackageName(), 0);
            s.apkBytes = new File(pi.applicationInfo.sourceDir).length();
        } catch (Throwable ignored) {
        }
        try {
            s.filesDir = dirSize(c.getFilesDir());
            File ext = c.getExternalFilesDir(null);
            s.extBase = dirSize(ext);
            File dl = engine != null ? engine.downloadDir() : new File(ext, "Download");
            File[] dfs = dl == null ? null : dl.listFiles();
            if (dfs != null) {
                for (File f : dfs) {
                    if (f == null || f.isDirectory()) continue;      // 迅流输出 目录单独算
                    if (f.getName().endsWith(".part")) {
                        s.partBytes += f.length();
                        s.partCount++;
                    } else {
                        s.dlBytes += f.length();
                        s.dlCount++;
                    }
                }
            }
            File src = OutDir.srcDir(c);
            s.srcBytes = dirSize(src);
            s.srcCount = OutDir.count(src);
            File data = new File(c.getApplicationInfo().dataDir);
            s.webviewBytes = dirSize(new File(data, "app_webview"));
            s.dbBytes = dirSize(new File(data, "databases"));
            s.totalData = s.filesDir + s.extBase + s.cacheDir + s.webviewBytes + s.dbBytes;
            s.storageReady = true;
        } catch (Throwable ignored) {
        }
        return s;
    }

    /** 摘要行：「内存 182MB · 数据 1.2GB · 图片 12MB · 日志 3MB · 临时 25MB」。 */
    public static String brief(Snap s) {
        StringBuilder sb = new StringBuilder();
        sb.append("内存 ").append(mb(s.pssKb));
        if (s.storageReady) sb.append(" · 数据 ").append(Fmt.size(s.totalData));
        sb.append(" · 图片 ").append(Fmt.size(s.imgBytes + s.imgRounded));
        sb.append(" · 日志 ").append(Fmt.size(s.logBytes));
        sb.append(" · 临时 ").append(Fmt.size(s.tempBytes));
        return sb.toString();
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
     * 清内置浏览器（app_webview）的网页缓存：Cache / Code Cache / GPUCache / Service Worker。
     * GitHub 的登录页、网页版 README 每开一次都会往里塞 CSS/JS/图片，长期不删能到几百兆。
     * 不删 Cookie 与 Local Storage —— 清了登录态就掉了。
     * 线程：后台（清完回主线程刷数值）。
     */
    public static long clearWebView(Context c) {
        long before = 0;
        try {
            File wv = new File(c.getApplicationInfo().dataDir, "app_webview");
            before = dirSize(wv);
            String[] junk = {"Cache", "Code Cache", "GPUCache", "Service Worker", "blob_storage",
                    "DawnCache", "GrShaderCache", "ShaderCache", "WebStorage"};
            for (String n : junk) deleteTree(new File(wv, n));
        } catch (Throwable ignored) {
        }
        return before;
    }

    /** 删「迅流输出/反编译源码」下解包出来的源码目录（每次源码解包几十兆，攒着最占地）。 */
    public static long clearUnpack(Context c) {
        File src = OutDir.srcDir(c);
        long before = dirSize(src);
        File[] fs = src.listFiles();
        if (fs != null) for (File f : fs) deleteTree(f);
        return before;
    }

    /** 清 cache 目录（系统随时可回收的临时文件：安装器拷贝、压缩包临时件等）。 */
    public static long clearCacheDir(Context c) {
        File d = c.getCacheDir();
        long before = dirSize(d);
        File[] fs = d == null ? null : d.listFiles();
        if (fs != null) for (File f : fs) deleteTree(f);
        return before;
    }

    /** 递归删（先子后父），删不掉的忽略。 */
    public static void deleteTree(File f) {
        if (f == null || !f.exists()) return;
        if (f.isDirectory()) {
            File[] fs = f.listFiles();
            if (fs != null) for (File x : fs) deleteTree(x);
        }
        try {
            //noinspection ResultOfMethodCallIgnored
            f.delete();
        } catch (Throwable ignored) {
        }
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
