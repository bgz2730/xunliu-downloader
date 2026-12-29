package com.xunliu.downloader;

import android.app.Activity;
import android.os.Handler;
import android.os.Looper;

import java.util.List;

/**
 * 下载胶囊的「全局版」：每个页面创建时挂一颗，跟着当前页面走，
 * 所以在首页、关注、消息、下载任务、作者页都能看到同一个进度。
 * 状态完全由任务表推导（有在跑 → 进度；刚暂停 → 黄 ⏸；刚下完 → ✓ 安装；其余收起），
 * 删记录、清任务、切页面都不会残留旧进度。
 */
public final class IslandCenter {

    private static final Handler H = new Handler(Looper.getMainLooper());
    private static final java.util.Map<Activity, Island> MAP = new java.util.WeakHashMap<>();
    private static Activity top;
    private static Runnable tick;
    private static final java.util.Set<String> prevRunning = new java.util.HashSet<>();
    private static Task tapTask;
    private static Task doneTask;
    private static String doneId = "";
    private static long doneAt = 0;
    private static long pausedAt = 0;

    private IslandCenter() {
    }

    public static void onCreate(final Activity a) {
        try {
            final Island is = Island.attach(a);
            is.setTap(new Island.Tap() {
                @Override
                public void onTap(boolean done) {
                    handleTap(a, done);
                }
            });
            MAP.put(a, is);
        } catch (Throwable ignored) {
        }
    }

    public static void onResume(Activity a) {
        top = a;
        start();
        sync();
    }

    public static void onPause(Activity a) {
        if (top == a) top = null;
        stopIfNoTop();
    }

    public static void onDestroy(Activity a) {
        Island is = MAP.remove(a);
        if (is != null) is.release();
        Tip.release(a);
        if (top == a) {
            top = null;
            stopIfNoTop();
        }
    }

    private static void stopIfNoTop() {
        if (top == null) {
            // 页面都不可见了，停掉轮询；胶囊随页面一起消失
            if (tick != null) H.removeCallbacks(tick);
            tick = null;
        }
    }

    private static void start() {
        if (tick != null) return;
        tick = new Runnable() {
            @Override
            public void run() {
                sync();
                H.postDelayed(this, 400);
            }
        };
        H.postDelayed(tick, 120);
    }

    private static Island island() {
        Activity a = top != null ? top : App.current();
        return a == null ? null : MAP.get(a);
    }

    /** 按任务表推导当前该显示什么。 */
    public static void sync() {
        Island is = island();
        DownloadEngine engine;
        if (sApp() == null) return;
        try {
            engine = DownloadEngine.get(GithubApi.AppHolder.ctx());
        } catch (Throwable t) {
            return;
        }
        if (is == null || engine == null) return;
        try {
            Task running = null, queued = null, paused = null;
            long now = System.currentTimeMillis();
            List<Task> tasks = engine.getTasks();
            java.util.Set<String> nowRunning = new java.util.HashSet<>();
            for (Task t : tasks) {
                if (t.status == Task.RUNNING) {
                    nowRunning.add(t.id);
                    if (running == null) running = t;
                } else if (t.status == Task.QUEUED) {
                    if (queued == null) queued = t;
                } else if (t.status == Task.PAUSED) {
                    if (paused == null) paused = t;
                } else if (t.status == Task.DONE && prevRunning.contains(t.id)
                        && !t.id.equals(doneId)) {
                    doneId = t.id;
                    doneTask = t;
                    doneAt = now;
                }
            }
            if (paused != null && prevRunning.contains(paused.id)) pausedAt = now;
            prevRunning.clear();
            prevRunning.addAll(nowRunning);

            if (running != null) {
                tapTask = running;
                if (running.sizeUnknown()) {
                    is.progressUnknown(running.done, shortName(running.name));
                } else {
                    is.progress(running.progress(), shortName(running.name));
                }
            } else if (queued != null) {
                tapTask = queued;
                is.progress(0, "排队中 · " + shortName(queued.name));
            } else if (doneTask != null && now - doneAt < 3000) {
                tapTask = null;
                is.done(shortName(doneTask.name));
            } else if (paused != null && now - pausedAt < 8000) {
                tapTask = paused;
                is.paused(paused.progress(), shortName(paused.name));
            } else {
                tapTask = null;
                is.hide();
            }
        } catch (Throwable ignored) {
        }
    }

    /** 点胶囊：下载中 → 暂停 / 继续；完成态 → 直接进安装器。 */
    private static void handleTap(Activity a, boolean done) {
        try {
            if (done) {
                if (doneTask == null) return;
                java.io.File f = new java.io.File(doneTask.path);
                if (!f.exists()) {
                    Tip.show(a, "安装包已经不在了，去「下载任务」里重下");
                    return;
                }
                doneAt = 0;
                Island is = MAP.get(a);
                if (is != null) is.hide();
                if (!Installer.open(a, f)) {
                    Tip.show(a, "没有「安装未知应用」权限，去设置里开一下", true);
                }
                return;
            }
            Task t = tapTask;
            if (t == null) return;
            DownloadEngine engine = DownloadEngine.get(GithubApi.AppHolder.ctx());
            if (t.status == Task.RUNNING) {
                engine.pause(t);
                pausedAt = System.currentTimeMillis();
                Tip.show(a, "已暂停 · 再点一下继续");
            } else {
                engine.resume(t);
                Tip.show(a, "继续下载");
            }
            sync();
        } catch (Throwable ignored) {
        }
    }

    private static android.content.Context sApp() {
        return GithubApi.AppHolder.ctx();
    }

    private static String shortName(String name) {
        if (name == null) return "";
        return name.length() <= 14 ? name : name.substring(0, 13) + "…";
    }
}
