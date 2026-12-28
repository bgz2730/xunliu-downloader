package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 关注列表（本地）。关注的每条记录除了仓库名，还会记：
 * · pkg / verName —— 这个仓库的安装包包名、当时下的版本（下过 APK 就自动从安装包里读出来）
 * · tag / latestTag —— 关注时见到的版本 与 最近一次检查到的版本
 * 这样「作者发新版 → 判断本机是否装了同包名的旧版 → 显示更新」才成立。
 */
public final class Follows {

    private static final String KEY = "follows";

    private Follows() {
    }

    public static class Item {
        public String full = "";
        public String name = "";
        public String owner = "";
        public String desc = "";
        public String avatar = "";
        public String tag = "";          // 关注时看到的最新 tag
        public String pkg = "";          // 安装包包名（下载 APK 后自动学到）
        public String verName = "";      // 学到的远程版本名
        public String latestTag = "";    // 最近检查到的最新 tag
        public String latestVer = "";
        public String kind = "";      // APK / IPA / 其他：关注时就分好类，关注页可以按类型筛
        public long ts = 0;

        public Repo repo() {
            Repo r = Repo.of(full, desc);
            if (!TextUtils.isEmpty(name)) r.name = name;
            if (!TextUtils.isEmpty(owner)) r.owner = owner;
            if (!TextUtils.isEmpty(avatar)) r.avatarUrl = avatar;
            r.curated = false;
            return r;
        }

        /** 本机装着的版本名，没装返回空。 */
        public String installed(Context c) {
            if (TextUtils.isEmpty(pkg)) return "";
            try {
                PackageManager pm = c.getPackageManager();
                PackageInfo pi = pm.getPackageInfo(pkg, 0);
                return pi.versionName == null ? "" : pi.versionName;
            } catch (Throwable e) {
                return "";
            }
        }

        /** 远程最新版本：优先检查结果，其次关注时记的 tag。 */
        public String remote() {
            if (!TextUtils.isEmpty(latestVer)) return latestVer;
            return Ver.of(tag);
        }

        /** 有更新：装了同包名，且远程版本与本机不一致（作者版更高）。 */
        public boolean hasUpdate(Context c) {
            String ins = installed(c);
            if (ins.isEmpty()) return false;
            String rem = remote();
            if (rem.isEmpty()) return false;
            try {
                return Ver.cmp(rem, ins) > 0;
            } catch (Throwable e) {
                return false;
            }
        }

        /** 本机版本比作者最新还高（自己装了 beta 之类）。 */
        public boolean newerLocal(Context c) {
            String ins = installed(c);
            if (ins.isEmpty()) return false;
            String rem = remote();
            if (rem.isEmpty()) return false;
            try {
                return Ver.cmp(rem, ins) < 0;
            } catch (Throwable e) {
                return false;
            }
        }

        JSONObject toJson() {
            try {
                JSONObject o = new JSONObject();
                o.put("full", full);
                o.put("name", name);
                o.put("owner", owner);
                o.put("desc", desc);
                o.put("avatar", avatar);
                o.put("tag", tag);
                o.put("pkg", pkg);
                o.put("verName", verName);
                o.put("latestTag", latestTag);
                o.put("latestVer", latestVer);
                o.put("kind", kind);
                o.put("ts", ts);
                return o;
            } catch (Exception e) {
                return new JSONObject();
            }
        }

        static Item from(JSONObject o) {
            Item it = new Item();
            it.full = o.optString("full");
            it.name = o.optString("name");
            it.owner = o.optString("owner");
            it.desc = o.optString("desc");
            it.avatar = o.optString("avatar");
            it.tag = o.optString("tag");
            it.pkg = o.optString("pkg");
            it.verName = o.optString("verName");
            it.latestTag = o.optString("latestTag");
            it.latestVer = o.optString("latestVer");
            it.kind = o.optString("kind");
            it.ts = o.optLong("ts");
            if (TextUtils.isEmpty(it.name) || TextUtils.isEmpty(it.owner)) {
                int i = it.full.indexOf('/');
                if (i > 0) {
                    if (TextUtils.isEmpty(it.owner)) it.owner = it.full.substring(0, i);
                    if (TextUtils.isEmpty(it.name)) it.name = it.full.substring(i + 1);
                }
            }
            return it;
        }
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences("xunliu_prefs", Context.MODE_PRIVATE);
    }

