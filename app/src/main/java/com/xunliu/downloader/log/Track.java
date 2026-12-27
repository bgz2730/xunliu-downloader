package com.xunliu.downloader.log;

import android.app.Activity;
import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;
import android.os.Build;
import android.os.Environment;
import android.os.StatFs;
import android.util.DisplayMetrics;
import android.view.View;
import android.widget.TextView;

import com.xunliu.downloader.AppConfig;

import org.json.JSONObject;

/**
 * 「使用性日志」的快捷入口：点一下、进页面、状态变了、环境快照都从这里写。
 *
 * 为什么要这一层：业务代码里直接拼 JSON 会写错 key、忘了脱敏、忘了 traceId。
 * 这里把常用事件包成一句话，调用处只写一行，key 的注释也集中在 {@link LogEvents} 与本文档里。
 *
 * 级别约定：
 *   click / page / state / env  → INFO（用的是 {@link Logx#event}，永远落盘）
 *   fallback.*                  → WARN（用的是 {@link Logx#eventWarn}）
 *
 * 线程：本文档里所有方法都要求在**主线程**调用（它们要读 View / Activity）。
 *       下载线程里的 fallback.* 请直接用 Logx.eventWarn，别调这里。
 * 脱敏：所有文案都会过 {@link Redact}（手机号、邮箱、token、cookie 自动打码），
 *       调用方仍然不要主动把密码、Cookie 头拼进文案。
 */
public final class Track {

    /** 文案超过这个长度就截断：日志是给人扫的，不是全文备份。 */
    private static final int MAX_LABEL = 40;

    private Track() {
    }

    // ---------------------------------------------------------------- 一、点击（ui.click）

    /**
     * 记一次点击（INFO）。
     *
     * @param page  当前页面名，例如 "MainActivity"、"RepoSheet"
     * @param label 点了什么，例如 "搜索按钮"、"条目 androidx/core"；会脱敏并截断到 40 字
     */
    public static void click(String page, String label) {
        JSONObject d = new JSONObject();
        try {
            d.put("page", page == null ? "" : page);      // 所在页面
            d.put("label", clip(label));                   // 控件文案 / 说明（已脱敏）
        } catch (Throwable ignored) {
        }
        // 不在这里直接落盘：交给 ClickTrace 等首帧画出来，再带上 click_to_render_ms 落一条
        com.xunliu.downloader.log.ClickTrace.start(d.optString("page", ""), d.optString("label", ""), d);
    }

    /**
     * 记一次点击，页面名自动取「当前所在页面」（INFO）。
     * 适合不知道自己在哪个页面、也不方便传 Activity 的适配器里用。
     *
     * @param label 点了什么，例如 "打开 androidx/core"；会脱敏并截断到 40 字
     */
    public static void click(String label) {
        click(Logx.pageNow(), label);
    }

    /**
     * 记一次点击，文案和控件 id 从 View 上自动取（INFO）。
     * 适合放在 onClick 的第一行：{@code Track.click(v, "RepoSheet");}
     *
     * @param v    被点的 View（用来取文案 / 资源 id，可为 null）
     * @param page 当前页面名
     */
    public static void click(View v, String page) {
        JSONObject d = new JSONObject();
        String label = "";
        try {
            CharSequence cs = null;
            if (v instanceof TextView) cs = ((TextView) v).getText();
            if (cs != null) label = cs.toString();
            if (label.trim().isEmpty() && v != null) {
                label = v.getContentDescription() == null ? "" : v.getContentDescription().toString();
            }
            if (label.trim().isEmpty() && v != null && v.getId() != View.NO_ID) {
                try {
                    // 拿不到文案就退而求其次记资源名（比如 btn_download），排查时一样能定位
                    label = v.getContext().getResources().getResourceEntryName(v.getId());
                } catch (Throwable ignored) {
                }
            }
            d.put("page", page == null ? "" : page);
            d.put("label", clip(label));
        } catch (Throwable ignored) {
        }
        com.xunliu.downloader.log.ClickTrace.start(page == null ? "" : page, clip(label), d);
    }

    // ---------------------------------------------------------------- 二、页面进出（page.*）

    /**
     * 进入页面（INFO）。只由 {@code App} 的 onActivityResumed 调，业务代码不要调。
     *
     * @param page   页面类名，例如 "MainActivity"
     * @param costMs 从 onCreate 到可见的耗时（毫秒）；不知道就传 -1
     */
    public static void pageEnter(String page, long costMs) {
        pageEnter(page, costMs, "open");
    }

