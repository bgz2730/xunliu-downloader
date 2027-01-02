package com.xunliu.downloader;

import android.content.Context;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 在线更新。两条通道，优先官方：
 * ① 官方通道：GitHub 官方 REST API（api.github.com）+ 官方 Release 产物。
 *    仓库里的 github-actions[bot] 编译成功后自动发布 Release（含 APK 与 update.json），
 *    软件读 /repos/{owner}/{repo}/releases/latest 即可。
 * ② 备用通道：自建 update.json（官方不可达时兜底）。
 *
 * update.json 格式：
 * { "versionCode": 5, "versionName": "1.2.2",
 *   "url": "https://xxx/xunliu-1.2.2.apk",
 *   "note": "修了什么什么" }
 */
public final class UpdateChecker {

    public static class Info {
        public int versionCode;
        public String versionName = "";
        public String url = "";
        public String note = "";
        public String channel = "";   // 本次走的是哪条通道
        public String htmlUrl = "";   // Release 页面地址（没有 APK 资产时引导用户去这里）
        public long size = 0;         // APK 资产字节数（0 = 不知道，校验时跳过大小比对）
        public String apkName = "";   // 选中的 APK 资产文件名
        /** true = versionCode 来自 Release 正文的 "versionCode: N"（比 tag 折算法可信）。 */
        public boolean codeFromBody = false;
        /**
         * true = 这次更新是强制的：弹窗不可关闭、没有「稍后」、勾不了「忽略本次更新」。
         * 来源是 Release 正文里的标记行（force=1 / force:true）或「强制更新」这四个字。
         */
        public boolean force = false;
    }

    public interface Callback {
        void onResult(Info info, String error);
    }

    /** 官方通道入口：GitHub 官方 API 域名。 */
    private static final String API = "https://api.github.com";
    private static final String PREF = "xunliu_update";
    private static final ExecutorService POOL = Executors.newSingleThreadExecutor();
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private UpdateChecker() {
    }

    public static String url(Context c) {
        String s = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("url", "");
        if (s == null || s.trim().isEmpty()) return AppConfig.UPDATE_URL;
        return s.trim();
    }

