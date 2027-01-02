package com.xunliu.downloader;

import android.app.Activity;
import android.content.Intent;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import com.xunliu.downloader.log.Track;

import java.util.ArrayList;
import java.util.List;

/**
 * 「我的关注」页（2.25.2）：把原来那个独立页面（FollowActivity + activity_follow.xml）
 * 原封不动搬进首页的关注面板 —— 同一份布局、同一份构建逻辑，不再有第二套界面。
 *
 * 结构：顶栏（27sp 大标题「我的关注」+ 浅玻璃「检查更新」胶囊）→ 一行副标题
 * → 类型 chips（全部 / 可更新 N / 已最新 N / APK / IPA）→ 一整张玻璃卡，
 * 卡内分段「可更新 / 已是最新 / 正在查询 / 未安装」，每段标题带数量与 ∨ 可收起展开。
 *
 * 数据：关注记录 + 本机已装的识别应用（用系统权限查，不需要在本软件里关注过）合并判定。
 */
public final class FollowPage {

    private final Activity act;
    private final android.widget.FrameLayout host;
    /** activity_follow.xml 的根（整页，含顶栏）。 */
    private final View page;

    private LinearLayout list;
    private LinearLayout filters;
    private View empty;
    private TextView summary;
    private android.widget.ScrollView scroll;
    /** 平台维度：全部 / APK / IPA（沿用旧名 typeFilter，语义已经是「平台」）。 */
    private String typeFilter = "全部";
    /** 2.30.216：状态维度与平台拆开 —— ""全看 / upd / ok / none，两个维度互不干扰。 */
    private String stateFilter = "";
    /** 顶部分类标签上的计数（全部 / 可更新 / 已最新），build() 算完再回填。 */
    private int cntAll = 0, cntUpd = 0, cntOk = 0;
    private int cntNone;
    /** 哪些分组被用户收起来了（key: upd / ok / wait / none）。 */
    private final java.util.HashSet<String> collapsedGroups = new java.util.HashSet<>();
    { collapsedGroups.add("unk"); }   // 未识别动辄上百条：默认收起，点标题才展开
    /** 2.30.339：上次全量重扫的时间。切回关注 tab 8 秒内不再作废缓存，免得每次都是「先白一下再出列表」。 */
    private long lastScanAt = 0;

    public FollowPage(Activity act, android.widget.FrameLayout host) {
        this.act = act;
        this.host = host;
        page = android.view.LayoutInflater.from(act).inflate(R.layout.activity_follow, host, false);
        // 整页底跟着风格走（液态玻璃 = GitApps 那种近白浅灰），XML 里那层静态极光要撤掉
        page.setBackground(Ui.pageBg(act));
        try {
            View first = ((android.view.ViewGroup) page).getChildAt(0);
            if (first != null) first.setBackground(null);
        } catch (Throwable ignored) {
        }
        host.addView(page, new android.widget.FrameLayout.LayoutParams(-1, -1));
        initViews();
    }

