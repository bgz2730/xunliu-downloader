package com.xunliu.downloader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 本地应用识别库：包名 → GitHub 仓库（owner/repo）。
 *
 * <p>移植自 GitApps v1.6.3（作者 lhjyxy99，GPL-3.0）的 recognition_db /
 * recognition_logic，**按 Java 重写**，只保留两条在本机就能算完的路径：
 * <ul>
 *   <li>本地库精确命中（assets/recognition_db.txt，2.30.162 换成 v3：13446 行 / 13231 唯一包名）：
 *       tier=auto 算「已识别」，tier=pending（同包名多仓）算「待确认」；
 *       pending 行若带签名指纹（SHA-256），用已安装 APK 的实际签名裁决唯一仓库；</li>
 *   <li>包名解析候选：io.github.owner.repo / com.github.owner.repo → 「待确认」，
 *       因为包名只能算线索，不能算证据。</li>
 * </ul>
 * 不联网、不外发，判定全在本机内存里（一次加载约 30~60ms，占 2MB 左右）。
 * 出处与许可见 assets/recognition_db.txt 头部注释。
 */
public final class Recognition {

    /** 一条识别结果。 */
    public static final class Hit {
        /** owner/repo（保留库里的原始大小写）。 */
        public final String full;
        /** auto / pending。 */
        public String tier;
        /** 是不是从包名解析出来的（库里没有这条）。 */
        public final boolean guessed;
        /** 库里给这条同包名候选配的签名指纹（SHA-256 大写，可能为空）。 */
        public final String fp;

        Hit(String full, String tier, boolean guessed) {
            this(full, tier, guessed, "");
        }

        Hit(String full, String tier, boolean guessed, String fp) {
            this.full = full;
            this.tier = tier == null ? "" : tier;
            this.guessed = guessed;
            this.fp = fp == null ? "" : fp;
        }

        /** 能不能直接当「已识别」用（不需要用户再确认）。 */
        public boolean auto() {
            return !guessed && "auto".equals(tier);
        }
    }

    /** 包名 → 「owner/repo\ttier;owner/repo\ttier」；一个包名多个仓库时用 ; 拼。 */
    private static final Map<String, String> MAP = new HashMap<>(16384);
    private static volatile boolean loaded = false;
    private static final Object LOCK = new Object();

    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private Recognition() {
    }

