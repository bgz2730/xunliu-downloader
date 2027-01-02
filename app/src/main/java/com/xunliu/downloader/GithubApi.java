package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;
import android.util.Base64;

import org.json.JSONArray;
import org.json.JSONObject;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 带身份的上传能力（创建仓库 / 上传文件 / 提交内容）。
 * 注意：这里所有请求都走 api.github.com 直连，故意不走国内中转——token 不能交给第三方代理。
 */
public final class GithubApi {

    public interface Callback<T> {
        void onResult(T data, String error);
    }

    private static final String API = "https://api.github.com";
    private static final String PREF = "xunliu_gh";
    private static final String KEY_TOKEN = "token";
    private static final String KEY_USER = "user";

    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private GithubApi() {
    }

    // ------------------------------------------------------------ token

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    public static String token(Context c) {
        return sp(c).getString(KEY_TOKEN, "");
    }

    public static String user(Context c) {
        return sp(c).getString(KEY_USER, "");
    }

    public static boolean hasToken(Context c) {
        String t = token(c);
        return t != null && !t.trim().isEmpty();
    }

    public static void saveToken(Context c, String token, String user) {
        String old = token(c);
        sp(c).edit().putString(KEY_TOKEN, token).putString(KEY_USER, user).apply();
        // 2.30.52：换了令牌就把匿名那轮留下的限流闸解开 —— 不解的话额度根本没机会生效，
        // 用户看到的就是「登录了我的 GitHub，限流提示还在、额度还是不生效」。
        if (token != null && !token.equals(old)) {
            ApiCache.clearLimit();
            // 2.30.342：换号先丢掉「我的」那几条旧缓存（/user、/user/repos），别顶着上一个账号的皮
            try {
                ApiCache.dropByPrefix("https://api.github.com/user");
            } catch (Throwable ignored) {
            }
            // 2.30.83：换新令牌也把 GithubClient 里「令牌失效」的冷却清掉，否则 10 分钟内还在按匿名跑
            try {
                GithubClient.clearTokenDead();
            } catch (Throwable ignored) {
            }
        }
    }

    public static void logout(Context c) {
        sp(c).edit().remove(KEY_TOKEN).remove(KEY_USER).apply();
        // 2.30.342：退出登录把「我的」接口缓存一起清掉
        try {
            ApiCache.dropByPrefix("https://api.github.com/user");
        } catch (Throwable ignored) {
        }
    }

    // ------------------------------------------------------------ 核心请求

    private static String request(String method, String path, JSONObject body) throws Exception {
        return request(method, path, body, null);
    }

