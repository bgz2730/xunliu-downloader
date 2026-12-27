package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 交流流：把「我的关注」里每个仓库的 issue / 讨论区新发言抓回来，聊天式显示。
 *  · 说话人、头像、正文、原帖编号全带上，像群聊一样按时间倒序铺在消息页；
 *  · 第一次盯某个仓库只记时间点，不把历史几百条灌进来；
 *  · 一条最多 320 字，够看观点又不至于把列表撑爆。
 */
public final class ChatFeed {

    public interface Done {
        void onDone(int added, String error);
    }

    private static final String PREF = "xunliu_chat";
    private static final int MAX_REPOS = 6;
    private static final int PER_PAGE = 6;

    private ChatFeed() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 登录后 2 分钟一轮，匿名 10 分钟一轮，别把额度烧完。 */
    public static boolean due(Context c) {
        long gap = GithubApi.hasToken(c) ? 120_000L : 10 * 60_000L;
        return System.currentTimeMillis() - sp(c).getLong("last", 0) >= gap;
    }

    public static void check(final Context ctx, final Done done) {
        final Context app = ctx.getApplicationContext();
        sp(app).edit().putLong("last", System.currentTimeMillis()).apply();
        final List<String> repos = new ArrayList<>();
        for (Follows.Item it : Follows.all(app)) {
            if (it.full != null && !it.full.isEmpty() && !repos.contains(it.full)) repos.add(it.full);
            if (repos.size() >= MAX_REPOS) break;
        }
        if (repos.isEmpty()) {
            if (done != null) done.onDone(0, null);
            return;
        }
        step(app, repos, 0, 0, null, done);
    }

    private static void step(final Context c, final List<String> repos, final int i,
                             final int added, final String err, final Done done) {
        if (i >= repos.size()) {
            if (done != null) done.onDone(added, err);
            return;
        }
        final String full = repos.get(i);
        Gh.get(c, "/repos/" + full + "/issues/comments?per_page=" + PER_PAGE
                + "&sort=created&direction=desc", new Gh.Cb() {
            @Override
            public void on(String body, String error) {
                int add = added;
                String e = error;
                if (Gh.limited(error)) {
                    if (done != null) done.onDone(add, "接口限流，稍后再抓");
                    return;
                }
                if (body != null && !body.trim().isEmpty()) {
                    try {
                        add += handle(c, full, new JSONArray(body));
                    } catch (Throwable t) {
                        e = "交流内容解析失败：" + t.getMessage();
                    }
                } else if (error != null) {
                    e = error;
                }
                step(c, repos, i + 1, add, e, done);
            }
        });
    }

    private static int handle(Context c, String full, JSONArray arr) {
        SharedPreferences sp = sp(c);
        String key = "since_" + full.replace('/', '_');
        long since = sp.getLong(key, 0L);
        long newest = since;
        int added = 0;
        List<JSONObject> ordered = new ArrayList<>();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject o = arr.optJSONObject(i);
            if (o != null) ordered.add(o);
        }
        // 接口是「新的在前」。首次盯这个仓库时回填最近 4 条：
        // 以前首轮只记时间点、什么也不写，消息页就永远是空的，用户自然看不到「谁在说」。
        int start = since == 0L ? Math.max(0, ordered.size() - 4) : 0;
        for (int i = ordered.size() - 1; i >= start; i--) {       // 旧的先写，列表顺序自然
            JSONObject o = ordered.get(i);
            long t = parseTime(o.optString("created_at"));
            if (t > newest) newest = t;
            if (since != 0L && t <= since) continue;
            JSONObject user = o.optJSONObject("user");
            String login = user == null ? "" : user.optString("login");
            if (login == null) login = "";
            login = login.trim();
            String avatar = user == null ? "" : user.optString("avatar_url");
            if (avatar.isEmpty() && !login.isEmpty()) avatar = "https://github.com/" + login + ".png?size=96";
            String text = o.optString("body");
            String url = o.optString("html_url");
            String topic = topicOf(url, full);
            // 说话人一定写清楚：接口临时没带 user 就用仓库主人兜底，绝不出现空白昵称
            String speaker = login.isEmpty() ? ownerOf(full) : login;
            if (Msgs.addChat(c, full, speaker, avatar, topic, text, url, t)) added++;
        }
        if (newest > since) sp.edit().putLong(key, newest).apply();
        return added;
    }

    private static String ownerOf(String full) {
        if (full == null) return "GitHub 用户";
        int i = full.indexOf('/');
        return i > 0 ? full.substring(0, i) : "GitHub 用户";
    }

    /** 从 html_url 里抠出「#编号」，做成「在 #402 交流 · 仓库名」。 */
    private static String topicOf(String url, String full) {
        String repo = full;
        int slash = full.indexOf('/');
        if (slash > 0) repo = full.substring(slash + 1);
        if (url != null) {
            int i = url.lastIndexOf("#issuecomment-");
            if (i > 0) {
                String tail = url.substring(0, i);
                int j = tail.lastIndexOf('/');
                if (j > 0) return "在 #" + tail.substring(j + 1) + " 交流 · " + repo;
            }
            int j = url.lastIndexOf('/');
            if (j > 0 && j + 1 < url.length()) {
                String n = url.substring(j + 1);
                if (TextUtils.isDigitsOnly(n)) return "在 #" + n + " 交流 · " + repo;
            }
        }
        return "交流 · " + repo;
    }

    private static long parseTime(String iso) {
        try {
            SimpleDateFormat f = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
            f.setTimeZone(java.util.TimeZone.getTimeZone("UTC"));
            return f.parse(iso).getTime();
        } catch (Exception e) {
            return System.currentTimeMillis();
        }
    }
}
