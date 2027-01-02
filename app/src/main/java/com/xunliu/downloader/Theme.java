package com.xunliu.downloader;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.drawable.GradientDrawable;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;
import android.graphics.Color;

/**
 * 内置主题：11 套配色，整套界面（背景极光、玻璃卡片、按钮渐变、选中胶囊、强调色）一起换。
 *
 * 做法上不依赖「换一套 colors.xml」（那样得编译多个包），而是把颜色收口到这一层：
 *  · {@link Ui#gradient} 会把旧的品牌蓝自动映射成当前主题的强调色，
 *    所以全站几十处按钮 / 角标 / 进度条不用逐个改；
 *  · {@link Ui#col} 拦截 accent、accent_deep，主题色能渗透到所有文字和图标引用；
 *  · 背景极光、玻璃卡、弹窗底、细边都从这里取基色，切主题后是整套观感变化，而不是只换一个按钮。
 */
public final class Theme {

    public static final String[] NAMES = {
            "极光蓝", "霓虹紫", "熔岩橙", "极夜青", "樱雾粉", "松林绿",
            "琥珀金", "石墨灰", "绯霞红", "星夜靛", "可可棕"
    };

    public static final String[] DESCS = {
            "默认 · 干净的科技蓝，白天夜里都稳",
            "偏赛博的紫渐变，夜里更好看",
            "暖橙撞色，按钮像一块烧红的玻璃",
            "青绿冷光，像仪表盘上的夜视屏",
            "柔粉樱雾，卡片带一点玫瑰反光",
            "森林绿，长时间看不累",
            "暖金光泽，像傍晚的琥珀灯",
            "低调石墨灰，界面沉稳不抢眼",
            "绯红晚霞，按钮和选中态更醒目",
            "深靛星空蓝，冷调里带一点电光",
            "可可棕暖调，像旧书页配咖啡"
    };

    /** {亮色起, 亮色止, 强调色, 辅助色, 背景上, 背景下, 光斑} */
    private static final int[][] LIGHT = {
            {0xFF3E8BFF, 0xFF3B7BF6, 0xFF3B7BF6, 0xFF16A34A, 0xFFFBFDFF, 0xFFF5F9FF, 0x142F7CF6},
            {0xFFC4A7FF, 0xFF6D5DF6, 0xFF6A55EA, 0xFFF472B6, 0xFFFFFFFF, 0xFFF0ECFF, 0x3AC0A9FF},
            {0xFFFFC078, 0xFFF2643C, 0xFFE85C33, 0xFFFFB020, 0xFFFFFDFA, 0xFFFFF0E4, 0x40FFC08A},
            {0xFF7BF2DE, 0xFF11A79C, 0xFF0E9E93, 0xFF35C7E0, 0xFFFAFFFE, 0xFFE6FAF7, 0x3A6FE8DC},
            {0xFFFFC2DA, 0xFFEF6A9B, 0xFFE85E93, 0xFFFF9F6E, 0xFFFFFBFD, 0xFFFFEDF4, 0x40FFB4CE},
            {0xFFBCE97A, 0xFF2F9E5C, 0xFF2A8F53, 0xFF7FB84A, 0xFFFDFFF9, 0xFFEDF8E6, 0x3AA8D97E},
            {0xFFF6C453, 0xFFD98A12, 0xFFB26A00, 0xFFF97316, 0xFFFFFEF7, 0xFFFFF4D8, 0x42F5C45A},
            {0xFF9BA8B7, 0xFF51606F, 0xFF4A5A6A, 0xFF0EA5E9, 0xFFF9FBFC, 0xFFEDF2F5, 0x3A9BA8B7},
            {0xFFFB8595, 0xFFE04560, 0xFFD13B58, 0xFFF59E0B, 0xFFFFFAFA, 0xFFFFE9EC, 0x40FB8595},
            {0xFF8C96FF, 0xFF4B58DC, 0xFF4854D4, 0xFF22C7E0, 0xFFFAFBFF, 0xFFECEEFF, 0x3A8C96FF},
            {0xFFD9A273, 0xFF9C6438, 0xFF8B562D, 0xFFE0A100, 0xFFFFFCF8, 0xFFF7EADC, 0x3AD9A273}
    };

    private Theme() {
    }

    public static int id(Context c) {
        try {
            return Math.max(0, Math.min(NAMES.length - 1, Prefs.theme(c)));
        } catch (Throwable t) {
            return 0;
        }
    }

    public static void set(Context c, int id) {
        Prefs.setTheme(c, Math.max(0, Math.min(NAMES.length - 1, id)));
        Ui.clearShapes();
    }

