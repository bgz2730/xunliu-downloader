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

    /**
     * 2.30.143：这一份列表是不是「作者主页」里的。
     * 在作者主页里点一个无资源的仓库时，原来会再 open 一个 AuthorActivity（盖成第二层浮窗），
     * 点几下就叠几层、返回要一层层关。置 true 之后原地提示，不再叠。
     */
    public boolean inAuthorPage = false;

    /** 2.30.237：搜索弹窗专用外观 —— 稿的深色玫瑰粉行卡（独立胶囊元信息、粉渐变主按钮）。 */
    public boolean searchStyle = false;

    /** 2.28.0：只重绑变的那一行（以前 RepoStats/Detect 每回来一条就整表 notifyDataSetChanged）。 */
    private String dirty = null;

    /** 2.30.460：Detect.warm 单飞标记 —— 缓存冷时一屏几十行 bind 只起一次扫包线程。 */
    private boolean warming = false;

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

    /**
     * 2.30.203：列表右侧按钮的底 —— 9dp 小圆角，不再是 R_BTN(999dp) 胶囊。
     *
     * <p>实心（accent 淡填）给「下载 / 获取 / 可更新」，空心（灰淡填）给「已装 / 查看」这类次级动作。
     * 深色下两者都自动加浓，不写死白色。
     */
    private static android.graphics.drawable.GradientDrawable actionBg(Context c, boolean strong) {
        int acc = Theme.accent(c);
        boolean dark = Ui.isDark(c);
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        // 2.30.213：照方案D —— 99 圆角胶囊，强态「淡粉底 + 1px 粉边」，弱态「浅灰底 + 1px 灰边」。
        // 2.30.212 只有填充没有描边，压在粉边卡片上像一块浮贴的色片。
        g.setCornerRadius(Ui.dp(c, 999f));
        if (strong) {
            // 2.30.224：照稿 —— 主按钮（下载 / 可更新）走 accent 渐变 + 白字
            g.setOrientation(android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT);
            g.setColors(new int[]{Theme.accentFrom(c), Theme.accentTo(c)});
        } else {
            // 2.30.224：次按钮（查看 / 已装）浅紫底 + 紫边
            g.setColor(dark ? 0xFF191D24 : 0xFFF4F6FA);
            g.setStroke(Ui.dp(c, 1f), dark ? 0x1AFFFFFF : 0xFFE6EAF2);
        }
        return g;
    }

    /**
     * 2.30.207：每行一张独立小卡 —— 14dp 圆角 + 1dp 极淡边。
     *
     * <p>原来整份列表被一张 16dp 大卡包住，行与行只靠一条 1dp 分隔线分，
     * 滚动时是一整面白墙，行没有边界。拆卡后卡与卡之间留 9dp 缝（XML 里 marginBottom）。
     */
    private static android.graphics.drawable.GradientDrawable rowCard(Context c) {
        // 2.30.470：资源卡外框圆角跟当前主题配色走（浅色白里混强调色，深色板岩里混强调色，描边同色系）
        return resCard(c, 20f);
    }

    /** 资源卡统一底：圆角 + 主题配色淡染渐变 + 同色系描边（首页/商店/分类/搜索共用）。 */
    private static android.graphics.drawable.GradientDrawable resCard(Context c, float radiusDp) {
        boolean dark = Ui.isDark(c);
        int accent = Theme.accent(c);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable(
                        android.graphics.drawable.GradientDrawable.Orientation.TOP_BOTTOM,
                        dark ? new int[]{Theme.mix(0xFF171A20, accent, 0.11f),
                                Theme.mix(0xFF171A20, accent, 0.05f)}
                                : new int[]{Theme.mix(0xFFFFFFFF, accent, 0.035f),
                                        Theme.mix(0xFFFFFFFF, accent, 0.10f)});
        g.setCornerRadius(Ui.dp(c, radiusDp));
        g.setStroke(Ui.dp(c, 1f), dark ? Ui.withAlpha(Theme.mix(0xFFFFFFFF, accent, 0.45f), 0x3D)
                : Ui.withAlpha(Theme.mix(0xFFFFFFFF, accent, 0.42f), 0xF0));
        return g;
    }

    @Override
    public VH onCreateViewHolder(ViewGroup parent, int viewType) {
        // 2.30.290：搜索结果走 item_search（照用户 HTML 稿 1:1 的卡），其它列表仍是 item_repo
        View v = LayoutInflater.from(parent.getContext()).inflate(
                searchStyle ? R.layout.item_search : R.layout.item_repo, parent, false);
        // 2.30.284：每条资源卡高度固定 —— 描述位一律占两行的位置。
        // 原来没描述的行 desc 直接 GONE，行就塌一截，一屏里有的高有的低；
        // 现在没描述用 INVISIBLE 占着那两行，整列卡片等高，就是搜索那份卡的数据。
        TextView dsc = v.findViewById(R.id.desc);
        if (dsc != null) {
            dsc.setLines(2);
            dsc.setMinLines(2);
            dsc.setMaxLines(2);
        }
        if (searchStyle) {
            decorateSearch(v);
            return new VH(v);
        }
        // 固定不变的背景只设一次，绑定阶段就不必每次新建 Drawable（滑动少一次分配）
        v.setBackground(rowCard(ctx));
        // 2.30.203：右侧按钮从全圆角胶囊改成 9dp 小圆角方块 —— 胶囊在每行右边排一串，
        // 看着像一排药丸贴着卡片边；方块跟左边 44dp 头像的圆角比例才对得上。
        View actV = v.findViewById(R.id.action);
        actV.setBackground(actionBg(ctx, true));
        // 2.30.213：高度由 XML 定 27dp（方案D 的 btn），不再用 setMinimumHeight 顶着
        actV.setMinimumHeight(0);
        // 2.30.371：右侧按钮给最小宽度 + 单行。它的文案在「下载 / 获取 / 查看 / 已装 vX / 可更新」之间换，
        // XML 里是 wrap_content，字一变宽，左边 toStartOf(按钮) 的名称 / 仓库名 / 标签行 / 简介
        // 右边界就跟着挤一下 —— 跟搜索卡 2.30.323 修掉的是同一种「资源跟着动一点」。
        if (actV instanceof TextView) {
            TextView avt = (TextView) actV;
            avt.setMinWidth(Ui.dp(ctx, 62f));
            // 2.30.460：长版本号（如 已装 v2026.01.02-beta）会把按钮撑爆、把标题/仓库名挤成一条缝；
            // 单行 + 上限 96dp + 尾部省略，宽度受限时省略号才生效。
            avt.setMaxWidth(Ui.dp(ctx, 96f));
            avt.setSingleLine(true);
            avt.setEllipsize(TextUtils.TruncateAt.END);
        }
        // 2 号图：头像位字母原先写死白字，但 Repo.PALETTE 全是浅色系（#8CEBA1 / #8FD6FF / #FFC48F…），
        // 白字压在浅色渐变上几乎看不见；换成深墨色，跟 XML 里 text_primary 同系，深浅色主题都能读。
        ((TextView) v.findViewById(R.id.letter)).setTextColor(0xFF142634);
        // 2.30.213：分类标是方案D 那种「粉底粉字小 tag」，不是胶囊
        v.findViewById(R.id.catTag).setBackground(Ui.solid(ctx, 6f,
                Ui.withAlpha(Theme.accent(ctx), Ui.isDark(ctx) ? 0x26 : 0x1F)));
        // 2.30.198：五个小胶囊合成「状态词 + 一条点分隔元信息」。
        // 原来是五个各自套 Ui.chip 的方框，空值 GONE 后位置乱跳，五个框排下来比标题还抢眼。
        View chips = v.findViewById(R.id.chips);
        chips.setTag(R.id.chips, "style");
        chips.setBackgroundColor(0x00000000);
        TextView stV = (TextView) v.findViewById(R.id.cState);
        stV.setBackground(null);
        stV.setTextSize(10f);
        stV.getPaint().setFakeBoldText(true);
        TextView mdV = (TextView) v.findViewById(R.id.cStar);
        mdV.setBackground(null);
        mdV.setTextSize(10f);
        mdV.setSingleLine(true);
        mdV.setEllipsize(TextUtils.TruncateAt.END);
        // 后三位永久收起：它们的内容已经并进 mdV 那一条里
        v.findViewById(R.id.cDl).setVisibility(View.GONE);
        v.findViewById(R.id.cVer).setVisibility(View.GONE);
        v.findViewById(R.id.cLang).setVisibility(View.GONE);
        // 头像位先垫一层浅色圆底：ImageView 不设背景时是完全透明的，
        // 图片没加载出来 / 加载失败时那块区域会「透」出下层（浅色页面上看着像破洞，深色页面上直接发黑）
        v.findViewById(R.id.avatar).setBackground(Ui.cardFlat(ctx, 12f));   // 2.30.207：正圆改圆角方，跟应用图标本身形状一致
        // 按下缩一点、松手弹回来：卡片有「实体感」，也让用户确认点到了
        Anim.press(v, 0.985f);
        Anim.press(v.findViewById(R.id.action), 0.92f);
        return new VH(v);
    }

    /**
     * 2.30.290：搜索结果卡绑定 —— 照用户第二版 HTML 稿 1:1。
     * 结构：38dp 圆头像 + 名称(15sp) + owner/name(12sp 蓝) + 一行统计(★ 数 · ↓ 下载 · 版本/语言) + 右侧 28dp 胶囊
     *       → 简介(12sp，两行)。
     * 已装 / 可更新 / 无资源三态沿用 Detect + RepoVer.noRes 的口径，和别的列表一致。
     */
    private void bindSearch(VH h, final Repo r, int position) {
        boolean dark = Ui.isDark(ctx);
        String latestTag = RepoVer.tag(ctx, vkey(r));
        if (TextUtils.isEmpty(latestTag)) latestTag = RepoStats.tag(ctx, r.fullName);
        if (r.stars <= 0) {
            int cachedStars = RepoStats.stars(ctx, r.fullName);
            if (cachedStars > 0) r.stars = cachedStars;
        }
        Detect.Result ins = null;
        if (Detect.cached()) {
            try {
                ins = Detect.of(ctx, r, Follows.find(ctx, r.fullName), latestTag);
            } catch (Throwable ignored) {
            }
        }

        // 头像：38dp 圆。两态制 —— 没图就一行首字母（底下是静态淡圆），有图就正面照片，中间不摆假图。
        // 远端回来按 tag 校验后贴上，仓库换了就不覆盖，不会串图。
        final String want = r.avatarUrl == null ? "" : r.avatarUrl;
        // 2.30.334 根因：搜索第一屏的行是本地拼的地址（…?s=96），接口回来的同一仓库是（…?v=4），
        // 字符串一比就不等 → 判成「换了仓库」→ 重画一遍。**归一化后再比**才认得出是同一张脸。
        final String wantKey = ImageLoader.normalize(want);
        // 同一格同一张就整块跳过（图、字母、可见性全不碰）；不一样才重画，
        // 而且重画时**不摆任何假图**（渐变圆、identicon 都不摆），只有字母和照片两态。
        boolean sameSlot = !wantKey.isEmpty() && wantKey.equals(h.avatar.getTag(R.id.avatar));
        if (!sameSlot) {
            h.avatar.setTag(R.id.action, want.isEmpty() ? "" : "ph");
            // 2.30.335：连字母都不摆了。上一版「字母大写当头像」那一帧就是剩下的快闪 ——
            // 搜索行里字母只在真图没到时露 100~300ms，每一行各露各的，肉眼就是一片字母快闪。
            // 现在没图时只留一圈静态淡圆（decorateSearch 里设一次的背景，bind 不碰），
            // 真图到了一口贴上：全程只有「空圆 → 照片」一次变化，中间没有任何字符跳出来。
            h.letter.setVisibility(View.GONE);
            h.avatar.setImageDrawable(null);
            h.avatar.setVisibility(View.VISIBLE);
            h.avatar.setTag(R.id.avatar, wantKey);
            h.avatar.setTag(want);
            if (!want.isEmpty()) {
                Bitmap cached = ImageLoader.cached(want);
                if (cached != null) {
                    h.avatar.setImageDrawable(round(cached, want));
                    h.avatar.setTag(R.id.action, "img");
                } else {
                    final ImageView iv = h.avatar;
                    ImageLoader.load(want, new ImageLoader.Callback() {
                        @Override
                        public void onLoaded(Bitmap bmp) {
                            if (bmp == null || iv.getTag() == null || !want.equals(iv.getTag())) return;
                            iv.setImageDrawable(round(bmp, want));
                            iv.setTag(R.id.action, "img");
                            iv.setVisibility(View.VISIBLE);
                        }
                    });
                }
            }
        }

        h.name.setText(TextUtils.isEmpty(r.name) ? r.fullName : r.name);
        h.name.setTextColor(dark ? 0xFFF3F6FA : 0xFF0F172A);
        h.meta.setText(r.fullName == null ? "" : r.fullName);
        h.meta.setTextColor(dark ? 0xFF60A5FA : 0xFF3B82F6);

        // 一行统计：★ 1.3k · ↓ 1.1万 · Android · v2.9.2（拿不到的那项直接不出现）
        // 2.30.302：下载数和语言一起上 —— 以前版本号和语言是二选一，语言只在没版本时才露出来；
        // 现在四项并列，顺序照稿：星标、下载、语言、版本。
        StringBuilder st = new StringBuilder();
        if (r.stars > 0) st.append("\u2605 ").append(compact(r.stars));
        int dl = r.downloads;
        if (dl < 0) dl = RepoStats.downloads(ctx, r.fullName);
        if (dl < 0) dl = DlStat.get(ctx, r.fullName);
        if (dl >= 0) {
            if (st.length() > 0) st.append("  \u00b7  ");
            st.append("\u2193 ").append(compact(dl));
        }
        String lang = r.lang == null ? "" : r.lang.trim();
        if (!lang.isEmpty() && !"unknown".equalsIgnoreCase(lang)) {
            if (st.length() > 0) st.append("  \u00b7  ");
            st.append(lang);
        }
        String verText = Ver.of(latestTag);
        if (!TextUtils.isEmpty(verText) && !verText.startsWith("v")) verText = "v" + verText;
        if (!TextUtils.isEmpty(verText)) {
            if (st.length() > 0) st.append("  \u00b7  ");
            st.append(verText);
        }
        if (h.sStats != null) {
            h.sStats.setText(st.toString());
            h.sStats.setTextColor(dark ? 0xFF98A0AE : 0xFF64748B);
            // 2.30.324：搜索行里星标/下载/版本是探测回来才补上的。原来空着用 GONE，
            // 一补上这行就长高一行，整列跟着往下挪 —— 就是那句「资源轻微也跟着动一点」。
            // 现在固定占位（INVISIBLE），补数据不改变行高。
            h.sStats.setVisibility(st.length() == 0 ? View.INVISIBLE : View.VISIBLE);
        }

        String d = r.desc == null ? "" : r.desc.replaceAll("\\s+", " ").trim();
        h.desc.setText(d);
        h.desc.setTextColor(dark ? 0xFFA6AEBB : 0xFF475569);
        // 2.30.370：空简介用 INVISIBLE 占位，不用 GONE。
        // 列表里总有几条没写描述的仓库，GONE 一收缩那一行就比上下矮一截（「搜索出来会闪」的另一种形态）；
        // 上面 sStats 已经固定 INVISIBLE 占位，这里跟商店行的 bind() 保持一致。
        h.desc.setVisibility(d.isEmpty() ? View.INVISIBLE : View.VISIBLE);

        // 右侧胶囊：✓ 已装 / 更新 / 主页 ↗ / 下载
        boolean noRes = RepoVer.noRes(vkey(r));
        boolean installed = ins != null && ins.exists();
        boolean upgradable = installed && ins.compareTo(latestTag) > 0;
        if (installed && !upgradable) {
            h.action.setText("\u2713 已装");
            h.action.setBackground(searchBtn(ctx, 1));
            h.action.setTextColor(dark ? 0xFF4ADE80 : 0xFF059669);
        } else if (upgradable) {
            h.action.setText("更新");
            h.action.setBackground(searchBtn(ctx, 3));
            h.action.setTextColor(dark ? 0xFF93C5FD : 0xFF2563EB);
        } else if (noRes) {
            // 2.30.462：作者主页里无资源条目点下去只是原地提示，按钮别再写「主页 ↗」骗人去点仓库主页
            h.action.setText(inAuthorPage ? "无资源" : "主页 \u2197");
            h.action.setBackground(searchBtn(ctx, 2));
            h.action.setTextColor(dark ? 0xFF93C5FD : 0xFF2563EB);
        } else {
            h.action.setText(r.curated ? "获取" : "下载");
            h.action.setBackground(searchBtn(ctx, 0));
            h.action.setTextColor(0xFFFFFFFF);
        }

        h.itemView.setAlpha(1f);
        // 2.30.323：入场位移只跑第一遍。以前按 Anim.played(局部变量) 判，VH 复用后 itemView 换了，
        // 重绑又判成「没播过」→ 又抬 12dp 回来。补问/头像各刷一次，整列跟着动两遍。
        // 2.30.324：搜索结果整屏干脆不播 —— 首屏 24 行各差 24ms 抬一下再落，看着就是整列在晃。
        // 商店列表保留（那里是一屏十来条，节奏对得上）。
        if (!searchStyle && !h.animDone && position < 6) {
            h.animDone = true;
            h.itemView.setTranslationY(Ui.dp(ctx, 12));
            h.itemView.animate().translationY(0f).setDuration(220)
                    .setStartDelay(24L * position).start();
        }

        View.OnClickListener open = new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                com.xunliu.downloader.log.Track.click("打开 " + r.fullName);
                if (RepoVer.noRes(vkey(r)) && ctx instanceof android.app.Activity) {
                    if (inAuthorPage) {
                        String who = r.owner == null || r.owner.isEmpty() ? "作者" : r.owner;
                        Tip.show(ctx, "你已经在 " + who + " 的主页了，没有可以下载的资源");
                        return;
                    }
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
        h.action.setOnClickListener(open);
        final OnLongPress lp = longPress;
        h.card.setOnLongClickListener(lp == null ? null : new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                lp.onLongPress(r);
                return true;
            }
        });
        h.avatar.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                cb.onAuthorClick(r);
            }
        });
        Motion.press(h.card);
    }

    /** 数字压缩：稿里是 234 / 1.1万 / 2.8万 这种口径。 */
    private static String compact(int n) {
        if (n >= 10000) return String.format(java.util.Locale.US, "%.1f万", n / 10000f);
        if (n >= 1000) return String.format(java.util.Locale.US, "%.1fk", n / 1000f);
        return String.valueOf(n);
    }

    /** RepoVer 的版本 / 无资源缓存键：带上平台，GitHub 与 Gitee 的同名仓库各存各的。 */
    private static String vkey(Repo r) {
        return r.isGitee() ? ("gitee.com/" + r.fullName) : r.fullName;
    }

    /** 标签行里的一枚胶囊：空内容直接隐藏（不占位），文字没变就不碰 View。 */
    /** 2.30.290：搜索卡皮肤 —— 照用户第二版 HTML 稿（白底 / 1px #E2E8F0 / 16dp 圆角 / 轻阴影）。 */
    private void decorateSearch(View v) {
        boolean dark = Ui.isDark(ctx);
        // 2.30.306：白卡回来了 —— 2.30.305 去掉之后一行行贴在卡底上，没有边界，看着是一整片糊的。
        // 照原样：白底 / 1px #E2E8F0 / 16dp 圆角（深色 #14171C + #262C36）。
        // 2.30.470：搜索结果卡外框圆角同样跟主题配色走
        v.setBackground(resCard(ctx, 16f));
        TextView nm = v.findViewById(R.id.name);
        if (nm != null) nm.setTextSize(15f);
        TextView mt = v.findViewById(R.id.meta);
        if (mt != null) {
            mt.setTextSize(12f);
            mt.setTextColor(dark ? 0xFF60A5FA : 0xFF3B82F6);
        }
        TextView st = v.findViewById(R.id.searchStats);
        if (st != null) {
            st.setTextSize(11f);
            st.setTextColor(dark ? 0xFF98A0AE : 0xFF64748B);
        }
        TextView ds = v.findViewById(R.id.desc);
        if (ds != null) {
            ds.setTextSize(12f);
            ds.setTextColor(dark ? 0xFFA6AEBB : 0xFF475569);
        }
        // 2.30.323：右侧胶囊给最小宽度。它的文本会在「下载 / 更新 / ✓ 已装 / 主页 ↗」之间换，
        // 宽度一变，左边「0dp + weight=1」的名称区跟着挤，整行的字就像被推了一下 —— 这就是
        // 「头像闪的时候资源也跟着动一点」的另一半原因（头像换完 → 版本探测回来 → 胶囊换字 → 文字位移）。
        TextView ac = v.findViewById(R.id.action);
        if (ac != null) ac.setMinWidth(Ui.dp(ctx, 62f));
        // 2.30.326：头像位一圈静态淡底 —— inflate 设一次，bind 阶段永不重设。
        // 没图时是「淡圆里一个字母」，不会跟真图打架，也不会像渐变那样闪一下。
        View av = v.findViewById(R.id.avatar);
        if (av != null) {
            android.graphics.drawable.GradientDrawable bgd =
                    new android.graphics.drawable.GradientDrawable();
            bgd.setShape(android.graphics.drawable.GradientDrawable.OVAL);
            bgd.setColor(dark ? 0xFF232934 : 0xFFEEF1F6);
            av.setBackground(bgd);
        }
        Anim.press(v, 0.985f);
        Anim.press(v.findViewById(R.id.action), 0.92f);
    }

    /** 搜索卡右上那枚 26dp 胶囊：0 下载（蓝实）/ 1 已装（浅绿）/ 2 主页（浅灰）/ 3 更新（浅蓝）。 */
    private static android.graphics.drawable.Drawable searchBtn(Context c, int tone) {
        boolean dark = Ui.isDark(c);
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setCornerRadius(Ui.dp(c, 14f));
        switch (tone) {
            case 1:
                g.setColor(dark ? 0xFF12352A : 0xFFECFDF5);
                g.setStroke(Ui.dp(c, 1f), dark ? 0xFF1E5C46 : 0xFFA7F3D0);
                break;
            case 2:
                g.setColor(dark ? 0xFF1C2129 : 0xFFF8FAFC);
                g.setStroke(Ui.dp(c, 1f), dark ? 0xFF303844 : 0xFFCBD5E1);
                break;
            case 3:
                g.setColor(dark ? 0xFF132A4F : 0xFFEFF6FF);
                g.setStroke(Ui.dp(c, 1f), dark ? 0xFF1E4C8A : 0xFFBFDBFE);
                break;
            default:
                g.setColor(0xFF3B82F6);
                break;
        }
        return g;
    }

    /** 稿的元信息胶囊：0 淡粉 / 1 灰 / 2 金 / 3 蓝 / 4 等宽紫。 */
    private static android.graphics.drawable.Drawable searchPill(Context c, int tone) {
        boolean dark = Ui.isDark(c);
        int fill, stroke;
        switch (tone) {
            case 0:
                fill = Ui.withAlpha(Theme.accent(c), dark ? 0x2E : 0x1F);
                stroke = Ui.withAlpha(Theme.accent(c), dark ? 0x52 : 0x55);
                break;
            case 2:
                fill = 0x1AF2C26B;
                stroke = 0x33F2C26B;
                break;
            case 3:
                fill = 0x1A6EB4FF;
                stroke = 0x336EB4FF;
                break;
            case 4:
                fill = dark ? 0x12FFFFFF : 0xFFF7F9FC;
                stroke = dark ? 0x14FFFFFF : 0xFFE6EAF2;
                break;
            default:
                fill = dark ? 0x0EFFFFFF : 0xFFF4F6FA;
                stroke = dark ? 0x12FFFFFF : 0xFFE6EAF2;
                break;
        }
        android.graphics.drawable.GradientDrawable g = new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setColor(fill);
        g.setCornerRadius(Ui.dp(c, 6f));
        g.setStroke(Math.max(1, Ui.dp(c, 1f)), stroke);
        return g;
    }

    /** 稿的主按钮：999 圆角玫瑰粉渐变；次级走粉描边淡底。 */
    private static android.graphics.drawable.Drawable searchActionBg(Context c, boolean primary) {
        boolean dark = Ui.isDark(c);
        android.graphics.drawable.GradientDrawable g;
        if (primary) {
            g = new android.graphics.drawable.GradientDrawable(
                    android.graphics.drawable.GradientDrawable.Orientation.LEFT_RIGHT,
                    new int[]{Theme.accentFrom(c), Theme.accentTo(c)});
        } else {
            g = new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setColor(Ui.withAlpha(Theme.accent(c), dark ? 0x1F : 0x18));
            g.setStroke(Math.max(1, Ui.dp(c, 1f)), Ui.withAlpha(Theme.accent(c), dark ? 0x6B : 0x66));
        }
        g.setCornerRadius(Ui.dp(c, 999f));
        return g;
    }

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
        // 2.30.290：搜索卡自己一套绑定（照稿），不再走商店那套五胶囊逻辑
        if (searchStyle) {
            bindSearch(h, r, position);
            return;
        }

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
        } else if (!warming) {
            // 2.30.460：还没扫过本机应用：后台扫一遍，扫完把列表刷一次，卡片上的「已装 / 可更新」才出得来。
            // 两处老毛病一起修：
            // ① 一屏 20 行同时 bind 会连调 20 次 Detect.warm，每次起一个线程全量扫 PackageManager（首屏卡顿）——
            //    warming 单飞，扫完再放开；
            // ② 回调里只 notifyDataSetChanged()，可首页商店列表是普通 LinearLayout 手动 addView 的，
            //    Adapter 没挂在 RecyclerView 上，notify 是个空炮，扫完状态永远不重绑 —— 统一走 refreshTask
            //    （既 notify 给 RecyclerView 的列表用，也调 onNeedRefresh → 首页 rebindRows）。
            warming = true;
            Detect.warm(ctx.getApplicationContext(), new Runnable() {
                @Override
                public void run() {
                    warming = false;
                    try {
                        dirty = null;
                        REFRESH.removeCallbacks(refreshTask);
                        REFRESH.postDelayed(refreshTask, 80);
                    } catch (Throwable ignored) {
                    }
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
            h.tile.setBackground(Ui.gradientFlat(ctx, 12f, cs2[0], cs2[1]));
        }
        set(h.letter, r.letter());
        set(h.name, clip(r.name, 48));

        // 真实图标（2.27.0 去频闪）：这一行已经在显示同一张头像就整块跳过。
        // 以前每次重绑都先把头像藏起来、退回字母，缓存还没命中时一进一出，看着就是一排头像在闪；
        // 现在只有「换了仓库」才重设，并且加载中不再回退成字母，等回调直接盖上去。
        final String want = r.avatarUrl == null ? "" : r.avatarUrl;
        final String wantKey = ImageLoader.normalize(want);   // 2.30.334：同上，归一化再比
        if (wantKey.isEmpty()) {
            // 2.30.371：这一位没有头像地址。以前直接跳过 —— 行 View 要是被 RecyclerView 复用自上一个仓库
            // （关注页 / 作者主页 / 商店搜索以外的 StoreAdapter 列表），头像位就还挂着上一个仓库的图，
            // 字母牌也被藏着，一眼看上去就是串头像。这里清干净、回字母牌。
            if (!(h.avatar.getVisibility() == View.INVISIBLE && "".equals(h.avatar.getTag(R.id.avatar)))) {
                h.avatar.setTag(R.id.avatar, "");
                h.avatar.setTag("");
                h.avatar.setImageDrawable(null);
                h.avatar.setVisibility(View.INVISIBLE);
                h.letter.setVisibility(View.VISIBLE);
            }
        } else if (!wantKey.equals(h.avatar.getTag(R.id.avatar))) {
            h.avatar.setTag(R.id.avatar, wantKey);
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
                    Bitmap ident = AvatarIdent.of(want, Ui.dp(ctx, 42));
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
        boolean anyChip;
        if (searchStyle) {
            // 2.30.237 照稿：星标 / 语言 / 版本各占一枚小胶囊，不再挤成一条点分隔
            String starsTxt = r.starsText();
            chip(h.cStar, TextUtils.isEmpty(starsTxt) ? "" : "★ " + starsTxt);
            chip(h.cLang, r.lang);
            chip(h.cVer, TextUtils.isEmpty(latestTag) ? "" : "v" + Ver.of(latestTag));
            anyChip = h.cState.getVisibility() == View.VISIBLE
                    || h.cStar.getVisibility() == View.VISIBLE
                    || h.cLang.getVisibility() == View.VISIBLE
                    || h.cVer.getVisibility() == View.VISIBLE;
        } else {
            // 一条点分隔：★ 12,345 · ↓ 8.2k · GDScript · v4.8.1
            StringBuilder mb = new StringBuilder();
            String stars = r.starsText();
            if (!TextUtils.isEmpty(stars)) mb.append(stars);
            if (dlCount > 0) {
                if (mb.length() > 0) mb.append(" · ");
                mb.append("↓ ").append(Fmt.count(dlCount));
            }
            if (!TextUtils.isEmpty(r.lang)) {
                if (mb.length() > 0) mb.append(" · ");
                mb.append(r.lang);
            }
            if (!TextUtils.isEmpty(latestTag)) {
                if (mb.length() > 0) mb.append(" · ");
                mb.append("v").append(Ver.of(latestTag));
            }
            chip(h.cStar, mb.toString());
            anyChip = h.cState.getVisibility() == View.VISIBLE
                    || h.cStar.getVisibility() == View.VISIBLE;
        }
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
            // 2.30.284：不 GONE —— 留着两行位置，行高才稳
            if (h.desc.getVisibility() != View.INVISIBLE) h.desc.setVisibility(View.INVISIBLE);
            if (h.desc.getText().length() != 0) h.desc.setText("");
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
            catText = cat;   // 2.30.213：方案D 的 tag 只放分类名，不带「AI 识别 ·」前缀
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
                    if (searchStyle) {
                        h.catTag.setTextColor(Ui.isDark(ctx) ? 0xFFFF9CC4 : 0xFFD6457F);
                        h.catTag.setBackground(searchPill(ctx, 0));
                    } else {
                        h.catTag.setTextColor(0xFFFFFFFF);
                        h.catTag.setBackground(Ui.gradient(ctx, Ui.R_BTN, 0xFF3B7BF6, 0xFF3B7BF6));
                    }
                } else if ("src:ge".equals(catId)) {
                    h.catTag.setTextColor(0xFFFFFFFF);
                    h.catTag.setBackground(Ui.gradient(ctx, Ui.R_BTN, Theme.accentFrom(ctx), Theme.accentTo(ctx)));
                } else {
                    h.catTag.setTextColor(Ui.isDark(ctx)
                            ? Ui.withAlpha(0xFFFFFFFF, 0xDD) : Theme.accentDeep(ctx));
                    h.catTag.setBackground(Ui.solid(ctx, 6f,
                            Ui.withAlpha(Theme.accent(ctx), Ui.isDark(ctx) ? 0x26 : 0x1F)));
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
            actColor = Theme.accentDeep(ctx);
            actBold = true;
        } else if (upgradable || packUpgradable) {
            actId = "upd";
            actText = "可更新";
            actColor = Theme.accentDeep(ctx);
            actBold = true;
            actGreen = true;
        } else if (installed) {
            actId = "ins:" + (ins.ver == null ? "" : ins.ver);
            actText = "已装 v" + (TextUtils.isEmpty(ins.ver) ? "?" : ins.ver);
            actColor = Ui.textTertiary(ctx);
        } else if (TextUtils.isEmpty(latestTag)) {
            // 2.30.144：连 tag 都没有的仓库，多半是只有源码的；写「下载」等于骗人，
            // 写「查看」——点开要么给版本列表，要么给「没有可下载的安装包」的说明卡。
            actId = "view:" + r.curated;
            actText = r.curated ? "获取" : "查看";
            actColor = Theme.accentDeep(ctx);
            actBold = true;
        } else {
            actId = "tag:" + latestTag + ":" + r.curated;
            // 2.30.201：按钮只留动作词，版本号已在下面点分隔那条里（★ · ↓ · vX）
            actText = r.curated ? "获取" : "下载";
            actColor = Theme.accentDeep(ctx);
            actGreen = true;
        }
        Object oldAct = h.action.getTag(R.id.action);
        if (oldAct == null || !actId.equals(oldAct)) {
            h.action.setTag(R.id.action, actId);
            set(h.action, actText);
            h.action.setTextColor(actGreen ? 0xFFFFFFFF : actColor);
            h.action.setTypeface(null, actBold ? Typeface.BOLD : Typeface.NORMAL);
            if (searchStyle) {
                h.action.setBackground(searchActionBg(ctx, actGreen));
                if (!actGreen) h.action.setTextColor(0xFFFF9AC3);
            } else if (actGreen) {
                h.action.setBackground(actionBg(ctx, true));
            } else {
                h.action.setBackground(actionBg(ctx, false));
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
                    // 已经在作者主页里：这里就是那层，再开一层只会叠窗
                    if (inAuthorPage) {
                        String who = r.owner == null || r.owner.isEmpty() ? "作者" : r.owner;
                        Tip.show(ctx, "你已经在 " + who + " 的主页了，没有可以下载的资源");
                        return;
                    }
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
        final TextView sStats;

        /** 2.30.323：入场位移动画只跑一次 —— 以前每次 notifyDataSetChanged 重绑都往上抬 12dp，
         *  补问回来刷一次、头像回来刷一次，整列就跟着一起「轻微动」。 */
        boolean animDone;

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
            sStats = v.findViewById(R.id.searchStats);
        }
    }
}
