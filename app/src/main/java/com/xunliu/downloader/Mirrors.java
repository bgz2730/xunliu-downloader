package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;

/**
 * 国内线路：github.com 的下载 / 源码包 / 原始文件按「镜像竞速 → 直连兜底」走。
 *
 * 这一版不是空壳：
 *  · 线路从 3 条扩到 12 条（含香港节点、CDN 节点），每次装机只测一次、结果缓存 30 分钟；
 *  · 测速是真的拉 128KB 计时（不是只看 ping / 只看连不连得上），慢的线路排后面；
 *  · 启动时后台预热一次，用户点下载时排序已经准备好了，不用再等；
 *  · 只对「文件类地址」走中转：api.github.com / github.com 网页这类地址中转反而更慢更可能 404，
 *    一律直连（这是之前「开了加速反而卡」的主要原因）；
 *  · 某条线路中途断了就按指数退避拉黑（30 分钟 → 2 小时），下次自动跳过。
 */
public final class Mirrors {

    /** 中转前缀，后面直接拼原始 github 地址。列表按「国内实测可用率」排的，运行时还会再测一遍。 */
    private static final String[] PREFIX = {
            // 2.30.170：把竞品 GitApps v1.8.0.1 的 libapp.so 里 141 条 {url} 模板按二进制偏移全提出来了。
            // 结论：他没有优先级。他的位次 vs 实测速度 Spearman ρ=+0.038（我这套是 -0.999）——
            // 他排第 2 的 gh.nxnow.top 实测 241KB/s，是我池里最慢的一条；第 5 的 gh.ddlc.top 429、
            // 第 13 的 gh.h233.eu.org 403、第 1 的 cdn.crashmc.com 302、第 3 的 download.incept.pw 302。
            // 他前 15 里 8 条已经死了，前 20 里 11 条死。所以只抄条目、不抄位次。
            //
            // 本轮口径：raw MAINTAINERS 4.5MB、curl -m 12、24 条同轮并行、跑两轮取均值（KB/s）。
            // 前 6 = RACE_N 名额，同家（gh-proxy.org / gh-proxy.cn 这一系）上限 3 条：
            // 656/654/648 三条速率差不多，但一家挂掉 6 路不会全灭，hk 那条 623 让到第 7。
            // ---- 第一梯队：赛跑主力（前 6，RACE_N 只取这 6 条）
            "https://gh-proxy.org/",                // 651 KB/s ← 锚点，掉线次数最少
            "https://gh.monlor.com/",               // 681 KB/s
            "https://eo.gh-proxy.cn/",              // 654 KB/s
            "https://cdn.gh-proxy.org/",            // 648 KB/s
            "https://ghgo.de5.net/",                // 583 KB/s
            "https://gh.acmsz.top/",                // 581 KB/s
            // ---- 第二梯队：候选池（candidates() 只取前 PREFIX_LIVE_MAX=24 条）
            "https://hk.gh-proxy.org/",             // 623 KB/s
            "https://hub.glowp.xyz/",               // 580 KB/s
            "https://axisnow.gh-proxy.org/",        // 572 KB/s
            "https://v4.gh-proxy.org/",             // 556 KB/s
            "https://gh-proxy.com/",                // 546 KB/s
            "https://g.blfrp.cn/",                  // 541 KB/s
            "https://ghproxy.icu/",                 // 538 KB/s
            "https://githubproxy.cc/",              // 529 KB/s
            "https://gh.padao.fun/",                // 523 KB/s
            "https://github.tbap.top/",             // 522 KB/s
            "https://gh.39.al/",                    // 520 KB/s
            "https://gh.sixyin.com/",               // 514 KB/s
            "https://github.788787.xyz/",           // 513 KB/s
            "https://mousegithubproxy.cc.cd/",      // 510 KB/s
            "https://github.boringhex.top/",        // 502 KB/s
            "https://ghproxy.kj99886.com/",         // 502 KB/s
            "https://ghproxy.dtops.co/",            // 499 KB/s
            "https://gh-proxy.gdpicp.top/",         // 498 KB/s
            // ---- 观察区：本轮掉速，进池不进候选，下次自动复测
            "https://github.ihnic.com/",            // 497 KB/s
            "https://xsadwsd.kdns.fr/",             // 489 KB/s
            "https://v6.gh-proxy.org/",             // 488 KB/s
            "https://github.lsdfxdk.nyc.mn/",       // 487 KB/s
            "https://gh.geekertao.top/",            // 480 KB/s
            "https://edgeone.gh-proxy.org/",        // 474 KB/s
            "https://git.951959483.xyz/",           // 472 KB/s
            "https://ghproxy.felicity.land/",       // 472 KB/s
            "https://ghproxy.xzhouqd.com/",         // 469 KB/s
            "https://getgit.love8yun.eu.org/",      // 464 KB/s
            "https://github.crdz.eu.org/",          // 461 KB/s
            "https://github.cnxiaobai.com/",        // 457 KB/s
            "https://ghproxy.onekey.sh/",           // 457 KB/s
            "https://gitproxy.127731.xyz/",         // 452 KB/s
            "https://git.669966.xyz/",              // 452 KB/s
            "https://github.1ms.xx.kg/",            // 426 KB/s
            "https://github-proxy.lixxing.top/",    // 407 KB/s
            "https://gh.dpik.top/",                 // 406 KB/s
            "https://github.ednovas.xyz/",          // 403 KB/s
            "https://wget.la/",                     // 397 KB/s
            "https://ghproxy.mirror.skybyte.me/",   // 366 KB/s
            "https://gh.noki.icu/",                 // 351 KB/s
            "https://gh.jjj.gv.uy/",                // 339 KB/s
            "https://ghproxy.kj99885.com/",         // 337 KB/s
            "https://ghproxy.monkeyray.net/",       // 326 KB/s
            "https://github.880824.xyz/",           // 315 KB/s
            "https://gh.shiina-rimo.cafe/",         // 289 KB/s
            "https://ghproxy.net/",                 // 266 KB/s
            "https://gh.nxnow.top/",                // 241 KB/s
            "https://ggg.clwap.dpdns.org/",         // 221 KB/s
            "https://gh.chjina.com/",               // 175 KB/s
            "https://gh.catmak.name/",              // 159 KB/s
            "https://slink.ltd/",                   // 1 KB/s
            "https://ghproxy.vip/",                 // 掉线/302，进池不进候选
            "https://gh.198962.xyz/",               // 掉线/302，进池不进候选
            "https://gh.ddlc.top/",                 // 掉线/302，进池不进候选
            "https://gh.idayer.com/",               // 掉线/302，进池不进候选
            "https://gh.llkk.cc/",                  // 掉线/302，进池不进候选
            "https://ghproxy.cn/",                  // 掉线/302，进池不进候选
            "https://gh-proxy.cn/",                 // 掉线/302，进池不进候选
            "https://github.moeyy.xyz/",            // 掉线/302，进池不进候选
            "https://gitproxy.click/",              // 掉线/302，进池不进候选
            "https://gh.api.99988866.xyz/",         // 掉线/302，进池不进候选
            "https://fastgit.cc/",                  // 掉线/302，进池不进候选
            "https://gh.meali.top/",                // 掉线/302，进池不进候选
            "https://gh.jasonzeng.dev/",            // 掉线/302，进池不进候选
            "https://gh.h233.eu.org/",              // 掉线/302，进池不进候选
            "https://gh.b52m.cn/",                  // 掉线/302，进池不进候选
            "https://dl.ghpig.top/",                // 掉线/302，进池不进候选
            "https://ghproxy.imciel.com/",          // 掉线/302，进池不进候选
            "https://ghproxy.cc/",                  // 掉线/302，进池不进候选
            "https://ghproxy.link/",                // 掉线/302，进池不进候选
            "https://gh-proxy.net/",                // 掉线/302，进池不进候选
            "https://down.npee.cn/",                // 掉线/302，进池不进候选
            "https://eogh.719831.xyz/",             // 掉线/302，进池不进候选
            "https://777.z321.cc.cd/",              // 掉线/302，进池不进候选
            "https://gg.z321.cc.cd/",               // 掉线/302，进池不进候选
            "https://g.z321.cc.cd/",                // 掉线/302，进池不进候选
            "https://xget.xi-xu.me/",               // 掉线/302，进池不进候选
            "https://flash.aaswordsman.org/",       // 掉线/302，进池不进候选
            "https://gh.07150721.xyz/",             // 掉线/302，进池不进候选
    };

