package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本地「仓库 → 真实包名」索引。
 *
 * 思路和 penguin-store / F-Droid 客户端一样：手里有一份索引（哪个仓库对应哪个包名），
 * 拿它去 PackageManager 查本机装的版本，再和作者最新的 tag 比，就能确定地说
 * 「已安装 / 可更新 / 可下载」。区别是索引不靠 F-Droid 那种静态清单，而是**动态生成**：
 *
 *   ① 下载/安装过这个仓库的安装包 → 直接读 APK 清单里的 packageName（最硬）；
 *   ② 没下过 → 去仓库源码里读 `applicationId` / `namespace` / `AndroidManifest.xml` 的 package
 *      （raw.githubusercontent.com，不消耗 API 额度，1～3 个请求就够）；
 *   ③ 手动指定过的包名（优先级最高，不再被自动结果覆盖）。
 *
 * 一条仓库只要有索引，判定就完全按「包名 + 版本」来，不再猜名字；
 * 没有索引的（比如 iOS 工程、没写 applicationId 的）就老老实实显示「可下载」。
 */
public final class PkgIndex {

    private static final String PREF = "xunliu_pkg_index";
    private static final String KEY = "map";

    private static final int CACHE_MAX = 800;                                 // 超过就不再加（内存兜底）
    private static final Map<String, String> CACHE = new HashMap<>();       // full → pkg
    private static final Map<String, String> SRC = new HashMap<>();         // full → 来源
    private static boolean loaded = false;

    private static final java.util.Set<String> FLIGHT = java.util.Collections.synchronizedSet(
            new java.util.HashSet<String>());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(2);
    private static final android.os.Handler MAIN =
            new android.os.Handler(android.os.Looper.getMainLooper());
    /** 一轮里最多自动补建多少个索引，避免刚进页面就发几十个请求。 */
    private static int budget = 24;

