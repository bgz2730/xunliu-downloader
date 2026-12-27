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

    private final Context ctx;
    /** 已经尝试补建过索引的仓库，避免每次重绑都发请求。 */
    private final java.util.Set<String> TRIED = new java.util.HashSet<>();
    private static final android.os.Handler REFRESH =
            new android.os.Handler(android.os.Looper.getMainLooper());
    private final Runnable refreshTask = new Runnable() {
        @Override
        public void run() {
            try {
                notifyDataSetChanged();
            } catch (Throwable ignored) {
            }
        }
    };
    private final List<Repo> data;
    private final Callback cb;
    private boolean showCategory = true;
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
        v.findViewById(R.id.action).setBackground(Ui.subtle(ctx, 10f));
        v.findViewById(R.id.catTag).setBackground(Ui.chip(ctx, 10f));
        // 头像位先垫一层浅色圆底：ImageView 不设背景时是完全透明的，
        // 图片没加载出来 / 加载失败时那块区域会「透」出下层（浅色页面上看着像破洞，深色页面上直接发黑）
        v.findViewById(R.id.avatar).setBackground(Ui.cardFlat(ctx, 25f));
        // 按下缩一点、松手弹回来：卡片有「实体感」，也让用户确认点到了
        Anim.press(v, 0.985f);
        Anim.press(v.findViewById(R.id.action), 0.92f);
        return new VH(v);
    }

    @Override
    public void onBindViewHolder(VH h, int position) {
        final Repo r = data.get(position);
        if (r == null) return;

        // 本机装没装、是不是旧版：跟「我的关注」走同一套识别（Detect），只是这里不额外请求接口，
        // 最新版本号来自 RepoVer（资源面板拉到 releases 时记下的那一个）
        String latestTag = RepoVer.tag(ctx, r.fullName);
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
            h.tile.setBackground(Ui.gradientFlat(ctx, 16f, cs2[0], cs2[1]));
        }
        set(h.letter, r.letter());
        set(h.name, clip(r.name, 48));

        // 真实图标：先显示字母占位，头像加载好再叠上去
        h.avatar.setTag(r.avatarUrl);
        Bitmap cached = ImageLoader.cached(r.avatarUrl);
        if (cached != null) {
            h.avatar.setImageDrawable(round(cached, r.avatarUrl));
            h.avatar.setVisibility(View.VISIBLE);
            h.letter.setVisibility(View.GONE);
        } else {
            h.avatar.setVisibility(View.INVISIBLE);
            h.letter.setVisibility(View.VISIBLE);
            h.avatar.setImageDrawable(null);
            final ImageView iv = h.avatar;
            final TextView letter = h.letter;
            final String want = r.avatarUrl;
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

        boolean noResMeta = RepoVer.noRes(r.fullName);
        String meta = "@" + r.owner + (r.owner.isEmpty() ? "" : " · ") + r.name;
        String stars = r.starsText();
        if (!stars.isEmpty()) meta = meta + " · " + stars;
        String dl = r.downloadsText();
        if (!dl.isEmpty()) meta = meta + " · " + dl;
        if (noResMeta) {
            meta = meta + " · 暂无安装包";
        } else if (installed) {
            meta = meta + " · 本机 v" + (TextUtils.isEmpty(ins.ver) ? "?" : ins.ver);
            if (upgradable) meta = meta + " → v" + Ver.of(latestTag);
        } else if (pack != null && !TextUtils.isEmpty(pack.ver)) {
            meta = meta + " · 本地包 v" + pack.ver + (packUpgradable ? " → v" + Ver.of(latestTag) : "");
        }
        set(h.meta, clip(meta, 96));

        String desc = clip(r.desc, 110);   // 最多 110 字 + 两行省略，排版成本跟字数走
        if (desc.isEmpty()) {
            if (h.desc.getVisibility() != View.GONE) h.desc.setVisibility(View.GONE);
        } else {
            if (h.desc.getVisibility() != View.VISIBLE) h.desc.setVisibility(View.VISIBLE);
            set(h.desc, desc);
        }

        boolean flagged = flags != null && r.fullName != null && flags.contains(r.fullName);
        String catId;
        String catText = null;
        if (flagged) {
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
                    h.catTag.setBackground(Ui.gradient(ctx, 8f, 0xFF2F7CF6, 0xFF2F7CF6));
                } else {
                    h.catTag.setTextColor(Ui.textTertiary(ctx));
                    h.catTag.setBackground(Ui.subtle(ctx, 8f));
                }
                if (h.catTag.getVisibility() != View.VISIBLE) h.catTag.setVisibility(View.VISIBLE);
            }
        }

        boolean noRes = RepoVer.noRes(r.fullName);
        // 右侧按钮：把「文本 + 颜色 + 字重 + 底」当成一个样式整体，样式 id 没变就不碰 View。
        // 以前每次 bind 都 setText/setTextColor/setBackground，等于让这一行重建一次 display list。
        String actId, actText;
        int actColor;
        boolean actBold = false, actGradient = false;
        if (noRes) {
            actId = "nores";
            actText = "看主页";
            actColor = Ui.col(ctx, R.color.accent);
            actBold = true;
        } else if (upgradable || packUpgradable) {
            actId = "upd";
            actText = "可更新";
            actColor = 0xFFFFFFFF;
            actBold = true;
            actGradient = true;
        } else if (installed) {
            actId = "ins:" + (ins.ver == null ? "" : ins.ver);
            actText = "已装 v" + (TextUtils.isEmpty(ins.ver) ? "?" : ins.ver);
            actColor = Ui.textTertiary(ctx);
        } else if (!TextUtils.isEmpty(latestTag)) {
            actId = "tag:" + latestTag + ":" + r.curated;
            actText = (r.curated ? "获取 v" : "下载 v") + Ver.of(latestTag);
            actColor = Ui.textSecondary(ctx);
        } else {
            actId = "plain:" + r.curated;
            actText = r.curated ? "获取" : "下载";
            actColor = Ui.textSecondary(ctx);
        }
        Object oldAct = h.action.getTag(R.id.action);
        if (oldAct == null || !actId.equals(oldAct)) {
            h.action.setTag(R.id.action, actId);
            set(h.action, actText);
            h.action.setTextColor(actColor);
            h.action.setTypeface(null, actBold ? Typeface.BOLD : Typeface.NORMAL);
            h.action.setBackground(actGradient
                    ? Ui.gradient(ctx, 14f, 0xFF8CEBA1, 0xFF35C86E)
                    : Ui.subtle(ctx, 14f));
        }

        // 列表首次出现时错峰浮上来（只播一次，复用的 View 不再重复播）
        if (!Anim.played(h.itemView) && position < 8) {
            Anim.markPlayed(h.itemView);
            // 只在首屏前几条做进场，往后滑动不再逐条动画：既不掉帧也不闪
            if (position < 6) Anim.riseIn(h.itemView, 32L * position);
        }

        View.OnClickListener open = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // ui.click（INFO）：用户点开了搜索结果里的哪一条
                com.xunliu.downloader.log.Track.click("打开 " + r.fullName);
                // 作者没传任何可下载文件：直接进作者主页，别让用户点进一个空面板
                if (RepoVer.noRes(r.fullName) && ctx instanceof android.app.Activity) {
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
        }
    }
}
