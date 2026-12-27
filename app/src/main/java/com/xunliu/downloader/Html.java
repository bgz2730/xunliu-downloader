package com.xunliu.downloader;

/**
 * GitHub 评论 / Release 正文里的 HTML 清洗（2.16.11）。
 *
 * 问题：消息页直接显示 `&lt;img src="…"&gt;` 这种原始标签，一屏全是尖括号。
 * 做法：图片换成人话「[图片]」，其余标签去掉，常见实体反转义，连续空行压成一行。
 * 不做富文本渲染（不引依赖、不加载网络图），只保证「不裸露标签」。
 */
public final class Html {

    private Html() {
    }

    public static String plain(String src) {
        if (src == null || src.isEmpty()) return "";
        String s = src;
        // 图片：<img>/<picture>/<source>（GitHub 的 camo 图常见这几种）和 markdown 图片都换成一句人话
        s = s.replaceAll("(?i)<img[^>]*>", "[图片] ");
        s = s.replaceAll("(?i)</?(picture|source|figure|figcaption)[^>]*>", " ");
        s = s.replaceAll("(?i)<video[^>]*>", "[视频] ");
        s = s.replaceAll("!\\[[^\\]]*\\]\\([^)]*\\)", "[图片] ");
        // 链接 <a href="u">文字</a> / <a href='u'>文字</a> → 文字（只留文字，不留尖括号）
        s = s.replaceAll("(?is)<a\\s[^>]*href=\"([^\"]{0,120})\"[^>]*>(.*?)</a>", "$2");
        s = s.replaceAll("(?is)<a\\s[^>]*href='([^']{0,120})'[^>]*>(.*?)</a>", "$2");
        // 自闭合/残留的 <a ...>（没有配对结束标签）也别裸奔
        s = s.replaceAll("(?is)<a\\s[^>]*>", "");
        s = s.replaceAll("(?is)</a>", "");
        // 换行类标签先变成真换行，其余标签直接去掉
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</p>", "\n");
        s = s.replaceAll("(?s)<[^>]+>", "");
        // 常见实体
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&#x27;", "'").replace("&apos;", "'");
        // 压缩空白：行内多空格合一，连续空行合一
        s = s.replaceAll("[ \\t\\x0B\\f\\r]+", " ");
        s = s.replaceAll(" *\\n *", "\n");
        s = s.replaceAll("\\n{2,}", "\n");
        return s.trim();
    }

    /**
     * 评论正文清洗：把「邮件转发」带来的垃圾整段切掉。
     *
     * 真机上的评论长这样：
     *   抖音版本 41.7.0 最新版 每次打开都会出现 qq 微信里打开相机也是黑屏不显示画面
     *   ---原始邮件---
     *   发件人: ***@***.***
     *   发送时间: 2026年12月27日(周日) 晚上9:37
     *   收件人: ***@***.***;
     *   抄送: ...
     *   主题: Re: [tiann/iDroid] 测试版抖音登录弹窗黑屏 (Issue #5343)
     *
     * 做法：先在第一个引用标记处截断，再逐行扔掉邮件头样式的行，最后压掉空行。
     * 只保留「人真的写的那句话」，不做任何语义改写。
     */
    public static String comment(String src) {
        String s = plain(src);
        if (s.isEmpty()) return "";
        String[] cutters = {
                "-{2,}\\s*原始邮件\\s*-{2,}",
                "-{2,}\\s*Original Message\\s*-{2,}",
                "_{5,}",
                "(?m)^\\s*发件人\\s*[:：]",
                "(?m)^\\s*发件时间\\s*[:：]",
                "(?m)^\\s*发送时间\\s*[:：]",
                "(?m)^\\s*从我的\\s*.*?\\s*发送",
                "(?m)^\\s*From\\s*:",
                "(?m)^\\s*Sent\\s*:",
                "(?m)^\\s*On\\s.{0,120}wrote\\s*:",
                "(?m)^\\s*.{0,60}写道\\s*[:：]\\s*$"
        };
        for (String p : cutters) {
            java.util.regex.Matcher m =
                    java.util.regex.Pattern.compile(p, java.util.regex.Pattern.CASE_INSENSITIVE
                            | java.util.regex.Pattern.MULTILINE).matcher(s);
            if (m.find()) s = s.substring(0, m.start());
        }
        StringBuilder out = new StringBuilder();
        for (String line : s.split("\n")) {
            String t = line.trim();
            if (t.matches("(?i)^(发件人|发送时间|发件时间|收件人|抄送|密送|主题|日期|from|to|cc|bcc|"
                    + "subject|date|reply-to|sender|importance)\\s*[:：].*")) continue;
            // 被 GitHub 脱敏成 ***@***.*** 的纯邮箱行；单独一行留着也没意义
            if (t.matches("^\\*{0,3}@?[\\w.*-]+@[\\w.*-]+\\*{0,3};?$")) continue;
            if (t.matches("^[-–—_=]{3,}$")) continue;
            out.append(line).append('\n');
        }
        String r = out.toString();
        r = r.replaceAll("[ \\t]+", " ");
        r = r.replaceAll(" *\\n *", "\n");
        r = r.replaceAll("\n{2,}", "\n");
        return r.trim();
    }

    /** 一句话摘要：机器人播报 / 批量动态默认只露一行，不再铺一大段英文日志。 */
    public static String brief(String src, int max) {
        String s = comment(src).replace('\n', ' ').replaceAll("\\s{2,}", " ").trim();
        if (s.isEmpty()) return "";
        int limit = max <= 0 ? 80 : max;
        int cut = Math.min(s.length(), limit);
        java.util.regex.Matcher m =
                java.util.regex.Pattern.compile("[。！？!?]").matcher(s);
        if (m.find() && m.start() + 1 <= limit && m.start() + 1 >= 8) cut = m.start() + 1;
        return cut >= s.length() ? s : s.substring(0, cut).trim() + "…";
    }

    /** 有图但正文清空后只剩占位时，给一句更好读的话。 */
    public static String orHint(String plain, String hint) {
        if (plain == null || plain.trim().isEmpty() || "[图片]".equals(plain.trim())) {
            return hint == null ? "[图片]" : hint;
        }
        return plain;
    }
}
