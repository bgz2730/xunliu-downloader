package com.xunliu.downloader;

import android.content.Context;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.List;

/**
 * 拿到 root 之后的那一次「更全面」扫描：
 * 用 su 列 /data/app 下的安装目录，把桌面看不到 / PackageManager 没返回的包也找出来。
 * 只负责扫，状态和授权流程在 {@link Root} 里。
 */
public final class RootScan {

    private static List<Detect.App> extras = new ArrayList<>();
    private static boolean tried = false;
    private static boolean granted = false;

    private RootScan() {
    }

    public static boolean granted() {
        return granted;
    }

    public static boolean tried() {
        return tried;
    }

    public static List<Detect.App> extras() {
        return extras;
    }

    /** 只有「已授权 + 设置开关打开」时才把 root 扫来的包并进识别池。 */
    public static boolean usable(Context c) {
        return granted && Prefs.rootEnabled(c);
    }

    /** 后台扫一遍：su 已授权时不会再弹框，很快返回。 */
    public static void scan(final Context c, final Runnable done) {
        tried = true;
        new Thread(new Runnable() {
            @Override
            public void run() {
                List<Detect.App> out = new ArrayList<>();
                try {
                    granted = sh("id").contains("uid=0");
                } catch (Throwable e) {
                    granted = false;
                }
                if (granted) {
                    try {
                        String ls = sh("ls /data/app");
                        for (String line : ls.split("\n")) {
                            String l = line.trim();
                            if (l.isEmpty()) continue;
                            int slash = l.indexOf('/');
                            String tail = slash >= 0 && slash + 1 < l.length()
                                    ? l.substring(slash + 1) : "";
                            if (tail.isEmpty()) continue;
                            int dash = tail.lastIndexOf('-');
                            String pkg = dash > 0 ? tail.substring(0, dash) : tail;
                            if (pkg.indexOf('.') <= 0) continue;
                            Detect.App a = new Detect.App();
                            a.pkg = pkg;
                            try {
                                android.content.pm.PackageInfo pi =
                                        c.getPackageManager().getPackageInfo(pkg, 0);
                                a.ver = pi.versionName == null ? "" : pi.versionName;
                                try {
                                    a.label = String.valueOf(c.getPackageManager()
                                            .getApplicationLabel(pi.applicationInfo));
                                } catch (Throwable ignored) {
                                }
                            } catch (Throwable ignored) {
                            }
                            out.add(a);
                        }
                    } catch (Throwable ignored) {
                    }
                }
                extras = out;
                Detect.invalidate();
                if (done != null) {
                    new android.os.Handler(android.os.Looper.getMainLooper()).post(done);
                }
            }
        }, "root-scan").start();
    }

    private static String sh(String cmd) throws Exception {
        final Process p = Runtime.getRuntime().exec(new String[]{"su", "-c", cmd});
        final boolean[] done = {false};
        Thread killer = new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Thread.sleep(2500);
                } catch (InterruptedException ignored) {
                }
                if (!done[0]) p.destroy();
            }
        });
        killer.setDaemon(true);
        killer.start();
        StringBuilder sb = new StringBuilder();
        BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream()));
        String line;
        while ((line = r.readLine()) != null) sb.append(line).append('\n');
        r.close();
        done[0] = true;
        return sb.toString();
    }
}
