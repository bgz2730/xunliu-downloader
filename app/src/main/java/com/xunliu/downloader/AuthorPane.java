package com.xunliu.downloader;

import android.app.Activity;
import android.graphics.Bitmap;
import android.text.TextUtils;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.util.ArrayList;
import java.util.List;

/**
 * 2.30.271：作者内容直接长在资源详情那张卡里。
 *
 * 点作者卡不再 startActivity 翻一页，而是把作者页那份布局（activity_author）整份 inflate 进
 * dialog_assets 的 authorPane，让它盖住 repoBody —— 外层那张卡一动不动，只是里面内容换成作者。
 * 卡高仍由 repoBody 撑着，所以盖上来时卡不会变高变矮，作者内容超出就在面板里滚。
 *
 * 顶栏保留作者页那条 44dp：左边 ‹ 收回到仓库内容，右边 ✕ 关掉整个弹层。
 */
public final class AuthorPane {

    private AuthorPane() {
    }

    public static void attach(final Activity host, final View pane, final String login,
                              final String repoFull, final String source,
                              final Runnable onBack, final Runnable onClose) {
        if (!(pane instanceof ViewGroup) || TextUtils.isEmpty(login)) return;
        final ViewGroup box = (ViewGroup) pane;
        box.removeAllViews();

        final View root = LayoutInflater.from(host).inflate(R.layout.activity_author, box, false);
        box.addView(root, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        // 2.30.338：这张卡里也能换内容 —— 点「GitHub 主页」「讨论区」不弹新窗、不跳整页，
        // 外卡（仓库详情那层壳）一点不动，卡里的内容从作者页换成网页或讨论区。
        final FrameLayout inner = new FrameLayout(host);
        inner.setVisibility(View.GONE);
        android.graphics.drawable.GradientDrawable innerBg =
                new android.graphics.drawable.GradientDrawable();
        innerBg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        innerBg.setColor(Ui.isDark(host) ? 0xFF14171C : 0xFFFFFFFF);
        inner.setBackground(innerBg);
        inner.setClickable(true);
        if (root instanceof FrameLayout) {
            ((FrameLayout) root).addView(inner, new FrameLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        }
        final ProfileSheet.Embed[] innerWeb = {null};
        final Runnable closeInner = new Runnable() {
            @Override
            public void run() {
                if (innerWeb[0] != null) {
                    innerWeb[0].destroy();
                    innerWeb[0] = null;
                }
                inner.removeAllViews();
                inner.setVisibility(View.GONE);
            }
        };
        inner.setTag(R.id.closeBtn, closeInner);   // 给外层（仓库详情卡）按返回键时调
        box.setTag(R.id.action, inner);

        final boolean dark = Ui.isDark(host);
        final boolean ge = Repo.GE.equals(source);

        // 面板底：2.30.283 起面板自己不画底 —— 外层那张卡已经切成搜索卡壳
        // （上 28dp 圆弧、下直角、底贴屏幕），背景和裁剪都由卡负责，面板铺满卡就行。
        // 这里再画一层底，等于在卡上又盖一张小卡。

        // 2.30.282：作者资源列表底部跟搜索列表同一口径 —— 只让出 6dp，最后一条贴着卡底，
        // 不再留 28dp 那条空。面板底就是卡底，内容一路铺下去。
        View contentV = root.findViewById(R.id.content);
        if (contentV != null) {
            // 2.30.287：左右也收到 13dp，跟搜索列表对齐
            contentV.setPadding(Ui.dp(host, 13), contentV.getPaddingTop(),
                    Ui.dp(host, 13), Sheet.listBottom(host));
        }

        // ---------- 顶栏：44dp，左收右关
        View h = root.findViewById(R.id.header);
        if (h != null) {
            if (h instanceof ViewGroup && ((ViewGroup) h).getChildCount() > 1) {
                View t = ((ViewGroup) h).getChildAt(1);
                if (t instanceof TextView) ((TextView) t).setText("作者主页");
            }
            ViewGroup.LayoutParams lp = h.getLayoutParams();
            if (lp != null) {
                lp.height = Ui.dp(host, 44);
                h.setLayoutParams(lp);
            }
        }
        View backV = root.findViewById(R.id.back);
        if (backV != null) {
            backV.setBackground(Ui.solid(host, 99f, dark ? 0xFF262B33 : 0xFFF5EFF3));
            backV.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (inner.getVisibility() == View.VISIBLE) {
                        if (innerWeb[0] != null && innerWeb[0].goBack()) {
                            try {
                                innerWeb[0].web.goBack();
                            } catch (Throwable ignored) {
                            }
                            return;
                        }
                        closeInner.run();
                        return;
                    }
                    if (onBack != null) onBack.run();
                }
            });
        }
        View closeV = root.findViewById(R.id.closeBtn);
        if (closeV != null) {
            closeV.setBackground(Ui.solid(host, 99f, dark ? 0xFF262B33 : 0xFFF5EFF3));
            closeV.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (inner.getVisibility() == View.VISIBLE) {
                        closeInner.run();
                        return;
                    }
                    if (onClose != null) onClose.run();
                }
            });
        }
        View hl = root.findViewById(R.id.headerLine);
        if (hl != null) hl.setBackgroundColor(dark ? 0x14FFFFFF : 0xFFF2E8EE);

        // ---------- 作者卡内脏：没有第二层大框，跟资源详情卡一样内容直接贴卡
        View pc = root.findViewById(R.id.profileCard);
        if (pc != null) {
            pc.setBackground(null);
            pc.setPadding(0, Ui.dp(host, 6), 0, 0);
        }
        View av0 = root.findViewById(R.id.avatar);
        if (av0 != null) {
            int d3 = Ui.dp(host, 3);
            av0.setPadding(d3, d3, d3, d3);
            av0.setBackground(Ui.solid(host, 99f, dark ? 0xFF262B33 : 0xFFFFFFFF));
        }

        ((TextView) root.findViewById(R.id.name)).setText("@" + login);
        TextView sub = root.findViewById(R.id.login);
        sub.setText(repoFull == null ? "" : repoFull);
        TextView bio = root.findViewById(R.id.bio);
        bio.setText("加载中…");
        styleBio(host, bio, true);

        // ---------- 仓库列表：逐行塞，滚动交给面板自己的 ScrollView
        final LinearLayout repoBox = root.findViewById(R.id.repoBox);
        // 2.30.287：content 内距已统一 13dp，负 margin 撤掉
        final List<Repo> items = new ArrayList<>();
        final StoreAdapter adapter = new StoreAdapter(host, items, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(Repo repo) {
                if (repo != null && RepoVer.noRes(vkey(repo))) {
                    String who = repo.owner == null || repo.owner.isEmpty() ? login : repo.owner;
                    Tip.show(host, "你已经在 " + who + " 的主页了，没有可以下载的资源");
                    return;
                }
                RepoSheet.open(host, repo, null);
            }

            @Override
            public void onAuthorClick(Repo repo) {
                // 同一个作者，不再往下叠
            }
        });
        // 2.30.285：面板里的作者资源列表也用搜索那张卡片（同一份 searchStyle），
        // 点一条的跳转也跟搜索一致 —— RepoSheet.open 叠详情。
        adapter.searchStyle = true;
        adapter.setShowCategory(false);

        // ---------- 双钮：TA 的 GitHub 主页 / 论坛讨论
        final String[] avaUrl = {""};
        View github = root.findViewById(R.id.btnGithub);
        if (github != null) {
            github.setBackground(Ui.gradient(host, 12f, Theme.accent(host), Theme.accentDeep(host)));
            github.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    if (ge) {
                        String u = "https://gitee.com/" + login;
                        if (host instanceof androidx.appcompat.app.AppCompatActivity) {
                            WebActivity.open((androidx.appcompat.app.AppCompatActivity) host, u, "Gitee 主页");
                        } else {
                            host.startActivity(new android.content.Intent(
                                    android.content.Intent.ACTION_VIEW, android.net.Uri.parse(u)));
                        }
                    } else {
                        closeInner.run();
                        ProfileSheet.Embed em = ProfileSheet.build(host, login, avaUrl[0], closeInner);
                        if (em == null || em.view == null) return;
                        innerWeb[0] = em;
                        putInner(inner, em.view);
                    }
                }
            });
        }
        View discuss = root.findViewById(R.id.btnDiscuss);
        if (discuss != null) {
            discuss.setBackground(softActionBg(host));
            // 2.30.338：讨论区就在这张卡里打开 —— 不跳整页、不叠新窗，外卡不动，里面换
            discuss.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    closeInner.run();
                    View f = ForumSheet.build(host, login, repoFull, closeInner);
                    if (f != null) putInner(inner, f);
                }
            });
        }

        styleStatCells(host, root);
        bindProfile(host, root, login, ge, avaUrl);
        bindRepos(host, root, repoBox, items, adapter, login, ge);
    }

    /** 把内容塞进卡内叠层并淡入：外卡不动。 */
    private static void putInner(final FrameLayout inner, View content) {
        inner.removeAllViews();
        inner.addView(content, new FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));
        inner.setVisibility(View.VISIBLE);
        inner.setAlpha(0f);
        inner.animate().alpha(1f).setDuration(140).start();
    }

    /** 头像 / 名字 / 简介 / 地区与加入时间 / 3+2 统计。 */
    private static void bindProfile(final Activity host, final View root, final String login,
                                    final boolean ge, final String[] avaUrl) {
        GithubClient.Callback<Owner> cb = new GithubClient.Callback<Owner>() {
            @Override
            public void onResult(Owner o, String error) {
                if (o == null) {
                    ((TextView) root.findViewById(R.id.bio)).setText(
                            error == null ? "作者信息取不到" : error);
                    return;
                }
                ((TextView) root.findViewById(R.id.name)).setText(o.display());
                ((TextView) root.findViewById(R.id.login)).setText("@" + o.login);
                TextView bio = root.findViewById(R.id.bio);
                String b = o.bio == null ? "" : o.bio.trim();
                bio.setText(b.isEmpty() ? "这位作者还没写简介" : b);
                styleBio(host, bio, b.isEmpty());
                if (!b.isEmpty()) AutoTr.into(host, bio, b);
                ((TextView) root.findViewById(R.id.statRepos)).setText(Fmt.count(o.repos));
                ((TextView) root.findViewById(R.id.statFollowers)).setText(Fmt.count(o.followers));
                ((TextView) root.findViewById(R.id.statFollowing)).setText(Fmt.count(o.following));

                TextView extra = root.findViewById(R.id.extra);
                StringBuilder sb = new StringBuilder();
                if (o.location != null && !o.location.trim().isEmpty()) {
                    sb.append("📍 ").append(o.location.trim());
                }
                if (o.created != null && o.created.length() >= 10) {
                    if (sb.length() > 0) sb.append(" · ");
                    sb.append("加入于 ").append(o.created.substring(0, 10));
                }
                if (sb.length() > 0) {
                    extra.setText(sb.toString());
                    extra.setVisibility(View.VISIBLE);
                }

                final ImageView av = root.findViewById(R.id.avatar);
                String url = o.avatarUrl;
                avaUrl[0] = url == null ? "" : url;
                Bitmap cached = ImageLoader.cached(url);
                if (cached != null) {
                    av.setImageDrawable(RepoSheet.circle(host, cached));
                } else if (!TextUtils.isEmpty(url)) {
                    av.setTag(url);
                    ImageLoader.load(url, new ImageLoader.Callback() {
                        @Override
                        public void onLoaded(Bitmap bmp) {
                            if (bmp == null || av.getTag() == null
                                    || !av.getTag().equals(avaUrl[0])) return;
                            av.setImageDrawable(RepoSheet.circle(host, bmp));
                        }
                    });
                }
            }
        };
        if (ge) GiteeClient.user(login, cb);
        else GithubClient.user(login, cb);
    }

    /** 仓库：一次拉全，逐帧塞行（跟作者页同一套，51 个仓库也不会卡主线程）。 */
    private static void bindRepos(final Activity host, final View root,
                                  final LinearLayout repoBox, final List<Repo> items,
                                  final StoreAdapter adapter, final String login, final boolean ge) {
        GithubClient.Callback<List<Repo>> cb = new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                items.clear();
                if (data != null) items.addAll(data);
                long stars = 0;
                long forks = 0;
                for (Repo r : items) {
                    stars += r.stars;
                    forks += r.forks;
                }
                ((TextView) root.findViewById(R.id.statStars)).setText(Fmt.count(stars));
                ((TextView) root.findViewById(R.id.statForks)).setText(Fmt.count(forks));
                TextView total = root.findViewById(R.id.repoTotal);
                if (total != null) total.setText("共 " + items.size() + " 个");
                renderRows(host, repoBox, items, adapter, login);
            }
        };
        if (ge) GiteeClient.userRepos(login, cb);
        else GithubClient.userRepos(login, cb);
    }

    private static void renderRows(final Activity host, final LinearLayout repoBox,
                                   final List<Repo> items, final StoreAdapter adapter,
                                   final String login) {
        if (repoBox == null) return;
        repoBox.removeAllViews();
        final int gen = ++RENDER_GEN;
        final int[] i = {0};
        final Runnable[] step = new Runnable[1];
        step[0] = new Runnable() {
            @Override
            public void run() {
                if (gen != RENDER_GEN) return;
                int n = 0;
                while (i[0] < items.size() && n < 8) {
                    try {
                        StoreAdapter.VH vh = adapter.onCreateViewHolder(repoBox, 0);
                        adapter.onBindViewHolder(vh, i[0]);
                        repoBox.addView(vh.itemView, new LinearLayout.LayoutParams(-1, -2));
                    } catch (Throwable ignored) {
                    }
                    i[0]++;
                    n++;
                }
                if (i[0] < items.size()) {
                    repoBox.postDelayed(step[0], 8);
                } else if (items.isEmpty()) {
                    TextView none = new TextView(host);
                    none.setText("这个作者名下没有公开仓库");
                    none.setTextSize(12f);
                    none.setTextColor(Ui.textTertiary(host));
                    none.setPadding(Ui.dp(host, 6), Ui.dp(host, 14), 0, Ui.dp(host, 14));
                    repoBox.addView(none);
                }
            }
        };
        step[0].run();
    }

    private static volatile int RENDER_GEN = 0;

    /** 「无资源」缓存键：跟 RepoSheet/StoreAdapter 同一套口径。 */
    private static String vkey(Repo r) {
        return r == null ? "" : (r.isGitee() ? ("gitee.com/" + r.fullName)
                : (r.fullName == null ? "" : r.fullName));
    }

    private static void styleStatCells(Activity host, View root) {
        for (int rid : new int[]{R.id.statsRow, R.id.statsRow2}) {
            View row = root.findViewById(rid);
            if (!(row instanceof ViewGroup)) continue;
            ViewGroup g = (ViewGroup) row;
            for (int i = 0; i < g.getChildCount(); i++) {
                View cell = g.getChildAt(i);
                android.graphics.drawable.GradientDrawable bg =
                        new android.graphics.drawable.GradientDrawable();
                bg.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
                bg.setCornerRadius(Ui.dp(host, 13f));
                bg.setColor(Ui.isDark(host) ? 0xFF1B1F26 : 0xFFFBF7F9);
                bg.setStroke(Ui.dp(host, 1f), Ui.isDark(host) ? 0x1FFFFFFF : 0xFFF1E4EB);
                cell.setBackground(bg);
            }
        }
    }

    private static android.graphics.drawable.Drawable softActionBg(Activity host) {
        android.graphics.drawable.GradientDrawable g =
                new android.graphics.drawable.GradientDrawable();
        g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
        g.setCornerRadius(Ui.dp(host, 12f));
        g.setColor(Ui.isDark(host) ? 0xFF1D2229 : 0xFFFFFFFF);
        g.setStroke(Ui.dp(host, 1f), Ui.isDark(host) ? 0x26FFFFFF : 0xFFECDDE5);
        return g;
    }

    private static void styleBio(Activity host, TextView bio, boolean empty) {
        if (bio == null) return;
        if (empty) {
            bio.setTextSize(11f);
            bio.setTextColor(Ui.textTertiary(host));
            android.graphics.drawable.GradientDrawable g =
                    new android.graphics.drawable.GradientDrawable();
            g.setShape(android.graphics.drawable.GradientDrawable.RECTANGLE);
            g.setCornerRadius(Ui.dp(host, 99f));
            g.setColor(Ui.isDark(host) ? 0xFF262B33 : 0xFFF8F3F6);
            bio.setBackground(g);
            bio.setPadding(Ui.dp(host, 10), Ui.dp(host, 3), Ui.dp(host, 10), Ui.dp(host, 3));
        } else {
            bio.setTextSize(11.5f);
            bio.setTextColor(Ui.textSecondary(host));
            bio.setBackground(null);
            bio.setPadding(0, 0, 0, 0);
        }
    }
}
