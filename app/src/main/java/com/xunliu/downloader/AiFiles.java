package com.xunliu.downloader;

import android.content.Context;
import android.net.Uri;
import android.os.Handler;
import android.os.Looper;
import android.provider.OpenableColumns;

/** 读文件 / 抓链接的工具层（2.30.29）。所有重活都在后台线程，结果回主线程。 */
public final class AiFiles {

    public interface Cb {
        void ok(String text);

        void fail(String why);
    }

    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private AiFiles() {
    }

    /** 快信息：文件名 + 体积 + MIME（同步，不读内容）。 */
    public static String meta(Context c, Uri u) {
        String name = name(c, u);
        long size = size(c, u);
        String mime;
        try {
            mime = c.getContentResolver().getType(u);
        } catch (Throwable e) {
            mime = null;
        }
        return name + " · " + kb(size) + (mime == null ? "" : " · " + mime);
    }

    public static String name(Context c, Uri u) {
        try {
            android.database.Cursor q = c.getContentResolver().query(u,
                    new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null);
            if (q != null) {
                String n = null;
                if (q.moveToFirst()) n = q.getString(0);
                q.close();
                if (n != null && !n.isEmpty()) return n;
            }
        } catch (Throwable ignored) {
        }
        String s = u.toString();
        int i = s.lastIndexOf('/');
        return i >= 0 ? s.substring(i + 1) : s;
    }

