package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * 「TA 的 GitHub 主页」小窗。
 * <p>
 * 以前这个按钮会再压一层全屏 Activity 甚至跳到系统浏览器，用户看完得一路返回。
 * 现在点开就是当前页面上一张底部浮起的圆角卡（和讨论区同一个视觉），
 * 里面直接嵌 GitHub 主页，站内左右滑动返回、点外面就关，完全不离开这个软件。
 */
final class ProfileSheet {

    private ProfileSheet() {
    }

    /**
     * 2.30.338：作者 GitHub 主页是一枚能嵌进别人卡里的 View —— 外卡（宽度/圆角/描边/把手）不动，
     * 只是卡里的内容从作者页换成了网页。skin=false 不画自己的卡皮和那根把手，外层已经有一份了。
     */
    static final class Embed {
        View view;
        WebView web;

        boolean goBack() {
            try {
                return web != null && web.canGoBack();
            } catch (Throwable t) {
                return false;
            }
        }

        void destroy() {
            try {
                if (web != null) {
                    web.stopLoading();
                    web.destroy();
                }
            } catch (Throwable ignored) {
            }
            web = null;
        }
    }

    static Embed build(final Activity a, final String login, final String avatar,
                       final Runnable onClose) {
        return build(a, login, avatar, onClose, false);
    }

