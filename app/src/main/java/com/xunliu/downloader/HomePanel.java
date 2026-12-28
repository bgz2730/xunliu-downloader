package com.xunliu.downloader;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.HorizontalScrollView;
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
    public static final int TAB_FOLLOW = 1;
    public static final int TAB_MSG = 2;
    public static final int TAB_GH = 3;

    private final Activity act;
    private final String statusBarPadKey = "sp";
    private FrameLayout host;
    private View followPane;
    private View msgPane;
    private View ghPane;
    private GithubPane gh;
    private LinearLayout followList;
    private LinearLayout followChips;
    private TextView followSummary;
    private LinearLayout msgList;
    private TextView msgSummary;
    private LinearLayout msgChips;
    private String msgFilter = "";
    private android.widget.ScrollView followScroll, msgScroll;
    private String followSig = "", msgSig = "", followDataSig = "";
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
        host.setBackgroundResource(R.drawable.bg_aurora_glass);
        host.setPadding(0, statusBar() + Ui.dp(act, 16), 0, 0);
        followPane = buildPanel(true);
        msgPane = buildPanel(false);
        msgPane.setVisibility(View.GONE);
        ghPane = buildGh();
        ghPane.setVisibility(View.GONE);
        host.addView(followPane);
        host.addView(msgPane);
        host.addView(ghPane);
        root.addView(host);
        // 导航条永远在最上面
        root.removeView(navBar);
        root.addView(navBar);
    }

    /** 系统导航栏高度（三键 48dp / 手势 24dp 左右），底部留白要加上它。 */
    private static int navInset(Activity act) {
        try {
            if (android.os.Build.VERSION.SDK_INT >= 20) {
                android.view.WindowInsets wi =
                        act.getWindow().getDecorView().getRootWindowInsets();
                if (wi != null) return wi.getSystemWindowInsetBottom();
            }
        } catch (Throwable ignored) {
        }
        return 0;
    }

    private int statusBar() {
        try {
            int id = act.getResources().getIdentifier("status_bar_height", "dimen", "android");
            return id > 0 ? act.getResources().getDimensionPixelSize(id) : Ui.dp(act, 24);
        } catch (Throwable t) {
            return Ui.dp(act, 24);
        }
    }

    private View buildPanel(final boolean follow) {
        FrameLayout wrap = new FrameLayout(act);
        wrap.setLayoutParams(new FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT));

        android.widget.ScrollView sc = new android.widget.ScrollView(act);
        sc.setFillViewport(true);
        sc.setClipToPadding(false);
        sc.setVerticalScrollBarEnabled(false);
        wrap.addView(sc, new FrameLayout.LayoutParams(-1, -1));
        if (follow) followScroll = sc; else msgScroll = sc;

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        // 底部 130dp + 系统导航栏高度，最后一条不会被悬浮导航胶囊/搜索圆钮压住
        col.setPadding(Ui.dp(act, 20), Ui.dp(act, 8), Ui.dp(act, 20),
                Ui.dp(act, follow ? 130 : 140) + navInset(act));
        sc.addView(col, new android.widget.ScrollView.LayoutParams(-1, -2));

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        col.addView(head, new LinearLayout.LayoutParams(-1, -2));

        TextView title = new TextView(act);
        title.setText(follow ? "我的关注" : "消息");
        title.setTextSize(26f);   // 26sp Bold #142634
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(title);

        TextView check = new TextView(act);
        check.setText(follow ? "检查更新" : "检查");
        check.setTextSize(13f);
        check.setTextColor(Ui.col(act, R.color.accent_dark));
        check.setGravity(Gravity.CENTER);
        check.setMinWidth(Ui.dp(act, 86));
        check.setPadding(Ui.dp(act, 14), 0, Ui.dp(act, 14), 0);
        // 浅玻璃胶囊：#CCFFFFFF + 1dp #66FFFFFF 边 + 999dp，文字 #2563EB 13sp Bold
        check.setBackgroundResource(R.drawable.bg_pill_glass_blue);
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
                                rebuild();
                                Tip.show(act, error != null ? "检查出错：" + error
                                        : (updates > 0 ? "检查完成，新增 " + updates + " 条"
                                        : "检查完成，暂无更新"), error != null);
                            }
                        });
                    }
                });
            }
        });
        head.addView(check, new LinearLayout.LayoutParams(-2, Ui.dp(act, 34)));   // 胶囊固定 34dp 高

        if (!follow) {
            // 与「检查」同高同底：13sp Bold、34dp、同一张半透明白玻璃胶囊，只是文字色是深灰
            TextView clear = new TextView(act);
            clear.setText("清空");
            clear.setTextSize(13f);
            clear.getPaint().setFakeBoldText(true);
            clear.setTextColor(0xFF475467);
            clear.setGravity(Gravity.CENTER);
            clear.setPadding(Ui.dp(act, 14), 0, Ui.dp(act, 14), 0);
            clear.setBackgroundResource(R.drawable.bg_pill_glass_blue);
            LinearLayout.LayoutParams clrp = new LinearLayout.LayoutParams(-2, Ui.dp(act, 34));
            clrp.leftMargin = Ui.dp(act, 8);
            clear.setLayoutParams(clrp);
            clear.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (Msgs.of(act, "").isEmpty()) {
                        Tip.show(act, "消息列表已经是空的");
                        return;
                    }
                    MenuSheet.confirm(act, "清空消息列表？",
                            "会删掉全部消息和未读红点，关注列表和已装记录不受影响。",
                            "清空", new Runnable() {
                                @Override
                                public void run() {
                                    Msgs.clear(act);
                                    buildMsg();
                                }
                            }, "取消", null);
                }
            });
            head.addView(clear);
        }

        TextView sum = new TextView(act);
        sum.setTextSize(12.5f);
        sum.setTextColor(Ui.col(act, R.color.muted));
        sum.setSingleLine(true);
        sum.setEllipsize(TextUtils.TruncateAt.END);
        sum.setPadding(0, Ui.dp(act, 6), 0, Ui.dp(act, 14));   // 标题↔副标题 6dp，副标题↔chips 14dp
        sum.setLineSpacing(Ui.dp(act, 3), 1f);
        col.addView(sum);

        LinearLayout chips = new LinearLayout(act);
        chips.setOrientation(LinearLayout.HORIZONTAL);
        HorizontalScrollView chipScroll = new HorizontalScrollView(act);
        chipScroll.setHorizontalScrollBarEnabled(false);
        chipScroll.addView(chips);
        col.addView(chipScroll, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout list = new LinearLayout(act);
        list.setOrientation(LinearLayout.VERTICAL);
        if (follow) {
            // 一张大玻璃卡：#CCFFFFFF / 24dp / 1dp #66FFFFFF 边，卡内 4dp 18dp，行透明 + 卡内细线
            list.setBackgroundResource(R.drawable.bg_glass_card);
            list.setPadding(Ui.dp(act, 18), Ui.dp(act, 8), Ui.dp(act, 18), Ui.dp(act, 8));
            list.setElevation(Ui.dp(act, 4));
            list.setClipToPadding(false);
            LinearLayout.LayoutParams llp = new LinearLayout.LayoutParams(-1, -2);
            llp.topMargin = Ui.dp(act, 14);        // chips → 列表卡 14dp
            list.setLayoutParams(llp);
        } else {
            list.setPadding(0, Ui.dp(act, 10), 0, 0);
        }
        col.addView(list);

        if (follow) {
            followSummary = sum;
            followList = list;
            followChips = chips;
        } else {
            msgSummary = sum;
            msgList = list;
            msgChips = chips;
        }
        return wrap;
    }

    // ---------------------------------------------------------------- 切换

    public int tab() {
        return tab;
    }

    public boolean isOpen() {
        return tab != TAB_STORE;
    }

    public void show(int which) {
        int prev = tab;
        tab = which;
        // 关注 / 消息 / GitHub 三个面板是「同一层级的兄弟视图」，切换用 Fade Through：
        // 旧的 alpha 1→0 + scale 1→0.98（35% 时长），新的 alpha 0→1 + scale 0.98→1（65% 时长），
        // 总 220ms、FastOutSlowIn。以前是直接 setVisibility 硬切，看起来像「闪一下」。
        View prevPane = paneOf(prev);
        View nextPane = paneOf(which);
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
            Motion.fadeIn(host, Motion.D_TAB, "tab");
            if (nextPane != null && nextPane != host) nextPane.setVisibility(View.VISIBLE);
        } else if (prevPane != null && prevPane != nextPane) {
            // Tab 之间只淡入：旧面板立即 GONE（同屏只留一层），alpha 动画不重新栅格化
            prevPane.setVisibility(View.GONE);
            prevPane.setAlpha(1f);
            prevPane.setScaleX(1f);
            prevPane.setScaleY(1f);
            Motion.fadeIn(nextPane, Motion.D_TAB, "tab");
        } else if (nextPane != null && nextPane.getVisibility() != View.VISIBLE) {
            Motion.fadeIn(nextPane, Motion.D_TAB, "tab");
        }
        // fadeThrough 自己会处理 alpha/scale；这里只保证「非目标面板一定不可见」
        if (followPane != nextPane) followPane.setVisibility(View.GONE);
        if (msgPane != nextPane) msgPane.setVisibility(View.GONE);
        if (ghPane != nextPane) ghPane.setVisibility(View.GONE);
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
                if (which == TAB_FOLLOW) refreshIfChanged();   // 数据没变就什么都不做（不白跑检测/排序）
                else rebuild();
            }
        };
        host.postDelayed(pendingBuild, Motion.D_TAB);
    }

    /** 面板 → 视图的映射（没建出来的返回 null）。 */
    private View paneOf(int which) {
        if (which == TAB_FOLLOW) return followPane;
        if (which == TAB_MSG) return msgPane;
        if (which == TAB_GH) return ghPane;
        return null;
    }

    public void close() {
        tab = TAB_STORE;
        if (host.getVisibility() == View.VISIBLE) {
            // 收起用 Fade Through 的反向：整层 alpha 1→0 + scale 1→0.98，220ms（不再用 160ms 的硬淡出）
            Motion.fadeThrough(host, null, Motion.D_EXIT, "tab");
            host.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (tab == TAB_STORE && host.getVisibility() != View.VISIBLE) host.setVisibility(View.GONE);
                }
            }, Motion.D_EXIT + 20);
        }
    }

    public void rebuild() {
        if (tab == TAB_FOLLOW) buildFollow();
        else if (tab == TAB_MSG) buildMsg();
    }

    /**
     * 只比「关注数据本身」的签名（不跑 Detect、不排序），用来判断值不值得重建列表。
     * 角标刷新、15 秒轮询都会调 refreshIfChanged()，数据没变就什么都不做。
     */
    private String dataSignature(List<Follows.Item> items) {
        StringBuilder sb = new StringBuilder(items.size() + "|");
        for (Follows.Item it : items) {
            sb.append(it.full).append(':').append(it.tag).append(':')
                    .append(it.kind).append(':').append(it.latestTag).append(';');
        }
        return sb.toString();
    }

    /**
     * 轻量刷新：数据没变就直接返回（不检测、不排序、不动视图）。
     * 以前角标每更新一次就 panel.rebuild() → buildFollow() → 全量检测 + 排序，
     * 这就是「点一下角标就卡半秒」。
     */
    public void refreshIfChanged() {
        if (!isOpen()) return;
        if (tab == TAB_FOLLOW) {
            String now = dataSignature(Follows.all(act));
            if (!now.equals(followDataSig)) buildFollow();
        } else if (tab == TAB_MSG) {
            buildMsg();
        }
    }

    private String followSignature(List<FRow> rows) {
        StringBuilder sb = new StringBuilder(rows.size() + "|");
        for (FRow row : rows) {
            Follows.Item it = row.it;
            sb.append(it.full).append(':').append(it.tag).append(':')
                    .append(it.kind).append(':').append(it.latestTag).append(';');
        }
        return sb.toString();
    }

    /** GitHub：同样是页内一层，功能跟官方那个「我的」对齐（看账号、管令牌、翻仓库）。 */
    private View buildGh() {
        // GitHub 面板：滚到底再回来不用重来

        FrameLayout wrap = new FrameLayout(act);
        wrap.setLayoutParams(new FrameLayout.LayoutParams(-1, -1));
        android.widget.ScrollView sc = new android.widget.ScrollView(act);
        sc.setFillViewport(true);
        sc.setClipToPadding(false);
        sc.setVerticalScrollBarEnabled(false);
        wrap.addView(sc, new FrameLayout.LayoutParams(-1, -1));

        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        // 底部 140dp + 系统导航栏 inset：最后一张卡不会被悬浮导航/搜索圆钮压住
        col.setPadding(Ui.dp(act, 20), Ui.dp(act, 24), Ui.dp(act, 20),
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

        TextView title = new TextView(act);
        title.setText("我的 GitHub");
        title.setTextSize(26f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        titleCol.addView(title);

        TextView sub = new TextView(act);
        sub.setText("令牌在软件内就能拿 · 账号、仓库、额度都在这一页");
        sub.setTextSize(12.5f);
        sub.setTextColor(Ui.textTertiary(act));
        sub.setPadding(0, Ui.dp(act, 4), 0, Ui.dp(act, 12));
        sub.setSingleLine(true);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        titleCol.addView(sub);

        FrameLayout refreshFab = new FrameLayout(act);
        refreshFab.setBackgroundResource(R.drawable.bg_nav_circle);   // 白色圆玻璃 #E8FFFFFF + 1dp 白边
        refreshFab.setElevation(Ui.dp(act, 2));
        LinearLayout.LayoutParams rflp = new LinearLayout.LayoutParams(Ui.dp(act, 44), Ui.dp(act, 44));
        rflp.leftMargin = Ui.dp(act, 12);
        headRow.addView(refreshFab, rflp);
        android.widget.ImageView rIcon = new android.widget.ImageView(act);
        rIcon.setImageResource(R.drawable.ic_refresh);
        rIcon.setColorFilter(Ui.col(act, R.color.ink_brand));
        FrameLayout.LayoutParams rilp = new FrameLayout.LayoutParams(Ui.dp(act, 19), Ui.dp(act, 19));
        rilp.gravity = Gravity.CENTER;
        refreshFab.addView(rIcon, rilp);
        refreshFab.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (gh != null) gh.refreshNow();    // 与卡内「刷新」同一个入口（内部 800ms 节流）
            }
        });

        gh = new GithubPane(act);
        col.addView(gh.view());
        gh.refresh();
        return wrap;
    }

    // ---------------------------------------------------------------- 关注

    private void buildFollowChips(LinearLayout chips) {
        chips.removeAllViews();
        String[] kinds = {"全部", "APK", "IPA"};
        for (final String k : kinds) {
            TextView c = new TextView(act);
            c.setText(k);
            c.setTextSize(12f);
            c.setGravity(Gravity.CENTER);
            c.setMinHeight(Ui.dp(act, 32));
            c.setPadding(Ui.dp(act, 16), Ui.dp(act, 7), Ui.dp(act, 16), Ui.dp(act, 7));
            boolean on = k.equals(followKind);
            // 选中 #3B7BF6 白字；未选 #A8FFFFFF 半透明白 + #31465A 文字；999dp
            c.setBackground(on ? Ui.solid(act, 999f, 0xFF3B7BF6) : Ui.solid(act, 999f, 0xA8FFFFFF));
            c.setTextColor(on ? Color.WHITE : 0xFF31465A);
            if (on) c.getPaint().setFakeBoldText(true);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
            lp.rightMargin = Ui.dp(act, 7);
            c.setLayoutParams(lp);
            c.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    followKind = k;
                    buildFollow();
                }
            });
            chips.addView(c);
        }
    }

    private String followKind = "全部";

    /**
     * 关注列表的一行：把「是否可更新 / 检测结果」在排序之前算一次并缓存。
     *
     * 以前 Comparator 里直接调 canUp() → Detect.of()，一次排序要比 O(n log n) 次，
     * 每次都走 getPackageInfo（IPC）和 norm（正则编译），日志里出现 661/687ms 的单条消息。
     * 现在排序只比字段。
     */
    private static final class FRow {
        final Follows.Item it;
        final boolean ios;
        final Detect.Result det;
        final boolean up;

        FRow(Follows.Item it, boolean ios, Detect.Result det, boolean up) {
            this.it = it;
            this.ios = ios;
            this.det = det;
            this.up = up;
        }
    }

    private void buildFollow() {
        buildFollowChips(followChips);
        List<Follows.Item> items = new ArrayList<>(Follows.all(act));
        boolean hideIns = Prefs.followHideInstalled(act);
        followDataSig = dataSignature(items);
        List<FRow> rows = new ArrayList<>();
        int ins = 0, upd = 0;
        // ① 先逐项检测一次（每项只一次 IPC/匹配），结果留在 row 里
        for (Follows.Item it : items) {
            if (!"全部".equals(followKind) && !followKindOf(it).equals(followKind)) continue;
            boolean ios = "IPA".equals(followKindOf(it));
            String remote = Ver.strip(it.remote());
            Detect.Result det = ios ? null : Detect.of(act, it.repo(), it, remote);
            if (hideIns && !ios && det != null && det.exists()) continue;
            boolean up = ios
                    ? (!TextUtils.isEmpty(remote) && !TextUtils.isEmpty(it.tag) && Ver.cmp(remote, it.tag) > 0)
                    : (det != null && det.exists() && !TextUtils.isEmpty(remote) && Ver.cmp(remote, det.ver) > 0);
            if (up) upd++;
            else if (det != null && det.exists()) ins++;
            rows.add(new FRow(it, ios, det, up));
        }
        // ② 排序只比字段，不再调用 canUp/Detect
        if (Prefs.followFirstUpdate(act)) {
            java.util.Collections.sort(rows, new java.util.Comparator<FRow>() {
                @Override
                public int compare(FRow a, FRow b) {
                    if (a.up != b.up) return a.up ? -1 : 1;
                    return Long.compare(b.it.ts, a.it.ts);
                }
            });
        }
        if (rows.isEmpty()) {
            followSummary.setText("还没有关注资源 · 在资源详情里点「关注」即可");
            return;
        }
        // 先比内容再重建：以前是先清空再比签名，getChildCount() 永远是 0，
        // 每 15 秒轮询都整页重建一次，开着「界面动效」就一直在跳。
        String sig = followSignature(rows);
        if (sig.equals(followSig) && followList.getChildCount() > 0) {
            followSummary.setText(followHead(rows.size(), upd));
            return;
        }
        boolean firstPaint = followSig.isEmpty();
        followSig = sig;
        int keep = followScroll == null ? 0 : followScroll.getScrollY();
        followList.removeAllViews();
        followSummary.setText(followHead(rows.size(), upd));
        int i = 0;
        for (FRow r : rows) {
            View v = followRow(r);
            // 只有第一次铺列表播进场；之后内容变了直接换，不加动画，避免「一直在动」
            if (firstPaint && i < 8) Anim.riseIn(v, 30L * i);
            if (i > 0) followList.addView(divider());
            followList.addView(v);
            i++;
        }
        if (followScroll != null) followScroll.scrollTo(0, keep);
    }

    /** 副标题一行：N 个关注 · M 个可更新 · 每 6 小时自动检查（不再有第二行「盯着 xxx」）。 */
    private String followHead(int total, int upd) {
        return total + " 个关注 · " + upd + " 个可更新 · " + watchText();
    }

    /** 玻璃卡内的行分割线：1dp #33B4C6D7（不是每条独立卡片，也没有大间距）。 */
    private View divider() {
        View v = new View(act);
        v.setBackgroundColor(0x33B4C6D7);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Ui.dp(act, 1)));
        return v;
    }

    /** 本机装的比远端旧 → 可更新。 */
    private boolean canUp(Follows.Item it) {
        String remote = Ver.strip(it.remote());
        if (TextUtils.isEmpty(remote)) return false;
        if ("IPA".equals(followKindOf(it))) {
            return !TextUtils.isEmpty(it.tag) && Ver.cmp(remote, it.tag) > 0;
        }
        Detect.Result d = Detect.of(act, it.repo(), it, remote);
        return d.exists() && Ver.cmp(remote, d.ver) > 0;
    }

    private String followKindOf(Follows.Item it) {
        String k = it.kind == null ? "" : it.kind;
        return k.isEmpty() ? "全部" : k;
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
        box.removeAllViews();
        final String id = TextUtils.isEmpty(cacheId) ? (url == null ? "" : url) : cacheId;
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

    private View followRow(final FRow row) {
        final Follows.Item it = row.it;
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setBackgroundColor(0x00000000);          // 行透明：玻璃底在整张列表卡上
        card.setPadding(0, Ui.dp(act, 14), 0, Ui.dp(act, 14));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = 0;
        card.setLayoutParams(clp);
        card.setClickable(true);
        Anim.press(card, 0.98f);

        FrameLayout icon = new FrameLayout(act);
        int side = Ui.dp(act, 46);                     // 头像统一 46dp 正圆
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
        ilp.rightMargin = Ui.dp(act, 12);
        icon.setLayoutParams(ilp);
        int[] cs = it.repo().colors();
        icon.setBackground(Ui.gradient(act, 999f, cs[0], cs[1]));
        fillAvatar(icon, it.repo().avatarUrl, it.name, "follow:" + it.full);
        // 长按整条：复制这个资源的仓库链接
        card.setOnLongClickListener(new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                LinkKit.copy(act, "https://github.com/" + it.full);
                return true;
            }
        });
        card.addView(icon);

        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        TextView name = new TextView(act);
        name.setText(it.name);
        name.setTextSize(15f);
        name.setTextColor(Ui.col(act, R.color.ink_card));   // #111827
        name.getPaint().setFakeBoldText(true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);

        String kind = followKindOf(it);
        boolean ios = row.ios;
        Detect.Result det = row.det == null ? new Detect.Result() : row.det;
        String remote = Ver.strip(it.remote());
        boolean canUpdate = row.up;
        boolean iosNewer = ios && !TextUtils.isEmpty(remote) && !TextUtils.isEmpty(it.tag)
                && Ver.cmp(remote, it.tag) > 0;
        LocalPacks.Pack pack = ios ? null : LocalPacks.find(act, it.name, it.full);
        boolean packUpdate = pack != null && !det.exists() && !TextUtils.isEmpty(remote)
                && Ver.cmp(remote, pack.ver) > 0;

        TextView meta = new TextView(act);
        StringBuilder sb = new StringBuilder();
        // 版本号一律走 Ver.show：vv3.3.2 → v3.3.2；1000004 → 构建 1000004；beta 不会变成 vbeta。
        // 只留一行「本机 vX · 最新 vY」；本机 >= 最新时写「已是最新」，绝不出现「本机 v2.19.0 · 最新 v2.18.4」。
        if (ios) {
            sb.append("iOS 包");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 ").append(Ver.show(remote, "?"));
        } else if (det.exists()) {
            sb.append("本机 ").append(Ver.show(det.ver, "?"));
            if (canUpdate) sb.append(" · 最新 ").append(Ver.show(remote, "?"));
            else sb.append(" · 已是最新");
        } else if (pack != null) {
            sb.append("本地包 ").append(Ver.show(pack.ver, "?"));
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 ").append(Ver.show(remote, "?"));
        } else {
            sb.append("本机未装");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 ").append(Ver.show(remote, "?"));
        }
        meta.setText(sb.toString());
        meta.setTextSize(12f);
        meta.setTextColor(Ui.col(act, R.color.muted));
        meta.setPadding(0, Ui.dp(act, 3), 0, 0);
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(meta);
        card.addView(texts);

        TextView tag = new TextView(act);
        tag.setPadding(Ui.dp(act, 10), Ui.dp(act, 5), Ui.dp(act, 10), Ui.dp(act, 5));
        tag.setTextSize(11f);
        tag.setSingleLine(true);
        int badgeColor, badgeFill;
        boolean bold = false;
        if (canUpdate) {
            tag.setText("可更新");
            badgeColor = 0xFF16803C;
            badgeFill = Ui.isDark(act) ? 0x2A16A34A : 0xFFE7F7EE;   // 浅绿底 + 绿字，不用饱和大绿
            bold = true;
        } else if (packUpdate) {
            tag.setText("本地包可更新");
            badgeColor = 0xFFB45309;
            badgeFill = Ui.isDark(act) ? 0x2AF59E0B : 0xFFFFF4E5;
            bold = true;
        } else if (iosNewer) {
            tag.setText("有新版本");
            badgeColor = 0xFF2563EB;
            badgeFill = Ui.isDark(act) ? 0x2A2563EB : 0xFFEAF2FF;
            bold = true;
        } else if (det.exists() || ios) {
            tag.setText("已安装");
            badgeColor = 0xFF667085;
            badgeFill = Ui.isDark(act) ? 0x2A98A2B3 : 0xFFEEF2F6;
        } else {
            tag.setText("可下载");
            badgeColor = 0xFF667085;
            badgeFill = Ui.isDark(act) ? 0x2A98A2B3 : 0xFFEEF2F6;
        }
        tag.setTextColor(badgeColor);
        tag.setBackground(Ui.solid(act, 999f, badgeFill));
        if (bold) tag.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
        tlp.leftMargin = Ui.dp(act, 10);
        card.addView(tag, tlp);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                RepoSheet.open(act, it.repo(), null);
            }
        });
        return card;
    }

    // ---------------------------------------------------------------- 消息

    private void buildMsg() {
        msgChips.removeAllViews();
        int[] n = Msgs.counts(act);
        addMsgChip("", "全部", n[0]);
        addMsgChip(Msgs.OLD, "可更新", n[1]);
        addMsgChip(Msgs.NEW, "新版本", n[2]);
        addMsgChip(Msgs.AUTHOR, "作者动态", n[3]);
        addMsgChip(Msgs.CHAT, "交流", n.length > 5 ? n[5] : 0);
        addMsgChip("bot", "机器人", n[4]);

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
            return;
        }
        msgSummary.setText(items.size() + " 条 · " + watchText());
        SimpleDateFormat fmt = new SimpleDateFormat("MM-dd HH:mm", Locale.US);
        // 分区与顺序（对齐预览稿）：
        // ① 可更新 / 新版本 / 作者动态 —— 置顶，是「要你动手」的那一类
        // ② 交流评论 —— 别人在仓库里的讨论
        // ③ 机器人播报 —— 批量机器日志，默认折叠成一行
        // 选了具体分类 chip 时不平铺分组标题，只出这一类。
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
        int i = 0;
        if (group && !pin.isEmpty()) {
            msgList.addView(msgSectionHead("作者发布 / 可更新"));
            i = 0;
        }
        for (Msgs.M m : pin) {
            View r = Msgs.AUTHOR.equals(m.kind) ? authorCard(m) : msgRow(m, fmt);
            if (msgFirst && i < 6) Anim.riseIn(r, 30L * i);
            msgList.addView(r);
            i++;
        }
        if (group && !chat.isEmpty()) msgList.addView(msgSectionHead("交流评论"));
        // 交流一条一张卡（每条 6~8 个 View），一次全铺出来主线程要 200ms+（日志 233ms 那条）。
        // 先铺最近 24 条，剩下的给一个「展开」行，点了才建——同一个页面重复打开也是复用同一份列表。
        int chatShown = 0;
        for (Msgs.M m : chat) {
            if (!msgChatAll && chatShown >= MSG_CHAT_PAGE) break;
            View r = chatCard(m, fmt);
            if (msgFirst && i < 6) Anim.riseIn(r, 30L * i);
            msgList.addView(r);
            i++;
            chatShown++;
        }
        if (!msgChatAll && chat.size() > MSG_CHAT_PAGE) {
            final int rest = chat.size() - MSG_CHAT_PAGE;
            TextView more = new TextView(act);
            more.setText("展开更早的 " + rest + " 条交流");
            more.setTextSize(12f);
            more.setGravity(Gravity.CENTER);
            more.setTextColor(Ui.col(act, R.color.accent_dark));
            more.setPadding(0, Ui.dp(act, 12), 0, Ui.dp(act, 12));
            more.setBackground(Ui.subtle(act, 14f));
            more.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    msgChatAll = true;
                    msgSig = "";     // 强制重画（否则签名相同会直接 return）
                    buildMsg();
                }
            });
            msgList.addView(more);
        }
        if (group && !bot.isEmpty()) msgList.addView(msgSectionHead("机器人播报（已折叠）"));
        for (Msgs.M m : bot) {
            View r = msgRow(m, fmt);
            if (msgFirst && i < 6) Anim.riseIn(r, 30L * i);
            msgList.addView(r);
            i++;
        }
        if (msgScroll != null) msgScroll.scrollTo(0, keep);
    }

    /** 分区小标题：12sp #8A94A6，只有「全部」视图才出现，复用同一套间距。 */
    private View msgSectionHead(String text) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(12f);
        t.setTextColor(Ui.textSoft(act));
        t.setPadding(Ui.dp(act, 2), Ui.dp(act, 6), 0, Ui.dp(act, 8));
        return t;
    }

    private void addMsgChip(final String kind, String name, int count) {
        TextView c = new TextView(act);
        c.setText(count > 0 ? name + " " + count : name);
        c.setTextSize(11.5f);
        c.setGravity(Gravity.CENTER);
        c.setPadding(Ui.dp(act, 12), Ui.dp(act, 6), Ui.dp(act, 12), Ui.dp(act, 6));
        boolean on = kind.equals(msgFilter);
        c.setBackground(on ? Ui.gradient(act, 999f, 0xFF5B93F8, 0xFF3B7BF6) : Ui.chip(act, 999f));
        c.setTextColor(on ? Color.WHITE : Ui.textSecondary(act));
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-2, -2);
        lp.rightMargin = Ui.dp(act, 7);
        c.setLayoutParams(lp);
        c.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (kind.equals(msgFilter)) return;
                msgFilter = kind;
                buildMsg();
            }
        });
        msgChips.addView(c);
    }

    private View msgRow(final Msgs.M m, SimpleDateFormat fmt) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(Ui.auroraCard(act, 24f));   // #CCFFFFFF / 1dp #66FFFFFF / 24dp
        card.setElevation(Ui.dp(act, 3));
        int pad = Ui.dp(act, 11);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = Ui.dp(act, 12);
        card.setLayoutParams(clp);
        Anim.press(card, 0.985f);

        LinearLayout top = new LinearLayout(act);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);
        Follows.Item fi = TextUtils.isEmpty(m.full) ? null : Follows.find(act, m.full);
        String av = fi == null ? "" : fi.repo().avatarUrl;
        String nm = fi == null ? "" : fi.name;
        if (!TextUtils.isEmpty(m.full) || m.isOld() || Msgs.AUTHOR.equals(m.kind)) {
            FrameLayout avBox = new FrameLayout(act);
            int side = Ui.dp(act, 44);      // 头像统一 44dp 正圆
            LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(side, side);
            alp.rightMargin = Ui.dp(act, 12);
            avBox.setLayoutParams(alp);
            avBox.setBackground(Ui.gradient(act, 999f, 0xFF5B93F8, 0xFF3B7BF6));
            fillAvatar(avBox, av, TextUtils.isEmpty(nm) ? m.title : nm, "msg:" + m.id);
            top.addView(avBox);
        }

        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        TextView title = new TextView(act);
        title.setText(Msgs.BOT.equals(m.kind)
                ? Html.brief(m.title, 46) : Html.comment(m.title));   // 标题里也可能带标签，先洗掉
        title.setTextSize(14.5f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        title.setMaxLines(2);
        title.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        head.addView(title);

        if (m.isOld()) {
            TextView star = new TextView(act);
            star.setText("重点关注");
            star.setTextSize(9f);
            star.setPadding(Ui.dp(act, 6), Ui.dp(act, 2), Ui.dp(act, 6), Ui.dp(act, 2));
            star.setBackground(Ui.gradient(act, 7f, 0xFFFF7A6B, 0xFFE8443A));
            star.setTextColor(Color.WHITE);
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
            slp.leftMargin = Ui.dp(act, 6);
            head.addView(star, slp);
        }
        top.addView(head, new LinearLayout.LayoutParams(0, -2, 1f));
        card.addView(top);

        LinearLayout meta = new LinearLayout(act);
        meta.setOrientation(LinearLayout.HORIZONTAL);
        meta.setPadding(Ui.dp(act, 37), 0, 0, 0);
        meta.setPadding(0, Ui.dp(act, 4), 0, 0);
        TextView body = new TextView(act);
        // 机器人的大段英文日志压成一句话；普通消息最多 2 行，超出省略（点卡片看详情）
        body.setText(Msgs.BOT.equals(m.kind) ? Html.brief(m.text, 70) : Html.comment(m.text));
        body.setTextSize(12f);
        body.setMaxLines(Msgs.BOT.equals(m.kind) ? 1 : 2);
        body.setEllipsize(TextUtils.TruncateAt.END);
        body.setTextColor(Ui.textSecondary(act));
        body.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        meta.addView(body);
        TextView time = new TextView(act);
        time.setText(m.time > 0 ? fmt.format(new Date(m.time)) : "");
        time.setTextSize(9.5f);
        time.setTextColor(Ui.textHint(act));
        meta.addView(time);
        card.addView(meta);

        final boolean bot = Msgs.BOT.equals(m.kind);
        final TextView[] noteRef = new TextView[1];
        final TextView[] foldRef = new TextView[1];
        if (!TextUtils.isEmpty(m.note)) {
            TextView note = new TextView(act);
            note.setText(Html.plain(m.note));
            note.setTextSize(10f);
            note.setTextColor(Ui.textTertiary(act));
            note.setLineSpacing(Ui.dp(act, 3), 1f);
            // 机器人播报默认只露 3 行（一屏能多放几条别的消息），点一下再看全文
            note.setMaxLines(3);                       // 普通消息正文最多 3 行，超出省略
            note.setEllipsize(TextUtils.TruncateAt.END);
            if (bot) note.setVisibility(View.GONE);    // 机器人播报默认折叠成一行
            note.setPadding(Ui.dp(act, 9), Ui.dp(act, 7), Ui.dp(act, 9), Ui.dp(act, 7));
            note.setBackground(Ui.subtle(act, 12f));
            LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(-1, -2);
            nlp.topMargin = Ui.dp(act, 8);
            card.addView(note, nlp);
            noteRef[0] = note;
            if (bot) {
                TextView fold = new TextView(act);
                fold.setText("展开全文 ▾");
                fold.setTextSize(10f);
                fold.setTextColor(Ui.col(act, R.color.accent));
                fold.setPadding(0, Ui.dp(act, 5), 0, 0);
                fold.getPaint().setFakeBoldText(true);
                card.addView(fold);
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
                        noteRef[0].setMaxLines(open[0] ? 300 : 3);
                        noteRef[0].setEllipsize(open[0] ? null : TextUtils.TruncateAt.END);
                    }
                }
                if (foldRef[0] != null) foldRef[0].setText(open[0] ? "收起 ▴" : "展开全文 ▾");
            }
        };
        if (foldRef[0] != null) foldRef[0].setOnClickListener(foldToggle);
        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (Msgs.BOT.equals(m.kind)) {
                    foldToggle.onClick(v);      // 机器人播报：整卡点击＝展开/收起，不再什么都不做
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
        return card;
    }

    /** 交流消息：左侧头像 + 昵称/时间 + 气泡正文 + 下面一行「在 #402 交流 · 仓库」。 */
    private View chatCard(final Msgs.M m, java.text.SimpleDateFormat fmt) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setBackground(Ui.auroraCard(act, 24f));   // #CCFFFFFF / 1px 白边 / 24dp
        card.setElevation(Ui.dp(act, 3));
        int pad = Ui.dp(act, 12);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = Ui.dp(act, 12);
        card.setLayoutParams(clp);
        Anim.press(card, 0.99f);

        // 头像：先放字母块，头像下到再换，跟官方聊天列表一个观感
        FrameLayout ava = new FrameLayout(act);
        int size = Ui.dp(act, 44);          // 头像统一 44dp 正圆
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
        bubble.setBackground(Ui.subtle(act, 12f));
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
        card.setBackground(Ui.auroraCard(act, 24f));
        card.setElevation(Ui.dp(act, 3));
        int pad = Ui.dp(act, 13);
        card.setPadding(pad, pad, pad, pad);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = Ui.dp(act, 12);
        card.setLayoutParams(clp);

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
        note.setBackground(Ui.subtle(act, 12f));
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
