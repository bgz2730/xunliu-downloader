package com.xunliu.downloader;

import android.app.Activity;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.graphics.Color;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.webkit.CookieManager;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * 在软件内获取 GitHub 令牌：不跳浏览器，直接在这里登录 GitHub、生成 Token，
 * 生成后点右上「读取剪贴板」就把令牌存进本机，验证通过自动回首页。
 */
public class TokenWebActivity extends Activity {

    public static final String EXTRA_SCOPE = "scope";

    private WebView web;
    private TextView status;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Ui.bars(this, false);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setBackgroundColor(Ui.isDark(this) ? 0xFF0E0F12 : 0xFFF6F8FC);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(Ui.dp(this, 14), Ui.dp(this, 10), Ui.dp(this, 10), Ui.dp(this, 8));

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(24f);
        back.setTextColor(Ui.textPrimary(this));
        back.setPadding(Ui.dp(this, 6), 0, Ui.dp(this, 12), 0);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back);

        TextView title = new TextView(this);
        title.setText("获取 GitHub 令牌");
        title.setTextSize(15f);
        title.setTextColor(Ui.textPrimary(this));
        title.getPaint().setFakeBoldText(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        bar.addView(title);

        TextView grab = new TextView(this);
        grab.setText("读取剪贴板");
        grab.setTextSize(11.5f);
        grab.setTextColor(Color.WHITE);
        grab.setPadding(Ui.dp(this, 12), Ui.dp(this, 6), Ui.dp(this, 12), Ui.dp(this, 6));
        grab.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        grab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                grabToken();
            }
        });
        bar.addView(grab);
        col.addView(bar);

        status = new TextView(this);
        status.setText("已经登录过的账号会保持登录 · 勾选 repo 即可，生成后复制令牌，点右上「读取剪贴板」");
        status.setTextSize(10f);
        status.setTextColor(Ui.textTertiary(this));
        status.setPadding(Ui.dp(this, 16), 0, Ui.dp(this, 16), Ui.dp(this, 8));
        col.addView(status);

        // 2.30.65：有些机型 WebView 被禁用/被精简（鸿蒙、极简 ROM、系统 WebView 未更新），
        // 直接 new WebView 会抛异常把整页带崩。这里降级成「用浏览器打开 + 读剪贴板」。
        String scope = getIntent().getStringExtra(EXTRA_SCOPE);
        if (scope == null || scope.trim().isEmpty()) scope = "repo,workflow";
        final String url = "https://github.com/settings/tokens/new?scopes=" + scope
                + "&description=" + android.net.Uri.encode("迅流下载 令牌");

        boolean webOk = false;
        try {
            web = new WebView(this);
            WebSettings ws = web.getSettings();
            ws.setJavaScriptEnabled(true);
            ws.setDomStorageEnabled(true);
            ws.setLoadWithOverviewMode(true);
            ws.setUseWideViewPort(true);
            ws.setBuiltInZoomControls(false);
            WebView.setWebContentsDebuggingEnabled(false);
            CookieManager cm = CookieManager.getInstance();
            cm.setAcceptCookie(true);
            cm.setAcceptThirdPartyCookies(web, true);
            web.setWebViewClient(new WebViewClient() {
            // 2.30.419：渲染进程阵亡不连带杀 App
            @Override
            public boolean onRenderProcessGone(android.webkit.WebView v,
                                               android.webkit.RenderProcessGoneDetail d) {
                return WebSafe.gone(v);
            }
        });
            web.setWebChromeClient(new WebChromeClient());
            web.loadUrl(url);
            webOk = true;
        } catch (Throwable e) {
            try {
                if (web != null) web.destroy();
            } catch (Throwable ignored) {
            }
            web = null;
        }

        if (webOk && web != null) {
            FrameLayout holder = new FrameLayout(this);
            holder.setPadding(Ui.dp(this, 8), 0, Ui.dp(this, 8), Ui.dp(this, 8));
            holder.addView(web, new FrameLayout.LayoutParams(-1, -1));
            col.addView(holder, new LinearLayout.LayoutParams(-1, 0, 1f));
        } else {
            status.setText("这台机器的 WebView 用不了（被系统禁用或没装好）。改用下面的办法："
                    + "\n1) 点「用浏览器打开」，在浏览器里生成令牌"
                    + "\n2) 回来把令牌复制到剪贴板"
                    + "\n3) 点右上角「读取剪贴板」");
            TextView open = new TextView(this);
            open.setText("用浏览器打开令牌页");
            open.setTextSize(14f);
            open.setGravity(android.view.Gravity.CENTER);
            open.setPadding(0, Ui.dp(this, 16), 0, Ui.dp(this, 16));
            open.setTextColor(Ui.col(this, R.color.accent));
            open.setBackground(Ui.subtle(this, Ui.R_BTN));
            open.setOnClickListener(new android.view.View.OnClickListener() {
                @Override
                public void onClick(android.view.View v) {
                    try {
                        startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(url)));
                    } catch (Throwable e) {
                        status.setText("连浏览器都没有可用的？把地址手动拷出去：" + url);
                    }
                }
            });
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, -2);
            olp.topMargin = Ui.dp(this, 10);
            col.addView(open, olp);
        }

        setContentView(col);
    }

    /** 从剪贴板取令牌，验证通过就存下来关页面。 */
    private void grabToken() {
        try {
            ClipboardManager cp = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            ClipData d = cp.getPrimaryClip();
            String t = d == null || d.getItemCount() == 0 ? null : d.getItemAt(0).coerceToText(this).toString();
            t = t == null ? "" : t.trim();
            if (t.isEmpty()) {
                status.setText("剪贴板里没有内容 · 先在页面上点「复制」把令牌复制下来");
                return;
            }
            status.setText("正在验证令牌…");
            final String token = t;
            GithubApi.verify(this, token, new GithubApi.Callback<String>() {
                @Override
                public void onResult(String login, String error) {
                    if (login == null || login.trim().isEmpty()) {
                        status.setText("这个令牌用不了：" + (error == null ? "验证失败" : error));
                        return;
                    }
                    GithubApi.saveToken(TokenWebActivity.this, token, login.trim());
                    UpdateWatch.forceNext();
                    Tip.show(TokenWebActivity.this, "已登录 @" + login.trim() + "，额度升到 5000 次/小时");
                    setResult(RESULT_OK);
                    finish();
                }
            });
        } catch (Throwable e) {
            status.setText("读取剪贴板失败：" + e);
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) {
            web.goBack();
        } else {
            super.onBackPressed();
        }
    }

    @Override
    protected void onDestroy() {
        try {
            if (web != null) {
                // 登录页会加载 GitHub 的整套 CSS/JS/图片，缓存全落进 app_webview；
                // 这个页面只用来取一次 token，退出时把网页缓存一起清掉，不留几十兆垃圾
                try {
                    web.clearCache(true);
                } catch (Throwable ignored) {
                }
                web.stopLoading();
                web.destroy();
                web = null;
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
