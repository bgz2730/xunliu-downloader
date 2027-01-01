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
    /**
     * 2.30.163：发布方给的摘要（GitHub Release asset 的 digest 字段，形如 sha256:<64hex>）。
     * 空 = 发布方没给（2024 年后 GitHub 才随文件提供，老仓库多半没有），那就只比大小不比摘要。
     * 这道闸照 GitApps 1.8 的 `Hash verification failed for this line (digest mismatch); deleted`。
     */
    public String sha256 = "";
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

    // ------------------------------------------------------------ 架构识别（2.23.6）

    /** 文件名里的分隔符（- _ . 空格 / 括号…）统一成一个空格再匹配，避免 charm/armory 这类误命中。 */
    private static final java.util.regex.Pattern SEP =
            java.util.regex.Pattern.compile("[^a-z0-9]+");

    /** 本机能跑的架构（Build.SUPPORTED_ABIS，第 0 个是主架构）。取不到就按 arm64 算。 */
    private static final String[] LOCAL_ABIS = localAbis();

    private static String[] localAbis() {
        String[] a = android.os.Build.SUPPORTED_ABIS;
        return a == null || a.length == 0 ? new String[]{"arm64-v8a"} : a;
    }

    /**
     * 文件名里声明的架构；null = 没写架构（通用包 / 源码 / 文档）。
     *
     * 只认「切出来的整词」：x86_64 先于 x86 判断，否则 x86_64 会被当成 x86；
     * arm64/aarch64 先于 arm32，否则 arm64-v8a 会被 arm 抢先命中。
     */
    static String abiOf(String name) {
        if (name == null || name.isEmpty()) return null;
        String low = name.toLowerCase(Locale.US);
        // x86_64 必须先归一：分隔符会把 "x86_64" 拆成 "x86" + "64"，
        // 结果 x86_64 的包被当成 32 位 x86（实测 app-x86_64.apk 误判成 x86）。
        low = low.replace("x86_64", "x8664").replace("x86-64", "x8664");
        String t = " " + SEP.matcher(low).replaceAll(" ") + " ";
        if (t.contains(" arm64 ") || t.contains(" arm64v8 ") || t.contains(" aarch64 ")
                || t.contains(" v8a ") || t.contains(" armv8 ")) return "arm64-v8a";
        if (t.contains(" x8664 ") || t.contains(" x64 ") || t.contains(" amd64 ")) return "x86_64";
        if (t.contains(" armeabi ") || t.contains(" v7a ") || t.contains(" v7 ") || t.contains(" armv7 ")
                || t.contains(" arm ")) return "armeabi-v7a";
        if (t.contains(" x86 ") || t.contains(" i386 ") || t.contains(" i686 ")) return "x86";
        return null;
    }

    /**
     * 这个文件在本机能不能用：0 = 命中主架构，1 = 命中兼容架构（如 64 位机跑 v7a），
     * 2 = 架构不符（装了也白装），3 = 与架构无关。
     */
    public int abiRank() {
        String mine = abiOf(name);
        if (mine == null) return 3;
        if (mine.equals(LOCAL_ABIS[0])) return 0;
        for (String a : LOCAL_ABIS) if (mine.equals(a)) return 1;
        return 2;
    }

    /** 资产行上的一句话标记（只对写了架构的文件有值）。 */
    public String abiNote() {
        String mine = abiOf(name);
        if (mine == null) return "";
        int r = abiRank();
        if (r == 0) return " · 本机架构";
        if (r == 1) return " · 本机兼容";
        return " · " + mine + "（本机不可用）";
    }
}
