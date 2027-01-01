package com.xunliu.downloader;

import android.content.Context;
import android.os.Build;
import android.content.Intent;
import android.content.pm.ApplicationInfo;
import android.content.pm.ResolveInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.text.TextUtils;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 本机安装识别（不需要在本软件里下过）。
 *
 * 做法：把本机所有能看到的第三方应用列出来（PackageManager + QUERY_ALL_PACKAGES），
 * 用「应用名 / 包名」去和仓库名做归一化比对，再叠加版本命中加分，
 * 得到一个可信度评分：
 *   ≥ 90 确定（直接认）
 *   60–89 疑似（列出来让你点一下确认，确认后永久记住包名）
 *   < 60 不认（避免把别的应用误当成本资源）
 *
 * 只要用手机系统权限（PackageManager），任何来源装的应用（商店、浏览器、别人发的 APK）都能查到。
 */
public final class Detect {

    public static class App {
        public String pkg = "";
        public String label = "";
        public String ver = "";
        public boolean system = false;
    }

    public static class Result {
        public String pkg = "";
        public String ver = "";
        public int vc = 0;                // 本机版本代码 versionCode（0 = 没查到；只给日志用）
        public String label = "";
        public int score = 0;
        public boolean sure = false;      // 确定的（绑定过 / 高分命中）
        /** 有没有「实证」：包名来自安装包/索引/手动绑定。false 表示只是名字像，UI 不当已安装。 */
        public boolean evidence = false;
        public String why = "";           // 匹配理由，给「诊断」用

        public boolean exists() {
            return !TextUtils.isEmpty(ver);
        }

        /** 远程和本机比：>0 远程更新 / 0 一样 / <0 本机更新 / -2 比不了。 */
        public int compareTo(String remoteTag) {
            if (TextUtils.isEmpty(ver)) return -2;
            String rem = Ver.of(remoteTag);
            if (rem.isEmpty()) return -2;
            return Ver.cmp(rem, ver);
        }
    }

    private static List<App> cache;
    private static volatile long cacheAt;
    private static final long TTL = 45 * 1000L;

    private Detect() {
    }

    public static synchronized boolean cached() {
        return cache != null && System.currentTimeMillis() - cacheAt < TTL;
    }

    public static synchronized void invalidate() {
        cache = null;
        cacheAt = 0;
        verMapAt = 0;
        OF_CACHE.evictAll();
    }