    public static String name(Context c) {
        return NAMES[id(c)];
    }

    private static int[] p(Context c) {
        return LIGHT[id(c)];
    }

    public static int accentFrom(Context c) {
        return p(c)[0];
    }

    public static int accentTo(Context c) {
        return p(c)[1];
    }

    public static int accent(Context c) {
        return p(c)[2];
    }

    public static int accent2(Context c) {
        return p(c)[3];
    }

    /** 强调色的深一档（按下态、链接、深色文字）。 */
    public static int accentDeep(Context c) {
        return mix(p(c)[2], 0xFF000000, Ui.isDark(c) ? 0.05f : 0.18f);
    }

    /** 背景极光：上浅下深的底 + 一层大面积光斑。 */
    public static int bgTop(Context c) {
        return Ui.isDark(c) ? mix(0xFF0C0D14, p(c)[2], 0.10f) : p(c)[4];
    }

    public static int bgBottom(Context c) {
        return Ui.isDark(c) ? mix(0xFF080910, p(c)[2], 0.06f) : p(c)[5];
    }

    public static int blob(Context c) {
        int base = p(c)[6];
        if (!Ui.isDark(c)) return base;
        int a = (base >>> 24) & 0xFF;
        return (Math.min(255, a + 20) << 24) | (base & 0x00FFFFFF);
    }

    /** 玻璃卡底色：白里透一点主题色，切主题时整页的「色调」变了但不影响可读性。 */
    public static int cardTop(Context c) {
        return Ui.isDark(c) ? 0xFF161A20 : 0xFFFFFFFF;
    }

    public static int cardMid(Context c) {
        return Ui.isDark(c) ? 0xFF161A20 : 0xFFFFFFFF;
    }

    public static int cardBottom(Context c) {
        return Ui.isDark(c) ? 0xFF161A20 : 0xFFFFFFFF;
    }

    /** 弹窗底：几乎不透明，避免下层内容透上来；浅/深都混入当前主题色，切配色整套窗口跟着换。 */
    public static int windowBg(Context c) {
        return winBottom(c);
    }

    /** 2.30.469：统一大圆角窗口（弹窗/浮层）卡面 —— 浅色白里混主题色，深色板岩里混主题色。 */
    public static int winTop(Context c) {
        return Ui.isDark(c) ? mix(0xFF1D2229, p(c)[2], 0.12f) : mix(0xFFFFFFFF, p(c)[2], 0.045f);
    }

    public static int winBottom(Context c) {
        return Ui.isDark(c) ? mix(0xFF171C24, p(c)[2], 0.07f) : mix(0xFFFFFFFF, p(c)[5], 0.75f);
    }

    /** 窗口描边：浅色主题色混白，深色白里混主题色。 */
    public static int winStroke(Context c) {
        return Ui.isDark(c) ? withAlpha(mix(0xFFFFFFFF, p(c)[2], 0.45f), 0x33)
                : withAlpha(mix(0xFFFFFFFF, p(c)[2], 0.30f), 0xF0);
    }

    /** 窗口顶部把手 / 半透明小条。 */
    public static int winHandle(Context c) {
        return Ui.isDark(c) ? mix(0xFF2E3846, p(c)[2], 0.38f) : mix(0xFFDBE3EF, p(c)[2], 0.36f);
    }

    /** 窗口内浅底块（圆形关闭钮、输入框、未选行）。 */
    public static int winField(Context c) {
        return Ui.isDark(c) ? mix(0xFF262D38, p(c)[2], 0.18f) : mix(0xFFF1F5F9, p(c)[2], 0.10f);
    }

    public static int winFieldLine(Context c) {
        return Ui.isDark(c) ? mix(0xFF2E3846, p(c)[2], 0.25f) : mix(0xFFE2E8F0, p(c)[2], 0.24f);
    }

    /** 窗口内选中态（选项卡、当前项）：主题色淡底 + 主题色描边 + 主题色深字。 */
    public static int winSelBg(Context c) {
        return Ui.isDark(c) ? mix(0xFF1D2229, p(c)[2], 0.26f) : mix(0xFFFFFFFF, p(c)[2], 0.10f);
    }

    public static int winSelLine(Context c) {
        return withAlpha(p(c)[2], Ui.isDark(c) ? 0xB0 : 0x90);
    }

    public static int winSelInk(Context c) {
        return Ui.isDark(c) ? mix(p(c)[2], 0xFFFFFFFF, 0.38f) : accentDeep(c);
    }

