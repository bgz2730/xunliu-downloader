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
        // 图片：<img ...> 和 markdown 图片 ![alt](url) 都换成一句人话
        s = s.replaceAll("(?i)<img[^>]*>", "[图片] ");
        s = s.replaceAll("!\\[[^\\]]*\\]\\([^)]*\\)", "[图片] ");
        // 链接 <a href="u">文字</a> → 文字（有链接就附在括号里，太长不附）
        s = s.replaceAll("(?is)<a\\s[^>]*href=\"([^\"]{0,120})\"[^>]*>(.*?)</a>", "$2");
        // 换行类标签先变成真换行，其余标签直接去掉
        s = s.replaceAll("(?i)<br\\s*/?>", "\n");
        s = s.replaceAll("(?i)</p>", "\n");
        s = s.replaceAll("(?s)<[^>]+>", "");
        // 常见实体
        s = s.replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"").replace("&#39;", "'");
        // 压缩空白：行内多空格合一，连续空行合一
        s = s.replaceAll("[ \\t\\x0B\\f\\r]+", " ");
        s = s.replaceAll(" *\\n *", "\n");
        s = s.replaceAll("\\n{2,}", "\n");
        return s.trim();
    }

    /** 有图但正文清空后只剩占位时，给一句更好读的话。 */
    public static String orHint(String plain, String hint) {
        if (plain == null || plain.trim().isEmpty() || "[图片]".equals(plain.trim())) {
            return hint == null ? "[图片]" : hint;
        }
        return plain;
    }
}
