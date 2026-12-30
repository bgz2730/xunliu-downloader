package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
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

    static void open(final Activity a, String login, String avatar) {
        if (a == null || a.isFinishing()) return;
        final String who = login == null ? "" : login.trim();
        if (who.isEmpty()) return;
        final String url = "https://github.com/" + who;

        final Dialog d = new Dialog(a);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(a);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.sheetBg(a, Ui.R_CARD));
        card.setClipToOutline(true);
        int p = Ui.dp(a, 14);
        card.setPadding(p, Ui.dp(a, 10), p, Ui.dp(a, 10));

        // 把手
        View grip = new View(a);
        grip.setBackground(Ui.subtle(a, Ui.R_BTN));
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(Ui.dp(a, 34), Ui.dp(a, 4));
        glp.gravity = Gravity.CENTER_HORIZONTAL;
        glp.bottomMargin = Ui.dp(a, 8);
        card.addView(grip, glp);

        // 头部：头像 + 名字 + 关闭
        LinearLayout head = new LinearLayout(a);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(head, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        FrameLayout ava = new FrameLayout(a);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(a, 32), Ui.dp(a, 32));
        alp.rightMargin = Ui.dp(a, 10);
        head.addView(ava, alp);
        avatarInto(ava, avatar, who);

        LinearLayout texts = new LinearLayout(a);
        texts.setOrientation(LinearLayout.VERTICAL);
        head.addView(texts, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView title = new TextView(a);
        title.setText("@" + who);
        title.setTextSize(14f);
        title.setTextColor(Ui.textPrimary(a));
        title.getPaint().setFakeBoldText(true);
        texts.addView(title);

        TextView sub = new TextView(a);
        sub.setText("GitHub 主页 · 站内浏览");
        sub.setTextSize(10f);
        sub.setTextColor(Ui.textTertiary(a));
        texts.addView(sub);

        TextView close = new TextView(a);
        close.setText("✕");
        close.setTextSize(13f);
        close.setGravity(Gravity.CENTER);
        close.setTextColor(Ui.textSecondary(a));
        close.setBackground(Ui.subtle(a, Ui.R_BTN));
        head.addView(close, new LinearLayout.LayoutParams(Ui.dp(a, 30), Ui.dp(a, 30)));
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        // 网页本体
        FrameLayout box = new FrameLayout(a);
        box.setBackground(Ui.subtle(a, Ui.R_BTN));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f);
        blp.topMargin = Ui.dp(a, 10);
        card.addView(box, blp);

        final WebView web = new WebView(a);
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
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String u) {
                if (u != null && u.startsWith("https://github.com/")) return false;
                // 站外链接也不再甩给浏览器，留在小窗里看完
                return false;
            }

            @Override
            public void onPageStarted(WebView v, String u, Bitmap f) {
                super.onPageStarted(v, u, f);
            }
        });
        box.addView(web, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        View loading = new View(a);
        loading.setBackgroundColor(Color.TRANSPARENT);
        box.addView(loading, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        loading.setOnClickListener(null);

        web.loadUrl(url);

        // 底部：复制链接 / 外部打开（备用，不是默认路径）
        LinearLayout foot = new LinearLayout(a);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        flp.topMargin = Ui.dp(a, 8);
        card.addView(foot, flp);

        TextView copy = new TextView(a);
        copy.setText("复制主页链接");
        copy.setTextSize(11.5f);
        copy.setGravity(Gravity.CENTER);
        copy.setTextColor(Ui.textSecondary(a));
        copy.setBackground(Ui.subtle(a, Ui.R_BTN));
        copy.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
        clp.rightMargin = Ui.dp(a, 8);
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
        out.setText("浏览器打开");
        out.setTextSize(11.5f);
        out.setGravity(Gravity.CENTER);
        out.setTextColor(Ui.textSecondary(a));
        out.setBackground(Ui.subtle(a, Ui.R_BTN));
        out.setPadding(0, Ui.dp(a, 10), 0, Ui.dp(a, 10));
        foot.addView(out, new LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f));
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

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.45f;
            lp.gravity = Gravity.BOTTOM;
            int margin = Ui.dp(a, 12);
            lp.width = a.getResources().getDisplayMetrics().widthPixels - margin * 2;
            lp.height = (int) (a.getResources().getDisplayMetrics().heightPixels * 0.86f);
            lp.y = Ui.dp(a, 12);
            w.setAttributes(lp);
            w.setWindowAnimations(R.style.SheetAnim);
        }
        d.setCanceledOnTouchOutside(true);
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface di) {
                try {
                    web.stopLoading();
                    web.destroy();
                } catch (Throwable ignored) {
                }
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
        letter.setTextSize(13f);
        letter.setTextColor(0xFFFFFFFF);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(Gravity.CENTER);
        letter.setBackground(Ui.gradient(box.getContext(), 999f, 0xFFC6DBFF, 0xFF3B7BF6));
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
                if (b != null) put(box, b);
            }
        });
    }

    private static void put(FrameLayout box, Bitmap bmp) {
        ImageView iv = new ImageView(box.getContext());
        iv.setScaleType(ImageView.ScaleType.CENTER_CROP);
        iv.setImageBitmap(bmp);
        box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
    }
}
