package com.xunliu.downloader.log;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.display.DisplayManager;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.PowerManager;
import android.view.Display;
import android.view.Window;
import android.view.WindowManager;

import org.json.JSONObject;

import java.util.concurrent.Executor;

import com.xunliu.downloader.log.Logx;

/**
 * 屏幕刷新率 / 帧率适配的观测（2.14.0 新增）。
 *
 * 为什么需要它：以前 jank.window 把「慢帧」写死成 32ms（= 2×60Hz 的 16.6ms）。在 90/120Hz 的机器上
 * 这个门槛毫无意义 —— 120Hz 的预算只有 8.3ms，一帧 20ms 早就掉了两帧，日志却一声不响；
 * 反过来 60Hz 机器上一帧 20ms 也没到 32ms，同样记不到。所以：
 *   ① 门槛必须按 refresh_hz 算（budget_ms = 1000/refresh_hz，slow = 2×budget）；
 *   ② 「我请求了高刷，系统到底给没给」「为什么掉帧（省电 / 降频 / 切后台）」需要单独的证据。
 *
 * 产出四个事件：
 *   display.mode   启动时 + 刷新率/分辨率档位变化时：当前 hz、支持列表、mode_id、是否省电
 *   fps.request    App 请求帧率时：requested_hz / actual_hz / 设置方式
 *   fps.drop       某 5 秒窗口里实际帧率明显低于屏幕刷新率时：target / actual / ratio / reason
 *   thermal.state  省电模式开关、热降频导致刷新率变化时：before / after
 *
 * 线程：所有回调都在主线程（DisplayManager 的 listener 传的就是 main Handler）；
 *      只读系统状态、只算数字，落盘走 Logx 的异步队列，不占帧时间。
 * 依赖：只用 framework API（minSdk 24 全兼容，热状态 API 29+ 单独判断），不引三方库。
 */
public final class DisplayWatch {

    /** 实际帧率低于屏幕刷新率的这个比例就算「掉帧」。0.85 = 掉了 15% 以上。 */
    private static final float DROP_RATIO = 0.85f;

    private static Context app;
    private static Handler main;
    private static DisplayManager dm;
    private static PowerManager pm;
    private static volatile boolean installed = false;

    /** 当前屏幕刷新率（Hz）。拿不到时按 60 处理，别让门槛变成 0 把每一帧都算慢。 */
    private static volatile float hz = 60f;
    /** 当前 display mode 的 id（-1 = 没读到）。 */
    private static volatile int modeId = -1;
    /** 上次记日志时的「状态指纹」，用来判断「刷新率/省电/热状态真的变了」。 */
    private static volatile int lastFingerprint = 0;
    /** 上次已知的热状态码；Integer.MIN_VALUE = 还没建基线（第一次回调只记下来，不当成「变化」）。 */
    private static volatile int lastThermal = Integer.MIN_VALUE;

    private DisplayWatch() {
    }

    // ------------------------------------------------------------------ 安装

    public static void install(Context c) {
        if (installed) return;
        installed = true;
        try {
            app = c.getApplicationContext();
            main = new Handler(Looper.getMainLooper());
            dm = (DisplayManager) app.getSystemService(Context.DISPLAY_SERVICE);
            pm = (PowerManager) app.getSystemService(Context.POWER_SERVICE);
            refreshFromSystem();

            // ① 刷新率 / 分辨率档位变化：DisplayManager 的官方回调（用户改设置、进省电、热降频都会触发）
            if (dm != null) {
                dm.registerDisplayListener(new DisplayManager.DisplayListener() {
                    @Override
                    public void onDisplayAdded(int displayId) {
                    }

                    @Override
                    public void onDisplayRemoved(int displayId) {
                    }

                    @Override
                    public void onDisplayChanged(int displayId) {
                        if (displayId != Display.DEFAULT_DISPLAY) return;
                        onModeMaybeChanged("display_changed");
                    }
                }, main);
            }

            // ② 省电模式开关：会直接把刷新率压到 60/30，也会让系统降亮度降频
            try {
                app.registerReceiver(new BroadcastReceiver() {
                    @Override
                    public void onReceive(Context context, Intent intent) {
                        thermalState("power_save_changed");
                    }
                }, new IntentFilter(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED),
                        android.os.Build.VERSION.SDK_INT >= 33
                                ? Context.RECEIVER_NOT_EXPORTED : 0);   // 2.30.419：14+ 必须带 exported 标志
            } catch (Throwable ignored) {
            }

            // ③ 热降频：API 29 起有官方 thermal status，变了就记一条（老系统没有这个 API，跳过）
            if (Build.VERSION.SDK_INT >= 29 && pm != null) {
                try {
                    pm.addThermalStatusListener(new Executor() {
                        @Override
                        public void execute(Runnable r) {
                            main.post(r);
                        }
                    }, new PowerManager.OnThermalStatusChangedListener() {
                        @Override
                        public void onThermalStatusChanged(int status) {
                            // 注册监听的瞬间系统会立刻回调一次「当前状态」，那不算变化。
                            // 2.14.0 就是因为这个，启动时凭空多了一条 thermal.state 120→120Hz（WARN）。
                            if (lastThermal == Integer.MIN_VALUE) {
                                lastThermal = status;
                                return;
                            }
                            if (status == lastThermal) return;   // 同一个状态重复回调，忽略
                            lastThermal = status;
                            thermalState("thermal_" + status);
                        }
                    });
                } catch (Throwable ignored) {
                }
            }

            // ④ 启动快照：一开机就把「这块屏能给什么」钉进日志
            logDisplayMode("start");
        } catch (Throwable ignored) {
        }
    }

