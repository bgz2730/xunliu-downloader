package com.xunliu.downloader;

import android.content.Context;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;

/**
 * 翻译引擎池（2.30.171）：把原来写死在 {@link Tr#CHAIN} 里的顺序，换成「可开关 + 会自适应」的池子。
 *
 * <p>照 GitApps 1.8.0.1 里挖到的这几条做法：
 * <ul>
 *   <li>{@code Translation engine (tap to move up, switch to start and stop)} —— 用户能把某条引擎顶到最前、能单独关掉；</li>
 *   <li>{@code Keep at least one translation engine open} —— 关到只剩一条就不许再关；</li>
 *   <li>{@code Domestic engines for Chinese translation are given priority} —— 目标是中文时，国内可达的引擎加分；</li>
 *   <li>{@code probeEngineSpeeds} + {@code translate_latency.json} —— 每条引擎记成功率和平均耗时，
 *       每次翻译完就地更新，下一轮排序按这个走。他用的是落 json 文件，这里落在 SharedPreferences。</li>
 * </ul>
 *
 * <p>排序分 = 成功率（0~1）× 0.8 + 速度分（0~1）× 0.2，另外：
 * 中文目标时国内引擎 +0.15；用户置顶的引擎无条件排最前（但仍在开关过滤之后）。
 * 没测过的引擎给 0.5 的中性分，排在「已证明成功」之后、「已证明失败」之前。
 */
public final class TrEngine {

    /**
     * 出厂顺序。前 5 条是 2.30.x 一路在用的，后 2 条是 1.8.0.1 里新出现、我们这边原来没有的免费通道。
     */
    public static final String[] ALL = {"ai", "bing", "youdao", "mymemory", "edge", "google", "gtx5", "simply"};

    private TrEngine() {
    }

    public static String name(String id) {
        if ("ai".equals(id)) return "内置 AI";
        if ("edge".equals(id)) return "微软 Edge";
        if ("bing".equals(id)) return "必应";
        if ("youdao".equals(id)) return "有道";
        if ("google".equals(id)) return "Google";
        if ("mymemory".equals(id)) return "MyMemory";
        if ("gtx5".equals(id)) return "Google 备用通道";
        return "SimplyTranslate";
    }

    public static String desc(String id) {
        if ("ai".equals(id)) return "同一个服务商一句翻译指令，质量最好；只在单条翻译时用，批量列表不走它（太慢）";
        if ("edge".equals(id)) return "官方 auth 接口已 404，通道下线，默认关闭";
        if ("bing".equals(id)) return "cn.bing.com 网页口，需取 IG，偶尔要过验证";
        if ("youdao".equals(id)) return "fanyi.youdao.com 公开口，国内稳，长句会断";
        if ("google".equals(id)) return "translate.googleapis.com，国内多数不通，海外/代理下可用";
        if ("mymemory".equals(id)) return "api.mymemory.translated.net，免费有日额度，单次 500 字符";
        if ("gtx5".equals(id)) return "clients5 通道，国内比 googleapis 稍容易通，格式同 gtx";
        return "simplytranslate 公共实例，不需 key，高峰期可能排队";
    }

    /** 国内可达：译中文时优先（edge 虽然算国内，但接口已 404，默认关着不参与）。 */
    public static boolean domestic(String id) {
        return "ai".equals(id) || "edge".equals(id) || "bing".equals(id) || "youdao".equals(id);
    }

    /** 能不能进「批量列表」那条快链：AI 一条要 2~5 秒，20 条描述会把列表拖死，只给它单条翻译。 */
    public static boolean batchable(String id) {
        return !"ai".equals(id);
    }

    public static boolean on(Context c, String id) {
        if (c == null) return true;
        try {
            return Prefs.trOn(c, id);
        } catch (Throwable e) {
            return true;
        }
    }

    public static int onCount(Context c) {
        int n = 0;
        for (String id : ALL) if (on(c, id)) n++;
        return n;
    }

    /** 关掉一条。只剩一条时拒绝，返回 false，调用方提示「至少保留一条」。 */
    public static boolean setOn(Context c, String id, boolean v) {
        if (c == null) return false;
        if (!v && on(c, id) && onCount(c) <= 1) return false;
        try {
            Prefs.setTrOn(c, id, v);
        } catch (Throwable ignored) {
        }
        return true;
    }

