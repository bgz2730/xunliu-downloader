package com.xunliu.downloader;

import android.os.Handler;
import android.os.Looper;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 「发现」取数：把首页从「随机词 + 随机页」换成按榜单取。
 *
 * <p>移植自 GitApps v1.6.3（lhjyxy99，GPL-3.0）的 category() 与
 * aggregateHotSearchTerms()，按 Java 重写、参数照搬：
 * <ul>
 *   <li>三榜：trending（最近还有提交）权重 2、most-popular（星标最多）权重 1、
 *       new-releases（近半年新建）权重 1；</li>
 *   <li>仓库打分 = 星标档(1~6) × 榜单权重，同分看星标；不摇骰子，同一榜同一页结果稳定；</li>
 *   <li>话题词打分 = Σ(星标档 × 榜单权重)，按出现该话题的仓库累计，取前 8；
 *       只当「补充取数」用，不替代榜单本身。</li>
 * </ul>
 * 榜单本身就是 GitHub 的排序（sort=stars / updated），所以「排序方式」的切换就是把
 * 主榜换掉，不做本地二次乱序。
 */
public final class Discover {

    /** 排序方式（对应 GitApps 的 SearchSort，去掉它没有的 downloads）。 */
    public static final String SORT_MIX = "mix";
    public static final String SORT_STARS = "stars";
    public static final String SORT_UPDATED = "updated";
    public static final String SORT_NEW = "new";

    /** 菜单顺序与命名照 GitApps 的排序下拉：推荐 / 热门趋势 / 最新发布 / 最受欢迎。 */
    public static final String[] SORTS = {SORT_MIX, SORT_UPDATED, SORT_NEW, SORT_STARS};
    public static final String[] SORT_NAMES = {"推荐", "热门趋势", "最新发布", "最受欢迎"};

    public static int sortIndex(String mode) {
        for (int i = 0; i < SORTS.length; i++) if (SORTS[i].equals(mode)) return i;
        return 0;
    }

    public static String sortName(String mode) {
        return SORT_NAMES[sortIndex(mode)];
    }

    /** 短名（首页那个小入口用，放不下长名）。 */
    public static String sortShort(String mode) {
        int i = sortIndex(mode);
        String[] shortNames = {"推荐", "趋势", "最新", "最热"};
        return shortNames[i];
    }

    /** 一次「发现」的结果。 */
    public static final class Board {
        /** 已去重、已按分数排序。 */
        public final List<Repo> repos = new ArrayList<>();
        /** 聚合出来的话题词（可能为空，空就只靠榜单）。 */
        public final List<String> terms = new ArrayList<>();
        /** 本次主榜名，用来做提示文案。 */
        public String label = "";
        /** 是否真的拿到东西（三榜全失败就是 false，交给上层走旧兜底）。 */
        public boolean ok = false;
    }

    public interface Callback {
        void onBoard(Board b);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());
    /**
     * 最多等这么久就收工。手机网络看运气：5.2s 在一路都没回完时会直接空手，
     * 所以放宽到 12s（期间任何一路回来都会立刻并入结果）。
     */
    private static final long DEADLINE_MS = 12000;

    private Discover() {
    }

