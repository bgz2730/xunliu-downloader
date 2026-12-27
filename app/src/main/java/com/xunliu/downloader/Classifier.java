package com.xunliu.downloader;

import java.util.Locale;

/**
 * 资源分类：按仓库名、简介、topics 里的关键词做一次「本地 AI 识别」，
 * 归类到 Root / Xposed / 系统工具 / 下载 / 文件 / 影音 / 开发 / 隐私 / 效率 / 游戏 等分类。
 * 不用联网、不调外部模型，纯规则打分，响应快也不会被限流。
 */
public final class Classifier {

    /** 首页分类栏（第一个是「全部」）。 */
    public static final String[] CATS = {
            "全部", "Root 与框架", "Xposed 模块", "系统工具", "下载与网盘",
            "文件管理", "影音娱乐", "开发工具", "隐私安全", "效率工具", "游戏与模拟", "其他"
    };

    private Classifier() {
    }

    /** 每个分类对应的 GitHub 搜索词（首页随机推荐用）。 */
    public static String queryFor(String cat, int page) {
        String q;
        if ("Root 与框架".equals(cat)) {
            q = random(new String[]{"magisk", "kernelsu", "root android", "superuser android", "apatch"});
        } else if ("Xposed 模块".equals(cat)) {
            q = random(new String[]{"xposed module", "lsposed", "xposed framework", "zygisk"});
        } else if ("系统工具".equals(cat)) {
            q = random(new String[]{"android system tool", "adb tool android", "android utility",
                    "android terminal", "shizuku"});
        } else if ("下载与网盘".equals(cat)) {
            q = random(new String[]{"android downloader", "aria2 android", "magnet downloader",
                    "yt-dlp android", "cloud drive client"});
        } else if ("文件管理".equals(cat)) {
            q = random(new String[]{"android file manager", "file explorer android", "mt manager",
                    "sdcard tool"});
        } else if ("影音娱乐".equals(cat)) {
            q = random(new String[]{"android video player", "music player android", "iptv android",
                    "media player open source"});
        } else if ("开发工具".equals(cat)) {
            q = random(new String[]{"android ide", "code editor android", "android compiler",
                    "termux", "gradle plugin"});
        } else if ("隐私安全".equals(cat)) {
            q = random(new String[]{"android privacy", "app ops", "firewall android",
                    "permission manager android"});
        } else if ("效率工具".equals(cat)) {
            q = random(new String[]{"android automation", "clipboard android", "quick settings android",
                    "tasker plugin"});
        } else if ("游戏与模拟".equals(cat)) {
            q = random(new String[]{"android emulator", "game trainer android", "retro game android"});
        } else {
            // 全部：随机换一批热门方向，保证每次刷出来的东西不一样
            q = random(new String[]{"android open source", "android app", "magisk module",
                    "xposed", "android tool", "apk open source", "android library app",
                    "termux", "f-droid", "android mod"});
        }
        return q + " stars:>200";
    }

    /** 随机页码，避免每次都刷同一批。 */
    /**
     * 随机一页（GitHub 搜索每页 30 条）。
     *
     * <p>2.16.4：1~8 → 1~12。页数决定「候选池有多大」：只翻 8 页时，同一分类里
     * 反复抽到同一批仓库的概率明显更高，去重（seen）之后能上屏的自然就少。
     * 放宽到 12 页等于候选池扩大 50%，而每页仍然只有一次请求，成本不变。
     */
    public static int randomPage() {
        return 1 + (int) (Math.random() * 12);
    }

    private static String random(String[] arr) {
        return arr[(int) (Math.random() * arr.length)];
    }

    /** 识别一条资源属于哪个分类（返回 CATS 里的某个名字）。 */
    public static String detect(Repo r) {
        String text = ((r.name == null ? "" : r.name) + " "
                + (r.desc == null ? "" : r.desc) + " "
                + (r.topics == null ? "" : r.topics)).toLowerCase(Locale.US);

        if (contains(text, "magisk", "kernelsu", "kernel su", "apatch", "superuser", "root manager",
                "supersu", "root solution")) return "Root 与框架";
        if (contains(text, "xposed", "lsposed", "zygisk", "edxposed", "xposed module")) return "Xposed 模块";
        if (contains(text, "downloader", "download manager", "aria2", "magnet", "torrent",
                "yt-dlp", "youtube-dl", "cloud drive", "baiduyun", "alist", "offline download")) return "下载与网盘";
        if (contains(text, "file manager", "file explorer", "mt manager", "sdcard", "file browser",
                "root explorer", "zip", "archiver")) return "文件管理";
        if (contains(text, "video player", "music player", "media player", "iptv", "subtitle",
                "streaming", "player", "audio")) return "影音娱乐";
        if (contains(text, "ide", "code editor", "compiler", "termux", "terminal", "gradle",
                "sdk", "developer tool", "debug", "apk builder", "codeassist")) return "开发工具";
        if (contains(text, "privacy", "firewall", "app ops", "permission", "antivirus", "vpn",
                "hide app", "spoof", "secure", "encrypt")) return "隐私安全";
        if (contains(text, "emulator", "game", "retro", "emulation", "trainer")) return "游戏与模拟";
        if (contains(text, "automation", "clipboard", "shortcut", "tasker", "widget", "launcher",
                "keyboard", "note", "todo", "productivity")) return "效率工具";
        if (contains(text, "system", "settings", "battery", "kernel", "module", "tweak",
                "framework", "adb", "shell", "boot")) return "系统工具";
        return "其他";
    }

    private static boolean contains(String haystack, String... keys) {
        for (String k : keys) {
            if (haystack.contains(k)) return true;
        }
        return false;
    }
}
