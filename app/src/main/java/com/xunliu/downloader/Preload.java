package com.xunliu.downloader;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.NetworkInfo;

import java.util.List;

/**
 * 预加载（2.30.163）。
 *
 * <p>为什么要这个类：以前首页/商店都是「用户点到才拉」，翻页、换批永远先给空白再填。
 * GitApps 1.8 的做法是把下一批数据的请求提前打出去（原文：
 * `Six preload tiers: Off, Data saver, Balanced (default), Turbo (3 pages), Ultra (6 pages), Max (12 pages)`），
 * 用户翻到时接口已经在 {@link ApiCache} 里有货，看起来就是「处处秒开」。
 *
 * <p>它那六档里 Turbo / Ultra / Max 的区别只是页数和头像数，手机上预取 12 页纯烧流量，
 * 这里压成三档有意义的分水岭（见 {@link Prefs#preloadTier}）。
 *
 * <p>三条刹车，都是他明文写过、我们照做的：
 * · 计费网络 / 弱网：降一档（`Metered/weak networks drop one tier automatically`）
 * · 有下载在跑：整个不做（`downloads and sign-in pause prefetching`）
 * · 关档：什么都不打（`Prefetches nothing; loads when opened`）
 *
 * <p>刻意没做「登录中暂停」：我们的登录是本地账号体系，不占 GitHub 额度，没必要为它让路。
 */
final class Preload {

    static final int OFF = 0;
    static final int SAVER = 1;
    static final int BALANCED = 2;
    static final int TURBO = 3;

    static final String[] NAMES = {"关", "省流", "均衡", "极速"};
    static final String[] DESCS = {
            "什么都不预热，点到才拉。最省流量，纯排障用",
            "只预取「下一页」的数据，不碰图片和翻译",
            "预取下一页 + 首屏 12 个头像 + 20 条描述预翻译",
            "预取两页 + 24 个头像 + 48 条描述预翻译，最费流量"
    };

    private Preload() {
    }

    /** 实际生效的档位：用户档 → 计费网络降一档 → 有下载在跑就直接 OFF。 */
    static int tier(Context c) {
        int t = Prefs.preloadTier(c);
        if (t <= OFF) return OFF;
        if (Dl.busy()) return OFF;
        if (metered(c)) t = t - 1;
        return Math.max(SAVER, t);
    }

    static boolean metered(Context c) {
        try {
            ConnectivityManager cm = (ConnectivityManager) c.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (cm == null) return false;
            NetworkInfo ni = cm.getActiveNetworkInfo();
            if (ni == null || !ni.isConnected()) return false;
            // isMetered 在 API 16+ 可用：蜂窝 / 计费 Wi-Fi（热点、按流量收费的）都算
            return cm.isActiveNetworkMetered();
        } catch (Throwable t) {
            return false;
        }
    }

    /** 当前档位的「下一页」预取深度（0 = 不预取）。 */
    static int pageDepth(int tier) {
        if (tier <= OFF) return 0;
        if (tier == TURBO) return 2;
        return 1;
    }

    /**
     * 首屏列表到手后调一次（首页推荐、商店搜索都走这里）。
     *
     * @param mode  当前分类（Discover.SORT_MIX 这类），决定预热哪一路接口
     * @param round 当前这批的轮次，预热的是 round+1 / round+2
     * @param items 已经上屏的那批（头像与描述从这里面取）
     */
    static void afterBoard(final Context c, final String mode, final int round, final List<Repo> items) {
        final int t = tier(c);
        if (t < SAVER || items == null || items.isEmpty()) return;

        // ① 先把下一批数据打出去：Discover.board 内部会走 GithubClient → ApiCache，
        //    用户点「换一批」时直接命中缓存，不再等一轮网络（5~12 秒）
        try {
            int depth = pageDepth(t);
            for (int i = 1; i <= depth; i++) {
                Discover.board(mode, round + i, NOOP);
            }
        } catch (Throwable ignored) {
        }

        // ② 头像预热：首屏卡片上的那几张，先解码进内存 + 落盘，滚到那儿不闪白
        int av = t == BALANCED ? 12 : (t == TURBO ? 24 : 0);
        if (av > 0) {
            int n = 0;
            for (Repo r : items) {
                if (n >= av) break;
                if (r == null) continue;
                String u = r.avatarUrl;
                if (u == null || u.isEmpty()) continue;
                if (ImageLoader.cached(u) != null) continue;   // 已经在内存里，不用再打
                try {
                    ImageLoader.load(u, 96, null);
                    n++;
                } catch (Throwable ignored) {
                }
            }
        }

        // ③ 描述预翻译：走到哪儿翻到哪儿 -> 提前翻好放着（命中的是 AutoTr 的 DONE）
        int tr = t == BALANCED ? 20 : (t == TURBO ? 48 : 0);
        if (tr > 0) {
            java.util.List<String> descs = new java.util.ArrayList<>();
            for (Repo r : items) {
                if (r == null) continue;
                String d = r.desc;
                if (d == null || d.trim().isEmpty()) continue;
                descs.add(d);
                if (descs.size() >= tr) break;
            }
            try {
                AutoTr.prewarmAll(c, descs, tr);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 预取用的空回调：结果已经进 ApiCache，这里不需要拿数据。 */
    private static final Discover.Callback NOOP = new Discover.Callback() {
        @Override
        public void onBoard(Discover.Board b) {
            // 结果进缓存就够了。刻意不写日志：预取每屏一次，写了会把日志刷爆。
        }
    };
}
