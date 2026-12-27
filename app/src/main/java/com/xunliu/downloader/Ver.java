package com.xunliu.downloader;

import java.util.Locale;

/** 版本号工具：把 "v1.4.2" / "1.4.2-beta" 这类 tag 归一成可比较的数字。 */
public final class Ver {

    private Ver() {
    }

    /** 抽出 tag 里的版本数字：v1.44.1 → "1.44.1"；没有数字就原样返回。 */
    public static String of(String tag) {
        if (tag == null) return "";
        String s = tag.trim();
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(\\d+(?:\\.\\d+){0,3})").matcher(s);
        if (m.find()) return m.group(1);
        return s.replaceFirst("^[vV]", "");
    }

    public static int code(String ver) {
        String s = of(ver);
        String[] p = s.split("\\.");
        try {
            int a = p.length > 0 ? Integer.parseInt(p[0].trim()) : 0;
            int b = p.length > 1 ? Integer.parseInt(p[1].trim()) : 0;
            int c = p.length > 2 ? Integer.parseInt(p[2].trim()) : 0;
            return a * 10000 + b * 100 + c;
        } catch (Exception e) {
            return 0;
        }
    }

    /** a 比 b 新 → 返回 >0；相等 0；更旧 <0。数字段逐段比，长度不同也能比（1.4 vs 1.4.1）。 */
    public static int cmp(String a, String b) {
        String[] x = of(a).split("\\.");
        String[] y = of(b).split("\\.");
        int n = Math.max(x.length, y.length);
        for (int i = 0; i < n; i++) {
            int xi = num(x, i);
            int yi = num(y, i);
            if (xi != yi) return xi - yi;
        }
        return 0;
    }

    private static int num(String[] arr, int i) {
        if (i >= arr.length) return 0;
        try {
            return Integer.parseInt(arr[i].replaceAll("[^0-9]", ""));
        } catch (Exception e) {
            return 0;
        }
    }

    public static String pretty(String tag) {
        String v = of(tag);
        return v.isEmpty() ? (tag == null ? "" : tag) : "v" + v;
    }

    public static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US);
    }
}