    public static void setUrl(Context c, String url) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("url", url == null ? "" : url.trim()).apply();
    }

    /** 官方通道仓库，形如 owner/repo；为空则只走 update.json。 */
    /**
     * 绑定的官方仓库：本机存过的优先，没有就回落到 {@link AppConfig#SELF_REPO}。
     * 于是「出厂即绑定自己的仓库」，用户不需要在设置里填任何东西就能收到更新。
     */
    public static String repo(Context c) {
        String s = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("repo", "");
        s = s == null ? "" : s.trim();
        return s.isEmpty() ? AppConfig.SELF_REPO : s;
    }

    public static void setRepo(Context c, String repo) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("repo", repo == null ? "" : repo.trim()).apply();
    }

    /**
     * 查一次：官方通道（GitHub Releases）优先，自建 update.json 兜底。
     *
     * <p><b>2.16.6 的改动</b>：官方通道不再自己 new HttpURLConnection，
     * 改走 {@link GithubClient#api} —— 那条链路已经带了「api.github.com + api.kkgithub.com 竞速」、
     * 12 小时接口缓存、限流保护和 Token。国内直连 api.github.com 常年超时，
     * 以前「检查更新一直转圈」就是这个原因；现在备用接口一起发车，谁先回合法 JSON 就用谁。
     */
    /** 单次检查的总预算：8 秒。超了就当作失败（静默），绝不一直转圈。 */
    private static final long TIMEOUT_MS = 8000;

    public static void check(final Context ctx, final Callback cb) {
        final String addr = url(ctx);
        final String repo = repo(ctx);
        final Context app = ctx.getApplicationContext();
        // 一次 check 只回调一次：网络先回、超时先到，后到的那个直接丢掉
        final java.util.concurrent.atomic.AtomicBoolean done =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final Callback once = new Callback() {
            @Override
            public void onResult(Info info, String error) {
                if (!done.compareAndSet(false, true)) return;
                cb.onResult(info, error);
            }
        };
        final Runnable[] timeout = new Runnable[1];
        timeout[0] = new Runnable() {
            @Override
            public void run() {
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        once.onResult(null, "检查更新超时（" + (TIMEOUT_MS / 1000) + " 秒）");
                    }
                });
            }
        };
        MAIN.postDelayed(timeout[0], TIMEOUT_MS);
        // 2.30.429：先走自己主机（gitapp.dada.im/dl/info.json），拿不到再回落 GitHub 官方通道 / update.json
        if (AppConfig.SELF_UPDATE_URL != null && !AppConfig.SELF_UPDATE_URL.trim().isEmpty()) {
            POOL.execute(new Runnable() {
                @Override
                public void run() {
                    Info info = null;
                    String err = null;
                    try {
                        info = fetchSelf();
                    } catch (Exception e) {
                        err = msg(e);
                    }
                    final Info fi = info;
                    final String fe = err;
                    MAIN.post(new Runnable() {
                        @Override
                        public void run() {
                            if (fi != null) {
                                MAIN.removeCallbacks(timeout[0]);
                                once.onResult(fi, null);
                            } else {
                                githubOrFallback(app, addr, repo, "官网通道：" + (fe == null ? "无数据" : fe), once, timeout[0]);
                            }
                        }
                    });
                }
            });
            return;
        }
        githubOrFallback(app, addr, repo, null, once, timeout[0]);
    }

    /** 原有的 GitHub 官方通道 + update.json 兜底，整段搬到这里供回落调用。 */
    private static void githubOrFallback(final Context app, final String addr, final String repo,
                                        final String whyPrefix, final Callback once, final Runnable timeout) {
        if (!repo.isEmpty()) {
            GithubClient.api("/repos/" + repo + "/releases/latest",
                    new GithubClient.Callback<String>() {
                        @Override
                        public void onResult(String body, String error) {
                            if (body != null) {
                                try {
                                    final Info info = parseOfficial(app, repo, body);
                                    MAIN.post(new Runnable() {
                                        @Override
                                        public void run() {
                                            MAIN.removeCallbacks(timeout);
                                            once.onResult(info, null);
                                        }
                                    });
                                    return;
                                } catch (Exception e) {
                                    error = "官方通道：" + msg(e);
                                }
                            }
                            fallback(app, addr, (whyPrefix != null ? whyPrefix + "；" : "") + error, once);
                        }
                    });
            return;
        }
        fallback(app, addr, (whyPrefix != null ? whyPrefix + "；" : "") + "还没配置更新通道", once);
    }

    /** 自托管通道：GET gitapp.dada.im/dl/info.json，格式来自 dl_upload.php。 */
    private static Info fetchSelf() throws Exception {
        String body = fetchText(AppConfig.SELF_UPDATE_URL);
        JSONObject o = new JSONObject(body);
        if (o.has("err")) throw new Exception("info.json 报错：" + o.optString("err"));
        Info info = new Info();
        info.versionCode = o.optInt("versionCode", 0);
        if (info.versionCode <= 0) throw new Exception("info.json 缺少 versionCode");
        info.versionName = o.optString("versionName", "");
        info.size = o.optLong("size", 0);
        String u = o.optString("url", "");
        if (u == null || u.trim().isEmpty()) u = AppConfig.SELF_APK_URL;
        info.url = u.trim();
        info.apkName = "xunliu-latest.apk";
        info.note = o.optString("note", "");
        info.force = o.optBoolean("force", false);
        String sha = o.optString("sha256", "");
        if (sha != null && !sha.isEmpty() && !info.note.toLowerCase(java.util.Locale.US).contains("sha256")) {
            info.note = (info.note.trim().isEmpty() ? "" : info.note.trim() + "\n") + "sha256: " + sha;
        }
        info.htmlUrl = "https://gitapp.dada.im/";
        info.codeFromBody = true;            // 官网 info.json 的 versionCode 是构建时写进去的真值
        info.channel = "官网直连 · gitapp.dada.im";
        return info;
    }

    /** 官网通道用的极简 GET：不认 GitHub 的 404/403 文案，超时更短。 */
    private static String fetchText(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(8000);
        c.setReadTimeout(10000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "XunLiu-Android");
        c.setRequestProperty("Connection", "close");
        c.setRequestProperty("Cache-Control", "no-cache");
        try {
            int code = c.getResponseCode();
            InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            if (in != null) {
                byte[] buf = new byte[4096];
                int r;
                try {
                    while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
                } finally {
                    in.close();
                }
            }
            if (code == 404) throw new Exception("info.json 还没上线（404）");
            if (code >= 400) throw new Exception("HTTP " + code);
            return new String(bos.toByteArray(), "UTF-8");
        } finally {
            c.disconnect();
        }
    }

    /** 官方接口没起来（限流 / 断网 / 仓库没 Release）时的兜底：自建 update.json。 */
    private static void fallback(final Context app, final String addr, final String why, final Callback cb) {
        if (addr == null || addr.trim().isEmpty()) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    cb.onResult(null, why == null ? "没配置更新通道" : why);
                }
            });
            return;
        }
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                Info info = null;
                String error = why;
                try {
                    info = fromJson(fetch(addr, null));
                    info.channel = "自建 update.json";
                    error = null;
                } catch (Exception e) {
                    if (error == null || error.isEmpty()) error = msg(e);
                }
                final Info fi = info;
                final String fe = error;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onResult(fi, fe);
                    }
                });
            }
        });
    }

    /** 官方通道：解析 latest release，优先用里面的 update.json，其次用 tag + apk 资产。 */
    private static Info parseOfficial(Context c, String repo, String json) throws Exception {
        JSONObject rel = new JSONObject(json);
        String tag = rel.optString("tag_name").replaceFirst("^[vV]", "");
        String body = rel.optString("body");
        JSONArray assets = rel.optJSONArray("assets");
        int apkRank = 0;
        String html = rel.optString("html_url");
        String apkUrl = "";
        String apkName = "";
        long apkSize = 0;
        String jsonUrl = "";
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String n = a.optString("name");
                String low = n.toLowerCase(java.util.Locale.US);
                String d = a.optString("browser_download_url");
                // 选包规则（2.16.9）：含 xunliu 且以 .apk 结尾优先；其中带 -xl 的再优先（给本机架构用）；
                // 都没有才退回第一个 .apk。绝不把源码包（-source.zip）之类的当安装包。
                if (low.endsWith(".apk")) {
                    boolean named = low.contains("xunliu");
                    boolean xl = low.contains("-xl");
                    int rank = (named ? 2 : 1) + (xl ? 2 : 0);   // 越大越好：xunliu-xl=4, xunliu=2, 其它=1
                    boolean better = apkUrl.isEmpty() || rank > apkRank;
                    if (better) {
                        apkRank = rank;
                        apkUrl = d;
                        apkName = n;
                        apkSize = a.optLong("size", 0);
                    }
                }
                if (low.equals("update.json")) jsonUrl = d;
            }
        }
        Info info;
        if (!jsonUrl.isEmpty()) {
            info = fromJson(fetch(jsonUrl, null));
        } else {
            info = new Info();
            info.versionName = tag;
            info.versionCode = codeOf(tag);
            info.url = apkUrl;
        }
        // 约定：Release 正文里写一行 "versionCode: 153"（大小写、空格、等号都认），优先用它；
        // 没写就退回 tag 的 SemVer 折算值（2.16.9 → 21609）。versionCode 才是安装系统认的序号。
        int vcInBody = versionCodeIn(body);
        if (vcInBody > 0) {
            info.versionCode = vcInBody;
            info.codeFromBody = true;
        }
        info.force = forceIn(body);      // 强制更新标记（Release 正文里写）
        info.htmlUrl = html;
        info.apkName = apkName;
        if (apkSize > 0) info.size = apkSize;
        if (info.url == null || info.url.trim().isEmpty()) info.url = apkUrl;
        // 2.30.59：正文里的元信息行（versionCode 行、force 标记、单独一行「强制更新」）
        // 不进更新说明——弹窗里只显示人话那一句。
        if (info.note == null || info.note.trim().isEmpty()) info.note = noteOf(body);
        if (info.versionName == null || info.versionName.isEmpty()) info.versionName = tag;
        if (info.versionCode <= 0) info.versionCode = codeOf(info.versionName);
        info.channel = "GitHub 官方 Releases · " + repo;
        try {
            String note = info.note;
            if (note != null && !note.trim().isEmpty() && !Tr.isChinese(note)) {
                String cn = Tr.fetch(note.length() > 1200 ? note.substring(0, 1200) : note);
                if (cn != null && !cn.trim().isEmpty()) info.note = cn.trim() + "\n（原文为英文，已自动翻译）";
            }
        } catch (Exception ignored) {
        }
        return info;
    }

    /**
     * Release 正文里写了强制更新标记就认：独立一行 {@code force=1} / {@code force: true}，
     * 或者正文任意位置出现「强制更新」四个字。都没有就是普通更新。
     */
    private static boolean forceIn(String body) {
        if (body == null || body.isEmpty()) return false;
        if (body.contains("强制更新")) return true;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)\\bforce\\s*[:=：]\\s*(1|true|yes|on)").matcher(body);
        return m.find();
    }

    /**
     * 2.30.59：把正文里的「给程序看的」几行剔掉，只留人话。
     * 剔：{@code versionCode: 267} / {@code force=1} / 单独一行的「强制更新」。
     * 留：其余全部，段落之间保留空行。
     */
    private static String noteOf(String body) {
        if (body == null) return "";
        StringBuilder sb = new StringBuilder();
        boolean pendingBlank = false;
        for (String raw : body.split("\n")) {
            String t = raw.trim();
            if (t.isEmpty()) {
                if (sb.length() > 0) pendingBlank = true;
                continue;
            }
            String low = t.toLowerCase(java.util.Locale.US);
            if (low.startsWith("versioncode") || low.startsWith("version_code")
                    || low.startsWith("version code") || low.startsWith("vc:")) continue;
            if (low.matches("force\\s*[:=：].*")) continue;
            if (low.matches(".*force\\s*[:=：]\\s*(1|true|yes|on)")) continue;
            if (t.equals("强制更新") || t.equals("强制更新：是") || t.equals("强制更新: 是")) continue;
            if (pendingBlank && sb.length() > 0) sb.append('\n');
            pendingBlank = false;
            sb.append(t).append('\n');
        }
        return sb.toString().trim();
    }

    /** 从 Release 正文里找 "versionCode: 123"（也认 version_code / VC / 全角冒号）。找不到返回 0。 */
    private static int versionCodeIn(String body) {
        if (body == null || body.isEmpty()) return 0;
        java.util.regex.Matcher m = java.util.regex.Pattern
                .compile("(?i)version[_ ]?code\\s*[:=：]\\s*(\\d{1,9})").matcher(body);
        try {
            if (m.find()) return Integer.parseInt(m.group(1));
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private static Info fromJson(String body) throws Exception {
        JSONObject o = new JSONObject(body);
        Info info = new Info();
        info.versionCode = o.optInt("versionCode", 0);
        info.force = o.optBoolean("force", false);
        info.versionName = o.optString("versionName");
        info.url = o.optString("url");
        info.note = o.optString("note");
        if (info.versionCode <= 0 && info.versionName != null && !info.versionName.isEmpty()) {
            info.versionCode = codeOf(info.versionName);
        }
        if (info.versionCode <= 0) throw new Exception("update.json 里缺少 versionCode");
        return info;
    }

    /** 1.21.0 → 12100，用作没有 versionCode 时的兜底比较值。 */
    private static int codeOf(String versionName) {
        if (versionName == null) return 0;
        String[] p = versionName.replaceFirst("^[vV]", "").split("\\.");
        try {
            int a = p.length > 0 ? Integer.parseInt(p[0].trim()) : 0;
            int b = p.length > 1 ? Integer.parseInt(p[1].trim()) : 0;
            int d = p.length > 2 ? Integer.parseInt(p[2].trim()) : 0;
            return a * 10000 + b * 100 + d;
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 远端有没有比本机新。两个口径：
     * ① 官方通道用 tag 版本号（v2.16.6）逐段比 —— 比 versionCode 更贴近人看到的版本；
     * ② 自建 update.json 用 versionCode 比。
     * 两边都拿不到有效值时返回 false（宁可不提醒，也不误报）。
     */
    public static boolean isNewer(Info info) {
        if (info == null) return false;
        // 2.16.9：优先 versionCode —— 安装系统只认它，而且 tag 可能被作者改成 v2.16.9-beta 之类。
        // 远端 versionCode 必须是个「像样」的值（>0 且不是 tag 折算出来的 21609 那种误读），否则退回 SemVer。
        if (info.versionCode > 0 && info.versionCode != AppConfig.VERSION_CODE
                && info.versionCode >= 1000 && info.versionCode < 100000) {
            // 折算值和真实 versionCode 都落在这个区间，所以只在「明确写了 versionCode」时才走这里：
            // 标记方式是解析成功（codeFromBody）—— 见 Info.versionCodeSource
            if (info.codeFromBody) return info.versionCode > AppConfig.VERSION_CODE;
        }
        if (info.versionName != null && !info.versionName.isEmpty()) {
            return Ver.cmp(info.versionName, AppConfig.VERSION_NAME) > 0;
        }
        return info.versionCode > AppConfig.VERSION_CODE;
    }

    private static String msg(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? "检查更新失败" : m;
    }

    private static String fetch(String url, String token) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setConnectTimeout(12000);
        c.setReadTimeout(15000);
        c.setInstanceFollowRedirects(true);
        c.setRequestProperty("User-Agent", "XunLiu-Android");
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28");
        if (token != null && !token.isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + token);
        }
        int code = c.getResponseCode();
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        ByteArrayOutputStream bos = new ByteArrayOutputStream();
        if (in != null) {
            byte[] buf = new byte[4096];
            int r;
            try {
                while ((r = in.read(buf)) > 0) bos.write(buf, 0, r);
            } finally {
                in.close();
            }
        }
        c.disconnect();
        if (code == 404) throw new Exception("这个仓库还没有 Release（先让云端编译成功一次，机器人会自动发布）");
        if (code == 403) throw new Exception("GitHub 官方接口限流或权限不足（未登录限 60 次/小时）");
        if (code >= 400) throw new Exception("官方接口返回 HTTP " + code);
        return new String(bos.toByteArray(), "UTF-8");
    }
}
