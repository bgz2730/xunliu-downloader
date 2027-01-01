package com.xunliu.downloader;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.Rect;
import android.graphics.RectF;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 图标 / 头像加载器：内存 LRU + 磁盘 LRU + 线程池，不引第三方库。
 *
 * 2.24.3 重做（用户反馈「图标一直转不出来 / 比参考软件慢很多」），三个真因：
 *  ① 地址错：原来拼的是 https://github.com/<owner>.png —— 这个域名会 302 跳到
 *     avatars.githubusercontent.com，而 github.com 主站在国内经常连不上，一次要等满超时；
 *     现在统一换成 CDN 直连 https://avatars.githubusercontent.com/<owner>?s=96，少一跳、CDN 就近。
 *  ② 两趟请求：老实现先 inJustDecodeBounds 读一遍拿尺寸，再 disconnect 重连读一遍，每张图两个 RTT；
 *     头像本来就几 KB，现在一次读完字节数组、在字节上算采样率，只连一次。
 *  ③ 没有磁盘缓存：每次冷启动都重新下载。现在落到 cacheDir/av，第二次进页面直接读文件。
 * 另外并发 3 → 6（一屏 10 张不再排三批），并把「正在加载」从丢弃改成挂队列
 * （老实现第二个请求直接 return，重绑的那一行永远等不到回调 → 头像永久空白）。
 */
public final class ImageLoader {

    public interface Callback {
        void onLoaded(Bitmap bmp);
    }