    /** 本机第三方应用清单（带名字和版本），缓存 45 秒，避免每次刷新都全量读。 */
    public static synchronized List<App> apps(Context c) {
        if (cache != null && System.currentTimeMillis() - cacheAt < TTL) return cache;
        List<App> out = new ArrayList<>();
        try {
            PackageManager pm = c.getPackageManager();
            List<PackageInfo> list = pm.getInstalledPackages(0);
            for (PackageInfo pi : list) {
                if (pi == null || TextUtils.isEmpty(pi.packageName)) continue;
                ApplicationInfo ai = pi.applicationInfo;
                boolean system = ai != null && (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                String label = "";
                try {
                    label = ai == null ? "" : String.valueOf(pm.getApplicationLabel(ai));
                } catch (Throwable ignored) {
                }
                App a = new App();
                a.pkg = pi.packageName;
                a.label = label;
                a.ver = pi.versionName == null ? "" : pi.versionName;
                a.system = system;
                out.add(a);
            }
        } catch (Throwable ignored) {
        }
        // 兜底：部分 ROM 会无视 QUERY_ALL_PACKAGES，只给「自己声明的 queries」；
        // 再用桌面 LAUNCHER 意图捞一遍，带图标的第三方应用基本都能出来
        try {
            PackageManager pm = c.getPackageManager();
            Intent main = new Intent(Intent.ACTION_MAIN);
            main.addCategory(Intent.CATEGORY_LAUNCHER);
            List<ResolveInfo> ris = pm.queryIntentActivities(main, 0);
            for (ResolveInfo ri : ris) {
                if (ri == null || ri.activityInfo == null) continue;
                String pkg = ri.activityInfo.packageName;
                if (TextUtils.isEmpty(pkg)) continue;
                boolean dup = false;
                for (App y : out) {
                    if (y.pkg.equals(pkg)) {
                        dup = true;
                        break;
                    }
                }
                if (dup) continue;
                App a = new App();
                a.pkg = pkg;
                try {
                    ApplicationInfo ai = pm.getApplicationInfo(pkg, 0);
                    a.label = String.valueOf(pm.getApplicationLabel(ai));
                    PackageInfo pi = pm.getPackageInfo(pkg, 0);
                    a.ver = pi.versionName == null ? "" : pi.versionName;
                    a.system = (ai.flags & ApplicationInfo.FLAG_SYSTEM) != 0;
                } catch (Throwable ignored) {
                }
                out.add(a);
            }
        } catch (Throwable ignored) {
        }
        cache = out;
        cacheAt = System.currentTimeMillis();
        return out;
    }

    // ================= 已安装包版本：一次性批量缓存，禁止逐包 IPC =================
    // 以前 known() 每次都 getPackageInfo(pkg, 0) —— 那是跨进程调用。
    // 排序比较器 / 列表绑定 / 角标刷新里一旦走到它，几十次 IPC 就是几百毫秒（日志里 661/687ms 那条）。
    // 现在改成 getInstalledPackages(0) 建 Map，60 秒 TTL，安装/卸载/更新广播立即失效。
    private static final java.util.HashMap<String, String> VERMAP = new java.util.HashMap<>();
    /** 包名 → versionCode，和 VERMAP 同一次 IPC 里一起建（只给日志用，别拿它做业务判断）。 */
    private static final java.util.HashMap<String, Integer> VCMAP = new java.util.HashMap<>();
    private static volatile long verMapAt = 0;
    private static final long VER_TTL_MS = 60_000L;
    private static volatile boolean verReceiverOn = false;

    /** 拿「包名 → 版本名」的快照；缓存过期或为空时重建（一次 IPC 拿全量）。 */
    private static java.util.HashMap<String, String> verMap(Context c) {
        long now = System.currentTimeMillis();
        java.util.HashMap<String, String> m = VERMAP;
        if (!m.isEmpty() && now - verMapAt < VER_TTL_MS) return m;
        synchronized (Detect.class) {
            if (!VERMAP.isEmpty() && System.currentTimeMillis() - verMapAt < VER_TTL_MS) {
                return VERMAP;
            }
            java.util.HashMap<String, String> fresh = new java.util.HashMap<>();
            java.util.HashMap<String, Integer> freshVc = new java.util.HashMap<>();
            try {
                for (PackageInfo pi : c.getPackageManager().getInstalledPackages(0)) {
                    fresh.put(pi.packageName, pi.versionName == null ? "" : pi.versionName);
                    // 顺手把 versionCode 也存下来：同一个 PackageInfo 里现成的，不额外花 IPC
                    freshVc.put(pi.packageName, pi.versionCode);
                }
            } catch (Throwable ignored) {
            }
            if (!fresh.isEmpty()) {
                VERMAP.clear();
                VERMAP.putAll(fresh);
                VCMAP.clear();
                VCMAP.putAll(freshVc);
                verMapAt = System.currentTimeMillis();
                watchPackageChanges(c);
                return VERMAP;
            }
            return VERMAP;   // 拿不到就继续用旧的（空的话 known() 会退回单包查询）
        }
    }

    /**
     * 本机某个包的 versionCode（版本代码）。查不到返回 0。
     *
     * 谁调用：日志埋点（state.install），想记下「本机到底是什么版本代码」时。
     * 线程：任意线程；**只读缓存**，缓存没建好就返回 0，绝不在主线程发起 getInstalledPackages。
     */
    public static synchronized int versionCode(android.content.Context c, String pkg) {
        if (TextUtils.isEmpty(pkg)) return 0;
        try {
            java.util.HashMap<String, Integer> m = VCMAP;
            if (m.isEmpty()) return 0;
            Integer vc = m.get(pkg);
            return vc == null ? 0 : vc;
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 安装 / 卸载 / 更新后让版本缓存立即失效，不用等 TTL。 */
    private static void watchPackageChanges(Context c) {
        if (verReceiverOn) return;
        try {
            android.content.IntentFilter f = new android.content.IntentFilter();
            f.addAction(android.content.Intent.ACTION_PACKAGE_ADDED);
            f.addAction(android.content.Intent.ACTION_PACKAGE_REMOVED);
            f.addAction(android.content.Intent.ACTION_PACKAGE_REPLACED);
            f.addAction(android.content.Intent.ACTION_PACKAGE_CHANGED);
            f.addDataScheme("package");
            c.getApplicationContext().registerReceiver(new android.content.BroadcastReceiver() {
                @Override
                public void onReceive(Context ctx, android.content.Intent intent) {
                    invalidate();
                }
            }, f, Build.VERSION.SDK_INT >= 33
                    ? Context.RECEIVER_NOT_EXPORTED : 0);   // 2.30.419：14+ 不写这个标志会抛 SecurityException
            verReceiverOn = true;
        } catch (Throwable ignored) {
        }
    }

    /** 已知包名（学过 / 绑定过）就直接查，最准。走批量缓存，不再逐包 IPC。 */
    public static synchronized Result known(Context c, String pkg) {
        Result r = new Result();
        if (TextUtils.isEmpty(pkg)) return r;
        r.pkg = pkg;
        String ver = verMap(c).get(pkg);
        if (ver == null) {
            // 缓存里没有：可能是缓存构建失败（异常），退回一次单包查询，避免把「装了」认成「没装」
            if (VERMAP.isEmpty()) {
                try {
                    PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, 0);
                    ver = pi.versionName == null ? "" : pi.versionName;
                } catch (Throwable ignored) {
                }
            }
        }
        if (ver != null) {
            r.ver = ver;
            r.vc = versionCode(c, pkg);   // 本机版本代码（日志对比用；0 = 没查到）
            r.score = 100;
            r.sure = true;
            r.evidence = true;
        }
        return r;
    }

    /**
     * 主入口：先看已知包名，再对全机应用打分。
     * @param remoteTag 作者最新 tag（版本一致会加分，帮助在同名应用里挑对）
     */
    /**
     * of() 的结果缓存。
     *
     * 同一个仓库在一次打开里会被算好几遍（头部一次、每个资产行一次、点开时又一次、网络回来再算一次），
     * 每次都要遍历全机应用 + 拆词匹配。缓存键里带上「应用清单时间戳」（cacheAt），
     * 装/卸应用后清单变了，键就变了，自动失效，不用手工清。
     */
    private static final android.util.LruCache<String, Result> OF_CACHE =
            new android.util.LruCache<String, Result>(192) {
                @Override
                protected int sizeOf(String k, Result v) {
                    return 1;
                }
            };

    private static String ofKey(Repo repo, Follows.Item follow, String remoteTag) {
        if (repo == null || repo.fullName == null) return null;
        return repo.fullName + '|' + (remoteTag == null ? "" : remoteTag)
                + '|' + (follow == null || follow.pkg == null ? "" : follow.pkg)
                + '|' + cacheAt;
    }

    /** 只查缓存，不现算（没有就返回 null）。给列表/资产行这种「宁可先空着也不要卡」的地方用。 */
    public static Result cachedOf(Repo repo, Follows.Item follow, String remoteTag) {
        String k = ofKey(repo, follow, remoteTag);
        return k == null ? null : OF_CACHE.get(k);
    }

    public interface Cb {
        void onResult(Result r);
    }

    private static final java.util.concurrent.ExecutorService DETECT_POOL =
            java.util.concurrent.Executors.newSingleThreadExecutor(new java.util.concurrent.ThreadFactory() {
                @Override
                public Thread newThread(Runnable r) {
                    Thread t = new Thread(r, "detect-async");
                    t.setDaemon(true);
                    return t;
                }
            });
    private static final android.os.Handler DETECT_MAIN =
            new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * 异步版的 of()：缓存命中直接回调（当前线程），没命中就丢到 detect-async 单线程算，算完回主线程。
     *
     * 单线程（不是线程池）是故意的：这个活本来就是 CPU + 遍历应用列表，多开线程只会互相抢，
     * 顺便保证同一时刻只有一个检测在跑，不会因为连点几个仓库把 CPU 打满。
     */
    public static void async(final Context c, final Repo repo, final Follows.Item follow,
                             final String remoteTag, final Cb cb) {
        Result hit = cachedOf(repo, follow, remoteTag);
        if (hit != null) {
            cb.onResult(hit);
            return;
        }
        final Context app = c.getApplicationContext();
        DETECT_POOL.execute(new Runnable() {
            @Override
            public void run() {
                Result r;
                try {
                    r = of(app, repo, follow, remoteTag);
                } catch (Throwable t) {
                    r = new Result();
                }
                final Result fr = r;
                DETECT_MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResult(fr);
                    }
                });
            }
        });
    }

    public static Result of(Context c, Repo repo, Follows.Item follow, String remoteTag) {
        String key = ofKey(repo, follow, remoteTag);
        if (key != null) {
            Result hit = OF_CACHE.get(key);
            if (hit != null) return hit;
        }
        Result r = of0(c, repo, follow, remoteTag);
        if (key != null) OF_CACHE.put(key, r);
        return r;
    }

    /**
     * 按「非字母数字」切词，等价于 split("[^A-Za-z0-9]+")，但不开正则。
     *
     * 为什么自己写：String.split 每次调用都会 Pattern.compile 一次（日志里 271ms 的栈是
     * StoreAdapter.bind → Detect.of → of0 → candidates → pkg.split("[^a-z0-9]+")），
     * 而这个函数在列表每绑一行时都要跑好几遍。手写一遍 O(n) 扫描，零分配正则对象。
     */
    static String[] splitAlnum(String s) {
        if (s == null || s.isEmpty()) return new String[0];
        List<String> out = new ArrayList<>(6);
        int start = -1;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char ch = s.charAt(i);
            boolean alnum = (ch >= 'a' && ch <= 'z') || (ch >= 'A' && ch <= 'Z') || (ch >= '0' && ch <= '9');
            if (alnum) {
                if (start < 0) start = i;
            } else if (start >= 0) {
                out.add(s.substring(start, i));
                start = -1;
            }
        }
        if (start >= 0) out.add(s.substring(start, len));
        return out.toArray(new String[0]);
    }

    /** 按空白切词，等价于 split("\\s+")，同样不开正则。 */
    static String[] splitWs(String s) {
        if (s == null || s.isEmpty()) return new String[0];
        List<String> out = new ArrayList<>(6);
        int start = -1;
        int len = s.length();
        for (int i = 0; i < len; i++) {
            char ch = s.charAt(i);
            boolean space = ch == ' ' || ch == '\t' || ch == '\n' || ch == '\r' || ch == '\u3000';
            if (!space) {
                if (start < 0) start = i;
            } else if (start >= 0) {
                out.add(s.substring(start, i));
                start = -1;
            }
        }
        if (start >= 0) out.add(s.substring(start, len));
        return out.toArray(new String[0]);
    }

    private static Result of0(Context c, Repo repo, Follows.Item follow, String remoteTag) {
        // 清单没扫好就立刻返回空，并在后台扫：以前这里会同步扫一遍全机应用，
        // 列表滚动、切页时正好赶上缓存过期，就是那一下明显的卡顿。
        if (!cached()) {
            warm(c.getApplicationContext(), null);
            return new Result();
        }
        if (follow != null && !TextUtils.isEmpty(follow.pkg)) {
            Result r = known(c, follow.pkg);
            // 绑定过的包名如果已经卸载了，不能就此认定「没装」，要继续往下找
            if (!TextUtils.isEmpty(r.ver)) return r;
        }
        String memo = Follows.memoPkg(c, repo == null ? "" : repo.fullName);
        if (!TextUtils.isEmpty(memo)) {
            String[] parts = memo.split("\\|", -1);
            Result r = known(c, parts.length > 0 ? parts[0] : "");
            if (!TextUtils.isEmpty(r.ver)) return r;
        }
        // 老版本的关注记录可能只有 fullName、没有 name：这时候用 follow.name 补上，
        // 否则 key 为空会直接判定「没装」——这也是过去「明明装了却显示本机未找到」的一个原因
        if (repo != null && TextUtils.isEmpty(repo.name) && follow != null && !TextUtils.isEmpty(follow.name)) {
            Repo r2 = repo;
            repo = Repo.of(r2.fullName, r2.desc);
            repo.name = follow.name;
            if (TextUtils.isEmpty(repo.owner)) repo.owner = follow.owner;
        }
        // ⓪ 自带仓库：包名就是自己。老版本从旧 APK 升上来时索引可能是空的，
        //    所以这条先按包名硬查一次，保证关注/消息里本软件不会显示成「本机未找到」。
        if (repo != null && AppConfig.SELF_REPO.equalsIgnoreCase(repo.fullName)) {
            Result self = known(c, c.getPackageName());
            if (!TextUtils.isEmpty(self.ver)) {
                self.evidence = true;
                self.why = "自带仓库：本机就是它";
                return self;
            }
        }

        // ① 索引优先：本地索引里记了这个仓库的真实包名，就直接按包名查系统安装列表，
        //    装了就比版本，没装就是「可下载」——不再靠名字猜（penguin-store 就是这么做的）
        if (repo != null) {
            try {
                String idx = PkgIndex.pkg(c, repo.fullName);
                if (!TextUtils.isEmpty(idx)) {
                    Result r = known(c, idx);
                    r.evidence = true;
                    r.why = "本地索引：" + idx + (PkgIndex.src(c, repo.fullName).isEmpty()
                            ? "" : "（" + PkgIndex.src(c, repo.fullName) + "）");
                    return r;
                }
            } catch (Throwable ignored) {
            }
        }

        // ② 证据：下载目录里如果有这个仓库的安装包，直接读包名判断（不靠名字猜）
        if (repo != null) {
            try {
                String pk = LocalPacks.pkgOf(c, repo.name, repo.fullName);
                if (!TextUtils.isEmpty(pk)) {
                    Result r = known(c, pk);
                    if (!TextUtils.isEmpty(r.ver)) {
                        r.evidence = true;
                        return r;
                    }
                }
            } catch (Throwable ignored) {
            }
        }
        List<Result> cands = candidates(c, repo, remoteTag, 1);
        return cands.isEmpty() ? new Result() : cands.get(0);
    }

    /**
     * 候选列表（按可信度排）。
     *
     * 【这一版重写】旧实现为了认出「NinebotDebug ↔ 九号调试」，把规则放得过宽：
     * 只要应用名和仓库名互为前缀、或互相包含 4 个字以上、或包名里出现同一个词，就当成同一个应用。
     * 结果搜 "github"，GitHubDaily / github-chinese / GitHub520 全被认成本机的 GitHub 应用；
     * 搜 "九号调试"，三个 iOS 移植工程全被认成本机的九号出行（6.10.14）——明明没装却写「已装」。
     *
     * 现在只认「硬信号」，宁可显示「未安装」也不乱标已装：
     *
     *   应用名  ① 全等
     *           ② 同源：短的一边 ≥4 字，多出来的部分只能由已知词组成
     *              （debug / release / beta / for / android / ios 之外的词一律不算）
     *           ③ 互相包含：双方 ≥6 字、长的一边不超过短的一边 3 倍、且不是「以对方开头」
     *           ④ 编辑距离 ≥0.88 且两边 ≥7 字、长度差 ≤2
     *           ⑤ 关键词：至少两个词且全部命中，或过半且至少两个
     *   包名    ⑥ 包名等于仓库名 / 以 "."+仓库名 结尾
     *           ⑦ 包名某一段 == 仓库名（cn.ninebot.ninebot ↔ Ninebot）
     *           ⑧ 包名某一段 == 仓库名去掉已知后缀后的主干（cn.ninebot.ninebot ↔ NinebotDebug）
     *   版本    只用来加分和挑候选，**不再单独作为「已装」的依据**
     *
     * 另外两条硬规则：
     *   · iOS 工程直接不参与安卓匹配（名字里有独立的 ios / 描述里写着 SwiftUI、Xcode、iOS 移植）——
     *     这类仓库在安卓上根本装不了，写「已装」一定是错的。
     *   · 平台词（github / google / android / telegram …）出现在应用名里时只允许「全等」才算命中。
     */
    public static List<Result> candidates(Context c, Repo repo, String remoteTag, int limit) {
        List<Result> out = new ArrayList<>();
        if (repo == null) return out;
        String key = norm(repo.name);
        if (key.isEmpty()) return out;
        // iOS / Swift 工程：安卓上不存在能装上的包，直接不参与匹配
        if (iosOnly(repo)) return out;

        List<App> apps = apps(c);
        if (apps.isEmpty()) return out;

        String base = norm(stripSuffix(stripSuffix(repo.name)));
        String owner = norm(repo.owner);
        String rem = Ver.of(remoteTag);

        // 关键词取「原名 + 去后缀后的主干」两边的词：NinebotDebug → ninebot、debug 都算，
        // 这样包名 cn.ninebot.debug 里两段都能对上，而 cn.ninebot.ninebot 只有一段
        List<String> tk = new ArrayList<>();
        for (String t : tokens(repo.name)) if (!tk.contains(t)) tk.add(t);
        for (String t : tokens(stripSuffix(stripSuffix(repo.name)))) if (!tk.contains(t)) tk.add(t);
        String[] tokens = tk.toArray(new String[0]);

        for (App a : apps) {
            if (a == null) continue;
            String label = norm(a.label);
            String pkg = a.pkg == null ? "" : a.pkg.toLowerCase(Locale.US);
            String normPkg = norm(pkg);
            int score = 0;
            String why = "";
            boolean strong = false;
            boolean labelPlatform = !label.isEmpty() && PLATFORM.contains(label);

            // ---------- ① 应用名 ----------
            if (!label.isEmpty()) {
                if (label.equals(key)) {
                    score = 100;
                    why = "应用名与仓库名完全一致";
                    strong = true;
                } else if (!labelPlatform && sameOrigin(label, key)) {
                    score = 94;
                    why = "应用名与仓库名同源（只多一个后缀）";
                    strong = true;
                } else if (!labelPlatform && label.length() >= 6 && key.length() >= 6
                        && key.contains(label) && !key.startsWith(label)
                        && label.length() * 3 >= key.length()) {
                    // 仓库名里带着应用名（GitHubApp ↔ GitHub 这种以对方开头的不算）
                    score = 84;
                    why = "仓库名包含应用名";
                    strong = true;
                } else if (!labelPlatform && label.length() >= 6 && key.length() >= 6
                        && label.contains(key) && !label.startsWith(key)
                        && key.length() * 3 >= label.length()) {
                    score = 82;
                    why = "应用名包含仓库名";
                    strong = true;
                } else if (!labelPlatform && Math.min(label.length(), key.length()) >= 7
                        && Math.abs(label.length() - key.length()) <= 2 && sim(label, key) >= 0.88) {
                    score = 78;
                    why = "应用名与仓库名高度相似";
                    strong = true;
                } else if (tokens.length >= 2) {
                    // 关键词必须够多：只有一个词重合（ninebot / github / tool）说明不了什么
                    int hit = 0;
                    for (String t : tokens) {
                        if (t.length() >= 4 && !PLATFORM.contains(t) && label.contains(t)) hit++;
                    }
                    if (hit == tokens.length) {
                        score = 76;
                        why = "应用名命中全部关键词 " + hit + "/" + tokens.length;
                        strong = true;
                    } else if (hit >= 2 && hit * 2 >= tokens.length) {
                        score = 64;
                        why = "应用名命中过半关键词 " + hit + "/" + tokens.length;
                        strong = true;
                    } else if (hit == 1) {
                        // 只算参考分，不足以认定（正是这里以前把 iOS 移植工程全认成九号出行）
                        score = 46;
                        why = "应用名只命中 1 个关键词";
                    }
                }
            }

            // ---------- ② 包名（比名字更硬，按段比，不做「包含」） ----------
            if (!pkg.isEmpty()) {
                String[] segs = splitAlnum(pkg);
                int sc = 0;
                String w = "";
                if (normPkg.equals(key) || (key.length() >= 4 && pkg.endsWith("." + key))) {
                    sc = 96;
                    w = "包名与仓库名一致";
                } else if (hasSeg(segs, key, 4)) {
                    sc = 90;
                    w = "包名某一段就是仓库名";
                } else if (!base.isEmpty() && !base.equals(key) && hasSeg(segs, base, 4)
                        && hasOtherToken(segs, tokens, base)) {
                    // cn.ninebot.debug ↔ NinebotDebug：主干 ninebot 落在包名段上，且 debug 也在
                    sc = 86;
                    w = "包名含仓库名主干 + 其余词";
                }
                if (sc > score) {
                    score = sc;
                    why = w;
                    strong = true;
                }
            }

            if (!strong) continue;

            // ---------- ③ 只加分，不改变「算不算数」 ----------
            boolean versionSame = false;
            if (!TextUtils.isEmpty(rem) && !TextUtils.isEmpty(a.ver)) {
                int cmp = Ver.cmp(rem, a.ver);
                if (cmp == 0) {
                    score += 18;
                    versionSame = true;
                    why += " · 版本一致";
                } else if (sameMinor(rem, a.ver)) {
                    score += 8;
                    why += " · 主次版本一致";
                }
            }
            if (!TextUtils.isEmpty(a.ver)) score += 2;
            if (!owner.isEmpty() && owner.length() >= 4 && normPkg.contains(owner)
                    && !PLATFORM.contains(owner)) {
                score += 6;
                why += " · 包名含作者名";
            }
            if (a.system) score -= 40;

            if (score < 60) continue;
            Result r = new Result();
            r.pkg = a.pkg;
            r.ver = a.ver;
            r.label = a.label;
            r.score = score;
            r.sure = score >= 90;
            r.why = why;
            out.add(r);
        }

        java.util.Collections.sort(out, new java.util.Comparator<Result>() {
            @Override
            public int compare(Result x, Result y) {
                return y.score - x.score;
            }
        });
        List<Result> dedup = new ArrayList<>();
        for (Result r : out) {
            boolean dup = false;
            for (Result k : dedup) {
                if (k.pkg.equalsIgnoreCase(r.pkg)) {
                    dup = true;
                    break;
                }
            }
            if (!dup) dedup.add(r);
        }
        if (dedup.size() > limit) return new ArrayList<>(dedup.subList(0, limit));
        return dedup;
    }

    /** 仓库名去掉主干后剩下的词（debug / release…）有没有落在包名的某一段上。 */
    private static boolean hasOtherToken(String[] segs, String[] tokens, String base) {
        if (tokens == null) return false;
        for (String t : tokens) {
            if (t == null || t.equals(base) || t.length() < 4) continue;
            if (hasSeg(segs, t, 4)) return true;
        }
        return false;
    }

    /** 包名分段里有没有一段正好等于 word。 */
    private static boolean hasSeg(String[] segs, String word, int minLen) {
        if (segs == null || word == null || word.length() < minLen) return false;
        for (String sg : segs) {
            if (sg != null && sg.equals(word)) return true;
        }
        return false;
    }

    /**
     * 名字「同源」：短的一边至少 4 字，长的一边只是多出若干已知词
     * （Ninebot ↔ NinebotDebug 是；Ninebot ↔ NinebotAllInOne、github ↔ githubdaily 不是）。
     */
    private static boolean sameOrigin(String a, String b) {
        String shorter = a.length() <= b.length() ? a : b;
        String longer = a.length() <= b.length() ? b : a;
        if (shorter.length() < 4) return false;
        if (!longer.startsWith(shorter)) return false;
        return onlyKnownWords(longer.substring(shorter.length()));
    }

    /** 把 remainder 按已知词切完；切不干净说明它是另一个项目的名字。 */
    private static boolean onlyKnownWords(String rest) {
        if (rest == null || rest.isEmpty()) return true;
        String s = rest;
        int guard = 0;
        while (!s.isEmpty()) {
            if (++guard > 8) return false;
            boolean hit = false;
            for (String w : ORIGIN_WORDS) {
                if (s.startsWith(w)) {
                    s = s.substring(w.length());
                    hit = true;
                    break;
                }
            }
            if (!hit) return false;
        }
        return true;
    }

    /** 允许出现在名字尾部/中部、但不代表「另一个应用」的词。 */
    private static final String[] ORIGIN_WORDS = {
            "debug", "release", "beta", "alpha", "nightly", "canary", "test", "testing",
            "opensource", "open", "source", "oss", "fork", "mirror", "official", "unofficial",
            "android", "ios", "apk", "app", "apps", "client", "mod", "pro", "plus", "lite",
            "free", "full", "stable", "preview", "dev", "for", "of", "the", "and", "en", "zh",
            "cn", "global", "new", "old", "v2", "v3", "x", "hd"
    };

    /** 这个仓库是不是 iOS / Swift 工程：安卓上装不了，不能判「已装」。 */
    private static boolean iosOnly(Repo r) {
        try {
            String name = r.name == null ? "" : r.name;
            // 名字里出现独立的 ios（NinebotDebug-iOS / Foo_iOS / Bar-iOS-App）
            String[] parts = splitAlnum(name);
            for (String p : parts) {
                if (p.equalsIgnoreCase("ios")) return true;
            }
            String d = r.desc == null ? "" : r.desc.toLowerCase(Locale.US);
            if (d.contains("swiftui") || d.contains("xcode") || d.contains("ios 移植")
                    || d.contains("ios移植") || d.contains(" for ios") || d.contains("ios app")) {
                return true;
            }
        } catch (Throwable ignored) {
        }
        return false;
    }

    /** NinebotDebug → Ninebot；Shizuku-Release → Shizuku。这类后缀不代表应用本体。 */
    private static String stripSuffix(String name) {
        if (name == null) return "";
        return SUFFIX_P.matcher(name).replaceAll("");
    }

    /** 归一化后的相似度（编辑距离），0~1；短词不做模糊，避免瞎认。 */
    private static double sim(String a, String b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        int n = a.length(), m = b.length();
        if (Math.min(n, m) < 4) return 0;
        int[] prev = new int[m + 1];
        int[] cur = new int[m + 1];
        for (int j = 0; j <= m; j++) prev[j] = j;
        for (int i = 1; i <= n; i++) {
            cur[0] = i;
            char ca = a.charAt(i - 1);
            for (int j = 1; j <= m; j++) {
                int cost = ca == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(cur[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        int d = prev[m];
        return 1.0 - ((double) d / (double) Math.max(n, m));
    }

    /** 版本 1.2.x 与 1.2.y 视为同一小版本线。 */
    private static boolean sameMinor(String a, String b) {
        String[] x = Ver.of(a).split("\\.");
        String[] y = Ver.of(b).split("\\.");
        if (x.length < 2 || y.length < 2) return false;
        return x[0].equals(y[0]) && x[1].equals(y[1]);
    }

    /** CamelCase / 连字符拆词：CarWithin → car, within；Shizuku-Sample → shizuku, sample。 */
    private static String[] tokens(String name) {
        if (name == null) return new String[0];
        String s = SEP_P.matcher(CAMEL_P.matcher(name).replaceAll("$1 $2")).replaceAll(" ");
        List<String> out = new ArrayList<>();
        for (String w : splitWs(s)) {
            String t = norm(w);
            // 4 字起：GitHub 会被驼峰拆成 git/hub，3 字片段互相"命中"就会把 github* 全部认成 GitHub
            if (t.length() >= 4 && !NOISE.contains(t) && !PLATFORM.contains(t)) out.add(t);
        }
        return out.toArray(new String[0]);
    }

    /** 平台/大众名：这些名字本身不指向具体某个应用，不能拿来做「名字像」的依据。 */
    private static final java.util.HashSet<String> PLATFORM = new java.util.HashSet<>(java.util.Arrays.asList(
            "github", "gitlab", "gitee", "google", "android", "telegram", "chrome", "edge",
            "firefox", "wechat", "alipay", "bilibili", "youtube", "twitter", "facebook",
            "instagram", "tiktok", "douyin", "qq", "app", "apps", "tool", "tools", "client",
            "store", "market", "browser", "player", "manager", "helper", "module", "proxy"));

    /** 仓库名允许比应用名多出的「后缀」：NinebotDebug 之于 Ninebot 才算同一个。 */
    private static final java.util.HashSet<String> OK_SUFFIX = new java.util.HashSet<>(java.util.Arrays.asList(
            "debug", "release", "beta", "alpha", "nightly", "canary", "test", "testing",
            "opensource", "oss", "fork", "mod", "plus", "pro", "lite", "android", "app",
            "client", "official", "mirror", "preview", "dev", "stable", "full", "free"));

    /**
     * 互为前缀只有在「短的那个够长、长的只多出一个已知后缀」时才算同一个应用。
     * 否则 GitHubDaily / github-chinese 全都会被认成 GitHub（这正是搜索页全显示「已装 v1.2891」的原因）。
     */
    private static boolean prefixOk(String a, String b) {
        String shorter = a.length() <= b.length() ? a : b;
        String longer = a.length() <= b.length() ? b : a;
        if (shorter.length() < 5) return false;
        if (!longer.startsWith(shorter)) return false;
        String rest = longer.substring(shorter.length());
        if (rest.isEmpty()) return true;
        return OK_SUFFIX.contains(rest);
    }

    /** 只命中一个这类词时不足以认定，必须再配合别的信号。 */
    private static final java.util.HashSet<String> TOO_GENERIC = new java.util.HashSet<>(java.util.Arrays.asList(
            "tool", "tools", "demo", "test", "tests", "sample", "manager", "client", "store",
            "player", "center", "centre", "service", "helper", "module", "update", "setup",
            "install", "installer", "download", "downloader", "browser", "editor", "reader"));

    private static final java.util.HashSet<String> NOISE = new java.util.HashSet<>(java.util.Arrays.asList(
            "app", "apps", "android", "client", "official", "the", "for", "and", "pro", "plus",
            "lite", "free", "github", "release", "apk"));

    private static boolean tokensAll(String target, String[] tokens) {
        if (target == null || target.isEmpty() || tokens == null || tokens.length == 0) return false;
        for (String t : tokens) {
            if (!target.contains(t)) return false;
        }
        return true;
    }

    /** 后台预热：先把整机应用清单读好，避免在 UI 线程里扫包导致卡顿/列表空。 */
    public static void warm(final Context c, final Runnable done) {
        if (cached()) {
            if (done != null) done.run();
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                apps(c);
                if (done != null) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
                }
            }
        }, "apps-warm").start();
    }

    /** 诊断用：本机看到多少个应用、其中第三方多少个。 */
    public static int[] counts(Context c) {
        List<App> all = apps(c);
        int third = 0;
        for (App a : all) if (!a.system) third++;
        return new int[]{all.size(), third};
    }

    /** norm 的结果缓存：同一个应用名/包名会被反复归一化（每个仓库都要跟全机应用比一遍）。 */
    private static final android.util.LruCache<String, String> NORMCACHE =
            new android.util.LruCache<String, String>(1024) {
                @Override
                protected int sizeOf(String k, String v) {
                    return Math.max(1, k.length() / 8 + 1);
                }
            };

    /**
     * 归一化：小写 + 只留字母数字汉字。
     *
     * 以前是 `toLowerCase(...).replaceAll("[^a-z0-9\u4e00-\u9fa5]", "")`，
     * String.replaceAll 每次都会重新 Pattern.compile —— 检测时对「全机应用 × 每个仓库」
     * 都要走一遍，主线程直接被打出 600~750ms 的卡顿（日志里有 3 次 frame.stall 都是它）。
     * 现在改成手写字符过滤（零正则）+ 结果缓存。
     */
    static String norm(String s) {
        if (s == null || s.isEmpty()) return "";
        String hit = NORMCACHE.get(s);
        if (hit != null) return hit;
        String low = s.toLowerCase(Locale.US);
        StringBuilder sb = new StringBuilder(low.length());
        for (int i = 0; i < low.length(); i++) {
            char c = low.charAt(i);
            if ((c >= 'a' && c <= 'z') || (c >= '0' && c <= '9')
                    || (c >= 0x4e00 && c <= 0x9fa5)) {
                sb.append(c);
            }
        }
        String out = sb.toString();
        if (s.length() <= 96) NORMCACHE.put(s, out);
        return out;
    }

    private static final java.util.regex.Pattern SUFFIX_P = java.util.regex.Pattern.compile(
            "(?i)[-_ ]?(debug|release|beta|alpha|nightly|canary|test|testing|"
                    + "opensource|open-source|oss|fork|mod|plus|pro|android|apk)$");
    private static final java.util.regex.Pattern CAMEL_P =
            java.util.regex.Pattern.compile("([a-z0-9])([A-Z])");
    private static final java.util.regex.Pattern SEP_P =
            java.util.regex.Pattern.compile("[_\\-./]+");
}