    /** 屏幕刷新率（Hz）；拿不到返回 60（别让预算变成 0）。 */
    public static float hz() {
        float h = hz;
        return h > 1f ? h : 60f;
    }

    /** 当前屏幕的帧预算（毫秒）：1000 / refresh_hz，120Hz ≈ 8ms，60Hz ≈ 17ms。 */
    public static long budgetMs() {
        return Math.max(1, Math.round(1000f / hz()));
    }

    /** 现在是不是省电模式（掉帧归因用）。 */
    public static boolean powerSave() {
        try {
            return pm != null && pm.isPowerSaveMode();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 现在的热状态（0 = 正常；API < 29 一律 0）。 */
    public static int thermal() {
        try {
            if (Build.VERSION.SDK_INT >= 29 && pm != null) return pm.getCurrentThermalStatus();
        } catch (Throwable ignored) {
        }
        return 0;
    }

    // ------------------------------------------------------------------ fps.request

    /**
     * 请求「尽可能高的刷新率」，并记一条 fps.request。
     *
     * 为什么要请求：很多机器默认只给 60Hz，要 App 显式点出「我要这个模式」才切到 90/120。
     * 用 preferredDisplayModeId（API 23+，几乎所有机器都认）挑支持列表里刷新率最高的那一档，
     * 而不是写死 120 —— 每块屏的档位都不一样，写死会在 90Hz 屏上直接失败。
     *
     * 注意：这是「请求」，系统可能因为省电 / 热降频 / 用户设置不给。所以 actual_hz 一定要单独记。
     *
     * @param w 页面窗口（Activity.getWindow()）
     */
    public static void requestHighFrameRate(Window w) {
        if (w == null) return;
        Display d = null;
        Display.Mode best = null;
        try {
            if (dm == null) return;
            d = dm.getDisplay(Display.DEFAULT_DISPLAY);
            if (d == null) return;
            Display.Mode[] modes = d.getSupportedModes();
            if (modes == null || modes.length == 0) return;
            for (Display.Mode m : modes) {
                if (best == null || m.getRefreshRate() > best.getRefreshRate() + 0.5f) best = m;
            }
            if (best == null) return;
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.preferredDisplayModeId = best.getModeId();
            w.setAttributes(lp);
        } catch (Throwable ignored) {
            // 有些 ROM 对 preferredDisplayModeId 会抛异常：忽略即可，日志里 actual_hz 会显示真实情况
        }
        try {
            refreshFromSystem();
            org.json.JSONObject d2 = new org.json.JSONObject();
            d2.put("requested_hz", best == null ? 0 : Math.round(best.getRefreshRate() * 10) / 10.0); // 我们请求的刷新率
            d2.put("actual_hz", d == null ? 0 : Math.round(d.getRefreshRate() * 10) / 10.0);          // 系统当前真的在用的
            d2.put("way", "preferredDisplayModeId");   // 设置方式：挑系统给的最快档位（不是写死 120）
            d2.put("mode_id", best == null ? -1 : best.getModeId());  // 请求的 mode id
            d2.put("power_save", powerSave());         // 省电模式会直接压掉高刷，所以一起记
            Logx.event(Logx.PERF, LogEvents.FPS_REQUEST,
                    "请求 " + d2.opt("requested_hz") + "Hz，实际 " + d2.opt("actual_hz") + "Hz", d2);
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------------ fps.drop

    /**
     * 一个统计窗口结束时调：实际帧率明显低于屏幕刷新率就记一条 fps.drop，并给出归因。
     *
     * 为什么单独一个事件：jank.window 讲的是「有多少帧超了预算」，这个讲「整体帧率塌了」——
     * 后者往往不是代码慢，而是系统把刷新率压了（省电 / 热降频）或页面在后台。
     *
     * @param frames   这个窗口里前台帧数
     * @param windowMs 窗口时长（毫秒）
     * @param worstMs  窗口内最慢一帧（毫秒）
     */
    static void fpsDrop(int frames, long fgMs, long spanMs, long worstMs) {
        try {
            if (frames < 20 || fgMs <= 0) return;
            float target = hz();
            // 关键：分母是「窗口里真正在前台的毫秒」，不是窗口总长度。
            // 2.14.0 用的是常量 5000，于是「前台渲染 2 秒 + 后台待 10 秒」的窗口会被算成 73fps/5s，
            // 反过来又因为结算那一刻在后台而标成 background —— 这条假日志就是这么来的。
            float actual = frames * 1000f / fgMs;
            if (target <= 0 || actual >= target * DROP_RATIO) return;
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("target_hz", Math.round(target * 10) / 10.0);                       // 屏幕刷新率（目标）
            d.put("actual_hz", Math.round(actual * 10) / 10.0);                       // 实际渲染帧率
            d.put("ratio", Math.round(actual / target * 100));                        // 实际/目标 百分比（85 以下才记）
            d.put("reason", dropReason(fgMs, spanMs));                                // thermal / low_power / background / system
            d.put("frames", frames);                                                  // 窗口内帧数
            d.put("fg_ms", fgMs);                                                     // 窗口里真正在前台的毫秒（算帧率的分母）
            d.put("window_ms", spanMs);                                               // 窗口总跨度（含后台，可能有 10 秒以上）
            d.put("worst_ms", worstMs);                                               // 窗口内最慢一帧
            d.put("power_save", powerSave());                                         // 是否省电模式
            d.put("thermal", thermal());                                              // 热状态码（0 = 正常）
            Logx.perf(LogEvents.FPS_DROP, "帧率 " + d.opt("actual_hz") + "/" + d.opt("target_hz")
                    + "Hz（" + d.opt("ratio") + "%）· " + d.opt("reason"), d);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 掉帧归因：能查到具体原因就给具体原因，查不到就写 system（别硬猜）。
     *
     * 2.14.0 的错误做法是看「结算那一刻」在不在前台 —— 窗口可能跨了前台→后台，
     * 结算又常常发生在刚回前台的第一帧，于是「明明前台渲染了 368 帧」却被判 background。
     * 现在按窗口内的后台占比判：后台毫秒占窗口跨度 10% 以上，才认为「这段不能算渲染性能」。
     */
    private static String dropReason(long fgMs, long spanMs) {
        try {
            if (spanMs > 0 && fgMs * 10 < spanMs * 9) return "background";  // 前台占不到 90%
            if (powerSave()) return "low_power";                    // 省电模式会压刷新率
            if (thermal() >= 2) return "thermal";                    // 2 = MODERATE 起就算降频了
            return "system";                                         // 系统限帧 / 掉帧，但查不到具体原因
        } catch (Throwable t) {
            return "system";
        }
    }

    // ------------------------------------------------------------------ display.mode / thermal.state

    /** 从系统读一次刷新率，更新缓存（不写日志）。 */
    private static void refreshFromSystem() {
        try {
            if (dm == null) return;
            Display d = dm.getDisplay(Display.DEFAULT_DISPLAY);
            if (d == null) return;
            float h = d.getRefreshRate();
            if (h > 1f) hz = h;
            Display.Mode m = d.getMode();
            if (m != null) modeId = m.getModeId();
        } catch (Throwable ignored) {
        }
    }

    /** display 变了：只有「刷新率 / 档位 / 省电」真的变了才记一条，避免设置页来回切时刷屏。 */
    private static void onModeMaybeChanged(String trigger) {
        try {
            float before = hz;
            int beforeMode = modeId;
            boolean beforePs = powerSave();
            refreshFromSystem();
            int fp = fingerprint();
            if (fp == lastFingerprint && Math.abs(before - hz) < 0.5f && beforeMode == modeId) return;
            // 刷新率变了：先记一条 thermal.state（before/after），再记新的 display.mode
            if (Math.abs(before - hz) >= 0.5f || beforePs != powerSave()) {
                thermalState(trigger, before, beforeMode);
            }
            logDisplayMode(trigger);
        } catch (Throwable ignored) {
        }
    }

    private static int fingerprint() {
        return (Math.round(hz() * 10) * 31 + modeId) * 31 + (powerSave() ? 1 : 0);
    }

    /** 记一条 display.mode：这块屏现在是什么状态、能提供什么档位。 */
    private static void logDisplayMode(String trigger) {
        try {
            Display d = dm == null ? null : dm.getDisplay(Display.DEFAULT_DISPLAY);
            if (d == null) return;
            refreshFromSystem();
            Display.Mode cur = d.getMode();
            org.json.JSONObject d2 = new org.json.JSONObject();
            d2.put("refresh_hz", Math.round(hz() * 10) / 10.0);                 // 当前刷新率
            d2.put("budget_ms", budgetMs());                                    // 一帧的预算（1000/hz）
            d2.put("mode_id", cur == null ? -1 : cur.getModeId());              // 当前档位 id
            d2.put("supported_hz", supportedHz(d));                             // 支持的全部刷新率（去重升序，如 "60/90/120"）
            d2.put("mode_count", d.getSupportedModes() == null ? 0 : d.getSupportedModes().length); // 一共几个档位
            d2.put("power_save", powerSave());                                  // 是否省电模式（会压高刷）
            d2.put("thermal", thermal());                                       // 热状态码（0 = 正常）
            d2.put("trigger", trigger);                                         // start 启动 / display_changed 系统改的
            if (cur != null) {
                d2.put("resolution", cur.getPhysicalWidth() + "x" + cur.getPhysicalHeight());  // 这一档的分辨率
            }
            lastFingerprint = fingerprint();
            Logx.event(Logx.PERF, LogEvents.DISPLAY_MODE,
                    "屏幕 " + d2.opt("refresh_hz") + "Hz（预算 " + budgetMs() + "ms，支持 "
                            + d2.opt("supported_hz") + "）", d2);
        } catch (Throwable ignored) {
        }
    }

    /** 支持的刷新率列表，去重 + 升序，拼成 "60/90/120"。 */
    private static String supportedHz(Display d) {
        try {
            Display.Mode[] modes = d.getSupportedModes();
            if (modes == null) return "";
            java.util.TreeSet<Integer> set = new java.util.TreeSet<>();
            for (Display.Mode m : modes) set.add(Math.round(m.getRefreshRate()));
            StringBuilder sb = new StringBuilder();
            for (Integer h : set) {
                if (sb.length() > 0) sb.append('/');
                sb.append(h);
            }
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /** 记一条 thermal.state：省电 / 热降频导致刷新率变化时的 before → after。 */
    private static void thermalState(String trigger) {
        thermalState(trigger, 0, -1);
    }

    private static void thermalState(String trigger, float beforeHz, int beforeMode) {
        try {
            if (beforeHz <= 1f) beforeHz = hz();      // 调用方没给就按当前值（只能记录原因，不能记录变化）
            boolean beforePs = powerSave();
            refreshFromSystem();
            // 真的没变化就别记：2.14.0 启动时那条「120→120Hz」就是这么来的，纯噪声
            if (Math.abs(beforeHz - hz()) < 0.5f && beforeMode == modeId && beforePs == powerSave()) {
                lastFingerprint = fingerprint();
                return;
            }
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("before_hz", Math.round(beforeHz * 10) / 10.0);      // 变化前的刷新率
            d.put("after_hz", Math.round(hz() * 10) / 10.0);           // 变化后的刷新率
            d.put("before_mode", beforeMode);                          // 变化前的档位 id（-1 = 不知道）
            d.put("after_mode", modeId);                               // 变化后的档位 id
            d.put("power_save", powerSave());                          // 现在是否省电模式
            d.put("thermal", thermal());                               // 热状态码（0 正常 / 1 轻 / 2 中 / 3 严重…）
            d.put("trigger", trigger);                                 // power_save_changed / thermal_N / display_changed
            lastFingerprint = fingerprint();
            Logx.event(Logx.PERF, LogEvents.THERMAL_STATE,
                    "刷新率 " + d.opt("before_hz") + "→" + d.opt("after_hz") + "Hz（" + trigger + "）", d);
        } catch (Throwable ignored) {
        }
    }

    /** 给日志详情页用：当前一句人话摘要。 */
    static String brief() {
        return "屏幕 " + Math.round(hz()) + "Hz，预算 " + budgetMs() + "ms";
    }
}
