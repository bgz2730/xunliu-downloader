package com.xunliu.downloader;

import android.app.Activity;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.xunliu.downloader.log.Logx;

/**
 * 2.30.362：开屏祝福页。
 *
 * <p>前两版都死在「往运行中的窗口叠一层」这条路上 —— Dialog 拿不到令牌、叠层被后建的 subDecor
 * 压到底下，两版在真机上都是「直接进软件，什么都没播」。这一版不再借别人的窗口：
 * 自己就是一个 Activity，写在 manifest 的 launcher 上，系统保证它先显示，软件主页得等它放行。
 *
 * <p>行为：
 * <ul>
 *   <li>整屏播 {@code assets/splash_greet.html} 那套 2027 元旦烟花，软件主页这一秒还不存在
 *       （独立窗口，天然屏蔽，触摸也落不到软件上）；</li>
 *   <li>底部「确认进入」先禁用，5 秒倒计时（5→4→3→2→1）走完才可点，倒计时期间是灰的；</li>
 *   <li>返回键吞掉，只能点确认；</li>
 *   <li>确认后写 {@code greet/splash_2027_v3}，之后打开软件直接进主页，这一页一秒都不露。</li>
 * </ul>
 */
public final class GreetActivity extends Activity {

    private static final String FILE = "greet";
    /**
     * 2.30.366：**就此封口**。用户确认过效果了，这个 key 以后不再换代 ——
     * 点一次「确认进入」就永久写死，之后任何版本打开软件都直接进主页，不再弹。
     */
    private static final String KEY = "splash_2027_v5";
    private static final int COUNTDOWN = 5;

    private static SharedPreferences sp(Context c) {
        return c.getSharedPreferences(FILE, Context.MODE_PRIVATE);
    }

    static boolean done(Context c) {
        return sp(c).getBoolean(KEY, false);
    }

    /**
     * 写死标记。用 commit() 不用 apply()：这是「只此一次」的分界点，
     * 用户点完立刻杀进程也不能让它没落盘、下次又弹一遍。
     * 顺手把历史几代的 key 一起置真，任何旧路径都不会再把开屏翻出来。
     */
    static void markDone(Context c) {
        try {
            sp(c).edit()
                    .putBoolean(KEY, true)
                    .putBoolean("splash_2027_v2", true)
                    .putBoolean("splash_2027_v3", true)
                    .putBoolean("splash_2027_v4", true)
                    .putBoolean("splash_2027_done", true)
                    .commit();
        } catch (Throwable t) {
            Logx.e(Logx.CRASH, "greet.mark", "写一次性标记失败", t);
        }
    }

    /** 调试用：清掉标记，下次打开再看一遍。 */
    public static void reset(Context c) {
        sp(c).edit().putBoolean(KEY, false).apply();
    }