    /**
     * 结构化国内镜像（不是"前缀拼接"，而是按 owner/repo/tag/文件名重新拼路径）：
     *  · 清华 TUNA 的 github-release 镜像：只同步热门仓库，但同步过的走教育网/国内专线，极快；
     *  · jsDelivr：raw.githubusercontent.com 的 CDN 镜像，国内多节点。
     * 阿里云没有 GitHub Release 镜像（只有 Linux 发行版 / pypi 之类），所以这里没有它，
     * 免得每次下载都去撞一个必然 404 的地址。
     */
    private static final String[] HOST = {
            // 注意：这一组现在只用来「识别这条地址是不是已经走过镜像」（alreadyProxied）。
            // 清华 TUNA 的 github-release 只同步白名单仓库，任意仓库的 assets 一律 403/404，
            // 已经不再作为下载候选 —— 见 NO_RELEASE_HOST 与 supportsRelease()。
            "https://mirrors.tuna.tsinghua.edu.cn/github-release/",
            "https://cdn.jsdelivr.net/gh/",
            "https://fastly.jsdelivr.net/gh/",
            "https://gcore.jsdelivr.net/gh/"
    };

    /**
     * 明确「不代理 GitHub Release 资产」的站点。
     *
     * 高校 / 发行版镜像（TUNA、USTC、阿里云、华为云…）的定位是 git 仓库与软件源同步，
     * 它们要么根本没同步这个仓库（404），要么把 release 资产当成不允许的路径直接 403
     * —— 1.95 日志里 done:17805213 卡住的那次 403 就是这么来的。
     * 这类站点永远不进「下载 Release 资产」的候选列表。
     */
    private static final String[] NO_RELEASE_HOST = {
            "mirrors.tuna.tsinghua.edu.cn",
            "mirrors.ustc.edu.cn",
            "mirrors.aliyun.com",
            "mirrors.huaweicloud.com",
            "mirrors.cloud.tencent.com",
            "mirrors.bfsu.edu.cn",
            "mirrors.sjtug.sjtu.edu.cn",
            "mirrors.nju.edu.cn",
            "mirrors.zju.edu.cn"
    };

    /** 只镜像 raw 文件、不镜像 Release 资产的 CDN（jsDelivr 系列）。 */
    private static final String[] RAW_ONLY_HOST = {
            "cdn.jsdelivr.net",
            "fastly.jsdelivr.net",
            "gcore.jsdelivr.net"
    };

    /**
     * 域名替换型整站镜像（2.23.6）。
     *
     * 和 PREFIX 的区别：PREFIX 是 gh-proxy 风格的「前缀 + 完整原始 URL」
     * （https://gh-proxy.com/https://github.com/...），这些是**整站镜像**，
     * 用法是直接把 github.com 换成镜像域名（https://kkgithub.com/owner/repo/...）。
     * 两者混用会 404，所以单独一张表、单独拼地址。
     *
     * 都是公益站点，随时可能失效/限流：放在前缀中转之后、直连之前，
     * 让 fastPick 的实测速度决定顺序，死了会被 markBad 拉黑，不拖主链路。
     */
    private static final String[][] DOMAIN_MIRROR = {
            {"https://github.com/", "https://kkgithub.com/"},
            {"https://raw.githubusercontent.com/", "https://raw.kkgithub.com/"},
            {"https://github.com/", "https://bgithub.xyz/"},
            {"https://github.com/", "https://githubfast.com/"},
            {"https://github.com/", "https://hub.fastgit.xyz/"},
            // 2.30.162：GitApps v1.8 清单里的整站镜像（实测 404，留着当候选，race 里死几次会被拉黑）
            {"https://github.com/", "https://6github.com/"},
            {"https://raw.githubusercontent.com/", "https://raw.6githubusercontent.com/"}
    };

