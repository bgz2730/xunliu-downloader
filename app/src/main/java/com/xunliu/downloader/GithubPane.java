package com.xunliu.downloader;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Color;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import org.json.JSONArray;
import org.json.JSONObject;

/**
 * 「我的 GitHub」页内面板：柔光玻璃卡片 + 官方那套功能（看自己、管令牌、翻仓库）。
 * 令牌在软件内拿：开内置网页登录 GitHub 生成，回来点一下就存好，不跳浏览器。
 */
final class GithubPane {

    private final Activity act;
    private final LinearLayout col;
    private LinearLayout repoBox;
    private TextView accountState;
    private TextView tokenState;
    /** 顶部统计：@login · 公开仓库 N 个 · 关注者 M 个。N 用列表实际条数，避免「2 个」却列了 3 个。 */
    private String statLogin = "";
    private int statRepos = -1;
    private int statFollowers = -1;
    /** 2.30.341：/user 的 public_repos + total_private_repos；顶部「仓库」格优先用它，不再只显示列表条数。 */
    private int accountRepos = -1;
    /** 额度条比例（0~1）；布局没就绪先存着，等 track 量出宽再画。 */
    private float quotaRatio = 0f;
    /** 2.30.344：额度格里的真实数字（剩余 / 标签 / 下面那行已用·重置明细）。 */
    private TextView quotaNum;
    private TextView quotaLabel;
    private TextView quotaDetail;
    /** 2.30.345：上一次画过的额度指纹（limit|remain|used|reset），没变就不重画，切页回来不闪。 */
    private String quotaKey = "";
    /** 2.30.345：上一次发 /rate_limit 的时刻，6 秒内不重复请求。 */
    private long quotaFetchAt = 0;
    /** 仓库列表一次渲染多少条，底部「显示更多」每次 +40。 */
    private int repoLimit = 20;
    /** 台账三格里的数字（仓库 / 关注者），还没读到就显示「—」。 */
    private TextView statRepoNum;
    private TextView statFanNum;
    private ImageView avatar;
    /** 未登录才显示「在软件内获取令牌 / 粘贴令牌」这一行；登录后收进「更多」。 */
    private LinearLayout tokenRow;
    /** 仓库列表容器（整张玻璃卡，行间 1dp 分割线）。 */
    private LinearLayout repoCard;
    private TextView repoHead;
    /** 仓库条数（挂在分区标题行右端，2.30.218 起是枚小胶囊）。 */
    private TextView repoCount;
    /** 「已连接」小绿标（2.30.218 照稿挂在账号名后面）。 */
    private TextView connBadge;
    /** 顶部那枚「刚刚同步 / 正在同步」小胶囊（在 HomePanel 里，pane 负责改字）。 */
    private TextView syncChip;
    /** API 额度条（5000 次/小时那格下面的细进度）。 */
    private View quotaFill;
    /** 仓库区三个 mini-tab 的选中态：all / desc / src。 */
    private String repoFilter = "all";
    private final java.util.ArrayList<TextView> repoTabs = new java.util.ArrayList<>();
    /** 上一次读到的仓库原始 JSON，切 mini-tab 时直接重渲染，不再打网络。 */
    private String lastRepoBody = null;
    /** 仓库卡底部的「github.com/xxx」那行。 */
    private TextView repoFootHost;
    /** 列表里第一条能点的仓库，「Releases」快捷格直接开它。 */
    private Repo firstRepo;
    /** 已登录时那两枚等宽胶囊（上传源码 / 刷新）；未登录用 tokenRow 顶上。 */
    private LinearLayout mainRow;
    /** 手动刷新的节流：右上圆钮与卡内「刷新」共用一个时间戳，800ms 内只打一轮。 */
    private long lastRefreshAt = 0L;
    /** 请求代次：重叠的刷新只认最后一轮结果，旧的直接丢弃。 */
    private int loadToken = 0;

    GithubPane(Activity act) {
        this(act, null);
    }

    /** 2.30.218：页头那枚「刚刚同步」胶囊由 HomePanel 建好传进来，这里只负责改字。 */
    GithubPane(Activity act, TextView syncChip) {
        this.act = act;
        this.syncChip = syncChip;
        col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setPadding(0, Ui.dp(act, 4), 0, 0);
        build();
    }

    View view() {
        return col;
    }

    /** 仓库列表右上「刷新」也会把账号信息一起重读。2.30.467：走强刷，不吃 5 分钟旧缓存。 */
    void reload() {
        refreshInternal(true);
    }

