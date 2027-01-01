package com.xunliu.downloader;

import android.annotation.SuppressLint;
import android.graphics.Color;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.webkit.CookieManager;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

/**
 * 网易云账号登录（2.30.392）。
 *
 * <p>不走扫码：网易云网页登录页在 WebView 里能正常出，登录成功 SnackBar 之前
 * {@code music.163.com} 域下就会落下 {@code MUSIC_U}。所以这里的做法是
 * 「内置 WebView 打开官网登录页 + 每 1.2 秒读一次 Cookie」，读到 {@code MUSIC_U=} 就存盘、
 * 验一次账号接口、直接回设置页。
 *
 * <p>读不到兜底：右上「粘 Cookie」——有抓包工具的话把整串贴进来也行。
 */
public class NeLoginActivity extends AppCompatActivity {

    private static final String HOME = "https://music.163.com/";
    private static final String LOGIN = "https://music.163.com/login?targetUrl=%2F";

    private final Handler ui = new Handler(Looper.getMainLooper());
    private WebView web;
    private TextView hint;
    private boolean done = false;

    private final Runnable poll = new Runnable() {
        @Override
        public void run() {
            if (done) return;
            String ck = CookieManager.getInstance().getCookie(HOME);
            if (ck != null && ck.contains("MUSIC_U=")) {
                done = true;
                save(ck);
                return;
            }
            ui.postDelayed(this, 1200);
        }
    };

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        Netease.load(this);

        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.WHITE);

        // 顶栏
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        int pad = Ui.dp(this, 14);
        bar.setPadding(pad, Ui.dp(this, 12), pad, Ui.dp(this, 8));

        TextView back = new TextView(this);
        back.setText("←");
        back.setTextSize(20);
        back.setTextColor(0xFF222222);
        back.setPadding(0, 0, Ui.dp(this, 12), 0);
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        bar.addView(back);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f));

        TextView t1 = new TextView(this);
        t1.setText("登录网易云音乐");
        t1.setTextSize(16);
        t1.setTextColor(0xFF111111);
        col.addView(t1);

        hint = new TextView(this);
        hint.setText("登录完自动读取登录态，不用手动复制");
        hint.setTextSize(11.5f);
        hint.setTextColor(0xFF8A8A8A);
        col.addView(hint);
        bar.addView(col);

        TextView paste = new TextView(this);
        paste.setText("粘 Cookie");
        paste.setTextSize(12.5f);
        paste.setTextColor(0xFFD33A3A);
        paste.setPadding(Ui.dp(this, 8), Ui.dp(this, 4), 0, Ui.dp(this, 4));
        paste.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Tip.show(NeLoginActivity.this, "回设置页用「手动填 Cookie」贴整串");
            }
        });
        bar.addView(paste);
        root.addView(bar);

        WebView w = new WebView(this);
        w.setLayoutParams(new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f));
        WebSettings s = w.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setDatabaseEnabled(true);
        s.setLoadWithOverviewMode(true);
        s.setUseWideViewPort(true);
        s.setUserAgentString("Mozilla/5.0 (Linux; Android 13; 23117RK66C) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/120.0.0.0 Mobile Safari/537.36");
        s.setMixedContentMode(WebSettings.MIXED_CONTENT_ALWAYS_ALLOW);
        CookieManager cm = CookieManager.getInstance();
        cm.setAcceptCookie(true);
        cm.setAcceptThirdPartyCookies(w, true);
        w.setWebViewClient(new WebViewClient() {
            // 2.30.419：渲染进程阵亡时不连带杀 App（不写这个方法 = 整包闪退，且无堆栈可查）
            @Override
            public boolean onRenderProcessGone(android.webkit.WebView v,
                                               android.webkit.RenderProcessGoneDetail d) {
                return WebSafe.gone(v);
            }

            @Override
            public void onPageFinished(WebView view, String url) {
                super.onPageFinished(view, url);
                if (done) return;
                String ck = CookieManager.getInstance().getCookie(HOME);
                if (ck != null && ck.contains("MUSIC_U=")) {
                    done = true;
                    save(ck);
                    return;
                }
                if (hint != null && url != null && url.contains("/login")) {
                    hint.setText("在这页填账号密码，登录成功后自动返回");
                }
                ui.removeCallbacks(poll);
                ui.postDelayed(poll, 1200);
            }
        });
        w.loadUrl(LOGIN);
        web = w;
        root.addView(w);

        setContentView(root);
        ui.removeCallbacks(poll);
        ui.postDelayed(poll, 1500);
    }

    private void save(final String cookie) {
        Netease.setCookie(this, cookie);
        if (hint != null) hint.setText("登录态已读到，正在验证账号…");
        Netease.me(this, new Netease.MeCb() {
            @Override
            public void onMe(boolean ok, String nick, int vipType, String error) {
                if (ok) {
                    Tip.show(NeLoginActivity.this, "网易云已连接：" + nick
                            + (vipType > 0 ? "（会员）" : "（非会员）"));
                    ui.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            finish();
                        }
                    }, 700);
                } else {
                    Tip.show(NeLoginActivity.this, error == null ? "登录态没验过" : error);
                    done = false;
                    ui.postDelayed(poll, 1500);
                }
            }
        });
    }

    @Override
    protected void onDestroy() {
        done = true;
        ui.removeCallbacks(poll);
        try {
            if (web != null) {
                web.setWebViewClient(null);
                web.stopLoading();
                web.destroy();
            }
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }
}
