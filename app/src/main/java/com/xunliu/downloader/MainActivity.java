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


    private static final int ACCENT = 0xFF3B7BF6;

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
    private static boolean rootToasted = false;
    private EditText searchInput;
    private TextView storeLabel;
    private TextView storeHint;
    private RecyclerView repoList;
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
    private static final int REC_MAX = 30;
    private boolean searchingMode = false;
    private int recPage = 0;
    private String recQuery = null;
    private int recRetry = 0;
    /** 「换一批」为了凑够条数已经补了几轮（每次换一批清零）。 */
    private int recFill = 0;
    private final java.util.Set<String> seen = new java.util.HashSet<>();
    private TextView pullTip;
    private final java.util.Map<String, TextView> catChips = new java.util.LinkedHashMap<>();
    private TextView btnMore;
    private LinearLayout quickRow;
    private LinearLayout historyRow;
    private View quickScroll;
    private View catScroll;
    // 热门筛选项：跟手机版「探索 → 热门」顶部那三个一致
    private String trendSince = "daily";
    private String trendLang = "";
    private String trendSpoken = "zh";
    private LinearLayout trendBar;
    private TextView trendChipSince, trendChipLang, trendChipSpoken;
    private View historyScroll;
    private String currentCat = "全部";
    private boolean loadingStore = false;
    private View repoSkeleton;

    /** 骨架延迟显示的时长（2.16.4）：200ms 内数据回来就一次都不显示。 */
    private static final long SKELETON_DELAY_MS = 200;

    /** 「换一批 / 加载更多」连点节流间隔（2.16.4）。 */
    private static final long TAP_GAP_MS = 600;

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
        CrashGuard.install(this);

        // Android 15+ 强制 edge-to-edge，这里显式接管系统栏，避免内容被状态栏/导航栏压住
        WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
        // 系统栏区域透出来的是极光，不是系统默认的黑底
        try {
            android.view.Window w = getWindow();
            if (android.os.Build.VERSION.SDK_INT < 35) {
                w.setStatusBarColor(0x00000000);
                w.setNavigationBarColor(0x00000000);
            }
            w.setBackgroundDrawableResource(R.drawable.bg_aurora_glass);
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
            titleV.setTextSize(33f);
            titleV.setTextColor(Ui.col(this, R.color.ink));
        }
        TextView ver = findViewById(R.id.verChip);
        if (ver != null) {
            ver.setText("v" + AppConfig.VERSION_NAME + " · 站内直下 · 云端编译");
            ver.setBackground(Ui.chip(this, 14f));
            ver.setVisibility(View.GONE);   // 2.18.3：目标稿把版本号放进副标题，首页不再顶一个 chip
        }
        refreshHomeSub();
        View topRefresh = findViewById(R.id.topRefresh);
        if (topRefresh != null) {
            topRefresh.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Track.click("MainActivity", "顶栏刷新");
                    refreshHomeSub();
                    loadRecommend(true);
                }
            });
        }
        View checkPill = findViewById(R.id.checkPill);
        if (checkPill != null) {
            checkPill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Track.click("MainActivity", "检查更新胶囊");
                    SelfUpdate.manual(MainActivity.this, null);
                }
            });
        }

        engine = DownloadEngine.get(this);
        engine.setListener(this);

        scroll = findViewById(R.id.scroll);
        content = findViewById(R.id.content);
        content.setPadding(dp(20), statusBarHeight() + dp(14), dp(20), dp(150));

        navBar = findViewById(R.id.navBar);

        // 全局悬浮机器人：不在某个 tab 里，挂在最外层，切页面也不消失
        attachBotBall();

        // 整个主界面塞进一块圆角屏幕里：外侧留一点边，四个角是圆的
        View rootView = findViewById(R.id.root);
        if (rootView != null) {
            rootView.setBackground(Ui.sheetBg(this, 30f));
            Ui.clipRound(rootView, 30f);
            int edge = dp(9);
            rootView.setPadding(edge, dp(4), edge, edge);
        }



        View uploadEntry = findViewById(R.id.uploadEntry);
        if (uploadEntry != null) {
            uploadEntry.setBackground(Ui.glass(this, 20f));
            ((View) findViewById(R.id.uploadIconBox)).setBackground(
                    Ui.gradient(this, 12f, BTN_FROM, BTN_TO));
            uploadEntry.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    startActivity(new Intent(MainActivity.this, UploadActivity.class));
                }
            });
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
        scroll.post(new Runnable() {
            @Override
            public void run() {
                buildCatRow();
                buildTrendBar();
                setupPullRefresh();
                loadRecommend(true);
            }
        });
        buildQuickEntries();
        attachSearchFab();
        enterAnimation();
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
        sub.setText("已关注 " + n + " · 可更新 " + upd
                + "\n版本 v" + AppConfig.VERSION_NAME + " (" + AppConfig.VERSION_CODE + ")");
        sub.setTextColor(Ui.col(this, R.color.ink_sub));
        sub.setTextSize(12.5f);
        sub.setLineSpacing(dp(3), 1f);
    }

    /** 快捷入口（4 个）：填进首页 XML 里的 quickBox 玻璃卡。 */
    private void buildQuickEntries() {
        LinearLayout row = findViewById(R.id.quickBox);
        if (row == null || row.getChildCount() > 0) return;
        String[] icons = {"↓", "♥", "↑", "≡"};
        String[] labels = {"下载任务", "关注更新", "上传源码", "日志诊断"};
        final Runnable[] acts = new Runnable[]{
                new Runnable() { public void run() { openDownloads(); } },
                new Runnable() { public void run() { openPanel(HomePanel.TAB_FOLLOW); } },
                new Runnable() { public void run() {
                    startActivity(new android.content.Intent(MainActivity.this, UploadActivity.class)); } },
                new Runnable() { public void run() {
                    startActivity(new android.content.Intent(MainActivity.this, LogActivity.class)); } }
        };
        for (int i = 0; i < 4; i++) {
            final Runnable act = acts[i];
            LinearLayout tile = new LinearLayout(this);
            tile.setOrientation(LinearLayout.VERTICAL);
            tile.setGravity(Gravity.CENTER);
            tile.setPadding(dp(4), dp(6), dp(4), dp(6));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
            tile.setLayoutParams(tlp);
            Anim.press(tile, 0.96f);
            TextView ic = new TextView(this);
            ic.setText(icons[i]);
            ic.setTextSize(15f);
            ic.setTextColor(Ui.col(this, R.color.ink));
            ic.setGravity(Gravity.CENTER);
            ic.setBackground(Ui.chip(this, 14f));
            int side = dp(38);
            LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
            tile.addView(ic, ilp);
            TextView lb = new TextView(this);
            lb.setText(labels[i]);
            lb.setTextSize(11f);
            lb.setTextColor(0xFF1F3A4F);
            lb.setPadding(0, dp(7), 0, 0);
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
    private void attachSearchFab() {
        if (!(findViewById(R.id.root) instanceof android.view.ViewGroup)) return;
        final android.view.ViewGroup decor = (android.view.ViewGroup) findViewById(R.id.root);
        if (decor.findViewWithTag("homeSearchFab") != null) return;
        int side = dp(54);
        android.widget.FrameLayout fab = new android.widget.FrameLayout(this);
        fab.setTag("homeSearchFab");
        fab.setBackground(Ui.navCapsule(this));
        fab.setElevation(dp(6));
        ImageView ic = new ImageView(this);
        ic.setImageResource(R.drawable.ic_search);
        ic.setColorFilter(Ui.col(this, R.color.accent));
        android.widget.FrameLayout.LayoutParams ilp = new android.widget.FrameLayout.LayoutParams(
                dp(22), dp(22));
        ilp.gravity = Gravity.CENTER;
        fab.addView(ic, ilp);
        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(side, side);
        lp.gravity = Gravity.BOTTOM | Gravity.END;
        lp.rightMargin = dp(16);
        lp.bottomMargin = navigationBarHeight() + dp(14) + dp(62) + dp(10);
        decor.addView(fab, lp);
        fab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                SearchSheet.open(MainActivity.this, "", null);
            }
        });
    }

    /** 首屏进场：插画 / 标题 / 胶囊 / 入口卡依次浮上来，比「啪一下全出来」精致很多。 */
    private void enterAnimation() {
        View[] seq = new View[]{
                findViewById(R.id.homeTop),
                findViewById(R.id.title),
                findViewById(R.id.subtitle),
                findViewById(R.id.verChip),
                findViewById(R.id.uploadEntry),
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
        if (rootView != null) rootView.setBackgroundResource(R.drawable.bg_aurora_glass);

        LinearLayout bar = new LinearLayout(this);
        bar.setOrientation(LinearLayout.VERTICAL);
        bar.setGravity(Gravity.CENTER_HORIZONTAL);

        clockView = new TextView(this);
        clockView.setTextSize(22f);        // 2.16.11：30sp 太占地方，压到 22sp 让推荐列表进首屏
        clockView.setTextColor(Ui.textPrimary(this));
        clockView.setGravity(Gravity.CENTER);
        clockView.getPaint().setFakeBoldText(true);
        clockView.setIncludeFontPadding(false);
        bar.addView(clockView);

        LinearLayout line = new LinearLayout(this);
        line.setOrientation(LinearLayout.HORIZONTAL);
        line.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        llp.topMargin = dp(2);
        bar.addView(line, llp);

        dateView = new TextView(this);
        dateView.setTextSize(11.5f);
        dateView.setTextColor(Ui.textSecondary(this));
        line.addView(dateView);

        weatherChip = new TextView(this);
        weatherChip.setTextSize(11.5f);
        weatherChip.setTextColor(Ui.textSecondary(this));
        weatherChip.setBackground(Ui.chip(this, 999f));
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
        line.addView(weatherChip, wlp);

        // 时间/日期/天气装进一张柔光小卡：不再是几行漂浮的字，整体更像一个设计过的部件
        final LinearLayout cardBox = new LinearLayout(this);
        homeCard = cardBox;
        cardBox.setOrientation(LinearLayout.VERTICAL);
        cardBox.setGravity(Gravity.CENTER_HORIZONTAL);
        cardBox.setBackground(Ui.cardSolid(this, 20f));
        int cp = dp(14);
        cardBox.setPadding(cp, dp(8), cp, dp(8));   // 上下各 8dp：整张卡从 ~110dp 收到 ~70dp
        cardBox.addView(bar);

        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        blp.bottomMargin = dp(8);
        box.addView(cardBox, 0, blp);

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
        if (!(getWindow().getDecorView() instanceof android.view.ViewGroup)) return;
        final android.view.ViewGroup decor = (android.view.ViewGroup) getWindow().getDecorView();
        final TextView ball = new TextView(this);
        ball.setText("AI");
        ball.setTextSize(11f);
        ball.setTextColor(0xFFFFFFFF);
        ball.getPaint().setFakeBoldText(true);
        ball.setGravity(Gravity.CENTER);
        ball.setBackground(Ui.gradient(this, 999f, 0xFF5B93F8, 0xFF3B7BF6));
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
        ScrollWatch.attach(repoList, "MainActivity");

        searchInput.setBackground(Ui.subtle(this, 999f));
        searchInput.setCompoundDrawablesWithIntrinsicBounds(R.drawable.ic_search, 0, 0, 0);
        searchInput.setCompoundDrawablePadding(dp(8));
        searchInput.setPadding(dp(18), dp(13), dp(14), dp(13));
        searchInput.setMinHeight(dp(46));
        TextView searchBtnV = findViewById(R.id.searchBtn);
        searchBtnV.setBackground(Ui.gradient(this, 999f, ACCENT, ACCENT));   // 目标稿 .sbtn：蓝色胶囊
        searchBtnV.setMinWidth(dp(64));
        searchBtnV.setGravity(Gravity.CENTER);
        searchBtnV.setTextSize(13f);
        searchBtnV.setPadding(dp(18), dp(13), dp(18), dp(13));
        searchBtnV.setTextColor(Color.WHITE);
        findViewById(R.id.btnRefresh).setBackground(Ui.subtle(this, 12f));
        TextView botEntry = findViewById(R.id.botEntry);
        // 2.18.3：目标稿首页不放机器人入口（XML 里已 visibility=gone），这里只保留逻辑不显示
        // 机器人入口做成渐变胶囊：一眼能看到，也不抢内容
        botEntry.setBackground(Ui.gradient(this, 999f, 0xFF5B93F8, 0xFF7C6BF0));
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

        TextView dlEntry = findViewById(R.id.dlEntry);
        dlEntry.setVisibility(View.GONE);   // 2.18.3：下载任务入口收敛到「快捷入口」卡
        dlEntry.setBackground(Ui.subtle(this, 12f));
        dlEntry.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "下载列表");
                openDownloads();
            }
        });

        repoList.setLayoutManager(new LinearLayoutManager(this));
        repoList.setItemAnimator(null);
        repoList.setNestedScrollingEnabled(false);
        repoList.setItemViewCacheSize(24);
        // 不能写死尺寸：推荐区高度是 wrap_content，数据从 3 条变 10 条时
        // 写死尺寸会让 RecyclerView 不再重新测量，于是只显示最初那几条（这就是「只出 3 个」的根因）
        repoList.setHasFixedSize(false);
        repoList.setItemAnimator(null);
        repoList.setItemAnimator(null);   // 换排序时不做默认动画，直接就位
        repoList.setRecycledViewPool(new androidx.recyclerview.widget.RecyclerView.RecycledViewPool() {
            {
                setMaxRecycledViews(0, 16);
            }
        });
        storeAdapter = new StoreAdapter(this, shownRepos, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(Repo repo) {
                RepoSheet.open(MainActivity.this, repo, new RepoSheet.OnStart() {
                    @Override
                    public void onStart(Asset a, Task t) {
                        openDownloads();
                        scroll.post(new Runnable() {
                            @Override
                            public void run() {
                                scroll.smoothScrollTo(0, scroll.getHeight());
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
        repoList.setAdapter(storeAdapter);

        findViewById(R.id.searchBtn).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("MainActivity", "搜索按钮");
                doSearch();
            }
        });

        // 边打边猜：输入时下面弹「你可能想找」，点一下直接搜
        SuggestPopup.attach(this, searchInput, new Runnable() {
            @Override
            public void run() {
                doSearch();
            }
        });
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

        quickRow = findViewById(R.id.quickRow);
        historyRow = findViewById(R.id.historyRow);
        quickScroll = findViewById(R.id.quickScroll);
        if (quickScroll != null) quickScroll.setVisibility(View.GONE);   // 常用玩机 chips 不再占一行
        catScroll = findViewById(R.id.catScroll);
        historyScroll = findViewById(R.id.historyScroll);
        buildQuickRow();
        buildHistoryRow();

        btnMore = findViewById(R.id.btnMore);
        btnMore.setBackground(Ui.subtle(this, 16f));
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
        int padH = dp(14);
        // 只保留「全部」：其它归类都收起来，列表不再被分类拆碎
        for (final String cat : new String[]{"全部", "热门仓库"}) {
            final TextView chip = new TextView(this);
            chip.setText(cat);
            chip.setTextSize(12f);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(padH, dp(8), padH, dp(8));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (cat.equals(currentCat)) return;
                    currentCat = cat;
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
        if (catScroll == null || !(catScroll.getParent() instanceof LinearLayout)) return;
        LinearLayout parent = (LinearLayout) catScroll.getParent();
        trendBar = new LinearLayout(this);
        trendBar.setOrientation(LinearLayout.HORIZONTAL);
        trendBar.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(9);
        trendBar.setLayoutParams(lp);
        trendBar.setVisibility(View.GONE);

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
        parent.addView(trendBar, parent.indexOfChild(catScroll) + 1);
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
        t.setPadding(dp(12), dp(7), dp(12), dp(7));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = dp(8);
        t.setLayoutParams(lp);
        t.setOnClickListener(l);
        Anim.press(t, 0.94f);
        return t;
    }

    private void syncTrendChips() {
        if (trendBar == null) return;
        boolean on = "热门仓库".equals(currentCat) && !searchingMode;
        trendBar.setVisibility(on ? View.VISIBLE : View.GONE);
        if (trendChipSince == null) return;
        trendChipSince.setText(sinceLabel() + " ▾");
        trendChipLang.setText("语言 · " + langLabel() + " ▾");
        trendChipSpoken.setText("交流语言 · " + spokenLabel() + " ▾");
        styleTiny(trendChipSince, true);
        styleTiny(trendChipLang, !trendLang.isEmpty());
        styleTiny(trendChipSpoken, !trendSpoken.isEmpty());
    }

    private void styleTiny(TextView v, boolean active) {
        v.setBackground(active ? Ui.gradient(this, 999f, ACCENT, ACCENT)
                : Ui.subtle(this, 999f));
        v.setTextColor(active ? Color.WHITE : Ui.textSecondary(this));
    }

    /** 通用选择器：一列选项，点一下就回去。 */
    private void pick(String title, String[] options, String current, final Pick cb) {
        final Dialog d = new Dialog(this);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(this);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.sheetBg(this, 22f));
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
        d.show();
    }

    private void styleCats() {
        for (java.util.Map.Entry<String, TextView> e : catChips.entrySet()) {
            boolean on = e.getKey().equals(currentCat);
            TextView v = e.getValue();
            v.setBackground(on ? Ui.gradient(this, 999f, ACCENT, ACCENT) : Ui.subtle(this, 999f));
            v.setTextColor(on ? Color.WHITE : Ui.textSecondary(this));
            v.setTypeface(null, on ? Typeface.BOLD : Typeface.NORMAL);
        }
    }

    /** 随机推荐：每次换搜索词 + 随机翻页，往列表里追加，不限总量。 */
    private void loadRecommend(final boolean reset) {
        if ("热门仓库".equals(currentCat)) {           // 热门不分页、不走随机词
            loadTrending();
            return;
        }
        // 下拉刷新/换分类属于「强制重来」，即使有请求在飞也要能打断，否则会一直卡住
        if (!reset && loadingStore) return;
        if (loadingStore) reqSeq++;          // 作废上一轮的回调
        setSearchMode(false);
        buildHistoryRow();
        loadingStore = true;
        final int myReq = ++reqSeq;
        final String cat = currentCat;
        final boolean silent = silentNext;
        silentNext = false;
        if (reset) {
            recQuery = Classifier.queryFor(cat, 0);
            recPage = Classifier.randomPage();
            recRetry = 0;
            recFill = 0;
            recExhausted = false;      // 换一批：候选池重新开始，滑到底可以继续要
            if (!silent) {
                storeLabel.setText(cat.equals("全部") ? "随机推荐" : cat);
                // 关键改动（2.16.3）：换一批不再「先清空、再铺骨架」。
                // 已有卡片就留着旧内容，等新数据到了再整体替换（stale-while-revalidate）；
                // 只有一条都没有时才铺浅色骨架。旧实现正是这里闪出 3 个深色块的。
                if (shownRepos.isEmpty()) {
                    storeHint.setText("正在从 GitHub 拉取资源…");
                    showSkeleton(true);
                } else {
                    storeHint.setText("正在换一批…（旧内容先留着，新数据到了再替换）");
                    showSkeleton(false);
                }
            }
            if (btnMore != null) btnMore.setVisibility(View.GONE);
        } else {
            if (recQuery == null) recQuery = Classifier.queryFor(cat, 0);
            recPage = recPage >= 9 ? Classifier.randomPage() : recPage + 1;
            if (btnMore != null) btnMore.setText("加载中…");
        }
        final String query = recQuery;
        final int page = recPage;
        GithubClient.discover(query, page, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (myReq != reqSeq) return;          // 过期回调直接丢
                loadingStore = false;
                showSkeleton(false);
                if (btnMore != null) btnMore.setText("加载更多");
                if (error != null) {
                    final boolean rate = error.contains("403") || error.contains("rate");
                    if (!shownRepos.isEmpty()) {
                        // 已经有卡片：保留旧的，不清空、不铺骨架 —— 失败不该把用户看的东西弄没
                        storeHint.setText(rate
                                ? "GitHub 临时限流了（上一批还在，等 1 分钟再换）"
                                : "这次没换成功（" + error + "），先把上一批留着");
                    } else {
                        storeHint.setText(rate
                                ? "GitHub 临时限流了，等 1 分钟再下拉刷新"
                                : "没拿到资源：" + error + "\n（检查网络 / 试试开代理，或下拉重试）");
                    }
                    failPull("没拿到资源，稍后再试");
                    return;
                }
                int size = data == null ? 0 : data.size();
                if (size == 0) {
                    // GitHub 真的返回 0 条：换关键词+换页再要，最多 3 次，绝不在这死循环
                    if (recRetry < 3) {
                        recRetry++;
                        recQuery = Classifier.queryFor(cat, 0);
                        recPage = Classifier.randomPage();
                        storeHint.setText("这批空了，正在换关键词重试（" + recRetry + "/3）…");
                        loadRecommend(false);
                        return;
                    }
                    storeHint.setText("这个分类暂时没抽到资源，下拉一下再试");
                    recExhausted = true;
                    failPull("没抽到资源，再试一次");
                    return;
                }
                if (silent && sameList(data)) return;   // 静默且同一批：什么都不做，界面纹丝不动
                if (reset) {
                    repos.clear();
                    seen.clear();
                }
                int added = 0;
                for (Repo r : data) {
                    if (r.fullName != null && !seen.add(r.fullName)) continue;
                    if (alreadyHave(r)) continue;
                    if (r.category == null || r.category.isEmpty()) r.category = Classifier.detect(r);
                    repos.add(r);
                    added++;
                }
                if (repos.size() > REC_MAX) {
                    repos.subList(REC_MAX, repos.size()).clear();
                }
                // 不够 REC_MIN 条就换个关键词再补（最多 REC_FILL 轮）：
                // 换一批时「补完再整体上屏」，绝不把「先到 3 条」的中间态摆给用户看 ——
                // 之前「随机推荐只有 3 条」就是这里先 showRepos 了半批、后面又没人继续补。
                if (repos.size() < REC_MIN && recFill < REC_FILL) {
                    recFill++;
                    recQuery = Classifier.queryFor(cat, 0);
                    recPage = Classifier.randomPage();
                    storeHint.setText("已取到 " + repos.size() + " 个，正在补满 " + REC_BATCH + " 个…");
                    // 加载更多是「在旧内容后面加」，补一批可以先露出来；换一批必须等补完
                    if (!reset && !shownRepos.isEmpty()) showRepos(false);
                    loadRecommendMore(reset);
                    return;
                }
                showRepos(reset);
                // 2.16.4：这一页一条新的都没加进来（全是重复/被过滤）→ 标记「要不到新东西」，
                // 滑到底时不再反复请求同一批（否则 onNearBottom 会一直重试、日志里一串空请求）
                if (!reset && added == 0) recExhausted = true;
                // 数量以「页面上真正摆出来多少条」为准，绝不再说比看到的更多
                final int shown = shownRepos.size();
                logBatch(size, shown);
                storeHint.setText(shown == 0 ? "正在取资源…"
                        : (cat.equals("全部") ? "随机推荐" : cat) + " · 共 " + shown + " 个 · 每 5 分钟自动换新");
                if (btnMore != null) {
                    // 够了就藏起来，没到上限才给「加载更多」
                    btnMore.setText("加载更多");
                    btnMore.setVisibility(repos.size() < REC_MAX ? View.VISIBLE : View.GONE);
                }
                // 只有「页面上真的出资源了」才算刷新成功
                if (!shownRepos.isEmpty()) okPull(reset, shownRepos.size());
            }
        });
    }

    /** 后台静默刷新：只换数据，不动标题/骨架/滚动位置。 */
    private boolean silentNext = false;

    /** 自动刷新用：拉一批「热门仓库」（跟 GitHub 手机版相同的 trending 今日榜）。 */
    private void loadTrending() {
        final boolean silent = silentNext;
        silentNext = false;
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
                    storeAdapter.notifyDataSetChanged();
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
                    storeHint.setText("正在取资源…");
                }
            }
        });
    }

    private String trendHint(int n, int today) {
        return "GitHub " + sinceLabel() + "热门 · " + n + " 个"
                + (today > 0 ? " · 共 +" + today + " 星" : "")
                + (trendLang.isEmpty() ? "" : " · " + langLabel())
                + (trendSpoken.isEmpty() ? "" : " · " + spokenLabel());
    }

    /** 新一批和当前展示的是不是同一批（按 fullName 比）。 */
    private boolean sameList(List<Repo> data) {
        if (data.size() != shownRepos.size()) return false;
        for (int i = 0; i < data.size(); i++) {
            if (!data.get(i).fullName.equals(shownRepos.get(i).fullName)) return false;
        }
        return true;
    }


    /** 主题选择：每套给一条真实渐变预览，选完立刻重建界面。 */
    private void showThemePicker() {
        final Dialog d = new Dialog(this);
        LinearLayout box = new LinearLayout(this);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(Ui.sheetBg(this, 24f));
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
            row.setBackground(Ui.subtle(this, 16f));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = dp(7);
            row.setLayoutParams(lp);
            Anim.press(row, 0.98f);

            View swatch = new View(this);
            swatch.setBackground(Ui.gradient(this, 999f, c[0], c[1]));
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
        d.show();
        Anim.popIn(box);
    }

    /**
     * 补一批：保留已有结果，把新一页合并进来（去重、上限 {@link #REC_MAX}）。
     *
     * @param replaceAll true = 这批属于「换一批」：攒够 {@link #REC_MIN} 条才整体上屏（showRepos(true) 会清空重铺），
     *                   补的过程中旧卡片一直留在屏幕上；false = 「加载更多」：先露出来再接下一页。
     */
    private void loadRecommendMore(final boolean replaceAll) {
        final int myReq = ++reqSeq;
        loadingStore = true;
        final String cat = currentCat;
        GithubClient.discover(recQuery, recPage, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                if (myReq != reqSeq) return;
                loadingStore = false;
                int addedHere = 0;
                if (data != null) {
                    for (Repo r : data) {
                        if (r.fullName == null || !seen.add(r.fullName) || alreadyHave(r)) continue;
                        if (r.category == null || r.category.isEmpty()) r.category = Classifier.detect(r);
                        repos.add(r);
                        addedHere++;
                        if (repos.size() >= REC_MAX) break;
                    }
                }
                // 还没够 REC_MIN 条、补的次数也没用完：继续换个关键词补，别停在这儿只给 3 条
                if (repos.size() < REC_MIN && recFill < REC_FILL) {
                    recFill++;
                    recQuery = Classifier.queryFor(cat, 0);
                    recPage = Classifier.randomPage();
                    storeHint.setText("已取到 " + repos.size() + " 个，正在补满 " + REC_BATCH + " 个…");
                    if (!replaceAll) showRepos(false);   // 加载更多：边补边看
                    loadRecommendMore(replaceAll);
                    return;
                }
                showRepos(replaceAll);
                if (!replaceAll && addedHere == 0) recExhausted = true;   // 补了也没有新东西，别再要了
                final int shown = shownRepos.size();
                logBatch(data == null ? 0 : data.size(), shown);
                storeHint.setText((cat.equals("全部") ? "随机推荐" : cat)
                        + " · 共 " + shown + " 个 · 每 5 分钟自动换新");
                if (btnMore != null) {
                    btnMore.setText("加载更多");
                    btnMore.setVisibility(repos.size() < REC_MAX ? View.VISIBLE : View.GONE);
                }
                if (!shownRepos.isEmpty()) okPull(false, shownRepos.size());
            }
        });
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

    /** 把 repos 分批灌进 shownRepos，只渲染看得见的那一段。 */
    private void showRepos(boolean reset) {
        if (reset) {
            // 2.16.4：换一批不再 notifyDataSetChanged 整表重绑。
            // 旧写法会把每一行都重新 inflate 一遍 → 滚动位置跳、掉帧、卡片闪。
            // 现在用 DiffUtil 算最小更新（id = fullName），只动真正变了的行，剩下的原地不动。
            java.util.List<Repo> next = new java.util.ArrayList<>(
                    repos.subList(0, Math.min(repos.size(), SHOW_CHUNK)));
            applyDiff(shownRepos, next);
            return;
        }
        int from = shownRepos.size();
        int to = Math.min(repos.size(), from + SHOW_CHUNK);
        if (to <= from) return;
        shownRepos.addAll(repos.subList(from, to));
        storeAdapter.notifyItemRangeInserted(from, to - from);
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
        if (loadingStore || "热门仓库".equals(currentCat)) return;
        if (shownRepos.size() >= repos.size()) {
            // 本地已经全铺完了：还有额度就去拿新的一页，拿不到就到此为止
            if (repos.size() < REC_MAX && !recExhausted) loadRecommend(false);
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
        pullBar.setBackground(Ui.cardSolid(this, 999f));
        pullBar.setElevation(dp(10));
        pullBar.setPadding(dp(12), dp(6), dp(16), dp(6));
        pullBar.setAlpha(0f);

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

        android.widget.FrameLayout.LayoutParams lp = new android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        lp.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
        lp.topMargin = statusBarHeight() + dp(2);
        root.addView(pullBar, lp);

        scroll.setOverScrollMode(View.OVER_SCROLL_NEVER);
        repoList.setOverScrollMode(View.OVER_SCROLL_NEVER);
        scroll.setOnTouchListener(new View.OnTouchListener() {
            float downY;
            boolean pulling;

            @Override
            public boolean onTouch(View v, MotionEvent e) {
                switch (e.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        downY = e.getRawY();
                        pulling = scroll.getScrollY() <= 0;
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
                                pullTip.setText("正在刷新…");
                                pullTip.setTextColor(Ui.col(MainActivity.this, R.color.accent));
                                pullSlowHint();
                                loadRecommend(true);
                                return true;
                            }
                        }
                        pullBar.animate().scaleX(1f).scaleY(1f).setDuration(180).start();
                        hidePull();
                        pulling = false;
                        break;
                    default:
                        break;
                }
                return false;
            }
        });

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
        showSpin(false);
        if (pullTip != null) {
            pullTip.setText("没刷新成功，再试一次");
            pullTip.setTextColor(Ui.col(this, R.color.danger));
        }
        hidePullLater(1400);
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
        if (pullBar != null) pullBar.setAlpha(a);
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
                        if (pullBar != null) pullBar.setScaleX(1f);
                    }
                }).start();
    }

    /** 兜底：网络卡住 / 被限流时也必须自己消失，不能一直「正在刷新」。 */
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

    /** 常用玩机快捷入口：直接点开就是该仓库的版本与下载。 */
    private void buildQuickRow() {
        if (quickRow == null) return;
        quickRow.removeAllViews();
        String[][] quick = {
                {"topjohnwu/Magisk", "Magisk"},
                {"LSPosed/LSPosed", "LSPosed"},
                {"tiann/KernelSU", "KernelSU"},
                {"KernelSU-Next/KernelSU-Next", "KernelSU Next"},
                {"bmax121/APatch", "APatch"},
                {"Dr-TSNG/ZygiskNext", "Zygisk Next"},
                {"LSPosed/LSPatch", "LSPatch"},
                {"JingMatrix/Vector", "Vector"},
                {"Dr-TSNG/Hide-My-Applist", "Hide My Applist"},
                {"RikkaApps/Shizuku", "Shizuku"},
                {"vvb2060/KeyAttestation", "KeyAttestation"}
        };
        for (final String[] item : quick) {
            TextView chip = new TextView(this);
            chip.setText(item[1]);
            chip.setTextSize(12f);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(14), dp(8), dp(14), dp(8));
            chip.setBackground(Ui.subtle(this, 999f));
            chip.setTextColor(Ui.textSecondary(this));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chip.setLayoutParams(lp);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Repo r = Repo.of(item[0], "常用玩机资源 · " + item[1]);
                    RepoSheet.open(MainActivity.this, r, new RepoSheet.OnStart() {
                        @Override
                        public void onStart(Asset a, Task t) {
                            refresh();
                        }
                    });
                }
            });
            quickRow.addView(chip);
        }
    }

    /** 历史搜索（最近 10 条），空则不占位置。 */
    private void buildHistoryRow() {
        if (historyRow == null || historyScroll == null) return;
        historyRow.removeAllViews();
        java.util.List<String> his = Prefs.history(this);
        historyScroll.setVisibility(his.isEmpty() ? View.GONE : View.VISIBLE);
        if (his.isEmpty()) return;

        TextView title = new TextView(this);
        title.setText("历史");
        title.setTextSize(11f);
        title.setTextColor(Ui.textHint(this));
        title.setPadding(0, 0, dp(8), 0);
        historyRow.addView(title);

        for (final String q : his) {
            TextView chip = new TextView(this);
            chip.setText(q);
            chip.setTextSize(12f);
            chip.setGravity(Gravity.CENTER);
            chip.setPadding(dp(12), dp(7), dp(12), dp(7));
            chip.setBackground(Ui.subtle(this, 999f));
            chip.setTextColor(Ui.textSecondary(this));
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = dp(8);
            chip.setLayoutParams(lp);
            chip.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    Prefs.removeHistory(MainActivity.this, q);
                    buildHistoryRow();
                    Tip.show(MainActivity.this, "已删除「" + q + "」");
                    return true;
                }
            });
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    searchInput.setText(q);
                    searchInput.setSelection(q.length());
                    doSearch();
                }
            });
            historyRow.addView(chip);
        }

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
        if (quickScroll != null) quickScroll.setVisibility(vis);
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
                        content.setPadding(dp(20), bars.top + dp(14), dp(20), dp(150));
                        if (navBar != null) {
                            ViewGroup.MarginLayoutParams lp =
                                    (ViewGroup.MarginLayoutParams) navBar.getLayoutParams();
                            lp.bottomMargin = bars.bottom + dp(10);
                            navBar.setLayoutParams(lp);
                        }
                        return insets;
                    }
                });
        ViewCompat.requestApplyInsets(rootView);
    }

    private void setupNav() {
        // 导航条原本是半透明玻璃，下面的列表文字会透上来糊成一团，改成近乎不透明的卡
        // HyperGO：悬浮胶囊 #E8FFFFFF / 32dp 圆角 / 62dp 高，右侧另有独立 54dp 圆形搜索按钮
        navBar.setBackground(Ui.navCapsule(this));
        navBar.setElevation(dp(6));
        // navBar 的父容器是 FrameLayout，必须用通用的 MarginLayoutParams，强转 LinearLayout.LayoutParams 会崩
        ViewGroup.MarginLayoutParams lp = (ViewGroup.MarginLayoutParams) navBar.getLayoutParams();
        lp.bottomMargin = navigationBarHeight() + dp(14);
        navBar.setLayoutParams(lp);

        ImageView iStore = findViewById(R.id.navStoreIcon);
        ImageView iFollow = findViewById(R.id.navFollowIcon);
        ImageView iMsg = findViewById(R.id.navMsgIcon);
        ImageView iSettings = findViewById(R.id.navSettingsIcon);
        ImageView iMe = findViewById(R.id.navMeIcon);
        TextView tStore = findViewById(R.id.navStoreText);
        TextView tFollow = findViewById(R.id.navFollowText);
        TextView tMsg = findViewById(R.id.navMsgText);
        TextView tSettings = findViewById(R.id.navSettingsText);
        TextView tMe = findViewById(R.id.navMeText);

        int inactive = Ui.textTertiary(this);
        int active = Ui.col(this, R.color.accent);
        findViewById(R.id.navStore).setBackground(Ui.navActive(this, ACCENT));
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
                Anim.bounce(findViewById(R.id.navStoreIcon));
                // 关注 / 消息是盖在首页上的面板，点商店就收起来，回到原来的滚动位置
                if (panel != null && panel.isOpen()) {
                    panel.close();
                    Motion.showQuiet(content, Motion.D_TAB);   // 面板收起、首页内容跟着淡回来（同一次切换，只记一条 anim.end）
                }
                setNavTab(HomePanel.TAB_STORE);
                scroll.smoothScrollTo(0, 0);
                if (repoList != null) {
                    repoList.smoothScrollToPosition(0);
                }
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
                Anim.bounce(findViewById(R.id.navSettingsIcon));
                showSettings();
            }
        });
    }

    private HomePanel panel;

    /** 页内切换：关注 / 消息不再开新页面，直接盖一层在当前页上，返回键收起即可。 */
    private void openPanel(int which) {
        if (panel == null) {
            panel = new HomePanel(this, (android.widget.FrameLayout) findViewById(R.id.root), navBar);
        }
        if (panel.tab() == which) {
            panel.close();
            Motion.showQuiet(content, Motion.D_TAB);
            setNavTab(HomePanel.TAB_STORE);
            return;
        }
        boolean wasOpen = panel.isOpen();
        panel.show(which);
        // 从首页进面板：首页内容退场（alpha 1→0 + 微缩），和面板淡入合成一次 Fade Through
        if (!wasOpen) Motion.hideQuiet(content, Motion.D_TAB);
        setNavTab(which);
        // 已读标记要写 prefs、角标要读一次数据：都放到动画结束后再做（220ms 内主线程只跑动画）。
        // 视觉上没差别：这会儿面板还在淡入，角标本来就看不见。
        navBar.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (which == HomePanel.TAB_MSG) Msgs.markAllRead(MainActivity.this);
                paintMsgDot();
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
    private int navSel = -1;

    private void setNavTab(int which) {
        if (navSel == which) return;   // 已经在选中状态：不重复改，避免无意义 invalidate
        navSel = which;
        int inactive = Ui.textTertiary(this);
        int active = Ui.col(this, R.color.accent);
        if (navActiveBg == null) navActiveBg = Ui.navActive(this, ACCENT);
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
            item.setBackground(on ? navActiveBg : null);   // 缓存的那个 Drawable，不再每次 new
            ic.setColorFilter(on ? active : inactive);
            tx.setTextColor(on ? active : inactive);
            tx.getPaint().setFakeBoldText(on);
            tx.invalidate();   // 只有 4 个小 TextView，且只在真切换时发生
        }
    }

    @Override
    public void onBackPressed() {
        if (panel != null && panel.isOpen()) {
            panel.close();
            Motion.showQuiet(content, Motion.D_TAB);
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
        // 回到前台先把时间校一遍，别让旧时间留在屏上
        updateClock();
        autoHandler.removeCallbacks(autoSwap);
        autoHandler.postDelayed(autoSwap, AUTO_MS);
        clockHandler.removeCallbacks(clockTick);
        clockHandler.post(clockTick);
        // 软件自己的更新（2.16.6）：到点才联网（6 小时一次），比本机新就弹浅色卡片。
        // 放在「未登录提前返回」之前 —— 没登录也该收到更新提示。
        selfUpdateHandler.removeCallbacks(selfUpdateCheck);
        selfUpdateHandler.postDelayed(selfUpdateCheck, 2500);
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
        Root.autoCheck(this, new Runnable() {
            @Override
            public void run() {
                runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        paintMsgDot();
                        ensureRootToast();
                    }
                });
            }
        });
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
        ensureRootToast();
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

    /** root 状态提示，每次启动只说一次。 */
    private void ensureRootToast() {
        if (rootToasted) return;
        rootToasted = true;
        try {
            Tip.show(this, Root.state(this) == Root.GRANTED
                    ? "root 已授权 · 用系统最高权限检查已安装应用"
                    : "root 未授权 · 用普通权限检查已安装应用");
        } catch (Throwable ignored) {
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
        ((View) d.findViewById(R.id.card)).setBackground(Ui.glass(this, 26f));
        TextView ok = d.findViewById(R.id.ok);
        ok.setBackground(Ui.gradient(this, 14f, 0xFFFF9A90, 0xFFE0463C));
        d.findViewById(R.id.cancel).setBackground(Ui.subtle(this, 14f));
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
        d.show();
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
        card.setBackground(Ui.cardSolid(this, 20f));

        final EditText input = d.findViewById(R.id.urlInput);
        input.setBackground(Ui.subtle(this, 14f));

        TextView paste = d.findViewById(R.id.pasteBtn);
        paste.setBackground(Ui.subtle(this, 14f));
        TextView cancel = d.findViewById(R.id.cancel);
        cancel.setBackground(Ui.subtle(this, 14f));
        TextView ok = d.findViewById(R.id.ok);
        ok.setBackground(Ui.gradient(this, 14f, BTN_FROM, BTN_TO));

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

        d.show();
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
    //   · 低频/诊断/危险操作（清空记录、继续全部、root、应用识别、单线程、源码解包）收进子页或「高级模式」；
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
        androidx.appcompat.widget.SwitchCompat sw;
    }

    /** 分组小标题 + 一张卡片容器；行都往这张卡里塞，行间自动加细分割线。 */
    private LinearLayout settingsGroup(LinearLayout body, String title) {
        TextView h = new TextView(this);
        h.setText(title);
        h.setTextSize(11f);
        h.setTextColor(Ui.textTertiary(this));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.topMargin = dp(16);
        hlp.leftMargin = dp(4);
        hlp.bottomMargin = dp(6);
        body.addView(h, hlp);

        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.auroraCard(this, 14f));   // Aurora Clean：白色分组卡 + 1dp 细边
        body.addView(card, new LinearLayout.LayoutParams(-1, -2));
        return card;
    }

    private View settingsDivider() {
        View v = new View(this);
        v.setBackgroundColor(Ui.col(this, R.color.divider));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        lp.leftMargin = dp(14);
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
        r.root.setPadding(dp(14), dp(13), dp(14), dp(13));   // 行高落在 56-64dp

        LinearLayout col = new LinearLayout(this);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));

        r.title = new TextView(this);
        r.title.setText(title);
        r.title.setTextSize(13f);
        r.title.setTextColor(Ui.textPrimary(this));
        col.addView(r.title);

        if (sub != null && !sub.isEmpty()) {
            r.sub = new TextView(this);
            r.sub.setText(sub);
            r.sub.setTextSize(10.5f);
            r.sub.setTextColor(Ui.textHint(this));
            r.sub.setPadding(0, dp(3), 0, 0);
            r.sub.setLineSpacing(dp(2), 1f);
            col.addView(r.sub);
        }
        r.root.addView(col);

        if (wantSwitch) {
            r.sw = new androidx.appcompat.widget.SwitchCompat(this);
            r.sw.setClickable(false);
            r.sw.setFocusable(false);
            // HyperGO：开=#3B7BF6、关=#D8DEE9（滑块与轨道同一状态色，不再跟系统绿混搭）
            int accent = Ui.col(this, R.color.accent);
            int off = Ui.col(this, R.color.switch_off);
            android.content.res.ColorStateList track = new android.content.res.ColorStateList(
                    new int[][]{
                            new int[]{android.R.attr.state_checked},
                            new int[]{}
                    },
                    new int[]{Ui.withAlpha(accent, 0xE6), off});
            android.content.res.ColorStateList thumb = new android.content.res.ColorStateList(
                    new int[][]{
                            new int[]{android.R.attr.state_checked},
                            new int[]{}
                    },
                    new int[]{accent, Ui.textHint(this)});
            r.sw.setTrackTintList(track);
            r.sw.setButtonTintList(thumb);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
            slp.leftMargin = dp(8);
            r.root.addView(r.sw, slp);
        } else if (valueLabel != null) {
            r.value = new TextView(this);
            r.value.setText(valueLabel);
            r.value.setTextSize(11.5f);
            r.value.setTextColor(Ui.textSecondary(this));
            r.value.setMaxLines(1);
            r.value.setEllipsize(android.text.TextUtils.TruncateAt.END);
            r.value.setPadding(dp(8), 0, 0, 0);
            r.root.addView(r.value, new LinearLayout.LayoutParams(-2, -2));
        }
        card.addView(r.root, new LinearLayout.LayoutParams(-1, -2));
        return r;
    }

    private void settingsChevron(SetRow r) {
        TextView arrow = new TextView(this);
        arrow.setText("›");
        arrow.setTextSize(15f);
        arrow.setTextColor(Ui.textTertiary(this));
        arrow.setPadding(dp(6), 0, 0, dp(1));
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
                r.sw.setChecked(next);
                Anim.popIn(r.sw);
                if (cb != null) cb.onCheckedChanged(r.sw, next);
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

    /** 只读状态行：没有箭头、不能点。 */
    private SetRow settingsStatus(LinearLayout card, String title, String sub, String value) {
        return settingsRow(card, title, sub, false, value);
    }

    private void showSettings() {
        final Dialog d = sheet(R.layout.dialog_settings);
        View card = d.findViewById(R.id.card);
        card.setBackground(Ui.glass(this, 26f));

        final TextView sub = d.findViewById(R.id.settingsSub);
        if (sub != null) {
            sub.setText("v" + AppConfig.VERSION_NAME + "（" + AppConfig.VERSION_CODE + "）· "
                    + "常用开关在本页，诊断与危险操作收在子页");
        }
        LinearLayout body = d.findViewById(R.id.settingsBody);
        buildSettings(body, d);
        d.show();
    }

    /**
     * 组装 6 组。d 用来关弹窗（跳子页前先关），body 是唯一的插入点。
     * 高级模式开关就在「日志与诊断」组里，切换后原地重建（不关弹窗）。
     */
    private void buildSettings(final LinearLayout body, final Dialog d) {
        body.removeAllViews();

        // ---------------------------------------------------------- 1 外观与交互
        LinearLayout g1 = settingsGroup(body, "外观与交互");
        settingsLink(g1, "主题配色", "整套配色一起换：背景 / 玻璃卡 / 按钮渐变",
                Theme.name(this), new Runnable() {
                    @Override
                    public void run() {
                        d.dismiss();
                        showThemePicker();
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

        // ---------------------------------------------------------- 2 下载与安装
        LinearLayout g2 = settingsGroup(body, "下载与安装");
        final SetRow threadRow = settingsLink(g2, "下载线程", "越大越快，但更吃网；下一个任务生效",
                Prefs.threads(this) + " 线程", null);
        threadRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                pick("下载线程（越大越快，但更吃网）",
                        new String[]{"1 线程（最稳）", "2 线程", "4 线程（推荐）", "6 线程",
                                "8 线程", "12 线程", "16 线程（最快）"},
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

        // 加速器：点整行开关；长按 = 重测所有线路（原来也是长按，行为不变）
        final SetRow accelRow = settingsRow(g2, "内置 GitHub 加速器",
                "当前最快：" + Mirrors.bestName() + "（长按重测全部线路）", true, null);
        accelRow.sw.setChecked(Prefs.accel(this));
        accelRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean on = !Prefs.accel(MainActivity.this);
                Prefs.setAccel(MainActivity.this, on);
                if (engine != null) engine.setGhProxy(on);
                accelRow.sw.setChecked(on);
                Anim.popIn(accelRow.sw);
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
        settingsLink(g2, "下载任务 · 进度与历史", "任务列表、继续全部、清空已完成记录都在这里",
                null, new Runnable() {
                    @Override
                    public void run() {
                        d.dismiss();
                        showDownloadsPage();
                    }
                });

        // ---------------------------------------------------------- 3 关注与更新
        LinearLayout g3 = settingsGroup(body, "关注与更新");
        settingsToggle(g3, "自动检查关注资源更新", "每轮静默查一次关注的仓库有没有新 Release",
                Prefs.autoCheck(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setAutoCheck(MainActivity.this, on);
                        if (panel != null && panel.isOpen()) panel.rebuild();
                    }
                }, true);
        settingsToggle(g3, "新版本发通知", "关注到新版本、作者发新东西时推系统通知",
                Prefs.notifyFollow(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setNotifyFollow(MainActivity.this, on);
                    }
                }, true);
        settingsToggle(g3, "可更新排最前", "关注列表里「能升级」的顶到最上面",
                Prefs.followFirstUpdate(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setFollowFirstUpdate(MainActivity.this, on);
                        if (panel != null && panel.isOpen()) panel.rebuild();
                    }
                }, true);
        settingsToggle(g3, "隐藏已装关注的", "关注列表不显示本机已经装着的资源",
                Prefs.followHideInstalled(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        Prefs.setFollowHideInstalled(MainActivity.this, on);
                        if (panel != null && panel.isOpen()) panel.rebuild();
                    }
                }, true);

        // ---------------------------------------------------------- 4 存储与缓存
        LinearLayout g4 = settingsGroup(body, "存储与缓存");
        final SetRow cacheRow = settingsLink(g4, "图标 / 头像缓存",
                "只清内存里的图片，不动下载和关注",
                Fmt.size(ImageLoader.cacheUsed()), null);
        cacheRow.root.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                ImageLoader.clearCache();
                cacheRow.value.setText(Fmt.size(ImageLoader.cacheUsed()));
                toast("图片缓存已清理");
            }
        });
        Anim.press(cacheRow.root, 0.99f);
        settingsLink(g4, "保存目录", "APK / 日志 / 编译产物路径，可打开或复制",
                null, new Runnable() {
                    @Override
                    public void run() {
                        d.dismiss();
                        showStoragePage();
                    }
                });

        // ---------------------------------------------------------- 5 日志与诊断
        LinearLayout g5 = settingsGroup(body, "日志与诊断");
        settingsLink(g5, "闪退日志", "不收数据，只把本机 crash-*.txt 摆出来自查",
                null, new Runnable() {
                    @Override
                    public void run() {
                        showCrashLogs();
                    }
                });
        settingsLink(g5, "系统日志", "崩溃 / 卡顿 / 操作记录，按 JSON 逐行存",
                null, new Runnable() {
                    @Override
                    public void run() {
                        d.dismiss();
                        startActivity(new Intent(MainActivity.this, LogActivity.class));
                    }
                });
        settingsToggle(g5, "高级模式", "展开 root 检测、应用列表识别、单线程排障等（也可连点版本号 5 次）",
                advancedOn(), new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, final boolean on) {
                        setAdvancedOn(on);
                        // 下一帧重建：不要在这次点击还没派发完时把当前行从容器里摘掉
                        body.post(new Runnable() {
                            @Override
                            public void run() {
                                buildSettings(body, d);
                            }
                        });
                    }
                }, false);

        if (advancedOn()) {
            LinearLayout g5a = settingsGroup(body, "高级 · 诊断与排障");
            final SetRow rootRow = settingsStatus(g5a, "Root 权限",
                    Root.text(this) + (Root.manager(this).isEmpty() ? "" : " · " + Root.manager(this)),
                    "重新检测");
            settingsChevron(rootRow);
            rootRow.root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    showRootDialog();
                }
            });
            Anim.press(rootRow.root, 0.99f);

            settingsToggle(g5a, "Root 增强检测", "授权后多读内核参数、分区、SELinux 等；不开也能用",
                    Prefs.rootEnabled(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                            Prefs.setRootEnabled(MainActivity.this, on);
                            Detect.invalidate();
                        }
                    }, true);

            final SetRow pkgRow = settingsStatus(g5a, "应用列表识别",
                    "用来把「本机已装版本」和 GitHub 最新版本比", "统计中…");
            pkgRow.root.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    try {
                        startActivity(new android.content.Intent(
                                android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                android.net.Uri.parse("package:" + getPackageName())));
                    } catch (Throwable e) {
                        Tip.show(MainActivity.this, "打开系统设置失败，手动进「应用 → 本软件」");
                    }
                }
            });
            new Thread(new Runnable() {
                @Override
                public void run() {
                    int all = 0, third = 0;
                    try {
                        for (Detect.App a : Detect.apps(MainActivity.this)) {
                            all++;
                            if (!a.system) third++;
                        }
                    } catch (Throwable ignored) {
                    }
                    final int fa = all, ft = third;
                    runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (isFinishing()) return;
                            if (pkgRow.value != null) {
                                pkgRow.value.setText(fa == 0 ? "没读到（点一下去授权）"
                                        : fa + " 个");
                            }
                            if (pkgRow.sub != null) {
                                pkgRow.sub.setText(fa == 0
                                        ? "没读到任何应用：点这一行去系统设置允许「所有应用」"
                                        : "已读到 " + fa + " 个（第三方 " + ft + "）；比 GitHub 旧时资源卡标「可更新」");
                            }
                        }
                    });
                }
            }).start();

            settingsToggle(g5a, "单线程下载（排障）", "只开一条连接、不按段下载，用来分清 403 是分片特有还是链接不让下",
                    Prefs.dlSingle(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                            Prefs.setDlSingle(MainActivity.this, on);
                        }
                    }, true);
            settingsToggle(g5a, "源码自动解包 · 云端编译", "默认关：上传源码只管上传，不再偷偷跑编译",
                    Prefs.autoUnpack(this), new android.widget.CompoundButton.OnCheckedChangeListener() {
                        @Override
                        public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                            Prefs.setAutoUnpack(MainActivity.this, on);
                            toast(on ? "已开启：上传源码后会自动解包并云端编译"
                                    : "已关闭：源码只上传，不再自动解包");
                        }
                    }, false);
        }

        // ---------------------------------------------------------- 6 关于与更新
        LinearLayout g6 = settingsGroup(body, "关于与更新");

        // 版本号连点 5 次 = 高级模式（2 秒内算连点），和上面那个开关等价
        final int[] taps = {0};
        final long[] lastTap = {0};
        final SetRow verRow = settingsLink(g6, "应用更新 v" + AppConfig.VERSION_NAME,
                "点一下立刻查 GitHub 最新 Release（" + AppConfig.SELF_REPO + "）· 上次检查："
                        + lastCheckText(), null, null);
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
                            buildSettings(body, d);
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

        settingsToggle(g6, "自动检查软件自身更新",
                "12 小时最多联网一次，有新版弹窗；和上面的「关注资源更新」是两件事",
                SelfUpdate.autoOn(this) , new android.widget.CompoundButton.OnCheckedChangeListener() {
                    @Override
                    public void onCheckedChanged(android.widget.CompoundButton b, boolean on) {
                        SelfUpdate.setAutoOn(MainActivity.this, on);
                        if (on) SelfUpdate.setSkipped(MainActivity.this, "");
                    }
                }, true);

        settingsLink(g6, "本版更新内容", "这一版改了什么、修了什么", null, new Runnable() {
            @Override
            public void run() {
                showChangelog();
            }
        });
        settingsLink(g6, "软件介绍 · 系统更新", "版本、签名、更新通道、安装权限", null, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
                startActivity(new Intent(MainActivity.this, AboutActivity.class));
            }
        });
        settingsLink(g6, "我的 GitHub", "主页、仓库、Star、关注", null, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
                startActivity(new Intent(MainActivity.this, GithubProfileActivity.class));
            }
        });
        settingsLink(g6, "迅灵 · GitHub 助手", "官方接口对话，问仓库/版本/文件", null, new Runnable() {
            @Override
            public void run() {
                d.dismiss();
                startActivity(new Intent(MainActivity.this, BotActivity.class));
            }
        });
        settingsLink(g6, "设备信息", Build.MODEL + " · Android " + Build.VERSION.RELEASE, null,
                new Runnable() {
                    @Override
                    public void run() {
                        DeviceInfo.show(MainActivity.this);
                    }
                });

        // 页脚：一句话说明这些开关存在哪，不占主视觉
        TextView foot = new TextView(this);
        foot.setText("所有开关仍然存在原来的偏好里，升级不会丢设置。\n"
                + "诊断与危险操作：高级模式 / 下载子页 / 保存目录子页");
        foot.setTextSize(10f);
        foot.setTextColor(Ui.textHint(this));
        foot.setLineSpacing(dp(2), 1f);
        LinearLayout.LayoutParams flp = new LinearLayout.LayoutParams(-1, -2);
        flp.topMargin = dp(14);
        flp.leftMargin = dp(4);
        body.addView(foot, flp);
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
        d.show();
    }

    /** 保存目录子页：三条路径各自可打开 / 复制，长路径不再铺在主设置页上。 */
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
        d.show();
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
        t.setBackground(Ui.subtle(this, 12f));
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

    /** Root 检测：只读不写，授权后能多读一些设备参数（从主设置页挪到高级模式）。 */
    private void showRootDialog() {
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("检测 root 权限")
                .setMessage("点「去检测」后系统会弹 root 授权框；同意即拿到最高权限（uid=0）。\n"
                        + "授权后设备信息页会多出：Magisk / KernelSU 版本与模块、Zygisk / LSPosed、\n"
                        + "内核参数、分区表、挂载参数、android_id、序列号、SELinux 等。\n\n"
                        + "只读取、不修改任何系统设置；不给也能正常用，普通权限已能查到绝大多数参数。")
                .setNegativeButton("取消", null)
                .setPositiveButton("去检测", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dlg, int w) {
                        Tip.show(MainActivity.this, "正在请求 root…");
                        Root.request(MainActivity.this, new Runnable() {
                            @Override
                            public void run() {
                                Detect.invalidate();
                                Tip.show(MainActivity.this,
                                        Root.state(MainActivity.this) == Root.GRANTED
                                                ? "已拿到最高权限（uid=0）"
                                                : "未拿到 root，继续用普通权限", true);
                            }
                        });
                    }
                })
                .show();
    }

    /**
     * 闪退日志自查：把 crash-*.txt 和下载页兜底日志找出来直接显示，
     * 用户不用连电脑也能看到是哪一行崩的，方便把原因发回来。
     */
    private void showCrashLogs() {
        StringBuilder sb = new StringBuilder();
        java.io.File dir = getExternalFilesDir(null);
        if (dir == null) dir = getFilesDir();
        java.io.File[] fs = dir == null ? null : dir.listFiles();
        java.util.List<java.io.File> logs = new java.util.ArrayList<>();
        if (fs != null) {
            for (java.io.File f : fs) {
                String n = f.getName();
                if (n.startsWith("crash-") || n.startsWith("downloads-page-error")) logs.add(f);
            }
        }
        java.util.Collections.sort(logs, new java.util.Comparator<java.io.File>() {
            @Override
            public int compare(java.io.File a, java.io.File b) {
                return Long.compare(b.lastModified(), a.lastModified());
            }
        });
        if (logs.isEmpty()) {
            sb.append("没有崩溃记录。\n\n如果还是闪退，请把系统设置里的「应用信息 → 存储 → 清除缓存」前先打开本页看一次，"
                    + "或者描述一下点哪一步闪退、当时有没有正在下载。");
        } else {
            sb.append("共 ").append(logs.size()).append(" 条记录，显示最近 2 条：\n");
            int n = Math.min(2, logs.size());
            for (int i = 0; i < n; i++) {
                java.io.File f = logs.get(i);
                sb.append("\n────────\n").append(f.getName()).append("\n");
                try {
                    java.io.BufferedReader r = new java.io.BufferedReader(
                            new java.io.InputStreamReader(new java.io.FileInputStream(f), "UTF-8"));
                    String line;
                    int lines = 0;
                    while ((line = r.readLine()) != null && lines < 40) {
                        sb.append(line).append("\n");
                        lines++;
                    }
                    r.close();
                } catch (Exception e) {
                    sb.append("读不出来：").append(e).append("\n");
                }
            }
            sb.append("\n────────\n把上面内容发我就能定位到具体哪一行。");
        }
        TextView body = new TextView(this);
        body.setText(sb.toString());
        body.setTextSize(11f);
        body.setLineSpacing(Ui.dp(this, 3), 1f);
        body.setTextColor(Ui.textSecondary(this));
        int pad = Ui.dp(this, 16);
        body.setPadding(pad, pad, pad, pad);
        body.setTextIsSelectable(true);
        android.widget.ScrollView sv = new android.widget.ScrollView(this);
        sv.addView(body);
        new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle("闪退日志")
                .setView(sv)
                .setPositiveButton("知道了", null)
                .setNeutralButton("清掉记录", new android.content.DialogInterface.OnClickListener() {
                    @Override
                    public void onClick(android.content.DialogInterface dd, int w) {
                        java.io.File dir2 = getExternalFilesDir(null);
                        java.io.File[] fs2 = dir2 == null ? null : dir2.listFiles();
                        if (fs2 != null) {
                            for (java.io.File f : fs2) {
                                String n = f.getName();
                                if (n.startsWith("crash-") || n.startsWith("downloads-page-error")) f.delete();
                            }
                        }
                    }
                })
                .show();
    }

    /** 本版更新内容：可上下滑动查看历史版本改了什么、修了什么。 */
    private void showChangelog() {
        // 和讨论区、作者主页同款小窗：底部浮起圆角卡、内部滚动，不再弹系统白框
        MenuSheet.text(this, "更新内容 · 当前 v" + AppConfig.VERSION_NAME, Changelog.all());
    }

    // ------------------------------------------------------------ 杂项

    private int dp(float v) {
        return Ui.dp(this, v);
    }

    private int statusBarHeight() {
        int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
        return id > 0 ? getResources().getDimensionPixelSize(id) : dp(24);
    }

    private int navigationBarHeight() {
        if (Build.VERSION.SDK_INT < 21) return 0;
        int id = getResources().getIdentifier("navigation_bar_height", "dimen", "android");
        int h = id > 0 ? getResources().getDimensionPixelSize(id) : 0;
        return Math.min(h, dp(48));
    }

    private void toast(String s) {
        Tip.show(this, s);
    }
}
