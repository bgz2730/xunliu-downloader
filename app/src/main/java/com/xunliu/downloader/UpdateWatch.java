package com.xunliu.downloader;

import android.content.Context;
import android.text.TextUtils;

import java.util.List;

/**
 * 关注资源的版本看守（自动检查）：
 * ① 挨个读关注仓库的最新 Release（tag + 更新说明正文）；
 * ② 查本机装的同包名应用版本（普通权限全机扫描，root 时更全）；
 * ③ 判断两件事：
 *    · 本机装的是旧版 → 记一条「可更新」（kind=OLD，带更新内容摘要）
 *    · 比「你关注的那一版」更新 → 记一条「发布了新版本」（kind=NEW）
 * 一轮还会顺带跑作者动态（AuthorFeed），所以「关注 + 消息」是活的。
 * 频率自适应：登录后 60 秒一轮（5000 次/小时额度），没登录 5 分钟一轮（匿名 60 次/小时）。
 */
public final class UpdateWatch {

    public interface Done {
        void onDone(int updates, String error);
    }

    private static final String PREF = "xunliu_watch";
    private static final long BLOCK_MS = 20 * 60 * 1000L;

    /** 装完软件 / 手动刷新后要求「下一次一定要真查」。 */
    private static volatile boolean force = false;
    private static volatile boolean running = false;
    /** 本轮抓到的新发布，跑完汇总成一条「机器人播报」。 */
    private static final java.util.List<String> BOT = new java.util.ArrayList<>();

    private UpdateWatch() {
    }

    public static void forceNext() {
        force = true;
    }

    public static boolean isRunning() {
        return running;
    }

    /**
     * 自动检查的真实节奏（页面副标题显示的就是这个值，必须一致）。
     *
     * 【2.19.0 修正】旧实现返回 `3000 × ceil(关注数/4)`，关注 9~12 个时会算出 9 秒，
     * 页面上就出现「每 9 秒自动检查」这种离谱文案 —— 单位没错，是间隔算错了：
     * 那个 3 秒原本是「本地自检节奏」，不该当成「作者新版检查」的间隔。
     * 现在固定 6 小时一轮（自动检查开着时），关掉就是 0 → 页面显示「仅手动检查」。
     */
    public static long intervalMs(Context c) {
        if (c == null) return 0L;
        try {
            if (!Prefs.autoCheck(c)) return 0L;        // 关了自动检查：只有手动 / 主动刷新才会查
        } catch (Throwable ignored) {
            return 0L;
        }
        return 6L * 60L * 60L * 1000L;                 // 每 6 小时
    }

    public static long lastCheck(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getLong("last", 0);
    }

