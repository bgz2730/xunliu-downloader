package com.xunliu.downloader;

import java.util.Locale;

/** Release 里的一个文件。 */
public class Asset {
    public String name = "";
    public String url = "";
    public String tag = "";
    public long size = 0;
    /** GitHub 给的累计下载次数（用于「下载量最多」排序）。 */
    public long downloads = 0;
    public boolean isApk = false;
    /** true = 由仓库 tag 自动生成的源码归档（作者没上传源码时用）。 */
    public boolean generatedSource = false;
    /**
     * true = 这个文件只能去网页里拿（点了打开 webUrl，不直接下）。
     * Gitee 的源码归档（archive/xxx.zip）匿名下载只会返回一个「请登录」的 HTML 页，
     * 硬下就是 46KB 的假文件，所以这一类改成「去网页」。
     */
    public boolean webOnly = false;
    public String webUrl = "";

    /** 类型归类：APK / IPA / 源码 / 压缩包 / 文档 / 图片 / 校验文件 / 其他，方便一眼看清下什么。 */
    public String kind() {
        if (generatedSource) return "源码";
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (n.endsWith(".apk") || n.endsWith(".apks") || n.endsWith(".xapk") || n.endsWith(".apkm")) {
            return "APK";
        }
        if (n.endsWith(".ipa")) return "IPA";
        boolean archive = n.endsWith(".zip") || n.endsWith(".tar.gz") || n.endsWith(".tgz")
                || n.endsWith(".7z") || n.endsWith(".rar") || n.endsWith(".tar")
                || n.endsWith(".tar.xz") || n.endsWith(".gz");
        if (archive) {
            boolean src = n.contains("source") || n.contains("-src") || n.contains("_src")
                    || n.contains("src-") || n.contains("code") || n.contains("sources");
            return src ? "源码" : "压缩包";
        }
        if (n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg")
                || n.endsWith(".webp") || n.endsWith(".gif")) return "图片";
        if (n.endsWith(".pdf") || n.endsWith(".md") || n.endsWith(".txt")
                || n.endsWith(".json") || n.endsWith(".yml") || n.endsWith(".yaml")) return "文档";
        if (n.endsWith(".sha256") || n.endsWith(".sha1") || n.endsWith(".asc")
                || n.endsWith(".sig") || n.contains("checksum")) return "校验";
        if (n.endsWith(".sh") || n.endsWith(".bat") || n.endsWith(".ps1")) return "脚本";
        return "其他";
    }

    /** 归类排序权重：能直接装的排前面。 */
    public int rank() {
        String k = kind();
        if ("APK".equals(k)) return 0;
        if ("IPA".equals(k)) return 1;
        if ("源码".equals(k)) return 2;
        if ("压缩包".equals(k)) return 3;
        if ("脚本".equals(k)) return 4;
        if ("文档".equals(k)) return 5;
        if ("图片".equals(k)) return 6;
        if ("校验".equals(k)) return 7;
        return 8;
    }
}
