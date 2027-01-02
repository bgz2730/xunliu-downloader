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

    private static final int ITEMS = 6;

    /** 2.30.472：底栏外观（设置 → 外观与交互 → 底栏外观）。 */
    public static final String[] STYLE_NAMES = {
            "默认玻璃", "柔光毛玻璃", "液态玻璃气泡", "透明液态玻璃", "六项液态玻璃"
    };
    private int style = 0;

    public void setStyle(int s) {
        int want = Math.max(0, Math.min(STYLE_NAMES.length - 1, s));
        if (want == style) return;
        style = want;
        shReady = false;
        requestLayout();
        invalidate();
    }

    public int style() {
        return style;
    }
    /** 2.30.349：真正参与排布的格数。净化时底栏只剩商店 + 设置两格，
     *  壳和透镜都必须按 2 格算；还按写死的 5 格算，一格只有 22dp，
     *  56dp 的透镜当场画到壳外面 —— 真机就是「选中片跑出胶囊、图标文字压边」。 */
    private int slots = ITEMS;

    private static final float PAD = 9f;         // 与 navBar padding 9dp 完全对齐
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
    // 2.30.476：风格 1~4 的壳底渐变以前每帧 new LinearGradient（切 tab/动画期间每帧都建），按 style+深浅+尺寸缓存。
    private Shader shStyleShell;
    private int shStyle = -1, shStyleDark = -1;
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
        shStyle = -1;
        shStyleShell = null;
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

        // ---------- 1 壳底：按底栏外观选玻璃配方（2.30.472）
        final int accent = Theme.accent(getContext());
        final boolean soft = style == 1;
        final boolean ultra = style == 3;
        final boolean six = style == 4;
        p.setStyle(Paint.Style.FILL);
        if (style == 0) {
            // 默认：155° 四段白玻璃（中性，无紫）
            p.setShader(dark ? shShellDark : shShellLight);
            cv.drawRoundRect(shell, r, r, p);
            p.setShader(dark ? shGlassDark : shGlassLight);
            cv.drawRoundRect(shell, r, r, p);
            p.setShader(null);
        } else {
            if (shStyleShell == null || shStyle != style || shStyleDark != (dark ? 1 : 0)) {
                final int[] cols;
                if (soft) {
                    // 柔光毛玻璃：近乎不透明的白磨砂壳
                    cols = dark ? new int[]{0xF220252D, 0xE6191D24}
                            : new int[]{0xFAFFFFFF, 0xF2F7FAFF, 0xE8FFFFFF};
                } else if (style == 2) {
                    // 液态玻璃气泡：半透白带主题色折射
                    cols = dark ? new int[]{0xAD20252D, 0x75171C24}
                            : new int[]{0xB8FFFFFF, 0x7DF2F7FF};
                } else if (ultra) {
                    // 透明液态玻璃：低不透明度，能明显透出底页
                    cols = dark ? new int[]{0x4D20252D, 0x24161A21}
                            : new int[]{0x45FFFFFF, 0x14FFFFFF};
                } else {
                    // 六项液态玻璃：中等透明 + 主题色
                    cols = dark ? new int[]{0x8520252D, 0x59171C24}
                            : new int[]{0x8AFFFFFF, 0x4DF6FAFF};
                }
                shStyleShell = new LinearGradient(0, 0, w * 0.9f, h, cols,
                        cols.length == 3 ? new float[]{0f, 0.5f, 1f} : new float[]{0f, 1f},
                        Shader.TileMode.CLAMP);
                shStyle = style;
                shStyleDark = dark ? 1 : 0;
            }
            p.setShader(shStyleShell);
            cv.drawRoundRect(shell, r, r, p);
            // 液态系在壳里混一层当前主题色，玻璃才不是死白
            p.setShader(null);
            if (!soft) {
                p.setColor(Theme.withAlpha(accent, ultra ? 0x26 : (style == 2 ? 0x30 : 0x22)));
                cv.drawRoundRect(shell, r, r, p);
            }
        }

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
        p.setStrokeWidth(dp(style == 2 ? 1.3f : 1f));
        if (!dark) {
            // 白边贴白底等于没有边 —— 外面先压一圈极淡墨边，把壳从页面里划出来
            p.setColor(0x521A2433);
            tmpA.set(0, 0, w, h);
            cv.drawRoundRect(tmpA, r, r, p);
        }
        if (style == 0) {
            p.setColor(dark ? 0xA8FFFFFF : 0xC2FFFFFF);
        } else if (style == 1) {
            p.setColor(Theme.withAlpha(accent, 0x66));
        } else if (ultra) {
            p.setColor(Theme.withAlpha(accent, 0xCC));
        } else {
            p.setColor(Theme.withAlpha(accent, 0x99));
        }
        tmpB.set(dp(0.5f), dp(0.5f), w - dp(0.5f), h - dp(0.5f));
        cv.drawRoundRect(tmpB, r, r, p);
        p.setStyle(Paint.Style.FILL);

        // ::after 顶部镜面细线：左右各缩 28dp、高 1.3dp、白 92%
        tmpC.set(dp(28), dp(0.7f), w - dp(28), dp(2.0f));
        p.setShader(shTopLine);
        cv.drawRoundRect(tmpC, dp(0.7f), dp(0.7f), p);
        p.setShader(null);

        // 液态系底部折射焦散：一条主题色细光带（透明液态 / 六项 / 气泡共用）
        if (style >= 2) {
            p.setColor(Theme.withAlpha(accent, ultra ? 0x99 : 0x77));
            tmpC.set(dp(18), h - dp(3.8f), w - dp(18), h - dp(1.1f));
            cv.drawRoundRect(tmpC, dp(1.4f), dp(1.4f), p);
        }

        // ---------- 2 拖尾：2.30.235 按用户要求整段去掉（切换时那根跟着跑的小横条）

        // ---------- 3 选中态：柔光毛玻璃=图标小胶囊+顶部指示点；其余=滑动玻璃透镜
        float cx = (lensLeft < 0 ? targetLeft(sel) : lensLeft);
        float cell = itemW();
        if (soft) {
            float pw = Math.max(dp(28), Math.min(dp(44), cell - dp(8)));
            float ph = dp(30);
            float px = cx + (lensW() - pw) / 2f;
            float py = dp(7);
            lensRect.set(px, py, px + pw, py + ph);
            float pr = ph / 2f;
            p.setColor(0x1A141A26);
            tmpD.set(lensRect);
            tmpD.offset(0, dp(2f));
            cv.drawRoundRect(tmpD, pr, pr, p);
            p.setColor(Theme.withAlpha(accent, dark ? 0x52 : 0x30));
            cv.drawRoundRect(lensRect, pr, pr, p);
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(1.1f));
            p.setColor(Theme.withAlpha(accent, dark ? 0xAA : 0x88));
            cv.drawRoundRect(lensRect, pr, pr, p);
            p.setStyle(Paint.Style.FILL);
            // 顶部小指示点（替代上一版底部灰色椭圆）
            p.setColor(accent);
            cv.drawCircle(cx + lensW() / 2f, dp(3.4f), dp(2.4f), p);
        } else {
            float lw = lensW() * stretchX;
            float lh = dp(LENS_H) * stretchY;
            if (six) {
                lw = Math.max(dp(26), Math.min(cell - dp(6), lensW())) * stretchX;
                lh = (h - dp(12)) * stretchY;
            }
            float lx = cx + (lensW() - lw) / 2f;
            float ly = dp(LENS_TOP) + (dp(LENS_H) - lh) / 2f;
            lensRect.set(lx, ly, lx + lw, ly + lh);
            float lr = lh / 2f;

            // 投影
            p.setColor(0x1A141A26);
            tmpD.set(lensRect);
            tmpD.offset(0, dp(2.6f));
            cv.drawRoundRect(tmpD, lr, lr, p);

            if (dark) {
                p.setColor(style == 0 ? 0x401C1630 : 0x2E1C1630);
                cv.drawRoundRect(lensRect, lr, lr, p);
            }
            int[] lensCols;
            if (style == 2) {
                lensCols = dark ? new int[]{0xE6FFFFFF, 0xA6FFFFFF, Theme.withAlpha(accent, 0x66)}
                        : new int[]{0xF7FFFFFF, 0xCCFFFFFF, Theme.withAlpha(accent, 0x4A)};
            } else if (ultra) {
                lensCols = dark ? new int[]{0x70FFFFFF, 0x33FFFFFF, Theme.withAlpha(accent, 0x33)}
                        : new int[]{0x99FFFFFF, 0x4DFFFFFF, Theme.withAlpha(accent, 0x2E)};
            } else if (six) {
                lensCols = dark ? new int[]{0xC4FFFFFF, 0x80FFFFFF, Theme.withAlpha(accent, 0x44)}
                        : new int[]{0xE0FFFFFF, 0xA6FFFFFF, Theme.withAlpha(accent, 0x38)};
            } else {
                lensCols = dark ? new int[]{0xCCFFFFFF, 0x80FFFFFF, 0x8CF4F1FF}
                        : new int[]{0xEDFFFFFF, 0xBFFFFFFF, 0xA8E4ECF7};
            }
            p.setShader(new LinearGradient(lx, ly, lx + lw * 0.35f, ly + lh, lensCols,
                    new float[]{0f, 0.48f, 1f}, Shader.TileMode.CLAMP));
            cv.drawRoundRect(lensRect, lr, lr, p);
            p.setShader(null);

            // 沿下暗边压形
            p.setColor(dark ? 0x0F000000 : 0x22000000);
            tmpA.set(lx + dp(3), ly + lh - dp(6.4f), lx + lw - dp(3), ly + lh - dp(1.6f));
            cv.drawRoundRect(tmpA, dp(2.6f), dp(2.6f), p);

            // 顶部高光椭圆
            int s2 = cv.save();
            cv.rotate(-8f, lx + dp(24), ly + dp(9.5f));
            p.setShader(new RadialGradient(lx + dp(24), ly + dp(9.5f), dp(14),
                    0xE0FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP));
            tmpB.set(lx + dp(11), ly + dp(5), lx + dp(37), ly + dp(14));
            cv.drawOval(tmpB, p);
            p.setShader(null);
            cv.restoreToCount(s2);

            // 描边
            p.setStyle(Paint.Style.STROKE);
            p.setStrokeWidth(dp(style == 2 ? 1.4f : 1f));
            if (!dark) {
                p.setColor(0x381A2433);
                cv.drawRoundRect(lensRect, lr, lr, p);
            }
            if (ultra) p.setColor(Theme.withAlpha(accent, 0x99));
            else p.setColor(0xE6FFFFFF);
            cv.drawRoundRect(lensRect, lr, lr, p);
            p.setStyle(Paint.Style.FILL);

            // 液态气泡 / 透明液态：选中片底部折射细弧光
            if (style >= 2) {
                p.setColor(Theme.withAlpha(accent, style == 2 ? 0x88 : 0x66));
                tmpA.set(lx + dp(10), ly + lh - dp(4.4f), lx + lw - dp(10), ly + lh - dp(2.4f));
                cv.drawRoundRect(tmpA, dp(1.2f), dp(1.2f), p);
            }
        }

        // ---------- 4 细线涟漪：从原位扩到 1.2 倍、白 72%
        if (!soft && ripple >= 0 && ripple <= 1 && rippleIndex >= 0) {
            float bx = targetLeft(rippleIndex);
            float baseW = lensW();
            float baseH = dp(LENS_H);
            float baseTop = dp(LENS_TOP);
            if (six) {
                // 2.30.475：六项液态的透镜比默认窄，涟漪也得按窄透镜尺寸扩，别套 56dp 老框
                baseW = Math.max(dp(26), Math.min(cell - dp(6), lensW()));
                baseH = h - dp(12);
                baseTop = dp(LENS_TOP) + (dp(LENS_H) - baseH) / 2f;
            }
            float sc = 1f + 0.20f * ripple;
            float rw = baseW * sc, rh = baseH * sc;
            RectF rp = tmpC;
            rp.set(bx + (lensW() - rw) / 2f,
                    baseTop + (baseH - rh) / 2f,
                    bx + (lensW() + rw) / 2f,
                    baseTop + (baseH + rh) / 2f);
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
        // 2.30.475：清掉渐变缓存，换主题色后下一帧重新取色（否则默认玻璃壳还吃旧缓存）
        shReady = false;
        setAlpha(1f);
        setTranslationY(0f);
        invalidate();
    }
}
