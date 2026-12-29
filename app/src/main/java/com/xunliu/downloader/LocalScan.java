package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONObject;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * 本机已装的应用 → GitHub 仓库（不需要先在软件里关注过）。
 *
 * <p>原理照 GitApps v1.6.3（作者 lhjyxy99，GPL-3.0）的 recognition_db / recognition_logic，
 * 全部在本机算，不往外发清单：
 * <ol>
 *   <li>用系统 PackageManager 列出所有第三方应用（含侧载、别处下的 APK）；</li>
 *   <li>包名去离线识别库（assets/recognition_db.txt，8952 条）查仓库，一个包名可能对应多个；</li>
 *   <li>库里没有就看包名本身是不是 io.github.owner.repo / com.github.owner.repo；</li>
 *   <li>再按「包名尾段=仓库名 / 作者段 / 应用名」做本地加权，最后判定成三档：
 *       <b>auto</b>（能确定是哪个仓库）→ 比版本，进「可更新 / 已是最新」；
 *       <b>pending</b>（线索不够或有多个候选）→ 进「待确认」，点一下选定就永久记住；
 *       <b>none</b>（识别库完全没有）→ 进「未识别」。</li>
 * </ol>
 */
public final class LocalScan {

    public static final class App {
        public String pkg = "";
        public String label = "";
        public String ver = "";
        /** 判定出来的仓库 owner/repo（pending 时是最佳候选，none 时为空）。 */
        public String full = "";
        /** auto / pending / none。 */
        public String tier = "none";
        /** 一句话理由（给待确认行显示「为什么推荐这个」）。 */
        public String why = "";
        /** 全部候选（待确认时列给用户挑）。 */
        public List<Recognition.Hit> hits = new ArrayList<>();
    }

    /** 用户确认过的「包名 → 仓库」，写本机：确认一次，以后直接算 auto。 */
    private static final String PREF = "xunliu_pkg_bind";
    private static final String KEY = "map";
    private static final Map<String, String> BIND = new HashMap<>();
    private static boolean bindLoaded = false;

    private static synchronized void loadBind(Context c) {
        if (bindLoaded) return;
        bindLoaded = true;
        try {
            String raw = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString(KEY, "");
            if (TextUtils.isEmpty(raw)) return;
            JSONObject o = new JSONObject(raw);
            Iterator<String> it = o.keys();
            while (it.hasNext()) {
                String k = it.next();
                String v = o.optString(k, "");
                if (!TextUtils.isEmpty(k) && !TextUtils.isEmpty(v)) {
                    BIND.put(k.toLowerCase(Locale.US), v);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /** 这个包名被用户确认成哪个仓库（没确认过返回空）。 */
    public static String boundTo(Context c, String pkg) {
        if (TextUtils.isEmpty(pkg)) return "";
        loadBind(c);
        String v = BIND.get(pkg.toLowerCase(Locale.US));
        return v == null ? "" : v;
    }

    /** 记住「这个包就是那个仓库」：写本机 + 清扫描缓存，下一轮直接判成已识别。 */
    public static synchronized void bind(Context c, String pkg, String full) {
        if (TextUtils.isEmpty(pkg) || TextUtils.isEmpty(full)) return;
        loadBind(c);
        BIND.put(pkg.toLowerCase(Locale.US), full);
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, String> e : BIND.entrySet()) o.put(e.getKey(), e.getValue());
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).commit();
        } catch (Throwable ignored) {
        }
        invalidate();
    }

    /** 取消一条确认（「都不是」时把它从待确认里剔除，落进未识别）。 */
    public static synchronized void forget(Context c, String pkg) {
        if (TextUtils.isEmpty(pkg)) return;
        loadBind(c);
        if (BIND.remove(pkg.toLowerCase(Locale.US)) == null) return;
        try {
            JSONObject o = new JSONObject();
            for (Map.Entry<String, String> e : BIND.entrySet()) o.put(e.getKey(), e.getValue());
            c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().putString(KEY, o.toString()).commit();
        } catch (Throwable ignored) {
        }
        invalidate();
    }

    /** 扫描结果缓存 30 秒：关注页每 15 秒轮询一次，不必每次都重新枚举全机应用。 */
    private static List<App> cache;
    private static long cacheAt = 0;
    private static final long TTL = 30_000L;

    private LocalScan() {
    }

    public static void invalidate() {
        cache = null;
        cacheAt = 0;
    }

    public static List<App> scan(Context c) {
        long now = System.currentTimeMillis();
        if (cache != null && now - cacheAt < TTL) return cache;
        List<App> out = new ArrayList<>();
        String self = c.getPackageName();
        loadBind(c);
        try {
            List<Detect.App> apps = Detect.apps(c);
            if (apps != null) {
                Set<String> seen = new HashSet<>();
                for (Detect.App a : apps) {
                    if (a == null || a.system) continue;                 // 系统应用没有「更新」这回事
                    if (TextUtils.isEmpty(a.pkg) || a.pkg.equals(self)) continue;
                    if (!seen.add(a.pkg)) continue;
                    App it = new App();
                    it.pkg = a.pkg;
                    it.label = a.label;
                    it.ver = a.ver;
                    String bound = BIND.get(a.pkg.toLowerCase(Locale.US));
                    if (!TextUtils.isEmpty(bound)) {
                        // 用户确认过的直接算已识别，不再走猜测
                        it.full = bound;
                        it.tier = "auto";
                        it.why = "你确认过这个包对应的仓库";
                    } else {
                        Recognition.Verdict v = Recognition.judge(c, a.pkg, a.label);
                        it.tier = v.tier;
                        it.full = v.full;
                        it.why = v.why;
                        it.hits = v.hits;
                    }
                    // 闭源 / 厂商应用不进应用库（2.27.0）：它们本来就不会有 GitHub 仓库，
                    // 以前全堆在「未识别 139」里，把真能更新的开源 App 埋掉了。
                    boolean openHit = "auto".equals(it.tier) && !TextUtils.isEmpty(it.full);
                    if (HiddenApps.hidden(c, a.pkg, openHit)) continue;
                    out.add(it);
                }
            }
        } catch (Throwable ignored) {
            // 枚举失败就按「没有本机应用」处理，页面照样显示关注列表
        }
        cache = out;
        cacheAt = now;
        return out;
    }
}
