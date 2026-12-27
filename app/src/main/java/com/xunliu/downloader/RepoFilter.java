package com.xunliu.downloader;

import java.util.Locale;

/**
 * 首页推荐的内容过滤（纯本地判断，不发请求、不碰 SharedPreferences）。
 *
 * 随机推荐的查询词是自动拼的，偶尔会把「某某 hack / crack / stealer」这类仓库抽上来，
 * 摆在一个下载器的首页既不合适也没用。这里按仓库名 + 描述做一次关键词黑名单拦截，
 * 命中就整条不展示；同时给玩机/开源工具类一点优先级，让首屏更像「能用的工具」。
 */
final class RepoFilter {

    private static final String[] BLOCK = {
            "hack", "crack", "cracked", "brute", "bruteforce", "brute-force",
            "phishing", "keylogger", "stealer", "exploit",
            "trojan", "malware", "backdoor", "ddos", "sqlmap", "botnet",
            "ransomware", "spyware", "aimbot", "cryptojack", "carding",
            "nuker", "grabber", "credential stealer"
    };

    /** 优先展示的方向：Android / root / 模块框架 / 开源工具。 */
    private static final String[] PREFER = {
            "android", "magisk", "kernelsu", "lsposed", "zygisk", "apatch",
            "xposed", "root", "termux", "shizuku", "adb", "module", "manager",
            "open source", "opensource", "f-droid", "fdroid"
    };

    private RepoFilter() {
    }

    static boolean blocked(Repo r) {
        if (r == null) return true;
        String hay = ((r.fullName == null ? "" : r.fullName) + " "
                + (r.name == null ? "" : r.name) + " "
                + (r.desc == null ? "" : r.desc)).toLowerCase(Locale.US);
        for (String w : BLOCK) {
            if (hay.contains(w)) return true;
        }
        return false;
    }

    /**
     * 宽松版：严格过滤把一整批清空时降级用它 —— 只拦最危险的几类，
     * 宁可多留几条正常仓库，也不要让首页变成空白。
     */
    private static final String[] BLOCK_LOOSE = {
            "hack", "crack", "brute", "phishing", "keylogger", "stealer",
            "trojan", "malware", "ransomware", "ddos", "botnet"
    };

    static boolean blockedLoose(Repo r) {
        if (r == null) return true;
        String hay = ((r.fullName == null ? "" : r.fullName) + " "
                + (r.name == null ? "" : r.name) + " "
                + (r.desc == null ? "" : r.desc)).toLowerCase(Locale.US);
        for (String w : BLOCK_LOOSE) {
            if (hay.contains(w)) return true;
        }
        return false;
    }

    /** 越大越靠前；只用来在最后排序时把玩机工具顶上去，不改变已有过滤。 */
    static int prefer(Repo r) {
        if (r == null) return 0;
        String hay = ((r.fullName == null ? "" : r.fullName) + " "
                + (r.desc == null ? "" : r.desc)).toLowerCase(Locale.US);
        int score = 0;
        for (String w : PREFER) {
            if (hay.contains(w)) score++;
        }
        return score;
    }
}