    /**
     * 2.30.467：多一个 tokenOverride —— 验证新令牌时用候选令牌发请求，
     * 不再像以前先把候选写进 SharedPreferences 再验：填错一次就把原本有效的令牌毁掉。
     */
    private static String request(String method, String path, JSONObject body, String tokenOverride)
            throws Exception {
        HttpURLConnection c = null;
        OutputStream out = null;
        InputStream in = null;
        try {
            String token = tokenOverride != null ? tokenOverride : token(AppHolder.ctx());
            c = (HttpURLConnection) new URL(path.startsWith("http") ? path : API + path).openConnection();
            c.setRequestMethod(method);
            // 2.16.7：25 秒读超时太长 —— 0652 日志里一个关注仓库在 api.github.com 上
            // 卡了 27.1 秒才 net.fail(timeout)，整轮关注检查被这一条拖住。
            // 接口都是几十 KB 的 JSON，连上之后 8 秒还吐不完就是这条线路不通，早点失败早点换通道。
            c.setConnectTimeout(8000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("Accept", "application/vnd.github+json");
            c.setRequestProperty("User-Agent", "XunLiu-Android/" + AppConfig.VERSION_NAME);
            if (token != null && !token.isEmpty()) {
                c.setRequestProperty("Authorization", "Bearer " + token.trim());
            }
            if (body != null) {
                c.setDoOutput(true);
                c.setRequestProperty("Content-Type", "application/json; charset=utf-8");
                byte[] data = body.toString().getBytes("UTF-8");
                c.setFixedLengthStreamingMode(data.length);
                out = c.getOutputStream();
                out.write(data);
                out.flush();
            }
            int code = c.getResponseCode();
            in = code >= 400 ? c.getErrorStream() : c.getInputStream();
            String text = read(in);
            // 2.30.344：把官方响应头里的额度快照（上限 / 剩余 / 重置时刻）记下来，
            // 「我的 GitHub」页的额度数字从这里取真实值，不再写死 5000 / 86%。
            try {
                String lim = c.getHeaderField("X-RateLimit-Limit");
                String rem = c.getHeaderField("X-RateLimit-Remaining");
                String rst = c.getHeaderField("X-RateLimit-Reset");
                if (tokenOverride == null && lim != null && rem != null) {
                    ApiCache.quota(Integer.parseInt(lim.trim()), Integer.parseInt(rem.trim()),
                            rst == null ? 0L : Long.parseLong(rst.trim()) * 1000L);
                }
            } catch (Throwable ignored) {
            }
            if (code == 401) throw new Exception("Token 无效或已过期，请重新填写");
            if (code == 403) {
                String low = text == null ? "" : text.toLowerCase();
                if (low.contains("rate limit")) throw new Exception("接口限流了，等一会儿再试");
                // 把 GitHub 自己给的原因带上：删仓库的 403 是「Must have admin rights」，
                // 和「令牌少 scope」是两回事，得让用户一眼看出该改哪儿。
                String api = "";
                try {
                    api = new JSONObject(text == null ? "" : text).optString("message");
                } catch (Exception ignored) {
                }
                boolean deletingRepo = "DELETE".equals(method)
                        && path != null && path.startsWith("/repos/")
                        && path.indexOf("/contents") < 0 && path.indexOf("/git/") < 0
                        && path.indexOf("/releases") < 0 && path.indexOf("/actions") < 0;
                if (deletingRepo) {
                    throw new Exception("没有删除仓库的权限（403）"
                            + (api.isEmpty() ? "" : "：" + api)
                            + "\n· 经典令牌要在 Token 设置里勾上 delete_repo 才能删仓库；"
                            + "\n· 细粒度令牌要在该仓库的 Settings → Administration 里给 Read and write；"
                            + "\n· 不是仓库管理员（别人的仓库 / 只读协作者）也会 403。");
                }
                throw new Exception("没有权限（403）" + (api.isEmpty() ? "：请确认 Token 勾选了 repo 权限" : "：" + api));
            }
            if (code == 404) throw new Exception("仓库或路径不存在（404）");
            if (code == 422) {
                String msg = "";
                try {
                    msg = new JSONObject(text).optString("message");
                } catch (Exception ignored) {
                }
                throw new Exception("参数不对（422）" + (msg.isEmpty() ? "" : "：" + msg));
            }
            if (code >= 400) throw new Exception("请求失败（" + code + "）");
            return text;
        } finally {
            try {
                if (out != null) out.close();
            } catch (Exception ignored) {
            }
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
            if (c != null) c.disconnect();
        }
    }

    private static String read(InputStream in) throws Exception {
        if (in == null) return "";
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[8192];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        return new String(bo.toByteArray(), "UTF-8");
    }

    /** 记录 Context，供后台线程读取 token（只放 application context）。 */
    static final class AppHolder {
        private static Context ctx;

        static void set(Context c) {
            if (c != null) ctx = c.getApplicationContext();
        }

        static Context ctx() {
            return ctx;
        }
    }

    public static void init(Context c) {
        AppHolder.set(c);
    }

    private static <T> void deliver(final Callback<T> cb, final T data, final String err) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (cb != null) cb.onResult(data, err);
            }
        });
    }

    // ------------------------------------------------------------ 具体能力

    /** 校验 Token 并拿到登录名。2.30.467：验证通过才 saveToken，验证失败不动原令牌。 */
    public static void verify(final Context c, final String token, final Callback<String> cb) {
        init(c);
        final String candidate = token == null ? token(c) : token.trim();
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = request("GET", "/user", null, candidate);
                    String login = new JSONObject(body).optString("login");
                    if (login == null || login.trim().isEmpty()) {
                        deliver(cb, null, "响应里没有账号名");
                        return;
                    }
                    saveToken(c, candidate, login);
                    deliver(cb, login, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 我的仓库（最近更新的 30 个）。 */
    public static void myRepos(final Context c, final Callback<List<String>> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = request("GET", "/user/repos?sort=updated&per_page=30", null);
                    JSONArray arr = new JSONArray(body);
                    List<String> out = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.optJSONObject(i);
                        if (o != null) out.add(o.optString("full_name"));
                    }
                    deliver(cb, out, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 我的个人信息（头像、简介、粉丝、仓库数）。 */
    public static void profile(final Context c, final Callback<Owner> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject o = new JSONObject(request("GET", "/user", null));
                    Owner me = new Owner();
                    me.login = o.optString("login");
                    me.name = Js.str(o, "name");
                    me.bio = Js.str(o, "bio");
                    me.avatarUrl = o.optString("avatar_url");
                    me.location = Js.str(o, "location");
                    me.blog = Js.str(o, "blog");
                    me.followers = o.optInt("followers");
                    me.following = o.optInt("following");
                    me.repos = o.optInt("public_repos");
                    me.created = o.optString("created_at");
                    if (me.avatarUrl == null || me.avatarUrl.isEmpty()) {
                        me.avatarUrl = "https://github.com/" + me.login + ".png?size=200";
                    }
                    saveToken(c, token(c), me.login);
                    deliver(cb, me, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 我的仓库（带星标/描述，给「我的 GitHub」页面用）。 */
    public static void myReposFull(final Context c, final Callback<List<Repo>> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = request("GET", "/user/repos?per_page=50&sort=updated", null);
                    JSONArray arr = new JSONArray(body);
                    List<Repo> out = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject it = arr.optJSONObject(i);
                        if (it == null) continue;
                        Repo r = new Repo();
                        r.fullName = Js.str(it, "full_name");
                        r.name = Js.str(it, "name");
                        JSONObject ow = it.optJSONObject("owner");
                        r.owner = ow == null ? "" : ow.optString("login");
                        r.desc = Js.str(it, "description");
                        r.stars = it.optInt("stargazers_count");
                        r.forks = it.optInt("forks_count");
                        JSONArray tp = it.optJSONArray("topics");
                        StringBuilder sb = new StringBuilder();
                        if (tp != null) {
                            for (int k = 0; k < tp.length(); k++) sb.append(tp.optString(k)).append(' ');
                        }
                        r.topics = sb.toString();
                        r.avatarUrl = r.owner.isEmpty() ? "" :
                                ("https://github.com/" + r.owner + ".png?size=128");
                        r.category = Classifier.detect(r);
                        if (!r.fullName.isEmpty()) out.add(r);
                    }
                    deliver(cb, out, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /**
     * 令牌体检：返回 "login|scopes|kind"，kind = classic / fine（细粒度）/ unknown。
     *
     * 删仓库 403 到底是「令牌没 delete_repo」还是「不是仓库管理员」，只能看这三点：
     * 谁登录的、令牌有哪些 scope、是不是细粒度令牌（细粒度没有 X-OAuth-Scopes 头）。
     */
    public static void tokenCheck(final Context c, final Callback<String> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection hc = null;
                try {
                    String token = token(c);
                    hc = (HttpURLConnection) new URL(API + "/user").openConnection();
                    hc.setRequestMethod("GET");
                    hc.setConnectTimeout(6000);
                    hc.setReadTimeout(9000);
                    hc.setRequestProperty("Accept", "application/vnd.github+json");
                    hc.setRequestProperty("User-Agent", "XunLiu-Android/" + AppConfig.VERSION_NAME);
                    if (token != null && !token.isEmpty()) {
                        hc.setRequestProperty("Authorization", "Bearer " + token.trim());
                    }
                    int code = hc.getResponseCode();
                    String scopes = hc.getHeaderField("X-OAuth-Scopes");
                    String accepted = hc.getHeaderField("X-Accepted-OAuth-Scopes");
                    String login = "";
                    try {
                        String text = read(code >= 400 ? hc.getErrorStream() : hc.getInputStream());
                        login = new JSONObject(text).optString("login");
                    } catch (Exception ignored) {
                    }
                    String kind = scopes == null && code == 200 ? "fine" : "classic";
                    if (code == 401) kind = "unknown";
                    deliver(cb, login + "|" + (scopes == null ? "" : scopes)
                            + "|" + kind + "|" + (accepted == null ? "" : accepted), null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                } finally {
                    if (hc != null) hc.disconnect();
                }
            }
        });
    }

    /** 读 Token 实际拥有的权限范围（X-OAuth-Scopes 响应头）。 */
    public static void scopes(final Context ctx, final Callback<String> cb) {
        init(ctx);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                HttpURLConnection c = null;
                try {
                    String token = token(AppHolder.ctx());
                    if (token == null || token.isEmpty()) {
                        cb.onResult(null, "还没填 Token");
                        return;
                    }
                    c = (HttpURLConnection) new URL(API + "/user").openConnection();
                    c.setConnectTimeout(10000);
                    c.setReadTimeout(15000);
                    c.setRequestProperty("Accept", "application/vnd.github+json");
                    c.setRequestProperty("User-Agent", "XunLiu-Android/" + AppConfig.VERSION_NAME);
                    c.setRequestProperty("Authorization", "Bearer " + token.trim());
                    int code = c.getResponseCode();
                    if (code == 401) {
                        cb.onResult(null, "Token 无效或已过期");
                        return;
                    }
                    String scopes = c.getHeaderField("X-OAuth-Scopes");
                    String login = "";
                    try {
                        login = new org.json.JSONObject(read(c.getInputStream())).optString("login");
                    } catch (Exception ignored) {
                    }
                    if (scopes == null) scopes = "";
                    cb.onResult(login + "|" + scopes, null);
                } catch (Exception e) {
                    cb.onResult(null, e.getMessage() == null ? e.toString() : e.getMessage());
                } finally {
                    if (c != null) c.disconnect();
                }
            }
        });
    }

    /** 通用 REST 调用：method = GET/POST/PATCH/PUT/DELETE，path 以 / 开头，body 可空。 */
    public static void raw(final Context ctx, final String method, final String path,
                           final JSONObject body, final Callback<String> cb) {
        init(ctx);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String out = request(method, path, body);
                    cb.onResult(out, null);
                } catch (Exception e) {
                    cb.onResult(null, e.getMessage() == null ? e.toString() : e.getMessage());
                }
            }
        });
    }

    /** 仓库根目录 / 指定目录下的文件列表。 */
    public static class GhFile {
        public String name = "";
        public String path = "";
        public String sha = "";
        public long size = 0;
        public boolean dir = false;
    }

    public static void listContents(final Context c, final String repoFull, final String path,
                                    final Callback<List<GhFile>> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String p = (path == null || path.trim().isEmpty()) ? "" : "/" + path.trim();
                    String body = request("GET", "/repos/" + repoFull + "/contents" + p, null);
                    List<GhFile> out = new ArrayList<>();
                    if (body != null && body.trim().startsWith("[")) {
                        JSONArray arr = new JSONArray(body);
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.optJSONObject(i);
                            if (o == null) continue;
                            GhFile f = new GhFile();
                            f.name = o.optString("name");
                            f.path = o.optString("path");
                            f.sha = o.optString("sha");
                            f.size = o.optLong("size");
                            f.dir = "dir".equals(o.optString("type"));
                            out.add(f);
                        }
                    }
                    deliver(cb, out, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 删除仓库里的一个文件（会自己查最新 sha）。 */
    /** 读单个文件：返回 sha（删改要用）+ 文本内容。 */
    public static class FileText {
        public String sha = "";
        public String text = "";
        public long size = 0;
    }

    public static void readFile(final Context c, final String repoFull, final String path,
                                final Callback<FileText> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String cleanPath = path.startsWith("/") ? path.substring(1) : path;
                    String resp = request("GET", "/repos/" + repoFull + "/contents/" + cleanPath, null);
                    JSONObject o = new JSONObject(resp);
                    FileText ft = new FileText();
                    ft.sha = o.optString("sha");
                    ft.size = o.optLong("size");
                    long size = o.optLong("size");
                    if (size > 1024 * 1024) {
                        deliver(cb, null, "文件 " + (size / 1024) + " KB，超过 1 MB 不在线预览，请直接下载");
                        return;
                    }
                    String b64 = o.optString("content", "").replace("\n", "").replace("\r", "");
                    if (!b64.isEmpty()) {
                        byte[] raw = Base64.decode(b64, Base64.DEFAULT);
                        ft.text = new String(raw, "UTF-8");
                    } else {
                        String url = o.optString("download_url");
                        if (url != null && !url.isEmpty()) ft.text = request("GET", url, null);
                    }
                    // 大段文本塞进 TextView 会明显卡一下，只留前 20 万字符
                    if (ft.text != null && ft.text.length() > 200000) {
                        ft.text = ft.text.substring(0, 200000) + "\n\n…（后续内容已省略，完整内容请下载）";
                    }
                    deliver(cb, ft, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    public static void deleteFile(final Context c, final String repoFull, final String path,
                                  final String sha, final String message, final Callback<String> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String useSha = sha;
                    if (useSha == null || useSha.isEmpty()) {
                        String body = request("GET", "/repos/" + repoFull + "/contents/" + path, null);
                        useSha = new JSONObject(body).optString("sha");
                    }
                    JSONObject b = new JSONObject();
                    b.put("message", message == null || message.trim().isEmpty()
                            ? "delete " + path : message);
                    b.put("sha", useSha);
                    request("DELETE", "/repos/" + repoFull + "/contents/" + path, b);
                    deliver(cb, "已删除 " + path, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 删除整个仓库（需要 Token 有 delete_repo 权限，没权限会明确报错）。 */
    public static void deleteRepo(final Context c, final String repoFull, final Callback<String> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    request("DELETE", "/repos/" + repoFull, null);
                    deliver(cb, "已删除 " + repoFull, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 我 Star 过的仓库。 */
    public static void starred(final Context c, final Callback<List<Repo>> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = request("GET", "/user/starred?per_page=50&sort=updated", null);
                    JSONArray arr = new JSONArray(body);
                    List<Repo> out = new ArrayList<>();
                    for (int i = 0; i < arr.length(); i++) {
                        Repo r = toRepo(arr.optJSONObject(i));
                        if (r != null) out.add(r);
                    }
                    deliver(cb, out, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 修改自己的昵称 / 简介（相当于官网的 Profile 编辑）。 */
    public static void updateProfile(final Context c, final String name, final String bio,
                                     final Callback<String> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject b = new JSONObject();
                    if (name != null) b.put("name", name);
                    if (bio != null) b.put("bio", bio);
                    request("PATCH", "/user", b);
                    deliver(cb, "资料已更新", null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    private static Repo toRepo(JSONObject it) {
        if (it == null) return null;
        Repo r = new Repo();
        r.fullName = Js.str(it, "full_name");
        r.name = Js.str(it, "name");
        JSONObject ow = it.optJSONObject("owner");
        r.owner = ow == null ? "" : ow.optString("login");
        r.desc = Js.str(it, "description");
        r.stars = it.optInt("stargazers_count");
        r.forks = it.optInt("forks_count");
        JSONArray tp = it.optJSONArray("topics");
        StringBuilder sb = new StringBuilder();
        if (tp != null) {
            for (int k = 0; k < tp.length(); k++) sb.append(tp.optString(k)).append(' ');
        }
        r.topics = sb.toString();
        r.avatarUrl = r.owner.isEmpty() ? "" : ("https://github.com/" + r.owner + ".png?size=128");
        r.category = Classifier.detect(r);
        return r.fullName.isEmpty() ? null : r;
    }

    /** 新建仓库（可私有，自动带一个 README）。 */
    public static void createRepo(final Context c, final String name, final boolean priv,
                                  final String desc, final Callback<String> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject b = new JSONObject();
                    b.put("name", name);
                    b.put("private", priv);
                    b.put("auto_init", true);
                    if (desc != null && !desc.trim().isEmpty()) b.put("description", desc.trim());
                    String body = request("POST", "/user/repos", b);
                    String full = new JSONObject(body).optString("full_name");
                    deliver(cb, full, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /**
     * 上传一个文件到仓库指定路径（没有就新建，有就覆盖）。
     * ≤ 900KB 走 Contents API；更大的文件走 Git Data API（blob → tree → commit → 更新分支）。
     */
    public static void putFile(final Context c, final String repoFull, final String path,
                               final byte[] bytes, final String message, final Callback<String> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String cleanPath = path.startsWith("/") ? path.substring(1) : path;
                    String encoded = cleanPath;
                    try {
                        StringBuilder sb = new StringBuilder();
                        for (String seg : cleanPath.split("/")) {
                            if (sb.length() > 0) sb.append('/');
                            sb.append(URLEncoder.encode(seg, "UTF-8").replace("+", "%20"));
                        }
                        encoded = sb.toString();
                    } catch (Exception ignored) {
                    }
                    String url = "/repos/" + repoFull + "/contents/" + encoded;
                    String b64 = Base64.encodeToString(bytes, Base64.NO_WRAP);

                    if (bytes.length <= 900 * 1024) {
                        JSONObject b = new JSONObject();
                        b.put("message", message);
                        b.put("content", b64);
                        String sha = existingSha(url);
                        if (sha != null) b.put("sha", sha);
                        request("PUT", url, b);
                        deliver(cb, "已上传 " + cleanPath + "（" + Fmt.size(bytes.length) + "）", null);
                        return;
                    }

                    // 大文件：Git Data API
                    String branch = defaultBranch(repoFull);
                    JSONObject blob = new JSONObject();
                    blob.put("content", b64);
                    blob.put("encoding", "base64");
                    String blobSha = new JSONObject(request("POST",
                            "/repos/" + repoFull + "/git/blobs", blob)).optString("sha");

                    String refBody = request("GET",
                            "/repos/" + repoFull + "/git/ref/heads/" + branch, null);
                    String parent = new JSONObject(refBody).getJSONObject("object").optString("sha");
                    String baseTree = new JSONObject(request("GET",
                            "/repos/" + repoFull + "/git/commits/" + parent, null))
                            .getJSONObject("tree").optString("sha");

                    JSONObject treeItem = new JSONObject();
                    treeItem.put("path", cleanPath);
                    treeItem.put("mode", "100644");
                    treeItem.put("type", "blob");
                    treeItem.put("sha", blobSha);
                    JSONObject tree = new JSONObject();
                    tree.put("base_tree", baseTree);
                    tree.put("tree", new JSONArray().put(treeItem));
                    String treeSha = new JSONObject(request("POST",
                            "/repos/" + repoFull + "/git/trees", tree)).optString("sha");

                    JSONObject commit = new JSONObject();
                    commit.put("message", message);
                    commit.put("tree", treeSha);
                    commit.put("parents", new JSONArray().put(parent));
                    String commitSha = new JSONObject(request("POST",
                            "/repos/" + repoFull + "/git/commits", commit)).optString("sha");

                    JSONObject ref = new JSONObject();
                    ref.put("sha", commitSha);
                    request("PATCH", "/repos/" + repoFull + "/git/refs/heads/" + branch, ref);
                    deliver(cb, "已上传 " + cleanPath + "（" + Fmt.size(bytes.length) + "）", null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    // ------------------------------------------------ 临时分支：上传工程 → 构建 → 删分支

    /** 取某分支最新 commit sha。 */
    public static void branchTip(final String repoFull, final String branch,
                                 final Callback<String> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = request("GET", "/repos/" + repoFull
                            + "/git/ref/heads/" + branch, null);
                    String sha = new JSONObject(body).getJSONObject("object").optString("sha");
                    if (sha == null || sha.isEmpty()) {
                        deliver(cb, null, "拿不到 " + branch + " 的最新提交");
                        return;
                    }
                    deliver(cb, sha, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 从某个 sha 新建分支（refs/heads/xxx）。 */
    public static void createRef(final String repoFull, final String branch, final String sha,
                                 final Callback<String> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject b = new JSONObject();
                    b.put("ref", "refs/heads/" + branch);
                    b.put("sha", sha);
                    request("POST", "/repos/" + repoFull + "/git/refs", b);
                    deliver(cb, branch, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 删除分支（收尾清理，构建产物已经下载完才调用）。 */
    public static void deleteRef(final String repoFull, final String branch,
                                 final Callback<String> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    request("DELETE", "/repos/" + repoFull + "/git/refs/heads/" + branch, null);
                    deliver(cb, "已删除分支 " + branch, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 把文件写到指定分支（大文件走 Git Data API，不受 1MB 限制）。 */
    public static void putFileToBranch(final String repoFull, final String branch,
                                       final String path, final byte[] bytes, final String message,
                                       final Callback<String> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String cleanPath = path.startsWith("/") ? path.substring(1) : path;
                    String b64 = Base64.encodeToString(bytes, Base64.NO_WRAP);

                    JSONObject blob = new JSONObject();
                    blob.put("content", b64);
                    blob.put("encoding", "base64");
                    String blobSha = new JSONObject(request("POST",
                            "/repos/" + repoFull + "/git/blobs", blob)).optString("sha");

                    String refBody = request("GET",
                            "/repos/" + repoFull + "/git/ref/heads/" + branch, null);
                    String parent = new JSONObject(refBody).getJSONObject("object").optString("sha");
                    String baseTree = new JSONObject(request("GET",
                            "/repos/" + repoFull + "/git/commits/" + parent, null))
                            .getJSONObject("tree").optString("sha");

                    JSONObject item = new JSONObject();
                    item.put("path", cleanPath);
                    item.put("mode", "100644");
                    item.put("type", "blob");
                    item.put("sha", blobSha);
                    JSONObject tree = new JSONObject();
                    tree.put("base_tree", baseTree);
                    tree.put("tree", new JSONArray().put(item));
                    String treeSha = new JSONObject(request("POST",
                            "/repos/" + repoFull + "/git/trees", tree)).optString("sha");

                    JSONObject commit = new JSONObject();
                    commit.put("message", message);
                    commit.put("tree", treeSha);
                    commit.put("parents", new JSONArray().put(parent));
                    String commitSha = new JSONObject(request("POST",
                            "/repos/" + repoFull + "/git/commits", commit)).optString("sha");

                    JSONObject ref = new JSONObject();
                    ref.put("sha", commitSha);
                    request("PATCH", "/repos/" + repoFull + "/git/refs/heads/" + branch, ref);
                    deliver(cb, "已写入 " + branch + ":" + cleanPath, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 在指定分支上触发 workflow。 */
    public static void dispatchOn(final String repoFull, final String workflowFile,
                                  final String branch, final Callback<String> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject body = new JSONObject();
                    body.put("ref", branch);
                    request("POST", "/repos/" + repoFull + "/actions/workflows/"
                            + workflowFile + "/dispatches", body);
                    deliver(cb, "已在 " + branch + " 触发编译", null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 触发 GitHub Actions 里的 workflow（源码 → APK 云端编译）。 */
    public static void dispatch(final Context c, final String repoFull, final String workflowFile,
                                final Callback<String> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    final String branch = defaultBranch(repoFull);
                    JSONObject body = new JSONObject();
                    body.put("ref", branch);
                    request("POST", "/repos/" + repoFull + "/actions/workflows/"
                            + workflowFile + "/dispatches", body);
                    deliver(cb, "已在 " + branch + " 分支触发编译", null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 查最近一次云端编译的运行状态。 */
    public static void latestRun(final Context c, final String repoFull,
                                 final Callback<String[]> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = request("GET", "/repos/" + repoFull
                            + "/actions/runs?per_page=1", null);
                    JSONObject o = new JSONObject(body);
                    org.json.JSONArray arr = o.optJSONArray("workflow_runs");
                    if (arr == null || arr.length() == 0) {
                        deliver(cb, null, "还没有编译记录，先去 Actions 点一次 Run workflow");
                        return;
                    }
                    JSONObject r = arr.getJSONObject(0);
                    String status = r.optString("status");
                    String concl = r.optString("conclusion");
                    String url = r.optString("html_url");
                    deliver(cb, new String[]{status, concl, url}, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 一次云端编译运行。 */
    public static class Run {
        public long id;
        public String status = "";
        public String conclusion = "";
        public String url = "";
        public String title = "";
        public String branch = "";
        public String actor = "";
        public String sha = "";
        public String commitMsg = "";
        public String createdAt = "";
        public String updatedAt = "";
        public String event = "";
        public int attempt = 1;

        public String cn() {
            if ("completed".equals(status)) {
                if ("success".equals(conclusion)) return "编译成功";
                if ("failure".equals(conclusion)) return "编译失败";
                if ("cancelled".equals(conclusion)) return "已取消";
                return conclusion.isEmpty() ? "已结束" : conclusion;
            }
            if ("queued".equals(status)) return "排队中";
            if ("in_progress".equals(status)) return "编译中";
            if ("waiting".equals(status)) return "等待中";
            return status.isEmpty() ? "未知" : status;
        }
    }

    /** 取最近的编译记录。 */
    public static void runs(final Context c, final String repoFull, final Callback<List<Run>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = request("GET", "/repos/" + repoFull + "/actions/runs?per_page=8", null);
                    org.json.JSONArray arr = new JSONObject(body).optJSONArray("workflow_runs");
                    List<Run> out = new ArrayList<>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            Run r = new Run();
                            r.id = o.optLong("id");
                            r.status = o.optString("status");
                            r.conclusion = o.optString("conclusion");
                            r.url = o.optString("html_url");
                            r.title = o.optString("display_title");
                            r.branch = o.optString("head_branch");
                            r.actor = o.optJSONObject("actor") == null ? "" : o.optJSONObject("actor").optString("login");
                            r.createdAt = o.optString("created_at");
                            r.updatedAt = o.optString("updated_at");
                            r.event = o.optString("event");
                            r.attempt = o.optInt("run_attempt", 1);
                            JSONObject hc = o.optJSONObject("head_commit");
                            if (hc != null) {
                                r.sha = hc.optString("id");
                                String m = hc.optString("message", "");
                                int nl = m.indexOf('\n');
                                r.commitMsg = nl > 0 ? m.substring(0, nl) : m;
                            }
                            out.add(r);
                        }
                    }
                    deliver(cb, out, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 一次运行里的 job id（日志按 job 取）。 */
    public static void firstJobId(final Context c, final String repoFull, final long runId,
                                  final Callback<Long> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = request("GET", "/repos/" + repoFull + "/actions/runs/"
                            + runId + "/jobs", null);
                    org.json.JSONArray arr = new JSONObject(body).optJSONArray("jobs");
                    if (arr == null || arr.length() == 0) {
                        deliver(cb, null, "这次运行还没有 job 记录");
                        return;
                    }
                    // 优先挑失败的 job，否则第一个
                    long pick = arr.getJSONObject(0).optLong("id");
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject j = arr.getJSONObject(i);
                        if ("failure".equals(j.optString("conclusion"))) {
                            pick = j.optLong("id");
                            break;
                        }
                    }
                    deliver(cb, pick, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    // ------------------------------------------------ Copilot 编码代理（云端 Agent）

    /** Copilot 编码代理的账号名：REST 里就叫这个。 */
    public static final String COPILOT_BOT = "copilot-swe-agent[bot]";

    /** 一次 Copilot 任务（本质是一个指派给 Copilot 的 issue）。 */
    public static class CopilotTask {
        public int number;
        public String title = "";
        public String state = "";
        public String url = "";
        public String assignee = "";
        public int prNumber = 0;
        public String prState = "";
        public String prUrl = "";

        public String cn() {
            String s = "open".equals(state) ? "进行中" : "已关闭";
            String p = prNumber > 0
                    ? "｜PR #" + prNumber + (prState.isEmpty() ? "" : "（" + prState + "）") : "｜还没开 PR";
            return "#" + number + " " + title + " · " + s + p;
        }
    }

    /** 新建 issue（Copilot 任务的载体）。 */
    public static void createIssue(final Context c, final String repoFull, final String title,
                                   final String body, final Callback<Integer> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject o = new JSONObject();
                    o.put("title", title);
                    o.put("body", body == null ? "" : body);
                    String resp = request("POST", "/repos/" + repoFull + "/issues", o);
                    int num = new JSONObject(resp).optInt("number", 0);
                    if (num <= 0) {
                        deliver(cb, null, "创建 issue 失败（没拿到编号）");
                        return;
                    }
                    deliver(cb, num, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 指派给 Copilot 编码代理，官方接口就是用 copilot-swe-agent[bot] 这个名字。 */
    public static void assignCopilot(final Context c, final String repoFull, final int number,
                                     final Callback<String> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject o = new JSONObject();
                    o.put("assignees", new JSONArray().put(COPILOT_BOT));
                    request("POST", "/repos/" + repoFull + "/issues/" + number + "/assignees", o);
                    deliver(cb, "已指派 Copilot 处理 #" + number, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 给 issue / PR 追加说明（Copilot 只看指派时的内容，后续补充要发在 PR 上）。 */
    public static void comment(final Context c, final String repoFull, final int number,
                               final String body, final Callback<String> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject o = new JSONObject();
                    o.put("body", body == null ? "" : body);
                    request("POST", "/repos/" + repoFull + "/issues/" + number + "/comments", o);
                    deliver(cb, "已评论 #" + number, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    public static void closeIssue(final Context c, final String repoFull, final int number,
                                  final Callback<String> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    JSONObject o = new JSONObject();
                    o.put("state", "closed");
                    request("PATCH", "/repos/" + repoFull + "/issues/" + number, o);
                    deliver(cb, "已关闭 #" + number, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 列出指派给 Copilot 的任务，并顺带找它开出来的 PR（分支名 copilot/ 开头）。 */
    public static void copilotTasks(final Context c, final String repoFull,
                                    final Callback<List<CopilotTask>> cb) {
        init(c);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    java.util.Map<Integer, CopilotTask> map = new java.util.LinkedHashMap<>();
                    String body = request("GET", "/repos/" + repoFull
                            + "/issues?state=all&per_page=30&sort=created&direction=desc", null);
                    JSONArray arr = new JSONArray(body);
                    for (int i = 0; i < arr.length(); i++) {
                        JSONObject o = arr.getJSONObject(i);
                        if (o.has("pull_request")) continue;
                        boolean mine = false;
                        JSONArray as = o.optJSONArray("assignees");
                        if (as != null) {
                            for (int k = 0; k < as.length(); k++) {
                                String login = as.getJSONObject(k).optString("login");
                                if (login != null && login.startsWith("copilot")) mine = true;
                            }
                        }
                        if (!mine) continue;
                        CopilotTask t = new CopilotTask();
                        t.number = o.optInt("number");
                        t.title = o.optString("title");
                        t.state = o.optString("state");
                        t.url = o.optString("html_url");
                        t.assignee = COPILOT_BOT;
                        map.put(t.number, t);
                    }
                    // 关联 PR：head 分支一般叫 copilot/xxx，且 body 里带 issue 编号
                    String prs = request("GET", "/repos/" + repoFull
                            + "/pulls?state=all&per_page=30", null);
                    JSONArray pa = new JSONArray(prs);
                    for (int i = 0; i < pa.length(); i++) {
                        JSONObject p = pa.getJSONObject(i);
                        String head = p.optJSONObject("head") == null ? ""
                                : p.optJSONObject("head").optString("ref");
                        String bodyText = p.optString("body");
                        for (CopilotTask t : map.values()) {
                            boolean byHead = head != null && head.startsWith("copilot/")
                                    && (head.contains(String.valueOf(t.number)) || head.contains("issue"));
                            boolean byBody = bodyText != null && (bodyText.contains("#" + t.number)
                                    || bodyText.contains("/issues/" + t.number));
                            if ((byHead || byBody) && t.prNumber == 0) {
                                t.prNumber = p.optInt("number");
                                t.prState = p.optString("state");
                                t.prUrl = p.optString("html_url");
                            }
                        }
                    }
                    deliver(cb, new ArrayList<>(map.values()), null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 官方执行的每一步（GitHub 返回的 steps 数组，就是 Actions 页面上的步骤顺序）。 */
    public static class Step {
        public int number;
        public String name = "";
        public String status = "";
        public String conclusion = "";

        public boolean done() {
            return "completed".equals(status);
        }

        public String cn() {
            if (!"completed".equals(status)) {
                if ("queued".equals(status)) return "排队";
                if ("in_progress".equals(status)) return "进行中";
                return status;
            }
            if ("success".equals(conclusion)) return "成功";
            if ("failure".equals(conclusion)) return "失败";
            if ("skipped".equals(conclusion)) return "跳过";
            return conclusion == null || conclusion.isEmpty() ? "完成" : conclusion;
        }
    }

    /** 拉一次运行的步骤列表（含失败在第几步），用来在软件里画官方步骤进度。 */
    public static void steps(final Context c, final String repoFull, final long runId,
                             final Callback<List<Step>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = request("GET", "/repos/" + repoFull + "/actions/runs/"
                            + runId + "/jobs", null);
                    org.json.JSONArray jobs = new JSONObject(body).optJSONArray("jobs");
                    List<Step> out = new ArrayList<>();
                    if (jobs != null && jobs.length() > 0) {
                        JSONObject job = jobs.getJSONObject(0);
                        for (int i = 1; i < jobs.length(); i++) {
                            if ("failure".equals(jobs.getJSONObject(i).optString("conclusion"))) {
                                job = jobs.getJSONObject(i);
                                break;
                            }
                        }
                        org.json.JSONArray arr = job.optJSONArray("steps");
                        if (arr != null) {
                            for (int i = 0; i < arr.length(); i++) {
                                JSONObject o = arr.getJSONObject(i);
                                Step st = new Step();
                                st.number = o.optInt("number", i + 1);
                                st.name = o.optString("name");
                                st.status = o.optString("status");
                                st.conclusion = o.optString("conclusion");
                                out.add(st);
                            }
                        }
                    }
                    deliver(cb, out, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 取构建日志原文（GitHub 会 302 到对象存储，跳转时不能再带 Authorization）。 */
    public static void jobLog(final Context c, final String repoFull, final long jobId,
                              final Callback<String> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String url = API + "/repos/" + repoFull + "/actions/jobs/" + jobId + "/logs";
                    String text = fetch(url);
                    deliver(cb, text == null ? "" : text, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    private static String fetch(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(12000);
        c.setReadTimeout(30000);
        c.setRequestProperty("Accept", "application/vnd.github+json");
        c.setRequestProperty("User-Agent", "XunLiu-Android/1.11");
        String token = token(AppHolder.ctx());
        if (token != null && !token.isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + token.trim());
        }
        int code = c.getResponseCode();
        if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
            String loc = c.getHeaderField("Location");
            c.disconnect();
            if (loc == null) throw new Exception("日志跳转失败");
            return fetchPlain(loc);
        }
        InputStream in = code >= 400 ? c.getErrorStream() : c.getInputStream();
        String text = read(in);
        c.disconnect();
        if (code == 404) throw new Exception("日志还没生成（编译可能还在跑）");
        if (code >= 400) throw new Exception("取日志失败（" + code + "）");
        return text;
    }

    private static String fetchPlain(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(12000);
        c.setReadTimeout(30000);
        InputStream in = c.getInputStream();
        String text = read(in);
        c.disconnect();
        return text;
    }

    /** 产物列表。 */
    public static class Artifact {
        public long id;
        public String name = "";
        public long size;
        public boolean expired;
    }

    public static void artifacts(final Context c, final String repoFull, final long runId,
                                 final Callback<List<Artifact>> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    String body = request("GET", "/repos/" + repoFull + "/actions/runs/"
                            + runId + "/artifacts", null);
                    org.json.JSONArray arr = new JSONObject(body).optJSONArray("artifacts");
                    List<Artifact> out = new ArrayList<>();
                    if (arr != null) {
                        for (int i = 0; i < arr.length(); i++) {
                            JSONObject o = arr.getJSONObject(i);
                            Artifact a = new Artifact();
                            a.id = o.optLong("id");
                            a.name = o.optString("name");
                            a.size = o.optLong("size_in_bytes");
                            a.expired = o.optBoolean("expired");
                            out.add(a);
                        }
                    }
                    deliver(cb, out, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    /** 下载产物（是个 zip，里面装着 apk 和 build.log）。 */
    public static void downloadArtifact(final Context c, final String repoFull, final long artifactId,
                                        final Callback<byte[]> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                try {
                    byte[] data = fetchBytes(API + "/repos/" + repoFull
                            + "/actions/artifacts/" + artifactId + "/zip");
                    deliver(cb, data, null);
                } catch (Exception e) {
                    deliver(cb, null, msg(e));
                }
            }
        });
    }

    private static byte[] fetchBytes(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(false);
        c.setConnectTimeout(12000);
        c.setReadTimeout(60000);
        c.setRequestProperty("User-Agent", "XunLiu-Android/1.11");
        String token = token(AppHolder.ctx());
        if (token != null && !token.isEmpty()) {
            c.setRequestProperty("Authorization", "Bearer " + token.trim());
        }
        int code = c.getResponseCode();
        if (code == 301 || code == 302 || code == 303 || code == 307 || code == 308) {
            String loc = c.getHeaderField("Location");
            c.disconnect();
            if (loc == null) throw new Exception("下载跳转失败");
            return fetchBytesPlain(loc);
        }
        if (code >= 400) {
            c.disconnect();
            throw new Exception("下载产物失败（" + code + "）");
        }
        InputStream in = c.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        c.disconnect();
        return bo.toByteArray();
    }

    private static byte[] fetchBytesPlain(String url) throws Exception {
        HttpURLConnection c = (HttpURLConnection) new URL(url).openConnection();
        c.setInstanceFollowRedirects(true);
        c.setConnectTimeout(12000);
        c.setReadTimeout(60000);
        InputStream in = c.getInputStream();
        ByteArrayOutputStream bo = new ByteArrayOutputStream();
        byte[] buf = new byte[16384];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        c.disconnect();
        return bo.toByteArray();
    }

    /** 直接提交一段文本内容（相当于在线编辑器）。 */
    public static void putText(final Context c, final String repoFull, final String path,
                               final String text, final String message, final Callback<String> cb) {
        byte[] bytes;
        try {
            bytes = text.getBytes("UTF-8");
        } catch (Exception e) {
            bytes = text.getBytes();
        }
        putFile(c, repoFull, path, bytes, message, cb);
    }

    private static String existingSha(String url) {
        try {
            String body = request("GET", url, null);
            JSONObject o = new JSONObject(body);
            String sha = o.optString("sha");
            return sha == null || sha.isEmpty() ? null : sha;
        } catch (Exception e) {
            return null;
        }
    }

    public static void defaultBranchName(final String repoFull, final Callback<String> cb) {
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                deliver(cb, defaultBranch(repoFull), null);
            }
        });
    }

    private static String defaultBranch(String repoFull) {
        try {
            String body = request("GET", "/repos/" + repoFull, null);
            String d = new JSONObject(body).optString("default_branch");
            if (d != null && !d.isEmpty()) return d;
        } catch (Exception ignored) {
        }
        return "main";
    }

    private static String msg(Exception e) {
        String m = e.getMessage();
        return m == null || m.isEmpty() ? "网络异常，稍后再试" : m;
    }
}