    /**
     * @param mode  SORT_* 之一
     * @param round 「换一批」的轮次，用来在第 1~3 页之间轮换，避免每次都是同一屏
     */
    public static void board(final String mode, final int round, final Callback cb) {
        final Board b = new Board();
        // 2.30.50：限流期直接空榜回调，别再开三路竞速白等 12 秒（上游会让调用方保住已有内容）
        if (ApiCache.limited()) {
            b.label = "接口限流中";
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    cb.onBoard(b);
                }
            });
            return;
        }
        final String m = mode == null || mode.isEmpty() ? SORT_MIX : mode;
        // 页码往后推，但不过 10 页（GitHub 搜索单查询最多给到 1000 条，再往后就是空）
        final int page = 1 + (Math.max(0, round) % 10);
        final AtomicInteger left = new AtomicInteger(0);
        final AtomicInteger alive = new AtomicInteger(1);
        final Map<String, Integer> score = new LinkedHashMap<>();
        final Map<String, Repo> pool = new LinkedHashMap<>();
        final Map<String, Integer> termScore = new HashMap<>();

        final Runnable finish = new Runnable() {
            @Override
            public void run() {
                if (alive.getAndSet(0) == 0) return;
                build(m, b, pool, score, termScore);
                b.ok = !b.repos.isEmpty();
                cb.onBoard(b);
            }
        };

        MAIN.postDelayed(new Runnable() {
            @Override
            public void run() {
                finish.run();
            }
        }, DEADLINE_MS);

        // 要拉哪几榜：单排序就 1 榜，综合就 3 榜
        List<String> tabs = new ArrayList<>();
        if (SORT_STARS.equals(m)) {
            tabs.add("popular");
            b.label = "星标最多";
        } else if (SORT_UPDATED.equals(m)) {
            tabs.add("trending");
            b.label = "最近更新";
        } else if (SORT_NEW.equals(m)) {
            tabs.add("new");
            b.label = "新项目";
        } else {
            // 首屏三榜合并（像 GitApps 的「推荐」）；之后每轮只拉 2 路，
            // 主榜固定流行度、次榜在热门/新项目之间交替 —— 省一半配额，又能一直往后翻
            // 首屏两路互为备份（流行度 + 热门），比三路更容易在慢网里先回一路；
            // 之后每轮固定流行度 + 热门/新项目交替，既一直能往后翻，也不把匿名配额打光
            tabs.add("popular");
            int r = Math.max(0, round);
            if (r == 0) {
                tabs.add("trending");
            } else if (r % 2 == 0) {
                tabs.add("trending");
            } else {
                tabs.add("new");
            }
            b.label = "推荐";
        }
        b.label = b.label + " · 第 " + page + " 页";

        for (final String tab : tabs) {
            left.incrementAndGet();
            // 排序口径：trending 榜按最近更新排（这也是它和 popular 的唯一区别，
            // GitHub search 没有 created 排序，new 榜只能靠 created: 限定 + 星标排）
            GithubClient.discoverSorted(queryOf(tab), "trending".equals(tab) ? "updated" : "stars",
                    page,
                    new GithubClient.Callback<List<Repo>>() {
                        @Override
                        public void onResult(List<Repo> data, String error) {
                            if (alive.get() == 0) return;
                            if (data != null) merge(tab, data, pool, score, termScore);
                            if (left.decrementAndGet() <= 0) finish.run();
                        }
                    });
        }
    }

    /** 各榜的查询式（GitApps 的后端榜单在本地退化成的搜索式）。 */
    private static String queryOf(String tab) {
        if ("new".equals(tab)) {
            // 90 天窗口：再宽就和高星榜重叠成同一批了
            return "topic:android created:>" + daysAgo(90) + " stars:>10";
        }
        if ("trending".equals(tab)) {
            // 「最近还有提交」= 近 30 天有 push 的 Android 项目，按 updated 排
            return "topic:android pushed:>" + daysAgo(30) + " stars:>100";
        }
        return "topic:android stars:>200";
    }

    private static String daysAgo(int n) {
        return new SimpleDateFormat("yyyy-MM-dd", Locale.US)
                .format(new Date(System.currentTimeMillis() - n * 86400000L));
    }

    /** 星标档 1~6（GitApps 的分档口径）。 */
    private static int starTier(int stars) {
        if (stars >= 20000) return 6;
        if (stars >= 5000) return 5;
        if (stars >= 1000) return 4;
        if (stars >= 200) return 3;
        if (stars >= 50) return 2;
        return 1;
    }

    private static int weightOf(String tab) {
        if ("trending".equals(tab)) return 2;   // 榜单权重：trending 2、其余 1
        return 1;
    }

    private static void merge(String tab, List<Repo> data, Map<String, Repo> pool,
                              Map<String, Integer> score, Map<String, Integer> termScore) {
        int w = weightOf(tab);
        for (Repo r : data) {
            if (r == null || r.fullName == null || r.fullName.isEmpty()) continue;
            int tier = starTier(r.stars);
            Integer old = score.get(r.fullName);
            int add = tier * w;
            score.put(r.fullName, old == null ? add : old + add);
            if (!pool.containsKey(r.fullName)) pool.put(r.fullName, r);
            // 话题词：每个仓库最多取 6 个，避免话题多的项目霸榜
            if (r.topics != null && !r.topics.isEmpty()) {
                String[] ts = r.topics.trim().split("\\s+");
                int n = 0;
                for (String t : ts) {
                    if (t.isEmpty()) continue;
                    String key = t.toLowerCase(Locale.US);
                    if (GENERIC.contains(key)) continue;
                    Integer oldT = termScore.get(key);
                    termScore.put(key, oldT == null ? add : oldT + add);
                    if (++n >= 6) break;
                }
            }
        }
    }

    /** 太泛的话题词做「补充取数」会把结果拉偏，直接不参与。 */
    private static final Set<String> GENERIC = new LinkedHashSet<>(java.util.Arrays.asList(
            "android", "app", "apps", "application", "mobile", "java", "kotlin", "hacktoberfest",
            "library", "opensource", "open-source", "kotlin-android", "android-app", "android-library"));

    /**
     * 2.30.49：排序口径统一在这里。
     * 「推荐」按合并得分；其余三个口径必须真按自己的字段排，否则下拉里选什么都一样。
     */
    public static java.util.Comparator<Repo> comparator(final String mode) {
        final String m = mode == null || mode.isEmpty() ? SORT_MIX : mode;
        return new java.util.Comparator<Repo>() {
            @Override
            public int compare(Repo x, Repo y) {
                if (SORT_STARS.equals(m)) {
                    if (x.stars != y.stars) return y.stars - x.stars;
                    if (x.todayStars != y.todayStars) return y.todayStars - x.todayStars;
                } else if (SORT_UPDATED.equals(m)) {
                    long px = x.pushedAt, py = y.pushedAt;
                    if (px != py) return px > py ? -1 : 1;
                    if (x.stars != y.stars) return y.stars - x.stars;
                } else if (SORT_NEW.equals(m)) {
                    long cx = x.createdAt, cy = y.createdAt;
                    if (cx != cy) return cx > cy ? -1 : 1;
                    if (x.stars != y.stars) return y.stars - x.stars;
                }
                return String.valueOf(x.fullName).compareToIgnoreCase(String.valueOf(y.fullName));
            }
        };
    }

    /** 本地重排（0 网络）：切换排序方式时先把手里这批按新口径排一遍，立刻上屏，再去后台拉新的。 */
    public static void reorder(List<Repo> list, final String mode) {
        if (list == null || list.size() < 2) return;
        final String m = mode == null || mode.isEmpty() ? SORT_MIX : mode;
        if (SORT_MIX.equals(m)) return;   // 推荐的口径是合并得分，手里这批没带分数，别乱动
        try {
            java.util.Collections.sort(list, comparator(m));
        } catch (Throwable ignored) {
        }
    }

    private static void build(final String mode, Board b, Map<String, Repo> pool, Map<String, Integer> score,
                              Map<String, Integer> termScore) {
        List<Repo> all = new ArrayList<>(pool.values());
        final String m = mode == null || mode.isEmpty() ? SORT_MIX : mode;
        java.util.Collections.sort(all, new java.util.Comparator<Repo>() {
            @Override
            public int compare(Repo x, Repo y) {
                // 选了口径就按口径排，得分只在「推荐」里当主序
                if (!SORT_MIX.equals(m)) {
                    int byMode = comparator(m).compare(x, y);
                    if (byMode != 0) return byMode;
                }
                Integer sx = score.get(x.fullName);
                Integer sy = score.get(y.fullName);
                int a = sx == null ? 0 : sx;
                int c = sy == null ? 0 : sy;
                if (a != c) return c - a;
                return String.valueOf(x.fullName).compareToIgnoreCase(String.valueOf(y.fullName));
            }
        });
        // 去重（同仓库名不同大小写）并截断
        Set<String> seen = new LinkedHashSet<>();
        for (Repo r : all) {
            String k = r.fullName.toLowerCase(Locale.US);
            if (!seen.add(k)) continue;
            b.repos.add(r);
            if (b.repos.size() >= 120) break;
        }
        // 话题词：分高的在前，最多 8 个
        List<Map.Entry<String, Integer>> ts = new ArrayList<>(termScore.entrySet());
        java.util.Collections.sort(ts, new java.util.Comparator<Map.Entry<String, Integer>>() {
            @Override
            public int compare(Map.Entry<String, Integer> x, Map.Entry<String, Integer> y) {
                return y.getValue() - x.getValue();
            }
        });
        for (Map.Entry<String, Integer> e : ts) {
            b.terms.add(e.getKey());
            if (b.terms.size() >= 8) break;
        }
    }
}
