package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 英文更新说明自动翻中文：先给原文，再异步替换成中文，翻过的会缓存，第二次秒开。
 * 线路顺序：translate.googleapis.com（gtx，质量最好）→ mymemory（免费备用）。
 */
public final class Tr {

    public interface Cb {
        /** translated=true 表示这一批已经是中文译文。 */
        void onLines(List<String> lines, boolean translated);
    }

    private static final String FILE = "xunliu_tr";
    private static final ConcurrentHashMap<String, String> MEM = new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);

    private Tr() {
    }

    /** 是否已经是中文（含 ≥2 个汉字就当地道中文，避免把「iOS 支持」这种误判）。 */
    public static boolean isChinese(String s) {
        if (s == null) return true;
        int cjk = 0;
        for (int i = 0; i < s.length() && cjk < 2; i++) {
            char c = s.charAt(i);
            if (c >= 0x4E00 && c <= 0x9FFF) cjk++;
        }
        return cjk >= 2;
    }

    /** 一批行里非中文的比例够高才翻（避免中英混排被整段改掉）。 */
    public static boolean needTranslate(List<String> lines) {
        if (lines == null || lines.isEmpty()) return false;
        int en = 0;
        for (String l : lines) {
            if (!isChinese(l)) en++;
        }
        return en * 2 >= lines.size();
    }

    /**
     * 翻一批行。会回调两次：先原文（translated=false，可立即上屏），
     * 拿到译文再回调一次（translated=true）。
     */
    public static void lines(final Context c, final List<String> lines, final Cb cb) {
        if (lines == null || lines.isEmpty() || cb == null) return;
        if (!needTranslate(lines)) return;
        final Context app = c.getApplicationContext();

        // 命中缓存就直接给译文
        List<String> cached = new ArrayList<>();
        boolean allCached = true;
        for (String l : lines) {
            String t = get(app, l);
            if (t == null) allCached = false;
            cached.add(t == null ? l : t);
        }
        if (allCached) {
            cb.onLines(cached, true);
            return;
        }

        cb.onLines(lines, false);   // 先让用户看到原文
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                List<String> out = new ArrayList<>();
                boolean any = false;
                for (String l : lines) {
                    String t = get(app, l);
                    if (t == null) {
                        t = fetch(l);
                        if (t != null && !t.trim().isEmpty()) put(app, l, t);
                    }
                    if (t != null) any = true;
                    out.add(t == null ? l : t);
                }
                if (!any) return;
                final List<String> res = Collections.unmodifiableList(out);
                new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onLines(res, true);
                    }
                });
            }
        });
    }

    /** 单句翻译（失败返回 null）。国内网络优先 mymemory，gtx 当备胎。 */
    public static String fetch(String text) {
        String t = viaMyMemory(text);
        if (t != null && !t.trim().isEmpty()) return t;
        t = viaGoogle(text);
        if (t != null && !t.trim().isEmpty()) return t;
        return null;
    }

    private static String viaGoogle(String text) {
        try {
            String q = URLEncoder.encode(text.length() > 1500 ? text.substring(0, 1500) : text, "UTF-8");
            String url = "https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=zh-CN&dt=t&q=" + q;
            String body = httpGet(url);
            if (body == null) return null;
            JSONArray arr = new JSONArray(body);
            JSONArray seg = arr.optJSONArray(0);
            if (seg == null) return null;
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < seg.length(); i++) {
                JSONArray one = seg.optJSONArray(i);
                if (one != null && one.length() > 0) sb.append(one.optString(0));
            }
            return sb.length() == 0 ? null : sb.toString();
        } catch (Exception e) {
            return null;
        }
    }

    /** mymemory 单次上限约 500 字符，长句按句子切开翻再拼回去。 */
    private static String viaMyMemory(String text) {
        StringBuilder all = new StringBuilder();
        for (String piece : split(text, 450)) {
            String t = myMemoryOne(piece);
            if (t == null) {
                if (all.length() == 0) return null;
                t = piece;
            }
            all.append(t);
        }
        return all.length() == 0 ? null : all.toString();
    }

    private static String myMemoryOne(String text) {
        try {
            String q = URLEncoder.encode(text, "UTF-8");
            String body = httpGet("https://api.mymemory.translated.net/get?q=" + q + "&langpair=en|zh-CN");
            if (body == null) return null;
            JSONObject o = new JSONObject(body);
            JSONObject rd = o.optJSONObject("responseData");
            if (rd == null) return null;
            String t = rd.optString("translatedText");
            if (t == null || t.trim().isEmpty()) return null;
            String low = t.toLowerCase();
            if (low.startsWith("query length limit") || low.contains("invalid") || low.contains("no query")) {
                return null;
            }
            // 没翻动（原样返回）也算失败，避免把英文当译文缓存
            if (t.trim().equalsIgnoreCase(text.trim())) return null;
            return t;
        } catch (Exception e) {
            return null;
        }
    }

    /** 按句号/分号/空格切到 limit 以内，尽量不切断句子。 */
    private static List<String> split(String text, int limit) {
        List<String> out = new ArrayList<>();
        if (text == null) return out;
        String rest = text.trim();
        while (rest.length() > limit) {
            int cut = -1;
            for (int i = limit; i > limit / 2; i--) {
                char c = rest.charAt(i);
                if (c == '.' || c == ';' || c == '!' || c == '?' || c == '\n') {
                    cut = i + 1;
                    break;
                }
            }
            if (cut < 0) {
                for (int i = limit; i > limit / 2; i--) {
                    if (rest.charAt(i) == ' ') {
                        cut = i + 1;
                        break;
                    }
                }
            }
            if (cut < 0) cut = limit;
            out.add(rest.substring(0, cut));
            rest = rest.substring(cut).trim();
        }
        if (!rest.isEmpty()) out.add(rest);
        return out;
    }

    private static String httpGet(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) XunLiu/1.17");
            c.setRequestProperty("Accept", "application/json,text/plain,*/*");
            int code = c.getResponseCode();
            if (code >= 400) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Exception e) {
            return null;
        } finally {
            if (c != null) c.disconnect();
        }
    }

    // ------------------------------------------------------------ 缓存

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    private static String key(String text) {
        return "t" + Integer.toHexString(text.hashCode()) + "_" + text.length();
    }

    private static String get(Context c, String text) {
        String mem = MEM.get(text);
        if (mem != null) return mem;
        try {
            String v = sp(c).getString(key(text), null);
            if (v != null && !v.trim().isEmpty()) {
                MEM.put(text, v);
                return v;
            }
        } catch (Exception ignored) {
        }
        return null;
    }

    private static void put(Context c, String text, String zh) {
        MEM.put(text, zh);
        try {
            SharedPreferences.Editor e = sp(c).edit();
            if (sp(c).getAll().size() > 400) e.clear();   // 别让缓存无限长大
            e.putString(key(text), zh).apply();
        } catch (Exception ignored) {
        }
    }
}
