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
    public static final String EXTRA_TITLE = "title";

    private WebView web;
    private ProgressBar bar2;
    private TextView hint;
    private String home;

    public static void open(AppCompatActivity from, String url, String title) {
        Intent i = new Intent(from, WebActivity.class);
        i.putExtra(EXTRA_URL, url);
        i.putExtra(EXTRA_TITLE, title);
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
        st.setDisplayZoomControls(false);
        st.setCacheMode(WebSettings.LOAD_DEFAULT);

        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onProgressChanged(WebView v, int p) {
                bar2.setProgress(p);
                bar2.setVisibility(p >= 100 ? View.GONE : View.VISIBLE);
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
                // 直连失败时用国内中转再试一次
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
