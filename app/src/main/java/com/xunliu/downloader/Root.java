package com.xunliu.downloader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * root 状态与自动检测。
 *
 * 判断方式（三重确认，不再只认一条）：
 *  · 跑 `su -c id`，输出里有 uid=0 才算真正拿到最高权限；
 *  · 顺带看 su 二进制藏哪儿（Magisk / KernelSU / SuperSU / APatch 路径不同）；
 *  · 拿到之后静默复查一次（su 已授权时不会再弹框），并顺手扫隐藏安装。
 *
 * 没授权过 → 第一次会弹系统 root 授权框；拒绝记 DENIED，不再反复骚扰。
 * 注意：root 只是「更全面」，不授权也能用 —— 普通权限已能查到绝大多数应用。
 */
public final class Root {

    public static final int UNKNOWN = 0;
    public static final int GRANTED = 1;
    public static final int DENIED = 2;

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    private static int cached = UNKNOWN;
    private static boolean checkedThisRun = false;
    private static String manager = "";
    private static long lastCheck = 0;

    private Root() {
    }

    public static int state(Context c) {
        if (cached != UNKNOWN) return cached;
        int v = c.getSharedPreferences("xunliu_prefs", Context.MODE_PRIVATE)
                .getInt("root_state", UNKNOWN);
        cached = v;
        return v;
    }

    private static void save(Context c, int v) {
        cached = v;
        lastCheck = System.currentTimeMillis();
        c.getSharedPreferences("xunliu_prefs", Context.MODE_PRIVATE).edit()
                .putInt("root_state", v)
                .putLong("root_at", lastCheck)
                .apply();
    }

    public static String text(Context c) {
        switch (state(c)) {
            case GRANTED:
                return "已授权（uid=0 · 最高权限）";
            case DENIED:
                return "未授权（普通权限）";
            default:
                return "未检测";
        }
    }

    public static String shortText(Context c) {
        switch (state(c)) {
            case GRANTED:
                return "已 root";
            case DENIED:
                return "未 root";
            default:
                return "未授权";
        }
    }

    /** 检测到的 root 管理方式：Magisk / KernelSU / APatch / SuperSU / 未知。 */
    public static String manager(Context c) {
        if (manager != null && !manager.isEmpty()) return manager;
        manager = c.getSharedPreferences("xunliu_prefs", Context.MODE_PRIVATE)
                .getString("root_manager", "");
        return manager == null ? "" : manager;
    }

    /** 启动时自动检查一次：已授权就静默复查并顺手扫一遍隐藏安装。 */
    public static void autoCheck(final Context c, final Runnable done) {
        if (checkedThisRun) {
            if (done != null) done.run();
            return;
        }
        checkedThisRun = true;
        final boolean wasGranted = state(c) == GRANTED;
        new Thread(new Runnable() {
            @Override
            public void run() {
                // 启动阶段绝不主动弹授权框：
                //  · 之前授权过 → 静默复查一次（su 已记住授权，不会弹）；
                //  · 从没授权过 → 只看看有没有 su 二进制，状态留在「未检测」，等用户自己点。
                boolean ok = false;
                boolean hasSu = hasSuBinary();
                if (wasGranted) {
                    ok = probe();
                } else if (!hasSu) {
                    save(c, DENIED);
                }
                if (wasGranted) save(c, ok ? GRANTED : DENIED);
                if (ok) {
                    detectManager(c);
                    RootScan.scan(c, new Runnable() {
                        @Override
                        public void run() {
                            Detect.invalidate();
                            if (done != null) done.run();
                        }
                    });
                } else if (done != null) {
                    MAIN.post(done);
                }
            }
        }, "root-check").start();
    }

