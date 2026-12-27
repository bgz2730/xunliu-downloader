package com.xunliu.downloader;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** 把 Release 的 Markdown 更新说明压成几句能读的中文长度摘要。 */
public final class Notes {

    private Notes() {
    }

    /**
     * 去掉 Markdown 标记，保留要点行，拼成不超过 maxChars 的摘要。
     */
    public static String summarize(String body, int maxChars) {
        if (body == null) return "";
        String text = body.replace("\r", "");
        if (text.trim().isEmpty()) return "";

        List<String> keep = new ArrayList<>();
        for (String raw : text.split("\n")) {
            String line = clean(raw);
            if (line.isEmpty()) continue;
            String low = line.toLowerCase(Locale.US);
            if (low.startsWith("full changelog") || low.startsWith("changelog")
                    || low.contains("full changelog")) continue;
            if (low.matches("^https?://\\S+$")) continue;
            if (low.matches("^\\d{4}-\\d{2}-\\d{2}.*")) continue;
            if (low.startsWith("compare ") || low.startsWith("**compare")) continue;
            keep.add(shorten(line, 110));
            if (keep.size() >= 8) break;
        }
        if (keep.isEmpty()) return "";

        StringBuilder sb = new StringBuilder();
        for (String k : keep) {
            if (sb.length() > 0) sb.append("\n· ");
            else sb.append("· ");
            sb.append(k);
            if (sb.length() >= maxChars) break;
        }
        return shorten(sb.toString(), maxChars);
    }

    /** 逐条列出本版更新（给「AI 总结」用），最多 maxLines 条。 */
    public static List<String> summaryLines(String body, int maxLines) {
        List<String> out = new ArrayList<>();
        if (body == null) return out;
        String text = body.replace("\r", "");
        for (String raw : text.split("\n")) {
            String line = clean(raw);
            if (line.isEmpty()) continue;
            String low = line.toLowerCase(Locale.US);
            if (low.startsWith("full changelog") || low.startsWith("changelog")
                    || low.contains("full changelog")) continue;
            if (low.matches("^https?://\\S+$")) continue;
            if (low.matches("^\\d{4}-\\d{2}-\\d{2}.*")) continue;
            if (low.startsWith("compare ") || low.startsWith("**compare")) continue;
            String s2 = shorten(line, 200);
            if (!out.contains(s2)) out.add(s2);
            if (out.size() >= maxLines) break;
        }
        return out;
    }

    private static String clean(String raw) {
        String s = raw.trim();
        if (s.isEmpty()) return "";
        if (s.startsWith("<!--")) return "";
        // 图片
        s = s.replaceAll("!\\[[^\\]]*\\]\\([^)]*\\)", "");
        // 链接 [文字](地址) -> 文字
        s = s.replaceAll("\\[([^\\]]*)\\]\\([^)]*\\)", "$1");
        // HTML 标签
        s = s.replaceAll("<[^>]+>", "");
        // 标题、列表符号、引用
        s = s.replaceAll("^#{1,6}\\s*", "");
        s = s.replaceAll("^[\\*\\-\\+]\\s*", "");
        s = s.replaceAll("^>\\s*", "");
        // 行内代码与粗体
        s = s.replace("**", "").replace("__", "").replace("`", "");
        // 表格分隔线
        if (s.matches("^\\|?[\\s:\\-|]+\\|?$")) return "";
        s = s.replace("|", " ");
        s = s.replaceAll("\\s{2,}", " ").trim();
        // 纯表情/符号行丢掉
        if (s.replaceAll("[^0-9A-Za-z\\u4e00-\\u9fa5]", "").isEmpty()) return "";
        return s;
    }

    private static String shorten(String s, int max) {
        String t = s.trim();
        if (t.length() <= max) return t;
        return t.substring(0, max - 1).trim() + "…";
    }
}
