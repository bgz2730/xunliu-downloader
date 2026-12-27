package com.xunliu.downloader;

import java.net.URL;
import java.util.Locale;

/** 体积、速度、域名格式化。 */
public final class Fmt {

    private Fmt() {
    }

    public static String size(long b) {
        if (b < 0) b = 0;
        if (b < 1024) return b + " B";
        double kb = b / 1024.0;
        if (kb < 1024) return String.format(Locale.US, "%.1f KB", kb);
        double mb = kb / 1024.0;
        if (mb < 1024) return String.format(Locale.US, "%.1f MB", mb);
        return String.format(Locale.US, "%.2f GB", mb / 1024.0);
    }

    public static String speed(long bps) {
        if (bps <= 0) return "";
        return size(bps) + "/s";
    }

    /**
     * 自动检查间隔的人话（2.16.11）：59 秒不会再显示成「每 0 分钟」。
     * ms ≤ 0 或「关闭」→「仅手动」；不足 1 分钟 →「每 N 秒」；其余按分钟并向上取整。
     */
    public static String everyGap(long ms) {
        long s = (Math.max(0, ms) + 999) / 1000L;   // 向上取整：800ms 说「每 1 秒」，不会掉成「每 0 秒」
        if (s <= 0) return "仅手动";
        if (s < 60) return "每 " + s + " 秒自动检查";
        long m = (s + 59) / 60;      // 向上取整：61 秒说「每 2 分钟」，不说「每 1 分钟」
        if (m < 60) return "每 " + m + " 分钟自动检查";
        long h = (m + 59) / 60;
        if (h < 24) return "每 " + h + " 小时自动检查";
        return "每 " + (h / 24) + " 天自动检查";
    }

    /** 数字用「千 / 万 / 亿」展示：1234 -> 1.2千，25400 -> 2.5万。 */
    public static String count(long n) {
        if (n < 0) n = 0;
        if (n < 1000) return String.valueOf(n);
        if (n < 10000) return trim(n / 1000.0) + "千";
        if (n < 100000000L) return trim(n / 10000.0) + "万";
        return trim(n / 100000000.0) + "亿";
    }

    private static String trim(double v) {
        String t = String.format(Locale.US, "%.1f", v);
        if (t.endsWith(".0")) t = t.substring(0, t.length() - 2);
        return t;
    }

    public static String host(String url) {
        try {
            URL u = new URL(url);
            String h = u.getHost();
            if (h == null) return "直链";
            if (h.startsWith("www.")) h = h.substring(4);
            return h;
        } catch (Exception e) {
            return "直链";
        }
    }
}
