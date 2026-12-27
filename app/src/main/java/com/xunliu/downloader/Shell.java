package com.xunliu.downloader;

import java.io.BufferedReader;
import java.io.InputStreamReader;

/**
 * 普通权限的 shell 工具（不碰 root、不调用 su）。
 *
 * 2.19.6 起本软件不再申请 root：原来由 su 执行的读取全部改成普通权限能读的部分，
 * 读不到就当空值，不再弹授权框、也不再做 root 增强检测。
 * 调用方必须在后台线程。
 */
public final class Shell {

    private Shell() {
    }

    /** 用 /system/bin/sh 执行一条命令，超时 8 秒自动结束；失败返回空字符串。 */
    public static String plain(String cmd) {
        if (cmd == null || cmd.trim().isEmpty()) return "";
        Process p = null;
        try {
            p = Runtime.getRuntime().exec(new String[]{"/system/bin/sh", "-c", cmd});
            final Process proc = p;
            Thread killer = new Thread(new Runnable() {
                @Override
                public void run() {
                    try {
                        Thread.sleep(8000);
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
                if (++guard > 4000) break;   // 防止 getprop 这类输出刷爆内存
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
}