    private PkgIndex() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    private static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        try {
            String raw = sp(c).getString(KEY, "");
            if (TextUtils.isEmpty(raw)) return;
            JSONObject o = new JSONObject(raw);
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                JSONObject v = o.optJSONObject(k);
                if (v == null) continue;
                String pkg = v.optString("pkg");
                if (TextUtils.isEmpty(pkg)) continue;
                if (CACHE.size() < CACHE_MAX) CACHE.put(k.toLowerCase(Locale.US), pkg);
                SRC.put(k.toLowerCase(Locale.US), v.optString("src"));
            }
        } catch (Throwable ignored) {
        }
    }

    private static synchronized void save(Context c) {
        try {
            JSONObject o = new JSONObject();
            long now = System.currentTimeMillis();
            for (Map.Entry<String, String> e : CACHE.entrySet()) {
                JSONObject v = new JSONObject();
                v.put("pkg", e.getValue());
                v.put("src", SRC.containsKey(e.getKey()) ? SRC.get(e.getKey()) : "");
                v.put("at", now);
                o.put(e.getKey(), v);
            }
            sp(c).edit().putString(KEY, o.toString()).apply();
        } catch (Throwable ignored) {
        }
    }

    public static String pkg(Context c, String full) {
        if (TextUtils.isEmpty(full)) return "";
        load(c);
        String v = CACHE.get(full.toLowerCase(Locale.US));
        return v == null ? "" : v;
    }

    public static String src(Context c, String full) {
        if (TextUtils.isEmpty(full)) return "";
        load(c);
        String v = SRC.get(full.toLowerCase(Locale.US));
        return v == null ? "" : v;
    }

    public static boolean has(Context c, String full) {
        return !TextUtils.isEmpty(pkg(c, full));
    }

    /** 记一条索引。manual=true 表示人工指定，优先级最高，自动结果不会再覆盖。 */
    public static void set(Context c, String full, String pkg, String src) {
        if (c == null || TextUtils.isEmpty(full) || TextUtils.isEmpty(pkg)) return;
        load(c);
        String k = full.toLowerCase(Locale.US);
        String old = SRC.get(k);
        if ("manual".equals(old) && !"manual".equals(src)) return;
        if (CACHE.size() < CACHE_MAX) CACHE.put(k, pkg);
        SRC.put(k, src == null ? "" : src);
        save(c);
    }

    public static void remove(Context c, String full) {
        if (c == null || TextUtils.isEmpty(full)) return;
        load(c);
        String k = full.toLowerCase(Locale.US);
        CACHE.remove(k);
        SRC.remove(k);
        save(c);
    }

    public static void clearAll(Context c) {
        load(c);
        CACHE.clear();
        SRC.clear();
        save(c);
    }

    public static int size(Context c) {
        load(c);
        return CACHE.size();
    }

    // ------------------------------------------------------------------ 自动补建

    /** 是否像安卓工程：有 APK 资质的仓库才值得去读 build.gradle。 */
    static boolean looksAndroid(Repo r) {
        if (r == null) return false;
        String s = (r.name + " " + r.desc).toLowerCase(Locale.US);
        return s.contains("android") || s.contains("apk") || s.contains("安卓")
                || s.contains("xposed") || s.contains("magisk") || s.contains("zygisk")
                || s.contains("shizuku") || s.contains("module") || s.contains("root")
                || s.contains("kotlin") || s.contains("java");
    }

    /** 单个仓库：没有索引就后台读一次仓库里的 applicationId。 */
    public static void build(final Context c, final Repo r, final Runnable done) {
        if (c == null || r == null || TextUtils.isEmpty(r.fullName)) {
            if (done != null) done.run();
            return;
        }
        final Context app = c.getApplicationContext();
        load(app);
        if (has(app, r.fullName) || !looksAndroid(r)) {
            if (done != null) done.run();
            return;
        }
        final String full = r.fullName;
        if (!FLIGHT.add(full)) {
            if (done != null) done.run();
            return;
        }
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String pkg = probe(app, full);
                    if (!TextUtils.isEmpty(pkg)) set(app, full, pkg, "repo");
                } catch (Throwable ignored) {
                } finally {
                    FLIGHT.remove(full);
                }
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (done != null) done.run();
                    }
                });
            }
        });
    }

    /** 批量：进关注页/商店页时把还没索引的补起来（有预算上限）。 */
    public static void buildAll(final Context c, final List<Repo> repos, final Runnable done) {
        if (c == null || repos == null || repos.isEmpty()) {
            if (done != null) done.run();
            return;
        }
        final Context app = c.getApplicationContext();
        final List<Repo> todo = new ArrayList<>();
        for (Repo r : repos) {
            if (r == null || TextUtils.isEmpty(r.fullName)) continue;
            if (has(app, r.fullName)) continue;
            if (!looksAndroid(r)) continue;
            todo.add(r);
        }
        if (todo.isEmpty() || budget <= 0) {
            if (done != null) done.run();
            return;
        }
        budget -= Math.min(todo.size(), budget);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                int n = 0;
                for (Repo r : todo) {
                    if (n >= 8) break;   // 一次最多补 8 个，别一口气发几十个请求
                    if (has(app, r.fullName)) continue;
                    n++;
                    try {
                        String pkg = probe(app, r.fullName);
                        if (!TextUtils.isEmpty(pkg)) set(app, r.fullName, pkg, "repo");
                    } catch (Throwable ignored) {
                    }
                }
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (done != null) done.run();
                    }
                });
            }
        });
    }

    // ------------------------------------------------------------------ 读源码里的包名

    private static final String[] PATHS = {
            "app/build.gradle", "app/build.gradle.kts", "build.gradle", "build.gradle.kts",
            "app/src/main/AndroidManifest.xml", "AndroidManifest.xml", "src/main/AndroidManifest.xml"
    };
    private static final String[] BRANCHES = {"main", "master"};

    private static final Pattern APP_ID = Pattern.compile(
            "\\bapplicationId\\b\\s*[=:(\\s]\\s*[\"']([A-Za-z][A-Za-z0-9_.]{3,})[\"']");
    private static final Pattern NAMESPACE = Pattern.compile(
            "\\bnamespace\\b\\s*[=:(\\s]\\s*[\"']([A-Za-z][A-Za-z0-9_.]{3,})[\"']");
    private static final Pattern MANIFEST_PKG = Pattern.compile(
            "<manifest[^>]*\\bpackage\\s*=\\s*\"([A-Za-z][A-Za-z0-9_.]{3,})\"");

    private static String probe(Context c, String full) {
        for (String path : PATHS) {
            for (String br : BRANCHES) {
                String body = fetch("https://raw.githubusercontent.com/" + full + "/" + br + "/" + path);
                if (TextUtils.isEmpty(body)) continue;
                String pkg = parse(body);
                if (!TextUtils.isEmpty(pkg)) return pkg;
                // 这个文件拿到了但里面没有包名声明（比如根 build.gradle）→ 换下一个文件
                break;
            }
        }
        return "";
    }

    static String parse(String text) {
        if (TextUtils.isEmpty(text)) return "";
        for (Pattern p : new Pattern[]{APP_ID, NAMESPACE, MANIFEST_PKG}) {
            Matcher m = p.matcher(text);
            while (m.find()) {
                String v = m.group(1);
                if (ok(v)) return v;
            }
        }
        return "";
    }

    private static boolean ok(String pkg) {
        if (TextUtils.isEmpty(pkg)) return false;
        if (pkg.contains("$") || pkg.contains("${")) return false;   // 占位符
        if (pkg.equals("com.android.application") || pkg.equals("com.android.library")
                || pkg.equals("com.android.tools.build")) return false;
        return pkg.indexOf('.') > 0 && pkg.length() >= 6;
    }

    private static String fetch(String url) {
        HttpURLConnection c = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(8000);
            c.setReadTimeout(8000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "XunLiu");
            if (c.getResponseCode() / 100 != 2) return null;
            InputStream in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n, total = 0;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                total += n;
                if (total > 512 * 1024) break;   // build.gradle 不会有这么大，防呆
            }
            in.close();
            return new String(bo.toByteArray(), "UTF-8");
        } catch (Throwable e) {
            return null;
        } finally {
            if (c != null) try {
                c.disconnect();
            } catch (Throwable ignored) {
            }
        }
    }
}
