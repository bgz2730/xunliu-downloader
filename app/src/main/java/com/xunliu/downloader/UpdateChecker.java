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
    public static String repo(Context c) {
        String s = c.getSharedPreferences(PREF, Context.MODE_PRIVATE).getString("repo", "");
        return s == null ? "" : s.trim();
    }

    public static void setRepo(Context c, String repo) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
                .putString("repo", repo == null ? "" : repo.trim()).apply();
    }

    public static void check(final Context ctx, final Callback cb) {
        final String addr = url(ctx);
        final String repo = repo(ctx);
        if (addr.isEmpty() && repo.isEmpty()) {
            MAIN.post(new Runnable() {
                @Override
                public void run() {
                    cb.onResult(null, "还没配置更新通道（长按更新卡片填仓库 owner/repo 或 update.json 地址）");
                }
            });
            return;
        }
        final Context app = ctx.getApplicationContext();
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                Info info = null;
                String error = null;
                if (!repo.isEmpty()) {
                    try {
                        info = fromOfficialRelease(app, repo);
                    } catch (Exception e) {
                        error = "官方通道：" + msg(e);
                    }
                }
                if (info == null && !addr.isEmpty()) {
                    try {
                        info = fromJson(fetch(addr, null));
                        info.channel = "自建 update.json";
                        error = null;
                    } catch (Exception e) {
                        if (error == null) error = msg(e);
                    }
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

    /** 官方通道：读 latest release，优先用里面的 update.json，其次用 tag + apk 资产。 */
    private static Info fromOfficialRelease(Context c, String repo) throws Exception {
        String token = c.getSharedPreferences("xunliu_gh", Context.MODE_PRIVATE)
                .getString("token", "");
        JSONObject rel = new JSONObject(fetch(API + "/repos/" + repo + "/releases/latest",
                token == null || token.trim().isEmpty() ? null : token.trim()));
        String tag = rel.optString("tag_name").replaceFirst("^[vV]", "");
        String body = rel.optString("body");
        JSONArray assets = rel.optJSONArray("assets");
        String apkUrl = "";
        String jsonUrl = "";
        if (assets != null) {
            for (int i = 0; i < assets.length(); i++) {
                JSONObject a = assets.getJSONObject(i);
                String n = a.optString("name").toLowerCase();
                String d = a.optString("browser_download_url");
                if (n.endsWith(".apk") && apkUrl.isEmpty()) apkUrl = d;
                if (n.equals("update.json")) jsonUrl = d;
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
        if (info.url == null || info.url.trim().isEmpty()) info.url = apkUrl;
        if (info.note == null || info.note.trim().isEmpty()) info.note = body;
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

    private static Info fromJson(String body) throws Exception {
        JSONObject o = new JSONObject(body);
        Info info = new Info();
        info.versionCode = o.optInt("versionCode", 0);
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
