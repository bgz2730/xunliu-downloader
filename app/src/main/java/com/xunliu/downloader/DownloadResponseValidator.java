package com.xunliu.downloader;

import java.io.IOException;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Validates the server response before a range body is written into a task file. */
final class DownloadResponseValidator {

    private static final Pattern CONTENT_RANGE =
            Pattern.compile("(?i)^bytes\\s+(\\d+)-(\\d+)/(\\d+|\\*)$");

    private DownloadResponseValidator() {
    }

    static void validate(int statusCode, long requestedStart, long expectedSize,
                         String contentRange) throws IOException {
        if (statusCode == 200) {
            if (requestedStart > 0) {
                throw new IOException("服务器忽略了续传 Range 请求");
            }
            return;
        }
        if (statusCode != 206) {
            throw new IOException("HTTP " + statusCode);
        }

        Matcher match = CONTENT_RANGE.matcher(contentRange == null ? "" : contentRange.trim());
        if (!match.matches()) {
            throw new IOException("206 响应缺少有效的 Content-Range");
        }

        try {
            long actualStart = Long.parseLong(match.group(1));
            long actualEnd = Long.parseLong(match.group(2));
            long total = "*".equals(match.group(3)) ? -1 : Long.parseLong(match.group(3));
            if (actualStart != requestedStart) {
                throw new IOException("分片起点不符（要 " + requestedStart + "，服务器给 "
                        + actualStart + "）");
            }
            if (actualEnd < actualStart || (total >= 0 && actualEnd >= total)) {
                throw new IOException("Content-Range 范围无效");
            }
            if (expectedSize > 0 && total != expectedSize) {
                throw new IOException("文件大小变了（" + total + " ≠ " + expectedSize + "）");
            }
        } catch (NumberFormatException e) {
            throw new IOException("Content-Range 数值无效", e);
        }
    }
}
