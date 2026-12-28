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
import androidx.recyclerview.widget.LinearLayoutManager;

import com.xunliu.downloader.log.Track;
import androidx.recyclerview.widget.RecyclerView;

import java.util.ArrayList;
import java.util.List;

/** 作者主页：头像、简介、关注数据，以及 TA 名下可以下载的仓库。 */
public class AuthorActivity extends AppCompatActivity {
    /** 作者头像地址：主页小窗的标题位置也显示同一张头像。 */
    private String avaUrl = "";


    public static final String EXTRA_LOGIN = "login";
    public static final String EXTRA_REPO = "repo";

    private final List<Repo> items = new ArrayList<>();
    /** 全部 / 软件（APK） / 源码 · 库，作者仓库按类型归类。 */
    private final List<Repo> allItems = new ArrayList<>();
    private String typeFilter = "全部";
    private StoreAdapter adapter;
    private View content;
    private String login;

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
        findViewById(R.id.profileCard).setBackground(Ui.glass(this, 26f));

        login = getIntent().getStringExtra(EXTRA_LOGIN);
        if (TextUtils.isEmpty(login)) {
            finish();
            return;
        }

        RecyclerView list = findViewById(R.id.repoList);
        list.setLayoutManager(new LinearLayoutManager(this));
        list.setItemAnimator(null);
        list.setHasFixedSize(true);
        list.setNestedScrollingEnabled(false);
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
        list.setAdapter(adapter);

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
                LinkKit.copy(AuthorActivity.this, "https://github.com/" + loginNow);
                return true;
            }
        };
        View nameView = findViewById(R.id.name);
        if (nameView != null) nameView.setOnLongClickListener(copyProfile);
        View avatarView = findViewById(R.id.avatar);
        if (avatarView != null) avatarView.setOnLongClickListener(copyProfile);

        View followers = findViewById(R.id.cellFollowers);
        styleStatCells(R.id.statsRow);

        followers.setBackground(Ui.subtle(this, 16f));
        followers.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("AuthorActivity", "粉丝列表");
                openConnections(true);
            }
        });
        View following = findViewById(R.id.cellFollowing);
        following.setBackground(Ui.subtle(this, 16f));
        following.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("AuthorActivity", "关注列表");
                openConnections(false);
            }
        });

        View discuss = findViewById(R.id.btnDiscuss);
        discuss.setBackground(Ui.subtle(this, 16f));
        discuss.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("AuthorActivity", "作者讨论区");
                showDiscuss();
            }
        });

        View github = findViewById(R.id.btnGithub);
        github.setBackground(Ui.subtle(this, 16f));
        github.setOnClickListener(new View.OnClickListener() {
            @Override
            public void onClick(View v) {
                Track.click("AuthorActivity", "作者资料");
                // 不跳浏览器、也不压整屏：就在当前页面弹一张小窗（和讨论区同款）
                ProfileSheet.open(AuthorActivity.this, login, avaUrl);
            }
        });

        String repoHint = getIntent().getStringExtra(EXTRA_REPO);
        ((TextView) findViewById(R.id.name)).setText("@" + login);
        ((TextView) findViewById(R.id.login)).setText(TextUtils.isEmpty(repoHint) ? "" : repoHint);
        ((TextView) findViewById(R.id.bio)).setText("加载中…");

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
                root.setBackground(Ui.sheetBg(this, 26f));
                Ui.clipRound(root, 26f);
            }
            View sc = findViewById(R.id.scroll);
            if (sc != null) sc.setOverScrollMode(View.OVER_SCROLL_NEVER);
        } catch (Throwable ignored) {
        }
    }

    private void loadProfile() {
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

    private void loadRepos() {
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

    /**
     * 作者页也要能显示「本机 vX → 可更新」：列表本身不带版本号，
     * 这里给前几个像软件仓库的条目补问一次最新发布，把 tag 记进 RepoVer，卡片就会自己变成「可更新」。
     * 走的是带缓存的接口（同一仓库 3 分钟内只问一次），最多 6 个，不会把匿名额度吃光。
     */
    private void prefetchTags() {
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
                    adapter.notifyDataSetChanged();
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
            chip.setBackground(on ? Ui.gradient(this, 999f, 0xFF5B93F8, 0xFF3B7BF6)
                    : Ui.subtle(this, 999f));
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
            if ("全部".equals(typeFilter)) items.add(r);
            else if ("软件 APK".equals(typeFilter) && looksLikeApp(r)) items.add(r);
            else if ("源码 · 库".equals(typeFilter) && !looksLikeApp(r)) items.add(r);
        }
        adapter.notifyDataSetChanged();
        TextView label = findViewById(R.id.repoCount);
        if (label != null) {
            // 「全部」时直接报实际拉到多少个（不再上限 30、不再丢 fork），分类时才显示 x/总数
            if ("全部".equals(typeFilter)) {
                label.setText("TA 的仓库（" + allItems.size() + "）");
            } else {
                label.setText("TA 的仓库（" + items.size() + "/" + allItems.size() + "）");
            }
        }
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
        rootView.setBackground(Ui.sheetBg(this, 26f));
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
            cell.setBackground(Ui.subtle(this, 12f));   // Aurora Clean：统计改成一行小数字块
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