    /**
     * 进入页面（INFO）。
     *
     * @param page   页面名，例如 "MainActivity"
     * @param costMs 从 onCreate（新建）或 onStart（返回）到 onResume 的耗时，毫秒；-1 = 没测到
     * @param kind   "open" = 新建页面；"resume" = 从别的页面返回。
     *               两个对比就能分清「打开慢」还是「切回来慢」
     */
    public static void pageEnter(String page, long costMs, String kind) {
        JSONObject d = new JSONObject();
        try {
            d.put("page", page == null ? "" : page);           // 页面名
            d.put("kind", kind == null ? "open" : kind);       // open / resume
            if (costMs >= 0) d.put("costMs", costMs);          // 进入耗时，毫秒
        } catch (Throwable ignored) {
        }
        Logx.event(Logx.UX, LogEvents.PAGE_ENTER, "进 " + page
                + (costMs >= 0 ? " · " + costMs + "ms" : ""), d);
        // 打开页面的那次点击就地收尾：click_to_render_ms = 点下去到新页面 onResume（比数帧更准）
        com.xunliu.downloader.log.ClickTrace.onPageEnter(page);
    }

    /**
     * 离开页面（INFO）。只由 {@code App} 的 onActivityPaused 调。
     *
     * @param page  页面类名
     * @param stayMs 这次停留了多久（毫秒）
     */
    public static void pageExit(String page, long stayMs) {
        JSONObject d = new JSONObject();
        try {
            d.put("page", page == null ? "" : page);
            d.put("stayMs", stayMs);                    // 停留时长，毫秒
        } catch (Throwable ignored) {
        }
        Logx.event(Logx.UX, LogEvents.PAGE_EXIT, "离开 " + page + " · 停留 " + stayMs + "ms", d);
    }

    // ---------------------------------------------------------------- 三、状态（state.*）

    /**
     * 本机已安装某资源（INFO）。
     *
     * @param repo 仓库全名，例如 "wkbin/IpaBox"
     * @param pkg  包名，例如 "com.wkbin.ipabox"
     * @param ver  本机版本，例如 "0.30.1"
     */
    public static void install(String repo, String pkg, String ver) {
        install(repo, pkg, ver, 0);
    }

    /**
     * 本机已安装某资源（INFO），带 versionCode。
     *
     * @param repo 仓库全名，例如 "tiann/iDroid"
     * @param pkg  包名，例如 "com.tiann.idroid"
     * @param ver  本机版本名，例如 "0.9.7"
     * @param vc   本机版本代码 versionCode（0 = 没查到）；只比版本名时，
     *             「同名字但换了包」这种情况分不清，有了它就能和远端对比
     */
    public static void install(String repo, String pkg, String ver, int vc) {
        JSONObject d = new JSONObject();
        try {
            d.put("repo", repo == null ? "" : repo);     // 仓库全名
            d.put("pkg", pkg == null ? "" : pkg);        // 包名
            d.put("ver", ver == null ? "" : ver);        // 本机版本名
            if (vc > 0) d.put("vc", vc);                 // 本机版本代码（0/缺省表示没查到）
        } catch (Throwable ignored) {
        }
        Logx.event(Logx.UX, LogEvents.STATE_INSTALL,
                "已装 " + pkg + " v" + ver + (vc > 0 ? " (" + vc + ")" : ""), d);
    }

    /**
     * 本机有旧版、作者发了新版（INFO）。
     *
     * @param repo 仓库全名
     * @param pkg  包名
     * @param from 本机旧版本，例如 "0.30.1"
     * @param to   远程新版本，例如 "0.36.0"
     */
    public static void update(String repo, String pkg, String from, String to) {
        JSONObject d = new JSONObject();
        try {
            d.put("repo", repo == null ? "" : repo);
            d.put("pkg", pkg == null ? "" : pkg);
            d.put("from", from == null ? "" : from);     // 旧版本
            d.put("to", to == null ? "" : to);           // 新版本
        } catch (Throwable ignored) {
        }
        Logx.event(Logx.UX, LogEvents.STATE_UPDATE, "可更新 " + pkg + " " + from + " → " + to, d);
    }

