package com.xunliu.downloader;

import android.content.Context;
import android.text.TextUtils;

import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本机已下载的安装包（.apk / .apks / .xapk / 资源 .zip）索引。
 *
 * 解决的问题：作者发了新版，但用户还没装、只是下过旧版包 —— 这种也算「可更新」，
 * 以前一律显示「可下载」，看起来像没检测到。
 *
 * 版本从文件名里认：Shizuku-v13.5.0.apk → 13.5.0，fruitframe-1.1.0-cover.zip → 1.1.0。
 * 认不出版本的文件不当成「包」，避免把无关 zip 当成资源。
 */
public final class LocalPacks {

    public static class Pack {
        public String path = "";
        public String name = "";
        public String ver = "";
        public long time = 0;
        public long size = 0;

        public String ext() {
            int i = name.lastIndexOf('.');
            return i < 0 ? "" : name.substring(i + 1).toLowerCase(Locale.US);
        }
    }

    private static final Pattern VER = Pattern.compile("(?<!\\d)(\\d+(?:\\.\\d+){1,3})(?!\\d)");
    private static final String[] EXTS = {".apk", ".apks", ".xapk", ".zip", ".ipa"};

    private static List<Pack> cache;
    private static long at;
    private static final long TTL = 30 * 1000L;

    private LocalPacks() {
    }

    public static void invalidate() {
        cache = null;
        at = 0;
    }

    public static List<Pack> all(Context c) {
        if (cache != null && System.currentTimeMillis() - at < TTL) return cache;
        List<Pack> out = new ArrayList<>();
        try {
            File dir = DownloadEngine.get(c).downloadDir();
            File[] files = dir == null ? null : dir.listFiles();
            if (files != null) {
                for (File f : files) {
                    if (f == null || !f.isFile()) continue;
                    String n = f.getName();
                    String low = n.toLowerCase(Locale.US);
                    boolean ok = false;
                    for (String e : EXTS) {
                        if (low.endsWith(e)) {
                            ok = true;
                            break;
                        }
                    }
                    if (!ok) continue;
                    Pack p = new Pack();
                    p.path = f.getAbsolutePath();
                    p.name = n;
                    p.ver = versionOf(n);
                    p.time = f.lastModified();
                    p.size = f.length();
                    out.add(p);
                }
            }
        } catch (Throwable ignored) {
        }
        cache = out;
        at = System.currentTimeMillis();
        return out;
    }

    /** 文件名里的版本号（认不出返回空）。 */
    public static String versionOf(String fileName) {
        if (fileName == null) return "";
        String base = fileName;
        int dot = base.lastIndexOf('.');
        if (dot > 0) base = base.substring(0, dot);
        // 去掉常见后缀词，避免把 "arm64" "2024" 之类当年版本
        Matcher m = VER.matcher(base);
        String best = "";
        while (m.find()) {
            String v = m.group(1);
            if (v.length() > best.length()) best = v;
        }
        if (best.isEmpty()) return "";
        // 只有一个数字段的（如 "2024"）不算版本
        return best.indexOf('.') > 0 ? best : "";
    }

    /**
     * 下载目录里属于这个仓库的安装包，读出它真正的包名。
     * 用途：搜索/商店里那些「没关注但下载过」的仓库，也能直接判「本机已安装 / 可更新」，
     * 而且用的是安装包里的真实包名，不靠名字猜。
     */
    public static String pkgOf(Context c, String repoName, String repoFull) {
        String key = Detect.norm(repoName);
        String fullKey = Detect.norm(repoFull);
        for (Pack p : all(c)) {
            String n = Detect.norm(p.name);
            if (n.isEmpty()) continue;
            boolean hit = (!fullKey.isEmpty() && fullKey.length() >= 6 && n.contains(fullKey))
                    || (key.length() >= 5 && n.contains(key));
            if (!hit) continue;
            String[] info = Follows.apkInfo(c, p.path);
            if (info != null && !TextUtils.isEmpty(info[0])) return info[0];
        }
        return "";
    }

    /** 按仓库名找本地包：优先全名命中，其次关键词全中，取版本最高的那个。 */
    public static Pack find(Context c, String repoName, String repoFull) {
        String key = Detect.norm(repoName);
        String fullKey = Detect.norm(repoFull);
        Pack best = null;
        for (Pack p : all(c)) {
            String n = Detect.norm(p.name);
            boolean hit = false;
            if (!fullKey.isEmpty() && n.contains(fullKey)) hit = true;
            if (!hit && !key.isEmpty() && key.length() >= 4 && n.contains(key)) hit = true;
            if (!hit) continue;
            if (TextUtils.isEmpty(p.ver)) continue;
            if (best == null || Ver.cmp(p.ver, best.ver) > 0) best = p;
        }
        return best;
    }
}
