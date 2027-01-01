package com.xunliu.downloader;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.HandlerThread;

import java.io.File;
import java.util.List;

/**
 * 下载通知：通知中心常驻进度条；小米/红米 HyperOS 的「灵动岛」用焦点通知 extras 尽力适配。
 *
 * 关于「状态栏进度条一卡一卡」：以前进度刷新在主线程里干，每 600ms 走一次
 * build() + notify()（还带 3 次 createNotificationChannel 的 binder 调用），
 * 主线程一忙进度条就掉帧、百分比还会来回跳。现在改成：
 *  · 通知的组装与投递全部在独立后台线程串行执行（主线程只做一次很轻的取值）；
 *  · 通知渠道只在第一次建一遍；
 *  · 刷新节奏固定 1 秒一次，进度只增不减（不会 63% → 41% 地往回蹦）；
 *  · 内容没变化就不 notify，避免系统反复重播进度动画。
 */
public final class Notify {

    private static final String CH_PROGRESS = "xunliu_dl_progress";
    private static final String CH_DONE = "xunliu_dl_done";
    private static final String CH_FOLLOW = "xunliu_follow";
    private static final int ID_PROGRESS = 4101;

    /** 进度条精度：用 0..1000 而不是 0..100，少一点「一格一格跳」的颗粒感。 */
    private static final int PROGRESS_MAX = 1000;

    private static long lastPaint = 0;
    private static volatile boolean channelsReady = false;

    /** 独立的后台投递线程：所有 NotificationManager 调用都在这里排队，主线程永不阻塞。 */
    private static Handler bg;
    private static boolean shown = false;
    private static int shownPct = -1;
    private static String shownTitle = "";
    private static String shownText = "";
    private static String shownSub = "";

    private Notify() {
    }

    private static synchronized Handler bg() {
        if (bg == null) {
            HandlerThread t = new HandlerThread("xunliu-notify");
            t.start();
            bg = new Handler(t.getLooper());
        }
        return bg;
    }