    private TextView btn;
    private WebView web;
    private int left = COUNTDOWN;
    private boolean leaving = false;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        // 2.30.419：安全模式连开屏一起跳过 —— 开屏里有 WebView + 烟花动画，是启动期最容易翻车的一段
        if (done(this) || Prefs.safeMode(this)) {   // 已经确认过：这页不留痕，直接让主页出来
            go();
            return;
        }
        try {
            Window w = getWindow();
            if (Build.VERSION.SDK_INT >= 21) {
                w.setStatusBarColor(0x00000000);
                w.setNavigationBarColor(0x00000000);
            }
            if (Build.VERSION.SDK_INT >= 29) {
                w.setNavigationBarContrastEnforced(false);
                w.setStatusBarContrastEnforced(false);
            }
            try {
                androidx.core.view.WindowCompat.setDecorFitsSystemWindows(w, false);
            } catch (Throwable ignored) {
            }
        } catch (Throwable ignored) {
        }
        Logx.i(Logx.UX, "greet.act", "开屏页启动 v2.30.362");
        build();
    }

    private void build() {
        FrameLayout root = new FrameLayout(this);
        root.setBackgroundColor(0xFF05061A);
        root.setClickable(true);

        // ---------- 烟花：能建 WebView 就用真源码，建不了就退化成静态大字
        WebView wv = null;
        try {
            wv = new WebView(this);
            wv.setBackgroundColor(0xFF05061A);
            wv.setLayerType(View.LAYER_TYPE_HARDWARE, null);
            wv.setVerticalScrollBarEnabled(false);
            wv.setHorizontalScrollBarEnabled(false);
            wv.setOverScrollMode(View.OVER_SCROLL_NEVER);
            wv.setLongClickable(false);
            wv.setFocusable(false);
            WebSettings s = wv.getSettings();
            s.setJavaScriptEnabled(true);
            s.setAllowFileAccess(true);
            s.setAllowContentAccess(false);
            s.setDomStorageEnabled(false);
            s.setDatabaseEnabled(false);
            s.setCacheMode(WebSettings.LOAD_NO_CACHE);
            s.setSupportZoom(false);
            s.setBuiltInZoomControls(false);
            s.setDisplayZoomControls(false);
            s.setMediaPlaybackRequiresUserGesture(false);
        } catch (Throwable e) {
            Logx.e(Logx.CRASH, "greet.webview", "WebView 建不起来，用静态开屏", e);
            wv = null;
        }
        if (wv != null) {
            // 2.30.419：开屏这颗 WebView 之前是默认 client —— 渲染进程一死就整包闪退，
            // 而且崩在 native，Java 日志里一片空白。挂上处理，宁可开屏跳过也不连累进程。
            wv.setWebViewClient(new android.webkit.WebViewClient() {
                @Override
                public boolean onRenderProcessGone(android.webkit.WebView v,
                                                   android.webkit.RenderProcessGoneDetail d) {
                    return WebSafe.gone(v);
                }
            });
            web = wv;
            root.addView(wv, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            wv.loadUrl("file:///android_asset/splash_greet.html");
        } else {
            root.addView(staticBanner(), centerLp());
        }

        // ---------- 底部：提示 + 倒计时确认钮
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);

        TextView tip = new TextView(this);
        tip.setText("看完这一轮，点一下进软件");
        tip.setTextSize(13f);
        tip.setTextColor(0xB3FFFFFF);
        tip.setLetterSpacing(0.28f);
        tip.setGravity(Gravity.CENTER);
        bar.addView(tip, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT));

        btn = new TextView(this);
        btn.setTextSize(17f);
        btn.setGravity(Gravity.CENTER);
        btn.getPaint().setFakeBoldText(true);
        btn.setLetterSpacing(0.12f);
        btn.setPadding(Ui.dp(this, 46), Ui.dp(this, 15), Ui.dp(this, 46), Ui.dp(this, 15));
        btn.setElevation(Ui.dp(this, 6));
        btn.setBackground(idleBg());
        btn.setTextColor(0x99FFFFFF);
        btn.setText("确认进入 " + COUNTDOWN);
        btn.setEnabled(false);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        blp.topMargin = Ui.dp(this, 16);
        bar.addView(btn, blp);

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        barLp.gravity = Gravity.BOTTOM;
        barLp.bottomMargin = Ui.dp(this, 92);
        root.addView(bar, barLp);

        btn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (left > 0 || leaving) return;
                leaving = true;
                markDone(GreetActivity.this);
                Logx.i(Logx.UX, "greet.confirm", "点了确认进入");
                go();
            }
        });

        setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        tick();
    }

    /** 5 秒倒计时：读秒期间按钮是灰的、点不动。 */
    private void tick() {
        if (btn == null || isFinishing()) return;
        if (left <= 0) {
            btn.setEnabled(true);
            btn.setText("确认进入");
            btn.setTextColor(0xFF20160A);
            btn.setBackground(goldBg());
            btn.animate().scaleX(1.04f).scaleY(1.04f).setDuration(160)
                    .withEndAction(new Runnable() {
                        @Override
                        public void run() {
                            btn.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
                        }
                    }).start();
            return;
        }
        btn.setText("确认进入 " + left);
        final int rest = left;
        left = rest - 1;
        btn.postDelayed(new Runnable() {
            @Override
            public void run() {
                tick();
            }
        }, 1000L);
    }

    private GradientDrawable goldBg() {
        GradientDrawable g = new GradientDrawable(
                GradientDrawable.Orientation.LEFT_RIGHT,
                new int[]{0xFFFFD86B, 0xFFFFA23C});
        g.setCornerRadius(Ui.dp(this, 30));
        return g;
    }

    private GradientDrawable idleBg() {
        GradientDrawable g = new GradientDrawable();
        g.setShape(GradientDrawable.RECTANGLE);
        g.setColor(0x14FFFFFF);
        g.setCornerRadius(Ui.dp(this, 30));
        g.setStroke(Ui.dp(this, 1), 0x33FFFFFF);
        return g;
    }

    private View staticBanner() {
        LinearLayout mid = new LinearLayout(this);
        mid.setOrientation(LinearLayout.VERTICAL);
        mid.setGravity(Gravity.CENTER_HORIZONTAL);
        TextView y = new TextView(this);
        y.setText("2027");
        y.setTextSize(64f);
        y.setTextColor(0xFFFFD86B);
        y.getPaint().setFakeBoldText(true);
        y.setLetterSpacing(0.06f);
        mid.addView(y);
        TextView sub = new TextView(this);
        sub.setText("祝大家 2027 年快乐");
        sub.setTextSize(20f);
        sub.setTextColor(0xFFFFFFFF);
        sub.getPaint().setFakeBoldText(true);
        sub.setLetterSpacing(0.5f);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        slp.topMargin = Ui.dp(this, 18);
        mid.addView(sub, slp);
        TextView wish = new TextView(this);
        wish.setText("喜气羊羊");
        wish.setTextSize(19f);
        wish.setTextColor(0xFFFFD86B);
        wish.getPaint().setFakeBoldText(true);
        wish.setLetterSpacing(0.32f);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        wlp.topMargin = Ui.dp(this, 16);
        mid.addView(wish, wlp);
        return mid;
    }

    private FrameLayout.LayoutParams centerLp() {
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.CENTER;
        return lp;
    }

    /** 放行：起主页，自己退场（不带动画，别让主页从开屏上滑出来）。 */
    private void go() {
        try {
            Intent i = new Intent(this, MainActivity.class);
            i.addFlags(Intent.FLAG_ACTIVITY_NO_ANIMATION);
            startActivity(i);
        } catch (Throwable e) {
            Logx.e(Logx.CRASH, "greet.go", "起主页失败", e);
        }
        finish();
        overridePendingTransition(0, 0);
    }

    /** 开屏期间返回键不响。 */
    @Override
    public void onBackPressed() {
        // 故意留空：这一页只能点确认走
    }

    /**
     * 2.30.366（体检项）：退出时把 WebView 拆掉。
     * 原来这页 destroy 都没写 —— canvas 那个 rAF 循环会一直跑，WebView 也会攥着 Activity。
     */
    @Override
    protected void onDestroy() {
        try {
            if (btn != null) {
                btn.removeCallbacks(null);
                btn.setOnClickListener(null);
            }
        } catch (Throwable ignored) {
        }
        try {
            if (web != null) {
                if (web.getParent() instanceof ViewGroup) {
                    ((ViewGroup) web.getParent()).removeView(web);
                }
                web.stopLoading();
                web.loadUrl("about:blank");
                web.clearHistory();
                web.destroy();
            }
        } catch (Throwable ignored) {
        }
        web = null;
        btn = null;
        super.onDestroy();
    }
}
