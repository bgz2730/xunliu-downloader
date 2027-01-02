package com.xunliu.downloader;

import android.content.Context;
import android.view.View;
import android.graphics.Color;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.LayerDrawable;

/**
 * 统一的「液态流光玻璃」视觉规范：
 * 所有卡片 = 半透明纵向渐变 + 顶部高光 + 内描边 + 外描边；
 * 所有按钮 = 渐变填充 + 流光高光 + 玻璃边。
 */
public final class Ui {

    /**
     * 2.30.69：全局按钮圆角口径 —— 所有可点按钮（主按钮、次按钮、搜索、发送、
     * 「知道了」这类）一律走这一个值，圆角会被系统钳到「高的一半」，所以 999f 等价于胶囊。
     * 卡片/头像/图标托不归它管，那些各自有自己的语义圆角。
     */
    public static final float R_BTN = 999f;

    private Ui() {
    }

    /**
     * 造型缓存：玻璃/渐变这类 Drawable 每次 bind 都重建会拖慢快速滑动（尤其 120Hz 屏）。
     * 这里缓存 ConstantState，每个 View 仍然拿到独立实例（bounds 互不影响），但不再重新解析渐变层。
     */
    private static final android.util.LruCache<String, android.graphics.drawable.Drawable.ConstantState>
            SHAPES = new android.util.LruCache<>(96);

    private interface Builder {
        android.graphics.drawable.Drawable build();
    }

    /** 当前是不是「液态玻璃」风格（浅灰底 + 纯白卡）。2.30.71 起极光玻璃下线，恒为 true。 */
    public static boolean isLiquid(Context c) {
        return true;
    }

    /** 主题色主描边（卡片、面板、输入框的边）：跟着强调色走，不再写死白边/灰边。 */
    public static int rimLine(Context c) {
        return withAlpha(Theme.accent(c), isDark(c) ? 0x4D : 0x38);
    }

    /** 更淡一层（外发光、次级边），有玻璃厚度但不抢眼。 */
    public static int rimSoft(Context c) {
        return withAlpha(Theme.accent(c), isDark(c) ? 0x24 : 0x1C);
    }

    /** 更亮一层（玻璃顶边高光）。 */
    public static int rimBright(Context c) {
        return withAlpha(Theme.accent(c), isDark(c) ? 0x5E : 0x4D);
    }

    private static android.graphics.drawable.Drawable cached(Context c, String key, Builder b) {
        // 风格切换会换掉同一批 Drawable 的填充色，key 必须带上风格标记，否则切完还是旧缓存
        // 2.30.123：key 里带上主题 id。以前只有部分调用自己拼了 Theme.id，
        // auroraCard / navCapsule 这些没拼 → 切主题后拿到的还是旧描边色的 ConstantState，
        // 表现就是「边框不跟主题切」。
        key = Theme.id(c) + "_" + (isLiquid(c) ? "liq_" : "aur_") + key;
        android.graphics.drawable.Drawable.ConstantState cs = SHAPES.get(key);
        if (cs == null) {
            try {
                cs = b.build().getConstantState();
            } catch (Throwable t) {
                cs = null;
            }
            if (cs != null) SHAPES.put(key, cs);
        }
        if (cs != null) {
            try {
                return cs.newDrawable(c.getResources());
            } catch (Throwable ignored) {
            }
        }
        return b.build();
    }

    /**
     * 让屏幕跑满高刷（120Hz 机型不再被锁 60 帧）。
     *
     * <p><b>2.16.4 起不再由 MainActivity 调用</b>：高刷统一走
     * {@code DisplayWatch.requestHighFrameRate(window)}（它用 preferredDisplayModeId，还会记
     * 一条 fps.request）。两边都调 = 同一个窗口两次 setAttributes，后一次把前一次顶掉，
     * 日志里的 requested_hz 就不再是最终生效值。这个方法留着只作兜底（万一 DisplayWatch 装失败）。
     */
    public static void highRefresh(android.app.Activity a) {
        try {
            if (android.os.Build.VERSION.SDK_INT < 23) return;
            android.view.Display d = a.getWindowManager().getDefaultDisplay();
            if (d == null) return;
            float best = 0f;
            for (android.view.Display.Mode m : d.getSupportedModes()) {
                if (m.getRefreshRate() > best) best = m.getRefreshRate();
            }
            if (best <= 60f) return;
            android.view.WindowManager.LayoutParams lp = a.getWindow().getAttributes();
            lp.preferredRefreshRate = best;
            a.getWindow().setAttributes(lp);
        } catch (Throwable ignored) {
        }
    }

    /** 清掉造型缓存（切主题时调用，否则会拿到上一个主题的渐变）。 */
    public static void clearShapes() {
        SHAPES.evictAll();
        // 2.30.84：背景也按主题缓存，切主题/换明暗时必须一起作废，否则整页还是旧底色
        BG_THEME = null;
        BG_THEME_KEY = -999;
        BG_LIQ_LIGHT = null;
        BG_LIQ_DARK = null;
        BG_AURORA = null;
        BG_AURORA_DARK = null;
    }

