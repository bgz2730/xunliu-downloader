package com.xunliu.downloader;

/** GitHub 仓库条目（商店列表用）。 */
public class Repo {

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
    public String avatarUrl = "";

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
        r.avatarUrl = r.owner.isEmpty() ? "" : ("https://github.com/" + r.owner + ".png?size=128");
        return r;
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
        if (stars < 1000) return "★ " + stars;
        double k = stars / 1000.0;
        return String.format(java.util.Locale.US, "★ %.1fk", k);
    }
}
