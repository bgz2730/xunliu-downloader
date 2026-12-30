package com.xunliu.downloader;

import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Typeface;
import android.text.TextUtils;
import android.graphics.drawable.Drawable;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.core.graphics.drawable.RoundedBitmapDrawable;
import androidx.core.graphics.drawable.RoundedBitmapDrawableFactory;
import androidx.recyclerview.widget.RecyclerView;

import com.xunliu.downloader.log.Motion;

import java.util.List;

public class StoreAdapter extends RecyclerView.Adapter<StoreAdapter.VH> {

    public interface Callback {
        void onRepoClick(Repo repo);

        void onAuthorClick(Repo repo);
    }

    /** 长按仓库卡片（「我的 GitHub」里用来删除仓库）。没设就不响应。 */
    public interface OnLongPress {
        void onLongPress(Repo repo);
    }

    private final Context ctx;
    /** 已经尝试补建过索引的仓库，避免每次重绑都发请求。 */
    private final java.util.Set<String> TRIED = new java.util.HashSet<>();
    private static final android.os.Handler REFRESH =
            new android.os.Handler(android.os.Looper.getMainLooper());
    /** 宿主页自己接管「重绑已有行」时挂进来（首页列表已不是 RecyclerView，notify 不起作用）。 */
    public Runnable onNeedRefresh;

    /** 2.28.0：只重绑变的那一行（以前 RepoStats/Detect 每回来一条就整表 notifyDataSetChanged）。 */
    private String dirty = null;

