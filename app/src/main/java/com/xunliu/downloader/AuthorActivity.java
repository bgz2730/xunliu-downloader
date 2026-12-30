package com.xunliu.downloader;

import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.text.TextUtils;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.core.view.OnApplyWindowInsetsListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowCompat;
import androidx.core.view.WindowInsetsCompat;
import android.widget.LinearLayout;

import com.xunliu.downloader.log.Track;

import java.util.ArrayList;
import java.util.List;

/** 作者主页：头像、简介、关注数据，以及 TA 名下可以下载的仓库。 */
public class AuthorActivity extends AppCompatActivity {
    /** 作者头像地址：主页小窗的标题位置也显示同一张头像。 */
    private String avaUrl = "";


    public static final String EXTRA_LOGIN = "login";
    public static final String EXTRA_REPO = "repo";
    /** 作者来自哪个平台："gh"（默认）或 "ge"。页内所有请求、外链、按钮都按它分流。 */
    public static final String EXTRA_SOURCE = "source";

    /** 这位作者是 Gitee 上的：资料/仓库走 Gitee 接口，链接指向 gitee.com。 */
    private boolean ge;

    private final List<Repo> items = new ArrayList<>();
    /** 全部 / 软件（APK） / 源码 · 库，作者仓库按类型归类。 */
    private final List<Repo> allItems = new ArrayList<>();
    /** 作者资源搜索关键词（只在这位作者的仓库里过滤，不发请求）。 */
    private String keyword = "";
    private String typeFilter = "全部";
    private StoreAdapter adapter;
    private View content;
    private String login;
    /** 仓库行容器（不是 RecyclerView，见 onCreate 里的注释）。 */
    private LinearLayout repoBox;
    /** 正在逐帧塞行；还有新一批要画就记个脏标记，塞完再重画一次。 */
    private final java.util.concurrent.atomic.AtomicBoolean rendering =
            new java.util.concurrent.atomic.AtomicBoolean(false);
    private volatile boolean renderDirty = false;
    private volatile int renderGen = 0;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        Prefs.apply(this);
        setContentView(R.layout.activity_author);
        // 作者主页做成「和讨论区一样的浮窗」：底部浮起、圆角玻璃卡、高度封顶，
        // 不再是一整页翻过去，也不跳任何浏览器
        sheetWindow();
        Ui.bars(this, Prefs.dark(this));
        Backdrop.install(this);
        setupAsCard();

        content = findViewById(R.id.content);
        findViewById(R.id.profileCard).setBackground(Ui.glass(this, Ui.R_CARD));

        login = getIntent().getStringExtra(EXTRA_LOGIN);
        if (TextUtils.isEmpty(login)) {
            finish();
            return;
        }
        ge = Repo.GE.equals(getIntent().getStringExtra(EXTRA_SOURCE));

        // 仓库行不再由 RecyclerView 托管：它 wrap_content 待在 ScrollView 里时只会量到「一屏」，
        // 51 个仓库也只画 3 个 —— 改成往 LinearLayout 里逐行塞 View，行本身还是 StoreAdapter 造的，
        // 样式/点击/图标加载全复用，滚动交给外层 ScrollView。
        repoBox = findViewById(R.id.repoBox);
        adapter = new StoreAdapter(this, items, new StoreAdapter.Callback() {
            @Override
            public void onRepoClick(Repo repo) {
                RepoSheet.open(AuthorActivity.this, repo, null);
            }

            @Override
            public void onAuthorClick(Repo repo) {
                // 已经在作者主页，点自己的头像不再跳
            }
        });
        // 首次进页先把空态画出来（数据回来后会再画一次）
        renderRows();

