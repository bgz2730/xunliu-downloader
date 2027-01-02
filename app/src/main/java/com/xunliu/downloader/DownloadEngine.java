package com.xunliu.downloader;

import android.content.Context;
import android.os.Environment;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.RandomAccessFile;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 下载引擎：一个任务会被切成 N 段（aria2 风格）并发抓取，
 * 支持暂停 / 断点续传 / 删除，任务列表落地到 files/tasks.json。
 */
public class DownloadEngine {

    public interface Listener {
        void onChanged();
    }

    private static DownloadEngine instance;

    private final Context app;
    private final List<Task> tasks = new CopyOnWriteArrayList<>();
    private final ConcurrentHashMap<String, Job> jobs = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<String, long[]> rate = new ConcurrentHashMap<>();

    /**
     * 每条下载的起始信息：{启动时刻(ms), 启动时已完成字节, 换线路次数}。
     * dl.ok / dl.fail / dl.progress 用它算「耗时 / 平均速度」，断点续传时只算本次真正下的字节。
     */
    private final ConcurrentHashMap<String, long[]> meta = new ConcurrentHashMap<>();

    /**
     * 进度日志节流：{上次记录时刻, 上次看到的 done, 上次「卡住」记录时刻, 上次有进展的时刻}。
     * 之前整个下载过程一条日志都没有，出问题只能看开始那行 dl.route —— 现在每 2 秒一条、
     * 15 秒没动静再补一条 dl.stall。
     */
    private final ConcurrentHashMap<String, long[]> plog = new ConcurrentHashMap<>();
    // 2.12.0：stlog 这张「按任务 id 记上次有进展时刻」的表已经删了。
    // 它有两个问题：① 只在 t.done 增长时刷新，done 长时间不涨就一直往上累（跨 hop、跨 job 都不清），
    // 于是出现 stall:299663 比任务总时长 ms:52765 还大的怪值；② 它记的是「任务多久没涨」，不是
    // 用户要的「本次连接多久没收到字节」。现在这两个数都由 Job 自己的 lastByteAt / connAt 算（见 logStall）。
    /**
     * 进度日志间隔（2.11.0 起 2 秒）。
     *
     * 之前放宽到 5 秒是为了省日志量，结果「6.4 秒下完只打一条 60%」，短下载几乎看不见过程。
     * 现在规则是「每 2 秒 **或** 进度涨了 15% 就记一条」，两头的毛病都能治：
     * 快下载靠百分比触发（能打出 0/15/30/…），慢下载靠时间触发（每 2 秒一条）。
     */
    /**
     * 一条下载线程的实时状态（UI 用）。字段全 volatile：写的是下载线程，读的是主线程。
     * 参考软件（GitApps）把 16 条线程的「本块 / 总块 / 累计」都摊给用户看，这里照同一口径。
     */
    public static final class ThreadView {
        public volatile int no;
        public volatile String state = "等待";
        public volatile long blockDone;      // 本块已下字节
        public volatile long blockSize;       // 本块总字节
        public volatile long total;           // 这条线程累计下多少字节
        public volatile int blockNo = -1;     // 本块序号（-1 = 还没领到）
    }

    private static final long PROGRESS_MS = 2000;
    /** 进度涨了这么多（百分点）就强制记一条，不管离上次多久。 */
    private static final int PROGRESS_PCT_STEP = 15;
    /** 多久没有新字节就算「卡住」（只影响日志）。 */
    private static final long STALL_MS = 15000;
    private static final long STALL_LOG_MS = 20000;
    /** 读超时：15 秒收不到任何字节就抛 SocketTimeoutException，交给重连逻辑。 */
    private static final int READ_TIMEOUT_MS = 15000;
    /** 10 秒没有新字节就主动断开这条连接，让它立刻重连续传（不再等它自己恢复）。 */
    private static final long STALL_KICK_MS = 10000;
    /** 两次主动断开之间至少隔 8 秒，避免来回抖。 */
    private static final long KICK_MIN_GAP = 8000;
    /**
     * 新连接允许的「零进展」宽限：一条新连接开了 10 秒、done 一个字节都没涨，直接换下一条镜像。
     * 以前是「同线路重连 3 次、每次 15 秒」，光是原地重连就能吃掉 45~60 秒
     * （日志 20:16:39 开始、20:17:00 才换线路，前 59 秒只下了 3.9MB 就是这么来的）。
     */
    private static final long NEW_CONN_GRACE_MS = 10000;
    /**
     * 刚换过镜像的这条新连接，宽限期只给 5 秒（2.10.0）。
     *
     * 为什么比首跳短：首跳还带着「试试看」的性质，多给几秒；而换线路本身就是「上一条已经废了」，
     * 这时候再原地等 10 秒纯属浪费 —— 日志里 hops:3 那趟，每次切换都要 15~20 秒才动，就是 10 秒宽限 + 建连时间。
     */
    private static final long HOP_GRACE_MS = 5000;
    /** 跨线路累计零进展到这个时长就判失败（毫秒）。见 Job.deadSince 的注释。 */
    private static final long ZERO_FAIL_MS = 60000;

    /** 判失败后多久自动重试一次（毫秒）。见 scheduleRetry。 */
    private static final long AUTO_RETRY_MS = 30000;

    /** 每个任务最多自动重试几次（只做一次：再多就该用户自己决定换线路/换时间了）。 */
    private static final int MAX_AUTO_RETRY = 1;

    /** taskId → 已经自动重试过几次（只在主线程读写）。 */
    private final java.util.HashMap<String, Integer> autoRetried = new java.util.HashMap<>();
    /**
     * 同一时刻最多几条下载在跑（2.10.0 起固定 1）。
     *
     * 为什么：20:38 那次同一份 zip 并发两个任务（928ff09023 / 4208c25002），
     * 36 秒重叠期里两个 task 各切 3 次、各花 86s / 31s，谁都抢不到带宽；
     * 而单任务跑的时候能到 3.5 MB/s。串行 = 总时间更短。
     */
    /** 同时下载的任务数上限：默认 1（串行），设置里可选 1-3（Prefs.dl_max）。 */
    private static volatile int MAX_RUNNING = 1;

    // ---- 换线路原因（reason）的取值：2.10.0 统一定义，别再把异常原文当原因塞进去 ----
    /** 新连接在宽限期内一个字节都没下（判据是 done 没涨，不是 lastByteAt）。 */
    static final String R_ZERO_PROGRESS = "zero_progress";
    /** 连接空闲超时（我们自己掐断后重连也没进展）。 */
    static final String R_IDLE = "idle";
    /** 连不上：DNS / 握手 / 拒绝连接。 */
    static final String R_CONNECT = "connect_fail";
    /** 读超时。 */
    static final String R_TIMEOUT = "timeout";
    /** 我们主动 disconnect() 造成的 SocketException("Socket closed") —— 是**结果**不是原因。 */
    static final String R_SOCKET_CLOSED = "socket_closed";
    /** 其他异常。 */
    static final String R_ERROR = "error";
    /** HTTP 状态码前缀，完整值形如 http_403 / http_404。 */
    static final String R_HTTP = "http_";
    /** 首跳测速：最多拿前几条线路做对比。 */
    private static final int SPEED_PICK_LINES = 12;  // 2.30.16：6 → 12，33 条前缀池里挑 12 条参选
    /** 首跳测速每条线路拉多少字节做样本（96KB：小到不浪费流量，大到能看出速度差别）。 */
    private static final int SPEED_SAMPLE_BYTES = 320 * 1024;
    /** 首跳测速最多等多久（毫秒）。到点就用测出来的最好那条（没读完的按已跑时长折算）。 */
    private static final long SPEED_PICK_WAIT_MS = 4000;
    /**
     * 单镜像「首字节」超时（2.13.0）：1.5 秒连响应头都没拿到就放弃这条，判 usable:false。
     *
     * 为什么：2.12.0 的 probe_ms 是 4001，占整次下载（11854ms）的 36% —— 其中约 3 秒纯粹在等
     * 一条已经死掉的镜像（hk.gh-proxy.com，http:0 ms:0）把 4 秒窗口耗满。测速是「排序」用的，
     * 不值得为了给一条死线路一个精确成绩而拖住整个下载。
     */
    private static final long SPEED_TTFB_MS = 1500;
    /** 拿到首字节后至少再量这么久（毫秒），或读满样本即收 —— 避免只测到首包就把 1KB 当速度。 */
    private static final long SPEED_MIN_WINDOW_MS = 1200;
    /**
     * 已经有一条可用成绩后，其余镜像最多再等这么久（毫秒）就收工。
     *
     * 「最快一个返回 + 其余最多再等 1 秒」：只要有人能跑，就没必要等慢的那几条把窗口耗满。
     */
    private static final long SPEED_GRACE_MS = 800;
    /**
     * 「可用」的门槛（KB/s）：低于这个值的镜像不参与「最快」的竞争（只用来兜底）。
     *
     * 为什么要门槛：96KB 样本下 gh-proxy.com 158KB/s、hk.gh-proxy.com 157KB/s 只差 1KB/s，
     * 这点差别在真实下载里没有意义（实际能到 7 MB/s）。所以测速只做**可用性筛选**：
     * 先排除明显不能用的（0 字节 / 连不上 / 低于门槛），再在可用集合里按速度排、速度接近时按历史优先级排。
     */
    private static final int SPEED_USABLE_KBPS = 50;
    /**
     * 2.29.0：线程池从「无界 cached」改成「有界 + 排队」。
     *
     * 以前 cached 池是「每提交一个任务就开一条线程」，而一个下载任务会被切成 8 段，
     * 三个任务并行就是 24 条线程同时抢带宽，再加上测速/补问，线程数能到几十条；
     * 线程多了以后分片之间互相挤，单个分片的吞吐反而下降（用户看到的是「速度忽高忽低」）。
     *
     * 现在：分片池固定 16 条，任务池固定 6 条，超出的排进队列（排队不占线程）。
     * 16 是「两三个任务同时跑、每任务的段都能铺开」的折中值；实测再调也只改这两个常数。
     */
    private static final int CHUNK_THREADS = 24;
    /**
     * 2.30.418：同一个 host 同时在拉的连接上限。
     *
     * <p>HttpURLConnection 对同一 host 的并发连接本来就有限（系统连接池 5 条），
     * 24 个分片全压在一个域名上时后 19 个在排队 —— 再加线程只涨功耗。
     * 这里把上限钉在 3：满了就换池里下一个出口，多个域名叠起来才是真并发。
     * （反代普遍按「单 IP / 单域名」限速，这条就是那道闸。）
     */
    private static final int HOST_MAX_CONN = 3;

    /** host → 当前正在拉的连接数。只增不减会误伤，所以在 fetchChunkOnce 的 finally 里必还。 */
    private final java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.atomic.AtomicInteger>
            hostBusy = new java.util.concurrent.ConcurrentHashMap<>();

    private int hostLoad(String host) {
        java.util.concurrent.atomic.AtomicInteger a = hostBusy.get(host);
        return a == null ? 0 : a.get();
    }

    private void hostEnter(String host) {
        java.util.concurrent.atomic.AtomicInteger a = hostBusy.get(host);
        if (a == null) {
            java.util.concurrent.atomic.AtomicInteger n = new java.util.concurrent.atomic.AtomicInteger(0);
            a = hostBusy.putIfAbsent(host, n);
            if (a == null) a = n;
        }
        a.incrementAndGet();
    }

    private void hostExit(String host) {
        java.util.concurrent.atomic.AtomicInteger a = hostBusy.get(host);
        if (a != null) {
            int v = a.decrementAndGet();
            if (v <= 0) hostBusy.remove(host, a);
        }
    }
    /**
     * 2.30.163：总大小未知（chunked / 无 Content-Length）时的单条线路字节上限。
     *
     * <p>照 GitApps 1.8 的 `Download data exceeded the unknown-total cap; this line was stopped`。
     * 以前没有这道闸：镜像挂掉回一个不会停的流，或者中转把上游整段拉成一个无限 chunked 流，
     * 我们就会一直写到磁盘满 —— 而用户看到的是进度条一直在涨，不知道要停。
     * 512MB 足够覆盖任何 GitHub Release 资产（最大那些 F-Droid 整包也就 300MB 上下）。
     */
    private static final long MAX_UNKNOWN_BYTES = 512L * 1024 * 1024;
    private static final int TASK_THREADS = 6;

    private final ExecutorService pool = newPool(TASK_THREADS, "dl-task");
    private final ExecutorService chunkPool = newPool(CHUNK_THREADS, "dl-chunk");

    private static ExecutorService newPool(int n, final String name) {
        final AtomicInteger seq = new AtomicInteger();
        ThreadPoolExecutor ex = new ThreadPoolExecutor(n, n, 30L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<Runnable>(), new java.util.concurrent.ThreadFactory() {
            @Override
            public Thread newThread(Runnable r) {
                Thread t = new Thread(r, name + "-" + seq.incrementAndGet());
                t.setDaemon(true);
                return t;
            }
        });
        ex.allowCoreThreadTimeOut(true);
        return ex;
    }
    private final Handler main = new Handler(Looper.getMainLooper());

    private volatile Listener listener;
    /**
     * 进度 ticker 是否还在跑（true = 有 RUNNING 任务、正在每 500ms 刷新）。
     * 只给 dl.state 诊断用：状态说 running 但 ticker 停了 = 任务已经「没人管」了。
     */
    private volatile boolean tickerOn = false;
    /** 当前在跑的下载任务 id（串行下载：同一时刻最多 MAX_RUNNING 条，null = 空闲）。 */
    private volatile String runningId = null;
    /** 排队任务的入队时刻（算 wait_ms 用；Task 本身不落盘这个字段）。 */
    private final java.util.HashMap<String, Long> queuedAt = new java.util.HashMap<>();
    // 2.30.163：默认 4 → 8。云主机实测同一 8.16MB 包：10 路并发 4.07MB/s vs 单路 3.41MB/s，
    // 并发有效但不线性（+19%），镜像按 IP 限速，堆到 16 只涨功耗与握手；8 是折中。
    // 用户仍可在设置里改，改完立刻生效（Prefs.threads）。
    private volatile int threads = 8;
    private volatile boolean ghProxy = true;
    private final int maxThreads = 32;
    private final Object ioLock = new Object();

    /** pool.state 的节流：ticker 是 500ms，这里 20 轮（约 10 秒）才记一条。 */
    private int poolTick = 0;

