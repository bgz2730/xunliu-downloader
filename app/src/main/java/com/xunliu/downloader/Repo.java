package com.xunliu.downloader;

/** 仓库条目（商店 / 搜索用）。source 区分来自 GitHub 还是 Gitee，两边结果永不混在一起。 */
public class Repo {

    /** GitHub。 */
    public static final String GH = "gh";
    /** Gitee。 */
    public static final String GE = "ge";

    /** 这个条目属于哪个平台：默认 GitHub。 */
    public String source = GH;

    /** 检索接口给的相关度分（Gitee 有 _score，GitHub 没有，默认 0），只参与排序。 */
    public double relScore = 0;

    private static final int[][] PALETTE = {
            {0xFF8CEBA1, 0xFF3BC96A},
            {0xFF8FD6FF, 0xFF3D9BEF},
            {0xFFC3B0FF, 0xFF8365E6},
            {0xFFFFC48F, 0xFFEE8B3B},
            {0xFFFF9FB8, 0xFFE8547E},
            {0xFF9FE8D6, 0xFF2FBFA0}
    };

    public String owner = "";
    public String name = "";
    public String fullName = "";
    public String desc = "";
    public int stars = 0;
    public int todayStars = 0;   // trending 榜专用：今天新增的星标
    public int forks = 0;
    /** 发行版资产的累计下载量；-1 表示还没统计。 */
    public int downloads = -1;
    public String topics = "";
    public String category = "";
    public boolean curated = false;
    /** 是不是 fork 来的仓库。作者主页照实全列，只是给它打个标记，不再因为 fork 就不显示。 */
    public boolean fork = false;
    public String avatarUrl = "";
    /**
     * 主语言（Kotlin / Dart / C++ …），来自 GitHub 搜索结果的 language 字段。
     * 卡片标签行照 GitApps 那样把它当一枚小胶囊显示；拿不到就空着，不猜。
     */
    public String lang = "";

    /** 最近一次 push 的时间（epoch 秒），排序「热门趋势」用；0 = 接口没给。 */
    public long pushedAt = 0;
    /** 仓库创建时间（epoch 秒），排序「最新发布」用；0 = 接口没给。 */
    public long createdAt = 0;

    public static Repo of(String fullName, String desc) {
        Repo r = new Repo();
        r.fullName = fullName;
        int i = fullName.indexOf('/');
        if (i > 0) {
            r.owner = fullName.substring(0, i);
            r.name = fullName.substring(i + 1);
        } else {
            r.name = fullName;
        }
        r.desc = desc == null ? "" : desc;
        r.curated = true;
        // 直连 CDN：github.com/<owner>.png 会 302 到 avatars 域名，多一跳而且主站在国内常连不上
        r.avatarUrl = r.owner.isEmpty() ? "" : ("https://avatars.githubusercontent.com/" + r.owner + "?s=96");
        return r;
    }

    public boolean isGitee() {
        return GE.equals(source);
    }

    /** 平台域名：拼主页链接、判断"这是哪边的资源"都用它。 */
    public String host() {
        return isGitee() ? "gitee.com" : "github.com";
    }

    /** 仓库主页。 */
    public String webUrl() {
        return "https://" + host() + "/" + (fullName == null ? "" : fullName);
    }

    public String letter() {
        if (name == null || name.isEmpty()) return "G";
        return name.substring(0, 1).toUpperCase(java.util.Locale.US);
    }

    public int[] colors() {
        int h = Math.abs((fullName == null ? "" : fullName).hashCode());
        return PALETTE[h % PALETTE.length];
    }

    public String downloadsText() {
        if (downloads <= 0) return "";
        if (downloads < 1000) return "↓ " + downloads;
        return String.format(java.util.Locale.US, "↓ %.1fk", downloads / 1000.0);
    }

    public String starsText() {
        if (stars <= 0) return "";
        // 原来 1000 以上一律保留一位小数：1700 和 1849 都写成「★ 1.8k」，
        // 一屏好几条看着像同一个数（其实是格式化把差距吃掉了）。
        // 10 万以内直接给精确值 + 千分位，肉眼能分清；只有特别大的才折成 k。
        if (stars < 100000) return "★ " + String.format(java.util.Locale.US, "%,d", stars);
        return String.format(java.util.Locale.US, "★ %.1fk", stars / 1000.0);
    }
}