    /**
     * 一次搜索有结果了（INFO）。
     *
     * @param keyword 关键词（会自动脱敏；不要传完整手机号之类的隐私）
     * @param count   结果条数，0 表示没搜到
     * @param costMs  这次搜索耗时（毫秒）
     */
    public static void search(String keyword, int count, long costMs) {
        JSONObject d = new JSONObject();
        try {
            d.put("kw", clip(keyword));                  // 搜索关键词（已脱敏）
            d.put("count", count);                       // 结果条数
            d.put("costMs", costMs);                     // 耗时，毫秒
        } catch (Throwable ignored) {
        }
        Logx.event(Logx.UX, LogEvents.STATE_SEARCH,
                "搜「" + clip(keyword) + "」· " + count + " 条 · " + costMs + "ms", d);
    }

    // ---------------------------------------------------------------- 六、环境快照（env.snapshot）

    /**
     * 启动时记一次环境和设备（INFO），用来还原「用户是在什么机器 / 什么网络下出的问题」。
     * 谁调用：只由 {@code App.onCreate} 调一次。
     * 线程：主线程（读 ConnectivityManager 很快，不会卡）。
     *
     * 记录字段：版本、版本代码、机型、系统版本、SDK、网络类型、可用存储、屏幕尺寸、ABI。
     */
    public static void envSnapshot(Context c) {
        JSONObject d = new JSONObject();
        try {
            d.put("ver", AppConfig.VERSION_NAME);                        // 版本名，如 2.3.0
            d.put("vcode", AppConfig.VERSION_CODE);                      // 版本代码，如 132
            d.put("model", Build.MANUFACTURER + " " + Build.MODEL);      // 机型
            d.put("android", Build.VERSION.RELEASE);                     // 系统版本，如 14
            d.put("sdk", Build.VERSION.SDK_INT);                         // SDK 等级
            d.put("net", network(c));                                    // 网络类型：wifi/5g/4g/3g/2g/none
            d.put("freeMB", freeMB());                                   // 可用存储，MB
            d.put("abi", Build.SUPPORTED_ABIS == null ? "" : Build.SUPPORTED_ABIS[0]); // 主 ABI

            // —— 2.16.0 新增：schema / 构建信息 / DNS / 代理 / 单调时钟 ——
            d.put("schema", Logx.SCHEMA);                                // 日志 schema 版本（解析脚本按它决定字段）
            d.put("buildDate", AppConfig.BUILD_DATE);                    // 这一包是什么时候编的
            d.put("pkg", c == null ? "" : c.getPackageName());           // 包名（共存版和原版不同）
            d.put("firstInstall", firstInstall(c));                      // 首次安装时刻（判断「是不是刚装的干净环境」）
            d.put("lastUpdate", lastUpdate(c));                          // 上次更新时间（升级后行为突变时对照）
            d.put("elapsedMs", android.os.SystemClock.elapsedRealtime()); // 开机以来的单调毫秒（和 ms 一起算跨度）
            d.put("dns", dns(c));                                        // 当前 DNS 服务器列表（解析慢/污染的第一现场）
            d.put("proxy", proxy());                                     // 系统代理 host:port（代理坏了会全线路失败）

            // —— 2.3.0 新增：内存 / 省电 / 权限 / 运行时长，这几项直接决定「下不动」「装不上」这类问题 ——
            d.put("memTotalMB", MemWatch.totalMB());                     // 系统总内存（MB）
            d.put("memAvailMB", MemWatch.availMB());                     // 系统可用内存（MB）
            d.put("lowMem", MemWatch.systemLow());                       // 系统是否已判定内存低
            d.put("powerSave", powerSave(c));                            // 是否处于省电模式（true 会限速/断网）
            d.put("charging", charging(c));                              // 是否在充电
            d.put("perms", perms(c));                                    // 关键权限：通知 / 安装未知应用 / 存储
            d.put("uptimeMin", android.os.SystemClock.elapsedRealtime() / 60000); // 开机多少分钟
            if (c != null) {
                try {
                    DisplayMetrics m = c.getResources().getDisplayMetrics();
                    d.put("screen", m.widthPixels + "x" + m.heightPixels); // 屏幕像素
                    d.put("dpi", m.densityDpi);                            // 屏幕密度
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        Logx.event(Logx.UX, LogEvents.ENV_SNAPSHOT,
                "环境 " + Build.MANUFACTURER + " " + Build.MODEL + " / Android "
                        + Build.VERSION.RELEASE + " / v" + AppConfig.VERSION_NAME, d);
    }

    /** 首次安装时刻（ISO 时间串，读不到给空）。 */
    private static String firstInstall(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                    .format(new java.util.Date(pi.firstInstallTime));
        } catch (Throwable t) {
            return "";
        }
    }

    /** 上次更新时刻（ISO 时间串）。 */
    private static String lastUpdate(Context c) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(c.getPackageName(), 0);
            return new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss", java.util.Locale.US)
                    .format(new java.util.Date(pi.lastUpdateTime));
        } catch (Throwable t) {
            return "";
        }
    }