    private void build() {
        boolean dark = Ui.isDark(act);

        // ---------------- 账号卡（稿里 .account-card：白底 1px、20dp 圆角、padding 14）
        LinearLayout acc = new LinearLayout(act);
        acc.setOrientation(LinearLayout.VERTICAL);
        acc.setBackground(flatCard(22f, dark ? 0xFF1D2229 : 0xFFFFFFFF,
                Math.max(1, Ui.dp(act, 1)), dark ? 0x1FFFFFFF : 0xFFECE6FB));
        Ui.elev(acc, 2);
        acc.setPadding(Ui.dp(act, 14), Ui.dp(act, 14), Ui.dp(act, 14), Ui.dp(act, 14));
        LinearLayout.LayoutParams accLp = new LinearLayout.LayoutParams(-1, -2);
        accLp.bottomMargin = Ui.dp(act, 10);
        acc.setLayoutParams(accLp);

        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        acc.addView(row);

        avatar = new ImageView(act);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setBackground(avatarBg());
        avatar.setClipToOutline(true);
        avatar.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                int w = Math.max(v.getWidth(), 1), h = Math.max(v.getHeight(), 1);
                o.setRoundRect(0, 0, w, h, Ui.dp(act, 14));
            }
        });
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(Ui.dp(act, 48), Ui.dp(act, 48));
        alp.rightMargin = Ui.dp(act, 12);
        row.addView(avatar, alp);
        avatar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String login = GithubApi.user(act);
                if (TextUtils.isEmpty(login)) {
                    Tip.show(act, "先粘贴令牌登录，才能看自己的主页");
                    return;
                }
                android.content.Intent i = new android.content.Intent(act, AuthorActivity.class);
                i.putExtra(AuthorActivity.EXTRA_LOGIN, login);
                act.startActivity(i);
            }
        });

        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(texts);

        // 名字行：@login +「已连接」小绿标
        LinearLayout nameRow = new LinearLayout(act);
        nameRow.setOrientation(LinearLayout.HORIZONTAL);
        nameRow.setGravity(Gravity.CENTER_VERTICAL);
        texts.addView(nameRow);

        accountState = new TextView(act);
        accountState.setTextSize(17f);
        accountState.setTextColor(Ui.textPrimary(act));
        accountState.getPaint().setFakeBoldText(true);
        accountState.setLetterSpacing(-0.02f);
        accountState.setSingleLine(true);
        accountState.setEllipsize(TextUtils.TruncateAt.END);
        nameRow.addView(accountState);

        connBadge = new TextView(act);
        connBadge.setText("已连接");
        connBadge.setTextSize(10.5f);
        connBadge.setSingleLine(true);
        connBadge.setIncludeFontPadding(false);
        connBadge.getPaint().setFakeBoldText(true);
        connBadge.setGravity(Gravity.CENTER);
        connBadge.setTextColor(dark ? 0xFF6BE0A2 : 0xFF16864A);
        connBadge.setBackground(flatCard(99f, dark ? 0xFF1E3327 : 0xFFE7F8EE,
                Math.max(1, Ui.dp(act, 1)), dark ? 0x336BE0A2 : 0xFFCFF0DC));
        connBadge.setPadding(Ui.dp(act, 6), Ui.dp(act, 2), Ui.dp(act, 6), Ui.dp(act, 2));
        LinearLayout.LayoutParams cblp = new LinearLayout.LayoutParams(-2, -2);
        cblp.leftMargin = Ui.dp(act, 6);
        nameRow.addView(connBadge, cblp);

        tokenState = new TextView(act);
        tokenState.setTextSize(11.5f);
        tokenState.setTextColor(Ui.textTertiary(act));
        tokenState.setPadding(0, Ui.dp(act, 3), 0, 0);
        tokenState.setSingleLine(true);
        tokenState.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(tokenState);

        // 右侧「切换 ›」：稿里 28dp 浅紫胶囊
        TextView sw = new TextView(act);
        sw.setText("切换 ›");
        sw.setTextSize(12.5f);
        sw.setGravity(Gravity.CENTER);
        sw.setSingleLine(true);
        sw.setIncludeFontPadding(false);
        sw.getPaint().setFakeBoldText(true);
        sw.setTextColor(dark ? 0xFFC5BAF3 : 0xFF6C4DFF);
        sw.setBackground(null);
        sw.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                switchAccount();
            }
        });
        LinearLayout.LayoutParams swlp = new LinearLayout.LayoutParams(-2, -2);
        swlp.leftMargin = Ui.dp(act, 10);
        row.addView(sw, swlp);

        // ---------------- 统计三格（稿里 1fr / 1fr / 1.35fr，第三格带额度条）
        LinearLayout metrics = new LinearLayout(act);
        metrics.setOrientation(LinearLayout.HORIZONTAL);
        metrics.setPadding(0, Ui.dp(act, 12), 0, 0);
        acc.addView(metrics);
        metrics.addView(statBox("—", "仓库", true, 1, 1f));
        metrics.addView(gapCol(Ui.dp(act, 8)));
        metrics.addView(statBox("—", "关注者", false, 2, 1f));
        metrics.addView(gapCol(Ui.dp(act, 8)));
        metrics.addView(statBox("—", "API 剩余 / 小时", false, 0, 1.5f));

        // 2.30.344：三格下面一行小字 —— 已用多少 / 还剩多少 / 几点重置
        quotaDetail = new TextView(act);
        quotaDetail.setTextSize(10.5f);
        quotaDetail.setTextColor(Ui.textTertiary(act));
        quotaDetail.setSingleLine(true);
        quotaDetail.setEllipsize(TextUtils.TruncateAt.END);
        quotaDetail.setPadding(Ui.dp(act, 2), Ui.dp(act, 6), 0, 0);
        quotaDetail.setText("API 额度：点右上角刷新查看已用与重置时间");
        acc.addView(quotaDetail);

        // ---------------- 操作行（稿里三枚：新建仓库 / 令牌管理 / ⋯）
        LinearLayout mainRow = new LinearLayout(act);
        this.mainRow = mainRow;
        mainRow.setOrientation(LinearLayout.HORIZONTAL);
        mainRow.setPadding(0, Ui.dp(act, 11), 0, 0);
        acc.addView(mainRow);
        mainRow.addView(actPill("＋ 新建仓库", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                RepoManager.createRepo(act, new Runnable() {
                    @Override
                    public void run() {
                        reload();
                    }
                });
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(act, 38), 1.2f));
        mainRow.addView(gapCol(Ui.dp(act, 8)));
        mainRow.addView(actPill("🔑 令牌管理", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tokenManage();
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(act, 38), 1f));
        mainRow.addView(gapCol(Ui.dp(act, 8)));
        mainRow.addView(actPill("⋯", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                more();
            }
        }), new LinearLayout.LayoutParams(Ui.dp(act, 38), Ui.dp(act, 38)));

        // 未登录：同一行位置换成「授权登录 + 粘贴令牌」
        LinearLayout acts = new LinearLayout(act);
        tokenRow = acts;
        acts.setOrientation(LinearLayout.HORIZONTAL);
        acts.setPadding(0, Ui.dp(act, 11), 0, 0);
        acts.setVisibility(View.GONE);          // 默认收起：未登录时才由 refresh() 打开
        acc.addView(acts);
        acts.addView(actPill("授权登录", true, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                openDeviceLogin();
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(act, 38), 1f));
        acts.addView(gapCol(Ui.dp(act, 8)));
        acts.addView(actPill("粘贴令牌", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                paste();
            }
        }), new LinearLayout.LayoutParams(0, Ui.dp(act, 38), 1f));

        col.addView(acc);

        // ---------------- 仓库区头（稿里「我的仓库 + 计数胶囊」，右侧三个 mini-tab）
        LinearLayout rh = new LinearLayout(act);
        rh.setOrientation(LinearLayout.HORIZONTAL);
        rh.setGravity(Gravity.CENTER_VERTICAL);
        rh.setPadding(Ui.dp(act, 2), Ui.dp(act, 4), Ui.dp(act, 2), Ui.dp(act, 8));
        col.addView(rh);

        LinearLayout headLeft = new LinearLayout(act);
        headLeft.setOrientation(LinearLayout.HORIZONTAL);
        headLeft.setGravity(Gravity.CENTER_VERTICAL);
        headLeft.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        rh.addView(headLeft);

        repoHead = new TextView(act);
        repoHead.setText("我的仓库");
        repoHead.setTextSize(15f);
        repoHead.setTextColor(Ui.textPrimary(act));
        repoHead.getPaint().setFakeBoldText(true);
        repoHead.setSingleLine(true);
        headLeft.addView(repoHead);

        repoCount = new TextView(act);
        repoCount.setText("—");
        repoCount.setTextSize(15f);
        repoCount.setSingleLine(true);
        repoCount.setIncludeFontPadding(false);
        repoCount.getPaint().setFakeBoldText(true);
        repoCount.setGravity(Gravity.CENTER);
        repoCount.setTextColor(dark ? 0xFFC5BAF3 : 0xFF6C4DFF);
        repoCount.setBackground(null);
        repoCount.setPadding(Ui.dp(act, 4), 0, 0, 0);
        LinearLayout.LayoutParams rclp2 = new LinearLayout.LayoutParams(-2, -2);
        rclp2.leftMargin = Ui.dp(act, 6);
        headLeft.addView(repoCount, rclp2);

        // 三个 mini-tab：全部 / 有描述 / 源码
        repoBox = new LinearLayout(act);
        repoBox.setOrientation(LinearLayout.VERTICAL);

        LinearLayout tabs = new LinearLayout(act);
        tabs.setOrientation(LinearLayout.HORIZONTAL);
        rh.addView(tabs);
        String[] tk = {"all", "desc", "src"};
        String[] tl = {"全部", "有描述", "源码"};
        for (int i = 0; i < tk.length; i++) {
            final String key = tk[i];
            TextView tab = new TextView(act);
            tab.setText(tl[i]);
            tab.setTextSize(10.5f);
            tab.setSingleLine(true);
            tab.setIncludeFontPadding(false);
            tab.setGravity(Gravity.CENTER);
            tab.setPadding(Ui.dp(act, 8), Ui.dp(act, 3), Ui.dp(act, 8), Ui.dp(act, 3));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            if (i > 0) tlp.leftMargin = Ui.dp(act, 5);
            tab.setLayoutParams(tlp);
            paintRepoTab(tab, key.equals(repoFilter));
            tab.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    repoFilter = key;
                    paintRepoTabs();
                    if (lastRepoBody != null) renderRepos(lastRepoBody);
                }
            });
            repoTabs.add(tab);
            tabs.addView(tab);
        }

        repoCard = new LinearLayout(act);
        repoCard.setOrientation(LinearLayout.VERTICAL);
        // 稿：仓库区不再套一张大白卡，每一行自己是一张 16dp 圆角卡
        repoCard.setBackground(null);
        repoCard.setElevation(0);
        LinearLayout.LayoutParams rcLp = new LinearLayout.LayoutParams(-1, -2);
        rcLp.bottomMargin = Ui.dp(act, 10);
        col.addView(repoCard, rcLp);
        repoCard.addView(repoBox);

        // ---------------- 快捷入口卡（稿里那 4 格）
        col.addView(quickCard());

        // ---------------- 令牌说明（虚线小条）
        col.addView(tokenNote());

        // 账号卡进场淡入上浮一次，只动这一张
        acc.setAlpha(0f);
        acc.setTranslationY(Ui.dp(act, 10));
        acc.animate().alpha(1f).translationY(0f).setDuration(200).start();
    }

    /** 稿里的卡底：白底 + 1px 边 + 指定圆角（暗色换深底淡边）。 */
    private android.graphics.drawable.Drawable flatCard(float r, int fill, int strokeW, int stroke) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(act, r));
        g.setColor(fill);
        if (strokeW > 0 && stroke != 0) g.setStroke(strokeW, stroke);
        return g;
    }

    /** 统计一格：数字 16sp 800 在上、标签 10sp 在下；slot 0 那格带一条额度条。 */
    private LinearLayout statBox(String num, String label, boolean hot, int slot, float weight) {
        boolean dark = Ui.isDark(act);
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(0, -2, weight);
        box.setLayoutParams(blp);
        box.setPadding(Ui.dp(act, 10), Ui.dp(act, 9), Ui.dp(act, 10), Ui.dp(act, 9));
        box.setBackground(flatCard(13f, dark ? 0xFF20242E : 0xFFFAF7FE,
                Math.max(1, Ui.dp(act, 1)), dark ? 0x1FFFFFFF : 0xFFEEE7F7));

        TextView n = new TextView(act);
        n.setText(num);
        n.setTextSize(16f);
        n.setIncludeFontPadding(false);
        n.getPaint().setFakeBoldText(true);
        n.setTextColor(hot ? (dark ? 0xFFC5BAF3 : 0xFF5C47D6) : Ui.textPrimary(act));
        box.addView(n);
        if (slot == 1) statRepoNum = n;
        else if (slot == 2) statFanNum = n;

        TextView l = new TextView(act);
        l.setText(label);
        l.setTextSize(10f);
        l.setTextColor(Ui.textTertiary(act));
        l.setIncludeFontPadding(false);
        l.setSingleLine(true);
        l.setEllipsize(TextUtils.TruncateAt.END);
        l.setPadding(0, Ui.dp(act, 3), 0, 0);
        box.addView(l);

        if (slot == 0) {
            quotaNum = n;
            quotaLabel = l;
            // 额度条：比例由真实 remaining/limit 算（paintQuota → setQuota）
            android.widget.FrameLayout track = new android.widget.FrameLayout(act);
            track.setBackground(flatCard(99f, dark ? 0xFF2B3040 : 0xFFE9E2F6, 0, 0));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-1, Ui.dp(act, 4));
            tlp.topMargin = Ui.dp(act, 5);
            box.addView(track, tlp);

            quotaFill = new View(act);
            quotaFill.setBackground(Ui.gradient(act, 99f, Theme.accent(act), Theme.accentDeep(act)));
            android.widget.FrameLayout.LayoutParams flp =
                    new android.widget.FrameLayout.LayoutParams(0, Ui.dp(act, 4));
            flp.gravity = Gravity.START;
            track.addView(quotaFill, flp);
            // 2.30.341：进页时 refresh() 早于 layout，post 里量到宽是 0 就 return，额度条永远是空的。
            // 挂 layout 监听，等 track 真量出宽再画。
            track.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View v, int l, int t, int r, int b,
                                           int ol, int ot, int or, int ob) {
                    if (r - l > 0) applyQuota();
                }
            });
        }
        return box;
    }

    /** 操作行里的胶囊：主钮渐变白字、次钮浅紫 + 1px 边，都是 12dp 圆角（不是全圆）。 */
    private TextView actPill(String text, boolean primary, View.OnClickListener l) {
        boolean dark = Ui.isDark(act);
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextSize(primary ? 12f : 12f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        b.setEllipsize(TextUtils.TruncateAt.END);
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.getPaint().setFakeBoldText(true);
            b.setBackground(Ui.gradient(act, 12f, Theme.accent(act), Theme.accentDeep(act)));
            Ui.elev(b, 2);
        } else {
            b.setTextColor(dark ? 0xFFC5BAF3 : 0xFF5745CF);
            b.getPaint().setFakeBoldText(true);
            b.setBackground(flatCard(12f, dark ? 0xFF262B3A : 0xFFF4EFFC,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0x24FFFFFF : 0xFFDFD5F4));
        }
        b.setOnClickListener(l);
        return b;
    }

    /** mini-tab 的选中/未选中态。 */
    private void paintRepoTab(TextView tab, boolean on) {
        boolean dark = Ui.isDark(act);
        if (on) {
            tab.setTextColor(dark ? 0xFFC5BAF3 : 0xFF5745CF);
            tab.getPaint().setFakeBoldText(true);
            tab.setBackground(flatCard(99f, dark ? 0xFF2A2740 : 0xFFEEE9FC,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0x33A594F0 : 0xFFD5C9F4));
        } else {
            tab.setTextColor(dark ? 0xFF9A93AC : 0xFF776C8C);
            tab.getPaint().setFakeBoldText(false);
            tab.setBackground(flatCard(99f, dark ? 0xFF23272F : 0xFFFFFFFF,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0x24FFFFFF : 0xFFE7DFF3));
        }
    }

    private void paintRepoTabs() {
        String[] keys = {"all", "desc", "src"};
        for (int i = 0; i < repoTabs.size() && i < keys.length; i++) {
            paintRepoTab(repoTabs.get(i), keys[i].equals(repoFilter));
        }
    }

    /** 快捷入口卡：四格（我的 Star / Releases / 订阅动态 / 缓存清理）。 */
    private LinearLayout quickCard() {
        boolean dark = Ui.isDark(act);
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(flatCard(18f, dark ? 0xFF1D2229 : 0xFFFFFFFF,
                Math.max(1, Ui.dp(act, 1)), dark ? 0x1FFFFFFF : 0xFFEBE4F5));
        card.setPadding(Ui.dp(act, 12), Ui.dp(act, 11), Ui.dp(act, 12), Ui.dp(act, 12));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
        clp.bottomMargin = Ui.dp(act, 10);
        card.setLayoutParams(clp);

        TextView t = new TextView(act);
        t.setText("快捷入口");
        t.setTextSize(11.5f);
        t.setTextColor(Ui.textSecondary(act));
        t.getPaint().setFakeBoldText(true);
        t.setPadding(0, 0, 0, Ui.dp(act, 8));
        card.addView(t);

        LinearLayout grid = new LinearLayout(act);
        grid.setOrientation(LinearLayout.HORIZONTAL);
        card.addView(grid);

        String[] icons = {"⭐", "📦", "🔔", "🧹"};
        String[] labels = {"我的 Star", "Releases", "订阅动态", "缓存清理"};
        View.OnClickListener[] actions = {
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openSelf();
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        openFirstRepo();
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        // 2.30.341：假入口改真跳转 —— 直接进消息页
                        try {
                            act.startActivity(new android.content.Intent(act, MsgActivity.class));
                        } catch (Throwable e) {
                            Tip.show(act, "关注的资源发新版会在「消息」里提醒");
                        }
                    }
                },
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        try {
                            ImageLoader.clearCache();
                        } catch (Throwable ignored) {
                        }
                        Tip.show(act, "图片缓存已清");
                    }
                }
        };
        for (int i = 0; i < labels.length; i++) {
            LinearLayout one = new LinearLayout(act);
            one.setOrientation(LinearLayout.VERTICAL);
            one.setGravity(Gravity.CENTER);
            one.setPadding(0, Ui.dp(act, 8), 0, Ui.dp(act, 8));
            one.setBackground(flatCard(12f, dark ? 0xFF20242E : 0xFFFAF7FE,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0x1FFFFFFF : 0xFFEEE7F7));
            LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(0, -2, 1f);
            if (i > 0) olp.leftMargin = Ui.dp(act, 7);
            one.setLayoutParams(olp);

            TextView ico = new TextView(act);
            ico.setText(icons[i]);
            ico.setTextSize(16f);
            ico.setGravity(Gravity.CENTER);
            one.addView(ico);

            TextView lb = new TextView(act);
            lb.setText(labels[i]);
            lb.setTextSize(10f);
            lb.setSingleLine(true);
            lb.setGravity(Gravity.CENTER);
            lb.setTextColor(Ui.textSecondary(act));
            lb.getPaint().setFakeBoldText(true);
            lb.setPadding(0, Ui.dp(act, 4), 0, 0);
            one.addView(lb);

            one.setOnClickListener(actions[i]);
            grid.addView(one);
        }
        return card;
    }

    /** 令牌说明条：虚线边的小块，点一下直接进令牌管理。 */
    private LinearLayout tokenNote() {
        boolean dark = Ui.isDark(act);
        LinearLayout note = new LinearLayout(act);
        note.setOrientation(LinearLayout.HORIZONTAL);
        note.setGravity(Gravity.TOP);
        note.setPadding(Ui.dp(act, 11), Ui.dp(act, 9), Ui.dp(act, 11), Ui.dp(act, 9));
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(act, 13));
        g.setColor(dark ? 0xFF20242E : 0xFFF7F2FD);
        if (!dark) g.setStroke(Math.max(1, Ui.dp(act, 1)), 0xFFD8CBF3, 0, Ui.dp(act, 5));
        note.setBackground(g);

        TextView ico = new TextView(act);
        ico.setText("🛡️");
        ico.setTextSize(12f);
        note.addView(ico);

        TextView t = new TextView(act);
        t.setText("令牌只保存在本机：需要重新生成或调整仓库 / Release 权限，点上方「🔑 令牌管理」，不用跳网页。");
        t.setTextSize(10.5f);
        t.setTextColor(Ui.textSecondary(act));
        t.setLineSpacing(Ui.dp(act, 2), 1f);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = Ui.dp(act, 7);
        note.addView(t, tlp);
        note.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                tokenManage();
            }
        });
        return note;
    }

    /** 「令牌管理」：已登录走权限自检 + 重新生成两条路；未登录直接进授权流程。 */
    private void tokenManage() {
        if (!GithubApi.hasToken(act)) {
            openDeviceLogin();
            return;
        }
        final android.app.Dialog[] dh = new android.app.Dialog[1];
        LinearLayout wrap = sheetBox("令牌管理", "令牌整串只存本机，不上传任何服务器。", dh);
        final android.app.Dialog d = dh[0];
        wrap.addView(actRow("🛡", "权限自检", "看缺不缺 workflow 权限", 0, false,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        checkScopes();
                    }
                }));
        wrap.addView(actRow("🔑", "重新授权（换新令牌）", "重新生成并替换本机保存的 Token", 1, false,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        openDeviceLogin();
                    }
                }));
        wrap.addView(actRow("⏻", "退出登录（清本机令牌）", "移除本地令牌，不影响 GitHub 账号", 2, true,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        logout();
                    }
                }));
        addCancel(wrap, d);
        sheetShow(d, wrap);
    }

    /** 看自己的 GitHub 主页。 */
    private void openSelf() {
        String login = GithubApi.user(act);
        if (TextUtils.isEmpty(login)) {
            Tip.show(act, "先登录再看自己的主页");
            return;
        }
        android.content.Intent i = new android.content.Intent(act, AuthorActivity.class);
        i.putExtra(AuthorActivity.EXTRA_LOGIN, login);
        act.startActivity(i);
    }

    /** 「Releases」快捷格：直接开列表里第一个仓库的版本面板。 */
    private void openFirstRepo() {
        // 2.30.467：切到「有描述 / 源码」筛选把列表筛空时 firstRepo 是 null，
        // 但仓库其实是读到了的 —— 回到原始 JSON 第一条，别误报「还没有读到仓库」。
        Repo first = firstRepo;
        if (first == null && lastRepoBody != null) {
            try {
                JSONArray arr = new JSONArray(lastRepoBody);
                if (arr.length() > 0) {
                    JSONObject o = arr.optJSONObject(0);
                    if (o != null) first = Repo.of(o.optString("full_name"), Js.clean(o.optString("description")));
                }
            } catch (Throwable ignored) {
            }
        }
        if (first == null) {
            Tip.show(act, "还没有读到仓库");
            return;
        }
        RepoManager.openRepo(act, first);
    }

    /** 卡片内的等宽胶囊：主按钮蓝底白字，次按钮半透明白玻璃 + 深灰字，都是 999dp。 */
    private TextView pill(String text, boolean primary, View.OnClickListener l) {
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextSize(13f);
        b.setGravity(Gravity.CENTER);
        b.setSingleLine(true);
        b.setEllipsize(TextUtils.TruncateAt.END);
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.getPaint().setFakeBoldText(true);
            // 2.30.196：主按钮渐变跟着 accent 走，不再写死蓝
            b.setBackground(Ui.gradient(act, Ui.R_BTN, Ui.alphaOver(0xFFFFFFFF, Theme.accent(act), 0.42f),
                    Theme.accent(act)));
        } else {
            b.setTextColor(Ui.textSecondary(act));
            b.setBackgroundResource(R.drawable.bg_pill_glass_blue);
        }
        b.setOnClickListener(l);
        return b;
    }

    /**
     * 头像底：2.30.196 起不再写死蓝渐变。
     * 用 alphaOver 混成不透明实色（半透明叠在卡片上会跟卡片混脏），图加载出来后会被图片整个盖掉。
     */
    private android.graphics.drawable.Drawable avatarBg() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(act, 15));
        g.setColor(Ui.alphaOver(Ui.glassFill(act), Theme.accent(act), Ui.isDark(act) ? 0.22f : 0.14f));
        g.setStroke(Math.max(1, Ui.dp(act, 1)),
                Ui.withAlpha(Theme.accent(act), Ui.isDark(act) ? 0x59 : 0x40));
        return g;
    }

    /**
     * 本页卡片底：白光上下渐变 + 一档很淡的 accent 细边。
     * 描边仍跟主题（换主题照样变），只是把 alpha 从 0x4D 压到 0x24 —— 一页四个实心橙框太吵。
     */
    private android.graphics.drawable.Drawable glassCard(float radiusDp) {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(act, radiusDp));
        if (Ui.isDark(act)) {
            g.setColors(new int[]{0x0EFFFFFF, 0x08FFFFFF});
        } else {
            g.setColors(new int[]{0xF2FFFFFF, 0xE8FFFFFF});
        }
        g.setGradientType(android.graphics.drawable.GradientDrawable.LINEAR_GRADIENT);
        g.setOrientation(android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM);
        g.setStroke(Math.max(1, Ui.dp(act, 1)),
                Ui.withAlpha(Theme.accent(act), Ui.isDark(act) ? 0x24 : 0x1A));
        return g;
    }

    /** 台账一格：数字 19sp 等宽在上、标签 10sp 在下。slot 1=仓库 2=关注者 0=不带回。 */
    private LinearLayout metric(String num, String label, boolean hot, int slot) {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        box.setPadding(Ui.dp(act, 11), Ui.dp(act, 10), Ui.dp(act, 9), Ui.dp(act, 10));
        box.setBackground(metricBg());

        TextView n = new TextView(act);
        n.setText(num);
        n.setTextSize(19f);
        n.setTypeface(android.graphics.Typeface.MONOSPACE);
        n.setTextColor(hot ? Theme.accent(act) : Ui.textPrimary(act));
        n.setIncludeFontPadding(false);
        box.addView(n);
        if (slot == 1) statRepoNum = n;
        else if (slot == 2) statFanNum = n;

        TextView l = new TextView(act);
        l.setText(label);
        l.setTextSize(10f);
        l.setTextColor(Ui.textTertiary(act));
        l.setIncludeFontPadding(false);
        l.setPadding(0, Ui.dp(act, 6), 0, 0);
        box.addView(l);
        return box;
    }

    private android.graphics.drawable.Drawable metricBg() {
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(act, 14));
        g.setColor(Ui.isDark(act) ? 0x0DFFFFFF : 0x07000000);
        g.setStroke(Math.max(1, Ui.dp(act, 1)), Ui.isDark(act) ? 0x14FFFFFF : 0x0E000000);
        return g;
    }

    private View gapCol(int w) {
        View v = new View(act);
        v.setLayoutParams(new LinearLayout.LayoutParams(w, 1));
        return v;
    }

    /** 空态：虚线框 + 一句话 + 一个能点的入口，不再是 10.5sp 一行灰字。 */
    private View emptyRepos() {
        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setGravity(Gravity.CENTER_HORIZONTAL);
        box.setPadding(Ui.dp(act, 10), Ui.dp(act, 24), Ui.dp(act, 10), Ui.dp(act, 22));

        android.graphics.drawable.GradientDrawable dg = new android.graphics.drawable.GradientDrawable();
        dg.setCornerRadius(Ui.dp(act, 14));
        dg.setStroke(Math.max(1, Ui.dp(act, 1)),
                Ui.withAlpha(Theme.accent(act), Ui.isDark(act) ? 0x40 : 0x2E),
                0, Ui.dp(act, 5));
        TextView plus = new TextView(act);
        plus.setText("＋");
        plus.setTextSize(19f);
        plus.setTextColor(Ui.textHint(act));
        plus.setGravity(Gravity.CENTER);
        plus.setBackground(dg);
        box.addView(plus, new LinearLayout.LayoutParams(Ui.dp(act, 46), Ui.dp(act, 46)));

        TextView t = new TextView(act);
        t.setText("还没有仓库");
        t.setTextSize(12f);
        t.setTextColor(Ui.textTertiary(act));
        t.setPadding(0, Ui.dp(act, 12), 0, 0);
        box.addView(t);

        TextView b = pill("建一个", false, new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                RepoManager.createRepo(act, new Runnable() {
                    @Override
                    public void run() {
                        reload();
                    }
                });
            }
        });
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Ui.dp(act, 96), Ui.dp(act, 34));
        blp.topMargin = Ui.dp(act, 12);
        box.addView(b, blp);
        return box;
    }

    /** 右上圆形刷新 + 卡内「刷新」共用这一个入口：800ms 内重复点击只算一次，不会连发两轮请求。 */
    void refreshNow() {
        long now = android.os.SystemClock.elapsedRealtime();
        if (now - lastRefreshAt < 800) return;
        lastRefreshAt = now;
        quotaFetchAt = 0;      // 2.30.345：手点刷新不受 6 秒节流限制，立刻重拉一次额度
        // 2.30.467：原来走 refresh() → Gh.get 命中 5 分钟缓存，点「刷新」其实没打网络
        refreshInternal(true);
        Tip.show(act, "已刷新");
    }

    /** 2.30.174：GitHub 授权码登录（device flow）。成功后自己刷一遍，别把整个页面重建。 */
    private void openDeviceLogin() {
        openDeviceLogin(GhLogin.SCOPE);
    }

    private void openDeviceLogin(String scope) {
        if (act instanceof androidx.appcompat.app.AppCompatActivity) {
            GhLoginSheet.show((androidx.appcompat.app.AppCompatActivity) act, scope, new Runnable() {
                @Override
                public void run() {
                    refreshNow();
                }
            });
        }
    }

    /**
     * 「切换」：换账号 / 重新登录。2.30.439 照「切换账号弹窗设计预览」稿重做：
     * 居中 316dp 白卡 24dp 圆角（顶白→底 #F9FBFF 渐变），16dp 内边距；
     * 头部 32dp 浅蓝图标框（双人描边图标）+「切换账号」16sp 粗体 + 28dp 圆形 ✕；
     * 副行「换账号不会动当前仓库、关注和本机已存的令牌文件。」11sp #64748B；
     * 三张选项卡（白底 15dp 圆角 #E8EFF8 描边，36dp 色块图标 + 13.5sp 粗体标题 + 10.5sp 副行 + ›）：
     * 重新登录（橙）/ 粘贴新的令牌（蓝）/ 退出登录（红 danger #FFF8F8 底 #FDE2E4 边）；
     * 底部整宽 40dp「取消」#EEF2F7。窗口自己管（locked=true）：居中、压暗 0.42，不开实时模糊。
     * 动作与回调不变：重新登录 → openDeviceLogin()，粘贴 → paste()，退出 → logout()。
     */
    private void switchAccount() {
        final boolean dark = Ui.isDark(act);
        final android.app.Dialog d = new SheetDialog(act);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        ((SheetDialog) d).locked = true;
        d.setCanceledOnTouchOutside(true);

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        int pd = Ui.dp(act, 16);
        card.setPadding(pd, pd, pd, pd);
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        dark ? new int[]{0xFF1D2229, 0xFF171C24} : new int[]{0xFFFFFFFF, 0xFFF9FBFF});
        bg.setCornerRadius(Ui.dp(act, 24));
        bg.setStroke(Math.max(1, Ui.dp(act, 1)), dark ? 0x26FFFFFF : 0xE6FFFFFF);
        card.setBackground(bg);
        card.setClipToOutline(true);
        Ui.elev(card, 8);

        // ---- 头部：图标框 + 标题 / ✕ ----
        LinearLayout header = new LinearLayout(act);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.bottomMargin = Ui.dp(act, 6);
        card.addView(header, hlp);

        android.widget.FrameLayout tIcon = new android.widget.FrameLayout(act);
        android.graphics.drawable.GradientDrawable tbg = new android.graphics.drawable.GradientDrawable();
        tbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        tbg.setCornerRadius(Ui.dp(act, 10));
        tbg.setColor(dark ? 0xFF1E3252 : 0xFFEAF2FF);
        tIcon.setBackground(tbg);
        header.addView(tIcon, new LinearLayout.LayoutParams(Ui.dp(act, 32), Ui.dp(act, 32)));

        LineIcon tGlyph = new LineIcon(act, LineIcon.USERS, dark ? 0xFF93C5FD : 0xFF2563EB);
        android.widget.FrameLayout.LayoutParams tgLp =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(act, 17), Ui.dp(act, 17));
        tgLp.gravity = Gravity.CENTER;
        tIcon.addView(tGlyph, tgLp);

        LinearLayout tBox = new LinearLayout(act);
        tBox.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(0, -2, 1f);
        tlp.leftMargin = Ui.dp(act, 9);
        header.addView(tBox, tlp);

        TextView title = new TextView(act);
        title.setText("切换账号");
        title.setTextSize(16f);
        title.setIncludeFontPadding(false);
        title.getPaint().setFakeBoldText(true);
        title.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        tBox.addView(title);

        TextView x = new TextView(act);
        x.setText("✕");
        x.setTextSize(12f);
        x.setGravity(Gravity.CENTER);
        x.setIncludeFontPadding(false);
        x.getPaint().setFakeBoldText(true);
        x.setTextColor(dark ? 0xFFA8B3C4 : 0xFF64748B);
        android.graphics.drawable.GradientDrawable xb = new android.graphics.drawable.GradientDrawable();
        xb.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        xb.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
        x.setBackground(xb);
        x.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        header.addView(x, new LinearLayout.LayoutParams(Ui.dp(act, 28), Ui.dp(act, 28)));

        // ---- 副行 ----
        TextView sub = new TextView(act);
        sub.setText("换账号不会动当前仓库、关注和本机已存的令牌文件。");
        sub.setTextSize(11f);
        sub.setIncludeFontPadding(false);
        sub.setLineSpacing(Ui.dp(act, 2), 1.2f);
        sub.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
        slp.bottomMargin = Ui.dp(act, 12);
        card.addView(sub, slp);

        // ---- 三张选项卡，间距 8dp ----
        // 橙：重新登录
        card.addView(swRow(dark, LineIcon.REFRESH, 0, false, "重新登录",
                "走设备码授权 / 扫码，登完自动接回来",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        openDeviceLogin();
                    }
                }));
        // 蓝：粘贴新的令牌
        LinearLayout.LayoutParams g1 = new LinearLayout.LayoutParams(-1, -2);
        g1.topMargin = Ui.dp(act, 8);
        card.addView(swRow(dark, LineIcon.KEY, 1, false, "粘贴新的令牌",
                "手里已经有 PAT 就直接填，不必走网页",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        paste();
                    }
                }), g1);
        // 红：退出登录
        LinearLayout.LayoutParams g2 = new LinearLayout.LayoutParams(-1, -2);
        g2.topMargin = Ui.dp(act, 8);
        card.addView(swRow(dark, LineIcon.LOGOUT, 2, true, "退出登录",
                "只清本机保存的令牌，不影响 GitHub 账号",
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        logout();
                    }
                }), g2);

        // ---- 底部整宽「取消」40dp 圆角 13 ----
        TextView cancel = new TextView(act);
        cancel.setText("取消");
        cancel.setTextSize(13.5f);
        cancel.setGravity(Gravity.CENTER);
        cancel.setIncludeFontPadding(false);
        cancel.getPaint().setFakeBoldText(true);
        cancel.setTextColor(dark ? 0xFFA8B3C4 : 0xFF475569);
        android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
        cbg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        cbg.setCornerRadius(Ui.dp(act, 13));
        cbg.setColor(dark ? 0xFF262D38 : 0xFFEEF2F7);
        cancel.setBackground(cbg);
        Anim.press(cancel, 0.98f);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, Ui.dp(act, 40));
        clp.topMargin = Ui.dp(act, 12);
        card.addView(cancel, clp);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });

        // 入场轻弹：0.94 → 1，160ms
        card.setAlpha(0f);
        card.setScaleX(0.94f);
        card.setScaleY(0.94f);
        card.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(160)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                .start();

        d.setContentView(card);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.42f;
            lp.gravity = Gravity.CENTER;
            lp.width = Math.min(Ui.dp(act, 316),
                    act.getResources().getDisplayMetrics().widthPixels - Ui.dp(act, 24));
            lp.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        Ui.showSafe(d);
    }

    /** 切换账号弹窗的一行选项：36dp 色块图标（0 橙 / 1 蓝 / 2 红）+ 标题 / 副行 + ›。 */
    private View swRow(boolean dark, int iconKind, int tone, boolean danger,
                       String name, String desc, View.OnClickListener click) {
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        android.graphics.drawable.GradientDrawable bg = new android.graphics.drawable.GradientDrawable();
        bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        bg.setCornerRadius(Ui.dp(act, 15));
        if (dark) {
            bg.setColor(danger ? 0xFF2A1D22 : 0xFF20252E);
            bg.setStroke(Math.max(1, Ui.dp(act, 1)), danger ? 0x33FB7185 : 0x1FFFFFFF);
        } else {
            bg.setColor(danger ? 0xFFFFF8F8 : 0xFFFFFFFF);
            bg.setStroke(Math.max(1, Ui.dp(act, 1)), danger ? 0xFFFDE2E4 : 0xFFE8EFF8);
        }
        row.setBackground(bg);
        row.setPadding(Ui.dp(act, 11), Ui.dp(act, 10), Ui.dp(act, 11), Ui.dp(act, 10));
        Ui.elev(row, 1);
        Anim.press(row, 0.98f);

        android.widget.FrameLayout icBox = new android.widget.FrameLayout(act);
        android.graphics.drawable.GradientDrawable ib = new android.graphics.drawable.GradientDrawable();
        ib.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        ib.setCornerRadius(Ui.dp(act, 11));
        int icColor;
        if (dark) {
            ib.setColor(tone == 0 ? 0xFF3A2A18 : (tone == 1 ? 0xFF1E3252 : 0xFF3A2028));
            icColor = tone == 0 ? 0xFFFDBA74 : (tone == 1 ? 0xFF93C5FD : 0xFFFB7185);
        } else {
            ib.setColor(tone == 0 ? 0xFFFFF4E6 : (tone == 1 ? 0xFFEAF3FF : 0xFFFFECEE));
            icColor = tone == 0 ? 0xFFEA580C : (tone == 1 ? 0xFF2563EB : 0xFFE11D48);
        }
        icBox.setBackground(ib);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(act, 36), Ui.dp(act, 36));
        ilp.rightMargin = Ui.dp(act, 11);
        row.addView(icBox, ilp);

        LineIcon g = new LineIcon(act, iconKind, icColor);
        android.widget.FrameLayout.LayoutParams glp =
                new android.widget.FrameLayout.LayoutParams(Ui.dp(act, 18), Ui.dp(act, 18));
        glp.gravity = Gravity.CENTER;
        icBox.addView(g, glp);

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        row.addView(box, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView nm = new TextView(act);
        nm.setText(name);
        nm.setTextSize(13.5f);
        nm.setIncludeFontPadding(false);
        nm.getPaint().setFakeBoldText(true);
        nm.setTextColor(dark
                ? (danger ? 0xFFFDA4AF : 0xFFF1F5F9)
                : (danger ? 0xFFBE123C : 0xFF1E293B));
        box.addView(nm);

        TextView ds = new TextView(act);
        ds.setText(desc);
        ds.setTextSize(10.5f);
        ds.setIncludeFontPadding(false);
        ds.setTextColor(dark
                ? (danger ? 0xFFB77B87 : 0xFF8C99AA)
                : (danger ? 0xFFFB7185 : 0xFF94A3B8));
        LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-2, -2);
        dlp.topMargin = Ui.dp(act, 2);
        box.addView(ds, dlp);

        TextView chev = new TextView(act);
        chev.setText("›");
        chev.setTextSize(16f);
        chev.setIncludeFontPadding(false);
        chev.getPaint().setFakeBoldText(true);
        chev.setTextColor(dark ? 0xFF4B5563 : 0xFFCBD5E1);
        LinearLayout.LayoutParams chlp = new LinearLayout.LayoutParams(-2, -2);
        chlp.leftMargin = Ui.dp(act, 6);
        row.addView(chev, chlp);

        row.setOnClickListener(click);
        return row;
    }

    /** 「更多」：低频/危险操作都收在这里，主界面只留两个高频动作。 */
    private void more() {
        final android.app.Dialog[] dh = new android.app.Dialog[1];
        String login = GithubApi.user(act);
        LinearLayout wrap = sheetBox("更多操作",
                "账号 " + (TextUtils.isEmpty(login) ? "—" : "@" + login) + " · 本地令牌操作", dh);
        final android.app.Dialog d = dh[0];

        wrap.addView(actRow("✎", "编辑资料", "修改展示名与本地备注", 0, false,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        RepoManager.editProfile(act);
                    }
                }));
        wrap.addView(actRow("🔗", "复制链接", "复制 github.com/" + (TextUtils.isEmpty(login) ? "—" : login),
                1, false, new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        String u = GithubApi.user(act);
                        if (TextUtils.isEmpty(u)) {
                            Tip.show(act, "先登录再复制");
                            return;
                        }
                        copy("https://github.com/" + u);
                    }
                }));
        wrap.addView(actRow("🛡", "权限自检", "检查 repo / workflow 权限是否齐全", 0, false,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        checkScopes();
                    }
                }));
        wrap.addView(actRow("⏻", "退出登录", "清除本机保存的 GitHub 令牌", 2, true,
                new View.OnClickListener() {
                    @Override
                    public void onClick(View v) {
                        d.dismiss();
                        logout();
                    }
                }));
        addCancel(wrap, d);
        sheetShow(d, wrap);
    }

    /**
     * 2.30.443：弹层骨架统一成标准居中大圆角白卡（跟切换账号 / 新建仓库 / 文件管理 / RepoManager.dialog 同款）：
     * 居中 324dp、24dp 圆角、白→#F9FBFF 渐变底、1dp 白描边、elev 10、padding 12/16/14、
     * 顶部 36×4 #DBE3EF 把手 + 16sp 粗体标题 + 11sp #64748B 副行 + 26dp 圆形 ✕；locked=true 自己管窗口。
     */
    private LinearLayout sheetBox(String title, String sub, android.app.Dialog[] dh) {
        final boolean dark = Ui.isDark(act);
        final SheetDialog d = new SheetDialog(act);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        d.locked = true;
        d.setCanceledOnTouchOutside(true);
        dh[0] = d;

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(Ui.dp(act, 16), Ui.dp(act, 12), Ui.dp(act, 16), Ui.dp(act, 14));
        android.graphics.drawable.GradientDrawable bg =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        dark ? new int[]{0xFF1D2229, 0xFF171C24} : new int[]{0xFFFFFFFF, 0xFFF9FBFF});
        bg.setCornerRadius(Ui.dp(act, 24));
        bg.setStroke(Math.max(1, Ui.dp(act, 1)), dark ? 0x26FFFFFF : 0xE6FFFFFF);
        card.setBackground(bg);
        card.setClipToOutline(true);
        Ui.elev(card, 10);

        // 把手 36×4 #DBE3EF
        View handle = new View(act);
        android.graphics.drawable.GradientDrawable hb = new android.graphics.drawable.GradientDrawable();
        hb.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        hb.setCornerRadius(Ui.dp(act, 99));
        hb.setColor(dark ? 0xFF2E3846 : 0xFFDBE3EF);
        handle.setBackground(hb);
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(Ui.dp(act, 36), Ui.dp(act, 4));
        hlp.gravity = Gravity.CENTER_HORIZONTAL;
        hlp.bottomMargin = Ui.dp(act, 12);
        card.addView(handle, hlp);

        // 标题行：16sp 粗体 + 11sp 副行 + 右侧 26dp 圆形 ✕
        LinearLayout hr = new LinearLayout(act);
        hr.setOrientation(LinearLayout.HORIZONTAL);
        hr.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams hrlp = new LinearLayout.LayoutParams(-1, -2);
        hrlp.bottomMargin = Ui.dp(act, 10);
        card.addView(hr, hrlp);

        LinearLayout tb = new LinearLayout(act);
        tb.setOrientation(LinearLayout.VERTICAL);
        hr.addView(tb, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView tt = new TextView(act);
        tt.setText(title);
        tt.setTextSize(16f);
        tt.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        tt.getPaint().setFakeBoldText(true);
        tt.setIncludeFontPadding(false);
        tb.addView(tt);

        if (!TextUtils.isEmpty(sub)) {
            TextView st = new TextView(act);
            st.setText(sub);
            st.setTextSize(11f);
            st.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
            st.setPadding(0, Ui.dp(act, 4), 0, 0);
            tb.addView(st);
        }

        TextView close = new TextView(act);
        close.setText("✕");
        close.setTextSize(12f);
        close.setGravity(Gravity.CENTER);
        close.setIncludeFontPadding(false);
        close.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        android.graphics.drawable.GradientDrawable cbg = new android.graphics.drawable.GradientDrawable();
        cbg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        cbg.setColor(dark ? 0xFF262D38 : 0xFFF1F5F9);
        close.setBackground(cbg);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(Ui.dp(act, 26), Ui.dp(act, 26));
        clp.leftMargin = Ui.dp(act, 8);
        close.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        Anim.press(close, 0.94f);
        hr.addView(close, clp);
        return card;
    }

    /** 弹层里的一行动作卡（2.30.443 对齐居中白卡体系）：15dp 圆角 #F8FAFC/#EAF0F8 卡、36dp 圆角 10 图标块 + 13.5sp 粗体名 + 10.5sp 副行 + ›；danger 走 #FFF1F2/#FECDD3 红。tone 只区分图标色：0 蓝 / 1 蓝 / 2 红。 */
    private LinearLayout actRow(String icon, String name, String desc, int tone, boolean danger,
                                View.OnClickListener l) {
        boolean dark = Ui.isDark(act);
        LinearLayout row = new LinearLayout(act);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (danger) {
            row.setBackground(flatCard(15f, dark ? 0xFF2A1D22 : 0xFFFFF1F2,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0x33FB7185 : 0xFFFECDD3));
        } else {
            row.setBackground(flatCard(15f, dark ? 0xFF20252E : 0xFFF8FAFC,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0xFF2E3846 : 0xFFEAF0F8));
        }
        row.setPadding(Ui.dp(act, 11), Ui.dp(act, 10), Ui.dp(act, 11), Ui.dp(act, 10));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = Ui.dp(act, 8);
        row.setLayoutParams(rlp);
        Anim.press(row, 0.98f);

        int ibg, ic;
        if (tone == 2) {
            ibg = dark ? 0xFF3A2229 : 0xFFFFE4E6;
            ic = dark ? 0xFFFDA4AF : 0xFFE11D48;
        } else {
            ibg = dark ? 0xFF1E3252 : 0xFFEAF3FF;
            ic = dark ? 0xFF93C5FD : 0xFF2563EB;
        }
        TextView ic1 = new TextView(act);
        ic1.setText(icon);
        ic1.setTextSize(15f);
        ic1.setGravity(Gravity.CENTER);
        ic1.setIncludeFontPadding(false);
        ic1.setTextColor(ic);
        ic1.setBackground(flatCard(10f, ibg, 0, 0));
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Ui.dp(act, 36), Ui.dp(act, 36));
        ilp.rightMargin = Ui.dp(act, 11);
        row.addView(ic1, ilp);

        LinearLayout tx = new LinearLayout(act);
        tx.setOrientation(LinearLayout.VERTICAL);
        tx.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        row.addView(tx);

        TextView nm = new TextView(act);
        nm.setText(name);
        nm.setTextSize(13.5f);
        nm.setSingleLine(true);
        nm.getPaint().setFakeBoldText(true);
        nm.setTextColor(danger ? (dark ? 0xFFFDA4AF : 0xFFBE123C) : (dark ? 0xFFF1F5F9 : 0xFF0F172A));
        tx.addView(nm);

        TextView ds = new TextView(act);
        ds.setText(desc);
        ds.setTextSize(10.5f);
        ds.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        ds.setSingleLine(true);
        ds.setEllipsize(TextUtils.TruncateAt.END);
        ds.setPadding(0, Ui.dp(act, 2), 0, 0);
        tx.addView(ds);

        TextView ch = new TextView(act);
        ch.setText("›");
        ch.setTextSize(16f);
        ch.setGravity(Gravity.CENTER);
        ch.setIncludeFontPadding(false);
        ch.setTextColor(dark ? 0xFF6E7A8A : 0xFF94A3B8);
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
        clp.leftMargin = Ui.dp(act, 8);
        row.addView(ch, clp);

        row.setOnClickListener(l);
        return row;
    }

    /** 弹层底部「取消」40dp 圆角 13 #EEF2F7（2.30.443 对齐居中白卡体系）。 */
    private void addCancel(LinearLayout sheet, final android.app.Dialog d) {
        boolean dark = Ui.isDark(act);
        TextView c = new TextView(act);
        c.setText("取消");
        c.setTextSize(13.5f);
        c.setGravity(Gravity.CENTER);
        c.setSingleLine(true);
        c.setIncludeFontPadding(false);
        c.getPaint().setFakeBoldText(true);
        c.setTextColor(dark ? 0xFFA8B3C4 : 0xFF475569);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(act, 13));
        g.setColor(dark ? 0xFF262D38 : 0xFFEEF2F7);
        c.setBackground(g);
        Anim.press(c, 0.98f);
        c.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, Ui.dp(act, 40));
        lp.topMargin = Ui.dp(act, 4);
        sheet.addView(c, lp);
    }

    /** 2.30.443：把居中白卡挂到透明居中窗上（宽 min(324dp, 屏宽-24dp)、高 WRAP_CONTENT、压暗 0.42、160ms 轻弹）。 */
    private void sheetShow(final android.app.Dialog d, View content) {
        d.setContentView(content);
        android.view.Window w = d.getWindow();
        if (w != null) {
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.42f;
            lp.gravity = Gravity.CENTER;
            lp.width = Math.min(Ui.dp(act, 324),
                    act.getResources().getDisplayMetrics().widthPixels - Ui.dp(act, 24));
            lp.height = android.view.WindowManager.LayoutParams.WRAP_CONTENT;
            w.setAttributes(lp);
        }
        content.setAlpha(0f);
        content.setScaleX(0.94f);
        content.setScaleY(0.94f);
        content.animate().alpha(1f).scaleX(1f).scaleY(1f)
                .setDuration(160)
                .setInterpolator(new android.view.animation.OvershootInterpolator(1.2f))
                .start();
        Ui.showSafe(d);
    }

    /** 退出登录（清本机令牌，不动账号）。 */
    private void logout() {
        RepoManager.confirm(act, "退出登录？", "只是清掉本机保存的令牌，不影响 GitHub 账号。",
                new Runnable() {
                    @Override
                    public void run() {
                        GithubApi.logout(act);
                        refresh();
                        Tip.show(act, "已退出登录");
                    }
                });
    }

    private LinearLayout card() {
        LinearLayout c = new LinearLayout(act);
        c.setOrientation(LinearLayout.VERTICAL);
        c.setBackground(glassCard(22f));             // 2.30.196：白光分层 + 淡 accent 描边，不再扛一圈实心橙框
        c.setElevation(Ui.dp(act, 3));               // 轻阴影
        int p = Ui.dp(act, 18);                      // 内边距 18dp
        c.setPadding(p, p, p, p);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = Ui.dp(act, 12);
        c.setLayoutParams(lp);
        return c;
    }

    /** 令牌权限自检：缺 workflow 就直说，并给一键补授权的路。 */
    void checkScopes() {
        Tip.show(act, "正在读取令牌权限…");
        GithubApi.scopes(act, new GithubApi.Callback<String>() {
            @Override
            public void onResult(final String result, String error) {
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (result == null) {
                            // 2.30.341：读失败不能当「没权限」弹，之前会把网络错误说成缺 workflow
                            Tip.show(act, "读不到令牌权限：" + (error == null ? "网络异常" : error));
                            return;
                        }
                        String login = result;
                        String scopes = "";
                        int bar = login.indexOf('|');
                        if (bar > 0) {
                            scopes = login.substring(bar + 1).trim();
                            login = login.substring(0, bar);
                        }
                        // 2.30.467：细粒度令牌（github_pat_）GitHub 不回 X-OAuth-Scopes，
                        // 以前当成「空权限」直接判两项缺失，把好令牌说成坏的；单独给说明页。
                        String tk = GithubApi.token(act);
                        if (scopes.isEmpty() && tk != null && tk.trim().startsWith("github_pat_")) {
                            fineScopeModal(login);
                            return;
                        }
                        boolean hasRepo = scopes.contains("repo");
                        boolean hasWf = scopes.contains("workflow");
                        scopeModal(login, scopes, hasRepo, hasWf);
                    }
                });
            }
        });
    }

    /** 2.30.467：细粒度令牌没有 scope 响应头，不硬判「缺失」，说清楚该去哪查。 */
    private void fineScopeModal(String login) {
        final android.app.Dialog d = new SheetDialog(act);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout card = CenterSheet.card(act, d, "权限自检",
                "这是细粒度令牌（Fine-grained PAT），GitHub 不返回 scope 列表，本页无法自动判定。");
        TextView body = new TextView(act);
        body.setText("账号：" + (TextUtils.isEmpty(login) ? "—" : login)
                + "\n\n请到 GitHub → Settings → Developer settings → Personal access tokens → Fine-grained tokens 打开这枚令牌，确认："
                + "\n· Repository access 已包含要操作的仓库"
                + "\n· Repository permissions → Contents 给 Read and write（建/删/传文件）"
                + "\n· Repository permissions → Workflows 给 Read and write（云端打包写 .github/workflows）");
        body.setTextSize(11.5f);
        body.setLineSpacing(Ui.dp(act, 2), 1.3f);
        body.setTextColor(Ui.isDark(act) ? 0xFFC7D2DE : 0xFF334155);
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-1, -2);
        blp.topMargin = Ui.dp(act, 4);
        card.addView(body, blp);

        TextView ok = CenterSheet.primaryBtn(act, "知道了");
        ok.setTextSize(13.5f);
        ok.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        LinearLayout.LayoutParams olp = new LinearLayout.LayoutParams(-1, Ui.dp(act, 40));
        olp.topMargin = Ui.dp(act, 14);
        card.addView(ok, olp);

        d.setContentView(card);
        CenterSheet.prepare(act, d, card, 0);
        Ui.showSafe(d);
    }

    /**
     * 2.30.450：权限自检改标准居中大圆角白卡（CenterSheet 同款 324dp/24dp 圆角/把手/标题/✕）。
     * 内容：账号条带 scope 胶囊、public_repo 与 workflow 两行权限卡、缺 workflow 时的琥珀提示、底部关闭/去补授权。
     */
    private void scopeModal(String login, String scopes, boolean hasRepo, boolean hasWf) {
        boolean dark = Ui.isDark(act);
        final android.app.Dialog d = new SheetDialog(act);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout card = CenterSheet.card(act, d, "令牌权限自检",
                hasWf ? "两项权限都齐了，云端打包能直接用。" : "缺 workflow 权限，云端打包会被挡。");

        // 账号条：账号名 + scope 胶囊
        LinearLayout strip = new LinearLayout(act);
        strip.setOrientation(LinearLayout.HORIZONTAL);
        strip.setGravity(Gravity.CENTER_VERTICAL);
        strip.setBackground(flatCard(15f, dark ? 0xFF20252E : 0xFFF8FAFC,
                Math.max(1, Ui.dp(act, 1)), dark ? 0xFF2E3846 : 0xFFEAF0F8));
        strip.setPadding(Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 12), Ui.dp(act, 10));
        LinearLayout.LayoutParams stlp = new LinearLayout.LayoutParams(-1, -2);
        stlp.bottomMargin = Ui.dp(act, 10);
        card.addView(strip, stlp);

        TextView acc = new TextView(act);
        acc.setText("账号：" + (TextUtils.isEmpty(login) ? "—" : login));
        acc.setTextSize(13f);
        acc.setTextColor(dark ? 0xFFF1F5F9 : 0xFF0F172A);
        acc.getPaint().setFakeBoldText(true);
        acc.setSingleLine(true);
        acc.setEllipsize(TextUtils.TruncateAt.END);
        acc.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        strip.addView(acc);

        TextView sc = new TextView(act);
        sc.setText(TextUtils.isEmpty(scopes) ? "空权限" : scopes);
        sc.setTextSize(10.5f);
        sc.setSingleLine(true);
        sc.setIncludeFontPadding(false);
        sc.getPaint().setFakeBoldText(true);
        sc.setGravity(Gravity.CENTER);
        sc.setTextColor(dark ? 0xFF93C5FD : 0xFF2563EB);
        sc.setBackground(flatCard(99f, dark ? 0xFF1E3252 : 0xFFEAF3FF, 1,
                dark ? 0xFF2B4A7A : 0xFFBFD8FF));
        sc.setPadding(Ui.dp(act, 8), Ui.dp(act, 3), Ui.dp(act, 8), Ui.dp(act, 3));
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-2, -2);
        sclp.leftMargin = Ui.dp(act, 8);
        strip.addView(sc, sclp);

        card.addView(permRow("public_repo", "建库 / 传文件 / 删文件", hasRepo, dark));
        card.addView(permRow("workflow", "写 .github/workflows 编译脚本", hasWf, dark));

        if (!hasWf) {
            TextView warn = new TextView(act);
            warn.setText("补授权后云端打包才能用，需要重新生成带 workflow 权限的令牌。");
            warn.setTextSize(11.5f);
            warn.setTextColor(dark ? 0xFFE8C97A : 0xFFA25B08);
            warn.setLineSpacing(Ui.dp(act, 2), 1.35f);
            warn.setBackground(flatCard(13f, dark ? 0xFF332C1C : 0xFFFFF6E5,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0x33E8C97A : 0xFFFFE4B8));
            warn.setPadding(Ui.dp(act, 11), Ui.dp(act, 9), Ui.dp(act, 11), Ui.dp(act, 9));
            LinearLayout.LayoutParams wlp = new LinearLayout.LayoutParams(-1, -2);
            wlp.topMargin = Ui.dp(act, 10);
            card.addView(warn, wlp);
        }

        // 双钮：关闭（次级）+ 去补授权 / 知道了（主钮）
        LinearLayout acts = new LinearLayout(act);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = Ui.dp(act, 14);
        card.addView(acts, alp);

        TextView sec = CenterSheet.ghostBtn(act, "关闭");
        sec.setTextSize(13.5f);
        sec.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        acts.addView(sec, new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1f));

        View gap = new View(act);
        gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, 9), 1));
        acts.addView(gap);

        TextView pri = CenterSheet.primaryBtn(act, hasWf ? "知道了" : "去补授权");
        pri.setTextSize(13.5f);
        pri.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
                if (hasWf) return;
                openDeviceLogin("repo,workflow");
            }
        });
        acts.addView(pri, new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1.3f));

        d.setContentView(card);
        CenterSheet.prepare(act, d, card, 0);
        Ui.showSafe(d);
    }

    /** 权限行：ok 绿底绿边 +「已具备」，miss 琥珀底 +「缺失」。 */
    private LinearLayout permRow(String name, String desc, boolean ok, boolean dark) {
        LinearLayout r = new LinearLayout(act);
        r.setOrientation(LinearLayout.HORIZONTAL);
        r.setGravity(Gravity.CENTER_VERTICAL);
        if (ok) {
            r.setBackground(flatCard(13f, dark ? 0xFF1B2A22 : 0xFFF3FBF6,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0x336BE0A2 : 0xFFD5F0E0));
        } else {
            r.setBackground(flatCard(13f, dark ? 0xFF332C1C : 0xFFFFF9EC,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0x33E8C97A : 0xFFFFE7BE));
        }
        r.setPadding(Ui.dp(act, 11), Ui.dp(act, 10), Ui.dp(act, 11), Ui.dp(act, 10));
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = Ui.dp(act, 7);
        r.setLayoutParams(rlp);

        LinearLayout t = new LinearLayout(act);
        t.setOrientation(LinearLayout.VERTICAL);
        t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
        r.addView(t);

        TextView nm = new TextView(act);
        nm.setText(name);
        nm.setTextSize(13f);
        nm.getPaint().setFakeBoldText(true);
        nm.setSingleLine(true);
        nm.setTextColor(dark ? 0xFFEDEAF6 : 0xFF1B1630);
        t.addView(nm);

        TextView ds = new TextView(act);
        ds.setText(desc);
        ds.setTextSize(11.5f);
        ds.setSingleLine(true);
        ds.setEllipsize(TextUtils.TruncateAt.END);
        ds.setTextColor(dark ? 0xFF9A93AC : 0xFF6F6786);
        ds.setPadding(0, Ui.dp(act, 2), 0, 0);
        t.addView(ds);

        TextView b = new TextView(act);
        b.setText(ok ? "已具备" : "缺失");
        b.setTextSize(11f);
        b.setSingleLine(true);
        b.setIncludeFontPadding(false);
        b.getPaint().setFakeBoldText(true);
        b.setGravity(Gravity.CENTER);
        if (ok) {
            b.setTextColor(dark ? 0xFF6BE0A2 : 0xFF16864A);
            b.setBackground(flatCard(99f, dark ? 0xFF1E3327 : 0xFFDFF6E8, 0, 0));
        } else {
            b.setTextColor(dark ? 0xFFE8C97A : 0xFFB96B06);
            b.setBackground(flatCard(99f, dark ? 0xFF3A3320 : 0xFFFFE8C2, 0, 0));
        }
        b.setPadding(Ui.dp(act, 8), Ui.dp(act, 3), Ui.dp(act, 8), Ui.dp(act, 3));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.leftMargin = Ui.dp(act, 8);
        r.addView(b, blp);
        return r;
    }

    void copy(String text) {
        android.content.ClipboardManager cp = (android.content.ClipboardManager)
                act.getSystemService(Activity.CLIPBOARD_SERVICE);
        cp.setPrimaryClip(android.content.ClipData.newPlainText("link", text));
        Tip.show(act, "链接已复制");
    }

    private View spacer() {
        View v = new View(act);
        v.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, 8), 1));
        return v;
    }

    private TextView button(String text, boolean primary, View.OnClickListener l) {
        TextView b = new TextView(act);
        b.setText(text);
        b.setTextSize(11.5f);
        b.setGravity(Gravity.CENTER);
        b.setPadding(Ui.dp(act, 14), Ui.dp(act, 8), Ui.dp(act, 14), Ui.dp(act, 8));
        if (primary) {
            b.setTextColor(Color.WHITE);
            b.setBackground(Ui.gradient(act, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6));
        } else {
            b.setTextColor(Ui.textSecondary(act));
            b.setBackground(Ui.chip(act, Ui.R_BTN));
        }
        b.setOnClickListener(l);
        return b;
    }

    void refresh() {
        refreshInternal(false);
    }

    /** force=true：/user 与 /user/repos 绕过接口缓存真打网络（手动刷新 / 增删仓库后的重载）。 */
    private void refreshInternal(boolean force) {
        boolean has = GithubApi.hasToken(act);
        if (syncChip != null) syncChip.setText(has ? "正在同步" : "未登录");
        if (tokenRow != null) tokenRow.setVisibility(has ? View.GONE : View.VISIBLE);
        if (mainRow != null) mainRow.setVisibility(has ? View.VISIBLE : View.GONE);
        if (connBadge != null) connBadge.setVisibility(has ? View.VISIBLE : View.GONE);
        if (!has) {
            accountState.setText("还没登录 GitHub");
            tokenState.setText("登录后能看到自己的仓库，额度升到 5000 次/小时");
            avatar.setTag(null);
            avatar.setImageDrawable(null);
            avatar.setBackground(avatarBg());
            // 2.30.341：退出登录把上一账号的仓库数/关注者/条数/分页一起撤掉，别留旧数字
            accountRepos = -1;
            statRepos = -1;
            statFollowers = -1;
            statLogin = "";
            repoLimit = 20;
            // 2.30.467：退出后还留着上一账号的 lastRepoBody/firstRepo ——
            // 点「有描述 / 源码」小标签会把旧账号仓库重新渲染出来，Releases 快捷格也还开旧仓库。
            lastRepoBody = null;
            firstRepo = null;
            repoFilter = "all";
            paintRepoTabs();
            if (repoCount != null) repoCount.setText("—");
            paintStat();
        } else {
            String u = GithubApi.user(act);
            accountState.setText(TextUtils.isEmpty(u) ? "已登录" : "@" + u);
            tokenState.setText("令牌已安全存于本机 · 不随账号上传");
            // 2.30.341：不再每次 refresh 都 setImageDrawable(null)，头像只在没图时才铺紫底 → 不闪
            if (avatar.getDrawable() == null) avatar.setBackground(avatarBg());
        }
        load(force);
        loadQuota();
    }

    /**
     * 2.30.344：读真实 API 额度。/rate_limit 不占额度，
     * 返回 resources.core 的 limit / remaining / used / reset。
     * 先用最近一次响应头里的快照顶着，再拿接口回的准确值覆盖。
     */
    private void loadQuota() {
        final boolean hasTok = GithubApi.hasToken(act);
        long[] snap = ApiCache.quotaSnap();
        if (snap != null && snap[0] > 0 && System.currentTimeMillis() - snap[3] < 30 * 60 * 1000L
                && (hasTok || snap[0] <= 100)) {          // 2.30.346：没登录只认匿名口径
            paintQuota((int) snap[0], (int) snap[1],
                    (int) Math.max(0, snap[0] - snap[1]), snap[2], hasTok);
        }
        long now = System.currentTimeMillis();
        if (now - quotaFetchAt < 6000) return;      // 2.30.345：切页来回不重复打
        quotaFetchAt = now;
        GithubApi.raw(act, "GET", "/rate_limit", null, new GithubApi.Callback<String>() {
            @Override
            public void onResult(final String body, final String error) {
                if (body == null || body.trim().isEmpty()) return;   // 读不到就保留快照，不刷成「—」
                try {
                    JSONObject res = new JSONObject(body).optJSONObject("resources");
                    final JSONObject core = res == null ? null : res.optJSONObject("core");
                    if (core == null) return;
                    final int limit = core.optInt("limit");
                    final int remain = core.optInt("remaining");
                    final int used = core.optInt("used", Math.max(0, limit - remain));
                    final long reset = core.optLong("reset") * 1000L;
                    if (limit <= 0) return;
                    // 2.30.346：没登录却回了个上千的上限 —— 这条不是本机的匿名额度，不能用
                    if (!hasTok && limit > 100) return;
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            paintQuota(limit, remain, used, reset, hasTok);
                        }
                    });
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 2.30.344：把真实额度画上去 —— 大数字 = 剩余，额度条 = remaining/limit，下面一行 = 已用 + 重置时刻。 */
    private void paintQuota(int limit, int remain, int used, long resetAtMs, boolean hasTok) {
        if (limit <= 0) return;
        int left = Math.max(0, Math.min(limit, remain));
        int use = Math.max(0, used);
        // 2.30.345：同一条数据不重画（切页回来 refresh 会再叫一次，值没变就什么都别动 → 不闪）
        String key = (hasTok ? "t" : "a") + limit + "|" + left + "|" + use + "|" + resetAtMs;
        if (key.equals(quotaKey)) return;
        quotaKey = key;
        if (quotaNum != null) {
            quotaNum.setText(String.format(java.util.Locale.US, "%,d", left));
        }
        if (quotaLabel != null) {
            quotaLabel.setText((hasTok ? "API 剩余 / " : "匿名剩余 / ")
                    + String.format(java.util.Locale.US, "%,d", limit));
        }
        setQuota(left / (float) limit);
        if (quotaDetail != null) {
            StringBuilder sb = new StringBuilder();
            sb.append("已用 ").append(use);
            if (left <= 0) {
                // 2.30.345：官方直连额度用光 ≠ 不能用 —— 搜索/下载会自动改走镜像，这里说清
                sb.append(" · 已用尽");
                if (resetAtMs > 0) {
                    java.util.Calendar cal = java.util.Calendar.getInstance();
                    cal.setTimeInMillis(resetAtMs);
                    sb.append(" · ").append(String.format(java.util.Locale.US, "%02d:%02d",
                            cal.get(java.util.Calendar.HOUR_OF_DAY),
                            cal.get(java.util.Calendar.MINUTE))).append(" 重置");
                }
                sb.append(" · 搜索已自动走镜像，不影响");
            } else if (resetAtMs > 0) {
                long ms = resetAtMs - System.currentTimeMillis();
                long min = Math.max(0, ms / 60000L);
                java.util.Calendar cal = java.util.Calendar.getInstance();
                cal.setTimeInMillis(resetAtMs);
                String hhmm = String.format(java.util.Locale.US, "%02d:%02d",
                        cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE));
                sb.append(" · ").append(hhmm).append(" 重置");
                if (ms > 0) sb.append(" · 约 ").append(Math.max(1, min)).append(" 分钟后恢复");
            }
            quotaDetail.setText(sb.toString());
        }
    }

    private void load(boolean force) {
        final int token = ++loadToken;
        if (!GithubApi.hasToken(act)) {
            lastRepoBody = null;
            firstRepo = null;
            repoBox.removeAllViews();
            repoBox.addView(hint("登录后这里会列出你的仓库，点开就能直接下载发行版。"));
            return;
        }
        Gh.get(act, "https://api.github.com/user", force, new Gh.Cb() {
            @Override
            public void on(String body, String error) {
                try {
                    if (body != null) {
                        JSONObject o = new JSONObject(body);
                        final String login = o.optString("login");
                        final String url = o.optString("avatar_url");
                        final int followers = o.optInt("followers");
                        final int pubRepos = o.optInt("public_repos", 0);
                        final int privRepos = o.optInt("total_private_repos", 0);
                        act.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (token != loadToken) return;   // 过期的响应直接丢
                                // 2.30.342：/user 返回的就是令牌主人本人 —— 本地记的登录名跟它对不上就以它为准
                                if (!TextUtils.isEmpty(login) && !login.equals(GithubApi.user(act))) {
                                    try {
                                        GithubApi.saveToken(act, GithubApi.token(act), login);
                                    } catch (Throwable ignored) {
                                    }
                                }
                                accountState.setText("@" + login);
                                statLogin = login;
                                statFollowers = followers;
                                accountRepos = pubRepos + Math.max(0, privRepos);
                                if (tokenState != null) tokenState.setText("令牌已安全存于本机 · 不随账号上传");
                                if (syncChip != null) syncChip.setText("刚刚同步");
                                paintStat();
                                // 2.30.341：同 URL 不重画；先吃内存缓存，命中直接贴，不走 load → 不闪
                                if (avatar != null && !TextUtils.isEmpty(url) && !url.equals(avatar.getTag())) {
                                    avatar.setTag(url);
                                    Bitmap hit = ImageLoader.cached(url);
                                    if (hit != null) {
                                        avatar.setBackground(null);
                                        avatar.setImageBitmap(hit);
                                    } else {
                                        ImageLoader.load(url, new ImageLoader.Callback() {
                                            @Override
                                            public void onLoaded(final Bitmap bmp) {
                                                if (bmp == null || avatar == null) return;
                                                if (!url.equals(avatar.getTag())) return;  // 换号/换头像，旧回包丢掉
                                                avatar.setBackground(null);
                                                avatar.setImageBitmap(bmp);
                                            }
                                        });
                                    }
                                }
                            }
                        });
                    } else if (error != null) {
                        act.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (token != loadToken) return;
                                tokenState.setText("读不到账号信息：" + error);
                                if (syncChip != null) syncChip.setText("同步失败");   // 2.30.341：别卡在「正在同步」
                            }
                        });
                    }
                } catch (Exception ignored) {
                }
            }
        });
        Gh.get(act, "https://api.github.com/user/repos?per_page=100&sort=updated&affiliation=owner",
                force, new Gh.Cb() {
                    @Override
                    public void on(String body, String error) {
                        act.runOnUiThread(new Runnable() {
                            @Override
                            public void run() {
                                if (token != loadToken) return;
                                fillRepos(body, error);
                            }
                        });
                    }
                });
    }

    /** 额度条宽度：没真实接口，只按「有令牌 86% / 没令牌空」画一段，不做假数字。 */
    private void setQuota(final float ratio) {
        quotaRatio = Math.max(0f, Math.min(1f, ratio));
        if (quotaFill == null) return;
        quotaFill.post(new Runnable() {
            @Override
            public void run() {
                applyQuota();
            }
        });
    }

    /** 2.30.341：按 track 当前宽度重画额度条；宽还没量出来就等 onLayoutChange 再叫。 */
    private void applyQuota() {
        if (quotaFill == null) return;
        android.view.ViewParent p = quotaFill.getParent();
        if (!(p instanceof View)) return;
        int w = ((View) p).getWidth();
        if (w <= 0) return;
        android.view.ViewGroup.LayoutParams lp = quotaFill.getLayoutParams();
        int nw = (int) (w * quotaRatio);
        if (lp.width != nw) {
            lp.width = nw;
            quotaFill.setLayoutParams(lp);
        }
    }

    /** 2.30.196：数字不再拼成一句话，改填三格台账；读不到就显示「—」而不是撤掉。 */
    private void paintStat() {
        if (statRepoNum != null) {
            int n = Math.max(accountRepos, statRepos);   // 2.30.341：总数优先，列表条数兜底
            String v = n >= 0 ? String.valueOf(n) : "—";
            if (!TextUtils.equals(statRepoNum.getText(), v)) {
                statRepoNum.setText(v);
                statRepoNum.setAlpha(0.4f);
                statRepoNum.animate().alpha(1f).setDuration(160).start();
            }
        }
        if (statFanNum != null) {
            String v = statFollowers >= 0 ? String.valueOf(statFollowers) : "—";
            if (!TextUtils.equals(statFanNum.getText(), v)) {
                statFanNum.setText(v);
                statFanNum.setAlpha(0.4f);
                statFanNum.animate().alpha(1f).setDuration(160).start();
            }
        }
    }

    private void fillRepos(String body, String error) {
        if (repoBox == null) return;
        if (body == null || body.trim().isEmpty()) {
            lastRepoBody = null;
            firstRepo = null;
            statRepos = -1;          // 读不到就把顶部数字撤掉，别留上一次的旧值
            if (repoCount != null) repoCount.setText("—");   // 2.30.341：条数胶囊也别留旧数字
            paintStat();
            repoBox.removeAllViews();
            repoBox.addView(hint(error == null ? "没有读到仓库" : "读不到仓库：" + error));
            return;
        }
        lastRepoBody = body;
        repoLimit = 20;             // 2.30.341：新数据回来，分页从头算
        renderRepos(body);
    }

    /**
     * 2.30.218 照稿重渲染仓库卡：语言点 + 仓库名 + 可见性 →（右侧）★ 胶囊 + 圆箭头，
     * 下面两行说明，再下面一行「主语言 / 更新」，最后整卡一条浅紫 footer。
     * mini-tab 切筛选也走这里，不再打网络。
     */
    private void renderRepos(String body) {
        if (repoBox == null) return;
        boolean dark = Ui.isDark(act);
        repoBox.removeAllViews();
        firstRepo = null;

        JSONArray arr;
        try {
            arr = new JSONArray(body);
        } catch (Exception e) {
            statRepos = -1;
            if (repoCount != null) repoCount.setText("—");
            paintStat();
            repoBox.addView(hint("解析仓库列表失败"));
            return;
        }

        if (arr.length() == 0) {
            statRepos = 0;
            if (repoCount != null) repoCount.setText("0");
            if (repoHead != null) repoHead.setText("我的仓库");
            paintStat();
            repoBox.addView(emptyRepos());
            return;
        }

        int added = 0;
        int shown = 0;
        int matched = 0;   // 2.30.341：过滤后命中的总数（含还没渲染的）
        for (int i = 0; i < arr.length(); i++) {
            final JSONObject o = arr.optJSONObject(i);
            if (o == null) continue;
            final String full = o.optString("full_name");
            final String desc = Js.clean(o.optString("description"));   // JSON null 不再显示字面量 null
            final String lang = Js.clean(o.optString("language"));
            final boolean priv = o.optBoolean("private");
            final long sizeKb = o.optLong("size");
            final String pushed = Js.clean(o.optString("pushed_at"));
            final String updated = Js.clean(o.optString("updated_at"));
            final int stars = o.optInt("stargazers_count");
            added++;

            // mini-tab 过滤
            if ("desc".equals(repoFilter) && TextUtils.isEmpty(desc)) continue;
            if ("src".equals(repoFilter) && TextUtils.isEmpty(lang)) continue;

            matched++;
            if (shown >= repoLimit) continue;   // 2.30.341：超出一屏先不建行，底部给「显示更多」

            final Repo repoObj = Repo.of(full, desc);
            if (firstRepo == null) firstRepo = repoObj;

            // 稿 .repo-card：独立白卡 16dp 圆角 + 1px 边，左「● 名字 / 描述」，右「★ N」胶囊
            LinearLayout r = new LinearLayout(act);
            r.setOrientation(LinearLayout.HORIZONTAL);
            r.setGravity(Gravity.CENTER_VERTICAL);
            r.setBackground(flatCard(16f, dark ? 0xFF1D2229 : 0xFFFFFFFF,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0x1FFFFFFF : 0xFFECE6FB));
            r.setPadding(Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 12), Ui.dp(act, 12));
            LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
            rlp.bottomMargin = Ui.dp(act, 8);
            r.setLayoutParams(rlp);
            Anim.press(r, 0.985f);

            LinearLayout t = new LinearLayout(act);
            t.setOrientation(LinearLayout.VERTICAL);
            t.setLayoutParams(new LinearLayout.LayoutParams(0, -2, 1f));
            r.addView(t);

            // 名字行：语言点 + 名 + 可见性
            LinearLayout titleLine = new LinearLayout(act);
            titleLine.setOrientation(LinearLayout.HORIZONTAL);
            titleLine.setGravity(Gravity.CENTER_VERTICAL);
            t.addView(titleLine);

            View dot = new View(act);
            android.graphics.drawable.GradientDrawable dg =
                    new android.graphics.drawable.GradientDrawable();
            dg.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            dg.setColor(TextUtils.isEmpty(lang) ? (dark ? 0xFF5B6270 : 0xFFB3A9C2) : langColor(lang));
            dot.setBackground(dg);
            LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(Ui.dp(act, 8), Ui.dp(act, 8));
            dlp.rightMargin = Ui.dp(act, 6);
            titleLine.addView(dot, dlp);

            TextView n = new TextView(act);
            n.setText(shortName(full));
            n.setTextSize(14f);
            n.setTextColor(Ui.textPrimary(act));
            n.getPaint().setFakeBoldText(true);
            n.setSingleLine(true);
            n.setEllipsize(TextUtils.TruncateAt.END);
            titleLine.addView(n, new LinearLayout.LayoutParams(-2, -2));

            TextView vis = new TextView(act);
            vis.setText(priv ? "私有" : "公开");
            vis.setTextSize(9f);
            vis.setSingleLine(true);
            vis.setIncludeFontPadding(false);
            vis.getPaint().setFakeBoldText(true);
            vis.setGravity(Gravity.CENTER);
            vis.setTextColor(dark ? 0xFFB4ABBF : 0xFF786C8F);
            vis.setBackground(flatCard(5f, dark ? 0xFF2A2F38 : 0xFFF2EEF9, 0, 0));
            vis.setPadding(Ui.dp(act, 5), Ui.dp(act, 1), Ui.dp(act, 5), Ui.dp(act, 1));
            LinearLayout.LayoutParams vlp = new LinearLayout.LayoutParams(-2, -2);
            vlp.leftMargin = Ui.dp(act, 6);
            titleLine.addView(vis, vlp);

            // 描述行：稿里「无描述 · 更新于 12-29」——空仓库把更新日期挂在「无描述」后面
            boolean emptyRepo = sizeKb <= 0 && TextUtils.isEmpty(pushed);
            String when = shortDate(TextUtils.isEmpty(pushed) ? updated : pushed);
            String descText;
            if (TextUtils.isEmpty(desc)) {
                descText = "无描述" + (TextUtils.isEmpty(when) ? "" : " · 更新于 " + when);
            } else {
                descText = desc;
            }
            TextView d = new TextView(act);
            d.setText(descText);
            if (!TextUtils.isEmpty(desc)) AutoTr.into(act, d, desc);
            d.setTextSize(11.5f);
            d.setTextColor(dark ? 0xFF9A93AC : 0xFF817996);
            d.setMaxLines(2);
            d.setEllipsize(TextUtils.TruncateAt.END);
            d.setLineSpacing(Ui.dp(act, 2), 1.05f);
            d.setPadding(0, Ui.dp(act, 3), 0, 0);
            t.addView(d);

            // 右侧：★ N 胶囊（0 星走灰底，稿里就是灰的）
            TextView star = new TextView(act);
            star.setText("★ " + stars);
            star.setTextSize(11.5f);
            star.setSingleLine(true);
            star.setIncludeFontPadding(false);
            star.getPaint().setFakeBoldText(true);
            star.setGravity(Gravity.CENTER);
            if (stars > 0) {
                star.setTextColor(dark ? 0xFFE8C97A : 0xFFB96B06);
                star.setBackground(flatCard(99f, dark ? 0xFF3A3320 : 0xFFFFF4E2,
                        Math.max(1, Ui.dp(act, 1)), dark ? 0x33E8C97A : 0xFFFFE3BA));
            } else {
                star.setTextColor(dark ? 0xFF9A93AC : 0xFF7C7494);
                star.setBackground(flatCard(99f, dark ? 0xFF262B33 : 0xFFF1EEF8,
                        Math.max(1, Ui.dp(act, 1)), dark ? 0x1FFFFFFF : 0xFFE8E0F3));
            }
            star.setPadding(Ui.dp(act, 8), Ui.dp(act, 3), Ui.dp(act, 8), Ui.dp(act, 3));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
            slp.leftMargin = Ui.dp(act, 8);
            r.addView(star, slp);

            repoBox.addView(r);
            shown++;

            r.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    RepoManager.openRepo(act, repoObj);
                }
            });
            r.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    RepoManager.repoMenu(act, repoObj, new Runnable() {
                        @Override
                        public void run() {
                            reload();
                        }
                    });
                    return true;
                }
            });
        }

        if (shown == 0) {
            // 筛选后一条都不剩：给一句话，不留白
            repoBox.addView(hint("src".equals(repoFilter)
                    ? "这些仓库都没标主语言，切「全部」看"
                    : "这些仓库都没写描述，切「全部」看"));
        }

        if (matched > shown) {
            final int rest = matched - shown;
            TextView more = new TextView(act);
            more.setText("显示更多（还有 " + rest + " 个）");
            more.setTextSize(12.5f);
            more.setGravity(Gravity.CENTER);
            more.setSingleLine(true);
            more.setIncludeFontPadding(false);
            more.getPaint().setFakeBoldText(true);
            more.setTextColor(dark ? 0xFFC5BAF3 : 0xFF5745CF);
            more.setBackground(flatCard(13f, dark ? 0xFF262B3A : 0xFFF4EFFC,
                    Math.max(1, Ui.dp(act, 1)), dark ? 0x24FFFFFF : 0xFFDFD5F4));
            more.setPadding(0, Ui.dp(act, 11), 0, Ui.dp(act, 11));
            LinearLayout.LayoutParams mlp = new LinearLayout.LayoutParams(-1, -2);
            mlp.topMargin = Ui.dp(act, 2);
            more.setLayoutParams(mlp);
            Anim.press(more, 0.985f);
            more.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    repoLimit += 40;
                    if (lastRepoBody != null) renderRepos(lastRepoBody);
                }
            });
            repoBox.addView(more);
        }

        statRepos = added;
        if (repoCount != null) repoCount.setText(String.valueOf(added));
        if (repoHead != null) repoHead.setText("我的仓库");
        paintStat();
    }

    /** 2026-12-30T12:34:56Z → 12-30（只留月日，列表里不占宽）。 */
    private String shortDate(String iso) {
        if (TextUtils.isEmpty(iso) || iso.length() < 10) return "";
        try {
            return iso.substring(5, 7) + "-" + iso.substring(8, 10);
        } catch (Throwable e) {
            return "";
        }
    }

    /** 行间细线：跟稿里 .repo-row + .repo-row 的 1px 分隔一致。 */
    private View thinLine() {
        View v = new View(act);
        v.setBackgroundColor(Ui.isDark(act) ? 0x14FFFFFF : 0xFFF2ECF8);
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(act, 1f))));
        return v;
    }

    /** 2.30.196：仓库名去掉 owner 前缀，只留仓库名（这页列的全是自己名下的）。 */
    private String shortName(String full) {
        if (full == null) return "";
        int slash = full.indexOf('/');
        return slash > 0 && slash < full.length() - 1 ? full.substring(slash + 1) : full;
    }

    /** 语言色点：常见几种按 GitHub 官方语言色，其它落到极弱灰，不乱猜。 */
    private int langColor(String lang) {
        if (lang == null) return Ui.textHint(act);
        if ("Java".equals(lang)) return 0xFFB07219;
        if ("Kotlin".equals(lang)) return 0xFFA97BFF;
        if ("Dart".equals(lang)) return 0xFF00B4AB;
        if ("JavaScript".equals(lang)) return 0xFFF1E05A;
        if ("TypeScript".equals(lang)) return 0xFF3178C6;
        if ("Python".equals(lang)) return 0xFF3572A5;
        if ("HTML".equals(lang)) return 0xFFE34C26;
        if ("CSS".equals(lang)) return 0xFF563D7C;
        if ("Shell".equals(lang)) return 0xFF89E051;
        if ("C".equals(lang)) return 0xFF555555;
        if ("C++".equals(lang)) return 0xFFF34B7D;
        if ("Go".equals(lang)) return 0xFF00ADD8;
        if ("Rust".equals(lang)) return 0xFFDEA584;
        if ("Swift".equals(lang)) return 0xFFF05138;
        return Ui.textHint(act);
    }

    /** 行间分割线：1dp #33B4C6D7（与关注页同一支颜色）。 */
    private View divider() {
        View v = new View(act);
        v.setBackgroundColor(Ui.glassLine(act));
        v.setLayoutParams(new LinearLayout.LayoutParams(-1, Math.max(1, Ui.dp(act, 1f))));
        return v;
    }

    private TextView hint(String text) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(10.5f);
        t.setTextColor(Ui.textTertiary(act));
        t.setLineSpacing(Ui.dp(act, 2), 1f);
        t.setPadding(0, Ui.dp(act, 4), 0, Ui.dp(act, 4));
        return t;
    }

    /**
     * 2.30.450：粘贴令牌改标准居中大圆角白卡（CenterSheet 同款壳）：把手 + 标题 + 副行 + ✕，
     * 圆角输入框（聚焦蓝边），底部 取消 / 保存并验证 两枚 40dp 圆角按钮，存进去立刻验证。
     */
    private void paste() {
        final boolean dark = Ui.isDark(act);
        final android.app.Dialog d = new SheetDialog(act);
        d.requestWindowFeature(android.view.Window.FEATURE_NO_TITLE);
        LinearLayout card = CenterSheet.card(act, d, "粘贴 GitHub 令牌",
                "到「获取令牌」页面生成后复制，粘到这里；只要勾了 repo 就能下载和发版。");

        final android.widget.EditText in = CenterSheet.input(act, "ghp_…", GithubApi.token(act), false);
        in.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_VARIATION_PASSWORD);
        in.setTextSize(13f);
        card.addView(in, new LinearLayout.LayoutParams(-1, Ui.dp(act, 42)));

        TextView tip = new TextView(act);
        tip.setText("令牌只存在本机，不会上传到别处。");
        tip.setTextSize(10.5f);
        tip.setTextColor(dark ? 0xFF9BA7B8 : 0xFF64748B);
        tip.setPadding(Ui.dp(act, 2), Ui.dp(act, 8), 0, 0);
        card.addView(tip);

        LinearLayout acts = new LinearLayout(act);
        acts.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, -2);
        alp.topMargin = Ui.dp(act, 14);
        card.addView(acts, alp);

        TextView cancel = CenterSheet.ghostBtn(act, "取消");
        cancel.setTextSize(13.5f);
        cancel.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                d.dismiss();
            }
        });
        acts.addView(cancel, new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1f));

        View gap = new View(act);
        gap.setLayoutParams(new LinearLayout.LayoutParams(Ui.dp(act, 9), 1));
        acts.addView(gap);

        TextView save = CenterSheet.primaryBtn(act, "保存并验证");
        save.setTextSize(13.5f);
        save.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                String t = in.getText().toString().trim();
                if (t.isEmpty()) {
                    Tip.show(act, "先粘一个令牌进来");
                    return;
                }
                GithubApi.verify(act, t, new GithubApi.Callback<String>() {
                    @Override
                    public void onResult(String login, String error) {
                        if (login == null || login.trim().isEmpty()) {
                            Tip.show(act, "验证失败：" + (error == null ? "令牌无效" : error), true);
                            return;
                        }
                        GithubApi.saveToken(act, t, login.trim());
                        UpdateWatch.forceNext();
                        d.dismiss();
                        refresh();
                        Tip.show(act, "已登录 @" + login.trim());
                    }
                });
            }
        });
        acts.addView(save, new LinearLayout.LayoutParams(0, Ui.dp(act, 40), 1.3f));

        d.setContentView(card);
        CenterSheet.prepare(act, d, card, 0);
        Ui.showSafe(d);
    }
}
