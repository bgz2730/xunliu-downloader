package com.xunliu.downloader;

import android.content.Context;
import android.content.SharedPreferences;
import android.text.TextUtils;

import org.json.JSONArray;
import org.json.JSONObject;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * 作者动态：把你关注的资源背后的 GitHub 账号盯起来。
 *  · 最新发布（ReleaseEvent）
 *  · 代码提交（PushEvent）
 *  · 新建仓库 / 标签（CreateEvent）
 *  · 论坛讨论（DiscussionEvent / DiscussionCommentEvent）、issue、PR
 *  · 个人主页变化（简介改了、公开仓库数量变了）
 * 事件按 id 去重，第一次盯某个作者只「记账」不刷消息，避免一上来把历史动态全灌进消息里。
 */
public final class AuthorFeed {

    public interface Done {
        void onDone(int added, String error);
    }

    /** 一次最多盯几个作者（额度和噪音都要控）。 */
    private static final int MAX_AUTHORS = 4;
    private static final int PER_PAGE = 20;
    private static final String PREF = "xunliu_author";
    private static final int SEEN_MAX = 400;

    /** 本轮抓到的新动态，跑完统一发一条系统通知（AI 式的一句话总结）。 */
    private static final List<String> NEWS = new ArrayList<>();

    private AuthorFeed() {
    }

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(PREF, Context.MODE_PRIVATE);
    }

    /** 关注里出现过的作者（去重、保序）。 */
    public static List<String> owners(Context c) {
        Set<String> out = new LinkedHashSet<>();
        for (Follows.Item it : Follows.all(c)) {
            String o = it.owner;
            if (o == null) continue;
            o = o.trim();
            if (o.isEmpty()) {
                int i = it.full == null ? -1 : it.full.indexOf('/');
                if (i > 0) o = it.full.substring(0, i);
            }
            if (!o.isEmpty()) out.add(o);
        }
        List<String> list = new ArrayList<>(out);
        if (list.size() > MAX_AUTHORS) list = list.subList(0, MAX_AUTHORS);
        return list;
    }

    public static long lastCheck(Context c) {
        return sp(c).getLong("last", 0);
    }

    /** 检查间隔：登录后 90 秒一轮（额度够），没登录 15 分钟一轮（匿名只有 60 次/小时）。 */
    public static long intervalMs(Context c) {
        return GithubApi.hasToken(c) ? 90_000L : 15 * 60_000L;
    }

    public static boolean due(Context c) {
        return System.currentTimeMillis() - lastCheck(c) >= intervalMs(c);
    }

    /** 跑一轮：作者 0 → n 串行，任何一个出限流就收工。 */
    public static void check(final Context ctx, final Done done) {
        final Context app = ctx.getApplicationContext();
        final List<String> owners = owners(app);
        NEWS.clear();
        sp(app).edit().putLong("last", System.currentTimeMillis()).apply();
        if (owners.isEmpty()) {
            if (done != null) done.onDone(0, null);
            return;
        }
        step(app, owners, 0, 0, null, done);
    }

    private static void step(final Context c, final List<String> owners, final int i,
                             final int added, final String err, final Done done) {
        if (i >= owners.size()) {
            if (!NEWS.isEmpty()) Notify.authorUpdate(c, NEWS);
            if (done != null) done.onDone(added, err);
            return;
        }
        final String owner = owners.get(i);
        Gh.get(c, "/users/" + owner + "/events/public?per_page=" + PER_PAGE, new Gh.Cb() {
            @Override
            public void on(String body, String error) {
                int add = added;
                String e = error;
                if (Gh.limited(error)) {
                    // 限流了就别再连着打了，下一轮再说
                    if (done != null) done.onDone(add, "GitHub 接口限流，稍后自动重试");
                    return;
                }
                if (body != null && !body.trim().isEmpty()) {
                    try {
                        add += handleEvents(c, owner, new JSONArray(body));
                    } catch (Throwable t) {
                        e = "作者动态解析失败：" + t.getMessage();
                    }
                    maybeProfile(c, owner);
                } else if (error != null) {
                    e = error;
                }
                step(c, owners, i + 1, add, e, done);
            }
        });
    }

    /** 解析事件数组，新的写消息，全部的 id 记账。 */
    private static int handleEvents(Context c, String owner, JSONArray arr) {
        Set<String> seen = seen(c);
        boolean primed = sp(c).getBoolean("init_" + owner, false);
        int added = 0;
        List<String> fresh = new ArrayList<>();
        // 事件是从新到旧返回的，先收集再统一倒序写入，保证消息顺序自然
        JSONArray keep = new JSONArray();
        for (int i = 0; i < arr.length(); i++) {
            JSONObject ev = arr.optJSONObject(i);
            if (ev == null) continue;
            String id = ev.optString("id");
            if (id.isEmpty() || seen.contains(id)) continue;
            keep.put(ev);
            seen.add(id);
        }
        // 从旧到新写消息
        List<JSONObject> ordered = new ArrayList<>();
        for (int i = keep.length() - 1; i >= 0; i--) {
            JSONObject ev = keep.optJSONObject(i);
            if (ev != null) ordered.add(ev);
        }
        if (!primed) {
            // 第一次盯这个作者：只记账，不拿历史动态刷屏
            saveSeen(c, seen);
            sp(c).edit().putBoolean("init_" + owner, true).apply();
            return 0;
        }
        for (JSONObject ev : ordered) {
            String line = describe(ev);
            if (line == null) continue;
            Msgs.addAuthor(c, owner, typeOf(ev), line, repoOf(ev));
            if (NEWS.size() < 4) NEWS.add("@" + owner + " " + line);
            added++;
        }
        saveSeen(c, seen);
        return added;
    }

    /** 把一条事件翻译成一句中文。返回 null 表示不关心的类型。 */
    private static String describe(JSONObject ev) {
        String type = ev.optString("type");
        JSONObject p = ev.optJSONObject("payload");
        String repo = repoOf(ev);
        String shortRepo = repo.isEmpty() ? "" : repo.substring(repo.indexOf('/') + 1);
        if (p == null) p = new JSONObject();
        switch (type) {
            case "ReleaseEvent": {
                JSONObject rel = p.optJSONObject("release");
                String tag = rel == null ? "" : rel.optString("tag_name");
                String name = rel == null ? "" : rel.optString("name");
                String body = rel == null ? "" : Notes.summarize(rel.optString("body"), 70)
                        .replace("\n", " ").replace("· ", "").trim();
                String head = "发布了 " + (TextUtils.isEmpty(name) ? Ver.pretty(tag) : name)
                        + (shortRepo.isEmpty() ? "" : " · " + shortRepo);
                return TextUtils.isEmpty(body) ? head : head + "：" + body;
            }
            case "PushEvent": {
                int n = 0;
                JSONArray commits = p.optJSONArray("commits");
                if (commits != null) n = commits.length();
                String ref = p.optString("ref").replace("refs/heads/", "");
                return "推送了 " + (n > 0 ? n + " 个提交" : "代码")
                        + (ref.isEmpty() ? "" : " 到 " + ref)
                        + (shortRepo.isEmpty() ? "" : " · " + shortRepo);
            }
            case "CreateEvent": {
                String refType = p.optString("ref_type");
                String ref = p.optString("ref");
                if ("repository".equals(refType)) {
                    return "新建了仓库 " + (TextUtils.isEmpty(ref) ? shortRepo : ref);
                }
                if ("tag".equals(refType)) return "新建了标签 " + ref + " · " + shortRepo;
                return "新建了分支 " + ref + " · " + shortRepo;
            }
            case "IssuesEvent": {
                JSONObject issue = p.optJSONObject("issue");
                if (issue == null) return null;
                String action = p.optString("action");
                String title = issue.optString("title");
                int number = issue.optInt("number");
                String verb = "opened".equals(action) ? "开了 issue" :
                        ("closed".equals(action) ? "关闭了 issue" : "更新了 issue");
                return verb + " #" + number + " " + trim(title, 40) + " · " + shortRepo;
            }
            case "IssueCommentEvent": {
                JSONObject issue = p.optJSONObject("issue");
                if (issue == null) return null;
                return "在 issue #" + issue.optInt("number") + " 里回复了 · " + shortRepo;
            }
            case "DiscussionEvent": {
                JSONObject d = p.optJSONObject("discussion");
                String title = d == null ? "" : d.optString("title");
                return "发起了论坛讨论「" + trim(title, 40) + "」· " + shortRepo;
            }
            case "DiscussionCommentEvent": {
                JSONObject d = p.optJSONObject("discussion");
                String title = d == null ? "" : d.optString("title");
                return "在论坛讨论「" + trim(title, 40) + "」里回复了 · " + shortRepo;
            }
            case "PullRequestEvent": {
                JSONObject pr = p.optJSONObject("pull_request");
                if (pr == null) return null;
                String action = p.optString("action");
                String title = pr.optString("title");
                String verb = "opened".equals(action) ? "提交了 PR" :
                        ("closed".equals(action) ? "合并/关闭了 PR" : "更新了 PR");
                return verb + " #" + pr.optInt("number") + " " + trim(title, 36) + " · " + shortRepo;
            }
            case "ForkEvent":
                return "fork 了 " + shortRepo;
            case "PublicEvent":
                return "把 " + shortRepo + " 开源了";
            default:
                return null;
        }
    }

    private static String typeOf(JSONObject ev) {
        String t = ev.optString("type");
        if ("ReleaseEvent".equals(t)) return "发布";
        if ("DiscussionEvent".equals(t) || "DiscussionCommentEvent".equals(t)) return "讨论";
        if ("PushEvent".equals(t) || "CreateEvent".equals(t)) return "代码";
        if (t.endsWith("Event")) return t.substring(0, t.length() - 5);
        return "动态";
    }

    private static String repoOf(JSONObject ev) {
        JSONObject repo = ev.optJSONObject("repo");
        return repo == null ? "" : repo.optString("name");
    }

    /** 个人主页：简介 / 公开仓库数变了就说一句（6 小时最多查一次，省额度）。 */
    private static void maybeProfile(final Context c, final String owner) {
        long last = sp(c).getLong("prof_" + owner, 0);
        if (System.currentTimeMillis() - last < 6 * 3600 * 1000L) return;
        sp(c).edit().putLong("prof_" + owner, System.currentTimeMillis()).apply();
        Gh.get(c, "/users/" + owner, new Gh.Cb() {
            @Override
            public void on(String body, String error) {
                if (body == null || body.trim().isEmpty()) return;
                try {
                    JSONObject o = new JSONObject(body);
                    String bio = o.optString("bio");
                    int repos = o.optInt("public_repos");
                    int followers = o.optInt("followers");
                    String now = bio + "|" + repos + "|" + followers;
                    String last = sp(c).getString("profile_" + owner, "");
                    if (!last.isEmpty() && !last.equals(now)) {
                        String detail = "主页有更新 · 公开仓库 " + repos + " 个 · 关注者 " + followers
                                + (TextUtils.isEmpty(bio) ? "" : "\n简介：" + trim(bio, 60));
                        Msgs.addAuthor(c, owner, "主页", detail, owner);
                    }
                    sp(c).edit().putString("profile_" + owner, now).apply();
                } catch (Throwable ignored) {
                }
            }
        });
    }

    private static Set<String> seen(Context c) {
        Set<String> out = new LinkedHashSet<>();
        String raw = sp(c).getString("seen", "");
        if (raw == null || raw.isEmpty()) return out;
        try {
            JSONArray arr = new JSONArray(raw);
            for (int i = 0; i < arr.length(); i++) out.add(arr.optString(i));
        } catch (Exception ignored) {
        }
        return out;
    }

    private static void saveSeen(Context c, Set<String> seen) {
        List<String> list = new ArrayList<>(seen);
        JSONArray arr = new JSONArray();
        int start = Math.max(0, list.size() - SEEN_MAX);
        for (int i = start; i < list.size(); i++) arr.put(list.get(i));
        sp(c).edit().putString("seen", arr.toString()).apply();
    }

    private static String trim(String s, int n) {
        if (s == null) return "";
        s = s.replace("\n", " ").trim();
        return s.length() <= n ? s : s.substring(0, n) + "…";
    }

    /** 给关注页/消息页看的：作者名列表（一行文本）。 */
    public static String summary(Context c) {
        List<String> o = owners(c);
        if (o.isEmpty()) return "关注资源后自动盯住作者动态";
        StringBuilder sb = new StringBuilder();
        for (String s : o) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(s);
        }
        return "盯着 " + sb;
    }

    @SuppressWarnings("unused")
    private static String lower(String s) {
        return s == null ? "" : s.toLowerCase(Locale.US);
    }
}