    private static void stamp(Context c) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putLong("last", System.currentTimeMillis()).apply();
    }

    private static long blockedUntil(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getLong("blocked", 0);
    }

    /** 被 GitHub 限流后先歇一会儿，别一直踹接口。 */
    public static void block(Context c, String why) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putLong("blocked", System.currentTimeMillis() + BLOCK_MS).apply();
        Msgs.addSystem(c, "检查太频繁，已自动减速", (why == null ? "GitHub 接口限流" : why)
                + "。20 分钟后自动恢复；登录 GitHub 后额度从 60 次/小时提到 5000 次/小时。");
    }

    private static boolean blocked(Context c) {
        return System.currentTimeMillis() < blockedUntil(c);
    }

    /** 到点了没？自检用，不改状态。 */
    public static boolean due(Context c) {
        if (blocked(c) || !Prefs.autoCheck(c)) return false;
        long gap = force ? 0 : intervalMs(c);
        if (gap <= 0 && !force) return false;          // 仅手动：不等自动
        return System.currentTimeMillis() - lastCheck(c) >= gap;
    }

    /** 自动检查：没到点就跳过，静默。 */
    public static void auto(Context c, final Done done) {
        boolean f = force;
        force = false;
        long gap = intervalMs(c);
        if (!f && (gap <= 0 || blocked(c)
                || System.currentTimeMillis() - lastCheck(c) < gap)) {
            if (done != null) done.onDone(0, null);
            return;
        }
        check(c, done);
    }

    /** 一轮完整的「关注 + 消息」刷新：版本检查 → 作者动态。 */
    public static void round(final Context ctx, final Done done) {
        final Context app = ctx.getApplicationContext();
        check(app, new Done() {
            @Override
            public void onDone(final int updates, final String error) {
                AuthorFeed.check(app, new AuthorFeed.Done() {
                    @Override
                    public void onDone(int added, String e) {
                        if (done != null) done.onDone(updates + added, error != null ? error : e);
                    }
                });
            }
        });
    }

    private static final android.os.Handler MAIN =
            new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * 一轮检查。
     *
     * Follows.learn 会给下载目录里每个 APK 调 getPackageArchiveInfo —— 那里面要起 PackageParser2、
     * 再 binder 调 PermissionManager.getSplitPermissions（2.20.5 日志里 onResume 上 337ms 就是它）。
     * 这段以前直接跑在主线程，回到首页就卡一下。现在整个 learn 交给单线程后台，解析结果带缓存，
     * 学完再回主线程继续走网络检查。
     */
    public static void check(final Context ctx, final Done done) {
        final Context app = ctx.getApplicationContext();
        if (running) {
            if (done != null) done.onDone(0, null);
            return;
        }
        running = true;              // 先占位：learn 在后台跑，期间重复调用直接忽略
        BOT.clear();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Follows.learn(app);
                } catch (Throwable ignored) {
                }
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        afterLearn(app, done);
                    }
                });
            }
        }, "follow-learn").start();
    }

    private static void afterLearn(final Context app, final Done done) {
        final List<Follows.Item> list = Follows.all(app);
        stamp(app);
        if (list.isEmpty()) {
            running = false;
            if (done != null) done.onDone(0, null);
            return;
        }
        // 每次检查前刷新一次已安装应用表，否则刚装完的版本号还是旧的
        Detect.invalidate();
        walk(app, list, 0, 0, 0, null, done);
    }

    /**
     * 关注类型过滤：关注 APK 的作者发了纯 IPA 版，不提醒也不计数；
     * 只有「全部」才什么都收。类型没选（空）按全部算。
     */
    private static boolean matchesKind(String kind, Release rel) {
        if (kind == null || kind.isEmpty() || "全部".equals(kind)) return true;
        boolean wantApk = "APK".equalsIgnoreCase(kind);
        boolean wantIpa = "IPA".equalsIgnoreCase(kind);
        if (!wantApk && !wantIpa) return true;
        boolean hasApk = false, hasIpa = false;
        for (Asset a : rel.assets) {
            String k = a.kind();
            if ("APK".equals(k)) hasApk = true;
            else if ("IPA".equals(k)) hasIpa = true;
        }
        // APK 装机包也可能作者用 .apk 以外的名字，这里只看扩展名已经足够
        return wantApk ? hasApk : hasIpa;
    }

    private static void walk(final Context c, final List<Follows.Item> list, final int i,
                             final int updates, final int outdated,
                             final String lastError, final Done done) {
        if (i >= list.size()) {
            running = false;
            if (!BOT.isEmpty()) {
                Msgs.addBot(c, "机器人播报 · " + Pub.now(),
                        "关注的作者有 " + BOT.size() + " 个新发布", BOT);
                // 除了消息列表，也弹一条系统通知，锁屏上直接能看到关注作者发了什么
                Notify.bot(c, BOT);
                BOT.clear();
            }
            if (updates > 0) Notify.followUpdate(c, updates, outdated);
            if (done != null) done.onDone(updates, lastError);
            return;
        }
        final Follows.Item it = list.get(i);
        final String kind = it.kind == null ? "" : it.kind;
        final boolean typed = "APK".equalsIgnoreCase(kind) || "IPA".equalsIgnoreCase(kind);
        if (typed) {
            // 关注了具体类型：要把整页版本扫一遍，只挑这个类型的最新一版来比，
            // 否则作者只发 IPA 时会被误判成「APK 可以更新」
            GithubClient.releases(it.repo(), new GithubClient.Callback<java.util.List<Release>>() {
                @Override
                public void onResult(java.util.List<Release> rels, String error) {
                    Release pick = null;
                    if (rels != null) {
                        for (Release r : rels) {
                            if (r != null && !TextUtils.isEmpty(r.tag) && matchesKind(kind, r)) {
                                pick = r;
                                break;
                            }
                        }
                    }
                    handle(c, it, pick, pick == null ? "该作者暂时没有发布 " + kind + " 版本" : error,
                            updates, outdated, done, list, i);
                }
            });
            return;
        }
        GithubClient.release(it.repo(), new GithubClient.Callback<Release>() {
            @Override
            public void onResult(Release rel, String error) {
                handle(c, it, rel, error, updates, outdated, done, list, i);
            }
        });
    }

    private static void handle(final Context c, final Follows.Item it, final Release rel,
                               final String error, final int updates, final int outdated,
                               final Done done, final List<Follows.Item> list, final int i) {
                int up = updates;
                int old = outdated;
                String err = error;
                try {
                    if (rel != null && !TextUtils.isEmpty(rel.tag)
                            && matchesKind(it.kind, rel)) {
                        String tag = rel.tag;
                        String ver = Ver.of(tag);
                        String followed = TextUtils.isEmpty(it.tag) ? "" : Ver.of(it.tag);
                        // 更新内容介绍：从 Release 正文里抽一段纯文本
                        String note = Notes.summarize(rel.body, 200);
                        Detect.Result det = Detect.of(c, it.repo(), it, tag);
                        // 只有「有据可查」的匹配才算本机版本，名字有点像的不参与更新提醒
                        String installed = (det.exists() && det.sure && det.ver != null) ? det.ver : "";
                        Follows.markLatest(c, it.full, tag);

                        boolean newerThanFollowed = followed.isEmpty() || Ver.cmp(ver, followed) > 0;
                        boolean localOutdated = !installed.isEmpty()
                                && Ver.cmp(ver, installed) > 0
                                && (followed.isEmpty() || Ver.cmp(ver, followed) >= 0);

                        String pub = Pub.time(rel.date);
                        if (localOutdated) {
                            // 本机装的是旧版 → 一条明确的「可以更新」，附更新内容
                            if (Msgs.addInstalledOutdated(c, it, ver, tag, installed, note, pub)) {
                                up++;
                                old++;
                                BOT.add("@" + Msgs.ownerOf(it) + " " + pub + " 发布了 "
                                        + it.name + " " + Ver.pretty(tag) + "（本机可更新）");
                            }
                        } else if (newerThanFollowed) {
                            if (Msgs.addUpdate(c, it, ver, tag, installed, note, pub)) {
                                up++;
                                BOT.add("@" + Msgs.ownerOf(it) + " " + pub + " 发布了 "
                                        + it.name + " " + Ver.pretty(tag));
                            }
                        }
                    } else if (error != null && !error.isEmpty()) {
                        err = error;
                    }
                } catch (Throwable e) {
                    err = "检查失败：" + e.getMessage();
                }
                if (Gh.limited(error)) {
                    running = false;
                    block(c, error);
                    if (done != null) done.onDone(up, error);
                    return;
                }
                walk(c, list, i + 1, up, old, err, done);
    }
}
