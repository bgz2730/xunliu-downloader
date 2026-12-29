package com.xunliu.downloader;

import android.content.Context;
import android.text.TextUtils;

import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 应用库里的「闭源 / 厂商应用」屏蔽名单（2.27.0，照 GitApps v1.6.3 的 hidden_apps.dart）。
 *
 * <p>为什么要有：本机装着一两百个 App，其中绝大多数是商店、社交、视频、厂商预装——
 * 它们永远不会有 GitHub 仓库，却全被扫进「未识别 139」里，真正的开源 App 反被埋掉。
 * 这份名单就是把这些噪音挡在识别之前。
 *
 * <p>判定顺序跟参考实现一致：
 * <ol>
 *   <li>识别库精确命中开源仓库（tier=auto 或用户确认过）→ <b>一律放行</b>，压过屏蔽；</li>
 *   <li>闭源精确名单命中 → 隐藏，不再进「未识别」；</li>
 *   <li>厂商前缀规则命中（例外表放行）→ 隐藏；</li>
 *   <li>其余照旧。</li>
 * </ol>
 * 名单条目：{@code assets/hidden_pkgs.txt}，段落 [pkgs] / [prefix] / [except]，
 * 全部小写包名，查表 O(1)。只影响「应用库 / 关注页」的扫描结果，不卸载、不影响搜索与已下载文件。
 */
final class HiddenApps {

    private static final Set<String> EXACT = new HashSet<>();
    /** 前缀规则按「前两段」分桶，判定时只看同桶，命中率一样但比较次数少一个量级。 */
    private static final java.util.Map<String, List<String>> PREFIX = new java.util.HashMap<>();
    private static final Set<String> EXCEPT = new HashSet<>();
    private static boolean loaded = false;
    private static boolean loadedOk = false;

    private HiddenApps() {
    }

    private static synchronized void load(Context c) {
        if (loaded) return;
        loaded = true;
        if (c == null) return;
        BufferedReader br = null;
        try {
            br = new BufferedReader(new InputStreamReader(
                    c.getApplicationContext().getAssets().open("hidden_pkgs.txt"), "UTF-8"));
            String line;
            int section = 0;   // 1=pkgs 2=prefix 3=except
            while ((line = br.readLine()) != null) {
                line = line.trim();
                if (line.isEmpty() || line.startsWith("#")) continue;
                if ("[pkgs]".equals(line)) { section = 1; continue; }
                if ("[prefix]".equals(line)) { section = 2; continue; }
                if ("[except]".equals(line)) { section = 3; continue; }
                String p = line.toLowerCase(Locale.US);
                if (section == 1) {
                    EXACT.add(p);
                } else if (section == 2) {
                    String key = bucketKey(p);
                    List<String> l = PREFIX.get(key);
                    if (l == null) {
                        l = new ArrayList<>();
                        PREFIX.put(key, l);
                    }
                    l.add(p);
                } else if (section == 3) {
                    EXCEPT.add(p);
                }
            }
            loadedOk = true;
        } catch (Throwable ignored) {
        } finally {
            try {
                if (br != null) br.close();
            } catch (Throwable ignored) {
            }
        }
    }

    private static String bucketKey(String pkg) {
        int a = pkg.indexOf('.');
        if (a < 0) return pkg;
        int b = pkg.indexOf('.', a + 1);
        return b < 0 ? pkg : pkg.substring(0, b);
    }

    /**
     * 这个包名该不该从应用库里藏掉。
     *
     * @param openHit true 表示识别库已经精确对上了某个 GitHub 仓库（或用户确认过），此时永不隐藏。
     */
    static boolean hidden(Context c, String pkg, boolean openHit) {
        if (TextUtils.isEmpty(pkg)) return false;
        load(c);
        if (!loadedOk) return false;
        String p = pkg.toLowerCase(Locale.US);
        if (openHit) return false;
        if (EXACT.contains(p)) return true;
        if (EXCEPT.contains(p)) return false;
        List<String> rules = PREFIX.get(bucketKey(p));
        if (rules == null) return false;
        for (int i = 0; i < rules.size(); i++) {
            String r = rules.get(i);
            if (p.startsWith(r)) {
                // 例外表里可能有整族（如 com.google.android.gms 前缀族）——精确已判过，这里只判前缀
                for (String ex : EXCEPT) {
                    if (p.startsWith(ex)) return false;
                }
                return true;
            }
        }
        return false;
    }

    static int size(Context c) {
        load(c);
        return EXACT.size();
    }
}
