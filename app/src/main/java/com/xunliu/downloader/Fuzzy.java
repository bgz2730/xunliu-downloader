package com.xunliu.downloader;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 搜索用的模糊匹配（照参考软件 GitApps 的 lib/search/fuzzy_scorer.dart 搬过来的 Java 版）。
 *
 * 三件事：
 *  · 归一化：小写、把 -_/. 统一成空格、折叠空白；再去掉分隔符得到「紧凑形」
 *    （termux app 与 termux-app 视为同一个词）；
 *  · 子序列打分（fzf 思想的自写简化版）：每命中一字符给分，词首/驼峰边界/连续命中加分，
 *    跳字按间隔扣分，最后按目标长度做轻归一 —— 所以「gitapp」能排到 gitapps 前面，
 *    而在一堆描述里碰巧含这几个字母的仓库排不上来；
 *  · 有界编辑距离：拼写写错一两个字符（trooot / gitapp）仍然认得，
 *    阈值照 Typesense 的分档（≤3 零容错、4–7 容 1 错、≥8 容 2 错），带 early-exit。
 */
final class Fuzzy {

    /** 一次子序列匹配的结果。 */
    static final class Match {
        final boolean matched;
        final double score;
        final int[] positions;

        Match(boolean matched, double score, int[] positions) {
            this.matched = matched;
            this.score = score;
            this.positions = positions == null ? new int[0] : positions;
        }

        static final Match NONE = new Match(false, Double.NEGATIVE_INFINITY, new int[0]);
    }

    private Fuzzy() {
    }

    static String normalize(String raw) {
        if (raw == null) return "";
        String s = raw.toLowerCase(Locale.US).replaceAll("[-_/.]+", " ").replaceAll("\\s+", " ").trim();
        return s;
    }

    static String compact(String raw) {
        return normalize(raw).replace(" ", "");
    }

    private static boolean isSeparator(char ch) {
        return ch == '-' || ch == '_' || ch == '/' || ch == '.' || ch == ' ';
    }

    private static boolean isUpper(char ch) {
        return Character.isUpperCase(ch);
    }

    private static boolean isLower(char ch) {
        return Character.isLowerCase(ch);
    }

    /**
     * 子序列打分：先贪心前向确认命中并记位置，再回溯收紧缩短跨度（连续更好），最后按位置算分。
     * 大小写不敏感匹配，大小写一致另加 1 分微奖励。
     */
    static Match subsequence(String query, String target) {
        if (query == null || query.isEmpty()) return new Match(true, 0, new int[0]);
        if (target == null || target.isEmpty()) return Match.NONE;
        String q = query.toLowerCase(Locale.US);
        String t = target.toLowerCase(Locale.US);

        List<Integer> pos = new ArrayList<>();
        int qi = 0;
        for (int ti = 0; ti < t.length() && qi < q.length(); ti++) {
            if (t.charAt(ti) == q.charAt(qi)) {
                pos.add(ti);
                qi++;
            }
        }
        if (qi < q.length()) return Match.NONE;

        int[] positions = new int[pos.size()];
        for (int i = 0; i < positions.length; i++) positions[i] = pos.get(i);

        int limit = positions[positions.length - 1];
        for (int i = positions.length - 2; i >= 0; i--) {
            int p = limit - 1;
            while (p > positions[i] && t.charAt(p) != q.charAt(i)) p--;
            if (p >= 0 && t.charAt(p) == q.charAt(i)) positions[i] = p;
            limit = positions[i];
        }

        double score = 0;
        for (int i = 0; i < positions.length; i++) {
            int at = positions[i];
            score += 16;                                     // 每命中一字符
            if (target.charAt(at) == query.charAt(i)) score += 1;
            if (i == 0) score += 4;                           // 首字符命中
            if (at == 0 || isSeparator(target.charAt(at - 1))) {
                score += 8;                                   // 词首边界
            } else if (isLower(target.charAt(at - 1)) && isUpper(target.charAt(at))) {
                score += 7;                                   // 驼峰边界
            }
            if (i > 0) {
                int gap = at - positions[i - 1] - 1;
                if (gap == 0) score += 5;
                else score += -3 + (-1) * (gap - 1);
            } else if (at > 0) {
                score += -1 * at;
            }
        }
        score -= Math.log(target.length() + 1.0);             // 目标越短、命中越密，相对分越高
        return new Match(true, score, positions);
    }

    /** 容错阈值：≤3 零容错，4–7 容 1 错，≥8 容 2 错。 */
    static int maxTypos(String term) {
        int len = term == null ? 0 : term.length();
        if (len <= 3) return 0;
        if (len <= 7) return 1;
        return 2;
    }

    /**
     * 有界编辑距离（Levenshtein）：距离一旦超过 tolerance 立刻返回 tolerance+1，
     * 长串比较不用把整张表算完。
     */
    static int boundedEditDistance(String a, String b, int tolerance) {
        if (a == null) a = "";
        if (b == null) b = "";
        if (a.equals(b)) return 0;
        if (a.isEmpty()) return b.length();
        if (b.isEmpty()) return a.length();
        if (Math.abs(a.length() - b.length()) > tolerance) return tolerance + 1;
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) prev[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            int best = cur[0];
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost);
                if (cur[j] < best) best = cur[j];
            }
            if (best > tolerance) return tolerance + 1;
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }
}
