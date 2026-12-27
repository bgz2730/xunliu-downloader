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
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** 极小的图标加载器：内存 LRU 缓存 + 线程池 + 镜像兜底，不引第三方库。 */
public final class ImageLoader {

    public interface Callback {
        void onLoaded(Bitmap bmp);
    }

    private static final LruCache<String, Bitmap> CACHE =
            new LruCache<String, Bitmap>(8 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };

    private static final Set<String> LOADING =
            Collections.newSetFromMap(new ConcurrentHashMap<String, Boolean>());
    private static final ExecutorService POOL = Executors.newFixedThreadPool(3);
    private static final Handler MAIN = new Handler(Looper.getMainLooper());

    /** 圆形头像缓存：把「裁圆」这一步的结果缓存成 Bitmap，避免每次绑定都新建 shader。 */
    private static final LruCache<String, Bitmap> ROUNDED =
            new LruCache<String, Bitmap>(4 * 1024 * 1024) {
                @Override
                protected int sizeOf(String key, Bitmap value) {
                    return value.getByteCount();
                }
            };

    private ImageLoader() {
    }

    /** 取圆形头像（由原图缓存派生，命中就直接返回，不再重建 Drawable）。 */
    public static Bitmap rounded(String url, int sizePx) {
        if (url == null || url.isEmpty()) return null;
        String key = url + "#" + sizePx;
        Bitmap hit = ROUNDED.get(key);
        if (hit != null && !hit.isRecycled()) return hit;
        Bitmap src = CACHE.get(url);
        if (src == null || src.isRecycled()) return null;
        int size = Math.max(sizePx, 1);
        Bitmap out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888);
        android.graphics.Canvas cv = new android.graphics.Canvas(out);
        android.graphics.Paint pt = new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        pt.setFilterBitmap(true);
        android.graphics.RectF dst = new android.graphics.RectF(0, 0, size, size);
        float scale = Math.max(size / (float) src.getWidth(), size / (float) src.getHeight());
        int sw = Math.round(size / scale), sh = Math.round(size / scale);
        int sx = Math.max(0, (src.getWidth() - sw) / 2), sy = Math.max(0, (src.getHeight() - sh) / 2);
        cv.drawBitmap(src, new android.graphics.Rect(sx, sy, sx + sw, sy + sh), dst, pt);
        android.graphics.BitmapShader shader = new android.graphics.BitmapShader(
                src, android.graphics.Shader.TileMode.CLAMP, android.graphics.Shader.TileMode.CLAMP);
        android.graphics.Matrix m = new android.graphics.Matrix();
        m.setScale(scale, scale);
        m.postTranslate(-sx * scale, -sy * scale);
        shader.setLocalMatrix(m);
        pt.setShader(shader);
        pt.setXfermode(new android.graphics.PorterDuffXfermode(
                android.graphics.PorterDuff.Mode.SRC_IN));
        cv.drawCircle(size / 2f, size / 2f, size / 2f, pt);
        ROUNDED.put(key, out);
        return out;
    }

    /** 现在缓存的头像/图标占了多少内存，用于设置里显示。 */
    public static long cacheUsed() {
        long n = 0;
        for (String k : CACHE.snapshot().keySet()) {
            Bitmap b = CACHE.get(k);
            if (b != null) n += b.getByteCount();
        }
        return n;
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
        POOL.execute(new Runnable() {
            @Override
            public void run() {
                Bitmap bmp = null;
                try {
                    List<String> lines = Mirrors.candidates(url, true);
                    for (String line : lines) {
                        bmp = fetch(line);
                        if (bmp != null) break;
                    }
                } catch (Exception ignored) {
                }
                LOADING.remove(url);
                if (bmp != null) CACHE.put(url, bmp);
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

    private static Bitmap fetch(String url) {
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
            int sample = 1;
            while (o.outWidth / (sample * 2) >= 128) sample *= 2;
            BitmapFactory.Options o2 = new BitmapFactory.Options();
            o2.inSampleSize = sample;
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