    private static final long CACHE_BYTES = 24 * 1024 * 1024L;
    private static final int CACHE_MAX_ENTRIES = 200;
    private static final long ROUNDED_BYTES = 8 * 1024 * 1024L;
    private static final int ROUNDED_MAX_ENTRIES = 240;
    /** 列表头像 44dp、×2 密度也就 96px，192 够且省。 */
    private static final int DEFAULT_TARGET_PX = 192;
    /** 磁盘缓存上限，超了删最旧的。 */
    private static final long DISK_BYTES = 12 * 1024 * 1024L;

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>((int) CACHE_BYTES) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value == null ? 0 : value.getByteCount();
                }
            };

    private static final LruCache<String, Bitmap> ROUNDED =
            new LruCache<String, Bitmap>((int) ROUNDED_BYTES) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value == null ? 0 : value.getByteCount();
                }
            };

    /** 同一地址正在下载时，后来者的回调挂这里（老实现直接丢弃 → 那一行永远空白）。 */
    private static final ConcurrentHashMap<String, CopyOnWriteArrayList<Callback>> WAITING =
            new ConcurrentHashMap<>();
    private static final ExecutorService POOL = Executors.newFixedThreadPool(6);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    private static volatile File DIR;

    private ImageLoader() {
    }

    /** App.onCreate 调一次：给磁盘缓存定目录。 */
    public static void init(Context c) {
        try {
            if (c == null) return;
            File d = new File(c.getApplicationContext().getCacheDir(), "av");
            if (!d.exists()) d.mkdirs();
            DIR = d;
        } catch (Throwable ignored) {
        }
    }

    /**
     * 头像地址归一化：把「github.com/owner.png」换成 CDN 直连。
     * 在入口统一做，历史所有调用点（列表 / 详情 / 作者页 / 关注页）一起受益。
     */
    public static String normalize(String url) {
        if (url == null) return "";
        String u = url.trim();
        if (u.isEmpty()) return "";
        String head = "https://github.com/";
        if (u.startsWith(head) && u.contains(".png")) {
            String rest = u.substring(head.length());
            int cut = rest.indexOf(".png");
            if (cut > 0) {
                String owner = rest.substring(0, cut);
                int slash = owner.indexOf('/');
                if (slash > 0) owner = owner.substring(0, slash);
                if (!owner.isEmpty()) {
                    return "https://avatars.githubusercontent.com/" + owner + "?s=96";
                }
            }
        }
        if (u.startsWith("https://avatars.githubusercontent.com/")) {
            String base = u;
            int q = base.indexOf('?');
            if (q > 0) base = base.substring(0, q);
            return base + "?s=96";
        }
        return u;
    }

    /** 这条地址是不是正在下载/排队（用来避免「加载中又回退到占位字母」的那种闪）。 */
    public static boolean isLoading(String url) {
        String u = normalize(url);
        return !u.isEmpty() && WAITING.containsKey(u);
    }

    public static Bitmap cached(String url) {
        String u = normalize(url);
        if (u.isEmpty()) return null;
        Bitmap b = CACHE.get(u);
        return (b == null || b.isRecycled()) ? null : b;
    }

    public static void load(final String rawUrl, final Callback cb) {
        load(rawUrl, DEFAULT_TARGET_PX, cb);
    }

    public static void load(final String rawUrl, final int targetPx, final Callback cb) {
        final String url = normalize(rawUrl);
        if (url.isEmpty()) {
            cb.onLoaded(null);
            return;
        }
        Bitmap hit = CACHE.get(url);
        if (hit != null && !hit.isRecycled()) {
            cb.onLoaded(hit);
            return;
        }
        CopyOnWriteArrayList<Callback> list = WAITING.get(url);
        if (list != null) {
            list.add(cb);
            return;
        }
        list = new CopyOnWriteArrayList<>();
        list.add(cb);
        WAITING.put(url, list);
        final int target = Math.max(48, targetPx);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    bmp = fromDisk(url, target);
                } catch (Throwable ignored) {
                }
                if (bmp == null) {
                    for (String line : candidates(url)) {
                        bmp = fetch(line, target);
                        if (bmp != null) break;
                    }
                }
                if (bmp != null) {
                    putBounded(url, bmp);
                    try {
                        toDisk(url, bmp);
                    } catch (Throwable ignored) {
                    }
                }
                final Bitmap result = bmp;
                final CopyOnWriteArrayList<Callback> waiters = WAITING.remove(url);
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        if (waiters == null) {
                            cb.onLoaded(result);
                            return;
                        }
                        for (Callback w : waiters) {
                            try {
                                w.onLoaded(result);
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                });
            }
        });
    }

    /**
     * CDN 直连优先，失败才吃一个公共中转。
     * 不走 Mirrors 全量候选：图片前缀有五六个，每个都要等满超时，一行能卡半分钟。
     */
    private static List<String> candidates(String url) {
        List<String> out = new ArrayList<>();
        out.add(url);
        try {
            if (url.startsWith("https://avatars.githubusercontent.com/")
                    || url.startsWith("https://raw.githubusercontent.com/")) {
                // 前两个前缀当兜底就够了：再多每个都要等满超时，一屏十张会把等待叠成半分钟
                List<String> ps = Mirrors.prefixes();
                for (int i = 0; i < Math.min(2, ps.size()); i++) {
                    String p = ps.get(i);
                    if (p == null || p.isEmpty()) continue;
                    out.add(p.endsWith("/") ? (p + url) : (p + "/" + url));
                }
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    // ---------------------------------------------------------------- 磁盘

    private static String key(String url) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] d = md.digest(url.getBytes("UTF-8"));
            StringBuilder sb = new StringBuilder();
            for (byte b : d) sb.append(String.format(Locale.US, "%02x", b));
            return sb.toString();
        } catch (Throwable e) {
            return String.valueOf(url.hashCode());
        }
    }

    private static File fileOf(String url) {
        File d = DIR;
        if (d == null) return null;
        return new File(d, key(url) + ".img");
    }

    private static Bitmap fromDisk(String url, int target) {
        File f = fileOf(url);
        if (f == null || !f.exists() || f.length() <= 0) return null;
        f.setLastModified(System.currentTimeMillis());   // 当作「刚用过」，别被 LRU 删掉
        BitmapFactory.Options o = new BitmapFactory.Options();
        o.inPreferredConfig = Bitmap.Config.ARGB_8888;
        o.inSampleSize = sample(f.getAbsolutePath(), target);
        Bitmap b = null;
        try {
            b = BitmapFactory.decodeFile(f.getAbsolutePath(), o);
        } catch (Throwable e) {
            // 2.30.145：三星等 ROM 内存紧张时 decodeFile 会直接抛 OOM —— 一张缩略图不该把列表带崩
            System.gc();
        }
        return (b == null || b.isRecycled()) ? null : b;
    }

    /** 磁盘文件一般就几 KB，偏大时才粗采样。 */
    private static int sample(String path, int target) {
        if (path == null) return 1;
        try {
            BitmapFactory.Options bounds = new BitmapFactory.Options();
            bounds.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(path, bounds);
            int longSide = Math.max(bounds.outWidth, bounds.outHeight);
            int s = 1;
            while (longSide / (s * 2) >= target) s *= 2;
            return s;
        } catch (Throwable ignored) {
            return 1;
        }
    }

    private static void toDisk(String url, Bitmap bmp) {
        File f = fileOf(url);
        if (f == null || bmp == null) return;
        FileOutputStream out = null;
        try {
            out = new FileOutputStream(f);
            bmp.compress(Bitmap.CompressFormat.PNG, 100, out);
            out.flush();
        } catch (Throwable ignored) {
        } finally {
            try {
                if (out != null) out.close();
            } catch (Throwable ignored) {
            }
        }
        trimDisk();
    }

    /** 目录超上限就按最后使用时间删最旧的，删到 70% 为止。 */
    private static void trimDisk() {
        try {
            File d = DIR;
            if (d == null) return;
            File[] fs = d.listFiles();
            if (fs == null || fs.length == 0) return;
            long total = 0;
            for (File f : fs) total += f.length();
            if (total <= DISK_BYTES) return;
            java.util.Arrays.sort(fs, new java.util.Comparator<File>() {
                @Override
                public int compare(File a, File b) {
                    return Long.compare(a.lastModified(), b.lastModified());
                }
            });
            long want = (long) (DISK_BYTES * 0.7);
            for (File f : fs) {
                if (total <= want) break;
                long n = f.length();
                if (f.delete()) total -= n;
            }
        } catch (Throwable ignored) {
        }
    }

    public static long diskUsed() {
        try {
            File d = DIR;
            if (d == null) return 0;
            File[] fs = d.listFiles();
            if (fs == null) return 0;
            long n = 0;
            for (File f : fs) n += f.length();
            return n;
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static void clearDisk() {
        try {
            File d = DIR;
            if (d == null) return;
            File[] fs = d.listFiles();
            if (fs == null) return;
            for (File f : fs) f.delete();
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- 网络

    /**
     * 一次连接读完整个文件，在字节上算采样率再解码。
     * 老实现为了拿尺寸连了两次（先 bounds 再重连），每张图多一个 RTT —— 这是「慢」的第二大原因。
     */
    private static Bitmap fetch(String url, int target) {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(3500);
            c.setReadTimeout(5000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "XunLiu-Android/2.0");
            c.setRequestProperty("Accept", "image/*,*/*;q=0.8");
            if (c.getResponseCode() != 200) return null;
            in = c.getInputStream();
            ByteArrayOutputStream bo = new ByteArrayOutputStream(16 * 1024);
            byte[] buf = new byte[8192];
            int n;
            int guard = 0;
            while ((n = in.read(buf)) > 0) {
                bo.write(buf, 0, n);
                guard += n;
                if (guard > 3 * 1024 * 1024) break;
            }
            byte[] data = bo.toByteArray();
            if (data.length == 0) return null;
            BitmapFactory.Options b = new BitmapFactory.Options();
            b.inJustDecodeBounds = true;
            BitmapFactory.decodeByteArray(data, 0, data.length, b);
            int longSide = Math.max(b.outWidth, b.outHeight);
            int s = 1;
            while (longSide / (s * 2) >= target) s *= 2;
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inSampleSize = s;
            o.inPreferredConfig = Bitmap.Config.ARGB_8888;
            return BitmapFactory.decodeByteArray(data, 0, data.length, o);
        } catch (Throwable e) {
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
            if (c != null) c.disconnect();
        }
    }

    // ---------------------------------------------------------------- 圆形

    public static Bitmap rounded(String url, int sizePx) {
        return rounded(url, url, sizePx);
    }

    /**
     * 取圆形头像（centerCrop + 圆形裁剪），缓存 key 用 cacheId 而不是 url：
     * 即使两个仓库共用一个 avatar 地址，也不会互相顶掉对方的圆形位图。
     */
    public static Bitmap rounded(String url, String cacheId, int sizePx) {
        String u = normalize(url);
        if (u.isEmpty()) return null;
        int size = Math.max(sizePx, 1);
        String id = (cacheId == null || cacheId.isEmpty()) ? u : cacheId;
        String key = id + "#" + size;
        Bitmap hit = ROUNDED.get(key);
        if (hit != null && !hit.isRecycled()) return hit;
        Bitmap src = CACHE.get(u);
        if (src == null || src.isRecycled()) return null;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        Canvas cv = new Canvas(out);
        Paint pt = new Paint(Paint.ANTI_ALIAS_FLAG);
        pt.setFilterBitmap(true);
        Path circle = new Path();
        circle.addCircle(size / 2f, size / 2f, size / 2f, Path.Direction.CW);
        cv.clipPath(circle);
        RectF dst = new RectF(0, 0, size, size);
        float scale = Math.max(size / (float) src.getWidth(), size / (float) src.getHeight());
        int sw = Math.max(1, Math.round(size / scale)), sh = Math.max(1, Math.round(size / scale));
        int sx = Math.max(0, (src.getWidth() - sw) / 2), sy = Math.max(0, (src.getHeight() - sh) / 2);
        cv.drawBitmap(src, new Rect(sx, sy, sx + Math.min(sw, src.getWidth()),
                sy + Math.min(sh, src.getHeight())), dst, pt);
        putRounded(key, out);
        return out;
    }

    // ---------------------------------------------------------------- 统计 / 治理

    public static long cacheUsed() {
        long n = 0;
        for (String k : CACHE.snapshot().keySet()) {
            Bitmap b = CACHE.get(k);
            if (b != null && !b.isRecycled()) n += b.getByteCount();
        }
        return n;
    }

    public static long roundedUsed() {
        long n = 0;
        for (String k : ROUNDED.snapshot().keySet()) {
            Bitmap b = ROUNDED.get(k);
            if (b != null && !b.isRecycled()) n += b.getByteCount();
        }
        return n;
    }

    public static int count() {
        return CACHE.size();
    }

    public static int roundedCount() {
        return ROUNDED.size();
    }

    public static long totalUsed() {
        return cacheUsed() + roundedUsed();
    }

    public static void clearCache() {
        CACHE.evictAll();
        ROUNDED.evictAll();
        WAITING.clear();
    }

    private static void putBounded(String key, Bitmap bmp) {
        CACHE.put(key, bmp);
        trimEntries(CACHE, CACHE_MAX_ENTRIES);
    }

    private static void putRounded(String key, Bitmap bmp) {
        ROUNDED.put(key, bmp);
        trimEntries(ROUNDED, ROUNDED_MAX_ENTRIES);
    }

    private static void trimEntries(LruCache<String, Bitmap> cache, int max) {
        if (cache.size() <= max) return;
        Iterator<String> it = cache.snapshot().keySet().iterator();
        int extra = cache.size() - max;
        while (it.hasNext() && extra-- > 0) {
            cache.remove(it.next());
        }
    }

    public static void trim(int level) {
        try {
            if (level >= 40) {
                CACHE.evictAll();
                ROUNDED.evictAll();
                return;
            }
            if (level >= 10) {
                ROUNDED.evictAll();
                CACHE.trimToSize((int) (CACHE_BYTES / 2));
            }
        } catch (Throwable ignored) {
        }
    }
}