    public static long size(Context c, Uri u) {
        try {
            android.database.Cursor q = c.getContentResolver().query(u,
                    new String[]{OpenableColumns.SIZE}, null, null, null);
            if (q != null) {
                long n = 0;
                if (q.moveToFirst()) n = q.getLong(0);
                q.close();
                return n;
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    public static String kb(long bytes) {
        if (bytes <= 0) return "大小未知";
        if (bytes < 1024) return bytes + " B";
        if (bytes < 1024 * 1024) return (bytes / 1024) + " KB";
        return String.format(java.util.Locale.CHINA, "%.1f MB", bytes / 1048576.0);
    }

    /** 读成文本；二进制返回 null。 */
    public static String text(Context c, Uri u, int max) {
        java.io.InputStream in = null;
        try {
            in = c.getContentResolver().openInputStream(u);
            if (in == null) return null;
            byte[] buf = new byte[Math.min(max * 2, 256 * 1024)];
            int n = 0, r;
            while (n < buf.length && (r = in.read(buf, n, buf.length - n)) > 0) n += r;
            for (int i = 0; i < Math.min(n, 4096); i++) {
                if (buf[i] == 0) return null;
            }
            String s = new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8);
            if (s.indexOf('\uFFFD') >= 0 && s.length() > 64) return null;
            return s.length() > max ? s.substring(0, max) + "\n…（后面还有，已截断）" : s;
        } catch (Throwable e) {
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * APK：拷到 cache 再交给 PackageManager 解包信息（SAF 的 Uri 给不出真实路径）。
     * 超过 {@link #APK_MAX} 不解，只报体积 —— 拷 300MB 不值得。
     */
    private static final long APK_MAX = 220L * 1024 * 1024;

    public static void apkInfo(final Context c, final Uri u, final Cb cb) {
        final long size = size(c, u);
        if (size > APK_MAX) {
            post(cb, "APK 太大（" + kb(size) + "），不解包了，直接传给模型只有体积信息。");
            return;
        }
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.io.File tmp = null;
                try {
                    tmp = new java.io.File(c.getCacheDir(), "ai_probe.apk");
                    java.io.InputStream in = c.getContentResolver().openInputStream(u);
                    java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
                    byte[] buf = new byte[64 * 1024];
                    int r;
                    while ((r = in.read(buf)) > 0) out.write(buf, 0, r);
                    in.close();
                    out.close();

                    android.content.pm.PackageManager pm = c.getPackageManager();
                    android.content.pm.PackageInfo pi = pm.getPackageArchiveInfo(
                            tmp.getAbsolutePath(), android.content.pm.PackageManager.GET_ACTIVITIES);
                    if (pi == null) {
                        post(cb, "APK：" + kb(size) + "（解析失败，可能不是标准 APK）");
                        return;
                    }
                    StringBuilder sb = new StringBuilder();
                    sb.append("APK：").append(kb(size)).append('\n');
                    sb.append("包名：").append(pi.packageName).append('\n');
                    sb.append("版本：").append(pi.versionName == null ? "?" : pi.versionName)
                            .append("（versionCode ").append(pi.versionCode).append("）\n");
                    try {
                        if (pi.applicationInfo == null) throw new IllegalStateException("no appInfo");
                        pi.applicationInfo.sourceDir = tmp.getAbsolutePath();
                        pi.applicationInfo.publicSourceDir = tmp.getAbsolutePath();
                        CharSequence lb = pm.getApplicationLabel(pi.applicationInfo);
                        if (lb != null && lb.length() > 0) sb.append("名称：").append(lb).append('\n');
                    } catch (Throwable ignored) {
                    }
                    if (pi.applicationInfo != null) {
                        sb.append("目标 SDK：").append(pi.applicationInfo.targetSdkVersion).append('\n');
                    }
                    sb.append("ABI：").append(abis(tmp)).append('\n');
                    if (pi.requestedPermissions != null && pi.requestedPermissions.length > 0) {
                        sb.append("权限：").append(pi.requestedPermissions.length).append(" 条（");
                        for (int i = 0; i < Math.min(6, pi.requestedPermissions.length); i++) {
                            if (i > 0) sb.append("，");
                            sb.append(shortPerm(pi.requestedPermissions[i]));
                        }
                        if (pi.requestedPermissions.length > 6) sb.append("…");
                        sb.append("）\n");
                    }
                    post(cb, sb.toString());
                } catch (Throwable e) {
                    post(cb, "APK 解析失败：" + e);
                } finally {
                    if (tmp != null) tmp.delete();
                }
            }
        }).start();
    }

    private static String shortPerm(String p) {
        int i = p.lastIndexOf('.');
        return i >= 0 ? p.substring(i + 1) : p;
    }

    /** 从 zip 里读 lib/<abi>/ 目录名 —— APK 的 ABI 就是这么认的。 */
    private static String abis(java.io.File f) {
        java.util.zip.ZipFile z = null;
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        try {
            z = new java.util.zip.ZipFile(f);
            java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
            while (en.hasMoreElements()) {
                String n = en.nextElement().getName();
                if (n.startsWith("lib/") && n.indexOf('/') > 0) {
                    String a = n.substring(4, n.indexOf('/', 4));
                    if (!a.isEmpty()) set.add(a);
                }
                if (set.size() >= 6) break;
            }
        } catch (Throwable ignored) {
        } finally {
            try {
                if (z != null) z.close();
            } catch (Throwable ignored) {
            }
        }
        return set.isEmpty() ? "无 so（纯 Java 或已拆包）" : join(set);
    }

    private static String join(java.util.Collection<String> c) {
        StringBuilder sb = new StringBuilder();
        for (String s : c) {
            if (sb.length() > 0) sb.append(' ');
            sb.append(s);
        }
        return sb.toString();
    }

    /**
     * 图片 → 缩到 {@code maxSide} 以内 + JPEG 80 → base64（后台线程）。
     *
     * <p>为什么要缩：手机拍的图动辄 4000×3000、8MB，直接 base64 塞进请求既超 token
     * 又超服务商体积上限。缩到 1024 长边、JPEG 80，一张普通截图约 100-200KB。
     */
    public static void imageScan(final Context c, final android.net.Uri u, final int maxSide,
                                 final Cb cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    java.io.InputStream in = c.getContentResolver().openInputStream(u);
                    java.io.ByteArrayOutputStream raw = new java.io.ByteArrayOutputStream();
                    byte[] buf = new byte[64 * 1024];
                    int r, total = 0;
                    while ((r = in.read(buf)) > 0 && total < 40 * 1024 * 1024) {
                        raw.write(buf, 0, r);
                        total += r;
                    }
                    in.close();
                    byte[] all = raw.toByteArray();

                    android.graphics.BitmapFactory.Options o = new android.graphics.BitmapFactory.Options();
                    o.inJustDecodeBounds = true;
                    android.graphics.BitmapFactory.decodeByteArray(all, 0, all.length, o);
                    if (o.outWidth <= 0 || o.outHeight <= 0) {
                        post(cb, null, "这不是能解码的图片");
                        return;
                    }
                    int sample = 1;
                    while (Math.max(o.outWidth, o.outHeight) / sample > maxSide * 2 && sample < 16) {
                        sample *= 2;
                    }
                    o.inJustDecodeBounds = false;
                    o.inSampleSize = sample;
                    android.graphics.Bitmap bm =
                            android.graphics.BitmapFactory.decodeByteArray(all, 0, all.length, o);
                    if (bm == null) {
                        post(cb, null, "图片解码失败");
                        return;
                    }
                    int w = bm.getWidth(), h = bm.getHeight();
                    float scale = Math.min(1f, maxSide / (float) Math.max(w, h));
                    android.graphics.Bitmap out = bm;
                    if (scale < 1f) {
                        out = android.graphics.Bitmap.createScaledBitmap(
                                bm, Math.max(1, (int) (w * scale)), Math.max(1, (int) (h * scale)), true);
                    }
                    java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
                    out.compress(android.graphics.Bitmap.CompressFormat.JPEG, 80, bo);
                    String b64 = android.util.Base64.encodeToString(bo.toByteArray(),
                            android.util.Base64.NO_WRAP);
                    post(cb, b64, null);
                } catch (Throwable e) {
                    post(cb, null, "图片读取失败：" + e);
                }
            }
        }).start();
    }

    /** 压缩包：列前 40 个条目名，让模型知道里面有什么。 */
    public static void zipList(final Context c, final Uri u, final Cb cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.io.File tmp = null;
                try {
                    tmp = new java.io.File(c.getCacheDir(), "ai_probe.zip");
                    java.io.InputStream in = c.getContentResolver().openInputStream(u);
                    java.io.FileOutputStream out = new java.io.FileOutputStream(tmp);
                    byte[] buf = new byte[64 * 1024];
                    int r, total = 0;
                    while ((r = in.read(buf)) > 0 && total < 40 * 1024 * 1024) {
                        out.write(buf, 0, r);
                        total += r;
                    }
                    in.close();
                    out.close();
                    java.util.zip.ZipFile z = new java.util.zip.ZipFile(tmp);
                    StringBuilder sb = new StringBuilder();
                    sb.append("压缩包：").append(kb(size(c, u))).append("，共 ")
                            .append(z.size()).append(" 个条目，列前 40：\n");
                    java.util.Enumeration<? extends java.util.zip.ZipEntry> en = z.entries();
                    int n = 0;
                    while (en.hasMoreElements() && n < 40) {
                        sb.append("· ").append(en.nextElement().getName()).append('\n');
                        n++;
                    }
                    z.close();
                    post(cb, sb.toString());
                } catch (Throwable e) {
                    post(cb, "压缩包读取失败：" + e);
                } finally {
                    if (tmp != null) tmp.delete();
                }
            }
        }).start();
    }

    /** 抓网页正文：去标签、压空白、截 12000 字。 */
    public static void fetchLink(final String url, final int max, final Cb cb) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.net.HttpURLConnection c = null;
                try {
                    java.net.URL u = new java.net.URL(url);
                    String proto = u.getProtocol();
                    if (!"http".equals(proto) && !"https".equals(proto)) {
                        post(cb, "只抓 http / https");
                        return;
                    }
                    c = (java.net.HttpURLConnection) u.openConnection(java.net.Proxy.NO_PROXY);
                    c.setConnectTimeout(12000);
                    c.setReadTimeout(15000);
                    c.setRequestProperty("User-Agent",
                            "Mozilla/5.0 (Linux; Android 13) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                    c.setRequestProperty("Accept", "text/html,application/json;q=0.9,*/*;q=0.8");
                    c.setInstanceFollowRedirects(true);
                    int code = c.getResponseCode();
                    java.io.InputStream is = code >= 200 && code < 300 ? c.getInputStream() : c.getErrorStream();
                    if (is == null) {
                        post(cb, "抓取失败 HTTP " + code);
                        return;
                    }
                    byte[] buf = new byte[256 * 1024];
                    int n = 0, r;
                    while (n < buf.length && (r = is.read(buf, n, buf.length - n)) > 0) n += r;
                    is.close();
                    String s = new String(buf, 0, n, java.nio.charset.StandardCharsets.UTF_8);
                    if (s.indexOf('\uFFFD') >= 0) {
                        // 中文站点常是 GBK，UTF-8 解坏了就换一次
                        s = new String(buf, 0, n, java.nio.charset.Charset.forName("GB18030"));
                    }
                    String body = strip(s);
                    if (body.trim().isEmpty()) {
                        post(cb, "这个链接没有可读正文（可能是纯页面/图片）");
                        return;
                    }
                    post(cb, body.length() > max ? body.substring(0, max) + "\n…（已截断）" : body);
                } catch (Throwable e) {
                    post(cb, "抓链接失败：" + e);
                } finally {
                    try {
                        if (c != null) c.disconnect();
                    } catch (Throwable ignored) {
                    }
                }
            }
        }).start();
    }

    private static String strip(String html) {
        String s = html;
        s = s.replaceAll("(?is)<script.*?</script>", " ")
                .replaceAll("(?is)<style.*?</style>", " ")
                .replaceAll("(?is)<!--.*?-->", " ")
                .replaceAll("(?s)<[^>]+>", " ")
                .replace("&nbsp;", " ").replace("&amp;", "&").replace("&lt;", "<")
                .replace("&gt;", ">").replace("&quot;", "\"");
        s = s.replaceAll("[ \\t\\x0B\\f\\r]+", " ").replaceAll("\\n{2,}", "\n");
        return s.trim();
    }

    private static void post(final Cb cb, final String s) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (cb != null) cb.ok(s);
            }
        });
    }

    private static void post(final Cb cb, final String ok, final String fail) {
        MAIN.post(new Runnable() {
            @Override
            public void run() {
                if (cb == null) return;
                if (ok != null) cb.ok(ok);
                else cb.fail(fail == null ? "失败" : fail);
            }
        });
    }
}
