package com.xunliu.downloader;

import android.app.Activity;
import android.app.Application;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import com.xunliu.downloader.log.RenderWatch;

import com.xunliu.downloader.log.CrashLog;
import com.xunliu.downloader.log.AnrWatch;
import com.xunliu.downloader.log.LastRun;
import com.xunliu.downloader.log.Logx;
import com.xunliu.downloader.log.MemWatch;
import com.xunliu.downloader.log.PerfWatch;
import com.xunliu.downloader.log.DisplayWatch;
import com.xunliu.downloader.log.ResumeTrace;
import com.xunliu.downloader.log.Track;

/**
 * 只干一件事：记住「现在软件在前台还是后台」。
 * Android 10+ 限制后台拉起界面，所以「下完自动弹安装器」只在前台时自动弹，
 * 在后台就留给完成通知（点一下照样直接进安装器）。
 */
public class App extends Application {

    /** 全局 Context：取源链要查本机音频库（酷狗下载目录里的歌），这些地方拿不到 Activity。 */
    public static Context CTX;

    private static int started = 0;
    private static boolean foreground = false;
    private static java.lang.ref.WeakReference<Activity> current =
            new java.lang.ref.WeakReference<>(null);

    public static boolean isForeground() {
        return foreground;
    }

    /** 当前可见的页面（Toast 提示、灵动岛都挂它上面）。 */
    public static Activity current() {
        return current.get();
    }

    /** 页面打开耗时（onCreate → onResume），超过 400ms 就记一条，方便找「切页慢」。 */
    private static final java.util.HashMap<String, Long> PAGE_T0 = new java.util.HashMap<>();
    /**
     * 页面 onStart 的时刻（uptime 毫秒），用于 onResume 时算 costMs。
     *
     * 为什么还要这一份：PAGE_T0 只在 onCreate 里写，所以「从别的页面返回」的 onResume
     * 拿不到 t0 → page.enter 里 costMs 一直缺失（日志里 LogActivity 有 11ms、MainActivity 没有）。
     * 现在两条路：新建页用 created→resumed（kind=open），返回页用 started→resumed（kind=resume）。
     */
    private static final java.util.HashMap<String, Long> START_T0 = new java.util.HashMap<>();

    /** 进程起点（uptime 毫秒，类加载就算）：启动分解 app.ready 的零刻度。 */
    public static final long T0 = android.os.SystemClock.uptimeMillis();

    /** Application.onCreate 结束时刻：给 MainActivity 算「App 段」用。 */
    public static volatile long APP_READY_AT = 0;

    /**
     * Application.onCreate **进入**的时刻（uptime 毫秒，2.16.4）。
     * 有了它才能把「进程起来 → App.onCreate 入口」和「App.onCreate 本体」分成两段：
     * 原来只有 {@link #APP_READY_AT - #T0} 一个合并值，分不清慢在类加载/SP 初始化 还是 在 onCreate 里。
     */
    public static volatile long APP_ONCREATE_START = 0;

    /** 退到后台的时刻（uptime 毫秒）：切回来时算「在后台待了多久」，交给 ResumeTrace 解释冻帧。 */
    private static long BG_AT = 0;

    /** 现在在前台的页面名 + 进入时刻：onPause 时用它算「这一页停留了多少毫秒」。 */
    private static String PAGE_NOW = "";
    private static long PAGE_NOW_AT = 0;

    /**
     * 2.30.117：字体缩放钳到 0.85~1.15。
     * 自绘界面（面板/弹层）高度是按 1.0 字号排的，国产 ROM 常把系统字体默认设到 1.15~1.3，
     * 一旦放大，标题断行、按钮字被裁、胶囊撑出边。这里给一个上下限：无障碍放大还留着，极端值收掉。
     */
    @Override
    protected void attachBaseContext(android.content.Context base) {
        try {
            android.content.res.Configuration cfg =
                    new android.content.res.Configuration(base.getResources().getConfiguration());
            float fs = cfg.fontScale;
            if (fs < 0.85f) fs = 0.85f;
            if (fs > 1.15f) fs = 1.15f;
            if (fs != cfg.fontScale) {
                cfg.fontScale = fs;
                base = base.createConfigurationContext(cfg);
            }
        } catch (Throwable ignored) {
        }
        super.attachBaseContext(base);
    }

