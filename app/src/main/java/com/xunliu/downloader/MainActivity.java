package com.xunliu.downloader;

import android.app.Dialog;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.ColorDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import com.xunliu.downloader.log.ResumeTrace;
import com.xunliu.downloader.log.Track;
import com.xunliu.downloader.log.Motion;
import com.xunliu.downloader.log.DisplayWatch;
import com.xunliu.downloader.log.RenderWatch;
import com.xunliu.downloader.log.ScrollWatch;
import com.xunliu.downloader.log.ClickChain;

import java.io.File;
import java.util.List;
import java.util.Locale;

public class MainActivity extends AppCompatActivity implements DownloadEngine.Listener {


    /** 2.30.84：强调色不再写死品牌蓝，直接取当前主题（切主题整页一起变）。 */
    private int ACCENT() {
        return Theme.accent(this);
    }

    private static final int BTN_FROM = 0xFF5B93F8;
    private static final int BTN_TO = 0xFF3B7BF6;

    private DownloadEngine engine;
    private TaskAdapter adapter;

    private LinearLayout navBar;
    private TextView msgBadge;
    private TextView followBadge;
    private final android.os.Handler watchLoop = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable watchTick;
    private boolean watchLoopOn = false;
    private EditText searchInput;
    private TextView storeLabel;
    private TextView storeHint;
    /** 旧列表容器（首页列表开关关闭时才有值）：普通 LinearLayout，行 View 逐帧塞入。 */
    private LinearLayout repoList;
    /** 新列表容器（默认）：整页唯一滚动者，头部 / 仓库行 / 尾部都是它的 item。 */
    private androidx.recyclerview.widget.RecyclerView homeList;
    private androidx.recyclerview.widget.ConcatAdapter listAdapter;
    private View headerView, footerView;
    /** 新版走 RecyclerView：「换一批 / 加载更多」只改数据 + notify，不手工 addView。 */
    private boolean useRv = false;
    /** 正在逐帧塞行（这期间不再触发「触底续页」，否则会重复请求）。 */
    private boolean rendering = false;
    /** 已塞进容器的行 ViewHolder（异步状态回来时按顺序重绑，不用整表重建）。 */
    private final java.util.List<StoreAdapter.VH> rowVHs = new java.util.ArrayList<>();
    private StoreAdapter storeAdapter;
    private final java.util.List<Repo> repos = new java.util.ArrayList<>();
    /** 真正交给 RecyclerView 渲染的窗口，随滚动分批追加，避免一次铺几百个 View 卡死。 */
    private final java.util.List<Repo> shownRepos = new java.util.ArrayList<>();
    private static final int SHOW_CHUNK = 10;
    /** 一批推荐的目标条数：首屏至少 6 条，正常凑到 10 条（下方文案的数量必须等于真正渲染出来的条数）。 */
    private static final int REC_BATCH = 10;
    /** 一批推荐的最少条数：少于这个数就换关键词继续补，绝不让用户只看到 3 条。 */
    private static final int REC_MIN = 6;
    /** 「换一批」最多补几轮，防止一直空转（3 次已经能覆盖 100 条/页取不到的情况）。 */
    private static final int REC_FILL = 3;
    /** 换一批 + 加载更多累计最多留这么多条。 */
    private static final int REC_MAX = 120;
    private boolean searchingMode = false;
    private int recPage = 0;
    private String recQuery = null;
    private int recRetry = 0;
    /** 「换一批」为了凑够条数已经补了几轮（每次换一批清零）。 */
    private int recFill = 0;
    /** 已经收工的那一轮 reqSeq：迟到的旧回调看到它就直接丢。 */
    private int recDoneReq = -1;
    private final java.util.Random recRnd = new java.util.Random();
    private Runnable recFuse;
    /** 固定兜底词：不依赖分类种子词，保证任何分类都有一条能出货的链。 */
    private static final String[] REC_FALLBACK = {
            "android", "magisk", "lsposed", "kernelsu", "zygisk",
            "android app", "open source android", "github android tool"
    };
    /** 一次「换一批」最多试几个候选词。 */
    private static final int REC_TRY = 8;
    /** 一次「换一批」的总预算：超了就用手里已有的，没有则兜底热门，绝不再转圈。 */
    private static final long REC_CHAIN_MS = 14000;
    private final java.util.Set<String> seen = new java.util.HashSet<>();
    private TextView pullTip;
    private final java.util.Map<String, TextView> catChips = new java.util.LinkedHashMap<>();
    private TextView btnMore;
    private LinearLayout historyRow;
    private View catScroll;
    // 热门筛选项：跟手机版「探索 → 热门」顶部那三个一致
    private String trendSince = "daily";
    private String trendLang = "";
    private String trendSpoken = "zh";
    private LinearLayout trendBar;
    private TextView trendChipSince, trendChipLang, trendChipSpoken;
    /** 热榜筛选条的外层滚动容器（2.30.55 起独立成一行）。 */
    private View trendWrap;
    private View historyScroll;
    private String currentCat = "全部";
    private boolean loadingStore = false;
    /** 发现排序（Discover.SORT_*）：只在「全部」这个分类下生效，「换一批」用它换主榜。 */
    private String recSort = Discover.SORT_MIX;
    /** 发现轮次：每「换一批」+1，Discover 用它轮换 1~3 页，避免每次同一屏。 */
    private int recRound = 0;
    /** 首页「推荐排序」小入口（只在「全部」分类显示）。 */
    private TextView sortEntry;
    /** 推荐区标题（「发现开源应用 / 热门仓库 / 某分类」）。 */
    private TextView storeTitle;
    private View repoSkeleton;

    /** 骨架延迟显示的时长（2.16.4）：200ms 内数据回来就一次都不显示。 */
    private static final long SKELETON_DELAY_MS = 200;

    /** 「换一批 / 加载更多」连点节流间隔（2.16.4）。 */
    private static final long TAP_GAP_MS = 250;   // 2.30.8：原 600，连点被吞得太明显

    private final android.os.Handler uiHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable skeletonRunnable;      // 还没到点的骨架显示任务（null = 没有）
    private long lastStoreTapAt = 0;        // 上次点「换一批/加载更多」的 uptime（毫秒）

    /** 本批已经「要不到新东西」了（2.16.4）：滑到底不再反复发请求，换一批时复位。 */
    private boolean recExhausted = false;
    private boolean pullActive = false;
    private int reqSeq = 0;
    private ScrollView scroll;
    private View content;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        long actStart = android.os.SystemClock.uptimeMillis();   // 启动分解：act_ms / inflate_ms 的起点
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        Anim.ON = Prefs.animOn(this);

        // Android 15+ 强制 edge-to-edge，这里显式接管系统栏，避免内容被状态栏/导航栏压住
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        // 系统栏区域透出来的是极光，不是系统默认的黑底
        try {
            android.view.Window w = getWindow();
            if (android.os.Build.VERSION.SDK_INT < 35) {
                w.setStatusBarColor(0x00000000);
                w.setNavigationBarColor(0x00000000);
            }
            w.setBackgroundDrawable(Ui.pageBg(this));
        } catch (Throwable ignored) {
        }

        // 启动分解（2.16.4）：act_ms / inflate_ms 分开量，再连等两帧拿 layout_ms。
        // 为什么两个回调：Choreographer 的回调在**这一帧开始之前**触发，所以第一个回调只知道
        // 「首帧要画了」，第一个回调里再排一个，才能落到「首帧已经画完」的时刻 —— 差值就是
        // 首帧的 measure + layout + draw。
        final long actPreMs = android.os.SystemClock.uptimeMillis() - actStart;
        final long inflStart = android.os.SystemClock.uptimeMillis();
        setContentView(R.layout.activity_main);
        final long inflateMs = android.os.SystemClock.uptimeMillis() - inflStart;
        try {
            final long processMs = App.APP_ONCREATE_START > 0 ? App.APP_ONCREATE_START - App.T0 : -1;
            final long appMs = (App.APP_READY_AT > 0 && App.APP_ONCREATE_START > 0)
                    ? App.APP_READY_AT - App.APP_ONCREATE_START : -1;
            android.view.Choreographer.getInstance().postFrameCallback(
                    new android.view.Choreographer.FrameCallback() {
                        @Override
                        public void doFrame(long frameTimeNanos) {
                            final long firstMs = android.os.SystemClock.uptimeMillis() - App.T0;
                            final long t1 = System.nanoTime();
                            android.view.Choreographer.getInstance().postFrameCallback(
                                    new android.view.Choreographer.FrameCallback() {
                                        @Override
                                        public void doFrame(long f2) {
                                            // 首帧 vsync → 第二帧 vsync：首帧自己的布局+绘制花掉的时间
                                            long layoutMs = (System.nanoTime() - t1) / 1000000L;
                                            com.xunliu.downloader.log.Track.appReady(
                                                    processMs, appMs, actPreMs, inflateMs, firstMs, layoutMs);
                                        }
                                    });
                        }
                    });
        } catch (Throwable ignored) {
        }
        // 请求这块屏能给到的最高刷新率，并记一条 fps.request（requested_hz / actual_hz / 设置方式）。
        // 很多机器默认锁 60Hz，不显式请求就用不上 90/120；请求失败也不影响功能，日志里 actual_hz 会显示真实值。
        DisplayWatch.requestHighFrameRate(getWindow());
        // 渲染侧逐帧拆解（FrameMetrics，API 24+）：每 5 秒一条 render.thread，
        // 触摸那一帧额外一条 input.latency —— 只读系统给的数，不额外测量、不占主线程。
        RenderWatch.attach(getWindow());
        Ui.bars(this, Prefs.dark(this));
        // 会流动的极光底（跟着主题换色），替换掉 XML 里那张静态图
        // 2.18.0：HyperGO 目标稿是柔和静态极光，改用 bg_aurora_glass 静态 Drawable，
        // 不再叠加自绘流动背景（少一个全屏自绘层，滚动更稳）。
        // 120Hz 机型：**不再**在这里调 Ui.highRefresh()。
        // 2.16.4 修的是「同一个窗口被两次 setAttributes」：上面 DisplayWatch.requestHighFrameRate
        // 已经用 preferredDisplayModeId 设过一遍（还记了 fps.request），这里再用
        // preferredRefreshRate 覆盖一次，等于后一次把前一次的选择顶掉，日志里的 requested_hz
        // 也就不是最终生效的值。高刷只留一个入口，见 Ui.highRefresh 的注释。

        TextView titleV = findViewById(R.id.title);
        if (titleV != null) {
            titleV.setText("商店就绪");
            titleV.setTextSize(26f);
            titleV.setTextColor(Ui.col(this, R.color.ink));
        }
        TextView ver = findViewById(R.id.verChip);
        if (ver != null) {
            ver.setText("v" + AppConfig.VERSION_NAME + " · 站内直下 · 云端编译");
            ver.setBackground(Ui.chip(this, Ui.R_BTN));
            ver.setVisibility(View.GONE);   // 2.18.3：目标稿把版本号放进副标题，首页不再顶一个 chip
        }
        refreshHomeSub();
        // 2.30.85：首页「检查更新」整块下线（公告顶到它原来的位置），手动更新走设置页/弹窗
        View sortEntry = findViewById(R.id.sortEntry);
        if (sortEntry instanceof TextView) ((TextView) sortEntry).setTextColor(ACCENT());

        engine = DownloadEngine.get(this);
        engine.setMaxRunning(Prefs.dlMax(this));   // 最多同时下载任务数（默认 1）
        engine.setListener(this);

        scroll = findViewById(R.id.scroll);
        content = findViewById(R.id.content);
        // 2.30.7：整页 RecyclerView 的首页方案整体下线，首页只保留 ScrollView + 手写行这一套。
        // 那套做法的死结：把同一个固定 View 当 RecyclerView 的 item（ConcatAdapter 里的 OneView）。
        // 列表复用/预取（GapWorker）会把这个 View 从旧 holder 挪到新 holder，ConcatAdapter 的
        // wrapper 记账跟不上，于是手滑/抛滑时随机炸：
        //   IllegalStateException: Cannot find wrapper for ViewHolder ... not bound by this adapter
        //   at ConcatAdapterController.getWrapper / onFailedToRecycleView
        // 启动那一下套壳能兜住（2.30.6 已证），但滚动这条路在原理上兜不住：单实例 View 天生不能当
        // 可复用 item。要新版整页列表，得让头/尾是真正独立的 item View（重新 inflate、监听器重挂），
        // 那不是开关能解决的，留到以后重做。
        // R.id.homeList 仍在布局里，但永远 GONE；Prefs.homeRv() 还能读，只是不再影响首页。
        useRv = false;
        if (content == null) content = scroll;
        // 2.30.59 适配：横向留白跟屏宽走。窄屏（<360dp，多是 4.7" 及以下或开了显示放大）收到 14dp，
        // 平板/折叠展开（>=600dp）放到 28dp 并给内容居中限宽，字不会被拉到一行太长的阅读宽度。
        final int swDp = getResources().getConfiguration().screenWidthDp;
        final int padH = swDp < 360 ? 14 : (swDp >= 600 ? 28 : 20);
        if (useRv) {
            homeList.setPadding(dp(padH), statusBarHeight() + dp(14), dp(padH), dp(150));
        } else {
            // 2.30.86：顶部留白全部交给吸顶带，内容 0dp 起排，快捷入口紧贴历史记录下面
            content.setPadding(dp(padH), 0, dp(padH), dp(150));
        }
        setupStickyHead(padH);
        // 2.30.103：底部那条实色垫删掉。它当年是为了压住黑缝，但也把胶囊后面的内容一起盖死了，
        // 现在每层都自带不透明 pageBg，不需要这块，删掉后列表能真正滚到胶囊底下透过来。
        // 2.30.92：decor 兜一个单色底。切页动画中间两页都在半透明，
        // 底下垫一层不透明的页面色，就不会在空档里闪出窗口/系统的黑。
        try {
            getWindow().getDecorView().setBackgroundColor(Theme.bgBottom(this));
        } catch (Throwable ignored) {
        }
        // 2.30.89：root 自己铺一遍主题背景。整页以前依赖窗口那层，底部/切换瞬间露出的就是窗口层，
        // 系统那条东西透上来就是黑边；现在 app 第一层就有底。
        try {
            View rootBg = findViewById(R.id.root);
            if (rootBg != null) rootBg.setBackground(Ui.pageBg(this));
        } catch (Throwable ignored) {
        }
        navBar = findViewById(R.id.navBar);

        // 全局悬浮机器人：不在某个 tab 里，挂在最外层，切页面也不消失
        attachBotBall();
        ensureLocationPermission();

        // 目标稿是整屏极光底：不再把主界面塞进一块圆角白卡里（那层白会盖掉蓝→薄荷渐变）
        View rootView = findViewById(R.id.root);
        if (rootView != null) {
            rootView.setBackground(Ui.pageBg(this));
            rootView.setPadding(0, 0, 0, 0);
        }




        buildHomeBar();