    /** 后台加载一次；加载完回主线程调 done（可空）。已经在加载/已加载就只挂回调。 */
    public static void warm(final Context c, final Runnable done) {
        if (loaded) {
            if (done != null) MAIN.post(done);
            return;
        }
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                ensure(c);
                if (done != null) MAIN.post(done);
            }
        });
    }

    /** 同步加载（调用方自己保证不在主线程）。已加载直接返回 true。 */
    public static boolean ensure(Context c) {
        if (loaded) return true;
        synchronized (LOCK) {
            if (loaded) return true;
            try {
                InputStream in = c.getAssets().open("recognition_db.txt");
                BufferedReader r = new BufferedReader(new InputStreamReader(in, "UTF-8"), 32768);
                String line;
                int n = 0;
                while ((line = r.readLine()) != null) {
                    if (line.isEmpty() || line.charAt(0) == '#') continue;
                    int a = line.indexOf('\t');
                    if (a <= 0) continue;
                    int b = line.indexOf('\t', a + 1);
                    if (b <= a + 1) continue;
                    String pkg = line.substring(0, a).trim();
                    String full = line.substring(a + 1, b).trim();
                    String rest = line.substring(b + 1);
                    // 2.30.162：v3 库有第 4 列（签名指纹）。旧代码整段当 tier，
                    // 结果 tier 变成 "auto\t<指纹>"，auto() 全部失配 —— 这里按 tab 再切一刀。
                    int c4 = rest.indexOf('\t');
                    String tier = (c4 < 0 ? rest : rest.substring(0, c4)).trim();
                    String fp = c4 < 0 ? "" : rest.substring(c4 + 1).trim();
                    if (pkg.isEmpty() || full.isEmpty()) continue;
                    String one = full + "\t" + tier + "\t" + fp;
                    String old = MAP.get(pkg);
                    if (old == null) {
                        MAP.put(pkg, one);
                    } else if (!old.contains(full + "\t")) {
                        MAP.put(pkg, old + ";" + one);
                    }
                    n++;
                }
                r.close();
                loaded = n > 100;
            } catch (Throwable t) {
                loaded = false;
            }
            return loaded;
        }
    }

    public static boolean ready() {
        return loaded;
    }

    public static int size() {
        return MAP.size();
    }

    /**
     * 查这个包名对应的仓库。
     * 返回空 = 库里没有、也解析不出（未识别）；返回多条 = 同包名多仓（待确认）。
     */
    public static List<Hit> lookup(Context c, String pkg) {
        List<Hit> out = new ArrayList<>(2);
        if (pkg == null || pkg.isEmpty()) return out;
        // 不在这里同步加载：调用方多半在 UI 线程，8952 行读进来会卡一帧。
        // 想查之前先 warm()，没热好就当「未识别」，热好后再重建一次界面。
        if (!loaded) return out;
        String v = MAP.get(pkg);
        if (v == null) v = MAP.get(pkg.toLowerCase(Locale.US));
        if (v != null) {
            for (String one : v.split(";")) {
                int t = one.indexOf('\t');
                if (t <= 0) continue;
                String full = one.substring(0, t).trim();
                String rest = one.substring(t + 1);
                int t2 = rest.indexOf('\t');
                String tier = (t2 < 0 ? rest : rest.substring(0, t2)).trim();
                String fp = t2 < 0 ? "" : rest.substring(t2 + 1).trim();
                if (full.isEmpty()) continue;
                boolean dup = false;
                for (Hit h : out) if (h.full.equalsIgnoreCase(full)) dup = true;
                if (!dup) out.add(new Hit(full, tier, false, fp));
            }
        }
        // 库里没有 → 看包名本身是不是 io.github.owner.repo 这种
        if (out.isEmpty()) {
            String[] g = guess(pkg);
            if (g != null) out.add(new Hit(g[0] + "/" + g[1], "pending", true));
        }
        return out;
    }

    /**
     * 2.30.162：同包名多仓时用签名指纹裁决。
     *
     * <p>库里 pending 行可能带签名 SHA-256：读已安装 APK 的实际签名、算哈希、和候选逐条比，
     * 命中就把那条提成 auto、其余降成 pending，用户不用再猜。
     * 只在「多条候选 + 至少一条带指纹」时做，读签名本身有开销。
     * 返回是否发生了裁决。
     */
    public static boolean refineBySignature(Context c, String pkg, List<Hit> hits) {
        if (hits == null || hits.size() < 2) return false;
        String want = null;
        for (Hit h : hits) if (h.fp != null && !h.fp.isEmpty()) { want = h.fp; break; }
        if (want == null) return false;
        String actual = signatureHex(c, pkg);
        if (actual == null || actual.isEmpty()) return false;
        boolean changed = false;
        for (Hit h : hits) {
            if (h.fp.isEmpty()) { h.tier = "pending"; continue; }
            if (h.fp.equalsIgnoreCase(actual)) { h.tier = "auto"; changed = true; }
            else h.tier = "pending";
        }
        return changed;
    }

    /** 已安装包的签名 SHA-256（大写无分隔）；读不到返回空串。 */
    private static String signatureHex(Context c, String pkg) {
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager()
                    .getPackageInfo(pkg, android.content.pm.PackageManager.GET_SIGNATURES);
            if (pi == null || pi.signatures == null || pi.signatures.length == 0) return "";
            java.security.MessageDigest md = java.security.MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(pi.signatures[0].toByteArray());
            StringBuilder sb = new StringBuilder(d.length * 2);
            for (byte x : d) sb.append(String.format(Locale.US, "%02X", x));
            return sb.toString();
        } catch (Throwable t) {
            return "";
        }
    }

    /**
     * 包名解析候选：io.github.owner.repo / com.github.owner.repo。
     *
     * <p>三段式（com.github.repo）没有 owner，不解析；官方 GitHub 客户端
     * （com.github.android）排除，免得把它认成「某个人的仓库」。
     * 返回 {owner, repo}，解析不出返回 null。
     */
    public static String[] guess(String pkg) {
        if (pkg == null) return null;
        String[] s = pkg.split("\\.");
        if (s.length < 4) return null;
        String top = s[0].toLowerCase(Locale.US);
        String gh = s[1].toLowerCase(Locale.US);
        if (!"github".equals(gh)) return null;
        if (!"io".equals(top) && !"com".equals(top)) return null;
        String owner = s[2];
        String repo = s[3];
        if (owner.isEmpty() || repo.isEmpty()) return null;
        if ("com".equals(top) && "android".equals(owner.toLowerCase(Locale.US))) return null;
        return new String[]{owner, repo};
    }

    /** 这个包名「像不像」来自 GitHub（库里有 / 包名带 github 段）。 */
    public static boolean likelyFromGithub(Context c, String pkg) {
        if (!lookup(c, pkg).isEmpty()) return true;
        if (pkg == null) return false;
        String low = pkg.toLowerCase(Locale.US);
        return low.contains(".github.") || low.startsWith("github.");
    }

    // ------------------------------------------------------------------ 判定（移植 GitApps recognition_logic）

    /** 一个包名的判定结果：auto 直接认 / pending 要你确认 / none 不认识。 */
    public static final class Verdict {
        /** auto / pending / none。 */
        public String tier = "none";
        /** 最佳候选仓库 owner/repo（none 时为空）。 */
        public String full = "";
        /** 加权分 0~1（给「为什么这么判」用，不显示分数）。 */
        public double score = 0;
        /** 一句话理由。 */
        public String why = "";
        /** 全部候选（待确认时列给用户挑）。 */
        public final List<Hit> hits = new ArrayList<>();
    }

    /** 通用包名段：这些段出现不代表作者/仓库名，不做佐证。 */
    private static final Set<String> GENERIC = new LinkedHashSet<>(java.util.Arrays.asList(
            "com", "org", "io", "net", "cn", "app", "apps", "android", "mobile",
            "client", "lite", "pro", "free", "github", "www"));

    private static final java.util.regex.Pattern NOISE =
            java.util.regex.Pattern.compile("[-_.\\s]");

    private static String norm(String s) {
        if (s == null) return "";
        return NOISE.matcher(s.toLowerCase(Locale.US)).replaceAll("");
    }

    /** 只差一个字符（GitApps 用编辑距离 1 给微弱的拼写佐证）。 */
    private static boolean edit1(String a, String b) {
        if (a == null || b == null) return false;
        int la = a.length(), lb = b.length();
        if (Math.abs(la - lb) > 1) return false;
        if (la == lb) {
            int diff = 0;
            for (int i = 0; i < la; i++) if (a.charAt(i) != b.charAt(i)) diff++;
            return diff == 1;
        }
        String longer = la > lb ? a : b, shorter = la > lb ? b : a;
        int i = 0, j = 0, skip = 0;
        while (i < longer.length() && j < shorter.length()) {
            if (longer.charAt(i) == shorter.charAt(j)) { i++; j++; }
            else { i++; skip++; if (skip > 1) return false; }
        }
        return true;
    }

    /**
     * 本地加权（照 GitApps 的 localBoost，只保留纯本地能算的项）：
     * 包名尾段 == 仓库名、带通用后缀（xxx_app）剥掉后相等、作者段出现在包名里、
     * 应用名 == 仓库名、应用名包含仓库名、尾段与仓库名只差一个字符。
     * 上限 0.45 —— 加权永远推不出「确定」，只能把候选往前排。
     */
    private static double localBoost(String pkg, String label, String full) {
        String[] parts = full.split("/");
        if (parts.length < 2) return 0;
        String owner = norm(parts[0]), repo = norm(parts[1]);
        if (repo.isEmpty()) return 0;
        String[] seg = pkg.toLowerCase(Locale.US).split("\\.");
        String tail = seg.length > 0 ? norm(seg[seg.length - 1]) : "";
        String lab = norm(label == null ? "" : label);
        double b = 0;
        if (tail.equals(repo)) {
            b += 0.25;
        } else {
            for (String suf : new String[]{"app", "android", "client", "mobile", "lite", "pro", "free"}) {
                if (tail.length() > suf.length() && tail.endsWith(suf)
                        && tail.substring(0, tail.length() - suf.length()).equals(repo)) {
                    b += 0.22;
                    break;
                }
            }
        }
        if (owner.length() >= 2 && !GENERIC.contains(owner)) {
            boolean inSeg = false;
            for (String s : seg) if (norm(s).equals(owner)) inSeg = true;
            if (inSeg) b += 0.12;
        }
        if (!lab.isEmpty() && lab.equals(repo)) {
            b += 0.15;
        } else if (!lab.isEmpty() && repo.length() >= 4 && lab.contains(repo)) {
            b += 0.05;
        }
        if (tail.length() >= 5 && repo.length() >= 5 && !tail.equals(repo) && edit1(tail, repo)) {
            b += 0.08;
        }
        return Math.min(b, 0.45);
    }

    /** 强证据：库精确命中；或包名「尾段=仓库名」且（作者段命中 或 应用名=仓库名）双精确。 */
    private static boolean strongEvidence(String pkg, String label, Hit h) {
        if (!h.guessed && "auto".equals(h.tier)) return true;
        String[] parts = h.full.split("/");
        if (parts.length < 2) return false;
        String owner = norm(parts[0]), repo = norm(parts[1]);
        String[] seg = pkg.toLowerCase(Locale.US).split("\\.");
        String tail = seg.length > 0 ? norm(seg[seg.length - 1]) : "";
        boolean tailHit = !repo.isEmpty() && tail.equals(repo);
        if (!tailHit) return false;
        boolean authorHit = false;
        if (owner.length() >= 2 && !GENERIC.contains(owner)) {
            for (int i = 0; i < seg.length - 1; i++) {
                if (norm(seg[i]).equals(owner)) { authorHit = true; break; }
            }
        }
        boolean labelHit = norm(label == null ? "" : label).equals(repo) && !repo.isEmpty();
        return authorHit || labelHit;
    }

    /** 候选基础分：库 auto 0.90 / 库 pending 0.55 / 包名解析 0.58（照 GitApps 的档位）。 */
    private static double baseOf(Hit h) {
        if (h.guessed) return 0.58;
        return "auto".equals(h.tier) ? 0.90 : 0.55;
    }

    /**
     * 判定一个本机应用对应哪个仓库（全本地，不外发）。
     *
     * 阈值照 GitApps v1.6.3 的 verdictFor：强证据且领先第二名 ≥0.05 → auto；
     * 加权 ≥0.65 且（无第二名 / 领先 ≥0.08 / ≥0.85）→ auto；原始库分 ≥0.55 且领先 ≥0.25 → auto；
     * 其余 ≥0.40 或有多候选 → pending（让你点一下确认）；再低 → none。
     * 包名解析出来的候选（guessed）没有名称/包名双精确佐证时，最高只到 pending。
     */
    public static Verdict judge(Context c, String pkg, String label) {
        Verdict v = new Verdict();
        if (pkg == null || pkg.isEmpty() || !loaded) return v;
        List<Hit> hits = lookup(c, pkg);
        if (hits.isEmpty()) {
            v.why = "识别库里没有这个包名";
            return v;
        }
        v.hits.addAll(hits);
        double best = -1, second = -1;
        Hit bestHit = null;
        for (Hit h : hits) {
            double s = baseOf(h) + localBoost(pkg, label, h.full);
            if (s > best) {
                if (bestHit != null) second = best;
                best = s;
                bestHit = h;
            } else if (s > second) {
                second = s;
            }
        }
        if (bestHit == null) return v;
        v.full = bestHit.full;
        v.score = best;
        boolean strong = strongEvidence(pkg, label, bestHit);
        boolean lead05 = second < 0 || best - second >= 0.05;
        boolean lead08 = second < 0 || best - second >= 0.08;
        boolean auto = strong ? lead05
                : (best >= 0.65 && (lead08 || best >= 0.85))
                || (baseOf(bestHit) >= 0.55 && (second < 0 || best - second >= 0.25));
        if (bestHit.guessed && !strong) auto = false;      // 包名只能算线索，不单独自动
        if (auto) {
            v.tier = "auto";
            v.why = bestHit.guessed ? "包名解析 + 名称/包名佐证" : "识别库精确命中";
        } else if (best >= 0.40 || hits.size() > 1) {
            v.tier = "pending";
            v.why = hits.size() > 1 ? "同包名有 " + hits.size() + " 个候选，需要你确认"
                    : (bestHit.guessed ? "包名像 io.github.x.y，但缺名称佐证"
                    : "识别库里只有弱线索");
        } else {
            v.tier = "none";
            v.full = "";
            v.why = "线索太弱，没敢当成这个仓库";
        }
        return v;
    }

    /** 去重后的仓库列表（应用库用来批量查更新）。 */
    public static Set<String> reposOf(List<Hit> hits) {
        Set<String> out = new LinkedHashSet<>();
        for (Hit h : hits) out.add(h.full);
        return out;
    }
}
