package com.xunliu.downloader;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;

/** 发布时间：GitHub 给的是 ISO8601（UTC），这里换成手机的本地「MM-dd HH:mm」。 */
public final class Pub {

    private Pub() {
    }

    public static String time(String iso) {
        if (iso == null || iso.trim().isEmpty()) return now();
        String s = iso.trim();
        String[] patterns = {"yyyy-MM-dd'T'HH:mm:ss'Z'", "yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",
                "yyyy-MM-dd'T'HH:mm:ssXXX"};
        for (String p : patterns) {
            try {
                SimpleDateFormat in = new SimpleDateFormat(p, Locale.US);
                if (p.endsWith("'Z'")) in.setTimeZone(TimeZone.getTimeZone("UTC"));
                Date d = in.parse(s);
                if (d != null) {
                    return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(d);
                }
            } catch (Exception ignored) {
            }
        }
        return s.length() >= 16 ? s.substring(5, 16).replace('T', ' ') : s;
    }

    public static String now() {
        return new SimpleDateFormat("MM-dd HH:mm", Locale.US).format(new Date());
    }

    /** 只到天，用在版本列表这种地方。 */
    public static String day(String iso) {
        if (iso == null) return "";
        String t = iso.trim();
        return t.length() >= 10 ? t.substring(0, 10) : t;
    }
}
