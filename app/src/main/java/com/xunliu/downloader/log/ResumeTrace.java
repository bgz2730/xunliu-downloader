package com.xunliu.downloader.log;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.view.Choreographer;

import org.json.JSONObject;

/**
 * 「从后台切回前台」这一段的耗时分解。为什么要单独做一件事：
 *
 * 日志里只能看到一条 page.enter MainActivity，外加一条 frame.stall 2862ms，
 * 但**不知道这 2.8 秒花在哪**：是进程在后台被系统冻结（根本没在前台干活），
 * 还是 onResume 里刷列表慢，还是首帧一直没画出来。
 *
 * 所以把 onResume 拆成四段，每段各记一个毫秒数：
 *
 *   t0 ──① 数据恢复（刷列表、读本地缓存）──② 发起网络/轮询──③ 等首帧──▶ 首帧
 *        └────────── total_ms（onResume 开始 → 首帧）──────────┘
 *
 * 再加两个「背景信息」，用来判断这 2.8 秒到底该不该算在前台头上：
 *   bg_ms   —— 这次回来之前在后台待了多久（-1 = 不是从后台回来的，是冷启动/切页）
 *   cold_ms —— 如果是刚 onCreate 出来的页面：onCreate → onResume 花了多久（-1 = 不是新建）
 *
 * 谁调用：页面自己的 onResume（第一行 begin，阶段处 mark，最后 firstFrame）。
 * 线程：全部主线程（要读 Choreographer、要算 UI 阶段）。
 * 开销：只记几个 long，首帧回调一次；不打网络、不读文件。
 */
public final class ResumeTrace {

    /** 总耗时低于这个数就不落盘（只留一条 INFO 面包屑），避免正常切页刷日志。 */
    private static final long SLOW_MS = 300;
    /** 首帧 3 秒还没来也先把日志打出去（后面帧来了不再重复打）——「一直白屏」本身就是证据。 */
    private static final long GIVE_UP_MS = 3000;
    /** onCreate 之后这么久以内 resume 的，算「新建页面」（冷启动 / 被系统回收后重建）。 */
    private static final long COLD_WINDOW_MS = 20000;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    // 一次 resume 的现场（写日志后清零，不跨次复用）
    private static String page = "";        // 页面类名
    private static long t0 = 0;             // onResume 开始时刻（uptime 毫秒）
    private static long tData = 0;          // 「数据恢复」做完的时刻
    private static long tKick = 0;          // 「发起网络/轮询」做完的时刻
    private static long bgMs = -1;          // 这次回来之前在后台待了多久（毫秒）
    private static long coldMs = -1;        // onCreate → onResume（毫秒），-1 = 不是新建
    private static int gen = 0;             // 第几次 resume：旧的帧回调/超时任务靠它作废
    private static boolean active = false;  // 这一轮还没打日志

    // 由 App 的 ActivityLifecycleCallbacks 提前塞进来的两个数（begin() 时取走）
    private static long pendingBg = -1;
    private static String pendingCreatePage = "";
    private static long pendingCreateAt = 0;

    private ResumeTrace() {
    }

    /**
     * 页面 onCreate 里由 {@code App} 调：记住「这个页面是什么时候新建的」，
     * 供 begin() 算 cold_ms（冷启动 / 被回收后重建会明显更慢，要能区分）。
     * 线程：主线程。
     */
    public static void created(String p) {
        try {
            pendingCreatePage = p == null ? "" : p;
            pendingCreateAt = SystemClock.uptimeMillis();
        } catch (Throwable ignored) {
        }
    }

    /**
     * 页面 onResume 里由 {@code App} 先调一次：告诉本类「这次是从后台回来的，在后台待了多久」。
     * 冷启动 / 页面之间跳转传 -1（表示不是从后台回来的）。
     *
     * @param ms 后台停留时长（毫秒）；-1 表示不是从后台回来
     */
    public static void background(long ms) {
        pendingBg = ms;
    }