    public static int col(Context c, int resId) {
        // 强调色走主题：全站几十处 R.color.accent 不用逐个改
        try {
            if (resId == R.color.accent) return Theme.accent(c);
            if (resId == R.color.accent_deep) return Theme.accentDeep(c);
            if (resId == R.color.accent_2) return Theme.accent2(c);
        } catch (Throwable ignored) {
        }
        try {
            return c.getResources().getColor(resId);
        } catch (Throwable e) {
            // 三星等 ROM 会把资源重新主题化，个别 id 拿不到就抛 NotFound —— 取色不该把界面带崩
            return 0xFF3B7BF6;
        }
    }

    /** 卡片/弹层的圆角：全站一个数，不再有 18/20/22/26 混着摆。 */
    public static final float R_CARD = 24f;

    /** 玻璃填充：浅色 92% 白，深色 96% 板岩黑 —— 深色下白块会糊掉白字 */
    public static int glassFill(Context c) {
        return isDark(c) ? 0xF51B2027 : 0xF2FFFFFF;
    }

    /** 玻璃描边：浅色冷灰，深色 16% 白 */
    /** 面板/输入框的一条细边：2.30.123 起跟主题强调色走，不再写死白/灰。 */
    public static int glassLine(Context c) {
        return rimLine(c);
    }

    public static boolean isDark(Context c) {
        return (c.getResources().getConfiguration().uiMode
                & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                == android.content.res.Configuration.UI_MODE_NIGHT_YES;
    }

    public static int textPrimary(Context c) {
        return col(c, R.color.text_primary);
    }

    public static int textSecondary(Context c) {
        return col(c, R.color.text_secondary);
    }

    public static int textTertiary(Context c) {
        return col(c, R.color.text_tertiary);
    }

    public static int textSoft(Context c) {
        return col(c, R.color.text_soft);
    }

    public static int textHint(Context c) {
        return col(c, R.color.text_hint);
    }

    /** 系统栏图标跟着主题走：白底用深色图标。 */
    public static void bars(android.app.Activity a, boolean dark) {
        try {
            Theme.tint(a);      // XML 里写死的品牌色换成当前主题色
        } catch (Throwable ignored) {
        }
        try {
            // 2.30.86：系统栏「对比度 scrim」关掉。Android 10+ 默认给透明导航栏压一层半透明黑，
            // 在深色主题下就是页面底部那条 20dp 左右的纯黑条（换页后看着像上页残留的印）。
            android.view.Window w = a.getWindow();
            if (android.os.Build.VERSION.SDK_INT >= 29) {
                w.setNavigationBarContrastEnforced(false);
                w.setStatusBarContrastEnforced(false);
            }
            // 2.30.87：导航栏涂成页面底部色。MIUI/HyperOS 会忽略 contrastEnforced=false，
            // 仍然在透明导航栏后面压一层黑；直接把窗口导航栏色设成 Theme.bgBottom，
            // 系统再怎么叠也是同一色系，那条黑边就没了（Android 15 上这个调用本身就是 no-op）。
            if (android.os.Build.VERSION.SDK_INT < 35) {
                // 2.30.103：取背景渐变末端色，和 pageBg 最底那一截接上；
                // 原来用 bgTop 会在底部留一条比背景亮的硬边，看着像没渲染完
                w.setNavigationBarColor(Theme.bgBottom(a));
            }
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                w.setNavigationBarDividerColor(0x00000000);
            }
        } catch (Throwable ignored) {
        }
        try {
            androidx.core.view.WindowInsetsControllerCompat ic =
                    androidx.core.view.WindowCompat.getInsetsController(a.getWindow(), a.getWindow().getDecorView());
            if (ic == null) return;
            ic.setAppearanceLightStatusBars(!dark);
            ic.setAppearanceLightNavigationBars(!dark);
        } catch (Throwable ignored) {
        }
    }

    /**
     * Material 3 elevation token（2.16.0）：level 0..5。
     * 为什么要统一：以前各处写 4f / 8f / 12f，深浅色下阴影差得很明显；M3 的 6 级是成套的，
     * 卡片 = level1、悬浮条 = level2、Sheet = level3，改主题只改这一张表。
     */
    private static final float[] ELEV_DP = {0f, 1f, 3f, 6f, 8f, 12f};

    /** 按 M3 等级设阴影（只动 transform 层的 elevation，不动 layout）。 */
    public static void elev(android.view.View v, int level) {
        if (v == null) return;
        try {
            int i = level < 0 ? 0 : (level > 5 ? 5 : level);
            v.setElevation(dp(v.getContext(), ELEV_DP[i]));
        } catch (Throwable ignored) {
        }
    }

