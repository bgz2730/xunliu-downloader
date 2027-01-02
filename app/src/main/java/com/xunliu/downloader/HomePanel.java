package com.xunliu.downloader;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.xunliu.downloader.log.Motion;

import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * 首页内的「关注 / 消息」面板：点底部导航直接在当前页切换，不再跳 Activity、也不用返回。
 * 商店 = 原来的滚动内容；关注、消息各是一层盖在上面的面板，切换带淡入淡出。
 */
public final class HomePanel {

    public static final int TAB_STORE = 0;
    public static final int TAB_CAT = 1;
    public static final int TAB_FOLLOW = 2;
    public static final int TAB_MSG = 3;
    public static final int TAB_GH = 4;

    private final Activity act;
    private final String statusBarPadKey = "sp";
    private FrameLayout host;
    private View followPane;
    private View msgPane;
    private View ghPane;
    private View catPane;
    private CategoryPane catPage;
    private GithubPane gh;
    /** 「我的关注」页：直接用 activity_follow 那套界面（FollowPage），不再手写第二套。 */
    private FollowPage followPage;
    private boolean followStarted;
    private LinearLayout msgList;
    private TextView msgSummary;
    private LinearLayout msgChips;
    private LinearLayout msgChips2;
    private String msgFilter = "";
    private android.widget.ScrollView msgScroll;
    private String msgSig = "";
    private int tab = TAB_STORE;

    public HomePanel(Activity act, FrameLayout root, View navBar) {
        this.act = act;
        build(root, navBar);
    }

