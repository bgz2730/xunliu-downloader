package com.xunliu.downloader;

import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 从一段任意文字里认出 GitHub 仓库（2.28.0，照 GitApps v1.6.3 的 link_parse.dart）。
 *
 * <p>为什么要有：用户最常做的动作是「在群里看到一条链接 → 想装」。以前只能自己从网址里
 * 抠出 owner/repo 再敲进搜索框，抠错一个字母就搜不到。现在粘整段话进去就行。
 *
 * <p>安全口径跟参考实现一致（防仿冒，这一点比自己写正则更要紧）：
 * <ul>
 *   <li>主机锚定：只认行首/空白/括号/引号之后的 {@code github.com}，
 *       {@code evilgithub.com}、{@code github.com.evil.com}、{@code evil.com/github.com/..}、
 *       {@code github.com@evil.com} 一律不认；</li>
 *   <li>{@code owner} 必须是字母数字或连字符开头；{@code repo} 允许点、下划线、连字符；</li>
 *   <li>拒 {@code ..} 穿越段与保留字（settings / marketplace / explore / topics / trending …）；</li>
 *   <li>去掉 {@code .git} 后缀与句末标点（中文句号、括号也去）。</li>
 * </ul>
 */
final class LinkParse {

    private static final Pattern URL = Pattern.compile(
            "(?:^|[\\s(<\\[【（\"'：:])(?:https?://)?(?:www\\.)?github\\.com/"
                    + "([A-Za-z0-9][A-Za-z0-9-]*)/([A-Za-z0-9_.-]+)",
            Pattern.CASE_INSENSITIVE);

    private static final Pattern SHORT = Pattern.compile(
            "^([A-Za-z0-9][A-Za-z0-9-]*)/([A-Za-z0-9_.-]+)$");

    /** 这些是站内页面，不是仓库。 */
    private static final String[] RESERVED = {
            "settings", "marketplace", "explore", "topics", "trending", "collections",
            "sponsors", "features", "about", "pricing", "login", "join", "search",
            "notifications", "new", "organizations", "users", "apps", "site", "security",
            "enterprise", "customer-stories", "readme", "events", "dashboard"
    };

    private LinkParse() {
    }

    /** 解析成功返回 "owner/repo"（原样大小写），失败返回 null。 */
    static String parse(String raw) {
        if (raw == null) return null;
        String text = raw.trim();
        if (text.isEmpty() || text.length() > 4000) return null;
        String owner;
        String repo;
        Matcher m = URL.matcher(text);
        if (m.find()) {
            owner = m.group(1);
            repo = m.group(2);
        } else {
            Matcher s = SHORT.matcher(text);
            if (!s.matches()) return null;
            owner = s.group(1);
            repo = s.group(2);
        }
        if (repo.toLowerCase(Locale.US).endsWith(".git")) {
            repo = repo.substring(0, repo.length() - 4);
        }
        // 句末标点（中英文都去）
        repo = repo.replaceAll("[.,;:!?)）】]+$", "");
        if (owner.isEmpty() || repo.isEmpty()) return null;
        if (owner.contains("..") || repo.contains("..")) return null;
        String lo = owner.toLowerCase(Locale.US);
        for (String r : RESERVED) {
            if (r.equals(lo)) return null;
        }
        if (repo.length() < 1 || repo.length() > 100) return null;
        return owner + "/" + repo;
    }
}