    private final Runnable ticker = new Runnable() {
        @Override
        public void run() {
            // 2.30.420：主线程刷新总兜底。以前 ticker 只有几段局部 try，循环体里任何一处
            // 抛异常（并发读写 / 取整 / 空指针）都会直接逸出到 Looper，整个 App 跟着闪退。
            // 现在整轮包起来：出事只记一条 crash 日志，下一轮照跑。
            boolean again = false;
            try {
                again = tickOnce();
            } catch (Throwable e) {
                try {
                    com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                            "dl.tick.guard", "下载刷新抛异常（已兜住，不闪退）", e);
                } catch (Throwable ignored) {
                }
                try {
                    again = hasRunningTask();
                } catch (Throwable ignored) {
                    again = false;
                }
            }
            if (again) {
                tickerOn = true;
                try {
                    main.postDelayed(this, 500);
                } catch (Throwable ignored) {
                }
            } else {
                tickerOn = false;
            }
        }
    };

    private boolean hasRunningTask() {
        for (Task t : tasks) {
            if (t != null && t.status == Task.RUNNING) return true;
        }
        return false;
    }

    /** 一轮刷新。返回 true = 还有任务在跑，ticker 接着排下一轮。 */
    private boolean tickOnce() {
            long now = System.currentTimeMillis();
            // 线程池 / 连接池水位（2.16.0）：每 10 秒一条。
            // 为什么要看这个：4 线程下 12 个连接全是 CLOSE_WAIT、或者 jobs 里挂着 5 个 Job 只有 1 个在跑，
            // 都是「下不动」的真实原因；光看 dl.progress 只会看到速度 0。
            if (++poolTick % 20 == 0) logPool();
            reclaimOrphans();   // 先收拾僵尸：不然它会一直占着「在跑」的位，队列永远放不出来
            boolean active = false;
            for (Task t : tasks) {
                if (t.status == Task.RUNNING) {
                    active = true;
                    long[] r = rate.get(t.id);
                    if (r == null) {
                        rate.put(t.id, new long[]{t.done, now});
                        t.speed = 0;
                    } else {
                        long dt = now - r[1];
                        if (dt >= 300) {
                            long inst = Math.max(0, (t.done - r[0]) * 1000 / dt);
                            // 指数平滑：直接用瞬时速度，数字会一跳一跳，看着像卡住
                            t.speed = t.speed <= 0 ? inst
                                    : (long) (t.speed * 0.65f + inst * 0.35f);
                            r[0] = t.done;
                            r[1] = now;
                        }
                    }
                    logStall(t, now);
                    Job j = jobs.get(t.id);
                    if (j != null) j.watchStall(now);   // 10 秒没数据 → 主动断开重连
                } else {
                    t.speed = 0;
                }
            }
            if (active) {
                try {
                    notifyChanged();
                } catch (Throwable guardedTick) {
                    try {
                        com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                                "dl.tick.notify", "notifyChanged 抛异常（已兜住）", guardedTick);
                    } catch (Throwable ignored) {
                    }
                }
                try {
                    Notify.progress(app, tasks);
                } catch (Throwable ignored) {
                }
            } else {
                try {
                    Notify.progress(app, tasks);   // running==0 时会自动撤掉进度条
                } catch (Throwable ignored) {
                }
            }
            return active;
    }

    /** 线程池 / 连接池 / 队列的水位（主线程只读内存款，30 行以内的循环，不做 IO 与网络）。 */
    private void logPool() {
        try {
            int alive = 0, conns = 0, cancel = 0;
            for (Job j : jobs.values()) {
                if (j != null && j.alive()) alive++;
                if (j != null && j.conns != null) conns += j.conns.size();
                if (j != null && j.cancelled) cancel++;
            }
            int running = 0, queued = 0, paused = 0, done = 0, error = 0;
            for (Task t : tasks) {
                if (t.status == Task.RUNNING) running++;
                else if (t.status == Task.QUEUED) queued++;
                else if (t.status == Task.PAUSED) paused++;
                else if (t.status == Task.DONE) done++;
                else if (t.status == Task.ERROR) error++;
            }
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("jobs", jobs.size());                       // 状态表里挂着的 Job 数（应该 ≈ running）
            d.put("alive", alive);                            // 其中线程还活着的（>jobs 说明有僵尸没回收）
            d.put("conns", conns);                            // 当前存活 HTTP 连接总数（≫ threads×2 就是连接泄漏）
            d.put("cancel", cancel);                          // 已打取消标记还没退出的 Job
            d.put("threads", threads);                        // 每条任务用的并发线程数（设置里的「线程数」）
            d.put("running", running);                        // 正在下
            d.put("queued", queued);                          // 排队等串行位
            d.put("paused", paused);                          // 暂停
            d.put("done", done);                              // 已下完
            d.put("error", error);                            // 失败
            d.put("tick_on", tickerOn);                       // ticker 是否还在跑
            com.xunliu.downloader.log.Logx.perf(com.xunliu.downloader.log.Logx.INFO,
                    com.xunliu.downloader.log.LogEvents.POOL_STATE,
                    "池水位：Job " + d.opt("jobs") + "/活 " + alive + " · 连接 " + conns
                            + " · 跑 " + running + " 排 " + queued + " 暂停 " + paused, d);
        } catch (Throwable ignored) {
        }
    }

    private DownloadEngine(Context c) {
        this.app = c.getApplicationContext();
        this.threads = Prefs.threads(app);
        this.ghProxy = Prefs.accel(app);
        load();
        tickerOn = true;
        main.post(ticker);
    }

    public static synchronized DownloadEngine get(Context c) {
        if (instance == null) instance = new DownloadEngine(c);
        return instance;
    }

    public void setListener(Listener l) {
        this.listener = l;
    }

    public List<Task> getTasks() {
        return tasks;
    }

    public int getThreads() {
        return threads;
    }

    public void setThreads(int n) {
        threads = Math.max(1, Math.min(maxThreads, n));
        Prefs.setThreads(app, threads);
        save();
    }

    public boolean isGhProxy() {
        return ghProxy;
    }

    public void setGhProxy(boolean b) {
        ghProxy = b;
        Prefs.setAccel(app, b);
    }

    public void notifyChanged() {
        // 2.30.192：顺带喂一下顶部的下载进度岛。它自己节流，这里不用管频率。
        // 2.30.420：任意线程都会调到这里，任何一段抛异常都不能带走 App。
        try {
            DlPin.sync(app);
        } catch (Throwable ignored) {
        }
        final Listener l = listener;
        if (l != null) main.post(new Runnable() {
            @Override
            public void run() {
                try {
                    l.onChanged();
                } catch (Throwable e) {
                    try {
                        com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                                "dl.onchanged.guard", "页面刷新回调抛异常（已兜住）", e);
                    } catch (Throwable ignored) {
                    }
                }
            }
        });
    }

    /** 目标文件的父目录不存在就先建出来：ENOENT 有一半是它引起的。 */
    static void ensureParent(String path) {
        try {
            if (path == null) return;
            File f = new File(path);
            File p = f.getParentFile();
            if (p != null && !p.exists()) p.mkdirs();
        } catch (Throwable ignored) {
        }
    }

    /** 当前有没有可用网络（不是「连上 Wi-Fi 但没网」那种）。 */
    public boolean online() {
        try {
            android.net.ConnectivityManager cm =
                    (android.net.ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            android.net.Network n = cm.getActiveNetwork();
            if (n == null) return false;
            android.net.NetworkCapabilities cap = cm.getNetworkCapabilities(n);
            return cap != null && cap.hasCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET);
        } catch (Throwable e) {
            return true;
        }
    }

    private Boolean netWatched = null;

    /**
     * 上一次 {@link #findActive} 命中的依据（same-repo-name / same-source），只给 dl.dup 的 why 用。
     * findActive 与 addTask 都在主线程调用，不需要同步。
     */
    private String dupWhy = "";

    /** 网络回来时，把因为断网停在「没有网络」的任务自动接上。 */
    private void watchNetwork() {
        if (netWatched != null) return;
        try {
            android.net.ConnectivityManager cm =
                    (android.net.ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) {
                netWatched = false;
                return;
            }
            cm.registerDefaultNetworkCallback(new android.net.ConnectivityManager.NetworkCallback() {
                @Override
                public void onAvailable(android.net.Network network) {
                    // 2.30.477：系统回调跑在 ConnectivityManager 线程，start()/jobs/runningId 不是线程安全的，
                    // 必须切回主线程再续传，否则可能和用户点「继续」撞在一起超发 job。
                    main.post(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                resumeNetPaused();
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                }
            });
            netWatched = true;
        } catch (Throwable e) {
            netWatched = false;
        }
    }

    private void resumeNetPaused() {
        final List<Task> copy = new ArrayList<>(tasks);
        for (final Task t : copy) {
            if (t.status != Task.PAUSED) continue;
            if (t.error == null || !t.error.contains("没有网络")) continue;
            t.error = "";
            t.status = Task.RUNNING;
            start(t);
        }
        notifyChanged();
    }

    public File downloadDir() {
        File d = app.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS);
        if (d == null) d = new File(app.getFilesDir(), "Download");
        if (!d.exists()) d.mkdirs();
        return d;
    }

    // ---------------------------------------------------------------- 任务增删

    public Task addTask(String input) {
        return addTask(input, "");
    }

    /** repoFull：这条下载属于哪个仓库（owner/repo），装配时直接记下，装完就能精确回填「本机已安装」。 */
    public Task addTask(String input, String repoFull) {
        return addTask(input, repoFull, "");
    }

    /**
     * 带发布摘要的建任务入口（2.30.163）。
     *
     * @param sha256 发布方给的 SHA-256（小写 hex）；空串 = 这条没有摘要，下完只比大小
     */
    public Task addTask(String input, String repoFull, String sha256) {
        // 2.30.420：点「下载」到真正开跑中间任何一步出事（URL 怪异 / 目录不可写 / 磁盘满）
        // 以前会直接冒到 onClick 上闪退，现在记一条 crash 日志、返回 null，界面提示「加入失败」。
        try {
            Task t0 = addTask0(input, repoFull);
            if (t0 != null && sha256 != null && !sha256.isEmpty()
                    && (t0.sha256 == null || t0.sha256.isEmpty())) {
                t0.sha256 = sha256;
                save();
            }
            return t0;
        } catch (Throwable e) {
            try {
                com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                        "dl.add.guard", "建下载任务抛异常（已兜住）", e);
            } catch (Throwable ignored) {
            }
            return null;
        }
    }

    private Task addTask0(String input, String repoFull) {
        String url = normalize(input);
        String newName = nameFromUrl(url);
        // 问题1（2.10.0）：同一文件已经有任务在跑/暂停着 → 直接复用，不再新建第二个。
        // 20:38 那次 928ff09023 和 4208c25002 同时下同一份 zip，36 秒重叠、互抢带宽，
        // 两个 task 各切 3 次镜像才勉强下完（86s / 31s），而单任务能到 3.5 MB/s。
        // 2.16.4：去重口径从「同 URL」扩到「同仓库 + 同文件名」（见 findActive）——
        // 同一个文件从两条镜像、两个版本页点进来，URL 根本不一样，旧口径会建两个任务下两遍。
        String key = dedupeKey(repoFull, newName);
        dupWhy = "";
        Task dup = findActive(key, url);
        if (dup != null) {
            org.json.JSONObject dd = new org.json.JSONObject();
            try {
                dd.put("task", dup.id);                                    // 复用的那个任务 id
                dd.put("name", dup.name);                                  // 文件名
                dd.put("state", stateOf(dup, jobs.get(dup.id)));            // 它现在什么状态
                dd.put("done", dup.done);                                  // 已下字节
                dd.put("size", dup.size);                                  // 文件总大小，字节
                dd.put("pct", dup.size > 0 ? (int) (dup.done * 100 / dup.size) : 0);  // 百分比
                dd.put("repo", dup.repo == null ? "" : dup.repo);           // 属于哪个仓库
                // why：这次是按什么判成「同一个文件」的（same-repo-name = 同仓库同文件名，same-source = 同源地址）
                // 2.16.4 新增 same-repo-name：两条镜像 URL 不同但仓库+文件名相同，也算同一份
                dd.put("why", dupWhy.isEmpty() ? "same-source" : dupWhy);
                dd.put("key", key.isEmpty() ? "url" : key);                 // 命中的去重键（repo|name 或 url）
            } catch (Throwable ignored) {
            }
            com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.UX,
                    com.xunliu.downloader.log.LogEvents.DL_DUP, "已有同一文件的下载，复用任务 " + dup.id, dd);
            // 如果它是「暂停 / 失败」状态，说明用户这次就是要它继续 —— 顺手恢复
            if (dup.status == Task.PAUSED || dup.status == Task.ERROR) resume(dup);
            return dup;
        }
        Task t = new Task();
        t.id = UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        t.sourceUrl = url;
        t.repo = repoFull == null ? "" : repoFull;
        t.url = ghProxy ? proxied(url) : url;
        t.createdAt = System.currentTimeMillis();
        t.name = newName;
        t.dir = downloadDir().getAbsolutePath();
        t.path = new File(downloadDir(), uniqueName(t.name, t.id)).getAbsolutePath();
        tasks.add(0, t);
        notifyChanged();
        save();
        org.json.JSONObject ld = new org.json.JSONObject();
        try {
            ld.put("task", t.id);
            ld.put("repo", t.repo);
            ld.put("name", t.name);
            ld.put("proxy", ghProxy);
        } catch (Throwable ignored) {
        }
        com.xunliu.downloader.log.Logx.i(com.xunliu.downloader.log.Logx.UX, com.xunliu.downloader.log.LogEvents.DL_ADD, "新建下载 " + t.name, ld);
        start(t);
        return t;
    }

    /**
     * 找「同一文件、还没下完」的已有任务（去重用）。
     *
     * 判据（命中任一即可，另加两个硬条件：同一个下载目录、状态不是 DONE）：
     * <br>① **repo + name 相同**（2.16.4 新增）：同一个仓库的同一个文件名，不管是从哪条镜像、
     *        哪个版本页点进来的，都是同一份文件 —— 旧口径只比 URL，两条镜像就会各建一个任务；
     * <br>② 源地址完全相同（repo 为空的老任务只能靠这条）。
     *
     * 为什么不合并 DONE：下完的文件用户可能想再下一份（比如换了镜像想重试），那是新任务。
     * 为什么还比目录：同一个 URL 下到不同目录（比如用户改了下载目录）是两份东西，不该复用。
     *
     * 命中时把依据写进 {@link #dupWhy}（same-repo-name / same-source），dl.dup 的 why 直接用。
     * 线程：主线程调用（addTask 的调用方都在主线程）；只读内存里的 tasks。
     */
    private Task findActive(String key, String url) {
        String dir = downloadDir().getAbsolutePath();
        for (Task t : tasks) {
            if (t == null || t.status == Task.DONE) continue;
            String td = t.dir == null ? "" : t.dir.trim();
            if (!td.isEmpty() && !td.equals(dir)) continue;
            String src = t.sourceUrl == null ? "" : t.sourceUrl.trim();
            // ① 同仓库同文件名（key 为空说明这个任务没有仓库信息，退化成只比 URL）
            if (!key.isEmpty() && key.equals(dedupeKey(t.repo, t.name))) {
                dupWhy = "same-repo-name";
                return t;
            }
            // ② 同源地址（兜底：老任务、没有仓库信息的任务）
            if (url.equals(src)) {
                dupWhy = "same-source";
                return t;
            }
        }
        return null;
    }

    /**
     * 去重键：仓库（owner/repo）+ 文件名，都小写去空格。
     * 任一侧为空就返回空串 —— 调用方会退化成「只比 URL」的老口径，不会误合并。
     */
    private static String dedupeKey(String repo, String name) {
        String r = repo == null ? "" : repo.trim().toLowerCase(java.util.Locale.ROOT);
        String n = name == null ? "" : name.trim().toLowerCase(java.util.Locale.ROOT);
        if (r.isEmpty() || n.isEmpty()) return "";
        return r + "|" + n;
    }

    /** 现在是不是接在 Wi-Fi / 有线网络上。 */
    public boolean onWifi() {
        try {
            android.net.ConnectivityManager cm =
                    (android.net.ConnectivityManager) app.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return true;
            android.net.Network n = cm.getActiveNetwork();
            if (n == null) return false;
            android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
            return nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_WIFI);
        } catch (Throwable e) {
            return true;
        }
    }

    public void start(Task t) {
        if (jobs.containsKey(t.id)) return;
        if (Prefs.wifiOnly(app) && !onWifi()) {
            if (t.status != Task.PAUSED) {
                t.status = Task.PAUSED;
                t.error = "已开启「仅 Wi-Fi 下载」，连上 Wi-Fi 后点继续";
                notifyChanged();
                save();
            }
            return;
        }
        // 串行（2.10.0）：已经有任务在跑就排队，不再并发抢带宽
        if (jobs.size() >= MAX_RUNNING) {
            queue(t, "已有任务在下载，排队等待");
            return;
        }
        Long qa = queuedAt.remove(t.id);
        Job job = new Job(t);
        jobs.put(t.id, job);
        runningId = t.id;
        t.status = Task.RUNNING;
        t.error = "";
        if (qa != null) {
            // dl.queue（INFO，action:start）：排队结束、真正开跑，带等了多久
            try {
                org.json.JSONObject d = new org.json.JSONObject();
                d.put("task", t.id);                              // 任务 id
                d.put("name", t.name);                            // 文件名
                d.put("action", "start");                         // start = 从排队转成开跑
                d.put("wait_ms", System.currentTimeMillis() - qa); // 在队列里等了多久（毫秒）
                com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_QUEUE,
                        "排队结束，开始下载 " + t.name + " · 等了 " + (System.currentTimeMillis() - qa) + "ms", d);
            } catch (Throwable ignored) {
            }
        }
        main.removeCallbacks(ticker);
        main.post(ticker);
        pool.execute(job);
        notifyChanged();
    }

    /**
     * 把任务放进队列（status=QUEUED），并记一条 dl.queue。
     *
     * 为什么要有队列：并发两个任务同时换镜像、同时抢带宽，谁都下不动（见 MAX_RUNNING 的注释）。
     * 排队期间不动网络，等前一条结束（下完 / 暂停 / 失败）再自动开跑，见 {@link #startNext()}。
     */
    private void queue(Task t, String why) {
        if (t.status == Task.QUEUED) return;
        t.status = Task.QUEUED;
        t.error = why;
        queuedAt.put(t.id, System.currentTimeMillis());
        try {
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("task", t.id);                        // 任务 id
            d.put("name", t.name);                      // 文件名
            d.put("action", "wait");                    // wait = 进入排队
            d.put("ahead", jobs.size());                // 前面还有几个在执行
            d.put("by", runningId == null ? "" : runningId);  // 挡在前面的那个任务 id
            com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                    com.xunliu.downloader.log.LogEvents.DL_QUEUE,
                    "排队等待 " + t.name + " · 前面还有 " + jobs.size() + " 个任务", d);
        } catch (Throwable ignored) {
        }
        notifyChanged();
        save();
    }

    /**
     * 有任务结束（下完 / 暂停 / 失败 / 线程退出）后调一次：从队列里挑最早那个开跑。
     *
     * 线程：下载线程的 finally 里调用；start() 内部会 post 到主线程跑 ticker，本身线程安全。
     */
    private void startNext() {
        if (jobs.size() >= MAX_RUNNING) return;
        Task next = null;
        // tasks 是「新任务 add(0, t)」，所以从尾部往前找才是最早的那个
        for (int i = tasks.size() - 1; i >= 0; i--) {
            Task c = tasks.get(i);
            if (c != null && c.status == Task.QUEUED) {
                next = c;
                break;
            }
        }
        if (next == null) return;
        start(next);
    }

    public void pause(Task t) {
        Job j = jobs.get(t.id);
        if (j != null) {
            j.paused = true;
        } else if (t.status != Task.DONE) {
            queuedAt.remove(t.id);
            t.status = Task.PAUSED;
            notifyChanged();
            save();
        }
    }

    public void resume(Task t) {
        if (t.status == Task.DONE || jobs.containsKey(t.id)) return;
        start(t);
    }

    public void remove(Task t) {
        cancel(t, "remove");
    }

    /**
     * 取消一条下载并清理干净（用户删除 + 僵尸回收共用同一个出口）。
     *
     * 为什么单独有这个出口：2.12.0 之前 `remove()` 只做了「字段清空 + 删文件」三件事，
     * 但**没关连接、没释放 runningId、没打日志** —— 于是：
     *   ① 线程还在 in.read() 里挂着，继续往一个已经删掉的文件里写（或被 disconnect 后抛错再走一遍换线路）；
     *   ② runningId 还指着它，MAX_RUNNING=1 的队列永久堵死，后面排队的任务再也起不来；
     *   ③ 日志里只剩任务凭空消失，事后完全不知道为什么没了。
     *
     * 现在的顺序：先掐网络（置 cancelled/abort + disconnect 所有连接）→ 再摘任务 → 删半截文件 →
     * 释放串行位并放行队列 → 打一条 dl.cancel。
     *
     * @param t   要取消的任务
     * @param why 为什么取消（remove 用户删除 / orphan 僵尸回收 / user 用户主动取消）
     * @return true = 真的取消了一个任务（false = 任务本来就不在列表里）
     *
     * 线程：主线程调用（UI 删除、ticker 回收都在主线程）。
     */
    public boolean cancel(Task t, String why) {
        if (t == null) return false;
        Job j = jobs.get(t.id);
        boolean wasRunning = t.status == Task.RUNNING;
        String state = stateOf(t, j);
        // ① 先掐网络：让下载线程的下一次 read/connect 立刻抛异常退出，而不是继续往删掉的文件里写
        if (j != null) {
            j.cancelled = true;
            j.abort = true;
            for (HttpURLConnection c : j.conns) {
                try {
                    c.disconnect();
                } catch (Throwable ignored) {
                }
            }
        }
        // ② 摘任务 + 清状态表
        tasks.remove(t);
        rate.remove(t.id);
        queuedAt.remove(t.id);
        // 线程已经结束的直接把 Job 摘掉；还活着的交给它自己的 finally 去 remove（避免和线程抢）
        if (j == null || !j.alive()) jobs.remove(t.id);
        // ③ 删半截文件（已下完的也删：这个出口就是「用户不要了」）
        try {
            if (t.path != null) {
                deleteQuietly(new File(t.path));
                deleteQuietly(new File(t.path + ".part"));
            }
        } catch (Throwable ignored) {
        }
        // ④ 释放串行位 + 放行队列
        boolean freed = false;
        if (t.id.equals(runningId)) {
            runningId = null;
            freed = true;
        }
        // ⑤ 日志：这条任务是被谁、以什么状态取消的，下到哪了，线程还在不在
        try {
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("task", t.id);                                    // 任务 id
            d.put("name", t.name == null ? "" : t.name);             // 文件名
            d.put("state", state);                                  // 取消前的状态（running/stalled/orphan/zombie/...）
            d.put("why", why == null ? "" : why);                    // 为什么取消：remove / orphan / user
            d.put("done", t.done);                                  // 已下字节
            d.put("size", t.size);                                  // 总大小（字节）
            d.put("pct", t.size > 0 ? (int) (t.done * 100 / t.size) : 0);  // 百分比
            d.put("host", hostOf(t.url));                            // 取消时用的线路
            d.put("thread_alive", j != null && j.alive());           // 取消瞬间线程还在不在（false = 早就是僵尸了）
            if (j != null && j.flow != null) d.put("flowId", j.flow.id);   // 属于哪次下载（和 dl.* 串起来）
            com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.NET,
                    com.xunliu.downloader.log.LogEvents.DL_CANCEL,
                    "取消下载 " + (t.name == null ? t.id : t.name) + " · " + state
                            + (t.size > 0 ? " · " + (t.done * 100 / t.size) + "%" : "") + " · " + why, d);
        } catch (Throwable ignored) {
        }
        // 2.30.193：岛正显示的就是这条 → 立刻收掉。删任务时 notifyChanged 只来一次，
        // 要是正好被节流压掉，就再没有任何通知能把岛收走，它会卡在那条已删任务的进度上。
        DlPin.dropped(app, t);
        notifyChanged();
        save();
        if (wasRunning || freed) startNext();   // 串行位腾出来了，把队列里最早那条放出来
        return true;
    }

    /**
     * 僵尸回收：把「状态还在跑、下载线程却已经没了」的任务（orphan）收拾掉。
     *
     * 为什么必须有：MAX_RUNNING=1 的串行队列靠 `runningId` 放行下一条。只要有一条 orphan 卡在
     * RUNNING（线程被系统杀了 / 异常退出路径没走到 finally），runningId 就永远指着它，
     * 队列后面所有任务再也起不来 —— 表现就是「点了下载没反应，进度条一直不动」。
     *
     * 处理方式刻意保守：**不删任务、不删文件**，只把状态改成「已暂停」并写清原因，
     * 用户点继续就能从 done 处续传（比直接丢掉更符合直觉）；同时释放 runningId 放行队列。
     *
     * 线程：主线程（ticker 每轮开头调一次）。
     */
    private void reclaimOrphans() {
        boolean freed = false;
        try {
            // 2.30.476：tasks 是 CopyOnWriteArrayList、jobs 是 ConcurrentHashMap，直接迭代就是弱一致快照，
            // 以前每 500ms tick 都各复制一份 ArrayList（reclaimOrphans 白分配两次）。
            for (Task t : tasks) {
                if (t == null || t.status != Task.RUNNING) continue;
                if (jobs.containsKey(t.id)) continue;       // 线程还在，不是孤儿
                t.status = Task.PAUSED;
                t.error = "下载线程已丢失，点继续可续传";
                if (t.id.equals(runningId)) {
                    runningId = null;
                    freed = true;
                }
                logState(t, null, "paused", "下载线程已丢失（孤儿任务，已自动回收并暂停）", "ticker");
            }
            // ② 反向僵尸：任务状态已经停了（暂停/失败/完成），下载线程却还在跑。
            //    它不会占 runningId，但会一直握着连接、往文件里写 —— 用户再点「继续」就是两条线程写同一个文件。
            //    以前这里只报不处理，现在直接掐：置 abort + disconnect，然后把 job 摘掉。
            for (String id : jobs.keySet()) {
                Job j = jobs.get(id);
                Task t = null;
                for (Task x : tasks) {
                    if (x != null && x.id.equals(id)) {
                        t = x;
                        break;
                    }
                }
                boolean stopped = t == null || t.status != Task.RUNNING;
                if (!stopped) continue;
                if (j == null || !j.alive()) {
                    jobs.remove(id);      // 线程已经结束，只是没摘干净
                    continue;
                }
                j.cancelled = true;
                j.abort = true;
                for (HttpURLConnection c : j.conns) {
                    try {
                        c.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
                jobs.remove(id);
                if (t != null) {
                    logState(t, null, "zombie", "状态已停但下载线程还在跑（已强制收工并断开连接）", "ticker");
                }
            }
            // runningId 指向一个已经不存在的任务：直接放掉（否则队列永远等一个不会来的「收工」）
            if (runningId != null && !jobs.containsKey(runningId)) {
                runningId = null;
                freed = true;
            }
        } catch (Throwable ignored) {
        }
        if (freed) {
            notifyChanged();
            save();
            startNext();
        }
    }

    public void pauseAll() {
        for (Task t : tasks) {
            if (t.status == Task.RUNNING) {
                pause(t);
            } else if (t.status == Task.QUEUED) {
                // 排队中的也要一起停，否则「全部暂停」之后前一条退出会把排队那条自动放出来
                t.status = Task.PAUSED;
                t.error = "全部暂停";
                queuedAt.remove(t.id);
            }
        }
        notifyChanged();
        save();
    }

    public void resumeAll() {
        for (Task t : tasks) {
            if (t.status == Task.PAUSED || t.status == Task.ERROR) resume(t);
        }
    }

    /** 同时下载任务数（设置页「最多同时下载任务数」）。1-3，默认 1。 */
    public void setMaxRunning(int n) {
        MAX_RUNNING = Math.max(1, Math.min(3, n));
    }

    /**
     * 释放未完成任务占的临时文件（断点数据），已完成的一律不动。
     * 语义：删文件 + 进度归零（chunkDone=null），下次「继续」从头下，而不是从半截文件续传。
     * 返回释放的字节数。线程：主线程调用（只是删文件 + 改字段）。
     */
    public long releaseTemp() {
        long freed = 0;
        for (Task t : tasks) {
            if (t == null || t.status == Task.DONE) continue;
            if (t.path == null || t.path.trim().isEmpty()) continue;
            try {
                File f = new File(t.path);
                if (f.exists()) {
                    freed += f.length();
                    deleteQuietly(f);
                }
                File p = new File(t.path + ".part");
                if (p.exists()) {
                    freed += p.length();
                    deleteQuietly(p);
                }
            } catch (Throwable ignored) {
            }
            t.done = 0;
            t.chunkDone = null;
            t.chunkSize = 0;
            if (t.status == Task.RUNNING) t.status = Task.PAUSED;
        }
        notifyChanged();
        save();
        return freed;
    }

    public void clearFinished() {
        try {
            // 2.30.460：原来在 for-each 里直接 tasks.remove(t)，第一下就抛
            // ConcurrentModificationException，被 catch 吞掉后只删掉第一条、也没 save() ——
            // 点「清空完成」看着没反应，重启后已完成项还全回来。改成 Iterator 正常摘。
            java.util.Iterator<Task> it = tasks.iterator();
            while (it.hasNext()) {
                Task t = it.next();
                if (t != null && t.status == Task.DONE) it.remove();
            }
            notifyChanged();
            save();
        } catch (Throwable e) {
            try {
                com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                        "dl.clear.guard", "清完成项抛异常（已兜住）", e);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 一键清空下载目录（用户明确点「清空下载目录」才会走到这里，UI 层必须先二次确认）。
     *
     * 顺序：先把队列里所有任务撤掉（跑着的会 disconnect、删半截，并释放串行位），
     * 再把这个目录里的文件与子目录（含「迅流输出/反编译源码」）一起删掉，
     * 最后把任务列表写盘。目录本身保留，下次下载直接复用。
     *
     * @return 释放的字节数
     */
    public long wipeDownloadDir() {
        long freed = 0;
        File dir = downloadDir();
        java.util.List<Task> all = new java.util.ArrayList<>(tasks);
        for (Task t : all) {
            try {
                cancel(t, "wipe");
            } catch (Throwable ignored) {
            }
        }
        tasks.clear();
        try {
            rate.clear();
            queuedAt.clear();
            jobs.clear();
            runningId = null;
        } catch (Throwable ignored) {
        }
        File[] fs = dir == null ? null : dir.listFiles();
        if (fs != null) {
            for (File f : fs) {
                if (f == null) continue;
                try {
                    freed += f.isDirectory() ? dirLen(f) : f.length();
                } catch (Throwable ignored) {
                }
                deleteQuietly(f);
            }
        }
        notifyChanged();
        save();
        return freed;
    }

    /** 目录总字节（递归）。 */
    private static long dirLen(File d) {
        if (d == null || !d.exists()) return 0;
        long n = 0;
        File[] fs = d.listFiles();
        if (fs != null) {
            for (File f : fs) n += f.isDirectory() ? dirLen(f) : f.length();
        }
        return n;
    }

    public int runningCount() {
        int n = 0;
        for (Task t : tasks) if (t.status == Task.RUNNING) n++;
        return n;
    }

    public long downloadedTotal() {
        long n = 0;
        for (Task t : tasks) n += Math.max(0, t.done);
        return n;
    }

    // ---------------------------------------------------------------- 任务线程

    private class Job implements Runnable {
        final Task t;
        final java.util.List<String> lines;
        /**
         * 2.30.15：**测过速且真的能出字节**的线路池（speedProbe 收尾时填）。
         *
         * 为什么要它：2.30.14 跨线路分片直接拿 lines 全集 idx % size 轮转，把块扔给
         * 没测过的死线（cdn.gh-proxy.org 这种 21.8KB/s 的），整任务被拖成龟速 ——
         * 这是我自己造的回归。跨线路只允许在「验过活」的小池子里轮转，除此一律单线。
         */
        volatile java.util.List<String> gauge;
        /**
         * 2.30.18：每条下载线程的实时快照（给下载页画「线程 N · 本块 x/y · 累计 z」明细）。
         * null = 这条任务没在跑分片。UI 每 500ms 读一次，只读不写。
         */
        volatile java.util.List<ThreadView> views;
        /**
         * 这一次下载的 flow（使用性日志流）。开始一条 flow.download.start，
         * 结束（完成 / 失败 / 暂停）时由 logOk / fail 补一条 flow.download.end。
         * 线程：只在下载线程里用。
         */
        final com.xunliu.downloader.log.Trace.Flow flow;
        int lineIdx = 0;
        volatile boolean paused = false;
        volatile boolean cancelled = false;
        volatile boolean abort = false;

        /** 单线程降级（排障开关 Prefs.dlSingle）：n=1、不带 Range、普通 GET。 */
        final boolean single;

        /** 这条任务当前开着的连接：卡住时由主线程 watchStall() 主动 disconnect()。 */
        final java.util.List<HttpURLConnection> conns =
                new java.util.concurrent.CopyOnWriteArrayList<>();
        /** 最后一次真正收到字节的时刻（任何一条分片线程读到数据都会刷新它）。 */
        volatile long lastByteAt = System.currentTimeMillis();
        volatile long lastKickAt = 0;
        /** 这次 abort 是不是「10 秒没数据被主动掐断」——是的话优先同线路重连，不急着换线路。 */
        volatile boolean stalled = false;
        volatile String lastErr = "";
        /** 同一条线路已经重连续传了几次（换线路或成功后清零）。 */
        int sameLineRetry = 0;

        /** 这次「尝试」开始的时刻（每轮循环 / 每次重连都会重置）。 */
        volatile long connAt = System.currentTimeMillis();
        /** 上次打 dl.stall 的时刻（同一段卡住 20 秒内只记一条）。 */
        volatile long stallLoggedAt = 0;
        /**
         * 这条**线路**开始尝试的时刻 + 那一刻的 done。
         *
         * 和 connAt/connDone 的区别：connAt/connDone 每轮（包括同线路重连）都会重置，
         * 所以「每次重连都把 10 秒零进展计时清零」会让换线路被无限推迟（2.11.0 日志里第一跳卡了 47.5 秒）。
         * lineAt/lineDone 只在**换线路**和**真正有进展**时更新，同线路重连不动它 ——
         * 于是「连续零进展累计 ≥ 宽限期」就直接换镜像，不会被重连重置。
         */
        volatile long lineAt = System.currentTimeMillis();
        volatile long lineDone = 0;
        /**
         * 这条任务**跨线路**的「一个字节都没涨」起点（2.16.0）。
         *
         * lineAt 每次换线路都会重置（那是「这条线路卡多久」，用来决定换不换），
         * 于是「12 条线路每条各给 5 秒，累计白等 60 秒」在旧逻辑里永远判不出来 ——
         * 用户看到的就是「一直转圈，也不失败也不动」。
         * 这个锚点只在 done 真涨时清零，配合 ZERO_FAIL_MS 做兜底：累计零进展超时就判失败。
         */
        volatile long deadSince = 0;
        /** 这次下载已经换过几条线路（失败文案里带上，用户/日志一眼看出试过多少条）。 */
        volatile int hops = 0;
        /**
         * 前几条线路已经测过速（0 = 没测）。
         *
         * 用来给 dl.hop 标 blind：候选线路有十几条，测速只覆盖最前面几条，之后换过去的都没测过，
         * 换过去能不能跑完全看运气 —— 日志里必须能区分「按测速结果换」和「盲切」。
         */
        volatile int probedN = 0;
        /** 这次「尝试」开始时的已下字节，用来判断「这条新连接有没有下到东西」。 */
        volatile long connDone = 0;
        /** true = 这次 abort 不要原地重连，直接换下一条镜像（新连接 10 秒零进展时置位）。 */
        volatile boolean hopNow = false;
        /** true = 当前这条连接是「刚换镜像」建起来的（宽限期用 HOP_GRACE_MS，比首跳的 10 秒短）。 */
        volatile boolean hopFresh = false;
        // 2.30.163：3 → 2。同一条线连续两次「零进展被掐」就换线，不跟抖动死磕。
        // GitApps 1.8 的原话是 switch when primary domain jitters —— 主域抖动要早切，
        // 现在这条线已经证伪两次（不是偶发一次），再守一轮只是多浪费 10 秒。
        static final int MAX_SAME_RETRY = 2;

        /**
         * 跑这条下载的线程（run() 第一行记下来的）。
         *
         * 谁用：{@link #logTaskStates} 打开下载页时判断「线程还在不在」——
         * 状态说 running、线程却已经结束，就是「僵尸任务」，日志里能直接看出来。
         */
        volatile Thread thread;
        /** 线程名（如 pool-7-thread-2），线程结束后也能显示，方便和 dl.progress 的 th 对上。 */
        volatile String threadName = "";

        /** 下载线程还活着吗（没启动 / 已结束都算 false）。 */
        boolean alive() {
            Thread th = thread;
            return th != null && th.isAlive();
        }

        /** 多久没收到新字节了（毫秒）。 */
        long idleMs() {
            return System.currentTimeMillis() - lastByteAt;
        }

        /**
         * 下载线程现在停在哪几行（栈顶 4 帧，用 " <- " 连起来）。
         *
         * 用来区分三种「卡住」：
         *   1. 停在 SocketInputStream.read / readBytes → 真的在等数据（网络/镜像不吐数据）；
         *   2. 停在 FileOutputStream.write / RandomAccessFile.write → 在写盘（存储慢）；
         *   3. 线程已经不在了 → 抛异常退出或被系统杀了，日志只能是空。
         */
        String stackTop() {
            Thread th = thread;
            if (th == null) return "还没启动";
            StackTraceElement[] st = th.getStackTrace();
            if (st == null || st.length == 0) return th.isAlive() ? "取不到栈" : "线程已结束";
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < st.length && i < 4; i++) {
                if (i > 0) sb.append(" <- ");
                sb.append(st[i].getClassName());
                sb.append('.').append(st[i].getMethodName());
                sb.append(':').append(st[i].getLineNumber());
            }
            return sb.toString();
        }

        Job(Task t) {
            this.t = t;
            this.single = Prefs.dlSingle(app);
            // 旧版本可能把 Release 资产存成了 TUNA / jsDelivr 地址（这些站点不代理 Release，
            // 会 403）。这里先还原成 github.com 原始地址，再重新选线路，断点续传才能接上。
            String base = Mirrors.unwrap((t.sourceUrl != null && !t.sourceUrl.isEmpty()) ? t.sourceUrl : t.url);
            if (!base.isEmpty() && !base.equals(t.url) && t.sourceUrl != null && !t.sourceUrl.isEmpty()) {
                t.sourceUrl = base;
            }
            List<String> cand = Mirrors.candidates(app, base, ghProxy);
            if (t.needAuth || Mirrors.hasSecret(base)) {
                // 私有仓库 / URL 里带 access_token（Gitee zipball）：认证信息不能经过第三方中转，
                // 只保留直连地址（2.23.6）
                List<String> direct = new ArrayList<>();
                for (String u : cand) if (!Mirrors.isProxyUrl(u)) direct.add(u);
                if (!direct.isEmpty()) cand = direct;
            }
            // 并行抢跑：缓存命中就直接用上次最快的线路，没命中就探测一轮（最多 3 秒）
            java.util.List<String> picked = Mirrors.fastPick(app, cand);
            if (picked == null) picked = new ArrayList<>();
            if (picked.isEmpty()) picked.add(t.url);
            this.lines = picked;
            // 这次下载的 flowId 在这里生成（只生成、不绑定、不写日志）。
            // 构造函数是在主线程跑的，flow.start 日志放到下载线程 run() 的第一件事再打：
            // 这样 th 是真实下载线程，且它是这个 flowId 下的第一条日志，顺序不会乱。
            this.flow = com.xunliu.downloader.log.Trace.begin("下载 " + t.name);
        }

        /**
         * 主线程每 500ms 调一次：连续 STALL_KICK_MS 没有新字节，就主动把连接掐掉。
         *
         * 为什么不等它自己恢复：日志里 18:42:26 之后 done 卡在 9043968、8 条 dl.progress
         * speed:0、dl.stall 35 秒，一直到 18:42:44 才自己缓过来 —— 这段时间完全白等。
         * disconnect() 会让阻塞在 in.read() 的线程立刻抛异常，run() 那边看到 stalled 就走
         * 「同线路重连 + Range 续传」，从 t.done 接着下。
         */
        void watchStall(long now) {
            // ① 新连接 10 秒一个字节都没下 → 不再原地重连，直接换下一条镜像。
            //    判断依据是「这次尝试开始时的 done」和现在的 done 一样，而不是 lastByteAt：
            //    有些服务器会一直吐几个字节吊着，lastByteAt 一直刷新，但总量几乎不涨。
            // 有进展：刷新这条线路的锚点（lineAt/lineDone），并把「刚换镜像」的宽限标记清掉（回到 10 秒）
            // 注意这里**不碰** connAt/connDone —— 同线路重连会把那两个重置，用它判零进展就会
            // 被「重连一次、计时重来」无限推迟（2.11.0 第一跳卡了 47.5 秒就是这么来的）。
            if (t.done != lineDone) {
                lineDone = t.done;
                lineAt = now;
                hopFresh = false;
                deadSince = 0;          // 有进展：累计零进展清零
            } else if (deadSince == 0) {
                deadSince = now;        // 刚开始零进展：记下起点
            }
            // ② 兜底：**跨线路累计**零进展超过 ZERO_FAIL_MS 就直接失败。
            //    为什么要有这一条：换线路把 lineAt 重置了，12 条线路每条各等 5~10 秒，
            //    累计能白等一两分钟而任务永远「在跑」。宁可报失败让用户重试，也别假装还在下。
            if (t.status == Task.RUNNING && deadSince > 0 && now - deadSince >= ZERO_FAIL_MS) {
                t.status = Task.ERROR;
                t.error = "连续 " + (ZERO_FAIL_MS / 1000) + " 秒没收到任何数据（已换 " + hops + " 条线路）";
                abort = true;
                long[] tm = meta.get(t.id);       // 任务起点，只为了算 task_ms（和 dl.hop 的 elapsed_ms 同起点）
                for (HttpURLConnection c : conns) {
                    try {
                        c.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
                try {
                    org.json.JSONObject d = new org.json.JSONObject();
                    d.put("task", t.id);                    // 任务 id
                    if (raced != null && !raced.isEmpty()) d.put("race", raced);   // 赛跑赢家摘要（见 Mirrors.RaceResult.brief）
                d.put("done", t.done);                  // 已下字节
                    d.put("size", t.size);                  // 总大小
                    d.put("zero_ms", now - deadSince);      // 跨线路累计零进展多久（毫秒）
                    d.put("hops", hops);                    // 本次一共换了几次线路（本 Job 的计数）
                    d.put("host", hostOf(t.url));           // 最后卡在哪个线路
                    d.put("flowId", flow.id);               // 属于哪次下载
                    d.put("task_ms", tm == null ? -1 : now - tm[0]);  // 任务总时长（毫秒），和 dl.hop 同起点
                    d.put("retryable", true);               // true = 这种失败重试有意义（界面给「重试」，引擎也会自动重试一次）
                    com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                            com.xunliu.downloader.log.LogEvents.DL_FAIL,
                            "累计零进展 " + ((now - deadSince) / 1000) + " 秒，判失败 · " + t.name, d);
                } catch (Throwable ignored) {
                }
                // 30 秒后自动重试一次（用户没点也没关系；点了/删了就不动它）
                scheduleRetry(t, "zero_progress");
                return;
            }
            final long grace = hopFresh ? HOP_GRACE_MS : NEW_CONN_GRACE_MS;
            if (t.status == Task.RUNNING && now - lineAt >= grace && !hopNow) {
                hopNow = true;
                stalled = false;
                abort = true;
                lastKickAt = now;
                // 断掉可能已经建好的连接（探测阶段没有连接就什么都不做）
                for (HttpURLConnection c : conns) {
                    try {
                        c.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
                try {
                    org.json.JSONObject d = new org.json.JSONObject();
                    d.put("task", t.id);                     // 任务 id
                    d.put("done", t.done);                   // 已下字节（这条连接一个字节都没加）
                    d.put("size", t.size);                   // 文件总大小，字节
                    d.put("host", hostOf(t.url));            // 卡住的这条线路
                    // 三个时长同屏给出，量纲一次说清（2.16.4）：
                    //   conn_ms  = 这条连接开了多久（= elapsed_ms，历史字段保留）
                    //   line_ms  = 这条**线路**连续零进展多久（不因重连重置，判定用的就是它）
                    //   task_ms  = 这次下载一共跑了多久（与 dl.hop 的 elapsed_ms 同一起点，conn_ms 一定 ≤ 它）
                    long[] tm = meta.get(t.id);
                    d.put("elapsed_ms", now - connAt);       // 这条连接开了多久（毫秒；= conn_ms）
                    d.put("conn_ms", now - connAt);          // 同上，名字更直白（2.16.4）
                    d.put("task_ms", tm == null ? -1 : now - tm[0]);  // 任务总时长，毫秒（-1 = 还没记起点）
                    d.put("line_ms", now - lineAt);          // 这条**线路**连续零进展多久（不因重连重置，判定用的就是它）
                    d.put("reconn", sameLineRetry);          // 这条线路上已经重连过几次
                    d.put("zero_progress", true);            // true = 这条连接一点进展都没有
                    d.put("grace_ms", grace);                // 这次的宽限期：换镜像后 5000，首跳 10000
                    d.put("hop_fresh", hopFresh);            // true = 这条是刚换镜像建的连接
                    d.put("flowId", flow.id);                // 属于哪次下载
                    com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                            com.xunliu.downloader.log.LogEvents.DL_STALL,
                            "线路零进展 " + ((now - lineAt) / 1000) + " 秒（宽限 " + (grace / 1000) + "s），换线路 · " + t.name, d);
                } catch (Throwable ignored) {
                }
                return;
            }
            if (conns.isEmpty()) return;          // 还没开始读数据（探测阶段）不掐
            if (now - lastByteAt < STALL_KICK_MS) return;
            if (now - lastKickAt < KICK_MIN_GAP) return;
            lastKickAt = now;
            stalled = true;
            int n = conns.size();
            for (HttpURLConnection c : conns) {
                try {
                    c.disconnect();
                } catch (Throwable ignored) {
                }
            }
            try {
                org.json.JSONObject d = new org.json.JSONObject();
                d.put("task", t.id);
                d.put("done", t.done);
                d.put("size", t.size);
                d.put("idle", now - lastByteAt);
                d.put("conns", n);
                d.put("host", hostOf(t.url));
                d.put("retry", sameLineRetry);
                d.put("mode", Prefs.dlSingle(app) ? "single" : "chunk");
                d.put("flowId", flow.id);   // 主线程没有绑定 flow，这里显式带上，方便和下载日志串起来
                com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_RECONNECT, "10 秒无数据，主动断开重连 · " + t.name, d);
                // fallback.retry（WARN）：同一条线路的第几次重连、为什么、卡了多久、下到哪
                org.json.JSONObject fd = new org.json.JSONObject();
                fd.put("attempt", sameLineRetry + 1);          // 第几次重试（1 开始）
                fd.put("reason", "idle " + (now - lastByteAt) + "ms"); // 原因：多久没收到数据
                fd.put("done", t.done);                        // 已下字节（续传起点）
                fd.put("host", hostOf(t.url));                 // 当前线路域名
                fd.put("conns", n);                            // 被掐掉的连接数
                fd.put("flowId", flow.id);                     // 属于哪次下载（主线程没有绑定，显式带上）
                com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.FALLBACK_RETRY,
                        "重连续传 " + t.name + " · 第 " + (sameLineRetry + 1) + " 次", fd);
            } catch (Throwable ignored) {
            }
        }

        /** 下载线程里每 5 秒记一条 dl.progress（不再占用主线程；日志里能看到 th 是下载线程）。 */
        void logProgress() {
            try {
                long now = System.currentTimeMillis();
                int pctNow = t.size > 0 ? (int) (t.done * 100 / t.size) : 0;
                long[] p = plog.get(t.id);
                if (p == null) {
                    // 第一个采样点：先登记，不落盘（等 2 秒或涨 15% 再说）
                    plog.put(t.id, new long[]{now, t.done, pctNow});
                    return;
                }
                // 打点条件：每 2 秒一条，或进度涨了 15 个百分点（快下载也能看到过程）
                boolean timeUp = now - p[0] >= PROGRESS_MS;
                boolean pctJump = pctNow - p[2] >= PROGRESS_PCT_STEP;
                if (!timeUp && !pctJump) return;
                p[0] = now;
                p[1] = t.done;
                p[2] = pctNow;
                long[] m = meta.get(t.id);
                org.json.JSONObject d = new org.json.JSONObject();
                d.put("task", t.id);
                d.put("done", t.done);
                d.put("size", t.size);
                d.put("pct", t.size > 0 ? (int) (t.done * 100 / t.size) : 0);
                // 速度：没算出来就不写这个字段（2.10.0）。
                // 以前写 speed:0，看不出「是刚换线路还没采样」还是「真的 0 字节/秒」；
                // 缺字段 = 这次没有有效采样（刚切换镜像 / 首个采样点）。
                if (t.speed > 0) d.put("speed", t.speed);
                d.put("ms", m == null ? 0 : now - m[0]);
                d.put("host", hostOf(t.url));
                d.put("mode", Prefs.dlSingle(app) ? "single" : "chunk");
                d.put("th", Thread.currentThread().getName());   // 实际下载线程名（如 pool-7-thread-2）
                com.xunliu.downloader.log.Logx.i(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_PROGRESS, "下载中 " + pctText(t), d);
            } catch (Throwable ignored) {
            }
        }

        /** VPN（tun）是否在拦流量：拦的话所有应用一起慢，与代码无关，必须能从日志里一眼看出来。 */
        private boolean vpnActive() {
            try {
                android.net.ConnectivityManager cm = (android.net.ConnectivityManager)
                        app.getSystemService(Context.CONNECTIVITY_SERVICE);
                android.net.Network n = cm.getActiveNetwork();
                if (n == null) return false;
                android.net.NetworkCapabilities nc = cm.getNetworkCapabilities(n);
                return nc != null && nc.hasTransport(android.net.NetworkCapabilities.TRANSPORT_VPN);
            } catch (Throwable e) {
                return false;
            }
        }

        /** dl.pick：候选线路清单（前 3 条域名）+ 当前用的是第几条。纯日志，不影响下载。 */
        /** 赛跑赢家摘要（写进 dl.pick 的 race 字段；空 = 没跑赛跑）。 */
        private String raced = "";

        /**
         * 2.30.162：下载线程里先跑一轮线路赛跑，赢家提到最前面。
         *
         * <p>照参考软件 GitApps v1.8 的 "10 lines race and the fastest becomes the
         * multi-thread main line"：以前是 {@link Mirrors#fastPick} 按缓存排序、单挑第一条，
         * 排错了整段都得慢。现在最多等 {@link Mirrors#RACE_TIMEOUT_MS}，让 n 条同抢同一段
         * 96KB，谁先跑够谁当主线 —— 慢线不用等它超时，它压根跑不完。
         *
         * <p>只在分片模式且候选 ≥2 条时跑；单线程 / 大小未知 / 私有仓库（候选已被过滤成 1 条）直接跳过。
         * 最坏阻塞 3.5 秒，跑在下载线程，不碰主线程。
         */
        private void raceLine() {
            try {
                if (single || t.unknownSize || t.size <= 0) return;
                if (lines == null || lines.size() < 2) return;
                Mirrors.RaceResult r = Mirrors.raceLines(app, lines,
                        Mirrors.RACE_N, Mirrors.RACE_BYTES, Mirrors.RACE_TIMEOUT_MS);
                if (r == null || r.url == null || r.url.isEmpty()) return;
                raced = r.brief();
                // 赢家提到第一位，其余保持原来的相对顺序
                if (lines.remove(r.url)) lines.add(0, r.url);
                lineIdx = 0;
            } catch (Throwable ignored) {
            }
        }

        private void logPick() {
            try {
                org.json.JSONObject d = new org.json.JSONObject();
                d.put("n", lines.size());
                StringBuilder sb = new StringBuilder();
                for (int i = 0; i < lines.size() && i < 3; i++) {
                    if (i > 0) sb.append(" > ");
                    sb.append(hostOf(lines.get(i)));
                }
                d.put("order", sb.toString());
                d.put("rel", Mirrors.isReleaseAsset(t.sourceUrl == null || t.sourceUrl.isEmpty()
                        ? t.url : t.sourceUrl));
                d.put("src", hostOf(t.sourceUrl == null || t.sourceUrl.isEmpty() ? t.url : t.sourceUrl));
            // 2.30.17：这次下载到底是在什么网络形态下跑的 —— 排查「为什么同接口别人快」时第一眼看这里
            d.put("sys_proxy", Mirrors.proxySummary(app));   // "" = 直连；global:/pac: = 有系统代理（我们现在强制 NO_PROXY）
            d.put("vpn", vpnActive() ? 1 : 0);               // 1 = 有 VPN tun 在拦（所有应用都受影响，不只是我们）
            d.put("net", onWifi() ? "wifi" : "mobile");
                d.put("done", t.done);
                com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_PICK, "候选线路 " + lines.size() + " 条", d);
            } catch (Throwable ignored) {
            }
        }

        String currentUrl() {
            if (lines.isEmpty()) return t.url;
            return lines.get(Math.min(lineIdx, lines.size() - 1));
        }

        @Override
        public void run() {
            // ⓪ 先把「我是哪条线程」记下来：以后打开下载页时靠它判断线程是否还活着
            thread = Thread.currentThread();
            threadName = thread.getName();
            // ① 把这条任务的 flowId 绑到当前下载线程：下面的 dl.pick / dl.route / dl.progress / dl.ok
            //    都会自动带 d.flowId，能和 flow.download.end 串起来（traceId 仍固定是根会话）。
            com.xunliu.downloader.log.Trace.attach(flow.id);
            // ② flow.download.start：这个 flow 的第一条日志
            try {
                org.json.JSONObject d = new org.json.JSONObject();
                d.put("task", t.id);                                     // 任务 id（界面上的那条任务）
                d.put("name", t.name);                                   // 文件名
                d.put("repo", t.repo == null ? "" : t.repo);              // 属于哪个仓库
                d.put("host", hostOf(this.lines.isEmpty() ? t.url : this.lines.get(0))); // 第一条线路的域名
                d.put("lines", this.lines.size());                        // 一共几条候选线路
                d.put("resumeFrom", t.done);                              // 续传起点字节（0 = 全新开始）
                d.put("size", t.size);                                    // 文件总大小，字节
                d.put("mode", single ? "single" : "chunk");               // 单线程 / 分片
                com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.FLOW_DOWNLOAD_START,
                        "开始下载 " + t.name, d);
            } catch (Throwable ignored) {
            }
            // 记录本次启动的起点：dl.ok / dl.progress 的耗时与均速都从这里算
            meta.put(t.id, new long[]{System.currentTimeMillis(), t.done, 0});
            plog.remove(t.id);
            boolean doneLogged = false;
            try {
                if (!online()) {
                    t.status = Task.PAUSED;
                    t.error = "没有网络：连上网络后会自动继续";
                    // dl.state（WARN）：这里以前只改状态不写日志，日志里就「悄悄停了」
                    logState(t, this, "paused", "没有网络，等网络恢复后自动继续", "exit");
                    watchNetwork();
                    notifyChanged();
                    return;
                }
                // 首跳测速：前 3 条线路各拉 96KB 比速度，选最快的（顺便拿到文件大小）
                boolean picked = lines.size() > 1 && speedProbe();
                if (!picked && t.size <= 0 && !probeAny()) {
                    // 探测失败：probeAny 里已经把 status 改成 ERROR，但没写日志 → 这里补一条
                    logState(t, this, "failed", "取不到文件信息：" + (t.error == null ? "" : t.error), "exit");
                    return;
                }
                // 2.30.22：分段能力用实测说话 —— 对当前线路发 3 个带 Range 的小请求（头 1KB / 尾 1KB / 第二块首 1KB），
                // 三个都回 206 才算能分段。猜 header、猜状态码都不靠谱：云主机上实测 ghproxy.vip / edgeone /
                // gh-proxy.org / hk.gh-proxy.org / ghproxy.net 对 bytes=0-0 全部回 206，服务器本身是支持 Range 的。
                if (!Prefs.dlSingle(app) && t.size > BLOCK_MIN_SIZE) {
                    t.ranged = verifyRanged(t);
                    if (!t.ranged && lines.size() > 1) {
                        // 这条线实测不分段：换一条再从测速池里挑，挑到能分段的就走多线程
                        int keep = lineIdx;
                        String keepUrl = t.url;
                        probeAny();
                        t.ranged = verifyRanged(t);
                        if (t.ranged) {
                            // 换了线路：原来的测速池不一定包含它，也别把「刚换成这条」的速度优势摊给没验证的线
                            gauge = new java.util.ArrayList<>();
                            if (t.url != null) gauge.add(t.url);
                        }
                        if (!t.ranged && t.url != null && !t.url.equals(keepUrl)) {
                            // 换来的线也不分段、还更慢：退回原来最快的单连接
                            lineIdx = keep;
                            t.url = keepUrl;
                        }
                    }
                }
                if (t.chunkDone == null) initChunks(t);
                else if (t.size > 0) {
                    // 2.30.12：块规划改由大小决定。老版本存下来的 chunkDone 是「片数=线程数」时代的
                    // 下标，直接拿来续传会写错位置（进度涨、文件坏）。口径不符就弃旧重下，宁可慢一次。
                    long expectBlock = planChunkSize(t.size);
                    long expectN = (t.size + expectBlock - 1) / expectBlock;
                    if (t.chunkSize != expectBlock || t.chunkDone.length != expectN) {
                        t.chunkDone = null;
                        t.chunkSize = 0;
                        t.done = 0;
                        initChunks(t);
                    }
                }

                if (t.path == null || t.path.trim().isEmpty()) {
                    t.dir = downloadDir().getAbsolutePath();
                    t.path = new File(downloadDir(), uniqueName(t.name, t.id)).getAbsolutePath();
                }
                ensureParent(t.path);
                File f = new File(t.path);
                RandomAccessFile raf = new RandomAccessFile(f, "rw");
                if (raf.length() != t.size) raf.setLength(t.size);
                raf.close();

                // 2.30.162：先赛跑一轮，再记「选了哪些线路」——记的就是赛跑之后的真实顺序
                raceLine();
                logPick();

                // 线路锚点：本次下载第一次尝试从这一刻算起（之后只在「换线路」和「真正有进展」时更新）
                lineAt = System.currentTimeMillis();
                lineDone = t.done;
                int guard = 0;
                // 每条线路最多再重连 MAX_SAME_RETRY 次，所以总轮次要放宽
                final int maxGuard = lines.size() * (MAX_SAME_RETRY + 1) + 2;
                while (guard++ < maxGuard) {
                    if (cancelled) return;
                    t.url = currentUrl();
                    abort = false;
                    hopNow = false;                       // 上一轮留下的「立刻换线路」标志不要带到这一轮
                    lastByteAt = System.currentTimeMillis();
                    connAt = System.currentTimeMillis();   // 这条新连接从这一刻开始计时
                    connDone = t.done;                    // 起点字节数（10 秒后还一样 = 零进展）
                    boolean complete = runChunks();
                    if (cancelled) return;
                    if (paused) {
                        t.status = Task.PAUSED;
                        // flow.download.end（INFO）：用户按了暂停，这次没下完，记下停在哪
                        flow.end(com.xunliu.downloader.log.LogEvents.FLOW_DOWNLOAD_END, false,
                                bytesInfo(t), "已暂停");
                        break;
                    }
                    if (complete) {
                        // 2.23.6：字节数对上不等于文件对。镜像/中转返回 HTML 错误页、
                        // 或 206 分片拼接错位时，done == size 也会「完成」，但文件是坏的。
                        // 这里对 apk/zip 做一次文件头校验，坏的判失败、删掉、进度归零。
                        String bad = badMagic(t);
                        if (bad != null) {
                            t.status = Task.ERROR;
                            t.error = bad;
                            lastErr = bad;
                            deleteQuietly(new File(t.path));
                            t.done = 0;
                            if (t.chunkDone != null) java.util.Arrays.fill(t.chunkDone, 0L);
                            try {
                                Mirrors.markBad(app, t.url);
                            } catch (Throwable ignored) {
                            }
                            logState(t, this, "failed", bad, "magic");
                            break;
                        }
                        t.status = Task.DONE;
                        t.done = t.size;
                        t.speed = 0;
                        Mirrors.markGood(app, t.url);
                        logOk(t, flow);
                        doneLogged = true;
                        publishDone(t);
                        break;
                    }
                    if (abort) {
                        // ① 只是「10 秒没数据」被主动掐断：同一条线路重连 + Range 续传，
                        //    不换线路、不记失败（换线路反而可能丢掉这条最快的线路）
                        // hopNow = 新连接 10 秒零进展：不原地重连，直接换下一条镜像
                        boolean jump = hopNow;
                        hopNow = false;
                        if (!jump && stalled && sameLineRetry < MAX_SAME_RETRY) {
                            stalled = false;
                            sameLineRetry++;
                            t.status = Task.RUNNING;
                            try {
                                Thread.sleep(200);
                            } catch (InterruptedException ignored) {
                            }
                            continue;
                        }
                        stalled = false;
                        sameLineRetry = 0;
                        Mirrors.markBad(app, t.url);
                        // 当前线路挂了，自动换下一条镜像（最后一条是直连）
                        if (lineIdx + 1 < lines.size()) {
                            // 2.16.4：原来这里 meta.get 取了两次（纯粹冗余），合并成一次；
                            // meta[2] 是「本次下载换过几次线路」，dl.ok / dl.hop / dl.fail 的 hops 都读它，保留计数。
                            long[] mm = meta.get(t.id);
                            if (mm != null) mm[2] = mm[2] + 1;
                            long elapsed = mm == null ? 0 : System.currentTimeMillis() - mm[0];
                            // reason 只放「谁触发的换线路」（枚举值），异常原文单独放 detail —— 2.10.0 统一
                            // 以前把异常原文当 reason，于是日志里出现 reason:"Socket closed"，
                            // 和 dl.stall 的「10 秒零进展」说的根本不是一件事（Socket closed 是我们自己 disconnect 的后果）
                            String hopReason = jump ? R_ZERO_PROGRESS
                                    : (lastErr.isEmpty() ? R_IDLE : reasonOf(lastErr));
                            // 盲切标记：目标线路不在「测过速的前 probedN 条」里 = 没测过速，换过去纯靠运气
                            boolean blind = (lineIdx + 1) >= probedN;
                            org.json.JSONObject hd = hopInfo(t, hostOf(lines.get(lineIdx + 1)), hopReason, elapsed);
                            hd.put("blind", blind);        // true = 这条目标线路没测过速（盲切）
                            hd.put("probed", probedN);      // 整轮测速覆盖了几条线路（0 = 这轮完全没测速）
                            hd.put("lines", lines.size());  // 候选线路总数
                            // 2.16.5：把「卡了多久才决定换」写成字段。用户 25 秒 1.3MB/s 那次问的就是这个：
                            //   stuck_ms = 现在 - lineAt（这条线路最后一次有进展到判定的时间）
                            //   first_hop = 1 表示这是首跳（还没换过线路），首跳卡住通常意味着测速没覆盖到
                            //   hop_seq   = 这是第几次换线路（1 开始）
                            // lineAt 用的是 currentTimeMillis，这里也必须同一个钟（别混 uptime）
                            hd.put("stuck_ms", Math.max(0, System.currentTimeMillis() - lineAt));
                            hd.put("first_hop", hops == 0 ? 1 : 0);
                            hd.put("hop_seq", hops + 1);
                            hd.put("probe_on", probedN > 0 ? 1 : 0);   // 0 = 这轮没跑测速，盲选是必然的
                            com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                                    com.xunliu.downloader.log.LogEvents.DL_HOP, "换线路 " + (lineIdx + 1) + "/" + lines.size()
                                            + " · " + hostOf(t.url) + " → " + hostOf(lines.get(lineIdx + 1))
                                            + (blind ? "（未测速盲切）" : ""),
                                    hd);
                            // fallback.mirror（WARN）：从哪条线路切到哪条、为什么切、下到哪
                            try {
                                org.json.JSONObject fd = new org.json.JSONObject();
                                fd.put("from", hostOf(t.url));                        // 从哪个域名切走
                                fd.put("to", hostOf(lines.get(lineIdx + 1)));         // 切到哪个域名
                                fd.put("reason", hopReason);                          // 原因（枚举：zero_progress / idle / connect_fail / http_403 / socket_closed）
                                fd.put("done", t.done);                               // 已下字节，续传接着用
                                if (!lastErr.isEmpty()) fd.put("detail", lastErr);     // 异常原文（给人看，别当 reason）
                                fd.put("hop", lineIdx + 1);                           // 第几次换线路
                                fd.put("blind", blind);                               // true = 目标线路没测过速（盲切）
                                fd.put("lines", lines.size());                        // 候选线路总数
                                fd.put("stuck_ms", Math.max(0, System.currentTimeMillis() - lineAt)); // 这条线路卡了多久才换（毫秒）
                                fd.put("first_hop", hops == 0 ? 1 : 0);                // 1 = 首跳
                                fd.put("probe_on", probedN > 0 ? 1 : 0);               // 0 = 本轮没测速
                                com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.NET,
                                        com.xunliu.downloader.log.LogEvents.FALLBACK_MIRROR,
                                        "换镜像 " + hostOf(t.url) + " → " + hostOf(lines.get(lineIdx + 1)), fd);
                            } catch (Throwable ignored) {
                            }
                            lineIdx++;
                            sameLineRetry = 0;
                            t.error = "";
                            t.status = Task.RUNNING;
                            hopFresh = true;        // 这条新连接宽限期 5 秒（换线路本身就是「上一条已废」）
                            lineAt = System.currentTimeMillis();   // 新线路的零进展计时从这里重新开始
                            lineDone = t.done;
                            hops++;                               // 换线路计数（deadSince 不清，累计要有记忆）
                            rate.remove(t.id);      // 速度重新采样：别把上一条线路的旧值/衰减到 0 的值带过来
                            continue;
                        }
                        t.status = Task.ERROR;
                        // 2.23.5：这条以前只改状态不写 error，而换线路时 error 被清成空串，
                        // 于是界面显示「失败 · 未知错误」。现在至少把最后一次真实原因写回去。
                        if (t.error == null || t.error.trim().isEmpty()) {
                            t.error = (lastErr == null || lastErr.trim().isEmpty())
                                    ? "所有线路都失败（服务器没给文件）" : lastErr;
                        }
                        // 全部线路都失败：这条以前只改状态不写日志，日志里就「没有 dl.fail」了
                        com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                                com.xunliu.downloader.log.LogEvents.DL_FAIL, "所有线路都失败 " + t.name,
                                failInfo(t, lastErr.isEmpty() ? "所有线路都失败" : lastErr));
                        // flow.download.end：所有线路都试过了还没下完 —— 这次操作彻底失败
                        flow.end(com.xunliu.downloader.log.LogEvents.FLOW_DOWNLOAD_END, false,
                                bytesInfo(t), lastErr.isEmpty() ? "所有线路都失败" : lastErr);
                        break;
                    }
                    // 不是暂停、不是完成、也不是「线路挂了」——走到这里线程就这么结束了。
                    // 以前这条路径**一条日志都没有**，正是「6 分钟静默」的元凶之一。
                    t.status = Task.PAUSED;
                    logState(t, this, "paused", "下载线程自己结束（未完成、未报错）", "exit");
                    break;
                }
            } catch (Throwable e) {
                // 2.30.420：同样从 Exception 放宽到 Throwable —— 下载线程里抛 Error 也得落到
                // 任务状态上（失败 + 原因），不能只留一条线程崩溃痕迹让任务永远「下载中」。
                if (!cancelled) {
                    if (e instanceof Exception) {
                        fail(t, (Exception) e, flow);
                    } else {
                        t.status = Task.ERROR;
                        t.speed = 0;
                        t.error = e.getClass().getSimpleName()
                                + (e.getMessage() == null ? "" : ": " + e.getMessage());
                        try {
                            com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                                    "dl.job.error", "下载线程抛 Error：" + t.name, e);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            } finally {
                // 线程池会复用这条线程：一定要解绑，否则下一次下载/别的日志会挂着这个 flowId
                com.xunliu.downloader.log.Trace.clear();
                plog.remove(t.id);
                meta.remove(t.id);
                jobs.remove(t.id);
                rate.remove(t.id);
                // 2.30.150：把池队列里还没跑的分片活清掉。每个排队的 Runnable 都抓着 Job 和 ThreadView，
                // 大文件 16 路一次能排进 200+ 个，任务收工后它们还挂在队列里等 30 秒空闲回收 ——
                // 这段就是「APK 只有几兆、应用占用却上 GB」那类 Native/堆残留的来源之一。
                try {
                    if (chunkPool instanceof ThreadPoolExecutor) ((ThreadPoolExecutor) chunkPool).purge();
                    if (pool instanceof ThreadPoolExecutor) ((ThreadPoolExecutor) pool).purge();
                } catch (Throwable ignored) {
                }
                t.speed = 0;                    // 收工后别再让 UI 拿上一帧的速度显示「正在跑」
                if (t.id.equals(runningId)) runningId = null;
                notifyChanged();
                save();
                startNext();   // 串行：这一条收工了，把队列里最早那条放出来
            }
        }

        /**
         * 首跳测速：并行拿**前 3 条**线路各拉一小段（普通 GET 读 96KB），谁快先用谁，并且**每条都留日志**。
         *
         * 为什么要有它：以前只看「哪条线路最先回报文件大小」，不看速度 —— 日志里
         * 首跳选中 hk.gh-proxy.com，15 秒一个字节都没下，白等 21 秒才换线路。
         * 现在先花最多 4 秒比一比，慢的那条直接不选。
         *
         * 2.9.0 两处改动：
         * ① 采样请求从「Range 0-96KB」改成「普通 GET 读 96KB 就断」。2.8.0 用 Range，
         *   实测 gh-proxy 这类中转对 Range 会先把上游整段拉齐再回包，三条候选 4 秒里一个字节都没吐
         *   （20:26:08 dl.pick 三条全 0KB/s → 选 无），首跳白拖 5 秒。改成和真实下载一模一样的 GET，
         *   量到的就是下载时真实的速度。
         * ② 每条候选单打一条 dl.speedtest（延迟 / 是否可用 / 排名 / 是否选中），
         *   顺带 dl.pick 里补 probe_ms、n_ok，回答「order 第一是 ghproxy.net，凭什么选了 gh-proxy.com」。
         *
         * 顺带把文件总大小（Content-Range / Content-Length）带回来，省掉一轮单独的 probe。
         *
         * 线程：下载线程调用；内部用 chunkPool 并行发 3 个短请求，最多等 SPEED_PICK_WAIT_MS。
         *
         * @return true = 已经选好线路（并且知道文件大小）
         */
        private boolean speedProbe() {
            final int n = Math.min(SPEED_PICK_LINES, lines.size());
            if (n <= 0) return false;
            final int len = lines.size();
            // 采样线程和下载线程共享这几个数组，读写都在 lock 里做，保证「到点就读得到半截成绩」
            final Object lock = new Object();
            final long[] got = new long[len];      // 已经读到多少字节
            final long[] ms = new long[len];       // 采样花了多少毫秒（边读边更新）
            final long[] total = new long[len];    // 服务器报的文件总大小（0 = 没拿到）
            final long[] ttfb = new long[len];     // 首字节延迟（-1 = 一个字节都没吐）
            final int[] http = new int[len];       // HTTP 状态码（0 = 连响应头都没拿到）
            final String[] err = new String[len];  // 异常 / 状态码摘要（空 = 正常）
            final long[] startAt = new long[len];  // 这条镜像**发出请求**的时刻（相对整轮起点，毫秒）
            final int[] fin = new int[len];        // 1 = 这条测速已收工（早收工判断用）
            java.util.Arrays.fill(ttfb, -1L);
            final CountDownLatch latch = new CountDownLatch(n);
            final long tAll = System.currentTimeMillis();
            for (int i = 0; i < n; i++) {
                final int idx = i;
                final String url = lines.get(i);
                try {
                    chunkPool.execute(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                sampleSpeed(url, got, ms, total, ttfb, http, err, startAt, tAll, idx, fin, lock);
                            } catch (Throwable ignored) {
                            } finally {
                                latch.countDown();
                            }
                        }
                    });
                } catch (Throwable th) {
                    latch.countDown();
                }
            }
            // 早收工（2.13.0）：只要已经有一条可用成绩（读到过字节且已收工），其余最多再等 SPEED_GRACE_MS。
            // 以前一律等满 4 秒窗口 —— 一条死镜像就把 probe_ms 拖到 4001ms，占整次下载的 36%。
            String stop = "all_done";
            long graceAt = 0;
            final long hardDeadline = tAll + SPEED_PICK_WAIT_MS;
            try {
                while (latch.getCount() > 0) {
                    long now = System.currentTimeMillis();
                    if (now >= hardDeadline) {
                        stop = "cap";            // 兜底：硬上限到了（还有镜像没回来）
                        break;
                    }
                    if (graceAt == 0) {
                        boolean usable = false;
                        synchronized (lock) {
                            for (int i = 0; i < n; i++) {
                                if (fin[i] == 1 && got[i] > 0) {
                                    usable = true;
                                    break;
                                }
                            }
                        }
                        if (usable) graceAt = now;   // 已经有人跑得动了：开始数宽限
                    } else if (now - graceAt >= SPEED_GRACE_MS) {
                        stop = "grace";              // 宽限用完，剩下没回来的不再等
                        break;
                    }
                    try {
                        latch.await(100, TimeUnit.MILLISECONDS);
                    } catch (InterruptedException ignored) {
                        break;
                    }
                }
            } catch (Throwable ignored) {
            }
            // 取一份快照：到点还没读完的按「已经跑了多久」折算，别把还在读的当成 0
            final long[] bytes = new long[len];
            final long[] kbps = new long[len];
            final long[] ttf = new long[len];
            final long[] cost = new long[len];
            final long[] size = new long[len];
            final int[] code = new int[len];
            final String[] errs = new String[len];
            final long[] startMs = new long[len];
            synchronized (lock) {
                long elapsed = Math.max(1, System.currentTimeMillis() - tAll);
                for (int i = 0; i < n; i++) {
                    long useMs = ms[i] > 0 ? ms[i] : elapsed;      // 没读完：用总耗时
                    bytes[i] = got[i];
                    cost[i] = ms[i];
                    kbps[i] = got[i] * 1000 / useMs / 1024;        // KB/s
                    ttf[i] = ttfb[i];
                    size[i] = total[i];
                    code[i] = http[i];
                    errs[i] = err[i] == null ? "" : err[i];
                    startMs[i] = startAt[i];
                }
            }
            // 排名：①读到过字节的按速度降序 ②握手通了但没数据的按首字节延迟升序 ③连响应头都没拿到的垫底
            Integer[] order = new Integer[n];
            for (int i = 0; i < n; i++) order[i] = i;
            java.util.Arrays.sort(order, new java.util.Comparator<Integer>() {
                @Override
                public int compare(Integer a, Integer b) {
                    int sa = score(a, bytes, code);
                    int sb = score(b, bytes, code);
                    if (sa != sb) return sb - sa;                            // 可用性优先：有字节的 > 只有握手的 > 连不上的
                    if (sa == 1) {
                        // 速度差 10% 以上按速度排；差得不多就按历史优先级（order 小的 = Mirrors 历史更靠谱）
                        long fast = Math.max(kbps[a], kbps[b]);
                        long diff = Math.abs(kbps[a] - kbps[b]);
                        if (fast > 0 && diff * 10 >= fast) return Long.compare(kbps[b], kbps[a]);
                        return Integer.compare(a, b);
                    }
                    if (sa == 0) return Long.compare(ttf[a], ttf[b]);        // 只有握手：延迟小的在前
                    return Long.compare(ttf[a], ttf[b]);                     // 都没连上：先回报的在前
                }
            });
            final int best = score(order[0], bytes, code) >= 0 ? order[0] : -1;
            // 2.30.22 记账：采样请求是**普通 GET**（见 sampleSpeed 的注释：Range 会让中转先拉整段），
            // 所以这里的 code 恒为 200，拿它判「能不能分段」永远 false —— 2.30.21 就栽在这。
            // 分段能力改成在 run() 里用 verifyRanged() 实测，这里不猜。
            final long probeMs = System.currentTimeMillis() - tAll;
            // dl.speedtest（INFO）：每条候选一行 —— 延迟 / 是否可用 / 排名 / 是否选中
            int okN = 0;
            for (int k = 0; k < n; k++) {
                final int i = order[k];
                if (bytes[i] > 0) okN++;
                try {
                    org.json.JSONObject d = new org.json.JSONObject();
                    d.put("task", t.id);                                  // 任务 id
                    d.put("host", hostOf(lines.get(i)));                   // 这条候选镜像的域名
                    d.put("order", i + 1);                                // 在 dl.pick 的 order 里排第几（1 = 原本首选）
                    d.put("rank", k + 1);                                 // 测速排名（1 = 最快）
                    d.put("chosen", i == best);                           // 最终是不是选了它
                    d.put("ok", bytes[i] > 0);                            // 是否拿到有效样本（读到字节才算可用）
                    d.put("http", code[i]);                               // HTTP 状态码（0 = 连响应头都没拿到）
                    d.put("ttfb_ms", ttf[i]);                             // 首字节延迟（-1 = 一个字节都没吐）
                    d.put("kbps", kbps[i]);                               // 折算速度（KB/s）
                    d.put("bytes", bytes[i]);                             // 实际读到多少字节
                    d.put("ms", cost[i]);                                 // 采样耗时（0 = 到点还没读完）
                    if (!errs[i].isEmpty()) d.put("err", errs[i]);        // 异常 / HTTP 状态（空则不写）
                    d.put("usable", kbps[i] >= SPEED_USABLE_KBPS);          // 是否达到可用门槛（≥50KB/s 才算能用的线路）
                    d.put("n", n);                                        // 参与测速的候选数
                    d.put("phase", "line");                               // line = 单条候选明细（summary = 汇总那条）
                    d.put("sample", SPEED_SAMPLE_BYTES / 1024);            // 每条采样多少 KB（= sample_bytes/1024，老字段保留）
                    d.put("sample_bytes", SPEED_SAMPLE_BYTES);             // 每条采样多少**字节**（单位明确）
                    d.put("start_ms", startMs[i]);                         // 这条镜像发出请求的时刻（相对整轮起点，毫秒）
                    d.put("probe_ms", probeMs);                           // 整轮测速花了多久
                    d.put("flowId", flow.id);                             // 属于哪次下载
                    com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                            com.xunliu.downloader.log.LogEvents.DL_SPEEDTEST,
                            "测速 " + hostOf(lines.get(i))
                                    + (bytes[i] > 0 ? " · " + kbps[i] + "KB/s" : " · 无数据")
                                    + " · 首字节 " + (ttf[i] < 0 ? "无" : ttf[i] + "ms")
                                    + " · 样本 " + (SPEED_SAMPLE_BYTES / 1024) + "KB（仅用于排序）"
                                    + " · 第" + (k + 1) + "名" + (i == best ? " · 选中" : ""), d);
                } catch (Throwable ignored) {
                }
            }
            // 汇总用的两个数：达到可用门槛的条数、各条采样耗时之和（和 probe_ms 对比可判断是不是并行）
            int usableN = 0;
            long sumMs = 0;
            for (int k = 0; k < n; k++) {
                int i = order[k];
                if (kbps[i] >= SPEED_USABLE_KBPS) usableN++;
                sumMs += cost[i] > 0 ? cost[i] : probeMs;   // 没读完的按整轮耗时算，避免把并行误算成串行
            }
            // dl.speedtest（INFO，phase:summary）：一行汇总。
            // 2.11.0 之前这条和「候选线路清单」共用 dl.pick 这个名字，语义不同却同名，按 flowId 一查就混；
            // 现在 dl.pick 只表示「候选清单」（logPick），测速的明细和汇总都归 dl.speedtest，用 phase 区分。
            try {
                StringBuilder sb = new StringBuilder();
                for (int k = 0; k < n; k++) {
                    int i = order[k];
                    if (sb.length() > 0) sb.append(' ');
                    sb.append(hostOf(lines.get(i))).append(':').append(kbps[i]).append("KB/s");
                }
                org.json.JSONObject d = new org.json.JSONObject();
                d.put("task", t.id);                                       // 任务 id
                d.put("phase", "summary");                                 // summary = 整轮测速的汇总（line = 单条明细）
                d.put("speeds", sb.toString());                             // 按测速排名排好的成绩
                d.put("chosen", best < 0 ? "" : hostOf(lines.get(best)));    // 选中的域名
                d.put("best_kbps", best < 0 ? 0 : kbps[best]);              // 选中线路的速度（KB/s）
                d.put("n", n);                                             // 参与测速的线路数
                d.put("n_ok", okN);                                        // 其中真正读到字节的条数
                d.put("n_usable", usableN);                                // 达到可用门槛（≥50KB/s）的条数
                d.put("sample", SPEED_SAMPLE_BYTES / 1024);                 // 每条线路采样多少 KB（老字段）
                d.put("sample_bytes", SPEED_SAMPLE_BYTES);                  // 每条线路采样多少**字节**
                d.put("parallel", true);                                    // true = 三条候选同时测（不是串行排队）
                d.put("sum_ms", sumMs);                                     // 各条采样耗时之和（≫ probe_ms 才说明是并行）
                d.put("probe_ms", probeMs);                                // 整轮测速耗时（≈ 最慢那条；早收工会明显小于 4 秒窗口）
                d.put("stop", stop);                                       // 怎么收工的：all_done 全部测完 / grace 已有人可用、剩的没再等 / cap 撞到 4 秒硬上限
                d.put("ttfb_cap_ms", SPEED_TTFB_MS);                       // 单镜像首字节超时（毫秒），超过就判 usable:false
                d.put("flowId", flow.id);                                  // 属于哪次下载
                com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_SPEEDTEST,
                        "首跳测速 " + sb + " → 选 " + (best < 0 ? "无" : hostOf(lines.get(best)))
                                + " · " + probeMs + "ms（并行，样本 " + (SPEED_SAMPLE_BYTES / 1024) + "KB）", d);
            } catch (Throwable ignored) {
            }
            probedN = n;                  // 记下「前 n 条已经测过速」，后面 hop 到 n 之外的线路就是「盲切」
            if (best < 0) {
                gauge = null;             // 全测不出来：不许跨线，交给 probeAny 继续试
                return false;
            }
            lineIdx = best;
            t.url = lines.get(best);
            // 2.30.15：把「测过速且真的读到字节、并且过了可用门槛」的线路收进跨线池。
            // 门槛就是 SPEED_USABLE_KBPS（50KB/s）—— 比这还慢的线拿来分摊分片只会拖后腿。
            java.util.List<String> ok = new java.util.ArrayList<>();
            for (int k = 0; k < n; k++) {
                int i = order[k];
                if (bytes[i] > 0 && kbps[i] >= SPEED_USABLE_KBPS) ok.add(lines.get(i));
            }
            if (ok.isEmpty()) ok.add(lines.get(best));       // 一条都不达标：至少守住最快那条，单线跑
            gauge = ok;
            if (t.size <= 0 && size[best] > 0) t.size = size[best];
            // 能不能分段不在这里定案（采样 code 恒 200，判了也白判），交给 run() 的 verifyRanged() 实测
            t.ranged = false;
            try {
                org.json.JSONObject d2 = new org.json.JSONObject();
                d2.put("task", t.id);
                d2.put("chosen_http", code[best]);      // 选中线路回的码：206 = 可分段，200 = 忽略 Range
                d2.put("ranged", t.ranged);             // 本任务是否走分片（决定明细里是 N 行还是「单连接」）
                d2.put("size", t.size);                 // 文件总字节
                d2.put("block", t.ranged ? planChunkSize(t.size) : t.size);   // 每块大小
                com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_SPEEDTEST,
                        "分段能力 " + (t.ranged ? "可分段 " + (planChunkSize(t.size) / 1024) + "KB/块"
                                : "不可分段（HTTP " + code[best] + "，服务器忽略 Range）") + " · " + hostOf(lines.get(best)), d2);
            } catch (Throwable ignored) {
            }
            return t.size > 0;
        }

        /** 测速评分：1 = 读到过字节（可用），0 = 握手通了但没数据，-1 = 连不上。只用于排名。 */
        private int score(int i, long[] bytes, int[] code) {
            if (bytes[i] > 0) return 1;
            if (code[i] == 200 || code[i] == 206) return 0;
            return -1;
        }

        /**
         * 采样一条线路：**普通 GET**（和真实下载同一个请求形态），读到 320KB 立刻断开（2.11.0 起从 96KB 加大）。
         *
         * 边读边把 got / ms / ttfb 写进共享数组，这样 4 秒窗口到点时，
         * 即使这条还没读完，日志里也能看到「已经读了多少、首字节多久来的」，
         * 不会再出现 2.8.0 那种「三条全 0KB/s、什么原因都看不出来」。
         *
         * @param url   完整下载地址
         * @param got   输出：读到多少字节
         * @param ms    输出：花了多少毫秒（0 = 到点还没读完）
         * @param total 输出：服务器报的文件总大小（0 = 没拿到）
         * @param ttfb  输出：首字节延迟（-1 = 一个字节都没吐）
         * @param http  输出：HTTP 状态码（0 = 连响应头都没拿到）
         * @param err   输出：异常 / 状态码摘要
         * @param startAt 输出：这条请求**发起**的时刻（相对整轮起点，毫秒），ttfb 以 t0 为基准各自计算
         * @param tAll  整轮测速的起点时刻
         * @param idx   写哪个下标
         * @param lock  共享数组的锁
         *
         * 线程：跑在 chunkPool 线程里；连接用完立即断开，不占带宽。
         */
        private void sampleSpeed(String url, long[] got, long[] ms, long[] total,
                                 long[] ttfb, int[] http, String[] err,
                                 long[] startAt, long tAll, int idx, int[] fin, Object lock) {
            HttpURLConnection c = null;
            InputStream in = null;
            // 关键：t0 在这里各自取，**每条镜像从自己发起请求的那一刻算起**，
            // 不共用整轮测速的起点（否则先发的先算、后发的凭空多出等待时间；三条同起点也解释不了 ttfb 完全相同）
            final long t0 = System.currentTimeMillis();
            synchronized (lock) {
                startAt[idx] = Math.max(0, t0 - tAll);   // 相对整轮起点的发起时刻（毫秒），用来核对并行
            }
            try {
                // 注意：这里刻意**不带 Range**。Range 请求会让部分中转先向上游拉齐整段再回包，
                // 采样窗口内一个字节都拿不到（2.8.0 首跳白等 5 秒的根因）；普通 GET 才是下载时的真实形态。
                c = open(t, url, -1, -1);
                // 测速专用的短超时（不影响真实下载）：open() 里是 9s/15s，那是为了「下得下来」；
                // 测速只回答「哪条快」，一条 1.5s 还没响应头的线路就该判死，别陪它等满 4 秒窗口。
                c.setConnectTimeout((int) SPEED_TTFB_MS);
                c.setReadTimeout((int) SPEED_TTFB_MS);
                int code = c.getResponseCode();
                synchronized (lock) {
                    http[idx] = code;
                }
                if (code != 200 && code != 206) {
                    synchronized (lock) {
                        err[idx] = "HTTP " + code;
                    }
                    return;
                }
                // 2.30.477：镜像挂掉常回 200 + text/html 错误页，以前这页会被算成「读到 320KB、极快」，
                // 直接选成第一名，下载时才 403/换线。测速阶段就判死。
                try {
                    String cty = c.getHeaderField("Content-Type");
                    String lowU = url == null ? "" : url.toLowerCase(java.util.Locale.US);
                    int qm = lowU.indexOf('?');
                    if (qm >= 0) lowU = lowU.substring(0, qm);
                    if (cty != null && cty.toLowerCase(java.util.Locale.US).contains("text/html")
                            && !(lowU.endsWith(".html") || lowU.endsWith(".htm") || lowU.endsWith(".xhtml"))) {
                        synchronized (lock) {
                            http[idx] = code;
                            err[idx] = "HTML error page";
                        }
                        return;
                    }
                } catch (Throwable ignored) {
                }
                long sz = parseContentRange(c.getHeaderField("Content-Range"));
                if (sz <= 0) {
                    String cl = c.getHeaderField("Content-Length");
                    if (cl != null) {
                        try {
                            sz = Long.parseLong(cl.trim());
                        } catch (Throwable ignored) {
                        }
                    }
                }
                if (sz > 0) {
                    synchronized (lock) {
                        total[idx] = sz;   // 文件总大小（省一轮 probe）
                    }
                }
                in = c.getInputStream();
                byte[] buf = new byte[16 * 1024];
                long n = 0;
                // 收工条件（2.13.0）：①读完 320KB ②拿到首字节后再量满 1.2 秒（至少要 32KB 才有意义）
                // ③最先的 1.5 秒内连首字节都没有 —— 由 connect/read 超时兜底
                long deadline = t0 + SPEED_TTFB_MS;   // 还没首字节：只给 1.5 秒
                while (n < SPEED_SAMPLE_BYTES) {
                    int r = in.read(buf);
                    if (r <= 0) break;
                    n += r;
                    long now = System.currentTimeMillis();
                    synchronized (lock) {
                        got[idx] = n;                                          // 边读边公开
                        ms[idx] = Math.max(1, now - t0);                       // 采样耗时
                        if (ttfb[idx] < 0) ttfb[idx] = Math.max(1, now - t0);  // 首字节延迟
                    }
                    if (deadline == t0 + SPEED_TTFB_MS) {
                        deadline = now + SPEED_MIN_WINDOW_MS;   // 首字节到了：再给 1.2 秒的观察窗
                    }
                    if (now >= deadline && n >= 32 * 1024) break;
                }
            } catch (Throwable th) {
                synchronized (lock) {
                    err[idx] = th.getClass().getSimpleName();   // 超时 / 拒绝连接 / DNS……
                }
            } finally {
                synchronized (lock) {
                    // 一条「没响应头也没字节」的线路，明确标成首字节超时，别只留个空 err 让日志看不懂
                    if (got[idx] <= 0 && http[idx] <= 0 && (err[idx] == null || err[idx].isEmpty())) {
                        err[idx] = "ttfb_timeout";              // 1.5 秒内连响应头都没拿到
                    }
                    fin[idx] = 1;                               // 这条测速已收工（早收工判断用）
                }
                try {
                    if (in != null) in.close();
                } catch (Exception ignored) {
                }
                try {
                    if (c != null) c.disconnect();
                } catch (Exception ignored) {
                }
            }
        }

        /**
         * 探测文件信息：多条线路同时发车，谁先读出文件大小就用谁。
         * 以前是一条一条串行试，线路多的时候第一条超时 9 秒、第二条再 9 秒，用户就干等着；
         * 现在最慢 9 秒一定出结果，正常 1 秒内就定下最快的线路。
         */
        private boolean probeAny() {
            if (lines.isEmpty()) {
                t.status = Task.ERROR;
                t.error = "所有下载线路都连不上";
                return false;
            }
            if (lines.size() == 1) {
                lineIdx = 0;
                try {
                    t.url = lines.get(0);
                    probe(t);
                    if (t.size > 0 || t.unknownSize) return true;
                } catch (Exception e) {
                    String m = e.getMessage();
                    t.error = (m == null || m.trim().isEmpty()) ? "连接失败" : m;
                }
                t.status = Task.ERROR;
                if (t.error == null || t.error.trim().isEmpty()) t.error = "所有下载线路都连不上";
                return false;
            }

            final int n = Math.min(4, lines.size());
            final java.util.concurrent.atomic.AtomicInteger best =
                    new java.util.concurrent.atomic.AtomicInteger(-1);
            // 2.30.20：区分「支持 Range（206）」和「忽略 Range（200）」两类成功。
            // 原来先到先得，谁先回谁定方案 —— 一条返回 200 的线会把整任务锁成单连接，
            // 16 线程明细自然没得显示（用户 21:14 那次 8.1MB/s 就是单连接跑出来的）。
            final java.util.concurrent.atomic.AtomicInteger firstRanged =
                    new java.util.concurrent.atomic.AtomicInteger(-1);
            final java.util.concurrent.atomic.AtomicInteger firstOk =
                    new java.util.concurrent.atomic.AtomicInteger(-1);
            final java.util.concurrent.atomic.AtomicInteger finished =
                    new java.util.concurrent.atomic.AtomicInteger(0);
            final Task[] results = new Task[lines.size()];
            final CountDownLatch win = new CountDownLatch(1);
            // 2.30.477：探测定时线程用 daemon，9 秒超时 shutdownNow 后卡住的 DNS/连接不拖住进程。
            ExecutorService ex = Executors.newFixedThreadPool(n,
                    new java.util.concurrent.ThreadFactory() {
                        private final java.util.concurrent.atomic.AtomicInteger seq =
                                new java.util.concurrent.atomic.AtomicInteger();
                        @Override
                        public Thread newThread(Runnable r) {
                            Thread th = new Thread(r, "dl-probe-" + seq.incrementAndGet());
                            th.setDaemon(true);
                            return th;
                        }
                    });
            for (int i = 0; i < lines.size(); i++) {
                final int idx = i;
                ex.execute(new Runnable() {
                    @Override
                    public void run() {
                        if (win.getCount() == 0) return;   // 已经有线路成功了，后面不用再试
                        Task scratch = new Task();
                        scratch.id = t.id;
                        scratch.name = t.name;
                        scratch.dir = t.dir;
                        scratch.path = t.path;
                        scratch.url = lines.get(idx);
                        try {
                            probe(scratch);
                            if (scratch.size > 0 || scratch.unknownSize) {
                                results[idx] = scratch;
                                if (scratch.ranged) {
                                    // 支持分段：这条能开多线程，优先它，先到先得
                                    if (firstRanged.compareAndSet(-1, idx) && win.getCount() > 0) {
                                        best.compareAndSet(-1, idx);
                                        win.countDown();
                                    }
                                } else {
                                    firstOk.compareAndSet(-1, idx);
                                }
                            }
                        } catch (Throwable ignored) {
                        } finally {
                            // 全部试完还没找到支持 Range 的：用第一条能下的线（单连接），别干等 9 秒
                            if (finished.incrementAndGet() >= lines.size() && win.getCount() > 0) {
                                int ok = firstRanged.get() >= 0 ? firstRanged.get() : firstOk.get();
                                if (ok >= 0 && best.compareAndSet(-1, ok)) win.countDown();
                            }
                        }
                    }
                });
            }
            try {
                win.await(9, TimeUnit.SECONDS);
            } catch (InterruptedException ignored) {
            }
            ex.shutdownNow();

            int idx = best.get();
            if (idx < 0) {
                try {
                    com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                            com.xunliu.downloader.log.LogEvents.DL_FAIL, "所有线路都探测失败 " + t.name, failInfo(t, "probe 全部失败"));
                } catch (Throwable ignored) {
                }
                t.status = Task.ERROR;
                t.error = online()
                        ? "所有线路都没取到文件（镜像 404 或超时），稍后重试或换条线路"
                        : "没有网络：连上网络后会自动继续";
                if (!online()) {
                    t.status = Task.PAUSED;
                    watchNetwork();
                }
                return false;
            }
            Task hit = results[idx];
            lineIdx = idx;
            t.url = lines.get(idx);
            t.size = hit.size;
            t.ranged = hit.ranged;
            t.unknownSize = hit.unknownSize;
            t.name = hit.name;
            // 只有探测真的算出了新文件名才覆盖，否则保留原路径（空路径会导致 ENOENT）
            if (hit.path != null && !hit.path.trim().isEmpty()) t.path = hit.path;
            if (t.path == null || t.path.trim().isEmpty()) {
                t.dir = downloadDir().getAbsolutePath();
                t.path = new File(downloadDir(), uniqueName(t.name, t.id)).getAbsolutePath();
            }
            ensureParent(t.path);
            return true;
        }

        private boolean runSingle() {
            try {
                route(t, "single");
                fetchSingle(this);
            } catch (Exception e) {
                if (!cancelled && !paused) {
                    // 以前这里直接 fail()：多分片时每条线程都记一次 dl.fail，而且状态先被置成
                    // ERROR，换线路/重连都没机会跑。现在只把错误记下来，交给 run() 统一决定
                    // 「同线路重连 → 换线路 → 才是失败」。
                    // 2.12.0：如果 abort 已经是主线程（watchStall 判零进展）置的，异常只是 disconnect 的后果，
                    // 不再覆盖 lastErr —— 否则日志 detail 里会永远是「Socket closed」，把真实原因盖掉。
                    if (!abort) lastErr = msgOf(e);
                    abort = true;
                }
            }
            if (t.unknownSize) {
                // 读到 EOF 才算完：abort（零进展被掐断 / 出错）时不能当成下完了
                if (abort) return false;
                if (t.done > 0) {
                    if (isWebPage(t)) {
                        // Gitee 的 archive/附件在没有登录态时会重定向到登录页（text/html，几十 KB）。
                        // 以前这种「下回来一个网页」会被当成下完，存一个坏 zip；现在直接判失败并删掉。
                        try {
                            deleteQuietly(new File(t.path));
                        } catch (Throwable ignored) {
                        }
                        t.done = 0;
                        t.size = 0;
                        lastErr = "服务器返回的是网页而不是文件（多半要登录）——在「概览」里登录后再下";
                        abort = true;
                        return false;
                    }
                    t.size = t.done;
                    t.unknownSize = false;
                }
                return t.done > 0;
            }
            return t.done >= t.size;
        }

        private boolean runChunks() {
            // 大小未知（chunked）时分段没有意义：没有总长就切不出段，也没有 Range 可用
            if (single || t.unknownSize || t.size <= 0) return runSingle();
            final int n = t.chunkDone.length;
            // 2.30.12：块是队列里的活，线程是领活的工人 —— 谁先下完谁领下一块。
            // 原来「一片一条线程、片数=线程数」是静态等分：慢的那条拖着整段 1MB 在爬，
            // 其余线程早早空转结束，进度卡在 99% 半天不动（GitApps 1.6.3.0 也是这个病，
            // 它用「块数=连接数×8 + 队列领取」修掉，这里照抄思路）。
            int capWorkers = onWifi() ? 32 : 16;   // 2.30.16：对齐 GitApps 的 16 连接默认口径，Wi-Fi 放到 32
            // 2.30.150：再按文件大小动态封顶。16 路开一个 3MB 的 APK，每段才 200KB，
            // 握手 + Range 请求头的开销比正文还大；小文件开 4 路反而更快。
            // 这个是硬上限，用户设置和 capWorkers 都不能突破它。
            int bySize = capWorkers;
            // 2.30.418：各档再抬一档 —— 出口闸（HOST_MAX_CONN）已经挡住同 host 挤兑，
            // 这里只负责「块够不够分」，不再靠卡线程数来防撞车
            if (t.size <= 4L * 1024 * 1024) bySize = 4;              // ≤4MB：4 路
            else if (t.size <= 32L * 1024 * 1024) bySize = 12;        // ≤32MB：12 路
            else if (t.size <= 128L * 1024 * 1024) bySize = 16;       // ≤128MB：16 路
            int workers = Math.max(1, Math.min(Math.min(threads, bySize), n));
            final java.util.concurrent.atomic.AtomicInteger cursor =
                    new java.util.concurrent.atomic.AtomicInteger(0);
            final CountDownLatch latch = new CountDownLatch(workers);
            final java.util.List<ThreadView> vs = new java.util.ArrayList<>();
            for (int w = 0; w < workers; w++) {
                ThreadView tv = new ThreadView();
                tv.no = w + 1;
                vs.add(tv);
            }
            views = vs;                     // 交给 UI 读（只在分片模式有值）
            t.views = vs;                   // 同一个对象挂到 Task 上，下载页拿 t 就能画明细
            for (int w = 0; w < workers; w++) {
                final ThreadView tv = vs.get(w);
                chunkPool.execute(new Runnable() {
                    @Override
                    public void run() {
                        try {
                            while (true) {
                                if (cancelled || paused || abort) {
                                    tv.state = "已停";
                                    return;
                                }
                                int idx = cursor.getAndIncrement();
                                if (idx >= n) {
                                    tv.state = "空闲";
                                    return;
                                }
                                long start = (long) idx * t.chunkSize;
                                tv.blockNo = idx;
                                tv.blockSize = Math.min(t.chunkSize, t.size - start);
                                tv.blockDone = 0;
                                tv.state = "下载中";
                                fetchChunk(Job.this, idx, tv);
                            }
                        } catch (Throwable e) {
                            // 2.30.420：原来只 catch Exception，Error（OOM / 栈溢出 / 类初始化失败）
                            // 会直接逸出线程池的 worker，线程静默死掉、任务卡在「下载中」。
                            if (!cancelled && !paused) {
                                abort = true;
                                String why = e.getMessage();
                                lastErr = (why == null || why.trim().isEmpty())
                                        ? e.getClass().getSimpleName() : why;
                            }
                        } finally {
                            latch.countDown();
                        }
                    }
                });
            }
            try {
                // 2.12.0：abort/hopNow 已经置位（主线程判了「零进展要换线路」）时，最多再等 1.5 秒。
                // 以前这里只等 latch，而卡在握手（connect/等响应头）的分片即使被 disconnect 也可能要
                // 等连接超时才回来 —— 于是「5 秒判定换线路」实际拖到 28 秒才真的换（2.11.0 日志）。
                long abortAt = 0;
                while (!latch.await(200, TimeUnit.MILLISECONDS)) {
                    if (cancelled) break;
                    if (abort || hopNow) {
                        if (abortAt == 0) abortAt = System.currentTimeMillis();
                        else if (System.currentTimeMillis() - abortAt > 1500) break;
                    }
                }
            } catch (InterruptedException ignored) {
            }
            return t.done >= t.size;
        }
    }

    /**
     * 只在主线程做「卡住」判定并记 dl.stall（同一段卡住 20 秒内只记一次）。
     * 进度日志 dl.progress 已经挪到下载线程（Job.logProgress），主线程不再写进度。
     */
    /**
     * 下载页打开时调一次：**每个任务**记一条 dl.state，把「现在到底什么状态」钉进日志。
     *
     * 谁调用：{@link DownloadsActivity#onResume}（主线程，重建列表之后）。
     * 线程要求：主线程调用；内部只读内存里的状态（jobs / tasks / tickerOn），不做网络和磁盘 IO。
     * 脱敏：文件名里的路径由 Logx 统一脱敏；这里只写 t.name，不写完整路径。
     *
     * 能回答的三个问题：
     *   1. 任务是什么状态（running / stalled / failed / done / paused / queued）；
     *   2. 下载线程还在不在（thread_alive）、停在哪个方法（stack）；
     *   3. 有没有「状态和现实不一致」——orphan（状态在跑、线程没了）/ zombie（状态停了、线程还在跑）。
     *
     * @param src 从哪儿打开的，比如 "downloads"（下载页）/ "notify"（通知栏点进来）
     */
    /**
     * 2.30.146：这条任务此刻**真正开着的 HTTP 连接数**。
     *
     * <p>以前下载页只写「16 线程」，那是开出来的 worker 条数（= 设置里的并发值），
     * 而实际同时在拉的连接常常只有几条（其余 worker 在排队/等块/重连），日志 pool.state 的 conns
     * 就是 1~8 在跳。用户拿 16 和「实际只有几条在动」一对，就断定「线程数量显示不准」。
     * 这里把真实连接数交给界面，两个数分开写。
     *
     * <p>主线程调用；conns 是 CopyOnWriteArrayList，size() 读取安全。
     */
    public int connsOf(Task t) {
        try {
            Job j = t == null ? null : jobs.get(t.id);
            return j == null || j.conns == null ? 0 : j.conns.size();
        } catch (Throwable e) {
            return 0;
        }
    }

    /** 2.30.18：这条任务当前的分片线程快照（没在跑 / 单连接模式返回 null）。UI 只读。 */
    public java.util.List<ThreadView> viewsOf(Task t) {
        try {
            Job j = t == null ? null : jobs.get(t.id);
            return j == null ? null : j.views;
        } catch (Throwable e) {
            return null;
        }
    }

    public void logTaskStates(String src) {
        try {
            int n = 0;
            for (Task t : tasks) {
                if (t == null) continue;
                Job j = jobs.get(t.id);
                logState(t, j, stateOf(t, j), null, src);
                n++;
            }
            if (n == 0) {
                // 一个任务都没有也记一条：不然「进过下载页」这件事在日志里完全看不出来
                org.json.JSONObject d = new org.json.JSONObject();
                d.put("task", "");              // 没有任务
                d.put("state", "none");         // 无任务
                d.put("entry", src == null ? "" : src);
                d.put("tick_on", tickerOn);
                com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_STATE, "下载页没有任务", d);
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 判断一个任务「日志意义上的状态」。
     *
     * 线程：主线程（只读 jobs / status）。
     * 说明：不只看 status 字段，还要看 Job 在不在、线程活着没有 —— 这样才能抓出
     *      orphan（状态在跑、线程没了）和 zombie（状态停了、线程还在跑）。
     */
    private String stateOf(Task t, Job j) {
        if (t.status == Task.DONE) return "done";
        if (t.status == Task.ERROR) return "failed";
        if (t.status == Task.PAUSED) return (j != null && j.alive()) ? "zombie" : "paused";
        if (t.status == Task.QUEUED) return (j != null && j.alive()) ? "zombie" : "queued";
        if (j == null) return "orphan";                 // RUNNING 但没有 Job：线程已经没了
        return j.idleMs() >= STALL_MS ? "stalled" : "running";
    }

    /**
     * 记一条 dl.state（一个任务）。
     *
     * @param t     任务
     * @param j     这条任务的下载线程包装（没有就传 null）
     * @param state 状态字符串（running/stalled/failed/done/paused/queued/orphan/zombie）
     * @param why   为什么走到这个状态（只在「线程要退出」这些路径上填，比如「没有网络」）；
     *              为 null 表示这是打开页面时的普通快照
     * @param src   入口：downloads（下载页）/ exit（下载线程要退出了）
     *
     * 线程：主线程或下载线程都能调（只读内存状态）；脱敏由 Logx 统一做。
     */
    private void logState(Task t, Job j, String state, String why, String src) {
        try {
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("task", t.id);                                          // 任务 id
            d.put("name", t.name == null ? "" : t.name);                   // 文件名
            d.put("state", state);                                        // 状态（见上）
            d.put("status", t.status);                                    // 原始 status 数字（0 排队 / 1 运行 / 2 暂停 / 3 完成 / 4 失败）
            d.put("done", t.done);                                        // 已下字节
            d.put("size", t.size);                                        // 总大小（字节，0 = 还不知道）
            d.put("pct", t.size > 0 ? (int) (t.done * 100 / t.size) : 0); // 百分比 0-100
            d.put("host", hostOf(t.url));                                 // 当前用的域名
            d.put("mode", j != null ? (j.single ? "single" : "chunk")
                    : (Prefs.dlSingle(app) ? "single" : "chunk"));         // 单线程 / 分片
            if (j != null) {
                d.put("stall_ms", j.idleMs());                            // 多久没收到新字节（毫秒）
                d.put("thread", j.threadName.isEmpty() ? "?" : j.threadName); // 下载线程名
                d.put("thread_alive", j.alive());                         // 线程还活着吗（false = 已退出/被杀）
                d.put("thread_stack", j.stackTop());                      // 线程栈顶 4 行（看卡在 read 还是 write）
                d.put("conns", j.conns.size());                           // 当前开着的连接数
                d.put("retry", j.sameLineRetry);                          // 同线路已重连续传几次
                if (j.flow != null) d.put("flowId", j.flow.id);           // 这次下载的 flowId（和 dl.* / flow.download.end 串起来）
            } else {
                d.put("stall_ms", -1);                                    // 没有 Job：没有心跳可算，记 -1
                d.put("thread_alive", false);                             // 没有线程
                d.put("thread_stack", t.status == Task.DONE
                        ? "已完成" : "没有下载线程（任务没在跑或线程已退出）");
            }
            if (why != null && !why.isEmpty()) d.put("why", why);          // 为什么是这个状态（只在退出路径上有）
            d.put("tick_on", tickerOn);                                   // 进度 ticker 还在跑吗（false + running = 没人管了）
            d.put("entry", src == null ? "" : src);                        // 从哪个入口记的（downloads / exit）
            d.put("tasks", tasks.size());                                  // 当前一共几个任务

            String msg = "任务 " + (t.name == null ? t.id : t.name) + " · " + state
                    + " · " + (t.size > 0 ? (t.done * 100 / t.size) + "%" : t.done + "B")
                    + (j != null ? " · 静默 " + (j.idleMs() / 1000) + "s" : "")
                    + (why != null && !why.isEmpty() ? " · " + why : "");
            // 正常状态走 INFO；卡住 / 失败 / 孤儿 / 僵尸走 WARN（永远落盘）
            if ("running".equals(state) || "done".equals(state)
                    || "paused".equals(state) || "queued".equals(state)) {
                com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_STATE, msg, d);
            } else {
                com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_STATE, msg, d);
            }
        } catch (Throwable ignored) {
        }
    }

    private void logStall(Task t, long now) {
        try {
            Job j = jobs.get(t.id);
            if (j == null) return;                        // 没有下载线程：谈不上「多久没收到字节」（该由 dl.state 报 orphan）
            long[] m = meta.get(t.id);
            long taskStart = m == null ? j.connAt : m[0];
            long taskMs = Math.max(0, now - taskStart);   // 这次下载一共跑了多久（和 dl.hop 的 elapsed_ms 同一起点）
            long connMs = Math.max(0, now - j.connAt);    // 这条连接开了多久
            // 「最后一次收到数据」的时刻：lastByteAt 每建一条连接都会被重置成那一刻（见 run 循环），
            // 这里再和 connAt 取大的，保证 idle 一定从**本次连接**算起，不会跨连接、跨 hop、跨 job 累积。
            long idleFrom = Math.max(j.lastByteAt, j.connAt);
            long idle = Math.max(0, now - idleFrom);
            if (idle > taskMs) idle = taskMs;             // 护栏：卡住时长永远 ≤ 任务总时长（2.11.0 出现过 299s > 52.7s）
            if (idle < STALL_MS) return;                  // 没到 STALL_MS 不算卡
            if (now - j.stallLoggedAt < STALL_LOG_MS) return;   // 同一段卡住 20 秒内只记一条
            j.stallLoggedAt = now;
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("task", t.id);                          // 任务 id
            d.put("done", t.done);                        // 已下字节
            d.put("size", t.size);                        // 文件总大小，字节
            d.put("stall", idle);                         // **本次连接**多久没收到新字节（毫秒，≤ task_ms）
            d.put("conn_ms", connMs);                     // 这条连接开了多久（毫秒）
            d.put("task_ms", taskMs);                     // 这次下载一共跑了多久（毫秒，和 dl.hop 的 elapsed_ms 同起点）
            d.put("reconn", j.sameLineRetry);             // 同线路已经重连了几次（>0 说明「重连」也没救回来）
            if (t.speed > 0) d.put("speed", t.speed);     // 没有有效采样就不写（卡住时通常也确实没有）
            d.put("host", hostOf(t.url));                 // 卡住的这条线路
            d.put("mode", Prefs.dlSingle(app) ? "single" : "chunk");
            d.put("thread_alive", j.alive());             // 下载线程还在不在
            d.put("flowId", j.flow.id);                   // 属于哪次下载（主线程没绑 flow，必须显式带上，否则这条又是只有 traceId）
            com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                    com.xunliu.downloader.log.LogEvents.DL_STALL,
                    "下载卡住 " + (idle / 1000) + " 秒（本次连接 " + (connMs / 1000) + "s / 任务 " + (taskMs / 1000) + "s）· " + t.name, d);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 进度文案：分段拼，缺哪块就不拼它。
     * 以前是 "pct% · done / size · speed" 一条格式化串，speed 为 0 时 Fmt.speed() 返回空字符串，
     * 于是消息末尾留下一个孤零零的 "· " —— 日志里 8 条 dl.progress 全是 "… · " 结尾。
     */
    private static String pctText(Task t) {
        StringBuilder sb = new StringBuilder();
        if (t.size > 0) {
            sb.append(t.done * 100 / t.size).append('%')
                    .append(" · ").append(Fmt.size(t.done))
                    .append(" / ").append(Fmt.size(t.size));
        } else {
            sb.append("已下 ").append(Fmt.size(t.done)).append(" · 大小未知");
        }
        if (t.speed > 0) sb.append(" · ").append(Fmt.speed(t.speed));
        return sb.toString();
    }

    /**
     * 下载完成：dl.ok（耗时 / 平均速度 / 最终字节）。
     *
     * 平均速度按「本次真正下了多少字节 / 本次耗时」算 —— 断点续传时不会因为把之前
     * 那几个小时也算进来而虚高/虚低。
     *
     * <p>2.30.150 修「文案与数值不一致」：以前文案把 {@code Fmt.size(t.done)}（文件总大小）
     * 和「本次耗时 {@code ms}」并排放，续传任务就会读成「279.4 MB / 38s」，
     * 而 {@code avg} 的分子只是本次新增的那几 MB —— 三个数不在同一分母上，必然看着像算错。
     * 现在两套口径分开写死：
     * <ul>
     *   <li>会话口径 {@code session_*}：本次这一轮真正传的字节 / 这一轮的耗时，文案里就叫「本次」；</li>
     *   <li>全程口径 {@code total_*}：任务从创建到现在总共下了多少 / 花了多久（含暂停、换线、续传）。</li>
     * </ul>
     * 文案只把同一口径的数字放一句：本次 X（续传起点 Y）/ Ns / 速度；全程另起一句。
     * 这样「本次 6.0 MB / 38s」不会再被当成「279.4 MB / 38s」。
     */
    private void logOk(Task t, com.xunliu.downloader.log.Trace.Flow flow) {
        try {
            long nowMs = System.currentTimeMillis();
            long[] m = meta.get(t.id);
            long ms = m == null ? 0 : nowMs - m[0];          // 本次这一轮的耗时
            long base = m == null ? 0 : m[1];                 // 本次这一轮的起点字节（= 续传点）
            long bytes = Math.max(0, t.done - base);          // 本次这一轮真正传了多少
            long avg = ms > 0 ? bytes * 1000L / ms : 0;       // 本次均速 = 本次字节 / 本次耗时
            // 全程口径：整条任务从创建到收工（含所有暂停/换线/续传段）
            long totalMs = 0;
            long totalAvg = 0;
            if (t.createdAt > 0 && nowMs > t.createdAt) {
                totalMs = nowMs - t.createdAt;
                totalAvg = totalMs > 0 ? t.done * 1000L / totalMs : 0;
            }
            boolean resumed = base > 0;                       // 这一轮是从半截开始续的
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("task", t.id);
            d.put("name", t.name);
            d.put("done", t.done);                    // 文件最终总字节（= 续传起点 + 本次）
            d.put("size", t.size);                    // 文件声明大小
            // —— 会话口径（本次这一轮）——
            d.put("session_from", base);              // 本轮起点字节（0 = 全新下；>0 = 续传起点）
            d.put("session_bytes", bytes);            // 本轮实际传输字节
            d.put("session_ms", ms);                  // 本轮耗时
            d.put("session_avg", avg);                // 本轮均速 = session_bytes / session_ms
            d.put("session_text", Fmt.speed(avg));
            // —— 全程口径（任务生命周期）——
            d.put("total_bytes", t.done);
            d.put("total_ms", totalMs);
            d.put("total_avg", totalAvg);
            d.put("total_text", Fmt.speed(totalAvg));
            // —— 旧字段保留一版，值就等于会话口径（老日志解析脚本还能读）——
            d.put("ms", ms);
            d.put("avg", avg);
            d.put("avg_text", Fmt.speed(avg));
            d.put("hops", m == null ? 0 : m[2]);
            d.put("host", hostOf(t.url));
            d.put("mode", Prefs.dlSingle(app) ? "single" : "chunk");
            d.put("proxy", Mirrors.isProxyUrl(t.url));
            d.put("th", Thread.currentThread().getName());
            // 文案：同一口径放一句，续传时明确写「本次多少 MB、从多少 MB 续的」
            String head = "下载完成 " + t.name + " · " + Fmt.size(t.done);
            String sess = resumed
                    ? "（从 " + Fmt.size(base) + " 续 · 本次 " + Fmt.size(bytes) + "）"
                    : "";
            // 2.30.151：非续传时 head 已经写了总大小，这里不再重复一遍（上一版出现过
            // 「279.4 MB · 279.4 MB / 40s / 6.9 MB/s」这种同一数字连着写两次的文案）。
            String line1 = (resumed ? "本次 " : "") + (ms / 1000) + "s / " + Fmt.speed(avg);
            String line2 = (totalMs > 0 && !resumed)
                    ? ""                                        // 全新下一次到位时，全程与会话同口径，不重复写
                    : (totalMs > 0 ? " · 全程 " + (totalMs / 1000) + "s / " + Fmt.speed(totalAvg) : "");
            com.xunliu.downloader.log.Logx.key(com.xunliu.downloader.log.Logx.NET,
                    com.xunliu.downloader.log.LogEvents.DL_OK,
                    head + sess + " · " + line1 + line2, d);
            // flow.download.end（INFO）：成功收尾，带上耗时 / 最终字节 / 平均速度 / 走了几条线路
            if (flow != null) {
                org.json.JSONObject fd = new org.json.JSONObject();
                fd.put("task", t.id);                 // 任务 id
                fd.put("name", t.name);               // 文件名
                fd.put("done", t.done);               // 最终字节数
                fd.put("size", t.size);               // 文件总大小，字节
                fd.put("ms", ms);                     // 本次耗时，毫秒
                fd.put("avg", avg);                   // 本次均速 = session_bytes / session_ms
                // 2.30.150：和 dl.ok 同口径拆开，别再把总量配本次耗时
                fd.put("session_from", base);         // 本轮起点字节（>0 = 续传）
                fd.put("session_bytes", bytes);       // 本轮实际传输字节
                fd.put("session_ms", ms);
                fd.put("session_avg", avg);
                fd.put("total_bytes", t.done);
                fd.put("total_ms", totalMs);
                fd.put("total_avg", totalAvg);
                fd.put("hops", m == null ? 0 : m[2]); // 中途换了几次线路
                fd.put("host", hostOf(t.url));        // 最终下完的域名
                // 下面三个和 dl.ok 对齐，方便两边直接对照（2.8.0 补）
                fd.put("mode", Prefs.dlSingle(app) ? "single" : "chunk");  // 单线程 / 分片
                fd.put("proxy", Mirrors.isProxyUrl(t.url));                // 最终走的是不是加速镜像
                fd.put("avg_text", Fmt.speed(avg));                        // 平均速度的展示文案，如 "4.5 MB/s"
                flow.end(com.xunliu.downloader.log.LogEvents.FLOW_DOWNLOAD_END, true, fd, null);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 下载完成：复制一份到系统「下载」目录，并弹完成通知。 */
    /**
     * 算文件 SHA-256 和期望值比。期望值为空时永远返回 true（不参与判定）。
     *
     * <p>流式计算，128KB 一块，8MB 的包在手机上 ~40ms，比一次网络往返便宜得多。
     */
    private boolean digestOk(Task t) {
        java.io.File f = new File(t.path);
        if (!f.exists() || f.length() <= 0) return false;
        if (t.sha256 == null || t.sha256.isEmpty()) return true;
        java.io.FileInputStream in = null;
        try {
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            in = new java.io.FileInputStream(f);
            byte[] buf = new byte[128 * 1024];
            int r;
            while ((r = in.read(buf)) > 0) md.update(buf, 0, r);
            byte[] d = md.digest();
            StringBuilder sb = new StringBuilder(64);
            for (byte b : d) sb.append(String.format(java.util.Locale.US, "%02x", b));
            return sb.toString().equalsIgnoreCase(t.sha256);
        } catch (Throwable e) {
            // 算不出来（磁盘抖动 / 文件被占）就不拦：宁可放过也不要让「读一半失败」判成坏包
            return true;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private void publishDone(final Task t) {
        pool.execute(new Runnable() {
            @Override
            public void run() {
                // 2.30.163：摘要校验（照 GitApps 1.8 的 Hash verification failed for this line）。
                // 只有发布方给了 digest 才校验；没有就跳过（老仓库拿不到，不能因此拒收文件）。
                // 不通过就删文件、标失败 —— 镜像改包 / 中转注入都在这一步被挡在装安装器之前。
                if (t.sha256 != null && !t.sha256.isEmpty() && !digestOk(t)) {
                    try {
                        deleteQuietly(new File(t.path));
                    } catch (Throwable ignored) {
                    }
                    t.done = 0;
                    t.speed = 0;
                    t.status = Task.ERROR;
                    t.error = "下载内容和发布方的 SHA-256 对不上（可能被镜像/中转改过），已删除，换个线路重下";
                    try {
                        com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                                com.xunliu.downloader.log.LogEvents.DL_FAIL,
                                "摘要不符已删除 " + t.name, failInfo(t, t.error));
                    } catch (Throwable ignored) {
                    }
                    try {
                        Notify.done(app, t, null);
                    } catch (Throwable ignored) {
                    }
                    return;
                }
                String pub = null;
                try {
                    pub = PublicStore.publish(app, new File(t.path), t.name);
                } catch (Throwable ignored) {
                }
                if (pub != null) {
                    t.publicPath = pub;
                    save();
                }
                try {
                    // 关键：先把安装包包名记下来，再让「自动清空」把任务删掉。
                    // 仓库名优先用任务自己记的（镜像/加速链接反推不出来），最后才回退到 URL 解析
                    String full = t.repo == null ? "" : t.repo.trim();
                    if (full.isEmpty()) {
                        full = Follows.repoOf(t.sourceUrl == null || t.sourceUrl.isEmpty() ? t.url : t.sourceUrl);
                    }
                    if (!full.isEmpty()) {
                        Follows.learnFromFile(app, full, t.path);
                        Detect.invalidate();
                    }
                } catch (Throwable ignored) {
                }
                try {
                    Notify.done(app, t, pub);
                } catch (Throwable ignored) {
                }
                // 2.30.163：分级震动（照 GitApps 1.8 的 download done / install success 分开给手感）
                try {
                    Hap.play(app, Hap.DL_DONE);
                } catch (Throwable ignored) {
                }
                // 下完自动弹安装器：只在前台做（系统不让后台拉界面），
                // 后台就交给那条「点一下安装」的通知。
                try {
                    final File apkFile = new File(t.path);
                    // 2.16.9：自更新任务自己校验完再装（skipAutoInstall），不许引擎抢先装
                    if (Installer.isApk(apkFile) && !t.skipAutoInstall
                            && Prefs.autoInstall(app) && App.isForeground()) {
                        main.post(new Runnable() {
                            @Override
                            public void run() {
                                try {
                                    // 装完回来要立刻重查一次「本机版本 vs 作者最新」
                                    UpdateWatch.forceNext();
                                    if (!Installer.open(app, apkFile)) {
                                        Tip.show(app, "没有「安装未知应用」权限，已打开设置页", true);
                                    }
                                } catch (Throwable ignored) {
                                }
                            }
                        });
                    }
                } catch (Throwable ignored) {
                }
                // 下完自动把这条从列表清掉（文件不动），列表不再堆已完成项
                if (Prefs.autoClearDone(app)) {
                    main.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                clearFinished();
                            } catch (Throwable e) {
                                try {
                                    com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                                            "dl.clear.guard", "自动清完成项抛异常（已兜住）", e);
                                } catch (Throwable ignored) {
                                }
                            }
                        }
                    }, 1200);
                }
            }
        });
    }

    /** flow.download.end 用的最小字段集：任务、文件名、已下多少、总共多少。 */
    private org.json.JSONObject bytesInfo(Task t) {
        org.json.JSONObject d = new org.json.JSONObject();
        try {
            d.put("task", t.id);     // 任务 id
            d.put("name", t.name);   // 文件名
            d.put("done", t.done);   // 已下字节
            d.put("size", t.size);   // 文件总大小，字节
        } catch (Throwable ignored) {
        }
        return d;
    }

    /** dl.hop 的附加字段：从哪条换到哪条、已下多少、这次线路跑了多久。 */
    /**
     * dl.hop 的字段。
     *
     * @param t         任务
     * @param to        要切到的域名
     * @param reason    为什么换线路：idle（长时间没数据）/ zero-progress 10s（新连接 10 秒零进展）/ HTTP 码 / 异常
     * @param elapsedMs 从这次下载开始到现在过了多久（毫秒），一眼看出「换了多久才换」
     */
    private org.json.JSONObject hopInfo(Task t, String to, String reason, long elapsedMs) {
        org.json.JSONObject d = new org.json.JSONObject();
        try {
            long[] m = meta.get(t.id);
            d.put("task", t.id);
            d.put("from", hostOf(t.url));
            d.put("to", to == null ? "" : to);        // 要切到的域名
            d.put("reason", reason == null ? "" : reason);  // 换线路的原因
            d.put("elapsed_ms", elapsedMs);           // 从开始下载到这次换线路，共多少毫秒
            d.put("done", t.done);
            d.put("size", t.size);
            d.put("hops", m == null ? 0 : m[2]);
            // task_ms：任务总时长 —— 原来这里另有一个 ms 字段装的是同一个数（历史重复），2.16.4 删掉
            d.put("task_ms", m == null ? 0 : System.currentTimeMillis() - m[0]);
            d.put("mode", Prefs.dlSingle(app) ? "single" : "chunk");
            d.put("th", Thread.currentThread().getName());
        } catch (Throwable ignored) {
        }
        return d;
    }

    /**
     * 判失败后安排一次自动重试（2.16.4）。
     *
     * <p>为什么要它：60 秒零进展判失败时，用户往往已经放下手机了 —— 只给一个「重试」按钮，
     * 等于「失败之后还得人工回来点一次」。这里让引擎自己退避 30 秒再试一次。
     *
     * <p>三条约束：
     * <br>1) 每个任务只自动重试一次（{@link #MAX_AUTO_RETRY}），不会无限重试烧流量；
     * <br>2) 到点时如果状态已经不是 ERROR（用户手动重试了、删了、切了线路），就不动它；
     * <br>3) 重试会新建一个 Job（新 flowId、新线路锚点），日志里用 dl.retry 标出来。
     */
    private void scheduleRetry(final Task t, final String why) {
        try {
            final Integer n = autoRetried.get(t.id);
            final int cnt = n == null ? 0 : n;
            if (cnt >= MAX_AUTO_RETRY) return;
            autoRetried.put(t.id, cnt + 1);
            new Handler(Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    try {
                        if (t.status != Task.ERROR) return;      // 用户已经处理过，别抢他的操作
                        if (!tasks.contains(t)) return;          // 任务被删了（取消/清空）
                        org.json.JSONObject d = new org.json.JSONObject();
                        d.put("task", t.id);                     // 任务 id
                        d.put("name", t.name);                   // 文件名
                        d.put("after_ms", AUTO_RETRY_MS);        // 判失败后等了多久才重试
                        d.put("why", why);                       // 哪条规则判的失败（zero_progress …）
                        d.put("n", cnt + 1);                     // 第几次自动重试
                        d.put("done", t.done);                   // 重试时已下字节（接着续传）
                        com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                                com.xunliu.downloader.log.LogEvents.DL_RETRY,
                                "自动重试（第 " + (cnt + 1) + " 次）· " + t.name, d);
                        resume(t);
                    } catch (Throwable ignored) {
                    }
                }
            }, AUTO_RETRY_MS);
        } catch (Throwable ignored) {
        }
    }

    private org.json.JSONObject failInfo(Task t, String err) {
        org.json.JSONObject d = new org.json.JSONObject();
        try {
            long[] m = meta.get(t.id);
            long ms = m == null ? 0 : System.currentTimeMillis() - m[0];
            long base = m == null ? 0 : m[1];
            long avg = ms > 0 ? Math.max(0, t.done - base) * 1000L / ms : 0;
            d.put("task", t.id);
            d.put("repo", t.repo);
            d.put("done", t.done);
            d.put("size", t.size);
            d.put("pct", t.size > 0 ? (int) (t.done * 100 / t.size) : 0);
            d.put("url", t.sourceUrl == null ? t.url : t.sourceUrl);
            d.put("err", err);
            d.put("ms", ms);
            d.put("avg", avg);
            d.put("avg_text", Fmt.speed(avg));
            d.put("hops", m == null ? 0 : m[2]);
            d.put("host", hostOf(t.url));
            d.put("mode", Prefs.dlSingle(app) ? "single" : "chunk");
            d.put("anon", true);        // 公开资产匿名下载，不带 Authorization / Cookie
            d.put("ua", UA);
            d.put("proxy", Mirrors.isProxyUrl(t.url));
            d.put("th", Thread.currentThread().getName());
        } catch (Throwable ignored) {
        }
        return d;
    }

    private static String msgOf(Exception e) {
        String m = e == null ? "" : e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e == null ? "" : e.getClass().getSimpleName();
        return m;
    }

    /**
     * 把异常原文归类成「换线路原因」，写进 dl.hop / fallback.mirror 的 reason。
     *
     * 为什么需要：2.9.0 之前 reason 直接放 `e.getMessage()`，日志里就出现 `reason:"Socket closed"` ——
     * 那是我们自己 `disconnect()` 把读线程踢出来的**结果**，不是原因；用户看日志会以为「服务器关了连接」。
     * 现在 reason 只用下面这几个固定值，异常原文放到 detail 里对照：
     *
     *   zero_progress  新连接在宽限期内一个字节都没下（真正的「线路不给数据」）
     *   idle           连接空闲超时（掐断重连后仍没进展）
     *   connect_fail   DNS / 握手 / 拒绝连接（连都连不上）
     *   timeout        读超时
     *   socket_closed  我们主动断开造成的（结果，不是原因）
     *   http_403 / http_502 …  服务器返回了错误状态码
     *   error          其他
     */
    static String reasonOf(String raw) {
        if (raw == null) return R_ERROR;
        String m = raw.trim();
        if (m.isEmpty()) return R_ERROR;
        String low = m.toLowerCase();
        // HTTP 状态码：既可能是 "HTTP 403"，也可能是 "http_403"
        if (low.startsWith("http ")) {
            String code = m.substring(5).trim();
            if (!code.isEmpty()) return R_HTTP + code.split(" ")[0];
        }
        if (low.startsWith("http_")) return m;
        if (low.contains("socket closed") || low.contains("socket is closed")) return R_SOCKET_CLOSED;
        if (low.contains("timed out") || low.contains("timeout")) return R_TIMEOUT;
        if (low.contains("failed to connect") || low.contains("unable to resolve host")
                || low.contains("connection refused") || low.contains("econnrefused")
                || low.contains("network is unreachable") || low.contains("unknownhost")) {
            return R_CONNECT;
        }
        if (low.contains("unexpected end of stream") || low.contains("connection reset")
                || low.contains("broken pipe") || low.contains("eof")) {
            return R_SOCKET_CLOSED;   // 对端/中间设备断流：和被我们自己掐断归一类，但原文留在 detail
        }
        return R_ERROR;
    }

    /** 这次响应是不是网页（text/html）：Gitee 的登录页/错误页就是这种，不能当文件存。 */
    private static boolean isWebPage(Task t) {
        String ct = t == null ? null : t.ctype;
        if (ct == null) return false;
        // 只认 text/html：text/plain 也可能真是 .txt/.log 文件，别误伤正常的文本下载
        return ct.contains("text/html");
    }

    private void fail(Task t, Exception e, com.xunliu.downloader.log.Trace.Flow flow) {
        t.status = Task.ERROR;
        t.speed = 0;
        String m = e.getMessage();
        if (m == null || m.trim().isEmpty()) m = e.getClass().getSimpleName();
        t.error = m;
        // 下载失败的现场：任务、已下字节、线路、错误原文、耗时与均速（脱敏在 Logx 里统一做）
        try {
            org.json.JSONObject d = failInfo(t, m);
            com.xunliu.downloader.log.Logx.w(com.xunliu.downloader.log.Logx.NET,
                    com.xunliu.downloader.log.LogEvents.DL_FAIL, "下载失败 " + t.name + " · " + d.optString("pct") + "% 处 · " + m, d);
            // flow.download.end（失败）：这次下载没成，失败原因一起记下来
            if (flow != null) flow.end(com.xunliu.downloader.log.LogEvents.FLOW_DOWNLOAD_END, false,
                    bytesInfo(t), m);
        } catch (Throwable ignored) {
        }
        plog.remove(t.id);
    }

    /**
     * 单线程降级：一条连接、不带 Range 的普通 GET，顺序写到文件尾。
     *
     * 为什么要这个：日志里所有分片线程在 done:0 时同时拿到 HTTP 403，
     * 需要先分清「403 是并发分片（多连接 + Range）特有」还是「这个链接/出口本身就不让下」。
     * 打开 设置 →「单线程下载（排障）」再下一次同样的文件，能下 → 问题在分片请求；还是 403 → 问题在链接/网络。
     */

    /** 排障日志：这次用的是单线程还是分片、几路、是否支持 Range、目标主机。 */
    private void route(Task t, String mode) {
        try {
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("mode", mode);
            d.put("threads", t.chunkDone == null ? 1 : t.chunkDone.length);
            d.put("ranged", t.ranged);
            d.put("size", t.size);
            d.put("ua", UA);
            // 注意：以前这里叫 auth=false，结果被日志脱敏规则（SECRET_KEYS 里有 "auth"）替换成
            // "<redacted>"，看起来像「带了认证头」，其实是误报。现在改成 anon + hdrs 两个字段：
            // anon=true 表示匿名请求；hdrs 是真实发出去的请求头清单，任何新增的头都会出现在这里。
            d.put("anon", true);
            d.put("hdrs", headerSummary(t.ranged ? 0 : -1, sentCookie(t.url)));
            d.put("proxy", Mirrors.isProxyUrl(t.url));
            d.put("host", hostOf(t.url));
            d.put("done", t.done);
            if ("single".equals(mode)) {
                // 2.16.8：单线程是设置里的排障开关，用户自己选的，不是异常 → INFO。
                // 以前这里写 WARN，于是每开一次单线程下载就多一条黄字。
                com.xunliu.downloader.log.Logx.i(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_ROUTE, "单线程模式下载 " + t.name, d);
            } else {
                com.xunliu.downloader.log.Logx.i(com.xunliu.downloader.log.Logx.NET,
                        com.xunliu.downloader.log.LogEvents.DL_ROUTE, "分片模式下载 " + t.name, d);
            }
        } catch (Throwable ignored) {
        }
    }

    private void initChunks(Task t) {
        if (Prefs.dlSingle(app) || t.unknownSize || t.size <= 0) {
            // 排障开关：强制单连接、不用 Range（服务器不支持分段时也能下）
            t.ranged = false;
            t.chunkSize = Math.max(t.size, 1);
            t.chunkDone = new long[]{0};
            return;
        }
        // 2.30.12（照 GitApps 1.6.3.0 的 planChunks 口径改）：块规划**只由文件大小决定**，
        // 与「线程数」解耦 —— 原来的片数 = 线程数，用户把线程数从 4 调到 12，片规划跟着变，
        // 续传的 chunkDone 下标就对不上，只能整盘重下；解耦后线程数随便调，续传永远对得上。
        //
        // 块做小、块数做多，线程当「领块的工人」：谁先下完谁领下一块，快连接多干、慢连接少干，
        // 尾部最多只剩一小块在爬（这就是原来「下到 99% 还要等半天」的根治办法）。
        if (t.size < BLOCK_MIN_SIZE) {                        // 1MB 以下：单块单连接，切碎只会多付握手
            t.chunkSize = Math.max(t.size, 1);
            t.chunkDone = new long[1];
            return;
        }
        t.chunkSize = planChunkSize(t.size);                   // 纯由大小决定：续传校验才对得上
        t.chunkDone = new long[(int) ((t.size + t.chunkSize - 1) / t.chunkSize)];
    }

    /** 小于这个大小就单连接（切成两块省下的那点时间，不够两次握手）。 */
    private static final long BLOCK_MIN_SIZE = 1024 * 1024;
    /** 块数封顶：2.30.18 改成 128（对齐参考软件 planChunks 的 连接数×8 口径，279MB 文件正好 2.2MB/块）。 */
    private static final int MAX_BLOCKS = 256;

    /**
     * 块长规划：**只看文件大小**，与线程数、与设置无关。
     * 这样用户中途把线程数从 4 调到 16，续传的 chunkDone 下标依然一一对应；
     * 块长变了（老版本留下的 chunkDone）就整盘重置，绝不拿旧下标去拼新文件。
     */
    private static long planChunkSize(long size) {
        if (size <= 0) return 1;
        if (size < BLOCK_MIN_SIZE) return size;                // 1MB 以下：单块
        long block = 512 * 1024;                               // 2.30.418：1MB → 512KB，20MB 的包就是 40 块，尾块只剩 1 路的时间减半
        // 2.30.18：块数按 128 封顶而不是「1MB 一切到底」。279MB 的文件就是 128 块 × 2.2MB，
        // 和参考软件「16 连接 × 8 块」的块长一致 —— 块太小的话每块都要重付一次响应头延迟。
        long n = Math.min(MAX_BLOCKS, Math.max(1, (size + block - 1) / block));
        return (size + n - 1) / n;                             // 均分回填，保证 n 块刚好铺满 size
    }

    /**
     * 分片下载：**一片先自己重试**，连续失败才把异常抛给 runChunks 去换线路。
     *
     * 2.23.6：以前任意一片抛一次异常（一次 503、一次连接被重置）就让整轮 abort，
     * 其余 7 片已经下好的字节虽然还在 chunkDone 里，但这条线路会被 markBad 拉黑换走 ——
     * 一次瞬时错误白扔掉一条本来最快的线路。现在片内先续传重试（Range 从 start+chunkDone 接），
     * 只有主线程判定卡住（abort/hopNow）、用户暂停取消、服务器明确不支持分段，才立刻上抛。
     */
    private void fetchChunk(Job job, int idx, ThreadView tv) throws IOException {
        int attempt = 0;
        while (true) {
            try {
                fetchChunkOnce(job, idx, lineForBlock(job, idx, attempt), tv);
                return;
            } catch (IOException e) {
                if (job.abort || job.hopNow || job.paused || job.cancelled) throw e;
                if ("服务器不支持分段下载".equals(e.getMessage())) throw e;
                if (++attempt > CHUNK_TRY) throw e;
                try {
                    Thread.sleep(300L * attempt);
                } catch (InterruptedException ie) {
                    throw e;
                }
            }
        }
    }

    /** 一片最多额外重试几次（首次 + 2 次）。 */
    private static final int CHUNK_TRY = 2;

    /**
     * 2.30.14：块级跨线路（照 GitApps 的线路池思路，但更进一步）。
     *
     * 为什么：反代普遍按「单 IP / 单域名」限速，一个文件所有分片打同一条线，
     * 加到 24 路也只是把那条线的限额切得更细 —— 这就是「它 10MB/s、我们 2MB/s」的
     * 天花板所在。把块按 idx 轮转摊到多条候选线上，每条线只要出 1MB/s，
     * 10 条线就能叠到 10MB/s。重试时换下一条线，不整轮 abort。
     */
    /**
     * 把跨线池补够（2.30.25）。
     *
     * 原来 pool 只有「测速读到字节且 ≥50KB/s」的那几条，常见只剩 1 条 → lineForBlock 直接返回
     * 单线路，16 个 worker 全挤在同一个 host 上。HttpURLConnection 到同一 host 的并发连接是有限
     * 的（系统连接池就那么几条），再多线程也是排队 —— 这才是「线程数调上去了速度不涨」的真因。
     * GitApps 那张截图写的是「第 1/13 条线路」，它本来就是十几条线一起拉。
     *
     * 所以这里把池子补到 want 条（默认 4~8，看线程数），优先已测速的，不够按镜像历史优先级补。
     */
    private void ensureGauge(java.util.List<String> pool, java.util.List<String> all, int threads) {
        if (pool == null || all == null || all.isEmpty()) return;
        int want = Math.max(8, Math.min(16, Math.max(8, threads)));
        for (int i = 0; i < all.size() && pool.size() < want; i++) {
            String u = all.get(i);
            if (u != null && !pool.contains(u)) pool.add(u);
        }
    }

    private String lineForBlock(Job job, int idx, int attempt) {
        java.util.List<String> pool = job.gauge;
        // 没测速 / 只有一条活线 / 干脆全死了 → 一律单线走当前线路（2.30.13 之前的稳行为）
        if (pool == null || pool.size() <= 1) return job.t.url;
        ensureGauge(pool, job.lines, threads);
        int size = pool.size();
        // 2.30.418：不再死轮转 —— 同 host 已经压了 HOST_MAX_CONN 条就换下一个出口；
        // 全都满了才退回轮转（这时瓶颈不在出口数，而是在源本身）。
        String fallback = null;
        int bestLoad = Integer.MAX_VALUE;
        for (int k = 0; k < size; k++) {
            String u = pool.get((idx + attempt + k) % size);
            if (fallback == null) fallback = u;
            int load = hostLoad(hostOf(u));
            if (load < HOST_MAX_CONN) return u;
            if (load < bestLoad) bestLoad = load;
        }
        return fallback;
    }

    private void fetchChunkOnce(Job job, int idx, String url, ThreadView tv) throws IOException {
        final String host = hostOf(url);
        hostEnter(host);
        try {
            fetchChunkBody(job, idx, url, tv);
        } finally {
            hostExit(host);
        }
    }

    private void fetchChunkBody(Job job, int idx, String url, ThreadView tv) throws IOException {
        final Task t = job.t;
        long start = idx * t.chunkSize;
        long end = Math.min(t.size - 1, start + t.chunkSize - 1);
        if (idx == t.chunkDone.length - 1) end = t.size - 1;
        long pos = start + t.chunkDone[idx];
        if (pos > end) return;

        HttpURLConnection c = open(t, url, pos, end);
        // 关键（2.12.0）：**打开就登记**。原来要等 getResponseCode() 返回才 conns.add，
        // 于是握手/等响应头阶段主线程手里根本没有连接可掐 —— 5 秒就判了「零进展要换线路」，
        // 却只能干等连接超时（9s）甚至重定向再来一轮，日志上就是「判定很快、换线路 28 秒后才发生」。
        job.conns.add(c);
        job.lastByteAt = System.currentTimeMillis();
        int code;
        try {
            code = c.getResponseCode();
        } catch (IOException e) {
            job.conns.remove(c);
            try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
            throw e;
        }
        if (job.abort || job.cancelled || job.paused) {
            // 握手这一下已经花掉几秒、期间主线程判定要换线路了：立刻退出，不要再接着下载
            job.conns.remove(c);
            try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
            throw new IOException("aborted");
        }
        if (code != 206 && code != 200) {
            job.conns.remove(c);
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        // 2.30.477：分片模式只认 206。以前放过 idx==0 的 200 —— 断点续传时 chunk 0 的 pos 可能 >0，
        // 服务端回整包从 0 开始，我们却直接写到 pos，整块错位还照样算成功。
        if (code == 200) {
            job.conns.remove(c);
            c.disconnect();
            throw new IOException("服务器不支持分段下载");
        }
        // 2.23.6：Range 必须真的被尊重。以前只认 206 状态码就往下写 ——
        // 镜像把上游整段拉齐再回包、或 tag 被重新上传换了文件时，写进去的字节会错位：
        // 进度看着在涨、文件却是坏的。这里核对起点与总长，不符直接判这一片失败。
        // 2.30.477：206 必须带合法 Content-Range，缺头也判失败（以前 from=-1 直接跳过校验）。
        String cr = c.getHeaderField("Content-Range");
        long from = contentRangeStart(cr);
        if (from < 0 || from != pos) {
            job.conns.remove(c);
            c.disconnect();
            throw new IOException(from < 0
                    ? "206 缺少 Content-Range"
                    : "分片起点不符（要 " + pos + "，服务器给 " + from + "）");
        }
        long tot = parseContentRange(cr);
        if (tot > 0 && t.size > 0 && tot != t.size) {
            job.conns.remove(c);
            c.disconnect();
            throw new IOException("文件大小变了（" + tot + " ≠ " + t.size + "）");
        }
        // 2.30.163 防护①②（照 GitApps 1.8 的两条原文补的）
        // ① 重定向到明文 http：镜像 302 到 http:// 等于给中间人一把刀（可改包、可注广告），直接换线。
        //    判断的是**跟随重定向之后**的最终地址（c.getURL()），不是我们传进去的那条 https。
        try {
            java.net.URL fu = c.getURL();
            if (fu != null && !"https".equalsIgnoreCase(fu.getProtocol())) {
                job.conns.remove(c);
                c.disconnect();
                throw new IOException("这条线重定向到了明文 http，已拦下");
            }
        } catch (java.net.MalformedURLException ignored) {
        }
        // ② 网页冒充文件：镜像挂掉时常见「HTTP 200 + text/html」的错误页。
        //    以前只有未知大小那条路（runSingle）判，已知大小这条路会把错误页当正文写进 .apk，
        //    用户下完点安装才炸。这里在拿流之前就判，一个字节都不写。
        // 2.30.477：每条分片线程都在写共享的 t.ctype，互相覆盖；这里用局部 contentType 判网页。
        String contentType = null;
        try {
            String ctype = c.getHeaderField("Content-Type");
            contentType = ctype == null ? "" : ctype.toLowerCase(java.util.Locale.US);
        } catch (Throwable ignored) {
        }
        if (contentType != null && contentType.contains("text/html")) {
            job.conns.remove(c);
            c.disconnect();
            throw new IOException("这条线返回的是网页而不是文件（镜像错误页）");
        }
        InputStream in = c.getInputStream();
        ensureParent(t.path);
        RandomAccessFile raf = new RandomAccessFile(t.path, "rw");
        raf.seek(pos);
        // 2.30.11：16KB → 128KB。走反代时 RTT 常在 200ms 以上，缓冲区越小、
        // 每个 read 前后那点锁与统计开销越多，实际吞吐被拖在「每包一次系统调用」的量级上。
        // 128KB × 最多 16 片 = 2MB 堆，可接受。
        byte[] buf = new byte[128 * 1024];
        long lastSave = System.currentTimeMillis();
        try {
            int r;
            while (pos <= end && (r = in.read(buf)) > 0) {
                if (job.cancelled || job.paused || job.abort) break;
                int n = (int) Math.min(r, end - pos + 1);
                raf.write(buf, 0, n);
                pos += n;
                synchronized (t) {
                    t.chunkDone[idx] += n;
                    t.done += n;
                }
                if (tv != null) {                  // UI 明细（只读字段，写在这里最省事）
                    tv.blockDone = t.chunkDone[idx];
                    tv.total += n;
                }
                long now = System.currentTimeMillis();
                job.lastByteAt = now;                       // 有进展就刷新「最后活动时间」
                job.logProgress();                           // 5 秒一条，跑在下载线程里
                if (now - lastSave > 5000) {
                    lastSave = now;
                    save();
                }
            }
            // 2.23.6：读到的字节必须真的补齐到片尾。以前服务器提前 EOF 时这里静默返回，
            // 整轮 done < size 却没人报错，run() 的 while 直接换个 guard 继续、
            // 最后线程跑完但状态还是 RUNNING —— 就是那种「一直显示在跑、其实线程没了」的僵尸任务。
            // 现在抛出去，交给片内重试（续传）或换线路，实在不行就明确失败。
            if (!job.cancelled && !job.paused && !job.abort && pos <= end) {
                throw new IOException("片未下满（还差 " + (end - pos + 1) + " 字节）");
            }
            // 2.30.13：正常下满一片**不断连**。原来这里无条件 c.disconnect()，
            // 每片都强制关 socket，keep-alive 池白建 —— 1MB 一块、20MB 的文件就是
            // 20 次 DNS+TCP+TLS（走反代每次 0.5~1.5 秒），2.30.12 把块切小之后
            // 这笔开销跟着翻倍，这就是「改完还是慢」的账。
            // 现在只关流、连接交回池里，下一块同域名直接用现成连接。
        } catch (IOException e) {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            c.disconnect();                       // 真出错才扔掉这条连接
            job.conns.remove(c);
            throw e;
        } finally {
            try {
                raf.close();
            } catch (Exception ignored) {
            }
            try {
                in.close();                       // 读完 body 才回池（不 disconnect）
            } catch (Exception ignored) {
            }
            if (job.abort || job.cancelled || job.hopNow) {
                c.disconnect();                   // 被主线程掐掉/换线路：必须硬关
            }
            job.conns.remove(c);
        }
    }

    /** 普通 GET（不带 Range），从 t.done 处继续，顺序写文件。 */
    private void fetchSingle(Job job) throws IOException {
        final Task t = job.t;
        // 大小未知（chunked）时没法续传：重试就从 0 重新写，字节数也归零，免得 done 越累越大
        if (t.unknownSize) {
            t.done = 0;
            if (t.chunkDone != null && t.chunkDone.length > 0) t.chunkDone[0] = 0;
        }
        long pos = Math.max(0, Math.min(t.done, t.size));
        // 注意：单线程模式故意不带 Range（排障开关的本意就是避开「带 Range 就 403」的服务器），
        // 续传靠下面的 skip 把前面已下的字节读掉。分段模式才用 Range 精确续传。
        HttpURLConnection c = open(t, t.url, -1, -1);
        job.conns.add(c);                       // 同 fetchChunk：握手阶段就登记，主线程才掐得动
        job.lastByteAt = System.currentTimeMillis();
        int code;
        try {
            code = c.getResponseCode();
        } catch (IOException e) {
            job.conns.remove(c);
            try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
            throw e;
        }
        if (job.abort || job.cancelled || job.paused) {
            job.conns.remove(c);
            try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
            throw new IOException("aborted");
        }
        if (code != 200 && code != 206) {
            job.conns.remove(c);
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        // 2.30.477：单连接续传前核对长度/范围。服务端换了文件还按旧 pos 跳过前面字节，
        // 会把新文件后半段拼到旧文件后面，下完能装但内容错。
        long singleSkip = pos;
        if (code == 206) {
            String cr = c.getHeaderField("Content-Range");
            long from = contentRangeStart(cr);
            if (from < 0) {
                job.conns.remove(c);
                c.disconnect();
                throw new IOException("206 缺少 Content-Range");
            }
            long tot = parseContentRange(cr);
            if (tot > 0 && t.size > 0 && tot != t.size) {
                job.conns.remove(c);
                c.disconnect();
                throw new IOException("文件大小变了（" + tot + " ≠ " + t.size + "）");
            }
            if (from > pos) {
                job.conns.remove(c);
                c.disconnect();
                throw new IOException("续传起点不符（要 " + pos + "，服务器给 " + from + "）");
            }
            singleSkip = pos - from;   // 正常 from=0 → 跳过 pos；若代理回 from=pos 则不需要跳
        } else if (t.size > 0 && pos > 0) {
            long cl = c.getContentLength();
            if (cl > 0 && cl != t.size) {
                job.conns.remove(c);
                c.disconnect();
                throw new IOException("文件大小变了（" + cl + " ≠ " + t.size + "）");
            }
        }
        String ctLower = null;
        try {
            String ct = c.getHeaderField("Content-Type");
            ctLower = ct == null ? "" : ct.toLowerCase(java.util.Locale.US);
            t.ctype = ctLower;
        } catch (Throwable ignored) {
        }
        // 2.30.163：② 网页冒充文件 —— 单连接路径以前只在「大小未知」分支（runSingle）事后判，
        // 已知大小的包被镜像换成错误页时会一路写完，这里提前拦。
        // 例外：gitee 的 archive 走的就是这条线，登录态失效回登录页时下面 runSingle 还要判一次，
        // 提前拦只会少写一堆垃圾字节，不影响正常 zip 下载（zip 的 Content-Type 是 octet-stream）。
        if (ctLower != null && ctLower.contains("text/html")) {
            job.conns.remove(c);
            c.disconnect();
            throw new IOException("这条线返回的是网页而不是文件（镜像错误页）");
        }
        // ① 明文 http：同样看跟随重定向后的真实地址
        try {
            java.net.URL fu = c.getURL();
            if (fu != null && !"https".equalsIgnoreCase(fu.getProtocol())) {
                job.conns.remove(c);
                c.disconnect();
                throw new IOException("这条线重定向到了明文 http，已拦下");
            }
        } catch (java.net.MalformedURLException ignored) {
        }
        InputStream in = c.getInputStream();
        try {
            ensureParent(t.path);
            RandomAccessFile raf = new RandomAccessFile(t.path, "rw");
            try {
                raf.seek(pos);
                // 断点续传但服务器返回整包（200）/206 起点为 0：先跳过前面已写的字节
                long skip = singleSkip;
                // 2.19.5：96KB → 16KB。单条连接 16KB 已能跑满常见带宽，分片 16 条时省下的堆是 1.2MB 级别
                // 2.23.4：未知大小（Gitee 的 chunked 归档）只有这一条连接在跑，读缓冲给到 64KB，
                // 同样的流量少一半 read 次数；已知大小的分片走 16KB 不变。
                byte[] buf = new byte[128 * 1024];
                while (skip > 0) {
                    // 续传跳过 2.4MB 也可能要几百毫秒到几秒：中途被判定换线路就别跳了，直接退出
                    if (job.abort || job.cancelled || job.paused) return;
                    int r = in.read(buf, 0, (int) Math.min(buf.length, skip));
                    if (r <= 0) break;
                    skip -= r;
                    job.lastByteAt = System.currentTimeMillis();   // 跳过已在盘的字节也算「有数据」
                }
                long lastSave = System.currentTimeMillis();
                int r;
                while ((r = in.read(buf)) > 0) {
                    if (job.cancelled || job.paused || job.abort) break;
                    // 2.30.163：总大小未知时的字节闸（GitApps 1.8 的 unknown-total cap）。
                    // 超了就当作这条线不可信：停线、删半包，交给上层换线重下。
                    if (t.unknownSize && t.done + r > MAX_UNKNOWN_BYTES) {
                        try {
                            raf.close();
                        } catch (Exception ignored) {
                        }
                        deleteQuietly(new File(t.path));
                        t.done = 0;
                        if (t.chunkDone != null && t.chunkDone.length > 0) t.chunkDone[0] = 0;
                        job.conns.remove(c);
                        c.disconnect();
                        throw new IOException("这条线不收口，已超过 " + (MAX_UNKNOWN_BYTES / 1024 / 1024) + "MB 上限，停线换线");
                    }
                    raf.write(buf, 0, r);
                    pos += r;
                    synchronized (t) {
                        if (t.chunkDone != null && t.chunkDone.length > 0) t.chunkDone[0] += r;
                        t.done += r;
                    }
                    long now = System.currentTimeMillis();
                    job.lastByteAt = now;
                    job.logProgress();
                    if (now - lastSave > 5000) {
                        lastSave = now;
                        save();
                    }
                }
            } finally {
                try {
                    raf.close();
                } catch (Exception ignored) {
                }
            }
        } finally {
            try {
                in.close();
            } catch (Exception ignored) {
            }
            c.disconnect();
            job.conns.remove(c);
        }
    }

    // ---------------------------------------------------------------- 探测文件信息

    private void probe(Task t) throws IOException {
        boolean single = Prefs.dlSingle(app);
        HttpURLConnection c = open(t, t.url, single ? -1 : 0, single ? -1 : 0);
        int code = c.getResponseCode();
        long total;
        boolean ranged;
        if (code == 206) {
            ranged = true;
            total = parseContentRange(c.getHeaderField("Content-Range"));
        } else if (code == 200) {
            ranged = false;
            total = c.getContentLength();
        } else {
            c.disconnect();
            throw new IOException("HTTP " + code);
        }
        String cd = c.getHeaderField("Content-Disposition");
        try {
            String ct = c.getHeaderField("Content-Type");
            t.ctype = ct == null ? "" : ct.toLowerCase(java.util.Locale.US);
        } catch (Throwable ignored) {
        }
        // 2.30.477：探测阶段就拦网页错误页，别拿 HTML 的 Content-Length 当安装包大小往下走。
        if (isWebPage(t)) {
            c.disconnect();
            throw new IOException("这条线返回的是网页而不是文件（镜像错误页）");
        }
        c.disconnect();

        if (total <= 0) {
            // 有些服务端（Gitee 的 zipball / blazearchive）是 chunked，既不给长度也不支持 Range。
            // 以前这里直接抛「服务器未返回文件大小」把任务判死；现在改成「大小未知」，
            // 走单线程读到 EOF，读完把实际字节数补回 size。
            t.size = 0;
            t.ranged = false;
            t.unknownSize = true;
        } else {
            t.size = total;
            // 2.23.6：512KB → 2MB。小文件分段只会把握手时间翻几倍（8 条连接 = 8 次 DNS+TCP+TLS），
            // 收益远小于开销；2MB 以上分段才开始明显快。
            // 2.30.12：2MB → 1MB，与 initChunks 的单进程门槛（BLOCK_MIN_SIZE）对齐
            t.ranged = ranged && total > BLOCK_MIN_SIZE;
            t.unknownSize = false;
        }

        String fn = filenameFromDisposition(cd);
        if (fn != null && !fn.isEmpty()) {
            String candidate = sanitize(fn);
            if (extensionOf(candidate) == null) {
                String e = extensionOf(t.name);
                if (e != null) candidate = candidate + "." + e;
            }
            if (!candidate.equals(t.name)) {
                t.name = candidate;
                t.path = new File(downloadDir(), uniqueName(candidate, t.id)).getAbsolutePath();
            }
        }
    }

    /**
     * 实测这条线路到底能不能分段（2.30.22）。
     *
     * 为什么不信 header / 状态码：{@link #sampleSpeed} 的首跳采样是普通 GET（刻意不带 Range，
     * 否则中转会先向上游拉齐整段，采样窗口内一字节都收不到），它回的 200 跟「服务器支不支持 Range」
     * 半毛钱关系都没有。唯一可靠的办法是自己发几个真带 Range 的请求，看回 206 还是 200。
     *
     * 取三个点：文件头 1KB、文件尾 1KB、第二块起点 1KB。三个都 206 才认。中途 302 由
     * HttpURLConnection 自己跟（setInstanceFollowRedirects(true)），拿到的仍是最终响应码。
     *
     * @return true = 可以按块并行下载
     */
    private boolean verifyRanged(Task t) {
        if (t == null || t.url == null || t.size <= 0) return false;
        long block = planChunkSize(t.size);
        long[] starts = {0L, Math.max(0L, t.size - 1024L), Math.max(0L, block)};
        java.util.Set<Long> seen = new java.util.HashSet<>();
        for (long st : starts) {
            if (st >= t.size) continue;
            if (!seen.add(st)) continue;                       // 小文件里三个点可能重合，只测一次
            long en = Math.min(t.size - 1L, st + 1023L);
            HttpURLConnection c = null;
            try {
                c = open(t, t.url, st, en);
                c.setConnectTimeout(9000);     // 首跳可能 302 到签名 URL，6 秒在移动网络下不够
                c.setReadTimeout(12000);
                int code = c.getResponseCode();
                if (code == 206) {
                    // 2.30.477：206 也要核对 Content-Range 起点/总长；缺头或起点不对直接判不可分段，
                    // 不然修完 fetch 的严格校验后会在分片阶段才一片片失败。
                    String crv = c.getHeaderField("Content-Range");
                    long gotFrom = contentRangeStart(crv);
                    long gotTot = parseContentRange(crv);
                    if (gotFrom != st || (gotTot > 0 && gotTot != t.size)) {
                        t.rangeWhy = gotFrom < 0 ? "206 缺少 Content-Range"
                                : (gotFrom != st ? "Content-Range 起点不符" : "Content-Range 总长不符");
                        return false;
                    }
                }
                if (code != 206) {
                    t.rangeWhy = "HTTP " + code;
                    try {
                        org.json.JSONObject d = new org.json.JSONObject();
                        d.put("task", t.id);
                        d.put("host", hostOf(t.url));
                        d.put("code", code);                  // 实际回的码：200 = 忽略 Range，其他 = 异常
                        d.put("start", st);                   // 试探的起点字节
                        d.put("end", en);                     // 试探的终点字节
                        com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                                com.xunliu.downloader.log.LogEvents.DL_SPEEDTEST,
                                "分段实测 不可分段 · HTTP " + code + " · " + hostOf(t.url), d);
                    } catch (Throwable ignored) {
                    }
                    return false;
                }
            } catch (Throwable e) {
                String m = String.valueOf(e.getMessage());
                t.rangeWhy = m.length() > 40 ? m.substring(0, 40) : m;
                try {
                    org.json.JSONObject d = new org.json.JSONObject();
                    d.put("task", t.id);
                    d.put("host", hostOf(t.url));
                    d.put("start", st);
                    d.put("err", String.valueOf(e.getMessage()));
                    com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                            com.xunliu.downloader.log.LogEvents.DL_SPEEDTEST,
                            "分段实测 探测异常 · " + hostOf(t.url), d);
                } catch (Throwable ignored) {
                }
                return false;
            } finally {
                if (c != null) c.disconnect();
            }
        }
        t.rangeWhy = null;
        try {
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("task", t.id);
            d.put("host", hostOf(t.url));
            d.put("block", block);                             // 每块大小
            d.put("blocks", (t.size + block - 1) / block);      // 总块数
            d.put("size", t.size);
            com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.NET,
                    com.xunliu.downloader.log.LogEvents.DL_SPEEDTEST,
                    "分段实测 可分段 " + (block / 1024) + "KB/块 · " + ((t.size + block - 1) / block)
                            + " 块 · " + hostOf(t.url), d);
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** 下载请求统一 UA（日志里也会原样记下来，方便对比 403 现场）。 */
    static final String UA = "Mozilla/5.0 (Linux; Android 13; Mobile) AppleWebKit/537.36 "
            + "(KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36 XunLiu/1.0";

    private HttpURLConnection open(Task t, String url, long start, long end) throws IOException {
        // 护栏：需要认证的任务，绝不允许把请求发到第三方中转（gh-proxy 这类代理能看到 Authorization）
        if (t != null && t.needAuth && Mirrors.isProxyUrl(url)) {
            throw new IOException("认证请求不走第三方中转：" + hostOf(url));
        }
        // 2.30.17：**显式不走系统代理**（GitApps 那套 Dart HttpClient 的默认行为就是这个）。
        // Android 的 HttpURLConnection 默认读 ProxySelector：手机上只要设了 WiFi 代理 / 全局
        // HTTP 代理（Clash 的 HTTP 模式、AdGuard、PAC 之类），我们的每个分片都会被塞进那条
        // 本地代理再出海，等于「反代 + 本地代理」两次绕行，速度被压到十几 KB/s 太正常。
        // 对端本来就是国内的 gh-proxy 前缀域名，走代理没有任何收益，只有损耗。
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection(java.net.Proxy.NO_PROXY);
        c.setConnectTimeout(9000);
        c.setReadTimeout(READ_TIMEOUT_MS);   // 15 秒一个字节都收不到就超时，别干等 30 秒
        c.setInstanceFollowRedirects(true);
        c.setUseCaches(false);
        applyDownloadHeaders(c, start, end);
        return c;
    }

    /**
     * 下载请求头：**只发这四个**（+ 需要分段时加 Range）。
     *
     * 公开仓库的 Release 资产是匿名的，不需要 Authorization；而且 Release 资产会被 302 到
     * release-assets.githubusercontent.com 的签名 URL，那边收到 Authorization 反而会直接 403。
     * 走 gh-proxy 这类第三方中转时更不能带 —— 代理能看到整个请求头，等于把 token 送出去。
     *
     * 所以这里刻意不设 Cookie / Authorization / X-GitHub-*：不是「忘了」，是这个方法就只允许这几个头。
     * 以后真要给私有仓库鉴权，只允许直连 github.com（见 open() 的护栏），不要在这里加。
     */
    private void applyDownloadHeaders(HttpURLConnection c, long start, long end) {
        c.setRequestProperty("User-Agent", UA);
        c.setRequestProperty("Accept", "*/*");
        c.setRequestProperty("Accept-Encoding", "identity");
        c.setRequestProperty("Connection", "keep-alive");
        // Gitee：从站内 WebView 登录过后，CookieManager 里存着 gitee 的登录态。
        // 有些归档/附件不给匿名下，带上 Cookie 才能成。只对 gitee.com 加，
        // GitHub 那条「只发四个头、鉴权只走直连」的约定原样不动。
        String url0 = c.getURL() == null ? "" : c.getURL().toString();
        if (url0.contains("gitee.com")) {
            try {
                String ck = android.webkit.CookieManager.getInstance().getCookie(url0);
                if (ck != null && !ck.isEmpty()) c.setRequestProperty("Cookie", ck);
            } catch (Throwable ignored) {
            }
        }
        if (start >= 0) {
            c.setRequestProperty("Range", "bytes=" + start + "-" + (end >= 0 ? String.valueOf(end) : ""));
        }
    }

    /** 请求头清单（写日志用，避免再去猜「到底带了什么」）。 */
    static String headerSummary(long start, boolean cookie) {
        String base = start >= 0
                ? "user-agent,accept,accept-encoding,connection,range"
                : "user-agent,accept,accept-encoding,connection";
        return cookie ? base + ",cookie" : base;
    }

    /** 这条 URL 发请求时会不会真的带上 Cookie（gitee 且 CookieManager 里有值）。 */
    static boolean sentCookie(String url) {
        if (url == null || !url.contains("gitee.com")) return false;
        try {
            String ck = android.webkit.CookieManager.getInstance().getCookie(url);
            return ck != null && !ck.isEmpty();
        } catch (Throwable e) {
            return false;
        }
    }

    private static String hostOf(String url) {
        if (url == null) return "";
        int i = url.indexOf("://");
        String rest = i < 0 ? url : url.substring(i + 3);
        int j = rest.indexOf('/');
        return j < 0 ? rest : rest.substring(0, j);
    }

    /**
     * 完成后的文件头校验（2.23.6）：APK / ZIP 一定是 PK 开头。
     *
     * 防三种「下完但是坏的」：
     *   1. 已知大小的地址被镜像返回 HTML 错误页（未知大小那条路已单独判）；
     *   2. 206 分片拼接错位（老任务留下的 chunkDone 对不上新文件）；
     *   3. 服务端把同一个文件名换成了新内容（大小一致、内容不同）。
     *
     * 返回 null = 没问题；返回字符串 = 坏在哪（给用户看的话，直接进 t.error）。
     */
    private String badMagic(Task t) {
        String n = t.name == null ? "" : t.name.toLowerCase(java.util.Locale.US);
        boolean zip = n.endsWith(".apk") || n.endsWith(".apks") || n.endsWith(".xapk")
                || n.endsWith(".apkm") || n.endsWith(".zip");
        if (!zip) return null;
        String p = t.path;
        if (p == null || p.trim().isEmpty()) return null;
        try {
            java.io.RandomAccessFile r = new java.io.RandomAccessFile(p, "r");
            try {
                long len = r.length();
                if (len < 4) return "文件不完整（只有 " + len + " 字节）";
                byte[] h = new byte[4];
                r.readFully(h);
                boolean pk = h[0] == 'P' && h[1] == 'K'
                        && ((h[2] == 3 && h[3] == 4)          // 正常条目
                        || (h[2] == 5 && h[3] == 6)           // 空归档
                        || (h[2] == 7 && h[3] == 8));         // 分卷归档
                if (pk) return null;
                String head = new String(h, java.nio.charset.StandardCharsets.ISO_8859_1)
                        .toLowerCase(java.util.Locale.US);
                if (head.startsWith("<") || head.startsWith("htt")) {
                    return "服务器返回的是网页而不是文件（多半要登录，或这条线路 404）——换条线路重试";
                }
                return "文件头不对（不是有效的 zip/apk），可能线路返回了错误页——重试或换条线路";
            } finally {
                try {
                    r.close();
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable e) {
            return null;   // 读不出来就不判（被占用/权限），别把好文件误杀
        }
    }

    /** "bytes 123-456/789" 里的起点 123（2.23.6 分片校验用）；解析不出返回 -1。 */
    private long contentRangeStart(String v) {
        if (v == null) return -1;
        int sp = v.indexOf(' ');
        int dash = v.indexOf('-', sp + 1);
        if (sp < 0 || dash < 0 || dash <= sp) return -1;
        try {
            return Long.parseLong(v.substring(sp + 1, dash).trim());
        } catch (Exception e) {
            return -1;
        }
    }

    private long parseContentRange(String v) {
        if (v == null) return -1;
        int i = v.lastIndexOf('/');
        if (i < 0) return -1;
        try {
            return Long.parseLong(v.substring(i + 1).trim());
        } catch (Exception e) {
            return -1;
        }
    }

    // ---------------------------------------------------------------- 工具方法

    public static String normalize(String s) {
        if (s == null) return "";
        String u = s.trim();
        if (u.isEmpty()) return u;
        if (!u.startsWith("http://") && !u.startsWith("https://")) {
            if (u.contains(" ") && !u.contains(".")) return u;
            u = "https://" + u.replaceFirst("^/+", "");
        }
        return u;
    }

    public static String proxied(String url) {
        String lower = url.toLowerCase(Locale.US);
        if (lower.contains("github.com/") || lower.contains("githubusercontent.com/")
                || lower.contains("objects.githubusercontent.com/")) {
            return Mirrors.firstPrefix() + url;
        }
        return url;
    }

    private String nameFromUrl(String url) {
        try {
            URL u = new URL(url);
            String path = u.getPath();
            if (path != null && path.contains("/")) {
                String last = path.substring(path.lastIndexOf('/') + 1);
                last = URLDecoder.decode(last, "UTF-8");
                last = sanitize(last);
                if (!last.isEmpty() && last.contains(".")) return last;
            }
            String host = u.getHost() == null ? "file" : u.getHost();
            return sanitize(host) + "_" + System.currentTimeMillis() % 100000 + ".bin";
        } catch (Exception e) {
            return "download_" + System.currentTimeMillis() % 100000 + ".bin";
        }
    }

    private String filenameFromDisposition(String cd) {
        if (cd == null) return null;
        try {
            int i = cd.toLowerCase(Locale.US).indexOf("filename*=");
            if (i >= 0) {
                String v = cd.substring(i + 10);
                int semi = v.indexOf(';');
                if (semi > 0) v = v.substring(0, semi);
                v = v.trim().replace("\"", "");
                int q = v.indexOf("''");
                if (q > 0) v = v.substring(q + 2);
                return URLDecoder.decode(v, "UTF-8");
            }
            i = cd.toLowerCase(Locale.US).indexOf("filename=");
            if (i >= 0) {
                String v = cd.substring(i + 9).trim().replace("\"", "");
                int semi = v.indexOf(';');
                if (semi > 0) v = v.substring(0, semi);
                return URLDecoder.decode(v.trim(), "UTF-8");
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    public static String sanitize(String name) {
        if (name == null) return "";
        String s = name.replaceAll("[\\\\/:*?\"<>|\\r\\n\\t]", "_").trim();
        if (s.length() > 96) {
            String ext = extensionOf(s);
            s = s.substring(0, 90) + (ext == null ? "" : "." + ext);
        }
        return s;
    }

    public static String extensionOf(String name) {
        if (name == null) return null;
        int i = name.lastIndexOf('.');
        if (i <= 0 || i == name.length() - 1) return null;
        String e = name.substring(i + 1);
        return e.length() > 8 ? null : e;
    }

    private String uniqueName(String name, String selfId) {
        String base = name;
        String ext = extensionOf(name);
        if (ext != null) base = name.substring(0, name.length() - ext.length() - 1);
        String candidate = name;
        int i = 2;
        while (taken(candidate, selfId)) {
            candidate = base + " (" + i + ")" + (ext == null ? "" : "." + ext);
            i++;
        }
        return candidate;
    }

    private boolean taken(String fileName, String selfId) {
        for (Task t : tasks) {
            if (t.id.equals(selfId)) continue;
            if (new File(t.path).getName().equals(fileName)) return true;
        }
        return new File(downloadDir(), fileName).exists();
    }

    private void deleteQuietly(File f) {
        try {
            if (f != null && f.exists()) f.delete();
        } catch (Exception ignored) {
        }
    }

    // ---------------------------------------------------------------- 持久化

    /**
     * 存盘合并：以前每个分片线程各自 2 秒写一次 tasks.json（4 线程 = 每秒 2 次写盘），
     * 磁盘/主线程一起抖，通知栏进度也跟着卡。现在改成「谁都可以喊一嗓子，
     * 只有一个后台线程按 800ms 节奏落一次盘」，写入次数直接砍一个数量级。
     */
    private final java.util.concurrent.atomic.AtomicBoolean saveDirty =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private ExecutorService saver;

    private final Runnable flushSave = new Runnable() {
        @Override
        public void run() {
            if (!saveDirty.getAndSet(false)) return;
            if (saver == null) saver = Executors.newSingleThreadExecutor();
            try {
                saver.execute(new Runnable() {
                    @Override
                    public void run() {
                        writeNow();
                    }
                });
            } catch (Throwable ignored) {
            }
        }
    };

    public void save() {
        saveDirty.set(true);
        main.removeCallbacks(flushSave);
        main.postDelayed(flushSave, 800);
    }

    private void writeNow() {
        final String json = serialize();
        synchronized (ioLock) {
            FileOutputStream out = null;
            try {
                File f = new File(app.getFilesDir(), "tasks.json");
                File tmp = new File(app.getFilesDir(), "tasks.json.tmp");
                out = new FileOutputStream(tmp);
                out.write(json.getBytes("UTF-8"));
                out.flush();
                out.close();
                out = null;
                if (f.exists() && !f.delete()) {
                    // 忽略：下一次写入会覆盖
                }
                tmp.renameTo(f);
            } catch (Exception ignored) {
            } finally {
                if (out != null) {
                    try {
                        out.close();
                    } catch (Exception ignored) {
                    }
                }
            }
        }
    }

    private String serialize() {
        JSONArray arr = new JSONArray();
        for (Task t : tasks) {
            try {
                arr.put(t.toJson());
            } catch (Exception ignored) {
            }
        }
        return arr.toString();
    }

    private void load() {
        File f = new File(app.getFilesDir(), "tasks.json");
        if (!f.exists()) return;
        try {
            String s = readFile(f);
            JSONArray arr = new JSONArray(s);
            for (int i = 0; i < arr.length(); i++) {
                Task t = Task.fromJson(arr.getJSONObject(i));
                if (t == null || t.path == null || t.path.isEmpty()) continue;
                if (t.status == Task.RUNNING || t.status == Task.QUEUED) t.status = Task.PAUSED;
                tasks.add(t);
            }
        } catch (Exception ignored) {
        }
    }

    private String readFile(File f) throws IOException {
        FileInputStream in = new FileInputStream(f);
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int r;
        try {
            while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
        } finally {
            in.close();
        }
        return new String(bos.toByteArray(), "UTF-8");
    }
}
