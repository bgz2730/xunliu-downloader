package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;

/**
 * 资源浏览次数（本机统计）。
 *
 * 为什么是本机：GitHub 的仓库浏览量只有仓库 owner 用 traffic 接口才看得到，
 * 别人的仓库拿不到真实浏览量，编一个数字出来就是假数据。这里只记「这台手机上被点开过几次」，
 * 含义清楚、随时可清零，搜索结果里还能拿它做「你常看的排前面」的排序依据。
 *
 * 存储：prefs xunliu_views，key = owner/repo，value = 次数；超过 800 条按次数留前 400。
 */
final class Views {

    private static final String PREFS = "xunliu_views";
    private static final int MAX = 800;

    private Views() {
    }

    private static SharedPreferences sp(Context c) {
        try {
            return c.getSharedPreferences(PREFS, Context.MODE_PRIVATE);
        } catch (Throwable t) {
            return null;
        }
    }

    /** 点开一个资源：+1。 */
    static void hit(Context c, String full) {
        if (c == null || full == null || full.isEmpty()) return;
        SharedPreferences p = sp(c);
        if (p == null) return;
        try {
            int n = p.getInt(full, 0) + 1;
            SharedPreferences.Editor e = p.edit().putInt(full, n);
            if (p.getAll().size() > MAX) e = prune(p, e);
            e.apply();
        } catch (Throwable ignored) {
        }
    }

    /** 只保留点开次数最多的 400 条，避免 prefs 无限长。 */
    private static SharedPreferences.Editor prune(SharedPreferences p, SharedPreferences.Editor e) {
        try {
            List<Map.Entry<String, ?>> all = new ArrayList<>(p.getAll().entrySet());
            Collections.sort(all, new Comparator<Map.Entry<String, ?>>() {
                @Override
                public int compare(Map.Entry<String, ?> a, Map.Entry<String, ?> b) {
                    int va = a.getValue() instanceof Integer ? (Integer) a.getValue() : 0;
                    int vb = b.getValue() instanceof Integer ? (Integer) b.getValue() : 0;
                    return vb - va;
                }
            });
            for (int i = 400; i < all.size(); i++) e.remove(all.get(i).getKey());
        } catch (Throwable ignored) {
        }
        return e;
    }

    static int count(Context c, String full) {
        SharedPreferences p = sp(c);
        if (p == null || full == null) return 0;
        try {
            return p.getInt(full, 0);
        } catch (Throwable t) {
            return 0;
        }
    }

    /** 列表中显示用的短文案；一次都没点过就返回空串（不占位、不显示「浏览 0 次」）。 */
    static String text(Context c, String full) {
        int n = count(c, full);
        return n <= 0 ? "" : "浏览 " + n + " 次";
    }

    static boolean seen(Context c, String full) {
        return count(c, full) > 0;
    }

    /** 设置里「清空浏览记录」。 */
    static void clear(Context c) {
        SharedPreferences p = sp(c);
        if (p != null) p.edit().clear().apply();
    }
}