    private void markDirty(String full) {
        if (full == null || full.isEmpty()) {
            dirty = null;
        } else if (dirty == null || !dirty.equals(full)) {
            dirty = dirty == null ? full : "";   // 两条以上就退回整表
        }
    }

    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            try {
                String f = dirty;
                dirty = null;
                if (f != null && !f.isEmpty()) {
                    for (int i = 0; i < data.size(); i++) {
                        Repo r = data.get(i);
                        if (r != null && f.equals(r.fullName)) {
                            notifyItemChanged(i);
                            break;
                        }
                    }
                } else {
                    notifyDataSetChanged();
                }
            } catch (Throwable ignored) {
            }
            try {
                if (onNeedRefresh != null) onNeedRefresh.run();
            } catch (Throwable ignored) {
            }
        }
    };
    private final List<Repo> data;
    private final Callback cb;
    private OnLongPress longPress;
    private boolean showCategory = true;

    /** 挂长按回调：列表页据此弹「删除仓库」之类的菜单。 */
    public void setOnLongPress(OnLongPress l) {
        this.longPress = l;
    }
    /** 命中「可能想找」的仓库（按 fullName），在标签位置显示蓝色角标。 */
    private java.util.Set<String> flags;

    /** 搜索结果显示纯内容，不带分类标签。 */
    public void setShowCategory(boolean show) {
        this.showCategory = show;
    }

    public void setFlags(java.util.Set<String> flags) {
        this.flags = flags;
        notifyDataSetChanged();
    }

    /** 只换标签、不立刻刷新（调用方会自己排一次序再刷，省掉重复重绘的卡顿）。 */
    public void setFlagsQuiet(java.util.Set<String> flags) {
        this.flags = flags;
    }

    /**
     * 列表里只画前 max 个字。
     *
     * 为什么要截：TextView 的 StaticLayout 排版成本和字符数成正比，maxLines 只是「画几行」，
     * 排版仍然会把整段算完（LineBreaker 跑完整串）。仓库描述动辄上千字，50 行一起量就是几百毫秒。
     */
    static String clip(String s, int max) {
        if (s == null) return "";
        String t = s.trim();
        if (t.length() <= max) return t;
        return t.substring(0, max) + "…";
    }

    /**
     * 描述里常见「安装说明见 https://xxx.yyy/zzz」这种裸链接：整条 URL 摆进卡片又丑又占行，
     * 还常常把中文描述挤到第二行。这里直接把 http(s) 链接和 markdown 链接抠掉。
     */
    static String cleanDesc(String s) {
        if (s == null) return "";
        String t = s;
        t = t.replaceAll("\\[([^\\]]*)\\]\\((https?://|mailto:)[^)]*\\)", "$1");   // [文字](url) → 文字
        t = t.replaceAll("(?i)https?://\\S+", "");                                      // 裸链接整段去掉
        t = t.replaceAll("\\s{2,}", " ").trim();
        return t;
    }

    /** 内容没变就不 setText：setText 会触发 checkForRelayout → 重新 makeNewLayout，复用时白花一次排版。 */
    static void set(TextView tv, CharSequence s) {
        if (tv == null) return;
        String want = s == null ? "" : s.toString();
        CharSequence cur = tv.getText();
        if (cur != null && want.contentEquals(cur)) return;
        tv.setText(want);
    }

    public StoreAdapter(Context ctx, List<Repo> data, Callback cb) {
        this.ctx = ctx;
        this.data = data;
        this.cb = cb;
    }

    @Override
    public VH onCreateViewHolder(ViewGroup parent, int viewType) {
        View v = LayoutInflater.from(parent.getContext()).inflate(R.layout.item_repo, parent, false);
        // 固定不变的背景只设一次，绑定阶段就不必每次新建 Drawable（滑动少一次分配）
        // 单层不透明圆角：列表里不需要玻璃那种三层半透明叠加（GPU 逐像素混合很贵）
        v.setBackgroundColor(0x00000000);   // 行本身透明，玻璃底由外层 RecyclerView 提供
        v.findViewById(R.id.action).setBackground(androidx.core.content.ContextCompat.getDrawable(ctx, R.drawable.bg_pill_download));
        // 2 号图：头像位是正圆、字母为白字
        ((TextView) v.findViewById(R.id.letter)).setTextColor(0xFFFFFFFF);
        v.findViewById(R.id.catTag).setBackground(Ui.chip(ctx, Ui.R_BTN));
        // 标签行：三种底色只建一次（绑定阶段只改文字与显隐，不新建 Drawable）
        View chips = v.findViewById(R.id.chips);
        chips.setTag(R.id.chips, "style");
        chips.setBackgroundColor(0x00000000);
        v.findViewById(R.id.cState).setBackground(Ui.chip(ctx, Ui.R_BTN));
        v.findViewById(R.id.cStar).setBackground(Ui.chip(ctx, Ui.R_BTN));
        v.findViewById(R.id.cDl).setBackground(Ui.chip(ctx, Ui.R_BTN));
        v.findViewById(R.id.cVer).setBackground(Ui.chip(ctx, Ui.R_BTN));
        v.findViewById(R.id.cLang).setBackground(Ui.chip(ctx, Ui.R_BTN));
        // 头像位先垫一层浅色圆底：ImageView 不设背景时是完全透明的，
        // 图片没加载出来 / 加载失败时那块区域会「透」出下层（浅色页面上看着像破洞，深色页面上直接发黑）
        v.findViewById(R.id.avatar).setBackground(Ui.cardFlat(ctx, 25f));
        // 按下缩一点、松手弹回来：卡片有「实体感」，也让用户确认点到了
        Anim.press(v, 0.985f);
        Anim.press(v.findViewById(R.id.action), 0.92f);
        return new VH(v);
    }

    /** RepoVer 的版本 / 无资源缓存键：带上平台，GitHub 与 Gitee 的同名仓库各存各的。 */
    private static String vkey(Repo r) {
        return r.isGitee() ? ("gitee.com/" + r.fullName) : r.fullName;
    }

    /** 标签行里的一枚胶囊：空内容直接隐藏（不占位），文字没变就不碰 View。 */
    private static void chip(TextView v, String text) {
        if (v == null) return;
        if (text == null || text.isEmpty()) {
            if (v.getVisibility() != View.GONE) v.setVisibility(View.GONE);
            return;
        }
        if (v.getVisibility() != View.VISIBLE) v.setVisibility(View.VISIBLE);
        if (!text.equals(String.valueOf(v.getText()))) v.setText(text);
    }

    @Override
    public void onBindViewHolder(VH h, int position) {
        final Repo r = data.get(position);
        if (r == null) return;

        // 本机装没装、是不是旧版：跟「我的关注」走同一套识别（Detect），只是这里不额外请求接口，
        // 最新版本号来自 RepoVer（资源面板拉到 releases 时记下的那一个）
        String latestTag = RepoVer.tag(ctx, vkey(r));
        // 2.26.0：本机还没学到最新版时，用「补齐缓存」顶上（RepoStats 会把 releases 的 tag 写回 RepoVer）
        if (TextUtils.isEmpty(latestTag)) latestTag = RepoStats.tag(ctx, r.fullName);
        // 星标同理：搜索没给（trending 解析失败、缓存老）就用缓存里的数，不显示空白
        if (r.stars <= 0) {
            int cachedStars = RepoStats.stars(ctx, r.fullName);
            if (cachedStars > 0) r.stars = cachedStars;
        }
        Detect.Result ins = null;
        if (Detect.cached()) {
            try {
                Follows.Item fi = Follows.find(ctx, r.fullName);
                ins = Detect.of(ctx, r, fi, latestTag);
            } catch (Throwable ignored) {
            }
        } else {
            // 还没扫过本机应用：后台扫一遍，扫完把列表刷一次，卡片上的「已装 / 可更新」才出得来
            Detect.warm(ctx.getApplicationContext(), new Runnable() {
                @Override
                public void run() {
                    // 错开一帧再刷，避免正赶上 RecyclerView 布局导致崩溃
                    new android.os.Handler(android.os.Looper.getMainLooper()).postDelayed(new Runnable() {
                        @Override
                        public void run() {
                            try {
                                notifyDataSetChanged();
                            } catch (Throwable ignored) {
                            }
                        }
                    }, 80);
                }
            });
        }
        // 只有「可信」的匹配才算已安装：包名证据 / 名字完全一致 / 可信度 ≥90。
        // 60 来分的「有点像」一律按未安装处理，宁可显示可下载，也不能把没装的写成已装。
        // 只有「实证」才算已安装：包名来自安装包 / 本地索引 / 手动指定。
        // 只靠名字像的匹配一律不算 —— 否则搜 ipabox，几个没传安装包的 iOS/macOS 仓库
        // 都会被标成「已装 v0.30.1」。
        boolean installed = ins != null && ins.exists() && ins.evidence;
        // 没有索引的仓库：读一次源码里的 applicationId（只给首屏前 6 条，且每个仓库全生命周期只试一次）
        if (!installed && position < 6 && !PkgIndex.has(ctx, r.fullName)
                && TRIED.add(r.fullName == null ? "" : r.fullName)) {
            PkgIndex.build(ctx, r, new Runnable() {
                @Override
                public void run() {
                    // 6 条并发回来时合并成一次刷新，避免连续 notify 把列表抖出白块
                    markDirty(r.fullName);
                    REFRESH.removeCallbacks(refreshTask);
                    REFRESH.postDelayed(refreshTask, 120);
                }
            });
        }
        boolean upgradable = installed && !TextUtils.isEmpty(latestTag)
                && Ver.cmp(latestTag, ins.ver) > 0;
        // 本机没装、但下过这个仓库的安装包：作者发了新版一样算「可更新」
        LocalPacks.Pack pack = null;
        if (!installed) {
            try {
                pack = LocalPacks.find(ctx, r.name, r.fullName);
            } catch (Throwable ignored) {
            }
        }
        boolean packUpgradable = !installed && pack != null && !TextUtils.isEmpty(latestTag)
                && Ver.cmp(latestTag, pack.ver) > 0;


        int[] cs2 = r.colors();
        String tileKey = cs2[0] + ":" + cs2[1];
        Object oldTile = h.tile.getTag(R.id.tile);
        if (oldTile == null || !tileKey.equals(oldTile)) {
            h.tile.setTag(R.id.tile, tileKey);
            h.tile.setBackground(Ui.gradientFlat(ctx, Ui.R_BTN, cs2[0], cs2[1]));
        }
        set(h.letter, r.letter());
        set(h.name, clip(r.name, 48));

        // 真实图标（2.27.0 去频闪）：这一行已经在显示同一张头像就整块跳过。
        // 以前每次重绑都先把头像藏起来、退回字母，缓存还没命中时一进一出，看着就是一排头像在闪；
        // 现在只有「换了仓库」才重设，并且加载中不再回退成字母，等回调直接盖上去。
        final String want = r.avatarUrl == null ? "" : r.avatarUrl;
        if (!want.isEmpty() && !want.equals(h.avatar.getTag(R.id.avatar))) {
            h.avatar.setTag(R.id.avatar, want);
            h.avatar.setTag(want);
            Bitmap cached = ImageLoader.cached(want);
            if (cached != null) {
                h.avatar.setImageDrawable(round(cached, want));
                h.avatar.setVisibility(View.VISIBLE);
                h.letter.setVisibility(View.GONE);
            } else {
                if (!ImageLoader.isLoading(want)) {
                    // 2.29.0：先用本地 identicon 顶上（零网络、同 seed 恒同图），
                    // 真头像回来直接替换，尺寸一致不会跳。以前这里是一块灰底字母牌。
                    Bitmap ident = AvatarIdent.of(want, Ui.dp(ctx, 44));
                    if (ident != null) {
                        h.avatar.setImageBitmap(ident);
                        h.avatar.setVisibility(View.VISIBLE);
                        h.letter.setVisibility(View.GONE);
                    } else {
                        h.avatar.setVisibility(View.INVISIBLE);
                        h.letter.setVisibility(View.VISIBLE);
                        h.avatar.setImageDrawable(null);
                    }
                }
                final ImageView iv = h.avatar;
                final TextView letter = h.letter;
                ImageLoader.load(want, new ImageLoader.Callback() {
                    @Override
                    public void onLoaded(Bitmap bmp) {
                        if (bmp == null || iv.getTag() == null || !want.equals(iv.getTag())) return;
                        iv.setImageDrawable(round(bmp, want));
                        iv.setVisibility(View.VISIBLE);
                        letter.setVisibility(View.GONE);
                    }
                });
            }
        }

        boolean noResMeta = RepoVer.noRes(vkey(r));
        // 副标题只放 author/repo（照 GitApps 的蓝字那一行）；
        // 星标 / 下载量 / 版本 / 语言全部拆到下面的标签行，一行文字不再连成一片
        String meta = r.fullName == null ? "" : r.fullName;
        // 本机浏览次数：点开过才显示，避免每行都挂一个「浏览 0 次」的噪音
        String viewed = Views.text(ctx, vkey(r));
        if (!viewed.isEmpty()) meta = meta + "  ·  " + viewed;
        set(h.meta, clip(meta, 96));

        // ---- 标签行（照 GitApps）：已安装 / 星标 / 下载量 / 最新版 / 语言，空的就隐藏
        int dlCount = r.downloads;
        if (dlCount < 0) dlCount = RepoStats.downloads(ctx, r.fullName);
        if (dlCount < 0) dlCount = DlStat.get(ctx, r.fullName);
        String stText = "";
        if (noResMeta) {
            stText = "暂无安装包";
        } else if (installed) {
            stText = "✓ 已安装 " + Ver.show(ins.ver, "?");
        } else if (pack != null && !TextUtils.isEmpty(pack.ver)) {
            stText = "本地包 v" + pack.ver;
        }
        if (upgradable || packUpgradable) stText = "可更新 → v" + Ver.of(latestTag);
        chip(h.cState, stText);
        chip(h.cStar, r.starsText());
        chip(h.cDl, dlCount > 0 ? ("↓ " + Fmt.count(dlCount)) : "");
        chip(h.cVer, TextUtils.isEmpty(latestTag) ? "" : ("v" + Ver.of(latestTag)));
        chip(h.cLang, r.lang == null ? "" : r.lang);
        boolean anyChip = h.cState.getVisibility() == View.VISIBLE
                || h.cStar.getVisibility() == View.VISIBLE
                || h.cDl.getVisibility() == View.VISIBLE
                || h.cVer.getVisibility() == View.VISIBLE
                || h.cLang.getVisibility() == View.VISIBLE;
        if (h.chips.getVisibility() != (anyChip ? View.VISIBLE : View.GONE)) {
            h.chips.setVisibility(anyChip ? View.VISIBLE : View.GONE);
        }
        // 2.26.0：不再只补前 8 条 —— 每一行都登记一次（RepoStats 内部去重 + 12 小时缓存 + 串行限速），
        // 补回来的是「星标 / 下载量 / 最新版」三样，重绑这一行让标签立刻出现。
        if (!noResMeta && !r.isGitee() && r.fullName != null && !r.fullName.isEmpty()
                && (dlCount < 0 || r.stars <= 0 || TextUtils.isEmpty(latestTag))) {
            RepoStats.ensure(ctx, r, new Runnable() {
                @Override
                public void run() {
                    markDirty(r.fullName);
                    REFRESH.removeCallbacks(refreshTask);
                    REFRESH.postDelayed(refreshTask, 60);
                }
            });
        }

        String desc = clip(cleanDesc(r.desc), 110);   // 先清掉裸 URL，再截 110 字 + 两行省略
        // fork 来的仓库照样显示，只在简介前标一句「Fork」，免得用户以为这是作者原创
        if (r.fork) desc = desc.isEmpty() ? "Fork 仓库" : ("Fork · " + desc);
        if (desc.isEmpty()) {
            if (h.desc.getVisibility() != View.GONE) h.desc.setVisibility(View.GONE);
        } else {
            if (h.desc.getVisibility() != View.VISIBLE) h.desc.setVisibility(View.VISIBLE);
            // 2.30.51：英文简介走全局自动翻译（先原文上屏，译文回来原地替换；开关关掉就是原文）
            AutoTr.into(h.desc.getContext(), h.desc, desc);
        }

        boolean flagged = flags != null && r.fullName != null && flags.contains(r.fullName);
        String catId;
        String catText = null;
        if (r.isGitee()) {
            // Gitee 的条目常显橙色来源标：跟 GitHub 的蓝标不会看岔，也压过 AI 分类
            catId = "src:ge";
            catText = "Gitee";
        } else if (flagged) {
            catId = "flag";
            catText = "可能想找";
        } else if (showCategory) {
            String cat = r.category;
            if (cat == null || cat.isEmpty()) cat = Classifier.detect(r);
            catId = "cat:" + cat;
            catText = "AI 识别 · " + cat;
        } else {
            catId = "none";
        }
        Object oldCat = h.catTag.getTag(R.id.catTag);
        if (oldCat == null || !catId.equals(oldCat)) {
            h.catTag.setTag(R.id.catTag, catId);
            if ("none".equals(catId)) {
                h.catTag.setVisibility(View.GONE);
            } else {
                set(h.catTag, catText);
                if ("flag".equals(catId)) {
                    h.catTag.setTextColor(0xFFFFFFFF);
                    h.catTag.setBackground(Ui.gradient(ctx, Ui.R_BTN, 0xFF3B7BF6, 0xFF3B7BF6));
                } else if ("src:ge".equals(catId)) {
                    h.catTag.setTextColor(0xFFFFFFFF);
                    h.catTag.setBackground(Ui.gradient(ctx, Ui.R_BTN, 0xFFC71D23, 0xFFE2454B));
                } else {
                    h.catTag.setTextColor(Ui.textTertiary(ctx));
                    h.catTag.setBackground(Ui.subtle(ctx, Ui.R_BTN));
                }
                if (h.catTag.getVisibility() != View.VISIBLE) h.catTag.setVisibility(View.VISIBLE);
            }
        }

        boolean noRes = RepoVer.noRes(vkey(r));
        // 右侧按钮：把「文本 + 颜色 + 字重 + 底」当成一个样式整体，样式 id 没变就不碰 View。
        // 以前每次 bind 都 setText/setTextColor/setBackground，等于让这一行重建一次 display list。
        String actId, actText;
        int actColor;
        boolean actBold = false, actGradient = false, actGreen = false;
        if (noRes) {
            actId = "nores";
            actText = "看主页";
            actColor = Ui.col(ctx, R.color.accent_dark);
            actBold = true;
        } else if (upgradable || packUpgradable) {
            actId = "upd";
            actText = "可更新";
            actColor = Ui.col(ctx, R.color.accent_dark);
            actBold = true;
            actGreen = true;
        } else if (installed) {
            actId = "ins:" + (ins.ver == null ? "" : ins.ver);
            actText = "已装 v" + (TextUtils.isEmpty(ins.ver) ? "?" : ins.ver);
            actColor = Ui.textTertiary(ctx);
        } else if (!TextUtils.isEmpty(latestTag)) {
            actId = "tag:" + latestTag + ":" + r.curated;
            actText = (r.curated ? "获取 v" : "下载 v") + Ver.of(latestTag);
            actColor = Ui.col(ctx, R.color.accent_dark);
            actGreen = true;
        } else {
            actId = "plain:" + r.curated;
            actText = r.curated ? "获取" : "下载";
            actColor = Ui.col(ctx, R.color.accent_dark);
            actGreen = true;
        }
        Object oldAct = h.action.getTag(R.id.action);
        if (oldAct == null || !actId.equals(oldAct)) {
            h.action.setTag(R.id.action, actId);
            set(h.action, actText);
            h.action.setTextColor(actColor);
            h.action.setTypeface(null, actBold ? Typeface.BOLD : Typeface.NORMAL);
            if (actGreen) {
                h.action.setBackground(androidx.core.content.ContextCompat
                        .getDrawable(ctx, R.drawable.bg_pill_download));
            } else {
                h.action.setBackground(Ui.subtle(ctx, Ui.R_BTN));
            }
        }

        // 入场动画只做「位移」，不做透明度：riseIn 是先 alpha=0 再 animate 到 1，
        // 一旦这一行在动画中途被 DiffUtil 重绑/回收，alpha 就停在 0.4~0.7，
        // 第一张卡看起来「半透明发灰」（截图里 framework7 那条就是这样）。
        h.itemView.setAlpha(1f);
        if (!Anim.played(h.itemView) && position < 6) {
            Anim.markPlayed(h.itemView);
            h.itemView.setTranslationY(Ui.dp(ctx, 12));
            h.itemView.animate().translationY(0f).setDuration(220)
                    .setStartDelay(24L * position).start();
        }

        View.OnClickListener open = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // ui.click（INFO）：用户点开了搜索结果里的哪一条
                com.xunliu.downloader.log.Track.click("打开 " + r.fullName);
                // 作者没传任何可下载文件：直接进作者主页，别让用户点进一个空面板
                if (RepoVer.noRes(vkey(r)) && ctx instanceof android.app.Activity) {
                    try {
                        android.content.Intent i = new android.content.Intent(ctx, AuthorActivity.class);
                        i.putExtra(AuthorActivity.EXTRA_LOGIN, r.owner);
                        i.putExtra(AuthorActivity.EXTRA_REPO, r.fullName);
                        ctx.startActivity(i);
                        return;
                    } catch (Throwable ignored) {
                    }
                }
                cb.onRepoClick(r);
            }
        };
        h.card.setOnClickListener(open);
        final OnLongPress lp = longPress;
        if (lp != null) {
            h.card.setOnLongClickListener(new View.OnLongClickListener() {
                @Override
                public boolean onLongClick(View v) {
                    lp.onLongPress(r);
                    return true;
                }
            });
        } else {
            h.card.setOnLongClickListener(null);
            h.card.setLongClickable(false);
        }
        // 按下缩到 0.98、松开回弹（100ms，只动 scale 不动 margin）—— 列表项按下的手感反馈。
        // 放在 bind 里每个 item 都要挂：RecyclerView 复用后 itemView 是同一个对象，setOnTouchListener 幂等。
        Motion.press(h.card);
        h.action.setOnClickListener(open);
        h.avatar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // ui.click（INFO）：点了作者头像（进作者主页）
                com.xunliu.downloader.log.Track.click("作者 " + r.owner);
                cb.onAuthorClick(r);
            }
        });
        h.tile.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // ui.click（INFO）：点了作者头像（进作者主页）
                com.xunliu.downloader.log.Track.click("作者 " + r.owner);
                cb.onAuthorClick(r);
            }
        });
    }

    /** 圆形头像造型缓存：快速滑动时不再每条都重新裁剪一遍。 */
    private static final android.util.LruCache<String, Drawable.ConstantState> ROUND =
            new android.util.LruCache<>(200);

    private Drawable round(Bitmap bmp) {
        return round(bmp, null);
    }

    private Drawable round(Bitmap bmp, String key) {
        if (key == null) return makeRound(bmp);
        Drawable.ConstantState cs = ROUND.get(key);
        if (cs == null) {
            Drawable d = makeRound(bmp);
            cs = d.getConstantState();
            if (cs != null) ROUND.put(key, cs);
        }
        if (cs != null) {
            try {
                return cs.newDrawable(ctx.getResources());
            } catch (Throwable ignored) {
            }
        }
        return makeRound(bmp);
    }

    private Drawable makeRound(Bitmap bmp) {
        RoundedBitmapDrawable d = RoundedBitmapDrawableFactory.create(ctx.getResources(), bmp);
        d.setCircular(true);
        d.setAntiAlias(true);
        d.setFilterBitmap(true);
        return d;
    }

    @Override
    public int getItemCount() {
        return data == null ? 0 : data.size();
    }

    static class VH extends RecyclerView.ViewHolder {
        final View card;
        final View tile;
        final TextView letter;
        final ImageView avatar;
        final TextView name;
        final TextView meta;
        final TextView desc;
        final TextView catTag;
        final TextView action;
        final View chips;
        final TextView cState;
        final TextView cStar;
        final TextView cDl;
        final TextView cVer;
        final TextView cLang;

        VH(View v) {
            super(v);
            card = v;
            tile = v.findViewById(R.id.tile);
            letter = v.findViewById(R.id.letter);
            avatar = v.findViewById(R.id.avatar);
            name = v.findViewById(R.id.name);
            meta = v.findViewById(R.id.meta);
            desc = v.findViewById(R.id.desc);
            catTag = v.findViewById(R.id.catTag);
            action = v.findViewById(R.id.action);
            chips = v.findViewById(R.id.chips);
            cState = v.findViewById(R.id.cState);
            cStar = v.findViewById(R.id.cStar);
            cDl = v.findViewById(R.id.cDl);
            cVer = v.findViewById(R.id.cVer);
            cLang = v.findViewById(R.id.cLang);
        }
    }
}
