package com.xunliu.downloader;

import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.LinearGradient;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RadialGradient;
import android.graphics.RectF;
import android.graphics.Shader;
import android.util.AttributeSet;
import android.view.View;
import android.animation.ValueAnimator;

/**
 * 透明玻璃 Dock 底栏（2.30.231 照稿重做）。
 *
 * <p>只画「底下那层」：胶囊玻璃壳、表面高光、顶部镜面细线、选中玻璃片、位移拖尾、细线涟漪。
 * 图标和文字还是 navBar 里那 5 个原生子 View —— 点击、无障碍、角标、字号缩放都留在系统那套。
 *
 * <p>尺寸照稿：壳 316×64dp、左右各留 10dp、5 格各 59.2dp；选中片 56×50dp 顶在 7dp 处。
 * 配色中性：没有紫调、没有发光，全是白玻璃 + 灰黑内阴影。
 */
public class DockView extends View {

    private static final int ITEMS = 5;
    /** 2.30.349：真正参与排布的格数。净化时底栏只剩商店 + 设置两格，
     *  壳和透镜都必须按 2 格算；还按写死的 5 格算，一格只有 22dp，
     *  56dp 的透镜当场画到壳外面 —— 真机就是「选中片跑出胶囊、图标文字压边」。 */
    private int slots = ITEMS;

    private static final float PAD = 10f;        // 壳内左右留白
    private static final float LENS_W = 56f;     // 选中玻璃片宽
    private static final float LENS_H = 50f;     // 选中玻璃片高
    private static final float LENS_TOP = 7f;    // 选中玻璃片离壳顶

    private final Paint p = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final RectF shell = new RectF();
    private final RectF lensRect = new RectF();
    private final Path clipPath = new Path();

    private int sel = 0;
    /** 2.30.258：外部强制深浅。Dialog 里的主题跟 Activity 不一定同步，光靠 uiMode 会把深色底栏画成白玻璃。 */
    private Boolean forceNight = null;
    private float lensLeft = -1f;      // px，-1 = 还没量过，首帧直接落到目标位
    private float stretchX = 1f;
    private float stretchY = 1f;
    private float ripple = -1f;        // 0..1，-1 = 不动画
    private int rippleIndex = -1;
    private float trail = 0f;          // 拖尾透明度 0..1
    private float trailFrom = 0f;
    private float trailTo = 0f;

    private ValueAnimator moveAnim, rippleAnim, trailAnim;

    // ---------------- 2.30.316：onDraw 不再每帧新建渐变与 RectF ----------------
    // 原来这 150 行里每帧要 new 6 个 LinearGradient/RadialGradient + 5 个 RectF，
    // 底栏还是 SOFTWARE 层 —— 切 tab 那 300ms 的动画期间等于每帧让 CPU 分配一批对象再画一遍。
    // 除「选中玻璃片」那两枚（跟着透镜位置走，没法缓存）以外全部按 宽/高/深浅 缓存复用。
    private Shader shShellDark, shShellLight, shGlassDark, shGlassLight, shRadialDark, shRadialLight, shDiag, shTopLine;
    private int shW = -1, shH = -1;
    private boolean shDark = false, shReady = false;
    private final RectF tmpA = new RectF(), tmpB = new RectF(), tmpC = new RectF(), tmpD = new RectF();

    public DockView(Context c) {
        super(c);
        init();
    }

    public DockView(Context c, AttributeSet a) {
        super(c, a);
        init();
    }

    private void init() {
        setWillNotDraw(false);
        setLayerType(View.LAYER_TYPE_SOFTWARE, null);   // 渐变 + 阴影靠软件图层才能保证一致
    }

    private float dp(float v) {
        return v * getResources().getDisplayMetrics().density;
    }

    /** 一格宽 = (壳宽 - 两侧 10dp) / 当前格数。 */
    private float itemW() {
        return (getWidth() - dp(PAD * 2)) / Math.max(1, slots);
    }

