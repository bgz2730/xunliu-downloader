package com.xunliu.downloader;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.RadialGradient;
import android.graphics.Shader;
import android.view.View;

import java.util.Random;

/**
 * 顶栏天气动画（2.30.56）：晴有光晕、多云有飘云、下雨有雨丝、下雪有雪花、有雾有雾带、雷雨会打闪。
 *
 * <p>为什么自己画：一个 190dp 的小方块放 Gif/WebP 要解码、要内存、还占包体积；
 * 这里 70 条雨丝 / 55 个雪花用 Canvas 每帧画一次，开销比图片小一个量级，
 * 而且天气码一换立刻是新的天气，不用准备六套素材。
 *
 * <p>只在可见时跑（{@link #isShown()} 为假就不再 postInvalidate），
 * 页面切走自动停，不会在后台白烧电。
 */
public final class WeatherFx extends View {

    public static final int NONE = 0;
    public static final int RAIN = 1;
    public static final int SNOW = 2;
    public static final int SUN = 3;
    public static final int CLOUD = 4;
    public static final int FOG = 5;
    public static final int STORM = 6;

    private int kind = NONE;
    private int code = -1;
    /** 小尺寸（天气行 34dp 那颗）用：粒子少、个头小，不然 72 条雨丝挤在 34dp 里是一团墨。 */
    private boolean compact;

    private float[] px, py, pv, pr;
    private final Paint ink = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Paint soft = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final Random rnd = new Random(7);
    private long last;
    private float phase;
    private float flash;          // 雷雨闪光剩余强度
    // 2.30.476：晴天光晕以前每帧 new 两个 RadialGradient；改为按基础半径缓存 + canvas 缩放呼吸。
    private RadialGradient sunGlow, sunCore;
    private float sunBaseR = -1f;

    public WeatherFx(Context c) {
        super(c);
        ink.setStyle(Paint.Style.STROKE);
        soft.setStyle(Paint.Style.FILL);
        setLayerType(LAYER_TYPE_SOFTWARE, null);   // 渐变 shader 在硬件层上偶有闪烁，这里用软件层更稳
    }

    /** 紧凑模式：给顶栏那枚 34dp 的天气图标用（2.30.58）。 */
    public void setCompact(boolean c) {
        if (compact == c) return;
        compact = c;
        build(kind);
        invalidate();
    }

    /** 按 WMO 天气码切换动画；同一套码不重建粒子。 */
    public void setCode(int c) {
        if (c == code) return;
        code = c;
        kind = kindOf(c);
        build(kind);
        phase = 0f;
        last = 0L;
        invalidate();
    }

    public static int kindOf(int c) {
        if (c < 0) return NONE;
        if (c == 0) return SUN;
        if (c <= 3) return CLOUD;
        if (c == 45 || c == 48) return FOG;
        if (c >= 51 && c <= 67) return RAIN;
        if (c >= 71 && c <= 77) return SNOW;
        if (c >= 80 && c <= 82) return RAIN;
        if (c >= 85 && c <= 86) return SNOW;
        if (c >= 95) return STORM;
        return CLOUD;
    }

