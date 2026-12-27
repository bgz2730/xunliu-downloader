package com.xunliu.downloader;

import android.content.Context;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;

/**
 * 搜索联想：还没按搜索，就先把「你可能想找」的词摆出来。
 * 词库 = 常搜的玩机关键词 + 你自己的搜索历史 + 关注过的资源名，
 * 前缀命中的排前面，其次包含命中，都不沾边的不出现。
 */
public final class Suggest {

    private static final String[] BASE = {
            "Magisk", "KernelSU", "KernelSU Next", "LSPosed", "APatch", "Zygisk Next",
            "Shizuku", "Termux", "ReVanced", "Swift Backup", "Aurora Store", "Obtainium",
            "MT管理器", "Frida", "VirtualXposed", "Lucky Patcher", "V2RayNG", "Clash",
            "Xposed", "root", "投屏", "九号", "寒霜", "adb", "iOS 越狱", "TrollStore",
            "IPA", "免安装", "网盘", "文件管理"
    };

    private Suggest() {
    }

    /** 给输入框用的候选：最多 max 个，不含输入本身。 */
    public static List<String> of(Context c, String input, int max) {
        List<String> out = new ArrayList<>();
        String q = input == null ? "" : input.trim();
        String low = q.toLowerCase(Locale.US);
        LinkedHashSet<String> pool = new LinkedHashSet<>();
        // 历史优先，其次关注过的资源名，最后常用词
        pool.addAll(Prefs.history(c));
        try {
            for (Follows.Item it : Follows.all(c)) {
                if (it.name != null && !it.name.isEmpty()) pool.add(it.name);
            }
        } catch (Throwable ignored) {
        }
        for (String b : BASE) pool.add(b);

        List<String> starts = new ArrayList<>();
        List<String> contains = new ArrayList<>();
        for (String w : pool) {
            if (w == null) continue;
            String lw = w.toLowerCase(Locale.US);
            if (low.isEmpty()) {
                starts.add(w);
            } else if (lw.startsWith(low) && !lw.equals(low)) {
                starts.add(w);
            } else if (lw.contains(low) && !lw.equals(low)) {
                contains.add(w);
            }
            if (starts.size() >= max && !low.isEmpty()) break;
        }
        out.addAll(starts);
        for (String w : contains) {
            if (out.size() >= max) break;
            out.add(w);
        }
        if (out.size() > max) out = new ArrayList<>(out.subList(0, max));
        return out;
    }

    /** 搜完以后给结果排序用：这个仓库是不是「可能就是他想要的」。 */
    public static boolean likely(String kw, Repo r) {
        if (r == null || kw == null || kw.trim().isEmpty()) return false;
        String k = kw.trim().toLowerCase(Locale.US);
        String name = r.name == null ? "" : r.name.toLowerCase(Locale.US);
        String full = r.fullName == null ? "" : r.fullName.toLowerCase(Locale.US);
        String desc = r.desc == null ? "" : r.desc.toLowerCase(Locale.US);
        return name.startsWith(k) || name.contains(k) || full.contains(k) || desc.contains(k);
    }
}