    /**
     * 「我的关注」跟着软件里登录的 GitHub 账号走：
     *  · 登录 A 账号 → 只看到 A 关注的那批资源；
     *  · 换 B 账号 → 列表换成 B 自己的（各自一份，互不串）；
     *  · 退出登录 → 列表清空（数据仍按账号留在本地，重新登录同一个账号就回来）。
     * 包名记忆（pkg_memo）不跟着账号走：它描述的是「这台机器装了什么」，跟谁登录无关。
     */
    private static String acct(Context c) {
        try {
            String u = GithubApi.user(c.getApplicationContext());
            if (u != null && !u.trim().isEmpty()) return u.trim().toLowerCase(Locale.US);
        } catch (Throwable ignored) {
        }
        return "";
    }

    private static String storeKey(Context c) {
        String a = acct(c);
        SharedPreferences p = sp(c);
        if (!a.isEmpty()) {
            // 老版本只有一份全局关注：第一次登录时搬到当前账号下，避免升级后「关注全没了」
            String legacy = p.getString(KEY, "");
            String key = KEY + "@" + a;
            if (!p.contains(key) && legacy != null && !legacy.isEmpty()) {
                p.edit().putString(key, legacy).remove(KEY).apply();
            }
            // 未登录时攒的关注，也一起并进来（并完清掉，退出登录才能真的空）
            String local = p.getString(KEY + "@local", "");
            if (local != null && !local.isEmpty()) {
                try {
                    org.json.JSONArray a1 = new org.json.JSONArray(p.getString(key, "[]"));
                    org.json.JSONArray a2 = new org.json.JSONArray(local);
                    java.util.HashSet<String> have = new java.util.HashSet<>();
                    for (int i = 0; i < a1.length(); i++) {
                        have.add(a1.optJSONObject(i) == null ? "" : a1.optJSONObject(i).optString("full"));
                    }
                    for (int i = 0; i < a2.length(); i++) {
                        org.json.JSONObject o = a2.optJSONObject(i);
                        if (o == null) continue;
                        if (have.contains(o.optString("full"))) continue;
                        a1.put(o);
                    }
                    p.edit().putString(key, a1.toString()).remove(KEY + "@local").apply();
                } catch (Throwable ignored) {
                    p.edit().putString(key, local).remove(KEY + "@local").apply();
                }
            }
            return key;
        }
        return KEY + "@local";
    }

