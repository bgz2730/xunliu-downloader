package com.xunliu.downloader;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Color;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.webkit.WebChromeClient;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.ProgressBar;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;

/** 站内浏览：作者的 GitHub 主页、Discussions / Issues 都在应用内打开，不跳出 App。 */
public class WebActivity extends AppCompatActivity {

    public static final String EXTRA_URL = "url";
    /** 用电脑版 UA 打开（只影响本页面，不改全局 WebView 设置）。 */
    public static final String EXTRA_DESKTOP = "desktop";
    public static final String EXTRA_TITLE = "title";

    private WebView web;
    private ProgressBar bar2;
    private TextView hint;
    private String home;

    public static void open(AppCompatActivity from, String url, String title) {
        open(from, url, title, false);
    }

    /**
     * @param desktop true 时用电脑版 UA 打开：Gitee 的仓库概览页在手机 UA 下会被折叠成窄条，
     *                桌面 UA 才给完整的两栏（文件列表 + 右侧信息），「下载ZIP」按钮也在。
     */
    public static void open(AppCompatActivity from, String url, String title, boolean desktop) {
        Intent i = new Intent(from, WebActivity.class);
        i.putExtra(EXTRA_URL, url);
        i.putExtra(EXTRA_TITLE, title);
        i.putExtra(EXTRA_DESKTOP, desktop);
        from.startActivity(i);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        if (!Auth.gate(this)) return;
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        setContentView(R.layout.activity_web);
        Backdrop.install(this);
        Ui.bars(this, Prefs.dark(this));

        String url = getIntent().getStringExtra(EXTRA_URL);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (TextUtils.isEmpty(url)) {
            finish();
            return;
        }
        home = url;

        ((TextView) findViewById(R.id.title)).setText(
                TextUtils.isEmpty(title) ? "站内浏览" : title);
        findViewById(R.id.bar).setBackground(Ui.glass(this, 18f));
        final View bar = findViewById(R.id.bar);
        bar.post(new Runnable() {
            @Override
            public void run() {
                androidx.core.graphics.Insets in = ViewCompat.getRootWindowInsets(bar) == null ? null
                        : ViewCompat.getRootWindowInsets(bar).getInsets(
                        androidx.core.view.WindowInsetsCompat.Type.systemBars()
                                | androidx.core.view.WindowInsetsCompat.Type.displayCutout());
                if (in != null) bar.setPadding(Ui.dp(WebActivity.this, 14), in.top + Ui.dp(WebActivity.this, 6),
                        Ui.dp(WebActivity.this, 14), Ui.dp(WebActivity.this, 6));
            }
        });

        bar2 = findViewById(R.id.bar2);
        hint = findViewById(R.id.hint);
        web = findViewById(R.id.web);
        web.setBackgroundColor(Ui.isDark(this) ? Color.parseColor("#0E1116")
                : Color.parseColor("#FFFFFF"));

        WebSettings st = web.getSettings();
        st.setJavaScriptEnabled(true);
        st.setDomStorageEnabled(true);
        st.setLoadWithOverviewMode(true);
        st.setUseWideViewPort(true);
        st.setBuiltInZoomControls(true);
        if (getIntent().getBooleanExtra(EXTRA_DESKTOP, false)) {
            // 电脑版 UA：Gitee 送完整页面，「下载ZIP」「克隆」这类入口才出得来
            st.setUserAgentString("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 "
                    + "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36");
            st.setUseWideViewPort(true);
            st.setLoadWithOverviewMode(true);
            st.setSupportZoom(true);
            st.setBuiltInZoomControls(true);
            st.setDisplayZoomControls(false);
        }
        st.setDisplayZoomControls(false);
        st.setCacheMode(WebSettings.LOAD_DEFAULT);

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int p) {
                bar2.setProgress(p);
                bar2.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
            }
        });
        // 网页里点「下载ZIP」「下载附件」时 WebView 默认什么都不做（没有监听器）；
        // 交给自带下载器，带上 CookieManager 里的登录态（DownloadEngine 只对 gitee.com 附加 Cookie）。
        web.setDownloadListener(new android.webkit.DownloadListener() {
            @Override
            public void onDownloadStart(String url, String ua, String cd, String mime, long len) {
                if (url == null || !url.startsWith("http")) return;
                try {
                    Task t = DownloadEngine.get(WebActivity.this).addTask(url);
                    Tip.show(WebActivity.this, t == null ? "这条链接下不了" : "已加入下载任务");
                } catch (Throwable e) {
                    Tip.show(WebActivity.this, "加入下载失败：" + e.getMessage());
                }
            }
        });

        web.setWebViewClient(new WebViewClient() {
            @Override
            public boolean shouldOverrideUrlLoading(WebView v, String u) {
                // 站内继续浏览，不弹浏览器
                v.loadUrl(u);
                return true;
            }

            @Override
            public void onPageFinished(WebView v, String u) {
                bar2.setVisibility(View.GONE);
                hint.setVisibility(View.GONE);
            }

            @Override
            public void onReceivedError(WebView v, int code, String desc, String failingUrl) {
                // 直连失败时用国内中转再试一次。
                // 只对 GitHub 这么做：Mirrors 的前缀是给 github.com 做的，套到 Gitee 上只会把
                // 一个本来就打不开的页面换成另一个更打不开的地址。
                if (home == null || !home.contains("github.com")) {
                    hint.setVisibility(View.VISIBLE);
                    hint.setText("页面没加载出来（" + desc + "）· 可点右上角「浏览器」打开");
                    return;
                }
                java.util.List<String> lines = Mirrors.candidates(home, true);
                for (String line : lines) {
                    if (!line.equals(failingUrl) && !line.equals(home)) {
                        hint.setVisibility(View.VISIBLE);
                        hint.setText("直连不稳定，正在切国内线路…");
                        v.loadUrl(line);
                        return;
                    }
                }
                hint.setVisibility(View.VISIBLE);
                hint.setText("页面没加载出来（" + desc + "）· 可点右上角「浏览器」打开");
            }
        });

        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (web != null && web.canGoBack()) web.goBack();
                else finish();
            }
        });
        findViewById(R.id.openOuter).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(
                            web == null ? home : web.getUrl())));
                } catch (Exception ignored) {
                    Tip.show(WebActivity.this, "没有可用的浏览器");
                }
            }
        });

        hint.setVisibility(View.VISIBLE);
        hint.setText("正在打开 " + Fmt.host(url) + " …");
        web.loadUrl(url);
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        try {
            if (web != null) {
                web.loadUrl("about:blank");
                web.destroy();
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