    /** 用户主动点「授权 root」时调用：这里会真正触发系统授权框，等够 40 秒让人点允许。 */
    public static void request(final Context c, final Runnable done) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                boolean ok = probeInteractive();
                save(c, ok ? GRANTED : DENIED);
                if (ok) {
                    detectManager(c);
                    RootScan.scan(c, new Runnable() {
                        @Override
                        public void run() {
                            Detect.invalidate();
                            if (done != null) done.run();
                        }
                    });
                } else if (done != null) {
                    MAIN.post(done);
                }
            }
        }, "root-request").start();
    }

    /** 只查 su 在不在，不触发授权（启动自检用）。 */
    public static boolean hasSuBinary() {
        String[] paths = {"/system/bin/su", "/system/xbin/su", "/sbin/su", "/su/bin/su",
                "/system/sbin/su", "/vendor/bin/su", "/debug_ramdisk/su", "/data/adb/ksu/bin/su",
                "/data/adb/ap/bin/su"};
        for (String p : paths) {
            try {
                if (new File(p).exists()) return true;
            } catch (Throwable ignored) {
            }
        }
        String which = plain("which su 2>/dev/null; ls /system/bin/su 2>/dev/null");
        if (which != null && which.toLowerCase(Locale.US).contains("su")) return true;
        return contains(plain("getprop ro.build.tags"), "test-keys");
    }

    /** 等用户手动点「允许」的那一次：给足 40 秒。 */
    public static boolean probeInteractive() {
        String out = sh(40, "id");
        return out != null && out.contains("uid=0");
    }

    /** 真正去问一次 root：su -c id，超时 3 秒。 */
    public static boolean probe() {
        String out = sh(3, "id");
        if (out != null && out.contains("uid=0")) return true;
        // 某些机型 / 管理器只认 -c 之后的复合命令，换个写法再问一次
        String out2 = sh(3, "id; echo ROOT_OK");
        return out2 != null && out2.contains("uid=0");
    }

    /** 识别 root 实现，写进 prefs 给设备信息页显示。 */
    private static void detectManager(Context c) {
        String m = "";
        try {
            if (new File("/data/adb/magisk").exists() || contains(sh(2, "magisk -V"), ".")) {
                m = "Magisk";
                String v = sh(2, "magisk -v");
                if (v != null && !v.trim().isEmpty()) m = "Magisk " + v.trim().split("\\s+")[0];
            } else if (new File("/data/adb/ksud").exists() || contains(sh(2, "which ksud"), "ksud")) {
                m = "KernelSU";
            } else if (new File("/data/adb/ap").exists() || contains(sh(2, "which apd"), "apd")) {
                m = "APatch";
            } else if (contains(sh(2, "which su"), "/su")) {
                m = "su（第三方授权管理）";
            }
            if (m.isEmpty()) m = "已 root（未知实现）";
            String zygisk = sh(1, "getprop | grep -i zygisk");
            if (zygisk != null && zygisk.toLowerCase().contains("zygisk")) m += " · Zygisk";
            String lsp = sh(1, "ls /data/adb/lspd 2>/dev/null | head -1");
            if (lsp != null && !lsp.trim().isEmpty()) m += " · LSPosed";
        } catch (Throwable ignored) {
        }
        manager = m;
        c.getSharedPreferences("xunliu_prefs", Context.MODE_PRIVATE).edit()
                .putString("root_manager", m).apply();
    }

    private static boolean contains(String s, String key) {
        return s != null && s.contains(key);
    }

    /**
     * 用最高权限跑一条命令（超时自动 destroy）。
     * 只给 SysInfo / RootScan 用，调用方必须在后台线程。
     */
    public static String sh(int timeoutSec, String cmd) {
        if (cmd == null) return "";
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
            final Process proc = p;
            final int ms = Math.max(1, timeoutSec) * 1000;
            Thread killer = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(ms);
                    } catch (InterruptedException ignored) {
                    }
                    try {
                        proc.destroy();
                    } catch (Throwable ignored) {
                    }
                }
            });
            killer.setDaemon(true);
            killer.start();
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            int guard = 0;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
                if (++guard > 4000) break;      // 防止 getprop 之类刷爆内存
            }
            r.close();
            return sb.toString();
        } catch (Throwable e) {
            return "";
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    /** 一次 su 调用批量取信息（避免多次授权弹框，SysInfo 用）。 */
    public static String batch(String script) {
        return sh(8, script);
    }

    /** 普通 shell（不需要 root），用来读 /proc、/sys 里公开的部分。 */
    public static String plain(String cmd) {
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"/system/bin/sh", "-c", cmd});
            BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
            StringBuilder sb = new StringBuilder();
            String line;
            int guard = 0;
            while ((line = r.readLine()) != null) {
                sb.append(line).append('\n');
                if (++guard > 2000) break;
            }
            r.close();
            return sb.toString();
        } catch (Throwable e) {
            return "";
        } finally {
            if (p != null) {
                try {
                    p.destroy();
                } catch (Throwable ignored) {
                }
            }
        }
    }

    public static long lastCheck() {
        return lastCheck;
    }

    /** 供设置页把状态刷回「未检测」。 */
    public static void reset(Context c) {
        cached = UNKNOWN;
        checkedThisRun = false;
        c.getSharedPreferences("xunliu_prefs", Context.MODE_PRIVATE).edit()
                .remove("root_state").apply();
    }
}