    public static List<Item> all(Context c) {
        List<Item> out = new ArrayList<>();
        String raw = sp(c).getString(storeKey(c), "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) {
                JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Item it = Item.from(o);
                if (!it.full.isEmpty()) out.add(it);
            }
        } catch (Exception ignored) {
        }
        return out;
    }

    public static void save(Context c, List<Item> list) {
        JSONArray arr = new JSONArray();
        for (Item it : list) arr.put(it.toJson());
        sp(c).edit().putString(storeKey(c), arr.toString()).apply();
    }

    public static Item find(Context c, String full) {
        for (Item it : all(c)) {
            if (it.full.equalsIgnoreCase(full)) return it;
        }
        return null;
    }

    public static boolean is(Context c, String full) {
        return find(c, full) != null;
    }

    public static boolean toggle(Context c, Repo r, String tag) {
        return toggle(c, r, tag, "");
    }

    public static boolean toggle(Context c, Repo r, String tag, String kind) {
        List<Item> list = all(c);
        for (int i = 0; i < list.size(); i++) {
            if (list.get(i).full.equalsIgnoreCase(r.fullName)) {
                list.remove(i);
                save(c, list);
                com.xunliu.downloader.log.Logx.i(com.xunliu.downloader.log.Logx.UX,
                        "follow.off", "取消关注 " + r.fullName);
                return false;
            }
        }
        com.xunliu.downloader.log.Logx.i(com.xunliu.downloader.log.Logx.UX,
                "follow.on", "关注 " + r.fullName);
        Auth.count(c, "follow");   // 账号统计：关注动作 +1（取关不计）
        Item it = new Item();
        it.full = r.fullName;
        it.name = r.name;
        it.owner = r.owner;
        it.desc = r.desc == null ? "" : r.desc;
        it.avatar = r.avatarUrl;
        it.tag = TextUtils.isEmpty(tag) ? "" : tag;
        it.latestTag = it.tag;
        it.latestVer = Ver.of(tag);
        it.kind = kind == null ? "" : kind;
        it.ts = System.currentTimeMillis();
        Item old = find(c, r.fullName);   // 取消后重关，沿用学到的包名
        if (old != null && !TextUtils.isEmpty(old.pkg)) it.pkg = old.pkg;
        String memo = memoGet(c, r.fullName);   // 先下载后关注也能接上
        if (TextUtils.isEmpty(it.pkg) && !TextUtils.isEmpty(memo)) {
            String[] parts = memo.split("\\|", -1);
            it.pkg = parts[0];
            it.verName = parts.length > 1 ? parts[1] : "";
        }
        list.add(0, it);
        save(c, list);
        return true;
    }

    /** 改关注类型：全部 / APK / IPA。 */
    public static void setKind(Context c, String full, String kind) {
        List<Item> list = all(c);
        for (Item it : list) {
            if (it.full.equalsIgnoreCase(full)) it.kind = kind == null ? "" : kind;
        }
        save(c, list);
    }

    public static void remove(Context c, String full) {
        List<Item> list = all(c);
        for (int i = list.size() - 1; i >= 0; i--) {
            if (list.get(i).full.equalsIgnoreCase(full)) list.remove(i);
        }
        save(c, list);
    }

    /** 检查结果回写：最新 tag / 版本。 */
    public static void markLatest(Context c, String full, String tag) {
        List<Item> list = all(c);
        for (Item it : list) {
            if (it.full.equalsIgnoreCase(full)) {
                it.latestTag = tag == null ? "" : tag;
                it.latestVer = Ver.of(tag);
            }
        }
        save(c, list);
    }

    // ------------------------------------------------------------ 包名记忆（仓库 → 包名|版本）

    private static String memoGet(Context c, String full) {
        String raw = sp(c).getString("pkg_memo", "");
        if (raw == null || raw.isEmpty()) return "";
        try {
            JSONObject o = new JSONObject(raw);
            return o.optString(full, "");
        } catch (Exception e) {
            return "";
        }
    }

    public static String memoPkg(Context c, String full) {
        return memoGet(c, full);
    }

    private static void memoPut(Context c, String full, String pkg, String ver) {
        if (TextUtils.isEmpty(full) || TextUtils.isEmpty(pkg)) return;
        try {
            String raw = sp(c).getString("pkg_memo", "");
            JSONObject o = raw == null || raw.isEmpty() ? new JSONObject() : new JSONObject(raw);
            o.put(full, pkg + "|" + (ver == null ? "" : ver));
            sp(c).edit().putString("pkg_memo", o.toString()).apply();
        } catch (Exception ignored) {
        }
    }

    /** 下载完成时立刻记一次：任务随后会被「自动清空」删掉，晚了就读不到了。 */
    public static void learnFromFile(Context c, String full, String path) {
        if (TextUtils.isEmpty(full) || TextUtils.isEmpty(path)) return;
        if (!path.toLowerCase().endsWith(".apk")) return;
        String[] info = apkInfo(c, path);
        if (info == null || TextUtils.isEmpty(info[0])) return;
        memoPut(c, full, info[0], info[1]);
        learnPkg(c, full, info[0], info[1]);
        PkgIndex.set(c, full, info[0], "apk");
    }

    /** 从下载链接里认出仓库全名：github.com/owner/repo/releases/download/… */
    public static String repoOf(String url) {
        if (url == null) return "";
        try {
            Matcher m = GH.matcher(url);
            if (m.find()) return m.group(1) + "/" + m.group(2);
        } catch (Throwable ignored) {
        }
        return "";
    }

    /**
     * 清掉「自动记忆」的仓库=包名 映射（pkg_memo 与关注项上的 pkg 字段）。
     * 早期版本的宽匹配可能把不相干的应用记到某个仓库头上，导致一直是错的「已装 vX」；
     * 清一次之后重新按当前规则识别，用户也可再手动指定。
     */
    public static void clearLearnedPkg(Context c) {
        try {
            sp(c).edit().remove("pkg_memo").apply();
            java.util.List<String> keep = new java.util.ArrayList<>();
            for (Item it : all(c)) {
                if ("manual".equals(PkgIndex.src(c, it.full))) keep.add(it.full);
            }
            PkgIndex.clearAll(c);
            for (String f : keep) {
                String pkg = "";
                for (Item it : all(c)) if (it.full.equalsIgnoreCase(f)) pkg = it.pkg;
                if (!TextUtils.isEmpty(pkg)) PkgIndex.set(c, f, pkg, "manual");
            }
            List<Item> list = all(c);
            for (Item it : list) {
                it.pkg = "";
                it.verName = "";
            }
            save(c, list);
            Detect.invalidate();
        } catch (Throwable ignored) {
        }
    }

    /** 手动确认「这个仓库 = 这个包名」：一次确认，以后都走精确查询。 */
    public static void bind(Context c, String full, String pkg) {
        if (TextUtils.isEmpty(full) || TextUtils.isEmpty(pkg)) return;
        String ver = "";
        try {
            android.content.pm.PackageInfo pi = c.getPackageManager().getPackageInfo(pkg, 0);
            ver = pi.versionName == null ? "" : pi.versionName;
        } catch (Throwable ignored) {
        }
        memoPut(c, full, pkg, ver);
        learnPkg(c, full, pkg, ver);
        PkgIndex.set(c, full, pkg, "manual");
        Detect.invalidate();
    }

    /** 学到某个仓库的安装包包名与版本（下过它的 APK 才有）。 */
    public static void learnPkg(Context c, String full, String pkg, String verName) {
        if (TextUtils.isEmpty(full) || TextUtils.isEmpty(pkg)) return;
        List<Item> list = all(c);
        boolean changed = false;
        for (Item it : list) {
            if (it.full.equalsIgnoreCase(full)) {
                it.pkg = pkg;
                it.verName = verName == null ? "" : verName;
                changed = true;
            }
        }
        if (changed) save(c, list);
    }

    private static final Pattern GH = Pattern.compile(
            "github\\.com/([^/]+)/([^/]+)/releases/download/([^/]+)/");

    /**
     * 扫描已完成的下载任务：凡是 release 里下的 APK，就把包名/版本读出来记到这个仓库名下。
     * 这样用户「在这个 app 里下过一次」，后续就能判断本机装没装、版本比它高不高。
     */
    public static void learn(Context c) {
        try {
            List<Task> tasks = DownloadEngine.get(c).getTasks();
            for (Task t : tasks) {
                if (t.status != Task.DONE) continue;
                String p = t.path;
                if (p == null || !p.toLowerCase().endsWith(".apk")) continue;
                // 1) 任务里直接记了仓库（新版本都是这样，镜像链接也不影响）
                String full = t.repo == null ? "" : t.repo.trim();
                // 2) 老任务没有：从原始 URL 反推
                if (TextUtils.isEmpty(full)) {
                    full = repoOf(!TextUtils.isEmpty(t.sourceUrl) ? t.sourceUrl : t.url);
                }
                if (TextUtils.isEmpty(full)) continue;
                learnFromFile(c, full, p);
            }
            // 任务被「自动清空」删掉之后，还能从下载目录里的 APK 补学：
            // 用文件名里的仓库名去对（fruitframe-1.1.0-cover.apk ↔ FruitFrame）
            List<Item> items = all(c);
            java.io.File dir = DownloadEngine.get(c).downloadDir();
            java.io.File[] files = dir == null ? null : dir.listFiles();
            if (files != null) {
                for (Item it : items) {
                    if (!TextUtils.isEmpty(it.pkg)) continue;
                    String key = it.name == null ? "" : it.name.toLowerCase().replaceAll("[^a-z0-9]", "");
                    if (key.length() < 5) continue;
                    for (java.io.File f : files) {
                        String n = f.getName().toLowerCase();
                        if (!n.endsWith(".apk") || !n.replaceAll("[^a-z0-9]", "").contains(key)) continue;
                        String[] info = apkInfo(c, f.getAbsolutePath());
                        if (info == null || TextUtils.isEmpty(info[0])) continue;
                        memoPut(c, it.full, info[0], info[1]);
                        learnPkg(c, it.full, info[0], info[1]);
                        break;
                    }
                }
            }
            // 记忆表里已有的，直接回填到关注记录
            for (Item it : items) {
                if (!TextUtils.isEmpty(it.pkg)) continue;
                String memo = memoGet(c, it.full);
                if (TextUtils.isEmpty(memo)) continue;
                String[] parts = memo.split("\\|", -1);
                learnPkg(c, it.full, parts[0], parts.length > 1 ? parts[1] : "");
            }
            // 最后一道：文件名认不出来时，读安装包里的「应用名」去对关注项。
            // 例：下载到 Jiuzhou-v6.10.14.apk，应用名「九号调试」，仓库叫 NinebotDebug —— 名字对不上，
            // 但应用名和仓库名有同一个主干词时就能补上，从而正确显示「本机已安装」。
            if (files != null) {
                for (java.io.File f : files) {
                    String n = f.getName().toLowerCase();
                    if (!n.endsWith(".apk")) continue;
                    String[] info = apkInfo(c, f.getAbsolutePath());
                    if (info == null || TextUtils.isEmpty(info[0]) || info.length < 3) continue;
                    String label = Detect.norm(info[2]);
                    if (label.isEmpty()) continue;
                    for (Item it : items) {
                        if (!TextUtils.isEmpty(it.pkg)) continue;
                        String key = Detect.norm(it.name);
                        if (key.isEmpty()) continue;
                        boolean same = label.equals(key)
                                || (label.length() >= 4 && key.contains(label))
                                || (key.length() >= 4 && label.contains(key));
                        if (!same) continue;
                        memoPut(c, it.full, info[0], info[1]);
                        learnPkg(c, it.full, info[0], info[1]);
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * APK 解析缓存：同一个文件（路径 + 大小 + 修改时间不变）只解析一次。
     *
     * 为什么必须缓存：getPackageArchiveInfo 内部要起 PackageParser2，每次解析都会 binder 调
     * PermissionManager.getSplitPermissions —— 2.20.5 日志里「主线程单条消息 337ms」的栈就是它
     * （onResume → UpdateWatch.round → check → Follows.learn → apkInfo）。现在一手交给后台线程，
     * 二手把结果缓存住，刷新一次不该重复解析十几个 APK。
     */
    private static final java.util.concurrent.ConcurrentHashMap<String, String[]> APK_CACHE =
            new java.util.concurrent.ConcurrentHashMap<>();
    private static final java.util.concurrent.ConcurrentHashMap<String, String> APK_KEYS =
            new java.util.concurrent.ConcurrentHashMap<>();

    /** 从本地 APK 文件读包名、版本名、应用名：{packageName, versionName, label}。 */
    public static String[] apkInfo(Context c, String path) {
        if (path == null) return null;
        String stamp = null;
        try {
            java.io.File f = new java.io.File(path);
            stamp = path + "|" + f.length() + "|" + f.lastModified();
            String old = APK_KEYS.get(path);
            if (stamp.equals(old)) {
                String[] hit = APK_CACHE.get(path);
                if (hit != null) return hit;
            }
        } catch (Throwable ignored) {
        }
        String[] out = apkInfo0(c, path);
        if (out != null && stamp != null) {
            if (APK_KEYS.size() > 200) {
                APK_KEYS.clear();
                APK_CACHE.clear();
            }
            APK_KEYS.put(path, stamp);
            APK_CACHE.put(path, out);
        }
        return out;
    }

    private static String[] apkInfo0(Context c, String path) {
        try {
            PackageManager pm = c.getPackageManager();
            PackageInfo pi = pm.getPackageArchiveInfo(path, 0);
            if (pi == null) return null;
            String label = "";
            try {
                if (pi.applicationInfo != null) {
                    pi.applicationInfo.sourceDir = path;
                    pi.applicationInfo.publicSourceDir = path;
                    label = String.valueOf(pm.getApplicationLabel(pi.applicationInfo));
                }
            } catch (Throwable ignored) {
            }
            return new String[]{pi.packageName, pi.versionName == null ? "" : pi.versionName, label};
        } catch (Throwable e) {
            return null;
        }
    }
}
