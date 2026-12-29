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
            // 2.26.0：线路池照参考软件（GitApps v1.6.3）默认开启的那批反代对齐，再按本机实测排序。
            // 它下载快的核心不是单个站点神秘，而是「一大把公益反代同时参选、谁快用谁」——
            // 单条线路时快时慢，池子够大时总能挑到当下最快的那条。
            "https://edgeone.gh-proxy.org/",
            "https://gh-proxy.org/",
            "https://hk.gh-proxy.org/",
            "https://cdn.gh-proxy.org/",
            "https://gh-proxy.com/",
            "https://hk.gh-proxy.com/",
            "https://ghproxy.net/",
            "https://ghproxy.imciel.com/",
            "https://cdn.gh-proxy.com/",
            "https://ghfast.top/",
            "https://gh.llkk.cc/",
            "https://ghproxy.cfd/",
            "https://gitproxy.click/",
            "https://ghproxy.link/",
            "https://github.moeyy.xyz/",
            "https://gh-proxy.net/",
            "https://ghproxy.cn/",
            "https://gh-proxy.cn/",
            "https://ghproxy.cc/",
            "https://ghp.ci/",
            "https://gh.ddlc.top/",
            "https://gh.noki.icu/",
            "https://gh.idayer.com/",
            "https://ghgo.de5.net/",
            "https://gh.api.99988866.xyz/",
            "https://ghproxy.vip/",   // 2.30.18：参考软件实测 15MB/s 用的就是这条（截图第 1/13 条）
            "https://gh.meali.top/",
            "https://gh.jasonzeng.dev/",
            "https://gh.h233.eu.org/",
            "https://gh.b52m.cn/",
            "https://dl.ghpig.top/",
            "https://gh.monlor.com/",
            "https://fastgit.cc/",
            // 2.30.18：从参考软件 1.6.3.0 的 mirror 清单里补的几条（截图那条 ghproxy.vip 已在上方）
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
            {"https://github.com/", "https://hub.fastgit.xyz/"}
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

    /** 是不是 GitHub 域名（含 raw / release / 头像）。 */
    public static boolean isGithub(String url) {
        if (url == null) return false;
        String u = url.toLowerCase(Locale.US);
        return u.contains("github.com/") || u.contains("githubusercontent.com/")
                || u.contains("githubassets.com/") || u.contains("codeload.github.com/");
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
        // ① 结构化镜像先试（现在只剩 jsDelivr 的 raw 路线；Release 资产在 structured() 里已经不拼了）
        boolean rel = isReleaseAsset(url);
        for (String s : structured(url)) {
            // 双保险：不代理 Release 资产的站点，永远不进下载候选
            if (rel && !supportsRelease(s)) continue;
            if (!isBad(ctx, s)) out.add(s);
        }
        // ② 公共中转前缀
        for (String p : order) out.add(p + url);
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
        return PREFIX.length + HOST.length + DOMAIN_MIRROR.length;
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
            if (System.currentTimeMillis() - ts < TTL) {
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
        Collections.sort(out, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                return indexOf(ord, prefixOf(a)) - indexOf(ord, prefixOf(b));
            }
        });
        return out;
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
            if (System.currentTimeMillis() - ts < TTL) {
                List<String> cached = parseOrder(sp.getString(KEY, ""));
                if (cached != null) {
                    lastOrder = cached;
                    return;
                }
            }
        }
        warming = true;
        ExecutorService ex = Executors.newSingleThreadExecutor();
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
        ExecutorService ex = Executors.newSingleThreadExecutor();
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
                .putLong(KEY_TS, System.currentTimeMillis()).apply();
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
        ExecutorService ex = Executors.newFixedThreadPool(Math.min(6, mirrors.size()));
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

    /** 下载跑通了：把排序缓存续期，并清掉这条线路的失败计数。 */
    public static void markGood(Context ctx, String line) {
        if (prefixOf(line).isEmpty()) return;
        SharedPreferences sp = prefs(ctx);
        if (sp != null) {
            sp.edit().putLong(KEY_TS, System.currentTimeMillis())
                    .remove(KEY_FAIL + prefixOf(line).hashCode()).apply();
        }
    }

    public static boolean isBad(Context ctx, String prefix) {
        SharedPreferences sp = prefs(ctx);
        if (sp == null) return false;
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
