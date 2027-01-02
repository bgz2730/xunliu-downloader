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
    /** 2.30.476：首页「已固定」卡缓存引用与上一次文案，ticker 500ms 一次不再反复 findViewById/setText。 */
    private TextView pinnedTitleView, pinnedSubView;
    private View pinnedCardView;
    private String pinnedTitleLast = "", pinnedSubLast = "";

    private LinearLayout navBar;
    /** 2.30.228 液态玻璃 Dock 底壳（自绘：壳 / 透镜 / 拖尾 / 涟漪） */
    private DockView dockBg;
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
    /** 2.30.370：铺行轮次号。换一批 / 复位会 +1，上一轮还在排队的逐帧 Runnable 发现代号变了就收手。 */
    private int renderGen = 0;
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
    /** 2.30.201：历史搜索是否展开 —— 只在搜索框拿到焦点时为 true，首屏不再常驻那排 chips。 */
    private boolean searchFocused = false;
    /** 2.30.201：首页统计里的可更新仓库数，快捷入口角标直接复用，不重复算一遍。 */
    private int statUpd = 0;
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
    /** 2.30.163：抬手 160ms 后恢复背景极光（滚动降档的收尾）。 */
    private final Runnable glassResume = new Runnable() {
        @Override
        public void run() {
            Backdrop.setScrolling(false);
        }
    };
    private View content;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        long actStart = android.os.SystemClock.uptimeMillis();   // 启动分解：act_ms / inflate_ms 的起点
        super.onCreate(savedInstanceState);
        // 2.30.362：开屏祝福挪成独立 Activity（manifest 的 launcher）。这里只兜底 ——
        // 万一是旧桌面快捷方式 / 外部 intent 直接点到主页，先把开屏补上，别让它漏过去。
        if (!GreetActivity.done(this) && savedInstanceState == null) {
            try {
                startActivity(new android.content.Intent(this, GreetActivity.class)
                        .addFlags(android.content.Intent.FLAG_ACTIVITY_NO_ANIMATION));
                finish();
                return;
            } catch (Throwable ignored) {
            }
        }
        Prefs.apply(this);
        Prefs.migratePetSize(this);   // 2.30.134：宠物尺寸从 46/60/78 迁到 26/34/44/56
        Anim.ON = Prefs.animOn(this);
        // 2.30.163：系统把动画缩放关成 0 时，自绘动效也跟着关（自绘不走系统那套，得自己看）
        if (Anim.systemAnimOff(this)) Anim.ON = false;
        // 2.30.419：安全模式（连崩两次自动开）连动效一起停 —— 动画是最容易在低端/高刷机上翻车的一层
        if (Prefs.safeMode(this)) {
            Anim.ON = false;
            com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.CRASH,
                    "safe_mode.on", "安全模式生效：动效已停、宠物已跳过", null);
        }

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

        // 2.30.200：这里原来无条件把 title 写回「商店就绪」+ 26sp。
        // 它挂在 Choreographer 第二帧回调里，跑在 onResume 的 applySky(48sp) 之后 ——
        // 于是大时钟被压回 26sp，而 RelativeSizeSpan 的比例不受 setTextSize 影响，
        // 秒位仍然是小的，表面看就是「改了但字号没变」。标题交给 paintClock() 一个出口。
        paintClock();
        TextView ver = findViewById(R.id.verChip);
        if (ver != null) {
            ver.setText("v" + AppConfig.VERSION_NAME + " · 站内直下 · 云端编译");
            ver.setBackground(Ui.chip(this, Ui.R_BTN));
            ver.setVisibility(View.GONE);   // 2.18.3：目标稿把版本号放进副标题，首页不再顶一个 chip
        }
        refreshHomeSub();
        // 2.30.425：首页显示在线人数 / 累计使用（Presence 心跳回来就变，3 秒看一次静态值，开销为零）
        // 2.30.435：顶条只留在线人数 / 累计使用，先立刻写一遍占位，别空白等 800ms
        updateOnlineChip();
        ONLINE_H.postDelayed(ONLINE_TICK, 800L);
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
        themeHomeSurface();   // 2.30.126：搜索框与快捷入口卡的边框跟主题走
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

        // 2.30.352：AI 入口回归小G（3D 手办，FloatHub 挂在窗口最外层那枚），
        // 2.30.351 那枚「AI」文字圆钮撤了 —— 那不是小G。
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
        // 2.30.162：外部入口（GitHub 链接 / 分享进来的文字或 APK / 选中文字取词）
        safePost("home.intent", new Runnable() {
            @Override public void run() { handleIntent(getIntent()); }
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
            paintClock();
            TextView title = findViewById(R.id.title);
            if (title == null || isFinishing() || isDestroyed()) return;
            title.removeCallbacks(this);
            // 2.30.464：原来每 15 秒轮询一次，跨分钟最多晚 15 秒才翻牌（看着就是时间慢半分钟）。
            // 改成对齐到下一个整分钟边界（+50ms 容错），秒数一到就翻，且每小时只醒 60 次比原来 240 次省。
            title.postDelayed(this, nextMinuteDelayMs());
        }
    };

    /** 距离下一个整分钟的毫秒数（+50ms，避免卡在 59.99s 提前跳）；下限 200ms 防死循环。 */
    private static long nextMinuteDelayMs() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        long ms = c.get(java.util.Calendar.SECOND) * 1000L + c.get(java.util.Calendar.MILLISECOND);
        long d = 60_000L - ms + 50L;
        return Math.max(200L, d);
    }

    /** 摘掉 Bento 时钟链（它会在 title 和 timeBig 两个宿主之间轮换，两个都要清）。 */
    private void stopSkyTick() {
        try {
            View a = findViewById(R.id.title);
            if (a != null) a.removeCallbacks(skyTick);
            View b = findViewById(R.id.timeBig);
            if (b != null) b.removeCallbacks(skyTick);
            View d = findViewById(R.id.timeDate);
            if (d != null) d.removeCallbacks(skyTick);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 2.30.213：Bento 左卡的时间 —— 「09:01」24sp 粗体 + 「12月31日 · 周四」。
     * 2.30.198~200 那三轮争的「走秒大时钟」在这版被方案D 收成分钟级两行；
     * 秒位不给，是因为系统状态栏本来就在走，应用内再走一遍就是两个秒在跳。
     */
    private void paintClock() {
        java.util.Calendar c = java.util.Calendar.getInstance();
        TextView big = findViewById(R.id.timeBig);
        if (big != null) {
            String hh = c.get(java.util.Calendar.HOUR_OF_DAY) < 10
                    ? "0" + c.get(java.util.Calendar.HOUR_OF_DAY)
                    : String.valueOf(c.get(java.util.Calendar.HOUR_OF_DAY));
            String mm = c.get(java.util.Calendar.MINUTE) < 10
                    ? "0" + c.get(java.util.Calendar.MINUTE)
                    : String.valueOf(c.get(java.util.Calendar.MINUTE));
            String t = hh + ":" + mm;
            if (!t.contentEquals(big.getText())) big.setText(t);
        }
        TextView date = findViewById(R.id.timeDate);
        if (date != null) {
            String[] wk = {"周日", "周一", "周二", "周三", "周四", "周五", "周六"};
            int dow = c.get(java.util.Calendar.DAY_OF_WEEK);
            String s = (c.get(java.util.Calendar.MONTH) + 1) + "月"
                    + c.get(java.util.Calendar.DAY_OF_MONTH) + "日 · "
                    + wk[(dow - 1 + 7) % 7];
            if (!s.contentEquals(date.getText())) date.setText(s);
        }
    }

    /** 2.30.213：Bento 卡底 —— 白底 + 1dp accent 淡边 + 指定圆角（跟随主题与深色）。 */
    private android.graphics.drawable.Drawable bentoCard(float radiusDp, int fill) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(radiusDp));
        g.setColor(fill);
        g.setStroke(dp(1f), Ui.withAlpha(ACCENT(), Ui.isDark(this) ? 0x4D : 0x2E));
        return g;
    }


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
        // 2.30.212：Hero 从「居中大时钟」改成「天气主块」——
        // 左一枚天气图标、中「14°C 有雾」当大标题、下面「南宁 · 12~21°C」，右边一枚更新胶囊。
        // 走秒大时钟撤掉：系统状态栏本来就有时间，应用内再走一遍秒是把主视觉让给了时钟。
        TextView title = findViewById(R.id.title);
        if (title != null) {
            title.removeCallbacks(skyTick);           // 停掉每秒重写标题的那条链
            String wxWord = Sky.word(Sky.code(this));
            int wxTemp = Sky.temp(this);
            boolean hasT = wxTemp != Integer.MIN_VALUE;
            boolean hasW = !TextUtils.isEmpty(wxWord);
            String head;
            if (hasT && hasW) head = wxTemp + "°C " + wxWord;
            else if (hasT) head = wxTemp + "°C";
            else if (hasW) head = wxWord;
            else head = "天气";
            title.setText(head);
            title.setTextSize(16f);
            title.setGravity(Gravity.START);
            title.setLetterSpacing(0f);
        }

        // 天气图标：38dp 圆角方底 + WeatherFx 小动画，挂在 heroRow 最左边
        android.widget.FrameLayout heroIcon = findViewById(R.id.heroIcon);
        if (heroIcon != null) {
            if (heroIcon.getChildCount() == 0) {
                WeatherFx icon = new WeatherFx(this);
                icon.setCompact(true);
                heroIcon.addView(icon, new android.widget.FrameLayout.LayoutParams(-1, -1));
            }
            View c0 = heroIcon.getChildAt(0);
            if (c0 instanceof WeatherFx) ((WeatherFx) c0).setCode(Sky.code(this));
            // 2.30.247：这块 30dp 的 10dp 圆角灰底就是你说的「马赛克」——
            // 深色下 #20242C 灰方块 + 里面几道白雾带叠上去，整个图标糊成一坨。
            // 天气卡本身就是容器，图标不再自己垫底，只画图形。
            heroIcon.setBackground(null);
        }

        // 副行：地区 + 当天温度区间（Sky.range 本来就是「南宁 · 12~20°C」这种格式）
        TextView sub = findViewById(R.id.subtitle);
        if (sub != null) {
            String range = Sky.range(this);
            sub.setText(TextUtils.isEmpty(range) ? Sky.city(this) : range);
            sub.setVisibility(View.VISIBLE);
        }

        // 天气提示：独立一张白卡，不再跟地区温度挤同一行
        TextView tip = findViewById(R.id.weatherTip);
        if (tip != null) {
            String tipTxt = Sky.tip(this);
            tip.setText(tipTxt);
            tip.setBackground(null);          // 2.30.213：它在 Bento 天气卡里，不再自己铺一层底
            tip.setTextSize(10.5f);
            tip.setVisibility(TextUtils.isEmpty(tipTxt) ? View.GONE : View.VISIBLE);
            // 长按天气提示换城市（挂 VPN 自动定位会跑国外，手动选一次最省事）
            tip.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    pickSkyCity();
                    return true;
                }
            });
        }

        // 2.30.213：Bento 双卡 + 整行更新条的底，全在这里按主题铺（XML 不写死颜色）
        int cardFill = Ui.isDark(this) ? 0xFF171A20 : 0xFFFFFFFF;
        View timeCardV = findViewById(R.id.timeCard);
        if (timeCardV != null) timeCardV.setBackground(bentoCard(20f, cardFill));
        View weatherCardV = findViewById(R.id.weatherCard);
        if (weatherCardV != null) weatherCardV.setBackground(bentoCard(20f, cardFill));
        View tipStripV = findViewById(R.id.tipStrip);
        if (tipStripV != null) {
            tipStripV.setBackground(bentoCard(16f,
                    Ui.withAlpha(ACCENT(), Ui.isDark(this) ? 0x1F : 0x0F)));
            tipStripV.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    // 2.30.435：顶条不再挂「去更新」，点一下顺手刷在线人数
                    try { Presence.kick(MainActivity.this); } catch (Throwable ignored) {
                    }
                    updateOnlineChip();
                }
            });
        }
        // 2.30.307：时间卡上那朵 🎀 摘掉了（稿里没有，且跟下面走动的宠物重复占视线）。
        // 时间那两行：先把值写上，再把「分钟级刷新」这条链挂起来（原来只在 onResume 挂一次）
        paintClock();
        stopSkyTick();
        TextView timeBigV = findViewById(R.id.timeBig);
        if (timeBigV != null) {
            // 2.30.464：首次也按整分钟对齐，不再固定 15 秒后才第一次对表
            timeBigV.postDelayed(skyTick, nextMinuteDelayMs());
        }

        // 右上角那枚 190dp 的大动画撤掉（已经在 Hero 图标里了，屏幕上留两处会打架）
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
        // 2.30.369：系统白框 AlertDialog → 统一玻璃小窗，跟其它弹层同一张壳
        MenuSheet.show(this, "天气城市",
                "挂 VPN 时自动定位会跑到国外（温度差十几度），手动选一次永久生效。",
                items, new MenuSheet.Pick() {
                    @Override
                    public void onPick(int which) {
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
                });
    }

    // ==================== 公告（2.30.60）====================

    private NoticeCarousel noticeBar;
    private String noticeSig = "";   // N 条公告的 id 序列；没变就不重建，避免每次回前台重挂、重复入场动画

    /**
     * 2.30.430：前台轮询公告。以前只在 onResume 查一次、还压 5 分钟冷却，投放器发/删公告后
     * 停在首页的 App 一直不换，切回来也没到点 —— 表现就是「响应很慢甚至没同步」。
     * 现在只要首页在前台就每 20 秒问一次自己主机（Notice.refresh 内部 OWN_GAP 也是 20 秒）。
     */
    private final android.os.Handler noticeHandler = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable noticePoll = new Runnable() {
        @Override
        public void run() {
            try {
                Notice.refresh(MainActivity.this, new Runnable() {
                    @Override
                    public void run() {
                        renderNotice();
                    }
                });
            } catch (Throwable ignored) {
            }
            noticeHandler.postDelayed(this, 20_000L);
        }
    };

    /** 2.30.119：挂在公告卡右上角的小宠物（倒挂 / 下来做运动 / 冒暖心话）。 */
    private Pet pet;
    private boolean scrolledPet = false;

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
        // 2.30.311：宠物必须在最前面挂。它原来跟在「有公告才画」的后半段，首页公告一条都没有时
        // 上面那个 list.isEmpty() 直接 return，attachPet 一次都没走到 —— 连续三版「不显示宠物」
        // 其实是宠物压根没被创建，跟坐标、卡高、绘制全都无关。
        attachPet();
        // 2.30.213：公告宿主从 heroCol（搜索框上方）挪到 noticeBox（搜索框下方），
        // 页顺序变成「Bento → 搜索 → 说明条 → 快捷入口」，跟方案D 一致
        View col = findViewById(R.id.noticeBox);
        if (!(col instanceof LinearLayout)) return;
        LinearLayout hero = (LinearLayout) col;

        // 2.30.240：标题就是「软件介绍」的 info 公告跟上面那条 introBar 是同一件事，
        // 真机截图里首页并排两条同名条（用户报「有两个软件介绍」）。首页只留 introBar 一条。
        final java.util.List<Notice.Item> list = dropIntroDup(Notice.pickAll(this));
        String sig = sigOf(list);

        // 2.30.431：空公告时也要看 noticeBox 里有没有残留的轮播 / 软件介绍条，有就清掉。
        boolean stale = false;
        for (int i = 0; i < hero.getChildCount(); i++) {
            View ch = hero.getChildAt(i);
            if (ch instanceof NoticeCarousel || INTRO_TAG.equals(ch.getTag())) { stale = true; break; }
        }
        // 内容没变且没有残留：什么都不做（以前每次 onResume 都 remove+add，横幅会重新跑入场动画）
        if (sig.equals(noticeSig) && !stale) return;

        // 2.30.68：不信单实例引用。重画前把 heroCol 里所有旧轮播卡逐个子 View 摘掉，
        // 之前只 remove 一个引用，出错时就会并排挂两条一模一样的公告卡。
        for (int i = hero.getChildCount() - 1; i >= 0; i--) {
            if (hero.getChildAt(i) instanceof NoticeCarousel) hero.removeViewAt(i);
            else if (INTRO_TAG.equals(hero.getChildAt(i).getTag())) hero.removeViewAt(i);
        }
        noticeBar = null;
        noticeSig = sig;

        // 2.30.431：没公告就整块不显示 —— 「软件介绍」条以前是固定挂着、点开只会吐「暂无公告」，
        // 没有公告时它在首页杵着还点不动（用户报「没有公告，一直存在软件介绍点不动」），现在跟着公告一起出现/消失。
        if (list.isEmpty()) return;

        // 2.30.446：移除首页多余的「软件介绍 · 已更新 N 个资源」固定条（用户截图圈的就是它），
        // 首页只留公告轮播一张卡；introBar()/refreshIntroLine() 留着不用。

        final NoticeCarousel car = new NoticeCarousel(this);
        car.setItems(list);
        car.setOnOpen(new NoticeCarousel.OnOpen() {
            @Override
            public void open(Notice.Item it, int index, int total) {
                // 2.30.408：点哪条就直读哪条，一层就够
                if (it != null) showNoticeSafe(it);
                else openTopNotice();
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
        blp.topMargin = dp(8);
        hero.addView(car, blp);
        noticeBar = car;
        Anim.fadeUp(car, 120);
        // 2.30.404：入场动画被打断时 alpha / translationY 会停在半路，卡片看得见却点不动
        // （用户报「商店页点不开公告」）。这里落一帧强制拉回终态，同时把父容器裁剪关掉，
        // 防卡片上半截被 hero 裁在带子外面。
        hero.setClipChildren(false);
        hero.setClipToPadding(false);
        car.post(new Runnable() {
            @Override
            public void run() {
                car.setAlpha(1f);
                car.setTranslationY(0f);
                car.setVisibility(View.VISIBLE);
                car.setClickable(true);
            }
        });

        // 紧急公告：N 条里只要有一条 urgent 没读过，就自己弹一次（停服/漏洞这类必须砸到脸上）
        for (int i = 0; i < list.size(); i++) {
            final Notice.Item it = list.get(i);
            if (it.urgent() && !Notice.read(this, it)) {
                car.postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        if (!isFinishing()) showNoticeSafe(it);
                    }
                }, 600);
                break;
            }
        }
    }

    /**
     * 2.30.240：过滤掉跟「软件介绍」重复的 info 级公告。
     *
     * <p>首页最上面那条 {@link #introBar()} 已经是「软件介绍 · Git.App 能干什么」，
     * 公告里再投放一条标题叫「软件介绍」的 info 条，页面上就是并排两条同名条 ——
     * 用户看到的是「有两个软件介绍」。warn / urgent 不参与过滤：故障公告必须照常显示。
     */
    private java.util.List<Notice.Item> dropIntroDup(java.util.List<Notice.Item> in) {
        if (in == null || in.isEmpty()) return in;
        java.util.ArrayList<Notice.Item> out = new java.util.ArrayList<Notice.Item>(in.size());
        for (Notice.Item it : in) {
            if (it == null) continue;
            String t = it.title == null ? "" : it.title.replace(" ", "")
                    .replace("\u3000", "").trim();
            boolean dup = Notice.LEVEL_INFO.equals(it.level) && t.startsWith("软件介绍");
            if (!dup) out.add(it);
        }
        return out;
    }

    /** 软件介绍条的宿主标记（重画时按这个 tag 认领、摘掉，不靠单实例引用）。 */
    private static final String INTRO_TAG = "introBar";
    private static final String INTRO_TEXT_TAG = "introText";

    /**
     * 2.30.224：软件介绍条（照稿 .notice-bar）—— 左边一根紫竖条 + 「软件介绍 · 已更新 N 个资源」，
     * 右边「查看」，点开 {@link IntroSheet}。它跟公告轮播是两件事：这条讲软件能干什么，那条滚公告。
     */
    private View introBar() {
        boolean dark = Ui.isDark(this);
        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setTag(INTRO_TAG);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        // 2.30.320：细条圆角 12 -> 16、底色与描边跟商店行卡同一组（浅色白底 + #ECE6FB 边），
        // 一屏里不再出现「两套圆角 + 两种淡紫」的并列。
        g.setCornerRadius(dp(16));
        g.setColor(dark ? 0xFF171A20 : 0xFFFFFFFF);
        g.setStroke(Math.max(1, dp(1)), dark ? 0x3DFFFFFF : 0xFFECE6FB);
        bar.setBackground(g);
        bar.setPadding(dp(12), dp(8), dp(12), dp(8));
        Anim.press(bar, 0.99f);

        View dot = new View(this);
        android.graphics.drawable.GradientDrawable dg =
                new android.graphics.drawable.GradientDrawable();
        dg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        dg.setCornerRadius(dp(2));
        dg.setColor(dark ? 0xFFBFAEFF : 0xFF7C5CFF);
        dot.setBackground(dg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(dp(3), dp(14));
        dlp.rightMargin = dp(7);
        bar.addView(dot, dlp);

        TextView t = new TextView(this);
        t.setTag(INTRO_TEXT_TAG);
        t.setText(introLine());
        t.setTextSize(12.5f);
        t.setSingleLine(true);
        t.setEllipsize(android.text.TextUtils.TruncateAt.END);
        t.setIncludeFontPadding(false);
        t.setTextColor(Ui.isDark(this) ? 0xFFF2EFFA : 0xFF1B1630);
        t.getPaint().setFakeBoldText(true);
        bar.addView(t, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView go = new TextView(this);
        go.setText("查看");
        go.setTextSize(12f);
        go.setIncludeFontPadding(false);
        go.setTextColor(Ui.isDark(this) ? 0xFFBFAEFF : 0xFF6C4DFF);
        go.getPaint().setFakeBoldText(true);
        go.setPadding(dp(8), 0, 0, 0);
        bar.addView(go, new LinearLayout.LayoutParams(-2, -2));

        bar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "软件介绍");
                // 2.30.408：一步到位 —— 直接弹第一条公告的正文，不再先给一个「列表」中间层。
                openTopNotice();
            }
        });
        Anim.fadeUp(bar, 100);
        return bar;
    }

    /** 「软件介绍 · 已更新 N 个资源」—— N 是当前列表里真实的仓库条数。 */
    private String introLine() {
        int n = shownRepos != null && !shownRepos.isEmpty()
                ? shownRepos.size() : (repos == null ? 0 : repos.size());
        if (n > 0) return "软件介绍 · 已更新 " + n + " 个资源";
        return "软件介绍 · Git.App 能干什么";
    }

    /** 副行：真实公告条数 + 名字，不写死的「5 分钟前」。 */
    private String introSub() {
        int n = 0;
        try {
            java.util.List<Notice.Item> l = Notice.pickAll(this);
            n = l == null ? 0 : l.size();
        } catch (Throwable ignored) {
        }
        return n > 0 ? "公告同步 " + n + " 条 · Git.App" : "公告同步 · Git.App";
    }

    /** 列表条数变了就顺手把那一行的数字刷掉（renderNotice 因签名相同不会重建）。 */
    private void refreshIntroLine() {
        LinearLayout box = findViewById(R.id.noticeBox);
        if (box == null || box.getChildCount() == 0) return;
        for (int i = 0; i < box.getChildCount(); i++) {
            View bar = box.getChildAt(i);
            if (!INTRO_TAG.equals(bar.getTag()) || !(bar instanceof ViewGroup)) continue;
            TextView t = ((ViewGroup) bar).findViewWithTag(INTRO_TEXT_TAG) instanceof TextView
                    ? (TextView) ((ViewGroup) bar).findViewWithTag(INTRO_TEXT_TAG) : null;
            if (t != null) t.setText(introLine());
        }
    }

    /**
     * 2.30.119：把宠物绑到公告卡上（卡片换了、重建了都要重绑）。
     * 宠物自己算窗口坐标，浮在 root 最上层，不参与首页布局，所以不会把任何内容顶开。
     */
    private void attachPet() {
        try {
            // 2.30.125：锚点从公告卡换成「快捷入口」那张卡（下载任务 / 关注更新 / 日志诊断），
            // 小人在卡里左右来回走。锚点是 quickBox，但 View 本身挂在 root 上——
            // quickBox 是横向 LinearLayout，往里塞一个 View 会变成第四格，布局当场变形。
            // 2.30.307：锚点从「快捷入口」三格挪到时间那张卡 —— 小人在时间方框下面来回走。
            // 卡高度比快捷入口那排高，宠物跟着卡底走，溢出到卡外也不裁（外层 clipChildren=false）。
            // 2.30.309：宠物直接挂进时间那张卡（卡是 FrameLayout），不再挂 root 靠窗口坐标反算。
            // 挂 root 那套要时间卡的窗口坐标 + 宽高都就位才画得对，时间卡是 match_parent 高度的左卡、
            // 首帧拿 0，整块就被算到屏幕外 —— 换锚点后「一只都看不见」是这个原因。
            // 2.30.313：改成「挂着走」—— 宠物挂 root 铺满整屏，路线是
            // 时间格 → 天气格 → 搜索框，三块轮流走，一圈各走一遍。
            // 挂哪一块框里都出不去那块框，所以留在 root，位置每帧从站点矩形换算。
            View rootV = findViewById(R.id.root);
            if (!(rootV instanceof android.widget.FrameLayout)) return;
            android.widget.FrameLayout host = (android.widget.FrameLayout) rootV;
            if (Prefs.safeMode(this)) {   // 2.30.419：安全模式不挂宠物（自绘 + 帧动画，最费也最容易崩）
                if (pet != null && pet.getParent() instanceof ViewGroup) {
                    ((ViewGroup) pet.getParent()).removeView(pet);
                }
                return;
            }
            if (pet == null) pet = new Pet(this);
            pet.applyPrefs(Prefs.petStyle(this), Prefs.petSizeDp(this), Prefs.petQuiet(this), Prefs.petAlpha(this), Prefs.petCouple(this));
            pet.setStops(findViewById(R.id.timeCard), findViewById(R.id.weatherCard), findViewById(R.id.searchRow));
            if (pet.getParent() != host) {
                if (pet.getParent() instanceof ViewGroup) ((ViewGroup) pet.getParent()).removeView(pet);
                host.addView(pet, new android.widget.FrameLayout.LayoutParams(-1, -1));
            }
            // 2.30.348：净化开着时宠物不露脸（attach 照做，切回关净化 applyPurify 再放出来）
            pet.setVisibility(Prefs.purify(this) ? View.GONE : View.VISIBLE);
            pet.attachTo(host);
            pet.bringToFront();
            // 卡片随内容上下滚时不触发布局，光靠 layout 回调会掉队——挂一层滚动跟随
            android.widget.ScrollView sc = (android.widget.ScrollView) findViewById(R.id.scroll);
            if (sc != null && !scrolledPet) {
                scrolledPet = true;
                if (android.os.Build.VERSION.SDK_INT >= 23) {
                    sc.setOnScrollChangeListener(new View.OnScrollChangeListener() {
                        @Override
                        public void onScrollChange(View v, int x, int y, int ox, int oy) {
                            if (pet != null && pet.getVisibility() == View.VISIBLE) pet.align();
                        }
                    });
                    // 2.30.163：滚动时暂停背景极光动画（照 GitApps 1.8 的 zero glass while scrolling）。
                    // 按下就停、抬手 160ms 后恢复 —— 比等 onScrollChange 更早，也比它更省（
                    // onScrollChange 在惯性滑动里每帧都来一次，反复启停反而更费）。
                    sc.setOnTouchListener(new View.OnTouchListener() {
                        @Override
                        public boolean onTouch(View v, android.view.MotionEvent e) {
                            int a = e == null ? -1 : e.getActionMasked();
                            if (a == android.view.MotionEvent.ACTION_DOWN) {
                                Backdrop.setScrolling(true);
                                v.removeCallbacks(glassResume);
                            } else if (a == android.view.MotionEvent.ACTION_UP
                                    || a == android.view.MotionEvent.ACTION_CANCEL) {
                                v.removeCallbacks(glassResume);
                                v.postDelayed(glassResume, 160);
                            }
                            return false;   // 不抢手势，滚动照常
                        }
                    });
                }
            }
        } catch (Throwable ignored) {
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
    /**
     * 2.30.404：公告弹窗兜底。SheetDialog 在某些机型上会因窗口 token / 主题差异抛异常，
     * 原来这一下被上层吞掉，用户看到的就是「点了没反应」。现在异常退到系统对话框。
     */
    private void showNoticeSafe(final Notice.Item it) {
        try {
            showNotice(it);
        } catch (Throwable t) {
            try {
                fallbackCard(it == null || it.title == null ? "公告" : it.title,
                        it == null || it.body == null ? "" : it.body);
            } catch (Throwable ignored) {
            }
        }
    }

    /**
     * 2.30.404：全部公告列表面板 —— 设置页「关于与更新 → 公告」的兜底入口。
     * 首页公告条万一还是点不开，这里一条不落全能看到。
     */
    /**
     * 2.30.406：公告的唯一入口。有公告 → 列全部公告；一条都没有 → 退回软件介绍。
     *
     * <p>原来首页那条点的是 {@code IntroSheet}/{@code showNotice} 两套自绘窗口，真机上它们的
     * 窗口高度算成 0（内容量在早期版本定死过），点了等于没点。这个面板自己 setLayout 定宽高，
     * 一定画得出来，也一定能点。
     */
    /**
     * 2.30.408：一步看公告 —— 第一条直接展开正文；一条都没有就退软件介绍。
     */
    private void openTopNotice() {
        java.util.List<Notice.Item> all = null;
        try {
            all = Notice.pickAll(this);
        } catch (Throwable ignored) {
        }
        if (all == null || all.isEmpty()) {
            try {
                IntroSheet.show(this, introSub());
            } catch (Throwable ignored) {
            }
            return;
        }
        showNoticeSafe(all.get(0));
    }

    /** 2.30.455：兜底纯文本弹窗 —— 统一走居中大圆角白卡，不再退系统白方框 AlertDialog。 */
    private void fallbackCard(String title, String msg) {
        final Dialog d = new SheetDialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout card = CenterSheet.card(this, d, title, null);
        TextView body = new TextView(this);
        body.setText(msg == null ? "" : msg);
        body.setTextSize(13f);
        body.setLineSpacing(dp(2), 1.18f);
        body.setTextColor(Ui.textPrimary(this));
        body.setPadding(dp(2), dp(2), dp(2), dp(6));
        card.addView(body, new LinearLayout.LayoutParams(-1, -2));
        TextView ok = CenterSheet.primaryBtn(this, "知道了");
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, dp(42));
        olp.topMargin = dp(14);
        card.addView(ok, olp);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        d.setContentView(card);
        CenterSheet.prepare(this, d, card, 0);
        Ui.showSafe(d);
    }

    private void showNoticePanel() {
        java.util.List<Notice.Item> all = null;
        try {
            all = Notice.pickAll(this);
        } catch (Throwable ignored) {
        }
        if (all == null || all.isEmpty()) {
            // 没公告：介绍弹窗是主内容，但它挂了也不能没反应 —— 先 toast 一句再试
            toast("暂无公告，看软件介绍");
            try {
                IntroSheet.show(this, introSub());
            } catch (Throwable ignored) {
            }
            return;
        }
        try {
            showNoticeList();
        } catch (Throwable t) {
            // 面板都挂了：退到系统对话框，把第一条正文直接怼出来
            try {
                Notice.Item it = all.get(0);
                fallbackCard(it.title == null ? "公告" : it.title,
                        it.body == null ? "" : it.body);
            } catch (Throwable ignored) {
            }
        }
    }

    private void showNoticeList() {
        java.util.List<Notice.Item> all;
        try {
            all = Notice.pickAll(this);
        } catch (Throwable t) {
            all = null;
        }
        if (all == null || all.isEmpty()) {
            toast("现在没有公告");
            return;
        }
        // 2.30.409：跟公告正文用同一套居中固定方块卡片
        final Dialog d = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(18), dp(18), dp(18), dp(14));
        card.setBackground(Ui.cardSolid(this, Ui.R_CARD));
        Ui.clipRound(card, 24f);

        TextView head = new TextView(this);
        head.setText("公告 · " + all.size() + " 条");
        head.setTextSize(16f);
        head.setIncludeFontPadding(false);
        head.setTextColor(Ui.col(this, R.color.ink_brand));
        head.getPaint().setFakeBoldText(true);
        card.addView(head, new LinearLayout.LayoutParams(-1, -2));

        TextView hint = new TextView(this);
        hint.setText("点任意一条读全文");
        hint.setTextSize(11.5f);
        hint.setIncludeFontPadding(false);
        hint.setTextColor(Ui.textHint(this));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-2, -2);
        hlp.topMargin = dp(4);
        card.addView(hint, hlp);

        ScrollView sv = new ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout list = new LinearLayout(this);
        list.setOrientation(LinearLayout.VERTICAL);
        sv.addView(list, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, 0, 1f);
        slp.topMargin = dp(10);
        card.addView(sv, slp);

        for (int i = 0; i < all.size(); i++) {
            final Notice.Item it = all.get(i);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.VERTICAL);
            row.setPadding(dp(12), dp(10), dp(12), dp(10));
            row.setBackground(Ui.subtle(this, 12f));

            TextView t1 = new TextView(this);
            t1.setText(it.title == null || it.title.isEmpty() ? "公告" : it.title);
            t1.setTextSize(13.5f);
            t1.setSingleLine(true);
            t1.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t1.setIncludeFontPadding(false);
            t1.setTextColor(Ui.textPrimary(this));
            t1.getPaint().setFakeBoldText(true);
            row.addView(t1, new LinearLayout.LayoutParams(-1, -2));

            TextView t2 = new TextView(this);
            String one = it.body == null ? "" : it.body.replace('\n', ' ');
            t2.setText(one.length() > 44 ? one.substring(0, 44) + "…" : one);
            t2.setTextSize(11.5f);
            t2.setSingleLine(true);
            t2.setEllipsize(android.text.TextUtils.TruncateAt.END);
            t2.setIncludeFontPadding(false);
            t2.setTextColor(Ui.textSoft(this));
            LinearLayout.LayoutParams t2lp = new LinearLayout.LayoutParams(-1, -2);
            t2lp.topMargin = dp(3);
            row.addView(t2, t2lp);

            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    showNoticeSafe(it);
                }
            });
            Anim.press(row, 0.99f);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = dp(6);
            list.addView(row, rlp);
        }

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            int dw = Math.min(getResources().getDisplayMetrics().widthPixels - dp(48), dp(324));
            int dh = Math.min(dp(340), getResources().getDisplayMetrics().heightPixels - dp(280));
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.gravity = Gravity.CENTER;
            lp.width = dw;
            lp.height = dh;
            lp.dimAmount = 0.42f;
            w.setAttributes(lp);
            w.setLayout(dw, dh);
        }
        d.setCanceledOnTouchOutside(true);
        Ui.showSafe(d);
    }

    /** 2.30.432：公告弹窗按新稿重做 —— 白卡 24dp 圆角居中（宽 ≤326dp）、蓝底铃铛徽章 + 标题/同步时间 + 圆形 ✕、
     *  正文浅灰卡片 #F8FAFC，底部整宽蓝渐变「知道了」；有跳转按钮 / 多条公告时加对应小件；urgent 不给 ✕ 且点外部不关。 */
    private void showNotice(final Notice.Item it) {
        // 2.30.65：退到后台/正在退出时不弹，防 BadTokenException（多机型闪退头号原因）
        if (isFinishing()) return;
        if (android.os.Build.VERSION.SDK_INT >= 17 && isDestroyed()) return;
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

        final Dialog d = new Dialog(this, android.R.style.Theme_Translucent_NoTitleBar);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        // 2.30.469：公告详情大圆角卡跟主题配色走
        android.graphics.drawable.GradientDrawable ndBg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{Theme.winTop(this), Theme.winBottom(this)});
        ndBg.setCornerRadius(dp(24));
        ndBg.setStroke(Math.max(1, dp(1)), Theme.winStroke(this));
        card.setBackground(ndBg);
        card.setClipToOutline(true);
        try { card.setElevation(dp(22)); } catch (Throwable ignored) {}

        // ---------- 头部：徽章 + 标题/同步时间 + ✕ ----------
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(18), dp(18), dp(18), dp(12));

        android.widget.FrameLayout badge = new android.widget.FrameLayout(this);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        new int[]{0xFFE0EDFF, 0xFFC7DFFF});
        bg.setCornerRadius(dp(14));
        badge.setBackground(bg);
        android.widget.ImageView ic = new android.widget.ImageView(this);
        ic.setImageResource(R.drawable.ic_notice_bell);
        badge.addView(ic, new android.widget.FrameLayout.LayoutParams(dp(20), dp(20), Gravity.CENTER));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(dp(40), dp(40));
        blp.rightMargin = dp(12);
        header.addView(badge, blp);

        LinearLayout tg = new LinearLayout(this);
        tg.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText(it.title == null || it.title.isEmpty() ? "系统公告" : it.title);
        title.setTextSize(16f);
        title.setSingleLine(true);
        title.setEllipsize(android.text.TextUtils.TruncateAt.END);
        title.setIncludeFontPadding(false);
        title.setTextColor(0xFF1E293B);
        title.getPaint().setFakeBoldText(true);
        tg.addView(title, new LinearLayout.LayoutParams(-1, -2));

        long at = Notice.lastAt(this);
        TextView time = new TextView(this);
        time.setText("公告同步 · " + ago(at));
        time.setTextSize(12f);
        time.setIncludeFontPadding(false);
        time.setTextColor(0xFF94A3B8);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.topMargin = dp(3);
        tg.addView(time, tlp);
        header.addView(tg, new LinearLayout.LayoutParams(0, -2, 1f));

        if (!it.urgent()) {
            TextView close = new TextView(this);
            close.setText("✕");
            close.setTextSize(15f);
            close.setGravity(Gravity.CENTER);
            close.setIncludeFontPadding(false);
            close.setTextColor(0xFF64748B);
            close.setBackground(noticeRect(Theme.winField(this), 16f, 0));
            close.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Notice.markRead(MainActivity.this, it);
                    d.dismiss();
                    renderNotice();
                }
            });
            header.addView(close, new LinearLayout.LayoutParams(dp(32), dp(32)));
        }
        card.addView(header, new LinearLayout.LayoutParams(-1, -2));

        // ---------- 正文：浅灰圆角内容卡 ----------
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setVerticalScrollBarEnabled(false);
        sv.setClipToPadding(false);
        sv.setPadding(dp(18), 0, dp(18), dp(16));
        TextView body = new TextView(this);
        body.setText(it.body == null ? "" : it.body);
        body.setTextSize(14f);
        body.setLineSpacing(dp(2), 1.2f);
        body.setTextColor(0xFF334155);
        body.setPadding(dp(16), dp(14), dp(16), dp(14));
        body.setMinHeight(dp(76));
        body.setBackground(noticeRect(Theme.winField(this), 16f, Theme.winFieldLine(this)));
        sv.addView(body, new android.widget.FrameLayout.LayoutParams(-1, -2));
        String plainBody = it.body == null ? "" : it.body;
        boolean longBody = plainBody.length() > 240 || plainBody.split("\n", -1).length > 9;
        if (longBody) {
            // 长正文：正文区封顶，里面自己滚，整卡不超过屏幕 72%
            int cap = (int) (getResources().getDisplayMetrics().heightPixels * 0.36f);
            card.addView(sv, new LinearLayout.LayoutParams(-1, cap));
        } else {
            card.addView(sv, new LinearLayout.LayoutParams(-1, -2));
        }

        // ---------- 底部：多条翻页（有才画）+ 跳转按钮（有才画）+ 知道了 ----------
        LinearLayout footer = new LinearLayout(this);
        footer.setOrientation(LinearLayout.VERTICAL);
        footer.setPadding(dp(18), 0, dp(18), dp(18));

        if (total > 1 && idx >= 0) {
            final int prev = (idx - 1 + total) % total;
            final int next = (idx + 1) % total;
            LinearLayout pager = new LinearLayout(this);
            pager.setOrientation(LinearLayout.HORIZONTAL);
            pager.setGravity(Gravity.CENTER);

            TextView arrowL = navArrow("‹", true);
            arrowL.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Notice.markRead(MainActivity.this, it);
                    d.dismiss();
                    showNotice(all.get(prev));
                }
            });
            pager.addView(arrowL, new LinearLayout.LayoutParams(dp(30), dp(30)));

            TextView num = new TextView(this);
            num.setText("第 " + (idx + 1) + " / " + total + " 条");
            num.setTextSize(11.5f);
            num.setIncludeFontPadding(false);
            num.setTextColor(0xFF94A3B8);
            num.setPadding(dp(6), 0, dp(6), 0);
            pager.addView(num, new LinearLayout.LayoutParams(-2, -2));

            TextView arrowR = navArrow("›", true);
            arrowR.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Notice.markRead(MainActivity.this, it);
                    d.dismiss();
                    showNotice(all.get(next));
                }
            });
            pager.addView(arrowR, new LinearLayout.LayoutParams(dp(30), dp(30)));
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
            plp.bottomMargin = dp(10);
            footer.addView(pager, plp);
        }

        if (it.hasAction()) {
            TextView go = new TextView(this);
            go.setText(it.actionLabel == null || it.actionLabel.isEmpty() ? "去看看" : it.actionLabel);
            go.setTextSize(14.5f);
            go.setIncludeFontPadding(false);
            go.setGravity(Gravity.CENTER);
            go.setTextColor(0xFF2563EB);
            go.getPaint().setFakeBoldText(true);
            go.setBackground(noticeRect(0xFFEFF6FF, 14f, 0));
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
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(-1, dp(44));
            glp.bottomMargin = dp(8);
            footer.addView(go, glp);
        }

        TextView ok = new TextView(this);
        ok.setText("知道了");
        ok.setTextSize(15f);
        ok.setIncludeFontPadding(false);
        ok.setGravity(Gravity.CENTER);
        ok.setTextColor(0xFFFFFFFF);
        ok.getPaint().setFakeBoldText(true);
        ok.setBackground(noticeBtnGrad());
        try { ok.setElevation(dp(6)); } catch (Throwable ignored) {}
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Notice.markRead(MainActivity.this, it);
                d.dismiss();
                renderNotice();
            }
        });
        footer.addView(ok, new LinearLayout.LayoutParams(-1, dp(44)));
        card.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        d.setContentView(card);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(0x00000000));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams p = w.getAttributes();
            int scr = getResources().getDisplayMetrics().widthPixels;
            int dw = Math.min(scr - dp(48), dp(326));
            p.width = dw;
            p.height = WindowManager.LayoutParams.WRAP_CONTENT;
            p.gravity = Gravity.CENTER;
            p.dimAmount = it.urgent() ? 0.55f : 0.45f;
            w.setAttributes(p);
            w.setLayout(dw, WindowManager.LayoutParams.WRAP_CONTENT);
        }
        d.setCancelable(!it.urgent());
        d.setCanceledOnTouchOutside(!it.urgent());
        Ui.showSafe(d);
        Anim.popIn(card);
        if (it.urgent()) Anim.press(card, 0.995f);
    }

    /** 公告卡用的圆角矩形（填充 + 可选描边）。 */
    private android.graphics.drawable.GradientDrawable noticeRect(int fill, float radius, int stroke) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(dp(radius));
        if (stroke != 0) g.setStroke(Math.max(1, dp(1)), stroke);
        return g;
    }

    /** 公告「知道了」按钮渐变：#3B82F6 → #2563EB，14dp 圆角。 */
    private android.graphics.drawable.GradientDrawable noticeBtnGrad() {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                        new int[]{Theme.accentFrom(this), Theme.accentTo(this)});
        g.setCornerRadius(dp(14));
        return g;
    }

    /**
     * 首页副信息（2.18.0）：「已关注 N · 可更新 M · vX.Y.Z」。
     * 只读本地数据（Follows 列表 + 自更新缓存），不发网络；每次回前台刷新一次。
     */
    /** 2.30.425 首页在线人数 / 累计使用：读 Presence 静态值，没拿到先藏起来。 */
    private final android.os.Handler ONLINE_H = new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable ONLINE_TICK = new Runnable() {
        @Override
        public void run() {
            try {
                updateOnlineChip();
            } catch (Throwable ignored) {
            }
            ONLINE_H.postDelayed(this, 3000L);
        }
    };

    private void updateOnlineChip() {
        // 2.30.435：顶条固定只写在线人数 / 累计使用，永远不被「N 个应用有新版本」顶掉；
        // 更新数只留在快捷入口「更新」角标上（statUpd）。
        TextView v = findViewById(R.id.tipText);
        if (v == null) return;
        TextView go = findViewById(R.id.tipGo);
        if (go != null && go.getVisibility() != View.GONE) {
            go.setText("");
            go.setVisibility(View.GONE);
        }
        int o = Presence.online();
        int t = Presence.total();
        String s = (o >= 0 ? "当前在线 " + o + " 人" : "当前在线 …")
                + "  ·  " + (t >= 0 ? "累计使用 " + t + " 人" : "累计使用 …");
        if (!s.equals(v.getText().toString())) v.setText(s);
    }

    private void refreshHomeSub() {
        // 2.30.212：副行固定是「地区 · 温度区间」，由 applySky 写；
        // 天气提示/AI 问候改写到独立那张 weatherTip 卡，两者不再抢同一行。
        String head = TextUtils.isEmpty(aiGreet) ? Sky.tip(this) : aiGreet;
        TextView tipV = findViewById(R.id.weatherTip);
        if (tipV != null && !TextUtils.isEmpty(head)) {
            tipV.setText(head);
            tipV.setBackground(Ui.subtle(this, 12f));
            tipV.setVisibility(View.VISIBLE);
        }
        // 2.30.435：顶条不再写「↑ N 个应用有新版本 / 去更新」公告，固定只显示在线人数。
        TextView tipGo = findViewById(R.id.tipGo);
        if (tipGo != null) {
            tipGo.setText("");
            tipGo.setVisibility(View.GONE);
        }
        updateOnlineChip();
        // 2.30.435：关注列表逐条 Detect（包管理器查询 + 版本比较）搬到后台线程，
        // 原来在 onCreate/onResume 主线程跑，关注多了直接拖慢首帧和点开面板。
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                int upd = 0;
                try {
                    java.util.List<Follows.Item> list = Follows.all(app);
                    for (Follows.Item it : list) {
                        try {
                            String remote = Ver.strip(it.remote());
                            Detect.Result r = Detect.of(app, it.repo(), it, "");
                            if (r != null && r.exists() && !TextUtils.isEmpty(remote)
                                    && Ver.cmp(remote, r.ver) > 0) upd++;
                        } catch (Throwable ignored) {
                        }
                    }
                } catch (Throwable ignored) {
                }
                final int fUpd = upd;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing() || isDestroyed()) return;
                        statUpd = fUpd;
                        updateOnlineChip();
                        applyQuickBadges();
                        refreshIntroLine();
                    }
                });
            }
        }, "home-sub").start();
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

    /** 2.30.202：快捷入口的格子序号 / 角标身份 tag，用来事后补数字。 */
    private static final int QUICK_TILE_TAG = 0x7f0f0201;
    private static final String QUICK_BADGE_TAG = "qbadge";

    /**
     * 2.30.202：补齐 / 刷新快捷入口的数量角标。
     *
     * <p>上一版把取数写进了 buildQuickEntries()，但它是 onCreate 早期跑的，
     * 那时 refreshHomeSub() 还没算完「可更新」，statUpd 恒为 0，结果角标一个都画不出来。
     * 现在数字统一在这里取，refreshHomeSub() 末尾调一次即可。
     */
    private void applyQuickBadges() {
        LinearLayout row = findViewById(R.id.quickBox);
        if (row == null || row.getChildCount() == 0) return;

        int dl = 0;
        try {
            java.util.List<Task> tl = DownloadEngine.get(this).getTasks();
            if (tl != null) {
                for (Task t : tl) {
                    if (t.status == Task.RUNNING || t.status == Task.QUEUED) dl++;
                }
            }
        } catch (Throwable ignored) {
        }

        for (int i = 0; i < row.getChildCount(); i++) {
            View tile = row.getChildAt(i);
            if (!(tile instanceof ViewGroup)) continue;
            Object t0 = tile.getTag(QUICK_TILE_TAG);
            if (!(t0 instanceof Integer)) continue;
            int idx = (Integer) t0;
            View ico = ((ViewGroup) tile).getChildAt(0);   // 图标那层 FrameLayout
            if (!(ico instanceof ViewGroup)) continue;
            ViewGroup ig = (ViewGroup) ico;

            // 先摘掉旧角标，避免刷新时叠两层
            for (int k = ig.getChildCount() - 1; k >= 0; k--) {
                View c = ig.getChildAt(k);
                if (QUICK_BADGE_TAG.equals(c.getTag())) ig.removeViewAt(k);
            }

            int n = idx == 0 ? dl : (idx == 1 ? statUpd : 0);
            if (n <= 0) continue;

            // 2.30.213：角标照方案D —— 实心粉圆、白字、无渐变，挂在图标层右上角外侧
            TextView bt = new TextView(this);
            bt.setTag(QUICK_BADGE_TAG);
            bt.setText(n > 99 ? "99+" : String.valueOf(n));
            bt.setTextSize(9.5f);
            bt.setTextColor(0xFFFFFFFF);
            bt.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            bt.setGravity(Gravity.CENTER);
            bt.setIncludeFontPadding(false);
            bt.setMinWidth(dp(16));
            bt.setMinimumWidth(dp(16));
            bt.setMinHeight(dp(16));
            bt.setMinimumHeight(dp(16));
            bt.setBackground(Ui.solid(this, 99f, ACCENT()));
            bt.setPadding(dp(3), 0, dp(3), 0);
            android.widget.FrameLayout.LayoutParams blp =
                    new android.widget.FrameLayout.LayoutParams(-2, -2);
            blp.gravity = Gravity.TOP | Gravity.END;
            blp.topMargin = dp(-7);
            blp.rightMargin = dp(-4);
            ig.addView(bt, blp);
        }
    }

    /**
     * 2.30.213：快捷入口照方案D —— 三格等宽、34dp 高、11dp 圆角白卡，
     * 「图标 + 文字」横排居中（原来是图标在上文字在下的竖排），角标挂在图标右上角外侧。
     */
    private void buildQuickEntries() {
        LinearLayout row = findViewById(R.id.quickBox);
        if (row == null || row.getChildCount() > 0) return;
        // 三格 —— 下载任务 / 更新 / 日志。「关注」「消息」撤掉：底部 tab 上本来就有。
        int[] iconRes = {R.drawable.ic_download, R.drawable.ic_refresh,
                R.drawable.ic_settings};
        String[] labels = {"下载任务", "更新", "日志"};
        final Runnable[] acts = new Runnable[]{
                new Runnable() { public void run() { openDownloads(); } },
                new Runnable() { public void run() { openPanel(HomePanel.TAB_FOLLOW); } },
                new Runnable() { public void run() {
                    startActivity(new android.content.Intent(MainActivity.this, LogActivity.class)); } }
        };
        // 2.30.348：净化时整块被 applyPurify 收起，这里一律建满 3 格，关净化重建即回来
        int count = 3;
        for (int i = 0; i < count; i++) {
            final Runnable act = acts[i];
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.HORIZONTAL);
            tile.setGravity(Gravity.CENTER);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, dp(34), 1f);
            tlp.rightMargin = dp(i == count - 1 ? 0 : 8);
            tile.setLayoutParams(tlp);
            tile.setBackground(bentoCard(11f, Ui.isDark(this) ? 0xFF1B2027 : 0xFFFFFFFF));
            tile.setClipChildren(false);
            tile.setClipToPadding(false);
            tile.setTag(QUICK_TILE_TAG, i);   // applyQuickBadges 认领
            Anim.press(tile, 0.96f);

            ImageView ic = new ImageView(this);
            ic.setImageResource(iconRes[i]);
            ic.setColorFilter(ACCENT());
            ic.setBackground(null);
            ic.setPadding(0, 0, 0, 0);
            int side = dp(17);
            android.widget.FrameLayout ico = new android.widget.FrameLayout(this);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
            ico.setLayoutParams(ilp);
            ico.setClipChildren(false);
            ico.setClipToPadding(false);
            ico.addView(ic, new android.widget.FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
            tile.addView(ico);

            TextView lb = new TextView(this);
            lb.setText(labels[i]);
            lb.setTextSize(11f);
            lb.setTextColor(Ui.col(this, R.color.ink_note));
            lb.setTypeface(null, Typeface.BOLD);
            lb.setGravity(Gravity.CENTER);
            lb.setIncludeFontPadding(false);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-2, -2);
            llp.leftMargin = dp(5);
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
        applyQuickBadges();
    }

    /** 右侧独立 54dp 圆形搜索按钮（悬浮在导航胶囊右边）。 */
    /** 首屏进场：插画 / 标题 / 胶囊 / 入口卡依次浮上来，比「啪一下全出来」精致很多。 */
    private void enterAnimation() {
        // 2.30.153：吸顶带里这几行（时间 / 副标题 / 版本 chip / 搜索框）和分类条**不再做进场淡入**。
        // 它们是常驻元素，进场动画被打断（切页、面板滑出、窗口失焦）就永久停在 alpha 0，
        // 页面表现就是「顶部整块空白」，而且不报错、点得动。收益远小于风险，直接给终态。
        View[] hold = new View[]{
                findViewById(R.id.title),
                findViewById(R.id.subtitle),
                findViewById(R.id.verChip),
                findViewById(R.id.searchInput),
                findViewById(R.id.catScroll)
        };
        for (View v : hold) {
            if (v == null) continue;
            v.animate().cancel();
            v.setAlpha(1f);
            v.setTranslationY(0f);
        }
        if (navBar != null) {
            // 2.30.267：入场不再动 alpha —— 切深浅色会 recreate，这套动画若在 setStartDelay(220)
            // 期间被 HomePanel 换父/取消，alpha 就冻在 0，底栏整条变透明，点一下重绘才回来。
            // 只保留位移，退场半透明一律不给。
            navBar.setAlpha(1f);
            navBar.setTranslationY(dp(28));
            navBar.animate().translationY(0f).setStartDelay(220)
                    .setDuration(Anim.MID).start();
            // 2.30.228：壳和图标是一套，入场得一起抬起来，不然会出现「图标滑进一个已经坐好的壳」
            if (dockBg != null) {
                dockBg.setAlpha(1f);
                dockBg.setTranslationY(dp(28));
                dockBg.animate().translationY(0f).setStartDelay(220)
                        .setDuration(Anim.MID).start();
            }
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
    /**
     * 2.30.130：商店页的自动刷新已按用户要求取消 —— 每 20 秒静默换一批，
     * 正在看列表的时候内容自己跳，很烦。现在只在手动点「换一批」/切分类/下拉时拉数据。
     * 这里保留空实现，只为把 onResume 里可能残留的旧调度 removeCallbacks 掉。
     */
    private final Runnable autoSwap = new Runnable() {
        @Override
        public void run() {
            // 不再自排，也不再拉数据
        }
    };

    private static final long AUTO_MS = 20 * 1000L;


    private void updateClock() {
        java.util.Date now = new java.util.Date();
        // 2.30.198：Hero 里那块日期跟着一起走，跨零点自己翻
        View hc = findViewById(R.id.heroCol);
        if (hc instanceof android.view.ViewGroup) {
            View cd = ((android.view.ViewGroup) hc).findViewWithTag("clockDate");
            if (cd instanceof TextView) {
                ((TextView) cd).setText(new java.text.SimpleDateFormat("M月d日 EEEE",
                        java.util.Locale.CHINA).format(now));
            }
        }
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
        // 2.30.369：改走统一输入弹窗（原来是系统白框 + 裸 EditText）
        MenuSheet.input(this, "设置天气城市", "城市名", Prefs.city(this), "保存",
                new MenuSheet.TextCb() {
                    @Override
                    public void onText(String city) {
                        if (city == null || city.isEmpty()) return;
                        Prefs.setCity(MainActivity.this, city);
                        weatherChip.setText("天气加载中…");
                        loadWeather(true);
                    }
                });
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
        // 2.30.201：历史搜索跟着搜索焦点走，首屏不占那一行
        if (searchInput != null) {
            searchInput.setOnFocusChangeListener(new View.OnFocusChangeListener() {
                @Override
                public void onFocusChange(View v, boolean hasFocus) {
                    searchFocused = hasFocus;
                    applyHistoryVis();
                }
            });
        }
        storeLabel = findViewById(R.id.storeLabel);
        storeLabel.setTextSize(12f);
        storeLabel.setTextColor(Ui.col(this, R.color.ink_group));
        storeLabel.getPaint().setFakeBoldText(true);
        storeLabel.setLetterSpacing(0.06f);
        storeHint = findViewById(R.id.storeHint);
        repoList = findViewById(R.id.repoList);
        // 2.30.203：列表卡外角 24dp -> 16dp。只给这一个 View 换底，不动 bg_glass_card ——
        // 那个 drawable 还被设置页 / 消息卡 / 关注卡共用，全局改圆角会连带改到别的页。
        // 2.30.207：容器不再画底 —— 每行自己是一张 14dp 小卡（见 StoreAdapter.rowCard）。
        if (repoList != null) repoList.setBackground(null);
        // 滚动期间的掉帧单独统计（滚动往往只有 1~2 秒，摊进全局 5 秒窗口会被稀释）
        if (repoList != null) ScrollWatch.attach(repoList, "MainActivity");
        if (useRv && homeList != null) ScrollWatch.attach(homeList, "MainActivity");

        // 2 号图：搜索框是白玻璃胶囊，左侧图标在 XML 里，这里只留输入本身
        // 2.30.212：底色改成 Ui.subtle —— 白底 + 1dp accent 细边，换了主题边色自己跟着走
        //（原来写死在 bg_search_field 的 #D9FFFFFF 里，主题一换就只剩一片白）
        View searchField = findViewById(R.id.searchField);
        if (searchField != null) {
            // 2.30.213：方案D 的搜索框 —— 白底 + 1.5dp 粉边 + 14dp 圆角（原来是 999 全圆胶囊）
            android.graphics.drawable.GradientDrawable sf =
                    new android.graphics.drawable.GradientDrawable();
            sf.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            sf.setCornerRadius(dp(14f));
            sf.setColor(Ui.isDark(this) ? 0xFF191D24 : 0xFFFFFFFF);
            sf.setStroke(dp(1.5f), Ui.withAlpha(ACCENT(), Ui.isDark(this) ? 0x4D : 0x33));
            searchField.setBackground(sf);
        }
        searchInput.setBackground(null);
        searchInput.setPadding(0, 0, 0, 0);
        TextView searchBtnV = findViewById(R.id.searchBtn);
        // 2.30.224：搜索钮照稿 —— 30dp、10dp 圆角、accent 渐变，中间一枚白箭头「→」（原来是框里一枚放大镜）
        searchBtnV.setText("→");
        searchBtnV.setTextSize(14f);
        searchBtnV.setTextColor(0xFFFFFFFF);
        searchBtnV.setTypeface(null, Typeface.BOLD);
        android.graphics.drawable.GradientDrawable sCircle =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        new int[]{Theme.accentFrom(this), Theme.accentTo(this)});
        sCircle.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        sCircle.setCornerRadius(dp(10f));
        searchBtnV.setBackground(sCircle);
        searchBtnV.setMinWidth(0);
        searchBtnV.setMinimumWidth(0);
        searchBtnV.setGravity(Gravity.CENTER);
        // 「换一批」：降成描边 —— 原来跟分类 chip 同高同款，分不清哪个换数据哪个筛数据
        TextView refreshV = findViewById(R.id.btnRefresh);
        // 2.30.200：描边在淡紫卡上跟底色几乎同色，看不出是描边。改成纯文字 —— 无底无框，
        // 跟下面有底的分类 chip 形成明确区别：一个换数据，一个筛数据。
        refreshV.setBackground(null);
        refreshV.setText("↻");   // 2.30.207：并进分区头以后只留图标，26dp 圆形钮
        refreshV.setTextColor(Theme.accent(this));
        refreshV.setTextSize(11.5f);
        refreshV.setTypeface(null, Typeface.NORMAL);
        // 2.30.459：2.30.419 改 26dp 图标钮时 XML 里留了 visibility="gone"，全仓没人再把它设回 VISIBLE
        // ——「换一批」入口自 2.30.419 起一直不显示，提示文案「点换一批重试」全落空。这里补回显隐与无障碍名。
        refreshV.setVisibility(View.VISIBLE);
        refreshV.setContentDescription("换一批");
        refreshV.setClickable(true);
        // 快捷入口卡底色压一档，跟下面的列表玻璃卡拉开距离
        // 2.30.207：快捷入口去掉外围玻璃卡 —— 整页原本是「Hero 白 → 快捷紫卡 → 列表大卡」
        // 三层叠块，中间那层最碍眼。裸四格之后 Hero 的留白和列表连成一片。
        View quickV = findViewById(R.id.quickBox);
        if (quickV != null) quickV.setBackground(null);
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
        if (storeTitle != null) {
            // 2.30.201：标题从 14.5sp「发现开源应用」收成 13sp「发现」
            storeTitle.setTextSize(14f);
            storeTitle.setLetterSpacing(0f);
            storeTitle.setTypeface(null, Typeface.BOLD);
        }

        sortEntry = findViewById(R.id.sortEntry);
        // 2.30.201：排序入口从分类行摘下，挪到标题行右侧 —— 分类行只留分类，不再一行塞三样
        if (sortEntry != null && storeTitle != null) {
            View oldParent = (View) sortEntry.getParent();
            if (oldParent instanceof LinearLayout) {
                ((LinearLayout) oldParent).removeView(sortEntry);
            }
            View secRow = (View) storeTitle.getParent();
            if (secRow instanceof LinearLayout) {
                LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
                slp.leftMargin = dp(4);
                ((LinearLayout) secRow).addView(sortEntry, slp);
            }
        }
        if (sortEntry != null) {
            // 2.30.224：排序入口照稿 —— 12sp 紫字、浅紫胶囊底（#EFEAFF + #DDD3FF 边），点开底部抽屉
            sortEntry.setTextSize(12f);
            sortEntry.setGravity(Gravity.CENTER);
            sortEntry.setPadding(dp(9), 0, dp(9), 0);
            android.graphics.drawable.GradientDrawable sbg =
                    new android.graphics.drawable.GradientDrawable();
            sbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            sbg.setCornerRadius(dp(99));
            sbg.setColor(Ui.isDark(this) ? 0x33FFFFFF : 0xFFEFEAFF);
            sbg.setStroke(Math.max(1, dp(1)), Ui.isDark(this) ? 0x4DFFFFFF : 0xFFDDD3FF);
            sortEntry.setBackground(sbg);
            sortEntry.setTextColor(Ui.isDark(this) ? 0xFFBFAEFF : 0xFF6C4DFF);
            sortEntry.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    SortSheet.show(MainActivity.this, recSort, new SortSheet.Callback() {
                        @Override
                        public void onPick(String mode) {
                            if (mode == null || mode.isEmpty()) return;
                            recSort = mode;
                            Prefs.setRecSort(MainActivity.this, recSort);
                            syncSortEntry();
                            recRound = 0;
                            // 2.30.49：先把手里这批按新口径本地重排、立刻上屏，再静默拉新一批覆盖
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
        // 2.30.207：这处原来会再设一次大卡底（盖掉上面 setupStore 的贴图）。拆卡后容器必须保持透明。
        if (repoList != null) repoList.setBackground(null);
        storeAdapter = new StoreAdapter(this, shownRepos, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(Repo repo) {
                RepoSheet.open(MainActivity.this, repo, new RepoSheet.OnStart() {
                    @Override
                    public void onStart(Asset a, Task t) {
                        // 2.30.421：这里是「软件内下载」建完任务后的页面跳转。startActivity 与
                        // post 里的滚动都可能抛（Activity 已 finishing / 布局未就绪），兜住。
                        try {
                            openDownloads();
                        } catch (Throwable e) {
                            try {
                                com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH,
                                        "dl.inapp.open", "打开下载页抛异常（已兜住）", e);
                            } catch (Throwable ignored) {
                            }
                        }
                        try {
                            pageHost().post(new Runnable() {
                                @Override
                                public void run() {
                                    try {
                                        pageBottom();
                                    } catch (Throwable ignored) {
                                    }
                                }
                            });
                        } catch (Throwable ignored) {
                        }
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

        // 2.30.213：右侧可收起侧签（方案D 那个贴在右缘的小耳朵）。
        // 左边圆角、右边贴屏边，点一下把 Bento 双卡 + 更新条收起来，再点放回来。
        final TextView sideV = findViewById(R.id.sideTab);
        if (sideV != null) {
            android.graphics.drawable.GradientDrawable sg =
                    new android.graphics.drawable.GradientDrawable();
            sg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            sg.setCornerRadii(new float[]{dp(12f), dp(12f), 0f, 0f, 0f, 0f, dp(12f), dp(12f)});
            sg.setColor(Ui.isDark(this) ? 0xFF171A20 : 0xFFFFFFFF);
            sg.setStroke(dp(1f), Ui.withAlpha(ACCENT(), Ui.isDark(this) ? 0x4D : 0x33));
            sideV.setBackground(sg);
            sideV.setTextColor(ACCENT());
            final View bentoRowV = findViewById(R.id.heroRow);
            final View tipStripRef = findViewById(R.id.tipStrip);
            sideV.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (bentoRowV == null) return;
                    boolean shown = bentoRowV.getVisibility() == View.VISIBLE;
                    bentoRowV.setVisibility(shown ? View.GONE : View.VISIBLE);
                    if (tipStripRef != null) {
                        // 2.30.348：净化开着时侧签也不许把提示条放回来
                        tipStripRef.setVisibility(shown || Prefs.purify(MainActivity.this)
                                ? View.GONE : View.VISIBLE);
                    }
                    sideV.setText(shown ? "\u203A" : "\u2039");
                }
            });
        }
    }

    /** 建分类栏：全部 / Root / Xposed / 系统工具 / 下载 / 文件 / 影音 / 开发 / 隐私 / 效率 / 游戏 / 其他。 */
    private void buildCatRow() {
        LinearLayout row = findViewById(R.id.catRow);
        if (row == null) return;
        row.removeAllViews();
        catChips.clear();
        // 2.30.213：两个分类并成方案D 那种「一体分段控件」—— 外层一枚 #F5E8EE 圆胶囊，
        // 内部两段无间隙，选中段是实心 accent。原来是两个各自带底的独立 chip。
        row.setPadding(dp(3), dp(3), dp(3), dp(3));
        row.setBackground(Ui.solid(this, 99f,
                Ui.isDark(this) ? Ui.withAlpha(ACCENT(), 0x24)
                        : Theme.mix(0xFFFFFFFF, ACCENT(), 0.14f)));
        int padH = dp(9);
        // 只保留「全部」：其它归类都收起来，列表不再被分类拆碎
        for (final String cat : new String[]{"全部", "热门仓库"}) {
            final TextView chip = new TextView(this);
            chip.setText(cat);
            chip.setTextSize(11f);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(padH, 0, padH, 0);
            chip.setIncludeFontPadding(false);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, dp(23));
            lp.rightMargin = dp(0);   // 分段控件内两段之间不留缝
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

        // 2.30.224：三枚胶囊照稿统一走同一块筛选抽屉（时间范围宫格 / 交流语言宫格 / 编程语言列表），
        // 不再各弹一个系统单选白框。口径仍是原来的 trendSince / trendLang / trendSpoken。
        View.OnClickListener openFilter = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                FilterSheet.show(MainActivity.this, trendSince, trendLang, trendSpoken,
                        new FilterSheet.Callback() {
                            @Override
                            public void onApply(String since, String lang, String spoken) {
                                trendSince = since == null || since.isEmpty() ? "weekly" : since;
                                trendLang = lang == null ? "" : lang;
                                trendSpoken = spoken == null ? "" : spoken;
                                syncTrendChips();
                                loadTrending();
                            }
                        });
            }
        };
        trendChipSince = trendChip("今天", openFilter);
        trendChipLang = trendChip("语言", openFilter);
        trendChipSpoken = trendChip("交流语言", openFilter);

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
        return langSlug0(label);
    }

    /** 2.30.224：语言名 → slug。筛选抽屉（{@link FilterSheet}）要用同一套口径，抽成静态复用。 */
    static String langSlug0(String label) {
        if (label == null || label.equals("全部")) return "";
        if (label.equals("C++")) return "c++";
        if (label.equals("C#")) return "csharp";
        return label.toLowerCase(java.util.Locale.US);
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
        // 2.30.224：胶囊文案照稿 —— 没筛就是「编程语言 ▾」，筛了才挂具体语言
        trendChipLang.setText(trendLang.isEmpty() ? "编程语言 ▾"
                : "编程语言 · " + langLabel() + " ▾");
        trendChipSpoken.setText(trendSpoken.isEmpty() ? "交流语言 ▾"
                : "交流语言 · " + spokenLabel() + " ▾");
        styleTiny(trendChipSince, 1);
        styleTiny(trendChipLang, trendLang.isEmpty() ? 0 : 2);
        styleTiny(trendChipSpoken, trendSpoken.isEmpty() ? 0 : 2);
    }

    /**
     * 2.30.224：筛选胶囊三态 —— 0 常规（白底淡边灰字）/ 1 主选（紫底白字）/ 2 已筛（浅紫底紫字）。
     */
    private void styleTiny(TextView v, int state) {
        if (v == null) return;
        boolean dark = Ui.isDark(this);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(99));
        if (state == 1) {
            g.setColor(ACCENT());
            v.setTextColor(Color.WHITE);
        } else if (state == 2) {
            g.setColor(dark ? 0x33FFFFFF : 0xFFEFEAFF);
            g.setStroke(Math.max(1, dp(1)), dark ? 0x4DFFFFFF : 0xFFD5C8FF);
            v.setTextColor(dark ? 0xFFBFAEFF : 0xFF6C4DFF);
        } else {
            g.setColor(dark ? 0xFF1B2027 : 0xFFFFFFFF);
            g.setStroke(Math.max(1, dp(1)), dark ? 0x33FFFFFF : 0xFFE5DFF7);
            v.setTextColor(dark ? 0xFFCBC4DE : 0xFF5F577C);
        }
        v.setBackground(g);
    }

    /** 通用选择器：一列选项，点一下就回去。 */
    // ==============================================================
    // 2.30.227 底部弹层组件：照新稿做「拖柄 + 大标题 + 副行 + ✕ ｜ 滚动内容 ｜ 双按钮页脚」
    // 屏 1 内存详情 / 屏 2 下载任务 / 屏 3 线程选择器 / 屏 4 存储目录 全走这一套
    // ==============================================================

    private static final String TAG_SHEET_BODY = "sheetBody2";
    private static final String TAG_SHEET_FOOT = "sheetFooter2";

    /**
     * 2.30.444：设置页子页弹层统一成标准居中大圆角白卡（CenterSheet：324dp、24dp 圆角、白→#F9FBFF、
     * 把手 + 16sp 粗体标题 + 26dp 圆形 ✕、压暗 0.42、160ms 轻弹）。内部滚动、页脚按钮；
     * tall=true 固定占可用高度 82%（内存详情 / 存储与缓存），否则按内容自适应并封顶 56%。
     */
    private Dialog sheetPage(String title, String sub, boolean tall) {
        final Dialog d = new SheetDialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);

        final LinearLayout root = CenterSheet.card(this, d, title, sub);

        final ScrollView sc = new ScrollView(this);
        sc.setClipToPadding(false);
        sc.setVerticalScrollBarEnabled(false);
        sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        final LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(0, dp(4), 0, dp(4));
        body.setTag(TAG_SHEET_BODY);
        sc.addView(body);
        root.addView(sc, tall
                ? new LinearLayout.LayoutParams(-1, 0, 1f)
                : new LinearLayout.LayoutParams(-1, -2));

        LinearLayout foot = new LinearLayout(this);
        foot.setOrientation(LinearLayout.HORIZONTAL);
        foot.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = dp(10);
        foot.setTag(TAG_SHEET_FOOT);
        root.addView(foot, flp);

        root.setLayoutParams(new ViewGroup.LayoutParams(-1, tall ? -1 : -2));
        d.setContentView(root, new ViewGroup.LayoutParams(-1, tall ? -1 : -2));
        CenterSheet.prepare(this, d, root, tall ? (int) (Ui.usableHeight(this) * 0.82f) : 0);

        if (!tall) {
            final int maxH = Math.min(dp(360), (int) (Ui.usableHeight(this) * 0.56f));
            body.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    int want = Math.min(Math.max(1, b - t), maxH);
                    ViewGroup.LayoutParams slp = sc.getLayoutParams();
                    if (slp.height != want) {
                        slp.height = want;
                        sc.setLayoutParams(slp);
                        CenterSheet.reapply(MainActivity.this, d);
                    }
                }
            });
        }
        return d;
    }

    private LinearLayout sheetBodyOf(Dialog d) {
        View v = d.getWindow() == null ? null
                : d.getWindow().getDecorView().findViewWithTag(TAG_SHEET_BODY);
        return v instanceof LinearLayout ? (LinearLayout) v : new LinearLayout(this);
    }

    private LinearLayout sheetFootOf(Dialog d) {
        View v = d.getWindow() == null ? null
                : d.getWindow().getDecorView().findViewWithTag(TAG_SHEET_FOOT);
        return v instanceof LinearLayout ? (LinearLayout) v : new LinearLayout(this);
    }

    /** 页脚按钮（2.30.444 对齐居中白卡体系）：40dp 圆角 13，主按钮主题渐变白字，次按钮 #F1F5F9/#475569。 */
    private TextView sheetBtn(LinearLayout foot, String text, boolean primary, final Runnable click) {
        final boolean dark = Ui.isDark(this);
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(13.5f);
        t.setGravity(Gravity.CENTER);
        t.setSingleLine(true);
        t.setIncludeFontPadding(false);
        t.getPaint().setFakeBoldText(true);
        float radius = dp(13);
        if (primary) {
            android.graphics.drawable.GradientDrawable gg =
                    new android.graphics.drawable.GradientDrawable(
                            android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                            new int[]{0xFF3B82F6, 0xFF2563EB});
            gg.setCornerRadius(radius);
            t.setBackground(gg);
            t.setTextColor(0xFFFFFFFF);
            Ui.elev(t, 4);
        } else {
            android.graphics.drawable.GradientDrawable gg =
                    new android.graphics.drawable.GradientDrawable();
            gg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            gg.setCornerRadius(radius);
            gg.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
            t.setBackground(gg);
            t.setTextColor(dark ? 0xFFA8B3C4 : 0xFF475569);
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(40), primary ? 1.4f : 1f);
        if (foot.getChildCount() > 0) lp.leftMargin = dp(9);
        foot.addView(t, lp);
        Anim.press(t, 0.98f);
        if (click != null) {
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    click.run();
                }
            });
        }
        return t;
    }

    /** 屏 1 用的小组卡：浅紫底、16dp 圆角、1px 淡紫边，卡内左右收 12dp。 */
    private LinearLayout metricGroup(LinearLayout body, String label) {
        final boolean dark = Ui.isDark(this);
        TextView h = new TextView(this);
        h.setText(label);
        h.setTextSize(12f);
        h.setIncludeFontPadding(false);
        h.getPaint().setFakeBoldText(true);
        h.setTextColor(dark ? 0xFF9A93AE : 0xFF7B7394);
        h.setPadding(dp(2), dp(2), dp(2), 0);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = dp(14);
        hlp.bottomMargin = dp(6);
        body.addView(h, hlp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(16));
        g.setColor(dark ? 0xFF221E30 : 0xFFFAF9FF);
        g.setStroke(Math.max(1, dp(1)), dark ? 0xFF322C46 : 0xFFECE7FC);
        card.setBackground(g);
        card.setPadding(dp(12), dp(2), dp(12), dp(2));
        body.addView(card, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    /** 屏 2 的四格统计块：34dp 图标 + 17sp 大数 + 11sp 键名，浅紫底 15dp 圆角。 */
    private View statTile(String emoji, String tone, String num, String key) {
        final boolean dark = Ui.isDark(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(15));
        g.setColor(dark ? 0xFF221E30 : 0xFFFAF9FF);
        g.setStroke(Math.max(1, dp(1)), dark ? 0xFF322C46 : 0xFFECE7FC);
        box.setBackground(g);
        box.setPadding(dp(12), dp(11), dp(12), dp(11));

        int[] ic = settingsIconColors(tone);
        TextView ico = new TextView(this);
        ico.setText(emoji);
        ico.setTextSize(15f);
        ico.setGravity(Gravity.CENTER);
        ico.setIncludeFontPadding(false);
        ico.getPaint().setFakeBoldText(true);
        android.graphics.drawable.GradientDrawable ig =
                new android.graphics.drawable.GradientDrawable();
        ig.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        ig.setCornerRadius(dp(10));
        ig.setColor(ic[0]);
        ico.setBackground(ig);
        ico.setTextColor(ic[1]);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(34), dp(34));
        ilp.rightMargin = dp(10);
        box.addView(ico, ilp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        box.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView n = new TextView(this);
        n.setText(num);
        n.setTextSize(17f);
        n.setIncludeFontPadding(false);
        n.getPaint().setFakeBoldText(true);
        n.setTextColor(dark ? 0xFFF2EFFA : 0xFF1B1630);
        col.addView(n);

        TextView k = new TextView(this);
        k.setText(key);
        k.setTextSize(11f);
        k.setIncludeFontPadding(false);
        k.getPaint().setFakeBoldText(true);
        k.setTextColor(dark ? 0xFF9A93AE : 0xFF817996);
        k.setPadding(0, dp(3), 0, 0);
        col.addView(k);
        return box;
    }

    /** 屏 2 的动作卡：图标 + 标题 + 说明 + ›；danger 走浅红底红字。 */
    private View actionCard(LinearLayout parent, String emoji, String tone, String name, String desc,
                            boolean danger, final Runnable click) {
        final boolean dark = Ui.isDark(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.HORIZONTAL);
        box.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(15));
        g.setColor(danger ? (dark ? 0xFF301A20 : 0xFFFFF8F9) : (dark ? 0xFF221E30 : 0xFFFAF9FF));
        g.setStroke(Math.max(1, dp(1)), danger ? (dark ? 0xFF5A2A34 : 0xFFFFE0E5)
                : (dark ? 0xFF322C46 : 0xFFECE7FC));
        box.setBackground(g);
        box.setPadding(dp(12), dp(11), dp(12), dp(11));

        int[] ic = settingsIconColors(danger ? "red" : tone);
        TextView ico = new TextView(this);
        ico.setText(emoji);
        ico.setTextSize(15f);
        ico.setGravity(Gravity.CENTER);
        ico.setIncludeFontPadding(false);
        ico.getPaint().setFakeBoldText(true);
        android.graphics.drawable.GradientDrawable ig =
                new android.graphics.drawable.GradientDrawable();
        ig.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        ig.setCornerRadius(dp(10));
        ig.setColor(ic[0]);
        ico.setBackground(ig);
        ico.setTextColor(ic[1]);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(34), dp(34));
        ilp.rightMargin = dp(11);
        box.addView(ico, ilp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        box.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView n = new TextView(this);
        n.setText(name);
        n.setTextSize(14f);
        n.setIncludeFontPadding(false);
        n.getPaint().setFakeBoldText(true);
        n.setTextColor(danger ? (dark ? 0xFFFF8B99 : 0xFFD63349) : (dark ? 0xFFF2EFFA : 0xFF1B1630));
        col.addView(n);

        TextView ds = new TextView(this);
        ds.setText(desc);
        ds.setTextSize(11.5f);
        ds.setIncludeFontPadding(false);
        ds.setTextColor(dark ? 0xFF9A93AE : 0xFF817996);
        ds.setLineSpacing(dp(2), 1.38f);
        ds.setPadding(0, dp(2), 0, 0);
        col.addView(ds);

        TextView chev = new TextView(this);
        chev.setText("›");
        chev.setTextSize(16f);
        chev.setIncludeFontPadding(false);
        chev.setTextColor(dark ? 0xFF8A83A0 : 0xFFA79EC2);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = dp(8);
        box.addView(chev, clp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(8);
        parent.addView(box, lp);
        Anim.press(box, 0.99f);
        if (click != null) {
            box.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    click.run();
                }
            });
        }
        return box;
    }

    /** 屏 4 的目录卡：图标 + 名字 + 说明 + 「打开」，底下一整行等宽路径 + 「复制」。 */
    private View dirCard(LinearLayout parent, String emoji, String tone, String name, String desc,
                         final File dir) {
        final boolean dark = Ui.isDark(this);
        final String path = dir.getAbsolutePath();
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(16));
        g.setColor(dark ? 0xFF221E30 : 0xFFFAF9FF);
        g.setStroke(Math.max(1, dp(1)), dark ? 0xFF322C46 : 0xFFECE7FC);
        box.setBackground(g);
        box.setPadding(dp(12), dp(12), dp(12), dp(12));

        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        box.addView(top, new LinearLayout.LayoutParams(-1, -2));

        int[] ic = settingsIconColors(tone);
        TextView ico = new TextView(this);
        ico.setText(emoji);
        ico.setTextSize(15f);
        ico.setGravity(Gravity.CENTER);
        ico.setIncludeFontPadding(false);
        ico.getPaint().setFakeBoldText(true);
        android.graphics.drawable.GradientDrawable ig =
                new android.graphics.drawable.GradientDrawable();
        ig.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        ig.setCornerRadius(dp(10));
        ig.setColor(ic[0]);
        ico.setBackground(ig);
        ico.setTextColor(ic[1]);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(34), dp(34));
        ilp.rightMargin = dp(10);
        top.addView(ico, ilp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        top.addView(col, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView n = new TextView(this);
        n.setText(name);
        n.setTextSize(14f);
        n.setIncludeFontPadding(false);
        n.getPaint().setFakeBoldText(true);
        n.setTextColor(dark ? 0xFFF2EFFA : 0xFF1B1630);
        col.addView(n);

        TextView ds = new TextView(this);
        ds.setText(desc);
        ds.setTextSize(11.5f);
        ds.setIncludeFontPadding(false);
        ds.setTextColor(dark ? 0xFF9A93AE : 0xFF817996);
        ds.setPadding(0, dp(1), 0, 0);
        col.addView(ds);

        final TextView open = new TextView(this);
        open.setText("打开");
        open.setTextSize(11.5f);
        open.setGravity(Gravity.CENTER);
        open.setIncludeFontPadding(false);
        open.getPaint().setFakeBoldText(true);
        open.setTextColor(dark ? 0xFFBFAEFF : 0xFF6C4DFF);
        android.graphics.drawable.GradientDrawable og =
                new android.graphics.drawable.GradientDrawable();
        og.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        og.setCornerRadius(dp(99));
        og.setColor(dark ? 0xFF2C2444 : 0xFFEFEAFF);
        og.setStroke(Math.max(1, dp(1)), dark ? 0xFF4A3E72 : 0xFFDDD3FF);
        open.setBackground(og);
        open.setPadding(dp(10), 0, dp(10), 0);
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-2, dp(28));
        olp.leftMargin = dp(8);
        top.addView(open, olp);
        Anim.press(open, 0.96f);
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

        // 路径行：独立一整行，长路径换行不挤压名字
        LinearLayout pathRow = new LinearLayout(this);
        pathRow.setOrientation(LinearLayout.HORIZONTAL);
        pathRow.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable pg =
                new android.graphics.drawable.GradientDrawable();
        pg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        pg.setCornerRadius(dp(10));
        pg.setColor(dark ? 0xFF1E1A2A : 0xFFF3F0FC);
        pg.setStroke(Math.max(1, dp(1)), dark ? 0xFF322C46 : 0xFFE6DFFA);
        pathRow.setBackground(pg);
        pathRow.setPadding(dp(9), dp(7), dp(9), dp(7));
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.topMargin = dp(8);
        box.addView(pathRow, plp);

        TextView pt = new TextView(this);
        pt.setText(path);
        pt.setTextSize(11f);
        pt.setIncludeFontPadding(false);
        pt.setTypeface(android.graphics.Typeface.MONOSPACE);
        pt.setTextColor(dark ? 0xFFC9C2DC : 0xFF554E71);
        pt.setLineSpacing(dp(2), 1.38f);
        pathRow.addView(pt, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView copy = new TextView(this);
        copy.setText("复制");
        copy.setTextSize(10.5f);
        copy.setIncludeFontPadding(false);
        copy.getPaint().setFakeBoldText(true);
        copy.setTextColor(dark ? 0xFFBFAEFF : 0xFF6C4DFF);
        copy.setPadding(dp(8), dp(2), 0, dp(2));
        pathRow.addView(copy, new LinearLayout.LayoutParams(-2, -2));
        Anim.press(copy, 0.96f);
        copy.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                copyToClipboard(path);
                toast("路径已复制");
            }
        });

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        parent.addView(box, lp);
        return box;
    }

    /** 段内小标题 12sp 800 灰紫。 */
    private TextView secLabel(LinearLayout parent, String text) {
        final boolean dark = Ui.isDark(this);
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12f);
        t.setIncludeFontPadding(false);
        t.getPaint().setFakeBoldText(true);
        t.setTextColor(dark ? 0xFF9A93AE : 0xFF7B7394);
        t.setPadding(dp(2), dp(2), dp(2), dp(6));
        parent.addView(t);
        return t;
    }

    /**
     * 三格分段选择（颜色模式用）：42dp 高、13dp 圆角，选中浅紫底 + 紫边 + 紫字 + 打勾。
     */
    private LinearLayout segOpts(LinearLayout parent, String[] labels, int cur, final Pick cb) {
        final boolean dark = Ui.isDark(this);
        LinearLayout row = new LinearLayout(this);
        row.setOrientation(LinearLayout.HORIZONTAL);
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            boolean on = i == cur;
            TextView t = new TextView(this);
            t.setText(on ? "✓ " + labels[i] : labels[i]);
            t.setTextSize(13f);
            t.setGravity(Gravity.CENTER);
            t.setIncludeFontPadding(false);
            t.getPaint().setFakeBoldText(true);
            android.graphics.drawable.GradientDrawable g =
                    new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setCornerRadius(dp(13));
            g.setColor(on ? (dark ? 0xFF2C2444 : 0xFFEFEAFF)
                    : (dark ? 0xFF221E30 : 0xFFFAF9FF));
            g.setStroke(on ? dp(1.5f) : dp(1.5f), on ? 0xFF7C5CFF
                    : (dark ? 0xFF322C46 : 0xFFEAE4FA));
            t.setBackground(g);
            t.setTextColor(on ? (dark ? 0xFFBFAEFF : 0xFF6C4DFF)
                    : (dark ? 0xFFC9C2DC : 0xFF4D4568));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, dp(42), 1f);
            if (i > 0) lp.leftMargin = dp(7);
            row.addView(t, lp);
            Anim.press(t, 0.97f);
            t.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (cb != null) cb.on(labels[idx]);
                }
            });
        }
        return row;
    }

    /**
     * 线程宫格：4 列、44dp 高、12dp 圆角；推荐档绿边绿字、顶上挂一枚「推荐」角标，选中紫 + ✓。
     */
    private void gridOpts(LinearLayout parent, int[] vals, int cur, boolean[] reco, final Pick cb) {
        final boolean dark = Ui.isDark(this);
        int rows = (vals.length + 3) / 4;
        for (int r = 0; r < rows; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = r == 0 ? dp(7) : dp(7);
            parent.addView(row, rlp);
            for (int c = 0; c < 4; c++) {
                int i = r * 4 + c;
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, dp(44), 1f);
                if (c > 0) clp.leftMargin = dp(7);
                if (i >= vals.length) {
                    row.addView(new View(this), clp);
                    continue;
                }
                final int v = vals[i];
                final boolean on = v == cur;
                final boolean isReco = reco != null && i < reco.length && reco[i];
                // 外层 FrameLayout：为了把「推荐」角标顶到格子上沿
                android.widget.FrameLayout cell = new android.widget.FrameLayout(this);
                TextView t = new TextView(this);
                t.setText(on ? v + " ✓" : String.valueOf(v));
                t.setTextSize(13.5f);
                t.setGravity(Gravity.CENTER);
                t.setIncludeFontPadding(false);
                t.getPaint().setFakeBoldText(true);
                android.graphics.drawable.GradientDrawable g =
                        new android.graphics.drawable.GradientDrawable();
                g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
                g.setCornerRadius(dp(12));
                int bgC, bdC, txC;
                if (on) {
                    bgC = dark ? 0xFF2C2444 : 0xFFEFEAFF;
                    bdC = 0xFF7C5CFF;
                    txC = dark ? 0xFFBFAEFF : 0xFF6C4DFF;
                } else if (isReco) {
                    bgC = dark ? 0xFF1D3B2A : 0xFFF3FBF6;
                    bdC = dark ? 0xFF3E7A58 : 0xFFBFEAD0;
                    txC = dark ? 0xFF5CD69A : 0xFF16864A;
                } else {
                    bgC = dark ? 0xFF221E30 : 0xFFFAF9FF;
                    bdC = dark ? 0xFF322C46 : 0xFFEAE4FA;
                    txC = dark ? 0xFFC9C2DC : 0xFF3D3658;
                }
                g.setColor(bgC);
                g.setStroke(dp(1.5f), bdC);
                t.setBackground(g);
                t.setTextColor(txC);
                cell.addView(t, new android.widget.FrameLayout.LayoutParams(-1, -1));
                if (isReco && !on) {
                    TextView tag = new TextView(this);
                    tag.setText("推荐");
                    tag.setTextSize(8.5f);
                    tag.setIncludeFontPadding(false);
                    tag.setGravity(Gravity.CENTER);
                    tag.getPaint().setFakeBoldText(true);
                    tag.setTextColor(0xFFFFFFFF);
                    tag.setBackground(Ui.solid(this, 4f, 0xFF20B15A));
                    tag.setPadding(dp(4), dp(1), dp(4), dp(1));
                    android.widget.FrameLayout.LayoutParams tg =
                            new android.widget.FrameLayout.LayoutParams(-2, -2);
                    tg.gravity = Gravity.TOP | Gravity.END;
                    tg.topMargin = -dp(7);
                    tg.rightMargin = dp(4);
                    cell.addView(tag, tg);
                }
                Anim.press(cell, 0.97f);
                cell.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v2) {
                        if (cb != null) cb.on(String.valueOf(v));
                    }
                });
                row.addView(cell, clp);
            }
        }
    }

    /** 提示条：浅紫底 12dp 圆角、12sp 灰紫文字。 */
    private TextView tipBox(LinearLayout parent, String text) {
        final boolean dark = Ui.isDark(this);
        TextView t = new TextView(this);
        t.setText(text);
        t.setTextSize(12f);
        t.setTextColor(dark ? 0xFFB9B2CC : 0xFF5F577C);
        t.setLineSpacing(dp(2), 1.45f);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(12));
        g.setColor(dark ? 0xFF221E30 : 0xFFF7F5FF);
        g.setStroke(Math.max(1, dp(1)), dark ? 0xFF322C46 : 0xFFE6DFFA);
        t.setBackground(g);
        t.setPadding(dp(11), dp(9), dp(11), dp(9));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(10);
        parent.addView(t, lp);
        return t;
    }

    /** 颜色模式当前落在第几格：0 跟随系统 / 1 浅色 / 2 深色。 */
    private int darkModeIndex() {
        if (Prefs.followDark(this)) return 0;
        return Prefs.dark(this) ? 2 : 1;
    }

    /** 应用颜色模式：跟随时按系统 uiMode 落一次，手动则钉死。 */
    private void applyDarkChoice(String v) {
        if ("跟随系统".equals(v)) {
            Prefs.setFollowDark(this, true);
            boolean sys = (getResources().getConfiguration().uiMode
                    & android.content.res.Configuration.UI_MODE_NIGHT_MASK)
                    == android.content.res.Configuration.UI_MODE_NIGHT_YES;
            Prefs.setDark(this, sys);
        } else {
            Prefs.setFollowDark(this, false);
            Prefs.setDark(this, "深色".equals(v));
        }
        Ui.bars(this, Prefs.dark(this));
        recreate();
    }

    /** 屏 3：下载线程选择器（顺序 1/2/4/6/8/12/16/24/32，推荐 4/6/8），顺带一枚颜色模式分段。 */
    private void pickThreads() {
        final Dialog d = sheetPage("下载线程", "4–8 更稳 · 16 起更快，代理站可能限流", false);
        final LinearLayout body = sheetBodyOf(d);
        final int cur = Prefs.threads(this);
        final int[] vals = {1, 2, 4, 6, 8, 12, 16, 24, 32};
        final boolean[] reco = {false, false, true, true, true, false, false, false, false};
        final int[] picked = {cur};

        final LinearLayout foot = sheetFootOf(d);
        sheetBtn(foot, "取消", false, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        });
        final TextView apply = sheetBtn(foot, "应用 " + cur + " 线程", true, new Runnable() {
            @Override
            public void run() {
                boolean changed = picked[0] != cur;
                if (changed) {
                    Prefs.setThreads(MainActivity.this, picked[0]);
                    toast("已设为 " + picked[0] + " 线程（下个任务生效）");
                }
                d.dismiss();
                // 2.30.468：原来只写 Prefs，设置页「下载线程」那行还挂着旧数字，退出重进才变
                if (changed) rebuildSettingsIfOpen();
            }
        });

        final Runnable[] paint = new Runnable[1];
        paint[0] = new Runnable() {
            @Override
            public void run() {
                body.removeAllViews();
                secLabel(body, "线程");
                gridOpts(body, vals, picked[0], reco, new Pick() {
                    @Override
                    public void on(String v) {
                        picked[0] = Integer.parseInt(v.trim());
                        paint[0].run();
                    }
                });
                tipBox(body, "当前策略：Wi-Fi、蜂窝都按 " + picked[0]
                        + " 线程封顶（引擎另有 32 / 16 的硬上限）；如遇代理站限流建议降到 4–8。");
                TextView lab = secLabel(body, "颜色模式（跟随系统深色开关）");
                LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
                llp.topMargin = dp(4);
                body.addView(new View(MainActivity.this), llp);   // 垫一点间距，别让标题贴住提示条
                segOpts(body, new String[]{"跟随系统", "浅色", "深色"}, darkModeIndex(), new Pick() {
                    @Override
                    public void on(String v) {
                        applyDarkChoice(v);
                    }
                });
                apply.setText("应用 " + picked[0] + " 线程");
            }
        };
        paint[0].run();
        Ui.showSafe(d);
    }

    /** 屏 3 下半：颜色模式单独一枚（跟随系统 / 浅色 / 深色）。 */
    private void pickDarkMode() {
        final Dialog d = sheetPage("颜色模式", "跟随系统的深色开关，切完立刻重建界面", false);
        final LinearLayout body = sheetBodyOf(d);
        secLabel(body, "选择");
        segOpts(body, new String[]{"跟随系统", "浅色", "深色"}, darkModeIndex(), new Pick() {
            @Override
            public void on(String v) {
                applyDarkChoice(v);
                d.dismiss();
            }
        });
        tipBox(body, "「跟随系统」看你手机设置的深色开关；「浅色 / 深色」是手动钉死。");
        LinearLayout foot = sheetFootOf(d);
        sheetBtn(foot, "关闭", false, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        });
        sheetBtn(foot, "完成", true, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        });
        Ui.showSafe(d);
    }

    /** 2.30.444：设置页里的单选弹窗统一成居中大圆角白卡（选项=15dp 卡片行，当前项蓝底打勾）。 */
    private void pick(String title, String[] options, String current, final Pick cb) {
        final Dialog d = new SheetDialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout card = CenterSheet.card(this, d, title, null);

        final ScrollView sc = new ScrollView(this);
        sc.setVerticalScrollBarEnabled(false);
        sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        for (final String o : options) {
            LinearLayout row = CenterSheet.optionRow(this, o, null, o.equals(current));
            row.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    d.dismiss();
                    if (cb != null) cb.on(o);
                }
            });
            col.addView(row);
        }
        sc.addView(col, new LinearLayout.LayoutParams(-1, -2));
        card.addView(sc, new LinearLayout.LayoutParams(-1, -2));

        TextView cancel = CenterSheet.ghostBtn(this, "取消");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, dp(40));
        clp.topMargin = dp(2);
        card.addView(cancel, clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        d.setContentView(card);
        CenterSheet.prepare(this, d, card, 0);
        final int maxH = Math.min(dp(360), (int) (Ui.usableHeight(this) * 0.56f));
        col.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                int want = Math.min(Math.max(1, b - t), maxH);
                ViewGroup.LayoutParams slp = sc.getLayoutParams();
                if (slp.height != want) {
                    slp.height = want;
                    sc.setLayoutParams(slp);
                    CenterSheet.reapply(MainActivity.this, d);
                }
            }
        });
        Ui.showSafe(d);
    }

    /**
     * 2.30.171：翻译引擎面板。照 GitApps 1.8.0.1 的两句原文做：
     * 「Translation engine (tap to move up, switch to start and stop)」=
     * 每行左边 ↑ 顶到最前、右边开关单条；
     * 「Keep at least one translation engine open」= 只剩一条时拒绝关闭并提示。
     */
    private void pickEngine(final SetRow statusRow) {
        final Dialog d = new SheetDialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.sheetBg(this, SheetKit.R));
        int p = dp(16);
        wrap.setPadding(p, dp(14), p, dp(8));

        TextView h = new TextView(this);
        h.setText("翻译引擎");
        h.setTextSize(14f);
        h.setTextColor(Ui.textPrimary(this));
        h.getPaint().setFakeBoldText(true);
        wrap.addView(h);

        TextView tip = new TextView(this);
        tip.setText("↑ 顶到最前 · 右侧单条开关。实际顺序还看成功率与耗时，中文优先国内通道。");
        tip.setTextSize(11f);
        tip.setTextColor(Ui.textSecondary(this));
        tip.setPadding(0, dp(3), 0, dp(8));
        wrap.addView(tip);

        ScrollView sc = new ScrollView(this);
        final LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        renderEngineRows(col, new Runnable() {
            @Override
            public void run() {
                if (statusRow != null) {
                    statusRow.value.setText(TrEngine.onCount(MainActivity.this) + " / "
                            + TrEngine.ALL.length + " 开启");
                }
            }
        });
        sc.addView(col);
        wrap.addView(sc, new LinearLayout.LayoutParams(-1, dp(360)));

        d.setContentView(wrap);
        CenterSheet.adoptWhite(this, d, wrap, 0);
        Ui.showSafe(d);
    }

    /** 引擎列表重绘：按实际生效顺序排，关掉的排在后面并显示灰色。 */
    private void renderEngineRows(final LinearLayout col, final Runnable onChange) {
        col.removeAllViews();
        java.util.List<String> shown = new java.util.ArrayList<>();
        for (String id : TrEngine.order(this, true)) shown.add(id);
        for (String id : TrEngine.ALL) if (!shown.contains(id)) shown.add(id);

        for (final String id : shown) {
            final boolean on = TrEngine.on(this, id);
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            row.setGravity(android.view.Gravity.CENTER_VERTICAL);
            row.setPadding(dp(6), dp(8), dp(6), dp(8));

            TextView up = new TextView(this);
            up.setText("↑");
            up.setTextSize(15f);
            up.setTextColor(on ? Ui.col(this, R.color.accent) : Ui.textTertiary(this));
            up.setPadding(dp(4), dp(2), dp(12), dp(2));
            up.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    TrEngine.moveTop(MainActivity.this, id);
                    renderEngineRows(col, onChange);
                    if (onChange != null) onChange.run();
                }
            });
            row.addView(up);

            LinearLayout mid = new LinearLayout(this);
            mid.setOrientation(LinearLayout.VERTICAL);
            TextView n = new TextView(this);
            n.setText(TrEngine.name(id) + statText(id));
            n.setTextSize(12.5f);
            n.setTextColor(on ? Ui.textPrimary(this) : Ui.textTertiary(this));
            TextView subv = new TextView(this);
            subv.setText(TrEngine.desc(id));
            subv.setTextSize(10.5f);
            subv.setTextColor(Ui.textTertiary(this));
            subv.setPadding(0, dp(2), 0, 0);
            mid.addView(n);
            mid.addView(subv);
            row.addView(mid, new LinearLayout.LayoutParams(0, -2, 1f));

            TextView sw = new TextView(this);
            sw.setText(on ? "已开" : "关闭");
            sw.setTextSize(11.5f);
            sw.setTextColor(on ? Ui.col(this, R.color.accent) : Ui.textTertiary(this));
            sw.setPadding(dp(10), dp(4), dp(6), dp(4));
            sw.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (on && TrEngine.onCount(MainActivity.this) <= 1) {
                        toast("至少留一条引擎");
                        return;
                    }
                    TrEngine.setOn(MainActivity.this, id, !on);
                    renderEngineRows(col, onChange);
                    if (onChange != null) onChange.run();
                }
            });
            row.addView(sw);
            col.addView(row);
        }
    }

    /** "· 92% / 780ms"，没测过就是空串（照 GitApps 的 translate_latency.json 口径）。 */
    private String statText(String id) {
        try {
            String s = Prefs.trStat(this, id);
            if (s == null || !s.contains(",")) return "";
            String[] p = s.split(",");
            return "  ·  " + p[0] + "% / " + p[1] + "ms";
        } catch (Throwable e) {
            return "";
        }
    }

    private void styleCats() {
        for (java.util.Map.Entry<String, TextView> e : catChips.entrySet()) {
            boolean on = e.getKey().equals(currentCat);
            TextView v = e.getValue();
            // 2.30.213：选中 = 实心 accent 胶囊（分段控件里那一段），未选 = 完全透明，靠外层的浅底托住
            v.setBackground(on ? Ui.solid(this, 99f, ACCENT()) : null);
            v.setTextColor(on ? Color.WHITE : Ui.textTertiary(this));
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
                        + (repos.isEmpty() ? " · 点右上角 ↻ 重试" : " · 先显示上表 " + shownRepos.size() + " 个"));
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
                storeTitle.setText("发现");
            } else {
                storeTitle.setText(currentCat == null || currentCat.isEmpty() ? "发现" : currentCat);
            }
        }
        if (sortEntry == null) return;
        sortEntry.setVisibility(isDiscoverCat(currentCat) ? View.VISIBLE : View.GONE);
        // 2.30.201：挪进标题行后位置紧，去掉「排序：」前缀，只留「推荐 ›」
        sortEntry.setText(Discover.sortShort(recSort) + " ⌄");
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
        // 2.30.435：首屏秒出 —— 上次同一排序的榜单存在本地，冷启动先贴上去再后台刷新，
        // 不再干等网络（原来最长 12s 才出内容）。
        if (reset && !silentNext && shownRepos.isEmpty()) {
            java.util.List<Repo> snap = readDiscoverSnap(recSort);
            if (snap != null && !snap.isEmpty()) {
                repos.clear();
                repos.addAll(snap);
                shownRepos.clear();
                shownRepos.addAll(snap);
                seen.clear();
                for (Repo r : snap) {
                    if (r != null && r.fullName != null) seen.add(r.fullName);
                }
                showRepos(true);
                showSkeleton(false);
                if (storeHint != null) storeHint.setText("先显示上次的，正在后台刷新…");
                silentNext = true;
                loadDiscover(reset);
                return;
            }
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
                // 2.30.163：这一批已经上屏 —— 按预加载档位把下一批打出去（照 GitApps 1.8 的
                // prefetch 机制）。放在 finishRec 之前：先让页面把数据贴上去，线程池紧接着去预热，
                // 用户看到的顺序是「内容先出、后台再跑」，不是反过来。
                try {
                    Preload.afterBoard(MainActivity.this, recSort, round, acc);
                } catch (Throwable ignored) {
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
        // 2.30.435：发现榜结果落盘，下次冷启动直接拿来先贴屏
        if (isDiscoverCat(currentCat) && !usedHot && !shownRepos.isEmpty()) {
            saveDiscoverSnap(recSort, new java.util.ArrayList<>(shownRepos));
        }
        logBatch(acc == null ? 0 : acc.size(), shownRepos.size());
        if (btnMore != null) {
            btnMore.setText("加载更多");
            // 2.30.459：空列表不再挂一颗「加载更多」（那会让人以为没数据也能翻页）；空态靠右上角 ↻ 重试
            btnMore.setVisibility(repos.size() < REC_MAX && !repos.isEmpty() ? View.VISIBLE : View.GONE);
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

    // ------------------------------------------------------------ 首页发现榜本地快照（2.30.435）

    private static final String DISCOVER_SNAP = "home_discover_snap.json";
    private static final long DISCOVER_SNAP_TTL = 24L * 3600L * 1000L;

    /** 读上次发现榜快照；排序口径不一致或超过 24 小时就当没有。 */
    private java.util.List<Repo> readDiscoverSnap(String sortMode) {
        try {
            java.io.File f = new java.io.File(getFilesDir(), DISCOVER_SNAP);
            if (!f.exists() || f.length() <= 0 || f.length() > 512 * 1024) return null;
            // minSdk 24：不用 java.nio.file.Files（API 26 才有），老老实实流读
            java.io.ByteArrayOutputStream bo = new java.io.ByteArrayOutputStream();
            java.io.FileInputStream fi = new java.io.FileInputStream(f);
            try {
                byte[] buf = new byte[8192];
                int n;
                while ((n = fi.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                    if (bo.size() > 512 * 1024) return null;
                }
            } finally {
                fi.close();
            }
            String body = new String(bo.toByteArray(), java.nio.charset.StandardCharsets.UTF_8);
            org.json.JSONObject root = new org.json.JSONObject(body);
            String mode = root.optString("sort", "");
            if (!sortMode.equals(mode)) return null;
            long at = root.optLong("at", 0);
            if (at <= 0 || System.currentTimeMillis() - at > DISCOVER_SNAP_TTL) return null;
            org.json.JSONArray arr = root.optJSONArray("repos");
            if (arr == null || arr.length() == 0) return null;
            java.util.List<Repo> out = new java.util.ArrayList<>();
            for (int i = 0; i < arr.length(); i++) {
                org.json.JSONObject o = arr.optJSONObject(i);
                if (o == null) continue;
                Repo r = new Repo();
                r.source = o.optString("source", Repo.GH);
                r.owner = o.optString("owner", "");
                r.name = o.optString("name", "");
                r.fullName = o.optString("fullName", "");
                r.desc = o.optString("desc", "");
                r.stars = o.optInt("stars", 0);
                r.todayStars = o.optInt("todayStars", 0);
                r.forks = o.optInt("forks", 0);
                r.downloads = o.optInt("downloads", -1);
                r.topics = o.optString("topics", "");
                r.category = o.optString("category", "");
                r.curated = o.optBoolean("curated", false);
                r.fork = o.optBoolean("fork", false);
                r.avatarUrl = o.optString("avatarUrl", "");
                r.lang = o.optString("lang", "");
                r.pushedAt = o.optLong("pushedAt", 0);
                r.createdAt = o.optLong("createdAt", 0);
                if (r.fullName == null || r.fullName.isEmpty()) continue;
                out.add(r);
            }
            return out;
        } catch (Throwable t) {
            return null;
        }
    }

    /** 写发现榜快照（后台线程，先写临时文件再改名，写一半断电不会留坏档）。 */
    private void saveDiscoverSnap(final String sortMode, final java.util.List<Repo> list) {
        if (list == null || list.size() < 6) return;
        final android.content.Context app = getApplicationContext();
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    org.json.JSONArray arr = new org.json.JSONArray();
                    int n = Math.min(list.size(), 40);
                    for (int i = 0; i < n; i++) {
                        Repo r = list.get(i);
                        if (r == null || r.fullName == null) continue;
                        org.json.JSONObject o = new org.json.JSONObject();
                        o.put("source", r.source == null ? Repo.GH : r.source);
                        o.put("owner", r.owner == null ? "" : r.owner);
                        o.put("name", r.name == null ? "" : r.name);
                        o.put("fullName", r.fullName);
                        o.put("desc", r.desc == null ? "" : r.desc);
                        o.put("stars", r.stars);
                        o.put("todayStars", r.todayStars);
                        o.put("forks", r.forks);
                        o.put("downloads", r.downloads);
                        o.put("topics", r.topics == null ? "" : r.topics);
                        o.put("category", r.category == null ? "" : r.category);
                        o.put("curated", r.curated);
                        o.put("fork", r.fork);
                        o.put("avatarUrl", r.avatarUrl == null ? "" : r.avatarUrl);
                        o.put("lang", r.lang == null ? "" : r.lang);
                        o.put("pushedAt", r.pushedAt);
                        o.put("createdAt", r.createdAt);
                        arr.put(o);
                    }
                    org.json.JSONObject root = new org.json.JSONObject();
                    root.put("sort", sortMode);
                    root.put("at", System.currentTimeMillis());
                    root.put("repos", arr);
                    java.io.File dir = app.getFilesDir();
                    java.io.File tmp = new java.io.File(dir, DISCOVER_SNAP + ".tmp");
                    java.io.File dst = new java.io.File(dir, DISCOVER_SNAP);
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp);
                    try {
                        fo.write(root.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
                        fo.getFD().sync();
                    } finally {
                        fo.close();
                    }
                    if (dst.exists()) dst.delete();
                    tmp.renameTo(dst);
                } catch (Throwable ignored) {
                }
            }
        }, "snap-save").start();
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
        busyPull(false);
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
                    // 2.30.371：热门缓存先上屏那条路是「缓存上屏 → silentNext=true → 再调一次 loadTrending」，
                    // 这里原本直接 return，没人收下拉刷新的胶囊 —— 在热门仓库下拉，胶囊会一直转，
                    // 要等 12 秒的 pullFuse 保险丝才被收掉。两个出口都补上收尾。
                    // 静默：内容没变就彻底不动（不 notify、不滚、不闪）
                    if (data == null || sameList(data)) {
                        if (pullActive) okPull(false, seenSize());
                        return;
                    }
                    repos.clear();
                    repos.addAll(data);
                    shownRepos.clear();
                    shownRepos.addAll(repos);
                    if (useRv) {
                        if (storeAdapter != null) storeAdapter.notifyDataSetChanged();
                    } else {
                        // 2.30.371：整块重铺也要换代号，旧一轮还在排队的逐帧 Runnable 不能接着塞
                        renderGen++;
                        rendering = false;
                        if (repoList != null) repoList.removeAllViews();
                        rowVHs.clear();
                        renderRows(0);
                    }
                    int todayS = 0;
                    for (Repo r : repos) todayS += r.todayStars;
                    storeHint.setText(trendHint(repos.size(), todayS));
                    // 2.30.371：内容变了而不是「没变」——统一走 okPull(true)，别写两套
                    if (pullActive) okPull(true, repos.size());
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
                    // 还取不到就退回「全部」的发现榜单，绝不让页面空着还报「已推荐」。
                    // 2.30.371：以前这里直接 loadRecommend(true)，而 currentCat 还是「热门仓库」，
                    // loadRecommend 第一行又把活儿派回 loadTrending —— 榜单一直为空时就是无限重试，
                    // 每轮还先白打两次 spoken / lang 放开请求。先把分类拨回「全部」再走。
                    currentCat = "全部";
                    styleCats();
                    syncSortEntry();
                    syncTrendChips();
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
            Repo a = data.get(i), b = shownRepos.get(i);
            if (a == null || b == null) return false;
            if (a.fullName == null ? b.fullName != null : !a.fullName.equals(b.fullName)) return false;
        }
        return true;
    }

    /** 当前列表里展示了几条（热门下拉刷新「内容没变」时给 okPull 回一个数）。 */
    private int seenSize() {
        return shownRepos == null ? 0 : shownRepos.size();
    }


    /**
     * 2.30.226：主题配色弹窗照稿重做 —— 两列六格，每格一枚渐变色条 + 名字（当前挂「当前」标签）
     * + 一句说明，选中那格整块变浅紫并打勾；底部一枚「🌙 切到深色外观」全宽钮。
     */
    private void showThemePicker() {
        final boolean dark = Ui.isDark(this);
        final int inkMain = dark ? 0xFFF2EFFA : 0xFF1B1630;
        final int inkSub = dark ? 0xFF9A93AE : 0xFF817996;

        final Dialog d = new SheetDialog(this);
        LinearLayout out = new LinearLayout(this);
        out.setOrientation(LinearLayout.VERTICAL);

        LinearLayout sheet = new LinearLayout(this);
        sheet.setOrientation(LinearLayout.VERTICAL);
        // 2.30.469：主题配色弹窗本身就是大圆角窗口，卡面/描边/把手同样取当前主题配色
        android.graphics.drawable.GradientDrawable sbg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{Theme.winTop(this), Theme.winBottom(this)});
        sbg.setCornerRadius(dp(24));
        sbg.setStroke(Math.max(1, dp(1)), Theme.winStroke(this));
        sheet.setBackground(sbg);
        sheet.setClipToOutline(true);
        Ui.elev(sheet, 10);
        sheet.setPadding(dp(16), dp(12), dp(16), dp(14));
        out.addView(sheet, new LinearLayout.LayoutParams(-1, -2));

        // 拖柄
        View handle = new View(this);
        android.graphics.drawable.GradientDrawable hg =
                new android.graphics.drawable.GradientDrawable();
        hg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        hg.setCornerRadius(dp(99));
        hg.setColor(Theme.winHandle(this));
        handle.setBackground(hg);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(dp(36), dp(4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = dp(12);
        sheet.addView(handle, hlp);

        // 标题行：主题配色 / 副行 + ✕
        LinearLayout head = new LinearLayout(this);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.TOP);
        LinearLayout.LayoutParams hdlp = new LinearLayout.LayoutParams(-1, -2);
        hdlp.bottomMargin = dp(12);
        sheet.addView(head, hdlp);

        LinearLayout hcol = new LinearLayout(this);
        hcol.setOrientation(LinearLayout.VERTICAL);
        head.addView(hcol, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView title = new TextView(this);
        title.setText("主题配色");
        title.setTextSize(16f);
        title.setIncludeFontPadding(false);
        title.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        title.getPaint().setFakeBoldText(true);
        hcol.addView(title);

        TextView sub = new TextView(this);
        sub.setText("整套换：背景极光、玻璃卡片、按钮渐变、强调色一起变");
        sub.setTextSize(11f);
        sub.setIncludeFontPadding(false);
        sub.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        sub.setPadding(0, dp(4), 0, 0);
        hcol.addView(sub);

        TextView x = new TextView(this);
        x.setText("✕");
        x.setTextSize(12f);
        x.setGravity(Gravity.CENTER);
        x.setIncludeFontPadding(false);
        x.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        x.setBackground(Ui.solid(this, 99f, Theme.winField(this)));
        head.addView(x, new LinearLayout.LayoutParams(dp(26), dp(26)));
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        // 两列网格：两行一组，用横排容器拼（不引 GridLayout 的 span 麻烦）
        final int cur = Theme.id(this);
        int pairs = (Theme.NAMES.length + 1) / 2;
        for (int k = 0; k < pairs; k++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.bottomMargin = dp(9);
            sheet.addView(row, rlp);
            for (int c = 0; c < 2; c++) {
                final int idx = k * 2 + c;
                LinearLayout.LayoutParams cellLp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (c == 0) cellLp.rightMargin = dp(9);
                if (idx >= Theme.NAMES.length) {
                    row.addView(new View(this), cellLp);   // 补空格，保持左对齐
                } else {
                    row.addView(themeCard(idx, idx == cur, inkMain, inkSub, dark, d), cellLp);
                }
            }
        }

        // 底部：切深色 / 切浅色
        TextView dk = new TextView(this);
        dk.setText(dark ? "切回浅色外观" : "🌙 切到深色外观");
        dk.setTextSize(14f);
        dk.setGravity(Gravity.CENTER);
        dk.setIncludeFontPadding(false);
        dk.getPaint().setFakeBoldText(true);
        dk.setTextColor(Theme.winSelInk(this));
        android.graphics.drawable.GradientDrawable dbg =
                new android.graphics.drawable.GradientDrawable();
        dbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        dbg.setCornerRadius(dp(14));
        dbg.setColor(Theme.winField(this));
        dbg.setStroke(Math.max(1, dp(1)), Theme.winFieldLine(this));
        dk.setBackground(dbg);
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, dp(44));
        dlp.topMargin = dp(5);
        sheet.addView(dk, dlp);
        Anim.press(dk, 0.98f);
        dk.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 2.30.468：手动切深浅色要把「跟随系统」解绑，否则颜色模式那行还写着跟随系统、
                // 下次系统切换又把手动选择盖掉
                Prefs.setFollowDark(MainActivity.this, false);
                Prefs.setDark(MainActivity.this, !Prefs.dark(MainActivity.this));
                d.dismiss();
                Ui.bars(MainActivity.this, Prefs.dark(MainActivity.this));
                recreate();
            }
        });

        out.removeAllViews();
        out.addView(sheet, new LinearLayout.LayoutParams(-1, -2));
        out.setLayoutParams(new ViewGroup.LayoutParams(-1, -2));
        d.setContentView(out, new LinearLayout.LayoutParams(-1, -2));
        CenterSheet.prepare(this, d, sheet, 0);
        Ui.showSafe(d);
    }

    /** 一格主题卡：渐变色条 + 名字（当前挂标签）+ 一句说明，选中整块浅紫 + 打勾。 */
    private View themeCard(final int idx, final boolean on, int inkMain, int inkSub,
                           boolean dark, final Dialog d) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(16));
        g.setColor(on ? Theme.winSelBg(this) : Theme.winField(this));
        g.setStroke(on ? dp(1.5f) : Math.max(1, dp(1)), on ? Theme.winSelLine(this)
                : Theme.winFieldLine(this));
        card.setBackground(g);
        card.setPadding(dp(10), dp(10), dp(10), dp(10));
        Anim.press(card, 0.98f);

        // 色条行：左边一枚 42×22 渐变胶囊，选中右边打勾
        LinearLayout swRow = new LinearLayout(this);
        swRow.setOrientation(LinearLayout.HORIZONTAL);
        swRow.setGravity(Gravity.CENTER_VERTICAL);
        card.addView(swRow, new LinearLayout.LayoutParams(-1, -2));

        int[] c = Theme.preview(idx);
        View sw = new View(this);
        sw.setBackground(Ui.gradient(this, 99f, c[0], c[1]));
        swRow.addView(sw, new LinearLayout.LayoutParams(dp(42), dp(22)));

        TextView ok = new TextView(this);
        ok.setText(on ? "✓" : "");
        ok.setTextSize(15f);
        ok.setIncludeFontPadding(false);
        ok.setGravity(Gravity.END);
        ok.getPaint().setFakeBoldText(true);
        ok.setTextColor(Theme.winSelInk(this));
        swRow.addView(ok, new LinearLayout.LayoutParams(0, -2, 1f));

        // 名字行：名字 + 「当前」小标
        LinearLayout nmRow = new LinearLayout(this);
        nmRow.setOrientation(LinearLayout.HORIZONTAL);
        nmRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = dp(7);
        card.addView(nmRow, nlp);

        TextView nm = new TextView(this);
        nm.setText(Theme.NAMES[idx]);
        nm.setTextSize(13.5f);
        nm.setIncludeFontPadding(false);
        nm.getPaint().setFakeBoldText(true);
        nm.setTextColor(on ? Theme.winSelInk(this) : inkMain);
        nmRow.addView(nm);

        if (on) {
            TextView tag = new TextView(this);
            tag.setText("当前");
            tag.setTextSize(9.5f);
            tag.setIncludeFontPadding(false);
            tag.setGravity(Gravity.CENTER);
            tag.getPaint().setFakeBoldText(true);
            tag.setTextColor(0xFFFFFFFF);
            tag.setBackground(Ui.solid(this, 99f, Theme.accent(this)));
            tag.setPadding(dp(5), dp(1), dp(5), dp(1));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            tlp.leftMargin = dp(5);
            nmRow.addView(tag, tlp);
        }

        TextView ds = new TextView(this);
        ds.setText(Theme.DESCS[idx]);
        ds.setTextSize(11f);
        ds.setIncludeFontPadding(false);
        ds.setTextColor(inkSub);
        ds.setLineSpacing(dp(2), 1.35f);
        ds.setPadding(0, dp(4), 0, 0);
        card.addView(ds);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (idx == Theme.id(MainActivity.this)) {
                    d.dismiss();
                    return;
                }
                Theme.set(MainActivity.this, idx);
                d.dismiss();
                Tip.show(MainActivity.this, "已切换到「" + Theme.NAMES[idx] + "」", true);
                recreate();
            }
        });
        return card;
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

    /**
     * 2.30.238：只把首页列表/滚动容器瞬时回顶，不碰顶边基线。
     *
     * <p>{@link #pageTop()} 里除了滚动还带 {@code resetContentTop() + alignContentTop()}，
     * 那两句会改 padding、触发 measure/layout。已经在商店页时点商店 tab 也会走一遍，
     * 页面上就是一帧的重排闪烁。这里只判断「到底滚没滚」，滚了才归位。
     */
    private void scrollToTopQuiet() {
        try {
            if (useRv && homeList != null) {
                if (homeList.getLayoutManager() instanceof androidx.recyclerview.widget.LinearLayoutManager) {
                    androidx.recyclerview.widget.LinearLayoutManager lm =
                            (androidx.recyclerview.widget.LinearLayoutManager) homeList.getLayoutManager();
                    if (lm.findFirstVisibleItemPosition() == 0) return;
                    lm.scrollToPositionWithOffset(0, 0);
                } else if (homeList.getScrollY() != 0) {
                    homeList.scrollToPosition(0);
                }
            } else if (scroll != null && scroll.getScrollY() != 0) {
                scroll.scrollTo(0, 0);
            }
            if (repoList != null && repoList.getScrollY() != 0) repoList.scrollTo(0, 0);
        } catch (Throwable ignored) {
        }
    }

    private void pageTop() {
        // 2.30.104：回商店先把首页内容复位。面板/设置页的淡出动画被中途打断时，
        // content 会停在 alpha<1 或 INVISIBLE，这时底下是空的，透出窗口底色就是那块「白」。
        // 2.30.150：复位只动 alpha / translation（属性动画，合成层解决，不触发 measure/layout），
        // 这一句留在同步路径上，保证转场那一帧底下的内容已经是实心的。
        if (content != null) {
            content.animate().cancel();
            content.setAlpha(1f);
            content.setScaleX(1f);
            content.setScaleY(1f);
            content.setTranslationY(0f);
            // 2.30.160：不再在这里切可见性 —— 设置页现在垫了不透明实底，看得见/看不见由 alpha 决定，
            // 少一处 INVISIBLE 就少一条「某条路径没恢复 VISIBLE → 整页内容消失」的隐患。
            content.setVisibility(View.VISIBLE);
            if (settingsOpen()) content.setAlpha(0f);
        }
        // 2.30.150：滚动复位挪到下一帧，并且不再用 smoothScrollTo。
        // 原来点「商店」时同步掐 smoothScrollTo(0,0)：转场动画 + OverScroller 起转 + 列表重新铺行
        // 全挤在同一个 draw 周期里，实测商店 tab 首帧 draw 22ms（120Hz 上掉了 2~3 帧）。
        // 现在两件事分开：转场那一帧只做 alpha/translation，滚动等这一帧画完（post 到下一帧）再瞬时归位。
        // 瞬时 scrollTo 也不会再产生一串持续 requestLayout 的滚动动画。
        final View host = pageHost();
        if (host != null) {
            host.post(new Runnable() {
                @Override
                public void run() {
                    if (useRv && homeList != null) {
                        if (homeList.getLayoutManager() instanceof androidx.recyclerview.widget.LinearLayoutManager) {
                            ((androidx.recyclerview.widget.LinearLayoutManager) homeList.getLayoutManager())
                                    .scrollToPositionWithOffset(0, 0);
                        } else {
                            homeList.scrollToPosition(0);
                        }
                    } else if (scroll != null) {
                        scroll.scrollTo(0, 0);          // 瞬时归位，不再 smoothScrollTo
                    }
                    if (repoList != null) repoList.scrollTo(0, 0);
                    // 2.30.157：滚到顶之后复位顶边基线，再让下一帧从干净值做像素差校正
                    resetContentTop();
                    if (scroll != null) {
                        scroll.post(new Runnable() {
                            @Override
                            public void run() {
                                alignContentTop();
                            }
                        });
                    }
                }
            });
        }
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
            // 2.30.370：先掐掉上一轮的逐帧铺行（见 renderRows 的 gen 校验）。
            // 原来没有代号：连点两下「换一批」时，上一轮还排着队的 Runnable 会接着用它记下的
            // total / cursor 往下 addView，绑的却是已经被清空重填的 shownRepos —— 结果是重复行、
            // 漏行、rowVHs 与 shownRepos 对不上（重绑错位）。
            renderGen++;
            rendering = false;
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
        final int gen = renderGen;             // 2.30.370：本轮代号
        uiHandler.post(new Runnable() {
            private int cursor = from;

            @Override
            public void run() {
                if (gen != renderGen) return;  // 已经被换一批 / 复位顶掉：不许再往容器里塞
                if (repoList == null || isFinishing()) {
                    if (gen == renderGen) rendering = false;
                    return;
                }
                int n = 0;
                while (cursor < total && n < 8) {
                    try {
                        StoreAdapter.VH vh = storeAdapter.onCreateViewHolder(repoList, 0);
                        storeAdapter.onBindViewHolder(vh, cursor);
                        // 2.30.460：原来这里 new 一个新的 LinearLayout.LayoutParams，把 item_repo.xml 根节点上
                        // 的 layout_marginBottom=8dp 直接覆盖丢了 —— 首页资源列表每张卡之间 0 缝隙贴在一起，
                        // 跟「每行独立小卡 + 8dp 缝」的设计不符。沿用 inflate 出来的那副参数，只改宽高。
                        ViewGroup.LayoutParams rawLp = vh.itemView.getLayoutParams();
                        LinearLayout.LayoutParams rowLp = rawLp instanceof LinearLayout.LayoutParams
                                ? (LinearLayout.LayoutParams) rawLp
                                : new LinearLayout.LayoutParams(
                                        ViewGroup.LayoutParams.MATCH_PARENT,
                                        ViewGroup.LayoutParams.WRAP_CONTENT);
                        rowLp.width = ViewGroup.LayoutParams.MATCH_PARENT;
                        rowLp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                        repoList.addView(vh.itemView, rowLp);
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
                    if (gen == renderGen) rendering = false;
                }
            }
        });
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
            // 2.30.350：胶囊浮层 add 之后把底栏两层都抬上来（壳 elevation 9 / 图标条 10），否则壳被压住
            if (dockBg != null && dockBg.getParent() == root) root.bringChildToFront(dockBg);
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
                        // 2.30.149：只有「已经在顶部」且「当前没有在刷新」才接管手势。
                        // 原来 DOWN 一律 return false（走末尾），下游 UP/CANCEL 根本收不到，
                        // pulling 就永远停在 true —— 这就是「拉一次之后上下滑都当刷新」的根。
                        pulling = !pullActive && !gestureHost.canScrollVertically(-1);
                        return pulling;
                    case MotionEvent.ACTION_MOVE:
                        if (!pulling) return false;
                        float dy = e.getRawY() - downY;
                        // 2.30.149：手指改成上滑（dy < -4dp）就立刻把手势交还给列表。
                        // 原来接管之后所有 MOVE 都吞掉，人在顶部想往下翻内容时被卡住，看着像「页面卡死」。
                        if (dy < -dp(4)) {
                            pulling = false;
                            hidePull();
                            setPullAlpha(0f);
                            showSpin(false);
                            return false;
                        }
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
                        // dy 还在 -4~8dp 的小抖动区间：继续接管，保证下面的 UP 一定收到，
                        // 否则又会出现「pulling 停在 true」的老毛病
                        return true;
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        if (pulling) {
                            pulling = false;      // 2.30.149：无论触发不触发，抬手先复位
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
        // 2.30.371：列表底下那颗小转圈（busyPull(true) 开的）以前只在「这次没换到新的」早退分支里关，
        // 正常拿完一批从来没人关 —— 加载更多 / 换一批成功之后它就一直在列表最底下转。
        busyPull(false);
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
        busyPull(false);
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
        if (a > 0.02f) pullBar.animate().cancel();   // 2.30.149：正在淡出时又被拉动，先掐掉旧动画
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
        // 2.30.149：先同步把状态复位，再淡出。
        // 原来文案复位、scale 复位、GONE 三件事全挂在 onAnimationEnd 里 —— 动画一旦被打断
        // （再拉一次、切页、列表重建），回调不执行，胶囊就永久停在「正在刷新…」+ 半透明挂着，
        // 用户看到的就是「一直刷新、还挡着列表」。
        if (pullTip != null) {
            pullTip.setText("下拉刷新推荐");
            pullTip.setTextColor(Ui.col(this, R.color.accent));
        }
        pullBar.setScaleX(1f);
        pullBar.setScaleY(1f);
        pullBar.animate().cancel();
        pullBar.animate().alpha(0f).setDuration(160)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (pullBar != null) pullBar.setVisibility(View.GONE);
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
        // 2.30.201：可见性统一由 applyHistoryVis() 定，这里不再无条件 VISIBLE
        if (his.isEmpty()) { applyHistoryVis(); return; }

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
        // 2.30.201：但仍只在搜索态展开
        applyHistoryVis();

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

    /** 2.30.201：历史搜索只在搜索框有焦点时展开，首屏不占位置。 */
    private void applyHistoryVis() {
        if (historyScroll == null || historyRow == null) return;
        boolean has = historyRow.getChildCount() > 0;
        int want = (has && searchFocused) ? View.VISIBLE : View.GONE;
        if (historyScroll.getVisibility() == want) return;
        historyScroll.setVisibility(want);
        // 吸顶带高度变了，ScrollView 的 paddingTop 得跟着重算，否则列表顶上多一截空白
        final android.widget.ScrollView sv = scroll;
        if (stickyHead != null && sv != null) {
            stickyHead.post(new Runnable() {
                @Override
                public void run() {
                    int h = stickyHead.getHeight();
                    if (h > 0) {
                        sv.setPadding(sv.getPaddingLeft(), h - dp(8),
                                sv.getPaddingRight(), sv.getPaddingBottom());
                    }
                }
            });
        }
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
        // 2.30.201：搜完收焦点，历史 chips 跟着收回，不留在首屏
        if (searchInput != null) searchInput.clearFocus();
        searchFocused = false;
        applyHistoryVis();
        // 结果用浮窗展示，首页的推荐列表和滚动位置都保持不动
        // 2.30.298：改由透明宿主 SearchActivity 承载 —— 键盘策略写在 manifest 里才压得稳
        buildHistoryRow();
        try {
            startActivity(new android.content.Intent(this, SearchActivity.class)
                    .putExtra(SearchActivity.EXTRA_Q, q));
        } catch (Throwable t) {
            SearchSheet.open(this, q, new Runnable() {
                @Override
                public void run() {
                    buildHistoryRow();
                }
            });
        }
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
                            lp.bottomMargin = bars.bottom + dp(16);
                            navBar.setLayoutParams(lp);
                            syncDockLp();          // 2.30.234：壳跟着走，不再各算各的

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
        // 2.30.213：方案D 的 Dock —— 左右各 10dp、贴底、60dp 高（XML 定）、22dp 圆角
        // 2.30.228：稿的 Dock 是 300×62dp 居中悬浮、离底 16dp
        lp.bottomMargin = navigationBarHeight() + dp(16);
        if (liq) {
            // 2.30.78 照参考稿的长度：不铺满整屏，居中悬浮，胶囊宽度约 2/3 屏宽。
            // 参考稿 4 格 / 411dp 屏 / 占 67% → 每格 69dp；这里 5 格取 56dp，总宽 296dp ≈ 72%，长度观感一致。
            // 2.30.213：铺满（左右 10dp 由 lp 的 margin 给出），5 格等分
            lp.width = dp(330);
            lp.leftMargin = 0;
            lp.rightMargin = 0;
            if (lp instanceof android.widget.FrameLayout.LayoutParams) {
                ((android.widget.FrameLayout.LayoutParams) lp).gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            }
            navBar.setPadding(dp(9), 0, dp(9), 0);
            // 稿：6 格各 52dp 死宽，不吃 weight（52×6 + 9×2 = 330）
            int[] navIds = {R.id.navStore, R.id.navCat, R.id.navFollow, R.id.navMsg, R.id.navMe, R.id.navSettings};
            for (int id : navIds) {
                View it = findViewById(id);
                if (it == null || !(it.getLayoutParams() instanceof LinearLayout.LayoutParams)) continue;
                LinearLayout.LayoutParams ilp = (LinearLayout.LayoutParams) it.getLayoutParams();
                ilp.width = dp(52);
                ilp.weight = 0f;
                it.setLayoutParams(ilp);
            }
        } else {
            // 极光版：胶囊铺满，右边留出独立搜索圆钮的位置
            lp.leftMargin = dp(16);
            lp.rightMargin = dp(16 + 58 + 10);
        }
        navBar.setLayoutParams(lp);
        // 2.30.228：玻璃壳交给 DockView 自绘，navBar 自己透明（图标文字浮在壳上）
        navBar.setBackground(null);
        navBar.setClipToOutline(false);
        dockBg = (DockView) findViewById(R.id.dockBg);
        if (dockBg != null) {
            dockBg.setStyle(Prefs.navStyle(this));
            // 2.30.350：壳必须自带 elevation。设置页那层 host 是 4，壳一直是 0，
            // 于是进设置后壳被压在设置页实底下面 —— 真机就是「底栏玻璃背景消失，只剩图标和字浮着」。
            // 壳 9 < 图标条 10，内部层级（壳在字下）不变。
            dockBg.setElevation(dp(9));
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                // elevation 会带系统投影，这层壳自己画高光，不许系统再压一圈黑影
                dockBg.setOutlineSpotShadowColor(0x00000000);
                dockBg.setOutlineAmbientShadowColor(0x00000000);
            }
            // 2.30.234：壳不许自己算边距 —— 之前壳用 navigationBarHeight()+16dp、图标条用 insets 回调的
            // bars.bottom+10dp，首帧 inset 还是 0 时两套数字差 20 多 dp，真机上就是「壳顶空出一截、
            // 图标和文字掉到胶囊外面」，看着像底栏突然变高了。改成壳全量照抄图标条的几何。
            syncDockLp();
            dockBg.jumpTo(0);
        }

        ImageView iStore = findViewById(R.id.navStoreIcon);
        ImageView iCat = findViewById(R.id.navCatIcon);
        ImageView iFollow = findViewById(R.id.navFollowIcon);
        ImageView iMsg = findViewById(R.id.navMsgIcon);
        ImageView iSettings = findViewById(R.id.navSettingsIcon);
        ImageView iMe = findViewById(R.id.navMeIcon);
        // 2.30.55：GitHub 那格原来是一枚彩色头像式图标，和另外四个 1.8dp 描边图标不是一套，
        // 底栏看着就不齐。换成同规格的分支线图标（白描边，选中/未选中只改染色）。
        if (iMe != null) iMe.setImageResource(R.drawable.ic_dock_gh);
        if (iStore != null) iStore.setImageResource(R.drawable.ic_dock_store);
        TextView tStore = findViewById(R.id.navStoreText);
        TextView tCat = findViewById(R.id.navCatText);
        TextView tFollow = findViewById(R.id.navFollowText);
        TextView tMsg = findViewById(R.id.navMsgText);
        TextView tSettings = findViewById(R.id.navSettingsText);
        TextView tMe = findViewById(R.id.navMeText);

        // 2.30.231 照稿：彩色水晶（未选）/ 冰白水晶（选中），文字深墨压在透明玻璃片上
        boolean darkDock = Ui.isDark(this);
        int inactiveText = navIdleColor();
        int activeText = navActiveColor();
        findViewById(R.id.navStore).setBackground(null);
        View storeBarV = findViewById(R.id.navStoreBar);
        if (storeBarV != null) storeBarV.setVisibility(View.GONE);
        paintDockIcon(iStore, 0, true);
        iStore.setAlpha(1f);
        tStore.setTextColor(activeText);
        tStore.getPaint().setFakeBoldText(true);
        paintDockIcon(iCat, 1, false);
        paintDockIcon(iFollow, 2, false);
        paintDockIcon(iMsg, 3, false);
        paintDockIcon(iMe, 4, false);
        paintDockIcon(iSettings, 5, false);
        if (iCat != null) iCat.setAlpha(dockIconAlpha(false));
        if (tCat != null) tCat.setTextColor(inactiveText);
        iFollow.setAlpha(dockIconAlpha(false));
        iMsg.setAlpha(dockIconAlpha(false));
        iMe.setAlpha(dockIconAlpha(false));
        iSettings.setAlpha(dockIconAlpha(false));
        tSettings.setTextColor(inactiveText);
        tFollow.setTextColor(inactiveText);
        tMsg.setTextColor(inactiveText);
        tMe.setTextColor(inactiveText);

        // 每个导航项：点下去图标弹一下 + 页面用统一的转场动画过去
        findViewById(R.id.navStore).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "底部导航 · 商店");
                // 2.30.151：点商店这一下原来在同一帧里连做六件事 ——
                //   closeSettingsIfOpen + showStoreLayers + syncStoreLayers
                //   + Anim.bounce + panel.forceClose(GONE) + setNavTab + pageTop(滚动)
                // 其中 forceClose 的 setVisibility(GONE) 和 content 的 INVISIBLE→VISIBLE
                // 都会让底层整页重建 RenderNode，那一帧 draw 27~31ms（1231-0108 实测 27/29/31/32）。
                // 现在按「这一帧只动 alpha/translation，重建和滚动放下一帧」拆开：
                final HomePanel p0 = panel;
                final boolean hadPanel0 = p0 != null && (p0.isOpen() || p0.isShowing());
                // 2.30.238：本来就在商店页（没开面板、没开设置）→ 这一下只弹图标 + 静默回顶。
                // 以前照样跑 showStoreLayers + restoreStoreHead + pageTop，里面 resetContentTop /
                // alignContentTop 会改 padding 触发一次 measure/layout，整页重排，看着就是「点一下闪一下」。
                if (!hadPanel0 && !settingsOpen() && !settingsExiting
                        && navSel == HomePanel.TAB_STORE) {
                    bounceDockIcon((ImageView) findViewById(R.id.navStoreIcon), true);
                    scrollToTopQuiet();
                    return;
                }
                closeSettingsIfOpen();          // 设置页收起（只是它的 alpha，不涉及本页重绘）
                showStoreLayers();              // 首页 alpha → 1（属性，不重绘）
                setNavTab(HomePanel.TAB_STORE); // 高亮 + 商店层可见性收口（只改 alpha 与 4 个 text 颜色）
                final HomePanel p = panel;
                final boolean hadPanel = p != null && (p.isOpen() || p.isShowing());
                if (hadPanel) p.fadeAway();     // 面板：本帧只掉透明度
                // 下一帧（转场已过）：真摘面板 + 弹一下图标 + 滚动复位
                pageHost().post(new Runnable() {
                    @Override
                    public void run() {
                        if (hadPanel) p.forceClose();     // 这一帧只掉一个不可见层
                        bounceDockIcon((ImageView) findViewById(R.id.navStoreIcon), true);
                        pageTop();                        // 内部再 post 一帧做 scrollTo（不改 smoothScrollTo）
                    }
                });
            }
        });
        findViewById(R.id.navCat).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "底部导航 · 分类");
                openPanel(HomePanel.TAB_CAT);
                bounceDockIcon((ImageView) findViewById(R.id.navCatIcon), true);
            }
        });
        findViewById(R.id.navFollow).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "底部导航 · 关注");
                openPanel(HomePanel.TAB_FOLLOW);
                bounceDockIcon((ImageView) findViewById(R.id.navFollowIcon), true);
            }
        });
        findViewById(R.id.navMsg).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "底部导航 · 消息");
                openPanel(HomePanel.TAB_MSG);
                bounceDockIcon((ImageView) findViewById(R.id.navMsgIcon), true);
            }
        });
        findViewById(R.id.navMe).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openPanel(HomePanel.TAB_GH);
                bounceDockIcon((ImageView) findViewById(R.id.navMeIcon), true);
            }
        });
        findViewById(R.id.navSettings).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 2.30.244：这里原来先 closeSettingsIfOpen() 再 showSettings() ——
                // 已经在设置页时等于「先滑出去、再滑回来」，一进一出两个动画连着播，
                // 顺带把小G 那层气泡挤到商店页的坐标上，再点一次又挤回来，看着就是来回循环。
                // 已经在设置页就只弹一下图标，什么都不重建。
                if (settingsOpen()) {
                    bounceDockIcon((ImageView) findViewById(R.id.navSettingsIcon), true);
                    return;
                }
                showSettings();
                bounceDockIcon((ImageView) findViewById(R.id.navSettingsIcon), true);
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
        // 2.30.348：净化下底栏只留「商店 + 设置」——消息 / GitHub / 关注三格一起收
        int[] hide = {R.id.navMsg, R.id.navMe, R.id.navFollow, R.id.navCat};
        for (int id : hide) {
            View v = findViewById(id);
            if (v != null) v.setVisibility(on ? View.GONE : View.VISIBLE);
        }
        // 2.30.349：壳 / 格宽 / 玻璃透镜一起按可见格数重排。
        // 2.30.348 只改了 navBar 的宽度，DockView 里还按写死的 5 格算位置 ——
        // 一格 22dp、透镜 56dp，选中片当场画到壳外，看着就是「胶囊没底、图标压边」。
        applyDockSlots();
        // 2.30.55：左上角不再是品牌名，改成「时间 · 温度 天气」（IP 定位取城市，不需要定位权限）
        refreshSky();
        // 首页副信息（已关注/可更新/版本号）：净化时整行收掉，画面只剩标题和入口
        TextView sub = findViewById(R.id.subtitle);
        if (sub != null) sub.setVisibility(on ? View.GONE : View.VISIBLE);
        // 2.30.348：介绍类的东西一键收：软件介绍条 + 公告轮播（整个 noticeBox）、
        // 提示条、版本号小标、机器人入口 —— 净化要的是「搜、看、下」，不是一屏介绍
        View notice = findViewById(R.id.noticeBox);
        if (notice != null) notice.setVisibility(on ? View.GONE : View.VISIBLE);
        View tipStrip = findViewById(R.id.tipStrip);
        if (tipStrip != null) tipStrip.setVisibility(on ? View.GONE : View.VISIBLE);
        View verChip = findViewById(R.id.verChip);
        if (verChip != null) verChip.setVisibility(on ? View.GONE : View.VISIBLE);
        View bot = findViewById(R.id.botEntry);
        if (bot != null) bot.setVisibility(on ? View.GONE : View.VISIBLE);
        // 公告栏宠物（挂 root 那层，不在 noticeBox 里）：净化时一起收，关掉再放出来
        if (pet != null) pet.setVisibility(on ? View.GONE : View.VISIBLE);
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
        // 快捷入口整块：2.30.348 净化时整块不显示（原来留 2 格），关掉重建回 3 格
        LinearLayout quick = findViewById(R.id.quickBox);
        if (quick != null) {
            quick.setVisibility(on ? View.GONE : View.VISIBLE);
            quick.removeAllViews();
            if (!on) buildQuickEntries();
        }
        // 面板：开着被净化收掉的页（关注 / 消息 / GitHub）→ 当场收回商店，别留一张没入口的页
        if (panel != null) {
            if (on && (panel.tab() == HomePanel.TAB_FOLLOW || panel.tab() == HomePanel.TAB_MSG
                    || panel.tab() == HomePanel.TAB_GH || panel.tab() == HomePanel.TAB_CAT)) {
                panel.forceClose();
                showStoreLayers();
                setNavTab(HomePanel.TAB_STORE);
            }
            panel.applyPurify(on);
        }
    }

    /**
     * 2.30.349：底栏按「当前可见格数」重排 —— 格宽、胶囊宽、玻璃透镜三者必须同源。
     *
     * <p>净化下只剩商店 + 设置两格：每格 52dp、左右留 9dp，胶囊宽 122dp；
     * 正常 6 格：52×6 + 18 = 330dp（跟 setupNav 的口径一致）。
     * 同时把 DockView 的 slots 拨到同一数字，透镜按新格宽落位。
     */
    private void applyDockSlots() {
        final boolean pure = Prefs.purify(this);
        final int slots = pure ? 2 : 6;
        // 2.30.475：窄屏（320dp 级）330dp 胶囊会顶出屏幕；按可用宽算格宽，52dp 放得下就保持 52dp。
        int avail = getResources().getDisplayMetrics().widthPixels - dp(16);
        int maxBar = Math.min(dp(330), Math.max(dp(80), avail));
        int cell = Math.min(dp(52), Math.max(dp(34), (maxBar - dp(18)) / slots));
        if (navBar != null && navBar.getLayoutParams() instanceof ViewGroup.MarginLayoutParams) {
            ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) navBar.getLayoutParams();
            int want = cell * slots + dp(18);
            if (lp.width != want) {
                lp.width = want;
                navBar.setLayoutParams(lp);
            }
            navBar.setPadding(dp(9), 0, dp(9), 0);
        }
        int[] ids = {R.id.navStore, R.id.navCat, R.id.navFollow, R.id.navMsg, R.id.navMe, R.id.navSettings};
        for (int id : ids) {
            View it = findViewById(id);
            if (it == null || !(it.getLayoutParams() instanceof LinearLayout.LayoutParams)) continue;
            LinearLayout.LayoutParams ilp = (LinearLayout.LayoutParams) it.getLayoutParams();
            ilp.width = cell;
            ilp.weight = 0f;
            it.setLayoutParams(ilp);
        }
        if (dockBg != null) {
            dockBg.setSlots(slots);
            // 落位不播动画：格数刚变，旧坐标已经没意义
            // 2.30.359：navSel 为 -1（刚打开软件，还没选过）时原来写死 4 = 设置那一格，
            // 于是每次开软件底栏那枚选中片先蹲在「设置」上，页面其实还是商店 —— 改成落商店。
            // 2.30.475：设置页打开时 navSel 被清成 -1，净化开关一拨格数变了不能落商店，
            // 要落当前可见的设置格，否则显示设置页、透镜却蹲在商店。
            dockBg.jumpTo(dockVisibleIndex(settingsOpen() ? 5 : (navSel < 0 ? 0 : navSel)));
        }
        syncDockLp();
    }

    /**
     * 2.30.349：全局 nav 序号（0 商店 / 1 分类 / 2 关注 / 3 消息 / 4 GitHub / 5 设置，-1 = 无）→
     * 当前可见序列里的第几格。净化时可见序列是 [商店, 设置]，
     * 原来直接把 0..5 递给 DockView，透镜就跑到壳外去了。
     */
    private int dockVisibleIndex(int which) {
        if (!Prefs.purify(this)) return Math.max(0, Math.min(5, which < 0 ? 0 : which));
        return (which == 5) ? 1 : 0;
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
    // ================================================================ 2.30.162 外部入口

    /**
     * 已经开着的时候又收到新 intent（singleTop）：走同一套分发。
     * 不 setIntent 的话 onCreate 拿到的还是启动那一次的老 intent。
     */
    @Override
    protected void onNewIntent(android.content.Intent intent) {
        super.onNewIntent(intent);
        try {
            setIntent(intent);
        } catch (Throwable ignored) {
        }
        handleIntent(intent);
    }

    /**
     * 外部事件总入口（2.30.162）。
     *
     * <p>三条路：
     * <ol>
     *   <li>GitHub 链接（App Links 40 个域）→ 抠出 owner/repo，把商店搜索框填成它并搜；</li>
     *   <li>分享进来的文字（QQ/微信/浏览器「分享到」）→ 同样进搜索；</li>
     *   <li>分享进来的 APK → 拷到下载目录再用 FileProvider 交给系统安装器（我们不声明
     *       VIEW + apk，所以不会绕回自己）。</li>
     * </ol>
     * 全部包在 try 里：外部 intent 的字段千奇百怪，一条脏数据不能带走整个首页。
     */
    private void handleIntent(android.content.Intent it) {
        if (it == null) return;
        try {
            final String act = it.getAction();
            if (android.content.Intent.ACTION_PROCESS_TEXT.equals(act)) {
                CharSequence t = it.getCharSequenceExtra(android.content.Intent.EXTRA_PROCESS_TEXT);
                if (t != null && t.length() > 0) searchFromOutside(t.toString(), "process_text");
                return;
            }
            if (android.content.Intent.ACTION_SEND.equals(act)) {
                android.net.Uri stream = (android.net.Uri) it.getParcelableExtra(android.content.Intent.EXTRA_STREAM);
                if (stream != null) {
                    installFromOutside(stream);
                    return;
                }
                CharSequence txt = it.getCharSequenceExtra(android.content.Intent.EXTRA_TEXT);
                if (txt != null && txt.length() > 0) searchFromOutside(txt.toString(), "send_text");
                return;
            }
            if (android.content.Intent.ACTION_VIEW.equals(act)) {
                android.net.Uri u = it.getData();
                if (u == null) return;
                String sch = u.getScheme() == null ? "" : u.getScheme().toLowerCase(java.util.Locale.US);
                if ("content".equals(sch) || "file".equals(sch)) {
                    installFromOutside(u);
                } else if ("https".equals(sch) || "http".equals(sch)) {
                    String q = repoFromUrl(u);
                    if (q != null) {
                        // 拿到明确的 owner/repo：直接开仓库详情，比丢进搜索更贴近「点链接想看什么」
                        openRepoFromOutside(q);
                    } else {
                        searchFromOutside(u.toString(), "app_link");
                    }
                }
            }
        } catch (Throwable ignored) {
        }
    }

    /**
     * 从 GitHub 链接里抠 owner/repo：`/owner/repo/...` 取前两段。
     * 拿不准（路径只有一段、或者是 /settings /marketplace 这种站内页）就返回 null。
     */
    private String repoFromUrl(android.net.Uri u) {
        try {
            String host = u.getHost() == null ? "" : u.getHost().toLowerCase(java.util.Locale.US);
            if (!host.contains("github")) return null;
            java.util.List<String> seg = u.getPathSegments();
            if (seg == null || seg.size() < 2) return null;
            String owner = seg.get(0);
            String repo = seg.get(1);
            if (owner.isEmpty() || repo.isEmpty()) return null;
            // 这些是 GitHub 自己的站内页，不是仓库
            String o = owner.toLowerCase(java.util.Locale.US);
            if ("settings".equals(o) || "marketplace".equals(o) || "features".equals(o)
                    || "about".equals(o) || "pricing".equals(o) || "login".equals(o)
                    || "explore".equals(o) || "topics".equals(o) || "collections".equals(o)
                    || "sponsors".equals(o) || "notifications".equals(o) || "orgs".equals(o)) return null;
            return owner + "/" + repo;
        } catch (Throwable ignored) {
            return null;
        }
    }

    /**
     * 2.30.162：deep link 里解析出 owner/repo 时直接开仓库详情。
     * 不用搜索兜：GitHub 搜索对「owner/repo」这种词面命中不稳，用户点了链接却看到「没找到」比不接还差。
     */
    private void openRepoFromOutside(final String full) {
        com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.UX,
                "ext.entry", "GitHub 链接进站内仓库", new org.json.JSONObject() {{
                    try {
                        put("repo", full.length() > 60 ? full.substring(0, 60) : full);
                    } catch (Throwable ignored) {
                    }
                }});
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    openPanel(HomePanel.TAB_STORE);
                    RepoSheet.open(MainActivity.this, Repo.of(full, ""), null);
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /**
     * 把外面的文字变成一次站内搜索：切回商店 → 填搜索框 → 搜。
     * 只取第一行、去掉链接外壳（分享常带「【标题】 + URL」这种），太长的不搜。
     */
    private void searchFromOutside(final String raw, String from) {
        if (raw == null) return;
        String q = raw.trim();
        int nl = q.indexOf('\n');
        if (nl > 0) q = q.substring(0, nl).trim();
        // 纯链接：只留路径最后一段，免得整条 URL 当关键词
        if (q.startsWith("http") && q.length() > 60) {
            try {
                android.net.Uri u = android.net.Uri.parse(q);
                java.util.List<String> seg = u.getPathSegments();
                if (seg != null && !seg.isEmpty()) q = seg.get(seg.size() - 1);
            } catch (Throwable ignored) {
            }
        }
        if (q.length() > 80) q = q.substring(0, 80);
        if (q.isEmpty()) return;
        final String key = q;
        com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.UX,
                "ext.entry", "外部入口进搜索", new org.json.JSONObject() {{
                    try {
                        put("from", from);
                        put("q_len", key.length());
                    } catch (Throwable ignored) {
                    }
                }});
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                try {
                    openPanel(HomePanel.TAB_STORE);
                    searchInput.setText(key);
                    searchInput.setSelection(key.length());
                    doSearch();
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /**
     * 分享进来的 APK：拷到 app 私有下载目录 → FileProvider → 系统安装器。
     *
     * <p>为什么要拷：`content://` 是对方 App 的临时授权，安装器拿不到；`file://` 在
     * targetSdk 24+ 直接 FileUriExposed。只有我们自己的 FileProvider uri 两边都能读。
     * 不声明 VIEW + apk mime，是为了不被系统当成「安装器候选」绕回自己。
     */
    private void installFromOutside(final android.net.Uri src) {
        if (src == null) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                java.io.File out = null;
                try {
                    java.io.InputStream in = getContentResolver().openInputStream(src);
                    if (in == null) return;
                    java.io.File dir = getExternalFilesDir(android.os.Environment.DIRECTORY_DOWNLOADS);
                    if (dir == null) dir = getFilesDir();
                    if (!dir.exists()) dir.mkdirs();
                    String name = "shared-" + System.currentTimeMillis() + ".apk";
                    out = new java.io.File(dir, name);
                    java.io.FileOutputStream fo = new java.io.FileOutputStream(out);
                    byte[] buf = new byte[64 * 1024];
                    int r;
                    long total = 0;
                    while ((r = in.read(buf)) > 0) {
                        fo.write(buf, 0, r);
                        total += r;
                        if (total > 400L * 1024 * 1024) break;   // 400MB 以上的不理，防内存/磁盘被刷
                    }
                    fo.close();
                    in.close();
                    if (out.length() < 1024) return;
                    android.net.Uri u = androidx.core.content.FileProvider.getUriForFile(
                            MainActivity.this, getPackageName() + ".fileprovider", out);
                    android.content.Intent i = new android.content.Intent(android.content.Intent.ACTION_VIEW);
                    i.setDataAndType(u, "application/vnd.android.package-archive");
                    i.addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION);
                    i.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK);
                    startActivity(i);
                } catch (Throwable t) {
                    toastOnUi("安装包打不开：" + (t.getMessage() == null ? "未知原因" : t.getMessage()));
                }
            }
        }).start();
    }

    private void toastOnUi(final String msg) {
        runOnUiThread(new Runnable() {
            @Override
            public void run() {
                toast(msg);
            }
        });
    }

    public void openFollowTab() {
        try {
            // 2.30.348：净化下关注页没有入口（tab 已藏），外部带 tab_follow 意图进来也不拉它
            if (Prefs.purify(this)) return;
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

    /**
     * 2.30.126：首页那两块静态背景（搜索框 bg_search_field、快捷入口卡 bg_glass_card）是 xml 写死的白卡
     * + 固定白边，换主题一点不变。这里用 Ui.softGlass（半透明 + Theme.accent 细边）盖掉，
     * 深色/浅色、五套主题都能跟上。
     */
    private void themeHomeSurface() {
        try {
            View qb = findViewById(R.id.quickBox);
            if (qb != null) qb.setBackground(Ui.softGlass(this, 24f));
            ViewGroup sr = findViewById(R.id.searchRow);
            if (sr != null && sr.getChildCount() > 0) {
                sr.getChildAt(0).setBackground(Ui.softGlass(this, 23f));   // 46dp 高 → 半径 23，全圆
            }
        } catch (Throwable ignored) {
        }
    }

    /** 2.30.99：实测「吸顶带底边 → 第一块内容」的真实像素差，一次补平。 */
    private boolean aligning;

    private void alignContentTop() {
        final View head = stickyHead;
        final ScrollView sv = scroll;
        if (aligning || head == null || sv == null) return;
        // 2.30.124：基准从 quickBox 换成「内容里的第一块」。
        // quickBox 2.30.123 被搬进吸顶带了，再拿它当基准算出的是负数（它在带子里），
        // padding 反而被加了一整张卡的高度 —— 表现就是吸顶带下面多出一大块空白。
        if (!(content instanceof LinearLayout)) return;
        final LinearLayout body = (LinearLayout) content;
        if (body.getChildCount() == 0) return;
        final View first = body.getChildAt(0);
        if (head.getHeight() <= 0 || first.getHeight() <= 0) return;
        // 2.30.157：只在列表还在最顶上时量。用户滚过之后 first 的屏幕坐标离 head 很远，
        // gap 会算成几百像素，padding 被一次改歪 —— 之后没人修回来，
        // 表现就是「吸顶带底下空出一大块，列表被推到半屏下面」。
        if (sv.getScrollY() != 0) return;
        aligning = true;
        sv.post(new Runnable() {
            @Override
            public void run() {
                try {
                    int[] a = new int[2];
                    int[] b = new int[2];
                    first.getLocationInWindow(a);
                    head.getLocationInWindow(b);
                    int gap = a[1] - (b[1] + head.getHeight());   // 实测空档（已含首块自身 marginTop）
                    int want = dp(6);
                    int need = gap - want;                        // >0：还要往上收这么多
                    if (Math.abs(need) <= dp(1)) return;
                    int pt = sv.getPaddingTop() - need;
                    if (pt < 0) {
                        // padding 不能为负：先清零，剩下的转成负 margin
                        ViewGroup.LayoutParams glp = first.getLayoutParams();
                        if (glp instanceof LinearLayout.LayoutParams) {
                            LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) glp;
                            lp.topMargin = lp.topMargin + pt;
                            pt = 0;
                            first.requestLayout();
                        } else {
                            pt = 0;
                        }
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
     * 2.30.157：把「内容顶边」拉回干净基线 —— paddingTop = 吸顶带高度 - 8dp，首块 topMargin 归零。
     *
     * <p>{@link #alignContentTop()} 是拿实测像素差去补的，补多了就把 padding 改歪；
     * 以前没有人负责恢复基线，歪一次就一直在。这条只在「回到商店、列表在顶部」时跑：
     * 滚动归位 → 基线复位 → 下一帧再做一次像素差校正。
     */
    private void resetContentTop() {
        try {
            final View head = stickyHead;
            final ScrollView sv = scroll;
            if (head == null || sv == null) return;
            if (!(content instanceof LinearLayout)) return;
            LinearLayout body = (LinearLayout) content;
            int h = head.getHeight();
            if (h > 0) {
                int pt = Math.max(0, h - dp(8));
                if (sv.getPaddingTop() != pt) {
                    sv.setPadding(sv.getPaddingLeft(), pt, sv.getPaddingRight(), sv.getPaddingBottom());
                }
            }
            if (body.getChildCount() > 0) {
                final View first = body.getChildAt(0);
                ViewGroup.LayoutParams lp = first.getLayoutParams();
                if (lp instanceof LinearLayout.LayoutParams) {
                    LinearLayout.LayoutParams l = (LinearLayout.LayoutParams) lp;
                    if (l.topMargin != 0) {
                        l.topMargin = 0;
                        first.requestLayout();
                    }
                }
            }
        } catch (Throwable ignored) {
        }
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
            head.setClipChildren(false);   // 2.30.121：宠物要探出公告卡上沿，别被带子裁掉
            head.setClipToPadding(false);
            head.setBackground(Ui.headBackdrop(this));

            // 2.30.123：快捷入口（下载任务 / 关注更新 / 日志诊断）也挂上来，往上滑内容从它下面穿过去
            // 2.30.405：noticeBox（软件介绍条 + 公告轮播）原来留在内容区，被吸顶带压着 ——
            // 画得出来但点不到（用户三次报「公告点不动」）。搬进吸顶带，跟搜索框、快捷入口同层，
            // 触摸从 head 直接派给它。
            int[] ids = {R.id.heroBox, R.id.searchRow, R.id.noticeBox, R.id.historyScroll, R.id.quickBox};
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
            // 2.30.123：不要 elevation 了 —— 吸顶带那圈阴影投在下面就是用户说的「上面那条线」
            head.setElevation(0f);
            stickyHead = head;
            // 2.30.206：守门。设置页开着 / 正在滑出时，这条带子连一帧都不给画。
            // 前面几版都是靠「在某条路径上记得收一次」，路径一多就漏一次，漏的那次就是截图里的残留。
            // 这里挂在整棵树的 preDraw 上，任何一次漏设 VISIBLE 都会在下一帧被按回去。
            head.getViewTreeObserver().addOnPreDrawListener(
                    new android.view.ViewTreeObserver.OnPreDrawListener() {
                        @Override
                        public boolean onPreDraw() {
                            try {
                                if ((settingsOpen() || settingsExiting) && head.getVisibility() == View.VISIBLE) {
                                    head.setAlpha(0f);
                                    head.setVisibility(View.INVISIBLE);
                                }
                            } catch (Throwable ignored) {
                            }
                            return true;
                        }
                    });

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
                        // 2.30.154：高度真跳了（>6dp）就留一条证据 —— 「切页回来顶部空一会儿」
                        // 如果 head 高度在切页时抖一下，ScrollView 的 paddingTop 跟着抖，
                        // 表现就是顶部先空一块、过一会儿又补回来。常态不写这条。
                        final int prevH = lastH;
                        lastH = bh;
                        if (prevH > 0 && Math.abs(bh - prevH) > dp(6)) {
                            try {
                                org.json.JSONObject ho = new org.json.JSONObject();
                                ho.put("h", bh);
                                ho.put("prev", prevH);
                                ho.put("pad_top", sv.getPaddingTop());
                                ho.put("scroll", sv.getScrollY());
                                com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.UX,
                                        "ui.head.h", "吸顶带高度跳变", ho);
                            } catch (Throwable ignored) {
                            }
                        }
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

    /**
     * 2.30.153：切页/关面板回商店时，把吸顶带里每一张卡复位到「看得见」的终态。
     *
     * <p>吸顶带直接挂着 heroBox（时间 + 天气行 + 公告卡）/ searchRow / historyScroll / quickBox。
     * 这些卡以前各有一遍进场淡入（Anim.fadeUp：先把 alpha 置 0，再靠动画拉回 1）。
     * 动画被切页、面板滑出、窗口失焦打断时，alpha 就永久停在 0 —— 页面看着是
     * 「顶部一大块空白」，但点哪都能点、日志里也不报错。这条路径查过两轮才抓到，所以现在
     * 不靠动画自己收尾：回商店这一下统一抹平（只抹 INVISIBLE，不动 GONE 的 verChip）。
     */
    private void restoreStoreHead() {
        final View head = stickyHead;
        if (!(head instanceof ViewGroup)) return;
        ViewGroup g = (ViewGroup) head;
        for (int i = 0; i < g.getChildCount(); i++) {
            final View c = g.getChildAt(i);
            if (c == null) continue;
            c.animate().cancel();
            if (c.getVisibility() == View.INVISIBLE) c.setVisibility(View.VISIBLE);
            c.setAlpha(1f);
            c.setTranslationY(0f);
            c.setScaleX(1f);
            c.setScaleY(1f);
            if (c instanceof ViewGroup) {
                ViewGroup inner = (ViewGroup) c;
                for (int j = 0; j < inner.getChildCount(); j++) {
                    final View d = inner.getChildAt(j);
                    if (d == null) continue;
                    d.animate().cancel();
                    if (d.getVisibility() == View.INVISIBLE) d.setVisibility(View.VISIBLE);
                    d.setAlpha(1f);
                    d.setTranslationY(0f);
                }
            }
        }
        // 文本空了也等于一整块空白（高度塌 0，alpha 怎么修都没用）：就地补一次内容
        try {
            android.widget.TextView tv = findViewById(R.id.title);
            if (tv != null && (tv.getText() == null || tv.getText().length() == 0)) applySky();
            android.widget.TextView sv = findViewById(R.id.subtitle);
            if (sv != null && (sv.getText() == null || sv.getText().length() == 0)) refreshHomeSub();
        } catch (Throwable ignored) {
        }
        // 带子复位完，内容顶边再对齐一次：head 高度和 ScrollView 的 paddingTop 谁先谁后
        // 在切页那一帧可能对不上，差出来的就是「顶部空一块、过一会儿又补回来」。
        final View headNow = stickyHead;
        if (headNow != null) {
            headNow.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        alignContentTop();
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
        // 只在真的不正常时留一条证据（常态零噪音）：哪张卡还是 0 高 / 透明 / 不可见
        try {
            org.json.JSONObject o = new org.json.JSONObject();
            int bad = 0;
            for (int i = 0; i < g.getChildCount(); i++) {
                final View c = g.getChildAt(i);
                if (c == null) continue;
                boolean off = c.getAlpha() < 1f || c.getVisibility() != View.VISIBLE || c.getHeight() <= 0;
                if (off) bad++;
                o.put("c" + i, c.getVisibility() + "/" + c.getAlpha() + "/" + c.getWidth() + "x" + c.getHeight());
            }
            if (bad > 0) {
                com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.UX,
                        "ui.head", "吸顶带里有卡没显形（已复位）", o);
            }
        } catch (Throwable ignored) {
        }
    }

    /** 从面板回商店前先把首页放出来：面板是滑走的，底下必须已经是有内容的一页。 */
    private void showStoreLayers() {
        // 2.30.151：这里只把首页「拉回完全不透明」，绝不切 VISIBLE —— 切可见性会整页重建 RenderNode，
        // 而这段正跑在「点商店」的首帧里。图层常驻、只改 alpha，是这一帧能掉到 8ms 内的关键。
        if (content != null && !settingsOpen()) {
            content.animate().cancel();
            content.setAlpha(1f);
            content.setScaleX(1f);
            content.setScaleY(1f);
            content.setClickable(true);
        }
        if (stickyHead != null && !settingsOpen()) {
            // 兜底：只要回到商店就保证它真的在屏幕上（alpha 之外，可见性也得是 VISIBLE）
            if (stickyHead.getVisibility() != View.VISIBLE) stickyHead.setVisibility(View.VISIBLE);
            stickyHead.setAlpha(1f);
            restoreStoreHead();   // 2.30.153：带里每一张卡也回终态，别停在 alpha 0
        }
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
                content.setScaleX(1f);
                content.setScaleY(1f);
                // 2.30.151：商店首页的显隐只用 alpha，不再切 VISIBLE / INVISIBLE。
                // 为什么：INVISIBLE→VISIBLE 会让整页（Hero 卡 + 玻璃仓库卡 + 列表 + 宠物）的
                // RenderNode 重新生成、整页重绘一次；点「商店」那一帧的 draw 27~31ms 就是它。
                // 现在图层一直在，切回来只是把 alpha 从 0 拉到 1（属性，合成层解决，不重绘）。
                content.setAlpha(show ? 1f : 0f);
                content.setVisibility(View.VISIBLE);
                // alpha=0 时不该接触摸：面板开着时它上面有整页面板挡着，这里再兜一层
                content.setClickable(show);
            }
            if (stickyHead != null) {
                // 2.30.154：面板开着时吸顶带保持 VISIBLE + alpha 1（面板的 opaque 底本来就盖住它），
                // 按 show 收它会在切页那一瞬出现「顶部整块空白」。
                // 2.30.164：设置页另算 —— 它那层跟吸顶带不在同一分支，elevation 比大小压不住
                // hero 里几张自带 elevation 3 的卡，「商店 → 设置」背景里会浮着时钟 / 搜索框。
                // 2.30.205：只压 alpha 0 实测压不住（截图里 hero 还在），改成设置页期间直接 INVISIBLE。
                // INVISIBLE 只跳过绘制、不重建 RenderNode，退出设置拉回 VISIBLE 即可，不会留空白帧。
                boolean hideForSettings = settingsOpen() || settingsExiting;
                int wantVis = hideForSettings ? View.INVISIBLE : View.VISIBLE;
                if (stickyHead.getVisibility() != wantVis) stickyHead.setVisibility(wantVis);
                stickyHead.setAlpha(hideForSettings ? 0f : 1f);
            }
            // 下拉胶囊的显隐归它自己的 setPullAlpha/hidePull 管（那里也是 VISIBLE↔GONE），
            // 这里只在离开商店时收掉，不再动它的 alpha —— 否则会和下拉刷新的淡入抢同一个属性。
            if (pullBar != null && !show) pullBar.setVisibility(View.GONE);
            // 2.30.119：宠物只在商店页露脸；离开商店就暂停动画（省电、也不在别的面板上飘）
            if (pet != null) {
                boolean on = show && pet.hasAnchor() && !"none".equals(Prefs.petStyle(MainActivity.this));
                pet.setAlpha(on ? 1f : 0f);    // 2.30.151：alpha 收放，不切 GONE（宠物也是整页里的一层）
                // 2.30.156：显隐也一起收口。宠物是 root 上的独立层、z 在面板之上，
                // 只把 alpha 归零有时压不住（贴图自己的 alpha 与走动 tick 会把它拉回来），
                // 于是「切到 GitHub 页右下角还站着小G」。INVISIBLE 保 RenderNode，回来时不用重建。
                if (pet.getVisibility() != (on ? View.VISIBLE : View.INVISIBLE)) {
                    pet.setVisibility(on ? View.VISIBLE : View.INVISIBLE);
                }
                if (on) pet.resume(); else pet.pause();
            }
        } catch (Throwable ignored) {
        }
    }

    private void openPanel(int which) {
        // 2.30.348：净化下关注 / 消息 / GitHub 三页没有入口，任何路径（旧 intent、快捷入口、
        // 外部跳转）都别把它们拉出来 —— 拉了就是「净化了还看到一堆介绍」
        if (Prefs.purify(this) && (which == HomePanel.TAB_FOLLOW
                || which == HomePanel.TAB_MSG || which == HomePanel.TAB_GH
                || which == HomePanel.TAB_CAT)) {
            return;
        }
        closeSettingsIfOpen();
        if (panel == null) {
            panel = new HomePanel(this, (android.widget.FrameLayout) findViewById(R.id.root), navBar);
        }
        if (panel.tab() == which) {
            // 2.30.158：点的是「自己」（当前已经在关注 / 消息 / GitHub）—— 原地不动。
            // 以前这里把面板关掉并跳回商店，用户在关注页想点一下刷新/回到顶部，结果被踢回商店。
            // 现在只把这一格的高亮校一次（防别的路径把高亮写歪），不碰面板和商店层。
            syncStoreLayers();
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
        // 2.30.155：面板铺满后再做一次「终态收敛」—— 商店那几层（仓库列表 / 宠物挂件 / 下拉胶囊）
        // 无条件收干净，不看 navSel 那条判定。之前只依赖 syncStoreLayers 的 show 计算，
        // 一旦 navSel 落在 -1 或者某条切页路径漏调一次，商店的卡片和宠物就会露在关注 / 消息 /
        // GitHub 面板上 —— 截图里那圈背景残影就是这么来的。多跑一次收敛成本为零。
        navBar.postDelayed(new Runnable() {
            @Override
            public void run() {
                try {
                    if (panel == null || !panel.isOpen()) return;   // 已经回商店了，别收
                    java.lang.StringBuilder leak = new java.lang.StringBuilder();
                    if (content != null) {
                        if (content.getAlpha() > 0f) leak.append("content=").append(content.getAlpha()).append(' ');
                        content.animate().cancel();
                        content.setAlpha(0f);
                        content.setClickable(false);
                    }
                    if (stickyHead != null && stickyHead.getAlpha() < 1f) {
                        // 吸顶带在面板底下，保持不透明即可（收它反而会闪，见 2.30.154）
                        stickyHead.setAlpha(1f);
                    }
                    if (pet != null) {
                        if (pet.getAlpha() > 0f) leak.append("pet=").append(pet.getAlpha()).append(' ');
                        pet.setAlpha(0f);
                        pet.pause();
                        // 2.30.156：光靠 alpha 顶不住（宠物有自己的贴图 alpha 与 tick），
                        // 面板铺满后直接把这一层摘掉显示，回商店时再放出来。
                        pet.setVisibility(View.INVISIBLE);
                    }
                    if (pullBar != null && pullBar.getVisibility() == View.VISIBLE) {
                        leak.append("pullBar=shown ");
                        pullBar.setVisibility(View.GONE);
                    }
                    if (leak.length() > 0) {
                        org.json.JSONObject o = new org.json.JSONObject();
                        o.put("tab", panel.tab());
                        o.put("left", leak.toString().trim());
                        com.xunliu.downloader.log.Logx.eventWarn(com.xunliu.downloader.log.Logx.UX,
                                "ui.store.settle", "面板铺满后仍有商店层没收（已强制收）", o);
                    }
                } catch (Throwable ignored) {
                }
            }
        }, Motion.D_TAB + 40);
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
    private final View[] navItems = new View[5];
    private final ImageView[] navIcons = new ImageView[5];
    private final TextView[] navTexts = new TextView[5];
    private android.graphics.drawable.Drawable navActiveBg;
    private android.graphics.drawable.Drawable navIdleBg;
    private int navSel = -1;
    /** 2.30.206：设置页正在滑出（主机还在树上、settingsPage 已置空）。这段时间吸顶带必须继续不画，
     *  否则「商店→设置→切页」会在滑出那 200ms 里看到商店的时钟天气从底下透出来。 */
    private boolean settingsExiting = false;

    /** 2.30.472：底栏文字两态色 —— 柔光毛玻璃的选中字走主题强调色，其余沿用玻璃透镜上的深墨/白字。 */
    private int navIdleColor() {
        return Ui.isDark(this) ? 0xFFC9C0DE : 0xFF4A5368;
    }

    private int navActiveColor() {
        int st = Prefs.navStyle(this);
        if (st == 1) return Theme.accent(this);
        if (st >= 2) return Ui.isDark(this) ? 0xFF93C5FD : 0xFF1D4ED8;
        return Ui.isDark(this) ? 0xFFFFFFFF : 0xFF1D2433;
    }

    /** 底栏图标透明度：非默认玻璃的面板图标/线性图标/渐变图标用满色，未选只靠灰蓝/低饱和区分。 */
    private float dockIconAlpha(boolean on) {
        if (Prefs.navStyle(this) >= 1) return 1f;
        return on ? 1f : (Ui.isDark(this) ? 0.96f : 0.88f);
    }

    /** 2.30.472：切完底栏外观立刻就地重画壳 + 图标/文字染色，不用重建整页。 */
    private void applyBottomBarStyle() {
        int s = Prefs.navStyle(this);
        if (dockBg != null) {
            dockBg.setStyle(s);
            dockBg.refresh();
            dockBg.postInvalidateOnAnimation();
        }
        if (settingsOpen()) {
            paintSettingsTab(true);
            return;
        }
        boolean dark = Ui.isDark(this);
        int idle = navIdleColor(), active = navActiveColor();
        int[] ids = {R.id.navStore, R.id.navCat, R.id.navFollow, R.id.navMsg,
                R.id.navMe, R.id.navSettings};
        int[] icons = {R.id.navStoreIcon, R.id.navCatIcon, R.id.navFollowIcon,
                R.id.navMsgIcon, R.id.navMeIcon, R.id.navSettingsIcon};
        int[] texts = {R.id.navStoreText, R.id.navCatText, R.id.navFollowText,
                R.id.navMsgText, R.id.navMeText, R.id.navSettingsText};
        for (int i = 0; i < ids.length; i++) {
            boolean on = i < 5 && i == navSel;
            View item = findViewById(ids[i]);
            ImageView ic = (ImageView) findViewById(icons[i]);
            TextView tx = (TextView) findViewById(texts[i]);
            if (item != null) item.setBackground(null);
            if (ic != null) {
                paintDockIcon(ic, i, on);
                ic.setAlpha(dockIconAlpha(on));
            }
            if (tx != null) {
                tx.setTextColor(on ? active : idle);
                tx.getPaint().setFakeBoldText(on);
                if (on && dark) tx.setShadowLayer(dp(2), 0, dp(1), 0x66000000);
                else tx.setShadowLayer(0, 0, 0, 0);
            }
        }
    }

    /** 底栏图标两态：0 商店 / 1 分类 / 2 关注 / 3 消息 / 4 GitHub / 5 设置。
     *  2.30.474：图标也按底栏外观切换——默认玻璃保留彩色水晶；柔光毛玻璃/液态气泡/透明液态
     *  用四份 HTML 同款 24 网格线性描边图标（选中描边加粗、选中走主题色或稿子蓝）；6 项液态
     *  玻璃用《6项液态玻璃底部导航》同款渐变填充图标（商店紫、分类蓝、关注粉、消息天蓝、
     *  GitHub 蓝、设置紫）。 */
    private static final int[] DOCK_LINE_OFF = {
            R.drawable.ic_dock_line_shop, R.drawable.ic_dock_line_cat,
            R.drawable.ic_dock_line_follow, R.drawable.ic_dock_line_msg,
            R.drawable.ic_dock_line_gh, R.drawable.ic_dock_line_settings};
    private static final int[] DOCK_LINE_ON = {
            R.drawable.ic_dock_line_shop_on, R.drawable.ic_dock_line_cat_on,
            R.drawable.ic_dock_line_follow_on, R.drawable.ic_dock_line_msg_on,
            R.drawable.ic_dock_line_gh_on, R.drawable.ic_dock_line_settings_on};
    private static final int[] DOCK_GRAD = {
            R.drawable.ic_dock_grad_shop, R.drawable.ic_dock_grad_cat,
            R.drawable.ic_dock_grad_follow, R.drawable.ic_dock_grad_msg,
            R.drawable.ic_dock_grad_gh, R.drawable.ic_dock_grad_settings};

    private void paintDockIcon(ImageView ic, int slot, boolean on) {
        if (ic == null) return;
        int i = Math.max(0, Math.min(5, slot));
        int st = Prefs.navStyle(this);
        if (st == 4) {
            ic.setColorFilter(null);
            ic.setImageResource(DOCK_GRAD[i]);
            ic.setScaleX(on ? 1.08f : 1f);
            ic.setScaleY(on ? 1.08f : 1f);
            return;
        }
        ic.setScaleX(1f);
        ic.setScaleY(1f);
        if (st >= 1) {
            ic.setImageResource(on ? DOCK_LINE_ON[i] : DOCK_LINE_OFF[i]);
            int tint = on ? navActiveColor() : navIdleColor();
            ic.setColorFilter(tint);
            return;
        }
        int res;
        switch (i) {
            case 1:
                res = on ? R.drawable.ic_dock_cat_on : R.drawable.ic_dock_cat;
                break;
            case 2:
                res = on ? R.drawable.ic_dock_follow_on : R.drawable.ic_dock_follow;
                break;
            case 3:
                res = on ? R.drawable.ic_dock_msg_on : R.drawable.ic_dock_msg;
                break;
            case 4:
                res = on ? R.drawable.ic_dock_gh_on : R.drawable.ic_dock_gh;
                break;
            case 5:
                res = on ? R.drawable.ic_dock_settings_on : R.drawable.ic_dock_settings;
                break;
            default:
                res = on ? R.drawable.ic_dock_store_on : R.drawable.ic_dock_store;
                break;
        }
        ic.setColorFilter(null);
        ic.setImageResource(res);
    }

    /** 2.30.475：底栏图标弹跳收尾落到当前样式的选中缩放（六项液态选中 1.08，其余 1）。 */
    private void bounceDockIcon(final ImageView ic, final boolean on) {
        if (ic == null) return;
        float end = (Prefs.navStyle(this) == 4 && on) ? 1.08f : 1f;
        if (!Anim.ON) {
            ic.animate().cancel();
            ic.setScaleX(end);
            ic.setScaleY(end);
            return;
        }
        ic.animate().cancel();
        ic.setScaleX(1f);
        ic.setScaleY(1f);
        final float target = end;
        ic.animate().scaleX(1.16f).scaleY(1.16f).setDuration(100)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        ic.animate().scaleX(target).scaleY(target).setDuration(200)
                                .setInterpolator(new android.view.animation.OvershootInterpolator(1.5f))
                                .start();
                    }
                }).start();
    }

    private void setNavTab(int which) {
        if (which == HomePanel.TAB_STORE && content != null) {
            content.animate().cancel();
            content.setAlpha(1f);
            content.setScaleX(1f);
            content.setScaleY(1f);
        }
        // 2.30.153：所有「回商店」的路径最终都会到 setNavTab，吸顶带的复位挂在这里最稳。
        // 放到下一帧，避免和这一帧的转场/淡入抢同一个 draw。
        if (which == HomePanel.TAB_STORE && stickyHead != null) {
            stickyHead.post(new Runnable() {
                @Override
                public void run() {
                    try {
                        restoreStoreHead();
                        // 2.30.157：回商店顺手把内容顶边基线复位（paddingTop = head 高度 - 8dp，
                        // 首块上边距 0），把历史上被量歪的偏移一次抹掉。
                        resetContentTop();
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
        // 商店层可见性的收口在 navSel 更新之后（见下面 navSel = which 那一行后面）
        // 2.30.105：切 tab 时把上一格可能还挂着的按压/涟漪状态清掉。
        // 底栏原来挂的是 Borderless ripple，手指连点时上一圈还没散完，看着就是一块透明水印留在格子上。
        for (int rid : new int[]{R.id.navStore, R.id.navCat, R.id.navFollow, R.id.navMsg, R.id.navMe, R.id.navSettings}) {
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
        // 2.30.228 照稿：磨砂紫（未选）/ 冰白（选中），选中那格压在液态透镜上
        boolean darkDock = Ui.isDark(this);
        int inactiveText = navIdleColor();
        int activeText = navActiveColor();
        if (navActiveBg == null) navActiveBg = Ui.navActive(this, ACCENT());
        // 透镜滑到目标格（没变就不动）
        // 2.30.349：透镜按「可见序列」的序号滑，净化只剩两格时 4 就是第 2 格
        if (dockBg != null && which >= 0) dockBg.select(dockVisibleIndex(which));
        int[] ids = {R.id.navStore, R.id.navCat, R.id.navFollow, R.id.navMsg, R.id.navMe};
        int[] icons = {R.id.navStoreIcon, R.id.navCatIcon, R.id.navFollowIcon, R.id.navMsgIcon, R.id.navMeIcon};
        int[] texts = {R.id.navStoreText, R.id.navCatText, R.id.navFollowText, R.id.navMsgText, R.id.navMeText};
        int[] bars = {R.id.navStoreBar, R.id.navCatBar, R.id.navFollowBar, R.id.navMsgBar, R.id.navMeBar};
        for (int i = 0; i < 5; i++) {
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
            // 2.30.213：选中态不再铺整格底色（方案D 是「图标上方一条 3dp 短条 + 字变粗变粉」）。
            // 2.30.107 那条「未选中不挂背景」依旧有效 —— 现在两边都不挂。
            item.setBackground(null);
            View bar = findViewById(bars[i]);
            if (bar != null) {
                // 稿里没有顶部短条，选中信息全交给液态透镜
                bar.setVisibility(View.GONE);
            }
            paintDockIcon(ic, i, on);
            ic.setAlpha(dockIconAlpha(on));
            tx.setTextColor(on ? activeText : inactiveText);
            if (on && darkDock) tx.setShadowLayer(dp(2), 0, dp(1), 0x66000000);
            else tx.setShadowLayer(0, 0, 0, 0);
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
        if (petLibPage != null) {
            closePetLibrary();
            return;
        }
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
        try { Presence.kick(this); } catch (Throwable ignored) {}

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
        // 2.30.464：onPause 摘掉了在线人数轮询，回前台要重新挂上并立刻写一次
        try {
            updateOnlineChip();
            ONLINE_H.removeCallbacks(ONLINE_TICK);
            ONLINE_H.postDelayed(ONLINE_TICK, 800L);
        } catch (Throwable ignored) {
        }
        // 2.30.460：在搜索页搜完回来要立刻看到新的历史词（原来只有下次加载推荐才重建历史行）
        try { buildHistoryRow(); } catch (Throwable ignored) {}
        // 2.30.56：顶栏时钟每秒走，回前台要把 tick 重新挂上（后台里被系统掐掉过）
        refreshSky();
        // 2.30.130：商店不再自动刷新，回前台也不排静默刷新
        autoHandler.removeCallbacks(autoSwap);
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
        noticeHandler.removeCallbacks(noticePoll);
        noticeHandler.postDelayed(noticePoll, 20_000L);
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
        // 2.30.476：退到后台/被别的页盖住时摘掉引擎监听，否则 ticker 每 500ms 还会把回调投给不可见的首页。
        if (engine != null) engine.setListener(null);
        autoHandler.removeCallbacks(autoSwap);
        try { noticeHandler.removeCallbacks(noticePoll); } catch (Throwable ignored) {}
        // 2.30.464：后台不再每 3 秒醒一次刷在线人数、每 15 秒刷一次时钟（onResume 会重新挂）
        try { ONLINE_H.removeCallbacks(ONLINE_TICK); } catch (Throwable ignored) {}
        stopSkyTick();
        stopWatchLoop();
    }

    @Override
    protected void onDestroy() {
        try { ONLINE_H.removeCallbacks(ONLINE_TICK); } catch (Throwable ignored) {}
        // 2.30.464：时钟链在 title/timeBig 之间轮换，销毁时两个宿主都要摘，别让旧 Activity 每 15 秒继续空转
        stopSkyTick();

        if (engine != null) engine.setListener(null);
        stopWatchLoop();
        // 2.19.5：把挂在 Activity 上的定时器/延迟任务全部摘掉。
        // 以前 clockTick 每 20 秒还会往已销毁的 Activity 里 post 一次（页面关了还在跑，
        // 持有整棵 View 树 → 内存回收不掉），这里统一清。
        try {
            clockHandler.removeCallbacks(clockTick);
            autoHandler.removeCallbacks(autoSwap);
            noticeHandler.removeCallbacks(noticePoll);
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
        // 2.30.476：引擎 ticker 每 500ms 回调一次。商店列表（StoreAdapter/手动行）根本不显示下载进度，
        // 这里原来无条件 adapter.notifyDataSetChanged() + 整表重排，只要有任务在跑首页就每 500ms 抖一次。
        // 现在只刷新真正依赖任务状态的「已固定」卡；列表数据变化由各自的加载/刷新链路负责。
        try {
            refreshPinned();
        } catch (Throwable ignored) {
        }
    }

    /**
     * 目标稿首页的「已固定」卡：拿真实任务状态填，不做假数据。
     * 有任务在跑 → 显示个数与总速度；没有 → 提示去搜软件。点整卡进下载页。
     */
    private void refreshPinned() {
        if (pinnedTitleView == null || pinnedSubView == null) {
            pinnedTitleView = findViewById(R.id.pinnedTitle);
            pinnedSubView = findViewById(R.id.pinnedSub);
            pinnedCardView = findViewById(R.id.pinnedCard);
        }
        final TextView t = pinnedTitleView;
        final TextView s = pinnedSubView;
        View card = pinnedCardView;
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
        String title;
        String sub;
        if (run > 0) {
            title = run + " 个任务正在下载";
            sub = "总速度 " + Fmt.speed(speed) + " · 点开看进度、换线路";
        } else if (paused > 0) {
            title = paused + " 个任务已暂停";
            sub = "点开可以继续，断了也能续传";
        } else if (err > 0) {
            title = err + " 个任务失败了";
            sub = "点开看错误原因、换条线路重试";
        } else {
            title = "继续上次的下载";
            sub = "这里显示正在下载的任务，搜到软件就能下";
        }
        if (!title.equals(pinnedTitleLast)) {
            t.setText(title);
            pinnedTitleLast = title;
        }
        if (!sub.equals(pinnedSubLast)) {
            s.setText(sub);
            pinnedSubLast = sub;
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
        Dialog d = new SheetDialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setContentView(layout);
        CenterSheet.adoptWhite(this, d, d.findViewById(R.id.card), 0);
        return d;
    }

    private void showAddDialog() {
        final Dialog d = sheet(R.layout.dialog_add);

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
        final boolean dark = Ui.isDark(this);
        TextView h = new TextView(this);
        h.setText(title);
        // 2.30.226 照稿：分组小标题 12sp / 750 / #817996，左边留 4dp
        h.setTextSize(12f);
        h.setIncludeFontPadding(false);
        h.getPaint().setFakeBoldText(true);
        h.setTextColor(dark ? 0xFF9A93AE : 0xFF817996);
        h.setLetterSpacing(0.02f);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = dp(18);
        hlp.leftMargin = dp(4);
        hlp.bottomMargin = dp(6);
        body.addView(h, hlp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        // 稿：18dp 圆角、纯白、1px #ECE6FB 细边、内边距 4/13
        android.graphics.drawable.GradientDrawable cg =
                new android.graphics.drawable.GradientDrawable();
        cg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        cg.setCornerRadius(dp(18));
        cg.setColor(dark ? 0xFF221E30 : 0xFFFFFFFF);
        cg.setStroke(Math.max(1, dp(1)), dark ? 0xFF322C46 : 0xFFECE6FB);
        card.setBackground(cg);
        card.setPadding(dp(13), dp(4), dp(13), dp(4));
        body.addView(card, new LinearLayout.LayoutParams(-1, -2));
        card.setTag(h);            // 净化时要把标题一起收：靠这个 tag 找回来
        return card;
    }

    private View settingsDivider() {
        View v = new View(this);
        // 2.30.226 照稿：行间 1dp #F3F0FB（深色 #2A2438），贴着卡内边距走
        v.setBackgroundColor(Ui.isDark(this) ? 0xFF2A2438 : 0xFFF3F0FB);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        v.setLayoutParams(lp);
        return v;
    }

    /** 2.30.226：设置页每行左侧那枚 34dp 图标块 —— 先按标题关键词配图标，认不出就上齿轮。 */
    private String[] settingsIconFor(String title) {
        String t = title == null ? "" : title;
        // 内存 / 存储详情页那几行的专属图标（先认，免得走到通用分支）
        if (t.contains("PSS")) return new String[]{"◎", "purple"};
        if (t.contains("系统可用")) return new String[]{"💾", "blue"};
        if (t.contains("Java 堆")) return new String[]{"☕", "purple"};
        if (t.contains("Native")) return new String[]{"🧩", "purple"};
        if (t.contains("Graphics")) return new String[]{"🎨", "amber"};
        if (t.contains("线程数")) return new String[]{"🧵", "green"};
        if (t.contains("图片")) return new String[]{"🖼", "blue"};
        if (t.contains("安装包")) return new String[]{"📦", "purple"};
        if (t.contains("数据合计")) return new String[]{"💾", "blue"};
        if (t.contains("半截")) return new String[]{"⏸", "amber"};
        if (t.contains("解包")) return new String[]{"📂", "purple"};
        if (t.contains("浏览器")) return new String[]{"🌐", "blue"};
        if (t.contains("数据库")) return new String[]{"🗄", "purple"};
        if (t.contains("SharedPreferences")) return new String[]{"⚙", "amber"};
        if (t.contains("接口")) return new String[]{"🔗", "blue"};
        if (t.contains("应用缓存")) return new String[]{"🗂", "amber"};
        if (t.contains("净化")) return new String[]{"✨", "purple"};
        if (t.contains("宠物") || t.contains("大小")) return new String[]{"🐾", "purple"};
        if (t.contains("安静")) return new String[]{"🔇", "purple"};
        if (t.contains("情侣")) return new String[]{"💞", "purple"};
        if (t.contains("半透明")) return new String[]{"💧", "blue"};
        if (t.contains("主题")) return new String[]{"🎨", "purple"};
        if (t.contains("颜色模式")) return new String[]{"🌓", "purple"};
        if (t.contains("动效")) return new String[]{"⚡", "amber"};
        if (t.contains("存储") || t.contains("内存")) return new String[]{"💾", "blue"};
        if (t.contains("缓存")) return new String[]{"🖼️", "purple"};
        if (t.contains("清理缓存") || t.contains("自动清理")) return new String[]{"🧹", "green"};
        if (t.contains("保存目录")) return new String[]{"📁", "purple"};
        if (t.contains("清空")) return new String[]{"🗑️", "red"};
        if (t.contains("日志")) return new String[]{"📋", "purple"};
        if (t.contains("高级")) return new String[]{"🛠️", "amber"};
        if (t.contains("更新")) return new String[]{"🔄", "purple"};
        if (t.contains("关于")) return new String[]{"ℹ️", "purple"};
        if (t.contains("线程") || t.contains("下载")) return new String[]{"↓", "blue"};
        if (t.contains("令牌") || t.contains("平台")) return new String[]{"🔑", "amber"};
        return new String[]{"⚙", "purple"};
    }

    /** 图标块配色：紫 / 蓝 / 绿 / 琥珀 / 红（浅色底 + 深色字，深色模式自动压暗）。 */
    private int[] settingsIconColors(String tone) {
        boolean dark = Ui.isDark(this);
        if ("green".equals(tone)) return new int[]{dark ? 0xFF1D3B2A : 0xFFE8F8EE, dark ? 0xFF5CD69A : 0xFF16864A};
        if ("amber".equals(tone)) return new int[]{dark ? 0xFF3D2E16 : 0xFFFFF4E2, dark ? 0xFFF0A94C : 0xFFB96B06};
        if ("blue".equals(tone)) return new int[]{dark ? 0xFF1A2C46 : 0xFFE8F3FF, dark ? 0xFF6FB6FF : 0xFF1D6FD8};
        if ("red".equals(tone)) return new int[]{dark ? 0xFF3C1D22 : 0xFFFFECEE, dark ? 0xFFFF8B99 : 0xFFD63349};
        return new int[]{dark ? 0xFF2E2550 : 0xFFF3EFFF, dark ? 0xFFBFAEFF : 0xFF6C4DFF};
    }

    /** value 胶囊三态：普通=紫、muted=灰、danger=红。 */
    private TextView settingsValuePill(String text) {
        boolean dark = Ui.isDark(this);
        boolean danger = text.contains("清理") || text.contains("删除") || text.contains("重置");
        boolean muted = text.contains("关闭") || text.contains("浅色") || text.startsWith("0 B")
                || text.contains("跟随系统");
        TextView v = new TextView(this);
        v.setText(text);
        v.setTextSize(12f);
        v.setIncludeFontPadding(false);
        v.setMaxLines(1);
        v.setEllipsize(android.text.TextUtils.TruncateAt.END);
        v.getPaint().setFakeBoldText(true);
        int bg, fg;
        if (danger) {
            bg = dark ? 0xFF3C1D22 : 0xFFFFF0F2;
            fg = dark ? 0xFFFF8B99 : 0xFFD63349;
        } else if (muted) {
            bg = dark ? 0xFF2B2638 : 0xFFF3F1F9;
            fg = dark ? 0xFF9A93AE : 0xFF7C7494;
        } else {
            bg = dark ? 0xFF2C2444 : 0xFFEFEAFF;
            fg = dark ? 0xFFBFAEFF : 0xFF6C4DFF;
        }
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(dp(99));
        g.setColor(bg);
        v.setBackground(g);
        v.setTextColor(fg);
        v.setPadding(dp(9), dp(3), dp(9), dp(3));
        return v;
    }

    /** 造一行。wantSwitch = 右侧开关；valueLabel 非 null 时右侧显示当前值胶囊；两者都不给就是纯状态行。 */
    private SetRow settingsRow(LinearLayout card, String title, String sub,
                               boolean wantSwitch, String valueLabel) {
        return settingsRow(card, title, sub, wantSwitch, valueLabel, true);
    }

    /**
     * 2.30.347：多一个 tailArrow —— 纯读数行（settingsStatus）不许挂「›」。
     * 原来所有 value 胶囊都自动补 ›，内存详情页那 13 行只读数字全带一个点不动的箭头。
     */
    private SetRow settingsRow(LinearLayout card, String title, String sub,
                               boolean wantSwitch, String valueLabel, boolean tailArrow) {
        final boolean dark = Ui.isDark(this);
        if (card.getChildCount() > 0) card.addView(settingsDivider());
        SetRow r = new SetRow();
        r.root = new LinearLayout(this);
        r.root.setOrientation(LinearLayout.HORIZONTAL);
        r.root.setGravity(Gravity.CENTER_VERTICAL);
        // 稿：上下 11dp、左右由卡内边距（13dp）给
        r.root.setPadding(0, dp(11), 0, dp(11));

        // 左侧图标块：34dp / 10dp 圆角 / 15sp
        String[] ic = settingsIconFor(title);
        int[] icc = settingsIconColors(ic[1]);
        TextView ico = new TextView(this);
        ico.setText(ic[0]);
        ico.setTextSize(15f);
        ico.setIncludeFontPadding(false);
        ico.setGravity(Gravity.CENTER);
        android.graphics.drawable.GradientDrawable ig =
                new android.graphics.drawable.GradientDrawable();
        ig.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        ig.setCornerRadius(dp(10));
        ig.setColor(icc[0]);
        ico.setBackground(ig);
        ico.setTextColor(icc[1]);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(dp(34), dp(34));
        ilp.rightMargin = dp(11);
        r.root.addView(ico, ilp);

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));

        r.title = new TextView(this);
        r.title.setText(title);
        r.title.setTextSize(14.5f);
        r.title.setIncludeFontPadding(false);
        r.title.setTextColor(dark ? 0xFFF2EFFA : 0xFF1B1630);
        r.title.getPaint().setFakeBoldText(true);
        col.addView(r.title);

        if (sub != null && !sub.isEmpty()) {
            r.sub = new TextView(this);
            r.sub.setText(sub);
            r.sub.setTextSize(11.5f);
            r.sub.setIncludeFontPadding(false);
            r.sub.setTextColor(dark ? 0xFF9A93AE : 0xFF817996);
            r.sub.setPadding(0, dp(2), 0, 0);
            r.sub.setLineSpacing(dp(2), 1.38f);
            col.addView(r.sub);
        }
        r.root.addView(col);

        if (wantSwitch) {
            // 2.30.59：自绘开关；2.30.226 照稿收到 44×25、开态渐变
            r.sw = new ToggleView(this);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(dp(44), dp(25));
            slp.leftMargin = dp(8);
            r.root.addView(r.sw, slp);
        } else if (valueLabel != null) {
            // 稿里的胶囊自带尾箭头：没有 › / ⇅ 的自动补一个（只读读数行不补，见 tailArrow）
            String label = valueLabel;
            if (tailArrow && !label.contains("›") && !label.contains("⇅")) label = label + " ›";
            r.value = settingsValuePill(label);
            // 2.30.445：长读数（如内存详情「线程数」那串 58 个 · 下载 0 · 任务 0 · 其余系统 58）
            // 横着挤在右边会把左边标题压成一字一行，改成垫到副文下面、允许换两行。
            if (valueLabel.length() > 12) {
                r.value.setMaxLines(3);
                r.value.setSingleLine(false);
                r.value.setEllipsize(null);
                r.value.setLineSpacing(dp(2), 1.1f);
                LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
                vlp.topMargin = dp(6);
                col.addView(r.value, vlp);
            } else {
                LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
                vlp.leftMargin = dp(8);
                r.root.addView(r.value, vlp);
            }
        }
        card.addView(r.root, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    private void settingsChevron(SetRow r) {
        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextSize(16f);
        arrow.setIncludeFontPadding(false);
        arrow.setTextColor(Ui.isDark(this) ? 0xFF8A83A0 : 0xFFA79EC2);
        arrow.setPadding(dp(8), 0, 0, dp(1));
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
        if (value == null || value.isEmpty()) settingsChevron(r);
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
        // 2.30.347：尾巴箭头关掉 —— 读数行点不动，挂箭头是骗人手
        return settingsRow(card, title, sub, false, value, false);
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
        boolean darkDock = Ui.isDark(this);
        int idleText = navIdleColor();
        int onText = navActiveColor();
        if (item != null) item.setBackground(null);
        if (ic != null) {
            paintDockIcon(ic, 5, on);
            ic.setAlpha(dockIconAlpha(on));
        }
        if (tx != null) {
            tx.setTextColor(on ? onText : idleText);
            if (on && darkDock) tx.setShadowLayer(dp(2), 0, dp(1), 0x66000000);
            else tx.setShadowLayer(0, 0, 0, 0);
            tx.getPaint().setFakeBoldText(on);
        }
        // 透镜：设置页是第 5 格
        // 2.30.349：设置页是「可见序列的最后一格」，净化时是第 2 格
        if (dockBg != null) dockBg.select(dockVisibleIndex(on ? 5 : (navSel < 0 ? 0 : navSel)));
        if (on) {
            // 其余五项全部熄灭，视觉上「当前就是设置页」
            // 2.30.475：不再依赖 navItems[] 缓存（冷启动直接进设置时它是 null，会漏掉 5 个图标不换皮）。
            int[] ids = {R.id.navStore, R.id.navCat, R.id.navFollow, R.id.navMsg, R.id.navMe};
            int[] icons = {R.id.navStoreIcon, R.id.navCatIcon, R.id.navFollowIcon,
                    R.id.navMsgIcon, R.id.navMeIcon};
            int[] texts = {R.id.navStoreText, R.id.navCatText, R.id.navFollowText,
                    R.id.navMsgText, R.id.navMeText};
            for (int i = 0; i < 5; i++) {
                View it = findViewById(ids[i]);
                ImageView iv = (ImageView) findViewById(icons[i]);
                TextView tv = (TextView) findViewById(texts[i]);
                if (it == null || iv == null || tv == null) continue;
                it.setBackground(null);
                paintDockIcon(iv, i, false);
                iv.setAlpha(dockIconAlpha(false));
                tv.setTextColor(idleText);
                tv.setShadowLayer(0, 0, 0, 0);
                tv.getPaint().setFakeBoldText(false);
                tv.invalidate();
            }
            navSel = -1;   // 关掉设置后 setNavTab 才会重新高亮商店
        }
    }

    /** 设置页当前是 Activity 内的整页 View（不再是 Dialog）—— 这样下方悬浮切换栏照样可点。 */
    private View settingsPage;

    /** 宠物大小档位名。 */
    private String petSizeName() {
        int v = Prefs.petSizeDp(this);
        if (v <= 30) return "极小";
        if (v <= 38) return "小";
        if (v <= 50) return "标准";
        return "大";
    }

    /** 设置页里改完宠物立刻生效（重建帧 / 换尺寸 / 重新对齐）。 */
    private void applyPetNow() {
        if (pet != null) {
            pet.applyPrefs(Prefs.petStyle(this), Prefs.petSizeDp(this), Prefs.petQuiet(this), Prefs.petAlpha(this), Prefs.petCouple(this));
            pet.align();
        }
        // 2.30.137：入口行右边那只名字原来不会变，选完得退出设置页重进才更新
        if (petEntryRow != null && petEntryRow.value != null) {
            // 2.30.468：补回尾部箭头，跟 buildPetEntry 里的「小猫 ›」保持一致
            petEntryRow.value.setText(petName(Prefs.petStyle(this)) + " ›");
        }
        syncStoreLayers();
    }

    /**
     * 2.30.122：公告栏宠物选择器——一排四格（三只像素小人 + 不显示），
     * 选中的那格描主题色边。素材在 assets/pets/&lt;style&gt;/f0.png。
     */
    /** 2.30.132：10 只宠物塞不进设置页，改成一行入口 + 整页「宠物库」网格。 */
    private SetRow petEntryRow;

    private void buildPetEntry(LinearLayout card) {
        petEntryRow = settingsValueRow(card, "选择宠物",
                "小猫 / 小狗 / 兔子 / 狐狸 / 熊猫 / 小熊 / 仓鼠 / 企鹅 / 青蛙 / 小恐龙，另有 5 位二次元小人，共 15 个",
                petName(Prefs.petStyle(this)), "›", new Runnable() {
                    @Override
                    public void run() {
                        showPetLibrary();
                    }
                });
    }

    /** 2.30.447：小G 手办模型入口 + 居中大圆角白卡选择器（6 套素材，点一下立刻换装）。 */
    private SetRow modelEntryRow;
    private static final java.util.HashMap<String, android.graphics.Bitmap> MODEL_THUMB =
            new java.util.HashMap<String, android.graphics.Bitmap>();

    private void buildModelEntry(LinearLayout card) {
        modelEntryRow = settingsValueRow(card, "小G 手办模型",
                "右下角那只 AI 助手手办，可换 15 款新造型",
                AiModel.modelName(AiModel.modelKey(this)), "›", new Runnable() {
                    @Override
                    public void run() {
                        showModelPicker();
                    }
                });
    }

    private android.graphics.Bitmap modelThumb(String key) {
        android.graphics.Bitmap b = MODEL_THUMB.get(key);
        if (b != null) return b;
        java.io.InputStream in = null;
        try {
            in = getAssets().open("models/" + key + "/front.png");
            b = android.graphics.BitmapFactory.decodeStream(in);
            if (b != null) MODEL_THUMB.put(key, b);
        } catch (Throwable ignored) {
        } finally {
            try {
                if (in != null) in.close();
            } catch (Throwable ignored) {
            }
        }
        return b;
    }

    private void showModelPicker() {
        final Dialog d = new SheetDialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        final LinearLayout card = CenterSheet.card(this, d, "小G 手办模型",
                "右下角那只 AI 助手手办的立绘，点一下立刻换装");

        final android.widget.GridLayout grid = new android.widget.GridLayout(this);
        grid.setColumnCount(3);
        final ScrollView msc = new ScrollView(this);
        msc.setVerticalScrollBarEnabled(false);
        msc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        fillModelGrid(grid, d);
        msc.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        card.addView(msc, new LinearLayout.LayoutParams(-1, -2));
        final int maxH = Math.min(dp(360), (int) (Ui.usableHeight(this) * 0.56f));
        grid.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int or, int ob) {
                int want = Math.min(Math.max(1, b - t), maxH);
                ViewGroup.LayoutParams slp = msc.getLayoutParams();
                if (slp.height != want) {
                    slp.height = want;
                    msc.setLayoutParams(slp);
                    CenterSheet.reapply(MainActivity.this, d);
                }
            }
        });

        TextView close = CenterSheet.ghostBtn(this, "关闭");
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, dp(40));
        clp.topMargin = dp(4);
        card.addView(close, clp);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        d.setContentView(card);
        CenterSheet.prepare(this, d, card, 0);
        Ui.showSafe(d);
    }

    /** 3 列网格：6 套小G 手办缩略图，点一格换装并重画选中态。 */
    private void fillModelGrid(final android.widget.GridLayout grid, final Dialog d) {
        grid.removeAllViews();
        final String cur = AiModel.modelKey(this);
        final int accent = Theme.accent(this);
        final int cellW = dp(91);
        for (int i = 0; i < AiModel.MODEL_KEYS.length; i++) {
            final String key = AiModel.MODEL_KEYS[i];
            boolean sel = key.equals(cur);

            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(4), dp(7), dp(4), dp(6));
            android.graphics.drawable.GradientDrawable gd =
                    new android.graphics.drawable.GradientDrawable();
            gd.setCornerRadius(dp(16));
            gd.setColor(sel ? Ui.alphaOver(Theme.cardTop(this), accent, 0.16f)
                    : Ui.alphaOver(Theme.cardTop(this), accent, 0.04f));
            if (sel) gd.setStroke(dp(2), accent);
            cell.setBackground(gd);

            android.widget.ImageView iv = new android.widget.ImageView(this);
            iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
            android.graphics.Bitmap th = modelThumb(key);
            if (th != null) iv.setImageBitmap(th);
            cell.addView(iv, new LinearLayout.LayoutParams(-1, dp(104)));

            TextView t = new TextView(this);
            t.setText(AiModel.MODEL_NAMES[i]);
            t.setTextSize(11.5f);
            t.setIncludeFontPadding(false);
            t.setGravity(Gravity.CENTER);
            t.setSingleLine(true);
            t.setTextColor(sel ? Ui.col(this, R.color.accent) : Ui.textSecondary(this));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
            tlp.topMargin = dp(3);
            cell.addView(t, tlp);

            if (sel) {
                TextView badge = new TextView(this);
                badge.setText("当前");
                badge.setTextSize(9.5f);
                badge.setIncludeFontPadding(false);
                badge.setGravity(Gravity.CENTER);
                badge.setTextColor(accent);
                LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
                blp.topMargin = dp(1);
                cell.addView(badge, blp);
            }

            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    AiModel.setModelKey(MainActivity.this, key);
                    AiModel.reloadIn(MainActivity.this);
                    if (modelEntryRow != null && modelEntryRow.value != null) {
                        modelEntryRow.value.setText(AiModel.modelName(key) + " ›");
                    }
                    fillModelGrid(grid, d);
                    d.dismiss();
                    toast("小G 已换装：" + AiModel.modelName(key));
                }
            });
            Anim.press(cell, 0.97f);

            android.widget.GridLayout.LayoutParams glp = new android.widget.GridLayout.LayoutParams();
            glp.width = cellW;
            glp.height = -2;
            glp.columnSpec = android.widget.GridLayout.spec(i % 3);
            glp.rowSpec = android.widget.GridLayout.spec(i / 3);
            glp.setMargins(dp(3), dp(3), dp(3), dp(3));
            grid.addView(cell, glp);
        }
    }

    private static final String[] PET_KEYS = {
            "cat", "dog", "bunny", "fox", "panda", "bear", "hamster", "penguin", "frog", "dino",
            "sakura", "aoi", "yuki", "hina", "ren", "none"
    };
    private static final String[] PET_NAMES = {
            "小猫", "小狗", "兔子", "狐狸", "熊猫", "小熊", "仓鼠", "企鹅", "青蛙", "小恐龙",
            "樱", "葵", "雪", "日奈", "岚", "不显示"
    };

    private String petName(String key) {
        for (int i = 0; i < PET_KEYS.length; i++) {
            if (PET_KEYS[i].equals(key)) return PET_NAMES[i];
        }
        // 老版本存过的三只像素小人不在网格里，但素材还在、还能用，名字别显示成「小猫」
        if ("pink".equals(key)) return "粉色小人";
        if ("blue".equals(key)) return "蓝色小人";
        if ("purple".equals(key)) return "紫色小人";
        return "小猫";
    }

    private View petLibPage;

    /** 宠物库整页：4 列网格，10 只 + 不显示。设置页只留一行入口。 */
    private void showPetLibrary() {
        if (petLibPage != null) return;
        final android.widget.FrameLayout rootView =
                (android.widget.FrameLayout) findViewById(R.id.root);
        if (rootView == null) return;

        final android.widget.FrameLayout host = new android.widget.FrameLayout(this);
        // 2.30.156：设置页同样垫实底，否则主题背景半透明时下面的吸顶带会透上来
        host.setBackground(Ui.opaquePageBg(this));
        host.setElevation(dp(6));

        // 2.30.133：主题背景是带 alpha 的渐变，单独铺它会让下面的设置页透上来
        // （看到的「开关都即时生效…」「净化模式」压在宠物图上）。第一层垫一块纯色实底。
        View solid = new View(this);
        solid.setBackgroundColor(Theme.bgBottom(this) | 0xFF000000);
        host.addView(solid, new android.widget.FrameLayout.LayoutParams(-1, -1));

        final android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.setClipToPadding(false);
        sv.setVerticalScrollBarEnabled(false);
        sv.setBackgroundColor(Theme.bgBottom(this) | 0xFF000000);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(12), dp(8), dp(12), dp(130) + navigationBarHeight());

        final android.widget.GridLayout grid = new android.widget.GridLayout(this);
        grid.setColumnCount(4);
        body.addView(grid, new LinearLayout.LayoutParams(-1, -2));
        sv.addView(body, new android.widget.FrameLayout.LayoutParams(-1, -1));
        host.addView(sv, new android.widget.FrameLayout.LayoutParams(-1, -1));

        LinearLayout band = new LinearLayout(this);
        band.setOrientation(LinearLayout.HORIZONTAL);
        band.setGravity(Gravity.CENTER_VERTICAL);
        band.setPadding(dp(14), statusBarHeight() + dp(10), dp(16), dp(10));
        // 2.30.164：整页二级层的标题带一律纯色，不叠 pageBg（同上，子页也不该透出下层）
        band.setBackgroundColor(Theme.bgBottom(this) | 0xFF000000);
        band.setElevation(dp(3));

        TextView back = new TextView(this);
        back.setText("‹");
        back.setTextSize(26f);
        back.setIncludeFontPadding(false);
        back.setTextColor(Ui.col(this, R.color.ink_card));
        back.setPadding(dp(2), 0, dp(12), dp(2));
        back.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                closePetLibrary();
            }
        });
        band.addView(back, new LinearLayout.LayoutParams(-2, -2));

        TextView title = new TextView(this);
        title.setText("宠物库");
        title.setTextSize(21f);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(Ui.col(this, R.color.ink_card));
        band.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        final TextView tip = new TextView(this);
        tip.setText(String.valueOf(PET_KEYS.length - 1) + " 只");
        tip.setTextSize(13f);
        tip.setTextColor(Ui.col(this, R.color.ink_note));
        band.addView(tip, new LinearLayout.LayoutParams(-2, -2));

        host.addView(band, new android.widget.FrameLayout.LayoutParams(-1, -2));
        band.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int orr, int ob) {
                int sb = statusBarHeight();
                int use = Math.max(sb + dp(52), Math.min(v.getHeight(), sb + dp(96)));
                if (sv.getPaddingTop() != use) {
                    sv.setPadding(sv.getPaddingLeft(), use, sv.getPaddingRight(), sv.getPaddingBottom());
                }
            }
        });

        rootView.addView(host, new android.widget.FrameLayout.LayoutParams(-1, -1));
        petLibPage = host;
        fillPetGrid(grid);
    }

    private void closePetLibrary() {
        if (petLibPage == null) return;
        ViewGroup parent = (ViewGroup) petLibPage.getParent();
        if (parent != null) parent.removeView(petLibPage);
        petLibPage = null;
    }

    /** 2.30.137：宠物库缩略图缓存 —— 每点一次格子 fillPetGrid 会整表重建，
     *  原来每次都 decode 15 张 png，点一下卡一次。缓存住就只读一次磁盘。 */
    private static final java.util.HashMap<String, android.graphics.Bitmap> PET_THUMB =
            new java.util.HashMap<String, android.graphics.Bitmap>();

    private android.graphics.Bitmap petThumb(String key) {
        android.graphics.Bitmap b = PET_THUMB.get(key);
        if (b != null) return b;
        try {
            java.io.InputStream in = getAssets().open("pets/" + key + "/f0.png");
            b = android.graphics.BitmapFactory.decodeStream(in);
            in.close();
            if (b != null) PET_THUMB.put(key, b);
        } catch (Throwable ignored) {
        }
        return b;
    }

    /** 把 15 个格子画进网格；点一下就生效并重画选中态。 */
    private void fillPetGrid(final android.widget.GridLayout grid) {
        grid.removeAllViews();
        String cur = Prefs.petStyle(this);
        int cellW = (int) ((getResources().getDisplayMetrics().widthPixels - dp(24) - dp(9) * 3) / 4f);
        for (int i = 0; i < PET_KEYS.length; i++) {
            final String key = PET_KEYS[i];
            final String name = PET_NAMES[i];
            final String cur2 = cur;
            boolean sel = key.equals(cur2);

            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER);
            cell.setPadding(dp(4), dp(9), dp(4), dp(7));
            android.graphics.drawable.GradientDrawable gd = new android.graphics.drawable.GradientDrawable();
            gd.setCornerRadius(dp(16));
            // 非选中格也铺不透明的卡片色（原来 0x14FFFFFF 是透明白，切换后底下全透出来）
            gd.setColor(sel ? Ui.alphaOver(Theme.cardTop(this), Theme.accent(this), 0.16f)
                    : Ui.alphaOver(Theme.cardTop(this), Theme.accent(this), 0.04f));
            if (sel) gd.setStroke(dp(2), Theme.accent(this));
            cell.setBackground(gd);

            if ("none".equals(key)) {
                TextView no = new TextView(this);
                no.setText("不挂");
                no.setTextSize(14f);
                no.setIncludeFontPadding(false);
                no.setTextColor(Ui.textSecondary(this));
                no.setGravity(Gravity.CENTER);
                cell.addView(no, new LinearLayout.LayoutParams(-1, dp(52)));
            } else {
                android.widget.ImageView iv = new android.widget.ImageView(this);
                iv.setScaleType(android.widget.ImageView.ScaleType.FIT_CENTER);
                android.graphics.Bitmap th = petThumb(key);
                if (th != null) iv.setImageBitmap(th);
                cell.addView(iv, new LinearLayout.LayoutParams(-1, dp(52)));
            }

            TextView t = new TextView(this);
            t.setText(name);
            t.setTextSize(11.5f);
            t.setIncludeFontPadding(false);
            t.setGravity(Gravity.CENTER);
            t.setTextColor(sel ? Ui.col(this, R.color.accent) : Ui.textSecondary(this));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
            tlp.topMargin = dp(3);
            cell.addView(t, tlp);

            cell.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Prefs.setPetStyle(MainActivity.this, key);
                    applyPetNow();
                    fillPetGrid(grid);
                }
            });
            Anim.press(cell, 0.97f);

            android.widget.GridLayout.LayoutParams glp = new android.widget.GridLayout.LayoutParams();
            glp.width = cellW;
            glp.height = -2;
            glp.columnSpec = android.widget.GridLayout.spec(i % 4);   // 固定宽 + 不设 weight，避免测量时被均分掉
            glp.rowSpec = android.widget.GridLayout.spec(i / 4);
            glp.setMargins(dp(3), dp(3), dp(3), dp(3));
            grid.addView(cell, glp);
        }
    }

    /** 把一个 View 的高度参数强制成 wrap_content（防它在垂直 LinearLayout 里吃掉整块高度）。 */
    private void forceWrap(View v) {
        try {
            ViewGroup.LayoutParams lp = v.getLayoutParams();
            if (lp != null && lp.height == ViewGroup.LayoutParams.MATCH_PARENT) {
                lp.height = ViewGroup.LayoutParams.WRAP_CONTENT;
                v.setLayoutParams(lp);
            }
        } catch (Throwable ignored) {
        }
    }

    private boolean settingsOpen() {
        return settingsPage != null && settingsPage.getVisibility() == View.VISIBLE;
    }

    private void closeSettingsIfOpen() {
        if (settingsOpen()) closeSettings();
    }

    /**
     * 2.30.468：子页（内存详情 / 高级模式 / 存储 / 下载线程）改完设置项后，主设置页就地重建，
     * 行内读数不再停在旧值（缓存大小、池子号数、下载线程、高级模式开关…）。
     */
    private void rebuildSettingsIfOpen() {
        if (!settingsOpen() || settingsPage == null) return;
        View bv = settingsPage.findViewById(R.id.settingsBody);
        if (!(bv instanceof LinearLayout)) return;
        buildSettings((LinearLayout) bv, new Runnable() {
            @Override
            public void run() {
                closeSettingsIfOpen();
            }
        });
    }

    private void closeSettings() {
        closePetLibrary();   // 宠物库是设置页上面那层，先收掉再收设置页
        final View page = settingsPage;
        if (page == null) return;
        settingsPage = null;
        paintSettingsTab(false);
        navSel = -1;
        // 2.30.206：整段滑出期间吸顶带继续不画。之前这里同步就把 VISIBLE 拉回来，
        // 设置页还在往下滑的那 200ms 里，商店的时钟 / 天气 / 搜索框从底下透出来，
        // 表现就是「从设置切页面的时候冒出一块商店的图」。恢复挪到 withEndAction。
        settingsExiting = true;
        page.animate().cancel();
        page.animate().translationY(page.getHeight() > 0 ? page.getHeight() : dp(760))
                .setDuration(Motion.D_EXIT)
                .setInterpolator(Motion.EASE_STANDARD)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        if (page.getParent() instanceof ViewGroup) ((ViewGroup) page.getParent()).removeView(page);
                        // 设置页真的从树上摘掉了，这时才把吸顶带放回来
                        settingsExiting = false;
                        if (stickyHead != null) {
                            stickyHead.setAlpha(1f);
                            if (stickyHead.getVisibility() != View.VISIBLE)
                                stickyHead.setVisibility(View.VISIBLE);
                        }
                        syncStoreLayers();
                    }
                }).start();
        syncStoreLayers();   // 2.30.121：关设置后宠物/商店层按唯一口径复位，别留在 GONE
        // 滑出期间吸顶带保持不画（settingsExiting 已置真，syncStoreLayers 会按它收）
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
        settingsExiting = false;   // 2.30.206：上一次滑出被中途打断的话，这个标记会卡在 true，重新进设置先清掉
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
        // 2.30.347：副标题带版本号（跟关于页、首页副信息一个口径），找版本不用再翻关于页
        sub.setText("v" + AppConfig.VERSION_NAME + " · 开关都即时生效，清不掉的都收在子页里");

        final android.widget.FrameLayout host = new android.widget.FrameLayout(this);
        host.setBackground(Ui.pageBg(this));
        // 首页吸顶带 elevation 是 3，设置页必须压过它，否则那条 hero 会浮在设置页上面（store→设置 会看到残留的时钟）
        host.setElevation(dp(4));
        // 2.30.350：设置页不再垫那层不透明实底 —— 它把 pageBg 的两枚光斑整片盖住，
        // 一进设置就成一块纯色板（用户报「进去底下那层透明质感没了」）。
        // 要挡的东西已经在别处收干净：吸顶带 INVISIBLE、商店 content alpha 0、
        // syncStoreLayers 又把宠物与下拉胶囊按「非当前页」收掉，没有残留可透。
        sv.setBackgroundColor(0x00000000);
        host.addView(sv, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        LinearLayout band = new LinearLayout(this);
        band.setOrientation(LinearLayout.VERTICAL);
        band.setPadding(dp(20), statusBarHeight() + dp(14), dp(20), dp(8));
        // 2.30.350：标题带压在滚动内容上，必须实底；但不再用「主题底端色」那一片死色，
        // 改成同一套 pageBg 的上下两端色做竖向渐变，跟主体的光斑接得上，不会顶部一条纯色板。
        android.graphics.drawable.GradientDrawable bandBg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        new int[]{Theme.bgTop(this) | 0xFF000000, Theme.bgBottom(this) | 0xFF000000});
        band.setBackground(bandBg);
        band.setElevation(dp(3));
        if (titleV != null) forceWrap(titleV);
        if (subV != null) forceWrap(subV);
        if (titleV != null) band.addView(titleV);
        if (subV != null) band.addView(subV);
        host.addView(band, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        band.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int orr, int ob) {
                // 2.30.121：带子高度要钳在合理区间。之前直接拿 band.getHeight() 当 paddingTop，
                // 万一标题那行的布局参数带着 match_parent，band 会被量成半屏高，整页内容就被推下去一大截
                // （表现就是设置页顶部一大片空白、标题跑到屏幕中部）。
                int sb = statusBarHeight();
                int lo = sb + dp(60), hi = sb + dp(112);
                int use = Math.max(lo, Math.min(v.getHeight() > 0 ? v.getHeight() : lo, hi));
                if (sv.getPaddingTop() != use) {
                    sv.setPadding(sv.getPaddingLeft(), use, sv.getPaddingRight(), sv.getPaddingBottom());
                }
            }
        });

        settingsPage = host;
        // 2.30.110：光靠 elevation 压不住 —— 吸顶带自己 3、卡片是半透明玻璃，
        // 叠上去就会看到商店的天气/搜索/历史/仓库卡浮在设置行上。直接把首页那两层收掉，
        // 用 INVISIBLE 而不是 GONE，免得 content 尺寸变化触发一次重新对齐。
        if (content != null) {
            content.animate().cancel();
            content.setScaleX(1f);
            content.setScaleY(1f);
            // 2.30.160：alpha 收起（不切 INVISIBLE）。设置页底已经是不透明实底，
            // alpha=0 就够挡住；保留 VISIBLE 的好处是关闭时只要把 alpha 拉回来，不会留一块空页。
            content.setAlpha(0f);
        }
        // 2.30.154：设置页这一层（host，后 addView + bringChildToFront）本来就盖住吸顶带，
        // 再收它一次只会让关闭时多一帧空白。不动它。
        // 2.30.164：改口 —— 只靠 elevation 压不住：hero 里那几张卡自己带 elevation 3，
        // 设置页 host 与吸顶带不是同一层比大小，历史表现就是背景里浮着时钟 / 搜索框。
        // 只把吸顶带压到 alpha 0（不切 INVISIBLE，退出时 syncStoreLayers 会拉回 1），不留空白帧。
        if (stickyHead != null) {
            // 2.30.205：设置页期间整条吸顶带不画。alpha 0 不够 —— hero 里那几张卡自带 elevation，
            // 实测设置页顶上还浮着时钟和天气。INVISIBLE 一定不绘，退出时 closeSettings 会拉回来。
            stickyHead.setAlpha(0f);
            stickyHead.setVisibility(View.INVISIBLE);
        }
        // 2.30.164：口径收口 —— 上面只手动收了 content，宠物那层（root 上独立、z 在面板之上）
        // 与下拉胶囊还是老样子，于是 setup 页右下角照样站着小G。这里统一走 syncStoreLayers：
        // settingsPage 已赋值，settingsOpen() 为真 → content / 吸顶带 / 宠物 / 胶囊全部按「非当前页」收。
        syncStoreLayers();
        rootView.addView(host, new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        // 2.30.350：底栏两层都要浮在设置页之上 —— 壳 elevation 9、图标条 10，
        // 顺序就是「设置页 < 壳 < 图标条」。以前只把图标条抬上来，壳留在下面被设置页盖掉。
        rootView.bringChildToFront(host);
        if (dockBg != null) rootView.bringChildToFront(dockBg);
        if (navBar != null) rootView.bringChildToFront(navBar);
        ((android.view.ViewGroup) band.getParent()).bringChildToFront(band);
        if (pet != null) pet.pause();   // 2.30.121：设置页期间宠物那层已经 GONE，顺手停表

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
        // 2.30.244：进场不再从屏幕底部滑上来，直接固定落位。
        // 那个位移进场每点一次设置就重播一遍（连点两下会看到整页又冲上来一次），
        // 底下的小G 气泡也跟着在商店坐标与设置坐标之间来回跳。现在打开就是到位，不带动画。
        host.setTranslationY(0f);
        host.setAlpha(1f);
        host.animate().cancel();
    }

    /**
     * 组装 6 组。d 用来关弹窗（跳子页前先关），body 是唯一的插入点。
     * 高级模式开关就在「日志与诊断」组里，切换后原地重建（不关弹窗）。
     */
    private void buildSettings(final LinearLayout body, final Runnable close) {
        body.removeAllViews();
        // 2.30.347：净化状态在开头取一次，整页共用（原来在 g6 里才算，g5 就没法按它隐藏）
        final boolean pure = Prefs.purify(this);

        // ---------------------------------------------------------- 1 外观与交互
        // 2.30.26：净化模式开关放在最上面 —— 净化开着的时候它自己必须还在，不然关不回去
        LinearLayout g0 = settingsGroup(body, "界面净化");
        settingsToggle(g0, "净化模式",
                "隐藏：消息 / GitHub / 关注 / 公告与宠物 / 介绍条 / 快捷入口 / 日志诊断 / 关于更新；只改界面，功能一个没删，关掉全回来",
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

        // 2.30.347 新增：一键把「界面 / 下载 / 关注 / 宠物」的开关拨回初始值。
        // 只动开关类偏好，配色、净化、令牌、关注数据、已下载记录一律不碰（那些要么是内容，要么删了找不回来）。
        settingsLink(g0, "恢复默认开关",
                "只拨回开关：净化 / 配色 / 令牌 / 关注数据 / 下载记录都不动", "点击", new Runnable() {
                    @Override
                    public void run() {
                        pick("恢复默认开关", new String[]{"先不动", "恢复默认"}, "先不动", new Pick() {
                            @Override
                            public void on(String value) {
                                if (!"恢复默认".equals(value)) return;
                                resetSwitches();
                                body.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        buildSettings(body, close);
                                    }
                                });
                                toast("界面与下载开关已回到默认");
                            }
                        });
                    }
                });


        // 2.30.348：净化时「公告栏宠物」整组收 —— 宠物本身已经藏了，这一串开关留着只是占屏
        if (!pure) {
        // ---------------------------------------------------------- 公告栏宠物（2.30.122）
        final LinearLayout gPet = settingsGroup(body, "公告栏宠物");
        buildPetEntry(gPet);
        buildModelEntry(gPet);
        settingsValueRow(gPet, "大小", "公告栏上那只小人的高度，跟着屏幕自适应",
                petSizeName(), "⇅", new Runnable() {
                    @Override
                    public void run() {
                        pick("宠物大小", new String[]{"极小", "小", "标准", "大"}, petSizeName(), new Pick() {
                            @Override
                            public void on(String value) {
                                int v = "极小".equals(value) ? 26 : ("小".equals(value) ? 34
                                        : ("大".equals(value) ? 56 : 44));
                                Prefs.setPetSizeDp(MainActivity.this, v);
                                applyPetNow();
                                body.post(new Runnable() {
                                    @Override
                                    public void run() {
                                        buildSettings(body, close);
                                    }
                                });
                            }
                        });
                    }
                });
        settingsToggle(gPet, "安静模式", "只做动作，不冒气泡", Prefs.petQuiet(this),
                new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setPetQuiet(MainActivity.this, on);
                        applyPetNow();
                    }
                }, true);
        settingsToggle(gPet, "情侣模式", "打开就是两只：一公一母，会牵手、抱一下、你追我赶。五只都有情侣版",
                Prefs.petCouple(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setPetCouple(MainActivity.this, on);
                        applyPetNow();
                    }
                }, true);
        settingsToggle(gPet, "半透明", "宠物和小G 一起半透，能透出底下卡片的颜色",
                Prefs.petAlpha(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setPetAlpha(MainActivity.this, on);
                        applyPetNow();
                    }
                }, true);
        }   // 2.30.348：公告栏宠物组（净化时不建）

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
                // 2.30.227：三格分段（跟随系统 / 浅色 / 深色）
                pickDarkMode();
            }
        });
        // 2.30.472：底栏外观（默认玻璃 / 柔光毛玻璃 / 液态玻璃气泡 / 透明液态玻璃 / 六项液态玻璃）
        final SetRow[] navStyleRowRef = new SetRow[1];
        navStyleRowRef[0] = settingsValueRow(g1, "底栏外观", "底部导航条的玻璃样式，点一下立刻换",
                DockView.STYLE_NAMES[Prefs.navStyle(this)], "⇅", new Runnable() {
                    @Override
                    public void run() {
                        pick("底栏外观", DockView.STYLE_NAMES,
                                DockView.STYLE_NAMES[Prefs.navStyle(MainActivity.this)], new Pick() {
                                    @Override
                                    public void on(String value) {
                                        int idx = 0;
                                        for (int i = 0; i < DockView.STYLE_NAMES.length; i++) {
                                            if (DockView.STYLE_NAMES[i].equals(value)) idx = i;
                                        }
                                        Prefs.setNavStyle(MainActivity.this, idx);
                                        applyBottomBarStyle();
                                        if (navStyleRowRef[0] != null && navStyleRowRef[0].value != null) {
                                            navStyleRowRef[0].value.setText(DockView.STYLE_NAMES[idx] + " ⇅");
                                        }
                                        toast("已切换底栏外观：" + DockView.STYLE_NAMES[idx]);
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
        // 2.30.348：净化时这一组也不建（线程 / 目录 / 清空都收，关掉净化原样回来）
        if (!pure) {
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
                // 2.30.347：开关视觉得跟着走。原来只改 prefs，点完开关还亮在旧状态，
                // 退出去再进来才对 —— 用户看到的就是「点了没反应」。
                accelRow.sw.setChecked(on);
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
        // 2.30.173：翻译相关的设置入口全部撤掉（只撤入口，功能都在）——
        //   「全局自动翻译」：开关下线，统一按打开跑；
        //   「翻译引擎」：2.30.172 已撤，TrEngine 按「现在真能用」的默认序自己跑。
        // 老用户以前手动关过的，这版一并回到打开，否则撤了入口就没地方再开回来。
        // 2.30.347：只在「还没打开」时写一次。原来每进一次设置就写一遍盘（apply 也过一遍
        // SharedPreferences 提交），进设置二十次就是二十次无意义写。
        if (!Prefs.autoTr(this)) Prefs.setAutoTr(this, true);

        // 2.30.173：「后台保活（电池优化）」整行移除（用户要求）。
        // Battery 类与 UpdateJob 都还在，只是不再给这条入口。

        // 2.30.173：「后台检查状态」整行移除（用户要求）；UpdateJob.status 仍可用于日志诊断。

        // 2.30.173：「预加载」入口撤掉（功能保留），默认统一走「极速」。
        // Preload 的档位逻辑一行没动，Prefs.preloadTier 的默认值已改成 TURBO(3)。
        // 想调只能改 Prefs.preload_tier —— 刻意不留入口。

        final SetRow threadRow = settingsLink(g2, "下载线程",
                "这次设的数就是硬顶：Wi-Fi、蜂窝都按它封顶（引擎另有 32 / 16 的硬上限）",
                Prefs.threads(this) + " 线程", null);
        threadRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 2.30.227：改成照稿的宫格选择器（推荐档挂角标、底下顺带颜色模式分段）
                pickThreads();
            }
        });
        Anim.press(threadRow.root, 0.99f);

        // 2.30.418：自建国内镜像（OSS / 七牛 / COS / 自建反代）。公共中转单线 500KB/s 上下，
        // 想跑到 20-30MB/s 只有「把包搬到国内 CDN」这一条路 —— 这里给个口子自己填。
        final SetRow[] mirrorRef = new SetRow[1];
        final SetRow mirrorRow = settingsLink(g2, "国内镜像前缀（自建 OSS / 七牛）",
                "一行一个，支持「前缀+原地址」或 {url} 占位；填了就排在公共中转前面。空着=只用公共中转",
                mirrorLabel(Prefs.dlMirror(this)),
                new Runnable() {
                    @Override
                    public void run() {
                        askText("国内镜像前缀（一行一个）", Prefs.dlMirror(MainActivity.this),
                                new StringCb() {
                                    @Override
                                    public void onText(String v) {
                                        String s2 = v == null ? "" : v.trim();
                                        Prefs.setDlMirror(MainActivity.this, s2);
                                        // 2.30.468：保存/清空后行内读数就地更新，不再停在「未填」
                                        SetRow mr = mirrorRef[0];
                                        if (mr != null && mr.value != null) {
                                            mr.value.setText(mirrorLabel(s2) + " ›");
                                        }
                                        Toast.makeText(MainActivity.this,
                                                s2.isEmpty() ? "已清空，只用公共中转" : "已保存，下一次下载生效",
                                                Toast.LENGTH_SHORT).show();
                                    }
                                });
                    }
                });
        mirrorRef[0] = mirrorRow;

        // 同时下载任务数：默认 1（串行最稳），最多 2 条
        final SetRow parRow = settingsLink(g2, "最多同时下载任务数",
                "同时开 2 条会更吃内存与带宽，一般留在 1",
                Prefs.dlMax(this) + " 条", null);
        parRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 2.30.468：当前值要跟选项原文对上，否则单选弹窗认不出当前项（「1 条」≠「1 条（推荐）」）
                String curPar = Prefs.dlMax(MainActivity.this) >= 2 ? "2 条" : "1 条（推荐）";
                pick("最多同时下载任务数", new String[]{"1 条（推荐）", "2 条"},
                        curPar, new Pick() {
                            @Override
                            public void on(String value) {
                                int n = "2 条".equals(value) ? 2 : 1;
                                Prefs.setDlMax(MainActivity.this, n);
                                if (engine != null) engine.setMaxRunning(n);
                                // 2.30.468：补回尾部箭头，别把胶囊的 › 弄丢
                                if (parRow.value != null) parRow.value.setText(n + " 条 ›");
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
        }   // 2.30.348：下载与安装组（净化时不建）

        // ---------------------------------------------------------- 3 关注与更新
        // 2.30.348：净化时关注 tab 都没了，这组开关一起收
        if (!pure) {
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
        }   // 2.30.348：关注与更新组（净化时不建）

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
        // 2.30.226 照稿：紧跟摘要行下面铺一条四格小账（内存 / 数据 / 日志 / 临时）
        final LinearLayout[] stripCells = settingsStrip(g4);
        // 2.30.347：摘要行和四格原来各起一条线程、各跑一遍 MemDiag.snap（都要遍历目录）——
        // 进一次设置扫两遍盘。合成一次扫，两边一起填。
        refreshStoreSummary(memRow, stripCells);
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
                // 2.30.347：同上，开关视觉跟 prefs 对齐
                autoRow.sw.setChecked(on);
                toast(on ? "已开启：缓存超 24MB 时后台自动清到 70%" : "已关闭：缓存只在你手动点「图标 / 头像缓存」时清");
            }
        });
        autoRow.root.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                long freed = CacheCleaner.trimNow(MainActivity.this);
                autoRow.sub.setText("当前缓存 " + Fmt.size(CacheCleaner.used(MainActivity.this))
                        + " · 上限 24MB，超了自动按最久没用清");
                // 2.30.347：清完顺手把上面「图标 / 头像缓存」那格的数也刷新，别留旧数
                cacheRow.value.setText(Fmt.size(ImageLoader.totalUsed()));
                toast(freed > 0 ? "已清出 " + Fmt.size(freed) : "没超上限，不用清");
                return true;
            }
        });
        Anim.press(autoRow.root, 0.99f);
        // 2.30.468：下载任务实际落在 engine.downloadDir()（files/Download）；OutDir.root 只是它下面
        // 的「迅流输出」子目录（编译产物/日志/报错）。这里显示真实保存目录名，点进去第一张卡就是它
        settingsLink(g4, "保存目录", null, engine != null ? engine.downloadDir().getName()
                        : OutDir.root(this).getName(), new Runnable() {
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
        // 2.30.347：净化模式说好要隐藏「日志诊断」，原来这一组照样铺出来 —— 文案和界面对不上。
        // 净化时整组不建，关掉净化自动回来（数组指针不用管，本来就不留）。
        if (!pure) {
            LinearLayout g5 = settingsGroup(body, "日志与诊断");
            // 2.30.419：闪退取证。用户只要点一下「复制」，把这段发过来就能定位；
            // 没有崩溃时显示「无」，不误导。
            final String lastCrash = com.xunliu.downloader.log.CrashLog.lastCrash(this);
            settingsLink(g5, "上次闪退 · 复制堆栈",
                    "机型 / 系统版本 / 线程 / 完整堆栈，点一下复制到剪贴板",
                    lastCrash == null ? "没有记录" : "有 · 点我复制",
                    new Runnable() {
                        @Override
                        public void run() {
                            String txt = com.xunliu.downloader.log.CrashLog.lastCrash(MainActivity.this);
                            if (txt == null || txt.trim().isEmpty()) {
                                toast("没有记录：这版以来还没崩过");
                                return;
                            }
                            try {
                                android.content.ClipboardManager cm =
                                        (android.content.ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
                                if (cm != null) {
                                    cm.setPrimaryClip(android.content.ClipData.newPlainText("crash", txt));
                                    toast("已复制，发给开发者即可定位");
                                }
                            } catch (Throwable t) {
                                toast("复制失败：" + t);
                            }
                        }
                    });
            final SetRow[] safeRef = new SetRow[1];
            final SetRow safeRow = settingsLink(g5, "安全模式",
                    "连续两次崩溃后会自动打开：关掉动效、宠物、公告自动弹，先让界面能进去",
                    Prefs.safeMode(this) ? "已开" : "已关",
                    new Runnable() {
                        @Override
                        public void run() {
                            boolean on = !Prefs.safeMode(MainActivity.this);
                            Prefs.setSafeMode(MainActivity.this, on);
                            // 2.30.468：行内「已开/已关」就地翻面，不再点了没反应
                            SetRow sr = safeRef[0];
                            if (sr != null && sr.value != null) sr.value.setText((on ? "已开" : "已关") + " ›");
                            toast(on ? "安全模式已开：重启后生效" : "安全模式已关");
                        }
                    });
            safeRef[0] = safeRow;
            settingsLink(g5, "系统日志", null, null, new Runnable() {
                @Override
                public void run() {
                    close.run();
                    startActivity(new Intent(MainActivity.this, LogActivity.class));
                }
            });
            // 高级模式 / 排障：整块收进子页，主页面只留一个入口
            final SetRow advRow = settingsLink(g5, "高级模式 · 排障入口", null,
                    advancedOn() ? "已开启" : "关闭", new Runnable() {
                        @Override
                        public void run() {
                            showAdvancedPage();
                        }
                    });
        }

        // ---------------------------------------------------------- 5.5 音乐接口 · 内置会员号（2.30.396）
        // 登录入口撤了：普通用户不需要、也不该知道这号是谁的。全软件统一走内置号 / 账号池。
        // 维护通道留着：连点「内置会员号」5 下 → 打开登录页（给自己换 Cookie 用）。
        if (!pure) {
            final LinearLayout gNe = settingsGroup(body, "音乐接口 · 内置会员号");
            final int[] taps = {0};
            final long[] lastTap = {0};
            final SetRow neRow = settingsLink(gNe, "当前用的号",
                    "全国统一走会员池，不需要自己登录；只用于搜歌取流，不读歌单、不碰账号数据",
                    neSourceText(),
                    null);
            neRow.root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    long now = System.currentTimeMillis();
                    if (now - lastTap[0] < 2000) taps[0]++;
                    else taps[0] = 1;
                    lastTap[0] = now;
                    if (taps[0] >= 5) {
                        taps[0] = 0;
                        try {
                            startActivity(new Intent(MainActivity.this, NeLoginActivity.class));
                            toast("维护入口：登录后点「导出我的 Cookie」换号");
                        } catch (Throwable t) {
                            toast("打不开：" + t);
                        }
                        return;
                    }
                    Tip.show(MainActivity.this, "现在是：" + neSourceText()
                            + "；点 5 下进维护登录");
                }
            });

            final SetRow[] poolNowRef = new SetRow[1];
            final SetRow[] poolUrlRef = new SetRow[1];
            final SetRow poolUrlRow = settingsLink(gNe, "账号池地址（多号轮换）",
                    "填一个能直读 Cookie 文本的 URL，一行一个号（也可带 # 注释）；"
                            + "号越多，全国用户分摊越均匀，单号越不容易被限",
                    Prefs.neePoolUrl(this).isEmpty() ? "未填" : shortUrl(Prefs.neePoolUrl(this)),
                    new Runnable() {
                        @Override
                        public void run() {
                            askText("账号池地址", Prefs.neePoolUrl(MainActivity.this),
                                    new StringCb() {
                                        @Override
                                        public void onText(String v) {
                                            String s2 = v == null ? "" : v.trim();
                                            Prefs.setNeePoolUrl(MainActivity.this, s2);
                                            // 2.30.468：行内地址就地回写
                                            SetRow ur = poolUrlRef[0];
                                            if (ur != null && ur.value != null) {
                                                ur.value.setText((s2.isEmpty() ? "未填" : shortUrl(s2)) + " ›");
                                            }
                                            if (s2.isEmpty()) {
                                                Prefs.setNeePoolCookie(MainActivity.this, "");
                                                // 2.30.468：内存里的旧池也要清，否则界面说只剩内置号、实际还在用旧账号
                                                Netease.clearPool();
                                                SetRow pr = poolNowRef[0];
                                                if (pr != null && pr.value != null) pr.value.setText(nePoolCountText() + " ›");
                                                if (neRow.value != null) neRow.value.setText(neSourceText() + " ›");
                                                toast("池子地址已清空，只剩内置号");
                                                return;
                                            }
                                            toast("已保存，正在拉…");
                                            final SetRow nowRow = poolNowRef[0];
                                            final SetRow curRow = neRow;
                                            Netease.refreshPool(MainActivity.this, new Runnable() {
                                                @Override
                                                public void run() {
                                                    if (nowRow != null && nowRow.value != null) nowRow.value.setText(nePoolCountText() + " ›");
                                                    if (curRow != null && curRow.value != null) curRow.value.setText(neSourceText() + " ›");
                                                }
                                            });
                                        }
                                    });
                        }
                    });

            poolUrlRef[0] = poolUrlRow;
            final SetRow poolNowRow = settingsLink(gNe, "立即刷新池子",
                    "换号后立刻拉新的，不用等下次启动",
                    nePoolCountText(),
                    null);
            poolNowRef[0] = poolNowRow;
            poolNowRow.root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (Prefs.neePoolUrl(MainActivity.this).isEmpty()) {
                        toast("还没填池子地址");
                        return;
                    }
                    toast("正在拉…");
                    final SetRow nowRow = poolNowRow;
                    final SetRow curRow = neRow;
                    Netease.refreshPool(MainActivity.this, new Runnable() {
                        @Override
                        public void run() {
                            if (nowRow != null && nowRow.value != null) nowRow.value.setText(nePoolCountText() + " ›");
                            if (curRow != null && curRow.value != null) curRow.value.setText(neSourceText() + " ›");
                            toast("账号池已刷新：" + nePoolCountText());
                        }
                    });
                }
            });
            Anim.press(poolNowRow.root, 0.99f);
        }

        // ---------------------------------------------------------- 6 关于与更新
        LinearLayout g6 = settingsGroup(body, "关于与更新");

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
                // 2.30.347：连点第 2~4 下不再重复打网络。原来每一下都弹「正在检查更新…」
                // 并走一次 SelfUpdate.manual，点五下等于连查四次更新。
                if (taps[0] == 1) {
                    Tip.show(MainActivity.this, "正在检查更新…");
                    SelfUpdate.manual(MainActivity.this, null);
                }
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

    /** 当前网易云这条用的是谁的号，给设置页显示。 */
    private String neSourceText() {
        String src = Netease.source();
        // 2.30.404：不显示号池规模、不显示"内置号"字样 —— 只说这条路是通的
        if ("pool".equals(src)) return "统一会员池 · 已就绪";
        if ("builtin".equals(src)) return "统一会员池 · 已就绪";
        if ("user".equals(src)) return "本机登录的号";
        return "没有可用号（只能试听）";
    }

    /**
     * 2.30.347：把开关类偏好拨回代码里的默认值（跟 Prefs 各 getter 的兜底值一一对齐）。
     * 不碰 purify / 配色 / 令牌 / 关注列表 / 下载记录 —— 那些是内容或用户数据，不是「开关」。
     * 线程按 8（Prefs.threads 默认）、宠物大小按 44（设置页「标准」档）。
     */
    private void resetSwitches() {
        Prefs.setAnimOn(this, true);
        Anim.ON = true;
        Prefs.setVibrateDone(this, true);
        Prefs.setWifiOnly(this, false);
        Prefs.setAutoInstall(this, true);
        Prefs.setAutoCheck(this, true);
        Prefs.setNotifyFollow(this, true);
        Prefs.setFollowFirstUpdate(this, true);
        Prefs.setFollowHideInstalled(this, false);
        Prefs.setAutoCache(this, true);
        Prefs.setAccel(this, true);
        Prefs.setPetQuiet(this, false);
        Prefs.setPetCouple(this, false);
        Prefs.setPetAlpha(this, false);
        Prefs.setPetSizeDp(this, 44);
        Prefs.setDlMax(this, 1);
        Prefs.setDlSingle(this, false);
        Prefs.setThreads(this, 8);
        if (engine != null) {
            engine.setGhProxy(true);
            engine.setMaxRunning(1);
        }
        applyPetNow();
        if (panel != null && panel.isOpen()) panel.rebuild();
    }

    /**
     * 2.30.347：设置页「存储与缓存」一次扫描填两处 ——
     * 摘要行（MemDiag.brief）和四格小账（内存 / 数据 / 日志 / 临时）。
     * 原来 refreshMemSummary 与 refreshStrip 各起一条线程各跑一次 MemDiag.snap，
     * 进一次设置遍历两遍目录，还互相抢 IO。
     */
    private void refreshStoreSummary(final SetRow row, final LinearLayout[] cells) {
        if (cells == null || cells.length < 4) return;
        new Thread(new Runnable() {
            @Override
            public void run() {
                MemDiag.Snap s = null;
                final String[] txt = new String[4];
                try {
                    s = MemDiag.snap(MainActivity.this, engine);
                    txt[0] = Fmt.size(s.pssKb * 1024L);
                    txt[1] = Fmt.size(s.filesDir + s.cacheDir + s.spBytes);
                    txt[2] = Fmt.size(s.logBytes);
                    txt[3] = Fmt.size(s.tempBytes);
                } catch (Throwable t) {
                    txt[0] = "—";
                    txt[1] = "—";
                    txt[2] = "—";
                    txt[3] = "—";
                }
                final MemDiag.Snap snap = s;
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (isFinishing()) return;
                        if (snap != null && row != null && row.sub != null) {
                            row.sub.setText(MemDiag.brief(snap));
                        }
                        for (int i = 0; i < 4; i++) {
                            Object o = cells[i].getTag();
                            if (o instanceof TextView) ((TextView) o).setText(txt[i]);
                        }
                    }
                });
            }
        }, "store-summary").start();
    }
    /**
     * 2.30.226 照稿：存储组里那条四格小账 —— 4 列等宽、6dp 间距，
     * 每格浅紫底 + 1px #ECE7FC 边 + 10dp 圆角，上 12sp 粗数字、下 10sp 灰键名。
     */
    private LinearLayout[] settingsStrip(LinearLayout card) {
        final boolean dark = Ui.isDark(this);
        if (card.getChildCount() > 0) card.addView(settingsDivider());
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.HORIZONTAL);
        wrap.setPadding(0, dp(8), 0, dp(10));
        card.addView(wrap, new LinearLayout.LayoutParams(-1, -2));

        String[] keys = {"内存", "数据", "日志", "临时"};
        LinearLayout[] cells = new LinearLayout[4];
        for (int i = 0; i < 4; i++) {
            LinearLayout cell = new LinearLayout(this);
            cell.setOrientation(LinearLayout.VERTICAL);
            android.graphics.drawable.GradientDrawable g =
                    new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setCornerRadius(dp(10));
            g.setColor(dark ? 0xFF221E30 : 0xFFF7F5FF);
            g.setStroke(Math.max(1, dp(1)), dark ? 0xFF322C46 : 0xFFECE7FC);
            cell.setBackground(g);
            cell.setPadding(dp(4), dp(6), dp(4), dp(6));

            TextView val = new TextView(this);
            val.setText("—");
            val.setTextSize(12f);
            val.setIncludeFontPadding(false);
            val.setGravity(Gravity.CENTER);
            val.getPaint().setFakeBoldText(true);
            val.setTextColor(dark ? 0xFFF2EFFA : 0xFF2B2445);
            cell.addView(val);

            TextView key = new TextView(this);
            key.setText(keys[i]);
            key.setTextSize(10f);
            key.setIncludeFontPadding(false);
            key.setGravity(Gravity.CENTER);
            key.setTextColor(dark ? 0xFF9A93AE : 0xFF857D9C);
            key.setPadding(0, dp(3), 0, 0);
            cell.addView(key);

            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i < 3) lp.rightMargin = dp(6);
            wrap.addView(cell, lp);
            cell.setTag(val);
            cells[i] = cell;
        }
        return cells;
    }

    // 2.30.347：refreshStrip 已并入上面的 refreshStoreSummary —— 同一次扫描同时填摘要行和四格，
    // 不再各起一条线程各遍历一遍目录。



    // ---------------------------------------------------------------- 内存与存储详情

    private void showMemPage() {
        // 2.30.227 照稿：底部上滑、86% 高，页脚固定「刷新数据 / 清理缓存 N」
        final Dialog page = sheetPage("内存与存储详情", "实时进程内存与本地缓存占用", true);
        final LinearLayout holder = sheetBodyOf(page);
        buildMemPage(holder, page);

        LinearLayout foot = sheetFootOf(page);
        sheetBtn(foot, "刷新数据", false, new Runnable() {
            @Override
            public void run() {
                rebuildMem(holder, page);
            }
        });
        // 2.30.347：按钮上的数跟着清理结果走。原来清完只重建了上半页，
        // 页脚还挂着清理前的「清理缓存 12.3 MB」，看着像没清掉。
        // 2.30.468：按钮数换成 totalUsed（含圆角缩略图缓存），跟设置页「图标 / 头像缓存」和
        // MemDiag.clearImage() 的统计口径一致；原来用 cacheUsed 少算一块。
        final TextView[] clearBtn = new TextView[1];
        clearBtn[0] = sheetBtn(foot, "清理缓存 " + Fmt.size(ImageLoader.totalUsed()), true, new Runnable() {
            @Override
            public void run() {
                final long freed = MemDiag.clearImage();
                toast(freed > 0 ? "已清图片缓存，释放 " + Fmt.size(freed) : "图片缓存本来就是空的");
                if (clearBtn[0] != null) clearBtn[0].setText("清理缓存 " + Fmt.size(ImageLoader.totalUsed()));
                rebuildMem(holder, page);
            }
        });
        // 2.30.468：这页清完图片/日志/断点后，主设置页后面的「图标 / 头像缓存」「内存与存储详情」
        // 和四格小账还是旧数；关页时主设置就地重建
        page.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dialog) {
                rebuildSettingsIfOpen();
            }
        });
        Ui.showSafe(page);
    }

    /**
     * 细账 + 清理入口。数值在后台线程算（要遍历文件），算完回主线程填进已有的行里，
     * 不重建整页 —— 避免「点一下按钮页面闪一下」。
     */
    private void buildMemPage(final LinearLayout holder, final Dialog page) {
        holder.removeAllViews();

        LinearLayout g1 = metricGroup(holder, "进程内存");
        final SetRow pssRow = settingsStatus(g1, "本进程占用（PSS）", "Java + Native + Graphics 合计", "统计中…");
        final SetRow sysRow = settingsStatus(g1, "系统可用 / 总内存", "可用低于 15% 时系统会开始杀后台", "统计中…");
        final SetRow javaRow = settingsStatus(g1, "Java 堆", "对象都在这里，图片缓存是大头", "统计中…");
        final SetRow natRow = settingsStatus(g1, "Native 堆", "Bitmap、压缩流、字体", "统计中…");
        final SetRow gfxRow = settingsStatus(g1, "Graphics", "显存/绘制缓冲（系统估算）", "统计中…");
        final SetRow thRow = settingsStatus(g1, "线程数", "本进程全部线程（含系统线程），下载相关单列", "统计中…");

        LinearLayout g2 = metricGroup(holder, "缓存与文件");
        final SetRow imgRow = settingsStatus(g2, "图片 / 头像缓存", null, "统计中…");
        final SetRow logRow = settingsStatus(g2, "日志", null, "统计中…");
        final SetRow tempRow = settingsStatus(g2, "未完成下载的临时文件", "断点数据，删了要重下", "统计中…");
        final SetRow doneRow = settingsStatus(g2, "已完成记录", "只统计，清理时不动本地文件", "统计中…");
        final SetRow spRow = settingsStatus(g2, "SharedPreferences", "设置项（不会清理）", "统计中…");
        final SetRow apiRow = settingsStatus(g2, "接口 JSON 缓存", "GitHub 响应，内存压力时自动缩", "统计中…");
        final SetRow cacheRow = settingsStatus(g2, "应用缓存目录", "cache/（系统可随时回收）", "统计中…");

        // ---------------- 存储分账：安装包几兆，数据却占 1GB 时，答案一定在这几行里
        LinearLayout g2s = metricGroup(holder, "存储占用（按目录）");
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
        LinearLayout g3 = metricGroup(holder, "清理");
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
                        // 分账显示：总数 + 其中下载分片/任务池，避免「47 个」跟下载页「16 线程」打架
                        thRow.value.setText(s.threads + " 个 · 下载 " + s.threadDl
                                + " + 任务 " + s.threadTask
                                + (s.threads - s.threadDl - s.threadTask > 0
                                ? " · 其余系统 " + (s.threads - s.threadDl - s.threadTask) : ""));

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
        // 2.30.347：跟随时必须显示「跟随系统」。原来只看 Prefs.dark，选了跟随系统那行还写「深色 / 浅色」，
        // 跟选择器里的三格对不上（选择器本身一直是对的，走 darkModeIndex）。
        int i = darkModeIndex();
        if (i == 0) return "跟随系统";
        return i == 2 ? "深色" : "浅色";
    }

    /** 高级模式与排障子页：单线程 / 源码解包这些低频项都搬进来。 */
    private void showAdvancedPage() {
        final Dialog page = pageDialog("高级模式 · 排障");
        LinearLayout card = page.findViewById(R.id.card);
        final LinearLayout holder = new LinearLayout(this);
        holder.setOrientation(LinearLayout.VERTICAL);
        card.addView(holder);
        buildAdvancedRows(holder, page);
        // 2.30.468：子页里切了「开启高级模式」/单线程，关掉子页后主设置那两行还显示旧状态；
        // dismiss 时主设置页就地重建，读数立即对齐
        page.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dialog) {
                rebuildSettingsIfOpen();
            }
        });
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
        // 2.30.226 照稿：⇅ / › 并进右侧那枚胶囊，不再单挂一枚箭头
        String label = value == null ? "" : value;
        String sym = symbol == null ? "›" : symbol;
        if (!label.contains(sym)) label = label.isEmpty() ? sym : label + " " + sym;
        final SetRow r = settingsRow(card, title, sub, false, label);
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
        // 2.30.369：统一玻璃小窗（原来是系统 AlertDialog，白底直角跟主题对不上）
        MenuSheet.confirm(this, title, msg, okText, yes, "取消", null);
    }

    /** 子页（2.30.444）：居中大圆角白卡 + 内部滚动，固定 82% 可用高度；内容自己拼在 R.id.card 里。 */
    private Dialog pageDialog(String title) {
        final Dialog d = new SheetDialog(this);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout root = CenterSheet.card(this, d, title, null);
        ScrollView sv = new ScrollView(this);
        sv.setId(R.id.settingsScroll);
        sv.setFillViewport(true);
        sv.setVerticalScrollBarEnabled(false);
        LinearLayout card = new LinearLayout(this);
        card.setId(R.id.card);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(0, dp(4), 0, dp(4));
        sv.addView(card, new android.widget.FrameLayout.LayoutParams(-1, -2));
        root.addView(sv, new LinearLayout.LayoutParams(-1, 0, 1f));
        root.setLayoutParams(new ViewGroup.LayoutParams(-1, -1));
        d.setContentView(root, new ViewGroup.LayoutParams(-1, -1));
        CenterSheet.prepare(this, d, root, (int) (Ui.usableHeight(this) * 0.82f));
        return d;
    }

    /**
     * 下载任务子页：主设置页不再放「继续全部 / 清空已完成」这两个危险按钮，
     * 挪到这里，而且都要二次确认。
     */
    private void showDownloadsPage() {
        final Dialog d = sheetPage("下载任务 · 进度与历史", "当前队列概览与快捷操作", false);
        final LinearLayout body = sheetBodyOf(d);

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

        secLabel(body, "当前状态");
        // 2×2 四个格子
        String[][] tiles = {
                {"☰", "purple", total + " 个", "任务总数"},
                {"↓", "blue", running + " 个", "进行中"},
                {"✓", "green", done + " 个", "已完成"},
                {"!", "red", failed + " / " + paused, "失败 / 暂停"}
        };
        for (int r = 0; r < 2; r++) {
            LinearLayout row = new LinearLayout(this);
            row.setOrientation(LinearLayout.HORIZONTAL);
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.topMargin = dp(8);
            body.addView(row, rlp);
            for (int c = 0; c < 2; c++) {
                String[] t = tiles[r * 2 + c];
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, -2, 1f);
                if (c == 1) clp.leftMargin = dp(8);
                row.addView(statTile(t[0], t[1], t[2], t[3]), clp);
            }
        }

        TextView lab2 = secLabel(body, "打开");
        LinearLayout.LayoutParams l2 = new LinearLayout.LayoutParams(-1, -2);
        l2.topMargin = dp(10);
        body.removeView(lab2);
        body.addView(lab2, l2);
        actionCard(body, "↓", "blue", "进入下载页", "每条任务的进度、换线、删除、安装", false,
                new Runnable() {
                    @Override
                    public void run() {
                        d.dismiss();
                        openDownloads();
                    }
                });

        TextView lab3 = secLabel(body, "操作（需要确认）");
        body.removeView(lab3);
        LinearLayout.LayoutParams l3 = new LinearLayout.LayoutParams(-1, -2);
        l3.topMargin = dp(12);
        body.addView(lab3, l3);
        actionCard(body, "▶", "purple", "继续全部任务", "把暂停 / 失败的任务全部恢复；已完成的不动",
                false, new Runnable() {
                    @Override
                    public void run() {
                        confirm("继续全部任务", "会把所有暂停、失败的任务重新排进队列。\n已完成的不受影响。",
                                "全部继续", new Runnable() {
                                    @Override
                                    public void run() {
                                        engine.resumeAll();
                                        refresh();
                                        toast("已恢复全部任务");
                                        d.dismiss();
                                    }
                                });
                    }
                });
        actionCard(body, "🗑", "red", "清空已完成记录", "只清列表记录，已经下好的文件不动",
                true, new Runnable() {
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
                                        d.dismiss();
                                    }
                                });
                    }
                });

        LinearLayout foot = sheetFootOf(d);
        sheetBtn(foot, "关闭", false, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        });
        sheetBtn(foot, "进入下载页", true, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
                openDownloads();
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
        final Dialog d = sheetPage("存储与缓存", "保存目录与本地缓存管理", true);
        final LinearLayout body = sheetBodyOf(d);

        secLabel(body, "保存目录");
        dirCard(body, "📦", "purple", "APK / 安装包", "下载完成的任务落在这里", engine.downloadDir());
        dirCard(body, "📋", "amber", "日志", "JSON 行，按大小轮转", new File(getFilesDir(), "logs"));
        dirCard(body, "🛠", "blue", "编译产物", "云端编译的 APK / 日志 / 报错", OutDir.root(this));
        dirCard(body, "⚠", "red", "报错说明", "编译失败原因，逐行看得懂",
                OutDir.sub(this, OutDir.ERR));

        TextView lab = secLabel(body, "缓存");
        body.removeView(lab);
        LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(-1, -2);
        lp2.topMargin = dp(14);
        body.addView(lab, lp2);
        actionCard(body, "🖼", "purple", "图标 / 头像缓存",
                "当前 " + Fmt.size(ImageLoader.totalUsed()) + " · 只清内存里的图，不动下载和关注",
                false, new Runnable() {
                    @Override
                    public void run() {
                        ImageLoader.clearCache();
                        toast("图片缓存已清理");
                        d.dismiss();
                    }
                });

        LinearLayout foot = sheetFootOf(d);
        sheetBtn(foot, "关闭", false, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
            }
        });
        sheetBtn(foot, "清图片缓存", true, new Runnable() {
            @Override
            public void run() {
                ImageLoader.clearCache();
                toast("图片缓存已清理");
                d.dismiss();
            }
        });
        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dialog) {
                rebuildSettingsIfOpen();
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
    /**
     * 2.30.234：玻璃壳（dockBg）的几何完全照抄图标条（navBar）。
     * 两处曾经各算一套边距（壳 navigationBarHeight()+16dp / 条 bars.bottom+10dp），
     * 首帧 inset 未就绪时差 20 多 dp，真机上就是壳比图标条高一截。
     * 所有改 navBar LayoutParams 的地方，后面都跟一次本方法。
     */
    private void syncDockLp() {
        try {
            if (navBar == null || dockBg == null) return;
            ViewGroup.LayoutParams np = navBar.getLayoutParams();
            if (!(np instanceof ViewGroup.MarginLayoutParams)) return;
            ViewGroup.MarginLayoutParams a = (ViewGroup.MarginLayoutParams) np;
            ViewGroup.LayoutParams bp = dockBg.getLayoutParams();
            android.widget.FrameLayout.LayoutParams fb;
            if (bp instanceof android.widget.FrameLayout.LayoutParams) {
                fb = (android.widget.FrameLayout.LayoutParams) bp;
            } else {
                fb = new android.widget.FrameLayout.LayoutParams(
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT,
                        android.widget.FrameLayout.LayoutParams.WRAP_CONTENT);
                dockBg.setLayoutParams(fb);
            }
            boolean changed = fb.width != a.width || fb.height != a.height
                    || fb.leftMargin != a.leftMargin || fb.rightMargin != a.rightMargin
                    || fb.bottomMargin != a.bottomMargin || fb.topMargin != a.topMargin;
            fb.width = a.width;
            fb.height = a.height;
            fb.leftMargin = a.leftMargin;
            fb.rightMargin = a.rightMargin;
            fb.bottomMargin = a.bottomMargin;
            fb.topMargin = a.topMargin;
            fb.gravity = Gravity.BOTTOM | Gravity.CENTER_HORIZONTAL;
            if (changed) dockBg.setLayoutParams(fb);
        } catch (Throwable ignored) {
        }
    }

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
                        // 2.30.475：底栏壳由 DockView 自绘，转屏后绝不能再把 navBar 的胶囊背景挂回来，
                        // 否则两层叠一起、样式切换被盖住。下边距统一 16dp，和 setupNav / insets 对齐。
                        navBar.setBackground(null);
                        navBar.setClipToOutline(false);
                        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) navBar.getLayoutParams();
                        lp.bottomMargin = navigationBarHeight() + dp(16);
                        navBar.setLayoutParams(lp);
                        applyDockSlots();
                        syncDockLp();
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
        // 2.30.369：统一输入弹窗
        MenuSheet.input(this, title, title, initial, "保存", new MenuSheet.TextCb() {
            @Override
            public void onText(String v) {
                if (cb != null) cb.onText(v);
            }
        });
    }

    /** 接口地址显示成短域名，别让一行被一长串 URL 撑爆。 */
    private String shortUrl(String u) {
        if (u == null || u.trim().isEmpty()) return "内置";
        String s = u.trim().replace("https://", "").replace("http://", "");
        if (s.endsWith("/")) s = s.substring(0, s.length() - 1);
        return s.length() > 26 ? s.substring(0, 26) + "…" : s;
    }

    /** 2.30.468：国内镜像前缀行显示的短串；多行/分隔符开头也不越界。 */
    private String mirrorLabel(String raw) {
        if (raw == null || raw.trim().isEmpty()) return "未填";
        String r = raw.trim();
        String[] ps = r.split("[\\n,;\\s]+");
        String first = ps.length > 0 ? ps[0] : r;
        return shortUrl(first == null || first.isEmpty() ? r : first);
    }

    /** 2.30.468：设置页两个池子读数共用一个口径，刷新后就地回写。 */
    private String nePoolCountText() {
        int n = Netease.poolCount();
        return n > 0 ? ("池子里 " + n + " 个号") : "只剩内置号";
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