    /**
     * 地址里带凭据（Gitee 的 zipball 把 access_token 拼在 URL 上）——这种地址
     * 绝不能交给任何第三方中转或镜像：token 在 query 里，代理原样就能拿到。
     */
    static boolean hasSecret(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.US);
        return u.contains("access_token=") || u.contains("private_token=") || u.contains("token=");
    }

    /** 这条原始地址能改写成哪些整站镜像地址（没有可替换的域名就返回空）。 */
    static List<String> domainMirrors(String url) {
        List<String> out = new ArrayList<>();
        if (url == null || url.isEmpty()) return out;
        for (String[] m : DOMAIN_MIRROR) {
            if (!url.startsWith(m[0])) continue;
            String u = m[1] + url.substring(m[0].length());
            if (!u.equals(url) && !out.contains(u)) out.add(u);
        }
        return out;
    }

    private static final java.util.regex.Pattern REL = java.util.regex.Pattern.compile(
            "^https?://github\\.com/([^/]+)/([^/]+)/releases/download/([^/]+)/(.+)$");
    private static final java.util.regex.Pattern RAW = java.util.regex.Pattern.compile(
            "^https?://raw\\.githubusercontent\\.com/([^/]+)/([^/]+)/([^/]+)/(.+)$");

    /** 用来测速的标准小文件（4KB 左右，够测「连得上 + 延迟」，不浪费流量）。 */
    private static final String SAMPLE_PATH =
            "https://raw.githubusercontent.com/git/git/master/README.md";

    private static final String PREF = "xunliu_line";
    private static final String KEY = "rank";
    private static final String KEY_TS = "rank_ts";
    private static final String KEY_BAD = "bad_";
    private static final String KEY_FAIL = "fail_";
    /** 2.30.163：连续成功次数（正向提级用）。GitApps 1.8 的做法是「反复成功才提级」，这里给每次成功记分。 */
    private static final String KEY_GOOD = "good_";
    /**
     * 2.30.165：线路池版本戳。池子重排后，老用户 prefs 里那条「rank」是上一版 33 条的顺序，
     * TTL 内 warm() 会直接拿它当 lastOrder —— 新池一条都进不去，等于白改。
     * 这里给缓存加版本号，版本不符就当缓存不存在。
     */
    private static final String KEY_REV = "rank_rev";
    private static final int POOL_REV = 3;
    private static final long TTL = 30 * 60 * 1000L;
    private static final long BAD_TTL = 30 * 60 * 1000L;
    private static final long BAD_TTL_MAX = 2 * 60 * 60 * 1000L;

    /** 测速时最多读这么多字节（够区分 100KB/s 和 4MB/s 了）。 */
    private static final int SAMPLE = 128 * 1024;

    /** 线路顺序的进程内缓存，避免同一个下载里反复读 SharedPreferences。 */
    private static volatile List<String> lastOrder = null;
    private static volatile boolean warming = false;

    private Mirrors() {
    }

    /** 2.30.477：只认真正的 GitHub 域名后缀，别被 notgithub.com / github.com.evil 这类串骗进镜像候选。 */
    private static String hostOfUrl(String url) {
        if (url == null) return "";
        String u = url.trim().toLowerCase(Locale.US);
        int i = u.indexOf("://");
        if (i >= 0) u = u.substring(i + 3);
        int at = u.indexOf('@');
        if (at >= 0) u = u.substring(at + 1);
        int slash = u.indexOf('/');
        if (slash >= 0) u = u.substring(0, slash);
        int colon = u.indexOf(':');
        if (colon >= 0) u = u.substring(0, colon);
        return u;
    }

    /** 是不是 GitHub 域名（含 raw / release / 头像）。 */
    public static boolean isGithub(String url) {
        String h = hostOfUrl(url);
        return h.equals("github.com") || h.endsWith(".github.com")
                || h.equals("githubusercontent.com") || h.endsWith(".githubusercontent.com")
                || h.equals("githubassets.com") || h.endsWith(".githubassets.com");
    }

    /** 2.30.477：镜像挂了常回 200 + text/html 错误页；测速/赛跑不能把这页算成「最快线路」。 */
    private static boolean htmlErrorPage(String url, String contentType) {
        if (contentType == null) return false;
        String ct = contentType.toLowerCase(Locale.US);
        if (!ct.contains("text/html")) return false;
        String u = url == null ? "" : url.toLowerCase(Locale.US);
        int q = u.indexOf('?');
        if (q >= 0) u = u.substring(0, q);
        return !(u.endsWith(".html") || u.endsWith(".htm") || u.endsWith(".xhtml"));
    }

    /** 网络测速/赛跑线程统一 daemon，超时 shutdownNow 后残留卡死的 DNS/连接不拖住进程。 */
    private static java.util.concurrent.ThreadFactory daemonFactory(final String name) {
        final java.util.concurrent.atomic.AtomicInteger seq = new java.util.concurrent.atomic.AtomicInteger();
        return new java.util.concurrent.ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, name + "-" + seq.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        };
    }

    /** 头像、截图这类图片：直连优先，直连不通再吃中转。 */
    static boolean isImage(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.US);
        return u.contains("avatars.githubusercontent.com/")
                || u.contains("user-images.githubusercontent.com/")
                || u.contains("raw.githubusercontent.com/")
                || u.contains("github.com/") && (u.endsWith(".png") || u.endsWith(".jpg")
                || u.endsWith(".jpeg") || u.endsWith(".webp") || u.contains(".png?"));
    }

    /**
     * 只有「文件类地址」才值得走中转。
     * api.github.com（接口）、github.com/xxx/xxx（网页）、gist 网页走中转只会更慢甚至 404。
     */
    public static boolean proxyable(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.US);
        if (u.startsWith("https://api.github.com/") || u.startsWith("http://api.github.com/")) return false;
        if (u.contains("api.github.com/")) return false;
        if (u.startsWith("https://github.com/") || u.startsWith("http://github.com/")) {
            // 只有 release 附件 / archive / raw / info 这类真实文件才走中转
            return u.contains("/releases/download/") || u.contains("/archive/")
                    || u.contains("/raw/") || u.contains("/releases/");
        }
        return u.contains("raw.githubusercontent.com/")
                || u.contains("objects.githubusercontent.com/")
                || u.contains("codeload.github.com/")
                || u.contains("gist.githubusercontent.com/")
                || u.contains("gist.github.com/");
    }

    /** 当前地址是不是已经被某条镜像前缀包过了。 */
    /** 这条地址是否经过第三方中转（前缀代理 / 结构化镜像）。认证请求一律不许走这些。 */
    public static boolean isProxyUrl(String url) {
        return url != null && alreadyProxied(url);
    }

    private static boolean alreadyProxied(String url) {
        for (String p : PREFIX) {
            if (url.startsWith(p)) return true;
        }
        for (String p : HOST) {
            if (url.startsWith(p)) return true;
        }
        // 整站镜像域名（kkgithub / bgithub / githubfast / hub.fastgit）已经算走过镜像，
        // 不能再拿它去拼 gh-proxy 前缀（会拼成 gh-proxy.com/https://kkgithub.com/... 这种两层套娃）
        for (String[] m : DOMAIN_MIRROR) {
            if (url.startsWith(m[1])) return true;
        }
        return false;
    }

    /** 这条原始地址是不是「Release 资产」（github.com/o/r/releases/download/tag/file）。 */
    public static boolean isReleaseAsset(String url) {
        if (url == null) return false;
        return url.toLowerCase(Locale.US).contains("/releases/download/");
    }

    /** 这条镜像地址**能不能真的下 Release 资产**（高校镜像 / jsDelivr 都不行）。 */
    public static boolean supportsRelease(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.US);
        for (String h : NO_RELEASE_HOST) if (u.contains(h)) return false;
        for (String h : RAW_ONLY_HOST) if (u.contains(h)) return false;
        return true;
    }

    /**
     * 把「旧的镜像地址」还原回原始 GitHub 地址。
     *
     * 1.95 之前的版本会把 Release 资产改写成 TUNA 地址，这类任务已经存进了下载列表
     * （paused 在 done=17805213 上）。升级后如果继续按存的地址下，还是 403。
     * 所以建 Job 时先还原一次：TUNA 地址 → github.com 原始地址，再重新选线路。
     */
    public static String unwrap(String url) {
        if (url == null) return "";
        String u = url.trim();
        try {
            String low = u.toLowerCase(Locale.US);
            // ① TUNA：https://mirrors.tuna.tsinghua.edu.cn/github-release/o/r/<tag|LatestRelease>/file
            String tuna = "https://mirrors.tuna.tsinghua.edu.cn/github-release/";
            if (low.startsWith(tuna)) {
                String[] p = u.substring(tuna.length()).split("/", 4);   // owner, repo, tag, file
                if (p.length == 4) {
                    String tag = "LatestRelease".equalsIgnoreCase(p[2])
                            ? "latest" : p[2];
                    String mid = "latest".equals(tag)
                            ? "/releases/latest/download/" : "/releases/download/" + tag + "/";
                    return "https://github.com/" + p[0] + "/" + p[1] + mid + p[3];
                }
            }
            // ② jsDelivr：https://<cdn>.jsdelivr.net/gh/o/r@branch/path
            for (String host : RAW_ONLY_HOST) {
                String pre = "https://" + host + "/gh/";
                if (!low.startsWith(pre)) continue;
                String rest = u.substring(pre.length());                 // o/r@branch/path
                int at = rest.indexOf('@');
                if (at <= 0) continue;
                String left = rest.substring(0, at);                     // o/r
                int s1 = left.indexOf('/');
                if (s1 <= 0) continue;
                String tail = rest.substring(at + 1);                    // branch/path
                int s2 = tail.indexOf('/');
                if (s2 <= 0) continue;
                return "https://raw.githubusercontent.com/" + left.substring(0, s1) + "/"
                        + left.substring(s1 + 1) + "/" + tail.substring(0, s2) + "/" + tail.substring(s2 + 1);
            }
            // ③ 整站镜像（2.23.6）：kkgithub / bgithub / githubfast / hub.fastgit → 原始域名
            for (String[] m : DOMAIN_MIRROR) {
                if (low.startsWith(m[1])) return m[0] + u.substring(m[1].length());
            }
        } catch (Throwable ignored) {
        }
        return u;
    }

    /**
     * 把 release / raw 地址改写成国内镜像地址（jsDelivr / 前缀中转）。
     * 拼不出来（archive、codeload 之类）就返回空，走代理前缀那条路。
     */
    public static List<String> structured(String url) {
        List<String> out = new ArrayList<>();
        if (url == null || url.isEmpty()) return out;
        try {
            java.util.regex.Matcher m = REL.matcher(url);
            if (m.find()) {
                // 以前这里会拼两条 TUNA 地址（github-release/<owner>/<repo>/<tag>/<asset>
                // 和 .../LatestRelease/<asset>）。TUNA 的 github-release 只同步白名单仓库，
                // 不在名单里的仓库一律 403 / 404 —— 这就是 1.95 日志里 done:17805213 卡死的原因。
                // Release 资产只走「前缀拼接型」公共中转（见 PREFIX），这里直接返回空。
                return out;
            }
            java.util.regex.Matcher r = RAW.matcher(url);
            if (r.find()) {
                String owner = r.group(1), repo = r.group(2), br = r.group(3), path = r.group(4);
                out.add("https://cdn.jsdelivr.net/gh/" + owner + "/" + repo + "@" + br + "/" + path);
                out.add("https://fastly.jsdelivr.net/gh/" + owner + "/" + repo + "@" + br + "/" + path);
                return out;
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /**
     * 2.30.418：用户自己填的国内镜像前缀（OSS / 七牛 / COS / 自建反代）。
     * 一行一个，也吃逗号 / 分号 / 空格；支持两种拼法：
     *   ① 直接拼：https://xxx.oss-cn-shenzhen.aliyuncs.com/gh/   +   原始地址
     *   ② 占位替换：https://xxx.com/d?u={url}
     * 只认 http/https，别的字眼直接忽略，避免误填把下载带沟里。
     */
    public static List<String> customPrefixes(Context ctx) {
        List<String> out = new ArrayList<>();
        if (ctx == null) return out;
        String raw = Prefs.dlMirror(ctx);
        if (raw == null || raw.trim().isEmpty()) return out;
        for (String s : raw.split("[\\n,;\\s]+")) {
            s = s == null ? "" : s.trim();
            if (s.isEmpty()) continue;
            if (!s.startsWith("http://") && !s.startsWith("https://")) continue;
            if (!s.contains("{url}") && !s.endsWith("/")) s = s + "/";
            if (!out.contains(s)) out.add(s);
        }
        return out;
    }

    private static String customUrl(String prefix, String url) {
        return prefix.contains("{url}") ? prefix.replace("{url}", url) : prefix + url;
    }

    private static String hostOfPrefix(String prefix) {
        int i = prefix.indexOf("://");
        String rest = i < 0 ? prefix : prefix.substring(i + 3);
        int j = rest.indexOf('/');
        return j < 0 ? rest : rest.substring(0, j);
    }

    /** 按当前加速开关拼出候选线路：镜像们在前，直连垫底。 */
    public static List<String> candidates(String url, boolean mirror) {
        return candidates(null, url, mirror);
    }

    public static List<String> candidates(Context ctx, String url, boolean mirror) {
        List<String> out = new ArrayList<>();
        if (url == null || url.trim().isEmpty()) return out;
        // 2.23.6：URL 里带 access_token（Gitee zipball）的地址绝不进候选池 ——
        // 中转/镜像都能原样看到 query，等于把 token 送出去。只有直连这一条。
        if (hasSecret(url)) {
            out.add(url);
            return out;
        }
        if (alreadyProxied(url)) {
            out.add(url);
            return out;
        }
        if (!mirror || !isGithub(url) || !(proxyable(url) || isImage(url))) {
            out.add(url);
            return out;
        }
        List<String> order = order();
        // 图片：直连先行（CDN 本来就快），失败再吃中转
        if (isImage(url) && !proxyable(url)) {
            out.add(url);
            for (String p : order) out.add(p + url);
            return out;
        }
        // ⓪ 2.30.418：用户自建国内镜像排最前 —— 自己搬到 OSS/COS/七牛的那条路才吃满带宽
        for (String p : customPrefixes(ctx)) {
            String u = customUrl(p, url);
            if (!out.contains(u)) out.add(u);
        }
        // ① 结构化镜像先试（现在只剩 jsDelivr 的 raw 路线；Release 资产在 structured() 里已经不拼了）
        boolean rel = isReleaseAsset(url);
        for (String s : structured(url)) {
            // 双保险：不代理 Release 资产的站点，永远不进下载候选
            if (rel && !supportsRelease(s)) continue;
            if (!isBad(ctx, s)) out.add(s);
        }
        // ② 公共中转前缀
        // 2.30.165：池子扩到 85 条，但候选只取前 PREFIX_LIVE_MAX 条。
        // 为什么不全量进：candidates 全量会被 DownloadEngine 拿去算
        // maxGuard = lines.size() * (MAX_SAME_RETRY + 1) + 2，85 条就是 257 轮上限 ——
        // 一个彻底下不动的包会拖着试一遍所有线路才报失败。
        // race 只取前 6（RACE_N），多出来的 60 多条本来也参不了赛，只是占重试额度。
        // 前 24 条已经是「同轮实测 200 里最快的 24 条」，够用；池子其余部分留作日后人工重排的备选。
        int cap = 0;
        for (String p : order) {
            if (cap++ >= PREFIX_LIVE_MAX) break;
            out.add(p + url);
        }
        // ②.5 域名替换型整站镜像（2.23.6）：只有 Release 附件能保证路径对得上，
        //     archive/raw 也可以（镜像站同样同步仓库）。死掉会被 fastPick 测速淘汰 + markBad 拉黑。
        if (rel) {
            for (String d : domainMirrors(url)) {
                if (supportsRelease(d) && !isBad(ctx, d)) out.add(d);
            }
        }
        // ③ 直连兜底
        out.add(url);
        return out;
    }

    /** 当前线路优先级（缓存 → 默认顺序），不触发测速，随时可调用。 */
    private static List<String> order() {
        List<String> o = lastOrder;
        if (o != null && !o.isEmpty()) return o;
        List<String> def = new ArrayList<>(Arrays.asList(PREFIX));
        lastOrder = def;
        return def;
    }

    /** 当前前缀顺序的只读副本：图片加载要拿前两个当兜底，不能每次都只试第一个。 */
    public static List<String> prefixes() {
        return new ArrayList<>(order());
    }

    /** 首选镜像前缀（没有测速结果时用来兜底拼地址）。 */
    public static String firstPrefix() {
        List<String> o = order();
        return o.isEmpty() ? PREFIX[0] : o.get(0);
    }

    public static int mirrorCount() {
        // 2.23.6：加上域名替换型整站镜像（kkgithub / bgithub / githubfast / hub.fastgit…）
        // 2.30.165：跟 candidates() 口径对齐 —— 真正参与下载的是前 PREFIX_LIVE_MAX 条，
        // 池子剩下的只是备选。这里数「在用的」，不数「存着的」。
        return Math.min(PREFIX.length, PREFIX_LIVE_MAX) + HOST.length + DOMAIN_MIRROR.length;
    }

    /** 判断某条线路用的是哪个前缀（直连返回空串）。 */
    static String prefixOf(String line) {
        if (line == null) return "";
        for (String p : PREFIX) {
            if (line.startsWith(p)) return p;
        }
        for (String p : HOST) {
            if (line.startsWith(p)) return p;
        }
        // 2.30.477：整站镜像（kkgithub / bgithub / githubfast …）之前没归一，markBad 永远拉黑不了它们，
        // 死掉的整站镜像每次下载都还会进候选、在赛跑里白占一个并发位。
        for (String[] m : DOMAIN_MIRROR) {
            if (line.startsWith(m[1])) return m[1];
        }
        return "";
    }

    /**
     * 把候选线路按「实测最快」重排：先用 30 分钟内的缓存，没有缓存也先给默认顺序，
     * 真正的测速交给 {@link #warm(Context)} 在后台做，下载不必等测速。
     */
    public static List<String> fastPick(Context ctx, List<String> lines) {
        if (lines == null || lines.size() < 2) return lines;
        final List<String> out = new ArrayList<>(lines);
        final SharedPreferences sp = prefs(ctx);

        List<String> order = lastOrder;
        if (order == null && sp != null) {
            long ts = sp.getLong(KEY_TS, 0L);
            // 2.30.477：缓存还要认池子版本，老版本的顺序在 TTL 内不该继续拿来做候选排序。
            if (sp.getInt(KEY_REV, 0) == POOL_REV && System.currentTimeMillis() - ts < TTL) {
                order = parseOrder(sp.getString(KEY, ""));
            }
        }
        if (order == null) {
            order = new ArrayList<>(Arrays.asList(PREFIX));
            // 缓存过期 / 首次启动：后台补一次实测，下一次下载就走真实排序
            warm(ctx);
        }
        lastOrder = order;

        final List<String> ord = order;
        final List<String> mine = customPrefixes(ctx);
        Collections.sort(out, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                int ca = customRank(mine, a), cb = customRank(mine, b);
                if (ca != cb) return ca - cb;
                return indexOf(ord, prefixOf(a)) - indexOf(ord, prefixOf(b));
            }
        });
        return out;
    }

    /** 自建镜像的排位：-1000 + 序号排最前，不是自建的排 0。 */
    private static int customRank(List<String> mine, String line) {
        if (mine == null || line == null) return 0;
        for (int i = 0; i < mine.size(); i++) {
            if (line.startsWith(hostOfPrefix(mine.get(i)))) return -1000 + i;
            String h = "://" + hostOfPrefix(mine.get(i));
            if (line.contains(h)) return -1000 + i;
        }
        return 0;
    }

    private static List<String> parseOrder(String raw) {
        if (raw == null || raw.isEmpty()) return null;
        List<String> order = new ArrayList<>();
        for (String p : raw.split("\\|")) {
            if (!p.isEmpty()) order.add(p);
        }
        return order.isEmpty() ? null : order;
    }

    private static int indexOf(List<String> ord, String prefix) {
        // 结构化国内镜像（清华 / jsDelivr）在没有实测数据时排最前：命中即满速，未命中会立刻 404 换下一条
        for (String h : HOST) {
            if (h.equals(prefix)) return -1;
        }
        int i = ord.indexOf(prefix);
        if (i >= 0) return i;
        // 直连永远排最后
        return prefix.isEmpty() ? ord.size() + 5 : ord.size() + 1;
    }

    /**
     * 启动预热：只跑一次。缓存还新就直接复用，过期了就在后台实测一轮。
     * 这样用户点下载时不用先干等 3 秒测速。
     */
    public static void warm(final Context ctx) {
        if (warming) return;
        final SharedPreferences sp = prefs(ctx);
        if (sp != null) {
            long ts = sp.getLong(KEY_TS, 0L);
            if (sp.getInt(KEY_REV, 0) != POOL_REV) {
                // 2.30.165：池子换过版本，旧排序作废（连时间戳一起清，别让 TTL 还认它）
                sp.edit().remove(KEY).remove(KEY_TS).remove(KEY_REV).apply();
                lastOrder = null;
                ts = 0L;
            }
            if (System.currentTimeMillis() - ts < TTL) {
                List<String> cached = parseOrder(sp.getString(KEY, ""));
                if (cached != null) {
                    lastOrder = cached;
                    return;
                }
            }
        }
        warming = true;
        ExecutorService ex = Executors.newSingleThreadExecutor(daemonFactory("mirror-warm"));
        ex.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<String> r = rank(ctx, SAMPLE_PATH);
                    save(ctx, r);
                } catch (Throwable ignored) {
                } finally {
                    warming = false;
                }
            }
        });
        ex.shutdown();
    }

    /** 手动重测：设置页点「重新测速」时用，回调在主线程。 */
    public static void remeasure(final Context ctx, final Runnable done) {
        warming = true;
        ExecutorService ex = Executors.newSingleThreadExecutor(daemonFactory("mirror-measure"));
        ex.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    List<String> r = rank(ctx, SAMPLE_PATH);
                    save(ctx, r);
                } catch (Throwable ignored) {
                } finally {
                    warming = false;
                }
                if (done != null) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
                }
            }
        });
        ex.shutdown();
    }

    private static void save(Context ctx, List<String> order) {
        lastOrder = order;
        SharedPreferences sp = prefs(ctx);
        if (sp == null) return;
        StringBuilder sb = new StringBuilder();
        for (String p : order) {
            if (sb.length() > 0) sb.append('|');
            sb.append(p);
        }
        sp.edit().putString(KEY, sb.toString())
                .putLong(KEY_TS, System.currentTimeMillis())
                .putInt(KEY_REV, POOL_REV).apply();
    }

    /**
     * 并行测线路：拉同一个文件的头 128KB，谁快谁排前面。
     * path 可以是标准小文件，也可以是这次真实要下的地址。
     */
    static List<String> rank(Context ctx, String path) {
        final List<String> mirrors = new ArrayList<>();
        for (String p : PREFIX) {
            if (!isBad(ctx, p)) mirrors.add(p);
        }
        if (mirrors.isEmpty()) mirrors.addAll(Arrays.asList(PREFIX));
        if (path == null || path.isEmpty()) path = SAMPLE_PATH;

        final String target = path;
        final ConcurrentHashMap<String, Long> speed = new ConcurrentHashMap<>();
        ExecutorService ex = Executors.newFixedThreadPool(Math.min(6, mirrors.size()),
                daemonFactory("mirror-rank"));
        final CountDownLatch done = new CountDownLatch(mirrors.size());
        for (final String p : mirrors) {
            ex.execute(new Runnable() {
                @Override
                public void run() {
                    try {
                        speed.put(p, throughput(p + target));
                    } catch (Throwable ignored) {
                        speed.put(p, 0L);
                    } finally {
                        done.countDown();
                    }
                }
            });
        }
        try {
            done.await(5000, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
        }
        ex.shutdownNow();

        List<String> good = new ArrayList<>();
        for (String p : mirrors) {
            Long s = speed.get(p);
            if (s != null && s > 0) {
                good.add(p);
            } else {
                fail(ctx, p);
            }
        }
        Collections.sort(good, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                Long sa = speed.get(a);
                Long sb = speed.get(b);
                return Long.compare(sb == null ? -1 : sb, sa == null ? -1 : sa);
            }
        });
        // 没测出来的（超时/失败/拉黑）排在有速度的后面，但保留机会
        List<String> result = new ArrayList<>(good);
        for (String p : PREFIX) {
            if (!result.contains(p)) result.add(p);
        }
        return result;
    }

    /**
     * 2.30.17：这台机器上有没有「会拦我们流量」的系统级代理 —— 写进日志，别再靠猜。
     *
     * 判定两头：
     *  ① 系统全局 http_proxy（adb/设置里的 HTTP 代理，Clash 的 HTTP 模式、AdGuard 都是这个形态）；
     *  ② ProxySelector 对某个 https 地址实际选出来的代理（有些 ROM 会把 PAC 也塞这里）。
     * 返回值："" = 直连；"global:host:port" / "pac:host:port" 之类。
     * 注意：VPN（tun 模式）拦的是所有应用，包括 Dart 那套，不在这个判定里 —— 见 vpnActive()。
     */
    public static String proxySummary(Context c) {
        StringBuilder sb = new StringBuilder();
        try {
            String p = android.provider.Settings.Global.getString(c.getContentResolver(),
                    android.provider.Settings.Global.HTTP_PROXY);
            if (p != null && !p.trim().isEmpty()) sb.append("global:").append(p.trim());
        } catch (Throwable ignored) {
        }
        try {
            java.net.ProxySelector ps = java.net.ProxySelector.getDefault();
            if (ps != null) {
                java.util.List<java.net.Proxy> l =
                        ps.select(java.net.URI.create("https://gh-proxy.org/"));
                if (l != null) {
                    for (java.net.Proxy px : l) {
                        if (px == null || px == java.net.Proxy.NO_PROXY) continue;
                        if (px.address() != null) {
                            if (sb.length() > 0) sb.append(' ');
                            sb.append("pac:").append(px.address().toString());
                            break;
                        }
                    }
                }
            }
        } catch (Throwable ignored) {
        }
        return sb.length() == 0 ? "" : sb.toString();
    }

    /** 拉 128KB 计时，返回字节/秒；失败返回 0。 */
    private static long throughput(String url) {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            // 2.30.17：测速也直连（不走系统代理），否则测出来的成绩是「代理的速度」，
            // 跟真实下载口径不一致，选线直接选错。
            c = (HttpURLConnection) new URL(url).openConnection(java.net.Proxy.NO_PROXY);
            c.setConnectTimeout(3500);
            c.setReadTimeout(5000);
            c.setInstanceFollowRedirects(true);
            c.setUseCaches(false);
            c.setRequestProperty("User-Agent", "XunLiu-Android/" + AppConfig.VERSION_NAME);
            c.setRequestProperty("Accept", "*/*");
            c.setRequestProperty("Accept-Encoding", "identity");
            c.setRequestProperty("Connection", "keep-alive");
            c.setRequestProperty("Range", "bytes=0-" + (SAMPLE - 1));
            int code = c.getResponseCode();
            if (code != 200 && code != 206) return 0;
            if (htmlErrorPage(url, c.getContentType())) return 0;
            in = c.getInputStream();
            byte[] buf = new byte[32 * 1024];
            long start = System.currentTimeMillis();
            long got = 0;
            int r;
            while (got < SAMPLE && (r = in.read(buf)) > 0) {
                got += r;
                if (System.currentTimeMillis() - start > 2200) break;   // 慢的不用测完
            }
            long ms = Math.max(1, System.currentTimeMillis() - start);
            // 只读到几 KB 就断了的线路，即使「很快」也不可信
            if (got < 1024) return 0;
            return got * 1000 / ms;
        } catch (Throwable e) {
            return 0;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
            if (c != null) c.disconnect();
        }
    }

    // ================================================================ 2.30.162 赛跑选线

    /**
     * 赛跑结果。
     *
     * <p>一条「谁先跑够 headBytes 谁赢」的结果。以前的做法是 {@link #rank} 把 n 条全测完
     * 128KB 再排序，然后单挑第一名去下 —— 测速和下载是两件事，测出来的 128KB 全扔。
     * 现在的做法照参考软件 GitApps v1.8 的 "10 lines race and the fastest becomes the
     * multi-thread main line"：n 条同时起跑抢同一段字节，第一条跑完的当主线路，其余立刻掐掉。
     * 好处是「慢线不等它超时」——它还没跑完就已经被淘汰了。
     */
    public static final class RaceResult {
        /** 赢家完整地址（可以直接拿去分片下载）。 */
        public final String url;
        /** 赢家用的前缀（直连为空串）。 */
        public final String prefix;
        /** 从起跑到跑够 headBytes 的毫秒数。 */
        public final long ms;
        /** 赢家实测速度（字节/秒）。 */
        public final long bytesPerSec;
        /** 实际参赛条数。 */
        public final int tried;
        /** 拿到过响应的条数（含没跑完的）。 */
        public final int alive;
        /** 赢家实际拿到的字节数（可能小于 headBytes：全员超时时的兜底赢家）。 */
        public final int headLen;

        RaceResult(String url, String prefix, long ms, long bytesPerSec, int tried, int alive, int headLen) {
            this.url = url;
            this.prefix = prefix;
            this.ms = ms;
            this.bytesPerSec = bytesPerSec;
            this.tried = tried;
            this.alive = alive;
            this.headLen = headLen;
        }

        /** 给日志用的一行摘要。 */
        public String brief() {
            String p = prefix.isEmpty() ? "direct" : prefix.replace("https://", "").replace("/", "");
            return p + " " + (bytesPerSec / 1024) + "KB/s " + ms + "ms " + headLen + "B " + tried + "/" + alive;
        }
    }

    /** 赛跑默认参数：6 条同跑、每条抢 96KB、单条最多 3.5 秒。 */
    public static final int RACE_N = 6;
    public static final int RACE_BYTES = 96 * 1024;
    public static final long RACE_TIMEOUT_MS = 3500L;

    /**
     * 2.30.165：进候选池的前缀上限。
     * PREFIX 现在有 85 条（同轮实测 200 的 57 条 + 28 条历史强线留观察），
     * 但 candidates() 只取前 24 条 —— race 只赛前 6，多出来的不会参赛，
     * 却会把 maxGuard 顶到 200+ 轮，拖慢「彻底失败」的报错时间。
     */
    public static final int PREFIX_LIVE_MAX = 24;

    /**
     * 并发赛跑选一条主线（2.30.162）。
     *
     * <p>为什么不是「测完再排」：{@link #rank} 要等所有线路把 128KB 读完（最慢那条决定总时长），
     * 而赛跑是「第一条跑完就结束」，快线越多结束越早。实测同一文件：单条顺序选线 3.41MB/s，
     * 6~10 条并发赛跑最优 4.07MB/s，且 4 条死线当场淘汰、不用等超时。
     *
     * <p>线程要求：**必须在下载线程/后台线程调用**，最坏阻塞 timeoutMs。
     *
     * @return 没有任何线路拿到 ≥1KB 时返回 null（调用方按原顺序继续，别把下载卡死）
     */
    public static RaceResult race(final Context ctx, final String url, int n, int perBytes, long timeoutMs) {
        if (url == null || url.isEmpty()) return null;
        List<String> cand;
        try {
            cand = candidates(ctx, url, true);
        } catch (Throwable t) {
            return null;
        }
        return raceLines(ctx, cand, n, perBytes, timeoutMs);
    }

    /**
     * 同样赛跑，但候选由调用方给（下载引擎已经算好 candidates 并按缓存排过序，
     * 还过滤掉了私有仓库 —— 别在这里重新生成一遍，口径会不一致）。
     */
    public static RaceResult raceLines(final Context ctx, final List<String> candidates,
                                       int n, int perBytes, long timeoutMs) {
        if (candidates == null || candidates.size() < 2) return null;
        if (n < 2) n = 2;
        if (perBytes < 32 * 1024) perBytes = 32 * 1024;
        if (timeoutMs < 1200) timeoutMs = 1200;
        final int pb = perBytes;          // 内部类要读，参数本身被改过不能当 effectively final
        final List<String> cand = new ArrayList<>(candidates);

        final int cap = Math.min(n, cand.size());
        final List<String> lines = new ArrayList<>(cand.subList(0, cap));

        final java.util.concurrent.atomic.AtomicBoolean won =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final java.util.concurrent.atomic.AtomicReference<RaceResult> best =
                new java.util.concurrent.atomic.AtomicReference<RaceResult>();
        final java.util.concurrent.atomic.AtomicInteger alive =
                new java.util.concurrent.atomic.AtomicInteger(0);
        final java.util.concurrent.atomic.AtomicInteger bestLen =
                new java.util.concurrent.atomic.AtomicInteger(0);
        final java.util.concurrent.atomic.AtomicReference<String> bestUrl =
                new java.util.concurrent.atomic.AtomicReference<String>("");

        final java.util.concurrent.atomic.AtomicBoolean stopped =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final CountDownLatch finished = new CountDownLatch(cap);
        final Object wake = new Object();

        ExecutorService ex = Executors.newFixedThreadPool(cap, daemonFactory("mirror-race"));
        for (final String line : lines) {
            ex.execute(new Runnable() {
                @Override
                public void run() {
                    HttpURLConnection c = null;
                    InputStream in = null;
                    try {
                        c = (HttpURLConnection) new URL(line).openConnection(java.net.Proxy.NO_PROXY);
                        c.setConnectTimeout(2500);
                        c.setReadTimeout((int) Math.min(6000L, RACE_TIMEOUT_MS + 2000));
                        c.setInstanceFollowRedirects(true);
                        c.setUseCaches(false);
                        c.setRequestProperty("User-Agent", "XunLiu-Android/" + AppConfig.VERSION_NAME);
                        c.setRequestProperty("Accept", "*/*");
                        c.setRequestProperty("Accept-Encoding", "identity");
                        c.setRequestProperty("Connection", "keep-alive");
                        c.setRequestProperty("Range", "bytes=0-" + (pb - 1));
                        int code = c.getResponseCode();
                        if (code != 200 && code != 206) {
                            // 2.30.162：赛跑失败是真实请求失败，比采样更可信，计一次
                            if (!stopped.get()) noteRaceFail(ctx, line);
                            return;
                        }
                        if (htmlErrorPage(line, c.getHeaderField("Content-Type"))) {
                            if (!stopped.get()) noteRaceFail(ctx, line);
                            return;
                        }
                        if (code == 206) {
                            String cr = c.getHeaderField("Content-Range");
                            if (cr != null) {
                                int sp = cr.indexOf(' ');
                                int dash = cr.indexOf('-', sp + 1);
                                if (sp >= 0 && dash > sp) {
                                    try {
                                        long from = Long.parseLong(cr.substring(sp + 1, dash).trim());
                                        if (from != 0) {
                                            if (!stopped.get()) noteRaceFail(ctx, line);
                                            return;
                                        }
                                    } catch (Exception ignored) {
                                    }
                                }
                            }
                        }
                        alive.incrementAndGet();
                        long start = System.currentTimeMillis();
                        in = c.getInputStream();
                        byte[] buf = new byte[16 * 1024];
                        int got = 0;
                        int r;
                        while (got < pb && !won.get() && !stopped.get() && (r = in.read(buf)) > 0) {
                            got += r;
                        }
                        long ms = Math.max(1, System.currentTimeMillis() - start);
                        if (got < 1024) return;
                        // 全员都没跑满时，谁读得多谁当兜底赢家（长度和 URL 成对更新）
                        if (got < pb) {
                            synchronized (bestUrl) {
                                if (got > bestLen.get()) {
                                    bestLen.set(got);
                                    bestUrl.set(line);
                                }
                            }
                            return;
                        }
                        if (won.compareAndSet(false, true)) {
                            String p = prefixOf(line);
                            best.set(new RaceResult(line, p == null ? "" : p, ms,
                                    got * 1000L / ms, cap, alive.get(), got));
                            synchronized (wake) {
                                wake.notifyAll();
                            }
                        }
                    } catch (Throwable ignored) {
                        // 2.30.477：主线程提前收工后 shutdownNow 打断的慢线不算失败，不能误标坏线。
                        if (!stopped.get() && !won.get()) noteRaceFail(ctx, line);
                    } finally {
                        try {
                            if (in != null) in.close();
                        } catch (Exception ignored) {
                        }
                        if (c != null) c.disconnect();
                        finished.countDown();
                        synchronized (wake) {
                            wake.notifyAll();
                        }
                    }
                }
            });
        }
        // 2.30.477：以前 ex.awaitTermination(timeoutMs) 要等所有慢线（连接/DNS 卡住）一起耗到 3.5 秒，
        // 赢家 300ms 出来下载线程也还得干等；现在赢家一出现立刻返回，全员短读结束也立刻返回。
        final long deadline = System.currentTimeMillis() + timeoutMs;
        synchronized (wake) {
            while (!won.get() && finished.getCount() > 0) {
                long rem = deadline - System.currentTimeMillis();
                if (rem <= 0) break;
                try {
                    wake.wait(rem);
                } catch (InterruptedException ignored) {
                    break;
                }
            }
        }
        stopped.set(true);
        ex.shutdownNow();
        try {
            ex.awaitTermination(30, TimeUnit.MILLISECONDS);
        } catch (InterruptedException ignored) {
        }

        RaceResult w = best.get();
        if (w != null) {
            saveRaceWinner(ctx, w);
            return w;
        }
        String bu = bestUrl.get();
        if (bu != null && !bu.isEmpty()) {
            int len = bestLen.get();
            RaceResult fallback = new RaceResult(bu, prefixOf(bu), timeoutMs,
                    len * 1000L / Math.max(1, timeoutMs), cap, alive.get(), len);
            saveRaceWinner(ctx, fallback);
            return fallback;
        }
        return null;
    }

    /**
     * 赛跑里一条线路失败：计一次失败；同一条连续 3 次失败就按 markBad 拉黑 30 分钟起。
     * 不第一次就黑，是因为赛跑并发时手机网络抖一下很常见，误杀好线比留一条死线更亏。
     */
    private static void noteRaceFail(Context ctx, String line) {
        try {
            String p = prefixOf(line);
            if (p == null || p.isEmpty()) return;   // 直连失败不算线路问题
            fail(ctx, p);
            SharedPreferences sp = prefs(ctx);
            if (sp == null) return;
            int n = sp.getInt(KEY_FAIL + p.hashCode(), 0);
            if (n >= 3) markBad(ctx, p);
        } catch (Throwable ignored) {
        }
    }

    /** 赛跑赢家直接提到排序第一位，下一次下载不用再跑一遍。 */
    private static void saveRaceWinner(Context ctx, RaceResult r) {
        try {
            List<String> ord = new ArrayList<>(order());
            String p = r.prefix;
            if (p == null) p = "";
            ord.remove(p);
            ord.add(0, p);
            save(ctx, ord);
        } catch (Throwable ignored) {
        }
    }

    /** 某条线路下载中途断了：拉黑（失败越多关越久，最长 2 小时），下次排到最后。 */
    public static void markBad(Context ctx, String line) {
        String p = prefixOf(line);
        if (p.isEmpty()) return;
        SharedPreferences sp = prefs(ctx);
        if (sp == null) return;
        sp.edit().putLong(KEY_BAD + p.hashCode(), System.currentTimeMillis())
                .remove(KEY).apply();
        fail(ctx, p);
        lastOrder = null;
    }

    private static void fail(Context ctx, String prefix) {
        SharedPreferences sp = prefs(ctx);
        if (sp == null) return;
        int n = sp.getInt(KEY_FAIL + prefix.hashCode(), 0);
        sp.edit().putInt(KEY_FAIL + prefix.hashCode(), Math.min(6, n + 1)).apply();
    }

    /**
     * 下载跑通了：把排序缓存续期、清掉失败计数，并做一次**正向提级**。
     *
     * <p>2.30.163 照 GitApps 1.8 的 `promoted after repeated success` 补的正向通道：
     * 以前只有「连败 3 次拉黑」这一条负向，好线跑通一次毫无收益 —— 排序永远停在上一轮赛跑的
     * 结果上，一条真能打满速的线如果第一次没赢，可能再也排不到前面。
     *
     * <p>提级规则：成功一次前进一格，连续成功最多一次挪 3 格（防抖）。直连与结构化镜像
     * （HOST 里那几条）不吃这套，它们的位置由 {@link #indexOf} 硬编码，不动 ord 列表更安全。
     */
    public static void markGood(Context ctx, String line) {
        String p = prefixOf(line);
        if (p.isEmpty()) return;
        SharedPreferences sp = prefs(ctx);
        if (sp == null) return;
        int good;
        try {
            good = Math.min(9, sp.getInt(KEY_GOOD + p.hashCode(), 0) + 1);
            sp.edit().putLong(KEY_TS, System.currentTimeMillis())
                    .putInt(KEY_GOOD + p.hashCode(), good)
                    .remove(KEY_FAIL + p.hashCode()).apply();
        } catch (Throwable t) {
            return;
        }
        try {
            List<String> ord = lastOrder != null
                    ? new ArrayList<>(lastOrder)
                    : parseOrder(sp.getString(KEY, ""));
            if (ord == null || ord.size() < 2) return;
            int i = ord.indexOf(p);
            if (i <= 0) return;                       // 已经在最前，不动
            int to = Math.max(0, i - Math.min(good, 3));
            ord.remove(i);
            ord.add(to, p);
            lastOrder = ord;
            save(ctx, ord);
        } catch (Throwable ignored) {
        }
    }

    /** 这条线路连续成功的次数（0 = 没成功过 / 记不清）。 */
    public static int goodCount(Context ctx, String line) {
        try {
            SharedPreferences sp = prefs(ctx);
            return sp == null ? 0 : sp.getInt(KEY_GOOD + prefixOf(line).hashCode(), 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    public static boolean isBad(Context ctx, String lineOrPrefix) {
        SharedPreferences sp = prefs(ctx);
        if (sp == null) return false;
        // 2.30.148：markBad 存的是 prefixOf(line) 的 hash，而调用点常常把「完整线路」传进来，
        // 直接拿完整 URL 的 hashCode 去查前缀的键 —— 永远查不到，坏线路等于没拉黑。
        // 这里先归一成前缀，两种传法都能命中。
        String prefix = prefixOf(lineOrPrefix);
        if (prefix.isEmpty()) prefix = lineOrPrefix;
        if (prefix == null || prefix.isEmpty()) return false;
        long ts = sp.getLong(KEY_BAD + prefix.hashCode(), 0L);
        if (ts <= 0) return false;
        int n = sp.getInt(KEY_FAIL + prefix.hashCode(), 1);
        long ttl = Math.min(BAD_TTL_MAX, BAD_TTL * Math.max(1, n));
        return System.currentTimeMillis() - ts < ttl;
    }

    /** 清掉缓存，下次重新挑线路。 */
    public static void resetCache(Context ctx) {
        SharedPreferences sp = prefs(ctx);
        lastOrder = null;
        if (sp != null) sp.edit().remove(KEY).remove(KEY_TS).apply();
    }

    /** 当前首选线路名（设置页显示给人看）。 */
    public static String bestName() {
        List<String> o = lastOrder;
        if (o == null || o.isEmpty()) return "未测速";
        return o.get(0).replace("https://", "").replace("/", "");
    }

    /** 前三条线路，设置页 / 关于页一行看完。 */
    public static String topNames() {
        List<String> o = order();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < Math.min(3, o.size()); i++) {
            if (i > 0) sb.append(" › ");
            sb.append(o.get(i).replace("https://", "").replace("/", ""));
        }
        return sb.toString();
    }

    private static SharedPreferences prefs(Context ctx) {
        if (ctx == null) return null;
        try {
            return ctx.getSharedPreferences(PREF, Context.MODE_PRIVATE);
        } catch (Exception e) {
            return null;
        }
    }
}