    private void build(int k) {
        int n = k == RAIN ? 72 : (k == STORM ? 86 : (k == SNOW ? 56 : 0));
        if (compact) n = n <= 0 ? 0 : Math.max(10, n / 3);
        if (n == 0) {
            px = py = pv = pr = null;
            return;
        }
        px = new float[n];
        py = new float[n];
        pv = new float[n];
        pr = new float[n];
        for (int i = 0; i < n; i++) {
            px[i] = rnd.nextFloat();
            py[i] = rnd.nextFloat();
            if (k == SNOW) {
                pv[i] = 0.10f + rnd.nextFloat() * 0.16f;    // 每秒下落（相对高度）
                pr[i] = compact ? 1.1f + rnd.nextFloat() * 1.0f : 1.6f + rnd.nextFloat() * 2.2f;
            } else {
                pv[i] = 0.55f + rnd.nextFloat() * 0.55f;
                pr[i] = compact ? 3f + rnd.nextFloat() * 3f : 5f + rnd.nextFloat() * 9f;
            }
        }
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    @Override
    protected void onDraw(Canvas cv) {
        if (kind == NONE) return;
        long now = System.currentTimeMillis();
        if (last == 0L) last = now;
        float dt = Math.min(0.06f, (now - last) / 1000f);
        last = now;
        phase += dt;

        int w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;

        switch (kind) {
            case SUN:
                drawSun(cv, w, h);
                break;
            case CLOUD:
                drawCloud(cv, w, h, 0.55f);
                break;
            case FOG:
                drawFog(cv, w, h);
                break;
            case SNOW:
                drawSnow(cv, w, h, dt);
                break;
            case RAIN:
                drawRain(cv, w, h, dt);
                break;
            case STORM:
                drawStorm(cv, w, h, dt);
                break;
            default:
                break;
        }

        // 2.30.476：这些天气粒子是慢速环境动画，软件层 60fps 没意义还持续占 CPU；压到约 30fps。
        if (isShown()) postInvalidateDelayed(32);
    }

    // ---------------------------------------------------------------- 晴

    private void drawSun(Canvas cv, int w, int h) {
        float cx = w * 0.56f, cy = h * 0.40f, r = Math.min(w, h) * 0.30f;
        float breathe = 0.5f + 0.5f * (float) Math.sin(phase * 0.7f);   // 0..1，慢呼吸
        float k = 1f + 0.04f * breathe;
        float rr = r * k;
        if (sunGlow == null || sunBaseR != r) {
            sunGlow = new RadialGradient(0, 0, r * 2.1f,
                    new int[]{0x66FFD98A, 0x33FFC96B, 0x00FFC96B},
                    new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP);
            sunCore = new RadialGradient(0, 0, r,
                    new int[]{0x99FFE9B8, 0x66FFD98A},
                    new float[]{0f, 1f}, Shader.TileMode.CLAMP);
            sunBaseR = r;
        }
        int save = cv.save();
        cv.translate(cx, cy);
        cv.scale(k, k);
        soft.setShader(sunGlow);
        cv.drawCircle(0, 0, r * 2.1f, soft);
        soft.setShader(sunCore);
        cv.drawCircle(0, 0, r, soft);
        soft.setShader(null);
        cv.restoreToCount(save);

        // 一圈柔光条：慢慢转，不闪
        ink.setColor(0x38FFD98A);
        ink.setStrokeWidth(dp(3f));
        for (int i = 0; i < 8; i++) {
            float a = (float) (i * Math.PI / 4 + phase * 0.35f);
            float s = rr * 1.18f, e = rr * (1.38f + 0.06f * (float) Math.sin(phase + i));
            cv.drawLine(cx + (float) Math.cos(a) * s, cy + (float) Math.sin(a) * s,
                    cx + (float) Math.cos(a) * e, cy + (float) Math.sin(a) * e, ink);
        }
    }

    // ---------------------------------------------------------------- 多云

    private void drawCloud(Canvas cv, int w, int h, float alpha) {
        float base = Math.min(w, h) * 0.26f;
        for (int i = 0; i < 3; i++) {
            float speed = 0.035f + i * 0.012f;
            float x = ((phase * speed + i * 0.42f) % 1.4f - 0.2f) * w;
            float y = h * (0.34f + i * 0.14f);
            float r = base * (1f - i * 0.16f);
            soft.setColor(Color.argb((int) (255 * alpha * (0.9f - i * 0.18f)), 255, 255, 255));
            cv.drawCircle(x, y, r * 0.62f, soft);
            cv.drawCircle(x + r * 0.62f, y + r * 0.10f, r * 0.48f, soft);
            cv.drawCircle(x - r * 0.60f, y + r * 0.12f, r * 0.42f, soft);
            soft.setColor(Color.argb((int) (255 * alpha * 0.55f), 236, 244, 252));
            cv.drawRect(x - r * 0.86f, y + r * 0.30f, x + r * 0.98f, y + r * 0.56f, soft);
        }
    }

    // ---------------------------------------------------------------- 雾

    private void drawFog(Canvas cv, int w, int h) {
        // 2.30.200：雾带原来是纯白（alpha 46）。浅色主题下白雾压白底等于没画，
        // 屏幕上那枚天况图标看着就是「没有」。按明暗换成灰蓝或白。
        boolean dark;
        try {
            dark = Ui.isDark(getContext());
        } catch (Throwable t) {
            dark = true;
        }
        int base = dark ? 235 : 96;
        // 2.30.247：原来 band 是写死的 10~18dp 高、间距只有 4.8dp —— 在 30dp 的方块里
        // 五条粗带直接叠成一整块，远看就是灰马赛克。现在按控件高取比例、左右留边，
        // 画成四条细横线（雾的标准图形），alpha 从上到下递减。
        for (int i = 0; i < 4; i++) {
            float y = h * (0.30f + i * 0.17f) + (float) Math.sin(phase * 0.7f + i) * dp(1.5f);
            int a = (dark ? 130 : 110) - i * 18;
            soft.setColor(Color.argb(Math.max(28, a), base, base, base));
            float band = Math.max(dp(1f), h * 0.055f);
            cv.drawRect(w * 0.07f, y - band / 2, w * 0.93f, y + band / 2, soft);
        }
    }

    // ---------------------------------------------------------------- 雪

    private void drawSnow(Canvas cv, int w, int h, float dt) {
        if (px == null) return;
        soft.setColor(0xFFFFFFFF);
        for (int i = 0; i < px.length; i++) {
            py[i] += pv[i] * dt;
            if (py[i] > 1.02f) {
                py[i] = -0.02f;
                px[i] = rnd.nextFloat();
            }
            float sway = (float) Math.sin(phase * 1.5f + i) * dp(6f);
            float x = px[i] * w + sway;
            float y = py[i] * h;
            soft.setAlpha(200 + (i % 4) * 12);
            cv.drawCircle(x, y, dp(pr[i]), soft);
            // 六角的小缺口：让雪花不是纯圆点，缩小也看得出来是雪
            soft.setAlpha(120);
            cv.drawCircle(x - dp(pr[i]) * 0.9f, y, dp(pr[i]) * 0.5f, soft);
        }
        soft.setAlpha(255);
    }

    // ---------------------------------------------------------------- 雨

    private void drawRain(Canvas cv, int w, int h, float dt) {
        if (px == null) return;
        ink.setStrokeWidth(dp(1.6f));
        ink.setColor(0x9E5B7FA6);
        for (int i = 0; i < px.length; i++) {
            py[i] += pv[i] * dt;
            if (py[i] > 1.06f) {
                py[i] = -0.06f;
                px[i] = rnd.nextFloat();
            }
            float x = px[i] * w;
            float y = py[i] * h;
            float len = dp(pr[i]);
            cv.drawLine(x, y, x + len * 0.30f, y + len, ink);
        }
    }

    // ---------------------------------------------------------------- 雷雨

    private void drawStorm(Canvas cv, int w, int h, float dt) {
        drawRain(cv, w, h, dt);
        // 随机打闪：平均 2.4 秒一次，一闪就衰减
        if (flash <= 0f && rnd.nextFloat() < dt * 0.42f) flash = 1f;
        if (flash > 0f) {
            soft.setColor(Color.argb((int) (110 * flash), 255, 255, 255));
            cv.drawRect(0, 0, w, h, soft);
            flash -= dt * 3.4f;
            if (flash < 0f) flash = 0f;
        }
        // 云层压顶
        soft.setColor(Color.argb(70, 210, 222, 236));
        cv.drawRect(0, 0, w, h * 0.22f, soft);
    }
}