    /** 当前网络用的 DNS 服务器，逗号分隔（Android 9+ 才有 LinkProperties.getDnsServers）。 */
    private static String dns(Context c) {
        try {
            android.net.ConnectivityManager cm =
                    (android.net.ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null || cm.getActiveNetwork() == null) return "";
            android.net.LinkProperties lp = cm.getLinkProperties(cm.getActiveNetwork());
            if (lp == null) return "";
            StringBuilder sb = new StringBuilder();
            for (java.net.InetAddress a : lp.getDnsServers()) {
                if (a == null) continue;
                if (sb.length() > 0) sb.append(',');
                sb.append(a.getHostAddress());
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** 系统 HTTP 代理（空 = 直连）。gh-proxy 这类加速站被代理二次转发时最容易超时。 */
    private static String proxy() {
        try {
            String h = System.getProperty("http.proxyHost");
            String p = System.getProperty("http.proxyPort");
            if (h == null || h.length() == 0) return "";
            return h + ":" + (p == null ? "" : p);
        } catch (Throwable t) {
            return "";
        }
    }

    /** 启动分解（2.16.0）：进程起来 → Activity 起来 → 第一帧画出来，三段各多少毫秒。 */
    /**
     * 启动分解（2.16.4 扩到五段）。只在「本次进程的第一个 Activity」落一条 —— 转屏/重建不再重复。
     *
     * <p>各段首尾相接，加起来正好是 first_frame_ms（允许 ±2ms 的采样误差），出问题能直接对账：
     * <pre>
     *   process_ms   进程起来 → Application.onCreate 入口（类加载、静态初始化、SP 读）
     *   app_ms       Application.onCreate 本体（日志/崩溃/环境快照/预热线路/root 自检）
     *   act_ms       MainActivity.onCreate 入口 → 调 setContentView 前（主题、系统栏）
     *   inflate_ms   setContentView 本体（解析 XML、建 View 树）
     *   first_frame_ms  进程 → 第一帧 vsync（用户感知的「打开了」）
     *   layout_ms    第一帧 vsync → 第二帧 vsync（首帧的 measure / layout / draw）
     * </pre>
     *
     * <p>口径变化说明（写进更新说明）：以前 {@code app_ms = APP_READY_AT - T0}，把「进程段」和
     * 「App 段」混成一个数；现在 app_ms 只算 Application.onCreate 本体，进程段单独给 process_ms。
     */
    /** app.ready 只落一次（转屏/Activity 重建会再次走到调用点）。 */
    private static final java.util.concurrent.atomic.AtomicBoolean READY_ONCE =
            new java.util.concurrent.atomic.AtomicBoolean(false);

    public static void appReady(long processMs, long appMs, long actMs, long inflateMs,
                                long firstFrameMs, long layoutMs) {
        if (!READY_ONCE.compareAndSet(false, true)) return;   // 只记一次（Activity 重建不再刷一条）
        try {
            JSONObject d = new JSONObject();
            d.put("process_ms", processMs);        // 进程 → App.onCreate 入口
            d.put("app_ms", appMs);                // App.onCreate 本体（2.16.4 起不再含进程段）
            d.put("act_ms", actMs);                // onCreate 入口 → setContentView 前
            d.put("inflate_ms", inflateMs);        // setContentView 本体
            d.put("layout_ms", layoutMs);          // 首帧 vsync → 第二帧 vsync（measure/layout/draw）
            d.put("first_frame_ms", firstFrameMs); // 进程 → 第一帧 vsync（用户感知的打开速度）
            // 对账用：process + app + act + inflate 应该 ≈ first_frame_ms；差值是「setContentView 完 → 第一帧」的排队时间
            long sum = 0;
            if (processMs >= 0) sum += processMs;
            if (appMs >= 0) sum += appMs;
            if (actMs >= 0) sum += actMs;
            if (inflateMs >= 0) sum += inflateMs;
            d.put("sum_ms", sum);
            d.put("cold", appMs >= 0);             // 是不是本次进程的首个 Activity
            Logx.event(Logx.PERF, LogEvents.APP_READY,
                    "启动 " + firstFrameMs + "ms（进程 " + processMs + " / App " + appMs
                            + " / Activity " + actMs + " / inflate " + inflateMs
                            + " / 首帧布局 " + layoutMs + "）", d);
        } catch (Throwable ignored) {
        }
    }

    /** 是否省电模式（true 时系统会限制后台网络与 CPU，下载慢/断流常见原因）。 */
    private static boolean powerSave(Context c) {
        try {
            android.os.PowerManager pm =
                    (android.os.PowerManager) c.getSystemService(Context.POWER_SERVICE);
            return pm != null && pm.isPowerSaveMode();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 是否正在充电（充电时常被厂商放开性能，速度会有差别）。 */
    private static boolean charging(Context c) {
        try {
            android.os.BatteryManager bm = (android.os.BatteryManager)
                    c.getSystemService(Context.BATTERY_SERVICE);
            return bm != null && bm.isCharging();
        } catch (Throwable t) {
            return false;
        }
    }

    /**
     * 关键权限一句话：notify=通知 / install=安装未知应用 / storage=存储。
     * 1 = 有，0 = 没有。这三个直接决定「收不到完成通知」「装不上 APK」「存不进 Download」。
     */
    private static String perms(Context c) {
        StringBuilder sb = new StringBuilder();
        sb.append("notify=").append(p(c, "notify"));
        sb.append(",install=").append(p(c, "install"));
        sb.append(",storage=").append(p(c, "storage"));
        return sb.toString();
    }

    private static int p(Context c, String what) {
        try {
            if ("notify".equals(what)) {
                android.app.NotificationManager nm = (android.app.NotificationManager)
                        c.getSystemService(Context.NOTIFICATION_SERVICE);
                return nm != null && nm.areNotificationsEnabled() ? 1 : 0;
            }
            if ("install".equals(what)) {
                if (Build.VERSION.SDK_INT >= 26) {
                    return c.getPackageManager().canRequestPackageInstalls() ? 1 : 0;
                }
                return 1;   // 8.0 以下默认允许，无需单独授权
            }
            if ("storage".equals(what)) {
                if (Build.VERSION.SDK_INT >= 29) return 1;   // 分区存储，写自己的 Download 不需要权限
                return c.checkSelfPermission(android.Manifest.permission.WRITE_EXTERNAL_STORAGE)
                        == android.content.pm.PackageManager.PERMISSION_GRANTED ? 1 : 0;
            }
        } catch (Throwable ignored) {
        }
        return -1;   // -1 = 查不到（权限被系统限制等），不代表没有
    }

    // ---------------------------------------------------------------- 内部小工具

    /** 网络类型：wifi / 5g / 4g / 3g / 2g / ethernet / none。不需要权限，读不到就 none。 */
    private static String network(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager)
                    c.getSystemService(Context.CONNECTIVITY_SERVICE);
            NetworkInfo ni = cm == null ? null : cm.getActiveNetworkInfo();
            if (ni == null || !ni.isConnected()) return "none";
            int t = ni.getType();
            if (t == ConnectivityManager.TYPE_WIFI) return "wifi";
            if (t == ConnectivityManager.TYPE_ETHERNET) return "ethernet";
            // 蜂窝网络按代际细分：排查「是不是只有 5G 下下载慢」很有用
            switch (ni.getSubtype()) {
                case android.telephony.TelephonyManager.NETWORK_TYPE_NR:
                    return "5g";
                case android.telephony.TelephonyManager.NETWORK_TYPE_LTE:
                    return "4g";
                case android.telephony.TelephonyManager.NETWORK_TYPE_UMTS:
                case android.telephony.TelephonyManager.NETWORK_TYPE_HSDPA:
                case android.telephony.TelephonyManager.NETWORK_TYPE_HSPA:
                    return "3g";
                default:
                    return "2g";
            }
        } catch (Throwable ignored) {
            return "none";
        }
    }

    /** 可用存储（MB）：先看内部存储，读不到再看外部。 */
    private static long freeMB() {
        try {
            StatFs s = new StatFs(Environment.getDataDirectory().getPath());
            return s.getAvailableBytes() / 1024 / 1024;
        } catch (Throwable ignored) {
            return -1;
        }
    }

    /** 文案裁剪：去掉换行、压空格、超过 40 字加省略号。 */
    private static String clip(String s) {
        if (s == null) return "";
        String t = s.replace('\n', ' ').replace('\r', ' ').trim();
        return t.length() > MAX_LABEL ? t.substring(0, MAX_LABEL) + "…" : t;
    }
}
