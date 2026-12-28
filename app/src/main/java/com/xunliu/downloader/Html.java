package com.xunliu.downloader;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * GitHub 评论 / Release 正文里的 HTML 清洗（2.16.11）。
 *
 * 问题：消息页直接显示 `&lt;img src="…"&gt;` 这种原始标签，一屏全是尖括号。
 * 做法：图片换成人话「[图片]」，其余标签去掉，常见实体反转义，连续空行压成一行。
 * 不做富文本渲染（不引依赖、不加载网络图），只保证「不裸露标签」。
 *
 * 2.20.3 性能修复：这里的正则以前是「用到才编译」——plain() 里每条 replaceAll 编一次，
 * comment() 里 11 条截断规则每条 Pattern.compile，逐行还有 3 次 String.matches（同样要编译）。
 * 一屏十来条评论 = 几百次正则编译，真机日志里就是
 *   main.msg 主线程单条消息 230ms / 374ms、frame.stall 单帧 541ms
 * 栈顶全在 java.util.regex.Pattern.compile。现在全部预编译成常量，并给清洗结果加一层小缓存。
 */
public final class Html {

    private Html() {
    }

    // ---------------------------------------------------------------- 预编译正则

    /** 引用块 / 邮件转发的截断标记：命中就把它后面的全扔掉。 */
    private static final Pattern[] P_CUTTERS = {
            Pattern.compile("-{2,}\\s*原始邮件\\s*-{2,}", Pattern.CASE_INSENSITIVE),
            Pattern.compile("-{2,}\\s*Original Message\\s*-{2,}", Pattern.CASE_INSENSITIVE),
            Pattern.compile("_{5,}"),
            Pattern.compile("(?m)^\\s*发件人\\s*[:：]"),
            Pattern.compile("(?m)^\\s*发件时间\\s*[:：]"),
            Pattern.compile("(?m)^\\s*发送时间\\s*[:：]"),
            Pattern.compile("(?m)^\\s*从我的\\s*.*?\\s*发送"),
            Pattern.compile("(?m)^\\s*From\\s*:", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(?m)^\\s*Sent\\s*:", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(?m)^\\s*On\\s.{0,120}wrote\\s*:", Pattern.CASE_INSENSITIVE),
            Pattern.compile("(?m)^\\s*.{0,60}写道\\s*[:：]\\s*$", Pattern.CASE_INSENSITIVE),
    };

    /** 邮件头行（发件人 / 收件人 / 主题…）。 */
    private static final Pattern P_HEADER_LINE = Pattern.compile(
            "^\\s*(发件人|发送时间|发件时间|收件人|抄送|密送|主题|日期|from|to|cc|bcc"
                    + "|subject|date|reply-to|sender|importance)\\s*[:：].*",
            Pattern.CASE_INSENSITIVE);
    /** 被 GitHub 脱敏成 ***@***.*** 的纯邮箱行。 */
    private static final Pattern P_EMAIL_LINE =
            Pattern.compile("^\\*{0,3}@?[\\w.*-]+@[\\w.*-]+\\*{0,3};?$");
    /** 分隔线 --- / ___ / === 。 */
    private static final Pattern P_RULE_LINE = Pattern.compile("^[-–—_=]{3,}$");

    private static final Pattern P_IMG = Pattern.compile("(?i)<img[^>]*>");
    private static final Pattern P_MEDIA_TAG =
            Pattern.compile("(?i)</?(picture|source|figure|figcaption)[^>]*>");
    private static final Pattern P_VIDEO = Pattern.compile("(?i)<video[^>]*>");
    private static final Pattern P_MD_IMG = Pattern.compile("!\\[[^\\]]*\\]\\([^)]*\\)");
    private static final Pattern P_A_DOUBLE =
            Pattern.compile("(?is)<a\\s[^>]*href=\"([^\"]{0,120})\"[^>]*>(.*?)</a>");
    private static final Pattern P_A_SINGLE =
            Pattern.compile("(?is)<a\\s[^>]*href='([^']{0,120})'[^>]*>(.*?)</a>");
    private static final Pattern P_A_OPEN = Pattern.compile("(?is)<a\\s[^>]*>");
    private static final Pattern P_A_CLOSE = Pattern.compile("(?is)</a>");
    private static final Pattern P_BR = Pattern.compile("(?i)<br\\s*/?>");
    private static final Pattern P_P_CLOSE = Pattern.compile("(?i)</p>");
    private static final Pattern P_ANY_TAG = Pattern.compile("(?s)<[^>]+>");
    private static final Pattern P_INLINE_SPACE = Pattern.compile("[ \\t\\x0B\\f\\r]+");
    private static final Pattern P_LINE_PAD = Pattern.compile(" *\\n *");
    private static final Pattern P_MULTI_NL = Pattern.compile("\\n{2,}");
    /** 句末标点（brief() 找摘要切点用）。 */
    private static final Pattern P_SENTENCE_END = Pattern.compile("[。！？!?]");