    // ---------------------------------------------------------------- 屏幕几何（2.30.117 全机型适配）
    // 以前到处用 getIdentifier("status_bar_height") 和 heightPixels：
    //   · 横屏时状态栏可能只有 20px 甚至 0，导航栏跑到侧面 → 顶部留空 / 底部被压
    //   · 分屏、折叠屏展开、平板、刘海机，这三个系统 dimen 都不可信
    // 这里统一从 WindowInsets 实测（含 displayCutout），拿不到才退回老办法。

    private static androidx.core.view.WindowInsetsCompat insets(android.app.Activity a) {
        try {
            androidx.core.view.WindowInsetsCompat wi =
                    androidx.core.view.ViewCompat.getRootWindowInsets(a.getWindow().getDecorView());
            return wi;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 顶部要空出来的高度（状态栏 + 刘海/挖孔），横屏刘海在侧面时为 0。 */
    public static int insetTop(android.app.Activity a) {
        androidx.core.view.WindowInsetsCompat wi = insets(a);
        if (wi != null) {
            try {
                int cut = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout()).top;
                int bar = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).top;
                return Math.max(bar, cut);
            } catch (Throwable ignored) {
            }
        }
        return legacyBarHeight(a, "status_bar_height", 24);
    }

    /** 底部要空出来的高度（三键 48dp / 手势条 ~24dp）。 */
    public static int insetBottom(android.app.Activity a) {
        androidx.core.view.WindowInsetsCompat wi = insets(a);
        if (wi != null) {
            try {
                int cut = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout()).bottom;
                int bar = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).bottom;
                return Math.max(Math.min(bar, dp(a, 48)), cut);
            } catch (Throwable ignored) {
            }
        }
        return Math.min(legacyBarHeight(a, "navigation_bar_height", 0), dp(a, 48));
    }

    /** 横屏时刘海在左边就要空出来（左右各一份，竖屏恒为 0）。 */
    public static int insetLeft(android.app.Activity a) {
        androidx.core.view.WindowInsetsCompat wi = insets(a);
        if (wi == null) return 0;
        try {
            int cut = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout()).left;
            int bar = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).left;
            return Math.max(bar, cut);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    public static int insetRight(android.app.Activity a) {
        androidx.core.view.WindowInsetsCompat wi = insets(a);
        if (wi == null) return 0;
        try {
            int cut = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.displayCutout()).right;
            int bar = wi.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars()).right;
            return Math.max(bar, cut);
        } catch (Throwable ignored) {
            return 0;
        }
    }

    /**
     * 真实可用高度 = 屏幕高度 − 上下系统栏。
     * 面板/弹层按比例算高度时都用它：横屏、分屏、折叠屏展开后不会顶出屏幕底部。
     */
    public static int usableHeight(android.app.Activity a) {
        int h;
        try {
            h = a.getResources().getDisplayMetrics().heightPixels;
        } catch (Throwable t) {
            h = 0;
        }
        int usable = h - insetTop(a) - insetBottom(a);
        // 极端失败（insets 还没下发）时至少给屏幕高的 85%，别把面板做成一条缝
        return usable > dp(a, 240) ? usable : Math.max(dp(a, 240), Math.round(h * 0.85f));
    }

    private static int legacyBarHeight(android.app.Activity a, String name, float fallbackDp) {
        try {
            int id = a.getResources().getIdentifier(name, "dimen", "android");
            if (id > 0) return a.getResources().getDimensionPixelSize(id);
        } catch (Throwable ignored) {
        }
        return dp(a, fallbackDp);
    }

    public static int dp(Context c, float v) {
        return Math.round(v * c.getResources().getDisplayMetrics().density);
    }

    /** 液态玻璃卡片：亮->透的纵向渐变，叠一层顶部流光，再描一圈玻璃边。 */

    /**
     * 小米「柔光玻璃」：高不透明度白、顶部柔光、内圈 1dp 白边，外加一圈很淡的外发光。
     * 拿来铺导航条、卡片、弹窗底，整页看起来像一块磨砂玻璃压在原背景上。
     */
    public static Drawable softGlass(final Context c, final float radiusDp) {
        return cached(c, "sg" + radiusDp + (isDark(c) ? "d" : "l") + Theme.id(c), new Builder() {
            @Override
            public Drawable build() {
                return buildSoftGlass(c, radiusDp);
            }
        });
    }

    private static Drawable buildSoftGlass(Context c, float radiusDp) {
        int rad = dp(c, radiusDp);
        boolean dark = isDark(c);

        GradientDrawable glow = new GradientDrawable();
        glow.setCornerRadius(rad + dp(c, 2));
        glow.setColor(Color.TRANSPARENT);
        glow.setStroke(dp(c, 2.5f), rimSoft(c));

        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                dark ? new int[]{withAlpha(Theme.cardTop(c), 0xF2), withAlpha(Theme.cardMid(c), 0xEE),
                        withAlpha(Theme.cardBottom(c), 0xEA)}
                        : new int[]{withAlpha(Theme.cardTop(c), 0xF7), withAlpha(Theme.cardMid(c), 0xEF),
                        withAlpha(Theme.cardBottom(c), 0xE8)});
        body.setCornerRadius(rad);

        // 顶部柔光：越往下越薄，像被顶灯扫过
        GradientDrawable gloss = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                dark ? new int[]{Color.argb(46, 255, 255, 255), Color.argb(10, 255, 255, 255),
                        Color.argb(0, 255, 255, 255)}
                        : new int[]{Color.argb(120, 255, 255, 255), Color.argb(34, 255, 255, 255),
                        Color.argb(0, 255, 255, 255)});
        gloss.setCornerRadius(rad);

        GradientDrawable rim = new GradientDrawable();
        rim.setCornerRadius(rad);
        rim.setColor(Color.TRANSPARENT);
        rim.setStroke(dp(c, 1f), rimLine(c));

        LayerDrawable l = new LayerDrawable(new Drawable[]{glow, body, gloss, rim});
        l.setLayerInset(1, dp(c, 1), dp(c, 1), dp(c, 1), dp(c, 1));
        l.setLayerInset(2, dp(c, 1), dp(c, 1), dp(c, 1), dp(c, 1));
        l.setLayerInset(3, dp(c, 1), dp(c, 1), dp(c, 1), dp(c, 1));
        return l;
    }

    /**
     * 卡片统一入口：Aurora Clean 扁卡（2.17.0）。
     *
     * 为什么改：柔光玻璃是「三段半透明渐变 + 内外双描边 + 顶部流光」四层，
     * 一屏十几张卡时既费绘制、又让界面显得「每个元素都是大胶囊」。
     * 现在只留一层：纯白底 + 14dp 圆角 + 1dp #E8F0F9 细边，层次交给间距和字重。
     */
    public static Drawable card(final Context c, final float radiusDp) {
        return auroraCard(c, radiusDp);
    }

    /** Aurora Clean 卡片：纯白 / 14dp / 1dp 细边，深色模式换 #161A20 + #242A33。 */
    public static Drawable auroraCard(final Context c, final float radiusDp) {
        return cached(c, "ac" + rad(radiusDp) + (isDark(c) ? "d" : "l"), new Builder() {
            @Override
            public Drawable build() {
                boolean dark = isDark(c);
                GradientDrawable g = new GradientDrawable();
                if (isLiquid(c)) {
                    // 液态玻璃：实心白 / 20dp / 1dp 浅灰边，靠留白撑层次（不叠多层、不发灰）
                    g.setCornerRadius(dp(c, radiusDp >= 999f ? 999f
                            : (radiusDp >= 18f ? 22f : radiusDp)));
                    g.setColor(dark ? 0xFF171A20 : 0xFFFFFFFF);
                    g.setStroke(dp(c, 1f), rimLine(c));
                    return g;
                }
                // 轻玻璃：一层半透明白 + 1dp 白色高光边（HyperGO 风），仍只占一层，不堆 LayerDrawable
                g.setCornerRadius(dp(c, cardRadius(radiusDp)));
                g.setColor(dark ? 0xCC1B2027 : 0xCCFFFFFF);
                g.setStroke(dp(c, 1f), rimLine(c));
                return g;
            }
        });
    }

    /** 卡片主圆角：HyperGO 玻璃卡 24dp；标签/输入框按传入值；999 仍是全圆胶囊。 */
    private static float cardRadius(float radiusDp) {
        if (radiusDp >= 999f) return 999f;
        return radiusDp >= 18f ? 24f : radiusDp;
    }

    private static float rad(float radiusDp) {
        return cardRadius(radiusDp);
    }

    /** 悬浮导航胶囊底（#E8FFFFFF，32dp 圆角）。 */
    public static Drawable navCapsule(final Context c) {
        return cached(c, "navcap28_56_b" + (isDark(c) ? "d" : "l"), new Builder() {   // 2.30.74 半径变了，key 跟着换，否则内存缓存还是 30dp 那张
            @Override
            public Drawable build() {
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(c, 32f));
                if (isLiquid(c)) {
                    // 2.30.81 玻璃：改成上下渐变 + 半透明，底下的列表内容能隐约透上来（原来纯 opaque 白没有玻璃感）
                    g.setCornerRadius(dp(c, 28f));   // 高 56 → 半径 28，全圆
                    g.setColors(isDark(c)
                            ? new int[]{0xB31F242C, 0x99161A21}
                            : new int[]{0xB3FFFFFF, 0x99FFFFFF});
                    g.setGradientType(GradientDrawable.LINEAR_GRADIENT);
                    g.setOrientation(GradientDrawable.Orientation.TOP_BOTTOM);
                    // 顶边一条更亮的线 = 玻璃的高光，底边收暗一点，像一块有厚度的玻璃
                    g.setStroke(dp(c, 1f), rimBright(c));
                    return g;
                }
                g.setColor(isDark(c) ? 0xE81B2027 : 0xE8FFFFFF);
                g.setStroke(dp(c, 1f), rimLine(c));
                return g;
            }
        });
    }

    /**
     * 整页底：液态玻璃照 GitApps —— 近白浅灰（几乎纯色，只有极轻微的上下过渡），
     * 不再有蓝绿光斑；极光风格仍用原来那张静态极光渐变。
     */
    // 2.28.0：页面背景按「风格 + 明暗」缓存一份。以前每次 getBackground 都 new 一个 GradientDrawable，
    // 一启动就要建七八个（窗口底、rootView、设置页、关注页…），纯浪费。
    private static android.graphics.drawable.Drawable BG_LIQ_LIGHT, BG_LIQ_DARK, BG_AURORA, BG_AURORA_DARK;
    /** 2.30.84：整页背景按「主题 + 明暗」缓存一份，切主题立刻整页换色 */
    private static android.graphics.drawable.Drawable BG_THEME;
    private static int BG_THEME_KEY = -999;

    /**
     * 2.30.156：整页层（面板 / 设置页）的「实底 + 主题背景」。
     *
     * <p>主题背景（pageBg）的渐变本身可能是半透明的（粉主题就是），面板一旦用它当底，
     * 底下那些常驻层（吸顶带里的搜索框 / 快捷入口、商店列表）就会从半透明底里透上来 ——
     * 表现就是「切到 GitHub / 关注页，背景里还压着商店的下载任务那排图标」。
     * 这里在最下面垫一层不透明纯色（取主题背景的底端色，去掉 alpha），上面的渐变照旧。
     */
    public static android.graphics.drawable.Drawable opaquePageBg(Context c) {
        try {
            int bottom = Theme.bgBottom(c);
            int solid = (bottom & 0x00FFFFFF) | 0xFF000000;
            return new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{
                    new android.graphics.drawable.ColorDrawable(solid), pageBg(c)});
        } catch (Throwable t) {
            return pageBg(c);
        }
    }

    public static android.graphics.drawable.Drawable pageBg(Context c) {
        try {
            boolean dark = isDark(c);
            if (!isLiquid(c)) {
                // 2.30.68：分黑白两份缓存。原来只有一枚 static，切到夜间后还拿白天那张浅色图，
                // 于是深色下白卡片浮在浅色背景上（用户说的"半黑半白"）。
                if (dark) {
                    if (BG_AURORA_DARK == null) BG_AURORA_DARK = c.getResources().getDrawable(R.drawable.bg_aurora_glass);
                    return BG_AURORA_DARK;
                }
                if (BG_AURORA == null) BG_AURORA = c.getResources().getDrawable(R.drawable.bg_aurora_glass);
                return BG_AURORA;
            }
            // 2.30.84 主题背景：底色取 Theme.bgTop→bgBottom，再叠两枚主题光斑（Theme.blob），
            // 切主题时整页底色和光斑一起换 —— 以前这里写死一组灰渐变，主题只改了控件，背景不动。
            int key = Theme.id(c) * 2 + (dark ? 1 : 0);
            if (BG_THEME != null && BG_THEME_KEY == key) return BG_THEME;

            GradientDrawable base = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                    new int[]{Theme.bgTop(c), Theme.bgBottom(c)});

            int blob = Theme.blob(c);
            GradientDrawable g1 = new GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{blob, (blob & 0x00FFFFFF)});
            g1.setShape(GradientDrawable.RECTANGLE);
            g1.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            g1.setGradientCenter(0.18f, 0.10f);
            g1.setGradientRadius(dp(c, 420));
            g1.setColors(new int[]{blob, blob & 0x00FFFFFF});

            GradientDrawable g2 = new GradientDrawable();
            g2.setShape(GradientDrawable.RECTANGLE);
            g2.setGradientType(GradientDrawable.RADIAL_GRADIENT);
            g2.setGradientCenter(0.88f, 0.86f);
            g2.setGradientRadius(dp(c, 380));
            g2.setColors(new int[]{(blob & 0x00FFFFFF) | 0x22000000, blob & 0x00FFFFFF});

            android.graphics.drawable.LayerDrawable ld =
                    new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[]{base, g1, g2});
            BG_THEME = ld;
            BG_THEME_KEY = key;
            return ld;
        } catch (Throwable t) {
            return new GradientDrawable();
        }
    }

    /** 分组卡内的行分割线颜色。 */
    public static int lineColor(Context c) {
        return isDark(c) ? 0xFF232830 : 0xFFE4ECF2;
    }


    /** 玻璃卡内的 1dp 行分割线（目标稿 .ac+.ac{border-top:1px solid var(--line)}）。 */
    public static View hairline(final Context c) {
        View v = new View(c);
        v.setBackgroundColor(lineColor(c));
        v.setLayoutParams(new android.widget.LinearLayout.LayoutParams(
                android.widget.LinearLayout.LayoutParams.MATCH_PARENT, dp(c, 1f)));
        return v;
    }

    /** 页面底色（Aurora Clean #F5F9FF）。 */
    public static int bgColor(Context c) {
        return isDark(c) ? 0xFF0E1116 : 0xFFF7F9FC;
    }

    /** 骨架/占位块底色。 */
    public static int skeletonColor(Context c) {
        return isDark(c) ? 0xFF232830 : 0xFFE8F1F7;
    }

    public static Drawable glass(final Context c, final float radiusDp) {
        // 全站统一走小米柔光玻璃，旧的液态渐变只在极少数深色场景还留着
        return softGlass(c, radiusDp);
    }

    private static Drawable buildGlass(Context c, float radiusDp) {
        int rad = dp(c, radiusDp);

        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{col(c, R.color.glass_1), col(c, R.color.glass_2), col(c, R.color.glass_3)});
        body.setCornerRadius(rad);

        GradientDrawable gloss = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(64, 255, 255, 255),
                        Color.argb(16, 255, 255, 255),
                        Color.argb(0, 255, 255, 255)});
        gloss.setCornerRadius(rad);

        GradientDrawable rim = new GradientDrawable();
        rim.setCornerRadius(rad);
        rim.setColor(Color.TRANSPARENT);
        rim.setStroke(dp(c, 1f), rimLine(c));

        LayerDrawable l = new LayerDrawable(new Drawable[]{body, gloss, rim});
        l.setLayerInset(1, dp(c, 1), dp(c, 1), dp(c, 1), dp(c, 1));
        return l;
    }

    /**
     * 弹窗底：玻璃质感但「几乎不透明」，否则下层列表会透上来把内容搞得一团糊。
     * 底色 = 系统窗口底色 96% 不透明，再叠一层顶部高光和玻璃边。
     */
    /**
     * 给圆角背景的容器上「按圆角裁切」：不然子 View（长列表、图片）会画到圆角外面，
     * 一滚动就从直角边冒出来——作者主页和设置页那个「突出 / 变长方体」就是这样来的。
     */
    public static void clipRound(final android.view.View v, final float radiusDp) {
        if (v == null) return;
        final float rad = dp(v.getContext(), radiusDp);
        v.setClipToOutline(true);
        v.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(android.view.View view, android.graphics.Outline outline) {
                outline.setRoundRect(0, 0, view.getWidth(), view.getHeight(), rad);
            }
        });
        v.addOnLayoutChangeListener(new android.view.View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(android.view.View view, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                if (r - l > 0 && b - t > 0) view.invalidateOutline();
            }
        });
    }

    /**
     * 2.30.210：不带强调色描边的面板底。
     *
     * <p>同 {@link #sheetBg} 的白底和圆角，但边换成 6% 黑 —— 内容多、子块也靠底色分层的大面板用它，
     * 面板边不再跟子块边撞成一个颜色。
     */
    public static Drawable sheetFlat(final Context c, final float radiusDp) {
        return cached(c, "sf" + radiusDp + (isDark(c) ? "d" : "l") + Theme.id(c), new Builder() {
            @Override
            public Drawable build() {
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(c, radiusDp));
                // 2.30.469：窗口底跟当前主题配色走，不再固定白 / 板岩黑
                g.setColor(Theme.windowBg(c));
                g.setStroke(Math.max(1, dp(c, 1f)), Theme.winStroke(c));
                return g;
            }
        });
    }

    public static Drawable sheetBg(final Context c, final float radiusDp) {
        // 弹窗也用柔光玻璃，但要更实一点，否则底下列表会透上来
        return cached(c, "b" + radiusDp + (isDark(c) ? "d" : "l") + Theme.id(c), new Builder() {
            @Override
            public Drawable build() {
                return buildSheet(c, radiusDp);
            }
        });
    }

    private static Drawable buildSheet(Context c, float radiusDp) {
        int rad = dp(c, radiusDp);
        if (isLiquid(c)) {
            GradientDrawable g = new GradientDrawable();
            g.setCornerRadius(rad);
            // 2.30.469：液态玻璃的弹窗底原来写死白/板岩黑，切主题配色后窗口不跟着变
            g.setColor(Theme.windowBg(c));
            g.setStroke(dp(c, 1f), Theme.winStroke(c));
            return g;
        }
        int base = Theme.windowBg(c);
        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{bio(base, isDark(c) ? 250 : 252),
                        bio(base, isDark(c) ? 246 : 250)});
        body.setCornerRadius(rad);

        GradientDrawable gloss = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{Color.argb(isDark(c) ? 40 : 70, 255, 255, 255),
                        Color.argb(0, 255, 255, 255)});
        gloss.setCornerRadius(rad);

        GradientDrawable rim = new GradientDrawable();
        rim.setCornerRadius(rad);
        rim.setColor(Color.TRANSPARENT);
        rim.setStroke(dp(c, 1f), rimLine(c));

        LayerDrawable l = new LayerDrawable(new Drawable[]{body, gloss, rim});
        l.setLayerInset(1, dp(c, 1), dp(c, 1), dp(c, 1), dp(c, 1));
        return l;
    }

    private static int bio(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    /** 更薄的玻璃层：输入框、次级按钮、列表里的小胶囊。 */
    public static Drawable subtle(final Context c, final float radiusDp) {
        return cached(c, "s" + radiusDp + (isDark(c) ? "d" : "l") + Theme.id(c), new Builder() {
            @Override
            public Drawable build() {
                return buildSubtle(c, radiusDp);
            }
        });
    }

    private static Drawable buildSubtle(Context c, float radiusDp) {
        GradientDrawable body = new GradientDrawable();
        body.setCornerRadius(dp(c, radiusDp));
        if (isLiquid(c)) {
            // 液态玻璃：更实的白 + 一条极浅描边，压在灰底上才有「玻璃片」的边
            body.setColor(isDark(c) ? 0xFF20242C : 0xF2FFFFFF);
            body.setStroke(dp(c, 1f), rimLine(c));
            return body;
        }
        // 次级面（输入框、小按钮、未选 chip）：一层浅灰蓝，不加描边
        body.setColor(isDark(c) ? 0xFF1B2027 : 0xB3FFFFFF);
        return body;
    }

    /**
     * 不透明实心卡：聊天气泡、输入框这类「上面还有字要读」的地方用它，
     * 半透明玻璃压在极光背景上会让文字糊成一片。
     */
    public static Drawable cardSolid(final Context c, final float radiusDp) {
        return auroraCard(c, radiusDp);
    }

    /**
     * 列表行专用：单层、不透明、无描边的圆角块。
     *
     * softGlass 是「描边 + 三段半透明渐变 + 内描边」三层 LayerDrawable，每层都带 alpha（0xE8~0xF7），
     * 一屏十几行一起画时，GPU 要对每个像素做多次 alpha 混合，日志里
     * HardwareRenderer.nSyncAndDrawFrame 卡 267ms 就是渲染线程被这种逐像素混合堆住了。
     * 列表里不需要那层玻璃质感（下面还有整页背景），换成一层不透明色，混合次数直接归 1。
     */
    public static Drawable cardFlat(final Context c, final float radiusDp) {
        return cached(c, "cf" + radiusDp + (isDark(c) ? "d" : "l") + Theme.id(c), new Builder() {
            @Override
            public Drawable build() {
                GradientDrawable g = new GradientDrawable();
                g.setCornerRadius(dp(c, radiusDp));
                g.setColor(Theme.cardMid(c));
                return g;
            }
        });
    }

    /**
     * 列表图标底座：单层不透明双色渐变（去掉流光层和内描边）。
     * 原来的 gradient() 是「渐变主体 + 白色流光 + 1dp 白描边」三层，且流光带 alpha。
     */
    public static Drawable gradientFlat(final Context c, final float radiusDp,
                                        final int from, final int to) {
        final int f = Theme.map(c, from);
        final int t = Theme.map(c, to);
        return cached(c, "gf" + radiusDp + "_" + f + "_" + t + "#" + Theme.id(c), new Builder() {
            @Override
            public Drawable build() {
                GradientDrawable g = new GradientDrawable(
                        GradientDrawable.Orientation.TL_BR, new int[]{f, t});
                g.setCornerRadius(dp(c, radiusDp));
                return g;
            }
        });
    }

    /** 2.30.84：主按钮胶囊（搜索/「全部」这类）按主题渐变，替掉写死 #3B7BF6 的 bg_pill_primary。 */
    public static Drawable pillPrimary(Context c) {
        return gradient(c, R_BTN, Theme.accentFrom(c), Theme.accentTo(c));
    }

    /** 2.30.85：吸顶区底色 —— 用主题顶部单色，盖住下面滚上来的列表（不能半透明，否则穿帮）。 */
    public static Drawable headBackdrop(Context c) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(Theme.bgTop(c));
        return g;
    }

    /** 2.30.90：屏幕最底的收尾层 —— 顶边透明、往下渐实到主题顶部色，压在内容上不留硬边。 */
    public static Drawable bottomFade(Context c) {
        int top = Theme.bgTop(c);
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{(top & 0x00FFFFFF), (top & 0x00FFFFFF), top});
        return g;
    }

    /** 2.30.85：主题淡底胶囊（下载按钮、快捷入口图标底托这类「浅色块」），跟着主题走。 */
    public static Drawable pillTint(Context c) {
        return boxTint(c, R_BTN);
    }

    /** 2.30.85：主题淡底圆角块，radius 自定（图标底托用 14dp，按钮用 R_BTN）。 */
    public static Drawable boxTint(Context c, float radius) {
        int accent = Theme.accent(c);
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(c, radius));
        g.setColor(withAlpha(accent, isDark(c) ? 0x33 : 0x1F));
        g.setStroke(dp(c, 1), withAlpha(accent, isDark(c) ? 0x4D : 0x33));
        return g;
    }

    /** 实心圆角块（小圆点、圆形图标底座）。 */
    public static Drawable solid(Context c, float radiusDp, int color) {
        GradientDrawable g = new GradientDrawable();
        g.setCornerRadius(dp(c, radiusDp));
        g.setColor(color);
        return g;
    }

    /**
     * 液体按钮：双向渐变 + 顶部流光 + 玻璃边。
     * 品牌蓝会被映射成当前主题的强调色，所以切主题时所有按钮一起变。
     */
    public static Drawable gradient(final Context c, final float radiusDp, final int from, final int to) {
        final int f = Theme.map(c, from);
        final int t = Theme.map(c, to);
        return cached(c, "r" + radiusDp + "_" + f + "_" + t + "#" + Theme.id(c), new Builder() {
            @Override
            public Drawable build() {
                return buildGradient(c, radiusDp, f, t);
            }
        });
    }

    private static Drawable buildGradient(Context c, float radiusDp, int from, int to) {
        // Aurora Clean：主按钮/图标底座只保留一层渐变，去掉白色流光和玻璃边
        GradientDrawable body = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{from, to});
        body.setCornerRadius(dp(c, rad(radiusDp)));
        return body;
    }

    /** 选中态胶囊（底部导航用）。 */
    public static Drawable navActive(Context c, int accent) {
        // 2.30.77 照参考稿：选中块是「缩一圈的竖胶囊」，上下左右都离格子边有余量，
        // 不是整格铺一块底色。用 InsetDrawable 包一层做内缩，布局与点击热区都不变。
        // 2.30.79 从 GitApps 1.6.3.0 抄回来：选中块就是整格，高度=胶囊高，圆角=半高，
        // 所以两端自然是半圆，中间直边 —— 不再往外缩一圈。
        GradientDrawable body = new GradientDrawable();
        body.setCornerRadius(dp(c, 28));   // 与胶囊同半径 = 高的一半，两端半圆正好贴住外轮廓
        // 2.30.81 融合：选中块也用半透明，透出玻璃底与后面的内容，跟胶囊融成一体
        body.setColor(isDark(c) ? withAlpha(accent, 0x3D) : withAlpha(accent, 0x26));
        return body;
    }

    /** 快捷指令胶囊：薄玻璃 + 细边，点下去有 ripple。 */
    public static Drawable chip(final Context c, final float radiusDp) {
        return cached(c, "c" + radiusDp + (isDark(c) ? "d" : "l") + Theme.id(c), new Builder() {
            @Override
            public Drawable build() {
                GradientDrawable body = new GradientDrawable();
                body.setCornerRadius(dp(c, radiusDp));
                body.setColor(isDark(c) ? 0xFF1B2027 : 0xB3FFFFFF);
                return body;
            }
        });
    }

    /** 带渐变的小圆徽章（机器人头像、分类点）。 */
    public static Drawable bubble(final Context c, int sizeDp, int from, int to) {
        GradientDrawable g = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                new int[]{Theme.map(c, from), Theme.map(c, to)});
        g.setShape(GradientDrawable.OVAL);
        return g;
    }

    /**
     * 在 base 上按 ratio（0~1）混进 accent，返回不透明实色。
     * 自绘 UI 里要给「玻璃底」「胶囊边」带上主题色但又不想要半透明叠加时用它：
     * 结果是一块确定的实色，不会因为底下透出别的东西而变脏。
     */
    public static int alphaOver(int base, int accent, float ratio) {
        float r = ratio < 0f ? 0f : (ratio > 1f ? 1f : ratio);
        int br = (base >> 16) & 0xFF, bg = (base >> 8) & 0xFF, bb = base & 0xFF;
        int ar = (accent >> 16) & 0xFF, ag = (accent >> 8) & 0xFF, ab = accent & 0xFF;
        int cr = (int) (br + (ar - br) * r);
        int cg = (int) (bg + (ag - bg) * r);
        int cb = (int) (bb + (ab - bb) * r);
        return 0xFF000000 | (cr << 16) | (cg << 8) | cb;
    }

    public static int withAlpha(int color, int alpha) {
        return (color & 0x00FFFFFF) | (alpha << 24);
    }

    /**
     * 2.30.65：安全弹窗。别的机型闪退最常见的一条就是
     * 「Activity 已经 finish/销毁了，异步回调还在 show Dialog」→ WindowManager$BadTokenException。
     * 统一从这里过一道，退到后台/正在退出就静默丢掉，不崩。
     */
    public static void showSafe(android.app.Dialog d) {
        if (d == null) return;
        try {
            android.content.Context c = d.getContext();
            if (c instanceof android.app.Activity) {
                android.app.Activity a = (android.app.Activity) c;
                if (a.isFinishing()) return;
                if (android.os.Build.VERSION.SDK_INT >= 17) {
                    try {
                        if (a.isDestroyed()) return;
                    } catch (Throwable ignored) {
                    }
                }
            }
            if (d.isShowing()) return;
            d.show();
        } catch (Throwable ignored) {
        }
    }
}
