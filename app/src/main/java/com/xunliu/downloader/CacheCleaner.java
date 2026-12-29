package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.File;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 缓存自动治理（2.28.0，照 GitApps v1.6.3 的 cache_cleaner.dart）。
 *
 * <p>思路只有一句：<b>只清"能重新生成"的东西，按最后使用时间从老到新删，删到配额以内</b>。
 * 绝不碰下载好的 APK / 源码 zip（在 Download 目录）、关注与收藏（SP）、日志（files/logs）。
 *
 * <p>白名单（相对 {@code cacheDir}）：
 * <ul>
 *   <li>{@code av} —— 头像/图标缓存（ImageLoader 自己的 12MB 上限之上再加一道）</li>
 *   <li>{@code webview*} —— WebView 的 HTTP 缓存（框架建的）</li>
 *   <li>{@code markdown} / {@code thumbs} / {@code tmp} —— 渲染与临时文件</li>
 * </ul>
 * 每 20 小时最多跑一次（记在 SP），进程起来在后台线程做，不占启动关键路径。
 */
final class CacheCleaner {

    private static final String FILE = "xunliu_cache";
    private static final String KEY_LAST = "last_run";
    private static final long INTERVAL = 20 * 3600 * 1000L;
    /** 白名单目录的总配额。超了就从最老的删到 70%。 */
    private static final long QUOTA = 24 * 1024 * 1024L;
    private static final String[] DIRS = {"av", "markdown", "thumbs", "tmp", "webview", "webview_cache"};

    private CacheCleaner() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getApplicationContext().getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    /** App.onCreate 调一次；关掉自动清理时直接返回。 */
    static void maybeRun(final Context c) {
        if (c == null || !Prefs.autoCache(c)) return;
        final Context app = c.getApplicationContext();
        long last = 0;
        try {
            last = sp(app).getLong(KEY_LAST, 0);
        } catch (Throwable ignored) {
        }
        if (System.currentTimeMillis() - last < INTERVAL) return;
        try {
            sp(app).edit().putLong(KEY_LAST, System.currentTimeMillis()).apply();
        } catch (Throwable ignored) {
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    trim(app);
                } catch (Throwable ignored) {
                }
            }
        }, "cache-clean").start();
    }

    /** 立刻清一次（设置页「立即清理」）：返回释放的字节数。调用方自己放后台线程。 */
    static long trimNow(Context c) {
        return trim(c.getApplicationContext());
    }

    static long used(Context c) {
        long n = 0;
        for (File d : dirs(c.getApplicationContext())) n += size(d);
        return n;
    }

    private static List<File> dirs(Context c) {
        List<File> out = new ArrayList<>();
        File base = c.getCacheDir();
        if (base == null) return out;
        for (String name : DIRS) {
            File d = new File(base, name);
            if (d.isDirectory()) out.add(d);
        }
        // WebView 的缓存目录名带进程后缀（WebView/Default/HTTP Cache/...），前缀匹配一遍
        File[] kids = base.listFiles();
        if (kids != null) {
            for (File f : kids) {
                String n = f.getName().toLowerCase(java.util.Locale.US);
                if (f.isDirectory() && (n.startsWith("webview") || n.equals("httpcache"))) {
                    if (!out.contains(f)) out.add(f);
                }
            }
        }
        return out;
    }

    private static long size(File d) {
        long n = 0;
        File[] fs = d.listFiles();
        if (fs == null) return 0;
        for (File f : fs) n += f.isDirectory() ? size(f) : f.length();
        return n;
    }

    private static long trim(Context c) {
        List<File> files = new ArrayList<>();
        long total = 0;
        for (File d : dirs(c)) {
            collect(d, files);
        }
        for (File f : files) total += f.length();
        if (total <= QUOTA) return 0;
        Collections.sort(files, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(a.lastModified(), b.lastModified());
            }
        });
        long want = (long) (QUOTA * 0.7);
        long freed = 0;
        for (File f : files) {
            if (total <= want) break;
            long n = f.length();
            if (f.delete()) {
                total -= n;
                freed += n;
            }
        }
        return freed;
    }

    private static void collect(File d, List<File> out) {
        File[] fs = d.listFiles();
        if (fs == null) return;
        for (File f : fs) {
            if (f.isDirectory()) collect(f, out);
            else out.add(f);
        }
    }
}