        setupStore();
        repoSkeleton = findViewById(R.id.repoSkeleton);
        setupNav();
        msgBadge = (TextView) findViewById(R.id.msgBadge);
        followBadge = (TextView) findViewById(R.id.followBadge);
        // 角标要探出图标边界，祖先容器不能裁剪，否则会被切掉一半（数字就成了一条红边）
        unclip(findViewById(R.id.navMsgIcon));
        unclip(findViewById(R.id.navFollowIcon));
        applyWindowInsets();
        refresh();
        // 首屏只做「看得见的那一块」：分类行 / 趋势条 / 推荐列表都放到下一帧再建，
        // 这样启动时第一帧能先出来（之前实测启动有一次 766ms、600ms 的单帧卡顿，就发生在这几段里）。
        // 2.30.4：整条尾巴套护栏，异常不再把进程带走，类名+行号写进 cat=crash。
        safePost("home.post", new Runnable() {
            @Override
            public void run() {
                buildCatRow();
                buildTrendBar();
                setupPullRefresh();
                // 2.30.57：取数挪到下一帧。上面三段已经塞满一帧（日志 main.msg 559ms 就是这里），
                // 再把三条网络请求的启动一起压进来，首屏那一下就更卡了。
                View h = pageHost();
                if (h != null) {
                    h.post(new Runnable() {
                        @Override public void run() {
                            safe("home.load", new Runnable() {
                                @Override public void run() { loadRecommend(true); }
                            });
                        }
                    });
                } else {
                    loadRecommend(true);
                }
            }
        });
        safe("home.quickEntries", new Runnable() {
            @Override public void run() { buildQuickEntries(); }
        });
        // 2.30.26：净化模式最后落一次（快捷入口 / 悬浮钮此时都已建好，收起来才干净）
        safe("home.purify", new Runnable() {
            @Override public void run() { applyPurify(); }
        });
        safe("home.enterAnim", new Runnable() {
            @Override public void run() { enterAnimation(); }
        });
        // 从别处（仓库详情点了「关注」）带过来的意图：进页面后直接盖到「关注」面板
        if (getIntent() != null && getIntent().getBooleanExtra("tab_follow", false)) {
            safePost("home.tabFollow", new Runnable() {
                @Override public void run() { openFollowTab(); }
            });
        }
    }

    /**
     * 首页尾巴的护栏：异常不带走进程，类名 + 首行行号写进 cat=crash，
     * 下次进「日志诊断」直接能看到是哪一句，比等着用户口述"又闪退了"快得多。
     */
    private void safe(String tag, Runnable r) {
        if (r == null) return;
        try {
            r.run();
        } catch (Throwable t) {
            String at = "?";
            try {
                StackTraceElement[] st = t.getStackTrace();
                if (st != null && st.length > 0) {
                    at = st[0].getClassName() + "." + st[0].getMethodName() + ":" + st[0].getLineNumber();
                }
            } catch (Throwable ignored) {
            }
            try {
                org.json.JSONObject d = new org.json.JSONObject();
                d.put("tag", tag);
                d.put("at", at);
                d.put("stage", "home.tail");
                com.xunliu.downloader.log.Logx.eventError(
                        com.xunliu.downloader.log.Logx.CRASH, "home_tail",
                        tag + " " + t.getClass().getSimpleName() + " @" + at, d);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 投到当前滚动者上执行，宿主取不到就地跑，不对 null 调 post。 */
    private void safePost(final String tag, final Runnable body) {
        if (body == null) return;
        Runnable wrapped = new Runnable() {
            @Override public void run() { safe(tag, body); }
        };
        View host = pageHost();
        if (host != null) host.post(wrapped);
        else safe(tag, body);
    }

    /** 顶栏时钟：每秒对一次，秒位才走得动。只改一个 TextView，开销可以忽略。 */
    /** AI 按温度写的暖心问候（空 = 还没拿到，用本地规则兜底）。 */
    private String aiGreet = "";

    private final Runnable skyTick = new Runnable() {
        @Override
        public void run() {
            TextView title = findViewById(R.id.title);
            if (title == null) return;
            title.setText(Sky.clockSec());
            title.removeCallbacks(this);
            title.postDelayed(this, 1000);
        }
    };

    /**
     * 顶栏「05:34 · 26°C 多云」+ 副信息首行的生活建议（2.30.55）。
     * 先读缓存秒显，再后台拉一次；拉到就重画一遍。
     */
    private void refreshSky() {
        final TextView brand = findViewById(R.id.brandName);   // 2.30.100 已从布局移除
        if (brand == null && findViewById(R.id.title) == null) return;
        // 心跳只在 applySky 里挂一次：这里再 post 一遍会变成每秒走两格
        applySky();
        Sky.warm(this, new Runnable() {
            @Override
            public void run() {
                applySky();
                refreshHomeSub();
            }
        });
    }

    /**
     * 把当前天气写到界面上（2.30.56）。
     * 大字(title) = 「10°C 多云」；到了秒的时钟退回左上角小字；
     * 右上角那块 190dp 透明区换成天气动画（雨丝 / 雪花 / 光晕 / 飘云 / 雾带）。
     */
    private void applySky() {
        // 2.30.58：时间在上（大字，走到秒），天气在下（一枚会动的小图标 + 天气词 + 温度）。
        // 「商店就绪」和「某地区最高/最低温」都撤了，问候交给 AI。
        TextView title = findViewById(R.id.title);
        if (title != null) {
            title.setText(Sky.clockSec());
            // 2.30.100：时间换窄体字（sans-serif-condensed），数字等宽瘦长，像钟表盘；
            // 字距 +0.03，数字之间透一点气，比默认粗体干净。
            try {
                title.setTypeface(android.graphics.Typeface.create("sans-serif-condensed", android.graphics.Typeface.BOLD));
                title.setLetterSpacing(0.03f);
            } catch (Throwable ignored) {
            }
            title.setTextSize(getResources().getConfiguration().screenWidthDp < 360 ? 30f : 36f);
            title.setTextColor(Ui.col(this, R.color.ink));
            title.removeCallbacks(skyTick);
            title.postDelayed(skyTick, 1000);
        }
        ViewGroup heroCol = null;
        View col = findViewById(R.id.heroCol);
        if (col instanceof ViewGroup) heroCol = (ViewGroup) col;
        if (heroCol != null && title != null) {
            LinearLayout row = null;
            View oldRow = heroCol.findViewWithTag("weatherRow");
            if (oldRow instanceof LinearLayout) {
                row = (LinearLayout) oldRow;
            } else {
                row = new LinearLayout(this);
                row.setTag("weatherRow");
                row.setOrientation(LinearLayout.HORIZONTAL);
                // 2.30.71：顶栏整块居中，天气行跟着居中排（文字在左、动画在右的相对顺序不变）
                row.setGravity(Gravity.CENTER_HORIZONTAL | Gravity.CENTER_VERTICAL);

                // 2.30.59：文字在左、动画在右（用户要的这个顺序），文字吃掉剩余宽度、贴左
                row.setLayoutParams(new LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

                TextView word = new TextView(this);
                word.setTag("weatherWord");
                word.setTextSize(15f);
                word.setIncludeFontPadding(false);
                word.setGravity(Gravity.CENTER);
                word.setTextColor(Ui.col(this, R.color.ink_brand));
                word.getPaint().setFakeBoldText(true);
                // 2.30.101：文字占满整行、只加左侧 44dp。行宽减掉右侧图标 44dp 后，
                // 内容区正好是 [44, w-44]，中心 = w/2，和多云那行文字的视觉中心一起压到时间中心上。
                LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(0, -1, 1f);
                row.addView(word, wlp);
                word.setPadding(dp(44), 0, 0, 0);

                WeatherFx mini = new WeatherFx(this);
                mini.setTag("weatherMini");
                mini.setCompact(true);
                LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(dp(34), dp(34));
                mlp.leftMargin = dp(10);
                row.addView(mini, mlp);

                // 宽必须 -1：heroCol 是 match_parent，这样 34dp 动画才真落到行尾（屏幕右侧）
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.topMargin = dp(6);
                heroCol.addView(row, Math.min(heroCol.getChildCount(),
                        heroCol.indexOfChild(title) + 1), rlp);
            }
            WeatherFx mini = null;
            TextView word = null;
            View mv = row.findViewWithTag("weatherMini");
            if (mv instanceof WeatherFx) mini = (WeatherFx) mv;
            View wv = row.findViewWithTag("weatherWord");
            if (wv instanceof TextView) word = (TextView) wv;
            String big = Sky.big(this);
            if (mini != null) mini.setCode(Sky.code(this));
            if (word != null) {
                word.setText(TextUtils.isEmpty(big) ? "" : big);
                word.setVisibility(TextUtils.isEmpty(big) ? View.GONE : View.VISIBLE);
            }
            row.setVisibility(TextUtils.isEmpty(big) ? View.GONE : View.VISIBLE);
            // 2.30.64：长按天气行换城市。挂 VPN 自动定位会跑到国外，手动选一次最省事
            row.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    pickSkyCity();
                    return true;
                }
            });
        }
        // 右上角那枚 190dp 的大动画撤掉（用户在 34dp 天气行里要的就是它，屏幕上留两处会打架）
        View hero = findViewById(R.id.heroBox);
        if (hero instanceof android.widget.FrameLayout) {
            View big = ((android.widget.FrameLayout) hero).findViewWithTag("weatherFx");
            if (big != null && big.getParent() instanceof android.widget.FrameLayout) {
                ((android.widget.FrameLayout) big.getParent()).removeView(big);
            }
        }
        // AI 暖心问候：先本地规则顶上，AI 写完再替换（同一小时只请求一次）
        SkyAi.greet(this, Sky.temp(this), Sky.code(this), Sky.city(this), new SkyAi.Callback() {
            @Override
            public void onText(String text) {
                if (TextUtils.isEmpty(text)) return;
                aiGreet = text;
                refreshHomeSub();
            }
        });
    }

    /** 天气城市选择器：自动 / 手动列。选完立刻重算，并提示当前是哪种。 */
    private void pickSkyCity() {
        String[] names = Sky.spotNames();
        final String cur = Sky.manualName(this);
        String[] items = new String[names.length + 1];
        items[0] = "自动（按网络判断）" + (cur.isEmpty() ? "（当前）" : "");
        for (int i = 0; i < names.length; i++) {
            items[i + 1] = names[i] + (names[i].equals(cur) ? "（当前）" : "");
        }
        new android.app.AlertDialog.Builder(this)
                .setTitle("天气城市")
                .setItems(items, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int which) {
                        if (which == 0) {
                            Sky.setManual(MainActivity.this, "");
                            toast("已改回自动定位");
                        } else {
                            String n = Sky.spotNames()[which - 1];
                            Sky.setManual(MainActivity.this, n);
                            toast("天气城市改成 " + n);
                        }
                        refreshSky();
                    }
                })
                .setMessage("挂 VPN 时自动定位会跑到国外（温度差十几度），手动选一次永久生效。")
                .setNegativeButton("取消", null)
                .show();
    }

    // ==================== 公告（2.30.60）====================

    private NoticeCarousel noticeBar;
    private String noticeSig = "";   // N 条公告的 id 序列；没变就不重建，避免每次回前台重挂、重复入场动画

    /** 启动时拉一次公告（5 分钟内不重复发请求），拉完或命中缓存都会重新渲染横幅。 */
    private void bootNotice() {
        Notice.refresh(this, new Runnable() {
            @Override
            public void run() {
                renderNotice();
            }
        });
    }

    /**
     * 2.30.63：首页公告改成「一张卡装 N 条、自动轮播」。
     * 位置不变，still 挂在 heroCol 最末。0 条就整条移除，1 条就是静态卡，2 条以上开始自动翻。
     */
    private void renderNotice() {
        View col = findViewById(R.id.heroCol);
        if (!(col instanceof LinearLayout)) return;
        LinearLayout hero = (LinearLayout) col;

        final java.util.List<Notice.Item> list = Notice.pickAll(this);
        String sig = sigOf(list);

        // 内容没变：什么都不做。以前每次 onResume 都 remove+add，横幅会重新跑入场动画
        if (sig.equals(noticeSig) && noticeBar != null && noticeBar.getParent() == hero) return;
        if (list.isEmpty() && noticeBar == null) return;

        // 2.30.68：不信单实例引用。重画前把 heroCol 里所有旧轮播卡逐个子 View 摘掉，
        // 之前只 remove 一个引用，出错时就会并排挂两条一模一样的公告卡。
        for (int i = hero.getChildCount() - 1; i >= 0; i--) {
            if (hero.getChildAt(i) instanceof NoticeCarousel) hero.removeViewAt(i);
        }
        noticeBar = null;
        noticeSig = sig;

        if (list.isEmpty()) return;

        NoticeCarousel car = new NoticeCarousel(this);
        car.setItems(list);
        car.setOnOpen(new NoticeCarousel.OnOpen() {
            @Override
            public void open(Notice.Item it, int index, int total) {
                showNotice(it);
            }
        });
        car.setOnRefresh(new NoticeCarousel.OnRefresh() {
            @Override
            public void refresh() {
                toast("正在刷新公告…");
                Notice.refreshNow(MainActivity.this, new Runnable() {
                    @Override
                    public void run() {
                        renderNotice();
                        toast("公告已是最新");
                    }
                });
            }
        });

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = dp(10);   // 2.30.102：公告条再收 2dp
        hero.addView(car, blp);
        noticeBar = car;
        Anim.fadeUp(car, 120);

        // 紧急公告：N 条里只要有一条 urgent 没读过，就自己弹一次（停服/漏洞这类必须砸到脸上）
        for (int i = 0; i < list.size(); i++) {
            final Notice.Item it = list.get(i);
            if (it.urgent() && !Notice.read(this, it)) {
                car.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing()) showNotice(it);
                    }
                }, 600);
                break;
            }
        }
    }

    /** 公告列表的指纹：id 顺序 + 条数。用于判断「这次要不要重画」。 */
    private static String sigOf(java.util.List<Notice.Item> l) {
        StringBuilder sb = new StringBuilder();
        for (Notice.Item it : l) sb.append(it.id).append('|');
        return sb.toString();
    }

    /** 弹窗里的上一条/下一条箭头：32dp 方形、半透明底、主色字，不可用时灰掉。 */
    private TextView navArrow(String s, boolean enabled) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(17f);
        t.setIncludeFontPadding(false);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(enabled ? Ui.col(this, R.color.accent) : Ui.textHint(this));
        t.setBackground(Ui.subtle(this, Ui.R_BTN));
        t.setEnabled(enabled);
        t.setAlpha(enabled ? 1f : 0.45f);
        if (enabled) Anim.press(t, 0.92f);
        return t;
    }

    private int levelColor(Notice.Item it) {
        if (it != null && Notice.LEVEL_URGENT.equals(it.level)) return 0xFFE5484D;
        if (it != null && Notice.LEVEL_WARN.equals(it.level)) return 0xFFF0A020;
        return Ui.col(this, R.color.accent);
    }

    /** 相对时间：刚/分钟/小时/天。公告弹窗里标「多久前同步的」用。 */
    private static String ago(long at) {
        long d = System.currentTimeMillis() - at;
        if (d < 60_000L) return "刚刚";
        if (d < 3_600_000L) return (d / 60_000L) + " 分钟前";
        if (d < 86_400_000L) return (d / 3_600_000L) + " 小时前";
        return (d / 86_400_000L) + " 天前";
    }

    /** 正文压成一行给横幅用：换行变空格、连续空白合一。 */
    private static String oneLine(String body) {
        if (body == null) return "";
        String s = body.replace('\r', ' ').replace('\n', ' ').trim().replaceAll("\\s+", " ");
        return s.length() > 60 ? s.substring(0, 60) + "…" : s;
    }

    /**
     * 公告详情弹窗：圆角 20dp 居中卡，正文可滚动，一个「知道了」，有 action 时多一个「去看看」。
     * urgent 不允许点外部关，只能按知道了——避免紧急通知被一划就没了。
     */
    private void showNotice(final Notice.Item it) {
        // 2.30.65：退到后台/正在退出时不弹，防 BadTokenException（多机型闪退头号原因）
        if (isFinishing()) return;
        if (android.os.Build.VERSION.SDK_INT >= 17 && isDestroyed()) return;
        // 2.30.63：多条公告时，弹窗里能左右翻，不用关掉再点横幅
        final java.util.List<Notice.Item> all = Notice.pickAll(this);
        int pos = -1;
        for (int i = 0; i < all.size(); i++) {
            if (all.get(i).id.equals(it.id)) {
                pos = i;
                break;
            }
        }
        final int idx = pos;
        final int total = all.size();

        final Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(20), dp(20), dp(20), dp(16));
        card.setBackground(Ui.cardSolid(this, Ui.R_CARD));
        Ui.clipRound(card, 20f);

        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        View dot = new View(this);
        dot.setBackground(Ui.gradient(this, 4f, levelColor(it), levelColor(it)));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(8), dp(8));
        dlp.rightMargin = dp(8);
        head.addView(dot, dlp);

        TextView title = new TextView(this);
        title.setText(it.title);
        title.setTextSize(17f);
        title.setIncludeFontPadding(false);
        title.setTextColor(Ui.col(this, R.color.ink_brand));
        title.getPaint().setFakeBoldText(true);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        if (total > 1 && idx >= 0) {
            final int prev = (idx - 1 + total) % total;
            final int next = (idx + 1) % total;
            TextView arrowL = navArrow("‹", true);
            arrowL.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Notice.markRead(MainActivity.this, it);
                    d.dismiss();
                    showNotice(all.get(prev));
                }
            });
            head.addView(arrowL, new LinearLayout.LayoutParams(dp(32), dp(32)));

            TextView arrowR = navArrow("›", true);
            arrowR.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Notice.markRead(MainActivity.this, it);
                    d.dismiss();
                    showNotice(all.get(next));
                }
            });
            LinearLayout.LayoutParams arlp = new LinearLayout.LayoutParams(dp(32), dp(32));
            arlp.leftMargin = dp(4);
            head.addView(arrowR, arlp);
        }
        card.addView(head);

        TextView stamp = new TextView(this);
        long at = Notice.lastAt(this);
        String stampStr = at > 0 ? "公告同步 " + ago(at) : "本地缓存";
        if (total > 1 && idx >= 0) stampStr = stampStr + " · 第 " + (idx + 1) + "/" + total + " 条";
        stamp.setText(stampStr);
        stamp.setTextSize(11.5f);
        stamp.setIncludeFontPadding(false);
        stamp.setTextColor(Ui.textHint(this));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-2, -2);
        stlp.topMargin = dp(6);
        card.addView(stamp, stlp);

        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        TextView body = new TextView(this);
        body.setText(it.body);
        body.setTextSize(14.5f);
        body.setLineSpacing(dp(4), 1f);
        body.setTextColor(Ui.textPrimary(this));
        body.setPadding(0, dp(12), 0, dp(12));
        sv.addView(body, new android.widget.FrameLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams svlp = new LinearLayout.LayoutParams(-1, -2);
        svlp.topMargin = dp(4);
        card.addView(sv, svlp);

        LinearLayout btns = new LinearLayout(this);
        btns.setOrientation(LinearLayout.HORIZONTAL);
        btns.setGravity(Gravity.END);

        if (it.hasAction()) {
            TextView go = new TextView(this);
            go.setText(it.actionLabel == null || it.actionLabel.isEmpty() ? "去看看" : it.actionLabel);
            go.setTextSize(14f);
            go.setIncludeFontPadding(false);
            go.setGravity(Gravity.CENTER);
            go.setPadding(dp(16), dp(10), dp(16), dp(10));
            go.setTextColor(Ui.col(this, R.color.accent));
            go.setBackground(Ui.subtle(this, Ui.R_BTN));
            go.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Notice.markRead(MainActivity.this, it);
                    try {
                        startActivity(new android.content.Intent(android.content.Intent.ACTION_VIEW,
                                android.net.Uri.parse(it.actionUrl)));
                    } catch (Exception ignored) {
                    }
                    d.dismiss();
                    renderNotice();
                }
            });
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-2, -2);
            glp.rightMargin = dp(8);
            btns.addView(go, glp);
        }

        TextView ok = new TextView(this);
        ok.setText("知道了");
        ok.setTextSize(14f);
        ok.setIncludeFontPadding(false);
        ok.setGravity(Gravity.CENTER);
        ok.setPadding(dp(18), dp(10), dp(18), dp(10));
        ok.setTextColor(0xFFFFFFFF);
        ok.setBackground(Ui.gradient(this, Ui.R_BTN, BTN_FROM, BTN_TO));
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Notice.markRead(MainActivity.this, it);
                d.dismiss();
                renderNotice();
            }
        });
        btns.addView(ok, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams btlp = new LinearLayout.LayoutParams(-1, -2);
        btlp.topMargin = dp(6);
        card.addView(btns, btlp);

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0x00000000));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams p = w.getAttributes();
            int scr = getResources().getDisplayMetrics().widthPixels;
            p.width = Math.min(scr - dp(48), dp(420));
            p.height = WindowManager.LayoutParams.WRAP_CONTENT;
            p.gravity = Gravity.CENTER;
            p.dimAmount = it.urgent() ? 0.55f : 0.38f;
            w.setAttributes(p);
        }
        d.setCancelable(!it.urgent());
        d.setCanceledOnTouchOutside(!it.urgent());
        Ui.showSafe(d);
        Anim.popIn(card);
        if (it.urgent()) Anim.press(card, 0.995f);
    }

    /**
     * 首页副信息（2.18.0）：「已关注 N · 可更新 M · vX.Y.Z」。
     * 只读本地数据（Follows 列表 + 自更新缓存），不发网络；每次回前台刷新一次。
     */
    private void refreshHomeSub() {
        TextView sub = findViewById(R.id.subtitle);
        if (sub == null) return;
        int n = 0, upd = 0;
        try {
            java.util.List<Follows.Item> list = Follows.all(this);
            n = list == null ? 0 : list.size();
            for (Follows.Item it : list) {
                try {
                    String remote = Ver.strip(it.remote());
                    Detect.Result r = Detect.of(this, it.repo(), it, "");
                    if (r != null && r.exists() && !TextUtils.isEmpty(remote)
                            && Ver.cmp(remote, r.ver) > 0) upd++;
                } catch (Throwable ignored) {
                }
            }
        } catch (Throwable ignored) {
        }
        // 2.30.58：中间那行「某地区最高/最低温」去掉，第一行改成 AI 按温度写的暖心问候
        String head = TextUtils.isEmpty(aiGreet) ? Sky.tip(this) : aiGreet;
        sub.setText((TextUtils.isEmpty(head) ? "" : head + "\n")
                + "已关注 " + n + " · 可更新 " + upd + " · v" + verText());
        sub.setTextColor(Ui.col(this, R.color.ink_note));
        sub.setTextSize(13f);
        sub.setLineSpacing(dp(5), 1f);
    }

    /** 首页「版本 v…」：读安装包真值，别再用写死的常量（以前常量和 build.gradle 对不上，截图里能看到落后几版）。 */
    private String verText() {
        try {
            android.content.pm.PackageInfo pi = getPackageManager()
                    .getPackageInfo(getPackageName(), 0);
            return pi.versionName + " (" + pi.versionCode + ")";
        } catch (Throwable ignored) {
            return AppConfig.VERSION_NAME + " (" + AppConfig.VERSION_CODE + ")";
        }
    }

    /** 快捷入口（4 个）：填进首页 XML 里的 quickBox 玻璃卡。 */
    private void buildQuickEntries() {
        LinearLayout row = findViewById(R.id.quickBox);
        if (row == null || row.getChildCount() > 0) return;
        // 2.30.52：删掉「上传源码」这一格（整个上传页一起下线），剩三格均分
        int[] iconRes = {R.drawable.ic_download, R.drawable.ic_heart, R.drawable.ic_settings};
        String[] labels = {"下载任务", "关注更新", "日志诊断"};
        final Runnable[] acts = new Runnable[]{
                new Runnable() { public void run() { openDownloads(); } },
                new Runnable() { public void run() { openPanel(HomePanel.TAB_FOLLOW); } },
                new Runnable() { public void run() {
                    startActivity(new android.content.Intent(MainActivity.this, LogActivity.class)); } }
        };
        // 净化模式：只留「下载任务 / 关注更新」
        int count = Prefs.purify(this) ? 2 : 3;
        for (int i = 0; i < count; i++) {
            final Runnable act = acts[i];
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(4), dp(2), dp(4), dp(2));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
            tile.setLayoutParams(tlp);
            Anim.press(tile, 0.96f);
            ImageView ic = new ImageView(this);
            ic.setImageResource(iconRes[i]);
            // 2.30.85：底托改主题淡底（accent 淡填 + accent 描边），深色下自动加浓
            ic.setColorFilter(ACCENT());
            ic.setBackground(Ui.boxTint(this, 14f));
            ic.setElevation(dp(1.5f));
            ic.setPadding(dp(10), dp(10), dp(10), dp(10));
            int side = dp(38);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
            tile.addView(ic, ilp);
            TextView lb = new TextView(this);
            lb.setText(labels[i]);
            lb.setTextSize(12f);
            lb.setTextColor(ACCENT());
            lb.setGravity(Gravity.CENTER);          // 2.30.52：文字与图标同轴，三格不再一边齐一边飘
            lb.setIncludeFontPadding(false);
            LinearLayout.LayoutParams llp =
                    new LinearLayout.LayoutParams(-1, -2);
            llp.topMargin = dp(6);
            lb.setLayoutParams(llp);
            tile.addView(lb);
            tile.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Track.click("MainActivity", "快捷入口");
                    act.run();
                }
            });
            row.addView(tile);
        }
    }

    /** 右侧独立 54dp 圆形搜索按钮（悬浮在导航胶囊右边）。 */
    /** 首屏进场：插画 / 标题 / 胶囊 / 入口卡依次浮上来，比「啪一下全出来」精致很多。 */
    private void enterAnimation() {
        View[] seq = new View[]{
                findViewById(R.id.title),
                findViewById(R.id.subtitle),
                findViewById(R.id.verChip),
                findViewById(R.id.searchInput),
                findViewById(R.id.catScroll)
        };
        for (int i = 0; i < seq.length; i++) {
            Anim.fadeUp(seq[i], 40L * i);
        }
        if (navBar != null) {
            navBar.setTranslationY(dp(28));
            navBar.setAlpha(0f);
            navBar.animate().alpha(1f).translationY(0f).setStartDelay(220)
                    .setDuration(Anim.MID).start();
        }
    }

    /**
     * 骨架屏开关。
     *
     * <p>两条硬规则（2.16.3）：
     * <br>1) 只有「一条推荐都没有」时才铺骨架。已经有一屏卡片时，换一批只把文案改成「正在换一批」，
     *       旧卡片留在原地，等新数据回来直接替换 —— 这就是 stale-while-revalidate，不会出现空窗闪动；
     * <br>2) 不用 View 级 alpha 动画（{@code animate().alpha()}）：那会给骨架挂一层硬件层，
     *       骨架本身又画半透明，某些 GPU 上这层会被合成成黑块。骨架自己会呼吸，直接显隐就够。
     */
    /**
     * 2.30.65：等待态统一成转圈，不再写「正在取资源…」这类文字。
     * · 首页还没有内容 → 交给上面那个大 LoadingView（repoSkeleton）转，这里不重复；
     * · 列表已经有内容 → 在列表底下转一个小圈，说明「在补下一批」。
     */
    private void busyPull(boolean on) {
        View sp = findViewById(R.id.storeSpin);
        if (sp instanceof LoadingView) {
            LoadingView lv = (LoadingView) sp;
            lv.setCompact(true);
            lv.setVisibility(on && !shownRepos.isEmpty() ? View.VISIBLE : View.GONE);
        }
        if (on && storeHint != null) storeHint.setText("");
    }

    private void showSkeleton(boolean on) {
        if (repoSkeleton == null) return;
        if (on) {
            if (!shownRepos.isEmpty()) return;                     // 有旧内容就不铺骨架（stale-while-revalidate）
            if (repoSkeleton.getVisibility() == View.VISIBLE) return;
            if (skeletonRunnable != null) return;                  // 已经在等了，别叠第二个
            // 2.16.4：延迟 200ms 再显示。网络快的时候请求在这 200ms 里就回来了，
            // 骨架一次都不会出现；以前是立刻显示，于是「快网也闪一下浅色骨架」。
            skeletonRunnable = new Runnable() {
                @Override
                public void run() {
                    skeletonRunnable = null;
                    if (repoSkeleton == null) return;
                    if (!shownRepos.isEmpty()) return;              // 等的时候数据已经到了
                    if (repoSkeleton.getVisibility() != View.VISIBLE) repoSkeleton.setVisibility(View.VISIBLE);
                }
            };
            uiHandler.postDelayed(skeletonRunnable, SKELETON_DELAY_MS);
        } else {
            // 关掉时先撤掉还没到点的显示任务，否则「数据已到」之后骨架还会跳出来一下
            if (skeletonRunnable != null) {
                uiHandler.removeCallbacks(skeletonRunnable);
                skeletonRunnable = null;
            }
            if (repoSkeleton.getVisibility() == View.VISIBLE) repoSkeleton.setVisibility(View.GONE);
        }
    }

    // ------------------------------------------------------------ 顶部时间 / 天气

    private TextView clockView;
    private TextView dateView;
    private TextView weatherChip;
    private final android.os.Handler clockHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable clockTick = new Runnable() {
        @Override
        public void run() {
            updateClock();
            clockHandler.postDelayed(this, 20000);
        }
    };

    private LinearLayout homeCard;

    private void buildHomeBar() {
        if (!(content instanceof android.view.ViewGroup)) return;
        // 已经建过就直接刷新，不再往顶部塞第二张卡（原来重进首页会留下旧的日期/时间）
        if (homeCard != null && homeCard.getParent() != null) {
            updateClock();
            return;
        }
        android.view.ViewGroup box = (android.view.ViewGroup) content;
        // 兜底：即使某些机型/窗口模式没把极光铺满，露出来的也是主题色，不会是黑块
        View rootView = findViewById(R.id.root);
        if (rootView != null) rootView.setBackground(Ui.pageBg(this));

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);

        // 目标稿首页顶部没有时钟卡：日期 + 天气压成一行淡灰小字，放在品牌行下面
        clockView = new TextView(this);
        clockView.setVisibility(View.GONE);   // 时间不再单列（状态栏已有），只留日期与天气
        clockView.setTextColor(Ui.textPrimary(this));
        clockView.setIncludeFontPadding(false);
        bar.addView(clockView);

        dateView = new TextView(this);
        dateView.setTextSize(12.5f);
        dateView.setTextColor(Ui.col(this, R.color.ink_note));
        bar.addView(dateView);

        weatherChip = new TextView(this);
        weatherChip.setTextSize(12.5f);
        weatherChip.setTextColor(Ui.col(this, R.color.ink_note));
        weatherChip.setBackground(Ui.chip(this, Ui.R_BTN));
        weatherChip.setPadding(dp(10), dp(3), dp(10), dp(3));
        weatherChip.setText("天气加载中…");
        weatherChip.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pickCity();
            }
        });
        weatherChip.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                pickCity();
                return true;
            }
        });
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        wlp.leftMargin = dp(8);
        bar.addView(weatherChip, wlp);

        final LinearLayout cardBox = bar;
        homeCard = cardBox;
        // 2 号图首页没有日期/天气那一行：节点保留，只是不上屏
        cardBox.setVisibility(View.GONE);
        int cp = dp(2);
        cardBox.setPadding(cp, 0, cp, 0);

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.topMargin = dp(10);
        blp.leftMargin = dp(2);
        // 日期/天气那一行塞进标题区的竖列（品牌行下面），不再单占一张卡
        View heroCol = findViewById(R.id.heroCol);
        android.view.ViewGroup host = heroCol instanceof android.view.ViewGroup
                ? (android.view.ViewGroup) heroCol : box;
        host.addView(cardBox, Math.min(2, host.getChildCount()), blp);

        updateClock();
        clockHandler.removeCallbacks(clockTick);
        clockHandler.post(clockTick);
        loadWeather(false);
    }

    private final android.os.Handler autoHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable autoSwap = new Runnable() {
        @Override
        public void run() {
            if (!isFinishing() && !loadingStore && panel != null && !panel.isOpen()) {
                silentNext = true;
                if ("热门仓库".equals(currentCat)) loadTrending();
                else loadRecommend(true);
            }
            autoHandler.postDelayed(this, AUTO_MS);
        }
    };

    /** 后台静默刷新间隔：秒级，只换数据不动界面结构。 */
    private static final long AUTO_MS = 20 * 1000L;

    /** 右下角的机器人小圆球：可拖动，点一下开对话，长按收起。 */
    private void attachBotBall() {
        // 目标稿首屏没有悬浮球：默认不挂，避免压在导航胶囊上
        if (true) return;
        if (!(getWindow().getDecorView() instanceof android.view.ViewGroup)) return;
        final android.view.ViewGroup decor = (android.view.ViewGroup) getWindow().getDecorView();
        final TextView ball = new TextView(this);
        ball.setText("AI");
        ball.setTextSize(11f);
        ball.setTextColor(0xFFFFFFFF);
        ball.getPaint().setFakeBoldText(true);
        ball.setGravity(Gravity.CENTER);
        ball.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        ball.setElevation(dp(8));
        int side = dp(46);
        final android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(side, side);
        lp.gravity = Gravity.BOTTOM | Gravity.END;
        lp.rightMargin = dp(16);
        lp.bottomMargin = dp(112);
        decor.addView(ball, lp);

        ball.setOnTouchListener(new View.OnTouchListener() {
            float downX, downY;
            int startX, startY;
            boolean moved;

            @Override
            public boolean onTouch(View v, android.view.MotionEvent e) {
                switch (e.getAction()) {
                    case android.view.MotionEvent.ACTION_DOWN:
                        downX = e.getRawX();
                        downY = e.getRawY();
                        startX = lp.rightMargin;
                        startY = lp.bottomMargin;
                        moved = false;
                        return true;
                    case android.view.MotionEvent.ACTION_MOVE:
                        int dx = (int) (downX - e.getRawX());
                        int dy = (int) (downY - e.getRawY());
                        if (Math.abs(dx) > dp(4) || Math.abs(dy) > dp(4)) moved = true;
                        lp.rightMargin = Math.max(dp(6), Math.min(startX + dx,
                                getResources().getDisplayMetrics().widthPixels - side - dp(6)));
                        lp.bottomMargin = Math.max(dp(60), startY + dy);
                        ball.setLayoutParams(lp);
                        return true;
                    case android.view.MotionEvent.ACTION_UP:
                        if (!moved) {
                            startActivity(new android.content.Intent(MainActivity.this, BotActivity.class));
                        }
                        return true;
                }
                return false;
            }
        });
        ball.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                decor.removeView(v);
                Tip.show(MainActivity.this, "机器人悬浮球已收起，重启软件会回来");
                return true;
            }
        });
    }

    private void updateClock() {
        java.util.Date now = new java.util.Date();
        if (clockView != null) {
            clockView.setText(new java.text.SimpleDateFormat("HH:mm", java.util.Locale.CHINA).format(now));
        }
        if (dateView != null) {
            String[] wd = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
            java.util.Calendar c = java.util.Calendar.getInstance();
            dateView.setText(new java.text.SimpleDateFormat("M月d日", java.util.Locale.CHINA).format(now)
                    + " " + wd[c.get(java.util.Calendar.DAY_OF_WEEK) - 1]);
        }
    }

    /** 城市可以点胶囊改，默认南宁。 */
    private void pickCity() {
        final android.widget.EditText et = new android.widget.EditText(this);
        et.setText(Prefs.city(this));
        et.setSingleLine(true);
        new android.app.AlertDialog.Builder(this)
                .setTitle("设置天气城市")
                .setView(et)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface d, int w) {
                        String city = et.getText().toString().trim();
                        if (city.isEmpty()) return;
                        Prefs.setCity(MainActivity.this, city);
                        weatherChip.setText("天气加载中…");
                        loadWeather(true);
                    }
                })
                .setNegativeButton("取消", null)
                .show();
    }

    /** 天气走 open-meteo（免密钥），失败就只显示城市，不挡住其它内容。 */
    private void loadWeather(final boolean force) {
        final String city = Prefs.city(this);
        if (weatherChip == null) return;
        String cached = Prefs.weatherCache(this);
        if (!force && cached != null && !cached.isEmpty()) weatherChip.setText(cached);
        new Thread(new Runnable() {
            @Override
            public void run() {
                String text = null;
                try {
                    String geoUrl = "https://geocoding-api.open-meteo.com/v1/search?count=1&language=zh&name="
                            + java.net.URLEncoder.encode(city, "UTF-8");
                    org.json.JSONObject g = new org.json.JSONObject(httpGet(geoUrl));
                    org.json.JSONArray arr = g.optJSONArray("results");
                    if (arr == null || arr.length() == 0) throw new Exception("没找到这个城市");
                    org.json.JSONObject c0 = arr.getJSONObject(0);
                    double lat = c0.getDouble("latitude"), lon = c0.getDouble("longitude");
                    String url = "https://api.open-meteo.com/v1/forecast?current=temperature_2m,weather_code"
                            + "&latitude=" + lat + "&longitude=" + lon;
                    org.json.JSONObject f = new org.json.JSONObject(httpGet(url));
                    org.json.JSONObject cur = f.optJSONObject("current");
                    if (cur == null) throw new Exception("没有实时天气");
                    int t = Math.round((float) cur.optDouble("temperature_2m"));
                    int code = cur.optInt("weather_code");
                    text = city + " " + t + "° " + weatherCn(code);
                } catch (Exception ignored) {
                }
                final String result = text;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (weatherChip == null) return;
                        if (result == null) {
                            weatherChip.setText(Prefs.weatherCache(MainActivity.this).isEmpty()
                                    ? city + " · 天气暂不可用" : Prefs.weatherCache(MainActivity.this));
                        } else {
                            weatherChip.setText(result);
                            Prefs.setWeatherCache(MainActivity.this, result);
                        }
                    }
                });
            }
        }).start();
    }

    private String httpGet(String url) throws Exception {
        java.net.HttpURLConnection c = (java.net.HttpURLConnection) new java.net.URL(url).openConnection();
        c.setConnectTimeout(6000);
        c.setReadTimeout(6000);
        c.setRequestProperty("User-Agent", "XunLiu-Android/" + AppConfig.VERSION_NAME);
        java.io.InputStream in = c.getInputStream();
        java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) > 0) bo.write(buf, 0, n);
        in.close();
        c.disconnect();
        return new String(bo.toByteArray(), "UTF-8");
    }

    private String weatherCn(int code) {
        if (code == 0) return "晴";
        if (code <= 2) return "多云";
        if (code == 3) return "阴";
        if (code <= 48) return "雾";
        if (code <= 57) return "毛毛雨";
        if (code <= 67) return "雨";
        if (code <= 77) return "雪";
        if (code <= 82) return "阵雨";
        if (code <= 86) return "阵雪";
        return "雷雨";
    }

    // ------------------------------------------------------------ 商店（首页内置）

    private void setupStore() {
        searchInput = findViewById(R.id.searchInput);
        storeLabel = findViewById(R.id.storeLabel);
        storeLabel.setTextSize(12f);
        storeLabel.setTextColor(Ui.col(this, R.color.ink_group));
        storeLabel.getPaint().setFakeBoldText(true);
        storeLabel.setLetterSpacing(0.06f);
        storeHint = findViewById(R.id.storeHint);
        repoList = findViewById(R.id.repoList);
        // 滚动期间的掉帧单独统计（滚动往往只有 1~2 秒，摊进全局 5 秒窗口会被稀释）
        if (repoList != null) ScrollWatch.attach(repoList, "MainActivity");
        if (useRv && homeList != null) ScrollWatch.attach(homeList, "MainActivity");

        // 2 号图：搜索框是白玻璃胶囊（背景写在 XML），左侧图标也在 XML 里，这里只留输入本身
        searchInput.setBackground(null);
        searchInput.setPadding(0, 0, 0, 0);
        TextView searchBtnV = findViewById(R.id.searchBtn);
        searchBtnV.setBackground(Ui.pillPrimary(this));   // 2.30.84 跟主题渐变
        searchBtnV.setMinWidth(dp(64));
        searchBtnV.setGravity(Gravity.CENTER);
        searchBtnV.setTextSize(13f);
        searchBtnV.setTextColor(Color.WHITE);
        // 「换一批」：未选标签同款浅白胶囊
        TextView refreshV = findViewById(R.id.btnRefresh);
        refreshV.setBackgroundResource(R.drawable.bg_chip_fill);
        refreshV.setTextColor(Ui.col(this, R.color.chip_text));
        refreshV.setTextSize(12f);
        refreshV.setTypeface(null, Typeface.NORMAL);
        TextView botEntry = findViewById(R.id.botEntry);
        // 2.18.3：目标稿首页不放机器人入口（XML 里已 visibility=gone），这里只保留逻辑不显示
        // 机器人入口做成渐变胶囊：一眼能看到，也不抢内容
        botEntry.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF7C6BF0));
        botEntry.setTextColor(0xFFFFFFFF);
        botEntry.getPaint().setFakeBoldText(true);
        botEntry.setPadding(Ui.dp(this, 13), Ui.dp(this, 7), Ui.dp(this, 13), Ui.dp(this, 7));
        botEntry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "助手入口");
                startActivity(new android.content.Intent(MainActivity.this, BotActivity.class));
            }
        });

        storeTitle = findViewById(R.id.storeTitle);

        sortEntry = findViewById(R.id.sortEntry);
        if (sortEntry != null) {
            sortEntry.setBackground(Ui.subtle(this, Ui.R_BTN));
            sortEntry.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    SortPop.show(MainActivity.this, sortEntry, "排序方式", Discover.SORT_NAMES,
                            Discover.sortIndex(recSort), new SortPop.Pick() {
                                @Override
                                public void onPick(int index) {
                                    if (index < 0 || index >= Discover.SORTS.length) return;
                                    recSort = Discover.SORTS[index];
                                    Prefs.setRecSort(MainActivity.this, recSort);
                                    syncSortEntry();
                                    recRound = 0;
                                    // 2.30.49：切排序不再清屏铺骨架 —— 先把手里这批按新口径本地重排、立刻上屏
                                    // （0 网络、0 等待），再静默拉同一口径的新一批覆盖，观感上就是「一点就变」。
                                    if (!repos.isEmpty() && isDiscoverCat(currentCat)) {
                                 try {
                                     Discover.reorder(repos, recSort);
                                     shownRepos.clear();
                                     showRepos(true);
                                     rebindRows();
                                     if (storeHint != null) {
                                         storeHint.setText("已按「" + Discover.sortShort(recSort)
                                                 + "」重排 " + repos.size() + " 个 · 正在同步新一批…");
                                     }
                                     if (repoList != null) repoList.scrollTo(0, 0);
                                     if (homeList != null) homeList.scrollToPosition(0);
                                 } catch (Throwable ignored) {
                                 }
                             }
                             silentNext = true;
                             loadRecommend(true);
                                }
                            });
                }
            });
            recSort = Prefs.recSort(this);
            syncSortEntry();
        }

        TextView dlEntry = findViewById(R.id.dlEntry);
        dlEntry.setVisibility(View.GONE);   // 2.18.3：下载任务入口收敛到「快捷入口」卡
        dlEntry.setBackground(Ui.subtle(this, Ui.R_BTN));
        dlEntry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "下载列表");
                openDownloads();
            }
        });

        // 首页列表改成普通纵向容器：外层 ScrollView 是唯一滚动者。
        // 原来 RecyclerView wrap_content 嵌在 fillViewport 的 ScrollView 里，会被量成「一屏」，
        // 数据再多也只画前几行 —— 这才是「永远只显示三个」的真正原因（不是接口没给够）。
        if (repoList != null) repoList.setOrientation(LinearLayout.VERTICAL);
        // 液态玻璃：列表底换成「纯白 + 20dp 圆角 + 1dp 浅灰边」的大卡；
        // 极光风格继续用原来那层半透明玻璃
        if (repoList != null) {
            repoList.setBackground(Ui.isLiquid(this)
                    ? Ui.auroraCard(this, 22f)
                    : androidx.core.content.ContextCompat.getDrawable(this, R.drawable.bg_glass_card));
        }
        storeAdapter = new StoreAdapter(this, shownRepos, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(Repo repo) {
                RepoSheet.open(MainActivity.this, repo, new RepoSheet.OnStart() {
                    @Override
                    public void onStart(Asset a, Task t) {
                        openDownloads();
                        pageHost().post(new Runnable() {
                            @Override
                            public void run() {
                                pageBottom();
                            }
                        });
                    }
                });
            }

            @Override
            public void onAuthorClick(Repo repo) {
                Intent i = new Intent(MainActivity.this, AuthorActivity.class);
                i.putExtra(AuthorActivity.EXTRA_LOGIN, repo.owner);
                i.putExtra(AuthorActivity.EXTRA_REPO, repo.fullName);
                startActivity(i);
            }
        });
        // storeAdapter 只当「行 View 工厂」用（onCreateViewHolder / onBindViewHolder），
        // 不再 setAdapter —— 容器是 LinearLayout，行直接 addView 进去。
        // 「已装 / 可更新」是异步补上的，补到后由这里重绑已有行（不然状态会停在「可下载」）
        storeAdapter.onNeedRefresh = new Runnable() {
            @Override
            public void run() {
                rebindRows();
            }
        };
        findViewById(R.id.searchBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "搜索按钮");
                doSearch();
            }
        });

        // 2.30.54：主页搜索不再弹「你可能想找」那一层浮窗（用户说挡版面），
        // 输入直接走回车 / 搜索按钮；搜索页里自带的建议条保留。
        SuggestPopup.dismiss();
        searchInput.setOnEditorActionListener(new TextView.OnEditorActionListener() {
            @Override
            public boolean onEditorAction(TextView v, int actionId, android.view.KeyEvent event) {
                if (actionId == android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH) {
                    doSearch();
                    return true;
                }
                return false;
            }
        });

        historyRow = findViewById(R.id.historyRow);
        // 实用标签这行按新首页规格恢复（横向滚动 + 右侧渐隐）
        catScroll = findViewById(R.id.catScroll);
        historyScroll = findViewById(R.id.historyScroll);
        buildHistoryRow();

        btnMore = findViewById(R.id.btnMore);
        btnMore.setBackground(Ui.subtle(this, Ui.R_BTN));
        btnMore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (storeTapTooFast("more")) return;   // 2.16.4：连点只发一次请求
                // 「加载更多」= 接下一页（不换一批、不闪骨架、已上屏的卡片原地不动）
                loadRecommend(false);
            }
        });

        findViewById(R.id.btnRefresh).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (storeTapTooFast("refresh")) return;   // 2.16.4：连点 5 下只发第 1 次
                searchInput.setText("");
                searchInput.clearFocus();
                loadRecommend(true);
            }
        });
    }

    /** 建分类栏：全部 / Root / Xposed / 系统工具 / 下载 / 文件 / 影音 / 开发 / 隐私 / 效率 / 游戏 / 其他。 */
    private void buildCatRow() {
        LinearLayout row = findViewById(R.id.catRow);
        if (row == null) return;
        row.removeAllViews();
        catChips.clear();
        int padH = dp(13);   // 2.30.55：与「排序」同为 30dp 高，内边距略放宽，字不再贴边
        // 只保留「全部」：其它归类都收起来，列表不再被分类拆碎
        for (final String cat : new String[]{"全部", "热门仓库"}) {
            final TextView chip = new TextView(this);
            chip.setText(cat);
            chip.setTextSize(12f);
            chip.setGravity(Gravity.CENTER);
            // 定高 30dp、去掉上下内边距：以前用「文字 + 上下 8dp」，两个字和四个字
            // 高度一样但基线会差半像素，同一排里看着就不齐（截图里那排就是这样）
            chip.setPadding(padH, 0, padH, 0);
            chip.setIncludeFontPadding(false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(30));
            lp.rightMargin = dp(6);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (cat.equals(currentCat)) return;
                    currentCat = cat;
                    syncSortEntry();
                    styleCats();
                    syncTrendChips();
                    if ("热门仓库".equals(cat)) loadTrending();
                    else loadRecommend(true);
                }
            });
            row.addView(chip);
            catChips.put(cat, chip);
        }
        styleCats();
    }

    /** 热门筛选条：今天/本周/本月 · 语言 · 交流语言，只在「热门仓库」下出现。 */
    private void buildTrendBar() {
        if (catScroll == null || !(catScroll.getParent() instanceof View)) return;
        // 2.30.55：筛选条单独占一行。以前加在「分类 + 排序」那一个横排里，
        // 全部/热门/今天/语言/交流语言 五个 chip 挤成一条，右边直接顶出屏幕被球挡住。
        // catScroll 的父 = 「分类 + 排序」那一行；那一行的父 = 首页内容 LinearLayout（不是 ScrollView！）。
        // 2.30.57：之前多向上跳了一层，host 拿到的是 ScrollView，addView 立刻抛
        // 「ScrollView can host only one direct child」—— 这段被 safePost 吞掉之后，
        // 后面的 setupPullRefresh 和 loadRecommend 全没执行，于是首页永远空、只剩「加载更多」。
        View sortRowV = (View) catScroll.getParent();
        if (!(sortRowV.getParent() instanceof LinearLayout)) return;
        LinearLayout host = (LinearLayout) sortRowV.getParent();
        trendBar = new LinearLayout(this);
        trendBar.setOrientation(LinearLayout.HORIZONTAL);
        trendBar.setGravity(Gravity.CENTER_VERTICAL);

        trendChipSince = trendChip("今天", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick("时间范围", new String[]{"今天", "本周", "本月"},
                        sinceLabel(), new Pick() {
                            @Override
                            public void on(String v) {
                                trendSince = v.equals("本周") ? "weekly" : (v.equals("本月") ? "monthly" : "daily");
                                syncTrendChips();
                                loadTrending();
                            }
                        });
            }
        });
        trendChipLang = trendChip("语言", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick("编程语言", TREND_LANGS, langLabel(), new Pick() {
                    @Override
                    public void on(String v) {
                        trendLang = langSlug(v);
                        syncTrendChips();
                        loadTrending();
                    }
                });
            }
        });
        trendChipSpoken = trendChip("交流语言", new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick("交流语言", new String[]{"中文", "全部", "English", "日本語", "한국어"},
                        spokenLabel(), new Pick() {
                            @Override
                            public void on(String v) {
                                trendSpoken = v.equals("中文") ? "zh" : v.equals("English") ? "en"
                                        : v.equals("日本語") ? "ja" : v.equals("한국어") ? "ko" : "";
                                syncTrendChips();
                                loadTrending();
                            }
                        });
            }
        });

        trendBar.addView(trendChipSince);
        trendBar.addView(trendChipLang);
        trendBar.addView(trendChipSpoken);
        // 外面套一层横向滚动：chip 再多也不换行、不撑破屏幕；右侧留 44dp 给悬浮球
        android.widget.HorizontalScrollView hsv = new android.widget.HorizontalScrollView(this);
        hsv.setHorizontalScrollBarEnabled(false);
        hsv.setClipToPadding(false);
        hsv.setPadding(dp(6), 0, dp(44), 0);
        hsv.addView(trendBar, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(34)));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        hlp.topMargin = dp(8);
        hsv.setLayoutParams(hlp);
        hsv.setVisibility(View.GONE);
        LinearLayout.LayoutParams hlp2 = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34));
        host.addView(hsv, Math.min(host.getChildCount(), host.indexOfChild(sortRowV) + 1), hlp2);
        trendWrap = hsv;
        syncTrendChips();
    }

    private static final String[] TREND_LANGS = {"全部", "Java", "Kotlin", "Python", "TypeScript",
            "JavaScript", "C", "C++", "C#", "Go", "Rust", "Swift", "Dart", "PHP", "Ruby"};

    private interface Pick {
        void on(String value);
    }

    private String sinceLabel() {
        return "weekly".equals(trendSince) ? "本周" : ("monthly".equals(trendSince) ? "本月" : "今天");
    }

    private String langLabel() {
        if (trendLang.isEmpty()) return "语言";
        for (String l : TREND_LANGS) if (l.equalsIgnoreCase(trendLang)) return l;
        return trendLang;
    }

    private String spokenLabel() {
        if ("zh".equals(trendSpoken)) return "中文";
        if ("en".equals(trendSpoken)) return "English";
        if ("ja".equals(trendSpoken)) return "日本語";
        if ("ko".equals(trendSpoken)) return "한국어";
        return "交流语言";
    }

    private String langSlug(String label) {
        if (label == null || label.equals("全部")) return "";
        if (label.equals("C++")) return "c++";
        if (label.equals("C#")) return "csharp";
        return label.toLowerCase(Locale.US);
    }

    private TextView trendChip(String text, View.OnClickListener l) {
        TextView t = new TextView(this);
        t.setText(text + " ▾");
        t.setTextSize(11.5f);
        t.setGravity(Gravity.CENTER);
        t.setIncludeFontPadding(false);
        t.setPadding(dp(12), 0, dp(12), 0);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, dp(30));
        lp.rightMargin = dp(6);
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        Anim.press(t, 0.94f);
        return t;
    }

    private void syncTrendChips() {
        if (trendBar == null) return;
        boolean on = "热门仓库".equals(currentCat) && !searchingMode;
        trendBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (trendWrap != null) trendWrap.setVisibility(on ? View.VISIBLE : View.GONE);
        if (trendChipSince == null) return;
        trendChipSince.setText(sinceLabel() + " ▾");
        trendChipLang.setText("语言 · " + langLabel() + " ▾");
        trendChipSpoken.setText("交流语言 · " + spokenLabel() + " ▾");
        styleTiny(trendChipSince, true);
        styleTiny(trendChipLang, !trendLang.isEmpty());
        styleTiny(trendChipSpoken, !trendSpoken.isEmpty());
    }

    private void styleTiny(TextView v, boolean active) {
        v.setBackground(active ? Ui.gradient(this, Ui.R_BTN, ACCENT(), ACCENT())
                : Ui.subtle(this, Ui.R_BTN));
        v.setTextColor(active ? Color.WHITE : Ui.textSecondary(this));
    }

    /** 通用选择器：一列选项，点一下就回去。 */
    private void pick(String title, String[] options, String current, final Pick cb) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.sheetBg(this, Ui.R_CARD));
        int p = dp(16);
        wrap.setPadding(p, dp(14), p, dp(10));

        TextView h = new TextView(this);
        h.setText(title);
        h.setTextSize(14f);
        h.setTextColor(Ui.textPrimary(this));
        h.getPaint().setFakeBoldText(true);
        h.setPadding(0, 0, 0, dp(8));
        wrap.addView(h);

        ScrollView sc = new ScrollView(this);
        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (final String o : options) {
            TextView t = new TextView(this);
            t.setText(o.equals(current) ? "✓  " + o : "    " + o);
            t.setTextSize(12.5f);
            t.setTextColor(o.equals(current) ? Ui.col(this, R.color.accent) : Ui.textPrimary(this));
            t.setPadding(dp(10), dp(10), dp(10), dp(10));
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    cb.on(o);
                }
            });
            col.addView(t);
        }
        sc.addView(col);
        wrap.addView(sc, new LinearLayout.LayoutParams(-1, dp(280)));

        d.setContentView(wrap);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(Math.min(dp(300),
                    getResources().getDisplayMetrics().widthPixels - dp(56)), -2);
        }
        Ui.showSafe(d);
    }

    private void styleCats() {
        for (java.util.Map.Entry<String, TextView> e : catChips.entrySet()) {
            boolean on = e.getKey().equals(currentCat);
            TextView v = e.getValue();
            v.setBackground(on ? Ui.pillPrimary(this) : Ui.subtle(this, Ui.R_BTN));   // 2.30.84 选中态跟主题
            v.setTextColor(on ? Color.WHITE : Ui.col(this, R.color.chip_text));
            v.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    // ------------------------------------------------------------ 随机推荐（多候选回退链）

    /**
     * 随机推荐：不再赌「一次随机词 + 一个随机页」。
     *
     * <p>老实现的问题：随机词 + 高页码一起用，动不动就 0 条 / 403，然后整块空白，
     * 或者「换一批」按下去再也不回来。现在改成串行回退链：
     * 一个词空了就换下一个，累计到 REC_MIN 就上屏；最多试 REC_TRY 个词、总耗时不超过
     * REC_CHAIN_MS；全程只有一个 loading 和一个 reqSeq，旧回调一律丢弃。
     */
    private void loadRecommend(final boolean reset) {
        if ("热门仓库".equals(currentCat)) {           // 热门不分页、不走随机词
            loadTrending();
            return;
        }
        if (isDiscoverCat(currentCat)) {
            // 「全部」走发现榜单（官方 trending / most-popular / new-releases），
            // 具体分类仍走分词搜索；榜单拿不到东西时 finishRec 会照旧兜底
            loadDiscover(reset);
            return;
        }
        if (!reset && loadingStore) return;
        if (ApiCache.limited()) {
            loadingStore = false;
            if (pullActive) failPull(ApiCache.hint());
            resetRecUi();
            if (btnMore != null) {
                btnMore.setText("接口限流 · 点我重试");
                btnMore.setEnabled(true);
                btnMore.setVisibility(repos.isEmpty() ? View.GONE : View.VISIBLE);
            }
            if (storeHint != null) {
                storeHint.setText(ApiCache.shortHint()
                        + (repos.isEmpty() ? "" : " · 先显示上表 " + shownRepos.size() + " 个"));
            }
            scheduleLimitRecover();
            return;
        }
        final int myReq = ++reqSeq;
        loadingStore = true;
        setSearchMode(false);
        buildHistoryRow();
        final String cat = currentCat;
        final boolean silent = silentNext;
        silentNext = false;

        if (reset) {
            recFill = 0;
            recExhausted = false;
            recQuery = Classifier.queryFor(cat, 0);
            recPage = 1 + recRnd.nextInt(5);
            // 只有「一条都没有」才铺骨架，且延迟 200ms；有旧卡片就一直留着（靠 DiffUtil 换）
            if (!silent && shownRepos.isEmpty()) showSkeleton(true);
            if (btnMore != null) btnMore.setVisibility(View.GONE);
        } else if (btnMore != null) {
            btnMore.setText("加载中…");
        }

        final java.util.List<Repo> acc = new java.util.ArrayList<>();
        // 保险丝：单个请求卡住也要在预算内收工，别让「正在取资源…」一直挂着
        recFuse = new Runnable() {
            @Override
            public void run() {
                finishRec(myReq, acc, reset, silent);
            }
        };
        uiHandler.postDelayed(recFuse, REC_CHAIN_MS + 1500);
        runChain(myReq, buildChain(cat), acc, 0, System.currentTimeMillis(), reset, silent);
    }

    /** 哪些分类走「发现」榜单：目前只有默认的「全部」。 */
    private boolean isDiscoverCat(String cat) {
        return cat == null || cat.isEmpty() || "全部".equals(cat);
    }

    /** 推荐区头部：标题跟着分类走，排序入口只在走榜单的分类里出现。 */
    private void syncSortEntry() {
        if (storeTitle != null) {
            if ("热门仓库".equals(currentCat)) {
                storeTitle.setText("热门仓库");
            } else if (isDiscoverCat(currentCat)) {
                storeTitle.setText("发现开源应用");
            } else {
                storeTitle.setText(currentCat == null || currentCat.isEmpty() ? "发现开源应用" : currentCat);
            }
        }
        if (sortEntry == null) return;
        sortEntry.setVisibility(isDiscoverCat(currentCat) ? View.VISIBLE : View.GONE);
        sortEntry.setText("排序：" + Discover.sortShort(recSort));
    }

    /**
     * 发现取数：用榜单替掉「随机词 + 随机页」。
     *
     * <p>同一套 loading / reqSeq / 骨架 / DiffUtil 收尾全部复用 {@link #finishRec}，
     * 所以这里只负责「把榜单结果攒进 acc 然后收工」，失败（榜单全挂）时 acc 为空，
     * finishRec 会走原来的宽松过滤 + 本地兜底，首页不会白。
     */
    private void loadDiscover(final boolean reset) {
        if (!reset && loadingStore) return;
        // 2.30.50：限流期不再发请求（以前照样冲出去、逐个线路 403，页面干等 12 秒才报错）
        if (ApiCache.limited()) {
            loadingStore = false;
            if (pullActive) failPull(ApiCache.hint());
            resetRecUi();
            if (btnMore != null) {
                btnMore.setText("接口限流 · 点我重试");
                btnMore.setEnabled(true);
                btnMore.setVisibility(repos.isEmpty() ? View.GONE : View.VISIBLE);
            }
            if (storeHint != null) {
                storeHint.setText(ApiCache.shortHint()
                        + (repos.isEmpty() ? "" : " · 先显示上表 " + shownRepos.size() + " 个"));
            }
            scheduleLimitRecover();
            return;
        }
        final int myReq = ++reqSeq;
        loadingStore = true;
        setSearchMode(false);
        buildHistoryRow();
        final boolean silent = silentNext;
        silentNext = false;

        if (reset) {
            recFill = 0;
            recExhausted = false;
            if (!silent && shownRepos.isEmpty()) showSkeleton(true);
            if (btnMore != null) btnMore.setVisibility(View.GONE);
        } else if (btnMore != null) {
            btnMore.setText("加载中…");
        }
        if (!silent) busyPull(true);

        final int round = recRound++;   // 「换一批」和「加载更多」都换页，避免同一屏重复
        final java.util.List<Repo> acc = new java.util.ArrayList<>();
        recFuse = new Runnable() {
            @Override
            public void run() {
                finishRec(myReq, acc, reset, silent);
            }
        };
        // Discover 自己有 5.2s 截止，这里再多给一点余量，防止回调丢了挂住 loading
        uiHandler.postDelayed(recFuse, 13500);   // Discover 自己 12s 截止，这里只做兜底

        Discover.board(recSort, round, new Discover.Callback() {
            @Override
            public void onBoard(Discover.Board b) {
                if (!recAlive(myReq)) return;
                if (b != null && b.repos != null) {
                    for (Repo r : b.repos) {
                        if (r == null || r.fullName == null || r.fullName.isEmpty()) continue;
                        if (containsName(acc, r.fullName) || alreadyHave(r)) continue;
                        if (r.category == null || r.category.isEmpty()) r.category = Classifier.detect(r);
                        acc.add(r);
                    }
                }
                if (storeHint != null && acc.isEmpty()) {
                    storeHint.setText("这次没换到新的，先把上一批留着 · 再点换一批重试");
                }
                finishRec(myReq, acc, reset, silent);
            }
        });
    }

    /** 候选链：3 个分类种子词（去重）+ 固定兜底词，整体打乱，每次「换一批」顺序都不同。 */
    private java.util.List<String> buildChain(String cat) {
        java.util.LinkedHashSet<String> set = new java.util.LinkedHashSet<>();
        for (int i = 0; i < 3; i++) {
            String q = Classifier.queryFor(cat, 0);
            if (q != null && !q.trim().isEmpty()) set.add(q.trim());
        }
        for (String f : REC_FALLBACK) set.add(f);
        java.util.List<String> list = new java.util.ArrayList<>(set);
        java.util.Collections.shuffle(list, recRnd);
        return list;
    }

    /** 这一轮还在跑吗（被顶掉 / 已收工的都不算）。 */
    private boolean recAlive(int myReq) {
        return myReq == reqSeq && recDoneReq != myReq;
    }

    private static boolean containsName(java.util.List<Repo> list, String fullName) {
        if (fullName == null) return false;
        for (Repo r : list) {
            if (r != null && fullName.equals(r.fullName)) return true;
        }
        return false;
    }

    /**
     * 串行尝试候选词：单词为空 / 报错 / 403 就换下一个，累计到 REC_MIN 立刻收工。
     * 页码只取 1~5（高页码经常返回空），线程上仍然是单个请求排队，不会并发压接口。
     */
    private void runChain(final int myReq, final java.util.List<String> chain,
                          final java.util.List<Repo> acc, final int step, final long start,
                          final boolean reset, final boolean silent) {
        if (!recAlive(myReq)) return;
        boolean enough = acc.size() >= REC_MIN;
        boolean timeout = System.currentTimeMillis() - start > REC_CHAIN_MS;
        if (enough || timeout || step >= Math.min(chain.size(), REC_TRY)) {
            finishRec(myReq, acc, reset, silent);
            return;
        }
        final String q = chain.get(step);
        final int page = 1 + recRnd.nextInt(5);        // 1~5 页，避开高页码空结果
        recQuery = q;
        recPage = page;
        busyPull(true);
        if (step > 0 && storeHint != null) {
            storeHint.setText("正在补推荐（" + (step + 1) + "/" + Math.min(chain.size(), REC_TRY) + "）…");
        }
        GithubClient.discover(q, page, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (!recAlive(myReq)) return;          // 旧一轮的回调：直接丢
                if (data != null) {
                    for (Repo r : data) {
                        if (r == null || r.fullName == null || r.fullName.isEmpty()) continue;
                        if (containsName(acc, r.fullName) || alreadyHave(r)) continue;
                        if (r.category == null || r.category.isEmpty()) r.category = Classifier.detect(r);
                        acc.add(r);
                    }
                }
                runChain(myReq, chain, acc, step + 1, start, reset, silent);
            }
        });
    }

    /**
     * 严格过滤（RepoFilter）失败时降级成宽松过滤：只拦最危险的几类，
     * 别把一整批因为一个词就清空。全部为空才用本地兜底热门，绝不留白。
     */
    private java.util.List<Repo> filterGood(java.util.List<Repo> src, boolean strict) {
        java.util.List<Repo> out = new java.util.ArrayList<>();
        if (src == null) return out;
        for (Repo r : src) {
            if (r == null || r.fullName == null || r.fullName.isEmpty()) continue;
            if (strict ? RepoFilter.blocked(r) : RepoFilter.blockedLoose(r)) continue;
            out.add(r);
        }
        return out;
    }

    /** 本地兜底热门：一点网络都不用，保证首页永远有内容可看。 */
    private java.util.List<Repo> fallbackHot() {
        String[][] hot = {
                {"topjohnwu/Magisk", "Magisk", "系统级 root 与模块管理器"},
                {"LSPosed/LSPosed", "LSPosed", "基于 Zygisk 的 Xposed 框架"},
                {"tiann/KernelSU", "KernelSU", "内核级 root 方案"},
                {"KernelSU-Next/KernelSU-Next", "KernelSU Next", "KernelSU 的社区续作"},
                {"bmax121/APatch", "APatch", "内核补丁式 root"},
                {"Dr-TSNG/ZygiskNext", "Zygisk Next", "为 KernelSU / APatch 补上 Zygisk 支持"},
                {"RikkaApps/Shizuku", "Shizuku", "免 root 直接调用系统 API"}
        };
        java.util.List<Repo> out = new java.util.ArrayList<>();
        for (String[] h : hot) {
            Repo r = new Repo();
            r.fullName = h[0];
            r.name = h[1];
            int cut = h[0].indexOf('/');
            r.owner = cut > 0 ? h[0].substring(0, cut) : "";
            r.desc = h[2];
            r.category = "模块与框架";
            r.curated = true;
            out.add(r);
        }
        return out;
    }

    /** 收工：严格过滤 → 宽松过滤 → 兜底热门；然后上屏并复位所有 loading / 按钮 / 骨架。 */
    private void finishRec(final int myReq, java.util.List<Repo> acc,
                           boolean reset, boolean silent) {
        if (!recAlive(myReq)) return;
        recDoneReq = myReq;
        loadingStore = false;
        if (recFuse != null) {
            uiHandler.removeCallbacks(recFuse);
            recFuse = null;
        }
        showSkeleton(false);

        java.util.List<Repo> good = filterGood(acc, true);
        if (good.size() < REC_MIN) {
            java.util.List<Repo> loose = filterGood(acc, false);
            if (loose.size() > good.size()) good = loose;
        }
        boolean usedHot = false;
        if (good.isEmpty()) {
            if (!repos.isEmpty() || !shownRepos.isEmpty()) {
                // 有旧数据：保留旧的，只提示一句，绝不清空
                busyPull(false);
                if (storeHint != null) storeHint.setText("这次没换到新的，先把上一批留着 · 再点换一批重试");
                resetRecUi();
                return;
            }
            good = fallbackHot();
            usedHot = true;
        }

        java.util.List<Repo> picked = new java.util.ArrayList<>();
        java.util.Set<String> keys = reset ? new java.util.HashSet<String>() : new java.util.HashSet<>(seen);
        for (Repo r : good) {
            if (r.fullName == null || !keys.add(r.fullName)) continue;
            picked.add(r);
            if (picked.size() >= REC_MAX) break;
        }
        // 还是不够就把兜底热门补进来（去重后追加，顶上「备用推荐」的提示）
        if (picked.size() < REC_MIN) {
            for (Repo r : fallbackHot()) {
                if (r.fullName == null || !keys.add(r.fullName)) continue;
                picked.add(r);
                usedHot = true;
                if (picked.size() >= REC_MIN) break;
            }
        }

        if (silent && sameList(picked)) { resetRecUi(); return; }
        if (reset) {
            repos.clear();
            seen.clear();
        }
        seen.addAll(keys);
        repos.addAll(picked);
        if (repos.size() > REC_MAX) repos.subList(REC_MAX, repos.size()).clear();
        // 排序：1) 已知有可下载资产的仓库在前（RepoVer 里有「无资源」结论的沉到后面，
        //          卡片上会标「暂无安装包 / 看主页」，别让用户点进去发现没得下）；
        //       2) 同档里玩机 / 开源工具类靠前；3) 其余保持原顺序（Comparator 是稳定排序）。
        // 2.30.49：选了口径就以口径为准 —— 以前这里无条件用「无资源沉底 + 玩机类靠前」重排，
        // 把榜单/星标/时间顺序全搅乱，用户看到的就是「排序对不上」。现在口径是主序，
        // 无资源与分类偏好只在完全同档时微调。
        final String sortMode = isDiscoverCat(currentCat) ? recSort : Discover.SORT_MIX;
        java.util.Collections.sort(repos, new java.util.Comparator<Repo>() {
            @Override
            public int compare(Repo a, Repo b) {
                if (!Discover.SORT_MIX.equals(sortMode)) {
                    int byMode = Discover.comparator(sortMode).compare(a, b);
                    if (byMode != 0) return byMode;
                }
                int ra = RepoVer.noRes(a.fullName) ? 1 : 0;
                int rb = RepoVer.noRes(b.fullName) ? 1 : 0;
                if (ra != rb) return ra - rb;
                return RepoFilter.prefer(b) - RepoFilter.prefer(a);
            }
        });

        showRepos(reset);
        logBatch(acc == null ? 0 : acc.size(), shownRepos.size());
        if (btnMore != null) {
            btnMore.setText("加载更多");
            btnMore.setVisibility(repos.size() < REC_MAX ? View.VISIBLE : View.GONE);
        }
        if (storeHint != null) {
            storeHint.setText(usedHot
                    ? "网络限流，已显示备用推荐，点换一批重试"
                    : (shownRepos.size() < REC_MIN ? "暂时只有 " + shownRepos.size() + " 条可用资源，点换一批再试" : ""));
        }
        if (!shownRepos.isEmpty()) okPull(reset, shownRepos.size());
        resetRecUi();
        // 首屏没铺满一屏：先让现有的上屏，再静默续一页补量（只补一次，避免慢网下反复空转）
        if (reset && shownRepos.size() < Math.min(SHOW_CHUNK, 8) && !recExhausted
                && isDiscoverCat(currentCat)) {
            uiHandler.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (loadingStore || isFinishing()) return;
                    loadRecommend(false);
                }
            }, 400);
        }
    }

    /** 收工后统一复位：loading 标记、按钮文案、下拉胶囊。 */
    /** 限流到期自动恢复界面（不用用户等在那儿手动点）：到点把按钮文案与提示条清掉。 */
    private void scheduleLimitRecover() {
        final long wait = ApiCache.leftSeconds() * 1000L + 1500L;
        if (wait <= 0) return;
        uiHandler.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (ApiCache.limited()) {
                    scheduleLimitRecover();     // 还没解就再等一轮
                    return;
                }
                if (btnMore != null) {
                    btnMore.setText("加载更多");
                    btnMore.setEnabled(true);
                }
                if (storeHint != null) storeHint.setText("限流已恢复，可以刷新了");
            }
        }, wait);
    }

    private void resetRecUi() {
        loadingStore = false;
        if (recFuse != null) {
            uiHandler.removeCallbacks(recFuse);
            recFuse = null;
        }
        showSkeleton(false);
        if (btnMore != null) {
            btnMore.setText(ApiCache.limited() ? "接口限流 · 点我重试" : "加载更多");
            btnMore.setEnabled(true);
        }
        if (pullActive) failPull("没换到新的");
    }

    /**
     * 补一批：保留已有结果，把新一页合并进来（去重、上限 {@link #REC_MAX}）。
     * 同样走候选链：一轮拿不到就换词，最多 REC_TRY 轮。
     */
    private void loadRecommendMore(final boolean replaceAll) {
        if (loadingStore) return;
        if (ApiCache.limited()) {
            if (btnMore != null) {
                btnMore.setText("接口限流 · 点我重试");
                btnMore.setEnabled(true);
            }
            if (storeHint != null) storeHint.setText(ApiCache.shortHint());
            if (pullActive) failPull(ApiCache.hint());
            return;
        }
        final int myReq = ++reqSeq;
        loadingStore = true;
        final String cat = currentCat;
        final java.util.List<Repo> acc = new java.util.ArrayList<>();
        if (btnMore != null) btnMore.setText("加载中…");
        runChainMore(myReq, buildChain(cat), acc, 0, System.currentTimeMillis(), replaceAll);
    }

    private void runChainMore(final int myReq, final java.util.List<String> chain,
                              final java.util.List<Repo> acc, final int step, final long start,
                              final boolean replaceAll) {
        if (!recAlive(myReq)) return;
        boolean enough = acc.size() >= REC_MIN;
        boolean timeout = System.currentTimeMillis() - start > REC_CHAIN_MS;
        if (enough || timeout || step >= Math.min(chain.size(), REC_TRY)) {
            finishMore(myReq, acc, replaceAll);
            return;
        }
        final String q = chain.get(step);
        final int page = 1 + recRnd.nextInt(5);
        recQuery = q;
        recPage = page;
        if (storeHint != null) storeHint.setText("正在加载更多…");
        GithubClient.discover(q, page, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (!recAlive(myReq)) return;
                if (data != null) {
                    for (Repo r : data) {
                        if (r == null || r.fullName == null || r.fullName.isEmpty()) continue;
                        if (containsName(acc, r.fullName) || alreadyHave(r)) continue;
                        if (r.category == null || r.category.isEmpty()) r.category = Classifier.detect(r);
                        acc.add(r);
                    }
                }
                runChainMore(myReq, chain, acc, step + 1, start, replaceAll);
            }
        });
    }

    private void finishMore(int myReq, java.util.List<Repo> acc, boolean replaceAll) {
        if (!recAlive(myReq)) return;
        recDoneReq = myReq;
        loadingStore = false;
        showSkeleton(false);
        java.util.List<Repo> good = filterGood(acc, true);
        if (good.isEmpty()) good = filterGood(acc, false);
        int added = 0;
        for (Repo r : good) {
            if (r.fullName == null || !seen.add(r.fullName) || alreadyHave(r)) continue;
            repos.add(r);
            added++;
            if (repos.size() >= REC_MAX) break;
        }
        showRepos(replaceAll);
        if (!replaceAll && added == 0) recExhausted = true;
        logBatch(acc.size(), shownRepos.size());
        if (btnMore != null) {
            btnMore.setText("加载更多");
            btnMore.setVisibility(repos.size() < REC_MAX ? View.VISIBLE : View.GONE);
        }
        busyPull(false);
        if (storeHint != null) storeHint.setText("");
        if (!shownRepos.isEmpty()) okPull(false, shownRepos.size());
    }

    /** 后台静默刷新：只换数据，不动标题/骨架/滚动位置。 */
    private boolean silentNext = false;

    /** 自动刷新用：拉一批「热门仓库」（跟 GitHub 手机版相同的 trending 今日榜）。 */
    private void loadTrending() {
        final boolean silent = silentNext;
        silentNext = false;
        // 2.30.49：官方热门有新鲜缓存就先秒上屏，再走静默同步，页面不再空转
        if (!silent) {
            java.util.List<Repo> cached = Trending.peek(trendSince, trendLang, trendSpoken);
            if (cached != null && !cached.isEmpty()) {
                repos.clear();
                repos.addAll(cached);
                shownRepos.clear();
                shownRepos.addAll(repos);
                showRepos(true);
                int today0 = 0;
                for (Repo r : repos) today0 += r.todayStars;
                storeHint.setText(trendHint(repos.size(), today0) + " · 缓存在先，正在同步…");
                silentNext = true;
                loadTrending();
                return;
            }
        }
        final int myReq = ++reqSeq;
        loadingStore = true;
        if (!silent) {
            setSearchMode(false);
            buildHistoryRow();
            storeLabel.setText("热门仓库");
            storeHint.setText("正在取 GitHub 热门…");
            showSkeleton(true);
            if (btnMore != null) btnMore.setVisibility(View.GONE);
        }
        Trending.hot(this, trendSince, trendLang, trendSpoken,
                new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (myReq != reqSeq) return;
                loadingStore = false;
                if (silent) {
                    // 静默：内容没变就彻底不动（不 notify、不滚、不闪）
                    if (data == null || sameList(data)) return;
                    repos.clear();
                    repos.addAll(data);
                    shownRepos.clear();
                    shownRepos.addAll(repos);
                    if (useRv) {
                        if (storeAdapter != null) storeAdapter.notifyDataSetChanged();
                    } else {
                        repoList.removeAllViews();
                        rowVHs.clear();
                        renderRows(0);
                    }
                    int todayS = 0;
                    for (Repo r : repos) todayS += r.todayStars;
                    storeHint.setText(trendHint(repos.size(), todayS));
                    return;
                }
                showSkeleton(false);
                if (data == null || data.isEmpty()) {
                    // 交流语言限得太死会没有任何结果：自动放开到全部语言再要一次
                    if (!trendSpoken.isEmpty()) {
                        String old = trendSpoken;
                        trendSpoken = "";
                        syncTrendChips();
                        storeHint.setText("「" + ("zh".equals(old) ? "中文" : old) + "」交流的热门暂时没有，已放开语言再取…");
                        loadTrending();
                        return;
                    }
                    if (!trendLang.isEmpty()) {
                        trendLang = "";
                        syncTrendChips();
                        storeHint.setText("这个语言下没有热门，已放开到全部语言…");
                        loadTrending();
                        return;
                    }
                    // 还取不到就退回随机推荐，绝不让页面空着还报「已推荐」
                    loadRecommend(true);
                    return;
                }
                repos.clear();
                repos.addAll(data);
                shownRepos.clear();
                shownRepos.addAll(repos);
                showRepos(true);
                if (!repos.isEmpty()) {
                    int today = 0;
                    for (Repo r : repos) today += r.todayStars;
                    storeHint.setText(trendHint(repos.size(), today));
                    okPull(true, repos.size());
                } else {
                    busyPull(true);
                }
            }
        });
    }

    private String trendHint(int n, int today) {
        return "GitHub " + sinceLabel() + "热门 · " + n + " 个"
                + (today > 0 ? " · 共 +" + today + " 星" : "")
                + (trendLang.isEmpty() ? "" : " · " + langLabel())
                + (trendSpoken.isEmpty() ? "" : " · " + spokenLabel())
                + syncAgo();
    }

    /** 「同步于 3 分钟前」——热门榜是 GitHub 官方 trending 页面，标个时间才看得出是同步来的。 */
    private String syncAgo() {
        long t = Trending.lastSync;
        if (t <= 0) return " · 刚同步";
        long m = Math.max(0, (System.currentTimeMillis() - t) / 60000L);
        if (m < 1) return " · 同步于刚刚";
        if (m < 60) return " · 同步于 " + m + " 分钟前";
        return " · 同步于 " + (m / 60) + " 小时前";
    }

    /** 新一批和当前展示的是不是同一批（按 fullName 比）。 */
    private boolean sameList(List<Repo> data) {
        if (data.size() != shownRepos.size()) return false;
        for (int i = 0; i < data.size(); i++) {
            if (!data.get(i).fullName.equals(shownRepos.get(i).fullName)) return false;
        }
        return true;
    }


    private void showThemePicker() {
        final Dialog d = new Dialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.sheetBg(this, Ui.R_CARD));
        int p = dp(18);
        box.setPadding(p, dp(16), p, dp(10));

        TextView title = new TextView(this);
        title.setText("主题配色");
        title.setTextSize(16f);
        title.setTextColor(Ui.textPrimary(this));
        title.getPaint().setFakeBoldText(true);
        box.addView(title);

        TextView sub = new TextView(this);
        sub.setText("整套换：背景极光、玻璃卡片、按钮渐变、强调色一起变");
        sub.setTextSize(10.5f);
        sub.setTextColor(Ui.textTertiary(this));
        sub.setPadding(0, dp(3), 0, dp(10));
        box.addView(sub);

        for (int i = 0; i < Theme.NAMES.length; i++) {
            final int index = i;
            int[] c = Theme.preview(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(Gravity.CENTER_VERTICAL);
            row.setPadding(dp(10), dp(10), dp(10), dp(10));
            row.setBackground(Ui.subtle(this, Ui.R_BTN));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(7);
            row.setLayoutParams(lp);
            Anim.press(row, 0.98f);

            View swatch = new View(this);
            swatch.setBackground(Ui.gradient(this, Ui.R_BTN, c[0], c[1]));
            row.addView(swatch, new LinearLayout.LayoutParams(dp(40), dp(24)));

            LinearLayout col = new LinearLayout(this);
            col.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
            clp.leftMargin = dp(11);
            row.addView(col, clp);

            TextView name = new TextView(this);
            name.setText(Theme.NAMES[i] + (i == Theme.id(this) ? " · 当前" : ""));
            name.setTextSize(12.5f);
            name.setTextColor(i == Theme.id(this) ? Ui.col(this, R.color.accent) : Ui.textPrimary(this));
            name.getPaint().setFakeBoldText(true);
            col.addView(name);

            TextView desc = new TextView(this);
            desc.setText(Theme.DESCS[i]);
            desc.setTextSize(9.5f);
            desc.setTextColor(Ui.textTertiary(this));
            desc.setPadding(0, dp(2), 0, 0);
            col.addView(desc);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Theme.set(MainActivity.this, index);
                    d.dismiss();
                    Tip.show(MainActivity.this, "已切换到「" + Theme.NAMES[index] + "」", true);
                    recreate();
                }
            });
            box.addView(row);
        }

        TextView light = new TextView(this);
        light.setText(Prefs.dark(this) ? "切回浅色外观" : "切到深色外观");
        light.setTextSize(12f);
        light.setTextColor(Ui.col(this, R.color.accent));
        light.setGravity(Gravity.CENTER);
        light.setPadding(0, dp(12), 0, dp(10));
        light.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.setDark(MainActivity.this, !Prefs.dark(MainActivity.this));
                d.dismiss();
            }
        });
        box.addView(light);

        d.setContentView(box);
        if (d.getWindow() != null) {
            d.getWindow().setBackgroundDrawableResource(android.R.color.transparent);
            d.getWindow().setLayout(Math.min(dp(360), getResources().getDisplayMetrics().widthPixels - dp(40)), -2);
        }
        Ui.showSafe(d);
        Anim.popIn(box);
    }

    /** 记一条 store.batch：这一批到底取到几条、真正摆出来几条（回答「为什么只看到 3 条」）。 */
    private void logBatch(int got, int shown) {
        try {
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("got", got);      // 本批接口原始返回条数（这一页 GitHub 给了几条）
            d.put("shown", shown);  // 真正摆到屏幕上的条数（= shownRepos.size()）
            d.put("fill", recFill); // 为凑够条数补了几轮（每轮换关键词）
            d.put("page", recPage); // 这一批用的随机页（1~12）
            // max：**累计**上限（一个批次池能养多少条），不是每批上限。每批上限是 REC_BATCH=10。
            // 2.16.5 起这两个数分开写清楚，并补池子水位：
            d.put("max", REC_MAX);          // 旧字段名 = max_total（累计上限），2.17 删
            d.put("max_total", REC_MAX);    // 累计上限：换一批 + 加载更多一共最多攒这么多条
            d.put("batch_cap", REC_BATCH);  // 每批目标条数（一次请求想要几条）
            d.put("pool_total", repos.size());                  // 候选池现有多少条（已过 seen 去重）
            d.put("remaining", Math.max(0, REC_MAX - repos.size()));  // 还能再加多少条就到上限
            d.put("exhausted", recExhausted ? 1 : 0);           // 1 = 已经要不到新东西了（滑到底不再请求）
            com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.UX,
                    com.xunliu.downloader.log.LogEvents.STORE_BATCH,
                    "随机推荐取到 " + shown + " 个（原始 " + got + " 条）", d);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 新版首页把头部/尾部搬进了 RecyclerView：它们在 layout 之前不属于 attach 的层级，
     * {@code super.findViewById} 会找不到。这里统一兜底去 headerView / footerView 里找，
     * 这样几十处 findViewById 调用一行都不用改，也不会因为「已经移进列表」而拿到 null。
     */
    @Override
    @SuppressWarnings("unchecked")
    public <T extends View> T findViewById(int id) {
        View v = super.findViewById(id);
        if (v == null && headerView != null) v = headerView.findViewById(id);
        if (v == null && footerView != null) v = footerView.findViewById(id);
        return (T) v;
    }

    /** 当前模式下的滚动者（新版 homeList / 旧版 scroll）。绝不为 null。 */
    private View pageHost() {
        View v = (useRv && homeList != null) ? homeList : scroll;
        if (v != null) return v;
        if (content != null) return content;
        View r = findViewById(R.id.root);
        if (r != null) return r;
        // 最后兜底：decor 一定存在，任何 .post/.setOnTouchListener 都能落地
        return getWindow() != null ? getWindow().getDecorView() : this.getWindow().getDecorView();
    }

    private void pageTop() {
        // 2.30.104：回商店先把首页内容复位。面板/设置页的淡出动画被中途打断时，
        // content 会停在 alpha<1 或 INVISIBLE，这时底下是空的，透出窗口底色就是那块「白」。
        if (content != null) {
            content.animate().cancel();
            content.setAlpha(1f);
            content.setScaleX(1f);
            content.setScaleY(1f);
            content.setTranslationY(0f);
            // 设置页开着时别把首页放出来，否则它会隔着设置页透出来
            content.setVisibility(settingsOpen() ? View.INVISIBLE : View.VISIBLE);
        }
        if (useRv && homeList != null) {
            if (homeList.getLayoutManager() instanceof androidx.recyclerview.widget.LinearLayoutManager) {
                ((androidx.recyclerview.widget.LinearLayoutManager) homeList.getLayoutManager())
                        .scrollToPositionWithOffset(0, 0);
            } else {
                homeList.scrollToPosition(0);
            }
        } else if (scroll != null) {
            scroll.smoothScrollTo(0, 0);
        }
        if (repoList != null) repoList.scrollTo(0, 0);
    }

    private void pageBottom() {
        if (useRv && homeList != null && listAdapter != null) {
            homeList.scrollToPosition(Math.max(0, listAdapter.getItemCount() - 1));
        } else if (scroll != null) {
            scroll.smoothScrollTo(0, scroll.getHeight());
        }
    }

    /** 把 repos 分批灌进 shownRepos，只渲染看得见的那一段。 */
    /**
     * 把「该显示的窗口」铺进容器。
     *
     * <p>换一批（reset）：清空容器 + 从第一条重铺；加载更多：只在尾部追加。
     * 行 View 仍然由 {@link StoreAdapter} 的 onCreate/onBind 生成，逐帧塞入（每帧 8 行），
     * 一次性 add 十几行会掉帧——这也是「UI 不流畅」的来源之一。
     */
    private void showRepos(boolean reset) {
        if (useRv) {
            // 新版：只改数据 + 通知，行 View 由 RecyclerView 自己回收复用（不再有「每帧 add 8 行」）
            if (storeAdapter == null) return;
            if (reset) shownRepos.clear();
            int from = shownRepos.size();
            int to = Math.min(repos.size(), from + SHOW_CHUNK);
            if (to <= from) {
                if (reset) storeAdapter.notifyDataSetChanged();
                return;
            }
            shownRepos.addAll(new java.util.ArrayList<>(repos.subList(from, to)));
            if (reset) storeAdapter.notifyDataSetChanged();
            else storeAdapter.notifyItemRangeInserted(from, to - from);
            return;
        }
        if (repoList == null) return;
        if (reset) {
            repoList.removeAllViews();
            rowVHs.clear();
            shownRepos.clear();
        }
        int from = shownRepos.size();
        int to = Math.min(repos.size(), from + SHOW_CHUNK);
        if (to <= from) return;
        shownRepos.addAll(new java.util.ArrayList<>(repos.subList(from, to)));
        renderRows(from);
    }

    /** 异步状态（已装 / 可更新 / 最新版）回来时，只重绑已经画出来的行。 */
    private void rebindRows() {
        if (useRv) {
            if (storeAdapter == null || shownRepos.isEmpty()) return;
            // 只通知这一段，RecyclerView 只重绑当前可见的那几行（不可见的等滚上来再绑）
            try {
                storeAdapter.notifyItemRangeChanged(0, shownRepos.size());
            } catch (Throwable ignored) {
            }
            return;
        }
        if (storeAdapter == null || rowVHs.isEmpty()) return;
        for (int i = 0; i < rowVHs.size() && i < shownRepos.size(); i++) {
            try {
                storeAdapter.onBindViewHolder(rowVHs.get(i), i);
            } catch (Throwable ignored) {
            }
        }
    }

    /** 从 shownRepos[from] 开始，逐帧把行 View 塞进容器。 */
    private void renderRows(final int from) {
        if (useRv) return;                     // 新版不需要手工铺行
        if (repoList == null) return;
        final int total = shownRepos.size();
        if (from >= total) return;
        rendering = true;
        uiHandler.post(new Runnable() {
            private int cursor = from;

            @Override
            public void run() {
                if (repoList == null || isFinishing()) {
                    rendering = false;
                    return;
                }
                int n = 0;
                while (cursor < total && n < 8) {
                    try {
                        StoreAdapter.VH vh = storeAdapter.onCreateViewHolder(repoList, 0);
                        storeAdapter.onBindViewHolder(vh, cursor);
                        repoList.addView(vh.itemView, new LinearLayout.LayoutParams(
                                ViewGroup.LayoutParams.MATCH_PARENT,
                                ViewGroup.LayoutParams.WRAP_CONTENT));
                        rowVHs.add(vh);
                    } catch (Throwable ignored) {
                        // 单行失败不能拖垮整页：跳过这一行，继续下一行
                    }
                    cursor++;
                    n++;
                }
                if (cursor < total) {
                    uiHandler.post(this);
                } else {
                    rendering = false;
                }
            }
        });
    }

    /**
     * 就地替换 list（old 会被改成 next 的内容），并按 DiffUtil 的结果发出最小更新。
     *
     * <p>为什么 identity 用 fullName：同一个仓库在一批里唯一，用它当 key 才能把
     * 「同一张卡片换了个位置」识别成 move，而不是 remove+insert（那会重新绑两次）。
     */
    private void applyDiff(java.util.List<Repo> old, final java.util.List<Repo> next) {
        final java.util.List<Repo> before = new java.util.ArrayList<>(old);
        androidx.recyclerview.widget.DiffUtil.DiffResult result =
                androidx.recyclerview.widget.DiffUtil.calculateDiff(
                        new androidx.recyclerview.widget.DiffUtil.Callback() {
                            @Override
                            public int getOldListSize() {
                                return before.size();
                            }

                            @Override
                            public int getNewListSize() {
                                return next.size();
                            }

                            @Override
                            public boolean areItemsTheSame(int a, int b) {
                                Repo x = before.get(a);
                                Repo y = next.get(b);
                                String kx = x == null || x.fullName == null ? "" : x.fullName;
                                String ky = y == null || y.fullName == null ? "" : y.fullName;
                                return kx.equals(ky);
                            }

                            @Override
                            public boolean areContentsTheSame(int a, int b) {
                                return sameRepoRow(before.get(a), next.get(b));
                            }
                        }, true);
        old.clear();
        old.addAll(next);
        try {
            result.dispatchUpdatesTo(storeAdapter);
        } catch (Throwable t) {
            storeAdapter.notifyDataSetChanged();     // 兜底：diff 出错也不能让列表停在旧内容上
        }
    }

    /** 两张卡片看起来是不是一模一样（决定 DiffUtil 要不要重绑这一行）。 */
    private static boolean sameRepoRow(Repo x, Repo y) {
        if (x == null || y == null) return x == y;
        return eqStr(x.fullName, y.fullName) && eqStr(x.name, y.name) && eqStr(x.desc, y.desc)
                && eqStr(x.owner, y.owner) && eqStr(x.category, y.category)
                && x.stars == y.stars && x.todayStars == y.todayStars;
    }

    private static boolean eqStr(String a, String b) {
        return a == null ? b == null : a.equals(b);
    }

    /**
     * 连点节流（2.16.4）：600ms 内重复点「换一批 / 加载更多」直接丢掉。
     *
     * <p>为什么不加「同 label 300ms 去重」那种全局点击数去重：用户连点就是在压测，
     * 这里只是不让每次点击都变成一次 GitHub 请求（匿名额度 10 次/分钟，连点 5 下就打掉一半）。
     * 被丢掉的那次照样留一条 store.throttle，日志里能看出「点了 5 下、只发了 1 次」。
     */
    private boolean storeTapTooFast(String btn) {
        long now = android.os.SystemClock.uptimeMillis();
        long gap = now - lastStoreTapAt;
        if (lastStoreTapAt > 0 && gap < TAP_GAP_MS) {
            try {
                org.json.JSONObject d = new org.json.JSONObject();
                d.put("btn", btn);          // refresh = 换一批；more = 加载更多
                d.put("gap_ms", gap);       // 距上次点击多少毫秒（恒 < 600）
                com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.UX,
                        com.xunliu.downloader.log.LogEvents.STORE_THROTTLE,
                        "连点太快，这次不发请求（" + gap + "ms）", d);
            } catch (Throwable ignored) {
            }
            return true;
        }
        lastStoreTapAt = now;
        return false;
    }

    /** 滚动到底：已拿到的都铺完了，就再去 GitHub 要下一页（不再是空实现）。 */
    private void onNearBottom() {
        if (loadingStore || rendering || "热门仓库".equals(currentCat)) return;
        if (shownRepos.size() >= repos.size()) {
            // 本地已经全铺完了：还有额度就去拿新的一页，拿不到就到此为止。
            // 发现模式（「全部」）的榜单是分页的，一直能往后翻，所以不设「到顶」开关
            if (isDiscoverCat(currentCat) || repos.size() < REC_MAX) {
                if (!recExhausted) loadRecommend(false);
            }
            return;
        }
        // 本地还有没铺的：先铺出来（不请求网络）
        showRepos(false);
    }

    // ------------------------------------------------------------ 下拉刷新

    private void setupPullRefresh() {
        final ViewGroup root = findViewById(R.id.root);
        // 刷新胶囊 = 小转圈 + 文案：从「文字飘一下」升级成能看出「在转、在等我」
        pullBar = new LinearLayout(this);
        pullBar.setOrientation(LinearLayout.HORIZONTAL);
        pullBar.setGravity(Gravity.CENTER_VERTICAL);
        pullBar.setBackground(Ui.cardSolid(this, Ui.R_CARD));
        pullBar.setElevation(dp(10));
        pullBar.setPadding(dp(14), dp(8), dp(18), dp(8));
        pullBar.setAlpha(0f);
        pullBar.setVisibility(View.GONE);   // 2.30.97：浮层，默认不占位也不吃触摸

        pullSpin = new SpinView(this);
        pullSpin.setColor(Ui.col(this, R.color.accent));
        pullSpin.setVisibility(View.GONE);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(14), dp(14));
        slp.rightMargin = dp(8);
        pullBar.addView(pullSpin, slp);

        pullTip = new TextView(this);
        pullTip.setText("下拉刷新推荐");
        pullTip.setTextSize(12f);
        pullTip.setTextColor(Ui.col(this, R.color.accent));
        pullTip.setGravity(Gravity.CENTER);
        pullBar.addView(pullTip);

        // 顶部提示不再贴在状态栏/刘海下：插进内容流里，位置在标题区之后、搜索框之前，
        // 顶部 WindowInsets 由 content 的 paddingTop 承担，这里不用自己算状态栏高度
        // 2.30.97：下拉胶囊从「插进 content 的占位行」改成浮层。
        // 以前它 VISIBLE 时会在分类行和第一张卡之间撑出一条 + 自身高度的空位（用户圈的就是那段），
        // 现在直接浮在吸顶带下沿，出现/消失都不动布局，下面内容不会跟着跳。
        try {
            android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            int headH = stickyHead != null ? stickyHead.getHeight() : 0;
            lp.topMargin = (headH > 0 ? headH : statusBarHeight() + dp(2)) + dp(10);
            root.addView(pullBar, lp);
            if (navBar != null && navBar.getParent() == root) root.bringChildToFront(navBar);
        } catch (Throwable ignored) {
        }

        if (repoList != null) repoList.setOverScrollMode(View.OVER_SCROLL_NEVER);
        // 下拉手势装在当前模式的滚动者上（新版 = homeList，旧版 = scroll）
        final View gestureHost = pageHost();
        if (gestureHost == null) return;
        gestureHost.setOverScrollMode(View.OVER_SCROLL_NEVER);
        gestureHost.setOnTouchListener(new View.OnTouchListener() {
            float downY;
            boolean pulling;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY = e.getRawY();
                        pulling = !gestureHost.canScrollVertically(-1);
                        break;
                    case MotionEvent.ACTION_MOVE:
                        if (!pulling) return false;
                        float dy = e.getRawY() - downY;
                        if (dy > dp(8)) {
                            float a = Math.min(1f, dy / dp(90));
                            setPullAlpha(a);
                            // 越往下拉，胶囊越「长出来」一点，手感是有阻力的
                            float s = 0.9f + 0.1f * a;
                            pullBar.setScaleX(s);
                            pullBar.setScaleY(s);
                            pullTip.setText(dy > dp(90) ? "松开刷新推荐" : "下拉刷新推荐");
                            pullTip.setTextColor(dy > dp(90)
                                    ? Ui.col(MainActivity.this, R.color.link)
                                    : Ui.col(MainActivity.this, R.color.accent));
                            return true;
                        }
                        break;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (pulling) {
                            float up = e.getRawY() - downY;
                            if (up > dp(90)) {
                                setPullAlpha(1f);
                                pullBar.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
                                pullActive = true;
                                showSpin(true);
                                // 保险丝：请求如果被顶掉或没回调，别让「正在刷新…」永远挂在页面上
                                pullBar.removeCallbacks(pullFuse);
                                pullBar.postDelayed(pullFuse, 12000);
                                pullTip.setText("正在刷新…");
                                pullTip.setTextColor(Ui.col(MainActivity.this, R.color.accent));
                                pullSlowHint();
                                loadRecommend(true);
                                return true;
                            }
                        }
                        pullBar.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
                        hidePull();
                        setPullAlpha(0f);      // 没触发刷新就一定收干净，别留半透明胶囊挂在页面上
                        showSpin(false);
                        pulling = false;
                        break;
                    default:
                        break;
                }
                return false;
            }
        });

        if (useRv || scroll == null) return;   // 新版触底在 setAdapter 时挂在 homeList 上；旧版容器缺失就直接跳过
        scroll.setOnScrollChangeListener(new View.OnScrollChangeListener() {
            @Override
            public void onScrollChange(View v, int x, int y, int ox, int oy) {
                View child = scroll.getChildAt(0);
                if (child == null) return;
                if (y + scroll.getHeight() >= child.getHeight() - dp(700)) onNearBottom();
            }
        });
    }

    /** 刷新只在真正拿到资源后收尾，并给出「成功」的明确反馈。 */
    private void okPull(boolean reset, int count) {
        pullActive = false;
        if (pullBar != null) pullBar.removeCallbacks(pullFuse);
        // 2.30.57：pullTip 是 setupPullRefresh 里才建的。只要它没建起来（前面某段抛过异常、
        // 或者页面还没铺完数据就回来了），这里 setText 就是空指针 —— 日志里那条
        // crash.NullPointerException 就是它，用户看到的是「换一批就闪退」。
        if (pullTip == null || pullBar == null) return;
        if (reset) {
            // 成功先亮一下绿色「✓ 已更新」，再收起来，比直接消失更有交代
            pullTip.setText("✓ 已更新 " + count + " 个资源");
            pullTip.setTextColor(Ui.col(this, R.color.done_green));
            showSpin(false);
            setPullAlpha(1f);
            pullBar.animate().scaleX(1f).scaleY(1f).setDuration(160).start();
            pullBar.removeCallbacks(hidePullTask);
            pullBar.postDelayed(hidePullTask, 900);
        } else {
            hidePull();
        }
    }

    private void failPull(String msg) {
        pullActive = false;
        if (pullBar != null) pullBar.removeCallbacks(pullFuse);
        if (pullBar == null || pullTip == null) return;
        showSpin(false);
        if (pullTip != null) {
            pullTip.setText(msg == null || msg.isEmpty() ? "没刷新成功，再试一次" : msg);
            pullTip.setTextColor(Ui.col(this, R.color.danger));
        }
        hidePullLater(2200);
        toast(msg);
    }

    /** 3.5 秒还没回来就换个文案，别让人以为卡死。 */
    private void pullSlowHint() {
        if (pullTip == null) return;
        pullTip.removeCallbacks(pullSlowTask);
        pullTip.postDelayed(pullSlowTask, 3500);
    }

    private final Runnable pullSlowTask = new Runnable() {
        @Override
        public void run() {
            if (!pullActive || pullTip == null) return;
            pullTip.setText("网络有点慢，还在拉取…");
            hidePullLater(25000);
        }
    };

    private LinearLayout pullBar;
    private SpinView pullSpin;

    private void showSpin(boolean on) {
        if (pullSpin == null) return;
        if (on) {
            pullSpin.setVisibility(View.VISIBLE);
            pullSpin.start();
        } else {
            pullSpin.setVisibility(View.GONE);
            pullSpin.stop();
        }
    }

    private void setPullAlpha(float a) {
        if (pullBar == null) return;
        // 浮层形态下必须自己管可见性：alpha=0 的 View 依然会吃掉触摸事件
        if (a > 0.02f) {
            if (pullBar.getVisibility() != View.VISIBLE) pullBar.setVisibility(View.VISIBLE);
        } else if (a <= 0f) {
            pullBar.setVisibility(View.GONE);
        }
        pullBar.setAlpha(a);
    }

    private void hidePull() {
        if (pullBar == null) return;
        pullBar.removeCallbacks(hidePullTask);
        showSpin(false);
        pullBar.animate().alpha(0f).setDuration(180)
                .setListener(new android.animation.AnimatorListenerAdapter() {
                    @Override
                    public void onAnimationEnd(android.animation.Animator animation) {
                        if (pullTip != null) {
                            pullTip.setText("下拉刷新推荐");
                            pullTip.setTextColor(Ui.col(MainActivity.this, R.color.accent));
                        }
                        if (pullBar != null) {
                            pullBar.setScaleX(1f);
                            pullBar.setVisibility(View.GONE);
                        }
                    }
                }).start();
    }

    /** 兜底：网络卡住 / 被限流时也必须自己消失，不能一直「正在刷新」。 */
    private final Runnable pullFuse = new Runnable() {
        @Override
        public void run() {
            if (!pullActive) return;
            pullActive = false;
            hidePull();
        }
    };

    private final Runnable hidePullTask = new Runnable() {
        @Override
        public void run() {
            hidePull();
        }
    };

    private void hidePullLater(long ms) {
        if (pullBar == null) return;
        pullBar.removeCallbacks(hidePullTask);
        pullBar.postDelayed(hidePullTask, ms);
    }

    // 2.30.95：原来那排 Magisk / LSPosed / KernelSU 之类的标签整块删掉（含 buildQuickRow 方法与调用点）。
    /** 历史搜索（最近 10 条），空则不占位置。 */
    private void buildHistoryRow() {
        if (historyRow == null || historyScroll == null) return;
        historyRow.removeAllViews();
        java.util.List<String> his = Prefs.history(this);
        historyScroll.setVisibility(his.isEmpty() ? View.GONE : View.VISIBLE);
        if (his.isEmpty()) return;

        // 2.30.94：不再在行首放「历史」二字标题，直接就是词条（用户要求去掉这个标签）
        for (final String q : his) {
            // 2.30.54：历史一条 = 「词 + ×」，点词直接搜，点 × 只删这一条（不用长按）
            LinearLayout pill = new LinearLayout(this);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(Gravity.CENTER_VERTICAL);
            pill.setBackground(Ui.subtle(this, Ui.R_BTN));
            pill.setPadding(dp(11), dp(6), dp(6), dp(6));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            pill.setLayoutParams(lp);

            TextView chip = new TextView(this);
            chip.setText(q);
            chip.setTextSize(12f);
            chip.setGravity(Gravity.CENTER);
            chip.setTextColor(Ui.textSecondary(this));
            chip.setPadding(0, 0, dp(4), 0);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    searchInput.setText(q);
                    searchInput.setSelection(q.length());
                    doSearch();
                }
            });
            pill.addView(chip);

            TextView kill = new TextView(this);
            kill.setText("×");
            kill.setTextSize(11f);
            kill.setGravity(Gravity.CENTER);
            kill.setTextColor(Ui.textHint(this));
            kill.setPadding(dp(4), dp(1), dp(4), dp(1));
            kill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.removeHistory(MainActivity.this, q);
                    buildHistoryRow();
                    Tip.show(MainActivity.this, "已删除「" + q + "」");
                }
            });
            pill.addView(kill);
            historyRow.addView(pill);
        }

        // 2.30.54：历史行放开（用户要能看到并单条删除）
        historyScroll.setVisibility(View.VISIBLE);

        TextView clear = new TextView(this);
        clear.setText("清空");
        clear.setTextSize(11f);
        clear.setTextColor(Ui.col(this, R.color.danger));
        clear.setPadding(dp(6), dp(7), dp(2), dp(7));
        clear.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Prefs.clearHistory(MainActivity.this);
                buildHistoryRow();
                toast("已清空历史搜索");
            }
        });
        historyRow.addView(clear);
    }

    /** 搜索结果显示纯内容：隐藏分类/常用入口，回到推荐时再显示。 */
    private void setSearchMode(boolean searching) {
        searchingMode = searching;
        int vis = searching ? View.GONE : View.VISIBLE;
        if (catScroll != null) catScroll.setVisibility(vis);
        syncTrendChips();
        if (btnMore != null && searching) btnMore.setVisibility(View.GONE);
        // 展示页不再贴「AI 识别 · 分类」的角标：标签只留给「可能想找」这种有用的信息
        if (storeAdapter != null) storeAdapter.setShowCategory(false);
    }

    private boolean matchesCat(Repo r, String cat) {
        if (cat == null || cat.equals("全部")) return true;
        String c = r.category;
        if (c == null || c.isEmpty()) c = Classifier.detect(r);
        return cat.equals(c);
    }

    private boolean alreadyHave(Repo r) {
        for (Repo x : repos) {
            if (x.fullName != null && x.fullName.equals(r.fullName)) return true;
        }
        return false;
    }

    private void doSearch() {
        final String q = searchInput.getText().toString().trim();
        if (TextUtils.isEmpty(q)) {
            toast("先输入要搜的软件名");
            return;
        }
        hideKeyboard();
        SuggestPopup.dismiss();
        // 结果用浮窗展示，首页的推荐列表和滚动位置都保持不动
        SearchSheet.open(this, q, new Runnable() {
            @Override
            public void run() {
                buildHistoryRow();
            }
        });
    }

    private void hideKeyboard() {
        try {
            InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
            if (imm != null) imm.hideSoftInputFromWindow(searchInput.getWindowToken(), 0);
            searchInput.clearFocus();
        } catch (Exception ignored) {
        }
    }

    /** 用真实系统栏 inset 排版，兼容手势导航、刘海/挖孔屏和 Android 15+ 强制全面屏。 */
    private void applyWindowInsets() {
        final View rootView = findViewById(R.id.root);
        ViewCompat.setOnApplyWindowInsetsListener(rootView,
                new OnApplyWindowInsetsListener() {
                    @Override
                    public WindowInsetsCompat onApplyWindowInsets(View v, WindowInsetsCompat insets) {
                        androidx.core.graphics.Insets bars = insets.getInsets(
                                WindowInsetsCompat.Type.systemBars()
                                        | WindowInsetsCompat.Type.displayCutout());
                        // 底部留白 = 140dp + 系统导航栏 inset：最后一条推荐能完整露在悬浮胶囊上面
                        // 2.30.117：左右也带上 inset —— 横屏时刘海/挖孔在侧边，不给就会盖住第一列文字
                        int sideL = bars.left + dp(20);
                        int sideR = bars.right + dp(20);
                        if (useRv && homeList != null) {
                            homeList.setPadding(sideL, bars.top + dp(14), sideR,
                                    bars.bottom + dp(140));
                        } else {
                            content.setPadding(sideL, bars.top + dp(14), sideR,
                                    bars.bottom + dp(140));
                        }
                        if (navBar != null) {
                            ViewGroup.MarginLayoutParams lp =
                                    (ViewGroup.MarginLayoutParams) navBar.getLayoutParams();
                            lp.bottomMargin = bars.bottom + dp(10);
                            navBar.setLayoutParams(lp);

        // 2.30.75：整页滚动者底部补留白，否则最后一条仓库卡钻到胶囊和 AI 球底下被遮
        View sc = findViewById(R.id.scroll);
        if (sc != null) {
            int padBottom = navigationBarHeight() + dp(12) + dp(56) + dp(16);   // 2.30.80 胶囊高 56
            sc.setPadding(sc.getPaddingLeft(), sc.getPaddingTop(), sc.getPaddingRight(), padBottom);
        }
                        }
                        // 右下搜索圆钮跟胶囊同一基线（不然一个高一个低，看着像被裁了一半）
                        View fab = rootView.findViewWithTag("homeSearchFab");
                        if (fab != null) {
                            ViewGroup.MarginLayoutParams fl =
                                    (ViewGroup.MarginLayoutParams) fab.getLayoutParams();
                            fl.bottomMargin = bars.bottom + dp(10);
                            fl.rightMargin = dp(16);
                            fab.setLayoutParams(fl);
                        }
                        return insets;
                    }
                });
        ViewCompat.requestApplyInsets(rootView);
    }

    /** 设置页里显示当前风格名。 */
    private void setupNav() {
        // 导航条原本是半透明玻璃，下面的列表文字会透上来糊成一团，改成近乎不透明的卡
        // HyperGO：悬浮胶囊 #E8FFFFFF / 32dp 圆角 / 62dp 高，右侧另有独立 54dp 圆形搜索按钮
        navBar.setBackground(Ui.navCapsule(this));
        navBar.setElevation(dp(10));
        // 2.30.87：底栏不再往下投黑影 —— 深色主题下那圈阴影落在屏幕最底下，看着就是一条黑边
        if (android.os.Build.VERSION.SDK_INT >= 28) {
            navBar.setOutlineSpotShadowColor(0x00000000);
            navBar.setOutlineAmbientShadowColor(0x00000000);
        }
        // 2.30.81 融合边角：裁到背景轮廓，选中块的直角会被胶囊圆角切掉，边角跟胶囊长成一片
        navBar.setClipToOutline(true);
        // navBar 的父容器是 FrameLayout，必须用通用的 MarginLayoutParams，强转 LinearLayout.LayoutParams 会崩
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) navBar.getLayoutParams();
        boolean liq = Ui.isLiquid(this);
        lp.bottomMargin = navigationBarHeight() + dp(liq ? 8 : 14);
        if (liq) {
            // 2.30.78 照参考稿的长度：不铺满整屏，居中悬浮，胶囊宽度约 2/3 屏宽。
            // 参考稿 4 格 / 411dp 屏 / 占 67% → 每格 69dp；这里 5 格取 56dp，总宽 296dp ≈ 72%，长度观感一致。
            lp.width = ViewGroup.LayoutParams.WRAP_CONTENT;
            lp.leftMargin = 0;
            lp.rightMargin = 0;
            if (lp instanceof android.widget.FrameLayout.LayoutParams) {
                ((android.widget.FrameLayout.LayoutParams) lp).gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            }
            // 2.30.75：内容原来贴到 24dp 圆角的弧线上，看着"占满边"。留 12dp 内边距，图标离弧线有余量
            navBar.setPadding(dp(8), 0, dp(8), 0);
            int[] navIds = {R.id.navStore, R.id.navFollow, R.id.navMsg, R.id.navMe, R.id.navSettings};
            for (int id : navIds) {
                View it = findViewById(id);
                if (it == null || !(it.getLayoutParams() instanceof LinearLayout.LayoutParams)) continue;
                LinearLayout.LayoutParams ilp = (LinearLayout.LayoutParams) it.getLayoutParams();
                ilp.width = dp(60);   // 2.30.80 加长：5 格 × 60 + 16 = 316dp ≈ 77% 屏宽，比参考稿再长一档
                ilp.weight = 0f;
                it.setLayoutParams(ilp);
            }
        } else {
            // 极光版：胶囊铺满，右边留出独立搜索圆钮的位置
            lp.leftMargin = dp(16);
            lp.rightMargin = dp(16 + 58 + 10);
        }
        navBar.setLayoutParams(lp);

        ImageView iStore = findViewById(R.id.navStoreIcon);
        ImageView iFollow = findViewById(R.id.navFollowIcon);
        ImageView iMsg = findViewById(R.id.navMsgIcon);
        ImageView iSettings = findViewById(R.id.navSettingsIcon);
        ImageView iMe = findViewById(R.id.navMeIcon);
        // 2.30.55：GitHub 那格原来是一枚彩色头像式图标，和另外四个 1.8dp 描边图标不是一套，
        // 底栏看着就不齐。换成同规格的分支线图标（白描边，选中/未选中只改染色）。
        if (iMe != null) iMe.setImageResource(R.drawable.ic_git);
        TextView tStore = findViewById(R.id.navStoreText);
        TextView tFollow = findViewById(R.id.navFollowText);
        TextView tMsg = findViewById(R.id.navMsgText);
        TextView tSettings = findViewById(R.id.navSettingsText);
        TextView tMe = findViewById(R.id.navMeText);

        int inactive = Ui.col(this, R.color.nav_inactive_text);
        // 液态玻璃下选中项是「浅蓝胶囊 + 蓝字」（照参考稿），极光版仍是深墨字
        int active = ACCENT();
        findViewById(R.id.navStore).setBackground(Ui.navActive(this, ACCENT()));
        iStore.setColorFilter(active);
        tStore.setTextColor(active);
        tStore.getPaint().setFakeBoldText(true);
        iSettings.setColorFilter(inactive);
        tSettings.setTextColor(inactive);
        iFollow.setColorFilter(inactive);
        tFollow.setTextColor(inactive);
        iMsg.setColorFilter(inactive);
        tMsg.setTextColor(inactive);
        iMe.setColorFilter(inactive);
        tMe.setTextColor(inactive);

        // 每个导航项：点下去图标弹一下 + 页面用统一的转场动画过去
        findViewById(R.id.navStore).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "底部导航 · 商店");
                // 2.30.111：设置页开着时先收掉它。不收的话它一直压在上面，
                // setNavTab(TAB_STORE) 又被 settingsOpen() 守卫挡住，点商店看着像没反应。
                closeSettingsIfOpen();
                showStoreLayers();
                syncStoreLayers();
                Anim.bounce(findViewById(R.id.navStoreIcon));
                // 关注 / 消息是盖在首页上的面板，点商店就收起来，回到原来的滚动位置
                // 2.30.24：条件从 isOpen() 换成 isOpen() || isShowing()。
                // isOpen() 只看 tab，收面板动画被 cancel 时 tab 已经是 STORE、壳却还半透明挂着，
                // 这条 if 直接跳过 → 面板继续盖着首页 → 点商店像没反应（用户报的就是这个）。
                if (panel != null && (panel.isOpen() || panel.isShowing())) {
                    panel.forceClose();
                    // 2.30.93：首页内容全程不淡出（面板是从底部滑上来的，底下一帧都不能空）
                }
                setNavTab(HomePanel.TAB_STORE);
                pageTop();
            }
        });
        findViewById(R.id.navFollow).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "底部导航 · 关注");
                Anim.bounce(findViewById(R.id.navFollowIcon));
                openPanel(HomePanel.TAB_FOLLOW);
            }
        });
        findViewById(R.id.navMsg).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "底部导航 · 消息");
                Anim.bounce(findViewById(R.id.navMsgIcon));
                openPanel(HomePanel.TAB_MSG);
            }
        });
        findViewById(R.id.navMe).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Anim.bounce(findViewById(R.id.navMeIcon));
                openPanel(HomePanel.TAB_GH);
            }
        });
        findViewById(R.id.navSettings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closeSettingsIfOpen();
                Anim.bounce(findViewById(R.id.navSettingsIcon));
                showSettings();
            }
        });
    }

    private HomePanel panel;


    /**
     * 净化模式落地（2.30.26）。
     *
     * 原则：**只改可见性 / 只改展示文字**，一条功能都没删。所有入口的点击逻辑、下载引擎、
     * 自更新、令牌读写全部原样在，关掉净化立刻回来。
     */
    private void applyPurify() {
        final boolean on = Prefs.purify(this);
        int[] hide = {R.id.navMsg, R.id.navMe};
        for (int id : hide) {
            View v = findViewById(id);
            if (v != null) v.setVisibility(on ? View.GONE : View.VISIBLE);
        }
        // 2.30.55：左上角不再是品牌名，改成「时间 · 温度 天气」（IP 定位取城市，不需要定位权限）
        refreshSky();
        // 首页副信息（已关注/可更新/版本号）：净化时整行收掉，画面只剩标题和入口
        TextView sub = findViewById(R.id.subtitle);
        if (sub != null) sub.setVisibility(on ? View.GONE : View.VISIBLE);
        // 悬浮搜索圆钮（极光风格才有，液态玻璃本来就没有）
        View fab = null;
        View root = findViewById(R.id.root);
        if (root instanceof android.view.ViewGroup) {
            fab = ((android.view.ViewGroup) root).findViewWithTag("homeSearchFab");
        }
        if (fab != null) fab.setVisibility(on ? View.GONE : View.VISIBLE);
        View aiFab = null;
        if (root instanceof android.view.ViewGroup) {
            aiFab = ((android.view.ViewGroup) root).findViewWithTag("homeAiFab");
        }
        // 2.30.29：净化模式下 AI 钮保留（用户要求「净化也能用 AI」）；
        // 搜索钮被收走了，AI 钮顺势下移到原搜索钮的位置，别在半空悬着。
        if (aiFab != null) {
            aiFab.setVisibility(View.VISIBLE);
            android.widget.FrameLayout.LayoutParams lp =
                    (android.widget.FrameLayout.LayoutParams) aiFab.getLayoutParams();
            lp.bottomMargin = navigationBarHeight() + dp(14) + dp(2)
                    + (on ? 0 : dp(56) + dp(12));   // 2.30.80 胶囊高 56
            aiFab.setLayoutParams(lp);
        }
        // 快捷入口整块重建（4 个 ↔ 2 个）
        LinearLayout quick = findViewById(R.id.quickBox);
        if (quick != null) {
            quick.removeAllViews();
            buildQuickEntries();
        }
        // 面板：GitHub 面板正开着就收回去，别留一个没入口的页面
        if (panel != null) panel.applyPurify(on);
    }

    /** 把一整组设置（标题 + 玻璃卡）收起来。 */
    private void hideGroup(LinearLayout card) {
        if (card == null) return;
        Object tag = card.getTag();
        if (tag instanceof View) ((View) tag).setVisibility(View.GONE);
        card.setVisibility(View.GONE);
    }

    /**
     * 切到「关注」面板（不做 toggle）：别的页面点完「关注」回到这里时用。
     * 以前这一步是 startActivity(FollowActivity) —— 那是个长得不一样的独立页面，
     * 看着就像「点了关注跳到了另一个我的关注」。
     */
    public void openFollowTab() {
        try {
            if (panel == null) {
                panel = new HomePanel(this, (android.widget.FrameLayout) findViewById(R.id.root), navBar);
            }
            if (panel.tab() != HomePanel.TAB_FOLLOW) {
                boolean wasOpen = panel.isOpen();
                panel.show(HomePanel.TAB_FOLLOW);
                setNavTab(HomePanel.TAB_FOLLOW);
            }
            panel.rebuild();
        } catch (Throwable t) {
            com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.UX,
                    "openFollowTab", String.valueOf(t), null);
        }
    }

    /** 页内切换：关注 / 消息不再开新页面，直接盖一层在当前页上，返回键收起即可。 */
    private View stickyHead;

    /** 2.30.99：实测「吸顶带底边 → 第一块内容」的真实像素差，一次补平。 */
    private boolean aligning;

    private void alignContentTop() {
        final View head = stickyHead;
        final ScrollView sv = scroll;
        final View qb = findViewById(R.id.quickBox);
        if (aligning || head == null || sv == null || qb == null) return;
        if (head.getHeight() <= 0 || qb.getHeight() <= 0) return;
        aligning = true;
        sv.post(new Runnable() {
            @Override
            public void run() {
                try {
                    int[] a = new int[2];
                    int[] b = new int[2];
                    qb.getLocationInWindow(a);
                    head.getLocationInWindow(b);
                    int gap = a[1] - (b[1] + head.getHeight());   // 实测空档（已含卡片自身 marginTop）
                    int want = dp(6);
                    int need = gap - want;                        // >0：还要往上收这么多
                    if (Math.abs(need) <= dp(1)) return;
                    int pt = sv.getPaddingTop() - need;
                    if (pt < 0) {
                        // padding 不能为负：先清零，剩下的转成负 margin
                        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) qb.getLayoutParams();
                        lp.topMargin = lp.topMargin + pt;
                        pt = 0;
                        qb.requestLayout();
                    }
                    sv.setPadding(sv.getPaddingLeft(), pt, sv.getPaddingRight(), sv.getPaddingBottom());
                } catch (Throwable ignored) {
                } finally {
                    aligning = false;
                }
            }
        });
    }

    /**
     * 2.30.85：首页吸顶。
     *
     * <p>天气 / 搜索行 / 历史记录从 ScrollView 里摘出来挂到最外层 FrameLayout，作为一条固定带；
     * ScrollView 的 paddingTop 顶到这条带的高度，`clipToPadding=false` 让列表从带子下面穿过去
     * （滚上去被固定带遮住，不会盖住搜索和天气）。
     */
    private void setupStickyHead(int padH) {
        try {
            final android.widget.FrameLayout rootF = (android.widget.FrameLayout) findViewById(R.id.root);
            if (rootF == null || !(content instanceof LinearLayout)) return;
            LinearLayout body = (LinearLayout) content;

            LinearLayout head = new LinearLayout(this);
            head.setOrientation(LinearLayout.VERTICAL);
            head.setPadding(dp(padH), statusBarHeight(), dp(padH), 0);   // 2.30.96 底部不留 padding
            head.setBackground(Ui.headBackdrop(this));

            int[] ids = {R.id.heroBox, R.id.searchRow, R.id.historyScroll};
            for (int id : ids) {
                View v = body.findViewById(id);
                if (v == null || v.getParent() != body) continue;
                android.view.ViewGroup.LayoutParams vlp = v.getLayoutParams();
                body.removeView(v);
                head.addView(v, vlp);
            }

            android.widget.FrameLayout.LayoutParams hlp =
                    new android.widget.FrameLayout.LayoutParams(-1, -2);
            hlp.gravity = Gravity.TOP;
            rootF.addView(head, hlp);
            head.setElevation(dp(3));
            stickyHead = head;

            final ScrollView sv = scroll;
            if (sv != null) {
                // 双保险：首帧 layout 之前也先按 head 高度让一次，避免第一屏错位一帧
                head.post(new Runnable() {
                    @Override
                    public void run() {
                        int h = head.getHeight();
                        if (h > 0) sv.setPadding(sv.getPaddingLeft(), h - dp(8), sv.getPaddingRight(), sv.getPaddingBottom());
                    }
                });
                // 2.30.99：不再靠猜常量。head 与第一块内容都 layout 完以后量一次真实 y 差，
            // 把差额直接扣进 ScrollView 的 paddingTop（扣不动的部分再转成负 margin），
            // 这样无论 head 里多算了几 dp，历史行下面都不会留空。
            head.post(new Runnable() {
                @Override
                public void run() {
                    alignContentTop();
                }
            });
            head.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                    private int lastH;

                    @Override
                    public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int orr, int ob) {
                        int bh = v.getHeight();
                        // 只在 head 自身高度变化时重设基础值：否则 alignContentTop 补进去的差值
                        // 会被这里改回去，两下互相触发就是抖
                        if (bh <= 0 || bh == lastH) return;
                        lastH = bh;
                        int h = bh - dp(8);
                        if (h > 0) sv.setPadding(sv.getPaddingLeft(), h, sv.getPaddingRight(), sv.getPaddingBottom());
                        v.post(new Runnable() {
                            @Override
                            public void run() {
                                alignContentTop();
                            }
                        });
                    }
                });
            }
        } catch (Throwable ignored) {
        }
    }

    /** 2.30.85：定位权限只在第一次问一次（拿系统坐标修天气城市），不给就退回 IP，不反复弹。 */
    private void ensureLocationPermission() {
        try {
            if (checkSelfPermission("android.permission.ACCESS_COARSE_LOCATION")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED) return;
            android.content.SharedPreferences sp = getSharedPreferences("xunliu_loc", 0);
            if (sp.getBoolean("asked", false)) return;
            sp.edit().putBoolean("asked", true).apply();
            requestPermissions(new String[]{android.Manifest.permission.ACCESS_COARSE_LOCATION}, 7101);
        } catch (Throwable ignored) {
        }
    }

    @Override
    public void onRequestPermissionsResult(int req, String[] perms, int[] res) {
        super.onRequestPermissionsResult(req, perms, res);
        if (req != 7101) return;
        boolean ok = res != null && res.length > 0
                && res[0] == android.content.pm.PackageManager.PERMISSION_GRANTED;
        if (ok) {
            Sky.invalidate(this);   // 丢掉 IP 缓存，按真坐标重算一次
            refreshSky();
        }
    }

    /** 底栏占位：胶囊高 + 下边距 + 一点呼吸间距。设置页的 Dialog 高度要让开这一段。 */
    private int navReserve() {
        if (navBar == null) return dp(96);
        int h = navBar.getHeight() > 0 ? navBar.getHeight() : dp(56);
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) navBar.getLayoutParams();
        return h + lp.bottomMargin + dp(12);
    }

    private int screenHeight() {
        try {
            return getResources().getDisplayMetrics().heightPixels;
        } catch (Throwable t) {
            return dp(760);
        }
    }

    /**
     * 2.30.118：收商店层。
     * 以前这里一套逻辑、setNavTab 一套、onResume 一套，口径不一致才有「快闪」和「残留」。
     * 现在全部委托给 {@link #syncStoreLayers()}，留这个名字只是为了不再散落调用点。
     */
    private void hideStoreLayers() {
        syncStoreLayers();
    }

    /** 从面板回商店前先把首页放出来：面板是滑走的，底下必须已经是有内容的一页。 */
    private void showStoreLayers() {
        if (content != null && !settingsOpen()) {
            content.animate().cancel();
            content.setAlpha(1f);
            content.setScaleX(1f);
            content.setScaleY(1f);
            content.setVisibility(View.VISIBLE);
        }
        if (stickyHead != null && !settingsOpen()) stickyHead.setVisibility(View.VISIBLE);
    }

    /**
     * 2.30.118：商店层（首页内容 / 吸顶带 / 下拉胶囊）的可见性**只由这里决定**。
     *
     * <p>以前是三处各写一套：setNavTab 写一套、hideStoreLayers 写一套、onResume 写一套，
     * 三套口径不一致 →「商店切面板快闪一下商店卡片」和「切后台回来商店页浮在面板上」
     * 就是这么来的。现在统一成一句判断：
     * <pre>显示 = 当前在商店 && 没有面板开着 && 没有设置页开着</pre>
     */
    private void syncStoreLayers() {
        syncStoreLayers(false);
    }

    /**
     * @param flushPanel true = 顺手把面板整层拉回「完全不透明、贴到底」。
     *                   onResume 用 true（切后台回来 panel 可能停在 alpha 中间值，中间值和下面的
     *                   商店卡片叠在一起就是「残留印」）；openPanel 用 false，否则会 cancel 掉刚启动的滑入动画。
     */
    private void syncStoreLayers(boolean flushPanel) {
        // 只看 tab：面板是「当前页」才算开着。isShowing() 在淡出 220ms 里也成立，
        // 那个阶段首页本来就该露出来，绝不能按「开着」处理。
        boolean panelOn = panel != null && panel.isOpen();
        boolean onStore = navSel == HomePanel.TAB_STORE || navSel == -1;
        boolean show = onStore && !panelOn && !settingsOpen();
        try {
            if (flushPanel && panelOn && panel != null) panel.restoreLayer();
            if (content != null) {
                content.animate().cancel();
                content.setAlpha(1f);
                content.setScaleX(1f);
                content.setScaleY(1f);
                content.setVisibility(show ? View.VISIBLE : View.INVISIBLE);
            }
            if (stickyHead != null) stickyHead.setVisibility(show ? View.VISIBLE : View.GONE);
            if (pullBar != null && !show) pullBar.setVisibility(View.GONE);
        } catch (Throwable ignored) {
        }
    }

    private void openPanel(int which) {
        closeSettingsIfOpen();
        if (panel == null) {
            panel = new HomePanel(this, (android.widget.FrameLayout) findViewById(R.id.root), navBar);
        }
        if (panel.tab() == which) {
            showStoreLayers();            // 面板要滑走，底下先得有内容
            panel.close();
            syncStoreLayers();
            setNavTab(HomePanel.TAB_STORE);
            return;
        }
        boolean wasOpen = panel.isOpen();
        // 2.30.118：先把商店层收掉再滑入。以前是「滑完 220ms 再收」，
        // 那 220ms 里商店卡片就在面板下面露着 —— 用户看到的就是「快闪一下随即消失」。
        panel.show(which);
        syncStoreLayers();
        // 2.30.93：进面板不再把首页淡出。面板整页从底部滑上来盖住它，
        // 首页始终保持不透明，过渡的任何一帧底下都是完整页面，不会露黑也不会露白。
        setNavTab(which);
        // 已读标记要写 prefs、角标要读一次数据：都放到动画结束后再做（220ms 内主线程只跑动画）。
        // 视觉上没差别：这会儿面板还在淡入，角标本来就看不见。
        navBar.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (which == HomePanel.TAB_MSG) Msgs.markAllRead(MainActivity.this);
                paintMsgDot();
                syncStoreLayers();   // 2.30.118：动画结束后再确认一次状态（此刻面板已铺满）
            }
        }, Motion.D_TAB);
    }

    /**
     * 底部导航高亮。
     *
     * 2.16.1 修：这里是 Tab 动画首帧里最贵的一段 —— 每次切换都 findViewById ×12、
     * 新 new 一个 GradientDrawable、4 个 ImageView setColorFilter、4 个 TextView setTextColor +
     * setFakeBoldText + invalidate。invalidate 会在动画第一帧里把导航栏整条重绘一遍，
     * 正好和 Fade Through 抢那一帧（日志里 h16_32 那 2 帧就是这么来的）。
     * 改法：视图 / 选中背景 / 两套颜色全部缓存一次；选中项没变就什么都不做；
     * 变了的那个 item 才换背景，其余 item 背景本来就该是 null，不重复 set（set 相同值也会 invalidate）。
     */
    private final View[] navItems = new View[4];
    private final ImageView[] navIcons = new ImageView[4];
    private final TextView[] navTexts = new TextView[4];
    private android.graphics.drawable.Drawable navActiveBg;
    private android.graphics.drawable.Drawable navIdleBg;
    private int navSel = -1;

    private void setNavTab(int which) {
        if (which == HomePanel.TAB_STORE && content != null) {
            content.animate().cancel();
            content.setAlpha(1f);
            content.setScaleX(1f);
            content.setScaleY(1f);
        }
        // 商店层可见性的收口在 navSel 更新之后（见下面 navSel = which 那一行后面）
        // 2.30.105：切 tab 时把上一格可能还挂着的按压/涟漪状态清掉。
        // 底栏原来挂的是 Borderless ripple，手指连点时上一圈还没散完，看着就是一块透明水印留在格子上。
        for (int rid : new int[]{R.id.navStore, R.id.navFollow, R.id.navMsg, R.id.navMe, R.id.navSettings}) {
            View nv = findViewById(rid);
            if (nv == null) continue;
            nv.setPressed(false);
            nv.setSelected(false);
            nv.jumpDrawablesToCurrentState();
            if (nv instanceof ViewGroup) {
                ViewGroup g = (ViewGroup) nv;
                for (int ci = 0; ci < g.getChildCount(); ci++) {
                    View cv = g.getChildAt(ci);
                    cv.setPressed(false);
                    cv.jumpDrawablesToCurrentState();
                    cv.animate().cancel();
                    cv.setScaleX(1f);
                    cv.setScaleY(1f);
                }
            }
        }
        if (navSel == which) {
            // 2.30.118：高亮没变也要校一次商店层（面板开关状态可能变了）
            syncStoreLayers();
            return;   // 已经在选中状态：不重复改，避免无意义 invalidate
        }
        navSel = which;
        syncStoreLayers();   // 2.30.118：navSel 定了，商店层的可见性在这里统一落定
        int inactive = Ui.col(this, R.color.nav_inactive_text);
        // 液态玻璃下选中项是「浅蓝胶囊 + 蓝字」（照参考稿），极光版仍是深墨字
        int active = ACCENT();
        if (navActiveBg == null) navActiveBg = Ui.navActive(this, ACCENT());
        int[] ids = {R.id.navStore, R.id.navFollow, R.id.navMsg, R.id.navMe};
        int[] icons = {R.id.navStoreIcon, R.id.navFollowIcon, R.id.navMsgIcon, R.id.navMeIcon};
        int[] texts = {R.id.navStoreText, R.id.navFollowText, R.id.navMsgText, R.id.navMeText};
        for (int i = 0; i < 4; i++) {
            if (navItems[i] == null) {
                navItems[i] = findViewById(ids[i]);
                navIcons[i] = (ImageView) findViewById(icons[i]);
                navTexts[i] = (TextView) findViewById(texts[i]);
            }
            boolean on = i == which;
            View item = navItems[i];
            ImageView ic = navIcons[i];
            TextView tx = navTexts[i];
            if (item == null || ic == null || tx == null) continue;
            // 2.30.107：未选中格子不挂任何背景。以前这里是 selectableItemBackgroundBorderless，
            // 虽然 xml 里删了，但代码切 tab 时又装回来 —— 快速连点残留的半透明圆斑就是它。
            item.setBackground(on ? navActiveBg : null);
            ic.setColorFilter(on ? active : inactive);
            tx.setTextColor(on ? active : inactive);
            tx.getPaint().setFakeBoldText(on);
            tx.invalidate();   // 只有 4 个小 TextView，且只在真切换时发生
            if (on) {
                // 切换动效（选中胶囊浮起来）：缩一下再弹回，新选中的那个才动
                item.setScaleX(0.86f);
                item.setScaleY(0.86f);
                item.animate().scaleX(1f).scaleY(1f)
                        .setDuration(180)
                        .setInterpolator(new android.view.animation.DecelerateInterpolator())
                        .start();
            }
        }
    }

    /** AI 面板选附件：Dialog 自己收不到回调，统一在这里接。 */
    @Override
    protected void onActivityResult(int requestCode, int resultCode, android.content.Intent data) {
        super.onActivityResult(requestCode, resultCode, data);
        if (requestCode == AiSheet.REQ_FILE) {
            if (resultCode == RESULT_OK && data != null) AiSheet.onFilePicked(this, data);
            return;
        }
    }

    @Override
    public void onBackPressed() {
        if (settingsOpen()) {
            closeSettings();
            setNavTab(HomePanel.TAB_STORE);
            return;
        }
        if (panel != null && (panel.isOpen() || panel.isShowing())) {
            showStoreLayers();            // 面板要滑走，底下先得有内容
            panel.forceClose();
            syncStoreLayers();
            setNavTab(HomePanel.TAB_STORE);
            return;
        }
        super.onBackPressed();
    }

    @Override
    public boolean dispatchTouchEvent(android.view.MotionEvent ev) {
        try {
            if (ev.getActionMasked() == android.view.MotionEvent.ACTION_DOWN) {
                RenderWatch.onTouchDown(android.os.SystemClock.uptimeMillis());
            }
            long t = android.os.SystemClock.uptimeMillis();
            boolean handled = super.dispatchTouchEvent(ev);
            // 主线程处理这次触摸本身花了多久（不含渲染）：大 → 点击处理里有重活
            RenderWatch.onDispatched(android.os.SystemClock.uptimeMillis() - t);
            return handled;
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** 自身更新检查（2.16.6）：延迟到首帧之后跑，不抢启动带宽，也不和首屏渲染抢主线程。 */
    private final android.os.Handler selfUpdateHandler =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable selfUpdateCheck = new Runnable() {
        @Override
        public void run() {
            SelfUpdate.auto(MainActivity.this);
        }
    };

    @Override
    protected void onResume() {
        // 切回前台计时起点（2.5.0）：第一行就开始算，后面三个阶段各打一个点，
        // 首帧画出来时自动落一条 page.resume —— 以后再出现「切回来白一下」，日志能指到具体哪一段
        ResumeTrace.begin("MainActivity");
        super.onResume();
        // 2.30.104：从别的页面/Activity 回来先复位首页内容，别让上一轮动画留下的半透明状态
        // 在一帧里透出窗口底色（那一下看着就是「流白」）
        // 2.30.118：回前台不再无条件把首页放出来。
        // 以前这里直接 content.setVisibility(VISIBLE)，可当时用户停在关注/消息/GitHub 面板上，
        // 面板因为切后台被系统丢过一帧、alpha 停在中间值，商店卡片就透上来浮在面板上。
        // 现在统一走 syncStoreLayers：面板开着时它会把面板整层拉回不透明，首页继续收着。
        syncStoreLayers(true);
        // 回到前台先把时间校一遍，别让旧时间留在屏上
        updateClock();
        // 2.30.56：顶栏时钟每秒走，回前台要把 tick 重新挂上（后台里被系统掐掉过）
        refreshSky();
        autoHandler.removeCallbacks(autoSwap);
        autoHandler.postDelayed(autoSwap, AUTO_MS);
        clockHandler.removeCallbacks(clockTick);
        clockHandler.post(clockTick);
        // 软件自己的更新（2.16.6）：到点才联网（6 小时一次），比本机新就弹浅色卡片。
        // 放在「未登录提前返回」之前 —— 没登录也该收到更新提示。
        // 自身更新：先立刻判一次（手里有「查到新版」的缓存就直接重弹，不等网络），
        // 再排一次 2.5 秒的联网检查（60 秒短冷却在 SelfUpdate 里，不会重复发请求）
        selfUpdateHandler.removeCallbacks(selfUpdateCheck);
        selfUpdateHandler.postDelayed(selfUpdateCheck, 220);
        // 公告（2.30.60）：无服务器，读仓库 notice.json。先用缓存画横幅，6 小时内不重复发请求。
        renderNotice();
        bootNotice();
        if (engine == null) {                  // 未登录时 onCreate 提前结束，这里不能再碰引擎
            ResumeTrace.kickDone();            // 没有数据也没有请求，直接进「等首帧」
            ResumeTrace.firstFrame();
            return;
        }
        engine.setListener(this);
        refresh();
        ResumeTrace.dataDone();                // 第一段收工：列表已标记刷新（真正布局在下一帧）
        // 回到首页就顺手看一眼关注的资源有没有发新版（10 分钟内不重复请求）
        Perms.ensure(this);
        Follows.learn(this);
        // 「关注 / 消息」是活的：前台每 15 秒看一次到点没有，到点就静默跑一轮
        if (UpdateWatch.due(this)) {
            UpdateWatch.round(getApplicationContext(), new UpdateWatch.Done() {
                @Override
                public void onDone(int updates, String error) {
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            paintMsgDot();
                        }
                    });
                }
            });
        }
        startWatchLoop();
        paintMsgDot();
        ResumeTrace.kickDone();                // 第二段收工：关注/消息/轮询这些请求都发出去了
        ResumeTrace.firstFrame();              // 第三段开始：等第一帧，画出来就落 page.resume
    }

    /** 给弹窗用完回来刷新角标用。 */
    public void refreshMsgDot() {
        paintMsgDot();
    }

    /** 底部导航角标：关注 = 可更新 + 新版本未读；消息 = 全部未读，都用红色数字。 */
    private void paintMsgDot() {
        try {
            int updateCount = 0;
            try {
                for (Follows.Item it : Follows.all(this)) {
                    if (!android.text.TextUtils.isEmpty(it.latestTag) && !android.text.TextUtils.isEmpty(it.tag)
                            && Ver.cmp(Ver.of(it.latestTag), Ver.of(it.tag)) > 0) updateCount++;
                }
            } catch (Throwable ignored) {
            }
            setBadge(followBadge, Math.max(Msgs.unreadFollow(this), updateCount));
            // 角标刷新不再连带整页重建：以前这里 panel.rebuild() → buildFollow() 会全量检测 + 排序，
            // 点一下消息就说卡半秒。现在只画角标；关注数据真的变了由 refreshIfChanged() 判断。
            setBadge(msgBadge, Msgs.unread(this));
            View dot = findViewById(R.id.msgDot);
            if (dot != null) dot.setVisibility(View.GONE);
        } catch (Throwable ignored) {
        }
    }

    /** 把某个 View 到根之间的所有容器都设成不裁剪。 */
    private void unclip(View v) {
        try {
            View cur = v;
            while (cur != null) {
                if (cur instanceof ViewGroup) {
                    ((ViewGroup) cur).setClipChildren(false);
                    ((ViewGroup) cur).setClipToPadding(false);
                }
                if (!(cur.getParent() instanceof View)) break;
                cur = (View) cur.getParent();
            }
        } catch (Throwable ignored) {
        }
    }

    private void setBadge(TextView tv, int n) {
        if (tv == null) return;
        if (n <= 0) {
            if (tv.getVisibility() != View.GONE) tv.setVisibility(View.GONE);
            return;
        }
        String txt = n > 99 ? "99+" : String.valueOf(n);
        boolean changed = !txt.contentEquals(tv.getText());
        tv.setText(txt);
        if (tv.getVisibility() != View.VISIBLE) {
            tv.setVisibility(View.VISIBLE);
            Anim.bounce(tv);
        } else if (changed) {
            Anim.bounce(tv);
        }
    }

    /** 前台轮询：每 15 秒看一次是否到点（到点才真请求，不会打爆额度）。 */
    private void startWatchLoop() {
        if (watchLoopOn) return;
        watchLoopOn = true;
        watchTick = new Runnable() {
            @Override
            public void run() {
                if (!watchLoopOn) return;
                try {
                    paintMsgDot();      // 角标跟着最新未读数走，不用等一轮网络检查
                    if (ChatFeed.due(MainActivity.this)) {
                        ChatFeed.check(getApplicationContext(), new ChatFeed.Done() {
                            @Override
                            public void onDone(int added, String error) {
                                if (added > 0) runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        paintMsgDot();
                                        if (panel != null) panel.rebuild();
                                    }
                                });
                            }
                        });
                    }
                    if (UpdateWatch.due(MainActivity.this)) {
                        UpdateWatch.round(getApplicationContext(), new UpdateWatch.Done() {
                            @Override
                            public void onDone(int updates, String error) {
                                runOnUiThread(new Runnable() {
                                    @Override
                                    public void run() {
                                        paintMsgDot();
                                        if (panel != null) panel.refreshIfChanged();
                                    }
                                });
                            }
                        });
                    }
                } catch (Throwable ignored) {
                }
                watchLoop.postDelayed(this, 15000);
            }
        };
        watchLoop.postDelayed(watchTick, 2000);
    }

    private void stopWatchLoop() {
        watchLoopOn = false;
        watchLoop.removeCallbacksAndMessages(null);
    }

    @Override
    protected void onPause() {
        super.onPause();
        autoHandler.removeCallbacks(autoSwap);
        stopWatchLoop();
    }

    @Override
    protected void onDestroy() {
        if (engine != null) engine.setListener(null);
        stopWatchLoop();
        // 2.19.5：把挂在 Activity 上的定时器/延迟任务全部摘掉。
        // 以前 clockTick 每 20 秒还会往已销毁的 Activity 里 post 一次（页面关了还在跑，
        // 持有整棵 View 树 → 内存回收不掉），这里统一清。
        try {
            clockHandler.removeCallbacks(clockTick);
            autoHandler.removeCallbacks(autoSwap);
            uiHandler.removeCallbacksAndMessages(null);
        } catch (Throwable ignored) {
        }
        super.onDestroy();
    }

    @Override
    public void onChanged() {
        if (engine == null) return;
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                refresh();
            }
        });
    }

    private void refresh() {
        if (engine == null) return;
        if (adapter != null) adapter.notifyDataSetChanged();
        refreshPinned();
    }

    /**
     * 目标稿首页的「已固定」卡：拿真实任务状态填，不做假数据。
     * 有任务在跑 → 显示个数与总速度；没有 → 提示去搜软件。点整卡进下载页。
     */
    private void refreshPinned() {
        final TextView t = findViewById(R.id.pinnedTitle);
        final TextView s = findViewById(R.id.pinnedSub);
        View card = findViewById(R.id.pinnedCard);
        if (t == null || s == null) return;
        if (card != null && card.getTag() == null) {
            card.setTag("bound");
            card.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Track.click("MainActivity", "已固定卡");
                    openDownloads();
                }
            });
            Anim.press(card, 0.99f);
        }
        int run = 0, paused = 0, err = 0;
        long speed = 0;
        try {
            java.util.List<Task> list = engine.getTasks();
            for (Task k : list) {
                if (k.status == Task.RUNNING) {
                    run++;
                    speed += k.speed;
                } else if (k.status == Task.PAUSED) paused++;
                else if (k.status == Task.ERROR) err++;
            }
        } catch (Throwable ignored) {
        }
        if (run > 0) {
            t.setText(run + " 个任务正在下载");
            s.setText("总速度 " + Fmt.speed(speed) + " · 点开看进度、换线路");
        } else if (paused > 0) {
            t.setText(paused + " 个任务已暂停");
            s.setText("点开可以继续，断了也能续传");
        } else if (err > 0) {
            t.setText(err + " 个任务失败了");
            s.setText("点开看错误原因、换条线路重试");
        } else {
            t.setText("继续上次的下载");
            s.setText("这里显示正在下载的任务，搜到软件就能下");
        }
    }

    private void askNotificationPermission() {
        if (Build.VERSION.SDK_INT >= 33) {
            if (checkSelfPermission("android.permission.POST_NOTIFICATIONS")
                    != android.content.pm.PackageManager.PERMISSION_GRANTED) {
                requestPermissions(new String[]{"android.permission.POST_NOTIFICATIONS"}, 9001);
            }
        }
    }

    // ------------------------------------------------------------ 任务操作

    private void handleAction(Task t) {
        switch (t.status) {
            case Task.RUNNING:
                engine.pause(t);
                break;
            case Task.DONE:
                openFile(t);
                break;
            default:
                engine.resume(t);
                break;
        }
        refresh();
    }

    /** 下载任务页入口。 */
    private void openDownloads() {
        startActivity(new Intent(this, DownloadsActivity.class));
    }

    private void handleOpen(Task t) {
        if (t.status == Task.DONE) {
            openFile(t);
        } else if (t.status == Task.RUNNING) {
            engine.pause(t);
        } else {
            engine.resume(t);
        }
        refresh();
    }

    private void askDelete(final Task t) {
        final Dialog d = sheet(R.layout.dialog_confirm);
        ((View) d.findViewById(R.id.card)).setBackground(Ui.glass(this, Ui.R_CARD));
        TextView ok = d.findViewById(R.id.ok);
        ok.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFFFF9A90, 0xFFE0463C));
        d.findViewById(R.id.cancel).setBackground(Ui.subtle(this, Ui.R_BTN));
        d.findViewById(R.id.cancel).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                engine.remove(t);
                d.dismiss();
                toast("已删除");
                refresh();
            }
        });
        Ui.showSafe(d);
    }

    private void openFile(Task t) {
        File f = new File(t.path);
        if (!f.exists()) {
            toast("文件已不存在，请重新下载");
            return;
        }
        try {
            Uri uri = FileProvider.getUriForFile(this, getPackageName() + ".fileprovider", f);
            Intent i = new Intent(Intent.ACTION_VIEW);
            i.setDataAndType(uri, mimeOf(t.name));
            i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
            i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
            startActivity(i);
        } catch (Exception e) {
            toast("没有可打开该文件的应用");
        }
    }

    private String mimeOf(String name) {
        String n = name == null ? "" : name.toLowerCase(Locale.US);
        if (n.endsWith(".apk")) return "application/vnd.android.package-archive";
        if (n.endsWith(".zip")) return "application/zip";
        if (n.endsWith(".png")) return "image/png";
        if (n.endsWith(".jpg") || n.endsWith(".jpeg")) return "image/jpeg";
        if (n.endsWith(".webp")) return "image/webp";
        if (n.endsWith(".mp4")) return "video/mp4";
        if (n.endsWith(".mp3")) return "audio/mpeg";
        if (n.endsWith(".pdf")) return "application/pdf";
        if (n.endsWith(".txt")) return "text/plain";
        return "*/*";
    }

    // ------------------------------------------------------------ 弹窗

    private Dialog sheet(int layout) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(layout);
        Sheet.style(d, this, R.id.card);
        return d;
    }

    private void showAddDialog() {
        final Dialog d = sheet(R.layout.dialog_add);
        View card = d.findViewById(R.id.card);
        card.setBackground(Ui.cardSolid(this, Ui.R_CARD));

        final EditText input = d.findViewById(R.id.urlInput);
        input.setBackground(Ui.subtle(this, Ui.R_BTN));

        TextView paste = d.findViewById(R.id.pasteBtn);
        paste.setBackground(Ui.subtle(this, Ui.R_BTN));
        TextView cancel = d.findViewById(R.id.cancel);
        cancel.setBackground(Ui.subtle(this, Ui.R_BTN));
        TextView ok = d.findViewById(R.id.ok);
        ok.setBackground(Ui.gradient(this, Ui.R_BTN, BTN_FROM, BTN_TO));

        // 自动把剪贴板里的链接填进来
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                    && cm.getPrimaryClip().getItemCount() > 0) {
                CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(this);
                if (cs != null) {
                    String s = cs.toString().trim();
                    if (s.startsWith("http")) input.setText(s);
                }
            }
        } catch (Exception ignored) {
        }

        paste.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                try {
                    ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null && cm.hasPrimaryClip() && cm.getPrimaryClip() != null
                            && cm.getPrimaryClip().getItemCount() > 0) {
                        CharSequence cs = cm.getPrimaryClip().getItemAt(0).coerceToText(MainActivity.this);
                        if (cs != null) input.setText(cs.toString().trim());
                    }
                } catch (Exception ignored) {
                }
            }
        });

        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String url = input.getText().toString().trim();
                if (url.length() < 5 || !url.contains(".")) {
                    toast("请输入有效的下载链接");
                    return;
                }
                // 粘贴链接下载也先问一句：走软件内多线程，还是丢给浏览器/别的下载器
                final String link = url;
                DownloadChoice.ask(MainActivity.this, "", link, 0, new DownloadChoice.Pick() {
                    @Override
                    public void inApp() {
                        engine.addTask(link);
                        toast("已加入下载队列");
                        refresh();
                    }
                });
                d.dismiss();
            }
        });

        Ui.showSafe(d);
        input.requestFocus();
        input.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    InputMethodManager imm = (InputMethodManager) getSystemService(Context.INPUT_METHOD_SERVICE);
                    if (imm != null) imm.showSoftInput(input, InputMethodManager.SHOW_IMPLICIT);
                } catch (Exception ignored) {
                }
            }
        }, 120);
    }

    // ============================================================ 设置页（2.16.10 重构）
    //
    // 结构：主设置页 = 6 组「小标题 + 一张卡（多行 + 细分割线）」。
    //   · 主页面只留高频开关和明确子页入口；
    //   · 低频/诊断/危险操作（清空记录、继续全部、单线程、源码解包）收进子页或「高级模式」；
    //   · 所有开关仍然读写原来那套 Prefs 方法，SharedPreferences key 一个没改。
    // 视觉：不再「一项一个大胶囊」，开关统一在右侧 Switch，可跳转项右侧是 ›，选择器右侧显示当前值。

    /** 高级模式（诊断 / 排障）是否展开。独立的 UI 偏好，不动任何既有开关的存储。 */
    private static final String UI_PREF = "xunliu_ui";

    private boolean advancedOn() {
        return getSharedPreferences(UI_PREF, MODE_PRIVATE).getBoolean("advanced", false);
    }

    private void setAdvancedOn(boolean on) {
        getSharedPreferences(UI_PREF, MODE_PRIVATE).edit().putBoolean("advanced", on).apply();
    }

    /** 一条设置行：左标题（可带小字说明），右侧 Switch / 当前值 + › / 纯文字。 */
    private static final class SetRow {
        LinearLayout root;
        TextView title;
        TextView sub;
        TextView value;
        ToggleView sw;
    }

    /** 分组小标题 + 一张卡片容器；行都往这张卡里塞，行间自动加细分割线。 */
    private LinearLayout settingsGroup(LinearLayout body, String title) {
        TextView h = new TextView(this);
        h.setText(title);
        // 目标稿分组小标题：14sp、#7C8896、正常字重（不是加粗的小 tag）
        h.setTextSize(13.5f);
        h.setTextColor(Ui.col(this, R.color.ink_group));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = dp(22);
        hlp.leftMargin = dp(6);
        hlp.bottomMargin = dp(8);
        body.addView(h, hlp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.auroraCard(this, 24f));   // 玻璃分组卡：#CCFFFFFF + 24dp 圆角 + 1dp 白色高光边
        body.addView(card, new LinearLayout.LayoutParams(-1, -2));
        card.setTag(h);            // 净化时要把标题一起收：靠这个 tag 找回来
        return card;
    }

    private View settingsDivider() {
        View v = new View(this);
        // 目标稿：行间 1dp #33B4C6D7，通栏（不再左右缩进）
        v.setBackgroundColor(0x33B4C6D7);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        v.setLayoutParams(lp);
        return v;
    }

    /** 造一行。wantSwitch = 右侧开关；valueLabel 非 null 时右侧显示当前值；两者都不给就是纯文字状态行。 */
    private SetRow settingsRow(LinearLayout card, String title, String sub,
                               boolean wantSwitch, String valueLabel) {
        if (card.getChildCount() > 0) card.addView(settingsDivider());
        SetRow r = new SetRow();
        r.root = new LinearLayout(this);
        r.root.setOrientation(LinearLayout.HORIZONTAL);
        r.root.setGravity(Gravity.CENTER_VERTICAL);
        r.root.setPadding(dp(16), dp(14), dp(12), dp(14));   // 目标稿行高 58-66dp

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));

        r.title = new TextView(this);
        r.title.setText(title);
        r.title.setTextSize(16.5f);
        r.title.setTextColor(Ui.col(this, R.color.ink_card));
        r.title.getPaint().setFakeBoldText(true);
        col.addView(r.title);

        if (sub != null && !sub.isEmpty()) {
            r.sub = new TextView(this);
            r.sub.setText(sub);
            r.sub.setTextSize(12f);
            r.sub.setTextColor(Ui.col(this, R.color.ink_note));
            r.sub.setPadding(0, dp(4), 0, 0);
            r.sub.setLineSpacing(dp(3), 1f);
            col.addView(r.sub);
        }
        r.root.addView(col);

        if (wantSwitch) {
            // 2.30.59：自绘开关（46×26dp 固定尺寸，不受字体缩放影响），开=accent、关=#D8DEE9
            r.sw = new ToggleView(this);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(46), dp(26));
            slp.leftMargin = dp(8);
            r.root.addView(r.sw, slp);
        } else if (valueLabel != null) {
            r.value = new TextView(this);
            r.value.setText(valueLabel);
            r.value.setTextSize(14.5f);
            r.value.setTextColor(Ui.col(this, R.color.ink_value));
            r.value.setMaxLines(1);
            r.value.setEllipsize(android.text.TextUtils.TruncateAt.END);
            r.value.setPadding(dp(10), 0, 0, dp(1));
            r.root.addView(r.value, new LinearLayout.LayoutParams(-2, -2));
        }
        card.addView(r.root, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    private void settingsChevron(SetRow r) {
        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextSize(17f);
        arrow.setTextColor(Ui.col(this, R.color.ink_value));
        arrow.setPadding(dp(8), 0, dp(2), dp(1));
        r.root.addView(arrow);
    }

    /** 开关行：点整行切换，Switch 只做展示（避免点和滑互相抢）。 */
    private void settingsToggle(LinearLayout card, final String title, String sub, boolean on,
                                final android.widget.CompoundButton.OnCheckedChangeListener cb,
                                final boolean toastIt) {
        final SetRow r = settingsRow(card, title, sub, true, null);
        r.sw.setChecked(on);
        r.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                final boolean next = !r.sw.isChecked();
                // 开关自带 260ms 位移+配色过渡，这里不再叠 popIn（两层缩放会晕）
                r.sw.setChecked(next);
                if (cb != null) cb.onCheckedChanged(r.sw.host(), next);
                if (toastIt) toast(title + "已" + (next ? "开启" : "关闭"));
            }
        });
        Anim.press(r.root, 0.99f);
    }

    /** 跳转行（带 ›）：value 传当前值，没有就传 null。 */
    private SetRow settingsLink(LinearLayout card, String title, String sub, String value,
                                final Runnable click) {
        final SetRow r = settingsRow(card, title, sub, false, value);
        settingsChevron(r);
        if (click != null) {
            r.root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    click.run();
                }
            });
            Anim.press(r.root, 0.99f);
        }
        return r;
    }

    /** 2.27.0：登录下线后，「账号 / 改密码 / 退出登录」三块整组删掉，设置页直接从「资源平台」开始。 */
    /** 只读状态行：没有箭头、不能点。 */
    private SetRow settingsStatus(LinearLayout card, String title, String sub, String value) {
        return settingsRow(card, title, sub, false, value);
    }

    /**
     * AI 让它「干活」的落点（2.30.32）。
     *
     * <p>交给 AI 面板调：面板只管说「用户要哪个页面」，具体怎么打开还是这里说了算。
     * 不认识的 page 一律当作没这回事，返回 false。
     */
    boolean aiGo(String page) {
        if (page == null) return false;
        String p = page.trim().toLowerCase();
        if ("settings".equals(p)) {
            showSettings();
            return true;
        }
        if ("download".equals(p)) {
            startActivity(new android.content.Intent(this, DownloadsActivity.class));
            return true;
        }
        if ("store".equals(p)) {
            openPanel(HomePanel.TAB_STORE);
            return true;
        }
        if ("follow".equals(p)) {
            openPanel(HomePanel.TAB_FOLLOW);
            return true;
        }
        if ("msg".equals(p)) {
            openPanel(HomePanel.TAB_MSG);
            return true;
        }
        if ("gh".equals(p)) {
            openPanel(HomePanel.TAB_GH);
            return true;
        }
        return false;
    }

    /** 2.30.86：设置当成一个页面切过去 —— 底栏「设置」高亮、首页退场，不再是「点一下弹一层窗」。 */
    private void paintSettingsTab(boolean on) {
        View item = findViewById(R.id.navSettings);
        ImageView ic = (ImageView) findViewById(R.id.navSettingsIcon);
        TextView tx = (TextView) findViewById(R.id.navSettingsText);
        int idle = Ui.col(this, R.color.nav_inactive_text);
        if (item != null) item.setBackground(on ? Ui.navActive(this, ACCENT()) : null);
        if (ic != null) ic.setColorFilter(on ? ACCENT() : idle);
        if (tx != null) tx.setTextColor(on ? ACCENT() : idle);
        if (on) {
            // 其余四项全部熄灭，视觉上「当前就是设置页」
            for (int i = 0; i < 4; i++) {
                if (navItems[i] == null) continue;
                navItems[i].setBackground(null);
                navIcons[i].setColorFilter(idle);
                navTexts[i].setTextColor(idle);
            }
            navSel = -1;   // 关掉设置后 setNavTab 才会重新高亮商店
        }
    }

    /** 设置页当前是 Activity 内的整页 View（不再是 Dialog）—— 这样下方悬浮切换栏照样可点。 */
    private View settingsPage;

    private boolean settingsOpen() {
        return settingsPage != null && settingsPage.getVisibility() == View.VISIBLE;
    }

    private void closeSettingsIfOpen() {
        if (settingsOpen()) closeSettings();
    }

    private void closeSettings() {
        final View page = settingsPage;
        if (page == null) return;
        settingsPage = null;
        paintSettingsTab(false);
        navSel = -1;
        page.animate().cancel();
        page.animate().translationY(page.getHeight() > 0 ? page.getHeight() : dp(760))
                .setDuration(Motion.D_EXIT)
                .setInterpolator(Motion.EASE_STANDARD)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (page.getParent() instanceof ViewGroup) ((ViewGroup) page.getParent()).removeView(page);
                    }
                }).start();
        if (stickyHead != null && !(panel != null && panel.isOpen())) stickyHead.setVisibility(View.VISIBLE);
        if (content != null) {
            content.animate().cancel();
            content.setAlpha(1f);
            content.setScaleX(1f);
            content.setScaleY(1f);
            content.setVisibility(View.VISIBLE);
        }
    }

    /**
     * 设置整页（2.30.108）。
     *
     * 以前是铺满的 Dialog：窗口外的触摸被 Dialog 吞掉，下方那条切换胶囊看得见点不动；
     * 而且内容被窗口边缘裁住，最后一项半截。
     * 现在挂到 root 里当普通一页，从底下上来，navBar 压到最上层，底下照样能换页；
     * 内容铺满全屏，底部留出胶囊高度，最后一项能完整滚出来。
     */
    private void showSettings() {
        if (settingsOpen()) return;
        final android.widget.FrameLayout rootView = (android.widget.FrameLayout) findViewById(R.id.root);
        if (rootView == null) return;
        if (panel != null && panel.isOpen()) panel.close();

        final android.widget.ScrollView sv =
                (android.widget.ScrollView) getLayoutInflater().inflate(R.layout.dialog_settings, rootView, false);
        sv.setClipToPadding(false);
        sv.setVerticalScrollBarEnabled(false);

        LinearLayout card = (LinearLayout) sv.findViewById(R.id.card);
        // 「设置」大标题 + 副标题从卡片里搬出来，做成自己的固定带（跟首页吸顶带一个道理），
        // 内容从带子下面穿过去，上滑时标题不跟着走。
        View titleV = card.getChildAt(0);
        View subV = card.getChildAt(1);
        card.removeViews(0, 2);
        card.setBackground(null);
        card.setPadding(dp(20), dp(4), dp(20), dp(130) + navigationBarHeight());
        final TextView sub = (TextView) subV;
        sub.setText("开关都即时生效，清不掉的都收在子页里");

        final android.widget.FrameLayout host = new android.widget.FrameLayout(this);
        host.setBackground(Ui.pageBg(this));
        // 首页吸顶带 elevation 是 3，设置页必须压过它，否则那条 hero 会浮在设置页上面（store→设置 会看到残留的时钟）
        host.setElevation(dp(4));
        host.addView(sv, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout band = new LinearLayout(this);
        band.setOrientation(LinearLayout.VERTICAL);
        band.setPadding(dp(20), statusBarHeight() + dp(14), dp(20), dp(8));
        band.setBackground(Ui.pageBg(this));
        band.setElevation(dp(3));
        if (titleV != null) band.addView(titleV);
        if (subV != null) band.addView(subV);
        host.addView(band, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        band.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int orr, int ob) {
                int h = v.getHeight();
                if (h > 0 && sv.getPaddingTop() != h) {
                    sv.setPadding(sv.getPaddingLeft(), h, sv.getPaddingRight(), sv.getPaddingBottom());
                }
            }
        });

        settingsPage = host;
        // 2.30.110：光靠 elevation 压不住 —— 吸顶带自己 3、卡片是半透明玻璃，
        // 叠上去就会看到商店的天气/搜索/历史/仓库卡浮在设置行上。直接把首页那两层收掉，
        // 用 INVISIBLE 而不是 GONE，免得 content 尺寸变化触发一次重新对齐。
        if (content != null) {
            content.animate().cancel();
            content.setAlpha(1f);
            content.setScaleX(1f);
            content.setScaleY(1f);
            content.setVisibility(View.INVISIBLE);
        }
        if (stickyHead != null) stickyHead.setVisibility(View.GONE);
        rootView.addView(host, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        if (navBar != null) rootView.bringChildToFront(navBar);

        LinearLayout body = (LinearLayout) sv.findViewById(R.id.settingsBody);
        buildSettings(body, new Runnable() {
            @Override
            public void run() {
                closeSettingsIfOpen();
            }
        });
        paintSettingsTab(true);
        // 从底下上来：整页位移进场，不用 alpha（pageBg 是三层叠加，淡入中间帧会偏暗）
        band.post(new Runnable() {
            @Override
            public void run() {
                int h = band.getHeight();
                if (h > 0) sv.setPadding(sv.getPaddingLeft(), h, sv.getPaddingRight(), sv.getPaddingBottom());
            }
        });
        host.setTranslationY(rootView.getHeight() > 0 ? rootView.getHeight() : dp(760));
        host.animate().translationY(0f)
                .setDuration(Motion.D_TAB)
                .setInterpolator(Motion.EASE_STANDARD)
                .start();
    }

    /**
     * 组装 6 组。d 用来关弹窗（跳子页前先关），body 是唯一的插入点。
     * 高级模式开关就在「日志与诊断」组里，切换后原地重建（不关弹窗）。
     */
    private void buildSettings(final LinearLayout body, final Runnable close) {
        body.removeAllViews();

        // ---------------------------------------------------------- 1 外观与交互
        // 2.30.26：净化模式开关放在最上面 —— 净化开着的时候它自己必须还在，不然关不回去
        LinearLayout g0 = settingsGroup(body, "界面净化");
        settingsToggle(g0, "净化模式",
                "隐藏：消息 / GitHub / 资源平台令牌 / 关于更新与反馈 / 日志诊断；只改界面，功能一个没删，关掉全回来",
                Prefs.purify(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setPurify(MainActivity.this, on);
                        applyPurify();
                        // 设置弹窗本身也按新状态重建（令牌 / 关于更新那几组要跟着走）
                        body.post(new Runnable() {
                            @Override
                            public void run() {
                                buildSettings(body, close);
                            }
                        });
                    }
                }, true);


        LinearLayout g1 = settingsGroup(body, "外观与交互");
        // 2.30.71：极光玻璃下线，风格选项随之删除，只剩液态玻璃一套底
        settingsValueRow(g1, "主题配色", null, Theme.name(this), "⇅", new Runnable() {
            @Override
            public void run() {
                close.run();
                showThemePicker();
            }
        });
        // 颜色模式：跟随系统 / 浅色 / 深色（老字段 dark，不新增 key）
        settingsValueRow(g1, "颜色模式", null, darkModeName(), "⇅", new Runnable() {
            @Override
            public void run() {
                pick("颜色模式（跟随系统的深色开关）",
                        new String[]{"浅色", "深色"}, darkModeName(), new Pick() {
                    @Override
                    public void on(String value) {
                        boolean dark = "深色".equals(value);
                        Prefs.setDark(MainActivity.this, dark);
                        Ui.bars(MainActivity.this, dark);
                        close.run();
                        recreate();
                    }
                });
            }
        });
        settingsToggle(g1, "界面动效", "关掉后入场、按压、骨架动画全部跳过，更省电更跟手",
                Prefs.animOn(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setAnimOn(MainActivity.this, on);
                        Anim.ON = on;
                        if (panel != null && panel.isOpen()) panel.rebuild();
                    }
                }, true);
        settingsToggle(g1, "下载完成震动", "下完短震一下，放在口袋里也知道好了",
                Prefs.vibrateDone(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setVibrateDone(MainActivity.this, on);
                    }
                }, true);
        // 2.30.7：「首页列表（新版·实验）」开关整条撤掉。
        // 整页 RecyclerView 首页方案在原理上不成立（单实例 View 当可复用 item，
        // ConcatAdapter wrapper 记账会崩），留着开关只会让人点进去再炸一次。
        // Prefs.homeRv 的读写方法仍保留（旧备份恢复不会报错），但首页不再读它。

        // ---------------------------------------------------------- 2 下载与安装
        LinearLayout g2 = settingsGroup(body, "下载与安装");
        // 加速器：点整行开关；长按 = 重测所有线路（行为不变）
        final SetRow accelRow = settingsRow(g2, "内置 GitHub 加速器",
                "当前最快：" + Mirrors.bestName() + "（长按重测全部线路）", true, null);
        accelRow.sw.setChecked(Prefs.accel(this));
        accelRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean on = !Prefs.accel(MainActivity.this);
                Prefs.setAccel(MainActivity.this, on);
                if (engine != null) engine.setGhProxy(on);
                toast(on ? "已开启：GitHub 文件走内置加速，挂掉自动换线路或直连"
                        : "已关闭：GitHub 文件直接连官方（国内可能很慢）");
            }
        });
        accelRow.root.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                Mirrors.resetCache(MainActivity.this);
                accelRow.sub.setText("正在重测 " + Mirrors.mirrorCount() + " 条线路…");
                Toast.makeText(MainActivity.this, "正在后台实测各线路速度，约 3 秒",
                        Toast.LENGTH_SHORT).show();
                Mirrors.remeasure(MainActivity.this, new Runnable() {
                    @Override
                    public void run() {
                        accelRow.sub.setText("当前最快：" + Mirrors.bestName() + "（长按重测全部线路）");
                        Tip.show(MainActivity.this, "已选最快的三条：\n" + Mirrors.topNames(), true);
                    }
                });
                return true;
            }
        });
        Anim.press(accelRow.root, 0.99f);

        settingsToggle(g2, "仅 Wi-Fi 下载", "热点/移动网络下自动挂起，连上 Wi-Fi 点继续",
                Prefs.wifiOnly(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setWifiOnly(MainActivity.this, on);
                    }
                }, true);
        settingsToggle(g2, "下载完自动安装", "只在前台自动拉起安装器；后台留给通知",
                Prefs.autoInstall(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setAutoInstall(MainActivity.this, on);
                    }
                }, true);
        // 2.30.51：全局自动翻译。开了之后列表/卡片的英文简介自己转中文，关掉全是原文。
        settingsToggle(g2, "全局自动翻译", "英文简介 / 更新说明自动转中文（微软 → 必应 → 有道链，翻过即缓存）",
                Prefs.autoTr(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setAutoTr(MainActivity.this, on);
                        if (on) {
                            // 打开就立刻把当前屏重画一遍，别等下次刷新
                            try {
                                if (!shownRepos.isEmpty()) {
                                    showRepos(true);
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                    }
                }, true);

        final SetRow threadRow = settingsLink(g2, "下载线程", null,
                Prefs.threads(this) + " 线程", null);
        threadRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 4-8 是甜点区；12/16 只在高级模式里出现（大文件才划算，代理站容易被限）
                String[] opts = advancedOn()
                        ? new String[]{"1 线程（最稳）", "2 线程", "4 线程", "6 线程",
                        "8 线程", "12 线程", "16 线程（推荐）", "24 线程", "32 线程（最快，高级）"}
                        : new String[]{"1 线程（最稳）", "2 线程", "4 线程（推荐）", "6 线程",
                        "8 线程"};
                pick("下载线程（4-8 最划算）", opts,
                        Prefs.threads(MainActivity.this) + " 线程", new Pick() {
                            @Override
                            public void on(String value) {
                                int n = 4;
                                try {
                                    n = Integer.parseInt(value.replaceAll("[^0-9]", ""));
                                } catch (Exception ignored) {
                                }
                                Prefs.setThreads(MainActivity.this, n);
                                if (engine != null) engine.setThreads(n);
                                threadRow.value.setText(n + " 线程");
                                toast("下载线程已设为 " + n + "（下一个任务生效）");
                            }
                        });
            }
        });
        Anim.press(threadRow.root, 0.99f);

        // 同时下载任务数：默认 1（串行最稳），最多 2 条
        final SetRow parRow = settingsLink(g2, "最多同时下载任务数",
                "同时开 2 条会更吃内存与带宽，一般留在 1",
                Prefs.dlMax(this) + " 条", null);
        parRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick("最多同时下载任务数", new String[]{"1 条（推荐）", "2 条"},
                        Prefs.dlMax(MainActivity.this) + " 条", new Pick() {
                            @Override
                            public void on(String value) {
                                int n = "2 条".equals(value) ? 2 : 1;
                                Prefs.setDlMax(MainActivity.this, n);
                                if (engine != null) engine.setMaxRunning(n);
                                parRow.value.setText(n + " 条");
                                toast("最多同时下载 " + n + " 条（下一个任务生效）");
                            }
                        });
            }
        });
        Anim.press(parRow.root, 0.99f);

        // 任务列表 / 继续全部 / 清空已完成：都挪进子页，主设置页不放危险按钮
        settingsLink(g2, "下载任务 · 进度与历史", "继续全部 / 清空已完成都在子页里", null,
                new Runnable() {
                    @Override
                    public void run() {
                        close.run();
                        showDownloadsPage();
                    }
                });

        // ---------------------------------------------------------- 3 关注与更新
        LinearLayout g3 = settingsGroup(body, "关注与更新");
        settingsToggle(g3, "自动检查关注资源更新", "检查关注仓库有没有新 Release",
                Prefs.autoCheck(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setAutoCheck(MainActivity.this, on);
                        if (panel != null && panel.isOpen()) panel.rebuild();
                    }
                }, true);
        settingsToggle(g3, "关注资源新版本通知", "关注仓库出新版时发一条通知",
                Prefs.notifyFollow(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setNotifyFollow(MainActivity.this, on);
                    }
                }, true);
        settingsToggle(g3, "可更新排最前", "关注页把有新版的那几个放最上面",
                Prefs.followFirstUpdate(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setFollowFirstUpdate(MainActivity.this, on);
                        if (panel != null && panel.isOpen()) panel.rebuild();
                    }
                }, true);
        settingsToggle(g3, "隐藏已装关注的", "本机已经装了同版本的仓库不再占列表",
                Prefs.followHideInstalled(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setFollowHideInstalled(MainActivity.this, on);
                        if (panel != null && panel.isOpen()) panel.rebuild();
                    }
                }, true);

        // ---------------------------------------------------------- 4 存储与缓存
        LinearLayout g4 = settingsGroup(body, "存储与缓存");
        // 一行摘要（内存 + 图片 + 日志 + 临时文件），点进去看细账并清理
        final SetRow memRow = settingsRow(g4, "内存与存储详情", "统计中…", false, null);
        settingsChevron(memRow);
        memRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                showMemPage();
            }
        });
        Anim.press(memRow.root, 0.99f);
        refreshMemSummary(memRow);
        final SetRow cacheRow = settingsRow(g4, "图标 / 头像缓存", "点一下清空（下次进页面会按需重解码）", false,
                Fmt.size(ImageLoader.totalUsed()));
        settingsChevron(cacheRow);
        cacheRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ImageLoader.clearCache();
                cacheRow.value.setText(Fmt.size(ImageLoader.totalUsed()));
                toast("图片缓存已清理");
            }
        });
        Anim.press(cacheRow.root, 0.99f);
        // 2.28.0：缓存自动治理：只清能重建的头像/网页缓存，
        // 超过 24MB 就按最后使用时间清到 70%，绝不碰下载好的 APK 与关注数据。
        final SetRow autoRow = settingsRow(g4, "自动清理缓存",
                "当前缓存 " + Fmt.size(CacheCleaner.used(this)) + " · 上限 24MB，超了自动按最久没用清",
                true, null);
        autoRow.sw.setChecked(Prefs.autoCache(this));
        autoRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean on = !Prefs.autoCache(MainActivity.this);
                Prefs.setAutoCache(MainActivity.this, on);
                toast(on ? "已开启：缓存超 24MB 时后台自动清到 70%" : "已关闭：缓存只在你手动点「图标 / 头像缓存」时清");
            }
        });
        autoRow.root.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                long freed = CacheCleaner.trimNow(MainActivity.this);
                autoRow.sub.setText("当前缓存 " + Fmt.size(CacheCleaner.used(MainActivity.this))
                        + " · 上限 24MB，超了自动按最久没用清");
                toast(freed > 0 ? "已清出 " + Fmt.size(freed) : "没超上限，不用清");
                return true;
            }
        });
        Anim.press(autoRow.root, 0.99f);
        settingsLink(g4, "保存目录", null, "Download", new Runnable() {
            @Override
            public void run() {
                close.run();
                showStoragePage();
            }
        });
        // 一键清空下载目录：把下载的 APK/源码 zip、半截文件、解包出来的源码一起删掉
        settingsLink(g4, "清空下载目录", "已下载的 APK / 源码 zip 与解包产物一起清", "一键清理",
                new Runnable() {
                    @Override
                    public void run() {
                        close.run();
                        confirmWipeDownload();
                    }
                });

        // ---------------------------------------------------------- 5 日志与诊断
        LinearLayout g5 = settingsGroup(body, "日志与诊断");
        settingsLink(g5, "系统日志", null, null, new Runnable() {
            @Override
            public void run() {
                close.run();
                startActivity(new Intent(MainActivity.this, LogActivity.class));
            }
        });
        // 高级模式 / 排障：整块收进子页，主页面只留一个入口（顺带保留「版本号连点 5 次」）
        settingsLink(g5, "高级模式 · 排障入口", null,
                advancedOn() ? "已开启" : "关闭", new Runnable() {
                    @Override
                    public void run() {
                        showAdvancedPage();
                    }
                });

        // ---------------------------------------------------------- 6 关于与更新
        LinearLayout g6 = settingsGroup(body, "关于与更新");
        final boolean pure = Prefs.purify(this);

        // 版本号连点 5 次 = 高级模式（2 秒内算连点），和上面那个入口等价
        if (pure) {
            // 净化：只留「关于软件」一行（版本、介绍、许可还能看）
            settingsLink(g6, "关于软件", "介绍 · 本版更新 · 开源许可 · 签名与通道", null, new Runnable() {
                @Override
                public void run() {
                    close.run();
                    startActivity(new Intent(MainActivity.this, AboutActivity.class));
                }
            });
            return;
        }
        final int[] taps = {0};
        final long[] lastTap = {0};
        final SetRow verRow = settingsLink(g6, "应用更新", null,
                "v" + AppConfig.VERSION_NAME, null);
        verRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                long now = System.currentTimeMillis();
                if (now - lastTap[0] < 2000) taps[0]++;
                else taps[0] = 1;
                lastTap[0] = now;
                if (taps[0] >= 5) {
                    taps[0] = 0;
                    setAdvancedOn(!advancedOn());
                    final boolean on = advancedOn();
                    body.post(new Runnable() {
                        @Override
                        public void run() {
                            buildSettings(body, close);
                        }
                    });
                    toast(on ? "高级模式已开启" : "高级模式已关闭");
                    return;
                }
                Tip.show(MainActivity.this, "正在检查更新…");
                SelfUpdate.manual(MainActivity.this, null);
            }
        });
        Anim.press(verRow.root, 0.99f);

        // 关于软件：介绍 / 本版更新 / 开源许可都在关于页里，设置页只留一个入口，不再堆 3 行
        settingsLink(g6, "关于软件", "介绍 · 本版更新 · 开源许可 · 签名与通道", null, new Runnable() {
            @Override
            public void run() {
                close.run();
                startActivity(new Intent(MainActivity.this, AboutActivity.class));
            }
        });
    }

    /** 设置页「内存与存储」摘要：文件统计放后台线程，算完回主线程填一行字。 */
    private void refreshMemSummary(final SetRow row) {
        new Thread(new Runnable() {
            @Override
            public void run() {
                final MemDiag.Snap s = MemDiag.snap(MainActivity.this, engine);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || row.sub == null) return;
                        row.sub.setText(MemDiag.brief(s));
                    }
                });
            }
        }, "mem-summary").start();
    }

    // ---------------------------------------------------------------- 内存与存储详情

    private void showMemPage() {
        final Dialog page = pageDialog("内存与存储详情");
        LinearLayout card = page.findViewById(R.id.card);
        final LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        card.addView(holder);
        buildMemPage(holder, page);
        page.show();
    }

    /**
     * 细账 + 清理入口。数值在后台线程算（要遍历文件），算完回主线程填进已有的行里，
     * 不重建整页 —— 避免「点一下按钮页面闪一下」。
     */
    private void buildMemPage(final LinearLayout holder, final Dialog page) {
        holder.removeAllViews();

        LinearLayout g1 = settingsGroup(holder, "进程内存");
        final SetRow pssRow = settingsStatus(g1, "本进程占用（PSS）", "Java + Native + Graphics 合计", "统计中…");
        final SetRow sysRow = settingsStatus(g1, "系统可用 / 总内存", "可用低于 15% 时系统会开始杀后台", "统计中…");
        final SetRow javaRow = settingsStatus(g1, "Java 堆", "对象都在这里，图片缓存是大头", "统计中…");
        final SetRow natRow = settingsStatus(g1, "Native 堆", "Bitmap、压缩流、字体", "统计中…");
        final SetRow gfxRow = settingsStatus(g1, "Graphics", "显存/绘制缓冲（系统估算）", "统计中…");
        final SetRow thRow = settingsStatus(g1, "线程数", "下载/日志/图片池都算在内", "统计中…");

        LinearLayout g2 = settingsGroup(holder, "缓存与文件");
        final SetRow imgRow = settingsStatus(g2, "图片 / 头像缓存", null, "统计中…");
        final SetRow logRow = settingsStatus(g2, "日志", null, "统计中…");
        final SetRow tempRow = settingsStatus(g2, "未完成下载的临时文件", "断点数据，删了要重下", "统计中…");
        final SetRow doneRow = settingsStatus(g2, "已完成记录", "只统计，清理时不动本地文件", "统计中…");
        final SetRow spRow = settingsStatus(g2, "SharedPreferences", "设置项（不会清理）", "统计中…");
        final SetRow apiRow = settingsStatus(g2, "接口 JSON 缓存", "GitHub 响应，内存压力时自动缩", "统计中…");
        final SetRow cacheRow = settingsStatus(g2, "应用缓存目录", "cache/（系统可随时回收）", "统计中…");

        // ---------------- 存储分账：安装包几兆，数据却占 1GB 时，答案一定在这几行里
        LinearLayout g2s = settingsGroup(holder, "存储占用（按目录）");
        final SetRow apkRow = settingsStatus(g2s, "安装包本体", "系统「应用大小」里的那一项", "统计中…");
        final SetRow dataRow = settingsStatus(g2s, "应用数据合计", "系统「用户数据」就是这几项之和", "统计中…");
        final SetRow dlRow = settingsStatus(g2s, "下载目录（已完成）", "你下过的 APK / 源码 zip，不会被自动删", "统计中…");
        final SetRow partRow = settingsStatus(g2s, "没下完的半截文件", ".part 断点数据", "统计中…");
        final SetRow srcRow = settingsStatus(g2s, "源码解包目录", "每次「源码解包」都会生成一份", "统计中…");
        final SetRow wvRow = settingsStatus(g2s, "内置浏览器缓存", "登录页 / 网页版页面留下的 CSS、JS、图片", "统计中…");
        final SetRow filesRow = settingsStatus(g2s, "内部数据（files）", "日志、tasks.json、内部下载", "统计中…");
        final SetRow extRow = settingsStatus(g2s, "外部数据（外部 files）", "Download + 迅流输出", "统计中…");
        final SetRow dbRow = settingsStatus(g2s, "数据库", "databases/", "统计中…");

        // ---------------- 清理动作（危险项二次确认）
        LinearLayout g3 = settingsGroup(holder, "清理");
        LinearLayout r1 = new LinearLayout(this);
        r1.setOrientation(LinearLayout.HORIZONTAL);
        r1.setPadding(dp(12), dp(12), dp(12), dp(6));
        memAction(r1, "清图片缓存", false, new Runnable() {
            @Override
            public void run() {
                final long freed = MemDiag.clearImage();
                toast(freed > 0 ? "已清图片缓存，释放 " + Fmt.size(freed) : "图片缓存本来就是空的");
                rebuildMem(holder, page);
            }
        });
        memAction(r1, "清理日志", false, new Runnable() {
            @Override
            public void run() {
                confirm("清理日志", "清空内存缓冲，日志文件只保留最近 7 天（最新文件留 500 行）。",
                        "清理", new Runnable() {
                            @Override
                            public void run() {
                                final long freed = MemDiag.clearLogs(7, 500);
                                toast("日志已裁剪，释放 " + Fmt.size(freed));
                                rebuildMem(holder, page);
                            }
                        });
            }
        });
        g3.addView(r1, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout r2 = new LinearLayout(this);
        r2.setOrientation(LinearLayout.HORIZONTAL);
        r2.setPadding(dp(12), 0, dp(12), dp(6));
        memAction(r2, "清理断点文件", false, new Runnable() {
            @Override
            public void run() {
                confirm("清理未完成的临时文件",
                        "只删「没下完」的任务文件（断点数据），已完成的 APK 一律保留。删掉的任务下次要从头下。",
                        "清理", new Runnable() {
                            @Override
                            public void run() {
                                final long freed = MemDiag.releaseTemp(engine);
                                toast(freed > 0 ? "已释放 " + Fmt.size(freed) : "没有可清理的临时文件");
                                rebuildMem(holder, page);
                            }
                        });
            }
        });
        memAction(r2, "清空已完成记录", false, new Runnable() {
            @Override
            public void run() {
                confirm("清空已完成记录", "只清任务列表里的已完成条目，本地已下载的文件不动。", "清空",
                        new Runnable() {
                            @Override
                            public void run() {
                                int n = MemDiag.clearDone(engine);
                                toast("已清空 " + n + " 条已完成记录（文件保留）");
                                rebuildMem(holder, page);
                            }
                        });
            }
        });
        g3.addView(r2, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout r3 = new LinearLayout(this);
        r3.setOrientation(LinearLayout.HORIZONTAL);
        r3.setPadding(dp(12), 0, dp(12), dp(6));
        memAction(r3, "清浏览器缓存", false, new Runnable() {
            @Override
            public void run() {
                confirm("清理内置浏览器缓存",
                        "只删网页缓存（Cache / GPUCache / Service Worker），登录态和设置都保留。网页下次打开会重新加载。",
                        "清理", new Runnable() {
                            @Override
                            public void run() {
                                final Context ctx = MainActivity.this;
                                new Thread(new Runnable() {
                                    @Override
                                    public void run() {
                                        final long freed = MemDiag.clearWebView(ctx);
                                        runOnUiThread(new Runnable() {
                                            @Override
                                            public void run() {
                                                toast(freed > 0 ? "已清浏览器缓存，释放 " + Fmt.size(freed) : "浏览器缓存本来就是空的");
                                                rebuildMem(holder, page);
                                            }
                                        });
                                    }
                                }, "mem-wv").start();
                            }
                        });
            }
        });
        memAction(r3, "清理解包源码", false, new Runnable() {
            @Override
            public void run() {
                confirm("清理源码解包目录",
                        "删掉「迅流输出/反编译源码」下已解包出来的源码目录（每次几十兆）。下载目录里的原始 zip 不动。",
                        "清理", new Runnable() {
                            @Override
                            public void run() {
                                final Context ctx = MainActivity.this;
                                new Thread(new Runnable() {
                                    @Override
                                    public void run() {
                                        final long freed = MemDiag.clearUnpack(ctx);
                                        runOnUiThread(new Runnable() {
                                            @Override
                                            public void run() {
                                                toast(freed > 0 ? "已清理解包源码，释放 " + Fmt.size(freed) : "没有解包出来的源码");
                                                rebuildMem(holder, page);
                                            }
                                        });
                                    }
                                }, "mem-src").start();
                            }
                        });
            }
        });
        g3.addView(r3, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout r4 = new LinearLayout(this);
        r4.setOrientation(LinearLayout.HORIZONTAL);
        r4.setPadding(dp(12), 0, dp(12), dp(6));
        memAction(r4, "清 cache 目录", false, new Runnable() {
            @Override
            public void run() {
                final Context ctx = MainActivity.this;
                new Thread(new Runnable() {
                    @Override
                    public void run() {
                        final long freed = MemDiag.clearCacheDir(ctx);
                        runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                toast(freed > 0 ? "已清 cache，释放 " + Fmt.size(freed) : "cache 目录本来就是空的");
                                rebuildMem(holder, page);
                            }
                        });
                    }
                }, "mem-cache").start();
            }
        });
        memAction(r4, "回收列表内存", true, new Runnable() {
            @Override
            public void run() {
                final long freed = MemDiag.reclaim();
                toast(freed > 0 ? "已回收 " + Fmt.size(freed) + "（含一次 GC）" : "已回收列表缓存并 GC");
                rebuildMem(holder, page);
            }
        });
        g3.addView(r4, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout r5 = new LinearLayout(this);
        r5.setOrientation(LinearLayout.HORIZONTAL);
        r5.setPadding(dp(12), 0, dp(12), dp(12));
        memAction(r5, "清空下载目录（含解包）", true, new Runnable() {
            @Override
            public void run() {
                confirm("清空下载目录",
                        "会删掉下载目录里的全部内容：已下载的 APK / 源码 zip、没下完的半截文件，以及解包出来的源码。\n"
                                + "任务列表一并清空，已安装到手机上的软件不受影响。",
                        "全部删除", new Runnable() {
                            @Override
                            public void run() {
                                new Thread(new Runnable() {
                                    @Override
                                    public void run() {
                                        final long freed = engine.wipeDownloadDir();
                                        runOnUiThread(new Runnable() {
                                            @Override
                                            public void run() {
                                                toast("下载目录已清空，释放 " + Fmt.size(freed));
                                                rebuildMem(holder, page);
                                            }
                                        });
                                    }
                                }, "wipe-dl").start();
                            }
                        });
            }
        });
        g3.addView(r5, new LinearLayout.LayoutParams(-1, -2));

        TextView tip = new TextView(this);
        tip.setText("自动清理：系统内存紧张（onTrimMemory / onLowMemory）时只清图片与接口缓存；"
                + "日志内存只留最近 400 条；图片按目标尺寸采样，上限 24MB / 200 张。");
        tip.setTextSize(11f);
        tip.setTextColor(Ui.textHint(this));
        tip.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = dp(14);
        tlp.leftMargin = dp(4);
        holder.addView(tip, tlp);

        new Thread(new Runnable() {
            @Override
            public void run() {
                final MemDiag.Snap s = MemDiag.snap(MainActivity.this, engine);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        pssRow.value.setText(MemDiag.mb(s.pssKb));
                        sysRow.value.setText(MemDiag.mb(s.availMem) + " / " + MemDiag.mb(s.totalMem));
                        javaRow.value.setText(Fmt.size(s.javaUsed) + " / " + Fmt.size(s.javaMax));
                        natRow.value.setText(Fmt.size(s.nativeHeap));
                        gfxRow.value.setText(s.graphics < 0 ? "系统未提供" : Fmt.size(s.graphics));
                        thRow.value.setText(s.threads + " 个");

                        imgRow.value.setText(Fmt.size(s.imgBytes + s.imgRounded)
                                + " · " + (s.imgCount + s.imgRoundedCount) + " 张");
                        logRow.value.setText(Fmt.size(s.logBytes) + " · " + s.logFiles + " 文件 / 内存 "
                                + s.logBuf + " 条");
                        tempRow.value.setText(Fmt.size(s.tempBytes) + " · " + s.tempCount + " 个任务");
                        doneRow.value.setText(s.doneCount + " 条 · 合计 " + Fmt.size(s.doneBytes));
                        spRow.value.setText(Fmt.size(s.spBytes) + " · " + s.spFiles + " 文件");
                        apiRow.value.setText(Fmt.size(s.apiBytes) + " · " + s.apiCount + " 条");
                        cacheRow.value.setText(Fmt.size(s.cacheDir));

                        apkRow.value.setText(Fmt.size(s.apkBytes));
                        dataRow.value.setText(s.storageReady ? Fmt.size(s.totalData) : "读不到");
                        dlRow.value.setText(Fmt.size(s.dlBytes) + " · " + s.dlCount + " 个文件");
                        partRow.value.setText(Fmt.size(s.partBytes) + " · " + s.partCount + " 个");
                        srcRow.value.setText(Fmt.size(s.srcBytes) + " · " + s.srcCount + " 份");
                        wvRow.value.setText(Fmt.size(s.webviewBytes));
                        filesRow.value.setText(Fmt.size(s.filesDir));
                        extRow.value.setText(Fmt.size(s.extBase));
                        dbRow.value.setText(Fmt.size(s.dbBytes));
                    }
                });
            }
        }, "mem-page").start();
    }

    /** 子页里的清理按钮：玻璃胶囊，primary=蓝色实心。 */
    private void memAction(LinearLayout row, String label, boolean primary, final Runnable click) {
        TextView b = new TextView(this);
        b.setText(label);
        b.setTextSize(12.5f);
        b.setGravity(Gravity.CENTER);
        b.getPaint().setFakeBoldText(true);
        b.setPadding(0, dp(10), 0, dp(10));
        if (primary) {
            b.setTextColor(0xFFFFFFFF);
            b.setBackground(Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        } else {
            b.setTextColor(Ui.col(this, R.color.ink_card));
            b.setBackground(Ui.chip(this, Ui.R_BTN));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
        lp.rightMargin = dp(8);
        row.addView(b, lp);
        Anim.press(b, 0.97f);
        b.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                click.run();
            }
        });
    }

    /** 清理完重算一次数值（同一页原地刷新）。 */
    private void rebuildMem(final LinearLayout holder, final Dialog page) {
        if (page.isShowing()) holder.post(new Runnable() {
            @Override
            public void run() {
                buildMemPage(holder, page);
            }
        });
    }

    /** 颜色模式的当前值（老字段 dark：true=深色，false=浅色；跟随系统按系统当前推断显示）。 */
    private String darkModeName() {
        boolean dark = Prefs.dark(this);
        return dark ? "深色" : "浅色";
    }

    /** 高级模式与排障子页：单线程 / 源码解包这些低频项都搬进来。 */
    private void showAdvancedPage() {
        final Dialog page = pageDialog("高级模式 · 排障");
        LinearLayout card = page.findViewById(R.id.card);
        final LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        card.addView(holder);
        buildAdvancedRows(holder, page);
        page.show();
    }

    private void buildAdvancedRows(final LinearLayout holder, final Dialog page) {
        holder.removeAllViews();
        LinearLayout g = settingsGroup(holder, "高级模式");
        settingsToggle(g, "开启高级模式", "关掉后这一页的排障项全部隐藏（也可连点版本号 5 次）",
                advancedOn(), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, final boolean on) {
                        setAdvancedOn(on);
                        holder.post(new Runnable() {
                            @Override
                            public void run() {
                                buildAdvancedRows(holder, page);
                            }
                        });
                    }
                }, false);

        if (!advancedOn()) return;

        LinearLayout g2 = settingsGroup(holder, "诊断与排障");

        settingsToggle(g2, "单线程下载（排障）", "只开一条连接下载，用来排查 403 是不是分段引起",
                Prefs.dlSingle(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setDlSingle(MainActivity.this, on);
                    }
                }, true);
    }

    /** 值 + 箭头（› 或 ⇅）：右侧显示当前值再跟一个符号，整行可点。 */
    private SetRow settingsValueRow(LinearLayout card, String title, String sub,
                                    String value, final String symbol, final Runnable click) {
        final SetRow r = settingsRow(card, title, sub, false, value);
        TextView arrow = new TextView(this);
        arrow.setText(symbol == null ? "›" : symbol);
        arrow.setTextSize(14f);
        arrow.setTextColor(Ui.col(this, R.color.ink_value));
        arrow.setPadding(dp(8), 0, dp(2), dp(1));
        r.root.addView(arrow);
        if (click != null) {
            r.root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    click.run();
                }
            });
            Anim.press(r.root, 0.99f);
        }
        return r;
    }

    private String lastCheckText() {
        long t = SelfUpdate.lastCheckMs(this);
        if (t <= 0) return "还没查过";
        long min = Math.max(0, (System.currentTimeMillis() - t) / 60000L);
        if (min < 1) return "刚刚";
        if (min < 60) return min + " 分钟前";
        long h = min / 60;
        if (h < 24) return h + " 小时前";
        return (h / 24) + " 天前";
    }

    /** 二次确认：危险操作（清空记录 / 继续全部）都走这里，避免误点。 */
    private void confirm(String title, String msg, String okText, final Runnable yes) {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(title)
                .setMessage(msg)
                .setNegativeButton("取消", null)
                .setPositiveButton(okText, new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int w) {
                        yes.run();
                    }
                })
                .show();
    }

    /** 子页：和主设置页同一套骨架（底部浮起玻璃卡 + 内部滚动），只是内容自己拼。 */
    private Dialog pageDialog(String title) {
        Dialog d = new Dialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setId(R.id.settingsScroll);
        sv.setFillViewport(true);
        LinearLayout card = new LinearLayout(this);
        card.setId(R.id.card);
        card.setOrientation(LinearLayout.VERTICAL);
        int p = dp(18);
        card.setPadding(p, dp(18), p, dp(20));
        TextView t = new TextView(this);
        t.setText(title);
        t.setTextSize(18f);
        t.setTextColor(Ui.textPrimary(this));
        t.getPaint().setFakeBoldText(true);
        card.addView(t);
        sv.addView(card);
        d.setContentView(sv);
        Sheet.style(d, this, R.id.card);
        return d;
    }

    /**
     * 下载任务子页：主设置页不再放「继续全部 / 清空已完成」这两个危险按钮，
     * 挪到这里，而且都要二次确认。
     */
    private void showDownloadsPage() {
        final Dialog d = pageDialog("下载任务 · 进度与历史");
        LinearLayout card = d.findViewById(R.id.card);

        int total = 0, running = 0, done = 0, failed = 0, paused = 0;
        try {
            for (Task t : engine.getTasks()) {
                total++;
                if (t.status == Task.DONE) done++;
                else if (t.status == Task.RUNNING) running++;
                else if (t.status == Task.ERROR) failed++;
                else paused++;
            }
        } catch (Throwable ignored) {
        }

        LinearLayout g1 = settingsGroup(card, "当前状态");
        settingsStatus(g1, "任务总数", null, total + " 个");
        settingsStatus(g1, "进行中", null, running + " 个");
        settingsStatus(g1, "已完成", null, done + " 个");
        settingsStatus(g1, "失败 / 暂停", null, failed + " / " + paused + " 个");

        LinearLayout g2 = settingsGroup(card, "打开");
        settingsLink(g2, "进入下载页", "每条任务的进度、换线、删除、安装",
                null, new Runnable() {
                    @Override
                    public void run() {
                        d.dismiss();
                        openDownloads();
                    }
                });

        LinearLayout g3 = settingsGroup(card, "操作（需要确认）");
        settingsLink(g3, "继续全部任务", "把暂停/失败的任务全部恢复；已完成的不动",
                null, new Runnable() {
                    @Override
                    public void run() {
                        confirm("继续全部任务", "会把所有暂停、失败的任务重新排进队列。\n已完成的不受影响。",
                                "全部继续", new Runnable() {
                                    @Override
                                    public void run() {
                                        engine.resumeAll();
                                        refresh();
                                        toast("已恢复全部任务");
                                    }
                                });
                    }
                });
        settingsLink(g3, "清空已完成记录", "只清列表记录，已经下好的文件不动",
                null, new Runnable() {
                    @Override
                    public void run() {
                        confirm("清空已完成记录", "只从下载列表里删掉「已完成」的记录。\n"
                                        + "文件仍在保存目录里，不会被删除。",
                                "清空记录", new Runnable() {
                                    @Override
                                    public void run() {
                                        engine.clearFinished();
                                        refresh();
                                        toast("已清空完成记录");
                                    }
                                });
                    }
                });
        Ui.showSafe(d);
    }

    /** 保存目录子页：三条路径各自可打开 / 复制，长路径不再铺在主设置页上。 */
    /** 一键清空下载目录：先算多大，再二次确认，确认后连任务带文件一起清。 */
    private void confirmWipeDownload() {
        final File dir = engine.downloadDir();
        new Thread(new Runnable() {
            @Override
            public void run() {
                final long size = MemDiag.dirSize(dir);
                final int files = OutDir.count(dir);
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        confirm("清空下载目录",
                                "会删掉 " + dir.getName() + " 里的全部内容（约 " + Fmt.size(size) + "、" + files
                                        + " 项）：已下载的 APK / 源码 zip、没下完的半截文件，以及解包出来的源码。\n"
                                        + "任务列表也会一并清空，已安装到手机上的软件不受影响。",
                                "全部删除", new Runnable() {
                                    @Override
                                    public void run() {
                                        new Thread(new Runnable() {
                                            @Override
                                            public void run() {
                                                final long freed = engine.wipeDownloadDir();
                                                runOnUiThread(new Runnable() {
                                                    @Override
                                                    public void run() {
                                                        toast("下载目录已清空，释放 " + Fmt.size(freed));
                                                        showStoragePage();
                                                    }
                                                });
                                            }
                                        }, "wipe-dl").start();
                                    }
                                });
                    }
                });
            }
        }, "wipe-size").start();
    }

    private void showStoragePage() {
        final Dialog d = pageDialog("存储与缓存");
        LinearLayout card = d.findViewById(R.id.card);

        LinearLayout g1 = settingsGroup(card, "保存目录");
        pathRow(g1, "APK / 安装包", engine.downloadDir(), "下载完成的任务落在这里");
        pathRow(g1, "日志", new File(getFilesDir(), "logs"), "JSON 行，按大小轮转");
        pathRow(g1, "编译产物", OutDir.root(this), "云端编译的 APK / 日志 / 报错");
        pathRow(g1, "报错说明", OutDir.sub(this, OutDir.ERR), "编译失败原因");

        LinearLayout g2 = settingsGroup(card, "缓存");
        final SetRow cache = settingsLink(g2, "图标 / 头像缓存",
                "只清内存里的图片，不动下载和关注",
                Fmt.size(ImageLoader.cacheUsed()), null);
        cache.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ImageLoader.clearCache();
                cache.value.setText(Fmt.size(ImageLoader.cacheUsed()));
                toast("图片缓存已清理");
            }
        });
        Ui.showSafe(d);
    }

    /** 一行目录：标题 + 完整路径（小字可换行）+ 右侧「打开 / 复制」。 */
    private void pathRow(LinearLayout card, String title, final File dir, String desc) {
        final String path = dir.getAbsolutePath();
        SetRow r = settingsRow(card, title, desc + "\n" + path, false, null);
        TextView open = smallAction("打开");
        TextView copy = smallAction("复制");
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = dp(6);
        r.root.addView(open, lp);
        r.root.addView(copy, new LinearLayout.LayoutParams(-2, -2));
        open.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String left = OutDir.openFolder(MainActivity.this, dir);
                if (left != null) {
                    copyToClipboard(left);
                    toast("没有可打开文件夹的应用，路径已复制");
                }
            }
        });
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyToClipboard(path);
                toast("路径已复制");
            }
        });
    }

    private TextView smallAction(String text) {
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(11.5f);
        t.setTextColor(Ui.textSoft(this));
        t.setPadding(dp(8), dp(6), dp(8), dp(6));
        t.setBackground(Ui.subtle(this, Ui.R_BTN));
        Anim.press(t, 0.96f);
        return t;
    }

    private void copyToClipboard(String s) {
        try {
            android.content.ClipboardManager cm =
                    (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("path", s));
        } catch (Throwable ignored) {
        }
    }

    /** 本版更新内容：可上下滑动查看历史版本改了什么、修了什么。 */
    private void showChangelog() {
        // 和讨论区、作者主页同款小窗：底部浮起圆角卡、内部滚动，不再弹系统白框
        // 2.19.6：只看本版，历史版本去 GitHub Releases 翻，避免一屏几万字
        MenuSheet.text(this, "更新内容 · 当前 v" + AppConfig.VERSION_NAME,
                Changelog.latest() + "────────────\n历史版本（改动细节）见 GitHub Releases：\n"
                        + "github.com/" + AppConfig.SELF_REPO + "/releases");
    }

    // ------------------------------------------------------------ 杂项

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    /**
     * 2.30.117：顶部高度改成从 WindowInsets 实测（含刘海/挖孔）。
     * 老实现读系统 dimen「status_bar_height」——横屏时它常常还是竖屏值，折叠屏展开、
     * 分屏、平板更是对不上，结果顶部要么多空一截要么顶到状态栏里。
     */
    private int statusBarHeight() {
        return Ui.insetTop(this);
    }

    /** 2.30.117：同上，底部改成实测 inset（三键 48dp / 手势条 24dp 都跟着系统走）。 */
    private int navigationBarHeight() {
        return Ui.insetBottom(this);
    }

    /**
     * 2.30.117：旋转 / 分屏 / 折叠屏展开。
     * manifest 里声明了 configChanges=orientation|screenSize|smallestScreenSize，系统**不会**重建页面，
     * 所以几何必须自己重算：insets 重新派发、吸顶带重设 padding、内容对齐重量一次。
     * 旧版本没这个方法 → 横屏后顶部留白还是竖屏的、底栏贴不到新底边、面板宽度停在旧屏宽。
     */
    @Override
    public void onConfigurationChanged(android.content.res.Configuration nc) {
        super.onConfigurationChanged(nc);
        try {
            // 面板/设置页是按旧屏尺寸算的高度，留着一定错位，直接收掉
            if (settingsOpen()) closeSettings();
            if (panel != null && (panel.isOpen() || panel.isShowing())) panel.close();
        } catch (Throwable ignored) {
        }
        final View rootV = findViewById(R.id.root);
        if (rootV == null) return;
        rootV.post(new Runnable() {
            @Override
            public void run() {
                try {
                    ViewCompat.requestApplyInsets(rootV);   // 让上面那个 insets 回调按新窗口重算内容 padding / 底栏 margin
                } catch (Throwable ignored) {
                }
                try {
                    if (stickyHead != null) {
                        stickyHead.setPadding(dp(padHNow()), statusBarHeight(), dp(padHNow()), 0);
                        stickyHead.setBackground(Ui.headBackdrop(MainActivity.this));
                    }
                } catch (Throwable ignored) {
                }
                try {
                    if (navBar != null) {
                        navBar.setBackground(Ui.navCapsule(MainActivity.this));
                        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) navBar.getLayoutParams();
                        lp.bottomMargin = navigationBarHeight() + dp(Ui.isLiquid(MainActivity.this) ? 8 : 14);
                        navBar.setLayoutParams(lp);
                    }
                } catch (Throwable ignored) {
                }
                try {
                    syncStoreLayers();
                } catch (Throwable ignored) {
                }
                try {
                    alignContentTop();
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 左右边距口径：跟 onCreate 里那套完全一致（窄屏 14 / 常规 20 / 平板折叠展开 28）。 */
    private int padHNow() {
        try {
            int swDp = getResources().getConfiguration().screenWidthDp;
            return swDp < 360 ? 14 : (swDp >= 600 ? 28 : 20);
        } catch (Throwable t) {
            return 20;
        }
    }

    // ---- AI 设置用的几个小工具（2.30.27）----------------------------------------
    private interface StringCb {
        void onText(String v);
    }

    /** 一行输入框的取值弹窗（和确认弹窗一个风格，只是多了输入）。 */
    private void askText(final String title, String initial, final StringCb cb) {
        final EditText et = new EditText(this);
        et.setText(initial == null ? "" : initial);
        et.setHint(title);
        et.setTextSize(13.5f);
        et.setSingleLine(true);
        int p = dp(18);
        et.setPadding(p, dp(6), p, dp(6));
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(title)
                .setView(et)
                .setNegativeButton("取消", null)
                .setPositiveButton("保存", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int w) {
                        if (cb != null) cb.onText(et.getText() == null ? "" : et.getText().toString().trim());
                    }
                })
                .show();
    }

    /** 接口地址显示成短域名，别让一行被一长串 URL 撑爆。 */
    private String shortUrl(String u) {
        if (u == null || u.trim().isEmpty()) return "内置";
        String s = u.trim().replace("https://", "").replace("http://", "");
        if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s.length() > 26 ? s.substring(0, 26) + "…" : s;
    }

    /** Key 只露尾巴四位。 */
    private String maskKey(String k) {
        if (k == null || k.trim().isEmpty()) return "内置";
        String s = k.trim();
        return s.length() <= 4 ? "已填" : "已填 · " + s.substring(s.length() - 4);
    }

    private void toast(String s) {
        Tip.show(this, s);
    }
}