    private void build(FrameLayout root, View navBar) {
        host = new FrameLayout(act);
        FrameLayout.LayoutParams lp = new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT);
        host.setLayoutParams(lp);
        host.setVisibility(View.GONE);
        // 面板要挡住下面的首页内容，用接近实的底色（留一点透明让光晕透上来）
        // 必须完全不透明：之前 97% 透明，首页的时间卡会从底下透上来，看着像「时间残留」
        // 2.19.0：关注/消息面板不再是「纯白/淡灰底」，直接铺首页同一张极光（opaque，仍能挡住底下的商店内容）
        // 2.30.156：实底 + 主题背景。粉主题的渐变带 alpha，只铺它的话吸顶带里的搜索框、
        // 快捷入口（下载任务那排图标）会从面板底下透上来，看着像「背景有所属不干净的残影」。
        host.setBackground(Ui.opaquePageBg(act));
        // 2.30.111：面板必须压过首页那两层。吸顶带 elevation 是 3、仓库卡也是 3，
        // 面板没有 elevation 时它们会画在面板上 —— 看着就是「商店内容浮在关注/消息页上」。
        host.setElevation(Ui.dp(act, 4));
        host.setPadding(0, statusBar() + Ui.dp(act, 16), 0, 0);
        followPane = buildFollowPane();
        msgPane = buildMsgPanel();
        msgPane.setVisibility(View.GONE);
        ghPane = buildGh();
        ghPane.setVisibility(View.GONE);
        catPage = new CategoryPane(act, host);
        catPane = catPage.view();
        catPane.setVisibility(View.GONE);
        host.addView(followPane);
        host.addView(msgPane);
        host.addView(ghPane);
        root.addView(host);
        // 导航条永远在最上面
        // 2.30.233：玻璃壳（dockBg）必须和 navBar 一起抬到顶层 —— 只抬 navBar 的话，
        // 壳还留在 host 下面，铺上不透明页面底之后整块玻璃就「消失」了，
        // 真机看到的是一条没有壳、只有图标浮在页面上的底栏。
        View dockShell = root.findViewById(R.id.dockBg);
        if (dockShell != null) {
            android.view.ViewParent dp2 = dockShell.getParent();
            if (dp2 instanceof android.view.ViewGroup) ((android.view.ViewGroup) dp2).removeView(dockShell);
            dockShell.setElevation(Ui.dp(act, 9));   // 2.30.475：面板/设置页 4、壳 9、图标条 10，和 showSettings 口径一致
            root.addView(dockShell);            // 先壳
        }
        root.removeView(navBar);
        root.addView(navBar);                   // 再图标，压在壳上（要在壳之上）
    }

    /** 系统导航栏高度（三键 48dp / 手势 24dp 左右），底部留白要加上它。 */
    private static int navInset(Activity act) {
        return Ui.insetBottom(act);   // 2.30.117：统一走实测 inset
    }

    /** 2.30.117：顶部高度走实测 inset，横屏/刘海/折叠屏不再靠系统 dimen 猜。 */
    private int statusBar() {
        return Ui.insetTop(act);
    }

    /** 关注面板 = activity_follow.xml 整页（逻辑全在 FollowPage，面板这层不画任何东西）。 */
    private View buildFollowPane() {
        FrameLayout wrap = new FrameLayout(act);
        wrap.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        followPage = new FollowPage(act, wrap);
        return wrap;
    }

    private View buildMsgPanel() {
        FrameLayout wrap = new FrameLayout(act);
        wrap.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));
        // 2.30.89：关注页正常是因为它根布局自带不透明底铺到屏幕最底。
        // 消息 / GitHub 这两页以前是透明壳，底部露出下一层，就成了那条残留黑边。
        wrap.setBackground(Ui.pageBg(act));

        android.widget.ScrollView sc = new android.widget.ScrollView(act);
        sc.setFillViewport(true);
        sc.setClipToPadding(false);
        sc.setVerticalScrollBarEnabled(false);
        wrap.addView(sc, new FrameLayout.LayoutParams(-1, -1));
        msgScroll = sc;

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        // 底部 130dp + 系统导航栏高度，最后一条不会被悬浮导航胶囊/搜索圆钮压住
        col.setPadding(Ui.dp(act, 20), Ui.dp(act, 8), Ui.dp(act, 20),
                Ui.dp(act, 140) + navInset(act));
        sc.addView(col, new android.widget.ScrollView.LayoutParams(-1, -2));

        // 2.30.86：标题行 / 统计行 / 分类 chips 收进固定带，消息列表从带子下面穿过去
        LinearLayout band = new LinearLayout(act);
        band.setOrientation(LinearLayout.VERTICAL);
        band.setPadding(Ui.dp(act, 20), 0, Ui.dp(act, 20), Ui.dp(act, 4));
        // 2.30.106：band 不能再铺单色 Theme.bgTop —— 页面底是渐变+光斑，单色带上去就是一条断层，
        // 两侧圆角还会露底。这里直接和页面同一张底。
        band.setBackground(Ui.pageBg(act));
        band.setElevation(Ui.dp(act, 3));
        wrap.addView(band, new FrameLayout.LayoutParams(-1, -2));   // 后加 → 盖在 ScrollView 上面

        // 2.30.106：以前漏了给 ScrollView 留出 band 的高度，内容从 y=0 起排，
        // 第一段的「作者发布 / 可更新」正好被带子的下沿裁掉一半（截图里就是那块没渲染）。
        final android.widget.ScrollView msgSc = sc;
        band.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b, int ol, int ot, int orr, int ob) {
                int h = v.getHeight();
                if (h > 0 && msgSc.getPaddingTop() != h) {
                    msgSc.setPadding(msgSc.getPaddingLeft(), h, msgSc.getPaddingRight(), msgSc.getPaddingBottom());
                }
            }
        });
        band.post(new Runnable() {
            @Override
            public void run() {
                int h = band.getHeight();
                if (h > 0) msgSc.setPadding(msgSc.getPaddingLeft(), h, msgSc.getPaddingRight(), msgSc.getPaddingBottom());
            }
        });

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        band.addView(head, new LinearLayout.LayoutParams(-1, -2));

        TextView title = new TextView(act);
        title.setText("消息");
        title.setTextSize(26f);   // 26sp Bold #142634
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(title);

        // 主按钮：检查。底色跟着主题 accent 走，不再写死蓝字白胶囊
        TextView check = new TextView(act);
        check.setText("检查");
        check.setTextSize(12.5f);
        check.setGravity(Gravity.CENTER);
        check.setPadding(Ui.dp(act, 16), 0, Ui.dp(act, 16), 0);
        int mAcc = Theme.accent(act);
        check.setBackground(Ui.gradient(act, Ui.R_BTN, Ui.alphaOver(0xFFFFFFFF, mAcc, 0.34f), mAcc));
        check.setTextColor(0xFF171210);
        check.getPaint().setFakeBoldText(true);
        check.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Tip.show(act, "正在检查关注与作者动态…");
                UpdateWatch.forceNext();
                UpdateWatch.round(act, new UpdateWatch.Done() {
                    @Override
                    public void onDone(final int updates, final String error) {
                        act.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                msgSig = "";
                                buildMsg();
                                Tip.show(act, error != null ? "检查出错：" + error
                                        : (updates > 0 ? "检查完成，新增 " + updates + " 条"
                                        : "检查完成，暂无更新"), error != null);
                            }
                        });
                    }
                });
            }
        });
        head.addView(check, new LinearLayout.LayoutParams(-2, Ui.dp(act, 30)));

        // 「⋯」：清空这类不可逆动作收进菜单，不占头部主位
        TextView msgMore = new TextView(act);
        msgMore.setText("⋯");
        msgMore.setTextSize(16f);
        msgMore.setGravity(Gravity.CENTER);
        msgMore.setTextColor(Ui.textSecondary(act));
        msgMore.setBackground(Ui.chip(act, Ui.R_BTN));
        LinearLayout.LayoutParams msgMoreLp = new LinearLayout.LayoutParams(Ui.dp(act, 30), Ui.dp(act, 30));
        msgMoreLp.leftMargin = Ui.dp(act, 8);
        msgMore.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 2.30.438：这里原来直调 MenuSheet（编号 1/2 的旧菜单），和消息页 MsgActivity 的
                // 「⋯ → 消息管理」弹窗不是一套 —— 截图里就是这张旧菜单。改成同一个 MsgAdminSheet，
                // 两处入口长一样。
                java.util.List<Msgs.M> all = Msgs.of(act, "");
                int unread = 0;
                if (all != null) {
                    for (Msgs.M mm : all) if (!mm.read) unread++;
                }
                MsgAdminSheet.show(act, unread, all == null ? 0 : all.size(),
                        new Runnable() {
                            @Override
                            public void run() {
                                Msgs.markAllRead(act);
                                msgSig = "";
                                buildMsg();
                                if (act instanceof MainActivity) ((MainActivity) act).refreshMsgDot();
                                Tip.show(act, "已全部标为已读");
                            }
                        },
                        new Runnable() {
                            @Override
                            public void run() {
                                MenuSheet.confirm(act, "清空消息列表？",
                                        "会删掉全部消息和未读红点，关注列表和已装记录不受影响。",
                                        "清空", new Runnable() {
                                            @Override
                                            public void run() {
                                                Msgs.clear(act);
                                                msgSig = "";
                                                buildMsg();
                                                if (act instanceof MainActivity) ((MainActivity) act).refreshMsgDot();
                                            }
                                        }, "取消", null);
                            }
                        });
            }
        });
        head.addView(msgMore, msgMoreLp);

        TextView sum = new TextView(act);
        sum.setTextSize(12.5f);
        sum.setTextColor(Ui.col(act, R.color.muted));
        sum.setSingleLine(true);
        sum.setEllipsize(TextUtils.TruncateAt.END);
        sum.setPadding(0, Ui.dp(act, 6), 0, Ui.dp(act, 12));   // 标题↔副标题 6dp，副标题↔chips 12dp
        sum.setLineSpacing(Ui.dp(act, 3), 1f);
        band.addView(sum);

        // 六个分类拆成两行三格：原来横滑，第 6 个默认在屏幕外
        LinearLayout chips;
        LinearLayout chipWrap = new LinearLayout(act);
        chipWrap.setOrientation(LinearLayout.VERTICAL);
        LinearLayout chipRow1 = new LinearLayout(act);
        chipRow1.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout chipRow2 = new LinearLayout(act);
        chipRow2.setOrientation(LinearLayout.HORIZONTAL);
        chipWrap.addView(chipRow1, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout.LayoutParams row2Lp = new LinearLayout.LayoutParams(-1, -2);
        row2Lp.topMargin = Ui.dp(act, 6);
        chipWrap.addView(chipRow2, row2Lp);
        band.addView(chipWrap, new LinearLayout.LayoutParams(-1, -2));
        chips = chipRow1;

        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        list.setPadding(0, Ui.dp(act, 10), 0, 0);
        col.addView(list);

        msgSummary = sum;
        msgList = list;
        msgChips = chips;
        msgChips2 = chipRow2;

        // 固定带高度变化（这里只会因为字体/分类换了行数微调）就把 ScrollView 的顶部让出来
        final android.widget.ScrollView fsc = sc;
        band.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
            @Override
            public void onLayoutChange(View v, int l, int t, int r, int b,
                                       int ol, int ot, int orr, int ob) {
                int h = b - t;
                if (h > 0 && fsc.getPaddingTop() != h) {
                    fsc.setPadding(fsc.getPaddingLeft(), h, fsc.getPaddingRight(), fsc.getPaddingBottom());
                }
            }
        });
        return wrap;
    }

    // ---------------------------------------------------------------- 切换

    public int tab() {
        return tab;
    }

    public boolean isOpen() {
        return tab != TAB_STORE;
    }

    /**
     * 面板的「实际可见性」——和 {@link #tab} 不一定同步。
     *
     * 2.30.24 修「切页后回到关注页、点商店没反应」：收面板的动画一旦被下一次 show() 的
     * animate().cancel() 打断，withEndAction 就不执行，host 会停在 alpha 中间值上、visibility
     * 仍是 VISIBLE ——tab 已经是 STORE，可那层半透明的面板还盖在首页上，点底部导航就被它吃了。
     * 所以外面判断「要不要收」时必须看这个，不能只看 tab。
     */
    public boolean isShowing() {
        return host != null && host.getVisibility() == View.VISIBLE && host.getAlpha() > 0f;
    }

    /**
     * 2.30.93：整页从下往上滑入。
     *
     * <p>关键一条：全程 alpha 恒为 1，只动 translationY。面板底是 {@code Ui.pageBg()}（一层渐变 +
     * 两枚径向光斑），淡入时三层的 alpha 会各自半透明再叠在一起，中间那帧整体偏暗 —— 那就是
     * 快速切页时一闪的黑。改成纯位移后没有任何半透明中间态，多层底可以放心用，也不会露底。
     */
    private void slideIn(final View v, final int fromDp) {
        if (v == null) return;
        // 2.30.245：关注 / 消息 / GitHub 三页切过去时不再从下往上滑，直接固定落位。
        // 位移进场每切一次都重播一遍，看着像整页往上顶一下；这三个面板是「同一层级的兄弟视图」，
        // 硬切到位反而干净。留着方法名与参数，调用点不用动。
        v.animate().cancel();
        v.setTranslationY(0f);
        v.setVisibility(View.VISIBLE);
        v.setAlpha(1f);
        v.setScaleX(1f);
        v.setScaleY(1f);
    }

    /** 整页往下滑出，结束后收掉并复位位移。 */
    private void slideOut(final View v) {
        if (v == null) return;
        v.animate().cancel();
        v.setAlpha(1f);
        v.setScaleX(1f);
        v.setScaleY(1f);
        final int h = v.getHeight() > 0 ? v.getHeight() : Ui.dp(act, 80);
        v.animate().translationY(h)
                .setDuration(Motion.D_EXIT)
                .setInterpolator(Motion.EASE_STANDARD)
                .withEndAction(new Runnable() {
                    @Override
                    public void run() {
                        v.setVisibility(View.GONE);
                        v.setTranslationY(0f);
                    }
                }).start();
    }

    public void show(int which) {
        int prev = tab;
        tab = which;
        // 2.30.24：上一次收面板的动画可能被 cancel 在半途（alpha 停在 0.4 之类），
        // 这里先把壳的 alpha 拉回 1，再交给下面的淡入管 —— 否则新面板会「半透明地」浮上来。
        host.animate().cancel();
        host.setAlpha(1f);
        // 关注 / 消息 / GitHub 三个面板是「同一层级的兄弟视图」，切换用 Fade Through：
        // 旧的 alpha 1→0 + scale 1→0.98（35% 时长），新的 alpha 0→1 + scale 0.98→1（65% 时长），
        // 总 220ms、FastOutSlowIn。以前是直接 setVisibility 硬切，看起来像「闪一下」。
        View prevPane = paneOf(prev);
        View nextPane = paneOf(which);
        // 关注页第一次打开当场画（淡入时不能是空白），之后交给 deferRebuild 在动画结束后刷
        if (which == TAB_FOLLOW && followPage != null && !followStarted) {
            followStarted = true;
            followPage.onShow();
        }
        // 2.16.1：要切进去的面板如果还没建过，先把内容建好，再启动淡入。
        // 以前是「先 fadeThrough 再 rebuild」，rebuild 的 30~50ms（全量检测 + 排序）正好落在动画第一帧，
        // 日志里就是 render.thread 的 max_ms:48 和 anim.end 的 frames:24/29。
        // 现在这次构建算在「点击处理」里（click.trace 的 first_frame 会变大），动画本身是干净的。
        boolean builtNow = false;
        if ((which == TAB_FOLLOW || which == TAB_MSG)
                && nextPane instanceof android.view.ViewGroup
                && ((android.view.ViewGroup) nextPane).getChildCount() == 0) {
            rebuild();
            builtNow = true;
        }
        if (host.getVisibility() != View.VISIBLE) {
            // 第一次打开：整层淡入（不再给 followPane 单独做 translationY —— 那会让「打开」和「切换」手感不一致）
            followPane.setTranslationY(0);
            // 2.30.245：第一次打开也不再从底下顶上来，直接到位
            host.setTranslationY(0f);
            slideIn(host, 0);
            if (nextPane != null && nextPane != host) nextPane.setVisibility(View.VISIBLE);
        } else if (prevPane != null && prevPane != nextPane) {
            // Tab 之间只淡入：旧面板立即 GONE（同屏只留一层），alpha 动画不重新栅格化
            prevPane.setVisibility(View.GONE);
            prevPane.setAlpha(1f);
            prevPane.setScaleX(1f);
            prevPane.setScaleY(1f);
            prevPane.setTranslationY(0f);
            slideIn(nextPane, 40);
        } else if (nextPane != null && nextPane.getVisibility() != View.VISIBLE) {
            slideIn(nextPane, 40);
        }
        // fadeThrough 自己会处理 alpha/scale；这里只保证「非目标面板一定不可见」
        if (followPane != nextPane) followPane.setVisibility(View.GONE);
        if (msgPane != nextPane) msgPane.setVisibility(View.GONE);
        if (ghPane != nextPane) ghPane.setVisibility(View.GONE);
        if (catPane != nextPane) catPane.setVisibility(View.GONE);
        // 2.16.1：把「建列表 / 拉 GitHub」挪出动画那 220ms。
        // 原因：show() 以前无条件 rebuild() → buildFollow() → 全量检测 + 排序（IPC 一大堆），
        // 正好落在 Fade Through 的第一帧上，日志里就是 300ms 动画掉 2 帧、h16_32:2。
        // 改法：面板已经有内容 → 动画期间不动它（内容本来就在，淡入淡出即可），动画结束后再按签名重建；
        //       面板还是空的（第一次打开）→ 必须当场建，否则动画里是一片空白，那是更严重的视觉问题。
        if (which == TAB_GH && gh != null) {
            final GithubPane g = gh;
            host.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (tab == TAB_GH) g.refresh();
                }
            }, Motion.D_TAB);
        }
        if (which == TAB_FOLLOW || which == TAB_MSG) {
            View pane = paneOf(which);
            boolean cold = pane == null
                    || !(pane instanceof android.view.ViewGroup)
                    || ((android.view.ViewGroup) pane).getChildCount() == 0;
            if (cold) {
                rebuild();          // 上面没建（拿不到 pane 引用的极端情况）：当场建，否则淡入的是空白
            } else if (!builtNow) {
                deferRebuild(which); // 已有内容：动画结束后再刷（动画期间主线程只跑 alpha/scale）
            }
        }
    }

    private Runnable pendingBuild;

    /** 交流消息一次铺多少条（其余折叠成「展开」行，避免主线程一次建几十张卡）。 */
    private static final int MSG_CHAT_PAGE = 24;
    private boolean msgChatAll = false;

    /** 动画结束后再重建：连续切 Tab 时只保留最后一次，不会排一堆。 */
    private void deferRebuild(final int which) {
        if (pendingBuild != null) host.removeCallbacks(pendingBuild);
        pendingBuild = new Runnable() {
            @Override
            public void run() {
                pendingBuild = null;
                if (tab != which) return;   // 期间又切走了：这次不用建
                if (which == TAB_FOLLOW && followPage != null) followPage.onShow();
                else rebuild();
            }
        };
        host.postDelayed(pendingBuild, Motion.D_TAB);
    }

    /** 面板 → 视图的映射（没建出来的返回 null）。 */
    private View paneOf(int which) {
        if (which == TAB_CAT) return catPane;
        if (which == TAB_FOLLOW) return followPane;
        if (which == TAB_MSG) return msgPane;
        if (which == TAB_GH) return ghPane;
        return null;
    }

    /**
     * 2.30.118：把面板整层复位成「完全不透明、贴到底」的稳定状态。
     *
     * <p>为什么需要：切后台再回来、或者动画被下一次 show() 打断时，host 可能停在
     * alpha 0.4 / translationY 半截 / scale 0.98 这类中间态。中间态虽然「还盖着」，
     * 但是半透明的 —— 下面那层商店卡片就透上来，看着就是「商店页残留浮在面板上」。
     * 这里直接把 transform 全部拉回终态，不重播动画。
     */
    public void restoreLayer() {
        try {
            if (host == null) return;
            host.animate().cancel();
            host.setAlpha(1f);
            host.setScaleX(1f);
            host.setScaleY(1f);
            host.setTranslationY(0f);
            if (tab != TAB_STORE) {
                host.setVisibility(View.VISIBLE);
                View p = paneOf(tab);
                if (p != null) {
                    p.setVisibility(View.VISIBLE);
                    p.setAlpha(1f);
                    p.setScaleX(1f);
                    p.setScaleY(1f);
                    p.setTranslationY(0f);
                }
            }
        } catch (Throwable ignored) {
        }
    }

    public void close() {
        tab = TAB_STORE;
        if (pendingBuild != null) {
            host.removeCallbacks(pendingBuild);
            pendingBuild = null;
        }
        if (followPage != null) followPage.onHide();
        if (host.getVisibility() != View.VISIBLE) {
            // 本来就是收起的：只把动画残留的 alpha/scale 复位，别留个「透明但还在」的壳
            host.setAlpha(1f);
            host.setScaleX(1f);
            host.setScaleY(1f);
            host.setVisibility(View.GONE);
            return;
        }
        // 收起用 Fade Through 的反向：整层 alpha 1→0 + scale 1→0.98，220ms
        slideOut(host);
        // 2.30.24：兜底必须无条件 —— 以前这里写 `if (host.getVisibility() != View.VISIBLE)`，
        // 动画被 cancel 掉（endAction 不执行）时永远不成立，host 就永久半透明地挂着吃点击。
        host.postDelayed(new Runnable() {
            @Override
            public void run() {
                if (tab == TAB_STORE) {
                    host.setAlpha(1f);
                    host.setScaleX(1f);
                    host.setScaleY(1f);
                    host.setTranslationY(0f);
                    host.setVisibility(View.GONE);
                }
            }
        }, Motion.D_EXIT + 20);
    }

    /**
     * 2.30.151：把面板「本帧只掉透明度」地收掉，真正的 GONE 留给调用方下一帧做。
     *
     * <p>为什么和 {@link #forceClose()} 分开：forceClose 里 <code>setVisibility(GONE)</code> 会让
     * 底下首页那一整页重新生成 RenderNode、整页重绘 —— 点「商店」首帧 draw 27~31ms 的主因之一。
     * 拆成两步后：本帧只改 alpha / translationY（属性，走合成层，不重绘），
     * 下一帧（转场已经过了）再 GONE，那一帧只掉一个不可见层，成本几乎为 0。
     */
    public void fadeAway() {
        try {
            if (host == null) return;
            tab = TAB_STORE;
            if (pendingBuild != null) {
                host.removeCallbacks(pendingBuild);
                pendingBuild = null;
            }
            host.animate().cancel();
            host.setAlpha(0f);
            host.setTranslationY(act == null ? 0f : act.getResources().getDisplayMetrics().density * 10f);
        } catch (Throwable ignored) {
        }
    }

    /** 硬收：不管动画走到哪，立刻把面板摘掉（点商店/返回键走这个兜底路径）。 */
    public void forceClose() {
        tab = TAB_STORE;
        if (pendingBuild != null) {
            host.removeCallbacks(pendingBuild);
            pendingBuild = null;
        }
        if (followPage != null) followPage.onHide();
        host.animate().cancel();
        host.setAlpha(1f);
        host.setScaleX(1f);
        host.setScaleY(1f);
        host.setTranslationY(0f);
        host.setVisibility(View.GONE);
    }

    /**
     * 净化模式落到面板上（2.30.26）：GitHub 面板没有入口了，正开着就收回去。
     * 2.30.348：关注 tab 也一起收了 —— 净化下底栏只剩商店 + 设置。
     * 只碰可见性 / 只收回当前面板，别的面板、数据、逻辑一律不动。
     */
    public void applyPurify(boolean on) {
        if (!on) return;
        if (tab == TAB_GH || tab == TAB_MSG || tab == TAB_FOLLOW || tab == TAB_CAT) close();
    }

    public void rebuild() {
        if (tab == TAB_FOLLOW) {
            if (followPage != null) followPage.onShow();
        } else if (tab == TAB_MSG) {
            buildMsg();
        }
    }

    /**
     * 只比「关注数据本身」的签名（不跑 Detect、不排序），用来判断值不值得重建列表。
     * 角标刷新、15 秒轮询都会调 refreshIfChanged()，数据没变就什么都不做。
     */
    /**
     * 轻量刷新：数据没变就直接返回（不检测、不排序、不动视图）。
     * 以前角标每更新一次就 panel.rebuild() → buildFollow() → 全量检测 + 排序，
     * 这就是「点一下角标就卡半秒」。
     */
    public void refreshIfChanged() {
        if (!isOpen()) return;
        if (tab == TAB_FOLLOW) {
            if (followPage != null) followPage.rebuild();   // 页内自带签名比对，数据没变不会重画
        } else if (tab == TAB_MSG) {
            buildMsg();
        }
    }

    /** GitHub：同样是页内一层，功能跟官方那个「我的」对齐（看账号、管令牌、翻仓库）。 */
    private View buildGh() {
        // GitHub 面板：滚到底再回来不用重来

        FrameLayout wrap = new FrameLayout(act);
        wrap.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        wrap.setBackground(Ui.pageBg(act));   // 2.30.93：跟商店页同一张全背景
        android.widget.ScrollView sc = new android.widget.ScrollView(act);
        sc.setFillViewport(true);
        sc.setClipToPadding(false);
        sc.setVerticalScrollBarEnabled(false);
        wrap.addView(sc, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        // 底部 140dp + 系统导航栏 inset：最后一张卡不会被悬浮导航/搜索圆钮压住
        col.setPadding(Ui.dp(act, 18), Ui.dp(act, 22), Ui.dp(act, 18),
                Ui.dp(act, 140) + navInset(act));
        sc.addView(col, new android.widget.ScrollView.LayoutParams(-1, -2));

        // 顶栏：左侧大标题 + 副标题，右侧一枚独立白色圆形玻璃刷新钮（44dp）
        LinearLayout headRow = new LinearLayout(act);
        headRow.setOrientation(LinearLayout.HORIZONTAL);
        headRow.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(headRow);

        LinearLayout titleCol = new LinearLayout(act);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        titleCol.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        headRow.addView(titleCol);

        // 2.30.218 照稿：24sp 标题 + 11sp 单行副标
        TextView title = new TextView(act);
        title.setText("我的 GitHub");
        title.setTextSize(24f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        title.setLetterSpacing(-0.03f);
        title.setIncludeFontPadding(false);
        titleCol.addView(title);

        TextView sub = new TextView(act);
        sub.setText("令牌在本机 · 仓库、额度、Release 都在这页管");
        sub.setTextSize(11f);
        sub.setTextColor(Ui.textTertiary(act));
        sub.setPadding(0, Ui.dp(act, 4), 0, 0);
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(sub);

        // 右侧：「● 正在同步」小胶囊 + 32dp 圆刷新钮（稿里并排，胶囊是不是按钮，只报状态）
        LinearLayout headRight = new LinearLayout(act);
        headRight.setOrientation(LinearLayout.HORIZONTAL);
        headRight.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(-2, -2);
        hrlp.leftMargin = Ui.dp(act, 8);
        headRow.addView(headRight, hrlp);

        final TextView syncChip = new TextView(act);
        syncChip.setText("正在同步");
        syncChip.setTextSize(10f);
        syncChip.setSingleLine(true);
        syncChip.setIncludeFontPadding(false);
        syncChip.getPaint().setFakeBoldText(true);
        syncChip.setGravity(Gravity.CENTER);
        syncChip.setTextColor(Ui.isDark(act) ? 0xFFC5BAF3 : 0xFF5745CF);
        android.graphics.drawable.GradientDrawable sg = new android.graphics.drawable.GradientDrawable();
        sg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        sg.setCornerRadius(Ui.dp(act, 99));
        sg.setColor(Ui.isDark(act) ? 0xFF262B3A : 0xFFF4F0FB);
        sg.setStroke(Math.max(1, Ui.dp(act, 1)), Ui.isDark(act) ? 0x24FFFFFF : 0xFFE7DFF3);
        syncChip.setBackground(sg);
        syncChip.setPadding(Ui.dp(act, 8), Ui.dp(act, 3), Ui.dp(act, 8), Ui.dp(act, 3));
        headRight.addView(syncChip);

        FrameLayout refreshFab = new FrameLayout(act);
        refreshFab.setBackgroundResource(R.drawable.bg_nav_circle);   // 白色圆玻璃 #E8FFFFFF + 1dp 白边
        refreshFab.setElevation(Ui.dp(act, 2));
        LinearLayout.LayoutParams rflp = new LinearLayout.LayoutParams(Ui.dp(act, 32), Ui.dp(act, 32));
        rflp.leftMargin = Ui.dp(act, 6);
        headRight.addView(refreshFab, rflp);
        android.widget.ImageView rIcon = new android.widget.ImageView(act);
        rIcon.setImageResource(R.drawable.ic_refresh);
        rIcon.setColorFilter(Ui.col(act, R.color.ink_brand));
        FrameLayout.LayoutParams rilp = new FrameLayout.LayoutParams(Ui.dp(act, 15), Ui.dp(act, 15));
        rilp.gravity = Gravity.CENTER;
        refreshFab.addView(rIcon, rilp);
        refreshFab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (gh != null) gh.refreshNow();    // 与卡内「刷新」同一个入口（内部 800ms 节流）
            }
        });

        gh = new GithubPane(act, syncChip);
        LinearLayout.LayoutParams ghlp = new LinearLayout.LayoutParams(-1, -2);
        ghlp.topMargin = Ui.dp(act, 10);
        col.addView(gh.view(), ghlp);
        gh.refresh();
        return wrap;
    }

    /** 头像位：先铺字母色块，头像下到就换上去（圆形裁好），失败就一直用字母。 */
    private void fillAvatar(FrameLayout box, String url, String letterText) {
        fillAvatar(box, url, letterText, url);
    }

    /**
     * 头像位（带身份 key 版本）。
     *
     * cacheId 必须按「一条资源」唯一（关注页传仓库 full 名）：以前圆形头像缓存 key 只拼 url，
     * 两个仓库的 avatar 地址一旦相同（都回落到 owner.png）就会互相复用，出现 iDroid / KernelSU
     * 显示同一张图的问题。现在 key = cacheId#size，并且回调落地前再比一次 box 的 tag，
     * 迟到的回调不会贴到已经被重建 / 复用的行上。
     */
    private void fillAvatar(final FrameLayout box, String url, String letterText, final String cacheId) {
        final String id0 = TextUtils.isEmpty(cacheId) ? (url == null ? "" : url) : cacheId;
        // 2.27.0 去频闪：同一张已经贴在这个位置（字母 + 圆图两个子 View）就直接复用，
        // 以前每次重建消息/关注列表都 removeAllViews 重来一遍，图会一闪一闪。
        if (id0.equals(box.getTag()) && box.getChildCount() >= 2) return;
        box.removeAllViews();
        final String id = id0;
        box.setTag(id);
        TextView letter = new TextView(act);
        letter.setText(TextUtils.isEmpty(letterText) ? "G"
                : letterText.substring(0, 1).toUpperCase());
        letter.setTextSize(17f);
        letter.setTextColor(Color.WHITE);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(Gravity.CENTER);
        box.addView(letter, new FrameLayout.LayoutParams(-1, -1));
        if (TextUtils.isEmpty(url)) return;
        final String u = url;
        final int side = box.getLayoutParams() == null ? Ui.dp(act, 42)
                : Math.max(box.getLayoutParams().width, Ui.dp(act, 28));
        // 原图已经缓存过：同步贴圆图，不必等一次网络回调（首帧就是圆的，不会先闪方形）
        android.graphics.Bitmap hit = ImageLoader.cached(u);
        if (hit != null) {
            circleAvatar(box, ImageLoader.rounded(u, id, side), id);
            return;
        }
        ImageLoader.load(u, new ImageLoader.Callback() {
            @Override
            public void onLoaded(android.graphics.Bitmap bmp) {
                if (bmp == null) return;
                final android.graphics.Bitmap r = ImageLoader.rounded(u, id, side);
                if (r == null) return;
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        circleAvatar(box, r, id);
                    }
                });
            }
        });
    }

    /** 把圆形位图贴到头像位：裁剪圆 + ImageView 再裁一刀，双保险不会露方角。 */
    private void circleAvatar(FrameLayout box, android.graphics.Bitmap bmp, String cacheId) {
        if (bmp == null || bmp.isRecycled()) return;
        if (cacheId != null && !cacheId.equals(box.getTag())) return;
        android.widget.ImageView iv = new android.widget.ImageView(act);
        iv.setImageBitmap(bmp);
        iv.setScaleType(android.widget.ImageView.ScaleType.CENTER_CROP);
        iv.setClipToOutline(true);
        iv.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                int w = Math.max(v.getWidth(), 1), h = Math.max(v.getHeight(), 1);
                o.setOval(0, 0, w, h);
            }
        });
        box.addView(iv, new FrameLayout.LayoutParams(-1, -1));
    }


    // ---------------------------------------------------------------- 消息

    private void buildMsg() {
        msgChips.removeAllViews();
        msgChips2.removeAllViews();
        int[] n = Msgs.counts(act);
        int unread = Msgs.unread(act);
        addMsgChip(msgChips, "", "全部", n[0]);
        addMsgChip(msgChips, Msgs.OLD, "可更新", n[1]);
        addMsgChip(msgChips, Msgs.NEW, "新版本", n[2]);
        addMsgChip(msgChips2, Msgs.AUTHOR, "作者动态", n[3]);
        addMsgChip(msgChips2, Msgs.CHAT, "交流", n[5]);
        addMsgChip(msgChips2, "bot", "机器人", n[4]);

        List<Msgs.M> items = Msgs.of(act, msgFilter);
        StringBuilder sigB = new StringBuilder(msgFilter).append('|').append(items.size());
        for (int k = 0; k < Math.min(items.size(), 3); k++) sigB.append(':').append(items.get(k).id);
        String sig = sigB.toString();
        if (sig.equals(msgSig) && msgList.getChildCount() > 0) return;
        boolean msgFirst = msgSig.isEmpty();
        msgSig = sig;
        int keep = msgScroll == null ? 0 : msgScroll.getScrollY();
        msgList.removeAllViews();
        if (items.isEmpty()) {
            msgSummary.setText(n[0] == 0 ? "关注的作者发新版、或本机装的是旧版时，会在这里提醒"
                    : "这个分类下暂无消息");
            if (n[0] == 0) msgList.addView(emptyMsg());
            return;
        }
        msgSummary.setText(items.size() + " 条 · "
                + (unread > 0 ? unread + " 条没看 · " : "") + watchText());
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        // 分区与顺序：
        // ① 可更新 / 新版本 / 作者动态 —— 置顶，是「要你动手」的那一类
        // ② 交流评论 —— 别人在仓库里的讨论
        // ③ 机器人播报 —— 批量机器日志，默认折叠成一行
        boolean group = TextUtils.isEmpty(msgFilter);
        List<Msgs.M> pin = new ArrayList<>(), chat = new ArrayList<>(), bot = new ArrayList<>();
        for (Msgs.M m : items) {
            if (Msgs.BOT.equals(m.kind)) bot.add(m);
            else if (Msgs.CHAT.equals(m.kind)) chat.add(m);
            else pin.add(m);
        }
        // 置顶组里「可更新」排最前，其次新版本，最后作者动态
        java.util.Collections.sort(pin, new java.util.Comparator<Msgs.M>() {
            private int rank(Msgs.M m) {
                if (m.isOld()) return 0;
                if (Msgs.NEW.equals(m.kind)) return 1;
                return 2;
            }

            @Override
            public int compare(Msgs.M a, Msgs.M b) {
                int ra = rank(a), rb = rank(b);
                if (ra != rb) return ra - rb;
                return Long.compare(b.time, a.time);
            }
        });

        // 一次 build 只有一张卡：组头、行、分割线全塞进这个 box
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setBackground(glassCard(20f));
        box.setClipToOutline(true);
        box.setElevation(Ui.dp(act, 2));
        LinearLayout.LayoutParams boxLp = new LinearLayout.LayoutParams(-1, -2);
        boxLp.bottomMargin = Ui.dp(act, 12);
        msgList.addView(box, boxLp);

        boolean needLine = false;
        int i = 0;
        if (group && !pin.isEmpty()) {
            box.addView(msgSectionHead("要你动手 · " + pin.size()));
            needLine = false;
        }
        for (Msgs.M m : pin) {
            View r = Msgs.AUTHOR.equals(m.kind) ? authorCard(m) : msgRow(m, fmt);
            if (msgFirst && i < 6) Anim.riseIn(r, 30L * i);
            if (needLine) box.addView(msgDivider());
            box.addView(r);
            needLine = true;
            i++;
        }
        if (group && !chat.isEmpty()) {
            box.addView(msgSectionHead("交流 · " + chat.size()));
            needLine = false;
        }
        // 交流一条一张行（每条 6~8 个 View），一次全铺主线程要 200ms+。
        // 先铺最近 24 条，剩下的给一个「展开」行，点了才建。
        int chatShown = 0;
        for (Msgs.M m : chat) {
            if (!msgChatAll && chatShown >= MSG_CHAT_PAGE) break;
            View r = chatCard(m, fmt);
            if (msgFirst && i < 6) Anim.riseIn(r, 30L * i);
            if (needLine) box.addView(msgDivider());
            box.addView(r);
            needLine = true;
            i++;
            chatShown++;
        }
        if (!msgChatAll && chat.size() > MSG_CHAT_PAGE) {
            final int rest = chat.size() - MSG_CHAT_PAGE;
            TextView more = new TextView(act);
            more.setText("展开更早的 " + rest + " 条交流");
            more.setTextSize(11f);
            more.setGravity(Gravity.CENTER);
            more.setTextColor(Ui.col(act, R.color.accent));
            more.setPadding(0, Ui.dp(act, 12), 0, Ui.dp(act, 12));
            more.setBackgroundColor(0x00000000);
            more.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    msgChatAll = true;
                    msgSig = "";     // 强制重画（否则签名相同会直接 return）
                    buildMsg();
                }
            });
            box.addView(more);
        }
        if (group && !bot.isEmpty()) {
            box.addView(msgSectionHead("机器人播报 · " + bot.size()));
            needLine = false;
        }
        for (Msgs.M m : bot) {
            View r = msgRow(m, fmt);
            if (msgFirst && i < 6) Anim.riseIn(r, 30L * i);
            if (needLine) box.addView(msgDivider());
            box.addView(r);
            needLine = true;
            i++;
        }
        if (msgFirst) {
            box.setAlpha(0f);
            box.setTranslationY(Ui.dp(act, 10));
            box.animate().alpha(1f).translationY(0f).setDuration(180)
                    .setInterpolator(Motion.EASE_STANDARD).start();
        }
        if (msgScroll != null) msgScroll.scrollTo(0, keep);
    }

    /** 卡内分组头：10sp 字距 1.6，退到第三层，只做「这一段是什么」的标记。 */
    private View msgSectionHead(String text) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(10f);
        t.setLetterSpacing(0.16f);
        t.setTextColor(Ui.textHint(act));
        t.getPaint().setFakeBoldText(true);
        t.setPadding(Ui.dp(act, 14), Ui.dp(act, 12), Ui.dp(act, 14), Ui.dp(act, 8));
        return t;
    }

    /** 行间分割线：1dp，深色 8% 白 / 浅色 6% 黑。 */
    private View msgDivider() {
        View v = new View(act);
        v.setBackgroundColor(Ui.isDark(act) ? 0x14FFFFFF : 0x0F000000);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(act, 0.7f))));
        return v;
    }

    /** 分类格：两行三格等宽，选中走 accent 渐变，不写死蓝。 */
    private void addMsgChip(LinearLayout parent, final String kind, String name, int count) {
        TextView c = new TextView(act);
        c.setText(count > 0 ? name + " " + count : name);
        c.setTextSize(11f);
        c.setGravity(Gravity.CENTER);
        c.setSingleLine(true);
        c.setEllipsize(TextUtils.TruncateAt.END);
        boolean on = kind.equals(msgFilter);
        if (on) {
            int acc = Theme.accent(act);
            c.setBackground(Ui.gradient(act, 9f, Ui.alphaOver(0xFFFFFFFF, acc, 0.34f), acc));
            c.setTextColor(0xFF171210);
            c.getPaint().setFakeBoldText(true);
        } else {
            c.setBackground(Ui.chip(act, 9f));
            c.setTextColor(Ui.textSecondary(act));
        }
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(0, Ui.dp(act, 28), 1f);
        lp.rightMargin = Ui.dp(act, 6);
        c.setLayoutParams(lp);
        c.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (kind.equals(msgFilter)) return;
                msgFilter = kind;
                msgSig = "";
                buildMsg();
            }
        });
        parent.addView(c);
    }

    /** 行内小标签：9sp 描边胶囊，不填色 —— 不用红色实心块抢标题的注意力。 */
    private View tag(String text) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(9f);
        t.setTextColor(Theme.accent(act));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(act, 5));
        g.setColor(0x00000000);
        g.setStroke(Math.max(1, Ui.dp(act, 0.7f)), Ui.withAlpha(Theme.accent(act), 0x59));
        t.setBackground(g);
        t.setPadding(Ui.dp(act, 5), Ui.dp(act, 1), Ui.dp(act, 5), Ui.dp(act, 1));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.leftMargin = Ui.dp(act, 6);
        t.setLayoutParams(lp);
        return t;
    }

    /** 头像底：accent 混出不透明实色，图没到时也不是一块死蓝。 */
    private android.graphics.drawable.Drawable avatarBg() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(act, 10));
        g.setColor(Ui.alphaOver(Ui.glassFill(act), Theme.accent(act), Ui.isDark(act) ? 0.22f : 0.14f));
        g.setStroke(Math.max(1, Ui.dp(act, 0.7f)),
                Ui.withAlpha(Theme.accent(act), Ui.isDark(act) ? 0x3D : 0x2E));
        return g;
    }

    /** 列表外壳：一张玻璃卡，描边跟主题 accent 走，不写死白。 */
    private android.graphics.drawable.Drawable glassCard(float radiusDp) {
        // 2.30.204：原来液体玻璃这一支写死 0xFF171A20，不分白天黑夜 —— 浅色主题下
        // 整块消息卡变成近黑色，而正文字色跟着浅色主题走（深灰），深底压深字，看着就是一片黑。
        // 这里跟 Ui.java 里其他液体玻璃分支保持一致：白卡走白天、深卡走夜间。
        int fill = Ui.isLiquid(act)
                ? (Ui.isDark(act) ? 0xCC171A20 : 0xCCFFFFFF)
                : (Ui.isDark(act) ? 0xC21B2027 : 0xD9FFFFFF);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable(
                android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                new int[]{fill, fill});
        g.setCornerRadius(Ui.dp(act, radiusDp));
        g.setStroke(Math.max(1, Ui.dp(act, 0.7f)),
                Ui.withAlpha(Theme.accent(act), Ui.isDark(act) ? 0x1E : 0x16));
        return g;
    }

    /** 空态：虚线圈 + 一句解释，给个落点而不是一片空白。 */
    private View emptyMsg() {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER);
        box.setPadding(0, Ui.dp(act, 44), 0, Ui.dp(act, 44));

        TextView plus = new TextView(act);
        plus.setText("＋");
        plus.setTextSize(22f);
        plus.setGravity(Gravity.CENTER);
        plus.setTextColor(Ui.textHint(act));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        g.setColor(0x00000000);
        g.setStroke(Math.max(1, Ui.dp(act, 0.8f)),
                Ui.withAlpha(Theme.accent(act), Ui.isDark(act) ? 0x4D : 0x3D),
                Ui.dp(act, 4), Ui.dp(act, 5));
        plus.setBackground(g);
        box.addView(plus, new LinearLayout.LayoutParams(Ui.dp(act, 56), Ui.dp(act, 56)));

        TextView t = new TextView(act);
        t.setText("还没有消息\n关注的作者发新版会落到这里");
        t.setTextSize(11.5f);
        t.setGravity(Gravity.CENTER);
        t.setTextColor(Ui.textHint(act));
        t.setLineSpacing(Ui.dp(act, 3), 1f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, -2);
        tlp.topMargin = Ui.dp(act, 12);
        box.addView(t, tlp);
        return box;
    }

    /** 一条消息 = 卡内一行：36dp 头像 + 标题/副文 + 右上时间与未读点。 */
    private View msgRow(final Msgs.M m, SimpleDateFormat fmt) {
        final boolean bot = Msgs.BOT.equals(m.kind);
        FrameLayout row = new FrameLayout(act);
        int padH = Ui.dp(act, 14), padV = Ui.dp(act, 13);
        row.setPadding(padH, padV, padH, padV);
        Anim.press(row, 0.99f);

        // 左：头像
        Follows.Item fi = TextUtils.isEmpty(m.full) ? null : Follows.find(act, m.full);
        String av = fi == null ? "" : fi.repo().avatarUrl;
        String nm = fi == null ? "" : fi.name;
        boolean hasAv = !TextUtils.isEmpty(m.full) || m.isOld() || Msgs.AUTHOR.equals(m.kind);
        int inset = 0;
        if (hasAv) {
            FrameLayout avBox = new FrameLayout(act);
            avBox.setBackground(avatarBg());
            int side = Ui.dp(act, 36);
            row.addView(avBox, new FrameLayout.LayoutParams(side, side, Gravity.LEFT | Gravity.TOP));
            fillAvatar(avBox, av, TextUtils.isEmpty(nm) ? m.title : nm, "msg:" + m.id);
            inset = side + Ui.dp(act, 11);
        }

        // 右上：时间 + 未读点（绝对定位，永远对齐）
        LinearLayout right = new LinearLayout(act);
        right.setOrientation(LinearLayout.VERTICAL);
        right.setGravity(Gravity.RIGHT);
        row.addView(right, new FrameLayout.LayoutParams(-2, -2, Gravity.RIGHT | Gravity.TOP));
        TextView time = new TextView(act);
        time.setText(m.time > 0 ? fmt.format(new Date(m.time)) : "");
        time.setTextSize(9.5f);
        time.setTypeface(android.graphics.Typeface.MONOSPACE);
        time.setTextColor(Ui.textHint(act));
        time.setGravity(Gravity.RIGHT);
        right.addView(time);
        if (!m.read) {
            View dot = new View(act);
            android.graphics.drawable.GradientDrawable dg = new android.graphics.drawable.GradientDrawable();
            dg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dg.setColor(Theme.accent(act));
            dot.setBackground(dg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(act, 6), Ui.dp(act, 6));
            dlp.topMargin = Ui.dp(act, 6);
            dlp.gravity = Gravity.RIGHT;
            right.addView(dot, dlp);
        }

        // 右列：标题 + 副文 +（有的话）更新内容
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams clp = new FrameLayout.LayoutParams(-1, -2, Gravity.LEFT | Gravity.TOP);
        clp.leftMargin = inset;
        clp.rightMargin = Ui.dp(act, 66);   // 让位给 MM-dd HH:mm
        row.addView(col, clp);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(act);
        title.setText(bot ? Html.brief(m.title, 46) : Html.comment(m.title));
        title.setTextSize(14f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        title.setLetterSpacing(-0.005f);
        title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        if (m.isOld()) head.addView(tag("可更新"));
        else if (Msgs.NEW.equals(m.kind)) head.addView(tag("新版本"));
        col.addView(head);

        TextView where = new TextView(act);
        where.setText(bot ? Html.brief(m.text, 70) : Html.comment(m.text));
        where.setTextSize(11.5f);
        where.setTextColor(Ui.textTertiary(act));
        where.setLineSpacing(Ui.dp(act, 2), 1f);
        where.setMaxLines(bot ? 1 : 2);
        where.setEllipsize(TextUtils.TruncateAt.END);
        LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
        wlp.topMargin = Ui.dp(act, 4);
        col.addView(where, wlp);

        final TextView[] noteRef = {null};
        final TextView[] foldRef = {null};
        if (!TextUtils.isEmpty(m.note)) {
            TextView note = new TextView(act);
            note.setText(Html.plain(m.note));
            note.setTextSize(10.5f);
            note.setTextColor(Ui.textTertiary(act));
            note.setLineSpacing(Ui.dp(act, 2), 1f);
            note.setMaxLines(bot ? 300 : 2);
            note.setEllipsize(bot ? null : TextUtils.TruncateAt.END);
            if (bot) note.setVisibility(View.GONE);    // 机器人播报默认折叠成一行
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
            nlp.topMargin = Ui.dp(act, 5);
            col.addView(note, nlp);
            noteRef[0] = note;
            if (bot) {
                TextView fold = new TextView(act);
                fold.setText("展开全文 ▾");
                fold.setTextSize(10f);
                fold.setTextColor(Ui.col(act, R.color.accent));
                fold.setPadding(0, Ui.dp(act, 5), 0, 0);
                fold.getPaint().setFakeBoldText(true);
                col.addView(fold);
                foldRef[0] = fold;
            }
        }

        final boolean[] open = {false};
        View.OnClickListener foldToggle = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                open[0] = !open[0];
                if (noteRef[0] != null) {
                    if (bot) {
                        noteRef[0].setVisibility(open[0] ? View.VISIBLE : View.GONE);
                        noteRef[0].setMaxLines(300);
                        noteRef[0].setEllipsize(null);
                    } else {
                        noteRef[0].setMaxLines(open[0] ? 300 : 2);
                        noteRef[0].setEllipsize(open[0] ? null : TextUtils.TruncateAt.END);
                    }
                }
                if (foldRef[0] != null) foldRef[0].setText(open[0] ? "收起 ▴" : "展开全文 ▾");
            }
        };
        if (foldRef[0] != null) foldRef[0].setOnClickListener(foldToggle);

        row.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 点开即已读，红点跟着走
                Msgs.markRead(act, m.id);
                if (bot) {
                    foldToggle.onClick(v);
                    msgSig = "";
                    if (act instanceof MainActivity) ((MainActivity) act).refreshMsgDot();
                    return;
                }
                if (Msgs.AUTHOR.equals(m.kind)) {
                    Intent i = new Intent(act, AuthorActivity.class);
                    i.putExtra(AuthorActivity.EXTRA_LOGIN, m.installed);
                    i.putExtra(AuthorActivity.EXTRA_REPO, m.full);
                    act.startActivity(i);
                    return;
                }
                Follows.Item it = Follows.find(act, m.full);
                RepoSheet.open(act, it == null ? Repo.of(m.full, "") : it.repo(), null);
            }
        });
        return row;
    }

    /** 交流消息：左侧头像 + 昵称/时间 + 气泡正文 + 下面一行「在 #402 交流 · 仓库」。 */
    private View chatCard(final Msgs.M m, java.text.SimpleDateFormat fmt) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackgroundColor(0x00000000);           // 行在卡内，自己不再带玻璃底
        int padH = Ui.dp(act, 14), padV = Ui.dp(act, 13);
        card.setPadding(padH, padV, padH, padV);
        Anim.press(card, 0.99f);

        // 头像：先放字母块，头像下到再换，跟官方聊天列表一个观感
        FrameLayout ava = new FrameLayout(act);
        ava.setBackground(avatarBg());
        int size = Ui.dp(act, 36);          // 跟 msgRow 一致：36dp 圆角方
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(size, size);
        alp.rightMargin = Ui.dp(act, 12);
        card.addView(ava, alp);
        fillAvatar(ava, m.avatar, TextUtils.isEmpty(m.speaker) ? "G" : m.speaker, "msg:" + m.id);

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(col);

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView who = new TextView(act);
        String sender = TextUtils.isEmpty(m.speaker) ? "GitHub 用户" : m.speaker;
        // 仓库主人亲自下场时标一下「作者」，一眼看出是谁在回复
        if (m.full != null && m.speaker != null && m.full.toLowerCase().startsWith(
                m.speaker.toLowerCase() + "/")) sender = m.speaker + " · 作者";
        who.setText(sender);
        who.setTextSize(12.5f);
        who.setTextColor(Ui.textPrimary(act));
        who.getPaint().setFakeBoldText(true);
        who.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(who);

        TextView when = new TextView(act);
        when.setText(m.time > 0 ? fmt.format(new java.util.Date(m.time)) : "");
        when.setTextSize(9.5f);
        when.setTextColor(Ui.textHint(act));
        head.addView(when);
        col.addView(head);

        TextView where = new TextView(act);
        where.setText(m.title);
        where.setTextSize(9.5f);
        where.setTextColor(Ui.textTertiary(act));
        where.setPadding(0, Ui.dp(act, 2), 0, Ui.dp(act, 5));
        col.addView(where);

        TextView bubble = new TextView(act);
        // 去掉「---原始邮件---」、发件人/收件人/抄送/主题那一整段转发垃圾，只留人写的那句
        bubble.setText(Html.comment(m.text));
        bubble.setTextSize(12f);
        bubble.setTextColor(Ui.textPrimary(act));
        bubble.setLineSpacing(Ui.dp(act, 3), 1f);
        bubble.setPadding(Ui.dp(act, 10), Ui.dp(act, 8), Ui.dp(act, 10), Ui.dp(act, 8));
        bubble.setBackground(Ui.subtle(act, Ui.R_BTN));
        bubble.setMaxLines(3);                       // 最多 3 行，点一下展开全文
        bubble.setEllipsize(TextUtils.TruncateAt.END);
        final TextView[] bub = {bubble};
        final boolean[] expanded = {false};
        bubble.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                expanded[0] = !expanded[0];
                bub[0].setMaxLines(expanded[0] ? 300 : 3);
                bub[0].setEllipsize(expanded[0] ? null : TextUtils.TruncateAt.END);
            }
        });
        col.addView(bubble);

        if (!TextUtils.isEmpty(m.link)) {
            TextView open = new TextView(act);
            open.setText("查看原帖 ›");
            open.setTextSize(10f);
            open.setTextColor(Ui.col(act, R.color.accent));
            open.setPadding(0, Ui.dp(act, 5), 0, 0);
            open.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    LinkKit.copy(act, m.link);
                    android.widget.Toast.makeText(act, "原帖链接已复制", android.widget.Toast.LENGTH_SHORT).show();
                }
            });
            col.addView(open);
        }

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Follows.Item it = Follows.find(act, m.full);
                RepoSheet.open(act, Repo.of(m.full, ""), null);
                if (it != null) { /* 保留引用，避免未使用告警 */ }
            }
        });
        return card;
    }

    private View authorCard(final Msgs.M m) {
        // 作者动态：标题点开 / 收起，收起时只看一句话总结
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackgroundColor(0x00000000);           // 行在卡内，不再自己起一个框
        int padH = Ui.dp(act, 14), padV = Ui.dp(act, 13);
        card.setPadding(padH, padV, padH, padV);

        final LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(act);
        title.setText("@" + m.installed + " · 作者动态");
        title.setTextSize(15.5f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(title);
        final TextView arrow = new TextView(act);
        arrow.setText("▾");
        arrow.setTextSize(12f);
        arrow.setTextColor(Ui.textHint(act));
        head.addView(arrow);
        card.addView(head);

        TextView sub = new TextView(act);
        sub.setText(m.text);
        sub.setTextSize(12.5f);
        sub.setTextColor(Ui.textSecondary(act));
        sub.setPadding(0, Ui.dp(act, 3), 0, 0);
        card.addView(sub);

        final TextView note = new TextView(act);
        note.setText(m.note);
        note.setTextSize(10f);
        note.setTextColor(Ui.textTertiary(act));
        note.setLineSpacing(Ui.dp(act, 3), 1f);
        note.setPadding(Ui.dp(act, 9), Ui.dp(act, 7), Ui.dp(act, 9), Ui.dp(act, 7));
        note.setBackground(Ui.subtle(act, Ui.R_BTN));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
        nlp.topMargin = Ui.dp(act, 8);
        note.setVisibility(View.GONE);
        card.addView(note, nlp);

        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean show = note.getVisibility() != View.VISIBLE;
                note.setVisibility(show ? View.VISIBLE : View.GONE);
                arrow.setText(show ? "▴" : "▾");
                if (show) Anim.fadeUp(note, 0);
            }
        });
        note.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Intent i = new Intent(act, AuthorActivity.class);
                i.putExtra(AuthorActivity.EXTRA_LOGIN, m.installed);
                i.putExtra(AuthorActivity.EXTRA_REPO, m.full);
                act.startActivity(i);
            }
        });
        return card;
    }

    private String watchText() {
        // 自动检查关掉 → 「仅手动检查」；开着就按真实间隔说人话（不足 1 分钟说秒，不会出现「每 0 分钟」）
        if (!Prefs.autoCheck(act)) return "仅手动检查";
        long gap = UpdateWatch.intervalMs(act);
        if (gap <= 0) return "仅手动检查";
        return Fmt.everyGap(gap);
    }
}