    /** 2.30.349：格窄的时候透镜跟着收，别比一格还宽。 */
    private float lensW() {
        float w = itemW();
        if (w <= 0f) return dp(LENS_W);
        return Math.min(dp(LENS_W), w - dp(4));
    }

    private float targetLeft(int index) {
        float w = itemW();
        return dp(PAD) + index * w + (w - lensW()) / 2f;
    }

    /**
     * 2.30.349：设置可见格数（净化 2 / 正常 5）。
     * 格数一变，透镜按新的格宽立刻落位（不播滑行动画，避免从旧坐标飞过去）。
     */
    public void setSlots(int n) {
        int want = Math.max(1, Math.min(ITEMS, n));
        if (want == slots) return;
        slots = want;
        if (sel >= slots) sel = slots - 1;
        lensLeft = -1f;          // 下一帧按新格宽重算，别拿旧坐标滑
        ripple = -1f;
        rippleIndex = -1;
        trail = 0f;
        if (moveAnim != null) { moveAnim.cancel(); moveAnim = null; }
        invalidate();
    }

    public int slots() {
        return slots;
    }

    public void setNight(boolean night) {
        forceNight = night;
        invalidate();
    }

    public int selectedIndex() {
        return sel;
    }

    /** 切到第 index 格：玻璃片弹性滑过去 + 拉伸 + 一圈细线涟漪 + 一段拖尾。 */
    public void select(int index) {
        if (index < 0 || index >= slots) return;
        final boolean first = lensLeft < 0;
        final float from = first ? targetLeft(index) : lensLeft;
        final float to = targetLeft(index);
        sel = index;
        if (first) {
            lensLeft = to;
            invalidate();
            return;
        }
        if (Math.abs(from - to) < 0.5f) return;

        // 拖尾：从旧位滑到新位，0.22s 内起落
        trailFrom = from;
        trailTo = to;
        if (trailAnim != null) trailAnim.cancel();
        trailAnim = ValueAnimator.ofFloat(0f, 1f);
        trailAnim.setDuration(320);
        trailAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float f = a.getAnimatedFraction();
                trail = f < 0.72f ? 1f - Math.abs(f / 0.72f - 0.5f) * 2f : 0f;
                invalidate();
            }
        });
        trailAnim.start();

        // 位移：0.44s cubic-bezier(.22, 1.24, .34, 1)
        if (moveAnim != null) moveAnim.cancel();
        moveAnim = ValueAnimator.ofFloat(from, to);
        moveAnim.setDuration(440);
        moveAnim.setInterpolator(new android.view.animation.OvershootInterpolator(1.24f));
        moveAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                lensLeft = (Float) a.getAnimatedValue();
                invalidate();
            }
        });
        moveAnim.start();

        // 拉伸 scaleX .88 → 1.15 → .96 → 1，涟漪走前 48%
        if (rippleAnim != null) rippleAnim.cancel();
        rippleIndex = index;
        rippleAnim = ValueAnimator.ofFloat(0f, 1f);
        rippleAnim.setDuration(480);
        rippleAnim.addUpdateListener(new ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(ValueAnimator a) {
                float f = a.getAnimatedFraction();
                if (f < 0.36f) {
                    float t = f / 0.36f;
                    stretchX = 0.88f + (1.15f - 0.88f) * t;
                    stretchY = 0.93f + (1.03f - 0.93f) * t;
                } else if (f < 0.7f) {
                    float t = (f - 0.36f) / 0.34f;
                    stretchX = 1.15f + (0.96f - 1.15f) * t;
                    stretchY = 1.03f + (0.98f - 1.03f) * t;
                } else {
                    float t = (f - 0.7f) / 0.3f;
                    stretchX = 0.96f + (1f - 0.96f) * t;
                    stretchY = 0.98f + (1f - 0.98f) * t;
                }
                ripple = f < 0.62f ? f / 0.62f : -1f;
                invalidate();
            }
        });
        rippleAnim.start();
    }

    /** 不带动效直接落位（首帧、onResume 复位用）。 */
    public void jumpTo(int index) {
        if (index < 0 || index >= slots) return;
        sel = index;
        lensLeft = targetLeft(index);
        stretchX = 1f;
        stretchY = 1f;
        ripple = -1f;
        trail = 0f;
        invalidate();
    }

    // 2.30.234：壳会被抬层（remove/add 换父），动画在 detach 后不会自己走完，
    // 涟漪/位移冻结在中间帧 —— 真机上就是选中格留下一个半透明白环。
    @Override
    protected void onDetachedFromWindow() {
        super.onDetachedFromWindow();
        if (moveAnim != null) { moveAnim.cancel(); moveAnim = null; }
        if (rippleAnim != null) { rippleAnim.cancel(); rippleAnim = null; }
        if (trailAnim != null) { trailAnim.cancel(); trailAnim = null; }
        ripple = -1f;
        rippleIndex = -1;
        trail = 0f;
    }

    @Override
    protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        ripple = -1f;
        rippleIndex = -1;
        trail = 0f;
        stretchX = 1f;
        stretchY = 1f;
        lensLeft = -1f;          // 重新量，首帧直接落位不滑
        // 2.30.267：换父/重建后透明度一律回满 —— 否则被中断的入场动画会把它留在 0（整条透明）
        setAlpha(1f);
        setTranslationY(0f);
        invalidate();
    }

    @Override
    protected void onSizeChanged(int w, int h, int ow, int oh) {
        super.onSizeChanged(w, h, ow, oh);
        lensLeft = targetLeft(sel);
    }

    /** 尺寸或深浅变了才重建那一批跟整条底栏对齐的渐变。 */
    private void ensureShaders(float w, float h, boolean dark) {
        if (shReady && shW == (int) w && shH == (int) h && shDark == dark) return;
        shW = (int) w;
        shH = (int) h;
        shDark = dark;
        shShellDark = new LinearGradient(0, 0, w * 0.9f, h, new int[]{
                0x66171026, 0x4D120C1E, 0x4D1A1030, 0x661A1428
        }, new float[]{0f, 0.46f, 0.72f, 1f}, Shader.TileMode.CLAMP);
        shShellLight = new LinearGradient(0, 0, w * 0.9f, h, new int[]{
                0x3A22303F, 0x2E233243, 0x322C3A4E, 0x3E202B3C
        }, new float[]{0f, 0.46f, 0.72f, 1f}, Shader.TileMode.CLAMP);
        shGlassDark = new LinearGradient(0, 0, w * 0.92f, h, new int[]{
                0x70FFFFFF, 0x3DFFFFFF, 0x30FFFFFF, 0x52FFFFFF
        }, new float[]{0f, 0.46f, 0.72f, 1f}, Shader.TileMode.CLAMP);
        shGlassLight = new LinearGradient(0, 0, w * 0.92f, h, new int[]{
                0x7AFFFFFF, 0x4DFFFFFF, 0x40FFFFFF, 0x5CFFFFFF
        }, new float[]{0f, 0.46f, 0.72f, 1f}, Shader.TileMode.CLAMP);
        shRadialDark = new RadialGradient(w * 0.18f, dp(2), w * 0.52f, 0x66FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
        shRadialLight = new RadialGradient(w * 0.18f, dp(2), w * 0.52f, 0x1FFFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP);
        shDiag = new LinearGradient(w * 0.18f, 0, w * 0.72f, h * 0.85f, new int[]{
                0x00FFFFFF, 0x52FFFFFF, 0x00FFFFFF
        }, new float[]{0.22f, 0.42f, 0.56f}, Shader.TileMode.CLAMP);
        shTopLine = new LinearGradient(dp(28), 0, w - dp(28), 0, new int[]{
                0x00FFFFFF, 0xEBFFFFFF, 0xEBFFFFFF, 0x00FFFFFF
        }, new float[]{0f, 0.25f, 0.75f, 1f}, Shader.TileMode.CLAMP);
        shReady = true;
    }

    @Override
    protected void onDraw(Canvas cv) {
        final float w = getWidth(), h = getHeight();
        if (w <= 0 || h <= 0) return;
        final float r = h / 2f;
        final boolean dark = forceNight != null ? forceNight.booleanValue() : Ui.isDark(getContext());
        ensureShaders(w, h, dark);
        shell.set(0, 0, w, h);

        // ---------- 1 壳底：155° 四段白玻璃（中性，无紫）
        p.setStyle(Paint.Style.FILL);
        // 深色下玻璃要落在「墨紫」这一族里 —— 纯白半透叠暗底就是一块脏灰。
        // 浅色页是白底，纯白玻璃叠白就是一块死白，先垫一层极淡墨蓝雾才有层次。
        p.setShader(dark ? shShellDark : shShellLight);
        cv.drawRoundRect(shell, r, r, p);
        p.setShader(dark ? shGlassDark : shGlassLight);
        cv.drawRoundRect(shell, r, r, p);
        p.setShader(null);

        // 壳内阴影：上沿 1.5dp 白、下沿 1.5dp 黑、左右各 1dp
        clipPath.reset();
        clipPath.addRoundRect(shell, r, r, Path.Direction.CW);
        int save = cv.save();
        cv.clipPath(clipPath);
        p.setColor(dark ? 0xF2FFFFFF : 0xDBFFFFFF);               // inset 0 1.5px 1px 白 86%
        cv.drawRect(0, 0, w, dp(1.1f), p);
        p.setColor(dark ? 0x24000000 : 0x14000000);               // inset 0 -1.5px 2.5px 黑 8%
        cv.drawRect(0, h - dp(2.4f), w, h, p);
        p.setColor(0x6BFFFFFF);                                   // inset 1px 0 1px rgba(255,255,255,.42)
        cv.drawRect(0, dp(4), dp(1.2f), h - dp(4), p);
        p.setColor(0x0A000000);                                   // inset -1px 0 1px rgba(0,0,0,.04)
        cv.drawRect(w - dp(1.2f), dp(4), w, h - dp(4), p);

        // ::before 表面高光：左上大片径向 + 一条 115° 斜高光
        p.setShader(dark ? shRadialDark : shRadialLight);
        cv.drawRect(0, 0, w, h, p);
        p.setShader(shDiag);
        cv.drawRect(0, 0, w, h, p);
        p.setShader(null);
        cv.restoreToCount(save);

        // 壳的 1px 白描边（rgba(255,255,255,.62)）
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1));
        if (!dark) {
            // 白边贴白底等于没有边 —— 外面先压一圈极淡墨边，把壳从页面里划出来
            p.setColor(0x521A2433);
            tmpA.set(0, 0, w, h);
            cv.drawRoundRect(tmpA, r, r, p);
        }
        p.setColor(dark ? 0xA8FFFFFF : 0xC2FFFFFF);
        tmpB.set(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f));
        cv.drawRoundRect(tmpB, r, r, p);
        p.setStyle(Paint.Style.FILL);

        // ::after 顶部镜面细线：左右各缩 28dp、高 1.3dp、白 92%
        tmpC.set(dp(28), dp(0.7f), w - dp(28), dp(2.0f));
        p.setShader(shTopLine);
        cv.drawRoundRect(tmpC, dp(0.7f), dp(0.7f), p);
        p.setShader(null);

        // ---------- 2 拖尾：2.30.235 按用户要求整段去掉（切换时那根跟着跑的小横条）

        // ---------- 3 选中玻璃片 56×50 顶 7
        float cx = (lensLeft < 0 ? targetLeft(sel) : lensLeft);
        float lw = lensW() * stretchX;
        float lh = dp(LENS_H) * stretchY;
        float lx = cx + (lensW() - lw) / 2f;
        float ly = dp(LENS_TOP) + (dp(LENS_H) - lh) / 2f;
        lensRect.set(lx, ly, lx + lw, ly + lh);
        float lr = lh / 2f;

        // 投影 0 3px 8px rgba(20,26,38,.10)
        p.setColor(0x1A141A26);
        tmpD.set(lensRect);
        tmpD.offset(0, dp(2.6f));
        cv.drawRoundRect(tmpD, lr, lr, p);

        // 本体：158° 白 74% → 42% → #EEF2F8 46%
        if (dark) {
            p.setColor(0x401C1630);
            cv.drawRoundRect(lensRect, lr, lr, p);
        }
        p.setShader(new LinearGradient(lx, ly, lx + lw * 0.35f, ly + lh, dark ? new int[]{
                0xCCFFFFFF, 0x80FFFFFF, 0x8CF4F1FF
        } : new int[]{
                0xEDFFFFFF, 0xBFFFFFFF, 0xA8E4ECF7
        }, new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
        cv.drawRoundRect(lensRect, lr, lr, p);
        p.setShader(null);

        // 2.30.236：选中片顶部那条白色小横条（原稿的 inset 高光）按用户要求去掉，
        // 只留下沿的暗边压形，玻璃片上不再有独立横线
        p.setColor(dark ? 0x0F000000 : 0x22000000);
        tmpA.set(lx + dp(3), ly + lh - dp(6.4f), lx + lw - dp(3), ly + lh - dp(1.6f));
        cv.drawRoundRect(tmpA, dp(2.6f), dp(2.6f), p);

        // ::before 高光椭圆：left 11 top 5 26×9、白 88%、转 -8°
        int s2 = cv.save();
        cv.rotate(-8f, lx + dp(24), ly + dp(9.5f));
        p.setShader(new RadialGradient(lx + dp(24), ly + dp(9.5f), dp(14),
                0xE0FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
        tmpB.set(lx + dp(11), ly + dp(5), lx + dp(37), ly + dp(14));
        cv.drawOval(tmpB, p);
        p.setShader(null);
        cv.restoreToCount(s2);

        // 白描边 1px rgba(255,255,255,.82)
        p.setStyle(Paint.Style.STROKE);
        p.setStrokeWidth(dp(1));
        if (!dark) {
            p.setColor(0x381A2433);
            cv.drawRoundRect(lensRect, lr, lr, p);
        }
        p.setColor(0xD1FFFFFF);
        cv.drawRoundRect(lensRect, lr, lr, p);
        p.setStyle(Paint.Style.FILL);

        // ---------- 4 细线涟漪：从原位扩到 1.2 倍、白 72%
        if (ripple >= 0 && ripple <= 1 && rippleIndex >= 0) {
            float bx = targetLeft(rippleIndex);
            float sc = 1f + 0.20f * ripple;
            float rw = lensW() * sc, rh = dp(LENS_H) * sc;
            RectF rp = tmpC;
            rp.set(bx + (lensW() - rw) / 2f,
                    dp(LENS_TOP) + (dp(LENS_H) - rh) / 2f,
                    bx + (lensW() + rw) / 2f,
                    dp(LENS_TOP) + (dp(LENS_H) + rh) / 2f);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1.2f));
            p.setColor(dark ? 0xB8FFFFFF : 0x7070809A);
            p.setAlpha((int) (0xC2 * (1f - ripple)));
            cv.drawRoundRect(rp, rh / 2f, rh / 2f, p);
            p.setAlpha(255);
            p.setStyle(Paint.Style.FILL);
        }
    }

    /** 主题换色时让壳与玻璃片重取色。 */
    public void refresh() {
        // 2.30.267：主题/深浅切换后重取色，顺带把透明度与位移归一
        setAlpha(1f);
        setTranslationY(0f);
        invalidate();
    }
}
