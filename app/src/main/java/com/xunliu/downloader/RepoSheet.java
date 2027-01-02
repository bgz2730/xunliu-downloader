package com.xunliu.downloader;

import android.app.Activity;
import android.app.Dialog;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.text.TextUtils;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.WindowManager;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;

import java.util.ArrayList;
import java.util.List;

/**
 * 下载弹窗（全部版本 + 作者信息）：商店页和作者主页共用这一份。
 */
public final class RepoSheet {

    /**
     * 2.30.166：版本说明的中文缓存（原文 → 译文）。
     * 同一个仓库反复开关弹窗、或在作者页连续点开好几个仓库，同一段说明不该翻第二遍。
     * 满 60 条整体清空 —— 说明文本长、条数少，不需要精细淘汰。
     */
    private static final java.util.HashMap<String, String> NOTES_ZH = new java.util.HashMap<>();

    private static void putNotesZh(String src, String zh) {
        if (src == null || zh == null) return;
        synchronized (NOTES_ZH) {
            if (NOTES_ZH.size() > 60) NOTES_ZH.clear();
            NOTES_ZH.put(src, zh);
        }
    }

    /**
     * 预 inflate 好的面板视图（2.16.0）。
     *
     * 为什么：`dialog_assets` 有几十个 View，主线程 inflate 一次 100~300ms，全发生在「点击之后、
     * 面板弹出之前」—— 用户感觉就是「点了没反应」。这里在**面板关闭后**用后台线程先 inflate 一份，
     * 下次打开直接 setContentView(缓存)；缓存没有就退回同步 inflate，功能不受影响。
     */
    private static volatile View PRE = null;
    private static volatile boolean PRE_BUSY = false;