    /** 新图标 / 启动图里的品牌主色（生成资源时对齐用）。 */
    public static int brand(Context c) {
        return p(c)[2];
    }

    /** 给颜色换一个 alpha（0-255）。 */
    public static int withAlpha(int color, int alpha) {
        int a = Math.max(0, Math.min(255, alpha));
        return (a << 24) | (color & 0x00FFFFFF);
    }

    /** 两色线性插值。 */
    public static int mix(int a, int b, float f) {
        f = Math.max(0f, Math.min(1f, f));
        int aa = (a >>> 24) & 0xFF, ar = (a >> 16) & 0xFF, ag = (a >> 8) & 0xFF, ab = a & 0xFF;
        int ba = (b >>> 24) & 0xFF, br = (b >> 16) & 0xFF, bg = (b >> 8) & 0xFF, bb = b & 0xFF;
        int ra = Math.round(aa + (ba - aa) * f);
        int rr = Math.round(ar + (br - ar) * f);
        int rg = Math.round(ag + (bg - ag) * f);
        int rb = Math.round(ab + (bb - ab) * f);
        return (ra << 24) | (rr << 16) | (rg << 8) | rb;
    }

    /**
     * 把旧代码里写死的品牌蓝映射到当前主题。
     * 只认「明显的蓝 / 紫」，红（重点关注）、绿（成功 / 机器人）、灰一律不动，语义色不能被主题吃掉。
     */
    public static int map(Context c, int color) {
        int id = id(c);
        if (id == 0) return color;
        switch (color) {
            case 0xFF5B93F8:
            case 0xFF8EC5FF:
            case 0xFF8FD7FF:
            case 0xFFC6DBFF:
            case 0xFFBFE6FF:
            case 0xFFB79BFF:
            case 0xFFC4A7FF:
                return accentFrom(c);
            case 0xFF3B7BF6:
            case 0xFF3C8DF5:
            case 0xFF2C7BE5:
            case 0xFF3AA6EE:
            case 0xFF4EA8FF:
            case 0xFF7B5CE5:
            case 0xFF7C6BF0:
                return accentTo(c);
            case 0xFF6FB6FF:
            case 0xFF2C86E0:
                return accent(c);
            case 0xFF2FBFA0:
            case 0xFF57D9A3:
            case 0xFF16A06B:
                return accent2(c);
            default:
                return color;
        }
    }


    /**
     * 把 XML 里写死的 @color/accent 系颜色就地换成当前主题色。
     * （XML 属性没法在运行时改，只能 setContentView 之后遍历一遍视图树。）
     */
    public static void tint(android.app.Activity a) {
        if (a == null || id(a) == 0) return;
        View root = a.findViewById(android.R.id.content);
        if (root != null) tint(root);
    }

    private static void tint(View v) {
        if (v == null) return;
        try {
            if (v instanceof TextView) {
                TextView tv = (TextView) v;
                int tc = tv.getCurrentTextColor();
                int mapped = map(v.getContext(), tc);
                if (mapped != tc) tv.setTextColor(mapped);
                ColorStateList hint = tv.getHintTextColors();
                if (hint != null && hint.isStateful()) { /* 提示色一般是灰，不动 */ }
            }
            if (v instanceof ImageView) {
                ImageView iv = (ImageView) v;
                ColorStateList t = iv.getImageTintList();
                if (t != null && !t.isStateful()) {
                    int c = t.getDefaultColor();
                    int mapped = map(v.getContext(), c);
                    if (mapped != c) iv.setImageTintList(ColorStateList.valueOf(mapped));
                }
            }
            android.graphics.drawable.Drawable bg = v.getBackground();
            if (bg instanceof GradientDrawable) {
                GradientDrawable gd = (GradientDrawable) bg;
                try {
                    int sc = gd.getColor() == null ? 0 : gd.getColor().getDefaultColor();
                    int mapped = map(v.getContext(), sc);
                    if (mapped != sc) gd.setColor(mapped);
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        if (v instanceof ViewGroup) {
            ViewGroup g = (ViewGroup) v;
            for (int i = 0; i < g.getChildCount(); i++) tint(g.getChildAt(i));
        }
    }


    /** 主题预览用的两段色。 */
    public static int[] preview(int index) {
        int i = Math.max(0, Math.min(NAMES.length - 1, index));
        return new int[]{LIGHT[i][0], LIGHT[i][1], LIGHT[i][2]};
    }

    /** 深色文字在主题色上是否要反白（浅色主题用白字，深色主题也用白字，这里留个口子）。 */
    public static int onAccent(Context c) {
        return Color.WHITE;
    }
}