    @Override
    public void onCreate() {
        super.onCreate();
        CTX = this;
        // 2.30.422：在线人数心跳（前台每 60s 一拍，静默失败，不影响启动）
        try {
            Presence.start(this);
        } catch (Throwable ignored) {
        }
        // 2.30.145：第一件事先把 SharedPreferences 体检一遍 —— 换机/恢复备份后类型错位会
        // 崩在启动路径上（表现出来就是「打开就闪退」），坏文件备份后重建，功能回默认但能开。
        try {
            Prefs.sanitize(this);
        } catch (Throwable ignored) {
        }
        // 2.30.379：酷狗个人账号 Cookie 读进内存（没填就是空，公开搜索照旧）
        try {
            KgNet.init();
            Kugou.load(this);
            Netease.load(this);
            Netease.refreshPool(this);
        } catch (Throwable ignored) {
        }
        // 缓存自动治理（2.28.0）：后台线程、20 小时最多一次，不占启动关键路径
        try {
            CacheCleaner.maybeRun(this);
        } catch (Throwable ignored) {
        }
        // 2.30.162：把后台更新检查排上（幂等）。以前只在关注页可见时查，App 不在前台永远不知道有新版。
        try {
            UpdateJob.schedule(this);
        } catch (Throwable ignored) {
        }
        APP_ONCREATE_START = android.os.SystemClock.uptimeMillis();   // 启动分解：App 段从这里起算
        // 日志系统必须是第一个装的：后面任何初始化崩了、卡了，都要能留下证据
        try {
            Logx.init(this);
            // 动态日志级别（2.16.0）：设置里开了「详细记录」就把 INFO 放出来，关掉只留 WARN 以上。
            // 以前这里是硬写 WARN，用户碰到偶发问题只能重装一个专用包去抓日志。
            Logx.setMinLevel(Prefs.logDetail(this) ? Logx.INFO : Logx.WARN);
            // 脱敏自检：确认手机号/邮箱/token/Bearer/JWT 五类都还能被替换掉，防止哪天正则失效把原文写进日志
            Logx.redactCheck();
            // 崩溃捕获：装 handler 的同一步里先检查「上次是不是异常结束」（native crash / 被杀），
            // 记一条 crash.prev，然后再装本次的 handler。
            CrashLog.install(this);
            // 2.30.419：跑过 20 秒没崩，说明这次是真起来了 —— 把「连崩计数」清零，
            // 免得偶发一次崩溃叠加历史次数误判成「坏机」
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    com.xunliu.downloader.log.CrashLog.streakReset();
                }
            }, 20000L);
            // 环境快照：版本 / 机型 / 系统 / 网络 / 存储 / 内存 / 省电 / 权限，只记一次
            Track.envSnapshot(this);
            // 内存压力：系统在被杀之前会回调 onTrimMemory / onLowMemory，这里是最后的说话机会
            MemWatch.install(this);
            // 系统内存压力：自动清图片缓存、把接口 JSON 缓存压到 2MB（不动业务状态）
            MemWatch.setPressure(new MemWatch.Pressure() {
                @Override
                public void onTrim(int level) {
                    ImageLoader.trim(level);
                    if (level >= 40) ApiCache.trim(2 * 1024 * 1024L);
                }

                @Override
                public void onLow() {
                    ImageLoader.trim(80);
                    ApiCache.trim(1024 * 1024L);
                }
            });
            // 真 ANR：主线程 5 秒没响应就抓栈（默认开启，不依赖「卡顿监测」开关）
            AnrWatch.install();
            // 屏幕刷新率观测（2.14.0）：jank.window 的慢帧门槛要靠它给的 refresh_hz 算，
            // 所以必须在 PerfWatch 之前装 —— 否则第一批窗口会按默认 60Hz 的预算去判，高刷机器上漏报。
            DisplayWatch.install(this);
            if (Prefs.jankWatch(this)) PerfWatch.install(this);
        } catch (Throwable ignored) {
        }
        APP_READY_AT = android.os.SystemClock.uptimeMillis();
        // 线路预热 / 接口 Context：都放在启动这一下，后面点下载不用等
        try {
            GithubApi.init(this);
            // 2.16.11：自带仓库的包名映射。不修这条，关注/消息里本软件永远显示「本机未安装」——
            // PkgIndex 是靠「下过这个仓库的包」或「源码里读 applicationId」建索引的，自己的包它读不到。
            try {
                if (!PkgIndex.has(this, AppConfig.SELF_REPO)) {
                    PkgIndex.set(this, AppConfig.SELF_REPO, getPackageName(), "自带");
                }
            } catch (Throwable ignored) {
            }
            ImageLoader.init(this);  // 图标磁盘缓存：第二次进页面不再走网络
            RepoVer.attach(this);   // 恢复「这些仓库没有 Release」的结论，搜索时直接跳过
            Mirrors.warm(this);
        } catch (Throwable ignored) {
        }
        registerActivityLifecycleCallbacks(new ActivityLifecycleCallbacks() {
            @Override
            public void onActivityStarted(Activity a) {
                started++;
                // 记下 onStart 的时刻：返回页（没走 onCreate）靠它算 costMs
                START_T0.put(a.getClass().getSimpleName(), android.os.SystemClock.uptimeMillis());
                foreground = true;
                // 从后台回来的话，先告诉 ResumeTrace「在后台待了多久」：
                // page.resume 里 bg_ms 很大、total_ms 很小 → 慢在后台（进程被冻结），不在切回这段代码
                long bg = BG_AT > 0 ? android.os.SystemClock.uptimeMillis() - BG_AT : -1;
                BG_AT = 0;
                ResumeTrace.background(bg);
                PerfWatch.setForeground(true);
                RenderWatch.setForeground(true);
                LastRun.setFg(true);      // 2.16.7：前台标记立刻落盘，别等 15 秒心跳
            }

            @Override
            public void onActivityResumed(Activity a) {
                foreground = true;
                current = new java.lang.ref.WeakReference<>(a);
                String name = a.getClass().getSimpleName();
                Logx.page(name);
                long costMs = -1;
                String kind = "open";
                Long t0 = PAGE_T0.remove(name);
                Long st0 = START_T0.remove(name);
                if (t0 == null && st0 != null) {
                    // 返回页：这次没有新建，用 onStart → onResume 的耗时（这才是「切回来卡多久」）
                    costMs = android.os.SystemClock.uptimeMillis() - st0;
                    kind = "resume";
                }
                if (t0 != null) {
                    long ms = System.currentTimeMillis() - t0;
                    costMs = ms;
                    if (ms > 400) {
                        org.json.JSONObject d = new org.json.JSONObject();
                        try {
                            d.put("page", name);
                            d.put("ms", ms);
                        } catch (Throwable ignored) {
                        }
                        Logx.perf("page.open", name + " 打开耗时 " + ms + "ms", d);
                    }
                }
                // 2.16.4：这条 Logx.i(page.open) 删掉了 —— 它和下面的 page.enter 记的是同一件事
                // （哪个页面进来了），一次进页面两条 INFO 纯噪声。慢页面（>400ms）仍有一条
                // page.open（PERF/WARN）单独冒头，所以事件名没有丢。
                // page.enter（INFO）：进了哪个页面、从点开（或从 onStart）到可见花了多久
                // kind：open = 新建页面（onCreate → onResume）；resume = 从别的页面返回（onStart → onResume）
                Track.pageEnter(name, costMs, kind);
                // 2.30.54：全局悬浮球（AI + 下载）挂在每个页面的窗口外层，可拖动
                try {
                    FloatHub.attach(a);
                } catch (Throwable ignored) {
                }
                // 2.30.384：播放条常驻 —— 进哪个页面就贴到哪个页面，播放不随页面走
                try {
                    MediaBar.onResumed(a);
                } catch (Throwable ignored) {
                }
                PAGE_NOW = name;
                PAGE_NOW_AT = android.os.SystemClock.uptimeMillis();
            }

            @Override
            public void onActivityCreated(Activity a, Bundle b) {
                PAGE_T0.put(a.getClass().getSimpleName(), System.currentTimeMillis());
                // 记下「这个页面是几点新建的」，onResume 时 ResumeTrace 用它算 cold_ms（冷启动更慢要能区分）
                ResumeTrace.created(a.getClass().getSimpleName());
            }

            @Override
            public void onActivityPaused(Activity a) {
                try {
                    MediaBar.onPaused(a);   // 只摘视图，音乐继续放
                } catch (Throwable ignored) {
                }
                // page.exit（INFO）：离开了哪个页面、这次停留了多少毫秒
                if (!PAGE_NOW.isEmpty()) {
                    long stay = android.os.SystemClock.uptimeMillis() - PAGE_NOW_AT;
                    Track.pageExit(PAGE_NOW, stay);
                    PAGE_NOW = "";
                }
            }

            @Override
            public void onActivityStopped(Activity a) {
                started--;
                if (started <= 0) {
                    started = 0;
                    foreground = false;
                    BG_AT = android.os.SystemClock.uptimeMillis();   // 记下进后台的时刻
                    // 退到后台：停止一切「主线程无响应」判定（系统冻结会造假 ANR）
                    PerfWatch.setForeground(false);
                    RenderWatch.setForeground(false);
                    // 2.16.7：fg=false 立刻落盘 —— 切后台后被系统清掉，下次启动要能认出「后台回收」，
                    // 而不是报「前台异常结束」（0617 那次就是这条误报）
                    LastRun.setFg(false);
                }
            }

            @Override
            public void onActivitySaveInstanceState(Activity a, Bundle b) {
            }

            @Override
            public void onActivityDestroyed(Activity a) {
                // 2.30.417：右下角下载进度胶囊下线；原来挂在 IslandCenter.onDestroy 里的
                // Tip 清理搬到这里，页面销毁照样收干净
                try {
                    Tip.release(a);
                } catch (Throwable ignored) {
                }
                // 2.30.368：静态弹层/预烘视图都是拿 Activity 当 Context 建的，页面销毁必须跟着收 ——
                // 原来只有 IslandCenter 一处收尾，授权码兜底 Dialog、播放条、资源面板预烘缓存没人关，
                // 页面关了还挂在静态字段里（lint StaticFieldLeak 18 条里真正会钉住页面的是这三处）
                try {
                    GhPin.onActivityDestroyed(a);
                } catch (Throwable ignored) {
                }
                try {
                    MediaBar.onActivityDestroyed(a);
                } catch (Throwable ignored) {
                }
                try {
                    RepoSheet.onActivityDestroyed(a);
                } catch (Throwable ignored) {
                }
                if (current.get() == a) current = new java.lang.ref.WeakReference<>(null);
                // 用户主动退出（最后一个页面 finish）→ 标记本次运行「正常结束」，
                // 下次启动就不会把它误判成 native crash / 被杀。
                if (a.isFinishing() && started <= 0) {
                    LastRun.markClean();
                }
            }
        });
        watchInstalls();
    }

    /**
     * 装/卸应用时立刻重查一次关注资源：
     * 这样「你装的还是旧版」不需要等 8 分钟冷却，装完回到软件就能在「消息」里看到更新提醒。
     */
    private void watchInstalls() {
        try {
            IntentFilter f = new IntentFilter();
            f.addAction(Intent.ACTION_PACKAGE_ADDED);
            f.addAction(Intent.ACTION_PACKAGE_REPLACED);
            f.addAction(Intent.ACTION_PACKAGE_REMOVED);
            f.addDataScheme("package");
            BroadcastReceiver r = new BroadcastReceiver() {
                @Override
                public void onReceive(Context context, Intent intent) {
                    try {
                        UpdateWatch.forceNext();
                        if (!foreground) return;
                        new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (!foreground) return;
                                try {
                                    UpdateWatch.round(getApplicationContext(), null);
                                } catch (Throwable ignored) {
                                }
                            }
                        }, 2500);
                    } catch (Throwable ignored) {
                    }
                }
            };
            if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(r, f, Context.RECEIVER_EXPORTED);
            } else {
                registerReceiver(r, f);
            }
        } catch (Throwable ignored) {
        }
    }
}