    /** 后台线程先烘一份面板视图，供下次打开直接用（失败就下次再试）。 */
    private static void warmPre(final Activity act) {
        if (PRE != null || PRE_BUSY || act == null || act.isFinishing() || act.isDestroyed()) return;
        PRE_BUSY = true;
        try {
            new Thread(new Runnable() {
                @Override
                public void run() {
                    View v = null;
                    try {
                        v = LayoutInflater.from(act).inflate(R.layout.dialog_assets, null, false);
                    } catch (Throwable ignored) {
                    }
                    final View vv = v;
                    if (vv != null && !act.isDestroyed()) {
                        act.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                // 2.30.368：烘好到回主线程这段页面可能刚销毁 —— 这时候再塞进 PRE，
                                // 静态缓存就抱着一个已销毁页面的 View 树不放
                                if (act.isFinishing() || act.isDestroyed()) {
                                    PRE_BUSY = false;
                                    return;
                                }
                                PRE = vv;          // 交给主线程持有
                                PRE_BUSY = false;
                            }
                        });
                    } else {
                        PRE_BUSY = false;
                    }
                }
            }, "sheet-preinflate").start();
        } catch (Throwable t) {
            PRE_BUSY = false;
        }
    }

    /**
     * 2.30.368 页面销毁时收尾：PRE 是用那个 Activity 当 Context inflate 的（View.getContext() == 该页），
     * 留着会把整页钉在内存里；而且下次拿它去另一个页面用，主题/窗口也是旧的。
     */
    static void onActivityDestroyed(android.app.Activity a) {
        if (a == null) return;
        try {
            View v = PRE;
            if (v != null && v.getContext() == a) PRE = null;
        } catch (Throwable ignored) {
        }
    }

    public interface OnStart {
        void onStart(Asset a, Task t);
    }

    /**
     * 每帧最多建几个版本行。
     * 3 = 首屏能立刻看到 3 个版本，同时单条主线程消息只承担 3 行的 inflate 成本。
     */
    private static final int ROWS_PER_FRAME = 3;
    /** 补帧用的主线程 Handler：不走 View.postDelayed，面板还没 show 时也一定能执行到。 */
    private static final android.os.Handler MAIN =
            new android.os.Handler(android.os.Looper.getMainLooper());

    /**
     * 一次「打开面板」的各阶段耗时（都是毫秒，-1 = 没走到那一步）。
     *
     * 为什么要有它：flow.open.repo.end 的 costMs 和 buildMs 差得很多（日志里 473ms vs 23ms），
     * 光看这两个数字分不清是「取版本列表慢」还是「算本机安装慢」。拆成四段就一目了然：
     *   indexMs   本地索引补建（PkgIndex.build，读 applicationId）
     *   networkMs 取版本列表（releases 请求；命中缓存记 0）
     *   detectMs  算本机安装状态（Detect.async，遍历全机应用 + 拆词，后台线程）
     *   notesMs   更新说明摘要（Notes.summarize / summaryLines，建行时逐条算）
     * 剩下的就是 buildMs（inflate + 建视图）。
     */
    private static final class Ph {
        long indexMs = -1;      // 本地索引补建，毫秒
        long networkMs = -1;    // 取版本列表，毫秒
        long detectMs = -1;     // 算本机安装状态，毫秒
        long notesMs = 0;       // 更新说明摘要累计，毫秒

        void put(org.json.JSONObject d) {
            try {
                if (indexMs >= 0) d.put("indexMs", indexMs);       // 补建本地索引（毫秒）
                if (networkMs >= 0) d.put("networkMs", networkMs); // 取版本列表（毫秒，0 = 命中缓存）
                if (detectMs >= 0) d.put("detectMs", detectMs);    // 算本机安装状态（毫秒）
                d.put("notesMs", notesMs);                          // 更新说明摘要累计（毫秒）
            } catch (Throwable ignored) {
            }
        }
    }

    private RepoSheet() {
    }

    /** 版本列表缓存：同一个资源再点开秒出，不用每次都等一圈网络。 */
    private static final java.util.HashMap<String, List<Release>> CACHE =
            new java.util.HashMap<>();

    /**
     * 同一个仓库的面板，同一时刻只允许建一次。
     *
     * 一次点开会有两条路都把 build() 叫进来：GithubClient.releases 回来一次，
     * Detect.async 回来一次（缓存命中时还是同步回调），于是整块布局被 inflate 两遍 ——
     * 1.96 日志里 1578ms 和 1824ms 那两条 frame.stall 就是这么来的。
     * 这里用一个「当前已经开着的是哪个仓库」的令牌挡掉第二次：
     * 第二次进来只把新的安装状态推给已开着的面板，不再碰布局。
     */
    private static Dialog LIVE;
    private static String LIVE_REPO = "";
    private static long LIVE_AT = 0;
    private static InsSink LIVE_SINK;

    /** 把「本机安装状态」推进已打开的面板（不复用布局，只刷新文字）。 */
    private interface InsSink {
        void push(Detect.Result r);
    }

    public static void open(final Activity act, final Repo repo, final OnStart start) {
        // 面板已经开着同一个仓库：连 flow 都不开，直接吞掉。
        // （build() 里还有一层护栏，但那层要等 releases 请求回来才生效，日志里 13.282/13.464
        //  两次 flow.start 就是同一张卡片被点出两次，白跑一轮网络。）
        if (LIVE != null && LIVE.isShowing() && repo != null && repo.fullName != null
                && repo.fullName.equals(LIVE_REPO)
                && android.os.SystemClock.uptimeMillis() - LIVE_AT < 3000) {
            return;
        }
        // flow.open.repo.start（INFO）：打开仓库面板是一次「完整操作」，从这里开一个 flowId，
        // 后面取版本、算安装状态、面板出来都用同一个 id，方便按一次点击串日志。
        // 本机浏览次数 +1（只统计真正点开面板的，作者页/搜索页/关注页点开都算一次）
        Views.hit(act, repo.host() + "/" + repo.fullName);
        final com.xunliu.downloader.log.Trace.Flow flow =
                com.xunliu.downloader.log.Trace.begin("打开 " + repo.fullName);
        final Ph ph = new Ph();   // 各阶段耗时（index / network / detect / notes）
        // 顺手补一次本地索引（没索引的仓库：后台读 applicationId）。索引建好后卡片会自己刷成
        // 「已装 / 更新」，这里只负责把结果写进索引表。
        long tIndex = android.os.SystemClock.uptimeMillis();
        // 本地安装索引只对 GitHub 条目补建：PkgIndex 内部问的是 GitHub 的 applicationId，
        // Gitee 仓库拿过去只会白跑一趟，还会把「是否本机已装」判断错。
        if (!repo.isGitee()) PkgIndex.build(act, repo, null);
        ph.indexMs = android.os.SystemClock.uptimeMillis() - tIndex;   // 补建本地索引（毫秒）
        // key 带上平台：github.com/foo/bar 与 gitee.com/foo/bar 是两个完全不同的仓库
        final String cacheKey = repo.fullName == null ? null : (repo.host() + "/" + repo.fullName);
        List<Release> hit = cacheKey == null ? null : CACHE.get(cacheKey);
        try {
            org.json.JSONObject fd = new org.json.JSONObject();
            fd.put("repo", repo.fullName == null ? "" : repo.fullName);   // 仓库全名 owner/name
            fd.put("from", act.getClass().getSimpleName());               // 从哪个页面点开的
            fd.put("cacheHit", hit != null && !hit.isEmpty());            // 是否命中版本缓存（true 就不用再请求）
            fd.put("flowId", flow.id);                                    // 本次打开面板的编号（end 那条用同一个）
            com.xunliu.downloader.log.Logx.event(com.xunliu.downloader.log.Logx.UX,
                    com.xunliu.downloader.log.LogEvents.FLOW_OPEN_REPO_START,
                    "打开面板 " + repo.fullName, fd);
        } catch (Throwable ignored) {
        }
        if (hit != null && !hit.isEmpty()) {
            ph.networkMs = 0;                                  // 命中版本缓存：没有网络耗时
            show(act, repo, hit, start, flow, ph);
            return;
        }
        // 2.30.436：请求先发，加载卡延后 120ms 再弹（网络快时根本不出卡，不再闪一下）；
        // 以前是先建卡弹卡再发请求，新卡视图多，把网络起步压后了，手感反而比旧版慢。
        final long tNet = android.os.SystemClock.uptimeMillis();
        final android.os.Handler loadH = new android.os.Handler(android.os.Looper.getMainLooper());
        final Dialog[] loadRef = {null};
        final boolean[] settled = {false};
        final Runnable showLoad = new Runnable() {
            @Override
            public void run() {
                if (settled[0] || act.isFinishing() || act.isDestroyed()) return;
                try {
                    loadRef[0] = loadingCard(act, repo);
                } catch (Throwable ignored) {
                    loadRef[0] = null;
                }
            }
        };
        loadH.postDelayed(showLoad, 120L);
        // 按平台分发：GitHub 走原路；Gitee 走 GiteeClient（release 优先，没有就退 tag + 源码 zip）
        GithubClient.Callback<List<Release>> relCb = new GithubClient.Callback<List<Release>>() {
            @Override
            public void onResult(List<Release> data, String error) {
                // 2.30.436：收工就把挂着的延迟弹卡任务撤掉并强关卡，杜绝「正片已出、加载卡还在转」
                settled[0] = true;
                loadH.removeCallbacks(showLoad);
                dismissQuiet(loadRef[0]);
                loadRef[0] = null;
                ph.networkMs = android.os.SystemClock.uptimeMillis() - tNet;   // 取版本列表（毫秒）
                // 先判 error：网络失败时 data 也是 null，2.8.0 先判空会把「请求失败」误记成「这个仓库没有 Release」，
                // 还会把 no-res 缓存写进去（之后一直显示「无资源」）。顺序不能反。
                if (error != null) {
                    toast(act, repo.name + "：" + error);
                    // flow.open.repo.end（WARN）：失败路径也带 phase + networkMs，896ms 花在哪一眼能看出来
                    flow.end(com.xunliu.downloader.log.LogEvents.FLOW_OPEN_REPO_END, false,
                            failD(repo, "network", ph, error), error);
                    return;
                }
                if (data == null || data.isEmpty()) {
                    // 作者没发过 release：记下来，列表里改显示「无资源 · 看主页」
                    RepoVer.setNoRes(cacheKey == null ? repo.fullName : cacheKey, true);
                    // 2.30.144：以前只丢一个 toast，用户看到「下载」按钮点下去像是没反应；
                    // 现在给一张说明卡，并留「去作者主页」这条能走的路。
                    if (!act.isFinishing()) {
                        try {
                            noResCard(act, repo);
                        } catch (Throwable ignored) {
                        }
                    }
                    // flow.open.repo.end（INFO，result=no_release）：这是用户可预期的正常结果，不该报 WARN
                    flow.endExpected(com.xunliu.downloader.log.LogEvents.FLOW_OPEN_REPO_END, "no_release",
                            failD(repo, "no-release", ph, "仓库没有发过 Release"), "无 Release");
                    return;
                }
                RepoVer.setNoRes(cacheKey == null ? repo.fullName : cacheKey, false);
                if (cacheKey != null && data.size() <= 60) {
                    CACHE.put(cacheKey, data);
                }
                try {
                    show(act, repo, data, start, flow, ph);
                } catch (Throwable t) {
                    toast(act, "打开版本列表出错：" + t.getClass().getSimpleName());
                    flow.end(com.xunliu.downloader.log.LogEvents.FLOW_OPEN_REPO_END, false,
                            failD(repo, "show", ph, t.getClass().getSimpleName()), t.getClass().getSimpleName());
                }
            }
        };
        if (repo.isGitee()) {
            GiteeClient.releases(repo, relCb);
        } else {
            GithubClient.releases(repo, relCb);
        }
    }

    /**
     * 失败 / 预期分支的公共字段：成功路径靠 {@link Ph} 的细分，失败路径就靠这里的 phase 说明「卡在哪一段」。
     *
     * 为什么要有它：2.8.0 的失败路径 flow.open.repo.end 只有 result:fail + reason，
     * 日志里 terrakok/Cicerone 那条 costMs:896 看不出 896ms 是等网络、算安装状态，还是建面板。
     *
     * @param repo   仓库
     * @param phase  卡住的阶段：network（取版本列表）/ no-release（没发版）/ detect（算安装状态）/ build（建面板）/ show
     * @param ph     已有的分阶段耗时（有哪项就带哪项，没算到的不写）
     * @param detail 细节（异常短名 / 错误文案）
     */
    private static org.json.JSONObject failD(Repo repo, String phase, Ph ph, String detail) {
        org.json.JSONObject d = new org.json.JSONObject();
        try {
            d.put("repo", repo.fullName == null ? "" : repo.fullName);   // 仓库全名
            d.put("phase", phase);                                       // 卡在哪个阶段
            d.put("cacheHit", false);                                    // 走到失败路径说明没命中版本缓存
            if (ph != null) ph.put(d);                                   // networkMs / detectMs / notesMs / indexMs
            if (detail != null && !detail.trim().isEmpty()) {
                d.put("detail", detail);                                 // 细节（异常短名 / 错误文案）
            }
        } catch (Throwable ignored) {
        }
        return d;
    }

    private static String categoryCn(String cat) {        if (cat == null) return "";
        if (cat.startsWith("AI")) return "AI 分类";
        if (cat.contains("工具")) return "工具";
        if (cat.contains("游戏")) return "游戏";
        if (cat.contains("影音") || cat.contains("媒体")) return "影音";
        return cat;
    }

    private static void show(final Activity act, final Repo repo,
                             final List<Release> rels, final OnStart start,
                             final com.xunliu.downloader.log.Trace.Flow flow, final Ph ph) {
        final String topTag = rels.isEmpty() ? "" : rels.get(0).tag;
        // 顺手记下「作者最新版本」：搜索页 / 作者页 / 商店列表据此显示「可更新」
        RepoVer.set(repo.host() + "/" + repo.fullName, topTag);
        final Follows.Item followRec = Follows.find(act, repo.fullName);
        // Detect.of 要遍历全机应用 + 拆词匹配，一次几百毫秒（日志里 413ms / 292ms 两条都在这里）。
        // 现在放到 detect-async 线程算，算完回主线程再建面板；同一仓库重复打开直接命中缓存。
        final long tDetect = android.os.SystemClock.uptimeMillis();
        Detect.async(act, repo, followRec, topTag, new Detect.Cb() {
            @Override
            public void onResult(Detect.Result r) {
                ph.detectMs = android.os.SystemClock.uptimeMillis() - tDetect;   // 算本机安装状态（毫秒）
                if (act.isFinishing() || act.isDestroyed()) {
                    // 页面已经关了：面板不建了，但 flow 要收尾，否则这个 id 就再也等不到 end
                    flow.end(com.xunliu.downloader.log.LogEvents.FLOW_OPEN_REPO_END, false,
                            failD(repo, "detect", ph, "页面已关闭"), "页面已关闭");
                    return;
                }
                try {
                    build(act, repo, rels, start, r, topTag, followRec, flow, ph);
                } catch (Throwable t) {
                    toast(act, "打开版本列表出错：" + t.getClass().getSimpleName());
                    flow.end(com.xunliu.downloader.log.LogEvents.FLOW_OPEN_REPO_END, false,
                            failD(repo, "build", ph, t.getClass().getSimpleName()),
                            t.getClass().getSimpleName());
                }
            }
        });
    }

    private static void build(final Activity act, final Repo repo, final List<Release> rels,
                              final OnStart start, final Detect.Result ins0,
                              final String topTag, final Follows.Item followRec,
                              final com.xunliu.downloader.log.Trace.Flow flow, final Ph ph) {
        // 已经在显示同一个仓库的面板：只更新安装状态，直接返回（这是那两条 1.5s inflate 的根因）
        if (LIVE != null && LIVE.isShowing() && repo.fullName != null
                && repo.fullName.equals(LIVE_REPO)
                && android.os.SystemClock.uptimeMillis() - LIVE_AT < 3000) {
            com.xunliu.downloader.log.Logx.i(com.xunliu.downloader.log.Logx.UX,
                    "repo.dup", "面板已打开，跳过重复 build · " + repo.fullName);
            if (LIVE_SINK != null) {
                try {
                    LIVE_SINK.push(ins0);
                } catch (Throwable ignored) {
                }
            }
            // flow.open.repo.end（INFO）：命中了「面板已经在显示」的护栏，没有真的重建，计 dup
            try {
                org.json.JSONObject fd = new org.json.JSONObject();
                fd.put("repo", repo.fullName == null ? "" : repo.fullName);
                fd.put("dup", true);        // true = 面板已开着，这次没有重新 inflate
                flow.end(com.xunliu.downloader.log.LogEvents.FLOW_OPEN_REPO_END, true, fd, null);
            } catch (Throwable ignored) {
            }
            return;
        }
        final long bT0 = com.xunliu.downloader.log.PerfWatch.start();
        // 本机安装状态的可更新盒子：先放后台算好的结果，应用清单热完之后再刷一次
        final Detect.Result[] insBox = {ins0};
        final Dialog d = new Dialog(act);
        // 2.30.338：作者那层里又换了内容（GitHub 主页 / 讨论区）的时候，返回键先退回作者页，
        // 不能一按就把整张卡关了 —— 外卡不动，退的是里面那一层。
        d.setOnKeyListener(new android.content.DialogInterface.OnKeyListener() {
            @Override
            public boolean onKey(android.content.DialogInterface di, int code, android.view.KeyEvent e) {
                if (code == android.view.KeyEvent.KEYCODE_BACK
                        && e.getAction() == android.view.KeyEvent.ACTION_UP) {
                    View p = d.findViewById(R.id.authorPane);
                    Object t = p == null ? null : p.getTag(R.id.action);
                    if (t instanceof View && ((View) t).getVisibility() == View.VISIBLE) {
                        Object c = ((View) t).getTag(R.id.closeBtn);
                        if (c instanceof Runnable) {
                            ((Runnable) c).run();
                            return true;
                        }
                    }
                }
                return false;
            }
        });
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        View pre = PRE;
        if (pre != null) {
            PRE = null;                     // 一份只能用一次（内部 View 状态会被这次绑定改掉）
            try {
                d.setContentView(pre);
            } catch (Throwable t) {
                d.setContentView(R.layout.dialog_assets);
            }
        } else {
            d.setContentView(R.layout.dialog_assets);
        }
        // 点击链路打点：inflate 结束（含上面这次 hit/miss，日志里一眼看得出预烘有没有命中）
        com.xunliu.downloader.log.ClickChain.stage("inflate");
        // 2.30.286：详情卡也走搜索卡那套数据 —— 卡高锁定（可用高 84%）、上两角 28dp 圆弧、
        // 下两角直角、卡底贴屏幕物理底。原来它是 wrap_content，一个版本和二十二个版本的面板
        // 高度差一倍，点不同资源进去卡顶位置全不一样。
        Sheet.pierce(d, act, R.id.card);
        // 壳换了，拖动关闭这条手势得补回来（pierce 只管壳，不挂手势）
        Sheet.dragToDismiss(d, d.findViewById(R.id.card));

        final LayoutInflater inf = LayoutInflater.from(act);
        // 每行都 new 一个 GradientDrawable 也是一笔开销：外观完全一样，做一个共享给所有行
        final android.graphics.drawable.Drawable linkBg =   // 2.30.210：浅灰圆钮底，不再是一颗 999 胶囊
                Ui.solid(act, 13f, Ui.isDark(act) ? 0xFF20242C : 0xFFF2F4F8);
        // 2.30.114：资产行底不再全局共享同一个 Drawable 实例。
        // 共享的 Drawable 只有一个 mBounds 和一个 Callback，几十行叠着用会互相踩，
        // 视觉上就是那一大片连在一起、边缘发糊的圆斑。这里每行自己 new 一个。
        final float assetRadius = 12f;   // 2.30.210：16 -> 12，跟作者卡 14 / 面板 26 拉开三级

        // ---------- 头部：图标 + 名称
        View iconBox = d.findViewById(R.id.iconBox);
        final TextView letter = d.findViewById(R.id.iconLetter);
        final ImageView icon = d.findViewById(R.id.repoIcon);
        int[] cs = repo.colors();
        // 2.30.214：照稿 —— 52dp 方块 + 15dp 圆角 + 渐变底；有作者头像时圆角块被头像盖住，没头像时是字母块
        iconBox.setBackground(Ui.gradient(act, 15f, cs[0], cs[1]));
        letter.setText(repo.letter());
        bindCircle(act, repo.avatarUrl, icon, letter);

        TextView title = d.findViewById(R.id.title);
        title.setText(repo.name);
        TextView sub = d.findViewById(R.id.subtitle);
        String seen = Views.text(act, repo.fullName);
        sub.setText(repo.fullName + " · " + rels.size() + " 个版本"
                + (repo.stars > 0 ? " · " + repo.starsText() : "")
                + (seen.isEmpty() ? "" : " · " + seen));

        // ---------- 信息胶囊：星数 / Fork / 分类，一眼判断值不值得下
        // 已装应用列表还没扫过时先热一遍：热完把资产行上的「本机 vX / 可更新」补上，
        // 不用用户关掉面板再进一次
        final java.util.List<Runnable> refreshers = new java.util.ArrayList<>();
        if (!Detect.cached()) {
            Detect.warm(act.getApplicationContext(), new Runnable() {
                @Override
                public void run() {
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            // 清单刚扫好，重新算一次（这次会命中新清单的缓存），再刷资产行
                            Detect.async(act, repo, followRec, topTag, new Detect.Cb() {
                                @Override
                                public void onResult(Detect.Result r) {
                                    insBox[0] = r;
                                    for (Runnable rf : refreshers) {
                                        try {
                                            rf.run();
                                        } catch (Throwable ignored) {
                                        }
                                    }
                                }
                            });
                        }
                    });
                }
            });
        }
        // 本机安装状态：上面已经算好传进来（后台算的）
        final Detect.Result ins = ins0;

        // state.install / state.update（INFO）：把「这台机器装的是哪个版本」钉进日志。
        // 以后用户说「一直提示我可更新」，看这两条就能分清是识别错了，还是真的装了旧版。
        try {
            if (ins.exists()) {
                // 包名 + 本机版本
                // 带上本机 versionCode：只比版本名有时候分不清「同名字但换了包」
                com.xunliu.downloader.log.Track.install(repo.fullName, ins.pkg, ins.ver,
                        Detect.versionCode(act, ins.pkg));
                int up = ins.compareTo(topTag);
                if (up > 0) {
                    // 本机 < 作者最新：旧版本 → 新版本
                    com.xunliu.downloader.log.Track.update(repo.fullName, ins.pkg, ins.ver,
                            Ver.of(topTag));
                }
            }
        } catch (Throwable ignored) {
        }

        // 2.30.303：换成会换行的容器。横向 LinearLayout 不会换行，最后那颗「🌐 翻译说明」
        // 被压成 0 宽后一字一行竖着排，把整行撑到三百多像素，下面那片空白就是它撑的。
        WrapRow chips = new WrapRow(act, Ui.dp(act, 6));
        String[] facts = {
                repo.stars > 0 ? "★ " + Fmt.count(repo.stars) : "",
                repo.forks > 0 ? "⑂ " + Fmt.count(repo.forks) : "",
                TextUtils.isEmpty(repo.category) ? "" : categoryCn(repo.category),
                ins.exists() ? "已装 v" + ins.ver : ""
        };
        for (String f : facts) {
            if (TextUtils.isEmpty(f)) continue;
            TextView chipView = new TextView(act);
            chipView.setText(f);
            metric(act, chipView);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            clp.rightMargin = Ui.dp(act, 6);
            chipView.setLayoutParams(clp);
            chips.addView(chipView);
        }
        // 2.26.0：星标/下载量/最新版没拿到就登记补齐；回来把星标胶囊补到最前面（不整页重开）
        if (repo.stars <= 0 || repo.downloads < 0) {
            final String subBase = repo.fullName + " · " + rels.size() + " 个版本"
                    + (seen.isEmpty() ? "" : " · " + seen);
            RepoStats.ensure(act, repo, new Runnable() {
                @Override
                public void run() {
                    if (repo.stars <= 0 && repo.downloads < 0) return;
                    try {
                        TextView s2 = d.findViewById(R.id.subtitle);
                        if (s2 != null && s2.getText().toString().indexOf('★') < 0) {
                            s2.setText(subBase + (repo.stars > 0 ? " · ★ " + Fmt.count(repo.stars) : ""));
                        }
                        if (repo.stars > 0 && chips.getChildCount() > 0) {
                            TextView first = (TextView) chips.getChildAt(0);
                            if (first.getText().toString().startsWith("★")) return;
                            TextView cv = new TextView(act);
                            cv.setText("★ " + Fmt.count(repo.stars));
                            metric(act, cv);
                            LinearLayout.LayoutParams lp2 = new LinearLayout.LayoutParams(
                                    LinearLayout.LayoutParams.WRAP_CONTENT,
                                    LinearLayout.LayoutParams.WRAP_CONTENT);
                            lp2.rightMargin = Ui.dp(act, 6);
                            cv.setLayoutParams(lp2);
                            chips.addView(cv, 0);
                        }
                    } catch (Throwable ignored) {
                    }
                }
            });
        }
        // ---------- 翻译：走 GitApps 那条免费引擎链（必应国内 → 有道 → Google → MyMemory），
        // 只在最新版说明不是中文时才出现；点了弹一层译文，不改页面里正在显示的原文
        if (!rels.isEmpty() && !TextUtils.isEmpty(rels.get(0).body)) {
            final String trSrc = rels.get(0).body;
            // 2.30.166：进资源主页就自动译一次，不等用户点「翻译说明」。
            // 译文存进 NOTES_ZH（原文 → 中文），切到别的仓库再回来直接命中，不重翻。
            java.util.List<String> tl = Notes.summaryLines(trSrc, 40);
            final String trFull = TextUtils.join("\n", tl);
            final boolean trNeed = !TextUtils.isEmpty(trFull) && !Tr.isChinese(trFull);
            final TextView trChip = new TextView(act);
            final String[] trZh = {trNeed ? NOTES_ZH.get(trFull) : null};
            trChip.setText(trZh[0] != null ? "🌐 中文" : (trNeed ? "🌐 翻译中" : "🌐 翻译"));
            metricBlue(act, trChip);
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            tlp.rightMargin = Ui.dp(act, 6);
            trChip.setLayoutParams(tlp);
            trChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!trNeed) {
                        toast(act, "这条说明本来就是中文");
                        return;
                    }
                    if (trZh[0] != null) {
                        MenuSheet.text(act, "中文说明 · 已自动翻译", trZh[0]);
                        return;
                    }
                    toast(act, "正在翻译…");
                    Tr.translateAsync(act, trFull, new Tr.One() {
                        @Override
                        public void onText(String zh, String engine) {
                            if (TextUtils.isEmpty(zh)) {
                                toast(act, "这次没翻成，稍后再试");
                                return;
                            }
                            trZh[0] = zh;
                            putNotesZh(trFull, zh);
                            trChip.setText("🌐 中文");
                            MenuSheet.text(act,
                                    "中文译文" + (TextUtils.isEmpty(engine) ? "" : " · " + engine), zh);
                        }
                    });
                }
            });
            chips.addView(trChip);
            if (trNeed && trZh[0] == null) {
                Tr.translateAsync(act, trFull, new Tr.One() {
                    @Override
                    public void onText(String zh, String engine) {
                        if (TextUtils.isEmpty(zh)) {
                            trChip.setText("🌐 翻译");
                            return;
                        }
                        trZh[0] = zh;
                        putNotesZh(trFull, zh);
                        trChip.setText("🌐 中文");
                    }
                });
            }
        }

        // 2.30.214：指标行改成 XML 里固定的 metricsBox（稿里挂在仓库行下面那一排胶囊）
        final LinearLayout metricsBox = d.findViewById(R.id.metricsBox);
        if (metricsBox != null) {
            metricsBox.removeAllViews();
            metricsBox.addView(chips);
        }

        // ---------- 关注 + 关注类型：紧挨着，先选要看哪类文件（全部 / APK / IPA），再决定关注
        final String headTag = topTag;
        final boolean apkAvail = hasKind(rels, "APK");
        final boolean ipaAvail = hasKind(rels, "IPA");
        final java.util.List<String> types = new ArrayList<>();
        types.add("全部");
        if (apkAvail) types.add("APK");
        if (ipaAvail) types.add("IPA");

        final boolean followed = Follows.is(act, repo.fullName);
        Follows.Item rec = Follows.find(act, repo.fullName);
        final String[] picked = {followed && rec != null && !TextUtils.isEmpty(rec.kind)
                ? rec.kind : (types.size() == 2 ? types.get(1) : "全部")};

        // ---------- 订阅控制（2.30.214 照稿）：一行「已订阅更新 / 订阅更新」+ 右侧分段（全部 / 仅 APK / 仅 IPA）
        // 原来这里是「关注按钮 + 关注 全部 / 关注 APK」几个胶囊挤一排，三个词连读分不清是订阅还是筛选。
        final LinearLayout segBox = d.findViewById(R.id.segBox);
        final TextView subLabel = d.findViewById(R.id.subLabel);
        final View subRowV = d.findViewById(R.id.subRow);
        if (subRowV != null) subRowV.setBackground(softPill(act, 13f));
        if (segBox != null) segBox.setBackground(trackBg(act));
        final Runnable[] segPaint = new Runnable[1];
        segPaint[0] = new Runnable() {
            @Override
            public void run() {
                if (segBox == null) return;
                boolean on = Follows.is(act, repo.fullName);
                Follows.Item rec2 = Follows.find(act, repo.fullName);
                if (on && rec2 != null && !TextUtils.isEmpty(rec2.kind)) picked[0] = rec2.kind;
                if (subLabel != null) {
                    subLabel.setText(repo.isGitee() ? "Gitee 暂不支持订阅"
                            : (on ? "已订阅更新" : "订阅更新"));
                }
                segBox.removeAllViews();
                segBox.setVisibility(repo.isGitee() ? View.GONE : View.VISIBLE);
                if (repo.isGitee()) return;
                for (final String t : types) {
                    TextView seg = new TextView(act);
                    seg.setText("全部".equals(t) ? "全部" : "仅 " + t);
                    seg.setTextSize(11f);
                    seg.setGravity(Gravity.CENTER);
                    seg.setIncludeFontPadding(false);
                    seg.setPadding(Ui.dp(act, 10), 0, Ui.dp(act, 10), 0);
                    boolean sel = on && picked[0].equals(t);
                    seg.setTextColor(sel ? 0xFFFFFFFF
                            : (Ui.isDark(act) ? 0xFF9A8F96 : 0xFF807078));
                    seg.setBackground(sel ? Ui.solid(act, 99f, Theme.accent(act)) : null);
                    seg.getPaint().setFakeBoldText(true);
                    LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                            LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(act, 20));
                    lp.rightMargin = Ui.dp(act, 2);
                    seg.setLayoutParams(lp);
                    Anim.press(seg, 0.94f);
                    seg.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            boolean now = Follows.is(act, repo.fullName);
                            if (!now) {
                                Follows.toggle(act, repo, headTag, t);
                                picked[0] = t;
                                Tip.show(act, "已订阅 " + repo.name + "（" + t + "），发新版会提醒你");
                            } else if (!picked[0].equals(t)) {
                                Follows.setKind(act, repo.fullName, t);
                                picked[0] = t;
                                Tip.show(act, "订阅类型已改为「" + t + "」");
                            } else {
                                Follows.toggle(act, repo, headTag, t);
                                Tip.show(act, "已取消订阅");
                            }
                            com.xunliu.downloader.log.Track.click("RepoSheet", "订阅 " + t);
                            if (act instanceof MainActivity) ((MainActivity) act).refreshMsgDot();
                            // 版本列表要按新类型重排：重开一次面板最省事（跟以前同一套做法）
                            try {
                                d.dismiss();
                                show(act, repo, rels, start,
                                        com.xunliu.downloader.log.Trace.begin("重开面板 " + repo.fullName),
                                        new Ph());
                            } catch (Throwable ignored) {
                            }
                        }
                    });
                    segBox.addView(seg);
                }
            }
        };
        segPaint[0].run();
        if (subLabel != null) {
            subLabel.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (repo.isGitee()) {
                        Tip.show(act, "Gitee 仓库暂不支持订阅提醒，先手动来看新版本吧");
                        return;
                    }
                    if (!Follows.is(act, repo.fullName)) {
                        Tip.show(act, "点右边选一类来订阅");
                        return;
                    }
                    Follows.toggle(act, repo, headTag, picked[0]);
                    Tip.show(act, "已取消订阅 " + repo.name);
                    if (act instanceof MainActivity) ((MainActivity) act).refreshMsgDot();
                    segPaint[0].run();
                }
            });
        }

        // ---------- 作者行
        View authorCard = d.findViewById(R.id.authorCard);
        authorCard.setBackground(softPill(act, 13f));   // 2.30.214：照稿 —— 浅底 + 1px 粉边 + 13dp
        TextView authorGoV = d.findViewById(R.id.authorGo);
        if (authorGoV != null) {
            // 2.30.214：照稿 —— 淡粉底 + 1px 粉边 + 99 圆角的「主页 ↗」
            android.graphics.drawable.GradientDrawable ag =
                    new android.graphics.drawable.GradientDrawable();
            ag.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            ag.setCornerRadius(Ui.dp(act, 99f));
            ag.setColor(Ui.isDark(act) ? Ui.withAlpha(Theme.accent(act), 0x2E) : 0xFFFFE8F1);
            ag.setStroke(Ui.dp(act, 1f),
                    Ui.isDark(act) ? Ui.withAlpha(Theme.accent(act), 0x66) : 0xFFF5C3D6);
            authorGoV.setBackground(ag);
            authorGoV.setTextColor(Ui.isDark(act) ? 0xFFFFC7DD : 0xFFD63872);
        }
        final ImageView authorAvatar = d.findViewById(R.id.authorAvatar);
        final TextView authorName = d.findViewById(R.id.authorName);
        final TextView authorBio = d.findViewById(R.id.authorBio);
        authorName.setText("@" + repo.owner);
        // 2.30.210：原来先写「加载作者主页…」占位，卡里空一行；现在直接上仓库全名 + 星数，
        // 作者信息回来再替换，卡里任何时候都有内容
        authorBio.setText(repo.fullName + (repo.stars > 0 ? " · " + repo.starsText() : ""));
        if (repo.isGitee()) {
            // Gitee 的作者页没有对应接口可查，头像直接用搜索返回的，简介写实
            String av = TextUtils.isEmpty(repo.avatarUrl)
                    ? "https://gitee.com/" + repo.owner : repo.avatarUrl;
            bindCircle(act, av, authorAvatar, null);
            authorBio.setText("Gitee 作者 · 点开看 TA 在 Gitee 的主页");
        } else {
            bindCircle(act, "https://github.com/" + repo.owner + ".png?size=200", authorAvatar, null);
        }

        if (!repo.isGitee()) GithubClient.user(repo.owner, new GithubClient.Callback<Owner>() {
            @Override
            public void onResult(Owner o, String error) {
                if (o == null || error != null) {
                    authorBio.setText("点开看作者主页");
                    return;
                }
                authorName.setText("@" + o.login + (o.name.isEmpty() ? "" : " · " + o.name));
                String bio = o.bio == null ? "" : o.bio.trim();
                if (!bio.isEmpty()) {
                    authorBio.setText(bio);
                    // 2.30.166：资源主页里的作者简介接自动翻译（英文简介自动转中文）
                    AutoTr.into(act, authorBio, bio);
                } else {
                    authorBio.setText(o.followers + " 关注者 · " + o.repos + " 个仓库");
                }
            }
        });

        View.OnClickListener toAuthor = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 2.30.143：这一层本来就是从作者主页点进来的话，再开一个作者页只会叠成第二层，
                // 返回还得点两次。原地提示即可。
                if (act instanceof AuthorActivity) {
                    String who = repo.owner == null || repo.owner.isEmpty() ? "作者" : repo.owner;
                    Tip.show(act, "你已经在 " + who + " 的主页了");
                    return;
                }
                // 2.30.271：不翻页、不叠窗 —— 就地在这张卡里把内容换成作者。
                // 卡壳（宽度/圆角/描边/位置/高度）全是同一张，只有 repoBody 被 authorPane 盖住。
                final View pane = d.findViewById(R.id.authorPane);
                final View body = d.findViewById(R.id.repoBody);
                if (pane != null) {
                    // 2.30.283：作者这一层不再「长在详情卡里」，整张卡切到搜索卡那套数据 ——
                    // 卡高锁死（可用高 84%），不会因为作者资源少就把卡缩成一小块；
                    // 上两角 28dp 圆弧、下两角直角、卡底贴屏幕物理底，作者资源列表从卡底穿出去。
                    final View cardV = d.findViewById(R.id.card);
                    final android.view.ViewGroup.LayoutParams oldCardLp =
                            cardV == null ? null : cardV.getLayoutParams();
                    if (cardV != null) {
                        Sheet.pierce(d, act, R.id.card);
                    }
                    // 面板整层铺满这张卡：卡自己的裁剪（outline 上圆下直）会把面板一起裁，
                    // 所以面板自己不画底、不画圆角、不再裁一次。
                    // 2.30.304：面板必须自己有底。2.30.283 把底去掉、指望外层卡兜，
                    // 可这一层是「盖在卡内容之上」的叠层 —— 下面是还活着的资源详情（标题、
                    // 版本列表全在），底一透，两层内容就叠印成一团（截图里 DSHgo 和作者名压一起）。
                    // 底照卡自己的皮来：同色 + 上两角 28dp 圆弧、下两角直角。
                    android.graphics.drawable.GradientDrawable pbg =
                            new android.graphics.drawable.GradientDrawable();
                    pbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
                    pbg.setColor(Ui.isDark(act) ? 0xFF12151A : 0xFFFFFFFF);
                    int prr = Ui.dp(act, 28f);
                    pbg.setCornerRadii(new float[]{prr, prr, prr, prr, 0, 0, 0, 0});
                    pane.setBackground(pbg);
                    pane.setClipToOutline(false);
                    android.view.ViewGroup.LayoutParams plp = pane.getLayoutParams();
                    if (plp != null) {
                        plp.width = -1;
                        plp.height = -1;
                        pane.setLayoutParams(plp);
                    }
                    final android.view.ViewGroup.LayoutParams bodyLpOld =
                            body == null ? null : body.getLayoutParams();
                    pane.setVisibility(View.VISIBLE);
                    AuthorPane.attach(act, pane, repo.owner, repo.fullName, repo.source,
                            new Runnable() {
                                @Override
                                public void run() {
                                    pane.setVisibility(View.GONE);
                                    // 2.30.283：收回作者层时把卡壳还原成资源详情那一套 ——
                                    // 内容自适应的高度、四角 14dp、底 18dp。不然详情卡会一直顶着
                                    // 作者层那把 84% 的固定高度。
                                    try {
                                        Sheet.pierce(d, act, R.id.card);
                                        // 卡壳不再回 wrap：详情卡本身就是搜索卡那套固定高
                                        if (body != null && bodyLpOld != null) {
                                            body.setLayoutParams(bodyLpOld);
                                        }
                                        android.view.ViewGroup.LayoutParams lp1 = pane.getLayoutParams();
                                        if (lp1 != null) {
                                            lp1.height = -1;
                                            pane.setLayoutParams(lp1);
                                        }
                                    } catch (Throwable ignored) {
                                    }
                                }
                            },
                            new Runnable() {
                                @Override
                                public void run() {
                                    d.dismiss();
                                }
                            });
                    return;
                }
                // 兜底（老布局没有面板位）：还是开作者页
                Intent i = new Intent(act, AuthorActivity.class);
                i.putExtra(AuthorActivity.EXTRA_LOGIN, repo.owner);
                i.putExtra(AuthorActivity.EXTRA_REPO, repo.fullName);
                i.putExtra(AuthorActivity.EXTRA_SOURCE, repo.source);
                i.putExtra(AuthorActivity.EXTRA_EMBED, true);
                act.startActivity(i);
            }
        };
        authorCard.setOnClickListener(toAuthor);
        // 长按作者卡：复制仓库链接（作者页点一下就能进）
        authorCard.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                android.content.ClipboardManager cp = (android.content.ClipboardManager)
                        act.getSystemService(android.app.Activity.CLIPBOARD_SERVICE);
                cp.setPrimaryClip(android.content.ClipData.newPlainText("repo", repo.webUrl()));
                Tip.show(act, "已复制仓库链接");
                return true;
            }
        });
        // ---------- 版本列表
        final boolean VER_ZONE = true;   // 2.30.116：版本列表回来了
        final TextView verLabel = d.findViewById(R.id.verLabel);
        verLabel.setText("全部版本（" + rels.size() + "）");
        // 标题行右侧挂一个「概览」：站内直接看这个仓库的项目主页（不用跳外部浏览器）。
        // 两个平台都有：Gitee 用电脑版 UA（手机 UA 下仓库页会被折叠成一条，文件/下载ZIP 都看不到），
        // GitHub 用普通 UA（它的移动版页面本来就是完整的）。
        if (VER_ZONE && verLabel.getParent() instanceof LinearLayout) {
            LinearLayout vbar = (LinearLayout) verLabel.getParent();
            TextView gv = new TextView(act);
            gv.setText("概览");
            gv.setTextSize(11f);
            gv.setGravity(Gravity.CENTER);
            gv.setTextColor(Ui.textTertiary(act));       // 2.30.214：稿里是纯文字「概览」，不带底
            gv.setBackground(null);
            gv.setPadding(Ui.dp(act, 10), Ui.dp(act, 2), 0, Ui.dp(act, 2));
            LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT);
            glp.leftMargin = Ui.dp(act, 8);
            vbar.addView(gv, glp);
            Anim.press(gv, 0.93f);
            gv.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!(act instanceof androidx.appcompat.app.AppCompatActivity)) return;
                    WebActivity.open((androidx.appcompat.app.AppCompatActivity) act,
                            repo.webUrl(),
                            repo.fullName + (repo.isGitee() ? " · Gitee" : " · GitHub"),
                            repo.isGitee());
                }
            });
        }

        // 版本列表给足高度，展开历史版本时不用在很窄的框里挤
        final ScrollView scroll = d.findViewById(R.id.scroll);
        if (VER_ZONE) {
            int screenH = Ui.usableHeight(act);
            ViewGroup.LayoutParams slp = scroll.getLayoutParams();
            slp.height = Math.round(screenH * 0.42f);   // 2.30.214：底下多了 42dp 操作栏，列表让出 10%
            scroll.setLayoutParams(slp);
        }

        final TextView expandAll = d.findViewById(R.id.expandAll);
        final LinearLayout list = d.findViewById(R.id.list);
        list.removeAllViews();

        final List<RelRow> rows = new ArrayList<>();
        // 「展开全部」的开关提到外面：分帧补行时，后建的行也要按当前状态展开
        final boolean[] openAll = {false};
        final String wantKind0 = picked[0];
        final boolean typed0 = "APK".equals(wantKind0) || "IPA".equals(wantKind0);
        // 副标题版本数跟着关注类型走：关注 APK 时不把只发了 IPA 的版本算进去，数字和列表对得上
        sub.setText(repo.fullName + " · " + (typed0 ? countKind(rels, wantKind0) : rels.size())
                + " 个版本" + (repo.stars > 0 ? " · " + repo.starsText() : ""));
        // 面板收尾：等所有行都建完后打 flow.open.repo.end（用户中途关掉就当场收尾，不会漏一条）
        final java.util.concurrent.atomic.AtomicBoolean ended =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable finish = new Runnable() {
            @Override
            public void run() {
                if (!ended.compareAndSet(false, true)) return;   // 只收尾一次
                try {
                    org.json.JSONObject fd = new org.json.JSONObject();
                    fd.put("repo", repo.fullName == null ? "" : repo.fullName);        // 仓库全名
                    fd.put("rels", rels.size());                                       // 版本（Release）条数
                    fd.put("installed", ins.exists());                                 // 本机是否已装
                    fd.put("buildMs", android.os.SystemClock.uptimeMillis() - bT0);    // 建面板耗时（含分帧补行）
                    fd.put("rows", rows.size());                                       // 实际建了几个版本行
                    if (ph != null) ph.put(fd);                                        // index/network/detect/notes 各段
                    flow.end(com.xunliu.downloader.log.LogEvents.FLOW_OPEN_REPO_END, true, fd, null);
                } catch (Throwable ignored) {
                    flow.end(com.xunliu.downloader.log.LogEvents.FLOW_OPEN_REPO_END, true, null, null);
                }
            }
        };

        // 首屏先同步建 ROWS_PER_FRAME 行（用户马上看到内容），其余**每帧再补 ROWS_PER_FRAME 行**。
        // 以前是一个 for 一口气 inflate 完几十行：item_release 每行 8 个 View，全走一遍 nativeApplyStyle，
        // main.msg 里就是一条 225ms（RepoSheet.build(475) → LayoutInflater.inflate → addView）。
        // 现在同样的活拆到多帧，单条消息降到几十毫秒，面板也能立刻显示出来。
        final int[] cursor = {0};
        // 每帧建几行：正常 3 行；兜底那一枪会把它抬成「全部」，一次性补齐
        final int[] perFrame = {ROWS_PER_FRAME};
        final java.util.concurrent.atomic.AtomicBoolean rescued =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable[] fill = new Runnable[1];
        fill[0] = new Runnable() {
            @Override
            public void run() {
                if (!VER_ZONE) { finish.run(); return; }   // 版本区已移除：一行都不建，直接收尾
                int builtThisFrame = 0;
                while (cursor[0] < rels.size() && builtThisFrame < perFrame[0]) {
            final int i = cursor[0]++;
            final Release rel = rels.get(i);
            // 关注了具体系统：这个版本里没有该系统的安装包，整条版本就不出现
            if (typed0 && !containsKind(rel.assets, wantKind0)) continue;
            final boolean first = rows.isEmpty();
            final View item = inf.inflate(R.layout.item_release, list, false);
            final View head = item.findViewById(R.id.relHead);
            final LinearLayout body = item.findViewById(R.id.relBody);
            final View arrow = item.findViewById(R.id.relArrow);
            // 2.30.210：箭头 20dp 裸图标 -> 26dp 圆钮，跟「链接」钮同高
            arrow.setBackground(circleBtn(act));
            arrow.setPadding(Ui.dp(act, 7), Ui.dp(act, 7), Ui.dp(act, 7), Ui.dp(act, 7));
            final TextView note = item.findViewById(R.id.relNote);
            // 2.30.210：AI 总结从「裸文本铺在版本卡里」改成一张浅灰小卡
            note.setBackground(softPill(act, 13f));
            note.setPadding(Ui.dp(act, 12), Ui.dp(act, 11), Ui.dp(act, 12), Ui.dp(act, 11));
            note.setTextSize(10.5f);
            note.setLineSpacing(Ui.dp(act, 3), 1.2f);
            final TextView tag = item.findViewById(R.id.relTag);
            final TextView badge = item.findViewById(R.id.relBadge);
            TextView meta = item.findViewById(R.id.relMeta);

            tag.setText(TextUtils.isEmpty(rel.tag) ? rel.name : rel.tag);
            // 每个版本右边挂一个「链接」：点开就是分类好的复制菜单
            // 2.30.210：「链接」两个字 -> 26dp 圆钮上的一个链环符号，和右侧箭头等高等宽
            TextView linkChip = new TextView(act);
            linkChip.setText("⧉");
            linkChip.setTextSize(12f);
            linkChip.setTextColor(Ui.textSecondary(act));
            linkChip.setGravity(Gravity.CENTER);
            linkChip.setBackground(circleBtn(act));
            LinearLayout.LayoutParams linkLp = new LinearLayout.LayoutParams(
                    Ui.dp(act, 26), Ui.dp(act, 26));
            linkLp.rightMargin = Ui.dp(act, 6);
            // 2.30.214：两枚圆钮收进 relIcons（复制链接在左、展开箭头在右），跟稿的 ver-icons 一致
            View relIcons = item.findViewById(R.id.relIcons);
            if (relIcons instanceof LinearLayout) {
                ((LinearLayout) relIcons).addView(linkChip, 0, linkLp);
            } else if (head instanceof LinearLayout) {
                ((LinearLayout) head).addView(linkChip, ((LinearLayout) head).getChildCount() - 1, linkLp);
            }
            linkChip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    LinkKit.menu(act, repo, rel);
                }
            });
            // 长按版本标题：把这个版本的发布页链接复制走（发给别人 / 存档用）
            final String relTag = TextUtils.isEmpty(rel.tag) ? rel.name : rel.tag;
            head.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    LinkKit.menu(act, repo, rel);
                    return true;
                }
            });
            String date = rel.date == null ? "" : rel.date;
            if (date.length() >= 10) date = date.substring(0, 10);
            // 大小 0 不等于空文件：Gitee 的源码包是 chunked，服务端不给长度，这里就写「大小未知」
            long topSize = rel.assets.isEmpty() ? 0 : rel.assets.get(0).size;
            meta.setText((date.isEmpty() ? "未标注日期" : date) + " · " + kindSummary(rel)
                    + (rel.assets.isEmpty() ? ""
                    : (topSize > 0 ? " · " + Fmt.size(topSize) : " · 大小未知")));

            if (first) {
                badge.setVisibility(View.VISIBLE);
                // 2.30.210：绿渐变 -> accent 淡胶囊。绿跟紫主题是两个色相，一屏就这一块扎眼
                badge.setBackground(Ui.solid(act, 99f,
                        Ui.isDark(act) ? Ui.withAlpha(Theme.accent(act), 0x2E) : 0xFFFFF0F6));
                badge.setTextColor(Ui.isDark(act) ? 0xFFFFC7DD : 0xFFD63872);
            }

            // 按类型归类：安装包（APK/IPA）→ 附带源码 → 其他文件，分组带小标题
            List<Asset> sorted = new ArrayList<>(rel.assets);
            // 关注 APK 就只留 APK：IPA 资源包整行隐藏（关注 IPA 同理），只有「关注全部」才两个系统都摆
            if (typed0) {
                String otherKind = "APK".equals(wantKind0) ? "IPA" : "APK";
                for (int k = sorted.size() - 1; k >= 0; k--) {
                    if (otherKind.equals(sorted.get(k).kind())) sorted.remove(k);
                }
            }
            // 2.23.6：作者只在 release 里传了 APK、没传源码时，直接挂上 GitHub 为该 tag 自动生成的源码归档。
            // 这段从「第一次排序之后」挪到「排序之前」：以前是排完再 add 再排第二遍，
            // 第二遍只按类型排，会把「关注系统的包优先」和下面的架构优先一起打散。
            if (!hasSource(rel) && !TextUtils.isEmpty(rel.tag)) {
                Asset src = new Asset();
                src.generatedSource = true;
                src.name = repo.name + "-" + rel.tag + "-source.zip";
                src.url = "https://github.com/" + repo.fullName + "/archive/refs/tags/"
                        + rel.tag + ".zip";
                src.tag = rel.tag;
                src.size = 0;
                sorted.add(src);
            }
            // 2.23.6：架构权重**排序前算一次**，Comparator 里只查表。
            // 在 Comparator 里做正则/IO 是 2.16.x「点一下角标卡半秒」的老坑，这里不重犯。
            final java.util.Map<Asset, Integer> abiRank = new java.util.IdentityHashMap<>();
            final java.util.Map<Asset, String> abiText = new java.util.IdentityHashMap<>();
            for (Asset a : sorted) {
                boolean inst = "APK".equals(a.kind()) || "IPA".equals(a.kind());
                abiRank.put(a, inst ? a.abiRank() : 3);
                abiText.put(a, inst ? a.abiNote() : "");
            }
            java.util.Collections.sort(sorted, new java.util.Comparator<Asset>() {
                @Override
                public int compare(Asset x, Asset y) {
                    int px = prefRank(x), py = prefRank(y);
                    if (px != py) return px - py;
                    // 本机架构命中排前面：0 主架构 / 1 兼容 / 2 不符 / 3 与架构无关
                    int ax = rankOf(x), ay = rankOf(y);
                    if (ax != ay) return ax - ay;
                    return x.rank() - y.rank();
                }

                private int rankOf(Asset a) {
                    Integer v = abiRank.get(a);
                    return v == null ? 3 : v;
                }

                /** 关注 IPA 就把 IPA 顶到最前，关注 APK 就 APK 最前。 */
                private int prefRank(Asset a) {
                    String k = a.kind();
                    if ("IPA".equals(picked[0])) {
                        if ("IPA".equals(k)) return 0;
                        if ("APK".equals(k)) return 1;
                    } else if ("APK".equals(picked[0])) {
                        if ("APK".equals(k)) return 0;
                        if ("IPA".equals(k)) return 1;
                    }
                    return 2;
                }
            });

            String lastGroup = null;
            for (final Asset a : sorted) {
                String group = groupOf(a);
                if (!group.equals(lastGroup)) {
                    lastGroup = group;
                    TextView groupTitle = new TextView(act);
                    groupTitle.setText(group);
                    groupTitle.setTextSize(10.5f);
                    groupTitle.setTextColor(Ui.textHint(act));
                    groupTitle.getPaint().setFakeBoldText(true);
                    groupTitle.setLetterSpacing(0.02f);
                    // 2.30.214：照稿 —— 分组标题缩进到文字列，上 11 下 5
                    groupTitle.setPadding(Ui.dp(act, 1), Ui.dp(act, 11), 0, Ui.dp(act, 5));
                    body.addView(groupTitle);
                }
                View row = assetRow(act);
                boolean firstRow = "APK".equals(a.kind()) || "IPA".equals(a.kind());
                row.setBackground(fileRowBg(act, firstRow));
                TextView name = row.findViewById(R.id.assetName);
                TextView am = row.findViewById(R.id.assetMeta);
                TextView go = row.findViewById(R.id.assetGo);
                name.setText(a.name);
                String kind = a.kind();
                // 类型块：安装包写 APK/IPA（粉底粉字），源码写 ZIP（灰），其余写 #
                TextView icoV = (TextView) ((ViewGroup) row).getChildAt(0);
                if (icoV != null) {
                    String tag0 = ("APK".equals(kind) || "IPA".equals(kind)) ? kind
                            : ("源码".equals(kind) ? "ZIP" : "#");
                    icoV.setText(tag0);
                    boolean hot = "APK".equals(kind) || "IPA".equals(kind);
                    icoV.setTextColor(hot
                            ? (Ui.isDark(act) ? 0xFFFFC7DD : 0xFFD63872)
                            : (Ui.isDark(act) ? 0xFFB0A6AC : 0xFF7C6F76));
                    icoV.setBackground(Ui.solid(act, 9f, hot
                            ? (Ui.isDark(act) ? Ui.withAlpha(Theme.accent(act), 0x2E) : 0xFFFFE5EF)
                            : (Ui.isDark(act) ? 0xFF262B33 : 0xFFF0ECEF)));
                }
                String sizeText = a.size > 0 ? Fmt.size(a.size) : "按需生成";
                boolean installable = "APK".equals(kind) || "IPA".equals(kind);
                boolean source = "源码".equals(kind);
                String goText = installable ? "下载" : (source ? "源码" : "获取");
                final String baseMeta = kind + " · " + sizeText + (a.tag.isEmpty() ? "" : " · " + a.tag);
                // 2.23.6：架构标记（只对写了架构的安装包有值），排序前已算好，这里只查表
                final String abiMark = abiText.containsKey(a) ? abiText.get(a) : "";
                final TextView amFinal = am;
                final Asset aFinal = a;
                Runnable fillMeta = new Runnable() {
                    @Override
                    public void run() {
                        String extra = "";
                        if (installable) {
                            try {
                                // 同一个仓库「本机装的是什么版本」跟哪一行资产无关，直接用头部那次结果；
                                // 以前这里每行都调一次 Detect.of（200~400ms/次），日志里 413ms、292ms 两条就是它
                                Detect.Result cur = insBox[0];
                                if (cur.exists()) {
                                    int c2 = cur.compareTo(aFinal.tag);
                                    extra = " · 本机 " + Ver.show(cur.ver, "?")
                                            + (c2 > 0 ? " → 可更新" : (c2 == 0 ? " · 已最新" : " · 本机更高"));
                                } else if (Detect.cached()) {
                                    extra = " · 本机未装";
                                }
                            } catch (Throwable ignored) {
                            }
                        }
                        amFinal.setText(baseMeta + abiMark + extra);
                    }
                };
                fillMeta.run();
                if (installable) refreshers.add(fillMeta);
                boolean upgrading = false;
                if ("APK".equals(kind) && ins.exists() && ins.sure) {
                    int cmp = ins.compareTo(rel.tag);
                    if (cmp == 0) {
                        goText = "已装";
                    } else if (cmp > 0) {
                        goText = "更新";
                        upgrading = true;
                    } else if (cmp < 0) {
                        goText = "重装";
                    }
                }
                // 2.30.210：橙 / 蓝 / 描边 三色收成一色三档 —— 实心 accent（能装）/ 13% 底（源码）/ 浅灰（其他）
                // 2.30.214：照稿三档 —— 能装 = 实心渐变白字；源码 = 白底粉字粉边；其他 = 灰底灰字
                if (upgrading || installable) {
                    go.setTextColor(0xFFFFFFFF);
                    go.setBackground(Ui.gradient(act, 99f, Theme.accent(act), Theme.accentDeep(act)));
                } else if (source) {
                    go.setTextColor(Ui.isDark(act) ? 0xFFFFC7DD : 0xFFD63872);
                    go.setBackground(softBtn(act));
                } else {
                    go.setTextColor(Ui.textSecondary(act));
                    go.setBackground(Ui.solid(act, 99f, Ui.isDark(act) ? 0xFF262B33 : 0xFFF1EDF0));
                }
                go.setText(a.webOnly ? "去网页" : goText);
                if (upgrading) go.getPaint().setFakeBoldText(true);
                Anim.press(go, 0.92f);
                Anim.press(row, 0.985f);
                go.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        // ui.click（INFO）：点了某个资产的「下载 / 更新」按钮
                        com.xunliu.downloader.log.Track.click("RepoSheet", "下载 " + a.name);
                        if (a.webOnly) {
                            // Gitee 源码归档：匿名直链只会回登录页，改成站内浏览打开对应页面
                            if (act instanceof androidx.appcompat.app.AppCompatActivity) {
                                WebActivity.open((androidx.appcompat.app.AppCompatActivity) act,
                                        a.webUrl, "Gitee 源码");
                            }
                            return;
                        }
                        // 先问清楚走哪条路：软件内加速 / 系统浏览器 / 复制直链
                        DownloadChoice.ask(act, a.name, a.url, a.size, new DownloadChoice.Pick() {
                            @Override
                            public void inApp() {
                                // 2.30.421：从「软件内下载」点进来就这一段——取引擎、建任务、提示、跳页，
                                // 每一步都包住，出错记 dl.inapp.guard 并提示，绝不从点击回调里抛出去。
                                try {
                                    if (d.isShowing()) d.dismiss();
                                } catch (Throwable ignored) {
                                }
                                Task t = null;
                                try {
                                    // 仓库标识带上平台：Gitee 与 GitHub 的同名仓库不能算同一份下载，
                                    // GitHub 那条仍旧传 owner/repo（Detect 的本机已装回填依赖这个格式）
                                    t = DownloadEngine.get(act).addTask(a.url,
                                            repo.isGitee() ? ("gitee.com/" + repo.fullName) : repo.fullName,
                                            a.sha256);   // 2.30.163：把发布摘要一起带进任务，下完校验
                                } catch (Throwable e) {
                                    try {
                                        com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH, "dl.inapp.guard",
                                                "软件内下载：建任务抛异常（已兜住）", e);
                                    } catch (Throwable ignored) {
                                    }
                                }
                                if (t == null) {
                                    try {
                                        toast(act, "加入下载失败，稍后再点一次");
                                    } catch (Throwable ignored) {
                                    }
                                    return;
                                }
                                try {
                                    toast(act, "已加入下载：" + a.name);
                                } catch (Throwable ignored) {
                                }
                                if (start != null) {
                                    try {
                                        start.onStart(a, t);
                                    } catch (Throwable e) {
                                        try {
                                            com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH, "dl.inapp.start",
                                                    "软件内下载：跳下载页抛异常（已兜住）", e);
                                        } catch (Throwable ignored) {
                                        }
                                    }
                                }
                            }
                        });
                    }
                });
                body.addView(row);
            }
            // 连 tag 都没有的极少数情况才提示
            if (!hasSource(rel)) {
                // 2.30.214：照稿的 .hint-bar —— 浅底 9dp 圆角 + 「ⓘ」前缀
                TextView none = new TextView(act);
                none.setText("ⓘ  本版没有 tag，拿不到对应的源码归档");
                none.setTextSize(10.5f);
                none.setTextColor(Ui.textHint(act));
                none.setBackground(Ui.solid(act, 9f,
                        Ui.isDark(act) ? 0xFF20242C : 0xFFF8F4F6));
                LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                nlp.topMargin = Ui.dp(act, 8);
                none.setLayoutParams(nlp);
                none.setPadding(Ui.dp(act, 9), Ui.dp(act, 6), Ui.dp(act, 9), Ui.dp(act, 6));
                body.addView(none);
            }

            long tNotes = android.os.SystemClock.uptimeMillis();
            String brief = Notes.summarize(rel.body, 160);
            final java.util.List<String> ai = Notes.summaryLines(rel.body, 20);
            ph.notesMs += android.os.SystemClock.uptimeMillis() - tNotes;   // 摘要累计（毫秒）
            if (!ai.isEmpty()) {
                note.setText(aiSpanned(act, ai, false));
                brief = aiText(ai, false);
                // 英文更新说明自动翻中文：先上原文，译文回来再替换
                Tr.lines(act, ai, new Tr.Cb() {
                    @Override
                    public void onLines(java.util.List<String> lines, boolean translated) {
                        if (!translated) return;
                        note.setText(aiSpanned(act, lines, true));
                        // 2.30.172：机翻只译中一部分时，整块丢给内置 AI 再翻一次（一次请求，别逐条）。
                        // 这是「AI 总结 20 条全英文、标题却写已自动翻译」那次的正解：
                        // 标签已经把谎去掉了，剩下的补一刀让它真变中文。
                        int cn = 0;
                        for (String l : lines) if (l != null && Tr.isChinese(l)) cn++;
                        if (cn * 2 >= lines.size()) return;
                        final String all = android.text.TextUtils.join("\n", ai);
                        Tr.translateAsync(act, all, new Tr.One() {
                            @Override
                            public void onText(String zh, String engine) {
                                if (zh == null || zh.trim().isEmpty()) return;
                                java.util.List<String> nl = new java.util.ArrayList<>();
                                for (String row : zh.split("\n")) {
                                    String v = row.trim();
                                    while (v.startsWith("·") || v.startsWith("-") || v.startsWith("*")) {
                                        v = v.substring(1).trim();
                                    }
                                    if (!v.isEmpty()) nl.add(v);
                                }
                                if (!nl.isEmpty()) note.setText(aiSpanned(act, nl, true));
                            }
                        });
                    }
                });
            } else if (!TextUtils.isEmpty(brief)) {
                note.setText(brief);
                final String rawBrief = brief;
                java.util.List<String> one = new java.util.ArrayList<>();
                one.add(rawBrief);
                Tr.lines(act, one, new Tr.Cb() {
                    @Override
                    public void onLines(java.util.List<String> lines, boolean translated) {
                        if (translated && !lines.isEmpty()) note.setText(lines.get(0));
                    }
                });
            }

            final RelRow row = new RelRow();
            row.item = item;
            row.head = head;
            row.body = body;
            row.note = note;
            row.arrow = arrow;
            row.brief = brief;
            row.open = first || openAll[0];   // 已经点了「展开全部」的话，后补的行也直接展开
            applyRow(act, row);

            head.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    TransitionManager.beginDelayedTransition(list);
                    row.open = !row.open;
                    applyRow(act, row);
                    if (row.open) {
                        final int top = Math.max(0, row.item.getTop() - Ui.dp(act, 6));
                        scroll.post(new Runnable() {
                            @Override
                            public void run() {
                                scroll.smoothScrollTo(0, top);
                            }
                        });
                    }
                }
            });

            list.addView(item);
            rows.add(row);
                    builtThisFrame++;
                }
                if (cursor[0] < rels.size()) {
                    // 还有行没建：下一帧再补一批。
                    // 以前用 list.postDelayed：此时面板还没 d.show()，list 没挂到窗口上，
                    // post 会压在 View 的 runqueue 里，个别机型 / 复用面板时这批就再也不跑 ——
                    // 表现就是一个仓库明明有 10 个版本，面板里只出现 3 个（正好等于 ROWS_PER_FRAME）。
                    // 现在改走主线程 Handler，一定会执行；并挂一枪 1.2 秒兜底，把剩下的全部建出来。
                    MAIN.postDelayed(fill[0], 8);
                    if (rescued.compareAndSet(false, true)) {
                        MAIN.postDelayed(new Runnable() {
                            @Override
                            public void run() {
                                if (cursor[0] < rels.size()) {
                                    perFrame[0] = Integer.MAX_VALUE;   // 一次建完，别再留尾巴
                                    fill[0].run();
                                }
                            }
                        }, 1200);
                    }
                    return;
                }
                // 全部建完：一个版本都没有（且限定系统）时给提示
                if (rows.isEmpty() && typed0) {
                    TextView none = new TextView(act);
                    none.setText("该作者还没有发布 " + wantKind0 + " 版本\n换成「关注全部」可以看到其他系统的包");
                    none.setTextSize(12f);
                    none.setTextColor(Ui.textTertiary(act));
                    none.setGravity(Gravity.CENTER);
                    none.setPadding(0, Ui.dp(act, 28), 0, Ui.dp(act, 28));
                    list.addView(none);
                    expandAll.setVisibility(View.GONE);
                }
                finish.run();   // 行都建完了：这时 buildMs / rows 才是真数
            }
        };
        fill[0].run();   // 第一批：同步建，保证面板一出来就有内容

        expandAll.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openAll[0] = !openAll[0];
                TransitionManager.beginDelayedTransition(list);
                for (RelRow r : rows) {
                    r.open = openAll[0];
                    applyRow(act, r);
                }
                ((TextView) v).setText(openAll[0] ? "全部收起" : "全部展开");
            }
        });

        View.OnClickListener close = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        };
        // 2.30.214：底部那枚巨大「关闭」撤掉，换成稿里的双钮操作栏（主：下载最新 / 次：仓库主页）。
        d.findViewById(R.id.close).setOnClickListener(close);

        final TextView primV = d.findViewById(R.id.sheetPrimary);
        final TextView secV = d.findViewById(R.id.sheetSecondary);
        // 主钮绑「最新一个能装的包」：APK 优先，没有 APK 再退 IPA
        Asset pickA = null;
        Release pickR = null;
        for (String wantK : new String[]{"APK", "IPA"}) {
            for (Release r : rels) {
                for (Asset a : r.assets) {
                    if (wantK.equals(a.kind()) && !a.webOnly) {
                        pickA = a;
                        pickR = r;
                        break;
                    }
                }
                if (pickA != null) break;
            }
            if (pickA != null) break;
        }
        final Asset mainAsset = pickA;
        final Release mainRel = pickR;
        if (primV != null) {
            primV.setBackground(Ui.gradient(act, 14f, Theme.accent(act), Theme.accentDeep(act)));
            Anim.press(primV, 0.96f);
            if (mainAsset == null) {
                primV.setText("去网页看附件");
                primV.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        if (!(act instanceof androidx.appcompat.app.AppCompatActivity)) return;
                        WebActivity.open((androidx.appcompat.app.AppCompatActivity) act,
                                repo.webUrl(),
                                repo.fullName + (repo.isGitee() ? " · Gitee" : " · GitHub"),
                                repo.isGitee());
                    }
                });
            } else {
                boolean canUpd = ins.exists() && ins.sure && mainRel != null
                        && ins.compareTo(mainRel.tag) > 0;
                primV.setText((canUpd ? "↓ 更新到最新 " : "↓ 下载最新 ") + mainAsset.kind());
                Anim.press(primV, 0.96f);
                primV.setOnClickListener(new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        com.xunliu.downloader.log.Track.click("RepoSheet", "底栏下载 " + mainAsset.name);
                        DownloadChoice.ask(act, mainAsset.name, mainAsset.url, mainAsset.size,
                                new DownloadChoice.Pick() {
                                    @Override
                                    public void inApp() {
                                        // 2.30.421：底栏「下载最新」同一个入口，同样整段兜底
                                        try {
                                            if (d.isShowing()) d.dismiss();
                                        } catch (Throwable ignored) {
                                        }
                                        Task t = null;
                                        try {
                                            t = DownloadEngine.get(act).addTask(mainAsset.url,
                                                    repo.isGitee()
                                                            ? ("gitee.com/" + repo.fullName) : repo.fullName,
                                                    mainAsset.sha256);
                                        } catch (Throwable e) {
                                            try {
                                                com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH, "dl.inapp.guard",
                                                        "软件内下载：建任务抛异常（已兜住）", e);
                                            } catch (Throwable ignored) {
                                            }
                                        }
                                        if (t == null) {
                                            try {
                                                toast(act, "加入下载失败，稍后再点一次");
                                            } catch (Throwable ignored) {
                                            }
                                            return;
                                        }
                                        try {
                                            toast(act, "已加入下载：" + mainAsset.name);
                                        } catch (Throwable ignored) {
                                        }
                                        if (start != null) {
                                            try {
                                                start.onStart(mainAsset, t);
                                            } catch (Throwable e) {
                                                try {
                                                    com.xunliu.downloader.log.Logx.e(com.xunliu.downloader.log.Logx.CRASH, "dl.inapp.start",
                                                            "软件内下载：跳下载页抛异常（已兜住）", e);
                                                } catch (Throwable ignored) {
                                                }
                                            }
                                        }
                                    }
                                });
                    }
                });
            }
        }
        if (secV != null) {
            secV.setText(repo.isGitee() ? "Gitee 仓库" : "GitHub 仓库");
            android.graphics.drawable.GradientDrawable sg =
                    new android.graphics.drawable.GradientDrawable();
            sg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            sg.setCornerRadius(Ui.dp(act, 14f));
            sg.setColor(Ui.isDark(act) ? 0xFF20242C : 0xFFF7F2F5);
            sg.setStroke(Ui.dp(act, 1f), Ui.isDark(act) ? 0x26FFFFFF : 0xFFEADFE5);
            secV.setBackground(sg);
            Anim.press(secV, 0.96f);
            secV.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (!(act instanceof androidx.appcompat.app.AppCompatActivity)) return;
                    WebActivity.open((androidx.appcompat.app.AppCompatActivity) act,
                            repo.webUrl(),
                            repo.fullName + (repo.isGitee() ? " · Gitee" : " · GitHub"),
                            repo.isGitee());
                }
            });
        }

        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface dialog) {
                // 用户关得比建行快：当场收尾，保证 flow.open.repo.end 不会缺
                try {
                    finish.run();
                } catch (Throwable ignored) {
                }
                if (LIVE == dialog) {
                    LIVE = null;
                    LIVE_REPO = "";
                    LIVE_SINK = null;
                }
                // 关掉之后就把下一份烘上：下次点开时不用再在主线程等 inflate
                try {
                    warmPre(act);
                } catch (Throwable ignored) {
                }
            }
        });
        LIVE = d;
        LIVE_REPO = repo.fullName == null ? "" : repo.fullName;
        LIVE_AT = android.os.SystemClock.uptimeMillis();
        LIVE_SINK = new InsSink() {
            @Override
            public void push(Detect.Result r) {
                insBox[0] = r;
                for (Runnable rf : refreshers) {
                    try {
                        rf.run();
                    } catch (Throwable ignored) {
                    }
                }
            }
        };
        Ui.showSafe(d);
        com.xunliu.downloader.log.ClickChain.stage("data");   // 首屏数据已绑完、面板已显示
        com.xunliu.downloader.log.PerfWatch.stop("repo.build", bT0);
        // flow.open.repo.end 不在这里打：首屏只建了 3 行，剩下的每帧补 3 行，
        // 现在打的话 buildMs/rows 只是三分之一。统一由上面那个 finish 在所有行建完后打（见分帧那段）。
    }

    /**
     * 资产行：不再 inflate item_asset。
     *
     * 每个 XML 里的 AppCompatTextView 都要走一次 nativeApplyStyle + obtainStyledAttributes，
     * 一个面板几十行就是上千次 —— 1.96 日志里 build() 的 1578ms / 1824ms 全耗在这。
     * 这里直接建 3 个 View（外层一行 + 名称 + 元信息 + 按钮），id 仍用 R.id.assetName /
     * assetMeta / assetGo，所以下面那一大段 findViewById 的代码一个字都不用改。
     */
    private static View assetRow(Activity act) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        // 2.30.214：照稿的 .file-row —— 30dp 圆角 9 的类型块 + 两行文字 + 右侧按钮，内距 9/8
        row.setPadding(Ui.dp(act, 9), Ui.dp(act, 8), Ui.dp(act, 9), Ui.dp(act, 8));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.bottomMargin = Ui.dp(act, 6);
        row.setLayoutParams(rlp);

        // 类型块（APK / ZIP / #）：调用处按 kind 填字，第 0 个子就是它
        TextView ico = new TextView(act);
        ico.setText("");
        ico.setTextSize(9.5f);
        ico.setGravity(Gravity.CENTER);
        ico.setIncludeFontPadding(false);
        ico.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(
                Ui.dp(act, 30), Ui.dp(act, 30));
        ilp.rightMargin = Ui.dp(act, 9);
        row.addView(ico, ilp);

        LinearLayout left = new LinearLayout(act);
        left.setOrientation(LinearLayout.VERTICAL);
        row.addView(left, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        TextView name = new TextView(act);
        name.setId(R.id.assetName);
        name.setTextSize(12f);
        name.setTextColor(Ui.textPrimary(act));
        name.setMaxLines(1);
        name.setEllipsize(TextUtils.TruncateAt.END);
        name.setIncludeFontPadding(false);
        name.getPaint().setFakeBoldText(true);
        left.addView(name, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        TextView meta = new TextView(act);
        meta.setId(R.id.assetMeta);
        meta.setTextSize(10f);
        meta.setTextColor(Ui.textHint(act));
        meta.setMaxLines(1);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        meta.setIncludeFontPadding(false);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        mlp.topMargin = Ui.dp(act, 2);
        left.addView(meta, mlp);

        TextView go = new TextView(act);
        go.setId(R.id.assetGo);
        go.setTextSize(11f);
        go.setTextColor(Ui.textPrimary(act));
        go.setGravity(Gravity.CENTER);
        go.setIncludeFontPadding(false);
        go.getPaint().setFakeBoldText(true);
        go.setPadding(Ui.dp(act, 11), 0, Ui.dp(act, 11), 0);
        LinearLayout.LayoutParams glp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(act, 27));
        glp.leftMargin = Ui.dp(act, 9);
        row.addView(go, glp);
        return row;
    }

    /** 含某种安装包的版本个数。 */
    private static int countKind(List<Release> rels, String kind) {
        int n = 0;
        for (Release r : rels) if (containsKind(r.assets, kind)) n++;
        return n;
    }

    private static boolean containsKind(List<Asset> assets, String kind) {
        for (Asset a : assets) {
            if (kind.equals(a.kind())) return true;
        }
        return false;
    }

    static boolean hasKind(List<Release> rels, String kind) {
        for (Release r : rels) {
            for (Asset a : r.assets) {
                if (kind.equals(a.kind())) return true;
            }
        }
        return false;
    }

    /** 这个仓库的版本里主要是安装包还是 IPA，关注时记下来，关注页就能按类型筛。 */
    static String kindOfRepo(List<Release> rels) {
        boolean apk = false, ipa = false;
        for (Release r : rels) {
            for (Asset a : r.assets) {
                String k = a.kind();
                if ("APK".equals(k)) apk = true;
                else if ("IPA".equals(k)) ipa = true;
            }
        }
        if (apk) return "APK";
        if (ipa) return "IPA";
        return "其他";
    }

    /**
     * 2.30.210：无描边的浅灰块。
     *
     * <p>原来是 Ui.subtle() —— 它在液态风格下默认带一根 1dp 强调色描边（Ui.java:667）。
     * 面板里作者卡 + 每张资产行都挂这根线，加上面板自己那根，一屏就是七八个同款框。
     * 这里只留底色，层级交给「白 / 浅灰」的深浅。
     */
    private static android.graphics.drawable.Drawable flatBlock(Activity act, float radiusDp) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(act, radiusDp));
        g.setColor(Ui.isDark(act) ? 0xFF20242C : 0xFFF7F8FA);
        return g;
    }

    /** 2.30.214：稿里那一圈「浅底 + 1px 粉边」的卡（订阅行 / 作者卡 / AI 总结）。 */
    private static android.graphics.drawable.Drawable softPill(Activity act, float radiusDp) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(act, radiusDp));
        g.setColor(Ui.isDark(act) ? 0xFF1D2229 : 0xFFFAF6F8);
        g.setStroke(Ui.dp(act, 1f),
                Ui.isDark(act) ? 0x26FFFFFF : 0xFFF0E4EA);
        return g;
    }

    /** 分段控件的轨道底（稿里的 .seg 外壳）。 */
    private static android.graphics.drawable.Drawable trackBg(Activity act) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(act, 99f));
        g.setColor(Ui.isDark(act) ? 0xFF262B33 : 0xFFEFE5EA);
        return g;
    }

    /** 版本卡右上那两枚 26dp 圆钮（复制链接 / 展开收起）。 */
    private static android.graphics.drawable.Drawable circleBtn(Activity act) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(Ui.isDark(act) ? 0xFF262B33 : 0xFFF5F1F3);
        return g;
    }

    /** 文件行：能装的那种用淡粉底 + 粉边，其余用浅底 + 浅边（稿里的 .file-row / .file-row.primary）。 */
    private static android.graphics.drawable.Drawable fileRowBg(Activity act, boolean primary) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(act, 12f));
        if (primary) {
            g.setColor(Ui.isDark(act) ? Ui.withAlpha(Theme.accent(act), 0x1F) : 0xFFFFF6FA);
            g.setStroke(Ui.dp(act, 1f),
                    Ui.isDark(act) ? Ui.withAlpha(Theme.accent(act), 0x4D) : 0xFFF4D6E3);
        } else {
            g.setColor(Ui.isDark(act) ? 0xFF1D2229 : 0xFFFAF7F9);
            g.setStroke(Ui.dp(act, 1f), Ui.isDark(act) ? 0x1FFFFFFF : 0xFFF1E7EC);
        }
        return g;
    }

    /** 「源码」那种白底粉字粉边的小钮。 */
    private static android.graphics.drawable.Drawable softBtn(Activity act) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(act, 99f));
        g.setColor(Ui.isDark(act) ? 0xFF1D2229 : 0xFFFFFFFF);
        g.setStroke(Ui.dp(act, 1f),
                Ui.isDark(act) ? Ui.withAlpha(Theme.accent(act), 0x66) : 0xFFF3C3D6);
        return g;
    }

    /** 指标胶囊（★ / ↓ / 分类 / 本机）：99 圆角、10.5sp、600 字。 */
    private static void metric(Activity act, TextView v) {
        v.setTextSize(10.5f);
        v.setTextColor(Ui.isDark(act) ? 0xFFB9AEB4 : 0xFF665A61);
        v.setIncludeFontPadding(false);
        v.setBackground(Ui.solid(act, 99f, Ui.isDark(act) ? 0xFF262B33 : 0xFFF6F2F4));
        v.setPadding(Ui.dp(act, 8), Ui.dp(act, 3), Ui.dp(act, 8), Ui.dp(act, 3));
        v.getPaint().setFakeBoldText(true);
    }

    /** 蓝色指标胶囊（「🌐 中文说明」那枚）。 */
    private static void metricBlue(Activity act, TextView v) {
        v.setTextSize(10.5f);
        v.setTextColor(Ui.isDark(act) ? 0xFF7FB2E8 : 0xFF3479C7);
        v.setIncludeFontPadding(false);
        v.setBackground(Ui.solid(act, 99f, Ui.isDark(act) ? 0xFF1B2534 : 0xFFEEF5FD));
        v.setPadding(Ui.dp(act, 8), Ui.dp(act, 3), Ui.dp(act, 8), Ui.dp(act, 3));
        v.getPaint().setFakeBoldText(true);
    }

    /**
     * 2.30.210：AI 总结的「标题行 + 正文」两段式。
     *
     * <p>原来标题和 20 条正文拼在一个 StringBuilder 里塞进同一个 TextView，
     * 字号行距完全一样，看着就是一整坨。这里给标题加粗、「已翻译 · N 条」缩到 0.82 倍染成 accent，
     * 正文单独一档次级色。
     */
    private static CharSequence aiSpanned(Activity act, java.util.List<String> lines, boolean translated) {
        boolean zh = false;
        if (translated && lines != null && !lines.isEmpty()) {
            int cn = 0;
            for (String l : lines) {
                if (l != null && Tr.isChinese(l)) cn++;
            }
            zh = cn * 2 >= lines.size();
        }
        android.text.SpannableStringBuilder b = new android.text.SpannableStringBuilder();
        b.append("AI 总结");
        int h1 = b.length();
        b.append("  ").append(zh ? "已翻译" : "原文")
                .append(" · ").append(String.valueOf(lines == null ? 0 : lines.size()))
                .append(" 条\n");
        int h2 = b.length();
        if (lines != null) {
            for (String l : lines) {
                if (TextUtils.isEmpty(l)) continue;
                if (b.length() > h2) b.append('\n');
                b.append("· ").append(l);
            }
        }
        b.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                0, h1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new android.text.style.ForegroundColorSpan(Theme.accent(act)),
                h1, h2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new android.text.style.RelativeSizeSpan(0.82f),
                h1, h2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        b.setSpan(new android.text.style.ForegroundColorSpan(Ui.textSecondary(act)),
                h2, b.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return b;
    }

    /** 关注按钮的样子：关注是描边胶囊，已关注是实心淡蓝。 */
    private static void paintFollow(Activity act, TextView v, boolean followed, boolean pill) {
        if (followed) {
            v.setText("已关注");
            v.setTextColor(0xFFFFFFFF);
            // 2.30.210：蓝渐变 -> accent 实心 + 9dp 小圆角，跟行内按钮同一套尺码
            v.setBackground(Ui.gradient(act, 9f, Theme.accent(act), Theme.accentDeep(act)));
            v.getPaint().setFakeBoldText(true);
        } else {
            v.setText("关注");
            v.setTextColor(Theme.accent(act));
            v.setBackground(Ui.solid(act, 9f, Ui.withAlpha(Theme.accent(act), 0x1C)));
            v.getPaint().setFakeBoldText(false);
        }
    }

    /** 一个版本行：标题、文件区、摘要、箭头和展开状态。 */
    /** 分组标题：安装包 / 附带源码 / 其他文件。 */
    static String groupOf(Asset a) {
        String k = a.kind();
        if ("APK".equals(k) || "IPA".equals(k)) return "安装包";
        if ("源码".equals(k)) return "附带源码";
        return "其他文件";
    }

    static boolean hasSource(Release rel) {
        for (Asset a : rel.assets) {
            if ("源码".equals(a.kind())) return true;
        }
        return false;
    }

    /** 一个版本里都有些什么：APK 2 · 源码 1 · 校验 1，方便一眼看清下的是安装包还是源码。 */
    static String kindSummary(Release rel) {
        java.util.LinkedHashMap<String, Integer> m = new java.util.LinkedHashMap<>();
        for (Asset a : rel.assets) {
            String k = a.kind();
            Integer c = m.get(k);
            m.put(k, c == null ? 1 : c + 1);
        }
        if (m.isEmpty()) return "无附件";
        StringBuilder sb = new StringBuilder();
        for (java.util.Map.Entry<String, Integer> e : m.entrySet()) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(e.getKey()).append(" ").append(e.getValue());
        }
        return sb.toString();
    }

    private static final class RelRow {
        View item;
        View head;
        LinearLayout body;
        TextView note;
        View arrow;
        String brief = "";
        boolean open;
    }

    private static void applyRow(Activity act, RelRow r) {
        r.body.setVisibility(r.open ? View.VISIBLE : View.GONE);
        r.note.setVisibility(r.open && !TextUtils.isEmpty(r.brief) ? View.VISIBLE : View.GONE);
        r.arrow.animate().rotation(r.open ? 180f : 0f).setDuration(160).start();
        // 2.30.116：展开的版本原本整块挂一个 R_BTN（999 圆角）浅底，把标题 + 一长串资产
        // 包成一只巨大胶囊，屏幕上看就是那一圈跨半个面板的弧。这里不再挂整块底：
        // 标题直接平铺，资产各自一张小卡（16dp），弧线消失。
        // 2.30.210：版本卡从「无底平铺」改成一张白卡（14dp + 1px 6% 黑边）。
        // 2.30.116 去掉的是 999 圆角的巨大胶囊，不是「卡片」这件事本身 ——
        // 版本区没有底，里面的浅灰资产行就浮在白面板上，看不出是一组。
        // 2.30.214：照稿的 .ver-card —— 16dp 圆角、纯白、1px 淡粉边、内距全交给 XML
        android.graphics.drawable.GradientDrawable relCard =
                new android.graphics.drawable.GradientDrawable();
        relCard.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        relCard.setCornerRadius(Ui.dp(act, 16));
        relCard.setColor(Ui.isDark(act) ? 0xFF171A20 : 0xFFFFFFFF);
        relCard.setStroke(Math.max(1, Ui.dp(act, 1)),
                Ui.isDark(act) ? Ui.withAlpha(Theme.accent(act), 0x3D) : 0xFFEFE3E9);
        r.item.setBackground(relCard);
        r.item.setPadding(0, 0, 0, 0);
    }

    private static void bindCircle(final Activity act, String url, final ImageView iv,
                                   final TextView letter) {
        if (TextUtils.isEmpty(url)) return;
        Bitmap cached = ImageLoader.cached(url);
        if (cached != null) {
            iv.setImageDrawable(circle(act, cached));
            iv.setVisibility(View.VISIBLE);
            if (letter != null) letter.setVisibility(View.GONE);
            return;
        }
        iv.setTag(url);
        ImageLoader.load(url, new ImageLoader.Callback() {
            @Override
            public void onLoaded(Bitmap bmp) {
                if (bmp == null || iv.getTag() == null || !iv.getTag().equals(url)) return;
                iv.setImageDrawable(circle(act, bmp));
                iv.setVisibility(View.VISIBLE);
                if (letter != null) letter.setVisibility(View.GONE);
            }
        });
    }

    static RoundedBitmapDrawable circle(Activity act, Bitmap bmp) {
        RoundedBitmapDrawable d = RoundedBitmapDrawableFactory.create(act.getResources(), bmp);
        d.setCircular(true);
        d.setAntiAlias(true);
        return d;
    }

    /**
     * 版本更新文案：英文时自动转中文，标题上标出「已翻译」。
     *
     * <p>2.30.172：标题这句不能只信调用方传的 {@code translated}。原来只要 Tr.lines 回来
     * {@code translated=true} 就写「已自动翻译」，而 Tr 那边是「翻到一条算成功」——
     * 结果是 20 条里翻中 1 条、其余 19 条仍是英文，标题照样写「已自动翻译」
     * （ShizuCoreFetch 那次整块英文配这个标题）。现在按内容核对：过半行确实是中文才敢标。
     */
    private static String aiText(java.util.List<String> lines, boolean translated) {
        boolean zh = false;
        if (translated && lines != null && !lines.isEmpty()) {
            int cn = 0;
            for (String line : lines) {
                if (line != null && Tr.isChinese(line)) cn++;
            }
            zh = cn * 2 >= lines.size();
        }
        StringBuilder sb = new StringBuilder("AI 总结 · 本版更新（" + lines.size() + " 条"
                + (zh ? " · 已自动翻译" : "") + "）");
        for (String line : lines) sb.append("\n· ").append(line);
        return sb.toString();
    }

    private static void toast(Activity act, String s) {
        Tip.show(act, s);
    }

    /**
     * 取版本列表期间的占位卡：一张小玻璃卡，写明仓库名和「正在取版本列表…」。
     *
     * 为什么要它：打开的耗时全在网络（日志 flow.open.repo.end 里 networkMs 1088–4202ms），
     * 这期间界面只有一个首页 toast，用户会觉得「点了没反应」。卡片一出，至少点击是有回执的。
     */
    /**
     * 2.30.144：这个仓库没有可下载的安装包时的说明卡。
     * 原来只有一个 toast（「xxx 没有可下载的文件」），用户点完按钮像是没反应；
     * 现在明确说清楚为什么没有、并给「去作者主页」这条路。
     */
    private static void noResCard(final Activity act, final Repo repo) {
        final Dialog d = new SheetDialog(act);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        wrap.setBackground(Ui.sheetBg(act, SheetKit.R));
        int p = Ui.dp(act, 18);
        wrap.setPadding(p, Ui.dp(act, 18), p, Ui.dp(act, 14));

        TextView t = new TextView(act);
        t.setText(repo.name + " 没有可下载的安装包");
        t.setTextSize(15f);
        t.setTextColor(Ui.textPrimary(act));
        t.getPaint().setFakeBoldText(true);
        wrap.addView(t);

        TextView sub = new TextView(act);
        sub.setText("这个仓库只放了源码/文档，作者没发过 Release，所以没有 APK 能下。\n可以进 TA 的主页看别的仓库。");
        sub.setTextSize(12f);
        sub.setLineSpacing(Ui.dp(act, 4), 1f);
        sub.setTextColor(Ui.textSecondary(act));
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.topMargin = Ui.dp(act, 8);
        wrap.addView(sub, slp);

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.topMargin = Ui.dp(act, 16);
        wrap.addView(row, rlp);

        TextView close = new TextView(act);
        close.setText("关闭");
        close.setTextSize(13.5f);
        close.setGravity(android.view.Gravity.CENTER);
        close.setTextColor(Ui.textSecondary(act));
        close.getPaint().setFakeBoldText(true);
        android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
        cbg.setCornerRadius(Ui.dp(act, 999));
        cbg.setColor(0xCCFFFFFF);
        cbg.setStroke(Math.max(1, Ui.dp(act, 1)), Ui.rimLine(act));
        close.setBackground(cbg);
        LinearLayout.LayoutParams lp1 = new LinearLayout.LayoutParams(0, Ui.dp(act, 44), 1f);
        lp1.rightMargin = Ui.dp(act, 10);
        row.addView(close, lp1);

        TextView go = new TextView(act);
        go.setText("去作者主页");
        go.setTextSize(13f);
        go.setGravity(android.view.Gravity.CENTER);
        go.setTextColor(0xFFFFFFFF);
        go.getPaint().setFakeBoldText(true);
        go.setBackground(Ui.gradient(act, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        row.addView(go, new LinearLayout.LayoutParams(0, Ui.dp(act, 44), 1f));

        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        go.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                if (act instanceof AuthorActivity) {   // 已经在主页：不叠第二层
                    String who = repo.owner == null || repo.owner.isEmpty() ? "作者" : repo.owner;
                    Tip.show(act, "你已经在 " + who + " 的主页了");
                    return;
                }
                try {
                    Intent i = new Intent(act, AuthorActivity.class);
                    i.putExtra(AuthorActivity.EXTRA_LOGIN, repo.owner);
                    i.putExtra(AuthorActivity.EXTRA_REPO, repo.fullName);
                    i.putExtra(AuthorActivity.EXTRA_SOURCE, repo.source);
                    act.startActivity(i);
                } catch (Throwable ignored) {
                }
            }
        });
        d.setContentView(wrap);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.42f;
            lp.gravity = android.view.Gravity.CENTER;
            int screen = act.getResources().getDisplayMetrics().widthPixels;
            lp.width = Math.min(screen - Ui.dp(act, 40), Math.max(Ui.dp(act, 260), Ui.dp(act, 320)));
            lp.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        try {
            Ui.showSafe(d);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 取版本列表期间的等待卡（2.30.434 照「更新进度弹窗」稿重做）：
     * 330dp 白卡 26dp 圆角（顶白→底 #F8FBFF 渐变），52dp 图标框里 30dp 镂空环；
     * 仓库名 17sp 粗体 + 浅蓝「检查中」圆徽章；副行「正在获取版本列表」带动画省略号；
     * 7dp 进度槽（#E9EFF8）+ 38% 亮块蓝渐变流光 + 右下百分比；
     * 底部两枚 42dp 圆角按钮：后台等待（浅蓝渐变 1.15）/ 取消（浅灰 0.85），点哪个都收卡。
     * 窗口 self-managed：locked=true，居中，压暗 0.46（深色 0.60），API31+ 加背景模糊。
     */
    /** 2.30.436：全局只留一张加载卡，连点两下不会叠两张（后一张把前一张顶掉）。 */
    private static Dialog LAST_LOAD;

    private static Dialog loadingCard(final Activity act, final Repo repo) {
        if (LAST_LOAD != null) dismissQuiet(LAST_LOAD);
        final SheetDialog d = new SheetDialog(act);
        LAST_LOAD = d;
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.locked = true;                       // 壳不接管：自己定位置/背景/圆角
        d.setCanceledOnTouchOutside(true);
        boolean dark = Ui.isDark(act);

        LinearLayout wrap = new LinearLayout(act);
        wrap.setOrientation(LinearLayout.VERTICAL);
        int px = Ui.dp(act, 20);
        wrap.setPadding(px, px, px, Ui.dp(act, 18));

        android.graphics.drawable.GradientDrawable cardBg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        dark ? new int[]{0xFF1E242D, 0xFF171C24} : new int[]{0xFFFFFFFF, 0xFFF8FBFF});
        cardBg.setCornerRadius(Ui.dp(act, 26));
        cardBg.setStroke(Math.max(1, Ui.dp(act, 1)), dark ? 0x26FFFFFF : 0xE6FFFFFF);
        wrap.setBackground(cardBg);
        wrap.setClipToOutline(true);
        Ui.elev(wrap, 10);

        // ---- 顶行：52dp 图标框（内嵌 30dp 旋转环）+ 标题行 / 副行 ----
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);

        android.widget.FrameLayout icoBox = new android.widget.FrameLayout(act);
        android.graphics.drawable.GradientDrawable ibg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        dark ? new int[]{0xFF233046, 0xFF1B2638} : new int[]{0xFFEEF5FF, 0xFFDBEAFE});
        ibg.setCornerRadius(Ui.dp(act, 16));
        ibg.setStroke(Math.max(1, Ui.dp(act, 1)), dark ? 0x33FFFFFF : 0xFFD4E4FF);
        icoBox.setBackground(ibg);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(act, 52), Ui.dp(act, 52));
        head.addView(icoBox, ilp);

        RingSpin ring = new RingSpin(act, dark ? 0xFF2E3B52 : 0xFFCBDFFC, dark ? 0xFF60A5FA : 0xFF2563EB);
        android.widget.FrameLayout.LayoutParams rlp = new android.widget.FrameLayout.LayoutParams(
                Ui.dp(act, 30), Ui.dp(act, 30));
        rlp.gravity = Gravity.CENTER;
        icoBox.addView(ring, rlp);

        LinearLayout info = new LinearLayout(act);
        info.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams infLp = new LinearLayout.LayoutParams(0, -2, 1f);
        infLp.leftMargin = Ui.dp(act, 14);
        head.addView(info, infLp);

        LinearLayout titleRow = new LinearLayout(act);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);

        TextView title = new TextView(act);
        title.setText(repo.name == null ? "" : repo.name);
        title.setTextSize(17f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView tag = new TextView(act);
        tag.setText("检查中");
        tag.setTextSize(10f);
        tag.setIncludeFontPadding(false);
        tag.getPaint().setFakeBoldText(true);
        tag.setTextColor(dark ? 0xFF93C5FD : 0xFF2563EB);
        tag.setBackground(Ui.solid(act, 99f, dark ? 0xFF1E3A5F : 0xFFE8F1FF));
        tag.setPadding(Ui.dp(act, 7), Ui.dp(act, 3), Ui.dp(act, 7), Ui.dp(act, 3));
        LinearLayout.LayoutParams tgLp = new LinearLayout.LayoutParams(-2, -2);
        tgLp.leftMargin = Ui.dp(act, 8);
        titleRow.addView(tag, tgLp);
        info.addView(titleRow, new LinearLayout.LayoutParams(-1, -2));

        final TextView sub = new TextView(act);
        sub.setText("正在获取版本列表");
        sub.setTextSize(13f);
        sub.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        sub.setPadding(0, Ui.dp(act, 4), 0, 0);
        info.addView(sub);
        wrap.addView(head, new LinearLayout.LayoutParams(-1, -2));

        // ---- 进度条：7dp 槽 + 38% 蓝渐变亮块 + 流光 ----
        LinearLayout prog = new LinearLayout(act);
        prog.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-1, -2);
        plp.topMargin = Ui.dp(act, 18);
        wrap.addView(prog, plp);

        ShimmerBar bar = new ShimmerBar(act, dark ? 0xFF232B36 : 0xFFE9EFF8);
        prog.addView(bar, new LinearLayout.LayoutParams(-1, Ui.dp(act, 7)));

        LinearLayout meta = new LinearLayout(act);
        meta.setOrientation(LinearLayout.HORIZONTAL);
        meta.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
        mlp.topMargin = Ui.dp(act, 8);
        prog.addView(meta, mlp);

        TextView metaLeft = new TextView(act);
        metaLeft.setText("连接 " + (repo.isGitee() ? "Gitee" : "GitHub") + " 仓库");
        metaLeft.setTextSize(11f);
        metaLeft.setTextColor(Ui.textTertiary(act));
        meta.addView(metaLeft, new LinearLayout.LayoutParams(0, -2, 1f));

        final TextView pct = new TextView(act);
        pct.setText("8%");
        pct.setTextSize(11f);
        pct.setTextColor(Ui.textTertiary(act));
        meta.addView(pct, new LinearLayout.LayoutParams(-2, -2));

        // ---- 底部两枚按钮：后台等待 / 取消 ----
        LinearLayout acts = new LinearLayout(act);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = Ui.dp(act, 18);
        wrap.addView(acts, alp);

        TextView bgWait = new TextView(act);
        bgWait.setText("后台等待");
        bgWait.setTextSize(14f);
        bgWait.setGravity(Gravity.CENTER);
        bgWait.setIncludeFontPadding(false);
        bgWait.getPaint().setFakeBoldText(true);
        bgWait.setTextColor(dark ? 0xFF93C5FD : 0xFF2563EB);
        android.graphics.drawable.GradientDrawable bgb =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TL_BR,
                        dark ? new int[]{0xFF1F2E44, 0xFF1B2A40} : new int[]{0xFFEFF6FF, 0xFFDBEAFE});
        bgb.setCornerRadius(Ui.dp(act, 14));
        bgb.setStroke(Math.max(1, Ui.dp(act, 1)), dark ? 0xFF2C4363 : 0xFFC7DDFF);
        bgWait.setBackground(bgb);
        pressFx(bgWait);
        acts.addView(bgWait, new LinearLayout.LayoutParams(0, Ui.dp(act, 42), 1.15f));

        TextView cancel = new TextView(act);
        cancel.setText("取消");
        cancel.setTextSize(14f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setIncludeFontPadding(false);
        cancel.getPaint().setFakeBoldText(true);
        cancel.setTextColor(dark ? 0xFFA8B3C4 : 0xFF475569);
        android.graphics.drawable.GradientDrawable cbg =
                new android.graphics.drawable.GradientDrawable();
        cbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        cbg.setCornerRadius(Ui.dp(act, 14));
        cbg.setColor(dark ? 0xFF232933 : 0xFFF1F5F9);
        cancel.setBackground(cbg);
        pressFx(cancel);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(0, Ui.dp(act, 42), 0.85f);
        clp.leftMargin = Ui.dp(act, 10);
        acts.addView(cancel, clp);

        View.OnClickListener dismiss = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        };
        bgWait.setOnClickListener(dismiss);
        cancel.setOnClickListener(dismiss);

        // ---- 动效：省略号 / 流光 / 镂空环 / 渐近百分比 ----
        final android.os.Handler ui = new android.os.Handler(android.os.Looper.getMainLooper());
        final String[] dots = {"", ".", "..", "..."};
        final int[] di = {0};
        final Runnable dotTask = new Runnable() {
            @Override
            public void run() {
                di[0] = (di[0] + 1) % 4;
                sub.setText("正在获取版本列表" + dots[di[0]]);
                ui.postDelayed(this, 350);
            }
        };
        ui.postDelayed(dotTask, 350);

        final android.animation.ValueAnimator pctAnim =
                android.animation.ValueAnimator.ofFloat(0f, 1f);
        pctAnim.setDuration(22000);
        pctAnim.setInterpolator(new android.view.animation.DecelerateInterpolator(1.4f));
        pctAnim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
            @Override
            public void onAnimationUpdate(android.animation.ValueAnimator an) {
                Object v = an.getAnimatedValue();
                float f = v == null ? 0f : (Float) v;
                int pv = 8 + (int) Math.round(84 * (1 - Math.pow(1 - f, 2.2)));
                if (pv > 92) pv = 92;
                pct.setText(pv + "%");
            }
        });
        pctAnim.start();
        ring.go();
        bar.go();

        d.setOnDismissListener(new android.content.DialogInterface.OnDismissListener() {
            @Override
            public void onDismiss(android.content.DialogInterface di2) {
                if (LAST_LOAD == d) LAST_LOAD = null;
                ui.removeCallbacks(dotTask);
                try {
                    pctAnim.cancel();
                } catch (Throwable ignored) {
                }
                ring.halt();
                bar.halt();
            }
        });

        // 入场：0.94 缩放 + 透明 → 1，160ms，轻一点（2.30.436：260ms 回弹拖手感）
        wrap.setAlpha(0f);
        wrap.setScaleX(0.94f);
        wrap.setScaleY(0.94f);
        wrap.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(160)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                .start();

        d.setContentView(wrap);
        Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new ColorDrawable(Color.TRANSPARENT));
            w.addFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = dark ? 0.60f : 0.46f;
            lp.gravity = Gravity.CENTER;
            lp.width = Math.min(Ui.dp(act, 330),
                    act.getResources().getDisplayMetrics().widthPixels - Ui.dp(act, 48));
            lp.height = WindowManager.LayoutParams.WRAP_CONTENT;
            // 2.30.436：去掉 FLAG_BLUR_BEHIND + setBlurBehindRadius —— 每帧实时模糊在 HyperOS 上
            // 会把弹窗弹出/收起拖慢半拍，压暗遮罩已经够用。
            w.setAttributes(lp);
        }
        Ui.showSafe(d);
        return d;
    }

    /** 按下缩 0.97（稿里 .btn:active），不吞点击。 */
    private static void pressFx(final View v) {
        v.setOnTouchListener(new View.OnTouchListener() {
            @Override
            public boolean onTouch(View view, android.view.MotionEvent e) {
                int a = e.getActionMasked();
                if (a == android.view.MotionEvent.ACTION_DOWN) {
                    view.animate().scaleX(0.97f).scaleY(0.97f).setDuration(110).start();
                } else if (a == android.view.MotionEvent.ACTION_UP
                        || a == android.view.MotionEvent.ACTION_CANCEL) {
                    view.animate().scaleX(1f).scaleY(1f).setDuration(110).start();
                }
                return false;
            }
        });
    }

    /** 30dp 镂空旋转环：底环浅蓝、90° 弧段亮蓝，850ms 一圈（稿里 .spinner-ring）。 */
    private static final class RingSpin extends View {
        private final android.graphics.Paint p =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.RectF box = new android.graphics.RectF();
        private final float stroke;
        private final int base;
        private final int hi;
        private float deg;
        private android.animation.ValueAnimator anim;

        RingSpin(Activity a, int baseColor, int hiColor) {
            super(a);
            base = baseColor;
            hi = hiColor;
            stroke = Ui.dp(a, 3);
            p.setStyle(android.graphics.Paint.Style.STROKE);
            p.setStrokeWidth(stroke);
            p.setStrokeCap(android.graphics.Paint.Cap.ROUND);
        }

        @Override
        protected void onSizeChanged(int w, int h, int ow, int oh) {
            float r = stroke / 2f;
            box.set(r, r, w - r, h - r);
        }

        @Override
        protected void onDraw(android.graphics.Canvas cv) {
            if (box.width() <= 0 || box.height() <= 0) return;
            p.setColor(base);
            cv.drawArc(box, 0f, 360f, false, p);
            p.setColor(hi);
            cv.drawArc(box, deg - 90f, 90f, false, p);
        }

        void go() {
            if (anim != null && anim.isRunning()) return;
            anim = android.animation.ValueAnimator.ofFloat(0f, 360f);
            anim.setDuration(850);
            anim.setRepeatCount(android.animation.ValueAnimator.INFINITE);
            anim.setInterpolator(new android.view.animation.LinearInterpolator());
            anim.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                @Override
                public void onAnimationUpdate(android.animation.ValueAnimator an) {
                    Object v = an.getAnimatedValue();
                    deg = v == null ? 0f : (Float) v;
                    invalidate();
                }
            });
            anim.start();
        }

        void halt() {
            if (anim != null) {
                anim.cancel();
                anim = null;
            }
        }
    }

    /** 7dp 进度槽 + 38% 宽蓝渐变亮块横扫 + 块内白流光（稿里 .progress-track / .progress-fill::after）。 */
    private static final class ShimmerBar extends View {
        private final android.graphics.Paint p =
                new android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG);
        private final android.graphics.Path clip = new android.graphics.Path();
        private final android.graphics.RectF rf = new android.graphics.RectF();
        private final int track;
        private float t;      // 0..1 亮块位置
        private float sh;     // 0..1 流光在亮块内的位置
        private android.animation.ValueAnimator sweep;
        private android.animation.ValueAnimator glint;

        ShimmerBar(Activity a, int trackColor) {
            super(a);
            track = trackColor;
        }

        @Override
        protected void onDraw(android.graphics.Canvas cv) {
            float w = getWidth(), h = getHeight();
            if (w <= 0 || h <= 0) return;
            float r = h / 2f;
            p.setShader(null);
            p.setColor(track);
            cv.drawRoundRect(0, 0, w, h, r, r, p);

            float seg = w * 0.38f;
            float x = -seg + (w + seg) * t;
            float l = Math.max(0f, x), rt = Math.min(w, x + seg);
            if (rt - l <= 1f) return;

            android.graphics.LinearGradient lg = new android.graphics.LinearGradient(
                    l, 0, rt, 0, 0xFF3B82F6, 0xFF60A5FA,
                    android.graphics.Shader.TileMode.CLAMP);
            p.setShader(lg);
            cv.drawRoundRect(l, 0, rt, h, r, r, p);

            clip.reset();
            rf.set(l, 0, rt, h);
            clip.addRoundRect(rf, r, r, android.graphics.Path.Direction.CW);
            cv.save();
            cv.clipPath(clip);
            float bw = (rt - l) * 0.5f;
            float bx = l + (rt - l + bw) * sh - bw;
            android.graphics.LinearGradient wg = new android.graphics.LinearGradient(
                    bx, 0, bx + bw, 0,
                    new int[]{0x00FFFFFF, 0xA6FFFFFF, 0x00FFFFFF},
                    new float[]{0f, 0.5f, 1f},
                    android.graphics.Shader.TileMode.CLAMP);
            p.setShader(wg);
            cv.drawRect(bx, 0, bx + bw, h, p);
            cv.restore();
            p.setShader(null);
        }

        void go() {
            if (sweep == null) {
                sweep = android.animation.ValueAnimator.ofFloat(0f, 1f);
                sweep.setDuration(1500);
                sweep.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                sweep.setInterpolator(new android.view.animation.LinearInterpolator());
                sweep.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                    @Override
                    public void onAnimationUpdate(android.animation.ValueAnimator an) {
                        Object v = an.getAnimatedValue();
                        t = v == null ? 0f : (Float) v;
                        invalidate();
                    }
                });
                sweep.start();
            }
            if (glint == null) {
                glint = android.animation.ValueAnimator.ofFloat(0f, 1f);
                glint.setDuration(1300);
                glint.setRepeatCount(android.animation.ValueAnimator.INFINITE);
                glint.setInterpolator(new android.view.animation.LinearInterpolator());
                glint.addUpdateListener(new android.animation.ValueAnimator.AnimatorUpdateListener() {
                    @Override
                    public void onAnimationUpdate(android.animation.ValueAnimator an) {
                        Object v = an.getAnimatedValue();
                        sh = v == null ? 0f : (Float) v;
                        invalidate();
                    }
                });
                glint.start();
            }
        }

        void halt() {
            if (sweep != null) {
                sweep.cancel();
                sweep = null;
            }
            if (glint != null) {
                glint.cancel();
                glint = null;
            }
        }
    }

    private static void dismissQuiet(Dialog d) {
        if (d == null) return;
        // 2.30.436：不管 isShowing 记的是什么，直接 dismiss（没在显示的 dismiss 是空操作），
        // 防止「刚 post 还没 show 完就收工」那一下漏关。
        try {
            d.dismiss();
        } catch (Throwable ignored) {
        }
    }
}
