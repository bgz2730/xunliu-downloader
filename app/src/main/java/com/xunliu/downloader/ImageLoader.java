package com.xunliu.downloader;

import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.os.Handler;
import android.os.Looper;
import android.util.LruCache;

import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.Collections;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * 极小的图标加载器：内存 LRU 缓存 + 线程池 + 镜像兜底，不引第三方库。
 *
 * 2.19.5 内存治理：
 *  · 原图缓存上限 8MB → 24MB、并额外限制 200 条（头像地址多的页面不至于把位图堆爆）；
 *  · 一律按目标尺寸采样解码（默认 192px 长边），不再把 512/1024 的 avatar 原图整张读进堆；
 *  · 圆形头像缓存 8MB / 240 条，超了从最旧的开始丢；
 *  · 系统 onTrimMemory 时按等级主动缩水（见 {@link #trim(int)}）。
 */
public final class ImageLoader {

    public interface Callback {
        void onLoaded(Bitmap bmp);
    }

    /** 原图缓存上限：24MB 或 200 条，先到先算。 */
    private static final long CACHE_BYTES = 24 * 1024 * 1024L;
    private static final int CACHE_MAX_ENTRIES = 200;
    /** 圆形头像派生缓存：8MB / 240 条。 */
    private static final long ROUNDED_BYTES = 8 * 1024 * 1024L;
    private static final int ROUNDED_MAX_ENTRIES = 240;
    /** 默认解码长边：列表头像 46dp、详情 64-80dp，×2 密度也就 160px，192 够且省。 */
    private static final int DEFAULT_TARGET_PX = 192;

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>((int) CACHE_BYTES) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value == null ? 0 : value.getByteCount();
                }
            };

    private static final Set<String> LOADING =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 圆形头像缓存：把「裁圆」这一步的结果缓存成 Bitmap，避免每次绑定都新建 shader。 */
    private static final LruCache<String, Bitmap> ROUNDED =
            new LruCache<String, Bitmap>((int) ROUNDED_BYTES) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value == null ? 0 : value.getByteCount();
                }
            };

    private ImageLoader() {
    }

    /** 取圆形头像（由原图缓存派生，命中就直接返回，不再重建 Drawable）。 */
    public static Bitmap rounded(String url, int sizePx) {
        return rounded(url, url, sizePx);
    }

    /**
     * 取圆形头像（centerCrop + 圆形裁剪），缓存 key 用 cacheId 而不是 url：
     * 关注页一条资源一个 cacheId（仓库 full 名），即使两个仓库共用了一个 avatar 地址、
     * 也不会互相顶掉对方的圆形位图。
     *
     * 2.19.1 修：老实现先用 SRC_IN 画整图、再 SRC_IN 画圆 —— SRC_IN 只作用于「真正画到的像素」，
     * 圆外那一圈根本没被画到，依旧是第一步的矩形原图，所以头像在真机上一直是方的。
     * 现在改成「先 clipPath 裁圆，再在圆内 centerCrop 画图」，圆外是真的透明。
     */
    public static Bitmap rounded(String url, String cacheId, int sizePx) {
        if (url == null || url.isEmpty()) return null;
        int size = Math.max(sizePx, 1);
        String id = (cacheId == null || cacheId.isEmpty()) ? url : cacheId;
        String key = id + "#" + size;
        Bitmap hit = ROUNDED.get(key);
        if (hit != null && !hit.isRecycled()) return hit;
        Bitmap src = CACHE.get(url);
        if (src == null || src.isRecycled()) return null;
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(out);
        android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pt.setFilterBitmap(true);
        // ① 只保留圆形区域（圆外保持透明）
        android.graphics.Path circle = new android.graphics.Path();
        circle.addCircle(size / 2f, size / 2f, size / 2f,
                android.graphics.Path.Direction.CW);
        cv.clipPath(circle);
        // ② 圆内按 centerCrop 缩放画原图（短边撑满，长边居中裁掉）
        android.graphics.RectF dst = new android.graphics.RectF(0, 0, size, size);
        float scale = Math.max(size / (float) src.getWidth(), size / (float) src.getHeight());
        int sw = Math.max(1, Math.round(size / scale)), sh = Math.max(1, Math.round(size / scale));
        int sx = Math.max(0, (src.getWidth() - sw) / 2), sy = Math.max(0, (src.getHeight() - sh) / 2);
        cv.drawBitmap(src, new android.graphics.Rect(sx, sy, sx + Math.min(sw, src.getWidth()),
                sy + Math.min(sh, src.getHeight())), dst, pt);
        putRounded(key, out);
        return out;
    }

    /** 现在缓存的头像/图标占了多少内存，用于设置里显示。 */
    public static long cacheUsed() {
        long n = 0;
        for (String k : CACHE.snapshot().keySet()) {
            Bitmap b = CACHE.get(k);
            if (b != null && !b.isRecycled()) n += b.getByteCount();
        }
        return n;
    }

    /** 圆形头像缓存占用。 */
    public static long roundedUsed() {
        long n = 0;
        for (String k : ROUNDED.snapshot().keySet()) {
            Bitmap b = ROUNDED.get(k);
            if (b != null && !b.isRecycled()) n += b.getByteCount();
        }
        return n;
    }

    /** 原图缓存条数。 */
    public static int count() {
        return CACHE.size();
    }

    public static int roundedCount() {
        return ROUNDED.size();
    }

    /** 两块缓存合计（设置页摘要用）。 */
    public static long totalUsed() {
        return cacheUsed() + roundedUsed();
    }

    public static void clearCache() {
        CACHE.evictAll();
        ROUNDED.evictAll();
        LOADING.clear();
    }

    public static Bitmap cached(String url) {
        return url == null ? null : CACHE.get(url);
    }

    public static void load(final String url, final Callback cb) {
        load(url, DEFAULT_TARGET_PX, cb);
    }

    /** 指定解码长边：详情页大图可以传 320，列表缩略图传 128。 */
    public static void load(final String url, final int targetPx, final Callback cb) {
        if (url == null || url.isEmpty()) {
            cb.onLoaded(null);
            return;
        }
        Bitmap hit = CACHE.get(url);
        if (hit != null) {
            cb.onLoaded(hit);
            return;
        }
        if (!LOADING.add(url)) return;
        final int target = Math.max(64, targetPx);
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    List<String> lines = Mirrors.candidates(url, true);
                    for (String line : lines) {
                        bmp = fetch(line, target);
                        if (bmp != null) break;
                    }
                } catch (Exception ignored) {
                }
                LOADING.remove(url);
                if (bmp != null) putBounded(url, bmp);
                final Bitmap result = bmp;
                MAIN.post(new Runnable() {
                    @Override
                    public void run() {
                        cb.onLoaded(result);
                    }
                });
            }
        });
    }

    private static void putBounded(String key, Bitmap bmp) {
        CACHE.put(key, bmp);
        trimEntries(CACHE, CACHE_MAX_ENTRIES);
    }

    private static void putRounded(String key, Bitmap bmp) {
        ROUNDED.put(key, bmp);
        trimEntries(ROUNDED, ROUNDED_MAX_ENTRIES);
    }

    /** LruCache 只按字节淘汰，这里再按条数兜一层：snapshot 是访问序（最旧在前）。 */
    private static void trimEntries(LruCache<String, Bitmap> cache, int max) {
        if (cache.size() <= max) return;
        Iterator<String> it = cache.snapshot().keySet().iterator();
        int extra = cache.size() - max;
        while (it.hasNext() && extra-- > 0) {
            cache.remove(it.next());
        }
    }

    /**
     * 系统内存压力回调：等级越高清得越狠。
     * · ≥ RUNNING_LOW(10)：丢掉圆形派生缓存（可重建），原图缓存缩到 60%；
     * · ≥ BACKGROUND(40)：两块全清（下次进页面会重新按需解码）。
     */
    public static void trim(int level) {
        try {
            if (level >= 40) {
                clearCache();
                return;
            }
            if (level >= 10) {
                ROUNDED.evictAll();
                CACHE.trimToSize((int) (CACHE_BYTES / 2));
            }
        } catch (Throwable ignored) {
        }
    }

    private static Bitmap fetch(String url, int targetPx) {
        HttpURLConnection c = null;
        InputStream in = null;
        try {
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "XunLiu-Android/1.2");
            if (c.getResponseCode() != 200) return null;
            in = c.getInputStream();
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeStream(in, null, o);
            if (in != null) in.close();
            if (o.outWidth <= 0) return null;
            // 按目标长边算 2 的幂采样：最终宽度仍 ≥ target，但不会远超（原逻辑固定 128，大图白占内存）
            int sample = 1;
            int longSide = Math.max(o.outWidth, o.outHeight);
            while (longSide / (sample * 2) >= targetPx) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
            o2.inPreferredConfig = Bitmap.Config.ARGB_8888;
            c.disconnect();
            c = (HttpURLConnection) new URL(url).openConnection();
            c.setConnectTimeout(10000);
            c.setReadTimeout(12000);
            c.setInstanceFollowRedirects(true);
            c.setRequestProperty("User-Agent", "XunLiu-Android/1.2");
            in = c.getInputStream();
            return BitmapFactory.decodeStream(in, null, o2);
        } catch (Exception e) {
            return null;
        } finally {
            try {
                if (in != null) in.close();
            } catch (Exception ignored) {
            }
            if (c != null) c.disconnect();
        }
    }
}
