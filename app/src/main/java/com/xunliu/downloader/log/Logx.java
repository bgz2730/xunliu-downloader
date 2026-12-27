package com.xunliu.downloader.log;

import android.content.Context;
import android.os.Build;
import android.os.Looper;
import android.util.Log;

import com.xunliu.downloader.AppConfig;
import com.xunliu.downloader.Prefs;

import org.json.JSONObject;

import java.io.BufferedReader;
import java.io.BufferedWriter;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.InputStreamReader;
import java.io.OutputStreamWriter;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.Locale;
import java.util.TimeZone;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 全app唯一的日志出口（JSON Lines）。设计要点：
 *
 * 1) 四类：crash（崩溃）/ perf（帧耗时、长任务）/ ux（用户操作）/ net（网络）。
 * 2) 每行自带 UTC 时间戳、版本号、versionCode、session id、线程、当前页面；结构化 JSON，一行一条，方便
 *    直接 `grep '"cat":"perf"'` 或导进脚本统计。
 * 3) 级别：生产默认 minLevel=WARN，只落盘 WARN/ERROR；DEBUG 只在 debug 包里、且设置里开了「详细记录」才输出。
 *    ux 日志走 INFO：默认只进内存面包屑（崩溃时一起带出去），设置里开启后才落盘。
 * 4) 落盘前统一过 {@link Redact}：手机号、邮箱、token、密码、cookie 掩码或直接丢弃。
 * 5) 本地轮转：单文件 256KB 滚动新文件，最多 12 个、只留 3 天、总量 4MB，超出按时间删最旧的。
 * 6) 上报：本机不联网上传，{@link #report(Context)} 打一个 zip（日志 + 设备摘要 + 汇总），
 *    用户自己分享给作者；以后要接服务端，只实现 {@link Uploader} 并调用 {@link #setUploader}，
 *    其它代码一行都不用改。
 *
 * 约定：业务代码里不要再出现 android.util.Log / System.out / printStackTrace，
 * 一律走 Logx.i/w/e/d、Logx.net、Logx.perf —— 这样脱敏、级别、轮转才是统一的。
 */
public final class Logx {

    /** 四类日志，写进每行的 cat 字段。 */
    public static final String CRASH = "crash";
    public static final String PERF = "perf";
    public static final String UX = "ux";
    public static final String NET = "net";

    /** 级别：与 android.util.Log 对齐，方便看。 */
    public static final int DEBUG = 0;
    public static final int INFO = 1;
    public static final int WARN = 2;
    public static final int ERROR = 3;

    private static final long ROTATE_BYTES = 256 * 1024L;
    private static final int MAX_FILES = 12;
    private static final long MAX_TOTAL = 4 * 1024 * 1024L;
    private static final long MAX_AGE_MS = 3 * 24 * 3600 * 1000L;
    /**
     * 日志 schema 版本（2.16.0 起显式标出）。
     *
     * 为什么要有：公共字段（t/ms/v/vc/s/n/cat/lvl/ev/msg/th/pg/d）是长期契约，但 `d` 里的键会随版本演进。
     * 写进 env.snapshot，解析脚本就能按版本决定「这个字段该不该有」，而不是靠猜。
     */
    public static final int SCHEMA = 3;

    /**
     * 内存环形缓冲：最近 400 条操作/事件（新的在后，超出丢最旧）。
     * 2.19.5：120 → 400（「最近 300-500 条」的目标值），每条是一条 JSON 行（约 200-400B），
     * 满打满算 ~160KB，换来崩溃前能还原更长的操作链。
     */
    private static final int BREAD_CRUMBS = 400;

    private static final LinkedBlockingQueue<String> Q = new LinkedBlockingQueue<>(4000);
    private static final ArrayDeque<String> BREAD = new ArrayDeque<>();
    private static final AtomicLong SEQ = new AtomicLong(1);
    private static final AtomicLong DROPPED = new AtomicLong();

    private static volatile Context app;
    private static volatile File dir;
    private static volatile String session = "--------";
    private static volatile String page = "";
    private static volatile int minLevel = WARN;
    private static volatile boolean ready = false;
    private static volatile boolean detail = false;
    private static volatile boolean enabled = true;
    private static volatile boolean debugBuild = false;
    private static volatile File current;
    private static volatile BufferedWriter out;
    private static volatile Thread writer;
    private static volatile Uploader uploader;

    private static final ThreadLocal<SimpleDateFormat> ISO = new ThreadLocal<SimpleDateFormat>() {
        @Override
        protected SimpleDateFormat initialValue() {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'", Locale.US);
            f.setTimeZone(TimeZone.getTimeZone("UTC"));
            return f;
        }
    };

    private Logx() {
    }

    /** 作者自己的上报出口（可选）。实现后 WARN/ERROR 会自动再抛一份给服务端。 */
    public interface Uploader {
        void upload(String jsonLine);
    }

    public static void setUploader(Uploader u) {
        uploader = u;
    }

    /** Application.onCreate 里调用一次。 */
    public static synchronized void init(Context c) {
        if (ready) return;
        app = c.getApplicationContext();
        session = Long.toHexString(new java.util.Random().nextLong() & 0xffffffffL);
        while (session.length() < 8) session = "0" + session;
        detail = Prefs.logDetail(app);
        enabled = Prefs.logsOn(app);
        try {
            debugBuild = (app.getApplicationInfo().flags
                    & android.content.pm.ApplicationInfo.FLAG_DEBUGGABLE) != 0;
        } catch (Throwable ignored) {
        }
        minLevel = WARN;
        dir = new File(app.getFilesDir(), "logs");
        if (!dir.exists()) dir.mkdirs();
        prune();
        ready = true;
        writer = new Thread(new Runnable() {
            @Override
            public void run() {
                loop();
            }
        }, "logx-writer");
        writer.setPriority(Thread.MIN_PRIORITY);
        writer.start();
        i(UX, "app.start", "启动 v" + AppConfig.VERSION_NAME
                + "（" + Build.MANUFACTURER + " " + Build.MODEL + " / Android " + Build.VERSION.RELEASE + "）");
    }

    public static boolean ready() {
        return ready;
    }

    public static String session() {
        return session;
    }

    public static String dirPath() {
        return dir == null ? "" : dir.getAbsolutePath();
    }

    public static void setEnabled(boolean on) {
        enabled = on;
        if (app != null) Prefs.setLogsOn(app, on);
    }

    public static boolean enabled() {
        return enabled;
    }

    public static void setDetail(boolean on) {
        detail = on;
        if (app != null) Prefs.setLogDetail(app, on);
    }

    public static boolean detail() {
        return detail;
    }

    /**
     * 记「用户现在在哪个页面」，日志每行的 pg 字段用它。
     * 谁调用：只由 {@code App} 的 onActivityResumed 调，业务代码不要动。
     * 线程：主线程。不写日志，只是改一个静态变量，开销是 0。
     */
    public static void page(String p) {
        page = p == null ? "" : p;
    }

    /** 当前页面名（给埋点用；没进过页面时是空串）。线程：任意。 */
    public static String pageNow() {
        return page;
    }

    /** Application Context（给同包的 MemWatch 等工具用；init 之前返回 null）。线程：任意。 */
    static Context appContext() {
        return app;
    }

    // ---------------------------------------------------------------- 对外写日志
    //
    // 看这一段的顺序就够用了：
    //   i()        正常流程（INFO）：默认只在内存里留个面包屑，设置里开了「详细记录」才落盘
    //   key()      关键里程碑（INFO）：不受开关影响，永远落盘（下载完成 / 失败这类底线证据）
    //   w()        异常但能继续（WARN）：永远落盘
    //   e()        失败（ERROR）：永远落盘，可以带异常堆栈
    //   event() / eventWarn() / eventError()  使用性日志专用（见 {@link LogEvents}），
    //              会自动补 d.traceId，并在 msg 为空时用事件名兜底

    /**
     * DEBUG 级：只有 debug 包 + 设置里开了「详细记录」才写。
     * 谁调用：排查期的临时打点。线程：任意线程（异步队列写盘，不会卡主线程）。
     */
    public static void d(String cat, String ev, String msg) {
        d(cat, ev, msg, null);
    }

    /**
     * DEBUG 级（带字段）。
     *
     * @param cat  类别，用 {@link #UX}/{@link #NET}/{@link #PERF}/{@link #CRASH}
     * @param ev   事件名，优先用 {@link LogEvents} 里的常量
     * @param msg  给人看的一句话（函数内部会过脱敏）
     * @param data 结构化字段，可为 null；每个 key 的含义在调用处用行内注释写清
     * 线程：任意线程。脱敏：msg 与 data 都会过 {@link Redact}。
     */
    public static void d(String cat, String ev, String msg, JSONObject data) {
        if (!detail || !debugBuild) return;
        write(DEBUG, cat, ev, msg, data, null);
    }

    /**
     * INFO 级：正常流程。
     * 说明：UX 类别会先进内存面包屑（崩溃时一起带出去）；只有设置里开了「详细记录」才真正落盘。
     * 线程：任意线程；写盘在 logx-writer 后台线程，不阻塞调用方。
     */
    public static void i(String cat, String ev, String msg) {
        i(cat, ev, msg, null);
    }

    /**
     * INFO 级（带字段）。
     *
     * @param cat  类别，用 {@link #UX}/{@link #NET}/{@link #PERF}/{@link #CRASH}
     * @param ev   事件名，优先用 {@link LogEvents} 里的常量
     * @param msg  给人看的一句话。别把手机号、token 拼进来（会自动脱敏，但不如不拼）
     * @param data 结构化字段，可为 null
     * 线程：任意线程。脱敏：会过 {@link Redact}。
     */
    public static void i(String cat, String ev, String msg, JSONObject data) {
        // 操作类：无论是否落盘，都先进内存面包屑（崩溃快照要用）
        if (UX.equals(cat)) breadcrumb(ev, msg);
        if (!detail) return;
        write(INFO, cat, ev, msg, data, null);
    }

    /**
     * 关键里程碑：不受「详细记录」开关影响，永远落盘。
     *
     * 下载完成（dl.ok）、下载失败这类事件是排查的底线证据 —— 用户关掉「详细记录」时
     * 也不能消失，否则日志里就只剩 dl.add / dl.route，看不出到底下完没有。
     * 线程：任意线程（下载线程里也可以直接调）。
     */
    public static void key(String cat, String ev, String msg, JSONObject data) {
        write(INFO, cat, ev, msg, data, null);
    }

    /**
     * 使用性日志 · 正常（INFO）。专给 {@link LogEvents} 里的事件用。
     * 与 i() 的区别：不看「详细记录」开关，永远落盘 —— 用户操作路径是排查的第一现场，
     * 关掉开关后就没有线索了，所以这六类事件一律保留。
     * 线程：任意线程。脱敏：会过 {@link Redact}。
     */
    public static void event(String cat, String ev, String msg, JSONObject data) {
        if (UX.equals(cat)) breadcrumb(ev, msg);
        write(INFO, cat, ev, msg, data, null);
    }

    /**
     * 使用性日志 · 降级 / 重试（WARN）。例如换镜像、断线重连：还能继续，但值得记一笔。
     * 线程：任意线程。永远落盘。
     */
    public static void eventWarn(String cat, String ev, String msg, JSONObject data) {
        write(WARN, cat, ev, msg, data, null);
    }

    /**
     * 使用性日志 · 失败（ERROR）。例如一次操作彻底没成：没有结果、下载失败且无线路可用。
     * 线程：任意线程。永远落盘。可以带异常：用 {@link #e(String, String, String, Throwable)}。
     */
    public static void eventError(String cat, String ev, String msg, JSONObject data) {
        write(ERROR, cat, ev, msg, data, null);
    }

    /** WARN 级：异常但能继续（永远落盘）。线程：任意线程。 */
    public static void w(String cat, String ev, String msg) {
        w(cat, ev, msg, null);
    }

    /**
     * WARN 级（带字段）。
     *
     * @param cat  类别
     * @param ev   事件名
     * @param msg  一句话说明
     * @param data 结构化字段，可为 null
     */
    public static void w(String cat, String ev, String msg, JSONObject data) {
        write(WARN, cat, ev, msg, data, null);
    }

    /** ERROR 级：带异常堆栈（堆栈会被截到 8000 字以内）。线程：任意线程。 */
    public static void e(String cat, String ev, String msg, Throwable t) {
        write(ERROR, cat, ev, msg, null, t);
    }

    /** ERROR 级（带字段，不带堆栈）。 */
    public static void e(String cat, String ev, String msg, JSONObject data) {
        write(ERROR, cat, ev, msg, data, null);
    }

    /** 只进内存的操作面包屑：崩溃时能知道用户最后点了几步什么。 */
    public static void breadcrumb(String ev, String msg) {
        String line;
        try {
            JSONObject o = base(INFO, UX, ev, msg);
            line = o.toString();
        } catch (Throwable t) {
            return;
        }
        synchronized (BREAD) {
            BREAD.addLast(line);
            while (BREAD.size() > BREAD_CRUMBS) BREAD.removeFirst();
        }
    }

    /** 网络：成功走 DEBUG（生产不落盘），失败走 WARN。 */
    public static void net(String url, long ms, int code, String err) {
        // 老调用方不带 httpCode：能确定（code>0）就用 code，否则从错误文案里猜（403/404/429/5xx）
        net(url, ms, code, err, code > 0 ? code : guessHttpCode(err));
    }

    /**
     * 网络（可显式带真实 HTTP 状态码）。
     *
     * @param url      请求地址（只记域名 + 路径，query 一律丢掉，保护隐私）
     * @param ms       这次请求耗时（毫秒）
     * @param code     业务码：200 成功 / 0 失败（老字段，保留兼容）
     * @param err      错误原文（已脱敏），成功传 null
     * @param httpCode 真实 HTTP 状态码：404 仓库不存在 / 403 限流或镜像拒绝 / 429 太频繁 /
     *                 5xx 服务端问题 / 0 压根没拿到响应（DNS 失败、超时、断网）
     * 线程：任意线程（异步写盘）。脱敏：err 与 url 都会过 {@link Redact}。
     */
    public static void net(String url, long ms, int code, String err, int httpCode) {
        JSONObject d = new JSONObject();
        try {
            String host = "";
            String path = url == null ? "" : url;
            try {
                java.net.URL u = new java.net.URL(path);
                host = u.getHost();
                // 只留路径，query 一律丢掉：里面可能有 token / 搜索词之类的隐私
                path = u.getPath();
            } catch (Throwable ignored) {
            }
            d.put("host", host);
            d.put("path", path);
            d.put("ms", ms);                                  // 耗时（毫秒）
            d.put("code", code);                              // 业务码：200 成功 / 0 失败（老字段）
            d.put("httpCode", httpCode);                      // 真实 HTTP 状态码：0 = 没拿到响应
            d.put("kind", httpCode >= 400 ? "http"
                    : (httpCode > 0 ? "http" : kind(err)));    // 粗分类：http / dns / timeout / net
            if (err != null && !err.isEmpty()) d.put("err", err);
        } catch (Throwable ignored) {
        }
        if (err != null && !err.isEmpty() || code >= 400) {
            w(NET, code >= 400 ? "http." + code : "net.fail", (code >= 400 ? "HTTP " : "网络失败 ")
                    + ms + "ms", d);
        } else {
            d(NET, "net.ok", ms + "ms", d);
        }
    }

    /** 从错误文案里猜 HTTP 状态码（老调用方没传 httpCode 时的兜底）。 */
    private static int guessHttpCode(String err) {
        if (err == null) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("\\b(4\\d\\d|5\\d\\d)\\b").matcher(err);
        return m.find() ? Integer.parseInt(m.group(1)) : 0;
    }

    /** 网络失败粗分类：dns / timeout / net（其余一律 net）。 */
    private static String kind(String err) {
        if (err == null) return "net";
        String e = err.toLowerCase(java.util.Locale.US);
        if (e.contains("unknownhost") || e.contains("dns") || e.contains("unable to resolve")) return "dns";
        if (e.contains("timeout") || e.contains("timed out") || e.contains("超时")) return "timeout";
        return "net";
    }

    /** 动态日志级别（2.16.0）：让用户在设置里把 INFO 打开，排查时不用重新装包。 */
    public static void setMinLevel(int level) {
        minLevel = level;
        detail = level <= INFO;
    }

    /** 当前级别（给日志页显示用）。 */
    public static int minLevel() {
        return minLevel;
    }

    /** 日志自身健康度：队列积压 / 丢弃数 / 文件数与总大小。写不进去的时候，这条能说明为什么。 */
    public static void health() {
        try {
            org.json.JSONObject d = new JSONObject();
            d.put("schema", SCHEMA);                 // 日志 schema 版本
            d.put("queue", Q.size());                // 队列里还压着多少行（4000 上限，接近就是写得慢）
            d.put("dropped", DROPPED.get());         // 从启动到现在丢了多少行（队列满）
            d.put("level", minLevel);                // 当前级别：1 INFO / 2 WARN / 3 ERROR
            d.put("detail", detail);                 // 是否开了详细记录
            int files = 0;
            long bytes = 0;
            try {
                File[] fs = dir == null ? null : dir.listFiles();
                if (fs != null) {
                    files = fs.length;
                    for (File f : fs) bytes += f.length();
                }
            } catch (Throwable ignored) {
            }
            d.put("files", files);                   // 日志文件个数（12 个一轮转）
            d.put("kb", bytes / 1024);               // 日志总大小（KB）
            d.put("seq", SEQ.get());                 // 本次启动写到第几行
            w(PERF, LogEvents.LOG_HEALTH, "日志健康：队列 " + d.opt("queue")
                    + " / 丢弃 " + d.opt("dropped") + " / 文件 " + files + " 个 " + (bytes / 1024) + "KB", d);
        } catch (Throwable ignored) {
        }
    }

    /** 脱敏自检（启动时跑一次）：几类 PII 正则是不是都还能命中。命不中就会把原文写进日志。 */
    public static void redactCheck() {
        try {
            String sample = "手机 13800138000 / 邮箱 a.b@c.com / token=abcdef123456 / "
                    + "Bearer abcdefghijklmn / eyJhbGciOi.eyJzdWIiOi.abcdefgh";
            String out = Redact.text(sample);
            boolean phone = !out.contains("13800138000");
            boolean mail = !out.contains("a.b@c.com");
            boolean token = !out.contains("abcdef123456");
            boolean bearer = !out.contains("abcdefghijklmn");
            boolean jwt = !out.contains("eyJhbGciOi");
            int ok = (phone ? 1 : 0) + (mail ? 1 : 0) + (token ? 1 : 0) + (bearer ? 1 : 0) + (jwt ? 1 : 0);
            org.json.JSONObject d = new JSONObject();
            d.put("ok", ok);                          // 5 = 全部命中
            d.put("phone", phone);                    // 手机号有没有被替换
            d.put("mail", mail);                      // 邮箱
            d.put("token", token);                    // token=xxx
            d.put("bearer", bearer);                  // Authorization: Bearer
            d.put("jwt", jwt);                        // JWT
            // 2.16.8：自检「通过」不该报警 —— 以前 5/5 也写 WARN，每次启动一条黄字，
            // 真正的「命不中」反而被淹掉。现在只有 <5 才是 WARN（= 有 PII 会被写进日志）。
            if (ok >= 5) {
                i(PERF, LogEvents.REDACT_CHECK, "脱敏自检 5/5（全部命中）", d);
            } else {
                w(PERF, LogEvents.REDACT_CHECK, "脱敏自检 " + ok + "/5（有 PII 没被替换）", d);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 性能：手动测到的一段耗时（长任务）。 */
    public static void perf(String ev, String msg, JSONObject d) {
        w(PERF, ev, msg, d);
    }

    /**
     * PERF 级（可指定级别，2.16.1）：给「正常情况没什么好看、异常才该冒头」的周期汇总用（如 anim.end）。
     *
     * 为什么要单独一个入口：perf() 一律 WARN，于是「300ms 动画掉 1 帧」也标成 WARN ——
     * 120Hz 上掉 1 帧是常态，一屏 WARN 会把真正的告警埋掉。这里可以按严重程度给 INFO/WARN，
     * 同时**不受当前 minLevel 影响，永远落盘**（这些是低频汇总，不是逐操作流水）。
     */
    public static void perf(int lvl, String ev, String msg, JSONObject d) {
        write(lvl, PERF, ev, msg, d, null, true);
    }

    // ---------------------------------------------------------------- 崩溃

    /** 崩溃走同步写：进程马上就没了，不能排队。 */
    public static void crash(Thread t, Throwable e) {
        JSONObject d = new JSONObject();
        try {
            d.put("thread", t == null ? "" : t.getName());          // 崩在哪个线程
            d.put("stack", stack(e));                               // 完整堆栈（截到 8000 字）
            d.put("breadcrumbs", breadcrumbsJson());                // 崩溃前最近 40 条操作（环形缓冲）
            d.put("mem_total_kb", Runtime.getRuntime().totalMemory() / 1024);  // 堆当前总量（KB）
            d.put("mem_used_kb", (Runtime.getRuntime().totalMemory()
                    - Runtime.getRuntime().freeMemory()) / 1024);   // 堆已用（KB）
            d.put("abi", Build.SUPPORTED_ABIS == null ? "" : Textish.join(Build.SUPPORTED_ABIS));
            // 下面这些是 2.3.0 补的「崩溃现场」：页面、追踪 id、进程活了多久、系统内存压力
            d.put("page", page);                                    // 崩溃时在哪个页面
            d.put("traceId", Trace.get());                          // 根会话 id（本次运行）
            String fid = Trace.flow();
            if (!fid.isEmpty()) d.put("flowId", fid);               // 正在进行的操作（有才记）
            d.put("uptime_ms", android.os.SystemClock.uptimeMillis()); // 开机到崩溃的毫秒数（不受改时间影响）
            d.put("avail_mb", MemWatch.availMB());                  // 系统可用内存（MB）
            d.put("trim", MemWatch.trim());                         // 最近一次内存紧张等级
            d.put("low_mem", MemWatch.lowMemory() || MemWatch.systemLow()); // 是否处于低内存状态
        } catch (Throwable ignored) {
        }
        String line = line(ERROR, CRASH, "crash." + (e == null ? "unknown" : e.getClass().getSimpleName()),
                e == null ? "崩溃" : (e.getMessage() == null ? e.getClass().getName() : e.getMessage()), d);
        synchronized (Logx.class) {
            try {
                ensureOpen();
                if (out != null) {
                    out.write(line);
                    out.write("\n");
                    out.flush();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (current != null && current.exists()) {
                    FileOutputStream fos = new FileOutputStream(current, true);
                    fos.flush();
                    fos.getFD().sync();
                    fos.close();
                }
            } catch (Throwable ignored) {
            }
        }
        if (uploader != null) {
            try {
                uploader.upload(line);
            } catch (Throwable ignored) {
            }
        }
    }

    // ---------------------------------------------------------------- 读日志（给设置里的日志页用）

    /** 最近的若干条（新的在前），直接从文件尾部读，最多翻 3 个文件。 */
    public static List<String> recent(int max) {
        // files() 是新→旧；这里按旧→新读，读出来就是时间顺序，最后截尾再倒序给 UI（新的在上）
        File[] fs = files();
        List<String> all = new ArrayList<>();
        for (int i = fs.length - 1; i >= 0; i--) {
            all.addAll(tail(fs[i], max));
        }
        if (all.size() > max) all = new ArrayList<>(all.subList(all.size() - max, all.size()));
        Collections.reverse(all);
        return all;
    }

    public static File[] files() {
        File[] fs = dir == null ? null : dir.listFiles();
        if (fs == null) return new File[0];
        List<File> list = new ArrayList<>();
        for (File f : fs) if (f.isFile() && f.getName().endsWith(".jsonl")) list.add(f);
        Collections.sort(list, new Comparator<File>() {
            @Override
            public int compare(File a, File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        return list.toArray(new File[0]);
    }

    public static long size() {
        long n = 0;
        for (File f : files()) n += f.length();
        return n;
    }

    /** 内存环形缓冲现在有多少条（内存与存储详情里显示）。 */
    public static int breadCount() {
        synchronized (BREAD) {
            return BREAD.size();
        }
    }

    /** 只清内存缓冲，不删文件（给「清内存」用）。 */
    public static void clearBread() {
        synchronized (BREAD) {
            BREAD.clear();
        }
    }

    /**
     * 裁剪日志文件：删掉超过 keepDays 天的，最新那个只留最后 keepLines 行。返回释放的字节数。
     * 线程：任意线程（内部同步，且会先关掉写句柄，避免一边写一边重写）。
     */
    public static long trimFiles(int keepDays, int keepLines) {
        long before = size();
        long ageMs = Math.max(1, keepDays) * 24L * 3600L * 1000L;
        long now = System.currentTimeMillis();
        File[] fs = files();
        for (int i = 0; i < fs.length; i++) {
            File f = fs[i];
            boolean newest = i == 0;   // files() 新→旧
            if (!newest && now - f.lastModified() > ageMs) {
                try {
                    f.delete();
                } catch (Throwable ignored) {
                }
                continue;
            }
            if (!newest || keepLines <= 0) continue;
            try {
                List<String> lines = new ArrayList<>();
                BufferedReader r = new BufferedReader(new InputStreamReader(
                        new FileInputStream(f), "UTF-8"));
                String line;
                while ((line = r.readLine()) != null) {
                    lines.add(line);
                    if (lines.size() > keepLines * 2) {
                        lines = new ArrayList<>(lines.subList(lines.size() - keepLines, lines.size()));
                    }
                }
                r.close();
                if (lines.size() <= keepLines) continue;
                List<String> keep = lines.subList(lines.size() - keepLines, lines.size());
                synchronized (Logx.class) {
                    try {
                        if (out != null) out.close();
                    } catch (Throwable ignored) {
                    }
                    out = null;
                    current = null;
                    BufferedWriter w = new BufferedWriter(new OutputStreamWriter(
                            new FileOutputStream(f, false), "UTF-8"));
                    for (String l : keep) {
                        w.write(l);
                        w.write("\n");
                    }
                    w.flush();
                    w.close();
                }
            } catch (Throwable ignored) {
            }
        }
        long after = size();
        return Math.max(0, before - after);
    }

    public static void clear() {
        synchronized (Logx.class) {
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
            out = null;
            current = null;
            for (File f : files()) {
                try {
                    f.delete();
                } catch (Throwable ignored) {
                }
            }
            synchronized (BREAD) {
                BREAD.clear();
            }
        }
    }

    // ---------------------------------------------------------------- 上报（本机打包，用户自己发）

    /**
     * 把日志 + 设备摘要 + 汇总打成一个 zip（放 Download 目录），返回文件；失败返回 null。
     * 不联网、不上传，作者拿到这个包就能定位；以后接服务端实现 Uploader 即可。
     */
    public static File report(Context c) {
        try {
            File outDir = new File(c.getExternalFilesDir(null), "Download");
            if (!outDir.exists()) outDir.mkdirs();
            String name = "xunliu-log-" + new SimpleDateFormat("MMdd-HHmm", Locale.US)
                    .format(new Date()) + ".zip";
            File zip = new File(outDir, name);
            java.util.zip.ZipOutputStream zos = new java.util.zip.ZipOutputStream(
                    new java.io.BufferedOutputStream(new FileOutputStream(zip)));
            try {
                for (File f : files()) {
                    zos.putNextEntry(new java.util.zip.ZipEntry("logs/" + f.getName()));
                    FileInputStream in = new FileInputStream(f);
                    byte[] buf = new byte[8192];
                    int r;
                    while ((r = in.read(buf)) > 0) zos.write(buf, 0, r);
                    in.close();
                    zos.closeEntry();
                }
                zos.putNextEntry(new java.util.zip.ZipEntry("device.txt"));
                zos.write(deviceSummary(c).getBytes("UTF-8"));
                zos.closeEntry();

                zos.putNextEntry(new java.util.zip.ZipEntry("summary.json"));
                JSONObject s = new JSONObject();
                s.put("version", AppConfig.VERSION_NAME);
                s.put("versionCode", AppConfig.VERSION_CODE);
                s.put("session", session);
                s.put("files", files().length);
                s.put("bytes", size());
                s.put("detail", detail);
                s.put("generated_at", nowIso());
                zos.write(s.toString().getBytes("UTF-8"));
                zos.closeEntry();
            } finally {
                zos.close();
            }
            return zip;
        } catch (Throwable t) {
            w(PERF, "report.fail", "打包日志失败：" + t);
            return null;
        }
    }

    public static String deviceSummary(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("app=").append(AppConfig.VERSION_NAME).append(" (").append(AppConfig.VERSION_CODE).append(")\n");
        sb.append("package=").append(c.getPackageName()).append("\n");
        sb.append("session=").append(session).append("\n");
        sb.append("android=").append(Build.VERSION.RELEASE).append(" (sdk ").append(Build.VERSION.SDK_INT).append(")\n");
        sb.append("device=").append(Build.MANUFACTURER).append(" ").append(Build.MODEL).append("\n");
        sb.append("abi=").append(Build.SUPPORTED_ABIS == null ? "" : Textish.join(Build.SUPPORTED_ABIS)).append("\n");
        sb.append("page=").append(page).append("\n");
        sb.append("log_dir=").append(dirPath()).append("\n");
        Runtime r = Runtime.getRuntime();
        sb.append("mem=").append((r.totalMemory() - r.freeMemory()) / 1024 / 1024).append("MB / ")
                .append(r.totalMemory() / 1024 / 1024).append("MB\n");
        return sb.toString();
    }

    // ---------------------------------------------------------------- 内部

    private static void write(int lvl, String cat, String ev, String msg, JSONObject data, Throwable t) {
        write(lvl, cat, ev, msg, data, t, false);
    }

    /**
     * @param force true = 不看 minLevel / detail，一律落盘（低频周期汇总专用）
     */
    private static void write(int lvl, String cat, String ev, String msg, JSONObject data, Throwable t,
                              boolean force) {
        if (!ready && app == null) {
            // init 之前（极早期）只打系统日志，不落盘
            try {
                Log.println(lvl >= WARN ? Log.WARN : Log.DEBUG, "Logx", cat + "/" + ev + " " + msg);
            } catch (Throwable ignored) {
            }
            return;
        }
        if (!enabled) return;
        if (!force && lvl < minLevel && !(detail && lvl >= INFO)) return;
        JSONObject d = data;
        // 自动补两个追踪字段（语义固定，别混用）：
        //   d.traceId —— 根会话 id，本次 App 运行固定不变，用来把所有日志归到一次安装/一次启动；
        //   d.flowId  —— 只有当这条日志属于某次操作（搜索 / 打开面板 / 下载）时才出现，
        //                flow 内的日志都带同一个值，flow 外的日志没有这个字段。
        try {
            if (d == null) d = new JSONObject();
            if (!d.has("traceId")) d.put("traceId", Trace.get());      // 根会话，永远不为空
            String fid = Trace.flow();
            if (!fid.isEmpty() && !d.has("flowId")) d.put("flowId", fid);  // 当前线程所绑定的 flow
        } catch (Throwable ignored) {
        }
        if (t != null) {
            if (d == null) d = new JSONObject();
            try {
                d.put("stack", stack(t));
            } catch (Throwable ignored) {
            }
        }
        String line = line(lvl, cat, ev, msg, d);
        if (!Q.offer(line)) {
            DROPPED.incrementAndGet();
        }
        if (uploader != null && lvl >= WARN) {
            try {
                uploader.upload(line);
            } catch (Throwable ignored) {
            }
        }
    }

    private static String line(int lvl, String cat, String ev, String msg, JSONObject data) {
        StringBuilder sb = new StringBuilder(256);
        try {
            JSONObject o = base(lvl, cat, ev, msg);
            if (data != null) o.put("d", Redact.json(data));
            sb.append(o.toString());
        } catch (Throwable t) {
            sb.append("{\"t\":\"").append(nowIso()).append("\",\"cat\":\"").append(cat)
                    .append("\",\"ev\":\"").append(ev).append("\",\"msg\":\"log build failed\"}");
        }
        return sb.toString();
    }

    private static JSONObject base(int lvl, String cat, String ev, String msg) throws Exception {
        JSONObject o = new JSONObject();
        o.put("t", nowIso());
        o.put("ms", System.currentTimeMillis());
        o.put("v", AppConfig.VERSION_NAME);
        o.put("vc", AppConfig.VERSION_CODE);
        o.put("s", session);
        o.put("n", SEQ.getAndIncrement());
        o.put("cat", cat);
        o.put("lvl", levelName(lvl));
        o.put("ev", ev == null ? "" : ev);
        o.put("msg", Redact.text(msg == null ? "" : msg));
        o.put("th", Thread.currentThread().getName());
        // 下载类事件（dl.*）跑在下载线程里，和「用户当前在看哪个页面」没有关系。
        // 以前 pg 一律写成最后 resume 的那个 Activity（比如 MainActivity），按 pg 聚合时
        // 会把「下载失败」算到「主页」头上，误导排查。这里对 dl.* 统一留空。
        o.put("pg", ev != null && ev.startsWith("dl.") ? "" : page);
        return o;
    }

    private static String breadcrumbsJson() {
        StringBuilder sb = new StringBuilder("[");
        synchronized (BREAD) {
            boolean first = true;
            for (String l : BREAD) {
                if (!first) sb.append(',');
                first = false;
                sb.append(l);
            }
        }
        return sb.append(']').toString();
    }

    private static void loop() {
        while (true) {
            String line;
            try {
                line = Q.take();
            } catch (InterruptedException e) {
                return;
            }
            try {
                synchronized (Logx.class) {
                    ensureOpen();
                    if (out == null) continue;
                    out.write(line);
                    out.write("\n");
                    out.flush();
                    if (current != null && current.length() > ROTATE_BYTES) {
                        out.close();
                        out = null;
                        prune();
                        ensureOpen();
                    }
                }
            } catch (Throwable ignored) {
            }
        }
    }

    private static void ensureOpen() throws Exception {
        if (out != null) return;
        if (dir == null) return;
        if (!dir.exists()) dir.mkdirs();
        String name = "app-" + new SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(new Date())
                + "-" + android.os.Process.myPid() + ".jsonl";
        current = new File(dir, name);
        out = new BufferedWriter(new OutputStreamWriter(new FileOutputStream(current, true), "UTF-8"));
    }

    /** 老文件清理：先按时间删超期的，再按总量删最旧的，最后限制个数。 */
    private static void prune() {
        try {
            File[] fs = files();
            long now = System.currentTimeMillis();
            List<File> keep = new ArrayList<>();
            for (File f : fs) {
                if (now - f.lastModified() > MAX_AGE_MS) {
                    f.delete();
                } else {
                    keep.add(f);
                }
            }
            long total = 0;
            for (File f : keep) total += f.length();
            // keep 已按新→旧排序
            List<File> ordered = new ArrayList<>(Arrays.asList(keep.toArray(new File[0])));
            Collections.sort(ordered, new Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            for (File f : ordered) {
                if (total > MAX_TOTAL || keep.size() > MAX_FILES) {
                    total -= f.length();
                    f.delete();
                    keep.remove(f);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    private static List<String> tail(File f, int max) {
        List<String> outList = new ArrayList<>();
        try {
            ArrayDeque<String> ring = new ArrayDeque<>();
            BufferedReader r = new BufferedReader(new InputStreamReader(new FileInputStream(f), "UTF-8"));
            String l;
            while ((l = r.readLine()) != null) {
                ring.addLast(l);
                if (ring.size() > max) ring.removeFirst();
            }
            r.close();
            outList.addAll(ring);
        } catch (Throwable ignored) {
        }
        return outList;
    }

    private static String stack(Throwable t) {
        if (t == null) return "";
        java.io.StringWriter sw = new java.io.StringWriter();
        t.printStackTrace(new java.io.PrintWriter(sw));
        String s = sw.toString();
        return s.length() > 8000 ? s.substring(0, 8000) : s;
    }

    private static String levelName(int lvl) {
        switch (lvl) {
            case DEBUG:
                return "DEBUG";
            case INFO:
                return "INFO";
            case WARN:
                return "WARN";
            default:
                return "ERROR";
        }
    }

    private static String nowIso() {
        return ISO.get().format(new Date());
    }

    /** 收集到的统计：崩溃 / 卡顿 / 网络失败 / 操作条数（本次会话）。 */
    public static JSONObject stats() {
        JSONObject o = new JSONObject();
        try {
            o.put("files", files().length);
            o.put("bytes", size());
            o.put("dropped", DROPPED.get());
            o.put("session", session);
            o.put("detail", detail);
            o.put("page", page);
            o.put("dir", dirPath());
        } catch (Throwable ignored) {
        }
        return o;
    }

    /** 简单文本工具（避免再拉一个类）。 */
    static final class Textish {
        static String join(String[] a) {
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < a.length; i++) {
                if (i > 0) sb.append(',');
                sb.append(a[i]);
            }
            return sb.toString();
        }
    }
}
