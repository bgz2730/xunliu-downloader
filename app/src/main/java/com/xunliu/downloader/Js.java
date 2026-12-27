package com.xunliu.downloader;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * org.json 的小补丁：Android 自带的 org.json 在字段是 JSON null 时，
 * {@code optString("bio")} 会返回字面量 {@code "null"}（不是空串），
 * 于是界面上就出现「昵称：null」「简介：null」「描述 null」这种破相。
 *
 * <p>这里统一走一层：null / "null" / "undefined" / 空白 → 空串。
 * 只做字符串清洗，不改任何解析逻辑。
 */
public final class Js {

    private Js() {
    }

    /** 取字符串：JSON null、"null"、"undefined"、纯空白 一律返回 ""。 */
    public static String str(JSONObject o, String key) {
        if (o == null || key == null) return "";
        Object v = o.opt(key);
        return clean(v);
    }

    public static String str(JSONObject o, String key, String fallback) {
        String s = str(o, key);
        return s.isEmpty() ? (fallback == null ? "" : fallback) : s;
    }

    /** 数组里第 i 个元素当字符串取（同样清洗）。 */
    public static String str(JSONArray a, int i) {
        if (a == null || i < 0 || i >= a.length()) return "";
        return clean(a.opt(i));
    }

    public static String clean(Object v) {
        if (v == null) return "";
        if (v == JSONObject.NULL) return "";
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return "";
        String low = s.toLowerCase(java.util.Locale.US);
        if (low.equals("null") || low.equals("undefined")) return "";
        return s;
    }

    /** 界面上给一句人话：空值 → fallback（默认「无描述」）。 */
    public static String or(String s, String fallback) {
        String t = clean(s);
        return t.isEmpty() ? fallback : t;
    }
}
