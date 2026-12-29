package com.xunliu.downloader;

import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.RectF;
import android.util.LruCache;

import java.security.MessageDigest;

/**
 * 本地 identicon 占位头像（2.29.0，照 GitApps v1.6.3 的 image_accel.dart）。
 *
 * <p>头像还没下下来、或者断网时，以前那里是一块灰色字母牌，列表看起来像"没加载完"。
 * 这里用 MD5(seed) 画一张 5×5 对称像素图（同一 seed 永远同一张），零网络、几毫秒，
 * 观感更接近"这就是它的头像"，也不会在真头像回来时跳一下（尺寸一致）。
 *
 * <p>seed 优先用头像 URL 里的数字 user_id（GitHub 的 avatars 地址带 id，同一用户恒同图），
 * 取不到就用整串 URL 的哈希。
 */
final class AvatarIdent {

    private static final LruCache<String, Bitmap> CACHE = new LruCache<String, Bitmap>(48 * 1024) {
        @Override
        protected int sizeOf(String key, Bitmap value) {
            return value == null ? 0 : value.getByteCount();
        }
    };

    private AvatarIdent() {
    }

    static Bitmap of(String seed, int sizePx) {
        if (seed == null || seed.isEmpty() || sizePx < 8) return null;
        final String key = seed + "#" + sizePx;
        Bitmap hit = CACHE.get(key);
        if (hit != null && !hit.isRecycled()) return hit;
        try {
            byte[] d = MessageDigest.getInstance("MD5").digest(seed.getBytes("UTF-8"));
            // 配色：从哈希里取一个不刺眼的色相（避免灰到看不见）
            int hue = ((d[0] & 0xFF) * 360) / 255;
            int fg = android.graphics.Color.HSVToColor(new float[]{hue, 0.42f, 0.82f});
            int bg = 0xFFF2F4F8;
            Bitmap out = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888);
            Canvas cv = new Canvas(out);
            Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
            p.setColor(bg);
            RectF all = new RectF(0, 0, sizePx, sizePx);
            cv.drawRoundRect(all, sizePx * 0.22f, sizePx * 0.22f, p);
            p.setColor(fg);
            int cell = Math.max(1, sizePx / 7);
            int off = (sizePx - cell * 5) / 2;
            for (int y = 0; y < 5; y++) {
                for (int x = 0; x < 3; x++) {
                    int b = d[1 + ((y * 3 + x) % 14)] & 0xFF;
                    if ((b & 1) == 0) continue;
                    drawCell(cv, p, off + x * cell, off + y * cell, cell);
                    if (x != 2) drawCell(cv, p, off + (4 - x) * cell, off + y * cell, cell);
                }
            }
            CACHE.put(key, out);
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    private static void drawCell(Canvas cv, Paint p, int x, int y, int cell) {
        RectF r = new RectF(x + cell * 0.08f, y + cell * 0.08f,
                x + cell * 0.92f, y + cell * 0.92f);
        cv.drawRoundRect(r, cell * 0.16f, cell * 0.16f, p);
    }
}