    private static NotificationManager nm(Context c) {
        return (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
    }

    private static boolean allowed(Context c) {
        if (Build.VERSION.SDK_INT >= 33) {
            return c.checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    == PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private static void ensureChannels(Context c) {
        if (channelsReady || Build.VERSION.SDK_INT < 26) return;
        NotificationManager m = nm(c);
        if (m == null) return;
        NotificationChannel p = new NotificationChannel(CH_PROGRESS, "下载进度",
                NotificationManager.IMPORTANCE_LOW);
        p.setDescription("正在下载的进度（会显示在通知栏，部分机型显示在灵动岛/胶囊）");
        p.setShowBadge(false);
        p.enableVibration(false);
        p.setSound(null, null);
        m.createNotificationChannel(p);

        NotificationChannel d = new NotificationChannel(CH_DONE, "下载完成",
                NotificationManager.IMPORTANCE_DEFAULT);
        d.setDescription("下载完成后提醒");
        m.createNotificationChannel(d);

        NotificationChannel f = new NotificationChannel(CH_FOLLOW, "关注更新",
                NotificationManager.IMPORTANCE_DEFAULT);
        f.setDescription("关注的资源发布新版本时提醒");
        m.createNotificationChannel(f);
        channelsReady = true;
    }

    private static PendingIntent openApp(Context c) {
        Intent i = new Intent(c, DownloadsActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = Build.VERSION.SDK_INT >= 23
                ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                : PendingIntent.FLAG_UPDATE_CURRENT;
        return PendingIntent.getActivity(c, 0, i, flags);
    }

    /**
     * 进度条通知：多个任务合并成一条，显示总进度 + 当前文件。
     * 本方法只在主线程做很轻的取值，真正画通知交给后台线程。
     */
    public static void progress(Context c, List<Task> tasks) {
        if (!allowed(c)) return;
        final long now = System.currentTimeMillis();

        int running = 0;
        int doneCount = 0;
        long totalSize = 0;
        long totalDone = 0;
        long speed = 0;
        String current = "";
        for (Task t : tasks) {
            if (t.status == Task.RUNNING) {
                running++;
                if (current.isEmpty()) current = t.name;
            }
            if (t.status == Task.DONE) doneCount++;
            if (t.size > 0) totalSize += t.size;
            // 完成的任务直接按「满」计：真实 done 常因为服务端长度差异、最后一包未计入
            // 而比 size 小零点几个百分点，合并后总进度就会卡在 97%/98% 下不来
            totalDone += (t.status == Task.DONE && t.size > 0)
                    ? t.size : Math.max(0, t.done);
            speed += t.speed;
        }

        // 「收尾」这一下绝不能被节流吃掉：以前正是它被 700ms 节流挡掉，
        // 于是任务下完了、进度条却永远停在 98% 不动。
        if (running > 0 && now - lastPaint < 700) return;
        lastPaint = now;

        final Context app = c.getApplicationContext();
        final int fRunning = running;
        final long fTotalSize = totalSize;
        final long fTotalDone = totalDone;
        final long fSpeed = speed;
        final String fCurrent = current;

        bg().post(new Runnable() {
            @Override
            public void run() {
                try {
                    paint(app, fRunning, fTotalSize, fTotalDone, fSpeed, fCurrent);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 真正画通知：只在后台线程执行。 */
    private static void paint(Context c, int running, long totalSize, long totalDone,
                              long speed, String current) {
        NotificationManager m = nm(c);
        if (m == null) return;
        if (running == 0) {
            if (shown) {
                m.cancel(ID_PROGRESS);
                shown = false;
            }
            shownPct = -1;
            shownTitle = "";
            shownText = "";
            shownSub = "";
            return;
        }
        ensureChannels(c);

        int pct = totalSize > 0
                ? (int) Math.min(PROGRESS_MAX, totalDone * PROGRESS_MAX / totalSize)
                : 0;
        // 进度只增不减：多任务叠加时总量会变大，百分比往回退看起来就像卡了一下
        if (shownPct >= 0 && pct < shownPct && totalSize > 0) pct = shownPct;
        if (pct < 0) pct = 0;

        String title = "正在下载 " + running + " 项 · " + (pct / 10) + "%";
        String text = current == null ? "" : current;
        String sub = Fmt.size(totalDone) + (totalSize > 0 ? " / " + Fmt.size(totalSize) : "")
                + (speed > 0 ? " · " + Fmt.size(speed) + "/s" : "");

        if (shown && pct == shownPct && title.equals(shownTitle) && text.equals(shownText)) {
            return;                              // 一模一样就不重发，省掉一次系统进度动画
        }
        shownPct = pct;
        shownTitle = title;
        shownText = text;
        shownSub = sub;

        Notification.Builder b = Build.VERSION.SDK_INT >= 26
                ? new Notification.Builder(c, CH_PROGRESS) : new Notification.Builder(c);
        b.setSmallIcon(android.R.drawable.stat_sys_download)
                .setContentTitle(title)
                .setContentText(text)
                .setSubText(sub)
                .setContentIntent(openApp(c))
                .setOngoing(true)
                .setOnlyAlertOnce(true)
                .setShowWhen(false)
                .setCategory(Notification.CATEGORY_PROGRESS)
                .setProgress(PROGRESS_MAX, pct, totalSize <= 0);
        if (Build.VERSION.SDK_INT >= 21) {
            b.setVisibility(Notification.VISIBILITY_PUBLIC);
        }

        Notification n = b.build();
        // 小米 / 红米 HyperOS：焦点通知（灵动岛/胶囊）参数，能识别就显示在顶部
        try {
            Bundle focus = new Bundle();
            String json = "{\"param_v2\":{\"type\":1,\"title\":\"" + esc(title)
                    + "\",\"content\":\"" + esc(text) + "\",\"colorTitle\":\"#FF14161F\""
                    + ",\"colorContent\":\"#FF474C5E\",\"progress\":" + (pct / 10)
                    + ",\"isShowProgress\":true,\"showProgress\":true}}";
            focus.putString("miui.focus.param", json);
            n.extras.putBundle("miui.focus.param", focus);
        } catch (Throwable ignored) {
        }

        m.notify(ID_PROGRESS, n);
        shown = true;
    }

    /** 单个任务完成：撤掉进度条（没别的任务时），弹一条「已完成」通知。 */
    public static void fail(final Context c, final Task t) {
        if (t == null || !allowed(c)) return;
        final Context app = c.getApplicationContext();
        bg().post(new Runnable() {
            @Override
            public void run() {
                try {
                    ensureChannels(app);
                    Notification.Builder b = Build.VERSION.SDK_INT >= 26
                            ? new Notification.Builder(app, CH_DONE) : new Notification.Builder(app);
                    b.setSmallIcon(android.R.drawable.stat_sys_warning)
                            .setContentTitle("下载失败 · " + t.name)
                            .setContentText(t.error == null || t.error.isEmpty()
                                    ? "文件校验未通过，已删除" : t.error)
                            .setStyle(new Notification.BigTextStyle().bigText(
                                    t.name + "\n" + t.error))
                            .setAutoCancel(true)
                            .setContentIntent(openApp(app));
                    NotificationManager m = nm(app);
                    if (m != null) {
                        m.notify((int) (System.currentTimeMillis() % 100000) + 6000, b.build());
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    public static void done(final Context c, final Task t, final String publicPath) {
        if (Prefs.vibrateDone(c)) {
            try {
                android.os.Vibrator v = (android.os.Vibrator)
                        c.getSystemService(Context.VIBRATOR_SERVICE);
                if (v != null) v.vibrate(40);
            } catch (Throwable ignored) {
            }
        }
        if (!allowed(c)) return;
        final Context app = c.getApplicationContext();
        bg().post(new Runnable() {
            @Override
            public void run() {
                try {
                    ensureChannels(app);
                    String where = publicPath == null || publicPath.isEmpty()
                            ? new File(t.path).getAbsolutePath() : publicPath;
                    Notification.Builder b = Build.VERSION.SDK_INT >= 26
                            ? new Notification.Builder(app, CH_DONE) : new Notification.Builder(app);
                    File f = new File(t.path);
                    boolean apk = Installer.isApk(f);
                    // 点通知直接进系统安装器（没有安装权限就进授权页），
                    // 不再「回到一个已经把任务清空的列表页、点了没反应」
                    PendingIntent tap = apk ? Installer.pending(app, f, (int) (System.currentTimeMillis() % 10000))
                            : openApp(app);
                    b.setSmallIcon(android.R.drawable.stat_sys_download_done)
                            .setContentTitle((apk ? "下载完成 · 点此安装 · " : "下载完成 · ") + t.name)
                            .setContentText(Fmt.size(t.size > 0 ? t.size : t.done)
                                    + (apk ? " · 点一下安装" : " · 已存到 " + where))
                            .setStyle(new Notification.BigTextStyle().bigText(
                                    t.name + "\n大小：" + Fmt.size(t.size > 0 ? t.size : t.done)
                                            + "\n位置：" + where
                                            + (apk ? "\n点这条通知直接安装" : "")))
                            .setAutoCancel(true);
                    if (tap != null) b.setContentIntent(tap);
                    NotificationManager m = nm(app);
                    if (m != null) {
                        m.notify((int) (System.currentTimeMillis() % 100000) + 5000, b.build());
                    }
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static PendingIntent openMsgs(Context c) {
        Intent i = new Intent(c, MsgActivity.class);
        i.setFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        int flags = Build.VERSION.SDK_INT >= 23
                ? PendingIntent.FLAG_UPDATE_CURRENT | PendingIntent.FLAG_IMMUTABLE
                : PendingIntent.FLAG_UPDATE_CURRENT;
        return PendingIntent.getActivity(c, 1, i, flags);
    }

    /** 关注资源发新版：一条汇总通知，点开进「消息」。 */
    /**
     * 作者动态通知：用一句话说清「谁 / 什么时候 / 干了什么 / 内容是什么」。
     * 多条动态合并成一条通知，不刷屏。
     */
    public static void authorUpdate(final Context ctx, final java.util.List<String> news) {
        if (!Prefs.notifyFollow(ctx)) return;
        if (!allowed(ctx) || news == null || news.isEmpty()) return;
        final Context c = ctx.getApplicationContext();
        final StringBuilder sb = new StringBuilder();
        int n = Math.min(news.size(), 3);
        for (int i = 0; i < n; i++) {
            if (sb.length() > 0) sb.append("；");
            sb.append(news.get(i));
        }
        if (news.size() > n) sb.append(" 等 ").append(news.size()).append(" 条");
        bg().post(new Runnable() {
            @Override
            public void run() {
                try {
                    ensureChannels(c);
                    Notification.BigTextStyle st = new Notification.BigTextStyle();
                    st.bigText("关注的作者有新动态：" + sb);
                    Notification.Builder b = Build.VERSION.SDK_INT >= 26
                            ? new Notification.Builder(c, CH_FOLLOW) : new Notification.Builder(c);
                    b.setSmallIcon(android.R.drawable.stat_notify_chat)
                            .setContentTitle("@作者动态 · " + news.size() + " 条新内容")
                            .setContentText(sb.toString())
                            .setStyle(st)
                            .setAutoCancel(true)
                            .setContentIntent(openMsgs(c));
                    NotificationManager m = nm(c);
                    if (m != null) m.notify(4602, b.build());
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 机器人播报：关注的作者发布的资源，逐条列出来。 */
    public static void bot(final Context ctx, final java.util.List<String> lines) {
        if (!allowed(ctx) || lines == null || lines.isEmpty()) return;
        final Context c = ctx.getApplicationContext();
        final StringBuilder sb = new StringBuilder();
        int n = Math.min(lines.size(), 6);
        for (int i = 0; i < n; i++) {
            if (sb.length() > 0) sb.append('\n');
            sb.append(lines.get(i));
        }
        if (lines.size() > n) sb.append('\n').append("还有 ").append(lines.size() - n).append(" 条");
        bg().post(new Runnable() {
            @Override
            public void run() {
                try {
                    ensureChannels(c);
                    Notification.BigTextStyle st = new Notification.BigTextStyle();
                    st.bigText(sb.toString());
                    Notification.Builder b = Build.VERSION.SDK_INT >= 26
                            ? new Notification.Builder(c, CH_FOLLOW) : new Notification.Builder(c);
                    b.setSmallIcon(android.R.drawable.stat_notify_chat)
                            .setContentTitle("机器人播报 · " + lines.size() + " 个新发布")
                            .setContentText(lines.get(0))
                            .setStyle(st)
                            .setAutoCancel(true)
                            .setContentIntent(openMsgs(c));
                    NotificationManager m = nm(c);
                    if (m != null) m.notify(4602, b.build());
                } catch (Throwable ignored) {
                }
            }
        });
    }

    public static void followUpdate(final Context ctx, final int count) {
        followUpdate(ctx, count, 0);
    }

    /**
     * @param count   新消息条数
     * @param outdated 其中「本机装的是旧版、可以更新」的条数，有就优先说这件事
     */
    public static void followUpdate(final Context ctx, final int count, final int outdated) {
        if (!allowed(ctx) || !Prefs.notifyFollow(ctx)) return;
        final Context c = ctx.getApplicationContext();
        bg().post(new Runnable() {
            @Override
            public void run() {
                try {
                    ensureChannels(c);
                    String text;
                    if (outdated > 0 && outdated == count) {
                        text = count == 1
                                ? "你装的版本旧了，作者已经发了新版，点开更新"
                                : count + " 个关注的软件可以更新了";
                    } else if (outdated > 0) {
                        text = outdated + " 个可以更新 · 另有 " + (count - outdated) + " 个新版本";
                    } else {
                        text = count == 1
                                ? "关注的资源发布了新版本，点开看看"
                                : count + " 个关注的资源发布了新版本";
                    }
                    Notification.Builder b = Build.VERSION.SDK_INT >= 26
                            ? new Notification.Builder(c, CH_FOLLOW) : new Notification.Builder(c);
                    b.setSmallIcon(android.R.drawable.stat_notify_sync)
                            .setContentTitle(outdated > 0 ? "有软件可以更新" : "关注的资源有更新")
                            .setContentText(text)
                            .setAutoCancel(true)
                            .setContentIntent(openMsgs(c));
                    NotificationManager m = nm(c);
                    if (m != null) m.notify(4601, b.build());
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 任务全部结束/清空后收掉进度条。 */
    public static void clear(Context c) {
        shown = false;
        shownPct = -1;
        final NotificationManager m = nm(c);
        if (m == null) return;
        m.cancel(ID_PROGRESS);
    }

    private static String esc(String s) {
        if (s == null) return "";
        return s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ");
    }
}