    private void initViews() {
        list = page.findViewById(R.id.list);
        if (list != null) {
            // 2.30.208：这条 setBackground 才是「大卡还在」的真凶 —— XML 里已经摘掉 bg_glass_card，
            // 但这里又铺了一张 softGlass 24dp 玻璃卡，把整页盖成一整面白墙。
            // 拆卡后容器必须完全透明，白底只由每行的 rowCard() 出。
            list.setBackground(null);
            list.setElevation(0f);
            list.setClipToPadding(false);
        }
        filters = page.findViewById(R.id.filters);
        empty = page.findViewById(R.id.empty);
        summary = page.findViewById(R.id.summary);
        scroll = page.findViewById(R.id.scroll);
        if (scroll != null) scroll.setClipToPadding(false);

        // 2.30.127：xml 里这两块是写死的静态 drawable（整页玻璃卡白底 + 蓝色「检查更新」胶囊），
        // 换主题一点不变。这里换成主题化版本，并撤掉 list 的 elevation —— 那 4dp 阴影就是卡上方那道硬线。
        View rcBtn = page.findViewById(R.id.recheck);
        if (rcBtn != null) {
            // 2.30.216：照稿 —— 34dp 圆胶囊，白/浅紫底 + 1px 边 + 主题色字
            rcBtn.setBackground(pillBg(false));
            try {
                ((android.widget.TextView) rcBtn).setTextColor(Theme.accent(act));
            } catch (Throwable ignored) {
            }
        }

        // tab 里没有「返回上一页」这回事：返回键收起来，标题自然左对齐
        View back = page.findViewById(R.id.back);
        if (back != null) back.setVisibility(View.GONE);

        View recheck = page.findViewById(R.id.recheck);
        if (recheck != null) {
            recheck.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Track.click("FollowPage", "立即检查更新");
                    checkNow();
                }
            });
        }
        if (summary != null) {
            summary.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    diagnose();
                    return true;
                }
            });
        }
        buildFilters();
        buildPlatRow();
        ensureRemotes();
    }

    private boolean remoting = false;

    /**
     * 补齐「作者最新版本」：关注时没记 tag、或者检查还没跑过的，这里主动问一次 GitHub，
     * 否则版本比不了，页面上就永远只会显示「可下载」，看不到「可更新」。
     */
    private void ensureRemotes() {
        if (remoting) return;
        final List<Follows.Item> need = new ArrayList<>();
        for (Follows.Item it : Follows.all(act)) {
            if ("IPA".equals(kindOf(it))) continue;
            if (TextUtils.isEmpty(it.remote())) need.add(it);
        }
        if (need.isEmpty()) return;
        remoting = true;
        // 2.30.339：以前每回来一个仓库就 rebuild() 一次，关注 20 个等于把整页全量重建 20 遍。
        // 现在数着数：全部回来（成功失败都算）只重建一次。
        final java.util.concurrent.atomic.AtomicInteger left =
                new java.util.concurrent.atomic.AtomicInteger(need.size());
        final java.util.concurrent.atomic.AtomicBoolean doneOnce =
                new java.util.concurrent.atomic.AtomicBoolean(false);
        final Runnable finish = new Runnable() {
            @Override
            public void run() {
                if (!doneOnce.compareAndSet(false, true)) return;
                remoting = false;
                // 2.30.466：正常回调在 MAIN，但外层 catch 是在 follow-remotes 后台线程直接调 finish，
                // 那里直接 rebuild() 等于后台线程摸 View。统一回主线程再刷。
                act.runOnUiThread(new Runnable() {
                    @Override
                    public void run() {
                        if (!act.isFinishing()) rebuild();
                    }
                });
            }
        };
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    for (final Follows.Item it : need) {
                        GithubClient.release(it.repo(), new GithubClient.Callback<Release>() {
                            @Override
                            public void onResult(Release rel, String error) {
                                try {
                                    if (rel != null && !TextUtils.isEmpty(rel.tag)) {
                                        Follows.markLatest(act, it.full, rel.tag);
                                    }
                                } catch (Throwable ignored) {
                                }
                                if (left.decrementAndGet() <= 0) finish.run();
                            }
                        });
                    }
                } catch (Throwable ignored) {
                    finish.run();
                }
            }
        }, "follow-remotes").start();
    }

    /** 长按顶部统计：把「看到几个应用、匹配到哪个包、为什么」摊开，方便排错。 */
    private void diagnose() {
        int[] n = Detect.counts(act);
        StringBuilder sb = new StringBuilder();
        sb.append("本机可扫到应用 ").append(n[0]).append(" 个（第三方 ").append(n[1]).append(" 个）");
        sb.append("\n下载目录里的安装包 ").append(LocalPacks.all(act).size()).append(" 个");
        sb.append("\n本地索引（仓库→真实包名）").append(PkgIndex.size(act)).append(" 条\n");
        for (Follows.Item it : Follows.all(act)) {
            String remote = Ver.strip(it.remote());
            Detect.Result r = Detect.of(act, it.repo(), it, remote);
            LocalPacks.Pack lp = LocalPacks.find(act, it.name, it.full);
            sb.append("\n· ").append(it.name)
                    .append(remote.isEmpty() ? "（作者版本未知）" : "（作者最新 " + Ver.show(remote, "?") + "）");
            if (r.exists()) {
                sb.append("\n   本机：").append(r.pkg).append(" ").append(Ver.show(r.ver, "?"))
                        .append(" · 可信度 ").append(r.score)
                        .append(r.why.isEmpty() ? "" : " · " + r.why);
                if (!remote.isEmpty()) {
                    sb.append("\n   比较：").append(Ver.cmp(remote, r.ver) > 0 ? "本机偏旧，可更新"
                            : (Ver.cmp(remote, r.ver) == 0 ? "已是最新" : "本机更新"));
                }
            } else {
                String idx = PkgIndex.pkg(act, it.full);
                sb.append("\n   本机：未匹配到已安装应用")
                        .append(idx.isEmpty() ? "（索引里还没有这个仓库的包名）"
                                : "（索引包名 " + idx + "，系统里没装）");
            }
            if (lp != null) sb.append("\n   本地包：").append(lp.name).append(" v").append(lp.ver);
        }
        sb.append("\n\n判定规则（1.79 起）：只认硬信号——应用名全等、只多一个已知后缀、包名某一段就是仓库名，或命中两个以上关键词；"
                + "只有一个词重合、名字只是有点像的，一律判「本机未匹配」。iOS / Swift 工程不参与安卓匹配。"
                + "\n如果某个应用明明装了却没认出来，长按那一条 →「手动指定本机已安装的应用」，绑定一次以后就准了。");
        MenuSheet.text(act, "本机识别诊断", sb.toString(), "清掉误记的包名并重扫", new Runnable() {
            @Override
            public void run() {
                // 以前被宽匹配写进去的「仓库=包名」记忆可能一直是错的，这里一键清空重新认
                Follows.clearLearnedPkg(act);
                Detect.invalidate();
                LocalPacks.invalidate();
                Detect.warm(act.getApplicationContext(), new Runnable() {
                    @Override
                    public void run() {
                        rebuild();
                        if (!act.isFinishing()) diagnose();
                    }
                });
            }
        });
    }

    /**
     * 2.30.216：状态筛选照稿重做 —— 30dp 高白底 pill，右边挂一枚计数小胶囊；
     * 选中变实心渐变 + 阴影，计数胶囊转半透明白。
     *
     * 原来这里把「状态」和「平台」塞进同一排 5 个 chip，等于逼用户在一个维度里选两件事。
     * 现在状态只留四个（全部 / 可更新 / 已最新 / 未安装），平台挪到下面一整条分段控件。
     */
    private void buildFilters() {
        filters.removeAllViews();
        final String[] keys = {"", "upd", "ok", "none"};
        final String[] labels = {"全部", "可更新", "已最新", "未安装"};
        final int[] nums = {cntAll, cntUpd, cntOk, cntNone};
        for (int i = 0; i < labels.length; i++) {
            final String key = keys[i];
            boolean on = key.equals(stateFilter == null ? "" : stateFilter);

            LinearLayout pill = new LinearLayout(act);
            pill.setOrientation(LinearLayout.HORIZONTAL);
            pill.setGravity(android.view.Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(act, 30));
            lp.rightMargin = Ui.dp(act, 6);
            pill.setLayoutParams(lp);
            pill.setPadding(Ui.dp(act, 11), 0, Ui.dp(act, 8), 0);
            pill.setClickable(true);
            Anim.press(pill, 0.96f);

            TextView label = new TextView(act);
            label.setText(labels[i]);
            label.setTextSize(11.5f);
            label.setSingleLine(true);
            label.setIncludeFontPadding(false);
            label.setTextColor(on ? 0xFFFFFFFF : Ui.textSecondary(act));
            label.getPaint().setFakeBoldText(true);
            pill.addView(label, new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

            int n = nums[i];
            if (n > 0) {
                TextView cnt = new TextView(act);
                cnt.setText(String.valueOf(n));
                cnt.setTextSize(10f);
                cnt.setGravity(android.view.Gravity.CENTER);
                cnt.setIncludeFontPadding(false);
                cnt.setMinWidth(Ui.dp(act, 15));
                cnt.setPadding(Ui.dp(act, 4), Ui.dp(act, 1), Ui.dp(act, 4), Ui.dp(act, 1));
                cnt.getPaint().setFakeBoldText(true);
                if (on) {
                    cnt.setTextColor(0xFFFFFFFF);
                    cnt.setBackground(Ui.solid(act, 99f, 0x38FFFFFF));
                } else {
                    cnt.setTextColor(Theme.accent(act));
                    cnt.setBackground(Ui.solid(act, 99f,
                            Ui.isDark(act) ? Ui.withAlpha(Theme.accent(act), 0x33)
                                    : 0xFFF0EBFA));
                }
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                        LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
                clp.leftMargin = Ui.dp(act, 4);
                pill.addView(cnt, clp);
            }

            if (on) {
                pill.setBackground(Ui.gradient(act, 99f, Theme.accent(act), Theme.accentDeep(act)));
                if (!Ui.isDark(act)) {
                    try {
                        pill.setElevation(Ui.dp(act, 2));
                    } catch (Throwable ignored) {
                    }
                }
            } else {
                pill.setBackground(pillBg(false));
            }

            pill.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    stateFilter = key;
                    buildFilters();
                    rebuild();
                }
            });
            filters.addView(pill);
        }
    }

    /** 未选中的 pill 底：白底 + 1px 淡紫边（深色走浅一档的卡片色）。 */
    private android.graphics.drawable.Drawable pillBg(boolean solid) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(act, 99f));
        g.setColor(solid ? Theme.accent(act) : (Ui.isDark(act) ? 0xFF20242C : 0xFFFFFFFF));
        g.setStroke(Ui.dp(act, 1f),
                Ui.isDark(act) ? Ui.withAlpha(Theme.accent(act), 0x3D) : 0xFFE6DFF2);
        return g;
    }

    /**
     * 平台分段 + 排序提示：一体分段（浅底槽 + 白色滑块），跟状态 pill 分成两行。
     * 平台是「看哪个平台的东西」，状态是「看哪个状态的」，两件事不该挤一起。
     */
    private void buildPlatRow() {
        LinearLayout box = page.findViewById(R.id.segBox);
        if (box == null) return;
        box.removeAllViews();
        android.graphics.drawable.GradientDrawable track =
                new android.graphics.drawable.GradientDrawable();
        track.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        track.setCornerRadius(Ui.dp(act, 99f));
        track.setColor(Ui.isDark(act) ? 0xFF262B33 : 0xFFEDE8F7);
        box.setBackground(track);
        box.setPadding(Ui.dp(act, 2), Ui.dp(act, 2), Ui.dp(act, 2), Ui.dp(act, 2));

        final String[] plats = {"全部", "APK", "IPA"};
        final String[] names = {"全部平台", "APK", "IPA"};
        for (int i = 0; i < plats.length; i++) {
            final String p = plats[i];
            boolean on = p.equals(typeFilter);
            TextView seg = new TextView(act);
            seg.setText(names[i]);
            seg.setTextSize(10.5f);
            seg.setGravity(android.view.Gravity.CENTER);
            seg.setSingleLine(true);
            seg.setIncludeFontPadding(false);
            seg.setPadding(Ui.dp(act, 10), Ui.dp(act, 4), Ui.dp(act, 10), Ui.dp(act, 4));
            if (on) {
                seg.setTextColor(Theme.accent(act));
                seg.setBackground(Ui.solid(act, 99f, Ui.isDark(act) ? 0xFF171A20 : 0xFFFFFFFF));
                seg.getPaint().setFakeBoldText(true);
            } else {
                seg.setTextColor(Ui.textSecondary(act));
                seg.setBackground(null);
            }
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(act, 2);
            seg.setLayoutParams(lp);
            seg.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (p.equals(typeFilter)) return;
                    typeFilter = p;
                    buildPlatRow();
                    rebuild();
                }
            });
            box.addView(seg);
        }

        TextView sortTip = page.findViewById(R.id.sortTip);
        if (sortTip != null) {
            sortTip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Tip.show(act, "当前按「最近更新 / 最近加入」排，点这里暂时不换序");
                }
            });
        }
    }

    public void onShow() {
        // 2.30.339：Follows.learn 要 getPackageArchiveInfo 扫下载目录里的 APK —— 以前每次切回这个 tab
        // 都在主线程扫一遍，切一次顿一下。挪到后台，学完再重画。
        new Thread(new Runnable() {
            @Override
            public void run() {
                try {
                    Follows.learn(act);
                } catch (Throwable ignored) {
                }
                if (!act.isFinishing()) {
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            if (!act.isFinishing()) rebuild();
                        }
                    });
                }
            }
        }, "follow-learn-ui").start();
        // 2.30.339：以前每次切回关注 tab 都 Detect.invalidate() 把缓存作废 → rebuild 立刻看见「没缓存」
        // → 列表清成「正在读取本机已安装的应用…」等重扫回来，切一次白一次。
        // 现在 8 秒内只重画不清缓存；过了 8 秒才真重扫一遍。
        boolean rescan = System.currentTimeMillis() - lastScanAt > 8000L;
        if (rescan) {
            lastScanAt = System.currentTimeMillis();
            Detect.invalidate();
            LocalPacks.invalidate();
        }
        // 应用清单在后台读，读完自动重建列表：主线程读包会在机型多的手机上顿一下
        Detect.warm(act.getApplicationContext(), new Runnable() {
            @Override
            public void run() {
                if (!act.isFinishing()) rebuild();
            }
        });
        rebuild();
        // 本地索引补建：关注里还没有包名的仓库，后台去仓库源码里读 applicationId，
        // 读完重建一次，这些条目就能从「可下载」变成「已安装 / 可更新」
        try {
            java.util.List<Repo> rs = new java.util.ArrayList<>();
            for (Follows.Item it : Follows.all(act)) rs.add(it.repo());
            PkgIndex.buildAll(act.getApplicationContext(), rs, new Runnable() {
                @Override
                public void run() {
                    if (!act.isFinishing()) rebuild();
                }
            });
        } catch (Throwable ignored) {
        }
        if (UpdateWatch.due(act)) {
            UpdateWatch.round(act.getApplicationContext(), new UpdateWatch.Done() {
                @Override
                public void onDone(int updates, String error) {
                    act.runOnUiThread(new Runnable() {
                        @Override
                        public void run() {
                            rebuild();
                        }
                    });
                }
            });
        }
        startLoop();
    }

    private final android.os.Handler loop = new android.os.Handler(android.os.Looper.getMainLooper());
    private Runnable tick;
    private boolean ticking = false;

    /** 这页开着的时候也自动刷：15 秒看一眼，到点就查，查完就地重建列表。 */
    private void startLoop() {
        if (ticking) return;
        ticking = true;
        tick = new Runnable() {
            @Override
            public void run() {
                if (!ticking) return;
                if (ChatFeed.due(act)) {
                    ChatFeed.check(act.getApplicationContext(), null);
                }
                if (UpdateWatch.due(act)) {
                    UpdateWatch.round(act.getApplicationContext(), new UpdateWatch.Done() {
                        @Override
                        public void onDone(int updates, String error) {
                            act.runOnUiThread(new Runnable() {
                                @Override
                                public void run() {
                                    rebuild();
                                }
                            });
                        }
                    });
                }
                loop.postDelayed(tick, 15000);
            }
        };
        loop.postDelayed(tick, 3000);
    }

    private void stopLoop() {
        ticking = false;
        loop.removeCallbacksAndMessages(null);
    }

    public void onHide() {
        stopLoop();
        remoting = false;
    }

    private void checkNow() {
        Tip.show(act, "正在检查版本与作者动态…");
        UpdateWatch.forceNext();
        UpdateWatch.round(act, new UpdateWatch.Done() {
            @Override
            public void onDone(int updates, String error) {
                rebuild();
                if (act.isFinishing()) return;
                int[] st = stats();
                Tip.show(act, "检查完成：已安装 " + st[0] + " · 可更新 " + st[1]
                        + " · 可下载 " + st[2], true);
            }
        });
    }

    private String watchText() {
        // 2.16.11：59 秒以前会被算成「每 0 分钟」，这里交给 Fmt 统一处理
        if (!Prefs.autoCheck(act)) return "仅手动检查";
        long gap = UpdateWatch.intervalMs(act);
        if (gap <= 0) return "仅手动检查";
        return Fmt.everyGap(gap);
    }

    /** {已安装, 可更新, 可下载} */
    private int[] stats() {
        int ins = 0, upd = 0, dl = 0;
        for (Follows.Item it : Follows.all(act)) {
            if ("IPA".equals(kindOf(it))) continue;
            Detect.Result r = Detect.of(act, it.repo(), it, it.remote());
            if (r.exists() && r.evidence) {
                ins++;
                if (!TextUtils.isEmpty(it.remote()) && Ver.cmp(it.remote(), r.ver) > 0) upd++;
            } else {
                dl++;
            }
        }
        return new int[]{ins, upd, dl};
    }

    private List<Follows.Item> sorted() {
        List<Follows.Item> all = Follows.all(act);
        List<Follows.Item> out = new ArrayList<>();
        for (Follows.Item it : all) {
            if (typeFilter.equals("全部") || typeFilter.equals(kindOf(it))
                    || "全部".equals(kindOf(it))) out.add(it);
        }
        // 设置里勾了「可更新排最前」：本机装的是旧版 / 本地包比作者旧的那些提到最上面
        if (Prefs.followFirstUpdate(act)) {
            List<Follows.Item> up = new ArrayList<>();
            List<Follows.Item> rest = new ArrayList<>();
            for (Follows.Item it : out) {
                if (needsUpdate(it)) up.add(it);
                else rest.add(it);
            }
            up.addAll(rest);
            out = up;
        }
        if (!"全部".equals(typeFilter)) return out;
        // 全部里也把 APK / IPA 这类能直接装的排前面
        List<Follows.Item> head = new ArrayList<>();
        List<Follows.Item> tail = new ArrayList<>();
        for (Follows.Item it : out) {
            if ("APK".equals(kindOf(it)) || "IPA".equals(kindOf(it))) head.add(it);
            else tail.add(it);
        }
        head.addAll(tail);
        return head;
    }

    /** 这一条是不是「本机能更新」（含本地安装包待更新）。 */
    private boolean needsUpdate(Follows.Item it) {
        try {
            if ("IPA".equals(kindOf(it))) return false;
            String remote = it.remote();
            if (TextUtils.isEmpty(remote)) return false;
            Detect.Result r = Detect.of(act, it.repo(), it, remote);
            if (r.exists() && r.evidence && !TextUtils.isEmpty(r.ver)
                    && Ver.cmp(remote, r.ver) > 0) return true;
            LocalPacks.Pack lp = LocalPacks.find(act, it.name, it.full);
            return lp != null && !TextUtils.isEmpty(lp.ver) && Ver.cmp(remote, lp.ver) > 0;
        } catch (Throwable t) {
            return false;
        }
    }

    private static String kindOf(Follows.Item it) {
        if (!TextUtils.isEmpty(it.kind)) return it.kind;
        return "其他";
    }

    // ---------------------------------------------------------------- 本机已装的 GitHub 应用
    /** 一个本机应用对上了一个 GitHub 仓库。 */
    private static final class LocalApp {
        String pkg;
        String label;
        String ver;
        String full;
    }

    /** full → 最新 tag（本次会话内缓存，避免每次重画都再问一遍）。 */
    private final java.util.HashMap<String, String> autoLatest = new java.util.HashMap<>();
    /** 已经问过（不管成功失败）的仓库，避免限流/无 Release 时无限重问。 */
    private final java.util.HashSet<String> autoAsked = new java.util.HashSet<>();
    private boolean autoPolling = false;

    /**
     * 本机已装、且识别库能唯一对上仓库的应用。**不看有没有关注** ——
     * 用户要的就是「装过的 GitHub 应用都能认出可更新」。
     * 已经在关注列表里的不重复列（那边本来就会显示），系统应用和非 auto 命中的一律跳过。
     */
    private List<LocalApp> localApps() {
        List<LocalApp> out = new ArrayList<>();
        try {
            if (!Recognition.ready()) {
                Recognition.warm(act.getApplicationContext(), new Runnable() {
                    @Override
                    public void run() {
                        new android.os.Handler(android.os.Looper.getMainLooper()).post(new Runnable() {
                            @Override
                            public void run() {
                                rebuild();
                            }
                        });
                    }
                });
                return out;
            }
            java.util.HashSet<String> seen = new java.util.HashSet<>();
            for (Detect.App a : Detect.apps(act)) {
                if (a == null || a.system || TextUtils.isEmpty(a.ver) || TextUtils.isEmpty(a.pkg)) continue;
                List<Recognition.Hit> hits = Recognition.lookup(act, a.pkg);
                Recognition.refineBySignature(act, a.pkg, hits);   // 2.30.162：签名指纹裁决
                if (hits.size() != 1) continue;
                Recognition.Hit hit = hits.get(0);
                if (!hit.auto() || TextUtils.isEmpty(hit.full)) continue;
                // 同一个仓库装了两个包（如 debug + release）只留一条
                if (!seen.add(hit.full.toLowerCase(java.util.Locale.US))) continue;
                LocalApp la = new LocalApp();
                la.pkg = a.pkg;
                la.label = TextUtils.isEmpty(a.label) ? a.pkg : a.label;
                la.ver = a.ver;
                la.full = hit.full;
                out.add(la);
                if (out.size() >= 40) break;
            }
        } catch (Throwable ignored) {
        }
        return out;
    }

    /**
     * 2.30.208：每行一张独立小卡 —— 14dp 圆角 + 1dp 极淡边。
     *
     * <p>原来整页只有一张 24dp 玻璃大卡包住全部行，行与行靠 1dp 分隔线分，
     * 滚动时是一整面白墙。拆卡后每条边界清楚，点按 / 长按的目标也明确。
     * 本机应用行（localRow）和关注仓库行（followRow）两条构建路径都必须调它，
     * 漏一条就会出现「上半页有卡、下半页没有」。
     */
    /**
     * 2.30.208：版本对比三段分色 —— 旧版灰、箭头更淡、新版 accent 加粗。
     *
     * <p>整行一个 accent 色时，扫一眼分不出哪头是「我现在多少」、哪头是「能升到多少」，
     * 三个字色一拆，视线直接落到右边那个新版本号上。
     */
    private CharSequence verSpanned(String oldVer, String newVer) {
        if (TextUtils.isEmpty(newVer)) return null;
        String a = Ver.show(oldVer, "?");
        String arrow = " → ";
        String b = Ver.show(newVer, "?");
        android.text.SpannableStringBuilder s = new android.text.SpannableStringBuilder();
        int p0 = s.length();
        s.append(a);
        int p1 = s.length();
        s.append(arrow);
        int p2 = s.length();
        s.append(b);
        int end = s.length();
        s.setSpan(new android.text.style.ForegroundColorSpan(Ui.textTertiary(act)),
                p0, p1, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new android.text.style.ForegroundColorSpan(Ui.textHint(act)),
                p1, p2, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new android.text.style.ForegroundColorSpan(Theme.accent(act)),
                p2, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        s.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                p2, end, android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        return s;
    }

    private android.graphics.drawable.GradientDrawable rowCard() {
        // 2.30.470：关注页资源小卡外框圆角跟当前主题配色走
        boolean dark = Ui.isDark(act);
        int accent = Theme.accent(act);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        dark ? new int[]{Theme.mix(0xFF171A20, accent, 0.11f),
                                Theme.mix(0xFF171A20, accent, 0.05f)}
                                : new int[]{Theme.mix(0xFFFFFFFF, accent, 0.035f),
                                        Theme.mix(0xFFFFFFFF, accent, 0.10f)});
        g.setCornerRadius(Ui.dp(act, 14));
        g.setStroke(Ui.dp(act, 1), dark ? Ui.withAlpha(Theme.mix(0xFFFFFFFF, accent, 0.45f), 0x3D)
                : Ui.withAlpha(Theme.mix(0xFFFFFFFF, accent, 0.42f), 0xF0));
        return g;
    }

    /** 行卡的外边距：左右 18dp 贴内容边，底部 9dp 当卡缝。 */
    private LinearLayout.LayoutParams rowLp() {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        lp.leftMargin = Ui.dp(act, 18);
        lp.rightMargin = Ui.dp(act, 18);
        lp.bottomMargin = Ui.dp(act, 9);
        return lp;
    }

    private View sectionTitle(String text) {
        TextView t = new TextView(act);
        t.setText(text);
        t.setTextSize(10f);
        t.setLetterSpacing(0.16f);
        t.setTextColor(Ui.textHint(act));
        t.getPaint().setFakeBoldText(true);
        t.setPadding(0, Ui.dp(act, 16), 0, Ui.dp(act, 6));
        return t;
    }

    /** full → 该本机应用已知的作者最新版（rebuild 时按 autoLatest → 关注记录 → RepoVer 缓存统一算好）。 */
    private final java.util.HashMap<String, String> latestMap = new java.util.HashMap<>();

    private View localRow(final LocalApp la) {
        // 2.30.466：原来这里只读 autoLatest，而分组时还兜了 followedLatest / RepoVer.tag ——
        // 结果被分到「可更新」组的应用行内可能显示「— / 已最新」且没有「更新」按钮。
        // 统一读 latestMap，分组和行内看到的是同一个版本号。
        String latest = latestMap.get(la.full);
        if (latest == null) latest = autoLatest.get(la.full);
        boolean known = !TextUtils.isEmpty(latest);
        boolean canUpd = known && Ver.cmp(latest, la.ver) > 0;

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.setBackground(rowCard());          // 2.30.208：每行一张独立小卡
        card.setPadding(Ui.dp(act, 13), Ui.dp(act, 12), Ui.dp(act, 13), Ui.dp(act, 12));
        card.setLayoutParams(rowLp());
        card.setClickable(true);
        Anim.press(card, 0.98f);

        Repo r = Repo.of(la.full, "");
        int[] cs = r.colors();
        android.widget.FrameLayout iconBox = new android.widget.FrameLayout(act);
        int side = Ui.dp(act, 40);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
        ilp.rightMargin = Ui.dp(act, 12);
        iconBox.setLayoutParams(ilp);
        iconBox.setBackground(Ui.gradient(act, 12f, cs[0], cs[1]));   // 2.30.208：正圆改圆角方
        // 2.30.339：头像照片是方角盖在圆角块上，四个角戳出来 —— 开 clipToOutline 让照片也吃这个圆角
        iconBox.setClipToOutline(true);
        TextView letter = new TextView(act);
        letter.setText(r.letter());
        letter.setTextSize(15f);
        letter.setTextColor(0xFFFFFFFF);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(android.view.Gravity.CENTER);
        iconBox.addView(letter, new android.widget.FrameLayout.LayoutParams(-1, -1));
        ImageView avatar = new ImageView(act);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setVisibility(View.GONE);
        iconBox.addView(avatar, new android.widget.FrameLayout.LayoutParams(-1, -1));
        bindAvatarUrl(la.full, avatar, letter, r);
        card.addView(iconBox);

        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView name = new TextView(act);
        name.setText(la.label);
        name.setTextSize(14.5f);
        name.setTextColor(Ui.col(act, R.color.ink_card));
        name.getPaint().setFakeBoldText(true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);

        // 2.30.198：版本和仓库名拆两行。原来一行拼「本机 v… · 最新 v… · 仓库全名」，
        // 仓库名最长，TruncateAt.END 的省略号永远吃在尾部，把最该看的版本对比挤掉。
        TextView meta = new TextView(act);
        StringBuilder sb = new StringBuilder();
        // 2.30.208：Ver.show() 出来的就已经带 v（或「构建 1000006」），原来外面又拼了一层，
        // 于是显示成「vv15.6 → v构建 1000006」。正确拼法就是直接拼返回值。
        sb.append(Ver.show(la.ver, "?"));
        // 只在真有版本差时画箭头：同版本画「v1.8.0.1 → v1.8.0.1」看着像有更新
        if (canUpd) sb.append(" → ").append(Ver.show(latest, "?"));
        CharSequence vs = canUpd ? verSpanned(la.ver, latest) : null;
        meta.setText(vs != null ? vs : sb.toString());
        meta.setTextSize(10f);
        meta.setTypeface(android.graphics.Typeface.MONOSPACE);
        meta.setTextColor(canUpd ? Ui.col(act, R.color.accent) : Ui.textTertiary(act));
        meta.setSingleLine(true);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.setPadding(0, Ui.dp(act, 3), 0, 0);
        texts.addView(meta);

        TextView repoLine = new TextView(act);
        repoLine.setText(la.full);
        repoLine.setTextSize(9.5f);
        repoLine.setTextColor(Ui.textHint(act));
        repoLine.setSingleLine(true);
        repoLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
        repoLine.setPadding(0, Ui.dp(act, 2), 0, 0);
        texts.addView(repoLine);
        card.addView(texts);

        TextView badge = new TextView(act);
        badge.setTextSize(10f);
        badge.setSingleLine(true);
        badge.getPaint().setFakeBoldText(true);
        if (canUpd) {
            // 直接在这行点「更新」就下最新安装包（不用再进面板挑版本、挑资产）
            badge.setText("更新");
            // 深字不用白字：accent 是橙色系时白字压在橙底上对比度不够
            badge.setTextColor(0xFF171210);
            // 2.30.208：跟商店页行内按钮统一 9dp 小圆角，不再是一排药丸
            badge.setBackground(Ui.gradient(act, 9f, Theme.accent(act), Theme.accentDeep(act)));
            badge.setClickable(true);
            badge.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    Track.click("FollowActivity", "更新 · " + la.full);
                    QuickUpdate.run(act, Repo.of(la.full, ""));
                }
            });
            Anim.press(badge, 0.94f);
        } else if (known) {
            // 描边不填：跟「更新」的实心拉开，让人一眼看出这条没事
            badge.setText("已最新");
            badge.setTextColor(Ui.textTertiary(act));
            android.graphics.drawable.GradientDrawable ring = new android.graphics.drawable.GradientDrawable();
            ring.setCornerRadius(Ui.dp(act, 9));   // 2.30.208：6 -> 9，三档统一
            ring.setColor(0x00000000);
            ring.setStroke(Math.max(1, Ui.dp(act, 0.7f)), Ui.withAlpha(Ui.textTertiary(act), 0x59));
            badge.setBackground(ring);
        } else {
            // 最弱一档：还在查，用灰底
            // 2.30.208：还没查到作者版本时不写「查询中」—— 那是个进行时，挂在这儿就变成常驻标签，
            // 一屏全是「查询中」看着像卡死。改成一根横杠：不知道就写不知道。
            badge.setText("—");
            badge.setTextColor(Ui.textHint(act));
            android.graphics.drawable.GradientDrawable ring2 = new android.graphics.drawable.GradientDrawable();
            ring2.setCornerRadius(Ui.dp(act, 9));
            ring2.setColor(0x00000000);
            ring2.setStroke(Math.max(1, Ui.dp(act, 0.7f)), Ui.withAlpha(Ui.textHint(act), 0x66));
            badge.setBackground(ring2);
        }
        badge.setGravity(android.view.Gravity.CENTER);
        badge.setMinWidth(Ui.dp(act, 54));
        badge.setPadding(Ui.dp(act, 10), Ui.dp(act, 4), Ui.dp(act, 10), Ui.dp(act, 4));
        // 2.30.216：照稿 —— 右侧改成一列：按钮在上，下面一行 9.5sp 小字说清「装没装」。
        // 原来只有一枚按钮，点进去才知道本机到底装了没有。
        LinearLayout col = new LinearLayout(act);
        col.setOrientation(LinearLayout.VERTICAL);
        col.setGravity(android.view.Gravity.END);
        LinearLayout.LayoutParams colLp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        colLp.leftMargin = Ui.dp(act, 8);
        col.setLayoutParams(colLp);
        col.addView(badge, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, Ui.dp(act, 28)));

        TextView note = new TextView(act);
        note.setText("已安装");
        note.setTextSize(9.5f);
        note.setSingleLine(true);
        note.setIncludeFontPadding(false);
        note.setTextColor(Ui.textHint(act));
        LinearLayout.LayoutParams nlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        nlp.topMargin = Ui.dp(act, 4);
        col.addView(note, nlp);
        card.addView(col);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("FollowActivity", "本机应用 · " + la.full);
                RepoSheet.open(act, Repo.of(la.full, ""), null);
            }
        });
        return card;
    }

    private void bindAvatarUrl(String full, final ImageView iv, final TextView letter, final Repo r) {
        try {
            final String url = r.avatarUrl;
            if (TextUtils.isEmpty(url)) return;
            // 2.27.0 去频闪：同一张图已经贴在这一行就跳过
            if (url.equals(iv.getTag())) return;
            iv.setTag(url);
            android.graphics.Bitmap c = ImageLoader.cached(url);
            if (c != null) {
                iv.setImageBitmap(c);
                iv.setVisibility(View.VISIBLE);
                letter.setVisibility(View.GONE);
                return;
            }
            ImageLoader.load(url, new ImageLoader.Callback() {
                @Override
                public void onLoaded(android.graphics.Bitmap bmp) {
                    if (bmp == null || iv == null) return;
                    // 2.30.339：回来的时候这一行可能已经重画成别的仓库了，对不上号就别往上贴
                    if (iv.getTag() == null || !iv.getTag().equals(url)) return;
                    iv.setImageBitmap(bmp);
                    iv.setVisibility(View.VISIBLE);
                    if (letter != null) letter.setVisibility(View.GONE);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /** 只给前 12 个问道一次最新版；串行 + 间隔 320ms，别把匿名配额打光。 */
    private void kickAutoChecks(List<LocalApp> locals) {
        if (autoPolling || locals == null || locals.isEmpty()) return;
        final ArrayList<String> todo = new ArrayList<>();
        for (LocalApp la : locals) {
            if (autoAsked.contains(la.full) || autoLatest.containsKey(la.full)) continue;
            todo.add(la.full);
            autoAsked.add(la.full);
            if (todo.size() >= 30) break;      // 并发 3 之后一次能推更多，30 条也就 3-4 轮
        }
        if (todo.isEmpty()) return;
        autoPolling = true;
        // 3 条并发：串行 12 条要 4 秒以上，用户就是在这段里看不到「可更新」
        final int[] cursor = {0};
        final int[] inflight = {0};
        for (int k = 0; k < 3 && !todo.isEmpty(); k++) {
            inflight[0]++;
            stepAuto(todo, cursor, inflight);
        }
    }

    /** 并发泵：发一条、回一条、补一条，全部发完并且都回来才重建一次。 */
    private void stepAuto(final List<String> todo, final int[] cursor, final int[] inflight) {
        final String full;
        synchronized (cursor) {
            if (cursor[0] >= todo.size()) {
                inflight[0]--;
                if (inflight[0] <= 0) {
                    autoPolling = false;
                    rebuild();
                }
                return;
            }
            full = todo.get(cursor[0]++);
        }
        GithubClient.release(Repo.of(full, ""), new GithubClient.Callback<Release>() {
            @Override
            public void onResult(Release data, String error) {
                if (data != null && !TextUtils.isEmpty(data.tag)) {
                    synchronized (autoLatest) {
                        autoLatest.put(full, data.tag);
                    }
                }
                new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                    @Override
                    public void run() {
                        stepAuto(todo, cursor, inflight);
                    }
                }, 120);
            }
        });
    }

    private String lastSig = "";
    /** 识别没就绪时的自轮询：warm 的回调不保证回来，靠自己按 250ms 看缓存。 */
    private boolean warmPolling = false;

    /** 识别没就绪：每 250ms 看一次缓存，最多 24 次（≈6 秒），好了就重画。 */
    private void pollWarm(final int round) {
        if (act.isFinishing()) {
            warmPolling = false;
            return;
        }
        if (Detect.cached()) {
            warmPolling = false;
            rebuild();
            return;
        }
        if (round >= 24) {
            warmPolling = false;
            if (list.getChildCount() == 1) {
                list.removeAllViews();
                TextView fail = new TextView(act);
                fail.setText("读不到已安装应用列表：请确认已授予「查询已安装应用」权限，或下拉刷新重试。");
                fail.setTextSize(12.5f);
                fail.setTextColor(Ui.textSecondary(act));
                fail.setPadding(Ui.dp(act, 4), Ui.dp(act, 14), 0, Ui.dp(act, 10));
                list.addView(fail);
            }
            return;
        }
        new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
            @Override
            public void run() {
                pollWarm(round + 1);
            }
        }, 250);
    }

    /**
     * 显形兜底：把 content 里所有子孙的 alpha / 位移 / 缩放强制复位。
     *
     * 关注页会反复 build()，任何一次进场动画被打断（窗口还没 attach、动画被 cancel、
     * 重建时子 View 被换掉）都可能把内容留在 alpha=0 —— 表现就是「点进关注偶尔一片空白」。
     * 这里不依赖动画的 withEndAction，直接两段延时硬复位，并把「复位时确实有东西是隐藏的」
     * 记进日志（follow.reveal.fix），下次再有类似问题日志能直接指认。
     */
    private void revealGuard() {
        final View content = act.findViewById(android.R.id.content);
        if (content == null) return;
        final int[] delays = {260, 620, 1500};
        for (final int delay : delays) {
            new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (act.isFinishing()) return;
                    int fixed = reveal(content);
                    if (fixed > 0) {
                        try {
                            org.json.JSONObject d = new org.json.JSONObject();
                            d.put("fixed", fixed);
                            d.put("atMs", delay);
                            d.put("rows", list == null ? -1 : list.getChildCount());
                            com.xunliu.downloader.log.Logx.eventWarn("ux", "follow.reveal.fix",
                                    "关注页有 " + fixed + " 个 View 停在半透明/位移状态，已复位", d);
                        } catch (Throwable ignored) {
                        }
                    }
                }
            }, delay);
        }
    }

    /** 递归复位，返回被修过的 View 个数。 */
    private static int reveal(View v) {
        if (v == null) return 0;
        int n = 0;
        try {
            // 只复位「看不见」和「错位」两件事：alpha 与 translationY。
            //
            // 2.30.148：不再动 scale。原来把 scale != 1 也算 fixed —— 而列表每张卡都挂了
            // Anim.press（按下缩到 0.98f），手指按住时 rebuild() 一跑、动画被 cancel，scale 就停在 0.98。
            // 于是日志里 36 条 follow.reveal.fix 大半是误报，而且这段兜底还会把用户正在按的那张卡
            // 强行弹回 1f，手感被掐一下。真正的空白事故是 alpha 被留在 0，那个照样修。
            if (v.getAlpha() < 0.999f) {
                v.animate().cancel();
                v.setAlpha(1f);
                n++;
            }
            if (v.getTranslationY() != 0f) {
                v.setTranslationY(0f);
                n++;
            }
            if (v instanceof android.view.ViewGroup) {
                android.view.ViewGroup g = (android.view.ViewGroup) v;
                for (int i = 0; i < g.getChildCount(); i++) n += reveal(g.getChildAt(i));
            }
        } catch (Throwable ignored) {
        }
        return n;
    }

    public void rebuild() {
        // 应用清单还没读好就先别急着画：否则每条都会去主线程扫包，列表还会显示「本机未找到」
        if (!Detect.cached()) {
            if (scroll != null) scroll.setVisibility(View.VISIBLE);
            if (empty != null) empty.setVisibility(View.GONE);
            // 2.30.339：只有列表还空着才显示「正在识别…」；已有内容就别把副标题改来改去（一改就跳字）
            if (list.getChildCount() == 0) {
                summary.setText("正在识别本机已安装应用与下载目录里的安装包…");
                TextView wait = new TextView(act);
                wait.setText("正在读取本机已安装的应用…");
                wait.setTextSize(12.5f);
                wait.setTextColor(Ui.textSecondary(act));
                wait.setPadding(Ui.dp(act, 4), Ui.dp(act, 14), 0, Ui.dp(act, 14));
                list.addView(wait);
            }
            if (!warmPolling) {
                warmPolling = true;
                pollWarm(0);
            }
            Detect.warm(act.getApplicationContext(), null);
            return;
        }

        List<Follows.Item> items = sorted();
        // 本机已装、能唯一对上 GitHub 仓库的应用（含已关注的，不再排除）
        List<LocalApp> locals = localApps();
        boolean showLocals = !"IPA".equals(typeFilter);

        // 2.25.2：识别库的三档要在这页一起看到 —— auto 已在 locals 里比版本，
        // pending（线索不够/多候选）进「待确认」，其余进「未识别」（默认收起）。
        List<LocalScan.App> pend = new ArrayList<>();
        List<LocalScan.App> unk = new ArrayList<>();
        {
            java.util.HashSet<String> locPkgs = new java.util.HashSet<>();
            for (LocalApp la : locals) locPkgs.add(la.pkg);
            for (LocalScan.App a : LocalScan.scan(act)) {
                if (a == null || TextUtils.isEmpty(a.pkg)) continue;
                if (locPkgs.contains(a.pkg)) continue;
                if ("auto".equals(a.tier)) continue;
                if ("pending".equals(a.tier)) pend.add(a);
                else unk.add(a);
            }
            sortScanByName(pend);
            sortScanByName(unk);
        }

        // 关注记录里的「作者最新版」，用来给没查过的本机应用兜一层
        java.util.HashMap<String, String> followedLatest = new java.util.HashMap<>();
        for (Follows.Item it : items) {
            if (it != null && !TextUtils.isEmpty(it.full)) {
                followedLatest.put(it.full.toLowerCase(java.util.Locale.US), it.remote());
            }
        }

        // 三桶：可更新 / 已是最新 / 还没查到
        List<LocalApp> groupUp = new ArrayList<>();
        List<LocalApp> groupOk = new ArrayList<>();
        List<LocalApp> groupWait = new ArrayList<>();
        java.util.HashSet<String> covered = new java.util.HashSet<>();
        latestMap.clear();
        for (LocalApp la : locals) {
            covered.add(la.full.toLowerCase(java.util.Locale.US));
            String latest = autoLatest.get(la.full);
            if (TextUtils.isEmpty(latest)) latest = followedLatest.get(la.full.toLowerCase(java.util.Locale.US));
            if (TextUtils.isEmpty(latest)) latest = RepoVer.tag(act, la.full);
            latestMap.put(la.full, latest == null ? "" : latest);
            if (TextUtils.isEmpty(latest)) groupWait.add(la);
            else if (Ver.cmp(latest, la.ver) > 0) groupUp.add(la);
            else groupOk.add(la);
        }
        sortByName(groupUp);
        sortByName(groupOk);
        sortByName(groupWait);

        // 关注项里「本机已装、但没被 locals 覆盖」的（识别库还没就绪、或库里没有这个包）：
        // 也要按「可更新 / 已最新」归组，不能再单独丢一块 —— 否则识别库没加载好时整页看不到分类。
        List<Follows.Item> missUpd = new ArrayList<>();
        List<Follows.Item> missOk = new ArrayList<>();
        List<Follows.Item> missNone = new ArrayList<>();
        for (Follows.Item it : items) {
            if (it == null || TextUtils.isEmpty(it.full)) continue;
            if (covered.contains(it.full.toLowerCase(java.util.Locale.US))) continue;
            Detect.Result dr = Detect.of(act, it.repo(), it, it.remote());
            // 2.30.51：只要包解析得出来就算「本机已装」——以前要求 evidence（识别库给出版本证据），
            // 识别库没就绪或版本读不到时，明明装着的应用会被归到「未安装 / 可下载」，
            // 用户看到的就是「我装了他还说没装」。版本拿不到就按「已是最新」放着，至少不错位。
            boolean installed = dr.exists();
            LocalPacks.Pack lp = LocalPacks.find(act, it.name, it.full);
            boolean hasLocalCopy = installed || (lp != null && !TextUtils.isEmpty(lp.ver));
            if (!hasLocalCopy) {
                missNone.add(it);
            } else if (needsUpdate(it)) {
                missUpd.add(it);
            } else {
                missOk.add(it);
            }
        }

        // 2.30.468：设置里「隐藏已装关注的」开关以前只写 Prefs、这页压根没读，拨了等于没拨。
        // 现在真正生效：已关注的仓库在本机装的是同版本（已是最新）就不再占列表；
        // 本机已装但不属于关注列表的 GitHub 应用照旧保留（那是「本机应用」，不是「已装关注」）。
        boolean hideInstalled = Prefs.followHideInstalled(act);
        if (hideInstalled) {
            java.util.HashSet<String> followedKeys = new java.util.HashSet<>();
            for (Follows.Item it : items) {
                if (it != null && !TextUtils.isEmpty(it.full)) {
                    followedKeys.add(it.full.toLowerCase(java.util.Locale.US));
                }
            }
            java.util.Iterator<LocalApp> gi = groupOk.iterator();
            while (gi.hasNext()) {
                LocalApp la = gi.next();
                if (la != null && !TextUtils.isEmpty(la.full)
                        && followedKeys.contains(la.full.toLowerCase(java.util.Locale.US))) {
                    gi.remove();
                }
            }
            missOk.clear();
        }

        int updTotal = groupUp.size() + missUpd.size();
        int okTotal = groupOk.size() + missOk.size();
        // 已装计数按可见分桶求和：隐藏掉已装关注后，「已装」数字跟列表对得上
        int insTotal = groupUp.size() + groupOk.size() + groupWait.size() + missUpd.size() + missOk.size();
        int dlTotal = missNone.size();
        cntUpd = updTotal;
        cntOk = okTotal;
        cntNone = missNone.size();       // 2.30.216：状态 pill 的第四个「未安装」
        // 2.30.466：原来「全部」计数漏了 待确认/未识别 两组 —— 列表里明明铺着两组，
        // 计数对不上；更糟的是当关注/识别都是 0、只有待确认/未识别时 cntAll==0 触发空态，
        // 这两组永远不显示。现在都算进全部，全部为 0 才走空态。
        // 2.30.466：待确认/未识别 是本机安卓应用，选「IPA」平台时既不计数也不显示
        // （原来 IPA 筛选下这两组安卓应用照样铺在列表里，跟平台筛选矛盾）。
        cntAll = updTotal + okTotal + groupWait.size() + missNone.size()
                + (showLocals ? pend.size() + unk.size() : 0);

        // 签名：任一桶的内容或版本变了都要重画（查回最新版后自动从「正在查询」挪到「可更新」）
        StringBuilder sg = new StringBuilder(items.size() + "|" + typeFilter + "|" + stateFilter + "|");
        for (Follows.Item it : items) {
            Detect.Result r = Detect.of(act, it.repo(), it, it.remote());
            boolean sure = r.exists() && r.evidence;
            sg.append(it.full).append(':').append(it.tag).append(':')
                    .append(it.latestTag).append(':').append(it.ts)
                    .append(':').append(sure ? "1" : "0").append(r.ver).append(';');
        }
        sg.append('#').append(pend.size()).append('/').append(unk.size()).append('#');
        // 2.30.468：把隐藏开关也算进签名，拨开关后 rebuild 才会重画（不然签名没变直接 return）
        sg.append("H=").append(hideInstalled ? '1' : '0').append('#');
        for (LocalApp la : locals) {
            sg.append(la.full).append('=').append(latestMap.get(la.full)).append(';');
        }
        // 2.30.466：「已最新」副标题直接用 okTotal（原来用 ins-upd，把还在「正在查询」的本机应用也算进去了）
        paintSummary(items.size(), insTotal, updTotal, okTotal, dlTotal, insTotal);

        String sig = sg.toString();
        if (sig.equals(lastSig) && list.getChildCount() > 0) {
            kickAutoChecks(locals);
            return;
        }
        lastSig = sig;
        list.removeAllViews();

        boolean nothingAtAll = cntAll == 0;
        if (nothingAtAll) {
            // 2.30.466：empty 在 XML 里排在 weight=1 的 ScrollView 后面，ScrollView 一直占着
            // 剩余高度 → empty 被挤到屏幕下面根本看不见，看起来就是一整页空白。
            // 空态时把 ScrollView 收起，非空时再放出来。
            if (scroll != null) scroll.setVisibility(View.GONE);
            empty.setVisibility(View.VISIBLE);
            buildFilters();
            paintSummary(items.size(), 0, 0, 0, 0, 0);
            return;
        }
        if (scroll != null) scroll.setVisibility(View.VISIBLE);
        empty.setVisibility(View.GONE);
        buildFilters();     // 分类标签上的数字跟着这次统计一起刷新

        // 2.30.216：状态维度单独生效 —— 选了「可更新」就只出可更新那一组，
        // 选「未安装」只出未安装那一组，选「全部」才把所有折叠组铺开。
        boolean onlyUpd = "upd".equals(stateFilter);
        boolean onlyOk = "ok".equals(stateFilter);
        boolean onlyNone = "none".equals(stateFilter);
        boolean localOk = showLocals && !onlyOk;

        if (onlyUpd) {
            addGroup2("upd", "可更新", updTotal, groupUp, missUpd);
        } else if (onlyOk) {
            addGroup2("ok", "已是最新", okTotal, showLocals ? groupOk : new ArrayList<LocalApp>(), missOk);
        } else if (onlyNone) {
            addGroup2("none", "未安装 / 可下载", missNone.size(), null, missNone);
        } else {
            if (localOk) addGroup2("upd", "可更新", updTotal, groupUp, missUpd);
            addGroup2("ok", "已是最新", okTotal, showLocals ? groupOk : new ArrayList<LocalApp>(), missOk);
            if (showLocals && !groupWait.isEmpty()) {
                addGroup2("wait", "正在查询", groupWait.size(), groupWait, null);
            }
            if (!missNone.isEmpty()) {
                addGroup2("none", "未安装 / 可下载", missNone.size(), null, missNone);
            }
            if (showLocals && !pend.isEmpty()) addScanGroup("pend", "待确认", pend.size(), pend, true, 30);
            if (showLocals && !unk.isEmpty()) addScanGroup("unk", "未识别", unk.size(), unk, false, 15);
        }
        if (list.getChildCount() == 0) {
            TextView none = new TextView(act);
            none.setText(onlyUpd ? "没有可更新的应用 · 本机装的都是最新版" : "这一类暂时没有内容");
            none.setTextSize(12.5f);
            none.setTextColor(Ui.textSecondary(act));
            none.setPadding(Ui.dp(act, 4), Ui.dp(act, 18), 0, Ui.dp(act, 14));
            list.addView(none);
        }

        kickAutoChecks(locals);
        revealGuard();
        try {
            org.json.JSONObject d = new org.json.JSONObject();
            d.put("rows", list.getChildCount());
            d.put("upd", groupUp.size());
            d.put("ok", groupOk.size());
            d.put("wait", groupWait.size());
            d.put("missing", missNone.size());
            com.xunliu.downloader.log.Logx.event("ux", "follow.render",
                    "关注页渲染 " + list.getChildCount() + " 行（可更新 " + groupUp.size()
                            + " / 最新 " + groupOk.size() + " / 未装 " + missNone.size() + "）", d);
        } catch (Throwable ignored) {
        }
    }

    /**
     * 一个可折叠的分组：标题行（名称 + 数量 + 箭头）＋ 内容区。
     *
     * 照参考软件那种做法：每段自己是一个列表，点标题就收起来/展开，收起的段只剩一行标题，
     * 一屏能同时看到「可更新 4 / 已是最新 8 / 未安装 2」的全貌，不用一直往下滚。
     * 折叠状态按 key 记在字段里，查完版本重画时保持原样，不会自己弹开。
     *
     * 本机识别出来的应用（localRow）与关注项（row）可以混在同一组里 ——
     * 可更新 / 已是最新 这两类本来就该把两种来源合在一起看。
     */
    private void addGroup2(final String key, String name, int count,
                           List<LocalApp> apps, List<Follows.Item> focus) {
        boolean hasLocal = apps != null && !apps.isEmpty();
        boolean hasFocus = focus != null && !focus.isEmpty();
        if (!hasLocal && !hasFocus) return;

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 2.30.216：照稿的分组头 —— 整条浅紫底 + 1px 边 + 12dp 圆角，
        // 里面「标题 12.5sp 800 + 计数小胶囊 +（可更新时）全部更新 + 22dp 圆形收起钮」。
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(act, 10), Ui.dp(act, 8), Ui.dp(act, 8), Ui.dp(act, 8));
        head.setClickable(true);
        head.setLayoutParams(rowLp());
        android.graphics.drawable.GradientDrawable hg =
                new android.graphics.drawable.GradientDrawable();
        hg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        hg.setCornerRadius(Ui.dp(act, 12f));
        hg.setColor(Ui.isDark(act) ? 0xFF20242C : 0xFFEFEAF9);
        hg.setStroke(Ui.dp(act, 1f),
                Ui.isDark(act) ? 0x1FFFFFFF : 0xFFE2DAF3);
        head.setBackground(hg);
        Anim.press(head, 0.985f);

        TextView title = new TextView(act);
        title.setText(name);
        title.setTextSize(12.5f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        title.setSingleLine(true);
        title.setIncludeFontPadding(false);
        head.addView(title, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        int ha = Theme.accent(act);
        TextView cnt = new TextView(act);
        cnt.setText(String.valueOf(count));
        cnt.setTextSize(10f);
        cnt.setTextColor(Ui.isDark(act) ? 0xFFC7BEF5 : 0xFF5846CF);
        cnt.getPaint().setFakeBoldText(true);
        cnt.setGravity(android.view.Gravity.CENTER);
        cnt.setIncludeFontPadding(false);
        cnt.setMinWidth(Ui.dp(act, 18));
        cnt.setPadding(Ui.dp(act, 6), Ui.dp(act, 1), Ui.dp(act, 6), Ui.dp(act, 1));
        cnt.setBackground(Ui.solid(act, 99f,
                Ui.isDark(act) ? Ui.withAlpha(ha, 0x33) : 0xFFDFD7F6));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.dp(act, 6);
        head.addView(cnt, clp);

        View spacer = new View(act);
        head.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        // 「可更新」这一组多一枚「全部更新」：一次把这组全排进下载队列
        if ("upd".equals(key) && count > 0) {
            TextView batch = new TextView(act);
            batch.setText("全部更新");
            batch.setTextSize(10.5f);
            batch.setSingleLine(true);
            batch.setIncludeFontPadding(false);
            batch.setGravity(android.view.Gravity.CENTER);
            batch.getPaint().setFakeBoldText(true);
            batch.setTextColor(Ui.isDark(act) ? 0xFFC7BEF5 : 0xFF5745CF);
            android.graphics.drawable.GradientDrawable bg2 =
                    new android.graphics.drawable.GradientDrawable();
            bg2.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            bg2.setCornerRadius(Ui.dp(act, 99f));
            bg2.setColor(Ui.isDark(act) ? 0xFF171A20 : 0xFFFFFFFF);
            bg2.setStroke(Ui.dp(act, 1f),
                    Ui.isDark(act) ? 0x24FFFFFF : 0xFFD9CFF5);
            batch.setBackground(bg2);
            batch.setPadding(Ui.dp(act, 8), Ui.dp(act, 3), Ui.dp(act, 8), Ui.dp(act, 3));
            LinearLayout.LayoutParams blp2 = new LinearLayout.LayoutParams(
                    LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
            blp2.rightMargin = Ui.dp(act, 8);
            batch.setLayoutParams(blp2);
            batch.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    int pre = 0;
                    if (apps != null) for (LocalApp la : apps) if (la != null && !TextUtils.isEmpty(la.full)) pre++;
                    if (focus != null) for (Follows.Item it : focus) if (it != null && !TextUtils.isEmpty(it.full)) pre++;
                    if (pre <= 0) {
                        Tip.show(act, "这一组没有可更新的条目");
                        return;
                    }
                    // 2.30.339：原来一点就直接往下载队列里塞十几个，手滑一下就开始批量下。
                    // 加一步确认，写清数量和会发生什么。
                    final int confirmN = pre;
                    MenuSheet.confirm(act, "更新这 " + confirmN + " 个应用？",
                            "会依次取最新发布并排进下载队列，下载任务里能看到每一条的进度。",
                            "全部更新", new Runnable() {
                                @Override
                                public void run() {
                                    int n = 0;
                                    if (apps != null) {
                                        for (LocalApp la : apps) {
                                            if (la == null || TextUtils.isEmpty(la.full)) continue;
                                            QuickUpdate.run(act, Repo.of(la.full, ""));
                                            n++;
                                        }
                                    }
                                    if (focus != null) {
                                        for (Follows.Item it : focus) {
                                            if (it == null || TextUtils.isEmpty(it.full)) continue;
                                            Repo rr = it.repo();
                                            QuickUpdate.run(act, rr == null ? Repo.of(it.full, "") : rr);
                                            n++;
                                        }
                                    }
                                    Track.click("FollowPage", "全部更新 " + n);
                                    Tip.show(act, "已排入 " + n + " 个更新，下载任务里能看到进度");
                                }
                            });
                }
            });
            head.addView(batch);
        }

        final TextView arrow = new TextView(act);
        final boolean collapsed = collapsedGroups.contains(key);
        arrow.setText(collapsed ? "⌄" : "⌃");
        arrow.setTextSize(11f);
        arrow.setTextColor(Ui.isDark(act) ? 0xFFC7BEF5 : 0xFF6F6388);
        arrow.setGravity(android.view.Gravity.CENTER);
        arrow.setIncludeFontPadding(false);
        arrow.getPaint().setFakeBoldText(true);
        android.graphics.drawable.GradientDrawable ag =
                new android.graphics.drawable.GradientDrawable();
        ag.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ag.setColor(Ui.isDark(act) ? 0xFF2A2F36 : 0xFFFFFFFF);
        ag.setStroke(Ui.dp(act, 1f), Ui.isDark(act) ? 0x24FFFFFF : 0xFFE0D8F1);
        arrow.setBackground(ag);
        head.addView(arrow, new LinearLayout.LayoutParams(Ui.dp(act, 22), Ui.dp(act, 22)));

        final LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));
        body.setVisibility(collapsed ? View.GONE : View.VISIBLE);

        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean nowCollapsed = !collapsedGroups.contains(key);
                if (nowCollapsed) collapsedGroups.add(key);
                else collapsedGroups.remove(key);
                body.setVisibility(nowCollapsed ? View.GONE : View.VISIBLE);
                arrow.setText(nowCollapsed ? "⌄" : "⌃");
            }
        });

        box.addView(head);
        box.addView(body);

        boolean first = true;
        if (hasLocal) {
            for (LocalApp la : apps) {
                if (!first) addLineTo(body);
                body.addView(localRow(la));
                first = false;
            }
        }
        if (hasFocus) {
            for (Follows.Item it : focus) {
                if (!first) addLineTo(body);
                body.addView(row(it));
                first = false;
            }
        }
        list.addView(box);
    }

    /**
     * 2.30.208：行间细线全部停用 —— 现在每行是一张独立小卡（14dp 圆角 + 1dp 淡边 + 9dp 卡缝），
     * 再画 1dp 分隔线就是在卡片上又切一刀，反而更乱。
     *
     * <p>方法签名留着：调用点在 addGroup2 的分组体里，删方法会连带改一堆循环。
     */
    private void addLineTo(LinearLayout parent) {
        // 拆卡后不画线
    }

    private void addLine() {
        // 拆卡后不画线
    }

    private void sortByName(List<LocalApp> list) {
        try {
            java.util.Collections.sort(list, new java.util.Comparator<LocalApp>() {
                @Override
                public int compare(LocalApp a, LocalApp b) {
                    String x = a.label == null ? "" : a.label.toLowerCase(java.util.Locale.US);
                    String y = b.label == null ? "" : b.label.toLowerCase(java.util.Locale.US);
                    return x.compareTo(y);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    private void sortScanByName(List<LocalScan.App> list) {
        try {
            java.util.Collections.sort(list, new java.util.Comparator<LocalScan.App>() {
                @Override
                public int compare(LocalScan.App a, LocalScan.App b) {
                    String x = a.label == null ? "" : a.label.toLowerCase(java.util.Locale.US);
                    String y = b.label == null ? "" : b.label.toLowerCase(java.util.Locale.US);
                    return x.compareTo(y);
                }
            });
        } catch (Throwable ignored) {
        }
    }

    /**
     * 「待确认 / 未识别」分组：外观和 addGroup2 完全一致（标题 + 数量 + ∨，卡内细分隔线），
     * 只是行换成 scanRow（本机应用的识别结果，还没有可比版本的仓库）。
     */
    private void addScanGroup(final String key, String name, int count,
                              List<LocalScan.App> apps, final boolean pending, int max) {
        if (apps == null || apps.isEmpty()) return;

        LinearLayout box = new LinearLayout(act);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setLayoutParams(new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT));

        // 2.30.216：照稿 —— 这一组也收成折叠行（白底 + 1px 边 + 14dp 圆角），
        // 跟「可更新 / 已是最新 / 正在查询」同一套，不再是一段裸文字挂在列表里。
        LinearLayout head = new LinearLayout(act);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(android.view.Gravity.CENTER_VERTICAL);
        head.setPadding(Ui.dp(act, 12), Ui.dp(act, 10), Ui.dp(act, 10), Ui.dp(act, 10));
        head.setClickable(true);
        head.setLayoutParams(rowLp());
        android.graphics.drawable.GradientDrawable hg =
                new android.graphics.drawable.GradientDrawable();
        hg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        hg.setCornerRadius(Ui.dp(act, 14f));
        hg.setColor(Ui.isDark(act) ? 0xFF1D2229 : 0xFFFFFFFF);
        hg.setStroke(Ui.dp(act, 1f),
                Ui.isDark(act) ? 0x1FFFFFFF : 0xFFEBE4F4);
        head.setBackground(hg);
        Anim.press(head, 0.985f);

        TextView title = new TextView(act);
        title.setText(name);
        title.setTextSize(12.5f);
        title.setTextColor(Ui.textPrimary(act));
        title.getPaint().setFakeBoldText(true);
        title.setSingleLine(true);
        title.setIncludeFontPadding(false);
        head.addView(title);

        TextView cnt = new TextView(act);
        cnt.setText(String.valueOf(count));
        cnt.setTextSize(10f);
        cnt.getPaint().setFakeBoldText(true);
        cnt.setGravity(android.view.Gravity.CENTER);
        cnt.setIncludeFontPadding(false);
        cnt.setMinWidth(Ui.dp(act, 18));
        cnt.setPadding(Ui.dp(act, 6), Ui.dp(act, 1), Ui.dp(act, 6), Ui.dp(act, 1));
        if (pending) {
            cnt.setTextColor(Ui.isDark(act) ? 0xFFFFC08A : 0xFFC45B14);
            cnt.setBackground(Ui.solid(act, 99f,
                    Ui.isDark(act) ? 0x33F08A24 : 0xFFFFE7D6));
        } else {
            cnt.setTextColor(Ui.isDark(act) ? 0xFFA79FB0 : 0xFF8A8198);
            cnt.setBackground(Ui.solid(act, 99f,
                    Ui.isDark(act) ? 0xFF262B33 : 0xFFF2F0F5));
        }
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.leftMargin = Ui.dp(act, 7);
        head.addView(cnt, clp);

        View spacer = new View(act);
        head.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        final TextView arrow = new TextView(act);
        final boolean collapsed = collapsedGroups.contains(key);
        arrow.setText(collapsed ? "⌄" : "⌃");
        arrow.setTextSize(11f);
        arrow.setTextColor(Ui.textTertiary(act));
        arrow.setGravity(android.view.Gravity.CENTER);
        arrow.setIncludeFontPadding(false);
        arrow.getPaint().setFakeBoldText(true);
        android.graphics.drawable.GradientDrawable ag =
                new android.graphics.drawable.GradientDrawable();
        ag.setShape(android.graphics.drawable.GradientDrawable.OVAL);
        ag.setColor(Ui.isDark(act) ? 0xFF2A2F36 : 0xFFFFFFFF);
        ag.setStroke(Ui.dp(act, 1f), Ui.isDark(act) ? 0x24FFFFFF : 0xFFE6DEF3);
        arrow.setBackground(ag);
        head.addView(arrow, new LinearLayout.LayoutParams(Ui.dp(act, 22), Ui.dp(act, 22)));

        final LinearLayout body = new LinearLayout(act);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setVisibility(collapsed ? View.GONE : View.VISIBLE);
        head.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                boolean nowCollapsed = !collapsedGroups.contains(key);
                if (nowCollapsed) collapsedGroups.add(key);
                else collapsedGroups.remove(key);
                body.setVisibility(nowCollapsed ? View.GONE : View.VISIBLE);
                // 2.30.339：这里原来点击后换成 › / ∨，跟上面的 ⌄ / ⌃ 不是一套 —— 点一次箭头就变样
                arrow.setText(nowCollapsed ? "⌄" : "⌃");
            }
        });

        box.addView(head);
        box.addView(body);

        // 2.30.339：以前「还有 N 个未显示」是一句死文字，点不动，上百个未识别就永远只能看到 15 个。
        // 现在点一下就地全展开（不重画整页）。
        final int[] limit = {max};
        final Runnable[] fill = new Runnable[1];
        fill[0] = new Runnable() {
            @Override
            public void run() {
                body.removeAllViews();
                int shown = Math.min(apps.size(), limit[0]);
                for (int i = 0; i < shown; i++) {
                    body.addView(scanRow(apps.get(i), pending));
                }
                if (apps.size() > shown) {
                    TextView more = new TextView(act);
                    more.setText("还有 " + (apps.size() - shown) + " 个未显示 · 点这里全展开");
                    more.setTextSize(11.5f);
                    more.setTextColor(Theme.accent(act));
                    more.setPadding(0, Ui.dp(act, 10), 0, Ui.dp(act, 10));
                    more.setClickable(true);
                    more.setOnClickListener(new View.OnClickListener() {
                        @Override
                        public void onClick(View v) {
                            limit[0] = apps.size();
                            fill[0].run();
                        }
                    });
                    body.addView(more);
                }
            }
        };
        fill[0].run();
        list.addView(box);
    }

    /** 待确认（右侧橙色「确认」）/ 未识别（右侧灰色「复制包名」）的一行。 */
    private View scanRow(final LocalScan.App a, final boolean pending) {
        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        // 2.30.339：2.30.208 拆卡时这条路径漏了 —— 「待确认 / 未识别」的行没有卡皮、也没有左右 18dp 边距，
        // 直接裸贴着屏幕边。这里补上和 localRow / row 同一张 rowCard + rowLp。
        card.setBackground(rowCard());
        card.setPadding(Ui.dp(act, 13), Ui.dp(act, 12), Ui.dp(act, 13), Ui.dp(act, 12));
        card.setLayoutParams(rowLp());
        card.setClickable(true);
        Anim.press(card, 0.98f);

        android.widget.FrameLayout iconBox = new android.widget.FrameLayout(act);
        int side = Ui.dp(act, 40);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
        ilp.rightMargin = Ui.dp(act, 12);
        iconBox.setLayoutParams(ilp);
        iconBox.setBackground(Ui.gradient(act, Ui.R_BTN,
                pending ? 0xFFF7B267 : 0xFFB7C2D0, pending ? 0xFFF0923F : 0xFF9AA7B6));
        TextView letter = new TextView(act);
        letter.setText(TextUtils.isEmpty(a.label) ? "?" : a.label.substring(0, 1).toUpperCase());
        letter.setTextSize(15f);
        letter.setTextColor(0xFFFFFFFF);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(android.view.Gravity.CENTER);
        iconBox.addView(letter, new android.widget.FrameLayout.LayoutParams(-1, -1));
        card.addView(iconBox);

        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView name = new TextView(act);
        name.setText(TextUtils.isEmpty(a.label) ? a.pkg : a.label);
        name.setTextSize(14.5f);
        name.setTextColor(Ui.col(act, R.color.ink_card));
        name.getPaint().setFakeBoldText(true);
        name.setSingleLine(true);
        name.setEllipsize(TextUtils.TruncateAt.END);
        texts.addView(name);

        TextView meta = new TextView(act);
        StringBuilder sb = new StringBuilder();
        sb.append("本机 v").append(Ver.show(a.ver, "?")).append(" · ").append(a.pkg);
        if (pending && !TextUtils.isEmpty(a.full)) sb.append(" · 像是 ").append(a.full);
        meta.setText(sb.toString());
        meta.setTextSize(11f);
        meta.setTextColor(Ui.textTertiary(act));
        meta.setSingleLine(true);
        meta.setEllipsize(TextUtils.TruncateAt.END);
        meta.setPadding(0, Ui.dp(act, 3), 0, 0);
        texts.addView(meta);
        card.addView(texts);

        TextView badge = new TextView(act);
        badge.setTextSize(11.5f);
        badge.setSingleLine(true);
        if (pending) {
            badge.setText("确认");
            badge.setTextColor(0xFFFFFFFF);
            badge.setBackground(Ui.gradient(act, Ui.R_BTN, 0xFFF0923F, 0xFFF0923F));
        } else {
            badge.setText("复制包名");
            badge.setTextColor(Ui.textTertiary(act));
            badge.setBackground(Ui.subtle(act, Ui.R_BTN));
        }
        badge.setPadding(Ui.dp(act, 11), Ui.dp(act, 5), Ui.dp(act, 11), Ui.dp(act, 5));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.leftMargin = Ui.dp(act, 8);
        badge.setLayoutParams(blp);
        card.addView(badge);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (pending) askBind(a);
                else {
                    LinkKit.copy(act, a.pkg);
                    Tip.show(act, "已复制包名 " + a.pkg);
                }
            }
        });
        return card;
    }

    /** 待确认：把候选仓库列出来，选一个就永久记住（写本机 xunliu_pkg_bind）。 */
    private void askBind(final LocalScan.App a) {
        List<Recognition.Hit> hits = a.hits;
        if (hits == null || hits.isEmpty()) {
            LinkKit.copy(act, a.pkg);
            Tip.show(act, "没有候选仓库，已复制包名 " + a.pkg + "，可以自己去搜");
            return;
        }
        int n = Math.min(hits.size(), 8);
        final String[] items = new String[n];
        String[] descs = new String[n];
        for (int i = 0; i < n; i++) {
            Recognition.Hit h = hits.get(i);
            items[i] = h.full;
            descs[i] = (h.guessed ? "按包名猜的" : "识别库") + (i == 0 ? " · 最佳候选" : "");
        }
        MenuSheet.show(act, "「" + (TextUtils.isEmpty(a.label) ? a.pkg : a.label) + "」对应哪个仓库？",
                items, descs, new MenuSheet.Pick() {
                    @Override
                    public void onPick(int index) {
                        if (index < 0 || index >= items.length) return;
                        LocalScan.bind(act, a.pkg, items[index]);
                        LocalScan.invalidate();
                        Track.click("FollowPage", "确认绑定 · " + a.pkg + " → " + items[index]);
                        Tip.show(act, "已记为 " + items[index] + "，下次直接当做这个仓库");
                        rebuild();
                    }
                });
    }

    /** 副标题：一行说清「N 个关注 · M 个可更新 · 每 6 小时自动检查」，不再有第二行「盯着 xxx」。 */
    private void paintSummary(int total, int ins, int upd, int ok, int dl, int locals) {
        if (summary == null) return;
        // 2.30.339：四个分支里只有最后一条设了单行省略，前面三个会折行把下面挤动 —— 统一提到开头
        summary.setSingleLine(true);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if ("upd".equals(stateFilter) || "ok".equals(stateFilter) || "none".equals(stateFilter)) {
            summary.setText(("upd".equals(stateFilter) ? "可更新 · "
                    : ("ok".equals(stateFilter) ? "已是最新 · " : "未安装 · "))
                    + ("upd".equals(stateFilter) ? upd
                    : ("ok".equals(stateFilter) ? ok : dl))
                    + " 个 · 本机共识别 " + ins + " 个 GitHub 应用");
            summary.setTextSize(11.5f);
            return;
        }
        if (total <= 0) {
            summary.setText(locals > 0
                    ? ("没关注的资源 · 本机已装 " + locals + " 个 GitHub 应用，下面可以直接查更新")
                    : "还没有关注 · 在资源面板点「关注」就能跟进作者的新版本");
            summary.setTextSize(11.5f);
            return;
        }
        // 2.30.339：可更新的数里既有「关注的仓库」也有「本机认出来的应用」（没关注也算），
        // 原文案写「3 个关注 · 5 个可更新」会让人以为关注了 5 个。加「本机」两个字说清口径。
        String head = total + " 个关注 · 本机 " + upd + " 个可更新 · " + watchText();
        android.text.SpannableString sp = new android.text.SpannableString(head);
        try {
            highlight(sp, head, "本机 " + upd + " 个可更新", Theme.accent(act));
        } catch (Throwable ignored) {
        }
        summary.setText(sp);
        summary.setTextSize(11.5f);
        summary.setSingleLine(true);
        summary.setEllipsize(android.text.TextUtils.TruncateAt.END);
    }

    private static void highlight(android.text.SpannableString sp, String all, String part, int color) {
        int i = all.indexOf(part);
        if (i < 0) return;
        sp.setSpan(new android.text.style.ForegroundColorSpan(color), i, i + part.length(),
                android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
        sp.setSpan(new android.text.style.StyleSpan(android.graphics.Typeface.BOLD),
                i, i + part.length(), android.text.Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
    }

    private View row(final Follows.Item it) {
        final String kindNow = kindOf(it);
        final boolean ios = "IPA".equals(kindNow);
        final Detect.Result ins = ios ? new Detect.Result() : Detect.of(act, it.repo(), it, it.remote());
        final boolean iosNewer = ios && !TextUtils.isEmpty(it.latestTag)
                && !TextUtils.isEmpty(it.tag) && Ver.cmp(it.latestTag, it.tag) > 0;
        final String remote = Ver.strip(it.remote());
        // 只认「实证」：包名来自安装包 / 本地索引 / 手动指定。名字像不算。
        final boolean insSure = ins.exists() && ins.evidence;
        final boolean noRes = RepoVer.noRes(it.full);
        final boolean canUpdate = insSure && !TextUtils.isEmpty(remote)
                && Ver.cmp(remote, ins.ver) > 0;
        // 本机 >= 作者最新：显示「已安装 · 已是最新」，绝不出现「本机 v2.19.0 · 最新 v2.18.4」这种矛盾
        final boolean upToDate = insSure && !canUpdate;
        // 本机没装、但下过旧版本的安装包（apk/apks/xapk/zip）：作者发新版一样算可更新
        final LocalPacks.Pack pack = ios ? null : LocalPacks.find(act, it.name, it.full);
        final boolean packUpdate = pack != null && !canUpdate && !TextUtils.isEmpty(remote)
                && Ver.cmp(remote, pack.ver) > 0;

        LinearLayout card = new LinearLayout(act);
        card.setOrientation(LinearLayout.HORIZONTAL);
        card.setGravity(android.view.Gravity.CENTER_VERTICAL);
        card.setBackground(rowCard());   // 2.30.208：每行一张独立小卡（跟本机应用行同一条路径）
        card.setPadding(Ui.dp(act, 13), Ui.dp(act, 12), Ui.dp(act, 13), Ui.dp(act, 12));
        card.setLayoutParams(rowLp());
        card.setClickable(true);
        Anim.press(card, 0.98f);

        // 头像：统一 46dp 圆形；网络图 centerCrop + 圆裁剪，没图/失败用首字母柔和渐变圆兜底
        android.widget.FrameLayout iconBox = new android.widget.FrameLayout(act);
        int side = Ui.dp(act, 40);
        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(side, side);
        ilp.rightMargin = Ui.dp(act, 12);
        iconBox.setLayoutParams(ilp);
        int[] cs = it.repo().colors();
        iconBox.setBackground(Ui.gradient(act, 12f, cs[0], cs[1]));   // 2.30.208：正圆改圆角方
        TextView letter = new TextView(act);
        letter.setText(TextUtils.isEmpty(it.name) ? "G" : it.name.substring(0, 1).toUpperCase());
        letter.setTextSize(14.5f);
        letter.setTextColor(0xFFFFFFFF);
        letter.getPaint().setFakeBoldText(true);
        letter.setGravity(android.view.Gravity.CENTER);
        iconBox.addView(letter, new android.widget.FrameLayout.LayoutParams(-1, -1));
        ImageView avatar = new ImageView(act);
        avatar.setScaleType(ImageView.ScaleType.CENTER_CROP);
        avatar.setVisibility(View.GONE);
        iconBox.addView(avatar, new android.widget.FrameLayout.LayoutParams(-1, -1));
        bindAvatar(it, avatar, letter);
        card.addView(iconBox);

        LinearLayout texts = new LinearLayout(act);
        texts.setOrientation(LinearLayout.VERTICAL);
        texts.setLayoutParams(new LinearLayout.LayoutParams(0,
                LinearLayout.LayoutParams.WRAP_CONTENT, 1f));
        TextView name = new TextView(act);
        name.setText(it.name);
        name.setTextSize(14.5f);
        name.setTextColor(Ui.col(act, R.color.ink_card));   // #111827
        name.getPaint().setFakeBoldText(true);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        texts.addView(name);

        // 副标题只留一行：本机 vX · 最新 vY（长版本号如 Shizuku fix01… 单行省略）
        TextView meta = new TextView(act);
        StringBuilder sb = new StringBuilder();
        if (noRes) {
            sb.append("作者没上传安装包");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 ").append(Ver.show(remote, "?"));
        } else if (ios) {
            sb.append("iOS 包");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 ").append(Ver.show(remote, "?"));
        } else if (canUpdate) {
            // 2.30.208：Ver.show() 自带 v / 自带「构建」，外层不再拼 —— 原来这里是 vv 的另一半来源
            sb.append(Ver.show(ins.ver, "?"))
                    .append(" → ").append(Ver.show(remote, "?"));
        } else if (upToDate) {
            sb.append(Ver.show(ins.ver, "?"));
        } else if (ins.exists()) {
            // 认出来但证据不够硬（名字只像了一半）：不写「已安装」，只提示可确认
            sb.append("疑似本机 ").append(Ver.show(ins.ver, "?")).append(" · 长按可指定");
        } else if (pack != null) {
            sb.append("本地包 ").append(Ver.show(pack.ver, "?"))
                    .append("（").append(pack.ext().toUpperCase(java.util.Locale.US)).append("）");
            if (!TextUtils.isEmpty(remote)) sb.append(" · 最新 ").append(Ver.show(remote, "?"));
        } else if (!TextUtils.isEmpty(remote)) {
            sb.append("最新 ").append(Ver.show(remote, "?")).append(" · 长按可指定");
        } else {
            sb.append("等待检查作者版本…");
        }
        CharSequence vs2 = canUpdate ? verSpanned(ins.ver, remote) : null;
        meta.setText(vs2 != null ? vs2 : sb.toString());
        meta.setTextSize(10f);
        meta.setTypeface(android.graphics.Typeface.MONOSPACE);
        meta.setTextColor(canUpdate || packUpdate ? Ui.col(act, R.color.accent)
                : Ui.textTertiary(act));
        meta.setSingleLine(true);
        meta.setEllipsize(android.text.TextUtils.TruncateAt.END);
        meta.setPadding(0, Ui.dp(act, 3), 0, 0);
        texts.addView(meta);

        // 2.30.199：仓库全名单独一层 —— 跟本机应用行同一套三行，两半页不再一个 15sp 一个 14.5sp
        TextView repoLine = new TextView(act);
        repoLine.setText(it.full);
        repoLine.setTextSize(9.5f);
        repoLine.setTextColor(Ui.textHint(act));
        repoLine.setSingleLine(true);
        repoLine.setEllipsize(android.text.TextUtils.TruncateAt.END);
        repoLine.setPadding(0, Ui.dp(act, 2), 0, 0);
        texts.addView(repoLine);
        card.addView(texts);

        // 右侧徽标：缩小、柔和（浅色底 + 彩色文字），圆角 999dp
        TextView tag = new TextView(act);
        String badgeText;
        int badgeTextColor, badgeFill;
        // 2.30.199：softFill 只切深浅两态，浅色下那枚浅绿 #E7F7EE 死在橙色主题里就是一块外来色。
        // 全部改走 Theme.accent + Ui.textXxx，三档权重跟本机行的「更新 / 已最新 / 查询中」对齐。
        int acc = Theme.accent(act);
        int gray = Ui.textTertiary(act);
        if (iosNewer) {
            badgeText = "有新版本";
            badgeTextColor = acc;
            badgeFill = Ui.withAlpha(acc, 0x24);
        } else if (ios) {
            badgeText = "iOS 包";
            badgeTextColor = gray;
            badgeFill = Ui.withAlpha(gray, 0x1E);
        } else if (canUpdate) {
            badgeText = "可更新";
            badgeTextColor = acc;
            badgeFill = Ui.withAlpha(acc, 0x24);
        } else if (noRes) {
            badgeText = "无资源";
            badgeTextColor = Ui.textHint(act);
            badgeFill = Ui.withAlpha(gray, 0x1E);
        } else if (packUpdate) {
            badgeText = "本地包可更新";
            badgeTextColor = acc;
            badgeFill = Ui.withAlpha(acc, 0x24);
        } else if (insSure) {
            badgeText = "已安装";
            badgeTextColor = gray;
            badgeFill = Ui.withAlpha(gray, 0x1E);
        } else {
            badgeText = "可下载";
            badgeTextColor = gray;
            badgeFill = Ui.withAlpha(gray, 0x1E);
        }
        tag.setText(badgeText);
        tag.setTextSize(10f);
        tag.setSingleLine(true);
        tag.setGravity(android.view.Gravity.CENTER);
        tag.setMinWidth(Ui.dp(act, 54));
        tag.setPadding(Ui.dp(act, 10), Ui.dp(act, 4), Ui.dp(act, 10), Ui.dp(act, 4));
        tag.setTextColor(badgeTextColor);
        tag.setBackground(Ui.solid(act, 9f, badgeFill));   // 2.30.208：999 -> 9dp
        if (canUpdate || packUpdate || iosNewer) tag.getPaint().setFakeBoldText(true);
        LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        tlp.leftMargin = Ui.dp(act, 10);
        card.addView(tag, tlp);

        card.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("FollowActivity", "关注条目 " + it.name);
                if (noRes) {
                    try {
                        android.content.Intent i = new android.content.Intent(act, AuthorActivity.class);
                        i.putExtra(AuthorActivity.EXTRA_LOGIN, it.owner);
                        i.putExtra(AuthorActivity.EXTRA_REPO, it.full);
                        act.startActivity(i);
                    } catch (Throwable ignored) {
                    }
                    return;
                }
                if (!ios && !ins.exists() && askBind(it)) return;
                try {
                    RepoSheet.open(act, it.repo(), null);
                } catch (Throwable e) {
                    Tip.show(act, "打开资源出错，稍后再试");
                }
            }
        });
        card.setOnLongClickListener(new android.view.View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                // 没匹配上本机应用时，长按直接给「搜索 + 挑应用」——这是最常做的一件事；
                // 匹配上了才弹原来的菜单（手动指定 / 取消关注）。
                if (!ios && !insSure) {
                    pickApp(it);
                } else {
                    menu(it);
                }
                return true;
            }
        });
        return card;
    }

    /** 浅色徽标底：深色模式给同色系的低透明版本，避免一大块饱和色。 */
    private int softFill(int light, int dark) {
        try {
            return Ui.isDark(act) ? dark : light;
        } catch (Throwable t) {
            return light;
        }
    }

    /** 长按：手动指定已安装应用 / 取消关注。 */
    private void menu(final Follows.Item it) {
        MenuSheet.show(act, it.name,
                new String[]{"手动指定本机已安装的应用", "取消关注"},
                new String[]{"带搜索，应用名和仓库名对不上时用这个", "从关注列表移除"},
                new MenuSheet.Pick() {
                    @Override
                    public void onPick(int which) {
                        if (which == 0) {
                            pickApp(it);
                        } else {
                            Follows.remove(act, it.full);
                            rebuild();
                        }
                    }
                });
    }

    /** 自动识别不到时：列候选，点一下就绑定；返回 true 表示已把弹窗接管。 */
    private boolean askBind(final Follows.Item it) {
        final List<Detect.Result> cands = Detect.candidates(act, it.repo(), it.remote(), 6);
        if (cands.isEmpty()) {
            // 2.30.369：统一玻璃确认小窗（原来是系统 AlertDialog）
            MenuSheet.confirm(act, "本机没找到 " + it.name,
                    "要么确实没装，要么应用名和仓库名对不上。\n\n"
                            + "可以点「手动指定」从本机应用里挑一个，之后都按这个包名精确比较版本。",
                    "手动指定", new Runnable() {
                        @Override
                        public void run() {
                            pickApp(it);
                        }
                    }, "先去下载", null);
            return true;
        }
        final String[] labels = new String[cands.size()];
        final String[] descs = new String[cands.size()];
        for (int i = 0; i < cands.size(); i++) {
            Detect.Result r = cands.get(i);
            labels[i] = (TextUtils.isEmpty(r.label) ? r.pkg : r.label)
                    + "  v" + (TextUtils.isEmpty(r.ver) ? "?" : r.ver);
            descs[i] = r.pkg + " · 可信度 " + r.score;
        }
        MenuSheet.show(act, "这是本机的 " + it.name + " 吗？", labels, descs, new MenuSheet.Pick() {
            @Override
            public void onPick(int which) {
                Follows.bind(act, it.full, cands.get(which).pkg);
                Tip.show(act, "已绑定，以后按这个包名检查");
                rebuild();
            }
        });
        return true;
    }

    /**
     * 从本机应用里挑一个（只列第三方应用）：带搜索框，输入应用名或包名就能定位。
     *
     * 场景：仓库叫 NinebotDebug、本机应用叫「九号出行」，名字对不上，自动识别永远认不出。
     * 以前只能在一长串应用里翻，现在两个字就能筛出来；选完写进 PkgIndex（src=manual），
     * 以后按包名精确比版本，不再靠猜。
     */
    private void pickApp(final Follows.Item it) {
        String bound = "";
        try {
            bound = PkgIndex.pkg(act, it.full);
            if (!"manual".equals(PkgIndex.src(act, it.full))) bound = "";
        } catch (Throwable ignored) {
        }
        PickAppSheet.show(act, it.full, it.name, bound,
                new Runnable() {
                    @Override
                    public void run() {
                        rebuild();          // 绑定已写入，重画列表即可
                    }
                },
                bound.isEmpty() ? null : new Runnable() {
                    @Override
                    public void run() {
                        Tip.show(act, "已恢复自动识别");
                        rebuild();
                    }
                },
                new Runnable() {
                    @Override
                    public void run() {
                        Follows.remove(act, it.full);
                        rebuild();
                    }
                });
    }

    /** 圆形头像：网络图按 centerCrop 填满再圆裁剪；缩放后仍清晰（filterBitmap）。 */
    private android.graphics.drawable.Drawable roundCrop(android.graphics.Bitmap bmp) {
        androidx.core.graphics.drawable.RoundedBitmapDrawable d =
                androidx.core.graphics.drawable.RoundedBitmapDrawableFactory.create(act.getResources(), bmp);
        d.setCircular(true);
        d.setAntiAlias(true);
        d.setFilterBitmap(true);
        d.setGravity(android.view.Gravity.FILL);   // 填满 = centerCrop，不拉伸变形
        return d;
    }

    private void bindAvatar(final Follows.Item it, final ImageView iv, final TextView letter) {
        String url = TextUtils.isEmpty(it.avatar)
                ? ("https://github.com/" + it.owner + ".png?size=120") : it.avatar;
        if (TextUtils.isEmpty(it.owner)) return;
        if (url.equals(iv.getTag())) return;      // 2.27.0 去频闪：同一行已贴同一张
        iv.setTag(url);
        android.graphics.Bitmap cached = ImageLoader.cached(url);
        if (cached != null) {
            iv.setImageDrawable(roundCrop(cached));
            iv.setVisibility(View.VISIBLE);
            letter.setVisibility(View.GONE);
            return;
        }
        ImageLoader.load(url, new ImageLoader.Callback() {
            @Override
            public void onLoaded(android.graphics.Bitmap bmp) {
                if (bmp == null || iv.getTag() == null || !iv.getTag().equals(url)) return;
                iv.setImageDrawable(roundCrop(bmp));
                iv.setVisibility(View.VISIBLE);
                letter.setVisibility(View.GONE);
            }
        });
    }
}
