package com.xunliu.downloader.log;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.Iterator;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 写入前的统一脱敏。规则越简单越不容易漏：
 *
 * · 手机号：11 位、1 开头 → 138****1234（保留前 3 后 4）
 * · 邮箱：@ 前只留首字符 → w***@gmail.com
 * · token / 密码 / cookie / secret / authorization：整段替换成 ***（不保留片段，宁可没信息也不泄露）
 * · GitHub 的 ghp_/gho_/ghu_/ghs_/ghr_/github_pat_、JWT、Bearer xxx：直接换成 ***
 * · 网址里的 query 不记（见 Logx.net），这里再兜一次 token=xxx / key=xxx / pwd=xxx
 */
public final class Redact {

    private static final Pattern PHONE = Pattern.compile("(?<!\\d)(1[3-9]\\d{9})(?!\\d)");
    private static final Pattern EMAIL = Pattern.compile("([A-Za-z0-9._%+-])[A-Za-z0-9._%+-]*@([A-Za-z0-9.-]+\\.[A-Za-z]{2,})");
    private static final Pattern GH_TOKEN = Pattern.compile("\\b(gh[pousr]_[A-Za-z0-9]{6,}|github_pat_[A-Za-z0-9_]{6,})\\b");
    private static final Pattern BEARER = Pattern.compile("(?i)\\b(bearer)\\s+[A-Za-z0-9._~+/=-]{6,}");
    private static final Pattern JWT = Pattern.compile("\\beyJ[A-Za-z0-9_-]{6,}\\.[A-Za-z0-9_-]{6,}\\.[A-Za-z0-9_-]{6,}\\b");
    private static final Pattern KV_SECRET = Pattern.compile(
            "(?i)(token|access_token|refresh_token|password|passwd|pwd|secret|cookie|authorization|apikey|api_key|key)=([^&\\s,;\"'}]+)");

    private static final String[] SECRET_KEYS = {
            "token", "access_token", "refresh_token", "password", "passwd", "pwd",
            "secret", "cookie", "authorization", "auth", "apikey", "api_key", "private_key"
    };

    private Redact() {
    }

    /** 文本脱敏（msg、异常消息、堆栈都走这里）。 */
    public static String text(String s) {
        if (s == null || s.isEmpty()) return "";
        String out = s;
        try {
            out = GH_TOKEN.matcher(out).replaceAll("***");
            out = JWT.matcher(out).replaceAll("***");
            out = BEARER.matcher(out).replaceAll("$1 ***");
            out = KV_SECRET.matcher(out).replaceAll("$1=***");
            out = EMAIL.matcher(out).replaceAll("$1***@$2");
            // 手机号保留前 3 后 4 打码：138****1234
            out = maskPhone(out);
        } catch (RuntimeException e) {
            android.util.Log.e("Redact", "文本脱敏失败，已隐藏原文", e);
            return "***";
        }
        return out;
    }

    /** 手机号保留前 3 后 4：138****1234。 */
    private static String maskPhone(String s) {
        Matcher m = PHONE.matcher(s);
        StringBuffer sb = new StringBuffer();
        while (m.find()) {
            String p = m.group(1);
            m.appendReplacement(sb, p.substring(0, 3) + "****" + p.substring(7));
        }
        m.appendTail(sb);
        return sb.toString();
    }

    /** 结构化字段：键名命中敏感词直接丢弃值，其余字符串过 text()。 */
    public static JSONObject json(JSONObject in) {
        if (in == null) return null;
        JSONObject out = new JSONObject();
        try {
            Iterator<String> it = in.keys();
            while (it.hasNext()) {
                String k = it.next();
                Object v = in.opt(k);
                if (isSecretKey(k)) {
                    // 不保留长度、不保留片段：直接标记已丢弃
                    out.put(k, "<redacted>");
                    continue;
                }
                out.put(k, value(v));
            }
        } catch (Exception e) {
            android.util.Log.e("Redact", "JSON 脱敏失败，返回空对象", e);
            return new JSONObject();
        }
        return out;
    }

    private static Object value(Object v) throws org.json.JSONException {
        if (v instanceof String) return text((String) v);
        if (v instanceof JSONObject) return json((JSONObject) v);
        if (v instanceof JSONArray) {
            JSONArray in = (JSONArray) v;
            JSONArray out = new JSONArray();
            for (int i = 0; i < in.length(); i++) {
                out.put(value(in.opt(i)));
            }
            return out;
        }
        return v;
    }

    private static boolean isSecretKey(String k) {
        if (k == null) return false;
        String low = k.toLowerCase(java.util.Locale.US);
        for (String s : SECRET_KEYS) {
            if (low.equals(s) || low.endsWith("_" + s) || low.startsWith(s + "_")) return true;
        }
        return false;
    }
}