    /**
     * 清洗结果缓存：消息页每次 rebuild 都会把同几条评论再洗一遍，
     * 「切 Tab 回来 / 收到新消息 / 刷新」时会反复命中同一批正文。
     * 只缓存小文本（>8KB 的不缓存，避免白占内存）。
     */
    private static final int CACHE_MAX = 96;
    private static final Object CACHE_LOCK = new Object();
    private static final LinkedHashMap<String, String> CACHE =
            new LinkedHashMap<String, String>(CACHE_MAX, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(Map.Entry<String, String> e) {
                    return size() > CACHE_MAX;
                }
            };

    public static String plain(String src) {
        if (src == null || src.isEmpty()) return "";
        String s = src;
        // 图片：<img>/<picture>/<source>（GitHub 的 camo 图常见这几种）和 markdown 图片都换成一句人话
        s = P_IMG.matcher(s).replaceAll("[图片] ");
        s = P_MEDIA_TAG.matcher(s).replaceAll(" ");
        s = P_VIDEO.matcher(s).replaceAll("[视频] ");
        s = P_MD_IMG.matcher(s).replaceAll("[图片] ");
        // 链接 <a href="u">文字</a> / <a href='u'>文字</a> → 文字（只留文字，不留尖括号）
        s = P_A_DOUBLE.matcher(s).replaceAll("$2");
        s = P_A_SINGLE.matcher(s).replaceAll("$2");
        // 自闭合/残留的 <a ...>（没有配对结束标签）也别裸奔
        s = P_A_OPEN.matcher(s).replaceAll("");
        s = P_A_CLOSE.matcher(s).replaceAll("");
        // 换行类标签先变成真换行，其余标签直接去掉
        s = P_BR.matcher(s).replaceAll("\n");
        s = P_P_CLOSE.matcher(s).replaceAll("\n");
        s = P_ANY_TAG.matcher(s).replaceAll("");
        // 常见实体
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'")
                .replace("&#x27;", "'").replace("&apos;", "'");
        // 压缩空白：行内多空格合一，连续空行合一
        s = P_INLINE_SPACE.matcher(s).replaceAll(" ");
        s = P_LINE_PAD.matcher(s).replaceAll("\n");
        s = P_MULTI_NL.matcher(s).replaceAll("\n");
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
        if (src == null || src.isEmpty()) return "";
        boolean cacheable = src.length() <= 8192;
        if (cacheable) {
            synchronized (CACHE_LOCK) {
                String hit = CACHE.get(src);
                if (hit != null) return hit;
            }
        }
        String s = plain(src);
        if (s.isEmpty()) return "";
        for (Pattern p : P_CUTTERS) {
            Matcher m = p.matcher(s);
            if (m.find()) s = s.substring(0, m.start());
        }
        StringBuilder out = new StringBuilder(s.length());
        for (String line : s.split("\n")) {
            String t = line.trim();
            if (P_HEADER_LINE.matcher(t).matches()) continue;
            if (P_EMAIL_LINE.matcher(t).matches()) continue;
            if (P_RULE_LINE.matcher(t).matches()) continue;
            out.append(line).append('\n');
        }
        String r = out.toString();
        r = P_INLINE_SPACE.matcher(r).replaceAll(" ");
        r = P_LINE_PAD.matcher(r).replaceAll("\n");
        r = P_MULTI_NL.matcher(r).replaceAll("\n");
        r = r.trim();
        if (cacheable) {
            synchronized (CACHE_LOCK) {
                CACHE.put(src, r);
            }
        }
        return r;
    }

    /** 一句话摘要：机器人播报 / 批量动态默认只露一行，不再铺一大段英文日志。 */
    public static String brief(String src, int max) {
        String s = comment(src).replace('\n', ' ').replaceAll("\\s{2,}", " ").trim();
        if (s.isEmpty()) return "";
        int limit = max <= 0 ? 80 : max;
        int cut = Math.min(s.length(), limit);
        Matcher m = P_SENTENCE_END.matcher(s);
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