    static Embed build(final Activity a, final String login, final String avatar,
                       final Runnable onClose, final boolean skin) {
        if (a == null || a.isFinishing()) return null;
        final String who = login == null ? "" : login.trim();
        if (who.isEmpty()) return null;
        final String url = "https://github.com/" + who;

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        if (skin) {
            // 2.30.219：照稿换 32dp 圆角白卡 + 1.5px 淡紫描边，内边距交给各段自己给
            GradientDrawable cardBg = new GradientDrawable();
            cardBg.setShape(GradientDrawable.RECTANGLE);
            cardBg.setCornerRadius(Ui.dp(a, SheetKit.R));
            cardBg.setColor(Theme.winTop(a));
            cardBg.setStroke(Math.max(1, Ui.dp(a, 1.5f)), Theme.winStroke(a));
            card.setBackground(cardBg);
            card.setClipToOutline(true);
            card.setPadding(0, 0, 0, 0);

            // 把手
            View grip = new View(a);
            GradientDrawable gg = new GradientDrawable();
            gg.setShape(GradientDrawable.RECTANGLE);
            gg.setCornerRadius(Ui.dp(a, 99));
            gg.setColor(Theme.winHandle(a));
            grip.setBackground(gg);
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(Ui.dp(a, 40), Ui.dp(a, 4));
            glp.gravity = Gravity.CENTER_HORIZONTAL;
            glp.topMargin = Ui.dp(a, 10);
            glp.bottomMargin = Ui.dp(a, 4);
            card.addView(grip, glp);
        } else {
            card.setPadding(0, 0, 0, 0);
        }

        // 头部：44dp 方角头像 + 18sp 名字 + 12sp 副行 + 32dp 圆 ✕（稿 .header）
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(a, 20), Ui.dp(a, 10), Ui.dp(a, 20), Ui.dp(a, 14));
        card.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout ava = new FrameLayout(a);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(a, 44), Ui.dp(a, 44));
        alp.rightMargin = Ui.dp(a, 12);
        head.addView(ava, alp);
        avatarInto(ava, avatar, who);

        LinearLayout texts = new LinearLayout(a);
        texts.setOrientation(LinearLayout.VERTICAL);
        head.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(a);
        title.setText("@" + who);
        title.setTextSize(18f);
        title.setTextColor(0xFF1B1630);
        title.setIncludeFontPadding(false);
        title.getPaint().setFakeBoldText(true);
        texts.addView(title);

        TextView sub = new TextView(a);
        sub.setText("GitHub 主页 · 站内浏览");
        sub.setTextSize(12f);
        sub.setTextColor(0xFF7C7492);
        sub.setPadding(0, Ui.dp(a, 2), 0, 0);
        texts.addView(sub);

        TextView close = new TextView(a);
        close.setText("✕");
        close.setTextSize(15f);
        close.setGravity(Gravity.CENTER);
        close.setIncludeFontPadding(false);
        close.setTextColor(0xFF6E6390);
        GradientDrawable closeBg = new GradientDrawable();
        closeBg.setShape(GradientDrawable.OVAL);
        closeBg.setColor(0xFFF5F2FF);
        close.setBackground(closeBg);
        head.addView(close, new LinearLayout.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (onClose != null) onClose.run();
            }
        });

        // 头部下的 1px 分隔（稿：border-bottom #F2EFFA）
        View headLine = new View(a);
        headLine.setBackgroundColor(0xFFF2EFFA);
        card.addView(headLine, new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(a, 1))));

        // 网页本体：稿的「窗框」结构 —— 18dp 圆角淡紫框 + 40dp 地址栏 + 网页
        LinearLayout frame = new LinearLayout(a);
        frame.setOrientation(LinearLayout.VERTICAL);
        GradientDrawable frameBg = new GradientDrawable();
        frameBg.setShape(GradientDrawable.RECTANGLE);
        frameBg.setCornerRadius(Ui.dp(a, 18));
        frameBg.setColor(0xFFF8F7FC);
        frameBg.setStroke(Math.max(1, Ui.dp(a, 1.5f)), 0xFFE8E2FA);
        frame.setBackground(frameBg);
        frame.setClipToOutline(true);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, 0, 1f);
        blp.topMargin = Ui.dp(a, 12);
        blp.leftMargin = Ui.dp(a, 16);
        blp.rightMargin = Ui.dp(a, 16);
        card.addView(frame, blp);

        // 地址栏：三个圆点 + 白底 pill（稿 .url-bar / .url-pill）
        LinearLayout urlBar = new LinearLayout(a);
        urlBar.setOrientation(LinearLayout.HORIZONTAL);
        urlBar.setGravity(Gravity.CENTER_VERTICAL);
        urlBar.setBackgroundColor(0xFFF1EEFC);
        urlBar.setPadding(Ui.dp(a, 12), 0, Ui.dp(a, 12), 0);
        frame.addView(urlBar, new LinearLayout.LayoutParams(-1, Ui.dp(a, 40)));

        LinearLayout dots = new LinearLayout(a);
        dots.setOrientation(LinearLayout.HORIZONTAL);
        dots.setGravity(Gravity.CENTER_VERTICAL);
        for (int k = 0; k < 3; k++) {
            View dot = new View(a);
            GradientDrawable dg = new GradientDrawable();
            dg.setShape(GradientDrawable.OVAL);
            dg.setColor(0xFFD6CEF0);
            dot.setBackground(dg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(a, 8), Ui.dp(a, 8));
            if (k > 0) dlp.leftMargin = Ui.dp(a, 5);
            dots.addView(dot, dlp);
        }
        LinearLayout.LayoutParams dotsLp = new LinearLayout.LayoutParams(-2, -2);
        dotsLp.rightMargin = Ui.dp(a, 8);
        urlBar.addView(dots, dotsLp);

        TextView pill = new TextView(a);
        pill.setText("🔒 github.com/" + who);
        pill.setTextSize(11.5f);
        pill.setSingleLine(true);
        pill.setEllipsize(TextUtils.TruncateAt.END);
        pill.setTextColor(0xFF6E6685);
        GradientDrawable pillBg = new GradientDrawable();
        pillBg.setShape(GradientDrawable.RECTANGLE);
        pillBg.setCornerRadius(Ui.dp(a, 10));
        pillBg.setColor(0xFFFFFFFF);
        pillBg.setStroke(Math.max(1, Ui.dp(a, 1)), 0xFFE4DDF8);
        pill.setBackground(pillBg);
        pill.setPadding(Ui.dp(a, 10), Ui.dp(a, 5), Ui.dp(a, 10), Ui.dp(a, 5));
        urlBar.addView(pill, new LinearLayout.LayoutParams(0, -2, 1f));

        FrameLayout box = new FrameLayout(a);
        frame.addView(box, new LinearLayout.LayoutParams(-1, 0, 1f));

        // 2.30.145：系统 WebView 被停用（三星省电模式 / 用户手动停用 Android System WebView）时，
        // new WebView 这一下就抛 —— 直接降级成浏览器打开，不把弹窗带崩。
        WebView madeWeb;
        try {
            madeWeb = new WebView(a);
        } catch (Throwable e) {
            Tip.show(a, "系统 WebView 用不了，已改用浏览器打开");
            try {
                a.startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                        android.net.Uri.parse(url)));
            } catch (Throwable ignored) {
            }
            if (onClose != null) onClose.run();
            return null;
        }
        final WebView web = madeWeb;
        web.setBackgroundColor(Color.TRANSPARENT);
        try {
            WebSettings s = web.getSettings();
            s.setJavaScriptEnabled(true);
            s.setDomStorageEnabled(true);
            s.setLoadWithOverviewMode(true);
            s.setUseWideViewPort(true);
            s.setBuiltInZoomControls(false);
            s.setDisplayZoomControls(false);
            s.setCacheMode(WebSettings.LOAD_DEFAULT);
        } catch (Throwable ignored) {
        }
        web.setWebViewClient(new WebViewClient() {
            // 2.30.419：渲染进程阵亡时不连带杀 App（不写这个方法 = 整包闪退，且无堆栈可查）
            @Override
            public boolean onRenderProcessGone(android.webkit.WebView v,
                                               android.webkit.RenderProcessGoneDetail d) {
                return WebSafe.gone(v);
            }

            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String u) {
                if (u == null) return false;
                // 2.30.340：以前这里两个分支都 return false，什么链接都往小窗里塞。
                // 小窗没有地址栏可以退回去，点到站外（TG、Twitter、外链下载页）就卡死在别人的站里，
                // 按返回也只会关掉整个窗。现在只放行动白名单，其余交系统浏览器。
                if (u.startsWith("https://github.com/")
                        || u.startsWith("https://gist.github.com/")
                        || u.startsWith("https://help.github.com/")
                        || u.startsWith("https://avatars.githubusercontent.com/")
                        || u.startsWith("https://user-images.githubusercontent.com/")) {
                    return false;
                }
                try {
                    a.startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(u)));
                } catch (Throwable ignored) {
                    Tip.show(a, "这个链接打不开");
                }
                return true;
            }
        });
        box.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        web.loadUrl(url);

        // 底部双钮（稿：46px 高、14dp 圆角；左浅紫、右渐变）
        LinearLayout foot = new LinearLayout(a);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setPadding(Ui.dp(a, 16), Ui.dp(a, 12), Ui.dp(a, 16), Ui.dp(a, 18));
        card.addView(foot, new LinearLayout.LayoutParams(-1, -2));

        TextView copy = new TextView(a);
        copy.setText("🔗 复制主页链接");
        copy.setTextSize(13.5f);
        copy.setGravity(Gravity.CENTER);
        copy.setIncludeFontPadding(false);
        copy.getPaint().setFakeBoldText(true);
        copy.setTextColor(0xFF6C4DFF);
        GradientDrawable copyBg = new GradientDrawable();
        copyBg.setShape(GradientDrawable.RECTANGLE);
        copyBg.setCornerRadius(Ui.dp(a, 14));
        copyBg.setColor(0xFFF5F3FF);
        copyBg.setStroke(Math.max(1, Ui.dp(a, 1.5f)), 0xFFE2DAFF);
        copy.setBackground(copyBg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1f);
        clp.rightMargin = Ui.dp(a, 10);
        foot.addView(copy, clp);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    android.content.ClipboardManager cm = (android.content.ClipboardManager)
                            a.getSystemService(Activity.CLIPBOARD_SERVICE);
                    cm.setPrimaryClip(android.content.ClipData.newPlainText("GitHub", url));
                    Toast.makeText(a, "主页链接已复制", Toast.LENGTH_SHORT).show();
                } catch (Throwable ignored) {
                }
            }
        });

        TextView out = new TextView(a);
        out.setText("🌐 浏览器打开");
        out.setTextSize(13.5f);
        out.setGravity(Gravity.CENTER);
        out.setIncludeFontPadding(false);
        out.getPaint().setFakeBoldText(true);
        out.setTextColor(Color.WHITE);
        out.setBackground(Ui.gradient(a, 14f, 0xFF7C5CFF, 0xFF9C7DFF));
        Ui.elev(out, 3);
        foot.addView(out, new LinearLayout.LayoutParams(0, Ui.dp(a, 44), 1f));
        out.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    Intent i = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
                    a.startActivity(i);
                } catch (Throwable t) {
                    Toast.makeText(a, "没有可用的浏览器", Toast.LENGTH_SHORT).show();
                }
            }
        });

        Embed em = new Embed();
        em.view = card;
        em.web = web;
        return em;
    }

    /**
     * 独立弹窗版（从消息页等别处调用）。窗口尺寸仍跟作者卡同一份数据，只是走 Dialog 承载。
     */
    static void open(final Activity a, String login, String avatar) {
        if (a == null || a.isFinishing()) return;
        final Dialog d = new SheetDialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        final Embed em = build(a, login, avatar, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        }, true);
        if (em == null || em.view == null) return;
        d.setContentView(em.view);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.45f;
            lp.gravity = Gravity.BOTTOM;
            int margin = Ui.dp(a, 12);
            lp.width = a.getResources().getDisplayMetrics().widthPixels - margin * 2;
            lp.height = (int) (Ui.usableHeight(a) * 0.86f);
            lp.y = Ui.dp(a, 12);
            w.setAttributes(lp);
            w.setWindowAnimations(R.style.SheetAnim);
        }
        // 2.30.340：窗里点进仓库/issue 之后，按返回先退网页，退到底了才关窗 —— 以前一按就整窗没了
        d.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            @Override
            public boolean onKey(android.content.DialogInterface di, int code, android.view.KeyEvent e) {
                if (code == android.view.KeyEvent.KEYCODE_BACK
                        && e.getAction() == android.view.KeyEvent.ACTION_UP
                        && em.goBack()) {
                    try {
                        em.web.goBack();
                    } catch (Throwable ignored) {
                    }
                    return true;
                }
                return false;
            }
        });
        d.setCanceledOnTouchOutside(true);
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface di) {
                em.destroy();
            }
        });
        Ui.showSafe(d);
    }

    private static void avatarInto(final FrameLayout box, String url, final String name) {
        if (box == null) return;
        box.removeAllViews();
        TextView letter = new TextView(box.getContext());
        String t = TextUtils.isEmpty(name) ? "G" : name.substring(0, 1).toUpperCase();
        letter.setText(t);
        letter.setTextSize(18f);
        letter.setIncludeFontPadding(false);
        letter.setTextColor(0xFFFFFFFF);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(Gravity.CENTER);
        // 稿 header 头像是 14dp 圆角方块 + 渐变底
        letter.setBackground(Ui.gradient(box.getContext(), 14f,
                Theme.accentFrom(box.getContext()), Theme.accentTo(box.getContext())));
        box.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        if (TextUtils.isEmpty(url)) return;
        Bitmap bmp = ImageLoader.cached(url);
        if (bmp != null) {
            put(box, bmp);
            return;
        }
        ImageLoader.load(url, new ImageLoader.Callback() {
            @Override
            public void onLoaded(Bitmap b) {
                // 2.30.340：窗已经关了 / 已经被真图占住，就别再往里塞一层
                if (b == null || !box.isAttachedToWindow() || box.getChildCount() > 1) return;
                put(box, b);
            }
        });
    }

    private static void put(FrameLayout box, Bitmap bmp) {
        ImageView iv = new ImageView(box.getContext());
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        android.app.Activity act = box.getContext() instanceof android.app.Activity
                ? (android.app.Activity) box.getContext() : null;
        if (act != null) {
            androidx.core.graphics.drawable.RoundedBitmapDrawable d =
                    androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(
                            act.getResources(), bmp);
            d.setCornerRadius(Ui.dp(act, 14));
            d.setAntiAlias(true);
            iv.setImageDrawable(d);
        } else {
            iv.setImageBitmap(bmp);
        }
        box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
    }
}