        findViewById(R.id.back).setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                finish();
            }
        });
        // 长按名字 / 头像：复制这位作者的主页链接
        final String loginNow = getIntent().getStringExtra(EXTRA_LOGIN);
        View.OnLongClickListener copyProfile = new View.OnLongClickListener() {
            @Override
            public boolean onLongClick(View v) {
                if (loginNow == null || loginNow.isEmpty()) return false;
                LinkKit.copy(AuthorActivity.this, ge
                        ? ("https://gitee.com/" + loginNow)
                        : ("https://github.com/" + loginNow));
                return true;
            }
        };
        View nameView = findViewById(R.id.name);
        if (nameView != null) nameView.setOnLongClickListener(copyProfile);
        View avatarView = findViewById(R.id.avatar);
        if (avatarView != null) avatarView.setOnLongClickListener(copyProfile);

        View followers = findViewById(R.id.cellFollowers);
        styleStatCells(R.id.statsRow);

        followers.setBackground(Ui.subtle(this, Ui.R_BTN));
        followers.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ge) {
                    Tip.show(AuthorActivity.this, "Gitee 侧暂不支持查看粉丝列表");
                    return;
                }
                Track.click("AuthorActivity", "粉丝列表");
                openConnections(true);
            }
        });
        View following = findViewById(R.id.cellFollowing);
        following.setBackground(Ui.subtle(this, Ui.R_BTN));
        following.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                if (ge) {
                    Tip.show(AuthorActivity.this, "Gitee 侧暂不支持查看关注列表");
                    return;
                }
                Track.click("AuthorActivity", "关注列表");
                openConnections(false);
            }
        });

        View discuss = findViewById(R.id.btnDiscuss);
        // 讨论区读的是 GitHub 仓库的 issues/讨论，Gitee 条目下没有对应物，直接收起这个入口
        if (ge) discuss.setVisibility(View.GONE);
        discuss.setBackground(Ui.subtle(this, Ui.R_BTN));
        discuss.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("AuthorActivity", "作者讨论区");
                showDiscuss();
            }
        });

        View github = findViewById(R.id.btnGithub);
        github.setBackground(Ui.subtle(this, Ui.R_BTN));
        github.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("AuthorActivity", "作者资料");
                if (ge) {
                    // Gitee 没有对应的资料接口可拆成小窗，站内浏览打开它的主页
                    WebActivity.open(AuthorActivity.this, "https://gitee.com/" + login, "Gitee 主页");
                    return;
                }
                // 不跳浏览器、也不压整屏：就在当前页面弹一张小窗（和讨论区同款）
                ProfileSheet.open(AuthorActivity.this, login, avaUrl);
            }
        });

        String repoHint = getIntent().getStringExtra(EXTRA_REPO);
        ((TextView) findViewById(R.id.name)).setText("@" + login);
        ((TextView) findViewById(R.id.login)).setText(TextUtils.isEmpty(repoHint) ? "" : repoHint);
        ((TextView) findViewById(R.id.bio)).setText("加载中…");

        bindSearch();
        buildTypeRow();
        loadProfile();
        loadRepos();
        applyInsets();
    }

    /** 把整页窗口收成底部浮起的卡片，视觉上和 ForumSheet 一致。 */
    private void sheetWindow() {
        try {
            android.view.Window w = getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(android.graphics.Color.TRANSPARENT));
            w.addFlags(android.view.WindowManager.LayoutParams.FLAG_DIM_BEHIND);
            android.view.WindowManager.LayoutParams lp = w.getAttributes();
            lp.dimAmount = 0.45f;
            lp.gravity = android.view.Gravity.BOTTOM;
            int margin = Ui.dp(this, 12);
            lp.width = getResources().getDisplayMetrics().widthPixels - margin * 2;
            lp.height = (int) (getResources().getDisplayMetrics().heightPixels * 0.9f);
            lp.y = Ui.dp(this, 12);
            w.setAttributes(lp);
            w.setWindowAnimations(R.style.SheetAnim);

            View root = findViewById(R.id.root);
            if (root != null) {
                root.setBackground(Ui.sheetBg(this, Ui.R_CARD));
                Ui.clipRound(root, 26f);
            }
            View sc = findViewById(R.id.scroll);
            if (sc != null) sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        } catch (Throwable ignored) {
        }
    }

    private void loadProfile() {
        if (ge) {
            loadProfileGe();
        } else {
            loadProfileGh();
        }
    }

    private void loadProfileGh() {
        GithubClient.user(login, new GithubClient.Callback<Owner>() {
            @Override
            public void onResult(Owner o, String error) {
                if (o == null) {
                    ((TextView) findViewById(R.id.bio)).setText(
                            error == null ? "作者信息取不到" : error);
                    return;
                }
                ((TextView) findViewById(R.id.name)).setText(o.display());
                ((TextView) findViewById(R.id.login)).setText("@" + o.login);
                TextView bio = findViewById(R.id.bio);
                String b = o.bio == null ? "" : o.bio.trim();
                bio.setText(b.isEmpty() ? "这位作者还没写简介" : b);
                ((TextView) findViewById(R.id.statRepos)).setText(Fmt.count(o.repos));
                ((TextView) findViewById(R.id.statFollowers)).setText(Fmt.count(o.followers));
                ((TextView) findViewById(R.id.statFollowing)).setText(Fmt.count(o.following));

                TextView extra = findViewById(R.id.extra);
                StringBuilder sb = new StringBuilder();
                if (o.location != null && !o.location.trim().isEmpty()) sb.append("📍 ").append(o.location.trim());
                if (o.created != null && o.created.length() >= 10) {
                    if (sb.length() > 0) sb.append("   ");
                    sb.append("加入于 ").append(o.created.substring(0, 10));
                }
                if (sb.length() > 0) {
                    extra.setText(sb.toString());
                    extra.setVisibility(View.VISIBLE);
                }

                final ImageView av = findViewById(R.id.avatar);
                final String url = o.avatarUrl;
                avaUrl = url == null ? "" : url;
                Bitmap cached = ImageLoader.cached(url);
                if (cached != null) {
                    av.setImageDrawable(RepoSheet.circle(AuthorActivity.this, cached));
                } else if (!TextUtils.isEmpty(url)) {
                    av.setTag(url);
                    ImageLoader.load(url, new ImageLoader.Callback() {
                        @Override
                        public void onLoaded(Bitmap bmp) {
                            if (bmp == null || av.getTag() == null || !av.getTag().equals(url)) return;
                            av.setImageDrawable(RepoSheet.circle(AuthorActivity.this, bmp));
                        }
                    });
                }
            }
        });
    }

    private void loadProfileGe() {
        GiteeClient.user(login, new GithubClient.Callback<Owner>() {
            @Override
            public void onResult(Owner o, String error) {
                if (o == null) {
                    ((TextView) findViewById(R.id.bio)).setText(
                            error == null ? "作者信息取不到" : error);
                    return;
                }
                ((TextView) findViewById(R.id.name)).setText(o.display());
                ((TextView) findViewById(R.id.login)).setText("@" + o.login);
                TextView bio = findViewById(R.id.bio);
                String b = o.bio == null ? "" : o.bio.trim();
                bio.setText(b.isEmpty() ? "这位作者还没写简介" : b);
                ((TextView) findViewById(R.id.statRepos)).setText(Fmt.count(o.repos));
                ((TextView) findViewById(R.id.statFollowers)).setText(Fmt.count(o.followers));
                ((TextView) findViewById(R.id.statFollowing)).setText(Fmt.count(o.following));

                TextView extra = findViewById(R.id.extra);
                StringBuilder sb = new StringBuilder();
                if (o.location != null && !o.location.trim().isEmpty()) sb.append("📍 ").append(o.location.trim());
                if (o.created != null && o.created.length() >= 10) {
                    if (sb.length() > 0) sb.append("   ");
                    sb.append("加入于 ").append(o.created.substring(0, 10));
                }
                if (sb.length() > 0) {
                    extra.setText(sb.toString());
                    extra.setVisibility(View.VISIBLE);
                }

                final ImageView av = findViewById(R.id.avatar);
                final String url = o.avatarUrl;
                avaUrl = url == null ? "" : url;
                Bitmap cached = ImageLoader.cached(url);
                if (cached != null) {
                    av.setImageDrawable(RepoSheet.circle(AuthorActivity.this, cached));
                } else if (!TextUtils.isEmpty(url)) {
                    av.setTag(url);
                    ImageLoader.load(url, new ImageLoader.Callback() {
                        @Override
                        public void onLoaded(Bitmap bmp) {
                            if (bmp == null || av.getTag() == null || !av.getTag().equals(url)) return;
                            av.setImageDrawable(RepoSheet.circle(AuthorActivity.this, bmp));
                        }
                    });
                }
            }
        });
    }

    /**
     * 作者资源搜索（放大镜）：只搜这位作者自己的仓库。
     *
     * 为什么不打搜索接口：作者页的仓库本来就是整页拉全的（2.19.7 起翻页拉到底、fork 也保留），
     * 本地匹配比再发一次 search 请求快得多，而且不会把「别的作者的仓库」混进来 ——
     * 这正是「只搜索作者上传的资源」最省事也最准的做法。
     * 匹配范围：名字、描述、topics、owner/name 全名；多个关键词按空格分开，要求全部命中。
     */
    private void bindSearch() {
        android.widget.EditText box = findViewById(R.id.repoSearch);
        if (box == null) return;
        box.addTextChangedListener(new android.text.TextWatcher() {
            @Override
            public void beforeTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void onTextChanged(CharSequence s, int a, int b, int c) {
            }

            @Override
            public void afterTextChanged(android.text.Editable e) {
                String now = e == null ? "" : e.toString().trim();
                if (now.equals(keyword)) return;
                keyword = now;
                applyType();
            }
        });
    }

    /** 这条仓库是否命中当前关键词（空关键词 = 全部命中）。 */
    private boolean matchKeyword(Repo r, String kw) {
        if (kw == null || kw.isEmpty()) return true;
        String hay = ((r.name == null ? "" : r.name) + "\u0001"
                + (r.fullName == null ? "" : r.fullName) + "\u0001"
                + (r.desc == null ? "" : r.desc) + "\u0001"
                + (r.topics == null ? "" : r.topics)).toLowerCase(java.util.Locale.US);
        for (String word : kw.toLowerCase(java.util.Locale.US).split("\\s+")) {
            if (word.isEmpty()) continue;
            if (!hay.contains(word)) return false;
        }
        return true;
    }

    private void loadRepos() {
        if (ge) {
            loadReposGe();
        } else {
            loadReposGh();
        }
    }

    private void loadReposGh() {
        GithubClient.userRepos(login, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                allItems.clear();
                if (data != null) allItems.addAll(data);
                applyType();

                long stars = 0;
                long forks = 0;
                for (Repo r : allItems) {
                    stars += r.stars;
                    forks += r.forks;
                }
                ((TextView) findViewById(R.id.statStars)).setText(Fmt.count(stars));
                ((TextView) findViewById(R.id.statForks)).setText(Fmt.count(forks));
                prefetchTags();
            }
        });
    }

    private void loadReposGe() {
        GiteeClient.userRepos(login, new GithubClient.Callback<List<Repo>>() {
            @Override
            public void onResult(List<Repo> data, String error) {
                allItems.clear();
                if (data != null) allItems.addAll(data);
                applyType();

                long stars = 0;
                long forks = 0;
                for (Repo r : allItems) {
                    stars += r.stars;
                    forks += r.forks;
                }
                ((TextView) findViewById(R.id.statStars)).setText(Fmt.count(stars));
                ((TextView) findViewById(R.id.statForks)).setText(Fmt.count(forks));
                prefetchTags();
            }
        });
    }

    /**
     * 作者页也要能显示「本机 vX → 可更新」：列表本身不带版本号，
     * 这里给前几个像软件仓库的条目补问一次最新发布，把 tag 记进 RepoVer，卡片就会自己变成「可更新」。
     * 走的是带缓存的接口（同一仓库 3 分钟内只问一次），最多 6 个，不会把匿名额度吃光。
     */
    private void prefetchTags() {
        if (ge) return;   // 补问最新版走的是 GitHub 的 releases，对 Gitee 作者页没有意义
        // 走统一的 RepoProbe：并发 4、120ms 内结果合并成一次刷新、**1.5 秒总超时兜底**。
        // 以前这里是裸循环发 6 个请求、每个回调各自 notifyDataSetChanged()：既没有收工日志
        // （日志里作者页只有 net.fail），也会让列表反复整表刷新。
        java.util.List<Repo> cand = new java.util.ArrayList<>();
        for (Repo r : allItems) {
            if (cand.size() >= 6) break;
            if (!looksLikeApp(r)) continue;
            if (!TextUtils.isEmpty(RepoVer.tag(this, r.fullName))) continue;
            cand.add(r);
        }
        if (cand.isEmpty()) return;
        RepoProbe.run(this, cand, 6, new RepoProbe.Batch() {
            @Override
            public void onBatch() {
                try {
                    renderRows();   // 补到 tag 之后重画一次，卡片上的「可更新」才出得来
                } catch (Throwable ignored) {
                }
            }
        });
    }

    /** 作者仓库按「软件（APK）/ 源码 · 库」归类，点一下只看这一类。 */
    private void buildTypeRow() {
        android.widget.LinearLayout row = findViewById(R.id.typeRow);
        if (row == null) return;
        row.removeAllViews();
        final String[] types = {"全部", "软件 APK", "源码 · 库"};
        for (final String t : types) {
            TextView chip = new TextView(this);
            chip.setText(t);
            chip.setTextSize(11.5f);
            chip.setGravity(android.view.Gravity.CENTER);
            chip.setPadding(Ui.dp(this, 13), Ui.dp(this, 7), Ui.dp(this, 13), Ui.dp(this, 7));
            android.widget.LinearLayout.LayoutParams lp = new android.widget.LinearLayout.LayoutParams(
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT,
                    android.view.ViewGroup.LayoutParams.WRAP_CONTENT);
            lp.rightMargin = Ui.dp(this, 8);
            chip.setLayoutParams(lp);
            chip.setTag(t);
            chip.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    typeFilter = t;
                    styleTypes();
                    applyType();
                }
            });
            row.addView(chip);
        }
        typeFilter = "全部";
        styleTypes();
    }

    private void styleTypes() {
        android.widget.LinearLayout row = findViewById(R.id.typeRow);
        if (row == null) return;
        for (int i = 0; i < row.getChildCount(); i++) {
            TextView chip = (TextView) row.getChildAt(i);
            String t = String.valueOf(chip.getTag());
            boolean on = t.equals(typeFilter);
            chip.setBackground(on ? Ui.gradient(this, Ui.R_BTN, 0xFF5B93F8, 0xFF3B7BF6)
                    : Ui.subtle(this, Ui.R_BTN));
            chip.setTextColor(on ? android.graphics.Color.WHITE : Ui.textSecondary(this));
            chip.setTypeface(null, on ? android.graphics.Typeface.BOLD : android.graphics.Typeface.NORMAL);
        }
    }

    /** 粗分类：名字/简介像 App 的算「软件」，其余算「源码 · 库」。 */
    static boolean looksLikeApp(Repo r) {
        String t = ((r.name == null ? "" : r.name) + " "
                + (r.desc == null ? "" : r.desc) + " "
                + (r.topics == null ? "" : r.topics)).toLowerCase(java.util.Locale.US);
        String[] appWords = {"apk", "app", "client", "manager", "player", "launcher",
                "keyboard", "camera", "browser", "downloader", "editor", "module",
                "xposed", "magisk", "kernel", "plugin", "tool", "installer", "root",
                "proxy", "vpn", "wallpaper", "note", "reader", "recorder", "monitor"};
        for (String w : appWords) {
            if (t.contains(w)) return true;
        }
        String[] libWords = {"library", "lib", "sdk", "api", "template", "sample",
                "example", "framework", "plugin-gradle", "gradle", "docs", "boilerplate"};
        for (String w : libWords) {
            if (t.contains(w)) return false;
        }
        return true;
    }

    private void applyType() {
        items.clear();
        for (Repo r : allItems) {
            if (!matchKeyword(r, keyword)) continue;      // 关键词优先：只在这位作者的仓库里筛
            if ("全部".equals(typeFilter)) items.add(r);
            else if ("软件 APK".equals(typeFilter) && looksLikeApp(r)) items.add(r);
            else if ("源码 · 库".equals(typeFilter) && !looksLikeApp(r)) items.add(r);
        }
        renderRows();   // 静态行：每次筛完直接重画，不走 RecyclerView 的 notify
        // 绑定过程里会异步补「本机装没装 / 有没有索引」，1.2 秒后再重画一次把这些状态补上
        if (repoBox != null) {
            repoBox.postDelayed(new Runnable() {
                @Override
                public void run() {
                    if (!isFinishing()) renderRows();
                }
            }, 1200);
        }
        TextView label = findViewById(R.id.repoCount);
        if (label != null) {
            // 「全部」时直接报实际拉到多少个（不再上限 30、不再丢 fork），分类时才显示 x/总数
            if (!keyword.isEmpty()) {
                // 搜索中：报「命中几条 / 共几条」，用户一眼知道是不是关键词太窄
                label.setText("搜「" + keyword + "」· " + items.size() + "/" + allItems.size());
            } else if ("全部".equals(typeFilter)) {
                label.setText("TA 的仓库（" + allItems.size() + "）");
            } else {
                label.setText("TA 的仓库（" + items.size() + "/" + allItems.size() + "）");
            }
        }
    }

    /**
     * 把 items 里的仓库画成行，塞进 repoBox。
     *
     * 为什么不用 RecyclerView：它 wrap_content 待在 ScrollView 里时，只会按「父容器剩多少高」去量，
     * 一屏刚好 3 行 —— 51 个仓库也只显示 3 个，而且因为没有自己的滚动区，还滚不动。
     * 现在行是普通子 View，容器高度随内容长，滚动交给外层 ScrollView。
     *
     * 逐帧塞（每帧 8 行），避免 51 行一次 inflate 卡主线程；中途来了新数据就重画。
     */
    private void renderRows() {
        if (repoBox == null || adapter == null) return;
        if (!rendering.compareAndSet(false, true)) {
            renderDirty = true;   // 正在画：记一笔，画完再画一次
            return;
        }
        final int gen = ++renderGen;
        renderDirty = false;
        repoBox.removeAllViews();
        final int[] i = {0};
        final Runnable[] step = new Runnable[1];
        step[0] = new Runnable() {
            @Override
            public void run() {
                if (gen != renderGen) {   // 又被重画了一次：这轮作废
                    rendering.set(false);
                    return;
                }
                int n = 0;
                while (i[0] < items.size() && n < 8) {
                    try {
                        StoreAdapter.VH vh = adapter.onCreateViewHolder(repoBox, 0);
                        adapter.onBindViewHolder(vh, i[0]);
                        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
                        repoBox.addView(vh.itemView, lp);
                    } catch (Throwable ignored) {
                    }
                    i[0]++;
                    n++;
                }
                if (i[0] < items.size()) {
                    repoBox.postDelayed(step[0], 8);
                } else {
                    if (items.isEmpty()) showEmpty();
                    rendering.set(false);
                    if (renderDirty) renderRows();
                }
            }
        };
        step[0].run();
    }

    /** 空态：搜索没命中 / 这一类没有仓库 / 这个作者什么都没有，分别给不同的话。 */
    private void showEmpty() {
        if (repoBox == null) return;
        TextView t = new TextView(this);
        String msg;
        if (!keyword.isEmpty()) {
            msg = "TA 没有名字/描述里带「" + keyword + "」的仓库。\n换个更短的关键词试试，或者清空搜索看全部 " + allItems.size() + " 个。";
        } else if (allItems.isEmpty()) {
            msg = "这个作者还没有公开仓库。";
        } else {
            msg = "这一类下没有仓库，切回「全部」看看。";
        }
        t.setText(msg);
        t.setTextSize(12.5f);
        t.setLineSpacing(Ui.dp(this, 3), 1f);
        t.setTextColor(Ui.textSecondary(this));
        t.setPadding(Ui.dp(this, 4), Ui.dp(this, 16), Ui.dp(this, 4), Ui.dp(this, 16));
        repoBox.addView(t);
    }

    private void openConnections(boolean followers) {
        Intent i = new Intent(this, FollowersActivity.class);
        i.putExtra(FollowersActivity.EXTRA_LOGIN, login);
        i.putExtra(FollowersActivity.EXTRA_FOLLOWERS, followers);
        startActivity(i);
    }

    /**
     * 讨论区：直接在软件里开一个论坛窗口（话题列表 + 聊天式回复 + 站内发言），
     * 不再跳 GitHub 网页 —— 网页版还得登录，中文输入、返回、深色都别扭。
     */
    private void showDiscuss() {
        String full = getIntent().getStringExtra(EXTRA_REPO);
        if (TextUtils.isEmpty(full)) {
            for (Repo r : allItems) {
                if (r.fullName != null && !r.fullName.isEmpty()) {
                    full = r.fullName;
                    break;
                }
            }
        }
        ForumSheet.open(this, login, full);
    }

    /** 站内浏览，不跳浏览器。 */
    private void open(String url) {
        WebActivity.open(this, url, "站内浏览");
    }


    /**
     * 作者主页浮窗化：不占满整屏，做成一张盖在下面页面上的卡片；
     * 点卡片外的暗区或按返回键就关掉这一层，回到上一层（比如资源详情弹窗）。
     */
    private void setupAsCard() {
        try {
            android.view.Window w = getWindow();
            w.setBackgroundDrawable(new android.graphics.drawable.ColorDrawable(0x00000000));
            w.setLayout(android.view.ViewGroup.LayoutParams.MATCH_PARENT,
                    android.view.ViewGroup.LayoutParams.MATCH_PARENT);
            w.setGravity(android.view.Gravity.CENTER);
            int sh = getResources().getDisplayMetrics().heightPixels;
            View decor = w.getDecorView();
            // 底部多留一条：作者页是浮在首页上面的，底部导航还在下面露着，
            // 原来正好被导航压住最后一行，现在把这块让出来
            decor.setPadding(Ui.dp(this, 12), (int) (sh * 0.07),
                    Ui.dp(this, 12), Math.max((int) (sh * 0.07), Ui.dp(this, 96)));
            decor.setOnClickListener(new View.OnClickListener() {
                @Override
                public void onClick(View v) {
                    finish();   // 点卡片外暗区 = 关掉这一层
                }
            });
        } catch (Throwable ignored) {
        }
        View rootView = findViewById(R.id.root);
        rootView.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                // 卡片内部点击不冒泡到外面的关闭逻辑
            }
        });
        rootView.setBackground(Ui.sheetBg(this, Ui.R_CARD));
        Ui.clipRound(rootView, 26f);
        rootView.setClipToOutline(true);
        rootView.setOutlineProvider(new android.view.ViewOutlineProvider() {
            @Override
            public void getOutline(View v, android.graphics.Outline o) {
                o.setRoundRect(0, 0, v.getWidth(), v.getHeight(), Ui.dp(AuthorActivity.this, 26));
            }
        });
    }

    /** 浮窗模式：窗口本身已经在屏幕中间，不需要再吃系统栏 inset。 */
    private void applyInsets() {
        content.setPadding(Ui.dp(this, 20), Ui.dp(this, 12),
                Ui.dp(this, 20), Ui.dp(this, 40));
    }

    /** 把统计格子做成独立小卡：一块块数据牌，比裸数字更清楚。 */
    private void styleStatCells(int rowId) {
        View row = findViewById(rowId);
        if (!(row instanceof android.view.ViewGroup)) return;
        android.view.ViewGroup g = (android.view.ViewGroup) row;
        for (int i = 0; i < g.getChildCount(); i++) {
            View cell = g.getChildAt(i);
            cell.setBackground(Ui.subtle(this, Ui.R_BTN));   // Aurora Clean：统计改成一行小数字块
            int ph = Ui.dp(this, 8), pv = Ui.dp(this, 7);
            cell.setPadding(ph, pv, ph, pv);
            android.view.ViewGroup.LayoutParams lp = cell.getLayoutParams();
            if (lp instanceof android.widget.LinearLayout.LayoutParams) {
                ((android.widget.LinearLayout.LayoutParams) lp).leftMargin = Ui.dp(this, i == 0 ? 0 : 5);
                ((android.widget.LinearLayout.LayoutParams) lp).rightMargin = Ui.dp(this, 5);
                cell.setLayoutParams(lp);
            }
        }
    }
}
