package com.xunliu.downloader;

import android.annotation.SuppressLint;
import android.content.Intent;
import android.graphics.Color;
import android.net.Uri;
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
    /**
     * 2.30.174：GitHub device flow 的授权码。非空时，落到 /login/device 页面后注入脚本把码填进去，
     * 用户只管点 Continue —— 抄竞品 GitApps 的自动填码（它 so 里就是 querySelector + input 事件派发那一套）。
     */
    public static final String EXTRA_USER_CODE = "user_code";

    private WebView web;

    /** 2.30.176：登录授权页的本地隧道（github.com → 真 IP），只在这个页面活着的时候存在。 */
    private GhTunnel tunnel;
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
        open(from, url, title, desktop, null);
    }

    /** userCode 非空 → 进授权页后自动填码（只对 GitHub 的 device 页有意义）。 */
    public static void open(AppCompatActivity from, String url, String title, boolean desktop,
                            String userCode) {
        Intent i = new Intent(from, WebActivity.class);
        i.putExtra(EXTRA_URL, url);
        i.putExtra(EXTRA_TITLE, title);
        i.putExtra(EXTRA_DESKTOP, desktop);
        if (!TextUtils.isEmpty(userCode)) i.putExtra(EXTRA_USER_CODE, userCode);
        from.startActivity(i);
    }

    @SuppressLint("SetJavaScriptEnabled")
    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        try {
            setContentView(R.layout.activity_web);
        } catch (Throwable e) {
            // 2.30.145：activity_web 里就是 <WebView>，系统 WebView 不可用时 inflate 这一步直接抛
            // （三星上停用 Android System WebView 很常见）。降级成浏览器打开，别闪退。
            String failUrl = getIntent().getStringExtra(EXTRA_URL);
            Tip.show(this, "系统 WebView 用不了，改用浏览器打开");
            try {
                if (!TextUtils.isEmpty(failUrl)) {
                    startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(failUrl)));
                }
            } catch (Throwable ignored) {
            }
            finish();
            return;
        }
        Backdrop.install(this);
        Ui.bars(this, Prefs.dark(this));

        String url = getIntent().getStringExtra(EXTRA_URL);
        // 2.30.433：授权/登录页不管从哪里传进来（旧 Intent、剪贴板、深链），镜像域一律换回官方 github.com
        if (url != null && url.contains("/login/")) url = officialUrl(url);
        String title = getIntent().getStringExtra(EXTRA_TITLE);
        if (TextUtils.isEmpty(url)) {
            finish();
            return;
        }
        home = url;

        ((TextView) findViewById(R.id.title)).setText(
                TextUtils.isEmpty(title) ? "站内浏览" : title);
        findViewById(R.id.bar).setBackground(Ui.glass(this, Ui.R_CARD));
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

        wireTranslate();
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
        if (!TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_USER_CODE))) {
            // 2.30.180：授权页强制移动 UA。桌面 UA 下 GitHub 送的是整站桌面资源（几十个
            // module.css + JS chunk），弱网/被 QoS 的线路上很容易只下来 HTML，页面裸奔。
            // 移动 UA 只给一小套样式，一屏就能看全，按钮也大。
            // 2.30.372：版本号不能再硬写 Chrome/120。WebView 自己发的 Sec-CH-UA 头里是它的真版本
            // （这台机器是 13x/14x），UA 里却写 120 —— 两个对不上，GitHub 的风控直接把授权页
            // 换成一页「To prevent abuse, only git and CLI access are allowed」。现在从
            // WebSettings.getDefaultUserAgent 里抠出真版本号再拼 Chrome 的「瘦身 UA」（Android 10; K），
            // 跟真 Chrome 手机上发出去的字符串一模一样。
            st.setUserAgentString(authUa());
            st.setSupportZoom(true);
            st.setUseWideViewPort(true);
            st.setLoadWithOverviewMode(true);
            st.setJavaScriptCanOpenWindowsAutomatically(true);
            st.setMixedContentMode(WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE);
        }

        // 2.30.238：GitHub 登录态要留住。WebView 的 cookie 默认落在本进程的存储里，
        // 但部分 ROM 的 WebView 实现不认第三方 cookie，登录页完成后 GitHub 那套 cookie 存不下来，
        // 下次打开又变成未登录。显式开 cookie + 允许三方 cookie，退出时落盘。
        try {
            android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
            cm.setAcceptCookie(true);
            if (android.os.Build.VERSION.SDK_INT >= 21) cm.setAcceptThirdPartyCookies(web, true);
        } catch (Throwable ignored) {
        }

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

        // 2.30.176：带授权码进来的（GitHub 登录），先把本地隧道架起来再加载页面。
        // 没有它，页面请求走系统 DNS，会被污染到假 IP，报 ERR_CONNECTION_*。
        boolean localProxy = url.contains("127.0.0.1");
        // 本机地址（127.0.0.1:port）走的是自家 GhProxy，明文直连，不需要隧道也不需要代理；
        // 只有真的 github.com 才架隧道。
        if (!TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_USER_CODE))
                && url.contains("github.com") && !localProxy) startGhTunnel();

        web.setWebViewClient(new WebViewClient() {
            // 2.30.419：渲染进程阵亡时不连带杀 App（不写这个方法 = 整包闪退，且无堆栈可查）
            @Override
            public boolean onRenderProcessGone(android.webkit.WebView v,
                                               android.webkit.RenderProcessGoneDetail d) {
                return WebSafe.gone(v);
            }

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
                if (trDone || trBusy) {          // 换了页面，译文标记跟着 DOM 一起没了
                    trDone = false;
                    trBusy = false;
                    trSrc = null;
                    if (trBtn != null) trBtn.setText("翻译");
                }
                autoDrive(v, u);
                checkAbuse(v, u);
                checkCodeRejected(v, u);
                checkProxyFail(v, u);
                checkFlowDone(v, u);
            }

            @Override
            public void onReceivedError(WebView v, int code, String desc, String failingUrl) {
                if (!TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_USER_CODE))
                        && failingUrl != null && failingUrl.contains("/login/device")) {
                    // 2.30.375：直连 ↔ 本机加速 交替自动重试，不再「切一次不成就摆烂」。
                    boolean directFailed = !failingUrl.contains("127.0.0.1");
                    retryDevice(v, directFailed, desc);
                    return;
                }
                // 直连失败时用国内中转再试一次。
                // 只对 GitHub 这么做：Mirrors 的前缀是给 github.com 做的，套到 Gitee 上只会把
                // 一个本来就打不开的页面换成另一个更打不开的地址。
                if (home == null || !home.contains("github.com")) {
                    hint.setVisibility(View.VISIBLE);
                    hint.setText("页面没加载出来（" + desc + "）· 可点右上角「浏览器」打开");
                    return;
                }
                // 2.30.378：登录 / 授权页永远不走整站镜像 —— 镜像域的 /login/* 必被 GitHub 风控，
                // 换过去的只是一张更糟的「only git and CLI access are allowed」。
                if ((failingUrl != null && failingUrl.contains("/login"))
                        || (home != null && home.contains("/login"))) {
                    bar2.setVisibility(View.GONE);
                    hint.setText("这页打不开（" + desc + "）。点右上角「浏览器」用系统浏览器填码。");
                    hint.setVisibility(View.VISIBLE);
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
                // 2.30.378：外链绝不把镜像域甩给系统浏览器。
                // githubfast.com / kkgithub 这些整站镜像的 /login/device 会被 GitHub 直接风控成一行
                // 「To prevent abuse, only git and CLI access are allowed」—— 在系统浏览器里点开也是这页，
                // 人还以为软件坏了。授权页统一拼官方地址，别的页面把镜像域换回 github.com。
                String dest = outUrl();
                String code = getIntent().getStringExtra(EXTRA_USER_CODE);
                if (!TextUtils.isEmpty(code)) {
                    try {
                        android.content.ClipboardManager cm = (android.content.ClipboardManager)
                                getSystemService(CLIPBOARD_SERVICE);
                        if (cm != null) cm.setPrimaryClip(
                                android.content.ClipData.newPlainText("user_code", code));
                        Tip.show(WebActivity.this, "码已复制：" + code);
                    } catch (Throwable ignored) {
                    }
                }
                try {
                    startActivity(new Intent(Intent.ACTION_VIEW, android.net.Uri.parse(dest)));
                } catch (Exception ignored) {
                    Tip.show(WebActivity.this, "没有可用的浏览器");
                }
            }
        });

        // 2.30.183：授权页跑着的时候盯着登录结果。令牌一落地就收页回 App，
        // 不让人对着「已授权」的空白页发呆。
        if (!TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_USER_CODE))) {
            final long beganAt = System.currentTimeMillis();
            final Runnable watch = new Runnable() {
                @Override
                public void run() {
                    if (isFinishing()) return;
                    if (GhLoginSheet.okAt > beganAt) {
                        GhLoginSheet.okAt = 0;
                        setResult(RESULT_OK);
                        finish();
                        return;
                    }
                    if (web != null) web.postDelayed(this, 700);   // 2.30.190：快一点收回 App
                }
            };
            if (web != null) web.postDelayed(watch, 1500);
        }

        hint.setVisibility(View.VISIBLE);
        hint.setText("正在打开 " + Fmt.host(url) + " …");
        web.loadUrl(url);
    }

    /** 2.30.372：GitHub 风控页识别。 */
    private static final String ABUSE_JS = "(function(){try{"
            + "var t=(document.body&&document.body.innerText)||'';"
            + "if(t.length>1200)t=t.slice(0,1200);"
            + "return t;}catch(e){return '';}})();";

    /** 这一轮授权页已经在处理的兜底线路：0 还没兜过 / 1 已改走本机加速 / 2 已交给系统浏览器。 */
    private int abuseStep = 0;

    /**
     * 授权页 UA：Chrome 手机版的「瘦身 UA」（Android 10; K），版本号取系统 WebView 的真版本。
     * 硬写死的版本号和 WebView 自己发的 Sec-CH-UA 头对不上，GitHub 风控会直接拦页。
     */
    private String authUa() {
        String ver = "120.0.0.0";
        try {
            String def = WebSettings.getDefaultUserAgent(this);
            java.util.regex.Matcher m = java.util.regex.Pattern
                    .compile("Chrome/([0-9]+)\\.[0-9.]+").matcher(def == null ? "" : def);
            if (m.find()) ver = m.group(1) + ".0.0.0";
        } catch (Throwable ignored) {
        }
        return "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 "
                + "(KHTML, like Gecko) Chrome/" + ver + " Mobile Safari/537.36";
    }

    /** 页面文字里出现 GitHub 的风控页就换下一条线路，别让用户对着那一行英文发呆。 */
    private void checkAbuse(WebView v, final String u) {
        if (TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_USER_CODE))) return;
        if (u == null || !(u.contains("/login/device") || u.contains("127.0.0.1"))) return;
        if (v == null) return;
        v.evaluateJavascript(ABUSE_JS, new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String r) {
                if (r == null) return;
                if (r.contains("To prevent abuse") || r.contains("only git and CLI access")) {
                    onAuthBlocked();
                }
            }
        });
    }

    /**
     * 授权页被 GitHub 风控拦了（「To prevent abuse, only git and CLI access are allowed」）：
     *   0) 先用系统浏览器打开（真 Chrome 的 UA / 头 / TLS 指纹全对得上，基本一开就好）？
     *      不 —— 内置页能走完最好（还能自动填码），所以先改走本机加速线路再试一次；
     *   1) 本机加速也被拦 / 起不来 → 直接丢给系统浏览器，码已经复制在剪贴板 + 顶部胶囊里挂着，
     *      用户切过去贴一下、点完 Authorize 软件这边轮询自己就会收。
     */
    private void onAuthBlocked() {
        if (isFinishing()) return;
        final String code = getIntent().getStringExtra(EXTRA_USER_CODE);
        if (TextUtils.isEmpty(code)) return;
        if (abuseStep == 0) {
            abuseStep = 1;
            try {
                int port = GhProxy.ensure();
                try {
                    android.webkit.CookieManager cm = android.webkit.CookieManager.getInstance();
                    GhProxy.seed(cm.getCookie("https://github.com"));
                } catch (Throwable ignored) {
                }
                if (hint != null) {
                    hint.setText("GitHub 把这一页拦了，改走本机加速线路…");
                    hint.setVisibility(View.VISIBLE);
                }
                if (web != null) {
                    web.loadUrl(GhProxy.base(port) + "/login/device?user_code=" + code);
                }
                return;
            } catch (Throwable ignored) {
            }
        }
        if (abuseStep == 1) {
            abuseStep = 2;
            if (hint != null) {
                hint.setText("内置页被 GitHub 风控拦了，已改用系统浏览器打开；码在剪贴板和顶部条里，填完切回来就行");
                hint.setVisibility(View.VISIBLE);
            }
            try {
                startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(
                        "https://github.com/login/device?user_code=" + code)));
                return;
            } catch (Throwable ignored) {
            }
        }
        if (hint != null) {
            hint.setText("GitHub 把授权页拦了，又没有可用浏览器：把码复制到别的设备打开 github.com/login/device 去填");
            hint.setVisibility(View.VISIBLE);
        }
    }

    private final java.util.Set<String> drove = new java.util.HashSet<String>();

    /**
     * 2.30.180：内置浏览器里的授权流程自动推进。
     *
     * device flow 的步数跟登录态有关：
     *   没登录 → 填码 → 登录页 → 授权页一个 Authorize
     *   已登录 → 填码 → 一次 Device Activation / Continue → 再一个 Authorize
     * 所以按阶段走，每页只推一步；找不到按钮就重试，找到点了就停（点了会跳走）。
     */
    private void autoDrive(final WebView v, final String u) {
        String code = getIntent().getStringExtra(EXTRA_USER_CODE);
        if (TextUtils.isEmpty(code)) return;
        boolean local = u != null && u.contains("127.0.0.1");
        if (u == null || (!u.contains("github.com") && !local) || u.contains("githubassets")) return;
        boolean device = u.contains("/login/device") || u.contains("/__dev");
        boolean auth = u.contains("/login/oauth/authorize");
        if (!device && !auth && !u.contains("/sessions/")) return;

        // 外观资源一个都没挂上就补一套最小样式，别让人对着裸 HTML 找按钮
        v.evaluateJavascript(FALLBACK_CSS_JS, null);

        // 2.30.191：光点下去不算数 —— 页面上真出现打勾（或 GitHub 那句 Congratulations）
        // 才认为授权成了，这时才允许自动收回 App。没打勾就把页面留着给人看。
        if ((device || auth) && drove.add("ok:" + u)) {
            v.postDelayed(new Runnable() {
                @Override
                public void run() {
                    watchOk(v, 30);
                }
            }, 1600);
        }

        // 落到 GitHub 登录页时把光标放到账号框 —— 密码框不碰，密码不由 App 管
        if (u.contains("/login") && !u.contains("/login/device") && !u.contains("/login/oauth")) {
            v.evaluateJavascript("(function(){try{"
                    + "var e=document.querySelector('input[name=login],input#login_field');"
                    + "if(e){e.scrollIntoView({block:'center'});e.focus();return 'f';}return 'n';"
                    + "}catch(x){return 'e'}})();", null);
        }

        if (device) {
            // 2.30.373：先探页面是哪一步，再决定干嘛 ——
            //   input 页：填码 → 回读确认框里真等于这个码 → 才点 Continue（见 fillThenContinue）
            //   authorize 页：GitHub 的「Authorize 某某 访问你的账号？」确认页，点 Authorize
            // 原来填完 800ms 就点，且同页重载那条路（next:）压根不填、直接点 Continue ——
            // React 还没接手把值洗回空 / 框没填满就提交，GitHub 就回一页
            // 「Uh oh, we couldn't find anything」。
            stageDevice(v, code, u);
            return;
        }
        if (auth) {
            if (drove.add("auth:" + u)) {
                v.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        attempt(v, "authorize", 4);
                    }
                }, 900);
            }
            return;
        }
    }

    /**
     * 2.30.377：把授权确认页的「Cancel / Deny」按钮掐掉。
     * 那页两个按钮挨着摆，自动填码一点就开始跳，手指还没离开屏就点到右边那颗，
     * GitHub 立刻回一页「You have denied GitApps access」→ 白跑一趟还得重新取码。
     */
    private static final String NO_DENY_JS = "(function(){try{"
            + "var out=0;"
            + "var d=document.querySelectorAll('button[name=\"deny\"],input[name=\"deny\"],a[href*=\"deny\"]');"
            + "for(var i=0;i<d.length;i++){var e=d[i];"
            + "e.disabled=true;e.style.display='none';e.setAttribute('aria-hidden','true');"
            + "e.addEventListener('click',function(ev){ev.preventDefault();ev.stopPropagation();},true);out++;}"
            + "return 'x:'+out;}catch(e){return 'err';}})();";

    /** 2.30.373：device flow 的页面现在是哪一步：input（填码）/ authorize（确认授权）/ none。 */
    private static String probeJs() {
        return "(function(){try{"
                + "function vis(e){return !!e&&e.offsetParent!==null&&!e.disabled;}"
                + "var one=document.querySelector('input[name=\"user_code\"]:not([type=hidden]),input#user_code:not([type=hidden]),input[autocomplete=\"one-time-code\"]:not([type=hidden])');"
                + "var boxes=[].slice.call(document.querySelectorAll('input[maxlength=\"1\"]'));"
                + "for(var i=0;i<boxes.length;i++){if(vis(boxes[i])&&!boxes[i].disabled)return 'input';}"
                + "var auth=document.querySelector('button[name=\"authorize\"],input[name=\"authorize\"],#js-oauth-authorize-btn');"
                + "if(vis(auth))return 'authorize';"
                + "if(vis(one))return 'input';"
                + "var all=[].slice.call(document.querySelectorAll('button[type=\"submit\"],input[type=\"submit\"]'));"
                + "for(var i=0;i<all.length;i++){if(vis(all[i])&&/authoriz|\\u6388\\u6743|\\u540c\\u610f/i.test((all[i].innerText||all[i].value||'')+''))return 'authorize';}"
                + "return 'none';}catch(e){return 'none';}})();";
    }

    private void stageDevice(final WebView v, final String code, final String u) {
        if (isFinishing() || v == null) return;
        v.evaluateJavascript(probeJs(), new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String r) {
                if (isFinishing() || r == null) return;
                if (r.contains("input")) {
                    if (drove.add("go:" + (codeRejectedRetried ? "r1:" : "") + u)) {
                        fillThenContinue(v, code, 0);
                    }
                    return;
                }
                if (r.contains("authorize")) {
                    v.evaluateJavascript(NO_DENY_JS, null);   // 2.30.377：先掐掉拒绝按钮，再点授权
                    if (drove.add("authz:" + u)) {
                        v.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                attempt(v, "authorize", 4);
                            }
                        }, 700);
                    }
                }
            }
        });
    }


    /**
     * 2.30.373：把码填进授权页的输入框，回读确认真的等于这个码，再点 Continue。
     * 页面刚出 DOM 时 React 可能还没接管，这时写进去的值会被它洗回空 —— 所以要有重试，
     * 而且宁可不点也不提交一个空码 / 残码。
     */
    private void fillThenContinue(final WebView v, final String code, final int n) {
        if (isFinishing() || v == null) return;
        v.evaluateJavascript(fillJs(code), new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String r) {
                if (isFinishing()) return;
                if (r != null && r.contains("ok:")) {
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            attempt(v, "continue", 3);
                        }
                    }, 600);
                    return;
                }
                if (n < 7) {
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            fillThenContinue(v, code, n + 1);
                        }
                    }, 600);
                    return;
                }
                if (hint != null) {
                    hint.setText("自动填码没成功，请手动输入授权码：" + code);
                    hint.setVisibility(View.VISIBLE);
                }
            }
        });
    }

    /** 2.30.378：交给系统浏览器的地址 —— 授权页拼官方域，镜像域换回 github.com。 */
    private String outUrl() {
        String code = getIntent().getStringExtra(EXTRA_USER_CODE);
        if (!TextUtils.isEmpty(code)) {
            return "https://github.com/login/device?user_code=" + code;
        }
        String u = web == null ? home : web.getUrl();
        return officialUrl(u);
    }

    /** 把整站镜像域换回官方域；不认识的地址原样返回。 */
    private static String officialUrl(String u) {
        if (u == null) return "https://github.com/";
        String[][] map = {
                {"https://kkgithub.com/", "https://github.com/"},
                {"https://bgithub.xyz/", "https://github.com/"},
                {"https://githubfast.com/", "https://github.com/"},
                {"https://hub.fastgit.xyz/", "https://github.com/"},
                {"https://6github.com/", "https://github.com/"},
                {"https://raw.kkgithub.com/", "https://raw.githubusercontent.com/"},
                {"https://raw.6githubusercontent.com/", "https://raw.githubusercontent.com/"}
        };
        for (String[] m : map) {
            if (u.startsWith(m[0])) return m[1] + u.substring(m[0].length());
        }
        return u;
    }

    /** 2.30.376：这次授权页是不是已经判过「流程结束」了，别重复收页。 */
    private boolean flowDone = false;

    /**
     * 2.30.376：device flow 的页面只在 /login/ 这一窝里。人一旦被 GitHub 带到
     * 首页 / dashboard / 仓库页，就说明流程已经结束了 —— 成功（跳走看仓库）、点了拒绝
     * （「You have denied GitApps access」）、或者直接登进了网页版。
     * 这时候不能把人留在这个 GitHub 网页里浏览：先催一次轮询把可能已到手的令牌捞回来，
     * 给 1.4 秒宽限，然后无条件收页回软件，由登录弹层报结果。
     */
    private void checkFlowDone(final WebView v, final String u) {
        if (flowDone || isFinishing()) return;
        final String code = getIntent().getStringExtra(EXTRA_USER_CODE);
        if (TextUtils.isEmpty(code)) return;
        if (v == null || u == null) return;
        boolean gh = u.contains("github.com") || u.contains("127.0.0.1");
        if (!gh) return;
        if (u.contains("/login") || u.contains("/sessions") || u.contains("/__dev")) return;

        v.evaluateJavascript(PROXYFAIL_JS, new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String r) {
                if (flowDone || isFinishing()) return;
                flowDone = true;
                boolean denied = r != null && (r.contains("You have denied")
                        || r.contains("denied ") && r.contains(" access"));
                if (hint != null) {
                    hint.setText(denied
                            ? "你在网页那边点了拒绝，正在回软件重新授权…"
                            : "授权流程结束了，正在回软件…");
                    hint.setVisibility(View.VISIBLE);
                }
                try {
                    GhLoginSheet.poke();
                } catch (Throwable ignored) {
                }
                v.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        if (GhLoginSheet.okAt > 0) setResult(RESULT_OK);
                        finish();
                    }
                }, 1400);
            }
        });
    }

    /** 2.30.375：授权页连不上 GitHub 时的自动重试计数。 */
    private int netRetry = 0;
    private static final int NET_RETRY_MAX = 6;

    private static final String PROXYFAIL_JS = "(function(){try{"
            + "var t=(document.body&&document.body.innerText)||'';if(t.length>600)t=t.slice(0,600);return t;"
            + "}catch(e){return '';}})();";

    /**
     * 2.30.375：本机加速回的那张 502「页面没加速成」不摆在那给人看 —— 直接自动重来。
     */
    private void checkProxyFail(WebView v, final String u) {
        if (TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_USER_CODE))) return;
        if (v == null || u == null || !u.contains("127.0.0.1")) return;
        v.evaluateJavascript(PROXYFAIL_JS, new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String r) {
                if (r != null && (r.contains("页面没加速成") || r.contains("本机加速没连上"))) {
                    retryDevice(v, false, "本机加速没连上");
                }
            }
        });
    }

    /**
     * 2.30.375：授权页线路重试。直连挂了换本机加速，本机加速挂了换回直连，1.5 秒一轮最多 6 次；
     * 到头了才把提示钉在底栏，让人点右上角「浏览器」或换网络。
     */
    private boolean retryDevice(WebView v, boolean directFailed, String desc) {
        if (v == null || isFinishing()) return false;
        final String ucode = getIntent().getStringExtra(EXTRA_USER_CODE);
        if (TextUtils.isEmpty(ucode)) return false;
        if (netRetry >= NET_RETRY_MAX) {
            bar2.setVisibility(View.GONE);
            hint.setText("GitHub 一直连不上（" + desc + "）。点右上角「浏览器」用系统浏览器填码，或换个网络再点一次。");
            hint.setVisibility(View.VISIBLE);
            return false;
        }
        netRetry++;
        String direct = "https://github.com/login/device?user_code=" + ucode;
        String px = null;
        try {
            int port = GhProxy.ensure();
            try {
                GhProxy.seed(android.webkit.CookieManager.getInstance().getCookie("https://github.com"));
            } catch (Throwable ignored) {
            }
            px = GhProxy.base(port) + "/login/device?user_code=" + ucode;
        } catch (Throwable ignored) {
        }
        final boolean goProxy = directFailed && px != null;
        final String target = goProxy ? px : direct;
        hint.setText("网络没接上 GitHub，1.5 秒后改走" + (goProxy ? "本机加速" : "直连")
                + "（第 " + netRetry + "/" + NET_RETRY_MAX + " 次）…");
        hint.setVisibility(View.VISIBLE);
        v.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (isFinishing()) return;
                if (goProxy) tunnelRetried = true;
                if (web != null) web.loadUrl(target);
            }
        }, 1500);
        return true;
    }

    /** 2.30.373：「找不到这个码」页最多自动重开一次，再不行就让用户回弹层重取码。 */
    private boolean codeRejectedRetried = false;

    private void checkCodeRejected(WebView v, final String u) {
        if (TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_USER_CODE))) return;
        if (v == null || u == null) return;
        if (!(u.contains("/login/device") || u.contains("127.0.0.1"))) return;
        v.evaluateJavascript(ABUSE_JS, new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String r) {
                if (r == null) return;
                if (r.contains("couldn't find anything") || r.contains("entered the user code correctly")) {
                    onCodeRejected();
                }
            }
        });
    }

    private void onCodeRejected() {
        if (isFinishing()) return;
        final String code = getIntent().getStringExtra(EXTRA_USER_CODE);
        if (TextUtils.isEmpty(code)) return;
        if (!codeRejectedRetried) {
            codeRejectedRetried = true;
            if (hint != null) {
                hint.setText("GitHub 没认出这个码，重新打开授权页再填一次…");
                hint.setVisibility(View.VISIBLE);
            }
            if (web != null) web.loadUrl("https://github.com/login/device");
            return;
        }
        if (hint != null) {
            hint.setText("这个码 GitHub 不认（多半已过期或已用过）。返回弹层点一次重新取码，或点右上角「浏览器」手动填 " + code);
            hint.setVisibility(View.VISIBLE);
        }
    }

    /** 找按钮 → 点；没找到就等一会儿再看，最多 left 次。找到点了不再重试（页面会跳）。 */
    /**
     * 认授权成功的页面标志。
     * 只认两样：GitHub 自己那句成功文案，或者它那个描边对勾图标。
     * 光有 class 里带 success 的不算 —— 登录页也有那种 class，容易误判成成了。
     */
    private static final String CHECK_OK_JS = "(function(){try{"
            + "var t=(document.body&&document.body.innerText)||'';"
            + "var okText=/Congratulations|You're all set|Device authorized|You are now signed|"
            + "\u8bbe\u5907\u5df2\u6388\u6743|\u6388\u6743\u6210\u529f/i.test(t);"
            + "if(okText)return 'ok';"
            // 2.30.343：授权页的权限清单每项前面就挂着 octicon-check —— 以前只认图标，
            // 页面刚出来还没点 Authorize 就被当成「授权成功」。页面上有能点的提交按钮就不算成。
            + "var btn=document.querySelector('button[name=authorize],#js-oauth-authorize-btn,button[type=submit],input[type=submit]');"
            + "if(btn&&btn.offsetParent!==null&&!btn.disabled)return 'no';"
            + "var okIcon=!!document.querySelector('svg.octicon-check,.octicon-check');"
            + "return okIcon?'ok':'no';"
            + "}catch(e){return 'no';}})();";

    /** 2.30.374：授权页里用页面自己的网同源 fetch 换令牌（走的就是网页这条通了的路）。 */
    private static String tokFetchJs(String devCode) {
        return "(function(dev){try{"
                + "if(window.__gaTok&&window.__gaTok.indexOf('tok:')===0)return 'have';"
                + "if(window.__gaBusy)return 'busy';"
                + "if(window.__gaAt&&Date.now()<window.__gaAt)return 'wait';"
                + "window.__gaBusy=1;window.__gaTok='';"
                + "fetch('/login/oauth/access_token',{method:'POST',credentials:'same-origin',"
                + "headers:{'Accept':'application/json','Content-Type':'application/json'},"
                + "body:JSON.stringify({client_id:" + jsonQuote(GhLogin.CLIENT_ID) + ",device_code:dev,"
                + "grant_type:'urn:ietf:params:oauth:grant-type:device_code'})})"
                + ".then(function(r){return r.text();})"
                + ".then(function(t){try{var j=JSON.parse(t);window.__gaTok=(j&&j.access_token)?('tok:'+j.access_token):('err:'+(j&&j.error||'none'));}catch(e){window.__gaTok='err:json';}window.__gaBusy=0;if(window.__gaTok.indexOf('tok:')!==0)window.__gaAt=Date.now()+2500;})"
                + ".catch(function(e){window.__gaTok='err:net';window.__gaBusy=0;window.__gaAt=Date.now()+2500;});"
                + "return 'go';}catch(e){return 'err';}})(" + jsonQuote(devCode) + ");";
    }

    private static final String TOK_READ_JS = "(function(){try{return ''+(window.__gaTok||'');}catch(e){return '';}})();";

    /** 一直盯着页面，看到打勾就通知外面收页；没看到就等，最多 left 次。 */
    private void watchOk(final WebView v, final int left) {
        if (left <= 0 || isFinishing()) return;
        v.evaluateJavascript(CHECK_OK_JS, new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String r) {
                if (isFinishing()) return;
                if (r != null && r.contains("ok")) {
                    // 2.30.343：绝不自己写 okAt 收页 —— 令牌没到手就踢回软件等于白登。
                    try {
                        GhLoginSheet.poke();
                    } catch (Throwable ignored) {
                    }
                    // 2.30.374：见勾以后不再只催一次就撒手。App 自己轮询令牌要等下一拍
                    // （slow_down 后间隔会拉长），这段时间人一直停在 GitHub 成功页上不回去。
                    // 现在：① 每 1.2s 继续催一次轮询；② 用页面自己的网同源 fetch 换令牌，
                    // 换到就交 GhLoginSheet 验号落盘写 okAt，授权页这边立刻收页回软件。
                    final String dev = GhLoginSheet.deviceCodeNow;
                    if (!TextUtils.isEmpty(dev)) {
                        v.evaluateJavascript(TOK_READ_JS, new android.webkit.ValueCallback<String>() {
                            @Override
                            public void onReceiveValue(String t) {
                                if (t != null && t.contains("tok:")) {
                                    java.util.regex.Matcher m = java.util.regex.Pattern
                                            .compile("tok:([A-Za-z0-9_]+)").matcher(t);
                                    if (m.find()) {
                                        try {
                                            GhLoginSheet.deliverToken(m.group(1));
                                        } catch (Throwable ignored) {
                                        }
                                    }
                                    return;
                                }
                                v.evaluateJavascript(tokFetchJs(dev), null);
                            }
                        });
                    }
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            watchOk(v, left - 1);
                        }
                    }, 1200);
                    return;
                }
                v.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        watchOk(v, left - 1);
                    }
                }, 800);
            }
        });
    }

    private void attempt(final WebView v, final String mode, final int left) {
        if (left <= 0) return;
        v.evaluateJavascript(clickJs(mode), new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String r) {
                if (r == null || r.contains("no:") || r.contains("err:")) {
                    v.postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            attempt(v, mode, left - 1);
                        }
                    }, 1200);
                }
            }
        });
    }

    /**
     * 填码。单框 input[name=user_code] 与逐格 8 个 input[maxlength=1] 两种表单都覆盖；
     * 必须走原生 value setter + 派发 input/change，直接赋 value 会被受控输入抹回去。
     */
    private static String fillJs(String code) {
        return "(function(code){try{"
                + "function norm(s){return (s||'').toUpperCase().replace(/[^A-Z0-9]/g,'');}"
                + "var want=norm(code);"
                + "function setter(el,val){"
                + "var d=Object.getOwnPropertyDescriptor(window.HTMLInputElement.prototype,'value');"
                + "if(d&&d.set){d.set.call(el,val);}else{el.value=val;}}"
                + "function fire(el,t){try{el.dispatchEvent(new Event(t,{bubbles:true}));}catch(e){}}"
                + "function sel(){return document.querySelector('input[name=\"user_code\"]:not([type=hidden]),input#user_code:not([type=hidden]),input[autocomplete=\"one-time-code\"]:not([type=hidden])');}"
                + "function readIt(){var one=sel();var a=one?norm(one.value):'';if(a)return a;"
                + "var b=[].slice.call(document.querySelectorAll('input[maxlength=\"1\"]'));"
                + "var s='';for(var i=0;i<b.length;i++)s+=norm(b[i].value);return s;}"
                + "var got=readIt();if(got===want)return 'ok:'+got;"
                + "var boxes=[].slice.call(document.querySelectorAll('input[maxlength=\"1\"]'));"
                + "if(boxes.length>=8){var dg=want.split('');"
                + "for(var i=0;i<8;i++){var el=boxes[i];try{el.focus();}catch(e){}"
                + "setter(el,'');fire(el,'input');setter(el,dg[i]);fire(el,'input');fire(el,'change');fire(el,'keyup');}}"
                + "var one=sel();"
                + "if(one){try{one.focus();}catch(e){}"
                + "setter(one,'');fire(one,'input');"
                + "setter(one,code);fire(one,'input');fire(one,'change');fire(one,'keyup');"
                + "try{if(norm(one.value)!==want){setter(one,code);fire(one,'input');}}catch(e){}}"
                + "var now=readIt();"
                + "return (now===want?'ok:':'bad:')+now;"
                + "}catch(e){return 'err:'+e.message;}})(" + jsonQuote(code) + ");";
    }

    /**
     * 点提交。mode=authorize 先认 name=authorize 那类定向选择器，再退回按文字找；
     * mode=continue 找 Continue / 继续 / 下一步。
     */
    private static String clickJs(String mode) {
        return "(function(m){try{"
                + "var b=null,seen=[];"
                + "if(m==='authorize'){b=document.querySelector('button[name=\"authorize\"],input[name=\"authorize\"],#js-oauth-authorize-btn');}"
                + "if(!b){var all=[].slice.call(document.querySelectorAll('button,input[type=\"submit\"],a.btn,.btn'));"
                + "var want=(m==='authorize')?/authoriz|\\u6388\\u6743|\\u540c\\u610f/i:/continue|\\u7ee7\\u7eed|\\u4e0b\\u4e00\\u6b65|next/i;"
                + "for(var i=0;i<all.length;i++){var el=all[i];"
                + "if(el.disabled||el.offsetParent===null&&el.tagName!=='INPUT')continue;"
                + "var t=((el.innerText||el.value||'')+'').replace(/\\s+/g,' ').trim();"
                + "if(!t)continue;seen.push(t.slice(0,18));"
                + "if(want.test(t)){b=el;break;}}}"
                + "if(!b){var subs=[].slice.call(document.querySelectorAll('button[type=\"submit\"],input[type=\"submit\"]'));"
                + "if(subs.length===1&&!subs[0].disabled&&m==='continue')b=subs[0];}"
                + "if(!b)return 'no:'+seen.join('|');"
                + "b.scrollIntoView({block:'center'});b.focus();b.click();"
                + "return 'click:'+((b.innerText||b.value||'')+'').trim().slice(0,24);"
                + "}catch(e){return 'err:'+e.message}})(" + jsonQuote(mode) + ");";
    }

    /** 样式表一个都没挂上时补的最小样式（深色底 + 大按钮），只是让页面能看能点，不模仿谁的版式。 */
    private static final String FALLBACK_CSS_JS = "(function(){try{"
            + "if(document.styleSheets&&document.styleSheets.length>0)return 'has';"
            + "var s=document.createElement('style');"
            + "s.textContent="
            + "'body{background:#0d1117!important;color:#e6edf3!important;"
            + "font:16px/1.65 -apple-system,Roboto,sans-serif!important;margin:0!important;padding:18px!important}'"
            + "+'h1,h2{font-size:20px!important;font-weight:600!important;margin:18px 0 12px!important;"
            + "padding-bottom:8px!important;border-bottom:1px solid #30363d!important}'"
            + "+'button,input[type=submit]{display:block!important;width:100%!important;padding:15px!important;"
            + "margin:16px 0!important;font-size:16px!important;font-weight:600!important;color:#fff!important;"
            + "background:#238636!important;border:0!important;border-radius:10px!important}'"
            + "+'a{color:#58a6ff!important;text-decoration:none!important}'"
            + "+'ul{padding-left:20px!important;margin:8px 0!important}li{margin:5px 0!important}'"
            + "+'img,svg{max-width:100%!important;height:auto!important}'"
            + "+'code{background:#161b22!important;padding:2px 6px!important;border-radius:4px!important}';"
            + "(document.head||document.documentElement).appendChild(s);return 'injected';"
            + "}catch(e){return 'cerr'}})();";

    // ===== 2.30.181：内置浏览器翻译 =====

    /** 抓页面文字：按纵向位置排序，首屏先翻；同文只留一条；上限 120 段。 */
    private static final String TR_COLLECT_JS = "(function(){try{var body=document.body;if(!body)return '[]';var skip={SCRIPT:1,STYLE:1,NOSCRIPT:1,CODE:1,PRE:1,TEXTAREA:1,SVG:1,CANVAS:1,IFRAME:1,INPUT:1,SELECT:1};function flat(raw){var out='',i,c,ch;for(i=0;i<raw.length;i++){c=raw.charCodeAt(i);ch=raw.charAt(i);out+=((c<32||c===160)?' ':ch);}return out;}function trim(s){var a=0,b=s.length;while(a<b&&s.charCodeAt(a)===32)a++;while(b>a&&s.charCodeAt(b-1)===32)b--;return s.slice(a,b);}function hasLatin(s){var i,c;for(i=0;i<s.length;i++){c=s.charCodeAt(i);if((c>=65&&c<=90)||(c>=97&&c<=122))return true;}return false;}var w=document.createTreeWalker(body,NodeFilter.SHOW_TEXT,null,false),cand=[],t;while((t=w.nextNode())){var p=t.parentNode;if(!p||skip[p.nodeName])continue;var s=trim(flat(t.nodeValue||''));if(s.length<2||s.length>1200)continue;if(!hasLatin(s))continue;var y=1e9;try{var r=p.getBoundingClientRect();y=r.top;}catch(e){}cand.push([s,y]);}if(!cand.length)return '[]';cand.sort(function(a,b){return a[1]-b[1];});var seen={},out=[];for(var i=0;i<cand.length&&out.length<120;i++){var k=cand[i][0];if(seen[k])continue;seen[k]=1;out.push(k);}return JSON.stringify(out);}catch(e){return '[]'}})();";

    /** 回填：按原文做 key 换掉文本节点，原文先存进节点的 __tro 备还原。 */
    private static final String TR_APPLY_JS = "(function(map){try{var body=document.body;if(!body)return -1;var skip={SCRIPT:1,STYLE:1,NOSCRIPT:1,CODE:1,PRE:1,TEXTAREA:1,SVG:1,CANVAS:1,IFRAME:1,INPUT:1,SELECT:1};function flat(raw){var out='',i,c,ch;for(i=0;i<raw.length;i++){c=raw.charCodeAt(i);ch=raw.charAt(i);out+=((c<32||c===160)?' ':ch);}return out;}function trim(s){var a=0,b=s.length;while(a<b&&s.charCodeAt(a)===32)a++;while(b>a&&s.charCodeAt(b-1)===32)b--;return s.slice(a,b);}var w=document.createTreeWalker(body,NodeFilter.SHOW_TEXT,null,false),t,cnt=0;while((t=w.nextNode())){var p=t.parentNode;if(!p||skip[p.nodeName])continue;var raw=t.nodeValue||'';var key=trim(flat(raw));if(!key)continue;var zh=map[key];if(!zh)continue;try{if(!t.__tro)t.__tro=raw;t.nodeValue=raw.replace(key,function(){return zh;});cnt++;}catch(e){}}return cnt;}catch(e){return -1}})(__MAP__);";

    /** 还原：把存过 __tro 的节点换回去，页面不重载，事件还在。 */
    private static final String TR_RESTORE_JS = "(function(){try{var w=document.createTreeWalker(document.body||document.documentElement,NodeFilter.SHOW_TEXT,null,false),t,cnt=0;while((t=w.nextNode())){if(t.__tro){try{t.nodeValue=t.__tro;delete t.__tro;cnt++;}catch(e){}}}return cnt;}catch(e){return -1}})();";

    private TextView trBtn;
    private boolean trBusy;
    private boolean trDone;
    private java.util.List<String> trSrc;

    private void wireTranslate() {
        trBtn = findViewById(R.id.tr);
        if (trBtn == null) return;
        trBtn.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                toggleTranslate();
            }
        });
    }

    private void toggleTranslate() {
        if (trBusy || web == null) return;
        if (trDone) {
            restorePage();
            return;
        }
        collectAndTranslate();
    }

    private void collectAndTranslate() {
        trBusy = true;
        trBtn.setText("译中");
        hint.setVisibility(View.VISIBLE);
        hint.setText("正在看这页有什么要翻…");
        web.evaluateJavascript(TR_COLLECT_JS, new android.webkit.ValueCallback<String>() {
            @Override
            public void onReceiveValue(String r) {
                java.util.List<String> list = parseStrArray(r);
                if (list == null || list.isEmpty()) {
                    trFail("这页没抓到要翻的字（可能整页都是中文）");
                    return;
                }
                if (!Tr.needTranslate(list)) {
                    trFail("这页本来就是中文");
                    return;
                }
                trSrc = list;
                hint.setText("正在翻 0/" + trSrc.size() + " 段…");
                chunk(0);
            }
        });
    }

    /** 一段一段往上贴：翻好一块先回填一块，首屏先变中文，不等整页。 */
    private void chunk(final int from) {
        if (trSrc == null) return;
        if (from >= trSrc.size()) {
            trFinish();
            return;
        }
        final int to = Math.min(from + 18, trSrc.size());
        final java.util.List<String> part =
                new java.util.ArrayList<String>(trSrc.subList(from, to));
        Tr.lines(this, part, new Tr.Cb() {
            @Override
            public void onLines(java.util.List<String> lines, boolean translated) {
                if (!translated) return;
                if (lines != null && !lines.isEmpty()) {
                    java.util.Map<String, String> map = new java.util.LinkedHashMap<String, String>();
                    for (int i = 0; i < part.size() && i < lines.size(); i++) {
                        String o = part.get(i);
                        String t = lines.get(i);
                        if (o != null && t != null && !t.equals(o)) map.put(o, t);
                    }
                    if (!map.isEmpty()) applyChunk(map);
                }
                if (hint != null && trSrc != null) {
                    hint.setText("正在翻 " + to + "/" + trSrc.size() + " 段…");
                }
                chunk(to);
            }
        });
    }

    private void applyChunk(java.util.Map<String, String> map) {
        if (web == null || map.isEmpty()) return;
        String json;
        try {
            json = new org.json.JSONObject(map).toString();
        } catch (Throwable e) {
            return;
        }
        try {
            web.evaluateJavascript(TR_APPLY_JS.replace("__MAP__", json), null);
        } catch (Throwable ignored) {
        }
    }

    private void trFinish() {
        trBusy = false;
        trDone = true;
        trBtn.setText("原文");
        if (hint != null) {
            hint.setText("翻好了，点「原文」看回原文");
            hint.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (hint != null && !trBusy) hint.setVisibility(View.GONE);
                }
            }, 2200);
        }
    }

    private void trFail(String msg) {
        trBusy = false;
        trBtn.setText("翻译");
        if (hint != null) {
            hint.setText(msg);
            hint.setVisibility(View.VISIBLE);
        }
    }

    private void restorePage() {
        if (web == null) return;
        try {
            web.evaluateJavascript(TR_RESTORE_JS, null);
        } catch (Throwable ignored) {
        }
        trDone = false;
        trBtn.setText("翻译");
        trSrc = null;
        if (hint != null) {
            hint.setText("已切回原文");
            hint.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (hint != null) hint.setVisibility(View.GONE);
                }
            }, 1400);
        }
    }

    /** evaluateJavascript 回来的是 JSON 编码过的 JS 返回值，先解一层再当数组读。 */
    private static java.util.List<String> parseStrArray(String raw) {
        if (raw == null || raw.length() < 3) return null;
        try {
            Object inner = new org.json.JSONTokener(raw).nextValue();
            if (!(inner instanceof String)) return null;
            String body = (String) inner;
            if (!body.startsWith("[")) return null;
            org.json.JSONArray a = new org.json.JSONArray(body);
            java.util.List<String> out = new java.util.ArrayList<String>();
            for (int i = 0; i < a.length(); i++) {
                String v = a.optString(i, "");
                if (v != null && !v.isEmpty()) out.add(v);
            }
            return out;
        } catch (Throwable e) {
            return null;
        }
    }

    private static String jsonQuote(String s) {
        StringBuilder b = new StringBuilder("\"");
        for (int i = 0; i < s.length(); i++) {
            char ch = s.charAt(i);
            if (ch == '"' || ch == '\\') b.append('\\').append(ch);
            else if (ch < 0x20) b.append(String.format("\\u%04x", (int) ch));
            else b.append(ch);
        }
        return b.append('"').toString();
    }

    /**
     * 架隧道 + 让 WebView 走它。
     * ProxyController 是 WebView 全局设置，所以进这个页面才设、走就清 —— 不影响 App 里别的网络。
     */
    /** 2.30.238：授权页直连失败后只切一次隧道，避免来回弹。 */
    private boolean tunnelRetried = false;

    private void startGhTunnel() {
        try {
            tunnel = GhTunnel.begin();
            androidx.webkit.ProxyConfig cfg = new androidx.webkit.ProxyConfig.Builder()
                    .addProxyRule("127.0.0.1:" + tunnel.port())
                    .build();
            androidx.webkit.ProxyController.getInstance().setProxyOverride(
                    cfg, new java.util.concurrent.Executor() {
                        @Override
                        public void execute(Runnable command) {
                            command.run();
                        }
                    }, new Runnable() {
                        @Override
                        public void run() {
                        }
                    });
        } catch (Throwable e) {
            tunnel = null;
        }
    }

    /** 从授权页回来：立刻催一次轮询，别让用户干等下一拍。 */
    private void pokeLogin() {
        if (TextUtils.isEmpty(getIntent().getStringExtra(EXTRA_USER_CODE))) return;
        try {
            GhLoginSheet.poke();
        } catch (Throwable ignored) {
        }
    }

    private void stopGhTunnel() {
        try {
            androidx.webkit.ProxyController.getInstance().clearProxyOverride(
                    new java.util.concurrent.Executor() {
                        @Override
                        public void execute(Runnable command) {
                            command.run();
                        }
                    }, new Runnable() {
                        @Override
                        public void run() {
                        }
                    });
        } catch (Throwable ignored) {
        }
        if (tunnel != null) {
            tunnel.shutdown();
            tunnel = null;
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    @Override
    protected void onDestroy() {
        pokeLogin();
        stopGhTunnel();
        try {
            android.webkit.CookieManager.getInstance().flush();   // 2.30.238：登录态落盘，下次不用重登
        } catch (Throwable ignored) {
        }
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
