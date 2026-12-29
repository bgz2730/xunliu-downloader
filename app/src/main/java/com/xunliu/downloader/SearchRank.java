package com.xunliu.downloader;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 搜索结果的本地重排（照参考软件 GitApps 的 lib/engine/search_logic.dart 搬过来的 Java 版）。
 *
 * 为什么要有这个：后端只负责「捞回来」，它的排序是全局热度+一些黑盒信号，
 * 跟「我要找的那个仓库」常常不是一回事。参考软件的做法是后端捞回 50 条，再在本地按
 * 名称/全名/作者/主题/简介做加权重排——所以搜 termux 时 termux/termux-app 一定在最前，
 * 搜 gitapps 时同名的那个仓库不会被一堆「提到过 gitapps」的项目顶掉。
 *
 * 打分口径（与参考软件一致，量级也一样）：
 *  · 名称精确 1000 / 全名精确 1200（精确命中压倒一切模糊分）；
 *  · 单字符查询只认前缀（60），不靠子序列/描述硬凑；
 *  · 作者名精确 30、名字前缀 60、全名包含 50、紧凑全名包含 40；
 *  · 每个词元命中：名字 20 / 主题 12 / 简介 6；多词全部命中名字另加 45；
 *  · 子序列（≥3 字符）按 fzf 式打分折算 10–35 / 4–14；
 *  · 有界编辑距离容错（拼错 1–2 个字符）给 40-12*dist；
 *  · 同分保持后端原序（稳定排序），不把结果洗成另一堆。
 */
final class SearchRank {

    private SearchRank() {
    }

    static int score(String query, Repo repo) {
        if (repo == null) return 0;
        String q = Fuzzy.normalize(query);
        if (q.isEmpty()) return 0;
        String qc = Fuzzy.compact(query);
        String name = Fuzzy.normalize(repo.name);
        String full = Fuzzy.normalize(repo.fullName);
        String owner = Fuzzy.normalize(repo.owner);
        String desc = Fuzzy.normalize(repo.desc);
        String topics = Fuzzy.normalize(repo.topics);

        int s = 0;
        if (Fuzzy.compact(repo.name).equals(qc)) s += 1000;
        if (Fuzzy.compact(repo.fullName).equals(qc)) s += 1200;
        if (qc.length() < 2) {
            if (name.startsWith(q)) s += 60;
            return s;
        }
        if (owner.equals(q)) s += 30;
        String[] tokens = q.split(" ");
        int nonEmpty = 0;
        boolean allInName = true;
        for (String t : tokens) {
            if (t.isEmpty()) continue;
            nonEmpty++;
            if (!name.contains(t)) allInName = false;
        }
        if (nonEmpty > 1 && allInName) s += 45;
        if (name.startsWith(q)) s += 60;
        if (full.contains(q)) s += 50;
        if (Fuzzy.compact(repo.fullName).contains(qc)) s += 40;
        for (String t : tokens) {
            if (t.isEmpty()) continue;
            if (name.contains(t)) s += 20;
            if (topics.contains(t)) s += 12;
            if (desc.contains(t)) s += 6;
        }
        // 子序列：连续/词首命中比跳字命中分高，名字命中比全名命中分高
        if (qc.length() >= 3) {
            Fuzzy.Match nm = Fuzzy.subsequence(qc, Fuzzy.compact(repo.name));
            if (nm.matched) s += 10 + clamp((int) Math.round(nm.score / 8d), 0, 25);
            Fuzzy.Match fm = Fuzzy.subsequence(qc, Fuzzy.compact(repo.fullName));
            if (fm.matched) s += 4 + clamp((int) Math.round(fm.score / 16d), 0, 10);
        }
        // 拼写容错：写错一两个字符仍然认
        if (qc.length() >= 3) {
            int tol = qc.length() <= 4 ? 1 : 2;
            int dist = Fuzzy.boundedEditDistance(qc, Fuzzy.compact(repo.name), tol);
            if (dist > 0 && dist <= tol) s += 40 - dist * 12;
        }
        return s;
    }

    private static int clamp(int v, int lo, int hi) {
        return v < lo ? lo : (v > hi ? hi : v);
    }

    /** 按分数稳定重排（同分保持后端原序）。 */
    static List<Repo> rank(String query, List<Repo> items) {
        if (items == null || items.size() < 2 || query == null || query.trim().isEmpty()) return items;
        final String q = query;
        final int[] scores = new int[items.size()];
        for (int i = 0; i < items.size(); i++) scores[i] = score(q, items.get(i));
        List<Integer> idx = new ArrayList<>();
        for (int i = 0; i < items.size(); i++) idx.add(i);
        java.util.Collections.sort(idx, new java.util.Comparator<Integer>() {
            @Override
            public int compare(Integer a, Integer b) {
                int c = scores[b] - scores[a];
                return c != 0 ? c : a - b;
            }
        });
        List<Repo> out = new ArrayList<>(items.size());
        for (int i : idx) out.add(items.get(i));
        return out;
    }

    /**
     * 严格模式：名称/全名强匹配才保留（过滤「描述里提过一嘴」的噪音）。
     * 搜索页的「只看相关」开关用它；默认不开，避免把长尾结果全滤光。
     */
    static boolean strict(String query, Repo repo) {
        String q = Fuzzy.normalize(query);
        if (q.isEmpty()) return true;
        String qc = Fuzzy.compact(query);
        String name = Fuzzy.normalize(repo.name);
        String full = Fuzzy.normalize(repo.fullName);
        if (Fuzzy.compact(repo.name).equals(qc)) return true;
        if (Fuzzy.compact(repo.fullName).equals(qc)) return true;
        if (name.startsWith(q) || full.contains(q)) return true;
        String[] tokens = q.split(" ");
        boolean any = false, all = true;
        for (String t : tokens) {
            if (t.isEmpty()) continue;
            any = true;
            if (!name.contains(t)) all = false;
        }
        return any && all;
    }

    static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US);
    }
}