    /** 顶到最前：把它写进 tr_top 的第一位，其余保持相对序。 */
    public static void moveTop(Context c, String id) {
        if (c == null) return;
        try {
            List<String> t = new ArrayList<>(topList(c));
            t.remove(id);
            t.add(0, id);
            Prefs.setTrTop(c, join(t));
        } catch (Throwable ignored) {
        }
    }

    private static List<String> topList(Context c) {
        List<String> out = new ArrayList<>();
        String raw = Prefs.trTop(c);
        if (raw == null || raw.isEmpty()) return out;
        for (String s : raw.split(",")) {
            String v = s.trim();
            if (!v.isEmpty() && !out.contains(v)) out.add(v);
        }
        return out;
    }

    private static String join(List<String> l) {
        StringBuilder b = new StringBuilder();
        for (String s : l) {
            if (b.length() > 0) b.append(',');
            b.append(s);
        }
        return b.toString();
    }

    /**
     * 记一次结果：ms 是这次耗时（毫秒），ok 表示拿到非空且不是原文的译文。
     * 成功率与平均耗时都做 0.7 旧 / 0.3 新的滑动，避免一次抖动把引擎踢到底。
     */
    public static void note(Context c, String id, long ms, boolean ok) {
        if (c == null || id == null) return;
        try {
            double okr = 0.5, avg = 2500;
            String s = Prefs.trStat(c, id);
            if (s != null && s.contains(",")) {
                String[] p = s.split(",");
                try {
                    okr = Double.parseDouble(p[0]) / 100.0;
                } catch (Throwable ignored) {
                }
                try {
                    avg = Double.parseDouble(p[1]);
                } catch (Throwable ignored) {
                }
            }
            okr = okr * 0.7 + (ok ? 1.0 : 0.0) * 0.3;
            double m = ms <= 0 ? avg : Math.min(ms, 30000);
            avg = avg * 0.7 + m * 0.3;
            Prefs.setTrStat(c, id, String.format(java.util.Locale.US, "%.0f,%.0f", okr * 100, avg));
        } catch (Throwable ignored) {
        }
    }

    /** 单条引擎的排序分。 */
    public static double score(Context c, String id, boolean toChinese) {
        double okr = 0.5, avg = 2500;
        try {
            String s = c == null ? null : Prefs.trStat(c, id);
            if (s != null && s.contains(",")) {
                String[] p = s.split(",");
                okr = Double.parseDouble(p[0]) / 100.0;
                avg = Math.max(1, Double.parseDouble(p[1]));
            }
        } catch (Throwable ignored) {
        }
        double speed = 1.0 / (1.0 + avg / 1200.0);        // 300ms → 0.80，1200ms → 0.50，5000ms → 0.19
        double v = okr * 0.8 + speed * 0.2;
        if (toChinese && domestic(id)) v += 0.15;
        return v;
    }

    /**
     * 真正参与翻译的引擎顺序：先过滤关掉的，再按「置顶 → 分数降序 → 出厂序」排。
     * 关到一条都不剩（理论上被 setOn 挡住了）时退回出厂顺序，保证还有人翻。
     */
    public static String[] order(Context c, boolean toChinese) {
        List<String> alive = new ArrayList<>();
        for (String id : ALL) if (on(c, id)) alive.add(id);
        if (alive.isEmpty()) return ALL.clone();

        final List<String> top = c == null ? new ArrayList<String>() : topList(c);
        final boolean zh = toChinese;
        final Context ctx = c;
        Collections.sort(alive, new Comparator<String>() {
            @Override
            public int compare(String a, String b) {
                int ta = top.indexOf(a), tb = top.indexOf(b);
                if (ta >= 0 && tb >= 0) return ta - tb;
                if (ta >= 0) return -1;
                if (tb >= 0) return 1;
                double da = score(ctx, a, zh), db = score(ctx, b, zh);
                if (db > da) return 1;
                if (db < da) return -1;
                return 0;
            }
        });
        String[] out = new String[alive.size()];
        return alive.toArray(out);
    }

    /** 调试/日志用：把当前顺序拼成 "edge>bing>youdao…" */
    public static String chainText(Context c, boolean toChinese) {
        StringBuilder b = new StringBuilder();
        for (String id : order(c, toChinese)) {
            if (b.length() > 0) b.append('>');
            b.append(id);
        }
        return b.toString();
    }
}
