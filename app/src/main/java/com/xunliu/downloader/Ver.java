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

    /**
     * 展示用版本名。三种情况分开处理（2.16.11）：
     *  · 正常 semver（v1.4.2 / 1.4.2-beta）→ "v" + 数字段，去掉重复的 v（vv3.3.2 → v3.3.2）；
     *  · 非 semver tag（beta / nightly / latest）→ 原样展示，不再硬加 v 变成「vbeta」；
     *  · 纯数字 tag（1000004 这种构建号）→ 不当版本名，写成「构建 1000004」。
     */
    public static String pretty(String tag) {
        if (tag == null) return "";
        String raw = tag.trim();
        if (raw.isEmpty()) return "";
        String bare = raw.replaceFirst("^[vV]+", "").trim();   // vv3.3.2 → 3.3.2，只留一层 v
        if (bare.isEmpty()) return "";
        // 纯数字：大概率是 versionCode / 构建号，不要伪装成 1.0.1 这种版本名
        if (bare.matches("\\d{4,}")) return "构建 " + bare;
        // 数字开头（可带 -beta / +build 后缀）：统一补一个 v
        if (bare.matches("\\d+(\\.\\d+)*([-+].*)?")) return "v" + bare;
        // beta / nightly / latest 这种：原样，绝不拼成「vbeta」
        return bare;
    }

    /**
     * 拼「vX」用的裸数字：v3.3.2 → 3.3.2，vv3.3.2 → 3.3.2（不会拼出 vv）；
     * 非 semver（beta / nightly）原样返回去掉前置 v 的文本。
     */
    public static String strip(String tag) {
        if (tag == null) return "";
        String raw = tag.trim();
        if (raw.isEmpty()) return "";
        String v = of(raw);
        if (v.isEmpty()) return raw.replaceFirst("^[vV]+", "");
        if (v.matches("\\d{4,}")) return v;
        return v;
    }

    /**
     * 展示用：`v3.3.2` / `构建 1000004` / 非 semver 原样（beta 不会变成 vbeta）。
     * 空值或只有 v 时返回 fallback（默认「?」），绝不会拼出「v」孤零零一个字。
     */
    public static String show(String ver, String fallback) {
        String p = pretty(ver);
        return p.isEmpty() ? (fallback == null ? "?" : fallback) : p;
    }

    /** 是否像 semver（至少两段数字）：用来决定「可更新」胶囊要不要展示具体版本。 */
    public static boolean isSemver(String tag) {
        String v = of(tag);
        return v.matches("\\d+(\\.\\d+)+");
    }

    public static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US);
    }
}