    /**
     * 页面 onResume 的**第一行**调：开始计时。
     * 线程：主线程（必须）。
     *
     * @param p 页面类名，例如 "MainActivity"
     */
    public static void begin(String p) {
        try {
            long now = SystemClock.uptimeMillis();
            gen++;
            page = p == null ? "" : p;
            t0 = now;
            tData = 0;
            tKick = 0;
            active = true;
            bgMs = pendingBg;                 // 后台待了多久，毫秒
            pendingBg = -1;
            coldMs = -1;
            if (pendingCreatePage.equals(page) && now - pendingCreateAt < COLD_WINDOW_MS) {
                coldMs = now - pendingCreateAt;   // onCreate → onResume，毫秒
                pendingCreatePage = "";
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 第一段结束：数据恢复做完（刷列表、读本地索引这类「进页面必须马上有内容」的活）。
     * 线程：主线程。
     */
    public static void dataDone() {
        if (!active || tData > 0) return;
        tData = SystemClock.uptimeMillis();
    }

    /**
     * 第二段结束：该发的网络请求 / 轮询都发出去了（不等结果，只算「发出去」这一段）。
     * 线程：主线程。
     */
    public static void kickDone() {
        if (!active || tKick > 0) return;
        tKick = SystemClock.uptimeMillis();
    }

    /**
     * 第三段开始计时：等第一帧真的画出来（Choreographer 回调）。
     * 主线程；只 post 一个帧回调 + 一个 3 秒兜底任务，不阻塞。
     */
    public static void firstFrame() {
        if (!active) return;
        final int g = gen;
        Runnable giveUp = new Runnable() {
            @Override
            public void run() {
                if (g != gen || !active) return;
                finish(SystemClock.uptimeMillis(), true);   // 3 秒还没出帧：白屏也是证据
            }
        };
        try {
            Choreographer.getInstance().postFrameCallback(new Choreographer.FrameCallback() {
                @Override
                public void doFrame(long ns) {
                    if (g != gen || !active) return;        // 期间又切了一次，这条作废
                    finish(SystemClock.uptimeMillis(), false);
                }
            });
            MAIN.postDelayed(giveUp, GIVE_UP_MS);
        } catch (Throwable t) {
            finish(SystemClock.uptimeMillis(), true);
        }
    }

    /**
     * 收工打日志。总耗时 ≥300ms、或后台待了 ≥3 秒、或首帧没来 → WARN（永远落盘）；
     * 正常切回（几毫秒）→ INFO（要开「详细记录」才落盘），不制造噪音。
     */
    private static void finish(long now, boolean noFrame) {
        if (!active) return;
        active = false;
        long total = now - t0;                                  // onResume → 首帧，毫秒
        long data = tData > 0 ? tData - t0 : -1;                // 第一段：数据恢复，毫秒
        long kickBase = tData > 0 ? tData : t0;
        long kick = tKick > 0 ? tKick - kickBase : -1;          // 第二段：发请求，毫秒
        long frameBase = tKick > 0 ? tKick : kickBase;
        long framePart = noFrame ? -1 : now - frameBase;        // 第三段：等首帧，毫秒
        // 2.16.8：bg_ms 不再参与「慢」的判定。
        // 以前 bgMs >= 3000 就算慢，于是「后台待了 114 秒、切回来只花 26ms」也打 WARN ——
        // 那是「在后台待得久」，不是「切回慢了」，两件事。现在只看 total（≥300ms）和首帧没来。
        boolean slow = total >= SLOW_MS || noFrame;
        JSONObject d = new JSONObject();
        try {
            d.put("page", page);              // 哪个页面
            d.put("total_ms", total);         // onResume 开始 → 首帧，毫秒
            d.put("data_ms", data);           // 数据恢复用了多久，毫秒（-1 = 没打这个点）
            d.put("kick_ms", kick);           // 发起网络/轮询用了多久，毫秒（-1 = 没打这个点）
            d.put("frame_ms", framePart);     // 发完请求到首帧用了多久，毫秒（-1 = 首帧 3 秒没来）
            d.put("bg_ms", bgMs);             // 这次回来之前在后台待了多久，毫秒（-1 = 不是从后台回来）
            d.put("cold_ms", coldMs);         // onCreate → onResume，毫秒（-1 = 不是新建页面）
            if (noFrame) d.put("why", "onResume 之后 3 秒没有画出第一帧（白屏 / 主线程被堵）");
            if (bgMs >= 3000) d.put("hint", "从后台回来：total 很小但 bg_ms 很大 = 慢在后台，不在切回这一段");
        } catch (Throwable ignored) {
        }
        String msg = "切回 " + page + " · 共 " + total + "ms"
                + (data >= 0 ? " · 数据 " + data + "ms" : "")
                + (kick >= 0 ? " · 发请求 " + kick + "ms" : "")
                + (framePart >= 0 ? " · 等首帧 " + framePart + "ms" : " · 首帧未到")
                + (bgMs >= 0 ? " · 后台 " + bgMs + "ms" : "");
        if (slow) {
            Logx.perf(LogEvents.PAGE_RESUME, msg, d);
        } else {
            Logx.i(Logx.PERF, LogEvents.PAGE_RESUME, msg, d);
        }
    }
}
